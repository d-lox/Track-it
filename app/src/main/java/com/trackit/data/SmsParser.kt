package com.trackit

import java.util.UUID
import java.util.regex.Pattern

object SmsParser {
    private val OFFICIAL_SENDERS = setOf(
        "AD-HDFCBK", "VK-SBIUPI", "VM-ICICIB", "JK-ICICI", "RA-KOTAK", "UTI-SBI", "HDFC-SMB", "IDFC-FIRST", "PNB-MUM", "AXIS-IND"
    )
    private val DEBIT_KEYWORDS = setOf("debited", "debit", "paid", "withdrawn", "sent")
    private val CREDIT_KEYWORDS = setOf("credited", "credit", "received", "upi")
    private val FRAUD_REGEXES = listOf(
        Regex("\\b\\d{6,}\\b"),
        Regex("(?i)http://"),
        Regex("(?i)https://"),
        Regex("\\.xyz"),
        Regex("\\.apk"),
        Regex("bit\\.ly"),
        Regex("(?i)claim now"),
        Regex("(?i)click here"),
        Regex("(?i)lottery"),
        Regex("(?i)urgent"),
        Regex("(?i)win ")
    )
    private val AMOUNT_REGEX = Regex("(?:Rs\\.?|INR|₹)\\s?([\\d,]+(?:\\.\\d+)?)")
    private val ACCOUNT_MASK_REGEX = Regex("\\bXX\\d{4}\\b")
    private val AC_REGEX = Regex("\\b([A-Z])\\s*/\\s*([A-Z])\\s*(\\d{4})")

    fun parse(sender: String, body: String, receivedAt: Long, allowedSenders: Set<String>): SmsParseResult {
        val cleanSender = sender.trim()
        val cleanBody = body.trim()

        for (r in FRAUD_REGEXES) {
            if (r.containsMatchIn(cleanBody)) return SmsParseResult.Rejected
        }
        if (Pattern.compile("^\\d{10}$").matcher(cleanSender).matches()) return SmsParseResult.Rejected
        val s = cleanSender.lowercase()
        if (listOf("promo", "offer", "free", "winner").any { s.contains(it) }) return SmsParseResult.Rejected

        val senderAllowed = OFFICIAL_SENDERS.contains(cleanSender) || allowedSenders.any { it.equals(cleanSender, ignoreCase = true) }
        if (!senderAllowed) {
            return SmsParseResult.NeedsReview(entity(cleanSender, cleanBody, receivedAt, "Unknown sender"))
        }

        val lower = cleanBody.lowercase()
        val hasDebit = DEBIT_KEYWORDS.any { lower.contains(it) }
        val hasCredit = CREDIT_KEYWORDS.any { lower.contains(it) }
        if (!hasDebit && !hasCredit) return SmsParseResult.Rejected

        val amountMatch = AMOUNT_REGEX.find(cleanBody) ?: return SmsParseResult.Rejected
        val amount = amountMatch.groupValues[1].replace(",", "").toDouble()

        val accountHint: String
        val acMatch = AC_REGEX.find(cleanBody)
        if (ACCOUNT_MASK_REGEX.find(cleanBody) != null) {
            accountHint = ACCOUNT_MASK_REGEX.find(cleanBody)!!.groupValues[0]
        } else if (acMatch != null) {
            accountHint = "${acMatch.groupValues[1]}/${acMatch.groupValues[2]}${acMatch.groupValues[3]}"
        } else {
            return SmsParseResult.NeedsReview(entity(cleanSender, cleanBody, receivedAt, "Missing account mask"))
        }

        val direction = if (hasDebit && !hasCredit) Direction.DEBIT else Direction.CREDIT
        val epochMinute = receivedAt / 60000
        val id = UUID.randomUUID().toString()
        val fingerprint = Fingerprint.compute(amount, direction, epochMinute, accountHint)
        val tx = TransactionEntity(
            id = id,
            amount = amount,
            direction = direction,
            merchant = cleanSender,
            occurredAt = receivedAt,
            accountHint = accountHint,
            source = TransactionSource.SMS,
            fingerprint = fingerprint,
            updatedAt = receivedAt,
            isSynced = false
        )
        return SmsParseResult.Accepted(tx)
    }

    private fun entity(sender: String, body: String, receivedAt: Long, reason: String): QuarantineSmsEntity {
        return QuarantineSmsEntity(
            id = UUID.randomUUID().toString(),
            sender = sender,
            body = body,
            receivedAt = receivedAt,
            reason = reason
        )
    }
}
