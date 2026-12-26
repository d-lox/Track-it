package com.trackit.ui

import com.trackit.Direction
import com.trackit.data.OcrRow
import com.trackit.TransactionSource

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

data class UiState(
    val transactions: List<UiTransaction>,
    val quarantine: List<UiQuarantine>,
    val query: String,
    val sourceFilter: SourceFilter,
    val darkTheme: Boolean,
    val ocrPreview: List<OcrRow>,
    val ocrSelected: Set<Int>
)
