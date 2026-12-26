package com.trackit.data

import android.content.Context
import android.provider.Telephony

/**
 * One-shot scan of the device SMS inbox for past bank alerts.
 * Requires READ_SMS at runtime; returns silently if denied.
 */
object InboxScanner {
    suspend fun scan(context: Context) {
        val appContext = context.applicationContext
        val cursor = try {
            appContext.contentResolver.query(
                Telephony.Sms.Inbox.CONTENT_URI,
                arrayOf(Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.DATE),
                null,
                null,
                "${Telephony.Sms.DATE} ASC"
            )
        } catch (e: SecurityException) {
            null
        } ?: return

        val rows = mutableListOf<Triple<String?, String?, Long>>()
        try {
            val addrIdx = cursor.getColumnIndexOrThrow(Telephony.Sms.ADDRESS)
            val bodyIdx = cursor.getColumnIndexOrThrow(Telephony.Sms.BODY)
            val dateIdx = cursor.getColumnIndexOrThrow(Telephony.Sms.DATE)
            while (cursor.moveToNext()) {
                val addr = if (cursor.isNull(addrIdx)) null else cursor.getString(addrIdx)
                val body = if (cursor.isNull(bodyIdx)) null else cursor.getString(bodyIdx)
                val date = if (cursor.isNull(dateIdx)) 0L else cursor.getLong(dateIdx)
                rows.add(Triple(addr, body, date))
            }
        } finally {
            cursor.close()
        }

        for ((addr, body, date) in rows) {
            SmsIngestion.handle(appContext, addr, body, date)
        }
    }
}
