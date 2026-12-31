package com.example

import android.content.Context
import android.util.Base64
import androidx.test.core.app.ApplicationProvider
import com.example.data.export.ExportService
import com.example.data.model.BusinessProfile
import com.example.data.model.LedgerTransaction
import com.example.data.model.Worker
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class BackupSecurityTest {

    private val ownerId = "owner_uid_abc"
    private val profile = BusinessProfile(ownerId = ownerId, businessName = "BHARAT TRADERS", ownerName = "Lisan")
    private val workers = listOf(
        Worker(id = "w1", workerCode = "BT-0001", fullName = "Suresh Bhai", village = "Morbi", openingBalancePaise = 50_000L)
    )
    private val txs = listOf(
        LedgerTransaction(id = "t1", txCode = "TX-0001", workerId = "w1", workerName = "Suresh Bhai", type = "credit", amountPaise = 25_000L, date = "2026-12-27")
    )

    @Test
    fun backupV2_encryptAndVerify_roundTripsEnvelopeFieldsAndData() {
        val (plainJson, _) = ExportService.buildBackupJsonV2(ownerId, profile, workers, txs, emptyList())
        val encryptedJson = ExportService.encryptAesGcmV2(
            plainText = plainJson,
            ownerId = ownerId,
            workerCount = workers.size,
            txCount = txs.size,
            auditCount = 0,
            passphrase = "StrongPassword123"
        )

        val outer = JSONObject(encryptedJson)
        assertEquals(3, outer.getInt("schemaVersion"))
        assertEquals(ownerId, outer.getString("ownerId"))
        assertEquals("AES-256-GCM", outer.getString("algorithm"))
        assertEquals(210_000, outer.getJSONObject("kdf").getInt("iterations"))
        assertTrue(outer.getJSONObject("kdf").getString("salt").isNotBlank())
        assertEquals(12, Base64.decode(outer.getString("nonce"), Base64.NO_WRAP).size)
        assertTrue(outer.getJSONObject("integrity").getString("plaintextChecksum").length == 64)
        assertTrue(outer.getJSONObject("integrity").getString("ciphertextChecksum").length == 64)

        val decoded = ExportService.decodeAndVerifyBackup(encryptedJson, ownerId, "StrongPassword123")
        assertTrue(decoded is ExportService.BackupDecodeResult.Success)
        val ok = decoded as ExportService.BackupDecodeResult.Success
        assertEquals(3, ok.schemaVersion)
        assertEquals(ownerId, ok.ownerId)
        assertEquals(1, ok.payload.getJSONArray("workers").length())
        assertEquals(1, ok.payload.getJSONArray("transactions").length())
    }

    @Test
    fun backupInterruption_truncatedCiphertext_isRejected() {
        val (plainJson, _) = ExportService.buildBackupJsonV2(ownerId, profile, workers, txs, emptyList())
        val encryptedJson = ExportService.encryptAesGcmV2(plainJson, ownerId, 1, 1, 0, "Pass1234")
        val corrupted = JSONObject(encryptedJson).apply {
            val ct = getString("ciphertext")
            put("ciphertext", ct.dropLast(10))
        }.toString()

        val result = ExportService.decodeAndVerifyBackup(corrupted, ownerId, "Pass1234")
        assertTrue(result is ExportService.BackupDecodeResult.Failure)
    }

    @Test
    fun restoreFailure_wrongPassphrase_isRejected() {
        val (plainJson, _) = ExportService.buildBackupJsonV2(ownerId, profile, workers, txs, emptyList())
        val encryptedJson = ExportService.encryptAesGcmV2(plainJson, ownerId, 1, 1, 0, "CorrectPass")

        val result = ExportService.decodeAndVerifyBackup(encryptedJson, ownerId, "WrongPass")
        assertTrue(result is ExportService.BackupDecodeResult.Failure)
    }

    @Test
    fun restoreSecurity_mismatchedOwnerId_andFutureSchema_areRejected() {
        val (plainJson, _) = ExportService.buildBackupJsonV2(ownerId, profile, workers, txs, emptyList())
        val encryptedJson = ExportService.encryptAesGcmV2(plainJson, ownerId, 1, 1, 0, "Pass1234")

        val wrongOwner = ExportService.decodeAndVerifyBackup(encryptedJson, "different_user_uid", "Pass1234")
        assertTrue(wrongOwner is ExportService.BackupDecodeResult.Failure)

        val futureSchema = JSONObject(encryptedJson).apply { put("schemaVersion", 99) }.toString()
        val futureRes = ExportService.decodeAndVerifyBackup(futureSchema, ownerId, "Pass1234")
        assertTrue(futureRes is ExportService.BackupDecodeResult.Failure)
    }

    @Test
    fun legacyWebBackupV1_remainsReadableForCrossPlatformCompat() {
        val plainV1 = JSONObject().apply {
            put("app", "Bharat Traders Hisab")
            put("workers", org.json.JSONArray().put(JSONObject().put("id", "w1").put("fullName", "Legacy Worker")))
            put("transactions", org.json.JSONArray())
        }.toString()

        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val key = SecretKeySpec(
            SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
                .generateSecret(PBEKeySpec("LegacyPass".toCharArray(), salt, 65536, 256)).encoded,
            "AES"
        )
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(128, iv))
        }
        val legacyWrapper = JSONObject().apply {
            put("encrypted", true)
            put("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            put("iv", Base64.encodeToString(iv, Base64.NO_WRAP))
            put("iterations", 65536)
            put("ciphertext", Base64.encodeToString(cipher.doFinal(plainV1.toByteArray()), Base64.NO_WRAP))
        }.toString()

        val decoded = ExportService.decodeAndVerifyBackup(legacyWrapper, ownerId, "LegacyPass")
        assertTrue(decoded is ExportService.BackupDecodeResult.Success)
    }

    @Test
    fun safetySnapshot_isSavedAndPreservedOnDevice() {
        val ctx: Context = ApplicationProvider.getApplicationContext()
        val saved = ExportService.saveSafetySnapshot(ctx, "{\"snapshot\":true}")
        assertTrue(saved.exists())
        val latest = ExportService.latestSafetySnapshot(ctx)
        assertNotNull(latest)
        assertEquals("{\"snapshot\":true}", latest!!.readText(Charsets.UTF_8))
    }
}
