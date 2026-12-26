package com.trackit.data

import android.content.Context
import android.graphics.Bitmap
import com.google.mlkit.textrecognition.InputImage
import com.google.mlkit.textrecognition.LanguageModelOptions
import com.google.mlkit.textrecognition.TextRecognizer
import com.google.mlkit.textrecognition.TextRecognizerOptions
import com.google.mlkit.textrecognition.TextValue

data class OcrRow(
    val merchant: String,
    val amount: Double,
    val direction: com.trackit.Direction,
    val status: String
)

object OcrService {
    fun extractRows(bitmap: Bitmap, context: Context): List<OcrRow> {
        val options = TextRecognizerOptions.newBuilder(
            LanguageModelOptions.newBuilder(LanguageModelOptions.Language.ENG)
        ).build()
        val recognizer = TextRecognizer.create(context, options)
        val image = InputImage.fromBitmap(bitmap)
        val result = recognizer.process(image)
        val texts = result?.textBlocks?.flatMap { block -> block.lines } ?: emptyList()
        return groupIntoRows(texts).mapNotNull { row -> rowToOcr(row) }
    }

    private fun groupIntoRows(texts: List<TextValue>): List<List<TextValue>> {
        val sorted = texts.sortedBy { it.boundingBox?.top ?: 0L }
        val rows = mutableListOf<List<TextValue>>()
        var current = mutableListOf<TextValue>()
        var lastTop = 0L
        for (t in sorted) {
            if (current.isNotEmpty() && (t.boundingBox?.top ?: 0L) - lastTop > 25) {
                rows.add(current)
                current = mutableListOf()
            }
            current.add(t)
            lastTop = t.boundingBox?.top ?: 0L
        }
        if (current.isNotEmpty()) rows.add(current)
        return rows
    }

    private fun rowToOcr(row: List<TextValue>): OcrRow? {
        val allText = row.joinToString(" ") { it.text }
        val lower = allText.lowercase()
        if (lower.contains("failed") || lower.contains("pending") || lower.contains("reversed")) return null
        val amountMatch = Regex("(?:₹|Rs\\.?|INR)\\s?([\\d,]+(?:\\.\\d+)?)").find(allText) ?: return null
        val amount = amountMatch.groupValues[1].replace(",", "").toDouble()
        val direction = if (lower.contains("dr") || lower.contains("debit")) com.trackit.Direction.DEBIT else com.trackit.Direction.CREDIT
        val amountDigits = amountMatch.groupValues[1].replace(",", "")
        val merchant = row.map { it.text }.filter { t ->
            !t.contains(amountDigits) && !listOf("Dr", "Dr.", "Cr", "Credit", "Debit").any { d -> t.contains(d, ignoreCase = true) }
        }.joinToString(" ").trim()
        return OcrRow(merchant.ifEmpty { "UPI transaction" }, amount, direction, "OK")
    }
}
