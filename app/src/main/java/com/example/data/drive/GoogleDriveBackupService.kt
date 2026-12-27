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
import org.json.JSONObject
import java.util.concurrent.TimeUnit

private const val TAG = "DriveBackupService"
const val DRIVE_FILE_SCOPE = "https://www.googleapis.com/auth/drive.file"
const val BACKUP_FOLDER_NAME = "Bharat Traders"

sealed interface DriveAuthState {
    data class Authorized(val accessToken: String) : DriveAuthState
    data class NeedsConsent(val pendingIntent: PendingIntent) : DriveAuthState
    data class Error(val message: String) : DriveAuthState
}

data class DriveUploadResult(
    val fileId: String,
    val folderId: String,
    val fileName: String
)

/**
 * Mode B Automatic Cloud Backup client using Google Play services AuthorizationClient
 * (`drive.file` scope — least privilege, only files created by Bharat Hisab) and Drive REST v3.
 *
 * Requires Google Drive API enabled and `drive.file` scope added on the OAuth consent screen
 * in Google Cloud Console for project `gen-lang-client-0014313905`.
 */
object GoogleDriveBackupService {

    private val httpClient = OkHttpClient.Builder()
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

    fun getOrCreateBackupFolder(accessToken: String): String {
        val query = "name='$BACKUP_FOLDER_NAME' and mimeType='application/vnd.google-apps.folder' and trashed=false"
        val findReq = Request.Builder()
            .url("https://www.googleapis.com/drive/v3/files?q=${java.net.URLEncoder.encode(query, "UTF-8")}&fields=files(id,name)")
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
            .url("https://www.googleapis.com/drive/v3/files?fields=id")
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
     * Uploads a NEW versioned encrypted snapshot file inside the "Bharat Traders" Drive folder.
     * Never overwrites the previous valid backup file.
     */
    fun uploadVersionedBackup(
        accessToken: String,
        fileName: String,
        jsonContent: String
    ): DriveUploadResult {
        val folderId = getOrCreateBackupFolder(accessToken)
        val metadata = JSONObject().apply {
            put("name", fileName)
            put("parents", org.json.JSONArray().put(folderId))
            put("mimeType", "application/json")
        }.toString()

        val multipart = MultipartBody.Builder()
            .setType("multipart/related".toMediaType())
            .addPart(metadata.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .addPart(jsonContent.toRequestBody("application/json; charset=utf-8".toMediaType()))
            .build()

        val req = Request.Builder()
            .url("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart&fields=id,name")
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
                fileName = obj.optString("name", fileName)
            )
        }
    }
}
