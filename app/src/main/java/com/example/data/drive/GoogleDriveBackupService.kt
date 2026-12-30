package com.example.data.drive

import android.app.PendingIntent
import android.content.Context
import android.util.Log
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.tasks.await
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

private const val TAG = "DriveBackupService"
const val DRIVE_FILE_SCOPE = "https://www.googleapis.com/auth/drive.file"
const val BACKUP_FOLDER_NAME = "Bharat Traders"
const val CANONICAL_BACKUP_FILE_NAME = "Bharat_Traders_Backup_Latest.enc.json"

sealed interface DriveAuthState {
    data class Authorized(val accessToken: String) : DriveAuthState
    data class NeedsConsent(val pendingIntent: PendingIntent) : DriveAuthState
    data class Error(val message: String) : DriveAuthState
}

data class DriveUploadResult(
    val fileId: String,
    val folderId: String,
    val fileName: String,
    val updatedExisting: Boolean = false
)

/**
 * Mode B Automatic Cloud Backup client using Google Play services AuthorizationClient
 * (`drive.file` scope — least privilege, only files created by Bharat Hisab) and Drive REST v3.
 *
 * SINGLE-FILE POLICY:
 * Always updates the SAME existing backup file in Drive (using PATCH on its fileId)
 * instead of creating duplicate files on every backup.
 */
object GoogleDriveBackupService {

    private val defaultHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(45, TimeUnit.SECONDS)
        .build()

    suspend fun checkOrRequestAuthorization(context: Context): DriveAuthState {
        return try {
            val request = AuthorizationRequest.builder()
                .setRequestedScopes(listOf(Scope(DRIVE_FILE_SCOPE)))
                .build()
            val result: AuthorizationResult = Identity.getAuthorizationClient(context)
                .authorize(request)
                .await()
            val pending = result.pendingIntent
            val token = result.accessToken
            when {
                result.hasResolution() && pending != null -> DriveAuthState.NeedsConsent(pending)
                !token.isNullOrBlank() -> DriveAuthState.Authorized(token)
                else -> DriveAuthState.Error("Google Drive authorization returned no access token.")
            }
        } catch (e: Exception) {
            Log.w(TAG, "Drive authorization error: ${e.message}", e)
            DriveAuthState.Error(
                e.localizedMessage
                    ?: "Google Drive OAuth is unavailable. Confirm Drive API and drive.file scope are enabled in Cloud Console."
            )
        }
    }

    fun extractTokenFromIntent(context: Context, data: android.content.Intent?): String? {
        return try {
            val res = Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(data)
            res.accessToken
        } catch (e: Exception) {
            Log.w(TAG, "Failed extracting Drive token from consent intent: ${e.message}")
            null
        }
    }

