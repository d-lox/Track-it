package com.trackit

sealed class SmsParseResult {
    data class Accepted(val transaction: TransactionEntity) : SmsParseResult()
    data class NeedsReview(val entity: QuarantineSmsEntity) : SmsParseResult()
    object Rejected : SmsParseResult()
}
