package com.talia.app.ui.components

import android.app.Activity
import android.app.NotificationManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.material.icons.filled.DoNotDisturbOn
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.ui.text.style.TextOverflow
import kotlinx.coroutines.delay
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BrightnessHigh
import androidx.compose.material.icons.filled.BrightnessLow
import androidx.compose.material.icons.filled.BrightnessMedium
import androidx.compose.material.icons.filled.FlashlightOff
import androidx.compose.material.icons.filled.FlashlightOn
import androidx.compose.material.icons.filled.NetworkCell
import androidx.compose.material.icons.filled.SimCard
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize

/**
 * Process-wide persistent Torch controller that keeps the flashlight ON across
 * App Alerts drawer open/close, screen navigation, and screen-off states until
 * the user explicitly turns the flashlight OFF.
 */
object PersistentTorchController {
    private val _isTorchOn = MutableStateFlow(false)
    val isTorchOn: StateFlow<Boolean> = _isTorchOn.asStateFlow()

    @Volatile
    private var userRequestedOn: Boolean = false

    @Volatile
    private var initialized: Boolean = false

    private var appContext: Context? = null
    private var cameraManager: CameraManager? = null
    private var torchCameraId: String? = null
    private var wakeLock: PowerManager.WakeLock? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    fun ensureInitialized(context: Context) {
        if (initialized) return
        synchronized(this) {
            if (initialized) return
            val app = context.applicationContext
            appContext = app
            val cm = app.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
            cameraManager = cm
            torchCameraId = try {
                cm?.cameraIdList?.firstOrNull { id ->
                    val chars = cm.getCameraCharacteristics(id)
                    chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                }
            } catch (_: Exception) {
                null
            }

            try {
                cm?.registerTorchCallback(
                    object : CameraManager.TorchCallback() {
                        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
                            if (cameraId == torchCameraId) {
                                if (userRequestedOn && !enabled) {
                                    // Re-assert torch if system turned it off (e.g., on screen lock/off)
                                    mainHandler.postDelayed({
                                        if (userRequestedOn) {
                                            try {
                                                cm.setTorchMode(cameraId, true)
                                            } catch (_: Exception) {}
                                        }
                                    }, 60L)
                                } else {
                                    _isTorchOn.value = userRequestedOn || enabled
                                }
                            }
                        }
                    },
                    mainHandler
                )
            } catch (_: Exception) {}

            try {
                val filter = IntentFilter().apply {
                    addAction(Intent.ACTION_SCREEN_OFF)
                    addAction(Intent.ACTION_SCREEN_ON)
                    addAction(Intent.ACTION_USER_PRESENT)
                }
                val receiver = object : BroadcastReceiver() {
                    override fun onReceive(ctx: Context?, intent: Intent?) {
                        if (userRequestedOn) {
                            reassertTorch()
                            mainHandler.postDelayed({ if (userRequestedOn) reassertTorch() }, 150L)
                            mainHandler.postDelayed({ if (userRequestedOn) reassertTorch() }, 400L)
                        }
                    }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    app.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
                } else {
                    app.registerReceiver(receiver, filter)
                }
            } catch (_: Exception) {}

            initialized = true
        }
    }

    private fun reassertTorch() {
        val cm = cameraManager ?: return
        val camId = torchCameraId ?: return
        try {
            cm.setTorchMode(camId, true)
        } catch (_: Exception) {}
    }

    private fun updateWakeLock(enable: Boolean) {
        val app = appContext ?: return
        try {
            if (enable) {
                if (wakeLock == null) {
                    val pm = app.getSystemService(Context.POWER_SERVICE) as? PowerManager
                    wakeLock = pm?.newWakeLock(
                        PowerManager.PARTIAL_WAKE_LOCK,
                        "talia:PersistentTorchWakeLock"
                    )?.apply {
                        setReferenceCounted(false)
                    }
                }
                if (wakeLock?.isHeld == false) {
                    wakeLock?.acquire()
                }
            } else {
                if (wakeLock?.isHeld == true) {
                    wakeLock?.release()
                }
            }
        } catch (_: Exception) {}
    }

    fun toggleTorch(context: Context) {
        ensureInitialized(context)
        val nextState = !userRequestedOn
        userRequestedOn = nextState
        _isTorchOn.value = nextState
        updateWakeLock(nextState)

        val cm = cameraManager
        val camId = torchCameraId
        if (cm != null && camId != null) {
            try {
                cm.setTorchMode(camId, nextState)
            } catch (_: Exception) {}
        }
    }
}

