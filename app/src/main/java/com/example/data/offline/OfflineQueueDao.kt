package com.example.data.offline

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface OfflineQueueDao {

    @Query("SELECT * FROM offline_tx_queue WHERE ownerId = :ownerId ORDER BY createdAtMs DESC")
    fun observeAllForOwner(ownerId: String): Flow<List<QueuedOperationEntity>>

    @Query("SELECT * FROM offline_tx_queue WHERE ownerId = :ownerId AND status IN ('PENDING_SYNC', 'FAILED') ORDER BY createdAtMs ASC")
    suspend fun getPendingFifo(ownerId: String): List<QueuedOperationEntity>

    @Query("SELECT * FROM offline_tx_queue WHERE clientRequestId = :requestId LIMIT 1")
    suspend fun findByClientRequestId(requestId: String): QueuedOperationEntity?

    @Query("SELECT * FROM offline_tx_queue WHERE operationId = :opId LIMIT 1")
    suspend fun findById(opId: String): QueuedOperationEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(op: QueuedOperationEntity): Long

    @Query(
        "UPDATE offline_tx_queue SET status = :status, serverTxCode = :serverTxCode, " +
            "conflictMessage = :conflictMessage, serverSnapshotJson = :serverSnapshotJson, " +
            "lastError = :lastError, attemptCount = attemptCount + :incAttempt, updatedAtMs = :nowMs " +
            "WHERE operationId = :opId"
    )
    suspend fun updateStatus(
        opId: String,
        status: String,
        serverTxCode: String = "",
        conflictMessage: String = "",
        serverSnapshotJson: String = "",
        lastError: String = "",
        incAttempt: Int = 0,
        nowMs: Long = System.currentTimeMillis()
    )

    @Query("DELETE FROM offline_tx_queue WHERE operationId = :opId")
    suspend fun deleteById(opId: String)

    @Query("DELETE FROM offline_tx_queue WHERE ownerId = :ownerId AND status = 'SYNCED'")
    suspend fun clearSynced(ownerId: String)

    @Query("SELECT COUNT(*) FROM offline_tx_queue WHERE ownerId = :ownerId AND status IN ('PENDING_SYNC', 'SYNCING', 'CONFLICT', 'FAILED')")
    fun observeUnsyncedCount(ownerId: String): Flow<Int>
}

@Dao
interface ApmcOfflineQueueDao {

    @Query("SELECT * FROM offline_apmc_queue WHERE ownerId = :ownerId ORDER BY createdAtMs DESC")
    fun observeAllForOwner(ownerId: String): Flow<List<ApmcQueuedOperationEntity>>

    @Query("SELECT * FROM offline_apmc_queue WHERE ownerId = :ownerId AND status IN ('PENDING_SYNC', 'FAILED') ORDER BY createdAtMs ASC")
    suspend fun getPendingFifo(ownerId: String): List<ApmcQueuedOperationEntity>

    @Query("SELECT * FROM offline_apmc_queue WHERE idempotencyKey = :key LIMIT 1")
    suspend fun findByIdempotencyKey(key: String): ApmcQueuedOperationEntity?

    @Query("SELECT * FROM offline_apmc_queue WHERE operationId = :opId LIMIT 1")
    suspend fun findById(opId: String): ApmcQueuedOperationEntity?

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertIfAbsent(op: ApmcQueuedOperationEntity): Long

    @Query(
        "UPDATE offline_apmc_queue SET status = :status, serverDocCode = :serverDocCode, " +
            "conflictMessage = :conflictMessage, serverSnapshotJson = :serverSnapshotJson, " +
            "lastError = :lastError, attemptCount = attemptCount + :incAttempt, updatedAtMs = :nowMs " +
            "WHERE operationId = :opId"
    )
    suspend fun updateStatus(
        opId: String,
        status: String,
        serverDocCode: String = "",
        conflictMessage: String = "",
        serverSnapshotJson: String = "",
        lastError: String = "",
        incAttempt: Int = 0,
        nowMs: Long = System.currentTimeMillis()
    )

    @Query("DELETE FROM offline_apmc_queue WHERE operationId = :opId")
    suspend fun deleteById(opId: String)

    @Query("DELETE FROM offline_apmc_queue WHERE ownerId = :ownerId AND status = 'SYNCED'")
    suspend fun clearSynced(ownerId: String)

    @Query("SELECT COUNT(*) FROM offline_apmc_queue WHERE ownerId = :ownerId AND status IN ('PENDING_SYNC', 'SYNCING', 'CONFLICT', 'FAILED')")
    fun observeUnsyncedCount(ownerId: String): Flow<Int>
}
