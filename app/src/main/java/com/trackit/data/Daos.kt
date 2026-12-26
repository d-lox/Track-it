package com.trackit.data

import androidx.room.*
import com.trackit.QuarantineSmsEntity
import com.trackit.TransactionEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface TransactionDao {
    @Query("SELECT * FROM transactions ORDER BY occurredAt DESC")
    fun observeAll(): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions WHERE fingerprint = :fingerprint")
    suspend fun findByFingerprint(fingerprint: String): List<TransactionEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insert(transaction: TransactionEntity)

    @Update
    suspend fun update(transaction: TransactionEntity)

    @Delete
    suspend fun delete(transaction: TransactionEntity)
}

@Dao
interface QuarantineSmsDao {
    @Query("SELECT * FROM quarantine_sms ORDER BY receivedAt DESC")
    fun observeAll(): Flow<List<QuarantineSmsEntity>>

    @Query("SELECT * FROM quarantine_sms WHERE id = :id")
    suspend fun findById(id: String): QuarantineSmsEntity?

    @Insert
    suspend fun insert(entity: QuarantineSmsEntity)

    @Delete
    suspend fun delete(entity: QuarantineSmsEntity)
}
