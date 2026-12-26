package com.trackit.ui

import android.app.Application
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.trackit.Direction
import com.trackit.Fingerprint
import com.trackit.TransactionEntity
import com.trackit.TransactionSource
import com.trackit.TrackItApp
import com.trackit.data.InboxScanner
import com.trackit.data.OcrService
import com.trackit.QuarantineSmsEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID

class TrackItViewModel(application: Application) : AndroidViewModel(application) {
    private val app: TrackItApp = application as TrackItApp

    private val _state = MutableStateFlow(
        UiState(
            transactions = emptyList(),
            quarantine = emptyList(),
            query = "",
            sourceFilter = SourceFilter.ALL,
            darkTheme = false,
            ocrPreview = emptyList(),
            ocrSelected = emptySet()
        )
    )
    val state: StateFlow<UiState> = _state.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            val txs = withContext(Dispatchers.IO) { app.transactionDao().observeAll().first() }
            val q = withContext(Dispatchers.IO) { app.quarantineSmsDao().observeAll().first() }
            _state.update {
                it.copy(
                    transactions = txs.map { toUi(it) },
                    quarantine = q.map { toUi(it) }
                )
            }
        }
    }

    private fun toUi(t: TransactionEntity): UiTransaction =
        UiTransaction(t.id, t.amount, t.direction, t.merchant, t.occurredAt, t.accountHint, t.source)

    private fun toUi(q: QuarantineSmsEntity): UiQuarantine =
        UiQuarantine(q.id, q.sender, q.body, q.receivedAt, q.reason, q.parsedAmount, q.parsedDirection)

    fun setQuery(query: String) {
        _state.update { it.copy(query = query) }
    }

    fun setSourceFilter(filter: SourceFilter) {
        _state.update { it.copy(sourceFilter = filter) }
    }

    fun toggleTheme() {
        val context = getApplication<TrackItApp>().applicationContext
        val current = com.trackit.SettingsStore.getTheme(context)
        val newTheme = when (current) {
            "dark" -> "light"
            "light" -> "dark"
            else -> "dark"
        }
        com.trackit.SettingsStore.setTheme(context, newTheme)
        _state.update { it.copy(darkTheme = newTheme == "dark") }
    }

    fun approveQuarantine(id: String) {
        viewModelScope.launch {
            val q = withContext(Dispatchers.IO) { app.quarantineSmsDao().findById(id) } ?: return@launch
            if (q.parsedAmount != null && q.parsedDirection != null) {
                val direction = try {
                    Direction.valueOf(q.parsedDirection)
                } catch (e: Exception) {
                    Direction.CREDIT
                }
                val tx = TransactionEntity(
                    id = UUID.randomUUID().toString(),
                    amount = q.parsedAmount!!,
                    direction = direction,
                    merchant = q.sender,
                    occurredAt = q.receivedAt,
                    accountHint = "XX0000",
                    source = TransactionSource.MANUAL,
                    fingerprint = Fingerprint.compute(q.parsedAmount!!, direction, q.receivedAt / 60000, "XX0000"),
                    updatedAt = q.receivedAt,
                    isSynced = false
                )
                withContext(Dispatchers.IO) { app.transactionDao().insert(tx) }
            }
            withContext(Dispatchers.IO) { app.quarantineSmsDao().delete(q) }
            refresh()
        }
    }

    fun dismissQuarantine(id: String) {
        viewModelScope.launch {
            val q = withContext(Dispatchers.IO) { app.quarantineSmsDao().findById(id) } ?: return@launch
            withContext(Dispatchers.IO) { app.quarantineSmsDao().delete(q) }
            refresh()
        }
    }

    fun addManualTransaction(amount: Double, direction: Direction, merchant: String, occurredAt: Long, accountHint: String) {
        viewModelScope.launch {
            val fingerprint = Fingerprint.compute(amount, direction, occurredAt / 60000, accountHint)
            val exists = withContext(Dispatchers.IO) { app.transactionDao().findByFingerprint(fingerprint) }
            if (exists.isNullOrEmpty()) {
                val tx = TransactionEntity(
                    id = UUID.randomUUID().toString(),
                    amount = amount,
                    direction = direction,
                    merchant = merchant,
                    occurredAt = occurredAt,
                    accountHint = accountHint,
                    source = TransactionSource.MANUAL,
                    fingerprint = fingerprint,
                    updatedAt = occurredAt,
                    isSynced = false
                )
                withContext(Dispatchers.IO) { app.transactionDao().insert(tx) }
            }
            refresh()
        }
    }

    fun onScreenshot(bitmap: android.graphics.Bitmap?) {
        if (bitmap == null) return
        viewModelScope.launch {
            val rows = withContext(Dispatchers.IO) { OcrService.extractRows(bitmap, app.applicationContext) }
            val existing = withContext(Dispatchers.IO) { app.transactionDao().observeAll().first() }
            val seenFingerprints = existing.map { it.fingerprint }.toSet()
            val newRows = rows.filter { row ->
                val fp = Fingerprint.compute(row.amount, row.direction, 0, "OCR")
                fp !in seenFingerprints
            }
            _state.update {
                it.copy(ocrPreview = newRows, ocrSelected = newRows.indices.toSet())
            }
        }
    }

    fun toggleOcrSelection(index: Int) {
        _state.update {
            val current = it.ocrSelected
            val newSel = if (index in current) current - index else current + index
            it.copy(ocrSelected = newSel)
        }
    }

    fun confirmOcrSelection() {
        val selected = _state.value.ocrSelected.sorted()
        viewModelScope.launch {
            for (idx in selected) {
                val row = _state.value.ocrPreview[idx]
                val fingerprint = Fingerprint.compute(row.amount, row.direction, 0, "OCR")
                val exists = withContext(Dispatchers.IO) { app.transactionDao().findByFingerprint(fingerprint) }
                if (exists.isNullOrEmpty()) {
                    val tx = TransactionEntity(
                        id = UUID.randomUUID().toString(),
                        amount = row.amount,
                        direction = row.direction,
                        merchant = row.merchant.ifEmpty { "UPI transaction" },
                        occurredAt = System.currentTimeMillis(),
                        accountHint = "OCR",
                        source = TransactionSource.OCR,
                        fingerprint = fingerprint,
                        updatedAt = System.currentTimeMillis(),
                        isSynced = false
                    )
                    withContext(Dispatchers.IO) { app.transactionDao().insert(tx) }
                }
            }
            _state.update { it.copy(ocrPreview = emptyList(), ocrSelected = emptySet()) }
            refresh()
        }
    }

    fun rescanInbox() {
        val context = getApplication<TrackItApp>().applicationContext
        if (ContextCompat.checkSelfPermission(context, PackageManager.PERMISSION.READ_SMS) != PackageManager.PERMISSION_GRANTED) return
        viewModelScope.launch {
            withContext(Dispatchers.IO) { InboxScanner.scan(context) }
            refresh()
        }
    }

    fun syncNow() {
        viewModelScope.launch {
            val unsynced = withContext(Dispatchers.IO) { app.transactionDao().observeAll().first().filter { !it.isSynced } }
            if (unsynced.isNotEmpty()) {
                com.trackit.FirebaseSync.syncTransactions(unsynced)
                for (t in unsynced) {
                    withContext(Dispatchers.IO) { app.transactionDao().update(t.copy(isSynced = true)) }
                }
                refresh()
            }
        }
    }

    fun cancelOcrPreview() {
        _state.update { it.copy(ocrPreview = emptyList(), ocrSelected = emptySet()) }
    }
}
