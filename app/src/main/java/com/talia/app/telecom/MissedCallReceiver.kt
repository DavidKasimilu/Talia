package com.talia.app.telecom

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telecom.TelecomManager

/**
 * Android asks the default phone app to show missed calls. Handling this stops the system from
 * posting a second notification beside ours.
 */
class MissedCallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TelecomManager.ACTION_SHOW_MISSED_CALLS_NOTIFICATION) return
        val count = intent.getIntExtra(TelecomManager.EXTRA_NOTIFICATION_COUNT, 0)
        @Suppress("DEPRECATION")
        val number = intent.getStringExtra(TelecomManager.EXTRA_NOTIFICATION_PHONE_NUMBER)
        if (count > 0 && !number.isNullOrBlank()) {
            TaliaNotificationHelper.showMissedCallNotification(context.applicationContext, null, number)
        }
    }
}
