package com.talia.app.telecom

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.provider.ContactsContract
import android.telephony.PhoneNumberUtils
import android.telephony.TelephonyManager
import android.telecom.TelecomManager
import android.util.Log
import android.widget.RemoteViews
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.talia.app.MainActivity
import com.talia.app.R
import com.talia.app.data.ContactsRepository
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object TaliaNotificationHelper {
    const val CHANNEL_SMS_ID = "talia_sms_channel_v2"
    const val CHANNEL_SMS_SILENT_ID = "talia_sms_silent_channel"
    const val CHANNEL_CALL_ID = "talia_call_channel_v3"
    const val CHANNEL_CALL_SILENT_ID = "talia_call_channel_silent"
    const val CHANNEL_MISSED_CALL_ID = "talia_missed_call_channel_v1"

    @Volatile
    private var lastSmsSignature: String = ""

    @Volatile
    private var lastSmsNotificationTimeMs: Long = 0L

    @Volatile
    private var lastCallNotificationNumber: String = ""

    @Volatile
    private var lastCallNotificationName: String? = null

    @Volatile
    private var lastCallNotificationTimeMs: Long = 0L

    fun normalizePhoneKey(address: String): String {
        val digits = address.filter { it.isDigit() }
        return if (digits.length >= 7) digits.takeLast(9) else address.trim().lowercase()
    }

    fun getSmsNotificationId(senderNumber: String, fallbackThreadId: Long = 0L): Int {
        val key = normalizePhoneKey(senderNumber)
        val hash = if (key.isNotEmpty()) key.hashCode() else fallbackThreadId.toInt()
        return (hash and 0x7FFFFFFF).coerceAtLeast(1001)
    }

    fun extractInitials(displayName: String?, fallbackNumber: String): String {
        val clean = displayName?.trim().orEmpty()
        if (clean.isNotEmpty() && clean.any { it.isLetter() }) {
            val parts = clean.split(Regex("\\s+")).filter { it.isNotBlank() }
            return if (parts.size >= 2) {
                "${parts[0].first().uppercaseChar()}${parts[1].first().uppercaseChar()}"
            } else {
                parts[0].take(2).uppercase(Locale.getDefault())
            }
        }
        val digits = fallbackNumber.filter { it.isDigit() }
        return if (digits.isNotEmpty()) digits.takeLast(2) else "#"
    }

    fun formatNotificationTime(timestampMs: Long = System.currentTimeMillis()): String {
        return try {
            SimpleDateFormat("h:mm a", Locale.getDefault()).format(Date(timestampMs))
        } catch (_: Exception) {
            "Just now"
        }
    }

    /**
     * Thread-safe deduplication check to ensure the exact same incoming SMS
     * is never notified more than once even if multiple receivers/listeners fire.
     */
    @Synchronized
    fun shouldNotifySms(
        senderNumber: String,
        body: String,
        dedupWindowMs: Long = 15_000L
    ): Boolean {
        val normSender = normalizePhoneKey(senderNumber)
        val normBody = body.trim()
        val signature = "$normSender::$normBody"
        val now = System.currentTimeMillis()
        if (signature == lastSmsSignature && (now - lastSmsNotificationTimeMs) < dedupWindowMs) {
            return false
        }
        lastSmsSignature = signature
        lastSmsNotificationTimeMs = now
        return true
    }

    fun resolveContactNameQuick(context: Context, phoneNumber: String): String? {
        if (phoneNumber.isBlank() || phoneNumber == "Private Number" || phoneNumber == "Unknown Caller") return null
        val trimmed = phoneNumber.trim()
        // Business senders ("MPESA") and short codes are not phone numbers: matching them to a saved
        // contact could only ever give the wrong name
        if (trimmed.any { it.isLetter() }) return null
        if (trimmed.count { it.isDigit() } < 5) return null

        val hasContactsPerm = ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED

        val telephonyManager = context.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
        val countryIso = telephonyManager?.networkCountryIso?.takeIf { it.isNotBlank() }
            ?: telephonyManager?.simCountryIso?.takeIf { it.isNotBlank() }
            ?: Locale.getDefault().country
            ?: "US"
        val normalizedE164 = try {
            PhoneNumberUtils.formatNumberToE164(trimmed, countryIso.uppercase(Locale.US))
        } catch (_: Exception) {
            null
        }

        Log.d(
            "CallerNameResolve",
            "raw number: '$trimmed', normalized number: '$normalizedE164', READ_CONTACTS granted: $hasContactsPerm"
        )

        if (!hasContactsPerm) {
            Log.w("CallerNameResolve", "READ_CONTACTS permission is NOT granted. Caller name cannot be resolved for number: $trimmed")
            return null
        }

        // 1. Instant 0ms memory cache lookup
        ContactsRepository.resolveFromCache(trimmed)?.let { name ->
            Log.d("CallerNameResolve", "Matched via memory cache (trimmed): '$name'")
            return name
        }
        if (normalizedE164 != null && normalizedE164 != trimmed) {
            ContactsRepository.resolveFromCache(normalizedE164)?.let { name ->
                Log.d("CallerNameResolve", "Matched via memory cache (normalized): '$name'")
                return name
            }
        }

        // 2. PhoneLookup with original and normalized digits
        val phoneLookupNumbers = listOfNotNull(trimmed, normalizedE164).distinct()
        for (lookupNum in phoneLookupNumbers) {
            try {
                val lookupUri = Uri.withAppendedPath(
                    ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                    Uri.encode(lookupNum)
                )
                context.contentResolver.query(
                    lookupUri,
                    arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
                    null,
                    null,
                    null
                )?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(ContactsContract.PhoneLookup.DISPLAY_NAME)
                        if (idx != -1) {
                            val name = cursor.getString(idx)?.takeIf {
                                it.isNotBlank()
                            }
                            if (name != null) {
                                ContactsRepository.indexFast(trimmed, name)
                                if (normalizedE164 != null) ContactsRepository.indexFast(normalizedE164, name)
                                Log.d("CallerNameResolve", "Matched via PhoneLookup step (query='$lookupNum'): '$name'")
                                return name
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.d("CallerNameResolve", "PhoneLookup query failed for '$lookupNum': ${e.message}")
            }
        }

        // 3. Robust fallback: Query ContactsContract.CommonDataKinds.Phone (NUMBER, NORMALIZED_NUMBER, DISPLAY_NAME)
        // Strips non-digits and matches the last 9 digits and checks PhoneNumberUtils.compare
        val rawDigits = trimmed.filter { it.isDigit() }
        val rawLast9 = if (rawDigits.length >= 9) rawDigits.takeLast(9) else rawDigits
        val rawLast7 = if (rawDigits.length >= 7) rawDigits.takeLast(7) else rawDigits

        try {
            val projection = arrayOf(
                ContactsContract.CommonDataKinds.Phone.NUMBER,
                ContactsContract.CommonDataKinds.Phone.NORMALIZED_NUMBER,
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME
            )

            val (selection, selectionArgs) = if (rawLast9.isNotEmpty()) {
                val sel = "${ContactsContract.CommonDataKinds.Phone.NUMBER} LIKE ? OR " +
                        "${ContactsContract.CommonDataKinds.Phone.NORMALIZED_NUMBER} LIKE ? OR " +
                        "${ContactsContract.CommonDataKinds.Phone.NUMBER} = ?"
                val args = arrayOf("%$rawLast9", "%$rawLast9", trimmed)
                Pair(sel, args)
            } else {
                Pair(null, null)
            }

            context.contentResolver.query(
                ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
                projection,
                selection,
                selectionArgs,
                null
            )?.use { cursor ->
                val numIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NUMBER)
                val normIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.NORMALIZED_NUMBER)
                val nameIdx = cursor.getColumnIndex(ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME)

                while (cursor.moveToNext()) {
                    val rowNumber = if (numIdx != -1) cursor.getString(numIdx) ?: "" else ""
                    val rowNormNumber = if (normIdx != -1) cursor.getString(normIdx) ?: "" else ""
                    val displayName = if (nameIdx != -1) cursor.getString(nameIdx) ?: "" else ""

                    if (displayName.isBlank()) {
                        continue
                    }

                    val rowDigits = rowNumber.filter { it.isDigit() }
                    val rowNormDigits = rowNormNumber.filter { it.isDigit() }

                    val matchesLast9 = rawDigits.length >= 9 && (
                        (rowDigits.length >= 9 && rowDigits.takeLast(9) == rawLast9) ||
                        (rowNormDigits.length >= 9 && rowNormDigits.takeLast(9) == rawLast9)
                    )
                    val matchesLast7 = rawDigits.length in 7..8 && (
                        (rowDigits.length >= 7 && rowDigits.takeLast(7) == rawLast7) ||
                        (rowNormDigits.length >= 7 && rowNormDigits.takeLast(7) == rawLast7)
                    )
                    val matchesExactDigits = rawDigits.isNotEmpty() && (rawDigits == rowDigits || rawDigits == rowNormDigits)

                    val matchesCompare = PhoneNumberUtils.compare(context, trimmed, rowNumber) ||
                        (rowNormNumber.isNotEmpty() && PhoneNumberUtils.compare(context, trimmed, rowNormNumber)) ||
                        (normalizedE164 != null && PhoneNumberUtils.compare(context, normalizedE164, rowNumber))

                    if (matchesLast9 || matchesLast7 || matchesExactDigits || matchesCompare) {
                        ContactsRepository.indexFast(trimmed, displayName)
                        if (normalizedE164 != null) ContactsRepository.indexFast(normalizedE164, displayName)
                        if (rowNumber.isNotBlank()) ContactsRepository.indexFast(rowNumber, displayName)
                        Log.d(
                            "CallerNameResolve",
                            "Matched via CommonDataKinds.Phone fallback step: '$displayName' (rowNumber='$rowNumber', rowNorm='$rowNormNumber', matchesLast9=$matchesLast9, matchesCompare=$matchesCompare)"
                        )
                        return displayName
                    }
                }
            }
        } catch (e: Exception) {
            Log.d("CallerNameResolve", "CommonDataKinds.Phone query failed: ${e.message}")
        }

        Log.d("CallerNameResolve", "Lookup finished: No saved contact matched for raw: '$trimmed', normalized: '$normalizedE164'")
        return null
    }

    /**
     * Exact contact lookup using Android's own PhoneLookup (handles number formats / country codes).
     * Unlike the in-memory cache it never does loose "last digits" matching, so it will not pick a
     * different contact whose number only looks similar. Blocking: call off the main thread.
     */
    fun resolveContactNameExact(context: Context, phoneNumber: String): String? {
        val trimmed = phoneNumber.trim()
        if (trimmed.isBlank() || trimmed == "Private Number" || trimmed == "Unknown Caller") return null
        val hasPerm = ContextCompat.checkSelfPermission(
            context,
            android.Manifest.permission.READ_CONTACTS
        ) == PackageManager.PERMISSION_GRANTED
        if (!hasPerm) return null
        return try {
            val uri = Uri.withAppendedPath(
                ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                Uri.encode(trimmed)
            )
            context.contentResolver.query(
                uri,
                arrayOf(ContactsContract.PhoneLookup.DISPLAY_NAME),
                null,
                null,
                null
            )?.use { c ->
                if (c.moveToFirst()) {
                    c.getString(0)?.takeIf {
                        it.isNotBlank()
                    }
                } else null
            }
        } catch (_: Exception) {
            null
        }
    }

    fun updateCallNotificationName(
        context: Context,
        callerName: String,
        callerNumber: String,
        carrierNameOverride: String? = null
    ) {
        // If the user swiped the call notification away, do not bring it back with a name update
        val stillShown = try {
            val nmgr = context.getSystemService(Context.NOTIFICATION_SERVICE) as android.app.NotificationManager
            nmgr.activeNotifications.any { it.id == 8888 }
        } catch (_: Exception) {
            true
        }
        if (!stillShown) return

        // Keep the same kind of notification that is already showing (do not downgrade it)
        val locked = OngoingCallHelper.isScreenOffOrLocked(context)
        val isInApp = MainActivity.isAppInForeground && !locked
        val canOverlay = TaliaOverlayService.canDrawOverlays(context)
        showCallNotification(
            context = context,
            callerName = callerName,
            callerNumber = callerNumber,
            useFullScreenIntent = false,
            suppressHeadsUp = isInApp || (canOverlay && !locked),
            carrierNameOverride = carrierNameOverride,
            isUpdate = true
        )
    }

    private fun createNotificationChannels(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager

            val smsChannel = NotificationChannel(
                CHANNEL_SMS_ID,
                "SMS Messages",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Redesigned notifications for incoming SMS messages"
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 220, 120, 220)
                enableLights(true)
                setShowBadge(true)
                lockscreenVisibility = NotificationCompat.VISIBILITY_PUBLIC
            }

            val callChannel = NotificationChannel(
                CHANNEL_CALL_ID,
                "Incoming Calls",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Full-screen / lock screen incoming call alerts (silent - your ringtone is played by the phone)"
                setSound(null, null)
                enableVibration(false)
                enableLights(true)
                setShowBadge(false)
                lockscreenVisibility = NotificationCompat.VISIBILITY_PUBLIC
            }

            val callSilentChannel = NotificationChannel(
                CHANNEL_CALL_SILENT_ID,
                "Ongoing Calls (Drawer Only)",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Silent call notification when in-app popup or floating overlay is active"
                enableVibration(false)
                setShowBadge(false)
                lockscreenVisibility = NotificationCompat.VISIBILITY_PUBLIC
            }

            // Legacy call channels carried their own ringtone/vibration - remove them
            try {
                notificationManager.deleteNotificationChannel("talia_call_channel_v2")
                notificationManager.deleteNotificationChannel("talia_priority_vip_call_channel")
            } catch (_: Exception) {}

            notificationManager.createNotificationChannel(smsChannel)
            notificationManager.createNotificationChannel(callChannel)
            notificationManager.createNotificationChannel(callSilentChannel)

            val missedCallChannel = NotificationChannel(
                CHANNEL_MISSED_CALL_ID,
                "Missed Calls",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Notifications for missed phone calls"
                enableVibration(true)
                vibrationPattern = longArrayOf(0, 250, 100, 250)
                enableLights(true)
                setShowBadge(true)
                lockscreenVisibility = NotificationCompat.VISIBILITY_PUBLIC
            }
            notificationManager.createNotificationChannel(missedCallChannel)

            val alarmAudioAttributes = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ALARM)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val smsUri = try {
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
            } catch (_: Exception) {
                null
            }

            val smsSilentChannel = NotificationChannel(
                CHANNEL_SMS_SILENT_ID,
                "Messages (app open)",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "New messages while the app is open: shown once inside the app, kept silently in the shade"
                setSound(null, null)
                enableVibration(false)
                setShowBadge(true)
            }

            notificationManager.createNotificationChannel(smsSilentChannel)
        }
    }

    // ---- Notification avatars -------------------------------------------------------------

    private fun loadContactPhotoBitmap(context: Context, number: String): android.graphics.Bitmap? {
        if (number.isBlank()) return null
        if (ContextCompat.checkSelfPermission(context, android.Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            return null
        }
        return try {
            val lookup = android.net.Uri.withAppendedPath(
                android.provider.ContactsContract.PhoneLookup.CONTENT_FILTER_URI,
                android.net.Uri.encode(number)
            )
            var photo: android.graphics.Bitmap? = null
            context.contentResolver.query(
                lookup,
                arrayOf(android.provider.ContactsContract.PhoneLookup.PHOTO_URI),
                null, null, null
            )?.use { c ->
                if (c.moveToFirst()) {
                    val uriStr = c.getString(0)
                    if (!uriStr.isNullOrBlank()) {
                        context.contentResolver.openInputStream(android.net.Uri.parse(uriStr))?.use { input ->
                            photo = android.graphics.BitmapFactory.decodeStream(input)
                        }
                    }
                }
            }
            photo?.let { circleCrop(it, 192) }
        } catch (_: Exception) {
            null
        }
    }

    private fun circleCrop(src: android.graphics.Bitmap, size: Int): android.graphics.Bitmap {
        val out = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(out)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint)
        paint.xfermode = android.graphics.PorterDuffXfermode(android.graphics.PorterDuff.Mode.SRC_IN)
        val side = minOf(src.width, src.height)
        val left = (src.width - side) / 2
        val top = (src.height - side) / 2
        canvas.drawBitmap(
            src,
            android.graphics.Rect(left, top, left + side, top + side),
            android.graphics.Rect(0, 0, size, size),
            paint
        )
        return out
    }

    private fun makeInitialAvatarBitmap(name: String, initials: String, size: Int = 192): android.graphics.Bitmap {
        val palette = intArrayOf(
            0xFF753403.toInt(), 0xFF8A1A16.toInt(), 0xFF00522C.toInt(),
            0xFF004E5D.toInt(), 0xFF5B3A8E.toInt(), 0xFF4F5B66.toInt()
        )
        val bg = palette[kotlin.math.abs(name.hashCode()) % palette.size]
        val out = android.graphics.Bitmap.createBitmap(size, size, android.graphics.Bitmap.Config.ARGB_8888)
        val canvas = android.graphics.Canvas(out)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        paint.color = bg
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint)
        paint.color = 0xFFFFF8F5.toInt()
        paint.textSize = size * 0.46f
        paint.textAlign = android.graphics.Paint.Align.CENTER
        val letter = initials.take(1).uppercase().ifBlank { "#" }
        val y = size / 2f - (paint.descent() + paint.ascent()) / 2f
        canvas.drawText(letter, size / 2f, y, paint)
        return out
    }

    fun showSmsNotification(
        context: Context,
        senderName: String,
        senderNumber: String,
        body: String,
        threadId: Long
    ) {
        // Prevent duplicate notifications for the same incoming SMS
        if (!shouldNotifySms(senderNumber, body)) {
            return
        }

        createNotificationChannels(context)

        // Saved contact name first (accurate), then the sender text (e.g. "MPESA"), then the number
        val resolvedName = resolveContactNameQuick(context, senderNumber)
            ?: senderName.takeIf { it.isNotBlank() }
            ?: senderNumber

        val initials = extractInitials(resolvedName, senderNumber)
        val formattedTime = formatNotificationTime()

        // Avatar: the contact's photo when one is set, otherwise a colored circle with the initial
        val avatarBitmap = loadContactPhotoBitmap(context, senderNumber)
            ?: makeInitialAvatarBitmap(resolvedName, initials)

        // ONE popup only: when the app is open in front of the user, the in-app banner is the popup
        // and the system notification is posted silently into the shade (no heads-up, no sound).
        val appInFront = MainActivity.isAppInForeground && !OngoingCallHelper.isScreenOffOrLocked(context)
        val displaySubtitle = if (resolvedName != senderNumber && senderNumber.isNotBlank()) {
            senderNumber
        } else {
            "Direct SMS Message"
        }

        val notificationId = getSmsNotificationId(senderNumber, threadId)

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("open_tab", "MESSAGES")
            putExtra("thread_id", threadId)
            putExtra("sender_number", senderNumber)
        }

        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val markReadIntent = Intent(context, TaliaNotificationActionReceiver::class.java).apply {
            action = TaliaNotificationActionReceiver.ACTION_MARK_SMS_READ
            putExtra(TaliaNotificationActionReceiver.EXTRA_THREAD_ID, threadId)
            putExtra(TaliaNotificationActionReceiver.EXTRA_NUMBER, senderNumber)
        }
        val markReadPendingIntent = PendingIntent.getBroadcast(
            context,
            notificationId + 200,
            markReadIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val replyIntent = Intent(context, TaliaNotificationActionReceiver::class.java).apply {
            action = TaliaNotificationActionReceiver.ACTION_REPLY_SMS
            putExtra(TaliaNotificationActionReceiver.EXTRA_THREAD_ID, threadId)
            putExtra(TaliaNotificationActionReceiver.EXTRA_NUMBER, senderNumber)
        }
        val replyPendingIntent = PendingIntent.getBroadcast(
            context,
            notificationId + 300,
            replyIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val targetChannel = when {
            appInFront -> CHANNEL_SMS_SILENT_ID
            else -> CHANNEL_SMS_ID
        }
        // Messaging layout (like Google Messages): sender avatar, sender name, full message text
        val senderPerson = androidx.core.app.Person.Builder()
            .setName(resolvedName)
            .setKey(senderNumber.ifBlank { resolvedName })
            .setIcon(androidx.core.graphics.drawable.IconCompat.createWithBitmap(avatarBitmap))
            .build()
        val mePerson = androidx.core.app.Person.Builder().setName("Me").build()
        val messagingStyle = NotificationCompat.MessagingStyle(mePerson)
            .addMessage(body, System.currentTimeMillis(), senderPerson)

        val builder = NotificationCompat.Builder(context, targetChannel)
            .setSmallIcon(android.R.drawable.sym_action_chat)
            .setLargeIcon(avatarBitmap)
            .setContentTitle(resolvedName)
            .setContentText(body)
            .setStyle(messagingStyle)
            .setSubText("Messages")
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setShowWhen(true)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)

        // "Open link" when the message contains a web address (e.g. M-PESA / bank messages)
        val firstLink = Regex("""https?://[^\s]+""").find(body)?.value?.trimEnd('.', ',', ')', ';')
        if (firstLink != null) {
            try {
                val linkIntent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse(firstLink))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                val linkPending = PendingIntent.getActivity(
                    context,
                    (notificationId.toLong() xor 0x4C494E4BL).toInt(),
                    linkIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                builder.addAction(android.R.drawable.ic_menu_view, "Open link", linkPending)
            } catch (_: Exception) {}
        }
        builder.addAction(android.R.drawable.ic_menu_send, "Mark as read", markReadPendingIntent)
        // Short codes and names such as "MPESA" cannot receive replies, so Reply only for real numbers
        if (senderNumber.count { it.isDigit() } >= 7) {
            builder.addAction(android.R.drawable.ic_menu_send, "Reply", replyPendingIntent)
        }
        if (appInFront) {
            builder.setPriority(NotificationCompat.PRIORITY_LOW)
                .setSilent(true)
                .setOnlyAlertOnce(true)
        } else {
            builder.setPriority(NotificationCompat.PRIORITY_MAX)
                .setOnlyAlertOnce(false)
                .setDefaults(NotificationCompat.DEFAULT_ALL)
                .setVibrate(longArrayOf(0, 220, 120, 220))
        }
        val notification = builder.build()

        try {
            val nm = NotificationManagerCompat.from(context)
            if (nm.areNotificationsEnabled()) {
                nm.notify(notificationId, notification)
            }
        } catch (_: SecurityException) {
        } catch (_: Exception) {}
    }

    @Synchronized
    fun showCallNotification(
        context: Context,
        callerName: String?,
        callerNumber: String,
        useFullScreenIntent: Boolean = OngoingCallHelper.isScreenOffOrLocked(context),
        suppressHeadsUp: Boolean = false,
        carrierNameOverride: String? = null,
        isUpdate: Boolean = false
    ) {
        val normCaller = normalizePhoneKey(callerNumber)
        val now = System.currentTimeMillis()
        val isSameCallAndName = normCaller == lastCallNotificationNumber && callerName == lastCallNotificationName
        if (isSameCallAndName && (now - lastCallNotificationTimeMs) < 2_000L) {
            return
        }
        lastCallNotificationNumber = normCaller
        lastCallNotificationName = callerName
        lastCallNotificationTimeMs = now

        createNotificationChannels(context)

        val isSaved = !callerName.isNullOrBlank() && callerName != callerNumber
        val resolvedName = if (isSaved) {
            callerName
        } else {
            resolveContactNameQuick(context, callerNumber)
        }
        val displayTitle = resolvedName ?: callerNumber
        val initials = extractInitials(resolvedName, callerNumber)
        val subtitleText = if (resolvedName != null && resolvedName != callerNumber && callerNumber.isNotBlank()) {
            "Incoming Voice Call • $callerNumber"
        } else {
            "Incoming Voice Call"
        }

        val fullScreenIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or
                Intent.FLAG_ACTIVITY_CLEAR_TOP or
                Intent.FLAG_ACTIVITY_SINGLE_TOP
            putExtra("open_tab", "CALLS")
            putExtra("incoming_number", callerNumber)
            putExtra("caller_name", resolvedName)
            putExtra("open_full_screen_call", true)
            putExtra("wake_full_screen_call", true)
        }

        // Tapping the notification opens the app
        val fullScreenPendingIntent = PendingIntent.getActivity(
            context,
            8888,
            fullScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        // Wakes the screen / shows over the lock screen: the dedicated full-screen call screen
        val callScreenIntent = Intent(context, IncomingCallActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val callScreenPendingIntent = PendingIntent.getActivity(
            context,
            8889,
            callScreenIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val declineIntent = Intent(context, TaliaNotificationActionReceiver::class.java).apply {
            action = TaliaNotificationActionReceiver.ACTION_DECLINE_CALL
            putExtra(TaliaNotificationActionReceiver.EXTRA_NUMBER, callerNumber)
            putExtra(TaliaNotificationActionReceiver.EXTRA_NAME, resolvedName)
        }
        val declinePendingIntent = PendingIntent.getBroadcast(
            context,
            9001,
            declineIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val answerIntent = Intent(context, TaliaNotificationActionReceiver::class.java).apply {
            action = TaliaNotificationActionReceiver.ACTION_ANSWER_CALL
            putExtra(TaliaNotificationActionReceiver.EXTRA_NUMBER, callerNumber)
            putExtra(TaliaNotificationActionReceiver.EXTRA_NAME, resolvedName)
        }
        val answerPendingIntent = PendingIntent.getBroadcast(
            context,
            9002,
            answerIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val telecomManager = context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager
        val carrierName = carrierNameOverride?.takeIf { it.isNotBlank() } ?: try {
            val call = TaliaInCallService.currentCall
            val handle = call?.details?.accountHandle
            if (handle != null) {
                telecomManager?.getPhoneAccount(handle)?.label?.toString()
            } else null
        } catch (_: Exception) {
            null
        } ?: "SIM 1"

        val titleWithCarrier = "$displayTitle ($carrierName)"
        val subtitleWithCarrier = if (resolvedName != null && resolvedName != callerNumber) {
            "$callerNumber • via $carrierName"
        } else {
            "Incoming call via $carrierName"
        }

        val callCollapsedViews = RemoteViews(context.packageName, R.layout.notification_custom_call_collapsed).apply {
            setTextViewText(R.id.notif_call_avatar_text, initials)
            setTextViewText(R.id.notif_caller_name, titleWithCarrier)
            setTextViewText(R.id.notif_caller_number, subtitleWithCarrier)

            setOnClickPendingIntent(R.id.btn_call_decline, declinePendingIntent)
            setOnClickPendingIntent(R.id.btn_call_answer, answerPendingIntent)
        }

        val callExpandedViews = RemoteViews(context.packageName, R.layout.notification_custom_call).apply {
            setTextViewText(R.id.notif_call_avatar_text, initials)
            setTextViewText(R.id.notif_caller_name, titleWithCarrier)
            setTextViewText(R.id.notif_caller_number, subtitleWithCarrier)

            setOnClickPendingIntent(R.id.btn_call_decline, declinePendingIntent)
            setOnClickPendingIntent(R.id.btn_call_answer, answerPendingIntent)
        }

        // One surface only: when the in-app popup / floating overlay is already showing, the
        // notification stays in the drawer (silent, low importance) so no second popup appears.
        val targetChannel = when {
            suppressHeadsUp -> CHANNEL_CALL_SILENT_ID
            else -> CHANNEL_CALL_ID
        }

        val builder = NotificationCompat.Builder(context, targetChannel)
            .setSmallIcon(android.R.drawable.sym_action_call)
            .setContentTitle(titleWithCarrier)
            .setContentText(subtitleWithCarrier)
            .setCustomContentView(callCollapsedViews)
            .setCustomBigContentView(callExpandedViews)
            .setCategory(NotificationCompat.CATEGORY_CALL)
            .setAutoCancel(false)
            .setOnlyAlertOnce(false)
            .setContentIntent(fullScreenPendingIntent)
            .setOngoing(false)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(android.R.drawable.ic_menu_close_clear_cancel, "Decline", declinePendingIntent)
            .addAction(android.R.drawable.sym_action_call, "Answer", answerPendingIntent)

        // The notification itself NEVER makes a sound or vibrates: the ringtone is the one the
        // user set, played by the system call ringer.
        builder.setSilent(true)
            .setDefaults(0)
            .setSound(null)

        if (useFullScreenIntent && !suppressHeadsUp) {
            // Screen off / locked: ONLY the full-screen call screen is shown. No custom heads-up
            // card, so the call modal never appears together with the full-screen screen.
            builder.setPriority(NotificationCompat.PRIORITY_MAX)
                .setFullScreenIntent(callScreenPendingIntent, true)
        } else if (!suppressHeadsUp) {
            // Screen on, no overlay permission: a single heads-up card is the only surface
            builder.setCustomHeadsUpContentView(callCollapsedViews)
                .setPriority(NotificationCompat.PRIORITY_MAX)
        } else {
            builder.setPriority(NotificationCompat.PRIORITY_LOW)
        }
        if (isUpdate) {
            // Name updates must not pop up again
            builder.setOnlyAlertOnce(true)
        }

        try {
            NotificationManagerCompat.from(context).notify(8888, builder.build())
        } catch (_: SecurityException) {
        } catch (_: Exception) {}
    }

    fun cancelCallNotification(context: Context) {
        lastCallNotificationNumber = ""
        lastCallNotificationTimeMs = 0L
        TaliaOverlayService.dismissCallOverlay(context)
        try {
            NotificationManagerCompat.from(context).cancel(8888)
        } catch (_: Exception) {}
    }

    fun cancelSmsNotification(context: Context, threadId: Long, senderNumber: String = "") {
        try {
            val nm = NotificationManagerCompat.from(context)
            if (senderNumber.isNotBlank()) {
                nm.cancel(getSmsNotificationId(senderNumber, threadId))
            }
            nm.cancel((threadId and 0x7FFFFFFF).toInt().coerceAtLeast(1001))
        } catch (_: Exception) {}
    }

    fun showMissedCallNotification(
        context: Context,
        callerName: String?,
        callerNumber: String,
        timestampMs: Long = System.currentTimeMillis()
    ) {
        createNotificationChannels(context)

        val resolvedName = if (!callerName.isNullOrBlank()) {
            callerName
        } else {
            resolveContactNameQuick(context, callerNumber) ?: callerNumber
        }

        val formattedTime = formatNotificationTime(timestampMs)
        val notificationId = (normalizePhoneKey(callerNumber).hashCode() and 0x7FFFFFFF).coerceAtLeast(5001)

        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra("open_tab", "CALLS")
        }

        val pendingIntent = PendingIntent.getActivity(
            context,
            notificationId,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val callbackIntent = Intent(context, TaliaNotificationActionReceiver::class.java).apply {
            action = TaliaNotificationActionReceiver.ACTION_CALLBACK_MISSED
            putExtra(TaliaNotificationActionReceiver.EXTRA_NUMBER, callerNumber)
            putExtra(TaliaNotificationActionReceiver.EXTRA_NAME, resolvedName)
        }
        val callbackPendingIntent = PendingIntent.getBroadcast(
            context,
            notificationId + 400,
            callbackIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val messageIntent = Intent(context, TaliaNotificationActionReceiver::class.java).apply {
            action = TaliaNotificationActionReceiver.ACTION_MESSAGE_MISSED
            putExtra(TaliaNotificationActionReceiver.EXTRA_NUMBER, callerNumber)
            putExtra(TaliaNotificationActionReceiver.EXTRA_NAME, resolvedName)
        }
        val messagePendingIntent = PendingIntent.getBroadcast(
            context,
            notificationId + 500,
            messageIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val carrierName = try {
            val call = TaliaInCallService.currentCall
            val handle = call?.details?.accountHandle
            if (handle != null) {
                (context.getSystemService(Context.TELECOM_SERVICE) as? TelecomManager)?.getPhoneAccount(handle)?.label?.toString()
            } else null
        } catch (_: Exception) {
            null
        } ?: "SIM 1"

        val title = "Missed Call from $resolvedName"
        val subtitle = "Missed call • $carrierName • $formattedTime"

        val notification = NotificationCompat.Builder(context, CHANNEL_MISSED_CALL_ID)
            .setSmallIcon(android.R.drawable.sym_action_call)
            .setContentTitle(title)
            .setContentText("Number: $callerNumber ($carrierName)")
            .setSubText("Missed Call • $formattedTime")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_MISSED_CALL)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .setDefaults(NotificationCompat.DEFAULT_ALL)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .addAction(android.R.drawable.sym_action_call, "Call Back", callbackPendingIntent)
            .addAction(android.R.drawable.sym_action_chat, "Message", messagePendingIntent)
            .build()

        try {
            val nm = NotificationManagerCompat.from(context)
            if (nm.areNotificationsEnabled()) {
                nm.notify(notificationId, notification)
            }
        } catch (_: SecurityException) {
        } catch (_: Exception) {}
    }
}
