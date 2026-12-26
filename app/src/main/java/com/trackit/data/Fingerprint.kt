package com.trackit

import java.security.MessageDigest

object Fingerprint {
    fun compute(amount: Double, direction: Direction, epochMinute: Long, accountHint: String): String {
        val amountStr = "%.2f".format(amount)
        val dir = if (direction == Direction.DEBIT) "D" else "C"
        val input = "$amountStr|$dir|$epochMinute|$accountHint"
        val md = MessageDigest.getInstance("SHA-256")
        return md.digest(input.toByteArray(Charsets.UTF_8)).joinToString("") { String.format("%02x", it) }
    }
}
