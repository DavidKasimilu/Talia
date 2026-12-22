package com.talia.app.data

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.webkit.CookieManager
import android.webkit.URLUtil
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

enum class TransferState { QUEUED, RUNNING, PAUSED, DONE, FAILED }

/** One row in the downloads list: live while running, final once finished. */
data class TransferItem(
    val id: Long,
    val fileName: String,
    val url: String,
    val bytes: Long,
    val total: Long,
    val state: TransferState,
    val localPath: String?,
    val mimeType: String
) {
    /** 0f..1f, or -1f when the server did not report a size. */
    val fraction: Float
        get() = if (total > 0L) (bytes.toFloat() / total.toFloat()).coerceIn(0f, 1f) else -1f
}

/**
 * Starts downloads through the system DownloadManager (survives the app being closed, shows the
 * system notification, resumes on flaky networks) and exposes their live progress as a StateFlow.
 * The poller only runs while at least one transfer is in flight, so it costs nothing when idle.
 */
object DownloadTracker {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var poller: Job? = null
    private val _items = MutableStateFlow<List<TransferItem>>(emptyList())

    // Files the app saves itself (blob:/data: downloads written by PageDownloads). They have negative ids.
    private val localLock = Any()
    private var local: List<TransferItem> = emptyList()
    private var lastSystem: List<TransferItem> = emptyList()
    private var nextLocalId = -1L

    private fun publish() {
        synchronized(localLock) { _items.value = local + lastSystem }
    }

    fun localBegin(fileName: String, mimeType: String, total: Long): Long {
        synchronized(localLock) {
            val id = nextLocalId--
            local = listOf(
                TransferItem(id, fileName, "", 0L, total, TransferState.RUNNING, null, mimeType)
            ) + local
            publish()
            return id
        }
    }

    fun localUpdate(id: Long, bytes: Long) {
        synchronized(localLock) {
            local = local.map { if (it.id == id) it.copy(bytes = bytes) else it }
            publish()
        }
    }

    fun localFinish(id: Long, path: String?, ok: Boolean) {
        synchronized(localLock) {
            local = local.map {
                if (it.id == id) it.copy(
                    state = if (ok) TransferState.DONE else TransferState.FAILED,
                    localPath = path,
                    total = if (ok) it.bytes else it.total
                ) else it
            }
            publish()
        }
    }
    val items: StateFlow<List<TransferItem>> = _items.asStateFlow()

    /** Number of transfers that are not finished yet (for the small progress pill in the browser). */
    val activeCount: Int
        get() = _items.value.count { it.state == TransferState.RUNNING || it.state == TransferState.QUEUED || it.state == TransferState.PAUSED }

    /** Overall progress of everything in flight, 0f..1f, or -1f when unknown. */
    val overallFraction: Float
        get() {
            val running = _items.value.filter { it.state == TransferState.RUNNING || it.state == TransferState.QUEUED }
            val total = running.sumOf { it.total.coerceAtLeast(0L) }
            if (running.isEmpty() || total <= 0L) return -1f
            return (running.sumOf { it.bytes }.toFloat() / total.toFloat()).coerceIn(0f, 1f)
        }

    /**
     * Enqueue a download. Returns the DownloadManager id, or -1 when the URL cannot be downloaded
     * (blob:/data: URLs, malformed URLs, ...).
     */
    fun start(
        context: Context,
        url: String,
        userAgent: String? = null,
        contentDisposition: String? = null,
        mimeType: String? = null
    ): Long {
        if (!(url.startsWith("http://") || url.startsWith("https://"))) return -1L
        return try {
            val app = context.applicationContext
            val dm = app.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val name = URLUtil.guessFileName(url, contentDisposition, mimeType)
            val request = DownloadManager.Request(Uri.parse(url)).apply {
                setTitle(name)
                setDescription("Downloading")
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setAllowedOverMetered(true)
                setAllowedOverRoaming(true)
                if (!mimeType.isNullOrBlank()) setMimeType(mimeType)
                CookieManager.getInstance().getCookie(url)?.let { addRequestHeader("Cookie", it) }
                if (!userAgent.isNullOrBlank()) addRequestHeader("User-Agent", userAgent)
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
            }
            val id = dm.enqueue(request)
            ensurePolling(app)
            id
        } catch (_: Exception) {
            -1L
        }
    }