    fun getOrCreateBackupFolder(
        accessToken: String,
        apiBaseUrl: String = "https://www.googleapis.com",
        httpClient: OkHttpClient = defaultHttpClient
    ): String {
        val query = "name='$BACKUP_FOLDER_NAME' and mimeType='application/vnd.google-apps.folder' and trashed=false"
        val findReq = Request.Builder()
            .url("$apiBaseUrl/drive/v3/files?q=${URLEncoder.encode(query, "UTF-8")}&fields=files(id,name)")
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()
        httpClient.newCall(findReq).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("Drive folder lookup failed (HTTP ${resp.code}): ${resp.body?.string().orEmpty().take(180)}")
            }
            val arr = JSONObject(resp.body?.string().orEmpty()).optJSONArray("files")
            if (arr != null && arr.length() > 0) {
                return arr.getJSONObject(0).getString("id")
            }
        }

        val meta = JSONObject().apply {
            put("name", BACKUP_FOLDER_NAME)
            put("mimeType", "application/vnd.google-apps.folder")
        }
        val createReq = Request.Builder()
            .url("$apiBaseUrl/drive/v3/files?fields=id")
            .header("Authorization", "Bearer $accessToken")
            .post(meta.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()
        httpClient.newCall(createReq).execute().use { resp ->
            if (!resp.isSuccessful) {
                throw IllegalStateException("Drive folder creation failed (HTTP ${resp.code}).")
            }
            return JSONObject(resp.body?.string().orEmpty()).getString("id")
        }
    }

    /**
     * Looks up an existing non-trashed backup JSON file inside the "Bharat Traders" Drive folder,
     * preferring [canonicalName] first, then falling back to the most recently modified JSON backup.
     */
    fun findExistingBackupFileId(
        accessToken: String,
        folderId: String,
        canonicalName: String = CANONICAL_BACKUP_FILE_NAME,
        apiBaseUrl: String = "https://www.googleapis.com",
        httpClient: OkHttpClient = defaultHttpClient
    ): Pair<String, String>? {
        val query = "'$folderId' in parents and trashed=false and mimeType!='application/vnd.google-apps.folder'"
        val req = Request.Builder()
            .url(
                "$apiBaseUrl/drive/v3/files?q=${URLEncoder.encode(query, "UTF-8")}" +
                    "&orderBy=${URLEncoder.encode("modifiedTime desc", "UTF-8")}" +
                    "&fields=files(id,name,mimeType)&pageSize=20"
            )
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()
        httpClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val arr = JSONObject(resp.body?.string().orEmpty()).optJSONArray("files") ?: return null
            var fallback: Pair<String, String>? = null
            for (i in 0 until arr.length()) {
                val obj = arr.getJSONObject(i)
                val id = obj.optString("id")
                val name = obj.optString("name")
                if (id.isBlank()) continue
                if (name.equals(canonicalName, ignoreCase = true)) {
                    return id to name
                }
                if (fallback == null && name.lowercase().endsWith(".json")) {
                    fallback = id to name
                }
            }
            return fallback
        }
    }

    /**
     * Updates an existing Drive file's content IN PLACE via PATCH (same fileId, no duplicates).
     * Returns null if the file no longer exists on Drive (HTTP 404 or 410).
     */
    private fun patchExistingFile(
        accessToken: String,
        fileId: String,
        fileName: String,
        jsonContent: String,
        folderId: String,
        apiBaseUrl: String,
        httpClient: OkHttpClient
    ): DriveUploadResult? {
        val metadata = JSONObject().apply {
            put("name", fileName)
            put("mimeType", "application/json")
        }.toString()

        val multipart = MultipartBody.Builder()
            .setType("multipart/related".toMediaType())
            .addPart(metadata.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .addPart(jsonContent.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        val req = Request.Builder()
            .url("$apiBaseUrl/upload/drive/v3/files/${URLEncoder.encode(fileId, "UTF-8")}?uploadType=multipart&fields=id,name")
            .header("Authorization", "Bearer $accessToken")
            .patch(multipart)
            .build()

        httpClient.newCall(req).execute().use { resp ->
            if (resp.code == 404 || resp.code == 410) {
                Log.w(TAG, "Existing Drive file $fileId not found (HTTP ${resp.code}); will locate or create.")
                return null
            }
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("Drive file update failed (HTTP ${resp.code}): ${body.take(200)}")
            }
            val obj = JSONObject(body)
            return DriveUploadResult(
                fileId = obj.optString("id", fileId),
                folderId = folderId,
                fileName = obj.optString("name", fileName),
                updatedExisting = true
            )
        }
    }

    /**
     * Upserts the single canonical Bharat Traders backup file in Google Drive:
     * 1. If [preferredFileId] is provided, updates that exact file in place (PATCH).
     * 2. Otherwise (or if 404/trashed), searches the "Bharat Traders" folder for any existing
     *    backup JSON file and updates that existing file in place (PATCH).
     * 3. Only creates a new file (POST) if NO backup file exists anywhere yet.
     */
    fun upsertSingleBackupFile(
        accessToken: String,
        preferredFileId: String,
        preferredFolderId: String = "",
        fileName: String = CANONICAL_BACKUP_FILE_NAME,
        jsonContent: String,
        apiBaseUrl: String = "https://www.googleapis.com",
        httpClient: OkHttpClient = defaultHttpClient
    ): DriveUploadResult {
        val cleanPreferredId = preferredFileId.trim()
        if (cleanPreferredId.isNotBlank()) {
            val patched = patchExistingFile(
                accessToken = accessToken,
                fileId = cleanPreferredId,
                fileName = fileName,
                jsonContent = jsonContent,
                folderId = preferredFolderId,
                apiBaseUrl = apiBaseUrl,
                httpClient = httpClient
            )
            if (patched != null) return patched
        }

        val folderId = getOrCreateBackupFolder(accessToken, apiBaseUrl, httpClient)
        val existingInFolder = findExistingBackupFileId(
            accessToken = accessToken,
            folderId = folderId,
            canonicalName = fileName,
            apiBaseUrl = apiBaseUrl,
            httpClient = httpClient
        )
        if (existingInFolder != null) {
            val (existingId, existingName) = existingInFolder
            val patched = patchExistingFile(
                accessToken = accessToken,
                fileId = existingId,
                fileName = existingName.ifBlank { fileName },
                jsonContent = jsonContent,
                folderId = folderId,
                apiBaseUrl = apiBaseUrl,
                httpClient = httpClient
            )
            if (patched != null) return patched
        }

        // First-time backup only: create the single canonical file in "Bharat Traders"
        val metadata = JSONObject().apply {
            put("name", fileName)
            put("parents", JSONArray().put(folderId))
            put("mimeType", "application/json")
        }.toString()

        val multipart = MultipartBody.Builder()
            .setType("multipart/related".toMediaType())
            .addPart(metadata.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .addPart(jsonContent.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        val req = Request.Builder()
            .url("$apiBaseUrl/upload/drive/v3/files?uploadType=multipart&fields=id,name")
            .header("Authorization", "Bearer $accessToken")
            .post(multipart)
            .build()

        httpClient.newCall(req).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                throw IllegalStateException("Drive upload failed (HTTP ${resp.code}): ${body.take(200)}")
            }
            val obj = JSONObject(body)
            return DriveUploadResult(
                fileId = obj.getString("id"),
                folderId = folderId,
                fileName = obj.optString("name", fileName),
                updatedExisting = false
            )
        }
    }
}
