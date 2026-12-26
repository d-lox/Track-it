package com.trackit.data

import android.graphics.Bitmap
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.util.Calendar
import java.util.Locale

data class OcrRow(
    val merchant: String,
    val amount: Double,
    val direction: Direction,
    val occurredAt: Long,
    val fingerprintEpochMinute: Long
)

/**
 * On-device ML Kit OCR for UPI transaction history screenshots.
 * Groups OCR lines into rows using vertical Y-coordinate bands, skips
 * failed/pending/reversed entries, and never keeps the image.
 */
object OcrService {
    private val AMOUNT_REGEX = Regex(
        "([+\\-−])?\\s*(?:₹|Rs\\.?|INR)\\s*([+\\-−])?\\s*([0-9][0-9,]*(?:\\.[0-9]{1,2})?)"
    )
    private val SKIP_WORDS = listOf("failed", "pending", "reversed", "declined", "cancelled")
    private val DEBIT_WORDS = listOf("paid to", "sent to", "debited", "debit", "paid", "sent", "withdrawn", "transfer to")
    private val CREDIT_WORDS = listOf("received from", "credited", "credit", "received", "refund", "cashback")
    private val NOISE_WORDS = listOf(
        "paid to", "sent to", "received from", "payment to", "money sent", "money received",
        "upi", "transaction", "successful", "completed", "success", "debit", "credit"
    )

    private val DAY_MONTH_YEAR = Regex(
        "\\b(\\d{1,2})\\s+(Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)[a-z]*\\.?,?(?:\\s+(\\d{2,4}))?\\b",
        RegexOption.IGNORE_CASE
    )
    private val SLASH_DATE = Regex("\\b(\\d{1,2})[/-](\\d{1,2})[/-](\\d{2,4})\\b")
    private val TIME_REGEX = Regex("\\b(\\d{1,2}):(\\d{2})(?:\\s*([AaPp][Mm]))?\\b")
    private val TODAY_REGEX = Regex("(?i)\\btoday\\b")
    private val YESTERDAY_REGEX = Regex("(?i)\\byesterday\\b")
    private val MONTHS = mapOf(
        "jan" to 0, "feb" to 1, "mar" to 2, "apr" to 3, "may" to 4, "jun" to 5,
        "jul" to 6, "aug" to 7, "sep" to 8, "oct" to 9, "nov" to 10, "dec" to 11
    )

    fun extractRows(bitmap: Bitmap): List<OcrRow> {
        val input = InputImage.fromBitmap(bitmap, 0)
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val text: Text = try {
            Tasks.await(recognizer.process(input))
        } finally {
            recognizer.close()
        }

        val lines = text.textBlocks.flatMap { it.lines }
            .filter { it.boundingBox != null }
            .sortedBy { it.boundingBox!!.exactCenterY() }

        // 1. Group OCR lines into visual rows by vertical Y-coordinate bands.
        val bands = mutableListOf<MutableList<Text.Line>>()
        var bandBottom = 0f
        for (line in lines) {
            val box = line.boundingBox ?: continue
            val centerY = box.exactCenterY()
            val lineHeight = box.height().coerceAtLeast(8).toFloat()
            if (bands.isEmpty() || centerY > bandBottom + lineHeight * 0.55f) {
                bands.add(mutableListOf(line))
                bandBottom = box.bottom.toFloat()
            } else {
                bands.last().add(line)
                bandBottom = maxOf(bandBottom, box.bottom.toFloat())
            }
        }

        // 2. Reconstruct text rows and parse transactions.
        val rows = mutableListOf<OcrRow>()
        var currentDateMillis: Long? = null
        for (band in bands) {
            val bandText = band.sortedBy { it.boundingBox?.left ?: 0 }
                .joinToString(" ") { it.text.trim() }
            if (bandText.isBlank()) continue
            val lower = bandText.lowercase(Locale.US)

            val parsedDate = parseDate(bandText)
            if (parsedDate != null) currentDateMillis = parsedDate

            if (SKIP_WORDS.any { lower.contains(it) }) continue
            val match = AMOUNT_REGEX.find(bandText) ?: continue
            val amount = match.groupValues[3].replace(",", "").toDoubleOrNull() ?: continue
            if (amount <= 0.0) continue

            val sign = when {
                match.groupValues[1].isNotEmpty() -> match.groupValues[1]
                match.groupValues[2].isNotEmpty() -> match.groupValues[2]
                else -> ""
            }
            val hasDebit = DEBIT_WORDS.any { lower.contains(it) }
            val hasCredit = CREDIT_WORDS.any { lower.contains(it) }
            val direction = when {
                sign == "-" || sign == "−" -> Direction.DEBIT
                sign == "+" -> Direction.CREDIT
                hasDebit && !hasCredit -> Direction.DEBIT
                hasCredit && !hasDebit -> Direction.CREDIT
                else -> Direction.DEBIT
            }

            val merchant = cleanMerchant(bandText.replaceRange(match.range, " "))
            val resolvedDate = parsedDate ?: currentDateMillis ?: startOfTodayMillis()
            rows.add(
                OcrRow(
                    merchant = merchant,
                    amount = amount,
                    direction = direction,
                    occurredAt = resolvedDate,
                    fingerprintEpochMinute = resolvedDate / 60000L
                )
            )
        }
        return rows
    }

