package com.talia.app.data

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.util.Base64
import android.webkit.JavascriptInterface
import android.webkit.MimeTypeMap
import android.webkit.URLUtil
import android.webkit.WebView
import android.widget.Toast
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.OutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

/**
 * Every "download" a web page can start, in one place:
 *  - normal http(s) links go to the system DownloadManager (see [DownloadTracker]);
 *  - data: links are decoded and saved;
 *  - blob: links (files a page builds in memory: exports, WhatsApp media, generated PDFs...) are read
 *    out of the page in chunks and saved, with live progress in the downloads list.
 * Everything ends up in the Downloads folder and in the Downloads screen.
 */
object PageDownloads {
    private const val BRIDGE_NAME = "TaliaBlob"

    private var bridge: BlobBridge? = null

    /** Remembers the file name a page asked for (<a download="name">) so blob files keep their real name. */
    private val NAME_TRACKER_SCRIPT = """
(function () {
  if (window.__taliaDl) return;
  window.__taliaDl = 1;
  try {
    var orig = HTMLAnchorElement.prototype.click;
    HTMLAnchorElement.prototype.click = function () {
      try { if (this.hasAttribute('download')) window.__taliaDlName = this.getAttribute('download') || ''; } catch (e) {}
      return orig.apply(this, arguments);
    };
  } catch (e) {}
  document.addEventListener('click', function (e) {
    try {
      var a = e.target && e.target.closest ? e.target.closest('a[download]') : null;
      if (a) window.__taliaDlName = a.getAttribute('download') || '';
    } catch (x) {}
  }, true);
})();
""".trimIndent()

