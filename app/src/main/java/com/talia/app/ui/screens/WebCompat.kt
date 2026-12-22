package com.talia.app.ui.screens

import android.content.Context
import android.net.Uri
import android.webkit.WebSettings
import android.webkit.WebView
import androidx.webkit.UserAgentMetadata
import androidx.webkit.WebSettingsCompat
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature

internal const val WHATSAPP_ORIGIN = "https://web.whatsapp.com"

internal fun isWhatsAppWeb(url: String?): Boolean =
    !url.isNullOrBlank() && Uri.parse(url).host.equals("web.whatsapp.com", ignoreCase = true)

/** Sets how the browser introduces itself before [url] loads. WhatsApp Web only works as a desktop browser. */
internal fun applyIdentityFor(wv: WebView, url: String, tabWantsDesktop: Boolean) {
    val whatsApp = isWhatsAppWeb(url)
    val desktop = tabWantsDesktop || whatsApp
    val userAgent = if (desktop) desktopUserAgent(wv.context) else mobileUserAgent(wv.context)
    if (wv.settings.userAgentString != userAgent) {
        wv.settings.userAgentString = userAgent
        applyBrowserIdentity(wv.settings, wv.context, desktop)
    }
    // Phone-width layout for WhatsApp; overview mode would zoom it out
    wv.settings.loadWithOverviewMode = !whatsApp
}

/** Adds the single-pane phone layout script, which runs on WhatsApp Web only. */
internal fun installWhatsAppSupport(wv: WebView) {
    try {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(wv, WHATSAPP_SCRIPT, setOf(WHATSAPP_ORIGIN))
        }
    } catch (_: Throwable) {
    }
}

@Volatile
private var cachedChromeMajor: String? = null

private fun chromeMajor(context: Context): String {
    cachedChromeMajor?.let { return it }
    val found = try {
        Regex("Chrome/(\\d+)\\.").find(WebSettings.getDefaultUserAgent(context))?.groupValues?.get(1)
    } catch (_: Exception) {
        null
    }
    return (found ?: "131").also { cachedChromeMajor = it }
}

/** This phone's real model name (e.g. "SM-S918B"), without characters that could break the UA string. */
internal fun deviceModelForUserAgent(): String =
    android.os.Build.MODEL.replace(Regex("[^A-Za-z0-9 ._-]"), "").trim().ifBlank { "Android" }

internal fun mobileUserAgent(context: Context): String =
    "Mozilla/5.0 (Linux; Android ${android.os.Build.VERSION.RELEASE}; ${deviceModelForUserAgent()}) AppleWebKit/537.36 (KHTML, like Gecko) " +
        "Chrome/${chromeMajor(context)}.0.0.0 Mobile Safari/537.36"

// WhatsApp Web only serves its real app to a current desktop Chrome
internal fun desktopUserAgent(context: Context): String =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) " +
        "Chrome/${chromeMajor(context)}.0.0.0 Safari/537.36"

