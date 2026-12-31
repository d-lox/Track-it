package com.trackit.data

import com.trackit.nativebridge.TrackItNative
import org.json.JSONObject

/** Prefers Rust SMS parser; returns null to let Kotlin parser handle it. */
object NativeSmsBridge {
    fun parse(sender: String, body: String, receivedAt: Long, allowedSenders: Set<String>): SmsParseResult? {
        if (!TrackItNative.isAvailable()) return null
        val out = TrackItNative.parseSmsJson(sender, body, receivedAt, TrackItNative.allowedSendersToJson(allowedSenders)) ?: return null
        return try {
            val obj = JSONObject(out)
            when (obj.optString("status")) {
                "rejected" -> SmsParseResult.Rejected
                "needs_review" -> {
                    val reason = obj.optString("reason", "Needs review")
                    val amountPaise = if (obj.has("amount_paise") && !obj.isNull("amount_paise")) obj.optLong("amount_paise") else null
                    val direction = obj.optString("direction").takeIf { it.isNotBlank() }?.let { runCatching { Direction.valueOf(it) }.getOrNull() }
                    SmsParseResult.NeedsReview(
                        QuarantineSmsEntity(
                            id = Fingerprint.quarantineId(sender.trim(), body.trim(), receivedAt),
                            sender = sender.trim(),
                            body = body.trim(),
                            receivedAt = receivedAt,
                            reason = reasonToLabel(reason),
                            parsedAmount = amountPaise?.let { it / 100.0 },
                            parsedDirection = direction?.name
                        )
                    )
                }
                "accepted" -> {
                    val amountPaise = obj.optLong("amount_paise", -1)
                    val dir = runCatching { Direction.valueOf(obj.optString("direction")) }.getOrNull() ?: return null
                    val hint = obj.optString("account_hint").takeIf { it.isNotBlank() } ?: return null
                    if (amountPaise <= 0) return null
                    val amount = amountPaise / 100.0
                    val fp = obj.optString("fingerprint").takeIf { it.isNotBlank() }
                        ?: Fingerprint.compute(amount, dir, receivedAt / 60000L, hint)
                    SmsParseResult.Accepted(
                        TransactionEntity(
                            id = fp,
                            amount = amount,
                            direction = dir,
                            merchant = sender.trim(),
                            occurredAt = receivedAt,
                            accountHint = hint,
                            source = TransactionSource.SMS,
                            fingerprint = fp,
                            updatedAt = receivedAt,
                            isSynced = false
                        )
                    )
                }
                else -> null
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun reasonToLabel(reason: String): String = when (reason) {
        "unverified_bank_sender" -> "Unverified bank sender"
        "unknown_sender" -> "Unknown sender"
        "missing_keyword" -> "Missing debit/credit keyword"
        "missing_amount" -> "Missing amount"
        "ambiguous_direction" -> "Ambiguous direction"
        "missing_account_mask" -> "Missing account mask"
        else -> reason.replace('_', ' ').replaceFirstChar { if (it.isLowerCase()) it.titlecase() else it.toString() }
    }
}
