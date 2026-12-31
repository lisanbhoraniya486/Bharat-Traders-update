package com.example

import com.example.data.model.AppLanguage
import com.example.data.model.Arrival
import com.example.data.model.Buyer
import com.example.data.model.CashBankAccount
import com.example.data.model.Commodity
import com.example.data.model.Farmer
import com.example.data.model.WorkflowDependencyKind
import com.example.data.repository.ApmcAiToolExecutor
import com.example.data.repository.ApmcAiToolSchemas
import com.example.data.repository.ApmcLiveSnapshot
import com.example.data.util.GujaratiAccountingParser
import com.example.data.util.GujaratiAccountingParser.AccountingIntent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class AiMissingRecordAndConfirmTest {

    @Test
    fun gujaratiParser_handlesIndicDigits_multilingualIntents_andTypedConfirmationBypass() {
        assertEquals("500", GujaratiAccountingParser.normalizeIndicDigits("૫૦૦"))
        assertEquals("1250", GujaratiAccountingParser.normalizeIndicDigits("१२५०"))

        assertEquals(AppLanguage.GU, GujaratiAccountingParser.detectLanguage("મોરબી ગામની બાકી બતાવો"))
        assertEquals(AppLanguage.HI, GujaratiAccountingParser.detectLanguage("रामेश को 500 रुपये दिए"))
        assertEquals(AppLanguage.GU, GujaratiAccountingParser.detectLanguage("ramesh ni baki batavo"))

        val paidPhrase = GujaratiAccountingParser.parse("રમેશને ૫૦૦ રૂપિયા ચૂકવી દીધા")
        assertEquals(AccountingIntent.PAYMENT_MADE_NEEDS_CLARIFICATION, paidPhrase.intent)
        assertEquals(50_000L, paidPhrase.amountPaise)

        val recvPhrase = GujaratiAccountingParser.parse("Ramesh pase thi 1200 rupiya malya UPI")
        assertEquals(AccountingIntent.PAYMENT_RECEIVED, recvPhrase.intent)
        assertEquals(120_000L, recvPhrase.amountPaise)
        assertEquals("UPI", recvPhrase.paymentMethod)

        // Direct typed confirmation bypass
        assertTrue(GujaratiAccountingParser.isDirectTypedConfirmation("Confirm"))
        assertTrue(GujaratiAccountingParser.isDirectTypedConfirmation("Confirm & Save"))
        assertTrue(GujaratiAccountingParser.isDirectTypedConfirmation("હા"))
        assertTrue(GujaratiAccountingParser.isDirectTypedConfirmation("મંજૂર છે"))
        assertTrue(GujaratiAccountingParser.isDirectTypedConfirmation("हां सेव करो"))
        assertFalse(GujaratiAccountingParser.isDirectTypedConfirmation("Add 500 to Ramesh"))

        // Direct typed cancellation bypass
        assertTrue(GujaratiAccountingParser.isDirectTypedCancellation("cancel"))
        assertTrue(GujaratiAccountingParser.isDirectTypedCancellation("રદ કરો"))
        assertTrue(GujaratiAccountingParser.isDirectTypedCancellation("नहीं"))
        assertFalse(GujaratiAccountingParser.isDirectTypedCancellation("yes"))

        // Fuzzy consonant skeleton matching
        assertEquals(
            GujaratiAccountingParser.consonantSkeleton("lisan"),
            GujaratiAccountingParser.consonantSkeleton("lishan")
        )
    }

    @Test
    fun recordArrival_withMissingFarmerAndCommodity_startsMissingRecordWorkflow() {
        val ctx = ApmcAiToolExecutor.MutableContext(
            userMessage = "Record arrival of 50 qtl Groundnut from Kishore",
            snapshot = ApmcLiveSnapshot()
        )
        val res = ApmcAiToolExecutor.executeTool(
            "record_arrival",
            mapOf("farmerNameOrId" to "Kishore", "commodityNameOrId" to "Groundnut", "grossWeight" to "50", "unit" to "quintal"),
            ctx
        )
        assertEquals("MISSING_DEPENDENCY", res.optString("status"))
        assertFalse(res.optBoolean("saved"))
        assertTrue(ctx.universalOps.isEmpty())
        val wf = ctx.missingWorkflowProposal
        assertNotNull(wf)
        assertEquals(2, wf!!.missingDependencies.size)
        assertEquals(WorkflowDependencyKind.FARMER, wf.missingDependencies[0].kind)
        assertEquals(WorkflowDependencyKind.COMMODITY, wf.missingDependencies[1].kind)
        assertEquals("record_arrival", wf.originalToolName)
    }

    @Test
    fun recordSale_whenEntitiesExist_stagesUniversalPendingOpWithVersionHashAndExpiry() {
        val snapshot = ApmcLiveSnapshot(
            farmers = listOf(Farmer(id = "f1", farmerCode = "FRM-1", fullName = "Kishore", village = "Morbi")),
            buyers = listOf(Buyer(id = "b1", buyerCode = "BUY-1", businessName = "Patel Agro", village = "Rajkot", outstandingReceivablePaise = 100_000L)),
            commodities = listOf(Commodity(id = "c1", code = "COT", name = "Cotton", defaultUnit = "quintal", commissionType = "percent", commissionRateBps = 250L)),
            arrivals = listOf(Arrival(id = "arr1", arrivalCode = "ARR-1", farmerId = "f1", farmerCode = "FRM-1", farmerName = "Kishore", commodityId = "c1", commodityName = "Cotton", unit = "quintal", grossWeightGrams = 500_000L, netWeightGrams = 500_000L, remainingWeightGrams = 500_000L)),
            cashBankAccounts = listOf(CashBankAccount(id = "acc1", name = "Cash", accountType = "cash"))
        )
        val ctx = ApmcAiToolExecutor.MutableContext("Sell 2 qtl Cotton to Patel Agro at 7000", snapshot)
        val res = ApmcAiToolExecutor.executeTool(
            "record_sale",
            mapOf("arrivalCodeOrId" to "ARR-1", "buyerNameOrId" to "Patel Agro", "quantity" to "2", "rateRupeesPerUnit" to "7000"),
            ctx
        )
        assertEquals("STAGED_FOR_CONFIRMATION", res.optString("status"))
        assertEquals(1, ctx.universalOps.size)
        val op = ctx.universalOps.first()
        assertTrue(op.operationId.startsWith("op_"))
        assertTrue(op.idempotencyKey.startsWith("idem_"))
        assertTrue(op.expectedVersionHash.startsWith("vh_"))
        assertFalse(op.isExpired())
        assertTrue(op.financialImpact.contains("₹14,000"))
    }

    @Test
    fun apmcToolSchemas_allDeclared_andNoEmptyEnums() {
        val decls = ApmcAiToolSchemas.allDeclarations()
        assertEquals(18, decls.size)
        assertEquals(18, ApmcAiToolSchemas.toolNames.size)
    }
}
