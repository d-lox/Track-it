package com.trackit.data

import java.security.MessageDigest
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

object Fingerprint {
    /**
     * Deterministic hash of amount + direction + epochMinute + accountHint.
     * Used for both the Room primary key strategy and cross-source deduplication.
     */
    fun compute(amount: Double, direction: Direction, epochMinute: Long, accountHint: String): String {
        val amountStr = String.format(Locale.US, "%.2f", amount)
        val dir = if (direction == Direction.DEBIT) "D" else "C"
        val hint = normalizeHint(accountHint)
        return sha256("$amountStr|$dir|$epochMinute|$hint")
    }

    /**
     * Fingerprint for OCR/history rows. Uses normalized merchant/reference + amount paise +
     * direction + date bucket (minute) so overlapping screenshots dedupe deterministically.
     * Must match trackit_core Rust implementation.
     */
    fun computeOcr(amount: Double, direction: Direction, occurredAt: Long, merchant: String): String {
        val amountPaise = (amount * 100.0).roundToLong()
        val dir = if (direction == Direction.DEBIT) "D" else "C"
        val minuteBucket = occurredAt / 60000L
        val merchantKey = normalizeMerchant(merchant)
        return sha256("OCR|$amountPaise|$dir|$minuteBucket|$merchantKey")
    }

    fun normalizeMerchant(value: String): String {
        return value.lowercase(Locale.US)
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .take(48)
            .ifEmpty { "upi transaction" }
    }

    fun normalizeHint(value: String): String =
        value.trim().uppercase(Locale.US).ifEmpty { "UNKNOWN" }

    fun quarantineId(sender: String, body: String, receivedAt: Long): String =
        sha256("$sender|$receivedAt|$body")

    private fun sha256(input: String): String {
        val bytes = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        val sb = StringBuilder(bytes.size * 2)
        for (b in bytes) {
            val v = b.toInt() and 0xff
            sb.append(HEX[v ushr 4])
            sb.append(HEX[v and 0x0f])
        }
        return sb.toString()
    }

    private const val HEX = "0123456789abcdef"
}
