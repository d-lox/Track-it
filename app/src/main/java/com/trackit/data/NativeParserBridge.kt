package com.trackit.data

import com.trackit.nativebridge.OcrLinePayload
import com.trackit.nativebridge.TrackItNative
import org.json.JSONObject
import kotlin.math.roundToLong

/**
 * Kotlin-side adapter that prefers the Rust core (when the .so is present)
 * and falls back to the existing Kotlin parser on any error.
 */
object NativeParserBridge {
    fun parseOcr(lines: List<OcrLineInput>, nowMs: Long): OcrParseResult? {
        if (!TrackItNative.isAvailable()) return null
        val json = TrackItNative.linesToJson(lines.map { OcrLinePayload(it.text, it.left, it.top, it.right, it.bottom) })
        val out = TrackItNative.parseOcrJson(json, nowMs) ?: return null
        return try {
            val obj = JSONObject(out)
            val rowsJson = obj.optJSONArray("rows") ?: return null
            val rows = mutableListOf<OcrRow>()
            for (i in 0 until rowsJson.length()) {
                val r = rowsJson.optJSONObject(i) ?: continue
                val amountPaise = r.optLong("amount_paise", Long.MIN_VALUE)
                if (amountPaise == Long.MIN_VALUE) continue
                val dir = if (r.optString("direction") == "CREDIT") Direction.CREDIT else Direction.DEBIT
                rows.add(
                    OcrRow(
                        merchant = r.optString("merchant", "UPI transaction"),
                        amount = amountPaise / 100.0,
                        direction = dir,
                        occurredAt = r.optLong("occurred_at_ms", nowMs)
                    )
                )
            }
            val sample = obj.optJSONArray("sample_lines")
            val samples = mutableListOf<String>()
            if (sample != null) {
                for (i in 0 until minOf(sample.length(), 12)) samples.add(sample.optString(i))
            }
            OcrParseResult(
                rows = rows,
                skippedFailed = obj.optInt("skipped_failed", 0),
                totalLines = obj.optInt("total_lines", lines.size),
                sampleLines = samples,
                rawText = obj.optString("raw_text", "")
            )
        } catch (_: Throwable) {
            null
        }
    }
}
