package com.trackit.data

import java.security.MessageDigest
import java.util.Locale

object Fingerprint {
    /**
     * Deterministic hash of amount + direction + epochMinute + accountHint.
     * Used for both the Room primary key strategy and cross-source deduplication.
     */
    fun compute(amount: Double, direction: Direction, epochMinute: Long, accountHint: String): String {
        val amountStr = String.format(Locale.US, "%.2f", amount)
        val dir = if (direction == Direction.DEBIT) "D" else "C"
        return sha256("$amountStr|$dir|$epochMinute|$accountHint")
    }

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
