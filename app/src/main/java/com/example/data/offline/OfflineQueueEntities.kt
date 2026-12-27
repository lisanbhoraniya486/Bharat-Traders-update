package com.example.data.offline

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Durable Room entity for offline/queued financial operations.
 * Because Firestore transactions cannot execute while offline, every financial write
 * created while offline (or awaiting server confirmation) is stored here with a unique
 * clientRequestId to prevent duplicates and track optimistic concurrency conflicts.
 */
@Entity(
    tableName = "offline_tx_queue",
    indices = [
        Index(value = ["clientRequestId"], unique = true),
        Index(value = ["ownerId", "status", "createdAtMs"])
    ]
)
data class QueuedOperationEntity(
    @PrimaryKey val operationId: String,
    val ownerId: String,
    val clientRequestId: String,
    val operationType: String, // CREATE_TX | EDIT_TX | REVERSE_TX
    val targetTxId: String = "",
    val workerId: String,
    val workerCode: String,
    val workerName: String,
    val workerVillage: String,
    val txType: String, // CREDIT | DEBIT | PAYMENT
    val amountPaise: Long,
    val date: String, // YYYY-MM-DD (Asia/Kolkata)
    val time: String, // HH:mm (Asia/Kolkata)
    val description: String,
    val workDetails: String = "",
    val paymentMethod: String = "",
    val referenceNumber: String = "",
    val notes: String = "",
    val reversalReason: String = "",
    val expectedTxUpdatedAtMs: Long = 0L,
    val status: String = "PENDING_SYNC", // PENDING_SYNC | SYNCING | SYNCED | CONFLICT | FAILED
    val conflictMessage: String = "",
    val serverTxCode: String = "",
    val serverSnapshotJson: String = "",
    val attemptCount: Int = 0,
    val lastError: String = "",
    val createdAtMs: Long = System.currentTimeMillis(),
    val updatedAtMs: Long = System.currentTimeMillis()
)
