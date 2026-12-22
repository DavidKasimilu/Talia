package com.talia.app.ui.screens

import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Contacts
import androidx.compose.material.icons.filled.DoNotDisturbOn
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Message
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.NotificationsActive
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.talia.app.telecom.TaliaNotificationListenerService
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role

/**
 * Settings: one simple list. Anything that is on or off is a switch.
 * Android does not let an app revoke its own permissions or give up a default-app role, so flipping a
 * switch that is already on opens the matching system screen instead.
 */
@Composable
fun SettingsScreen(
    isDefaultDialer: Boolean,
    isDefaultSms: Boolean,
    onRequestDefaultDialer: () -> Unit,
    onRequestDefaultSms: () -> Unit,
    onPermissionsUpdated: () -> Unit,
    preventOverlayApps: Boolean = true,
    onTogglePreventOverlayApps: (Boolean) -> Unit = {},
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scrollState = rememberScrollState()
    val versionName = remember {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
    }

    // Re-read every permission when coming back from a system settings screen
    var tick by remember { mutableIntStateOf(0) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event -> if (event == Lifecycle.Event.ON_RESUME) tick++ }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val permissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        tick++
        onPermissionsUpdated()
    }

    fun granted(permission: String) =
        ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED

    val hasPhoneGroup = remember(tick) {
        granted(android.Manifest.permission.CALL_PHONE) && granted(android.Manifest.permission.READ_CALL_LOG) &&
            granted(android.Manifest.permission.READ_CONTACTS) && granted(android.Manifest.permission.READ_SMS)
    }
    val hasPostNotif = remember(tick) {
        if (Build.VERSION.SDK_INT >= 33) granted(android.Manifest.permission.POST_NOTIFICATIONS) else true
    }
    val hasOverlay = remember(tick) { Settings.canDrawOverlays(context) }
    val hasNotifAccess = remember(tick) { TaliaNotificationListenerService.isNotificationAccessGranted(context) }
    fun launchSystem(intent: Intent) {
        try {
            context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: Exception) {
        }
    }

    fun openAppDetails() = launchSystem(
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).setData(Uri.parse("package:${context.packageName}"))
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .testTag("settings_screen"),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Text(
            text = "Settings",
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp)
        )

        SettingsGroup("Default apps") {
            ToggleRow(
                icon = Icons.Filled.Call,
                title = "Phone app",
                subtitle = if (isDefaultDialer) "Talia handles your calls" else "Use Talia for calls",
                checked = isDefaultDialer,
                tag = "default_dialer_switch"
            ) { turnOn ->
                if (turnOn) onRequestDefaultDialer() else launchSystem(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
            }
            SettingsDivider()
            ToggleRow(
                icon = Icons.Filled.Message,
                title = "SMS app",
                subtitle = if (isDefaultSms) "Talia handles your messages" else "Use Talia for messages",
                checked = isDefaultSms,
                tag = "default_sms_switch"
            ) { turnOn ->
                if (turnOn) onRequestDefaultSms() else launchSystem(Intent(Settings.ACTION_MANAGE_DEFAULT_APPS_SETTINGS))
            }
        }

        SettingsGroup("Privacy") {
            ToggleRow(
                icon = Icons.Filled.Security,
                title = "Block overlays",
                subtitle = "Stop other apps drawing on top of Talia",
                checked = preventOverlayApps,
                tag = "prevent_overlay_switch"
            ) { onTogglePreventOverlayApps(it) }
        }

        SettingsGroup("Permissions") {
            ToggleRow(
                icon = Icons.Filled.Contacts,
                title = "Calls, contacts & SMS",
                subtitle = if (hasPhoneGroup) "Allowed" else "Needed for calling, history and messages",
                checked = hasPhoneGroup
            ) { turnOn ->
                if (turnOn) {
                    permissionLauncher.launch(
                        arrayOf(
                            android.Manifest.permission.CALL_PHONE,
                            android.Manifest.permission.READ_CALL_LOG,
                            android.Manifest.permission.WRITE_CALL_LOG,
                            android.Manifest.permission.READ_CONTACTS,
                            android.Manifest.permission.READ_SMS,
                            android.Manifest.permission.SEND_SMS
                        )
                    )
                } else openAppDetails()
            }
            SettingsDivider()
            ToggleRow(
                icon = Icons.Filled.Notifications,
                title = "Notifications",
                subtitle = if (hasPostNotif) "Allowed" else "Alerts for calls and messages",
                checked = hasPostNotif
            ) { turnOn ->
                if (turnOn && Build.VERSION.SDK_INT >= 33) {
                    permissionLauncher.launch(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS))
                } else {
                    launchSystem(
                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
                    )
                }
            }
            SettingsDivider()
            ToggleRow(
                icon = Icons.Filled.Layers,
                title = "Show over other apps",
                subtitle = if (hasOverlay) "Allowed" else "Incoming call and message pop-ups",
                checked = hasOverlay
            ) {
                launchSystem(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${context.packageName}")))
            }
            SettingsDivider()
            ToggleRow(
                icon = Icons.Filled.NotificationsActive,
                title = "App alerts",
                subtitle = if (hasNotifAccess) "Reading alerts from WhatsApp, Gmail, Instagram" else "Let Talia show your app alerts",
                checked = hasNotifAccess
            ) { TaliaNotificationListenerService.openNotificationSettings(context) }
            if (!hasNotifAccess) {
                SettingsDivider()
                ActionRow(
                    icon = Icons.Filled.Info,
                    title = "Android blocking it?",
                    subtitle = "Open App info, tap ⋮, then Allow restricted settings"
                ) { TaliaNotificationListenerService.openAppDetailsSettings(context) }
            }
        }

        SettingsGroup("About") {
            ActionRow(
                icon = Icons.Filled.Info,
                title = "Version",
                subtitle = versionName,
                onClick = { openAppDetails() }
            )
        }

        Spacer(Modifier.height(16.dp))
    }


}

@Composable
private fun SettingsGroup(title: String, content: @Composable () -> Unit) {
    Column {
        Text(
            text = title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(start = 8.dp, top = 12.dp, bottom = 6.dp)
        )
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainer,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column { content() }
        }
    }
}

@Composable
private fun SettingsDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(start = 56.dp),
        color = MaterialTheme.colorScheme.outlineVariant
    )
}

@Composable
private fun ToggleRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    checked: Boolean,
    tag: String = "",
    onChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange)
            .defaultMinSize(minHeight = 56.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Spacer(Modifier.width(12.dp))
        Switch(
            checked = checked,
            onCheckedChange = null, // the whole row is the toggle target
            modifier = if (tag.isNotEmpty()) Modifier.testTag(tag) else Modifier
        )
    }
}

@Composable
private fun ActionRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .defaultMinSize(minHeight = 56.dp)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(24.dp))
        Spacer(Modifier.width(16.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}
