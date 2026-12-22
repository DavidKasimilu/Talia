package com.talia.app

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.MotionEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Text
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import androidx.core.view.WindowCompat
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.delay
import com.talia.app.telecom.TelecomHelper
import com.talia.app.telecom.TaliaNotificationListenerService
import com.talia.app.ui.components.GlobalSwipeDownTracker
import com.talia.app.ui.components.InAppNotificationOverlay
import com.talia.app.ui.components.NewChatDialog
import com.talia.app.ui.components.WhatsAppCallFloatingOverlay
import com.talia.app.ui.components.InAppPickerOverlay
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Calculate
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.Eco
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Dialpad
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Message
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.Settings
import com.talia.app.ui.screens.ActiveCallScreen
import com.talia.app.ui.screens.AppAlertsDrawerOverlay
import com.talia.app.ui.screens.BrowserHubScreen
import com.talia.app.ui.screens.CallsScreen
import com.talia.app.ui.screens.ChatScreen
import com.talia.app.ui.screens.ContactsScreen
import com.talia.app.ui.screens.KeypadScreen
import com.talia.app.ui.screens.MessagesScreen
import com.talia.app.ui.screens.SettingsScreen
import com.talia.app.ui.theme.TaliaTheme
import com.talia.app.ui.viewmodel.TaliaTab
import com.talia.app.ui.viewmodel.TaliaViewModel
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import com.talia.app.ui.components.TaliaBottomBar
import com.talia.app.ui.theme.Spacing

class MainActivity : ComponentActivity() {

    companion object {
        @Volatile
        var isAppInForeground: Boolean = false
    }

    private val currentIntentState = mutableStateOf<Intent?>(null)
    private val intentTriggerCounter = mutableIntStateOf(0)

    private fun applyLockScreenAndWakeFlags() {
        // The app itself must never show over the lock screen or wake the display.
        // Incoming calls use IncomingCallActivity for that.
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                setShowWhenLocked(false)
                setTurnScreenOn(false)
            }
            @Suppress("DEPRECATION")
            window.clearFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                    WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                    WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
            )
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } catch (_: Exception) {}
    }

    private fun applyHighRefreshRateAndPerformanceFlags() {
        try {
            window.addFlags(WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val supportedModes = display?.supportedModes
                val maxRefreshMode = supportedModes?.maxByOrNull { it.refreshRate }
                if (maxRefreshMode != null) {
                    window.attributes = window.attributes.apply {
                        preferredDisplayModeId = maxRefreshMode.modeId
                    }
                }
            } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                window.attributes = window.attributes.apply {
                    preferredRefreshRate = 120f
                }
            }
        } catch (_: Exception) {}
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        applyLockScreenAndWakeFlags()
        applyHighRefreshRateAndPerformanceFlags()
        enableEdgeToEdge(
            statusBarStyle = androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = androidx.activity.SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        currentIntentState.value = intent
        intentTriggerCounter.intValue++

        setContent {
            TaliaTheme {
                val viewModel: TaliaViewModel = viewModel()
                val activeIntent by currentIntentState
                val triggerTick by intentTriggerCounter
                TaliaApp(
                    viewModel = viewModel,
                    initialIntent = activeIntent,
                    intentTriggerTick = triggerTick
                )
            }
        }
    }

    override fun onStart() {
        super.onStart()
        isAppInForeground = true
    }

    override fun onResume() {
        super.onResume()
        isAppInForeground = true
    }

    override fun onStop() {
        super.onStop()
        isAppInForeground = false
    }

    private var swipeTouchDownX = 0f
    private var swipeTouchDownY = 0f
    private var swipeTriggeredInGesture = false
    private var swipeIsMultiTouch = false
    private var swipeDisallowedByHorizontalOrUp = false

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                swipeTouchDownX = ev.rawX
                swipeTouchDownY = ev.rawY
                swipeTriggeredInGesture = false
                swipeIsMultiTouch = false
                swipeDisallowedByHorizontalOrUp = false
                GlobalSwipeDownTracker.onGestureStart()
            }
            MotionEvent.ACTION_POINTER_DOWN -> {
                swipeIsMultiTouch = true
            }
            MotionEvent.ACTION_MOVE -> {
                val handled = super.dispatchTouchEvent(ev)
                if (!GlobalSwipeDownTracker.isDrawerOpen &&
                    GlobalSwipeDownTracker.isSwipeEnabled &&
                    !swipeTriggeredInGesture &&
                    !swipeIsMultiTouch
                ) {
                    val dx = ev.rawX - swipeTouchDownX
                    val dy = ev.rawY - swipeTouchDownY
                    val absDx = kotlin.math.abs(dx)
                    val absDy = kotlin.math.abs(dy)
                    val density = resources.displayMetrics.density

                    if (dy < -12f * density || (absDx > 16f * density && absDx > absDy)) {
                        swipeDisallowedByHorizontalOrUp = true
                    }

                    if (!swipeDisallowedByHorizontalOrUp && dy > 0f && dy > absDx * 1.35f) {
                        val screenHeight = window.decorView.height.takeIf { it > 0 }
                            ?: resources.displayMetrics.heightPixels
                        val topQuarterMaxY = screenHeight * 0.25f
                        val topZoneThresholdPx = 36f * density

                        val shouldOpen = swipeTouchDownY <= topQuarterMaxY && dy >= topZoneThresholdPx

                        if (shouldOpen) {
                            swipeTriggeredInGesture = true
                            val cancelEvent = MotionEvent.obtain(ev).apply {
                                action = MotionEvent.ACTION_CANCEL
                            }
                            super.dispatchTouchEvent(cancelEvent)
                            cancelEvent.recycle()
                            GlobalSwipeDownTracker.openDrawer()
                            return true
                        }
                    }
                }
                return handled
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        currentIntentState.value = intent
        intentTriggerCounter.intValue++
    }
}

