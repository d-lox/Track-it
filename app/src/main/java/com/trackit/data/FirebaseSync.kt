package com.trackit.data

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import kotlinx.coroutines.tasks.await

/**
 * Uploads structured ledger rows only (never raw SMS, never screenshots).
 * Spark-plan layout: users/{uid} with plan = "free",
 * and users/{uid}/transactions/{txId}.
 */
object FirebaseSync {
    suspend fun syncTransactions(transactions: List<TransactionEntity>) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid
            ?: throw IllegalStateException("Sign in with Google before syncing")
        val db = FirebaseFirestore.getInstance()
        val userRef = db.collection("users").document(uid)
        userRef.set(mapOf("plan" to "free"), SetOptions.merge()).await()

        val collection = userRef.collection("transactions")
        transactions.chunked(400).forEach { chunk ->
            val batch = db.batch()
            for (t in chunk) {
                val data = mapOf(
                    "id" to t.id,
                    "amount" to t.amount,
                    "direction" to t.direction.name,
                    "merchant" to t.merchant,
                    "occurredAt" to t.occurredAt,
                    "accountHint" to t.accountHint,
                    "source" to t.source.name,
                    "fingerprint" to t.fingerprint,
                    "updatedAt" to t.updatedAt,
                    "isSynced" to true
                )
                batch.set(collection.document(t.id), data)
            }
            batch.commit().await()
        }
    }
}