@Composable
fun QuickTogglesPanel(
    modifier: Modifier = Modifier,
    expanded: Boolean = false,
    onExpandedChange: (Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    val activity = context as? Activity

    // 1. Persistent Torch State (stays ON across navigation & screen off until explicitly toggled off)
    LaunchedEffect(Unit) {
        PersistentTorchController.ensureInitialized(context)
    }
    val isTorchOn by PersistentTorchController.isTorchOn.collectAsState()

    fun toggleTorch() {
        PersistentTorchController.toggleTorch(context)
    }

    // 2. Wi-Fi State
    var isWifiEnabled by remember {
        val wifiMgr = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
        mutableStateOf(wifiMgr?.isWifiEnabled ?: false)
    }

    fun openWifiSettings() {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Intent(Settings.Panel.ACTION_WIFI)
        } else {
            Intent(Settings.ACTION_WIFI_SETTINGS)
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
            context.startActivity(Intent(Settings.ACTION_WIFI_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    // 3. Mobile Data State
    var isDataConnected by remember {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val net = cm?.activeNetwork
        val caps = cm?.getNetworkCapabilities(net)
        mutableStateOf(caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true)
    }

    fun openDataSettings() {
        val intent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            Intent(Settings.Panel.ACTION_INTERNET_CONNECTIVITY)
        } else {
            Intent(Settings.ACTION_DATA_ROAMING_SETTINGS)
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            context.startActivity(intent)
        } catch (_: Exception) {
            context.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    // 5. SIM Toolkit Launch
    fun openSimToolkit() {
        val pm = context.packageManager
        val intent = pm.getLaunchIntentForPackage("com.android.stk")
            ?: pm.getLaunchIntentForPackage("com.android.stk2")
            ?: Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage("com.android.stk")
        try {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
        } catch (_: Exception) {
            try {
                val stkIntent = Intent("android.intent.action.MAIN")
                stkIntent.setClassName("com.android.stk", "com.android.stk.StkLauncherActivity")
                stkIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                context.startActivity(stkIntent)
            } catch (_: Exception) {
                try {
                    context.startActivity(Intent(Settings.ACTION_NETWORK_OPERATOR_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (_: Exception) {}
            }
        }
    }

    // 6. Brightness State (System-wide)
    var brightnessLevel by remember {
        val currentSys = try {
            Settings.System.getInt(context.contentResolver, Settings.System.SCREEN_BRIGHTNESS) / 255f
        } catch (_: Exception) {
            0.65f
        }
        mutableFloatStateOf(currentSys.coerceIn(0.05f, 1.0f))
    }

    var askedWriteSettings by remember { mutableStateOf(false) }

    fun updateBrightness(level: Float) {
        val clamped = level.coerceIn(0.05f, 1.0f)
        brightnessLevel = clamped
        
        // 1. Update current window (instant feedback)
        activity?.let { act ->
            val layoutParams = act.window.attributes
            layoutParams.screenBrightness = clamped
            act.window.attributes = layoutParams
        }

        // 2. Update system settings if permitted
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            if (Settings.System.canWrite(context)) {
                try {
                    Settings.System.putInt(
                        context.contentResolver,
                        Settings.System.SCREEN_BRIGHTNESS,
                        (clamped * 255).toInt()
                    )
                } catch (_: Exception) {}
            } else if (!askedWriteSettings) {
                // Request permission if not granted (once per panel, not on every drag event)
                askedWriteSettings = true
                try {
                    val intent = Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS).apply {
                        data = Uri.parse("package:${context.packageName}")
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    context.startActivity(intent)
                } catch (_: Exception) {}
            }
        } else {
            try {
                Settings.System.putInt(
                    context.contentResolver,
                    Settings.System.SCREEN_BRIGHTNESS,
                    (clamped * 255).toInt()
                )
            } catch (_: Exception) {}
        }
    }

    // 7. Do Not Disturb and expand state
    var isDndOn by remember { mutableStateOf(readDndOn(context)) }
    var internetSubtitle by remember { mutableStateOf(readInternetLabel(context)) }
    val tilesExpanded = expanded

    // Keep the tiles in sync with the real system state while the shade is open
    LaunchedEffect(Unit) {
        while (true) {
            delay(1500L)
            isDndOn = readDndOn(context)
            internetSubtitle = readInternetLabel(context)
            val wifiMgr = context.applicationContext.getSystemService(Context.WIFI_SERVICE) as? WifiManager
            isWifiEnabled = wifiMgr?.isWifiEnabled ?: isWifiEnabled
            try {
            } catch (_: Exception) {}
        }
    }

    fun toggleDnd() {
        val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
        if (nm == null) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !nm.isNotificationPolicyAccessGranted) {
            try {
                context.startActivity(
                    Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
            } catch (_: Exception) {}
            return
        }
        try {
            nm.setInterruptionFilter(
                if (isDndOn) NotificationManager.INTERRUPTION_FILTER_ALL
                else NotificationManager.INTERRUPTION_FILTER_PRIORITY
            )
            isDndOn = !isDndOn
        } catch (_: Exception) {}
    }

            // Shade layout (Android quick settings look)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .testTag("quick_toggles_card")
    ) {
        // Brightness: a single rounded bar you can tap or drag. Only when the shade is extended.
        AnimatedVisibility(visible = tilesExpanded) {
            Column {
                BrightnessBar(
                    level = ((brightnessLevel - 0.05f) / 0.95f).coerceIn(0f, 1f),
                    onLevelChange = { fraction -> updateBrightness(0.05f + fraction * 0.95f) }
                )
                Spacer(modifier = Modifier.height(12.dp))
            }
        }

        // Tiles: Internet (network), SIM tool, Flashlight, Do Not Disturb
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ShadeTile(
                icon = if (isWifiEnabled) Icons.Filled.Wifi else Icons.Filled.NetworkCell,
                title = "Internet",
                subtitle = internetSubtitle,
                active = isWifiEnabled || isDataConnected,
                showChevron = true,
                onClick = { openDataSettings() },
                testTag = "toggle_internet",
                modifier = Modifier.weight(1f)
            )
            ShadeTile(
                icon = Icons.Filled.SimCard,
                title = "SIM tool",
                subtitle = "Open",
                active = false,
                onClick = { openSimToolkit() },
                testTag = "toggle_sim_toolkit",
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            ShadeTile(
                icon = if (isTorchOn) Icons.Filled.FlashlightOn else Icons.Filled.FlashlightOff,
                title = "Flashlight",
                subtitle = if (isTorchOn) "On" else "Off",
                active = isTorchOn,
                onClick = { toggleTorch() },
                testTag = "toggle_torch",
                modifier = Modifier.weight(1f)
            )
            ShadeTile(
                icon = Icons.Filled.DoNotDisturbOn,
                title = "Do Not Disturb",
                subtitle = if (isDndOn) "On" else "Off",
                active = isDndOn,
                onClick = { toggleDnd() },
                testTag = "toggle_dnd",
                modifier = Modifier.weight(1f)
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = if (tilesExpanded) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore,
                contentDescription = if (tilesExpanded) "Show fewer tiles" else "Show more tiles",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .clickable { onExpandedChange(!tilesExpanded) }
                    .padding(6.dp)
                    .testTag("toggle_more_tiles")
            )
        }
    }
}

@Composable
private fun BrightnessBar(
    level: Float,
    onLevelChange: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(52.dp)
            .clip(CircleShape)
            .background(colors.surfaceContainer)
            .pointerInput(Unit) {
                detectTapGestures { offset -> onLevelChange((offset.x / size.width).coerceIn(0f, 1f)) }
            }
            .pointerInput(Unit) {
                detectHorizontalDragGestures { change, _ ->
                    change.consume()
                    onLevelChange((change.position.x / size.width).coerceIn(0f, 1f))
                }
            }
            .testTag("brightness_slider")
    ) {
        // The filled part is the brightness
        Box(
            modifier = Modifier
                .fillMaxHeight()
                .fillMaxWidth(level)
                .background(colors.primary)
        )
        Icon(
            imageVector = when {
                level < 0.35f -> Icons.Filled.BrightnessLow
                level < 0.75f -> Icons.Filled.BrightnessMedium
                else -> Icons.Filled.BrightnessHigh
            },
            contentDescription = "Brightness",
            tint = if (level > 0.14f) colors.onPrimary else colors.onSurfaceVariant,
            modifier = Modifier
                .align(Alignment.CenterStart)
                .padding(start = 18.dp)
                .size(22.dp)
        )
    }
}

@Composable
private fun ShadeTile(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    active: Boolean,
    onClick: () -> Unit,
    testTag: String,
    modifier: Modifier = Modifier,
    showChevron: Boolean = false
) {
    val colors = MaterialTheme.colorScheme
    val container by animateColorAsState(
        targetValue = if (active) colors.primaryContainer else colors.surfaceContainer,
        animationSpec = tween(200),
        label = "shade_tile_container"
    )
    val content = if (active) colors.onPrimaryContainer else colors.onSurface
    val sub = if (active) colors.onPrimaryContainer.copy(alpha = 0.72f) else colors.onSurfaceVariant
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(28.dp),
        color = container,
        modifier = modifier
            .height(64.dp)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 18.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = title,
                tint = content,
                modifier = Modifier.size(22.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    color = content,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!subtitle.isNullOrBlank()) {
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = sub,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

private fun readDndOn(context: Context): Boolean = try {
    val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
    val f = nm?.currentInterruptionFilter ?: NotificationManager.INTERRUPTION_FILTER_ALL
    f != NotificationManager.INTERRUPTION_FILTER_ALL && f != NotificationManager.INTERRUPTION_FILTER_UNKNOWN
} catch (_: Exception) {
    false
}

 catch (_: Exception) {
    false
}

 catch (_: Throwable) {
    false
}

private fun readInternetLabel(context: Context): String = try {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    val caps = cm?.getNetworkCapabilities(cm.activeNetwork)
    when {
        caps?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true -> "Wi-Fi"
        caps?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true -> "Mobile data"
        else -> "Off"
    }
} catch (_: Exception) {
    "Off"
}

