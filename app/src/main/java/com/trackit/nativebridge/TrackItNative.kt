package com.trackit.nativebridge

import android.util.Log
import org.json.JSONArray
import org.json.JSONObject

/**
 * Thin JNI bridge to the Rust `trackit_core` library.
 *
 * Safety contract:
 * - All calls are guarded; any load/call failure returns null so Kotlin fallback runs.
 * - The app never crashes if the native library is missing or incompatible.
 */
object TrackItNative {
    private const val TAG = "TrackItNative"
    private val loadError: Throwable?
    private val loaded: Boolean

    init {
        var err: Throwable? = null
        val ok = try {
            System.loadLibrary("trackit_core")
            true
        } catch (t: Throwable) {
            err = t
            Log.w(TAG, "Native core not available; using Kotlin fallback", t)
            false
        }
        loaded = ok
        loadError = err
    }

    fun isAvailable(): Boolean = loaded

    fun parseOcrJson(linesJson: String, nowMs: Long): String? {
        if (!loaded) return null
        return try {
            parseOcrJsonNative(linesJson, nowMs)
        } catch (t: Throwable) {
            Log.w(TAG, "Native OCR parse failed; using Kotlin fallback", t)
            null
        }
    }

    fun parseSmsJson(sender: String, body: String, receivedAtMs: Long, allowedSendersJson: String): String? {
        if (!loaded) return null
        return try {
            parseSmsJsonNative(sender, body, receivedAtMs, allowedSendersJson)
        } catch (t: Throwable) {
            Log.w(TAG, "Native SMS parse failed; using Kotlin fallback", t)
            null
        }
    }

    @JvmStatic
    private external fun parseOcrJsonNative(linesJson: String, nowMs: Long): String

    @JvmStatic
    private external fun parseSmsJsonNative(
        sender: String,
        body: String,
        receivedAtMs: Long,
        allowedSendersJson: String
    ): String

    // Small helpers for Kotlin callers.
    fun linesToJson(lines: List<OcrLinePayload>): String {
        val arr = JSONArray()
        for (l in lines) {
            arr.put(
                JSONObject()
                    .put("text", l.text)
                    .put("left", l.left)
                    .put("top", l.top)
                    .put("right", l.right)
                    .put("bottom", l.bottom)
            )
        }
        return arr.toString()
    }

    fun allowedSendersToJson(allowed: Set<String>): String {
        val arr = JSONArray()
        allowed.forEach { arr.put(it) }
        return arr.toString()
    }

    fun loadErrorMessage(): String? = loadError?.message
}

data class OcrLinePayload(
    val text: String,
    val left: Int,
    val top: Int,
    val right: Int,
    val bottom: Int
)
