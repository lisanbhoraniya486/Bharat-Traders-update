package com.example.ui.screens

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.example.data.drive.CANONICAL_BACKUP_FILE_NAME
import com.example.data.drive.DriveAuthState
import com.example.data.drive.DriveAutoBackupWorker
import com.example.data.drive.GoogleDriveBackupService
import com.example.data.drive.KeystoreSecretStore
import com.example.data.export.ExportService
import com.example.data.i18n.tr
import com.example.data.model.AppLanguage
import com.example.data.model.AuditLog
import com.example.data.model.BackupFrequency
import com.example.data.model.BackupRecord
import com.example.data.model.BusinessProfile
import com.example.data.model.LedgerTransaction
import com.example.data.model.Worker
import com.example.data.util.MoneyUtil
import com.example.ui.components.EmptyStateCard
import com.example.ui.theme.Forest800
import com.example.ui.theme.Gold300
import com.example.ui.theme.IbmPlexMonoFamily
import com.example.ui.theme.LocalBrandPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun DriveBackupScreen(
    profile: BusinessProfile,
    workers: List<Worker>,
    transactions: List<LedgerTransaction>,
    auditLogs: List<AuditLog>,
    backupHistory: List<BackupRecord>,
    lang: AppLanguage,
    apmcSnapshot: com.example.data.export.ApmcBackupSnapshot = com.example.data.export.ApmcBackupSnapshot(),
    existingApmcIds: Map<String, Set<String>> = emptyMap(),
    onRecordBackup: (
        fileName: String,
        encrypted: Boolean,
        checksum: String,
        status: String,
        errorMessage: String,
        driveFileId: String,
        driveFolderId: String
    ) -> Unit,
    onRestoreJson: (String, String?, (String) -> Unit) -> Unit,
    onUpdateSchedule: (BackupFrequency) -> Unit
) {
    val palette = LocalBrandPalette.current
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // Mode A — Manual Encrypted Backup state
    var encryptEnabled by remember { mutableStateOf(true) }
    var passphrase by remember { mutableStateOf("") }
    var pendingSavePayload by remember { mutableStateOf<Triple<String, String, String>?>(null) }
    var manualStatus by remember { mutableStateOf<String?>(null) }
    var pendingRestoreRaw by remember { mutableStateOf<String?>(null) }
    var pendingRestorePreview by remember { mutableStateOf<com.example.data.export.BackupRestorePreview?>(null) }

    // Mode B — Automatic Cloud Backup (Google Drive OAuth + WorkManager) state
    var driveAccessToken by remember { mutableStateOf<String?>(null) }
    var driveAuthNotice by remember { mutableStateOf<String?>(null) }
    var isDriveBusy by remember { mutableStateOf(false) }
    var autoPassphraseSaved by remember {
        mutableStateOf(!KeystoreSecretStore.loadBackupPassphrase(context).isNullOrBlank())
    }
    var autoEnabled by remember { mutableStateOf(KeystoreSecretStore.isAutoDriveEnabled(context)) }
    var autoOnChange by remember { mutableStateOf(KeystoreSecretStore.isAutoBackupOnChangeEnabled(context)) }
    var linkedDriveFileId by remember(profile.driveBackupFileId) {
        mutableStateOf(
            KeystoreSecretStore.loadDriveBackupFileId(context).ifBlank { profile.driveBackupFileId }
        )
    }
    var selectedAutoFreq by remember {
        val raw = KeystoreSecretStore.getAutoDriveFrequency(context)
        mutableStateOf(
            if (raw == BackupFrequency.DAILY.value) BackupFrequency.DAILY
            else if (raw == BackupFrequency.WEEKLY.value) BackupFrequency.WEEKLY
            else BackupFrequency.OFF
        )
    }

    val notificationLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        driveAuthNotice = if (granted) {
            "Backup status notifications enabled."
        } else {
            "Notification permission denied — backups still run, check history log for status."
        }
    }

    val driveConsentLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val token = GoogleDriveBackupService.extractTokenFromIntent(context, result.data)
            if (!token.isNullOrBlank()) {
                driveAccessToken = token
                driveAuthNotice = "Google Drive connected with least-privilege drive.file access."
            } else {
                driveAuthNotice = "Google Drive consent completed, but no access token was returned."
            }
        } else {
            driveAuthNotice = "Google Drive permission was cancelled."
        }
    }

    val saveLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        val pending = pendingSavePayload ?: return@rememberLauncherForActivityResult
        val (fileName, content, checksum) = pending
        if (uri != null) {
            try {
                context.contentResolver.openOutputStream(uri)?.use { it.write(content.toByteArray(Charsets.UTF_8)) }
                onRecordBackup(fileName, encryptEnabled, checksum, "success", "", "", "")
                manualStatus = "Saved v3 backup $fileName (${workers.size} workers, ${transactions.size} tx, ${apmcSnapshot.totalRecords} APMC)."
            } catch (e: Exception) {
                onRecordBackup(fileName, encryptEnabled, checksum, "failed", e.localizedMessage ?: "Write failed", "", "")
                manualStatus = e.localizedMessage ?: "Backup write failed."
            }
        }
        pendingSavePayload = null
    }

    val openRestoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: ""
                val decoded = ExportService.decodeAndVerifyBackup(
                    rawJson = raw,
                    expectedOwnerId = profile.ownerId,
                    passphrase = passphrase.ifBlank { null }
                )
                when (decoded) {
                    is ExportService.BackupDecodeResult.Failure -> manualStatus = decoded.reason
                    is ExportService.BackupDecodeResult.Success -> {
                        pendingRestoreRaw = raw
                        pendingRestorePreview = com.example.data.export.ApmcBackupCodec.computeRestorePreview(
                            decoded = decoded,
                            existingWorkerIds = workers.map { it.id }.toSet(),
                            existingTxIds = transactions.map { it.id }.toSet(),
                            existingApmcIds = existingApmcIds
                        )
                    }
                }
            } catch (e: Exception) {
                manualStatus = e.localizedMessage ?: "Unable to read backup file."
            }
        }
    }

    pendingRestorePreview?.let { preview ->
        androidx.compose.material3.AlertDialog(
            onDismissRequest = {
                pendingRestorePreview = null
                pendingRestoreRaw = null
            },
            title = { Text("Preview Backup Restore (v${preview.schemaVersion})") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        "Workers: +${preview.newWorkers} new (${preview.skippedWorkers} existing skipped)",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        "Transactions: +${preview.newTransactions} new (${preview.skippedTransactions} existing skipped)",
                        style = MaterialTheme.typography.bodySmall
                    )
                    Text(
                        "APMC Records (14 collections): +${preview.totalNewApmc} new (${preview.totalSkippedApmc} skipped)",
                        style = MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold)
                    )
                    if (preview.newApmcByCollection.isNotEmpty()) {
                        Text(
                            preview.newApmcByCollection.entries.joinToString(", ") { "${it.key}: +${it.value}" },
                            fontFamily = IbmPlexMonoFamily,
                            fontSize = 10.sp,
                            color = palette.muted
                        )
                    }
                    preview.warnings.forEach { w ->
                        Text("Warning: $w", style = MaterialTheme.typography.bodySmall, color = palette.goldText)
                    }
                    preview.validationErrors.forEach { err ->
                        Text("Error: $err", style = MaterialTheme.typography.bodySmall, color = palette.danger)
                    }
                    Text(
                        "Existing records are never overwritten. A full pre-restore safety snapshot is saved locally before restoring.",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.muted
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = preview.canProceed,
                    onClick = {
                        val raw = pendingRestoreRaw
                        pendingRestorePreview = null
                        pendingRestoreRaw = null
                        if (raw != null) {
                            onRestoreJson(raw, passphrase.ifBlank { null }) { msg -> manualStatus = msg }
                        }
                    },
                    colors = ButtonDefaults.buttonColors(containerColor = Forest800, contentColor = Gold300),
                    modifier = Modifier.testTag("confirm_restore_button")
                ) { Text("Restore Safely") }
            },
            dismissButton = {
                OutlinedButton(
                    onClick = {
                        pendingRestorePreview = null
                        pendingRestoreRaw = null
                    }
                ) { Text(tr(lang, "cancel")) }
            }
        )
    }

    fun prepareBackupPayload(encrypt: Boolean, chosenPass: String): Triple<String, String, String>? {
        if (encrypt && chosenPass.trim().length < 6) {
            manualStatus = "Enter a passphrase (at least 6 characters) to encrypt the v3 backup."
            return null
        }
        val (plainJson, checksum) = ExportService.buildBackupJsonV3(
            ownerId = profile.ownerId,
            profile = profile,
            workers = workers,
            transactions = transactions,
            auditLogs = auditLogs,
            apmc = apmcSnapshot
        )
        val finalJson = if (encrypt) {
            ExportService.encryptAesGcmV3(
                plainText = plainJson,
                ownerId = profile.ownerId,
                workerCount = workers.size,
                txCount = transactions.size,
                auditCount = auditLogs.size,
                apmcCounts = apmcSnapshot.collectionCounts(),
                passphrase = chosenPass.trim()
            )
        } else {
            plainJson
        }
        val ext = if (encrypt) "enc.json" else "json"
        val name = "bharat-traders-hisab-v3-${MoneyUtil.todayISO()}.$ext"
        return Triple(name, finalJson, checksum)
    }

    fun requestDriveConnect() {
        isDriveBusy = true
        driveAuthNotice = null
        scope.launch {
            when (val auth = GoogleDriveBackupService.checkOrRequestAuthorization(context)) {
                is DriveAuthState.Authorized -> {
                    driveAccessToken = auth.accessToken
                    driveAuthNotice = "Google Drive connected with drive.file scope."
                }
                is DriveAuthState.NeedsConsent -> {
                    driveConsentLauncher.launch(IntentSenderRequest.Builder(auth.pendingIntent).build())
                }
                is DriveAuthState.Error -> {
                    driveAuthNotice = auth.message
                }
            }
            isDriveBusy = false
        }
    }

    fun runCloudBackupNow() {
        val activePass = passphrase.trim().ifBlank { KeystoreSecretStore.loadBackupPassphrase(context).orEmpty() }
        if (activePass.length < 6) {
            driveAuthNotice = "Enter & save an encryption passphrase (6+ chars) before uploading to Google Drive."
            return
        }
        isDriveBusy = true
        driveAuthNotice = "Preparing encrypted v3 snapshot (Workers + 14 APMC collections)..."
        scope.launch {
            try {
                val token = driveAccessToken ?: when (val auth = GoogleDriveBackupService.checkOrRequestAuthorization(context)) {
                    is DriveAuthState.Authorized -> auth.accessToken.also { driveAccessToken = it }
                    is DriveAuthState.NeedsConsent -> {
                        driveConsentLauncher.launch(IntentSenderRequest.Builder(auth.pendingIntent).build())
                        driveAuthNotice = "Grant Google Drive permission, then tap Upload again."
                        return@launch
                    }
                    is DriveAuthState.Error -> {
                        driveAuthNotice = auth.message
                        return@launch
                    }
                }
                val (plainJson, checksum) = withContext(Dispatchers.Default) {
                    ExportService.buildBackupJsonV3(profile.ownerId, profile, workers, transactions, auditLogs, apmcSnapshot)
                }
                val encryptedJson = withContext(Dispatchers.Default) {
                    ExportService.encryptAesGcmV3(
                        plainText = plainJson,
                        ownerId = profile.ownerId,
                        workerCount = workers.size,
                        txCount = transactions.size,
                        auditCount = auditLogs.size,
                        apmcCounts = apmcSnapshot.collectionCounts(),
                        passphrase = activePass
                    )
                }
                ExportService.saveSafetySnapshot(context, encryptedJson)
                val targetName = profile.lastBackupFileName
                    .takeIf { it.isNotBlank() && it.endsWith(".json") }
                    ?: CANONICAL_BACKUP_FILE_NAME
                val preferredFileId = linkedDriveFileId.ifBlank {
                    KeystoreSecretStore.loadDriveBackupFileId(context).ifBlank { profile.driveBackupFileId }
                }
                val preferredFolderId = KeystoreSecretStore.loadDriveFolderId(context)
                    .ifBlank { profile.driveFolderId }
                val uploaded = withContext(Dispatchers.IO) {
                    GoogleDriveBackupService.upsertSingleBackupFile(
                        accessToken = token,
                        preferredFileId = preferredFileId,
                        preferredFolderId = preferredFolderId,
                        fileName = targetName,
                        jsonContent = encryptedJson
                    )
                }
                linkedDriveFileId = uploaded.fileId
                KeystoreSecretStore.saveDriveBackupFileId(context, uploaded.fileId)
                if (uploaded.folderId.isNotBlank()) {
                    KeystoreSecretStore.saveDriveFolderId(context, uploaded.folderId)
                }
                onRecordBackup(uploaded.fileName, true, checksum, "success", "", uploaded.fileId, uploaded.folderId)
                driveAuthNotice = if (uploaded.updatedExisting) {
                    "Updated existing Drive backup file: ${uploaded.fileName} (no duplicate created)."
                } else {
                    "Created canonical Drive backup file: ${uploaded.fileName}. All future updates will overwrite this exact file."
                }
            } catch (e: Exception) {
                val msg = e.localizedMessage ?: "Google Drive update failed."
                onRecordBackup(CANONICAL_BACKUP_FILE_NAME, true, "", "failed", msg, "", "")
                driveAuthNotice = msg
            } finally {
                isDriveBusy = false
            }
        }
    }

    LazyColumn(
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            Column {
                Text(tr(lang, "driveBackupTitle"), style = MaterialTheme.typography.headlineMedium, color = palette.ink)
                Text(tr(lang, "driveBackupSubtitle"), style = MaterialTheme.typography.bodySmall, color = palette.muted)
            }
        }

        // Shared Encryption Passphrase & Mode A: Manual Encrypted Backup
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = palette.surface,
                border = BorderStroke(1.dp, palette.border),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Surface(
                        color = palette.forestSoft,
                        shape = RoundedCornerShape(8.dp)
                    ) {
                        Text(
                            text = "MODE A · MANUAL ENCRYPTED BACKUP (DRIVE / LOCAL)",
                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                            color = palette.forestPrimary,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                        )
                    }

                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Rounded.Lock, contentDescription = null, tint = palette.forestPrimary, modifier = Modifier.size(18.dp))
                            Text("${tr(lang, "aesEncrypt")} (v3 · PBKDF2 210k)", style = MaterialTheme.typography.titleSmall, color = palette.ink)
                        }
                        Switch(checked = encryptEnabled, onCheckedChange = { encryptEnabled = it })
                    }

                    OutlinedTextField(
                        value = passphrase,
                        onValueChange = { passphrase = it },
                        label = { Text(tr(lang, "backupPassLabel")) },
                        placeholder = { Text(tr(lang, "backupPassPlaceholder")) },
                        visualTransformation = PasswordVisualTransformation(),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().testTag("backup_passphrase_input")
                    )

                    Text(
                        text = "${tr(lang, "backupContains")}: ${workers.size} ${tr(lang, "workers")} • ${transactions.size} ${tr(lang, "transactions")} • ${apmcSnapshot.totalRecords} APMC (14 collections) • ${auditLogs.size} logs · Dual SHA-256 verified.",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.muted
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        Button(
                            onClick = {
                                val p = prepareBackupPayload(encryptEnabled, passphrase) ?: return@Button
                                pendingSavePayload = p
                                saveLauncher.launch(p.first)
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = Forest800, contentColor = Gold300),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f).testTag("backup_save_button")
                        ) {
                            Icon(Icons.Rounded.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(tr(lang, "createNewBackup"), maxLines = 1)
                        }
                        OutlinedButton(
                            onClick = {
                                val p = prepareBackupPayload(encryptEnabled, passphrase) ?: return@OutlinedButton
                                val file = ExportService.writeTempFile(context, p.first, p.second)
                                ExportService.shareFile(context, file, "application/json", "Share Backup")
                                onRecordBackup(p.first, encryptEnabled, p.third, "success", "", "", "")
                                manualStatus = "Opened Share Sheet for ${p.first}."
                            },
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.testTag("backup_share_button")
                        ) {
                            Icon(Icons.Rounded.Share, contentDescription = "Share Backup", modifier = Modifier.size(18.dp))
                        }
                    }

                    OutlinedButton(
                        onClick = { openRestoreLauncher.launch(arrayOf("application/json", "text/plain", "*/*")) },
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth().testTag("backup_restore_button")
                    ) {
                        Icon(Icons.Rounded.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("${tr(lang, "decryptAndPreview")} & Verify")
                    }

                    if (!manualStatus.isNullOrBlank()) {
                        Text(manualStatus!!, style = MaterialTheme.typography.bodySmall, color = palette.forestPrimary)
                    }
                }
            }
        }

        // Mode B: Automatic Cloud Backup via Google Drive OAuth + WorkManager
        item {
            Surface(
                shape = RoundedCornerShape(18.dp),
                color = palette.surface,
                border = BorderStroke(1.dp, palette.border),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Surface(
                            color = palette.goldSoft,
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = "MODE B · AUTOMATIC CLOUD BACKUP (DRIVE OAUTH)",
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = palette.goldText,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = if (driveAccessToken != null) Icons.Rounded.CheckCircle else Icons.Rounded.Warning,
                            contentDescription = null,
                            tint = if (driveAccessToken != null) palette.credit else palette.goldText,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = if (driveAccessToken != null) tr(lang, "driveConnected") else tr(lang, "driveNotActive"),
                            style = MaterialTheme.typography.titleSmall,
                            color = palette.ink
                        )
                    }

                    Text(
                        text = "Always updates your single existing AES-256-GCM file inside Drive / Bharat Traders (never creates duplicate backup files). Automatically syncs whenever you add or edit data.",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.muted
                    )
                    if (linkedDriveFileId.isNotBlank()) {
                        Surface(color = palette.forestSoft, shape = RoundedCornerShape(8.dp)) {
                            Text(
                                text = "Linked File ID: ${linkedDriveFileId.take(18)}… (${profile.lastBackupFileName.ifBlank { CANONICAL_BACKUP_FILE_NAME }})",
                                fontFamily = IbmPlexMonoFamily,
                                fontSize = 11.sp,
                                color = palette.forestPrimary,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        OutlinedButton(
                            onClick = { requestDriveConnect() },
                            enabled = !isDriveBusy,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f).testTag("drive_connect_button")
                        ) {
                            Icon(Icons.Rounded.CloudSync, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(if (driveAccessToken != null) "Reconnect" else tr(lang, "connectDrive"), maxLines = 1)
                        }
                        Button(
                            onClick = { runCloudBackupNow() },
                            enabled = !isDriveBusy,
                            colors = ButtonDefaults.buttonColors(containerColor = Forest800, contentColor = Gold300),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.weight(1f).testTag("drive_upload_now_button")
                        ) {
                            if (isDriveBusy) {
                                CircularProgressIndicator(color = Gold300, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                            } else {
                                Icon(Icons.Rounded.CloudDone, contentDescription = null, modifier = Modifier.size(18.dp))
                            }
                            Spacer(Modifier.width(6.dp))
                            Text("Upload Now", maxLines = 1)
                        }
                    }

                    HorizontalDivider(color = palette.border)

                    // Save Keystore-encrypted passphrase for unattended background uploads
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("Background Encryption Key", style = MaterialTheme.typography.labelLarge, color = palette.ink)
                            Text(
                                text = if (autoPassphraseSaved) "Saved securely in Android Keystore." else "Required for unattended Daily/Weekly cloud backups.",
                                style = MaterialTheme.typography.bodySmall,
                                color = if (autoPassphraseSaved) palette.credit else palette.muted
                            )
                        }
                        OutlinedButton(
                            onClick = {
                                if (passphrase.trim().length < 6) {
                                    driveAuthNotice = "Type a 6+ character passphrase in Mode A box above first."
                                } else {
                                    KeystoreSecretStore.saveBackupPassphrase(context, passphrase.trim())
                                    autoPassphraseSaved = true
                                    driveAuthNotice = "Encryption passphrase stored in Android Keystore for auto-backups."
                                }
                            },
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier.testTag("drive_save_keystore_key")
                        ) {
                            Text(if (autoPassphraseSaved) "Update" else "Save Key")
                        }
                    }

                    HorizontalDivider(color = palette.border)

                    // Auto-update Drive backup on every app change
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 8.dp)) {
                            Text("Auto-Backup on Every Update", style = MaterialTheme.typography.labelLarge, color = palette.ink)
                            Text(
                                text = "Updates the existing Drive file 15s after any worker, ledger, or settings change.",
                                style = MaterialTheme.typography.bodySmall,
                                color = palette.muted
                            )
                        }
                        Switch(
                            checked = autoOnChange,
                            onCheckedChange = { enabled ->
                                if (enabled && !autoPassphraseSaved) {
                                    driveAuthNotice = "Save a Keystore backup passphrase first to enable auto-backup on updates."
                                    return@Switch
                                }
                                autoOnChange = enabled
                                KeystoreSecretStore.setAutoBackupOnChange(context, enabled)
                                driveAuthNotice = if (enabled) {
                                    "Auto-backup on every update enabled (updates your single Drive file)."
                                } else {
                                    "Auto-backup on change paused."
                                }
                            },
                            colors = androidx.compose.material3.SwitchDefaults.colors(
                                checkedThumbColor = Gold300,
                                checkedTrackColor = Forest800,
                                uncheckedThumbColor = palette.muted,
                                uncheckedTrackColor = palette.surfaceElevated,
                                uncheckedBorderColor = palette.border
                            ),
                            modifier = Modifier.testTag("drive_auto_on_change_switch")
                        )
                    }

                    // WorkManager schedule chips
                    Text("Automatic Background Schedule", style = MaterialTheme.typography.labelLarge, color = palette.ink)
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        val options = listOf(
                            BackupFrequency.OFF to "Off (Manual)",
                            BackupFrequency.DAILY to "Daily Auto-Upload",
                            BackupFrequency.WEEKLY to "Weekly Auto-Upload"
                        )
                        items(options) { (freq, label) ->
                            FilterChip(
                                selected = selectedAutoFreq == freq && (freq == BackupFrequency.OFF || autoEnabled),
                                onClick = {
                                    if (freq != BackupFrequency.OFF && !autoPassphraseSaved) {
                                        driveAuthNotice = "Save a Keystore backup passphrase before enabling automatic uploads."
                                        return@FilterChip
                                    }
                                    selectedAutoFreq = freq
                                    autoEnabled = freq != BackupFrequency.OFF
                                    DriveAutoBackupWorker.schedule(context, freq)
                                    onUpdateSchedule(freq)
                                    if (freq != BackupFrequency.OFF && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                        val hasNotif = ContextCompat.checkSelfPermission(
                                            context,
                                            Manifest.permission.POST_NOTIFICATIONS
                                        ) == PackageManager.PERMISSION_GRANTED
                                        if (!hasNotif) {
                                            notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        }
                                    }
                                    driveAuthNotice = if (freq == BackupFrequency.OFF) {
                                        "Automatic cloud backup disabled. Mode A manual backup stays available."
                                    } else {
                                        "Scheduled ${freq.value} encrypted Google Drive upload (retries on failure)."
                                    }
                                },
                                label = { Text(label) }
                            )
                        }
                    }

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                        val hasNotif = ContextCompat.checkSelfPermission(
                            context,
                            Manifest.permission.POST_NOTIFICATIONS
                        ) == PackageManager.PERMISSION_GRANTED
                        if (!hasNotif) {
                            OutlinedButton(
                                onClick = { notificationLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) },
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Rounded.NotificationsActive, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Enable Backup Alert Notifications")
                            }
                        }
                    }

                    if (!driveAuthNotice.isNullOrBlank()) {
                        Text(driveAuthNotice!!, style = MaterialTheme.typography.bodySmall, color = palette.forestPrimary)
                    }
                }
            }
        }

        // History Log
        item {
            Text(tr(lang, "backupHistoryLog"), style = MaterialTheme.typography.titleMedium, color = palette.ink)
        }

        if (backupHistory.isEmpty()) {
            item {
                EmptyStateCard(
                    icon = Icons.Rounded.History,
                    title = tr(lang, "noDriveBackupYet"),
                    subtitle = tr(lang, "driveBackupSubtitle")
                )
            }
        } else {
            items(backupHistory, key = { it.id }) { rec ->
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = palette.surface,
                    border = BorderStroke(1.dp, palette.border),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(14.dp)) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(rec.fileName, style = MaterialTheme.typography.titleSmall, color = palette.ink)
                            Text(
                                text = "${rec.workerCount}W • ${rec.transactionCount}T • ${if (rec.encrypted) "AES-256" else "Plain JSON"}${if (rec.driveFileId.isNotBlank()) " • DRIVE" else " • LOCAL"}",
                                fontFamily = IbmPlexMonoFamily,
                                fontSize = 11.sp,
                                color = palette.muted
                            )
                            if (rec.errorMessage.isNotBlank()) {
                                Text(rec.errorMessage, style = MaterialTheme.typography.bodySmall, color = palette.danger, maxLines = 2)
                            }
                        }
                        Surface(
                            color = if (rec.status == "success") palette.creditBg else palette.dangerBg,
                            shape = RoundedCornerShape(8.dp)
                        ) {
                            Text(
                                text = rec.status.uppercase(),
                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Bold),
                                color = if (rec.status == "success") palette.credit else palette.danger,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}
