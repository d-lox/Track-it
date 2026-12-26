package com.trackit.data

import android.content.Context
import com.trackit.SmsIngestion
import android.net.Uri

object InboxScanner {
    suspend fun scan(context: Context) {
        val uri = Uri.parse("content://android.provider.telephony.sms/inbox")
        val cursor = context.contentResolver.query(uri, null, null, null, null) ?: return
        val messages = mutableListOf<Triple<String?, String?, Long>>()
        try {
            val addrIdx = cursor.getColumnIndexOrThrow("address")
            val bodyIdx = cursor.getColumnIndexOrThrow("body")
            val dateIdx = cursor.getColumnIndexOrThrow("date")
            while (cursor.moveToNext()) {
                messages.add(Triple(cursor.getString(addrIdx), cursor.getString(bodyIdx), cursor.getLong(dateIdx)))
            }
        } finally {
            cursor.close()
        }
        for ((addr, body, date) in messages) {
            if (!addr.isNullOrEmpty() && !body.isNullOrEmpty()) {
                SmsIngestion.handle(context, addr, body, date)
            }
        }
    }
}