    private fun cleanMerchant(raw: String): String {
        var s = raw
        s = DAY_MONTH_YEAR.replace(s, " ")
        s = SLASH_DATE.replace(s, " ")
        s = TIME_REGEX.replace(s, " ")
        s = TODAY_REGEX.replace(s, " ")
        s = YESTERDAY_REGEX.replace(s, " ")
        for (word in NOISE_WORDS) {
            s = s.replace(Regex("(?i)\\b${Regex.escape(word)}\\b"), " ")
        }
        s = s.replace(Regex("[|•·→:]+"), " ")
        s = s.replace(Regex("\\s+"), " ").trim(' ', '-', '−', ',', '.')
        return s.take(60).ifEmpty { "UPI transaction" }
    }

    private fun parseDate(text: String): Long? {
        var day = -1
        var month = -1
        var year = Calendar.getInstance().get(Calendar.YEAR)

        val dm = DAY_MONTH_YEAR.find(text)
        if (dm != null) {
            val y = dm.groupValues[3]
            day = dm.groupValues[1].toIntOrNull() ?: -1
            month = MONTHS[dm.groupValues[2].take(3).lowercase(Locale.US)] ?: -1
            if (y.isNotEmpty()) {
                val parsedYear = y.toIntOrNull() ?: year
                year = if (parsedYear < 100) 2000 + parsedYear else parsedYear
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

        if (day < 0) {
            if (TODAY_REGEX.containsMatchIn(text)) {
                val cal = Calendar.getInstance()
                day = cal.get(Calendar.DAY_OF_MONTH)
                month = cal.get(Calendar.MONTH)
                year = cal.get(Calendar.YEAR)
            } else if (YESTERDAY_REGEX.containsMatchIn(text)) {
                val cal = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, -1) }
                day = cal.get(Calendar.DAY_OF_MONTH)
                month = cal.get(Calendar.MONTH)
                year = cal.get(Calendar.YEAR)
            }
        }

        if (day !in 1..31 || month !in 0..11) return null

        var hour = 12
        var minute = 0
        TIME_REGEX.find(text)?.let { tm ->
            hour = (tm.groupValues[1].toIntOrNull() ?: 12).coerceIn(0, 23)
            minute = (tm.groupValues[2].toIntOrNull() ?: 0).coerceIn(0, 59)
            when (tm.groupValues[3].lowercase(Locale.US)) {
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
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    private fun startOfTodayMillis(): Long = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0)
        set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }.timeInMillis
}
