package com.trackit.data

import android.graphics.Bitmap
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.Calendar
import java.util.Locale
import kotlin.math.max

data class OcrRow(
    val merchant: String,
    val amount: Double,
    val direction: Direction,
    val occurredAt: Long
)

data class OcrParseResult(
    val rows: List<OcrRow>,
    val skippedFailed: Int,
    val totalLines: Int,
    val sampleLines: List<String>,
    val rawText: String
)

data class OcrLineInput(
    val text: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
)

private data class ParsedBand(
    val text: String,
    val lower: String,
    val amount: Double?,
    val amountRange: IntRange?,
    val directionHint: Direction?,
    val hasDebitKeyword: Boolean,
    val hasCreditKeyword: Boolean,
    val isFailed: Boolean,
    val dateMillis: Long?,
    val hasTime: Boolean,
    val isNoise: Boolean
)

/**
 * On-device ML Kit OCR (Kotlin owns device IO).
 * Returns raw OCR lines + bounding boxes to the parser layer.
 * Parsing is delegated to the Rust core (JNI) when available, with safe Kotlin fallback.
 */
object OcrService {
    private val AMOUNT_REGEX = Regex(
        """(?:^|[\s:])([+\-−])?\s*(?:(?:₹|Rs\.?|INR)\s*)?([+\-−])?\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)(?:\s*(cr|dr|credit|debit))?\b""",
        RegexOption.IGNORE_CASE
    )
    private val CURRENCY_AMOUNT_REGEX = Regex(
        """([+\-−])?\s*(?:₹|Rs\.?|INR)\s*([+\-−])?\s*([0-9][0-9,]*(?:\.[0-9]{1,2})?)\b""",
        RegexOption.IGNORE_CASE
    )
    private val SKIP_WORDS = listOf(
        "failed", "pending", "reversed", "declined", "cancelled", "canceled",
        "did not go through", "unsuccessful", "processing"
    )
    private val DEBIT_WORDS = listOf(
        "paid to", "sent to", "debited", "debit", "paid", "sent", "withdrawn",
        "withdrawal", "transfer to", "to ", "spent", "purchase", "dr"
    )
    private val CREDIT_WORDS = listOf(
        "received from", "credited", "credit", "received", "refund", "cashback",
        "reward", "interest", "deposit", "cr"
    )
    private val NOISE_WORDS = listOf(
        "paid to", "sent to", "received from", "payment to", "money sent", "money received",
        "upi", "transaction", "successful", "completed", "success", "debit", "credited",
        "debited", "credit", "payment successful", "sent via upi", "received via upi",
        "to:", "from:", "via"
    )
    private val NOISE_LINE_REGEX = Regex(
        """(?i)^(?:today|yesterday|\d{1,2}\s+\w{3}.*|[A-Z][a-z]{2},?\s+\d{1,2}.*|see all|history|transaction history|recent transactions|all transactions|upi transactions|your transactions|payments?|banking|balance|check balance)$"""
    )

    private val DAY_MONTH_YEAR = Regex(
        """\b(\d{1,2})\s+(Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)[a-z]*\.?,?(?:\s+(20\d{2}|\d{2}))?\b""",
        RegexOption.IGNORE_CASE
    )
    private val MONTH_DAY = Regex(
        """\b(Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)[a-z]*\.?\s+(\d{1,2})(?:,?\s+(20\d{2}|\d{2}))?\b""",
        RegexOption.IGNORE_CASE
    )
    private val SLASH_DATE = Regex("""\b(\d{1,2})[/-](\d{1,2})[/-](\d{2,4})\b""")
    private val TIME_REGEX = Regex("""\b(\d{1,2}):(\d{2})(?::(\d{2}))?(?:\s*([AaPp][Mm]))?\b""")
    private val TODAY_REGEX = Regex("""(?i)\btoday\b""")
    private val YESTERDAY_REGEX = Regex("""(?i)\byesterday\b""")
    private val MONTHS = mapOf(
        "jan" to 0, "feb" to 1, "mar" to 2, "apr" to 3, "may" to 4, "jun" to 5,
        "jul" to 6, "aug" to 7, "sep" to 8, "oct" to 9, "nov" to 10, "dec" to 11
    )

    fun parse(bitmap: Bitmap): OcrParseResult {
        val input = InputImage.fromBitmap(bitmap, 0)
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        return try {
            val text = Tasks.await(recognizer.process(input))
            val lines = text.textBlocks.flatMap { it.lines }
                .mapNotNull { line ->
                    val box = line.boundingBox ?: return@mapNotNull null
                    OcrLineInput(line.text.trim(), box.left, box.top, box.right, box.bottom)
                }
            parseLines(lines)
        } finally {
            recognizer.close()
        }
    }

