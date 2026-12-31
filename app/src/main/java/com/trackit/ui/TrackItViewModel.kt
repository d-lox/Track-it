package com.trackit.ui

import android.app.Application
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.BitmapFactory
import android.net.ConnectivityManager
import android.net.Network
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.trackit.FirebaseInit
import com.trackit.TrackItApp
import com.trackit.data.Direction
import com.trackit.data.Fingerprint
import com.trackit.data.FirebaseSync
import com.trackit.data.InboxScanner
import com.trackit.data.OcrParseResult
import com.trackit.data.OcrService
import com.trackit.data.QuarantineSmsEntity
import com.trackit.data.SettingsStore
import com.trackit.data.SmsParser
import com.trackit.data.TransactionEntity
import com.trackit.data.TransactionSource
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.util.Locale
import java.util.UUID

class TrackItViewModel(application: Application) : AndroidViewModel(application) {
    private val app: TrackItApp = application as TrackItApp
    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state.asStateFlow()

    private val connectivityManager =
        app.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var lastScreenshotUri: Uri? = null

    init {
        val ctx = app.applicationContext
        val user = runCatching { FirebaseAuth.getInstance().currentUser }.getOrNull()
        _state.value = UiState(
            themeMode = SettingsStore.getTheme(ctx),
            smsAutoSync = SettingsStore.isSmsAutoSyncEnabled(ctx),
            allowedSenders = SettingsStore.getAllowedSenders(ctx),
            userEmail = user?.email ?: user?.uid,
            uid = user?.uid,
            firebaseConfigured = FirebaseInit.isConfigured(ctx)
        )

        viewModelScope.launch {
            app.transactionDao.observeAll().collect { txs ->
                _state.update { it.copy(transactions = txs.map(::toUi)) }
            }
        }
        viewModelScope.launch {
            app.quarantineSmsDao.observeAll().collect { items ->
                _state.update { it.copy(quarantine = items.map(::toUi)) }
            }
        }
        registerNetworkSync()
    }