@Composable
fun TaliaApp(
    viewModel: TaliaViewModel,
    initialIntent: Intent?,
    intentTriggerTick: Int = 0
) {
    val context = LocalContext.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    // Tablets / unfolded foldables / landscape: side navigation rail + two-pane Messages
    val isWideScreen = androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 600
    androidx.compose.runtime.LaunchedEffect(uiState.contacts) {
        com.talia.app.ui.components.ContactPhotoRegistry.update(uiState.contacts)
    }
    val snackbarHostState = remember { SnackbarHostState() }
    val lifecycleOwner = LocalLifecycleOwner.current
    val callListState = androidx.compose.foundation.lazy.rememberLazyListState()
    val contactListState = androidx.compose.foundation.lazy.rememberLazyListState()
    val messagesListState = androidx.compose.foundation.lazy.rememberLazyListState()

    val activity = context as? Activity
    LaunchedEffect(uiState.preventOverlayApps) {
        activity?.window?.let { win ->
            try {
                win.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            } catch (_: Throwable) {}
            try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    win.setHideOverlayWindows(uiState.preventOverlayApps)
                }
            } catch (_: Throwable) {}
            try {
                win.decorView.filterTouchesWhenObscured = uiState.preventOverlayApps
            } catch (_: Throwable) {}
        }
    }

    // Observe lifecycle to refresh status when returning from settings/role prompts
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                viewModel.checkDefaultAppStatus()
                viewModel.checkNotificationAccess()
                viewModel.refreshContacts()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    // Role request launchers
    val defaultDialerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        viewModel.checkDefaultAppStatus()
    }

    val defaultSmsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult()
    ) {
        viewModel.checkDefaultAppStatus()
    }

    var hasPromptedDialer by remember { mutableStateOf(false) }
    LaunchedEffect(uiState.isDefaultDialer) {
        if (!uiState.isDefaultDialer && !hasPromptedDialer) {
            delay(2500L) // Fast launch speed: let the app open and render instantly before requesting role
            hasPromptedDialer = true
            val dialerIntent = TelecomHelper.createRequestDefaultDialerIntent(context)
            if (dialerIntent != null) {
                try {
                    defaultDialerLauncher.launch(dialerIntent)
                } catch (_: Exception) {}
            }
        }
    }

    // Runtime permissions launcher
    val permissionsLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.loadAllData()
        viewModel.checkNotificationAccess()
    }

    var hasPromptedPerms by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        // Defer secondary data loading
        delay(1000)
        viewModel.boostAppPerformanceAndFastLoadHelper()

        if (!hasPromptedPerms) {
            hasPromptedPerms = true
            val perms = mutableListOf(
            android.Manifest.permission.CALL_PHONE,
            android.Manifest.permission.READ_PHONE_STATE,
            android.Manifest.permission.READ_CALL_LOG,
            android.Manifest.permission.WRITE_CALL_LOG,
            android.Manifest.permission.READ_CONTACTS,
            android.Manifest.permission.WRITE_CONTACTS,
            android.Manifest.permission.READ_SMS,
            android.Manifest.permission.SEND_SMS,
            android.Manifest.permission.RECEIVE_SMS,
            android.Manifest.permission.RECORD_AUDIO,
            android.Manifest.permission.ANSWER_PHONE_CALLS
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            perms.add(android.Manifest.permission.READ_PHONE_NUMBERS)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            perms.add(android.Manifest.permission.POST_NOTIFICATIONS)
        }
        // Only old Android needs this to save browser downloads
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            perms.add(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
        }
        val missingPerms = perms.filter {
            androidx.core.content.ContextCompat.checkSelfPermission(context, it) !=
                android.content.pm.PackageManager.PERMISSION_GRANTED
        }
        if (missingPerms.isNotEmpty()) {
            permissionsLauncher.launch(missingPerms.toTypedArray())
        }
        }
    }

    // Handle intents (incoming calls, SMS reply, tel:, smsto:)
    LaunchedEffect(initialIntent, intentTriggerTick) {
        initialIntent?.let { intent ->
            val hasIncomingCallIntent = intent.hasExtra("incoming_number") ||
                intent.getBooleanExtra("auto_answer", false) ||
                intent.getBooleanExtra("open_full_screen_call", false)
            if (hasIncomingCallIntent) {
                val incomingNumber = intent.getStringExtra("incoming_number")?.takeIf { it.isNotBlank() }
                    ?: intent.getStringExtra(android.telephony.TelephonyManager.EXTRA_INCOMING_NUMBER)?.takeIf { it.isNotBlank() }
                    ?: com.talia.app.telecom.OngoingCallHelper.sessionFlow.value.phoneNumber.takeIf { it.isNotBlank() }
                    ?: "Private Number"
                val callerName = intent.getStringExtra("caller_name")
                val autoAnswer = intent.getBooleanExtra("auto_answer", false)
                intent.removeExtra("incoming_number")
                intent.removeExtra("auto_answer")
                intent.removeExtra("wake_full_screen_call")
                intent.removeExtra("open_full_screen_call")
                if (autoAnswer) {
                    viewModel.answerIncomingCallFromIntent(incomingNumber, callerName)
                } else {
                    viewModel.openFullScreenIncomingCall(incomingNumber, callerName)
                }
                return@LaunchedEffect
            }

            val openTab = intent.getStringExtra("open_tab")
            if (openTab == "MESSAGES") {
                val senderNumber = intent.getStringExtra("sender_number")
                intent.removeExtra("open_tab")
                intent.removeExtra("sender_number")
                viewModel.selectTab(TaliaTab.MESSAGES)
                if (!senderNumber.isNullOrBlank()) {
                    viewModel.startChatWithNumber(senderNumber)
                }
                return@LaunchedEffect
            } else if (openTab == "CALLS") {
                intent.removeExtra("open_tab")
                viewModel.selectTab(TaliaTab.CALLS)
            }

            when (intent.action) {
                Intent.ACTION_CALL_BUTTON -> viewModel.selectTab(TaliaTab.KEYPAD)
                Intent.ACTION_DIAL, Intent.ACTION_VIEW -> {
                    if (intent.action == Intent.ACTION_DIAL && intent.data == null) {
                        viewModel.selectTab(TaliaTab.KEYPAD)
                    }
                    val scheme = intent.data?.scheme
                    if (scheme == "tel") {
                        val number = intent.data?.schemeSpecificPart ?: ""
                        if (number.isNotBlank()) {
                            viewModel.setDialpadDigits(number)
                            viewModel.selectTab(TaliaTab.KEYPAD)
                        }
                    }
                }
                Intent.ACTION_SENDTO, Intent.ACTION_SEND -> {
                    val scheme = intent.data?.scheme
                    if (scheme == "smsto" || scheme == "sms") {
                        val number = intent.data?.schemeSpecificPart ?: ""
                        if (number.isNotBlank()) {
                            viewModel.startChatWithNumber(number)
                        }
                    }
                }
            }
        }
    }

    // Clear user notices silently (removing blue notification snackbar popup completely)
    LaunchedEffect(uiState.userNotice) {
        uiState.userNotice?.let { notice ->
            viewModel.clearUserNotice()
        }
    }

    // Immersive system bars for video playback
    val isImmersiveVideoActive = uiState.isBrowserFullscreenVideo
    LaunchedEffect(isImmersiveVideoActive) {
        val window = (context as? Activity)?.window ?: return@LaunchedEffect
        val insetsController = WindowCompat.getInsetsController(window, window.decorView)
        if (isImmersiveVideoActive) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                window.attributes = window.attributes.apply {
                    layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
                }
            }
            insetsController.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            insetsController.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            insetsController.show(WindowInsetsCompat.Type.systemBars())
        }
    }

    val unreadSmsCount = remember(uiState.smsThreads) {
        uiState.smsThreads.sumOf { it.unreadCount }
    }

    // Back handling for standard navigation stack
    BackHandler {
        if (uiState.activeChatThread != null) {
            viewModel.closeChat()

        } else if (uiState.isAppAlertsDrawerOpen) {
            viewModel.setAppAlertsDrawerOpen(false)
        } else if (uiState.currentTab == TaliaTab.BROWSER && uiState.browserPage == com.talia.app.ui.viewmodel.BrowserPage.DOWNLOADS) {
            viewModel.setBrowserPage(com.talia.app.ui.viewmodel.BrowserPage.BROWSER)
        } else if (uiState.currentTab != TaliaTab.CALLS) {
            viewModel.selectTab(TaliaTab.CALLS)
        } else {
            (context as? Activity)?.finish()
        }
    }

    val isBrowserWebViewOpen = uiState.currentTab == TaliaTab.BROWSER &&
        uiState.browserPage == com.talia.app.ui.viewmodel.BrowserPage.BROWSER &&
        uiState.activeBrowserTab?.url?.isNotBlank() == true

    GlobalSwipeDownTracker.isDrawerOpen = uiState.isAppAlertsDrawerOpen
    GlobalSwipeDownTracker.isSwipeEnabled = !uiState.showNewChatDialog &&
        !uiState.showHistoryDialog &&
        !uiState.showTabSwitcher &&
        !uiState.showPasswordManager
    GlobalSwipeDownTracker.isWebViewScreenActive = isBrowserWebViewOpen &&
        uiState.activeChatThread == null
    GlobalSwipeDownTracker.onOpenDrawer = {
        viewModel.setAppAlertsDrawerOpen(true)
    }

    val rootNestedScrollConnection = remember {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                if (kotlin.math.abs(consumed.y) > 0.5f) {
                    GlobalSwipeDownTracker.didComposeChildScroll = true
                }
                return Offset.Zero
            }
        }
    }

    // If there is an active call, show ActiveCallScreen full screen (Screenshots 2 & 4)
    val activeCall = uiState.activeCallState
    if (activeCall != null) {
        ActiveCallScreen(
            phoneNumber = activeCall.phoneNumber,
            contactName = activeCall.contactName,
            isIncoming = activeCall.isIncoming,
            onAcceptCall = { viewModel.answerIncomingCall() },
            onDeclineCall = { viewModel.endCall() },
            onEndCall = { _ -> viewModel.endCall() },
            modifier = Modifier.fillMaxSize()
        )
        return
    }

    val renderCalls: @Composable (Modifier) -> Unit = { m ->
        CallsScreen(
            listState = callListState,
            callLogs = uiState.callLogs,
            contacts = uiState.contacts,
            filter = uiState.callFilter,
            onFilterChange = { viewModel.setCallFilter(it) },
            onDeleteCall = { viewModel.deleteCallLog(it) },
            onClearAll = { viewModel.clearAllCallLogs() },
            onClearMissedCalls = { viewModel.clearMissedCallLogs() },
            onMarkMissedSeen = { viewModel.markMissedCallsAsSeen() },
            onStartSms = { number, name -> viewModel.startChatWithNumber(number, name) },
            onOpenContacts = { viewModel.selectTab(TaliaTab.CONTACTS) },
            onStartCall = { number, name -> viewModel.startCall(number = number, name = name) },
            onStartCallWithSim = { number, name, sim -> viewModel.startCall(number = number, name = name, simCard = sim) },
            onWhatsAppCall = { number, name -> viewModel.initiateWhatsAppCall(context, number, name) },
            onOpenSettings = { viewModel.selectTab(TaliaTab.SETTINGS) },
            modifier = m
        )
    }

    val renderKeypad: @Composable (Modifier) -> Unit = { m ->
        KeypadScreen(
            digits = uiState.dialpadDigits,
            onDigitClick = { viewModel.appendDialpadDigit(it) },
            onBackspace = { viewModel.backspaceDialpad() },
            onClear = { viewModel.clearDialpad() },
            lastDialedNumber = uiState.callLogs.firstOrNull {
                it.type == com.talia.app.data.models.CallType.OUTGOING &&
                    it.number.isNotBlank() && it.cachedName?.endsWith("(WhatsApp)") != true
            }?.number.orEmpty(),
            onRedialFill = { viewModel.setDialpadDigits(it) },
            onSettingsClick = { viewModel.selectTab(TaliaTab.CALLS) },
            contacts = uiState.contacts,
            onStartSms = { number, name -> viewModel.startChatWithNumber(number, name) },
            onStartCall = { number, name -> viewModel.startCall(number = number, name = name) },
            onStartCallWithSim = { number, name, sim -> viewModel.startCall(number = number, name = name, simCard = sim) },
            modifier = m
        )
    }

    val renderMessages: @Composable (Modifier) -> Unit = { m ->
        MessagesScreen(
                                        listState = messagesListState,
                                        threads = uiState.smsThreads,
                                        searchQuery = uiState.smsSearchQuery,
                                        onSearchQueryChange = { viewModel.setSmsSearchQuery(it) },
                                        onOpenThread = { viewModel.openChatThread(it) },
                                        onDeleteThread = { viewModel.deleteChatThread(it) },
                                        onStartNewChat = { viewModel.setShowNewChatDialog(true) },
                                        subTab = uiState.messagesSubTab,
                                        onSubTabChange = { viewModel.setMessagesSubTab(it) },
                                        notifications = uiState.deviceNotifications,
                                        hasNotificationAccess = uiState.hasNotificationAccess,
                                        onRequestNotificationAccess = {
                                            TaliaNotificationListenerService.openNotificationSettings(context)
                                        },
                                        onDismissNotification = { viewModel.dismissNotification(it) },
                                        onClearAllNotifications = { viewModel.clearAllNotifications() },
                                        onAddSampleAlerts = { viewModel.addSampleCommunicationAlerts() },
                                        onSimulateAlert = { viewModel.simulateIncomingAlert(it) },
                                        onOpenAppDetailsSettings = { TaliaNotificationListenerService.openAppDetailsSettings(context) },
                                        onSimulateSms = { viewModel.simulateIncomingSms() },
                                        onReplyNotification = { notif, text -> viewModel.replyToNotification(notif, text) },
                                        onOpenSettings = { viewModel.selectTab(TaliaTab.SETTINGS) },
                                        modifier = m
                                    )
    }

    val showBottomBar = !isImmersiveVideoActive &&
        (isWideScreen || uiState.activeChatThread == null) &&
        uiState.currentTab != TaliaTab.KEYPAD

    // Normal full-screen phone app Scaffold (no floating window)
    Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        Scaffold(
            modifier = Modifier.fillMaxSize(),
            containerColor = MaterialTheme.colorScheme.background,
            contentWindowInsets = WindowInsets.systemBars,
            snackbarHost = {},
        ) { innerPadding ->
            val effectivePadding = if (isImmersiveVideoActive) PaddingValues(0.dp) else innerPadding
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(effectivePadding)
                    // The padding above already leaves room for the system bars. Telling child screens so keeps
                    // imePadding() from adding the navigation-bar height a second time (the gap above the keyboard).
                    .consumeWindowInsets(effectivePadding)
                    .nestedScroll(rootNestedScrollConnection)
            ) {
                    Column(modifier = Modifier.fillMaxSize()) {
                        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                        // Main Content View
                        if (isWideScreen && uiState.currentTab == TaliaTab.MESSAGES) {
                            // Two panes: conversations on the left, the open chat on the right
                            Row(modifier = Modifier.fillMaxSize()) {
                                renderMessages(Modifier.width(400.dp).fillMaxHeight())
                                androidx.compose.material3.VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight()
                                        .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                                ) {
                                    val openThread = uiState.activeChatThread
                                    if (openThread != null) {
                                        ChatScreen(
                                            thread = openThread,
                                            messages = uiState.activeChatMessages,
                                            onBackClick = { viewModel.closeChat() },
                                            onSendMessage = { text, sim -> viewModel.sendChatMessage(text, sim) },
                                            onDeleteMessage = { viewModel.deleteChatMessage(it) },
                                            onDeleteThread = { viewModel.deleteChatThread(openThread) }
                                        )
                                    } else {
                                        Text(
                                            text = "Select a conversation",
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            style = MaterialTheme.typography.bodyLarge,
                                            modifier = Modifier.align(Alignment.Center)
                                        )
                                    }
                                }
                            }
                        } else if (isWideScreen &&
                            uiState.activeChatThread == null &&
                            (uiState.currentTab == TaliaTab.CALLS || uiState.currentTab == TaliaTab.KEYPAD)
                        ) {
                            // Tablet Home: call history on the left, dialer on the right
                            Row(modifier = Modifier.fillMaxSize()) {
                                renderCalls(Modifier.weight(1f).fillMaxHeight())
                                androidx.compose.material3.VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                renderKeypad(Modifier.width(420.dp).fillMaxHeight())
                            }
                        } else if (uiState.activeChatThread != null) {
                            ChatScreen(
                                thread = uiState.activeChatThread!!,
                                messages = uiState.activeChatMessages,
                                onBackClick = { viewModel.closeChat() },
                                onSendMessage = { text, sim -> viewModel.sendChatMessage(text, sim) },
                                onDeleteMessage = { viewModel.deleteChatMessage(it) },
                                onDeleteThread = {
                                    viewModel.deleteChatThread(uiState.activeChatThread!!)
                                }
                            )
                        } else {
                            val tabMaxWidth = when (uiState.currentTab) {
                                TaliaTab.KEYPAD -> 520.dp
                                TaliaTab.CALLS, TaliaTab.CONTACTS, TaliaTab.SETTINGS -> 720.dp
                                else -> androidx.compose.ui.unit.Dp.Unspecified
                            }
                            Box(
                                modifier = Modifier.fillMaxSize(),
                                contentAlignment = Alignment.TopCenter
                            ) {
                                Box(
                                    modifier = Modifier
                                        .then(
                                            if (tabMaxWidth.isSpecified) Modifier.widthIn(max = tabMaxWidth) else Modifier
                                        )
                                        .fillMaxSize()
                                ) {
                            androidx.compose.animation.Crossfade(
                                targetState = uiState.currentTab,
                                animationSpec = androidx.compose.animation.core.tween(150),
                                label = "main_tab"
                            ) { shownTab ->
                            when (shownTab) {
                                TaliaTab.CALLS -> {
                                    Box(modifier = Modifier.fillMaxSize()) {
                                        renderCalls(Modifier.fillMaxSize())
                                        // Keypad lives behind a dial button (the keypad is not a tab).
                                        // Hidden on tablets, where the keypad is already beside the call list.
                                        if (!isWideScreen) {
                                            FloatingActionButton(
                                                onClick = { viewModel.selectTab(TaliaTab.KEYPAD) },
                                                modifier = Modifier
                                                    .align(Alignment.BottomEnd)
                                                    .padding(Spacing.lg)
                                                    .testTag("dial_fab"),
                                                shape = MaterialTheme.shapes.large,
                                                containerColor = MaterialTheme.colorScheme.primaryContainer,
                                                contentColor = MaterialTheme.colorScheme.onPrimaryContainer
                                            ) {
                                                Icon(Icons.Filled.Dialpad, contentDescription = "Open keypad")
                                            }
                                        }
                                    }
                                }
                                TaliaTab.KEYPAD -> {
                                    renderKeypad(Modifier.fillMaxSize())
                                }
                                TaliaTab.CONTACTS -> {
                                    ContactsScreen(
                                        listState = contactListState,
                                        contacts = uiState.contacts,
                                        searchQuery = uiState.contactSearchQuery,
                                        onSearchQueryChange = { viewModel.setContactSearchQuery(it) },
                                        onStartSms = { number, name -> viewModel.startChatWithNumber(number, name) },
                                        onStartCall = { number, name -> viewModel.startCall(number = number, name = name) },
                                        onWhatsAppCall = { number, name -> viewModel.initiateWhatsAppCall(context, number, name) },
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                                TaliaTab.MESSAGES -> {
                                    renderMessages(Modifier.fillMaxSize())
                                }
                                TaliaTab.BROWSER -> {
                                    BrowserHubScreen(
                                        page = uiState.browserPage,
                                        onPageChanged = { viewModel.setBrowserPage(it) },
                                        tabs = uiState.browserTabs,
                                        activeTabId = uiState.activeBrowserTabId,
                                        history = uiState.browserHistory,
                                        showTabSwitcher = uiState.showTabSwitcher,
                                        showHistoryDialog = uiState.showHistoryDialog,
                                        onOpenNewTab = { viewModel.openNewBrowserTab(it) },
                                        onSelectTab = { viewModel.selectBrowserTab(it) },
                                        onCloseTab = {
                                            com.talia.app.ui.screens.BrowserWebViewPool.remove(it)
                                            viewModel.closeBrowserTab(it)
                                        },
                                        onUpdateTabUrl = { url, title -> viewModel.updateActiveTabUrl(url, title) },
                                        onUpdateTabLoading = { isLoading, progress -> viewModel.updateActiveTabLoading(isLoading, progress) },
                                        onUpdateTabNavState = { back, fwd -> viewModel.updateActiveTabNavState(back, fwd) },
                                        onToggleTabDesktopMode = { viewModel.toggleActiveTabDesktopMode() },
                                        onSetShowTabSwitcher = { viewModel.setShowTabSwitcher(it) },
                                        onSetShowHistoryDialog = { viewModel.setShowHistoryDialog(it) },
                                        onClearHistory = { viewModel.clearBrowserHistory() },
                                        isBrowserFullscreenVideo = uiState.isBrowserFullscreenVideo,
                                        onSetBrowserFullscreenVideo = { viewModel.setBrowserFullscreenVideo(it) }
                                    )
                                }
                                TaliaTab.SETTINGS -> {
                                    SettingsScreen(
                                        isDefaultDialer = uiState.isDefaultDialer,
                                        isDefaultSms = uiState.isDefaultSms,
                                        onRequestDefaultDialer = {
                                            TelecomHelper.createRequestDefaultDialerIntent(context)?.let { context.startActivity(it) }
                                        },
                                        onRequestDefaultSms = {
                                            TelecomHelper.createRequestDefaultSmsIntent(context)?.let { context.startActivity(it) }
                                        },
                                        onPermissionsUpdated = { viewModel.loadAllData(forceRefresh = true) },
                                        preventOverlayApps = uiState.preventOverlayApps,
                                        onTogglePreventOverlayApps = { viewModel.setPreventOverlayApps(it) },
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                                else -> {
                                    CallsScreen(
                                        callLogs = uiState.callLogs,
                                        contacts = uiState.contacts,
                                        filter = uiState.callFilter,
                                        onFilterChange = { viewModel.setCallFilter(it) },
                                        onDeleteCall = { viewModel.deleteCallLog(it) },
                                        onClearAll = { viewModel.clearAllCallLogs() },
                                        onClearMissedCalls = { viewModel.clearMissedCallLogs() },
                                        onMarkMissedSeen = { viewModel.markMissedCallsAsSeen() },
                                        onStartSms = { number, name -> viewModel.startChatWithNumber(number, name) },
                                        onOpenContacts = { viewModel.selectTab(TaliaTab.CONTACTS) },
                                        onStartCall = { number, name -> viewModel.startCall(number = number, name = name) },
                                        onStartCallWithSim = { number, name, sim -> viewModel.startCall(number = number, name = name, simCard = sim) },
                                        onWhatsAppCall = { number, name -> viewModel.initiateWhatsAppCall(context, number, name) },
                                        onOpenSettings = { viewModel.selectTab(TaliaTab.SETTINGS) },
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                            }
                            }
                                }
                            }
                        }
                        }
                        if (showBottomBar) {
                            TaliaBottomBar(
                                currentTab = uiState.currentTab,
                                missedCalls = uiState.unseenMissedCallsCount,
                                unreadSms = unreadSmsCount,
                                onSelect = { viewModel.selectTab(it) }
                            )
                        }
                    }
            }
        }

        // The phone's file picker, for upload buttons on web pages
        InAppPickerOverlay()

        // App Alerts Drawer Overlay (full screen overlay)
        AppAlertsDrawerOverlay(
            isOpen = uiState.isAppAlertsDrawerOpen,
            onCloseDrawer = { viewModel.setAppAlertsDrawerOpen(false) },
            notifications = uiState.deviceNotifications,
            hasNotificationAccess = uiState.hasNotificationAccess,
            onRequestNotificationAccess = {
                TaliaNotificationListenerService.openNotificationSettings(context)
            },
            onDismissNotification = { viewModel.dismissNotification(it) },
            onClearAllNotifications = { viewModel.clearAllNotifications() },
            onAddSampleAlerts = { viewModel.addSampleCommunicationAlerts() },
            onSimulateAlert = { viewModel.simulateIncomingAlert(it) },
            onOpenAppDetailsSettings = { TaliaNotificationListenerService.openAppDetailsSettings(context) },
            onSimulateSms = { viewModel.simulateIncomingSms() },
            incomingWhatsAppCall = uiState.incomingWhatsAppCall,
            onAcceptWhatsAppCall = { viewModel.acceptWhatsAppCall(it) },
            onDeclineWhatsAppCall = { viewModel.declineWhatsAppCall() },
            shape = RoundedCornerShape(0.dp),
            modifier = Modifier
                .fillMaxSize()
                .zIndex(25f)
        )



        // Top In-App Notification Popup Overlay (Call banner & SMS banner)
        InAppNotificationOverlay(
            incomingSms = uiState.incomingSmsPopup,
            incomingCall = uiState.incomingCallPopup,
            onMarkSmsRead = { viewModel.markSmsPopupAsRead(it) },
            onReplySms = { viewModel.replySmsPopup(it) },
            onDismissSms = { viewModel.dismissSmsPopup() },
            onAcceptCall = { viewModel.acceptCallPopup(it) },
            onDeclineCall = { viewModel.declineCallPopup(it) },
            onDismissCall = { viewModel.dismissIncomingCallPopup() },
            onExpandCall = { viewModel.openFullScreenIncomingCall(it.callerNumber, it.callerName) },
            modifier = Modifier
                .align(Alignment.TopCenter)
                .zIndex(30f)
        )

        // New Chat Dialog
        if (uiState.showNewChatDialog) {
            NewChatDialog(
                contacts = uiState.contacts,
                onDismiss = { viewModel.setShowNewChatDialog(false) },
                onStartChat = { number, name ->
                    viewModel.startChatWithNumber(number, name)
                }
            )
        }

        // In-App Floating PiP WhatsApp Call Overlay
        WhatsAppCallFloatingOverlay(
            session = uiState.activeInAppWhatsAppCall,
            durationSecondsFlow = viewModel.whatsAppCallDuration,
            onEndCall = { viewModel.endInAppWhatsAppCall() },
            modifier = Modifier.zIndex(35f)
        )


    }
}