    /** Back-compat for existing callers; prefer parse(). */
    fun extractRows(bitmap: Bitmap): List<OcrRow> = parse(bitmap).rows

    internal fun parseLines(inputLines: List<OcrLineInput>): OcrParseResult {
        val nowMs = System.currentTimeMillis()
        // Prefer Rust core (deterministic paise/fingerprint/row clustering). Fallback to Kotlin.
        NativeParserBridge.parseOcr(inputLines, nowMs)?.let { native ->
            if (native.rows.isNotEmpty() || native.totalLines == 0) return native
            val kotlin = parseLinesKotlin(inputLines)
            return if (kotlin.rows.isNotEmpty()) kotlin else native
        }
        return parseLinesKotlin(inputLines)
    }

    private fun parseLinesKotlin(inputLines: List<OcrLineInput>): OcrParseResult {
        val lines = inputLines
            .filter { it.text.isNotBlank() }
            .sortedWith(compareBy({ (it.top + it.bottom) / 2f }, { it.left }))

        val rawText = lines.joinToString("\n") { it.text }
        val sampleLines = lines.take(12).map { it.text }
        val bands = groupIntoBands(lines)
        val parsedBands = bands.map { bandLines -> parseBand(bandLines) }

        val rows = mutableListOf<OcrRow>()
        var skippedFailed = 0
        var currentDateMillis: Long? = null
        var pendingMerchant: String? = null

        var i = 0
        while (i < parsedBands.size) {
            val band = parsedBands[i]
            if (band.dateMillis != null) currentDateMillis = band.dateMillis

            if (band.isFailed) {
                if (band.amount != null || band.hasDebitKeyword || band.hasCreditKeyword) skippedFailed++
                i++
                continue
            }

            if (band.amount != null) {
                val amount = band.amount
                val direction = resolveDirection(band) ?: Direction.DEBIT
                val occurredAt = resolveOccurredAt(band.dateMillis ?: currentDateMillis, band.text)
                val merchant = pickMerchant(
                    current = band,
                    previous = parsedBands.getOrNull(i - 1),
                    pendingMerchant = pendingMerchant
                )
                rows.add(
                    OcrRow(
                        merchant = merchant,
                        amount = amount,
                        direction = direction,
                        occurredAt = occurredAt
                    )
                )
                pendingMerchant = null
                i++
                continue
            }

            if (!band.isNoise && !isDateOnly(band.text) && looksLikeMerchant(band.text)) {
                val next = parsedBands.getOrNull(i + 1)
                if (next != null && next.amount != null && !next.isFailed) {
                    pendingMerchant = mergeMerchant(pendingMerchant, cleanMerchant(band.text))
                } else if (next != null && next.amount == null && !next.isNoise && looksLikeMerchant(next.text)) {
                    pendingMerchant = mergeMerchant(pendingMerchant, cleanMerchant(band.text))
                } else {
                    pendingMerchant = cleanMerchant(band.text).ifBlank { pendingMerchant }
                }
            }
            i++
        }

        val deduped = rows.distinctBy {
            listOf(
                String.format(Locale.US, "%.2f", it.amount),
                it.direction.name,
                it.merchant.lowercase(Locale.US).trim(),
                it.occurredAt / 60000L
            )
        }

        return OcrParseResult(
            rows = deduped,
            skippedFailed = skippedFailed,
            totalLines = lines.size,
            sampleLines = sampleLines,
            rawText = rawText
        )
    }

    private fun groupIntoBands(lines: List<OcrLineInput>): List<List<OcrLineInput>> {
        val bands = mutableListOf<MutableList<OcrLineInput>>()
        var bandBottom = 0f
        for (line in lines) {
            val centerY = (line.top + line.bottom) / 2f
            val height = max(8, line.bottom - line.top)
            val threshold = height * 0.55f
            if (bands.isEmpty() || centerY > bandBottom + threshold) {
                bands.add(mutableListOf(line))
                bandBottom = line.bottom.toFloat()
            } else {
                bands.last().add(line)
                bandBottom = maxOf(bandBottom, line.bottom.toFloat())
            }
        }
        return bands.map { band -> band.sortedBy { it.left } }
    }

