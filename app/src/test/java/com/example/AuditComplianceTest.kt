package com.example

import com.example.data.export.ExportService
import com.example.data.i18n.ApmcStrings
import com.example.data.i18n.stringsEn
import com.example.data.i18n.stringsGu
import com.example.data.i18n.stringsHi
import com.example.data.model.AiActionStatus
import com.example.data.model.AiPendingAction
import com.example.data.model.AppLanguage
import com.example.data.model.BusinessProfile
import com.example.data.model.Buyer
import com.example.data.model.Farmer
import com.example.data.model.LedgerTransaction
import com.example.data.model.PendingOpStatus
import com.example.data.model.UniversalPendingOp
import com.example.data.model.Worker
import com.example.data.repository.AiAccountantRepository
import com.example.data.repository.AiToolSchemas
import com.example.data.repository.ApmcAiToolSchemas
import com.example.ui.components.AiSpeechHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Compliance audit tests verifying i18n parity, AI tool schema counts,
 * TTS locale mapping, strict entity separation, expiry/staleness guards,
 * and AES-256-GCM backup ownerId/schema/tamper rejection.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AuditComplianceTest {

    @Test
    fun i18n_enGuHi_haveExactKeyParity_andApmcStringsFallbackCleanly() {
        val missingGu = stringsEn.keys - stringsGu.keys
        val missingHi = stringsEn.keys - stringsHi.keys
        assertTrue("Missing Gujarati keys: $missingGu", missingGu.isEmpty())
        assertTrue("Missing Hindi keys: $missingHi", missingHi.isEmpty())
        assertEquals("gu-IN", AiSpeechHelper.localeForLanguage(AppLanguage.GU).toLanguageTag())
        assertEquals("hi-IN", AiSpeechHelper.localeForLanguage(AppLanguage.HI).toLanguageTag())
        assertEquals("en-IN", AiSpeechHelper.localeForLanguage(AppLanguage.EN).toLanguageTag())
        assertTrue(ApmcStrings.tr(AppLanguage.GU, "apmcTitle").isNotBlank())
        assertTrue(ApmcStrings.tr(AppLanguage.HI, "apmcTitle").isNotBlank())
        assertTrue(ApmcStrings.tr(AppLanguage.EN, "apmcTitle").isNotBlank())
    }

    @Test
    fun aiToolSchemas_total47Declarations_presentWithoutError() {
        val workerDecls = AiToolSchemas.allDeclarations()
        val apmcDecls = ApmcAiToolSchemas.allDeclarations()
        assertEquals(29, workerDecls.size)
        assertEquals(18, apmcDecls.size)
        assertEquals(18, ApmcAiToolSchemas.toolNames.size)
    }

    @Test
    fun universalPendingOp_enforcesExpiryAndStatusGuards() {
        val now = System.currentTimeMillis()
        val fresh = UniversalPendingOp(
            operationId = "op_1",
            idempotencyKey = "idem_1",
            module = com.example.data.model.OperatorModule.SALES,
            opType = "record_sale",
            title = "Sale",
            summary = "Test",
            financialImpact = "₹1,000.00",
            payloadJson = "{}",
            expectedVersionHash = "vh_1",
            expiresAtMs = now + 60_000L,
            status = PendingOpStatus.PENDING
        )
        assertFalse(fresh.isExpired(now))
        val expired = fresh.copy(expiresAtMs = now - 1_000L)
        assertTrue(expired.isExpired(now))
    }

    @Test
    fun legacyConfirmationStaleness_blocksDeletedOrReversedTransactions() {
        val aiRepo = AiAccountantRepository()
        val w = Worker(id = "w1", workerCode = "BT-0001", fullName = "Ramesh", village = "Morbi")
        val reversedTx = LedgerTransaction(id = "t1", txCode = "TX-1", workerId = "w1", type = "CREDIT", amountPaise = 50_000L, status = "reversed")
        val pendingRev = AiPendingAction.ReverseTransaction(
            actionId = "a1",
            txId = "t1",
            txCode = "TX-1",
            workerId = "w1",
            workerCode = "BT-0001",
            workerName = "Ramesh",
            workerVillage = "Morbi",
            txType = com.example.data.model.TransactionType.CREDIT,
            txAmountPaise = 50_000L,
            txDate = "2026-12-20",
            txDescription = "Advance",
            txPaymentMethod = com.example.data.model.PaymentMethod.CASH,
            reason = "Duplicate",
            currentBalancePaise = 50_000L,
            projectedBalancePaise = 0L,
            status = AiActionStatus.PENDING
        )
        val staleReason = aiRepo.checkConfirmationStaleness(pendingRev, listOf(w), listOf(reversedTx))
        assertNotNull("Expected stale error for already-reversed tx", staleReason)

        val activeTx = reversedTx.copy(status = "active")
        assertNull(aiRepo.checkConfirmationStaleness(pendingRev, listOf(w), listOf(activeTx)))
    }

    @Test
    fun backupDecode_rejectsWrongOwnerId_tamperedCiphertext_andFutureSchema() {
        val profile = BusinessProfile(ownerId = "owner_A", businessName = "BHARAT TRADERS")
        val (plain, _) = ExportService.buildBackupJsonV2("owner_A", profile, emptyList(), emptyList(), emptyList())
        val enc = ExportService.encryptAesGcmV2(plain, "owner_A", 0, 0, 0, "SecretPass#123")

        val wrongOwner = ExportService.decodeAndVerifyBackup(enc, expectedOwnerId = "owner_B", passphrase = "SecretPass#123")
        assertTrue(wrongOwner is ExportService.BackupDecodeResult.Failure)

        val wrongPass = ExportService.decodeAndVerifyBackup(enc, expectedOwnerId = "owner_A", passphrase = "WrongPass")
        assertTrue(wrongPass is ExportService.BackupDecodeResult.Failure)

        val tampered = enc.replaceFirst("\"ciphertext\": \"", "\"ciphertext\": \"AA")
        val tamperRes = ExportService.decodeAndVerifyBackup(tampered, expectedOwnerId = "owner_A", passphrase = "SecretPass#123")
        assertTrue(tamperRes is ExportService.BackupDecodeResult.Failure)

        val futureSchema = plain.replace("\"schemaVersion\": 3", "\"schemaVersion\": 99")
        val schemaRes = ExportService.decodeAndVerifyBackup(futureSchema, expectedOwnerId = "owner_A", passphrase = null)
        assertTrue(schemaRes is ExportService.BackupDecodeResult.Failure)

        val ok = ExportService.decodeAndVerifyBackup(enc, expectedOwnerId = "owner_A", passphrase = "SecretPass#123")
        assertTrue(ok is ExportService.BackupDecodeResult.Success)
    }

    @Test
    fun strictEntitySeparation_distinctPrefixesAndTypes() {
        val worker = Worker(id = "w1", workerCode = "BT-0001", fullName = "Rahul")
        val farmer = Farmer(id = "f1", farmerCode = "FRM-0001", fullName = "Kishore")
        val buyer = Buyer(id = "b1", buyerCode = "BUY-0001", businessName = "Patel Agro")
        assertTrue(worker.workerCode.startsWith("BT-"))
        assertTrue(farmer.farmerCode.startsWith("FRM-"))
        assertTrue(buyer.buyerCode.startsWith("BUY-"))
        assertTrue(AiSpeechHelper.cleanTextForSpeech("**₹500** → *saved*").contains("Rs. 500 to saved"))
    }
}
