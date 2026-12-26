package com.trackit

import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.UniqueConstraint

enum class Direction {
    DEBIT,
    CREDIT
}

enum class TransactionSource {
    SMS,
    OCR,
    MANUAL
}

@Entity(tableName = "transactions", uniqueConstraints = [UniqueConstraint("fingerprint")])
data class TransactionEntity(
    @PrimaryKey val id: String,
    val amount: Double,
    val direction: Direction,
    val merchant: String,
    val occurredAt: Long,
    val accountHint: String,
    val source: TransactionSource,
    val fingerprint: String,
    val updatedAt: Long,
    val isSynced: Boolean = false
)

@Entity(tableName = "quarantine_sms")
data class QuarantineSmsEntity(
    @PrimaryKey val id: String,
    val sender: String,
    val body: String,
    val receivedAt: Long,
    val reason: String,
    val parsedAmount: Double? = null,
    val parsedDirection: String? = null
)
