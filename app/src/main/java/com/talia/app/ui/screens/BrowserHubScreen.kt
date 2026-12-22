package com.talia.app.ui.screens

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.talia.app.data.models.BrowserHistoryItem
import com.talia.app.data.models.WebTab
import com.talia.app.ui.viewmodel.BrowserPage

/** The Browser destination: the web browser and its downloads list. */
@Composable
fun BrowserHubScreen(
    page: BrowserPage,
    onPageChanged: (BrowserPage) -> Unit,
    tabs: List<WebTab>,
    activeTabId: String,
    history: List<BrowserHistoryItem>,
    showTabSwitcher: Boolean,
    showHistoryDialog: Boolean,
    onOpenNewTab: (String) -> Unit,
    onSelectTab: (String) -> Unit,
    onCloseTab: (String) -> Unit,
    onUpdateTabUrl: (String, String) -> Unit,
    onUpdateTabLoading: (Boolean, Int) -> Unit,
    onUpdateTabNavState: (Boolean, Boolean) -> Unit,
    onToggleTabDesktopMode: () -> Unit,
    onSetShowTabSwitcher: (Boolean) -> Unit,
    onSetShowHistoryDialog: (Boolean) -> Unit,
    onClearHistory: () -> Unit,
    isBrowserFullscreenVideo: Boolean,
    onSetBrowserFullscreenVideo: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    Box(modifier = modifier.fillMaxSize().testTag("browser_hub_screen")) {
        when (page) {
            BrowserPage.BROWSER -> BrowserScreen(
                tabs = tabs,
                activeTabId = activeTabId,
                history = history,
                showTabSwitcher = showTabSwitcher,
                showHistoryDialog = showHistoryDialog,
                onOpenNewTab = onOpenNewTab,
                onSelectTab = onSelectTab,
                onCloseTab = onCloseTab,
                onUpdateTabUrl = onUpdateTabUrl,
                onUpdateTabLoading = onUpdateTabLoading,
                onUpdateTabNavState = onUpdateTabNavState,
                onToggleTabDesktopMode = onToggleTabDesktopMode,
                onSetShowTabSwitcher = onSetShowTabSwitcher,
                onSetShowHistoryDialog = onSetShowHistoryDialog,
                onClearHistory = onClearHistory,
                onOpenDownloads = { onPageChanged(BrowserPage.DOWNLOADS) },
                isBrowserFullscreenVideo = isBrowserFullscreenVideo,
                onSetBrowserFullscreenVideo = onSetBrowserFullscreenVideo
            )
            BrowserPage.DOWNLOADS -> DownloadsScreen(onClose = { onPageChanged(BrowserPage.BROWSER) })
        }
    }
}