    private fun parseBand(lines: List<OcrLineInput>): ParsedBand {
        val text = lines.joinToString(" ") { it.text.trim() }.replace(Regex("\\s+"), " ").trim()
        val lower = text.lowercase(Locale.US)
        val isFailed = SKIP_WORDS.any { lower.contains(it) }
        val hasDebit = DEBIT_WORDS.any { keyword ->
            if (keyword == "dr" || keyword == "to ") Regex("""\b$keyword\b""", RegexOption.IGNORE_CASE).containsMatchIn(text)
            else lower.contains(keyword)
        }
        val hasCredit = CREDIT_WORDS.any { keyword ->
            if (keyword == "cr") Regex("""\bcr\b""", RegexOption.IGNORE_CASE).containsMatchIn(text)
            else lower.contains(keyword)
        }
        val dateMillis = parseDate(text)
        val hasTime = TIME_REGEX.containsMatchIn(text)
        val isNoise = isNoiseLine(text)

        val amountMatch = findAmountMatch(text)
        val amount = amountMatch?.let { parseAmountValue(it) }
        val directionHint = amountMatch?.let { detectDirectionFromMatch(it, lower, hasDebit, hasCredit) }

        return ParsedBand(
            text = text,
            lower = lower,
            amount = amount,
            amountRange = amountMatch?.range,
            directionHint = directionHint,
            hasDebitKeyword = hasDebit,
            hasCreditKeyword = hasCredit,
            isFailed = isFailed,
            dateMillis = dateMillis,
            hasTime = hasTime,
            isNoise = isNoise
        )
    }

    private fun findAmountMatch(text: String): MatchResult? {
        val currency = CURRENCY_AMOUNT_REGEX.findAll(text).toList()
        val bestCurrency = pickBestAmountMatch(currency, text)
        if (bestCurrency != null) return bestCurrency

        val all = AMOUNT_REGEX.findAll(text).toList()
        val contextual = all.filter { m ->
            val lower = text.lowercase(Locale.US)
            val hasContext = DEBIT_WORDS.any { lower.contains(it) } ||
                CREDIT_WORDS.any { lower.contains(it) } ||
                TIME_REGEX.containsMatchIn(text) ||
                DAY_MONTH_YEAR.containsMatchIn(text) ||
                SLASH_DATE.containsMatchIn(text) ||
                TODAY_REGEX.containsMatchIn(text) ||
                YESTERDAY_REGEX.containsMatchIn(text)
            hasContext && isPlausibleAmount(m.groupValues[3])
        }
        return pickBestAmountMatch(contextual, text)
    }

    private fun pickBestAmountMatch(matches: List<MatchResult>, text: String): MatchResult? {
        if (matches.isEmpty()) return null
        val filtered = matches.filter { m ->
            val raw = m.groupValues[3]
            val hasCurrency = m.value.contains("₹") || m.value.contains("Rs", true) || m.value.contains("INR", true)
            val hasDecimalOrComma = raw.contains('.') || raw.contains(',')
            val value = raw.replace(",", "").toDoubleOrNull() ?: return@filter false
            val notTimeLike = !(raw.matches(Regex("""\d{1,2}""")) && text.contains("$raw:"))
            (hasCurrency || hasDecimalOrComma || value >= 1.0) && notTimeLike
        }
        return filtered.maxByOrNull { m ->
            val v = m.groupValues[3].replace(",", "").toDoubleOrNull() ?: 0.0
            val currencyBonus = if (m.value.contains("₹") || m.value.contains("Rs", true) || m.value.contains("INR", true)) 100000.0 else 0.0
            currencyBonus + v
        }
    }

    private fun isPlausibleAmount(raw: String): Boolean {
        val v = raw.replace(",", "").toDoubleOrNull() ?: return false
        return v > 0.0 && v < 100000000.0
    }

    private fun parseAmountValue(match: MatchResult): Double? {
        val raw = match.groupValues[3].replace(",", "")
        val value = raw.toDoubleOrNull() ?: return null
        return value.takeIf { it > 0.0 }
    }

    private fun detectDirectionFromMatch(
        match: MatchResult,
        lower: String,
        hasDebit: Boolean,
        hasCredit: Boolean
    ): Direction? {
        val sign = (match.groupValues.getOrNull(1)?.ifEmpty { null }
            ?: match.groupValues.getOrNull(2)?.ifEmpty { null })
        val suffix = match.groupValues.getOrNull(4)?.lowercase(Locale.US).orEmpty()
        return when {
            sign == "-" || sign == "−" -> Direction.DEBIT
            sign == "+" -> Direction.CREDIT
            suffix == "dr" || suffix == "debit" -> Direction.DEBIT
            suffix == "cr" || suffix == "credit" -> Direction.CREDIT
            hasDebit && !hasCredit -> Direction.DEBIT
            hasCredit && !hasDebit -> Direction.CREDIT
            lower.contains("debited") -> Direction.DEBIT
            lower.contains("credited") -> Direction.CREDIT
            else -> null
        }
    }

