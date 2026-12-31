package com.example.data.drive

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.example.R
import com.example.data.export.ExportService
import com.example.data.model.AuditLog
import com.example.data.model.BackupFrequency
import com.example.data.model.BusinessProfile
import com.example.data.model.LedgerTransaction
import com.example.data.model.Worker
import com.example.data.repository.LedgerRepository
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await
import java.util.concurrent.TimeUnit

/**
 * Automatic Google Drive backup worker (Mode B).
 * - Runs on schedule (Daily / Weekly) AND automatically whenever any data changes in the app
 *   (debounced 15s via [enqueueDebouncedUpdate]).
 * - ALWAYS updates the SAME existing backup file in Drive via PATCH (no duplicate files).
 * - Retries with exponential backoff, records history in Firestore, and notifies the owner.
 */
class DriveAutoBackupWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val trigger = inputData.getString(KEY_TRIGGER_SOURCE) ?: TRIGGER_SCHEDULED
        val isAutoUpdate = trigger == TRIGGER_AUTO_UPDATE

        if (isAutoUpdate && !KeystoreSecretStore.isAutoBackupOnChangeEnabled(applicationContext)) {
            return Result.success()
        }
        if (!isAutoUpdate && !KeystoreSecretStore.isAutoDriveEnabled(applicationContext)) {
            return Result.success()
        }

        val user = Firebase.auth.currentUser ?: run {
            if (!isAutoUpdate) {
                postNotification("Auto-Backup Skipped", "Sign in to Bharat Hisab to run scheduled cloud backup.")
            }
            return Result.success()
        }

        val passphrase = KeystoreSecretStore.loadBackupPassphrase(applicationContext)
        if (passphrase.isNullOrBlank()) {
            if (!isAutoUpdate) {
                postNotification("Auto-Backup Needs Passphrase", "Open Backup settings and set an encryption passphrase.")
            }
            return if (isAutoUpdate) Result.success() else Result.failure()
        }

        val db = FirebaseFirestore.getInstance(applicationContext.getString(R.string.firestore_database_id))
        val repo = LedgerRepository(db)

        return try {
            val authState = GoogleDriveBackupService.checkOrRequestAuthorization(applicationContext)
            if (authState !is DriveAuthState.Authorized) {
                val msg = when (authState) {
                    is DriveAuthState.NeedsConsent -> "Google Drive permission required — open Backup to reconnect."
                    is DriveAuthState.Error -> authState.message
                }
                repo.recordBackupAttempt(
                    actorEmail = user.email.orEmpty(),
                    fileName = CANONICAL_BACKUP_FILE_NAME,
                    encrypted = true,
                    workerCount = 0,
                    transactionCount = 0,
                    checksum = "",
                    status = "failed",
                    errorMessage = if (isAutoUpdate) "Auto-update: $msg" else msg
                )
                if (!isAutoUpdate) {
                    postNotification("Google Drive Backup Failed", msg)
                }
                return Result.failure()
            }

            val root = db.collection("users").document(user.uid)
            val profile = root.collection("profile").document("main").get().await()
                .toObject(BusinessProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                ?: BusinessProfile(ownerId = user.uid, ownerEmail = user.email.orEmpty())
            val workers = root.collection("workers")
                .whereEqualTo("ownerId", user.uid)
                .get().await()
                .documents.mapNotNull { doc ->
                    doc.toObject(Worker::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        ?.let { if (it.id.isBlank()) it.copy(id = doc.id) else it }
                }
            val txs = root.collection("transactions")
                .whereEqualTo("ownerId", user.uid)
                .get().await()
                .documents.mapNotNull { doc ->
                    doc.toObject(LedgerTransaction::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        ?.let { if (it.id.isBlank()) it.copy(id = doc.id) else it }
                }
            val logs = root.collection("auditLogs")
                .whereEqualTo("ownerId", user.uid)
                .limit(250)
                .get().await()
                .documents.mapNotNull { doc ->
                    doc.toObject(AuditLog::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                        ?.let { if (it.id.isBlank()) it.copy(id = doc.id) else it }
                }

            val apmcRepo = com.example.data.repository.ApmcRepository(db)
            val apmcSnapshot = apmcRepo.fetchBackupSnapshot(user.uid)

            val preferredFileId = KeystoreSecretStore.loadDriveBackupFileId(applicationContext)
                .ifBlank { profile.driveBackupFileId }
            val preferredFolderId = KeystoreSecretStore.loadDriveFolderId(applicationContext)
                .ifBlank { profile.driveFolderId }

            // Safety guard: never wipe an existing valid backup file with a completely empty dataset
            if (workers.isEmpty() && txs.isEmpty() && apmcSnapshot.totalRecords == 0 && preferredFileId.isNotBlank()) {
                return Result.success()
            }

            val (plainJson, plainChecksum) = ExportService.buildBackupJsonV3(
                ownerId = user.uid,
                profile = profile,
                workers = workers,
                transactions = txs,
                auditLogs = logs,
                apmc = apmcSnapshot
            )
            val encryptedJson = ExportService.encryptAesGcmV3(
                plainText = plainJson,
                ownerId = user.uid,
                workerCount = workers.size,
                txCount = txs.size,
                auditCount = logs.size,
                apmcCounts = apmcSnapshot.collectionCounts(),
                passphrase = passphrase
            )
            // Keep local safety snapshot before updating Drive
            ExportService.saveSafetySnapshot(applicationContext, encryptedJson)

            val targetName = profile.lastBackupFileName
                .takeIf { it.isNotBlank() && it.endsWith(".json") }
                ?: CANONICAL_BACKUP_FILE_NAME

            val uploaded = GoogleDriveBackupService.upsertSingleBackupFile(
                accessToken = authState.accessToken,
                preferredFileId = preferredFileId,
                preferredFolderId = preferredFolderId,
                fileName = targetName,
                jsonContent = encryptedJson
            )

            // Cache the exact single Drive fileId/folderId locally for offline/cold background updates
            KeystoreSecretStore.saveDriveBackupFileId(applicationContext, uploaded.fileId)
            if (uploaded.folderId.isNotBlank()) {
                KeystoreSecretStore.saveDriveFolderId(applicationContext, uploaded.folderId)
            }

            val actionLabel = if (uploaded.updatedExisting) "updated existing file" else "created canonical file"
            repo.recordBackupAttempt(
                actorEmail = user.email.orEmpty(),
                fileName = uploaded.fileName,
                encrypted = true,
                workerCount = workers.size,
                transactionCount = txs.size,
                checksum = plainChecksum,
                status = "success",
                driveFileId = uploaded.fileId,
                driveFolderId = uploaded.folderId
            )
            if (!isAutoUpdate) {
                postNotification(
                    "Drive Backup Complete",
                    "Synced ${workers.size} workers, ${txs.size} tx, ${apmcSnapshot.totalRecords} APMC records ($actionLabel)."
                )
            }
            Result.success()
        } catch (e: Exception) {
            val errMsg = e.localizedMessage ?: "Auto-backup upload error."
            runCatching {
                repo.recordBackupAttempt(
                    actorEmail = user.email.orEmpty(),
                    fileName = CANONICAL_BACKUP_FILE_NAME,
                    encrypted = true,
                    workerCount = 0,
                    transactionCount = 0,
                    checksum = "",
                    status = "failed",
                    errorMessage = if (isAutoUpdate) "Auto-update: $errMsg" else errMsg
                )
            }
            if (runAttemptCount < 3) {
                Result.retry()
            } else {
                if (!isAutoUpdate) {
                    postNotification("Drive Backup Failed", errMsg)
                }
                Result.failure()
            }
        }
    }

    private fun postNotification(title: String, message: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                applicationContext,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return
        }
        val nm = applicationContext.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val ch = NotificationChannel(CHANNEL_ID, "Cloud Backups", NotificationManager.IMPORTANCE_DEFAULT)
            nm.createNotificationChannel(ch)
        }
        val notif = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(message)
            .setStyle(NotificationCompat.BigTextStyle().bigText(message))
            .setAutoCancel(true)
            .build()
        NotificationManagerCompat.from(applicationContext).notify(1042, notif)
    }

    companion object {
        private const val UNIQUE_NAME = "bharat_hisab_drive_auto_backup"
        private const val UNIQUE_DEBOUNCED_NAME = "bharat_hisab_drive_auto_update_on_change"
        private const val CHANNEL_ID = "bharat_hisab_backups"
        private const val KEY_TRIGGER_SOURCE = "trigger_source"
        private const val TRIGGER_SCHEDULED = "scheduled"
        private const val TRIGGER_AUTO_UPDATE = "auto_update"

        fun schedule(context: Context, frequency: BackupFrequency) {
            val wm = WorkManager.getInstance(context.applicationContext)
            if (frequency == BackupFrequency.OFF || frequency == BackupFrequency.ONCE) {
                wm.cancelUniqueWork(UNIQUE_NAME)
                KeystoreSecretStore.setAutoDriveConfig(context, false, frequency.value)
                return
            }
            val intervalDays = if (frequency == BackupFrequency.WEEKLY || frequency == BackupFrequency.WEEKEND) 7L else 1L
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val req = PeriodicWorkRequestBuilder<DriveAutoBackupWorker>(intervalDays, TimeUnit.DAYS)
                .setConstraints(constraints)
                .setInputData(workDataOf(KEY_TRIGGER_SOURCE to TRIGGER_SCHEDULED))
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
                .build()
            wm.enqueueUniquePeriodicWork(UNIQUE_NAME, ExistingPeriodicWorkPolicy.UPDATE, req)
            KeystoreSecretStore.setAutoDriveConfig(context, true, frequency.value)
        }

        /**
         * Triggers a debounced single-file Google Drive backup update whenever any data
         * changes in the app. Rapid consecutive edits coalesce into ONE upload.
         */
        fun enqueueDebouncedUpdate(context: Context, delaySeconds: Long = 15L) {
            val appCtx = context.applicationContext
            if (!KeystoreSecretStore.isAutoBackupOnChangeEnabled(appCtx)) return
            if (KeystoreSecretStore.loadBackupPassphrase(appCtx).isNullOrBlank()) return
            val constraints = Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build()
            val req = OneTimeWorkRequestBuilder<DriveAutoBackupWorker>()
                .setConstraints(constraints)
                .setInitialDelay(delaySeconds, TimeUnit.SECONDS)
                .setInputData(workDataOf(KEY_TRIGGER_SOURCE to TRIGGER_AUTO_UPDATE))
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
                .build()
            WorkManager.getInstance(appCtx)
                .enqueueUniqueWork(UNIQUE_DEBOUNCED_NAME, ExistingWorkPolicy.REPLACE, req)
        }
    }
}
