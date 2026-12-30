package com.example.data.offline

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.R
import com.example.data.firebase.TrustedLedgerBackend
import com.example.data.model.LedgerTransaction
import com.example.data.model.Worker
import com.example.data.repository.LedgerRepository
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await
import java.util.concurrent.TimeUnit

class OfflineSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val user = Firebase.auth.currentUser ?: return Result.success()
        val db = FirebaseFirestore.getInstance(applicationContext.getString(R.string.firestore_database_id))
        val dao = OfflineQueueDatabase.getInstance(applicationContext).queueDao()
        if (dao.getPendingFifo(user.uid).isEmpty()) return Result.success()

        return try {
            val workers = db.collection("users").document(user.uid).collection("workers")
                .whereEqualTo("ownerId", user.uid)
                .get().await()
                .documents.mapNotNull { doc ->
                    doc.toObject(Worker::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        ?.let { if (it.id.isBlank()) it.copy(id = doc.id) else it }
                }
            val txs = db.collection("users").document(user.uid).collection("transactions")
                .whereEqualTo("ownerId", user.uid)
                .get().await()
                .documents.mapNotNull { doc ->
                    doc.toObject(LedgerTransaction::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        ?.let { if (it.id.isBlank()) it.copy(id = doc.id) else it }
                }

            val syncRepo = OfflineSyncRepository(
                dao = dao,
                backend = TrustedLedgerBackend(),
                ledgerRepo = LedgerRepository(db)
            )
            val report = syncRepo.flushPendingFifo(
                ownerId = user.uid,
                actorEmail = user.email.orEmpty(),
                workersSnapshot = workers,
                transactionsSnapshot = txs
            )
            if (report.failedCount > 0) Result.retry() else Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }

    companion object {
        private const val UNIQUE_NAME = "bharat_hisab_offline_sync"

        fun enqueueWhenOnline(context: Context) {
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val req = OneTimeWorkRequestBuilder<OfflineSyncWorker>()
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork(UNIQUE_NAME, ExistingWorkPolicy.KEEP, req)
        }
    }
}
