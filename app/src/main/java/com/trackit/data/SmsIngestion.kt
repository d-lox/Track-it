package com.trackit

import android.content.Context
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

object SmsIngestion {
    private val scope = CoroutineScope(Dispatchers.IO + SupervisorJob())

    fun handle(context: Context, sender: String?, body: String?, receivedAt: Long) {
        scope.launch {
            val app = context.applicationContext as TrackItApp
            val result = SmsParser.parse(sender ?: "", body ?: "", receivedAt, SettingsStore.getAllowedSenders(context))
            when (result) {
                is SmsParseResult.Accepted -> {
                    val existing = app.transactionDao().findByFingerprint(result.transaction.fingerprint)
                    if (existing.isNullOrEmpty()) {
                        app.transactionDao().insert(result.transaction)
                        Log.d("TrackIt", "Inserted transaction ${result.transaction.id}")
                    }
                }
                is SmsParseResult.NeedsReview -> {
                    val existing = app.quarantineSmsDao().findById(result.entity.id)
                    if (existing == null) {
                        app.quarantineSmsDao().insert(result.entity)
                    }
                }
                SmsParseResult.Rejected -> {
                    // Dropped by the fraud gate.
                }
            }
        }
    }
}
