package com.talia.app.ui.screens

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.webkit.MimeTypeMap
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.InsertDriveFile
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import com.talia.app.data.DownloadTracker
import com.talia.app.data.TransferItem
import com.talia.app.data.TransferState
import java.io.File

/** Files downloaded by the browser. Tapping one opens it in another app on the phone. */
@Composable
fun DownloadsScreen(onClose: () -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val items by DownloadTracker.items.collectAsState()
    LaunchedEffect(Unit) { DownloadTracker.refresh(context) }
    BackHandler { onClose() }

    Column(modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.surfaceContainerLowest).testTag("downloads_screen")) {
        Row(
            modifier = Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surfaceContainerLow).padding(4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back", tint = MaterialTheme.colorScheme.onSurface) }
            Text("Downloads", color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
            IconButton(onClick = { openSystemDownloads(context) }) {
                Icon(Icons.Filled.FolderOpen, "Open folder", tint = MaterialTheme.colorScheme.onSurface)
            }
        }
        if (items.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No downloads yet", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        } else {
            LazyColumn(modifier = Modifier.fillMaxSize()) {
                items(items, key = { it.id }) { item ->
                    DownloadRow(item, context) { file -> openFile(context, file) }
                }
            }
        }
    }
}

/** The phone's own Downloads list. */
private fun openSystemDownloads(context: Context) {
    try {
        context.startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    } catch (_: Exception) {
        Toast.makeText(context, "No file app found", Toast.LENGTH_SHORT).show()
    }
}

@Composable
private fun DownloadRow(
    item: TransferItem,
    context: Context,
    onOpen: (File) -> Unit
) {
    val file = item.localPath?.let { File(it) }
    val running = item.state == TransferState.RUNNING || item.state == TransferState.QUEUED || item.state == TransferState.PAUSED
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = item.state == TransferState.DONE && file != null) { file?.let { onOpen(it) } }
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val (icon, tint) = file?.let { iconFor(it) } ?: (Icons.AutoMirrored.Filled.InsertDriveFile to Color(0xFFB0BEC5))
            Icon(icon, null, tint = tint, modifier = Modifier.size(30.dp))
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(item.fileName, color = MaterialTheme.colorScheme.onSurface, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val status = when (item.state) {
                    TransferState.QUEUED -> "Waiting…"
                    TransferState.RUNNING ->
                        if (item.total > 0) "${formatBytes(item.bytes)} of ${formatBytes(item.total)}" else formatBytes(item.bytes)
                    TransferState.PAUSED -> "Paused · ${formatBytes(item.bytes)}"
                    TransferState.FAILED -> "Failed"
                    TransferState.DONE -> formatBytes(if (item.total > 0) item.total else item.bytes)
                }
                Text(status, color = if (item.state == TransferState.FAILED) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
            }
            IconButton(onClick = { DownloadTracker.cancel(context, item.id) }) {
                Icon(if (running) Icons.Filled.Close else Icons.Filled.Delete, if (running) "Cancel" else "Delete", tint = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        if (running) {
            Spacer(Modifier.height(6.dp))
            if (item.fraction >= 0f) {
                LinearProgressIndicator(
                    progress = { item.fraction },
                    modifier = Modifier.fillMaxWidth().height(3.dp),
                    color = MaterialTheme.colorScheme.primary, trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
                )
            } else {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth().height(3.dp), color = MaterialTheme.colorScheme.primary, trackColor = MaterialTheme.colorScheme.surfaceContainerHighest)
            }
        }
    }
}

internal fun formatBytes(bytes: Long): String {
    if (bytes < 0) return "—"
    if (bytes < 1024) return "$bytes B"
    val units = arrayOf("KB", "MB", "GB", "TB")
    var value = bytes / 1024.0
    var i = 0
    while (value >= 1024 && i < units.size - 1) {
        value /= 1024; i++
    }
    return String.format(java.util.Locale.US, if (value >= 100) "%.0f %s" else "%.1f %s", value, units[i])
}

private fun mimeOf(file: File): String {
    val ext = file.extension.lowercase()
    return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: "*/*"
}

private fun iconFor(file: File): Pair<ImageVector, Color> {
    val mime = mimeOf(file)
    return when {
        mime.startsWith("image/") -> Icons.Filled.Image to Color(0xFF4FC3F7)
        mime.startsWith("video/") -> Icons.Filled.VideoFile to Color(0xFFBA68C8)
        mime.startsWith("audio/") -> Icons.Filled.AudioFile to Color(0xFFFF8A65)
        mime == "application/pdf" -> Icons.Filled.PictureAsPdf to Color(0xFFEF5350)
        file.extension.lowercase() in listOf("zip", "rar", "7z", "tar", "gz") -> Icons.Filled.Archive to Color(0xFFA1887F)
        else -> Icons.AutoMirrored.Filled.InsertDriveFile to Color(0xFFB0BEC5)
    }
}

private fun openFile(context: Context, file: File) {
    try {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, mimeOf(file))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    } catch (_: Exception) {
        Toast.makeText(context, "No app can open this file", Toast.LENGTH_SHORT).show()
    }
}