    private fun resolveDirection(band: ParsedBand): Direction? {
        return band.directionHint ?: when {
            band.hasDebitKeyword && !band.hasCreditKeyword -> Direction.DEBIT
            band.hasCreditKeyword && !band.hasDebitKeyword -> Direction.CREDIT
            else -> null
        }
    }

    private fun pickMerchant(current: ParsedBand, previous: ParsedBand?, pendingMerchant: String?): String {
        val fromCurrent = cleanMerchant(current.text, current.amountRange)
        val usableCurrent = fromCurrent.isNotBlank() && !isGenericMerchant(fromCurrent)
        if (usableCurrent) return fromCurrent

        val pending = pendingMerchant?.trim().orEmpty()
        if (pending.isNotBlank() && !isGenericMerchant(pending)) return pending

        if (previous != null && previous.amount == null && !previous.isNoise) {
            val prev = cleanMerchant(previous.text)
            if (prev.isNotBlank() && !isGenericMerchant(prev)) return prev
        }

        return fromCurrent.ifBlank { pending.ifBlank { "UPI transaction" } }
    }

    private fun mergeMerchant(existing: String?, next: String): String {
        val a = existing?.trim().orEmpty()
        val b = next.trim()
        return when {
            a.isBlank() -> b
            b.isBlank() || b == "UPI transaction" -> a
            a.equals(b, ignoreCase = true) -> a
            b.lowercase(Locale.US) in a.lowercase(Locale.US) -> a
            a.lowercase(Locale.US) in b.lowercase(Locale.US) -> b
            else -> a
        }
    }

    private fun isGenericMerchant(value: String): Boolean {
        val lower = value.lowercase(Locale.US).trim()
        return lower.isBlank() ||
            lower in setOf("upi transaction", "transaction", "payment", "money transfer", "bank transfer", "upi")
    }

    private fun looksLikeMerchant(text: String): Boolean {
        val cleaned = cleanMerchant(text)
        if (cleaned.length < 2) return false
        if (isDateOnly(cleaned) || isNoiseLine(cleaned)) return false
        val lower = cleaned.lowercase(Locale.US)
        if (lower.all { !it.isLetter() }) return false
        if (lower in setOf("sent", "received", "paid", "success", "successful")) return false
        return true
    }

    private fun isDateOnly(text: String): Boolean = cleanMerchant(text).isBlank()

    private fun isNoiseLine(text: String): Boolean {
        val t = text.trim()
        if (t.isBlank()) return true
        if (NOISE_LINE_REGEX.matches(t)) return true
        val lower = t.lowercase(Locale.US)
        return lower in setOf("upi", "successful", "completed", "failed", "pending")
    }

    internal fun cleanMerchant(raw: String, amountRange: IntRange? = null): String {
        var s = raw
        if (amountRange != null && amountRange.first >= 0 && amountRange.last < s.length) {
            s = s.replaceRange(amountRange, " ")
        } else {
            s = CURRENCY_AMOUNT_REGEX.replace(s, " ")
        }
        s = DAY_MONTH_YEAR.replace(s, " ")
        s = MONTH_DAY.replace(s, " ")
        s = SLASH_DATE.replace(s, " ")
        s = TIME_REGEX.replace(s, " ")
        s = TODAY_REGEX.replace(s, " ")
        s = YESTERDAY_REGEX.replace(s, " ")
        s = s.replace(Regex("""(?i)\b(?:rs\.?|inr|₹)\b"""), " ")
        s = s.replace(Regex("""(?i)\b(?:cr|dr)\b"""), " ")
        for (word in NOISE_WORDS) {
            s = s.replace(Regex("(?i)\\b${Regex.escape(word)}\\b"), " ")
        }
        s = s.replace(Regex("""[|•·→]+"""), " ")
        s = s.replace(Regex("""[@#]"""), " ")
        s = s.replace(Regex("""\s+"""), " ").trim(' ', '-', '−', ',', '.', ':', ';')
        val toFrom = Regex("""(?i)\b(?:paid to|sent to|received from|to|from)\b\s*[:\-]?\s*(.+)""").find(s)
        if (toFrom != null) {
            val candidate = toFrom.groupValues[1].trim(' ', '-', '−', ',', '.', ':', ';')
            if (candidate.length >= 2) s = candidate
        }
        s = s.replace(Regex("""\s+"""), " ").trim()
        return s.take(60).ifBlank { "" }
    }

