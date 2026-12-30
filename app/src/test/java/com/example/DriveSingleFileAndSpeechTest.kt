package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.drive.CANONICAL_BACKUP_FILE_NAME
import com.example.data.drive.GoogleDriveBackupService
import com.example.data.drive.KeystoreSecretStore
import com.example.data.model.AppLanguage
import com.example.ui.components.AiSpeechHelper
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class DriveSingleFileAndSpeechTest {

    @Test
    fun upsertSingleBackupFile_patchesPreferredFileId_withoutCreatingDuplicate() {
        val requests = mutableListOf<Pair<String, String>>()
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                requests.add(req.method to req.url.encodedPath)
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body("""{"id":"existing_id_123","name":"$CANONICAL_BACKUP_FILE_NAME"}""".toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val result = GoogleDriveBackupService.upsertSingleBackupFile(
            accessToken = "tok",
            preferredFileId = "existing_id_123",
            preferredFolderId = "folder_abc",
            fileName = CANONICAL_BACKUP_FILE_NAME,
            jsonContent = """{"ok":true}""",
            apiBaseUrl = "https://mock.drive.local",
            httpClient = client
        )

        assertTrue(result.updatedExisting)
        assertEquals("existing_id_123", result.fileId)
        assertEquals("folder_abc", result.folderId)
        assertEquals(1, requests.size)
        assertEquals("PATCH", requests.first().first)
        assertTrue(requests.first().second.contains("/existing_id_123"))
    }

    @Test
    fun upsertSingleBackupFile_findsExistingFileInFolderAndPatchesIt() {
        val requests = mutableListOf<Pair<String, String>>()
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val method = req.method
                val path = req.url.encodedPath
                val query = req.url.query.orEmpty()
                val isFolderLookup = method == "GET" && (query.contains("mimeType='application/vnd.google-apps.folder'") || query.contains("mimeType%3D%27application"))
                requests.add(method to path)
                val body = when {
                    isFolderLookup ->
                        """{"files":[{"id":"folder_1","name":"Bharat Traders"}]}"""
                    method == "GET" ->
                        """{"files":[{"id":"found_file_99","name":"$CANONICAL_BACKUP_FILE_NAME"}]}"""
                    method == "PATCH" ->
                        """{"id":"found_file_99","name":"$CANONICAL_BACKUP_FILE_NAME"}"""
                    else -> """{"id":"should_not_post","name":"dup.json"}"""
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(200)
                    .message("OK")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val result = GoogleDriveBackupService.upsertSingleBackupFile(
            accessToken = "tok",
            preferredFileId = "",
            fileName = CANONICAL_BACKUP_FILE_NAME,
            jsonContent = """{"ok":true}""",
            apiBaseUrl = "https://mock.drive.local",
            httpClient = client
        )

        assertTrue(result.updatedExisting)
        assertEquals("found_file_99", result.fileId)
        assertEquals("folder_1", result.folderId)
        assertTrue("Must PATCH existing file", requests.any { it.first == "PATCH" && it.second.contains("found_file_99") })
        assertFalse("Must NOT POST duplicate file", requests.any { it.first == "POST" })
    }

    @Test
    fun upsertSingleBackupFile_createsCanonicalFileOnlyWhenNoExistingFileExists() {
        val requests = mutableListOf<Pair<String, String>>()
        val client = OkHttpClient.Builder()
            .addInterceptor { chain ->
                val req = chain.request()
                val method = req.method
                val path = req.url.encodedPath
                val query = req.url.query.orEmpty()
                val isFolderLookup = method == "GET" && (query.contains("mimeType='application/vnd.google-apps.folder'") || query.contains("mimeType%3D%27application"))
                requests.add(method to path)
                val (code, body) = when {
                    method == "PATCH" && path.contains("stale_id") -> 404 to """{"error":"not found"}"""
                    isFolderLookup -> 200 to """{"files":[{"id":"folder_2","name":"Bharat Traders"}]}"""
                    method == "GET" -> 200 to """{"files":[]}"""
                    method == "POST" -> 200 to """{"id":"new_single_file","name":"$CANONICAL_BACKUP_FILE_NAME"}"""
                    else -> 500 to "{}"
                }
                Response.Builder()
                    .request(req)
                    .protocol(Protocol.HTTP_1_1)
                    .code(code)
                    .message(if (code == 200) "OK" else "Not Found")
                    .body(body.toResponseBody("application/json".toMediaType()))
                    .build()
            }
            .build()

        val result = GoogleDriveBackupService.upsertSingleBackupFile(
            accessToken = "tok",
            preferredFileId = "stale_id",
            fileName = CANONICAL_BACKUP_FILE_NAME,
            jsonContent = """{"ok":true}""",
            apiBaseUrl = "https://mock.drive.local",
            httpClient = client
        )

        assertFalse(result.updatedExisting)
        assertEquals("new_single_file", result.fileId)
        assertEquals("folder_2", result.folderId)
        assertEquals(1, requests.count { it.first == "POST" })
    }

    @Test
    fun keystoreBackupPrefs_persistSingleDriveFileIdAndAutoOnChange() {
        val ctx: Context = ApplicationProvider.getApplicationContext()
        KeystoreSecretStore.saveDriveBackupFileId(ctx, "drv_file_777")
        KeystoreSecretStore.saveDriveFolderId(ctx, "drv_folder_888")
        KeystoreSecretStore.setAutoBackupOnChange(ctx, true)

        assertEquals("drv_file_777", KeystoreSecretStore.loadDriveBackupFileId(ctx))
        assertEquals("drv_folder_888", KeystoreSecretStore.loadDriveFolderId(ctx))
        assertTrue(KeystoreSecretStore.isAutoBackupOnChangeEnabled(ctx))

        KeystoreSecretStore.setAutoBackupOnChange(ctx, false)
        assertFalse(KeystoreSecretStore.isAutoBackupOnChangeEnabled(ctx))
    }

    @Test
    fun aiSpeechHelper_cleansMarkdownAndMapsIndianLocales() {
        val cleaned = AiSpeechHelper.cleanTextForSpeech("**Balance**: ₹1,500 → ₹2,000\n- Paid `Cash`\n## Done")
        assertFalse(cleaned.contains("**"))
        assertFalse(cleaned.contains("`"))
        assertFalse(cleaned.contains("₹"))
        assertTrue(cleaned.contains("Rs. 1,500"))
        assertTrue(cleaned.contains("to"))
        assertEquals("gu", AiSpeechHelper.localeForLanguage(AppLanguage.GU).language)
        assertEquals("hi", AiSpeechHelper.localeForLanguage(AppLanguage.HI).language)
        assertEquals("en", AiSpeechHelper.localeForLanguage(AppLanguage.EN).language)
    }
}