internal val WHATSAPP_SCRIPT = """
(function () {
  if (window.__taliaWa) return;
  window.__taliaWa = 1;

  // Phone viewport: WhatsApp Web switches to its own single-pane layout at this width
  var vp = function () {
    try {
      var m = document.querySelector('meta[name=viewport]');
      if (!m) {
        m = document.createElement('meta');
        m.name = 'viewport';
        (document.head || document.documentElement).appendChild(m);
      }
      m.setAttribute('content', 'width=device-width, initial-scale=1, maximum-scale=1, user-scalable=no, viewport-fit=cover');
    } catch (e) {}
  };
  vp();
  document.addEventListener('DOMContentLoaded', vp);
  window.addEventListener('load', vp);

  try {
    var st = document.createElement('style');
    st.textContent = 'html,body{overscroll-behavior:none;-webkit-tap-highlight-color:transparent}';
    (document.head || document.documentElement).appendChild(st);
  } catch (e) {}

  // Look like desktop Chrome all the way down, so WhatsApp's browser check lets calling through
  try {
    Object.defineProperty(navigator, 'platform', { get: function () { return 'Win32'; }, configurable: true });
  } catch (e) {}
  try {
    if (!window.chrome) window.chrome = { runtime: {} };
  } catch (e) {}
  // A desktop has no touch screen and a mouse pointer: answer the way a desktop would
  try {
    Object.defineProperty(Navigator.prototype, 'maxTouchPoints', { get: function () { return 0; }, configurable: true });
  } catch (e) {}
  try {
    ['ontouchstart', 'ontouchend', 'ontouchmove', 'ontouchcancel'].forEach(function (k) {
      try { delete window[k]; } catch (e) {}
      try { delete Window.prototype[k]; } catch (e) {}
      try { delete GlobalEventHandlers.prototype[k]; } catch (e) {}
    });
  } catch (e) {}
  try {
    var mm = window.matchMedia.bind(window);
    window.matchMedia = function (q) {
      var m = String(q).replace(/\s+/g, ' ').trim();
      if (/^\(\s*(any-)?pointer\s*:\s*coarse\s*\)$/.test(m) || /^\(\s*(any-)?hover\s*:\s*none\s*\)$/.test(m)) return mm('not all');
      if (/^\(\s*(any-)?pointer\s*:\s*fine\s*\)$/.test(m) || /^\(\s*(any-)?hover\s*:\s*hover\s*\)$/.test(m)) return mm('all');
      return mm(q);
    };
  } catch (e) {}

  // Android Back: step out of panels / the open chat before leaving the app
  window.__taliaBack = function () {
    try {
      var icon = document.querySelector('[data-icon="back"],[data-icon="back-refreshed"],[data-icon="back-light"],[data-icon="chevron-left"]');
      if (icon) {
        var btn = icon.closest('button,[role="button"],[tabindex]') || icon;
        btn.click();
        return 'handled';
      }
      var main = document.querySelector('#main');
      if (main && main.getBoundingClientRect().width > 0 && window.innerWidth < 900) {
        document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', code: 'Escape', keyCode: 27, which: 27, bubbles: true, cancelable: true }));
        return 'handled';
      }
    } catch (e) {}
    return 'exit';
  };
})();
""".trimIndent()

/**
 * Makes the WebView present itself as desktop Chrome on Windows in the places a page can look:
 * User-Agent client hints (navigator.userAgentData) and the X-Requested-With header that marks WebViews.
 */
internal fun applyBrowserIdentity(settings: WebSettings, context: Context, desktop: Boolean = true) {
    try {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) {
            val major = chromeMajor(context)
            val full = "$major.0.0.0"
            val brands = listOf(
                UserAgentMetadata.BrandVersion.Builder().setBrand("Chromium").setMajorVersion(major).setFullVersion(full).build(),
                UserAgentMetadata.BrandVersion.Builder().setBrand("Google Chrome").setMajorVersion(major).setFullVersion(full).build(),
                UserAgentMetadata.BrandVersion.Builder().setBrand("Not_A Brand").setMajorVersion("24").setFullVersion("24.0.0.0").build()
            )
            val meta = if (desktop) {
                UserAgentMetadata.Builder()
                    .setBrandVersionList(brands)
                    .setFullVersion(full)
                    .setPlatform("Windows")
                    .setPlatformVersion("10.0.0")
                    .setArchitecture("x86")
                    .setBitness(64)
                    .setModel("")
                    .setMobile(false)
                    .build()
            } else {
                UserAgentMetadata.Builder()
                    .setBrandVersionList(brands)
                    .setFullVersion(full)
                    .setPlatform("Android")
                    .setPlatformVersion(android.os.Build.VERSION.RELEASE.let { if (it.contains('.')) it else "$it.0.0" })
                    .setModel(deviceModelForUserAgent())
                    .setMobile(true)
                    .build()
            }
            WebSettingsCompat.setUserAgentMetadata(settings, meta)
        }
    } catch (_: Throwable) {
    }
    try {
        if (WebViewFeature.isFeatureSupported(WebViewFeature.REQUESTED_WITH_HEADER_ALLOW_LIST)) {
            WebSettingsCompat.setRequestedWithHeaderOriginAllowList(settings, emptySet())
        }
    } catch (_: Throwable) {
    }
}
