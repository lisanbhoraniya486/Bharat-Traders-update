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
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.example.R
import com.example.data.export.ExportService
import com.example.data.model.AuditLog
import com.example.data.model.BackupFrequency
import com.example.data.model.BusinessProfile
import com.example.data.model.LedgerTransaction
import com.example.data.model.Worker
import com.example.data.repository.LedgerRepository
import com.example.data.util.MoneyUtil
import com.google.firebase.Firebase
import com.google.firebase.auth.auth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FirebaseFirestore
import kotlinx.coroutines.tasks.await
import java.util.concurrent.TimeUnit

/**
 * Real unattended background Google Drive backup worker (Mode B).
 * Runs Daily or Weekly when connected to the internet, retries with exponential backoff,
 * records history in Firestore, and notifies the owner on success or failure.
 */
class DriveAutoBackupWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        if (!KeystoreSecretStore.isAutoDriveEnabled(applicationContext)) return Result.success()
        val user = Firebase.auth.currentUser ?: run {
            postNotification("Auto-Backup Skipped", "Sign in to Bharat Hisab to run scheduled cloud backup.")
            return Result.success()
        }
        val passphrase = KeystoreSecretStore.loadBackupPassphrase(applicationContext)
        if (passphrase.isNullOrBlank()) {
            postNotification("Auto-Backup Needs Passphrase", "Open Backup settings and set an encryption passphrase.")
            return Result.failure()
        }

        val db = FirebaseFirestore.getInstance(applicationContext.getString(R.string.firestore_database_id))
        val repo = LedgerRepository(db)

        return try {
            val authState = GoogleDriveBackupService.checkOrRequestAuthorization(applicationContext)
            if (authState !is DriveAuthState.Authorized) {
                val msg = when (authState) {
                    is DriveAuthState.NeedsConsent -> "Google Drive permission expired — open Backup to reconnect."
                    is DriveAuthState.Error -> authState.message
                }
                repo.recordBackupAttempt(
                    actorEmail = user.email.orEmpty(),
                    fileName = "auto_backup_auth_error.enc.json",
                    encrypted = true,
                    workerCount = 0,
                    transactionCount = 0,
                    checksum = "",
                    status = "failed",
                    errorMessage = msg
                )
                postNotification("Google Drive Backup Failed", msg)
                return Result.failure()
            }

            val root = db.collection("users").document(user.uid)
            val profile = root.collection("profile").document("main").get().await()
                .toObject(BusinessProfile::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
                ?: BusinessProfile(ownerId = user.uid, ownerEmail = user.email.orEmpty())
            val workers = root.collection("workers").get().await()
                .toObjects(Worker::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            val txs = root.collection("transactions").get().await()
                .toObjects(LedgerTransaction::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)
            val logs = root.collection("auditLogs").limit(250).get().await()
                .toObjects(AuditLog::class.java, DocumentSnapshot.ServerTimestampBehavior.ESTIMATE)

            val (plainJson, plainChecksum) = ExportService.buildBackupJsonV2(
                ownerId = user.uid,
                profile = profile,
                workers = workers,
                transactions = txs,
                auditLogs = logs
            )
            val encryptedJson = ExportService.encryptAesGcmV2(
                plainText = plainJson,
                ownerId = user.uid,
                workerCount = workers.size,
                txCount = txs.size,
                auditCount = logs.size,
                passphrase = passphrase
            )
            // Keep local safety snapshot before uploading
            ExportService.saveSafetySnapshot(applicationContext, encryptedJson)

            val stamp = MoneyUtil.todayISO().replace("-", "") + "_" + MoneyUtil.nowTimeHHMM().replace(":", "")
            val fileName = "Bharat_Traders_AutoBackup_$stamp.enc.json"
            val uploaded = GoogleDriveBackupService.uploadVersionedBackup(
                accessToken = authState.accessToken,
                fileName = fileName,
                jsonContent = encryptedJson
            )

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
            postNotification(
                "Drive Backup Complete",
                "Saved ${workers.size} workers & ${txs.size} transactions to Google Drive."
            )
            Result.success()
        } catch (e: Exception) {
            val errMsg = e.localizedMessage ?: "Auto-backup upload error."
            runCatching {
                repo.recordBackupAttempt(
                    actorEmail = user.email.orEmpty(),
                    fileName = "auto_backup_failed.enc.json",
                    encrypted = true,
                    workerCount = 0,
                    transactionCount = 0,
                    checksum = "",
                    status = "failed",
                    errorMessage = errMsg
                )
            }
            if (runAttemptCount < 3) {
                Result.retry()
            } else {
                postNotification("Drive Backup Failed", errMsg)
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
        private const val CHANNEL_ID = "bharat_hisab_backups"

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
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
                .build()
            wm.enqueueUniquePeriodicWork(UNIQUE_NAME, ExistingPeriodicWorkPolicy.UPDATE, req)
            KeystoreSecretStore.setAutoDriveConfig(context, true, frequency.value)
        }
    }
}