    internal fun parseDate(text: String): Long? {
        var day = -1
        var month = -1
        var year = Calendar.getInstance().get(Calendar.YEAR)

        val dm = DAY_MONTH_YEAR.find(text)
        if (dm != null) {
            day = dm.groupValues[1].toIntOrNull() ?: -1
            month = MONTHS[dm.groupValues[2].take(3).lowercase(Locale.US)] ?: -1
            val y = dm.groupValues[3]
            if (y.isNotEmpty()) {
                val parsedYear = y.toIntOrNull() ?: year
                year = if (parsedYear < 100) 2000 + parsedYear else parsedYear
            }
        }

        if (day < 0) {
            val md = MONTH_DAY.find(text)
            if (md != null) {
                month = MONTHS[md.groupValues[1].take(3).lowercase(Locale.US)] ?: -1
                day = md.groupValues[2].toIntOrNull() ?: -1
                val y = md.groupValues[3]
                if (y.isNotEmpty()) {
                    val parsedYear = y.toIntOrNull() ?: year
                    year = if (parsedYear < 100) 2000 + parsedYear else parsedYear
                }
            }
        }

        if (day < 0) {
            val sm = SLASH_DATE.find(text)
            if (sm != null) {
                day = sm.groupValues[1].toIntOrNull() ?: -1
                month = (sm.groupValues[2].toIntOrNull() ?: 0) - 1
                val parsedYear = sm.groupValues[3].toIntOrNull() ?: year
                year = if (parsedYear < 100) 2000 + parsedYear else parsedYear
            }
        }

        val cal = Calendar.getInstance()
        if (day < 0) {
            when {
                TODAY_REGEX.containsMatchIn(text) -> {
                    day = cal.get(Calendar.DAY_OF_MONTH)
                    month = cal.get(Calendar.MONTH)
                    year = cal.get(Calendar.YEAR)
                }
                YESTERDAY_REGEX.containsMatchIn(text) -> {
                    cal.add(Calendar.DAY_OF_YEAR, -1)
                    day = cal.get(Calendar.DAY_OF_MONTH)
                    month = cal.get(Calendar.MONTH)
                    year = cal.get(Calendar.YEAR)
                }
            }
        }

        if (day !in 1..31 || month !in 0..11) return null

        var hour = 12
        var minute = 0
        var second = 0
        TIME_REGEX.find(text)?.let { tm ->
            hour = (tm.groupValues[1].toIntOrNull() ?: 12).coerceIn(0, 23)
            minute = (tm.groupValues[2].toIntOrNull() ?: 0).coerceIn(0, 59)
            second = tm.groupValues[3].toIntOrNull()?.coerceIn(0, 59) ?: 0
            when (tm.groupValues[4].lowercase(Locale.US)) {
                "pm" -> if (hour < 12) hour += 12
                "am" -> if (hour == 12) hour = 0
            }
        }

        return Calendar.getInstance().apply {
            set(Calendar.YEAR, year)
            set(Calendar.MONTH, month)
            set(Calendar.DAY_OF_MONTH, day)
            set(Calendar.HOUR_OF_DAY, hour)
            set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, second)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    private fun resolveOccurredAt(baseDateMillis: Long?, text: String): Long {
        val base = baseDateMillis ?: startOfTodayMillis()
        if (parseDate(text) != null && (TIME_REGEX.containsMatchIn(text) || DAY_MONTH_YEAR.containsMatchIn(text) || SLASH_DATE.containsMatchIn(text) || TODAY_REGEX.containsMatchIn(text) || YESTERDAY_REGEX.containsMatchIn(text))) {
            return parseDate(text) ?: base
        }
        val tm = TIME_REGEX.find(text)
        if (tm != null) {
            val cal = Calendar.getInstance().apply { timeInMillis = base }
            var hour = (tm.groupValues[1].toIntOrNull() ?: 12).coerceIn(0, 23)
            val minute = (tm.groupValues[2].toIntOrNull() ?: 0).coerceIn(0, 59)
            val second = tm.groupValues[3].toIntOrNull()?.coerceIn(0, 59) ?: 0
            when (tm.groupValues[4].lowercase(Locale.US)) {
                "pm" -> if (hour < 12) hour += 12
                "am" -> if (hour == 12) hour = 0
            }
            cal.set(Calendar.HOUR_OF_DAY, hour)
            cal.set(Calendar.MINUTE, minute)
            cal.set(Calendar.SECOND, second)
            cal.set(Calendar.MILLISECOND, 0)
            return cal.timeInMillis
        }
        return base
    }

    private fun startOfTodayMillis(): Long = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 12)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
}
