package com.trackit.ui

import com.trackit.data.Direction
import com.trackit.data.TransactionSource

enum class SourceFilter {
    ALL,
    SMS,
    OCR,
    MANUAL
}

data class UiTransaction(
    val id: String,
    val amount: Double,
    val direction: Direction,
    val merchant: String,
    val occurredAt: Long,
    val accountHint: String,
    val source: TransactionSource
)

data class UiQuarantine(
    val id: String,
    val sender: String,
    val body: String,
    val receivedAt: Long,
    val reason: String,
    val parsedAmount: Double?,
    val parsedDirection: String?
)

data class OcrPreviewItem(
    val merchant: String,
    val amount: Double,
    val direction: Direction,
    val occurredAt: Long,
    val fingerprint: String,
    val accountHint: String,
    val isDuplicate: Boolean = false,
    val duplicateReason: String? = null
)

data class OcrDebugInfo(
    val rawText: String,
    val totalLines: Int,
    val sampleLines: List<String>,
    val skippedFailed: Int,
    val reason: String
)

data class UiState(
    val transactions: List<UiTransaction> = emptyList(),
    val quarantine: List<UiQuarantine> = emptyList(),
    val query: String = "",
    val sourceFilter: SourceFilter = SourceFilter.ALL,
    val themeMode: String = "system",
    val ocrPreview: List<OcrPreviewItem> = emptyList(),
    val ocrSelected: Set<Int> = emptySet(),
    val ocrDebug: OcrDebugInfo? = null,
    val smsAutoSync: Boolean = true,
    val allowedSenders: Set<String> = emptySet(),
    val userEmail: String? = null,
    val uid: String? = null,
    val firebaseConfigured: Boolean = false,
    val syncing: Boolean = false,
    val statusMessage: String = ""
)