    fun cancel(context: Context, id: Long) {
        if (id < 0) {
            // A file the app saved itself: remove the entry and the saved file
            synchronized(localLock) {
                local.firstOrNull { it.id == id }?.localPath?.let { path ->
                    try {
                        File(path).delete()
                    } catch (_: Exception) {
                    }
                }
                local = local.filterNot { it.id == id }
                publish()
            }
            return
        }
        try {
            (context.applicationContext.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).remove(id)
        } catch (_: Exception) {
        }
        lastSystem = lastSystem.filterNot { it.id == id }
        publish()
    }

    /** Re-read everything the DownloadManager knows; also starts the poller when something is running. */
    fun refresh(context: Context) {
        val app = context.applicationContext
        scope.launch {
            val list = withContext(Dispatchers.IO) { query(app) }
            lastSystem = list
            publish()
            if (list.any { it.state == TransferState.RUNNING || it.state == TransferState.QUEUED }) ensurePolling(app)
        }
    }

    private fun ensurePolling(app: Context) {
        if (poller?.isActive == true) return
        poller = scope.launch {
            while (isActive) {
                val list = withContext(Dispatchers.IO) { query(app) }
                lastSystem = list
                publish()
                val busy = list.any { it.state == TransferState.RUNNING || it.state == TransferState.QUEUED }
                if (!busy) break
                delay(450)
            }
        }
    }

    private fun query(app: Context): List<TransferItem> {
        val out = mutableListOf<TransferItem>()
        try {
            val dm = app.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            dm.query(DownloadManager.Query())?.use { c ->
                val iId = c.getColumnIndex(DownloadManager.COLUMN_ID)
                val iTitle = c.getColumnIndex(DownloadManager.COLUMN_TITLE)
                val iUri = c.getColumnIndex(DownloadManager.COLUMN_URI)
                val iLocal = c.getColumnIndex(DownloadManager.COLUMN_LOCAL_URI)
                val iStatus = c.getColumnIndex(DownloadManager.COLUMN_STATUS)
                val iTotal = c.getColumnIndex(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                val iDone = c.getColumnIndex(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                val iMime = c.getColumnIndex(DownloadManager.COLUMN_MEDIA_TYPE)
                while (c.moveToNext()) {
                    val status = if (iStatus >= 0) c.getInt(iStatus) else DownloadManager.STATUS_SUCCESSFUL
                    val state = when (status) {
                        DownloadManager.STATUS_PENDING -> TransferState.QUEUED
                        DownloadManager.STATUS_RUNNING -> TransferState.RUNNING
                        DownloadManager.STATUS_PAUSED -> TransferState.PAUSED
                        DownloadManager.STATUS_FAILED -> TransferState.FAILED
                        else -> TransferState.DONE
                    }
                    val local = if (iLocal >= 0) c.getString(iLocal)?.let { Uri.parse(it).path } else null
                    val title = (if (iTitle >= 0) c.getString(iTitle) else null)
                        ?: local?.let { File(it).name } ?: "Download"
                    out.add(
                        TransferItem(
                            id = if (iId >= 0) c.getLong(iId) else -1L,
                            fileName = title,
                            url = if (iUri >= 0) c.getString(iUri) ?: "" else "",
                            bytes = if (iDone >= 0) c.getLong(iDone) else 0L,
                            total = if (iTotal >= 0) c.getLong(iTotal) else -1L,
                            state = state,
                            localPath = local,
                            mimeType = (if (iMime >= 0) c.getString(iMime) else null) ?: ""
                        )
                    )
                }
            }
        } catch (_: Exception) {
        }
        // Newest first (DownloadManager ids grow over time)
        return out.sortedByDescending { it.id }
    }
}
