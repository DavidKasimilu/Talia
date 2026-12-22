package com.talia.app.ui.components

import android.app.Activity
import android.net.Uri
import android.webkit.ValueCallback
import android.webkit.WebChromeClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/**
 * Uploads from web pages use the phone's own file picker, so the app needs no storage or
 * media permissions: the user hands over only the files they pick.
 */
object InAppPicker {
    class Request(
        val params: WebChromeClient.FileChooserParams?,
        val callback: ValueCallback<Array<Uri>>
    )

    var request by mutableStateOf<Request?>(null)
        private set

    /** Call from WebChromeClient.onShowFileChooser. */
    fun fromChooser(
        params: WebChromeClient.FileChooserParams?,
        callback: ValueCallback<Array<Uri>>?
    ): Boolean {
        if (callback == null) return false
        request?.callback?.onReceiveValue(null)
        request = Request(params, callback)
        return true
    }

    fun finish(uris: Array<Uri>?) {
        val current = request ?: return
        request = null
        current.callback.onReceiveValue(uris)
    }
}

@Composable
fun InAppPickerOverlay() {
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val data = result.data
        val clip = data?.clipData
        val uris = when {
            result.resultCode != Activity.RESULT_OK -> null
            clip != null -> Array(clip.itemCount) { clip.getItemAt(it).uri }
            else -> data?.data?.let { arrayOf(it) }
        }
        InAppPicker.finish(uris)
    }
    val current = InAppPicker.request
    LaunchedEffect(current) {
        val params = current?.params ?: return@LaunchedEffect
        try {
            val intent = params.createIntent()
            if (params.mode == WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE) {
                intent.putExtra(android.content.Intent.EXTRA_ALLOW_MULTIPLE, true)
            }
            launcher.launch(intent)
        } catch (_: Exception) {
            InAppPicker.finish(null)
        }
    }
}
