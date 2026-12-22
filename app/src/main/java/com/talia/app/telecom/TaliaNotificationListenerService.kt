package com.talia.app.telecom

import android.app.ActivityOptions
import android.app.Notification
import android.app.PendingIntent
import android.os.Build
import android.os.Handler
import android.os.Looper
import java.util.concurrent.ConcurrentHashMap
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import androidx.core.app.NotificationManagerCompat
import com.talia.app.data.models.DeviceNotification
import com.talia.app.data.models.NotificationActionInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class TaliaNotificationListenerService : NotificationListenerService() {

    companion object {
        private var instance: TaliaNotificationListenerService? = null

        /** Application context, kept so a button press can still be sent after the listener was rebound. */
        @Volatile private var appContext: Context? = null

        /**
         * The last-seen copy of every active notification. The buttons' PendingIntents live in here, so
         * a press still works when asking the system for the active list fails (listener rebinding,
         * Doze, the app updating the notification a moment earlier).
         */
        private val sbnCache = ConcurrentHashMap<String, StatusBarNotification>()

        /** When each notification was first seen. Updates (download progress, call state) must not re-order or re-key the list. */
        private val firstSeen = ConcurrentHashMap<String, Long>()

        /**
         * One place that fires a notification's PendingIntent. On Android 14+ the sender has to opt in
         * to starting an activity from it, which is what made call buttons (Answer / Decline) silently
         * do nothing in some states.
         */
        private fun sendPending(pi: PendingIntent, fillIn: Intent? = null): Boolean {
            return try {
                val ctx = appContext
                when {
                    ctx != null && Build.VERSION.SDK_INT >= 34 -> {
                        val options = ActivityOptions.makeBasic().apply {
                            setPendingIntentBackgroundActivityStartMode(ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED)
                        }
                        pi.send(ctx, 0, fillIn, null, null, null, options.toBundle())
                    }
                    ctx != null -> pi.send(ctx, 0, fillIn)
                    else -> pi.send()
                }
                true
            } catch (e: PendingIntent.CanceledException) {
                Log.w("NotificationListener", "Notification action was cancelled by its app", e)
                false
            } catch (e: Exception) {
                Log.w("NotificationListener", "Couldn't send notification action", e)
                false
            }
        }

        private val WHATSAPP_PACKAGES = setOf("com.whatsapp", "com.whatsapp.w4b")

        /** Matches the "hang up" action title of WhatsApp's ongoing-call notification (a few languages). */
        private val HANG_UP_TITLE = Regex(
            "(?i)hang\\s?up|end\\s?call|\\bend\\b|decline|leave|colgar|terminar|finalizar|raccrocher|auflegen|beenden|desligar|encerrar|завершить|إنهاء"
        )

        /** Live state of WhatsApp's ongoing/outgoing call notification, or null if there is none. */
        data class WhatsAppCallInfo(
            val key: String,
            val isConnected: Boolean,
            val connectedSinceMs: Long?
        )

        private val _whatsAppCall = MutableStateFlow<WhatsAppCallInfo?>(null)
        val whatsAppCall: StateFlow<WhatsAppCallInfo?> = _whatsAppCall.asStateFlow()

        private fun findWhatsAppCallNotification(active: Array<StatusBarNotification>?): StatusBarNotification? {
            if (active == null) return null
            return active.firstOrNull { sbn ->
                sbn.packageName in WHATSAPP_PACKAGES &&
                    (sbn.notification.category == Notification.CATEGORY_CALL ||
                        (sbn.notification.flags and Notification.FLAG_ONGOING_EVENT != 0 &&
                            sbn.notification.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER)))
            }
        }

        /**
         * Presses the "hang up" action on WhatsApp's own call notification.
         * Returns false if the notification or a recognisable hang-up action can't be found.
         */
        fun hangUpWhatsAppCall(): Boolean {
            return try {
                val sbn = findWhatsAppCallNotification(instance?.activeNotifications) ?: return false
                val actions = sbn.notification.actions ?: return false
                val action = actions.firstOrNull { HANG_UP_TITLE.containsMatchIn(it.title ?: "") }
                    ?: actions.singleOrNull()
                    ?: return false
                sendPending(action.actionIntent ?: return false)
            } catch (e: Exception) {
                Log.w("NotificationListener", "Couldn't press WhatsApp hang-up action", e)
                false
            }
        }

        private val _notificationsFlow = MutableStateFlow<List<DeviceNotification>>(emptyList())
        val notificationsFlow: StateFlow<List<DeviceNotification>> = _notificationsFlow.asStateFlow()

        fun isNotificationAccessGranted(context: Context): Boolean {
            val enabledListeners = NotificationManagerCompat.getEnabledListenerPackages(context)
            return enabledListeners.contains(context.packageName)
        }

        fun tryRebind(context: Context) {
            if (isNotificationAccessGranted(context)) {
                if (instance == null) {
                    try {
                        requestRebind(ComponentName(context, TaliaNotificationListenerService::class.java))
                    } catch (e: Exception) {
                        Log.d("NotificationListener", "requestRebind error: ${e.message}")
                    }
                } else {
                    instance?.syncActiveNotifications()
                }
            }
        }

        fun openNotificationSettings(context: Context) {
            val intent = Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }

        fun openAppDetailsSettings(context: Context) {
            try {
                val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                    data = android.net.Uri.fromParts("package", context.packageName, null)
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                context.startActivity(intent)
            } catch (e: Exception) {
                Log.e("NotificationListener", "Error opening app details settings", e)
            }
        }

        fun addSampleCommunicationAlerts() {
            val now = System.currentTimeMillis()
            val samples = listOf(
                DeviceNotification(
                    key = "sample_wa_1",
                    packageName = "com.whatsapp",
                    appName = "WhatsApp",
                    title = "Alex Vance (WhatsApp)",
                    text = "Hey! Let me know when you get the call details for tomorrow's meeting.",
                    postTime = now - 1000 * 60 * 2,
                    isClearable = true
                ),
                DeviceNotification(
                    key = "sample_gmail_1",
                    packageName = "com.google.android.gm",
                    appName = "Gmail",
                    title = "Google Cloud Team",
                    text = "Security alert: New deployment completed on Europe-West2 cluster.",
                    postTime = now - 1000 * 60 * 12,
                    isClearable = true
                ),
                DeviceNotification(
                    key = "sample_ig_1",
                    packageName = "com.instagram.android",
                    appName = "Instagram",
                    title = "Instagram • Direct",
                    text = "sarah_design sent you a message: Check out the new wireframe layout!",
                    postTime = now - 1000 * 60 * 25,
                    isClearable = true
                ),
                DeviceNotification(
                    key = "sample_wa_2",
                    packageName = "com.whatsapp",
                    appName = "WhatsApp",
                    title = "Carlos Ruiz (WhatsApp)",
                    text = "The audio mute and speaker functions are verified and working great.",
                    postTime = now - 1000 * 60 * 45,
                    isClearable = true
                ),
                DeviceNotification(
                    key = "sample_gmail_2",
                    packageName = "com.google.android.gm",
                    appName = "Gmail",
                    title = "GitHub Notifications",
                    text = "[PR #142] Merged: Enhanced notification scrolling & filter chips support.",
                    postTime = now - 1000 * 60 * 90,
                    isClearable = true
                ),
                DeviceNotification(
                    key = "sample_ig_2",
                    packageName = "com.instagram.android",
                    appName = "Instagram",
                    title = "Instagram Activity",
                    text = "alex_photography and 14 others liked your recent photo post.",
                    postTime = now - 1000 * 60 * 120,
                    isClearable = true
                ),
                DeviceNotification(
                    key = "sample_tg_1",
                    packageName = "org.telegram.messenger",
                    appName = "Telegram",
                    title = "Android Developers Community",
                    text = "Jetpack Compose: Best practices for LazyColumn scroll performance in 2026.",
                    postTime = now - 1000 * 60 * 180,
                    isClearable = true
                ),
                DeviceNotification(
                    key = "sample_wa_3",
                    packageName = "com.whatsapp",
                    appName = "WhatsApp",
                    title = "Dev Sprint Group",
                    text = "Reminder: Team standup scheduled at 10:00 AM UTC tomorrow.",
                    postTime = now - 1000 * 60 * 240,
                    isClearable = true
                ),
                DeviceNotification(
                    key = "sample_slack_1",
                    packageName = "com.Slack",
                    appName = "Slack",
                    title = "#announcements",
                    text = "Sprint 14 code freeze scheduled for Friday 5 PM.",
                    postTime = now - 1000 * 60 * 360,
                    isClearable = true
                )
            )
            val current = _notificationsFlow.value.filter { !it.key.startsWith("sample_") }
            _notificationsFlow.value = (samples + current)
                .distinctBy { "${it.packageName}::${it.title.trim()}::${it.text.trim()}" }
                .sortedByDescending { it.postTime }
        }

        fun simulateIncomingAlert(appName: String) {
            val now = System.currentTimeMillis()
            val notif = when (appName.lowercase()) {
                "whatsapp" -> DeviceNotification(
                    key = "sim_wa_$now",
                    packageName = "com.whatsapp",
                    appName = "WhatsApp",
                    title = "Liam Smith (WhatsApp)",
                    text = "Did you receive the ongoing call test just now?",
                    postTime = now,
                    isClearable = true
                )
                "gmail" -> DeviceNotification(
                    key = "sim_gm_$now",
                    packageName = "com.google.android.gm",
                    appName = "Gmail",
                    title = "Support Team (Gmail)",
                    text = "Ticket #4092: Your request has been successfully updated.",
                    postTime = now,
                    isClearable = true
                )
                "instagram" -> DeviceNotification(
                    key = "sim_ig_$now",
                    packageName = "com.instagram.android",
                    appName = "Instagram",
                    title = "Instagram Notification",
                    text = "elena.k liked your recent photo and commented on your story.",
                    postTime = now,
                    isClearable = true
                )
                "telegram" -> DeviceNotification(
                    key = "sim_tg_$now",
                    packageName = "org.telegram.messenger",
                    appName = "Telegram",
                    title = "Tech Channel",
                    text = "New security patch update available for download.",
                    postTime = now,
                    isClearable = true
                )
                else -> DeviceNotification(
                    key = "sim_alert_$now",
                    packageName = "com.whatsapp",
                    appName = "WhatsApp",
                    title = "New Incoming Alert",
                    text = "Sample message received from contact.",
                    postTime = now,
                    isClearable = true
                )
            }
            _notificationsFlow.value = (listOf(notif) + _notificationsFlow.value)
                .distinctBy { "${it.packageName}::${it.title.trim()}::${it.text.trim()}" }
                .sortedByDescending { it.postTime }
        }

        private fun findActive(key: String): StatusBarNotification? {
            val live = try {
                instance?.activeNotifications?.firstOrNull { it.key == key }
            } catch (_: Exception) {
                null
            }
            return live ?: sbnCache[key]
        }

        /** Opens the app the notification belongs to, exactly as tapping it in the system shade would. */
        fun openNotification(key: String): Boolean {
            return try {
                val sbn = findActive(key) ?: return false
                val pi = sbn.notification.contentIntent ?: return false
                if (!sendPending(pi)) return false
                if (sbn.notification.flags and Notification.FLAG_AUTO_CANCEL != 0) {
                    instance?.cancelNotification(key)
                }
                true
            } catch (e: Exception) {
                Log.w("NotificationListener", "Couldn't open notification", e)
                false
            }
        }

        /** Presses one of the notification's own buttons (Dismiss, Snooze, Mark as read, ...). */
        fun performAction(key: String, actionIndex: Int): Boolean {
            return try {
                val sbn = findActive(key) ?: return false
                val action = sbn.notification.actions?.getOrNull(actionIndex) ?: return false
                sendPending(action.actionIntent ?: return false)
            } catch (e: Exception) {
                Log.w("NotificationListener", "Couldn't run notification action", e)
                false
            }
        }

        /** Sends [text] through the notification's inline-reply action. */
        fun sendReply(context: Context, key: String, actionIndex: Int, text: String): Boolean {
            return try {
                val sbn = findActive(key) ?: return false
                val action = sbn.notification.actions?.getOrNull(actionIndex) ?: return false
                val inputs = action.remoteInputs ?: return false
                val fill = Intent().addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
                val results = android.os.Bundle()
                inputs.forEach { results.putCharSequence(it.resultKey, text) }
                android.app.RemoteInput.addResultsToIntent(inputs, fill, results)
                if (android.os.Build.VERSION.SDK_INT >= 28) {
                    android.app.RemoteInput.setResultsSource(fill, android.app.RemoteInput.SOURCE_FREE_FORM_INPUT)
                }
                sendPending(action.actionIntent ?: return false, fill)
            } catch (e: Exception) {
                Log.w("NotificationListener", "Couldn't send reply", e)
                false
            }
        }

        fun dismissNotification(key: String) {
            try {
                instance?.cancelNotification(key)
            } catch (e: Exception) {
                Log.e("NotificationListener", "Error cancelling notification $key", e)
            }
            sbnCache.remove(key)
            _notificationsFlow.value = _notificationsFlow.value.filter { it.key != key }
        }

        fun clearAll() {
            try {
                instance?.cancelAllNotifications()
            } catch (e: Exception) {
                Log.e("NotificationListener", "Error cancelling all notifications", e)
            }
            // Only what can really be cleared goes away. Ongoing items (calls, downloads, music) stay, as in
            // the system shade, instead of vanishing here and reappearing on the next refresh.
            val kept = _notificationsFlow.value.filter { !it.isClearable }
            sbnCache.keys.retainAll(kept.map { it.key }.toSet())
            _notificationsFlow.value = kept
        }
    }

    private val syncHandler = Handler(Looper.getMainLooper())
    private val syncRunnable = Runnable { syncActiveNotifications() }

    /** A burst of updates (a download posting progress) becomes one refresh instead of dozens. */
    private fun scheduleSync() {
        syncHandler.removeCallbacks(syncRunnable)
        syncHandler.postDelayed(syncRunnable, 120L)
    }

    override fun onListenerConnected() {
        super.onListenerConnected()
        instance = this
        appContext = applicationContext
        syncActiveNotifications()
    }

    override fun onListenerDisconnected() {
        super.onListenerDisconnected()
        if (instance == this) {
            instance = null
        }
    }

    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        super.onNotificationPosted(sbn)
        sbn?.let {
            sbnCache[it.key] = it
            scheduleSync()
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification?) {
        super.onNotificationRemoved(sbn)
        sbn?.let {
            sbnCache.remove(it.key)
            firstSeen.remove(it.key)
            scheduleSync()
        }
    }

    private fun syncActiveNotifications() {
        try {
            val active = activeNotifications ?: return
            active.forEach { sbnCache[it.key] = it }
            val activeKeys = active.map { it.key }.toSet()
            sbnCache.keys.retainAll(activeKeys)
            firstSeen.keys.retainAll(activeKeys)

            // Track WhatsApp's call notification (used by the in-app call controller)
            val callSbn = findWhatsAppCallNotification(active)
            _whatsAppCall.value = callSbn?.let {
                val chrono = it.notification.extras.getBoolean(Notification.EXTRA_SHOW_CHRONOMETER)
                WhatsAppCallInfo(
                    key = it.key,
                    isConnected = chrono,
                    connectedSinceMs = if (chrono) it.notification.`when` else null
                )
            }

            val pm = applicationContext.packageManager
            val myPackage = applicationContext.packageName

            val list = mutableListOf<DeviceNotification>()
            for (sbn in active) {
                val pkg = sbn.packageName

                // Skip notifications generated by this app itself
                if (pkg == myPackage) continue

                val extras = sbn.notification.extras
                val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
                val text = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString()
                    ?: extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
                    ?: ""

                // Skip completely empty notification stubs
                if (title.isBlank() && text.isBlank()) continue

                // Group summaries ("3 new messages") only repeat the real per-chat notifications
                if (sbn.notification.flags and Notification.FLAG_GROUP_SUMMARY != 0 &&
                    active.any {
                        it !== sbn && it.packageName == pkg && it.groupKey == sbn.groupKey &&
                            it.notification.flags and Notification.FLAG_GROUP_SUMMARY == 0
                    }
                ) continue

                val appName = try {
                    val appInfo = pm.getApplicationInfo(sbn.packageName, 0)
                    pm.getApplicationLabel(appInfo).toString()
                } catch (_: Exception) {
                    sbn.packageName
                }

                val notif = sbn.notification
                val big = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString()
                    ?.takeIf { it.isNotBlank() && it != text }
                val inboxLines = extras.getCharSequenceArray(Notification.EXTRA_TEXT_LINES)
                    ?.map { it.toString() }.orEmpty()
                val style = try {
                    androidx.core.app.NotificationCompat.MessagingStyle.extractMessagingStyleFromNotification(notif)
                } catch (_: Exception) {
                    null
                }
                val chatLines = try {
                    style?.messages?.takeLast(6)?.map { m ->
                        val who = m.person?.name?.toString().orEmpty()
                        if (who.isBlank()) "${m.text}" else "$who: ${m.text}"
                    }.orEmpty()
                } catch (_: Exception) {
                    emptyList()
                }

                // The sender, exactly as the chat app knows them: the person who wrote the latest message
                // (a 1:1 chat is titled with them; a group keeps its own name and shows "Sender: message")
                var shownTitle = title
                var shownText = text
                val lastMsg = style?.messages?.lastOrNull()
                if (style != null && lastMsg != null) {
                    val lastSender = lastMsg.person?.name?.toString()?.takeIf { it.isNotBlank() }
                    val lastBody = lastMsg.text?.toString().orEmpty()
                    if (style.isGroupConversation) {
                        shownTitle = style.conversationTitle?.toString()?.takeIf { it.isNotBlank() } ?: title
                        if (lastBody.isNotBlank()) shownText = if (lastSender != null) "$lastSender: $lastBody" else lastBody
                    } else {
                        shownTitle = lastSender ?: title
                        if (lastBody.isNotBlank()) shownText = lastBody
                    }
                }
                // A bare phone number as the sender becomes the saved contact's name
                if (shownTitle.count { it.isDigit() } >= 5 && shownTitle.all { it.isDigit() || it in "+ ()-." }) {
                    TaliaNotificationHelper.resolveContactNameQuick(applicationContext, shownTitle)?.let { shownTitle = it }
                }
                val actionInfos = notif.actions.orEmpty().mapIndexedNotNull { i, a ->
                    if (a.actionIntent == null) return@mapIndexedNotNull null
                    val input = a.remoteInputs?.firstOrNull { it.allowFreeFormInput }
                    NotificationActionInfo(
                        index = i,
                        title = a.title?.toString().orEmpty().ifBlank { if (input != null) "Reply" else "Action" },
                        acceptsReply = input != null,
                        replyHint = input?.label?.toString()
                    )
                }
                val progressMax = extras.getInt(Notification.EXTRA_PROGRESS_MAX, 0)

                list.add(
                    DeviceNotification(
                        key = sbn.key,
                        packageName = sbn.packageName,
                        appName = appName,
                        title = shownTitle.ifBlank { appName },
                        text = shownText,
                        // First-seen time, so an update never re-orders the list under the user's finger
                        postTime = firstSeen.getOrPut(sbn.key) { sbn.postTime },
                        isClearable = sbn.isClearable,
                        bigText = big,
                        lines = if (chatLines.isNotEmpty()) chatLines else inboxLines,
                        category = notif.category,
                        actions = actionInfos,
                        progress = if (progressMax > 0) extras.getInt(Notification.EXTRA_PROGRESS, 0) else -1,
                        progressMax = progressMax,
                        progressIndeterminate = extras.getBoolean(Notification.EXTRA_PROGRESS_INDETERMINATE, false),
                        isOngoing = notif.flags and Notification.FLAG_ONGOING_EVENT != 0,
                        canOpen = notif.contentIntent != null
                    )
                )
            }
            val deduplicated = list
                .distinctBy { "${it.packageName}::${it.title.trim()}::${it.text.trim()}" }
                .sortedByDescending { it.postTime }
            _notificationsFlow.value = deduplicated
        } catch (e: Exception) {
            Log.e("NotificationListener", "Error syncing active notifications", e)
        }
    }
}
