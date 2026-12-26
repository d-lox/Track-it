package com.trackit

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.SetOptions
import com.trackit.TransactionEntity

object FirebaseSync {
    suspend fun syncTransactions(transactions: List<TransactionEntity>) {
        val uid = FirebaseAuth.getInstance().currentUser?.uid ?: return
        val db = FirebaseFirestore.getInstance()
        val userRef = db.collection("users").document(uid)
        userRef.set(mapOf("plan" to "free"), SetOptions.merge())
        for (t in transactions) {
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
            db.collection("users").document(uid).collection("transactions").document(t.id).set(data)
        }
    }
}
