package com.trackit

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.Telephony

class SmsReceiver : BroadcastReceiver() {
    @Suppress("DEPRECATION")
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED) return
        val messages = Telephony.Sms.Intents.getMessagesFromIntent(intent)
        for (msg in messages) {
            val sender = msg.originatingAddress
            val body = msg.displayMessage?.displayText
            if (sender == null || body == null) continue
            SmsIngestion.handle(context, sender, body, msg.timestamp)
        }
    }
}
