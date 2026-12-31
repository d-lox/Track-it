package com.trackit.data

import android.content.Context
import android.util.Log

/**
 * Shared entry point for both the live SMS receiver and the manual inbox scan.
 * Runs entirely on-device and writes only structured rows to Room.
 *
 * Parsing prefers the Rust core (deterministic paise arithmetic) when available,
 * with fallback to the Kotlin SmsParser.
 */
object SmsIngestion {
    suspend fun handle(context: Context, sender: String?, body: String?, receivedAt: Long) {
        if (sender.isNullOrBlank() || body.isNullOrBlank()) return
        val appContext = context.applicationContext
        val db = AppDatabase.getInstance(appContext)
        val allowed = SettingsStore.getAllowedSenders(appContext)
        val result = NativeSmsBridge.parse(sender, body, receivedAt, allowed)
            ?: SmsParser.parse(sender, body, receivedAt, allowed)
        when (result) {
            is SmsParseResult.Accepted -> {
                // The deterministic fingerprint is also the primary key, so
                // re-scanning the inbox can never double-count a transaction.
                db.transactionDao().insert(result.transaction)
                Log.d("TrackIt", "SMS accepted: ${result.transaction.id}")
            }
            is SmsParseResult.NeedsReview -> {
                db.quarantineSmsDao().insert(result.entity)
                Log.d("TrackIt", "SMS quarantined: ${result.entity.reason}")
            }
            SmsParseResult.Rejected -> {
                Log.d("TrackIt", "SMS rejected by fraud gate")
            }
        }
    }
}
