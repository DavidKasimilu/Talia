package com.talia.app.data

import android.content.Context
import android.webkit.CookieManager

/**
 * The browser's Google account. Signing in happens on Google's own page inside the browser; the
 * session lives in the browser's cookies, so every Google site (Search, Gmail, YouTube) then knows
 * you. This class only answers "is someone signed in?" and remembers the name for the profile circle.
 */
object GoogleAccount {
    private const val PREFS = "talia_browser_google"
    private val GOOGLE_URLS = listOf(
        "https://accounts.google.com",
        "https://www.google.com",
        "https://google.com",
        "https://myaccount.google.com",
        "https://mail.google.com",
        "https://www.youtube.com"
    )

    const val SIGN_IN_URL =
        "https://accounts.google.com/ServiceLogin?service=mail&continue=https%3A%2F%2Fwww.google.com%2F&hl=en"
    const val ACCOUNT_URL = "https://myaccount.google.com/"

    fun isSignedIn(): Boolean {
        return try {
            val cm = CookieManager.getInstance()
            val cookies = listOfNotNull(
                cm.getCookie("https://accounts.google.com"),
                cm.getCookie("https://www.google.com")
            ).joinToString("; ")
            Regex("(^|;\\s*)(SAPISID|__Secure-1PSID|__Secure-3PSID|SID)=").containsMatchIn(cookies)
        } catch (_: Exception) {
            false
        }
    }

    fun savedName(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("name", null)?.takeIf { it.isNotBlank() }

    fun savedEmail(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("email", null)?.takeIf { it.isNotBlank() }

    /**
     * Google puts "Google Account: Name (email)" on the profile button of its pages; the browser reads
     * that label after a page loads. Returns true when it found something to save.
     */
    fun saveFromLabel(context: Context, label: String): Boolean {
        val text = label.trim()
        if (!text.startsWith("Google Account", ignoreCase = true)) return false
        val body = text.substringAfter(':', "").trim()
        val email = Regex("\\(([^)\\s]+@[^)\\s]+)\\)").find(body)?.groupValues?.get(1)
        val name = body.substringBefore('(').trim().takeIf { it.isNotBlank() }
        if (name == null && email == null) return false
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
            .putString("name", name ?: email?.substringBefore('@'))
            .putString("email", email)
            .apply()
        return true
    }

    /** Signs out of Google in this browser by expiring its sign-in cookies. */
    fun signOut(context: Context) {
        try {
            val cm = CookieManager.getInstance()
            for (url in GOOGLE_URLS) {
                val pairs = cm.getCookie(url)?.split(";").orEmpty()
                for (pair in pairs) {
                    val name = pair.substringBefore('=').trim()
                    if (name.isEmpty()) continue
                    cm.setCookie(url, "$name=; Max-Age=0; Path=/")
                    cm.setCookie(url, "$name=; Max-Age=0; Path=/; Domain=.google.com")
                    cm.setCookie(url, "$name=; Max-Age=0; Path=/; Domain=.youtube.com")
                }
            }
            cm.flush()
        } catch (_: Exception) {
        }
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().clear().apply()
    }
}
