package com.trackit.data

import java.util.Locale

sealed class SmsParseResult {
    data class Accepted(val transaction: TransactionEntity) : SmsParseResult()
    data class NeedsReview(val entity: QuarantineSmsEntity) : SmsParseResult()
    object Rejected : SmsParseResult()
}

/**
 * On-device only bank SMS parser with a strict fraud / spam gate.
 * Raw SMS text never leaves the device and is only kept for Needs Review items.
 */
object SmsParser {
    private val OFFICIAL_SENDERS = setOf(
        "AD-HDFCBK", "VK-SBIUPI", "VM-ICICIB", "JK-ICICI", "RA-KOTAK", "UTI-SBI",
        "HDFC-SMB", "IDFC-FIRST", "PNB-MUM", "AXIS-IND", "AD-SBIINB", "VK-SBINB",
        "AD-KOTAKB", "AD-AXISBK", "AD-ICICIB", "AD-YESBNK", "AD-PAYTM", "AD-AUBANK"
    )

    private val FRAUD_PATTERNS = listOf(
        Regex("(?i)https?://"),
        Regex("(?i)\\b(?:bit\\.ly|tinyurl\\.com|t\\.co|rb\\.gy|is\\.gd)\\b"),
        Regex("(?i)\\.(?:xyz|apk|top|click|link|win)\\b"),
        Regex("(?i)\\bclaim\\s+now\\b"),
        Regex("(?i)\\bclick\\s+here\\b"),
        Regex("(?i)\\blottery\\b"),
        Regex("(?i)\\b(?:winner|won)\\b"),
        Regex("(?i)\\burgent(?:ly)?\\b"),
        Regex("(?i)\\b(?:otp|one[\\s-]?time\\s+password|verification\\s+code)\\b")
    )

    private val PROMO_SENDER = Regex("^[A-Z]{2}-(?:PROMO|OFFER|FREE|WIN|SALE|DEAL|ADV)\\b", RegexOption.IGNORE_CASE)
    private val BANK_SENDER = Regex("^[A-Z]{2}-[A-Z0-9]{3,}$")
    private val PERSONAL_NUMBER = Regex("^\\d{10}$")
    private val AMOUNT_REGEX = Regex("(?i)(?:rs\\.?|inr|₹)\\s*([0-9][0-9,]*(?:\\.[0-9]{1,2})?)")
    private val ACCOUNT_MASK_REGEX = Regex("\\bXX\\d{4}\\b")
    private val AC_PATTERN = Regex("\\b([A-Z])\\s*/\\s*([A-Z])\\s*(\\d{4})\\b")

    private val DEBIT_WORDS = listOf("debited", "debit", "paid", "sent", "withdrawn", "withdrew", "spent", "transferred to")
    private val CREDIT_WORDS = listOf("credited", "credit", "received", "deposited", "refund")

    fun parse(sender: String, body: String, receivedAt: Long, allowedSenders: Set<String>): SmsParseResult {
        val cleanSender = sender.trim()
        val cleanBody = body.trim()
        if (cleanSender.isEmpty() || cleanBody.isEmpty()) return SmsParseResult.Rejected

        // Strict fraud / spam gate first.
        if (FRAUD_PATTERNS.any { it.containsMatchIn(cleanBody) }) return SmsParseResult.Rejected
        if (PERSONAL_NUMBER.matches(cleanSender)) return SmsParseResult.Rejected
        if (PROMO_SENDER.containsMatchIn(cleanSender)) return SmsParseResult.Rejected

        val senderUpper = cleanSender.uppercase(Locale.US)
        val isWhitelisted = allowedSenders.any { it.trim().equals(cleanSender, ignoreCase = true) }
        val isOfficial = OFFICIAL_SENDERS.contains(senderUpper)
        val isBankLike = BANK_SENDER.matches(senderUpper)

        val lower = cleanBody.lowercase(Locale.US)
        val amount = AMOUNT_REGEX.find(cleanBody)
            ?.groupValues?.get(1)?.replace(",", "")?.toDoubleOrNull()
        val direction = detectDirection(lower)
        val hasTxnKeyword = DEBIT_WORDS.any { lower.contains(it) } || CREDIT_WORDS.any { lower.contains(it) }

        if (!hasTxnKeyword && amount == null) return SmsParseResult.Rejected

        if (!isOfficial && !isWhitelisted) {
            val reason = when {
                isBankLike -> "Unverified bank sender"
                else -> "Unknown sender"
            }
            return SmsParseResult.NeedsReview(quarantine(cleanSender, cleanBody, receivedAt, reason, amount, direction))
        }

        if (!hasTxnKeyword) {
            return SmsParseResult.NeedsReview(
                quarantine(cleanSender, cleanBody, receivedAt, "Missing debit/credit keyword", amount, direction)
            )
        }
        if (amount == null || amount <= 0.0) {
            return SmsParseResult.NeedsReview(
                quarantine(cleanSender, cleanBody, receivedAt, "Missing amount", amount, direction)
            )
        }
        if (direction == null) {
            return SmsParseResult.NeedsReview(
                quarantine(cleanSender, cleanBody, receivedAt, "Ambiguous direction", amount, null)
            )
        }
        val accountHint = accountHintFor(cleanBody)
            ?: return SmsParseResult.NeedsReview(
                quarantine(cleanSender, cleanBody, receivedAt, "Missing account mask", amount, direction)
            )

        val epochMinute = receivedAt / 60000L
        val fingerprint = Fingerprint.compute(amount, direction, epochMinute, accountHint)
        val tx = TransactionEntity(
            id = fingerprint,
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

    fun accountHintFor(body: String): String? {
        ACCOUNT_MASK_REGEX.find(body)?.let { return it.value }
        AC_PATTERN.find(body)?.let { m ->
            return "${m.groupValues[1]}/${m.groupValues[2]}${m.groupValues[3]}"
        }
        return null
    }

    private fun detectDirection(lower: String): Direction? {
        val debit = DEBIT_WORDS.any { lower.contains(it) }
        val credit = CREDIT_WORDS.any { lower.contains(it) }
        return when {
            lower.contains("debited") && !lower.contains("credited") -> Direction.DEBIT
            lower.contains("credited") && !lower.contains("debited") -> Direction.CREDIT
            debit && !credit -> Direction.DEBIT
            credit && !debit -> Direction.CREDIT
            else -> null
        }
    }

    private fun quarantine(
        sender: String,
        body: String,
        receivedAt: Long,
        reason: String,
        amount: Double?,
        direction: Direction?
    ): QuarantineSmsEntity = QuarantineSmsEntity(
        id = Fingerprint.quarantineId(sender, body, receivedAt),
        sender = sender,
        body = body,
        receivedAt = receivedAt,
        reason = reason,
        parsedAmount = amount,
        parsedDirection = direction?.name
    )
}
