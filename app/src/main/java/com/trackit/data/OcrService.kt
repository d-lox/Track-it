package com.trackit.data

import android.content.Context
import android.graphics.Bitmap
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.Text
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizerOptions

data class OcrRow(
    val merchant: String,
    val amount: Double,
    val direction: com.trackit.Direction,
    val status: String
)

object OcrService {
    fun extractRows(bitmap: Bitmap, context: Context): List<OcrRow> {
        val inputImage = InputImage.fromBitmap(bitmap, 0)
        val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
        val task = recognizer.process(inputImage)
        val text: Text? = Tasks.await(task)
        if (text == null) return emptyList()
        return text.textBlocks.flatMap { block ->
            block.lines.mapNotNull { line -> rowFromLine(line) }
        }
    }

    private fun rowFromLine(line: com.google.mlkit.vision.text.Text.Line): OcrRow? {
        val lower = line.text.lowercase()
        if (lower.contains("failed") || lower.contains("pending") || lower.contains("reversed")) return null
        val amountMatch = Regex("(?:₹|Rs\\.?|INR)\\s?([\\d,]+(?:\\.\\d+)?)").find(line.text) ?: return null
        val amount = amountMatch.groupValues[1].replace(",", "").toDouble()
        val direction = if (lower.contains("dr") || lower.contains("debit")) com.trackit.Direction.DEBIT else com.trackit.Direction.CREDIT
        val merchant = line.text
            .replace(amountMatch.groupValues[1], "")
            .replace("Dr", "")
            .replace("Dr.", "")
            .replace("Cr", "")
            .replace("Credit", "")
            .replace("Debit", "")
            .trim()
        return OcrRow(merchant.ifEmpty { "UPI transaction" }, amount, direction, "OK")
    }
}
