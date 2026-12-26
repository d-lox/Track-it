package com.trackit

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import com.trackit.data.SettingsStore
import com.trackit.data.SmsIngestion
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class SmsReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return
        if (!SettingsStore.isSmsAutoSyncEnabled(context)) return

        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent) ?: return
        if (messages.isEmpty()) return

        val sender = messages.firstOrNull()?.originatingAddress
        // Multipart SMS arrive as several parts; concatenate them.
        val body = messages.mapNotNull { it.messageBody }.joinToString("")
        val receivedAt = messages.firstOrNull()?.timestampMillis ?: System.currentTimeMillis()
        if (sender.isNullOrBlank() || body.isBlank()) return

        val pendingResult = goAsync()
        CoroutineScope(Dispatchers.IO + SupervisorJob()).launch {
            try {
                SmsIngestion.handle(context.applicationContext, sender, body, receivedAt)
            } finally {
                pendingResult.finish()
            }
        }
    }
}
