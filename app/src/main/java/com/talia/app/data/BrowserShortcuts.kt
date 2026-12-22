package com.talia.app.data

import android.net.Uri

data class BrowserShortcut(val id: String, val title: String, val url: String) {
    val host: String
        get() = try {
            Uri.parse(url).host?.removePrefix("www.").orEmpty()
        } catch (_: Exception) {
            ""
        }

    /** The site's own logo (its favicon), as a PNG the image loader can show. */
    val logoUrl: String
        get() = "https://www.google.com/s2/favicons?domain=${host.removePrefix("web.").removePrefix("m.")}&sz=128"
}

/** The sites on the browser home screen. */
object BrowserShortcuts {
    val ALL = listOf(
        BrowserShortcut("whatsapp", "WhatsApp Web", "https://web.whatsapp.com/"),
        BrowserShortcut("youtube", "YouTube", "https://m.youtube.com/"),
        BrowserShortcut("instagram", "Instagram", "https://www.instagram.com/"),
        BrowserShortcut("facebook", "Facebook", "https://m.facebook.com/")
    )
}