    private fun registerNetworkSync() {
        val cm = connectivityManager ?: return
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                if (_state.value.uid != null && !_state.value.syncing) {
                    Handler(Looper.getMainLooper()).post { syncNow() }
                }
            }
        }
        networkCallback = callback
        runCatching { cm.registerDefaultNetworkCallback(callback) }
            .onFailure { networkCallback = null }
    }

    override fun onCleared() {
        networkCallback?.let { cb ->
            runCatching { connectivityManager?.unregisterNetworkCallback(cb) }
        }
        networkCallback = null
        super.onCleared()
    }

    private fun toUi(t: TransactionEntity): UiTransaction =
        UiTransaction(t.id, t.amount, t.direction, t.merchant, t.occurredAt, t.accountHint, t.source)

    private fun toUi(q: QuarantineSmsEntity): UiQuarantine =
        UiQuarantine(q.id, q.sender, q.body, q.receivedAt, q.reason, q.parsedAmount, q.parsedDirection)

    private fun semanticKey(amount: Double, direction: Direction, occurredAt: Long, merchant: String): String {
        val amt = String.format(Locale.US, "%.2f", amount)
        val bucket = occurredAt / 60000L
        val norm = Fingerprint.normalizeMerchant(merchant)
        return "${direction.name}|$amt|$bucket|$norm"
    }

    // ---- Ledger filters ----

    fun setQuery(query: String) {
        _state.update { it.copy(query = query) }
    }

    fun setSourceFilter(filter: SourceFilter) {
        _state.update { it.copy(sourceFilter = filter) }
    }

    // ---- Manual entry ----

    fun addManualTransaction(
        amount: Double,
        direction: Direction,
        merchant: String,
        accountHint: String
    ) {
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val hint = accountHint.ifBlank { "XX0000" }
            val fp = Fingerprint.compute(amount, direction, now / 60000L, hint)
            val existing = withContext(Dispatchers.IO) { app.transactionDao.findByFingerprint(fp) }
            if (existing == null) {
                val tx = TransactionEntity(
                    id = UUID.randomUUID().toString(),
                    amount = amount,
                    direction = direction,
                    merchant = merchant.ifBlank { "Manual entry" },
                    occurredAt = now,
                    accountHint = hint,
                    source = TransactionSource.MANUAL,
                    fingerprint = fp,
                    updatedAt = now,
                    isSynced = false
                )
                withContext(Dispatchers.IO) { app.transactionDao.insert(tx) }
                _state.update { it.copy(statusMessage = "Added manually") }
                maybeAutoSync()
            } else {
                _state.update { it.copy(statusMessage = "Duplicate transaction ignored") }
            }
        }
    }

    // ---- Needs Review (quarantine) ----

    fun approveQuarantine(id: String) {
        viewModelScope.launch {
            val q = withContext(Dispatchers.IO) { app.quarantineSmsDao.findById(id) } ?: return@launch
            val amount = q.parsedAmount ?: return@launch
            val direction = runCatching { Direction.valueOf(q.parsedDirection ?: "") }.getOrNull() ?: return@launch
            val hint = SmsParser.accountHintFor(q.body) ?: "XX0000"
            val fp = Fingerprint.compute(amount, direction, q.receivedAt / 60000L, hint)
            val tx = TransactionEntity(
                id = fp,
                amount = amount,
                direction = direction,
                merchant = q.sender,
                occurredAt = q.receivedAt,
                accountHint = hint,
                source = TransactionSource.SMS,
                fingerprint = fp,
                updatedAt = System.currentTimeMillis(),
                isSynced = false
            )
            withContext(Dispatchers.IO) {
                app.transactionDao.insert(tx)
                app.quarantineSmsDao.delete(q)
            }
            _state.update { it.copy(statusMessage = "Approved — moved to ledger") }
            maybeAutoSync()
        }
    }

    fun dismissQuarantine(id: String) {
        viewModelScope.launch {
            val q = withContext(Dispatchers.IO) { app.quarantineSmsDao.findById(id) } ?: return@launch
            withContext(Dispatchers.IO) { app.quarantineSmsDao.delete(q) }
        }
    }

    // ---- Screenshot OCR ----

    fun onScreenshot(uri: Uri) {
        lastScreenshotUri = uri
        viewModelScope.launch {
            val parseResult = withContext(Dispatchers.IO) {
                val bitmap = runCatching {
                    app.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                }.getOrNull() ?: return@withContext null
                try {
                    OcrService.parse(bitmap)
                } catch (_: Exception) {
                    OcrParseResult(
                        rows = emptyList(),
                        skippedFailed = 0,
                        totalLines = 0,
                        sampleLines = emptyList(),
                        rawText = ""
                    )
                } finally {
                    bitmap.recycle()
                }
            }
            if (parseResult == null) {
                _state.update {
                    it.copy(
                        ocrPreview = emptyList(),
                        ocrSelected = emptySet(),
                        ocrDebug = OcrDebugInfo(
                            rawText = "",
                            totalLines = 0,
                            sampleLines = emptyList(),
                            skippedFailed = 0,
                            reason = "Could not read that image."
                        ),
                        statusMessage = "Could not read that image"
                    )
                }
                return@launch
            }

            val existingFingerprints = withContext(Dispatchers.IO) {
                app.transactionDao.allFingerprints().toSet()
            }
            val existingSemanticKeys = _state.value.transactions.map { tx ->
                semanticKey(tx.amount, tx.direction, tx.occurredAt, tx.merchant)
            }.toSet()

            val seenFingerprints = existingFingerprints.toMutableSet()
            val seenSemantic = existingSemanticKeys.toMutableSet()
            val preview = parseResult.rows.map { row ->
                val fp = Fingerprint.computeOcr(row.amount, row.direction, row.occurredAt, row.merchant)
                val semantic = semanticKey(row.amount, row.direction, row.occurredAt, row.merchant)
                val dupByFp = fp in seenFingerprints
                val dupBySemantic = semantic in seenSemantic
                val isDup = dupByFp || dupBySemantic
                seenFingerprints.add(fp)
                seenSemantic.add(semantic)
                OcrPreviewItem(
                    merchant = row.merchant,
                    amount = row.amount,
                    direction = row.direction,
                    occurredAt = row.occurredAt,
                    fingerprint = fp,
                    accountHint = "OCR:${Fingerprint.normalizeMerchant(row.merchant).take(24)}",
                    isDuplicate = isDup,
                    duplicateReason = when {
                        dupByFp -> "Already in ledger"
                        dupBySemantic -> "Matches existing/duplicate row"
                        else -> null
                    }
                )
            }

            val selected = preview.mapIndexedNotNull { index, item -> if (!item.isDuplicate) index else null }.toSet()
            val debug = if (preview.isEmpty()) {
                OcrDebugInfo(
                    rawText = parseResult.rawText,
                    totalLines = parseResult.totalLines,
                    sampleLines = parseResult.sampleLines,
                    skippedFailed = parseResult.skippedFailed,
                    reason = when {
                        parseResult.totalLines == 0 -> "OCR returned no readable text."
                        parseResult.skippedFailed > 0 && parseResult.rows.isEmpty() -> "Only failed/pending rows were detected."
                        else -> "OCR found text but no transaction rows matched."
                    }
                )
            } else null

            _state.update {
                it.copy(
                    ocrPreview = preview,
                    ocrSelected = selected,
                    ocrDebug = debug,
                    statusMessage = when {
                        preview.isEmpty() && parseResult.totalLines > 0 -> "No transactions matched (${parseResult.totalLines} OCR lines)"
                        preview.isEmpty() -> "No text found in that screenshot"
                        else -> "Found ${preview.size} row(s) (${selected.size} new)"
                    }
                )
            }
        }
    }

    fun retryLastScreenshot() {
        val uri = lastScreenshotUri ?: return
        onScreenshot(uri)
    }

    fun toggleOcrSelection(index: Int) {
        _state.update { current ->
            val selected = current.ocrSelected
            current.copy(
                ocrSelected = if (index in selected) selected - index else selected + index
            )
        }
    }

    fun selectAllOcrNonDuplicates() {
        _state.update { current ->
            current.copy(
                ocrSelected = current.ocrPreview.mapIndexedNotNull { i, item -> if (!item.isDuplicate) i else null }.toSet()
            )
        }
    }

    fun clearOcrSelection() {
        _state.update { it.copy(ocrSelected = emptySet()) }
    }

    fun updateOcrItem(index: Int, merchant: String, amount: Double, direction: Direction) {
        _state.update { current ->
            val items = current.ocrPreview.toMutableList()
            val old = items.getOrNull(index) ?: return@update current
            val fp = Fingerprint.computeOcr(amount, direction, old.occurredAt, merchant)
            val existingFingerprints = current.transactions.map {
                // for OCR rows fingerprint is stable; for others compute semantic
                it.id
            }.toSet() + current.transactions.map {
                Fingerprint.computeOcr(it.amount, it.direction, it.occurredAt, it.merchant)
            }.toSet()
            val knownSemantic = current.transactions.map { semanticKey(it.amount, it.direction, it.occurredAt, it.merchant) }.toSet()
            val otherPreviewSemantic = current.ocrPreview.mapIndexedNotNull { i, p -> if (i == index) null else semanticKey(p.amount, p.direction, p.occurredAt, p.merchant) }.toSet()
            val semantic = semanticKey(amount, direction, old.occurredAt, merchant)
            val duplicate = (fp in existingFingerprints && fp != old.fingerprint) || semantic in knownSemantic || semantic in otherPreviewSemantic
            items[index] = old.copy(
                merchant = merchant,
                amount = amount,
                direction = direction,
                fingerprint = fp,
                accountHint = "OCR:${Fingerprint.normalizeMerchant(merchant).take(24)}",
                isDuplicate = old.isDuplicate || duplicate,
                duplicateReason = when {
                    old.isDuplicate -> old.duplicateReason
                    duplicate -> "Matches another row"
                    else -> null
                }
            )
            current.copy(ocrPreview = items)
        }
    }

    fun confirmOcrSelection() {
        val current = _state.value
        val selected = current.ocrSelected.sorted().mapNotNull { idx -> current.ocrPreview.getOrNull(idx) }
        viewModelScope.launch {
            val now = System.currentTimeMillis()
            val entities = selected.map { item ->
                TransactionEntity(
                    id = item.fingerprint, // deterministic for OCR dedupe across imports/backups
                    amount = item.amount,
                    direction = item.direction,
                    merchant = item.merchant.ifBlank { "UPI transaction" },
                    occurredAt = item.occurredAt,
                    accountHint = item.accountHint,
                    source = TransactionSource.OCR,
                    fingerprint = item.fingerprint,
                    updatedAt = now,
                    isSynced = false
                )
            }
            val inserted = if (entities.isEmpty()) 0 else withContext(Dispatchers.IO) {
                val before = app.transactionDao.allFingerprints().toSet()
                app.transactionDao.insertAll(entities)
                entities.count { it.fingerprint !in before }
            }
            _state.update {
                it.copy(
                    ocrPreview = emptyList(),
                    ocrSelected = emptySet(),
                    ocrDebug = null,
                    statusMessage = when {
                        entities.isEmpty() -> "No rows selected"
                        inserted == 0 -> "All selected rows were duplicates"
                        else -> "Imported $inserted row(s)${if (inserted < entities.size) ", ${entities.size - inserted} duplicates skipped" else ""}"
                    }
                )
            }
            if (inserted > 0) maybeAutoSync()
        }
    }

    fun cancelOcrPreview() {
        _state.update { it.copy(ocrPreview = emptyList(), ocrSelected = emptySet(), ocrDebug = null) }
    }

    fun dismissOcrDebug() {
        _state.update { it.copy(ocrDebug = null) }
    }

    fun copyOcrDebug() {
        val debug = _state.value.ocrDebug ?: return
        val cm = app.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        val payload = buildString {
            appendLine("TrackIt OCR debug")
            appendLine("Reason: ${debug.reason}")
            appendLine("Lines: ${debug.totalLines}")
            appendLine("Skipped failed/pending: ${debug.skippedFailed}")
            appendLine()
            appendLine("Sample lines:")
            debug.sampleLines.forEach { appendLine("- $it") }
            appendLine()
            appendLine("Raw OCR text:")
            appendLine(debug.rawText.ifBlank { "(empty)" })
        }
        cm.setPrimaryClip(ClipData.newPlainText("TrackIt OCR debug", payload))
        _state.update { it.copy(statusMessage = "OCR debug copied") }
    }

    private fun maybeAutoSync() {
        val current = _state.value
        if (current.firebaseConfigured && current.uid != null && !current.syncing) {
            syncNow()
        }
    }

    // ---- SMS inbox scan ----

    fun rescanInbox() {
        viewModelScope.launch {
            _state.update { it.copy(statusMessage = "Scanning SMS inbox…") }
            try {
                withContext(Dispatchers.IO) { InboxScanner.scan(app.applicationContext) }
                _state.update { it.copy(statusMessage = "Inbox scan complete") }
                maybeAutoSync()
            } catch (e: SecurityException) {
                _state.update { it.copy(statusMessage = "SMS permission required to scan inbox") }
            } catch (e: Exception) {
                _state.update { it.copy(statusMessage = "Inbox scan failed") }
            }
        }
    }

    open fun setSmsAutoSync(enabled: Boolean) {
        SettingsStore.setSmsAutoSyncEnabled(app, enabled)
        _state.update { it.copy(smsAutoSync = enabled) }
    }

    fun addAllowedSender(sender: String) {
        val clean = sender.trim()
        if (clean.isEmpty()) return
        SettingsStore.addAllowedSender(app, clean)
        _state.update { it.copy(allowedSenders = SettingsStore.getAllowedSenders(app)) }
    }

    fun removeAllowedSender(sender: String) {
        SettingsStore.removeAllowedSender(app, sender)
        _state.update { it.copy(allowedSenders = SettingsStore.getAllowedSenders(app)) }
    }

    // ---- Theme ----

    fun setTheme(mode: String) {
        SettingsStore.setTheme(app, mode)
        _state.update { it.copy(themeMode = mode) }
    }

    // ---- Cloud sync ----

    fun onAppResume() {
        val user = runCatching { FirebaseAuth.getInstance().currentUser }.getOrNull()
        val configured = FirebaseInit.isConfigured(app)
        _state.update {
            it.copy(
                userEmail = user?.email ?: user?.uid,
                uid = user?.uid,
                firebaseConfigured = configured
            )
        }
        if (configured && user != null && !_state.value.syncing) syncNow()
    }

    fun onGoogleIdToken(idToken: String) {
        viewModelScope.launch {
            _state.update { it.copy(statusMessage = "Signing in…") }
            try {
                val credential = GoogleAuthProvider.getCredential(idToken, null)
                val result = FirebaseAuth.getInstance().signInWithCredential(credential).await()
                val user = result.user
                _state.update {
                    it.copy(
                        userEmail = user?.email ?: user?.uid,
                        uid = user?.uid,
                        firebaseConfigured = FirebaseInit.isConfigured(app),
                        statusMessage = "Signed in as ${user?.email ?: "Google user"}"
                    )
                }
                if (user != null) syncNow()
            } catch (e: Exception) {
                _state.update {
                    it.copy(statusMessage = "Google sign-in failed: ${e.message ?: "check Firebase setup"}")
                }
            }
        }
    }

    fun signOut() {
        runCatching { FirebaseAuth.getInstance().signOut() }
        _state.update { it.copy(userEmail = null, uid = null, statusMessage = "Signed out") }
    }

    fun syncNow() {
        val current = _state.value
        if (current.syncing) return
        if (!current.firebaseConfigured) {
            _state.update {
                it.copy(statusMessage = "Offline mode — add app/google-services.json to enable cloud sync")
            }
            return
        }
        if (current.uid == null) {
            _state.update { it.copy(statusMessage = "Sign in with Google to enable cloud sync") }
            return
        }
        viewModelScope.launch {
            _state.update { it.copy(syncing = true, statusMessage = "Syncing…") }
            try {
                val unsynced = withContext(Dispatchers.IO) { app.transactionDao.getUnsynced() }
                if (unsynced.isEmpty()) {
                    _state.update { it.copy(syncing = false, statusMessage = "Ledger is up to date") }
                    return@launch
                }
                withContext(Dispatchers.IO) { FirebaseSync.syncTransactions(unsynced) }
                withContext(Dispatchers.IO) { app.transactionDao.markSynced(unsynced.map { it.id }) }
                _state.update {
                    it.copy(syncing = false, statusMessage = "Synced ${unsynced.size} transaction(s)")
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(syncing = false, statusMessage = "Sync failed: ${e.message ?: "check connection"}")
                }
            }
        }
    }

    // ---- CSV export ----

    fun exportCsv(uri: Uri) {
        viewModelScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val txs = app.transactionDao.getAll()
                    val sb = StringBuilder("id,amount,direction,merchant,occurredAt,accountHint,source,fingerprint,updatedAt,isSynced\n")
                    for (t in txs) {
                        sb.append(
                            listOf(
                                t.id,
                                String.format(Locale.US, "%.2f", t.amount),
                                t.direction.name,
                                csvEscape(t.merchant),
                                t.occurredAt.toString(),
                                csvEscape(t.accountHint),
                                t.source.name,
                                t.fingerprint,
                                t.updatedAt.toString(),
                                t.isSynced.toString()
                            ).joinToString(",")
                        ).append('\n')
                    }
                    app.contentResolver.openOutputStream(uri)?.use { out ->
                        out.write(sb.toString().toByteArray(Charsets.UTF_8))
                    } ?: throw IllegalStateException("Could not open output file")
                }
                _state.update { it.copy(statusMessage = "CSV backup exported") }
            } catch (e: Exception) {
                _state.update { it.copy(statusMessage = "Export failed: ${e.message ?: "unknown error"}") }
            }
        }
    }

    private fun csvEscape(value: String): String =
        if (value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
            "\"" + value.replace("\"", "\"\"") + "\""
        } else {
            value
        }

    fun setStatusMessage(message: String) {
        _state.update { it.copy(statusMessage = message) }
    }
}