    /** Call once for every WebView that should be able to save blob: downloads. */
    fun attach(wv: WebView) {
        val b = bridge ?: BlobBridge(wv.context.applicationContext).also { bridge = it }
        wv.addJavascriptInterface(b, BRIDGE_NAME)
        try {
            if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                WebViewCompat.addDocumentStartJavaScript(wv, NAME_TRACKER_SCRIPT, setOf("*"))
            }
        } catch (_: Throwable) {
        }
    }

    /**
     * The WebView's DownloadListener body. Call on the main thread.
     * Returns true when a download was started.
     */
    fun handle(
        context: Context,
        wv: WebView?,
        url: String,
        userAgent: String?,
        contentDisposition: String?,
        mimeType: String?
    ): Boolean {
        val app = context.applicationContext
        return when {
            url.startsWith("http://") || url.startsWith("https://") -> {
                val id = DownloadTracker.start(app, url, userAgent, contentDisposition, mimeType)
                val name = URLUtil.guessFileName(url, contentDisposition, mimeType)
                toast(app, if (id >= 0) "Downloading $name" else "Couldn't start this download")
                id >= 0
            }
            url.startsWith("data:") -> saveDataUrl(app, url, mimeType)
            url.startsWith("blob:") -> {
                if (wv == null) {
                    toast(app, "Couldn't save this file")
                    false
                } else {
                    startBlob(app, wv, url, mimeType)
                }
            }
            else -> {
                toast(app, "This kind of download isn't supported")
                false
            }
        }
    }

    // ---- data: ---------------------------------------------------------------------------------

    private fun saveDataUrl(app: Context, url: String, mimeHint: String?): Boolean {
        val comma = url.indexOf(',')
        if (comma < 0) {
            toast(app, "Couldn't save this file")
            return false
        }
        val header = url.substring(5, comma)
        val payload = url.substring(comma + 1)
        val isBase64 = header.endsWith(";base64")
        val mime = header.removeSuffix(";base64").substringBefore(';').ifBlank { mimeHint ?: "application/octet-stream" }
        val name = fileNameFor("", mime)
        toast(app, "Saving $name")
        Thread {
            var id = -1L
            try {
                val bytes = if (isBase64) Base64.decode(payload, Base64.DEFAULT) else Uri.decode(payload).toByteArray()
                val sink = Sink(app, name, mime)
                id = DownloadTracker.localBegin(sink.displayName, mime, bytes.size.toLong())
                sink.write(bytes)
                val path = sink.finish()
                DownloadTracker.localUpdate(id, bytes.size.toLong())
                DownloadTracker.localFinish(id, path, true)
                toast(app, "Saved ${sink.displayName}")
            } catch (e: Exception) {
                if (id != -1L) DownloadTracker.localFinish(id, null, false)
                toast(app, "Couldn't save this file")
            }
        }.start()
        return true
    }

    // ---- blob: ---------------------------------------------------------------------------------

    private fun startBlob(app: Context, wv: WebView, url: String, mimeHint: String?): Boolean {
        val b = bridge ?: return false
        val token = UUID.randomUUID().toString()
        b.expect(token, mimeHint)
        val js = """
(function () {
  var token = ${JSONObject.quote(token)};
  var url = ${JSONObject.quote(url)};
  var name = window.__taliaDlName || '';
  window.__taliaDlName = '';
  fetch(url).then(function (r) { return r.blob(); }).then(function (b) {
    var total = b.size, chunk = 1048576, pos = 0;
    TaliaBlob.meta(token, total, b.type || '', name);
    var next = function () {
      if (pos >= total) { TaliaBlob.done(token); return; }
      var end = Math.min(pos + chunk, total);
      var fr = new FileReader();
      fr.onload = function () {
        var s = fr.result;
        TaliaBlob.chunk(token, s.substring(s.indexOf(',') + 1));
        pos = end;
        next();
      };
      fr.onerror = function () { TaliaBlob.fail(token, 'read error'); };
      fr.readAsDataURL(b.slice(pos, end));
    };
    next();
  }).catch(function (e) { TaliaBlob.fail(token, String(e)); });
})();
""".trimIndent()
        toast(app, "Saving file…")
        wv.evaluateJavascript(js, null)
        return true
    }

    private class BlobBridge(private val app: Context) {
        private class Session(val sink: Sink, val transferId: Long, var bytes: Long = 0L)

        private val pending = ConcurrentHashMap<String, String>()
        private val sessions = ConcurrentHashMap<String, Session>()

        /** Only downloads this app started can write files: a page can't guess the one-time token. */
        fun expect(token: String, mimeHint: String?) {
            pending[token] = mimeHint ?: ""
        }

        @JavascriptInterface
        fun meta(token: String, total: Double, type: String, name: String) {
            val hint = pending.remove(token) ?: return
            try {
                val mime = type.ifBlank { hint.ifBlank { "application/octet-stream" } }
                val sink = Sink(app, fileNameFor(name, mime), mime)
                val id = DownloadTracker.localBegin(sink.displayName, mime, total.toLong())
                sessions[token] = Session(sink, id)
            } catch (e: Exception) {
                toast(app, "Couldn't save this file")
            }
        }

        @JavascriptInterface
        fun chunk(token: String, base64: String) {
            val s = sessions[token] ?: return
            try {
                val bytes = Base64.decode(base64, Base64.DEFAULT)
                s.sink.write(bytes)
                s.bytes += bytes.size
                DownloadTracker.localUpdate(s.transferId, s.bytes)
            } catch (e: Exception) {
                fail(token, e.message ?: "write error")
            }
        }

        @JavascriptInterface
        fun done(token: String) {
            val hint = pending.remove(token)
            val s = sessions.remove(token)
            if (s == null) {
                // Empty blobs never send a chunk and may skip meta(): nothing to save
                if (hint != null) toast(app, "Nothing to save")
                return
            }
            try {
                val path = s.sink.finish()
                DownloadTracker.localFinish(s.transferId, path, true)
                toast(app, "Saved ${s.sink.displayName}")
            } catch (e: Exception) {
                DownloadTracker.localFinish(s.transferId, null, false)
                toast(app, "Couldn't save this file")
            }
        }

        @JavascriptInterface
        fun fail(token: String, message: String) {
            pending.remove(token)
            sessions.remove(token)?.let {
                it.sink.abort()
                DownloadTracker.localFinish(it.transferId, null, false)
            }
            toast(app, "Couldn't save this file")
        }
    }

    // ---- writing the file ----------------------------------------------------------------------

    /** A file in the public Downloads folder that is written bit by bit. */
    private class Sink(private val app: Context, wantedName: String, private val mime: String) {
        var displayName: String = wantedName
            private set
        private val out: OutputStream
        private var uri: Uri? = null
        private var file: File? = null

        init {
            if (Build.VERSION.SDK_INT >= 29) {
                val values = ContentValues().apply {
                    put(MediaStore.Downloads.DISPLAY_NAME, wantedName)
                    put(MediaStore.Downloads.MIME_TYPE, mime)
                    put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
                    put(MediaStore.Downloads.IS_PENDING, 1)
                }
                val u = app.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                    ?: throw IOException("can't create file")
                uri = u
                out = app.contentResolver.openOutputStream(u) ?: throw IOException("can't open file")
                // The system may have renamed it to avoid a clash ("name (1).pdf")
                try {
                    app.contentResolver.query(u, arrayOf(MediaStore.Downloads.DISPLAY_NAME), null, null, null)?.use { c ->
                        if (c.moveToFirst()) displayName = c.getString(0) ?: wantedName
                    }
                } catch (_: Exception) {
                }
            } else {
                val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
                dir.mkdirs()
                var target = File(dir, wantedName)
                var n = 1
                while (target.exists()) {
                    val base = wantedName.substringBeforeLast('.', wantedName)
                    val ext = wantedName.substringAfterLast('.', "")
                    target = File(dir, if (ext.isEmpty()) "$base ($n)" else "$base ($n).$ext")
                    n++
                }
                file = target
                displayName = target.name
                out = FileOutputStream(target)
            }
        }

        fun write(bytes: ByteArray) = out.write(bytes)

        /** Closes the file and returns where it ended up. */
        fun finish(): String? {
            out.flush()
            out.close()
            uri?.let {
                val done = ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
                app.contentResolver.update(it, done, null, null)
            }
            return file?.absolutePath
                ?: File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), displayName).absolutePath
        }

        fun abort() {
            try {
                out.close()
            } catch (_: Exception) {
            }
            try {
                uri?.let { app.contentResolver.delete(it, null, null) }
                file?.delete()
            } catch (_: Exception) {
            }
        }
    }

    // ---- helpers -------------------------------------------------------------------------------

    private fun fileNameFor(requested: String, mime: String): String {
        var name = requested.replace(Regex("[\\\\/:*?\"<>|\\r\\n]"), "_").trim().trim('.')
        if (name.isEmpty()) name = "download"
        if (!name.contains('.')) {
            val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime)
            if (!ext.isNullOrEmpty()) name = "$name.$ext"
        }
        return name
    }

    private fun toast(context: Context, message: String) {
        Handler(Looper.getMainLooper()).post { Toast.makeText(context, message, Toast.LENGTH_SHORT).show() }
    }
}
