package com.example

import android.content.Context
import androidx.core.content.res.ResourcesCompat
import androidx.test.core.app.ApplicationProvider
import com.example.data.export.ApmcPdfGenerator
import com.example.data.model.ApmcSale
import com.example.data.model.Buyer
import com.example.data.model.BuyerPayment
import com.example.data.model.Farmer
import com.example.data.model.FarmerPayment
import com.example.data.model.SaleAllocation
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Verifies APMC PDF statement content, Gujarati/Hindi/English font loading,
 * reversal filtering, and formatting. Note: android.graphics.pdf.PdfDocument
 * native rendering is unsupported in Robolectric JVM shadows and must be
 * smoke-tested on a device/streaming emulator.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ApmcPdfTest {

    @Test
    fun farmerAndBuyerStatementContent_filtersReversed_andLoadsBundledFonts() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        assertNotNull(ResourcesCompat.getFont(ctx, R.font.noto_sans_gujarati))
        assertNotNull(ResourcesCompat.getFont(ctx, R.font.noto_sans_devanagari))
        assertNotNull(ResourcesCompat.getFont(ctx, R.font.manrope))
        assertNotNull(ResourcesCompat.getFont(ctx, R.font.playfair_display))

        val farmer = Farmer(
            id = "f1", farmerCode = "FRM-001", fullName = "કિશોર દેસાઈ", village = "Morbi",
            mobile = "9876543210", totalSoldGrams = 100_000L, totalGrossSalePaise = 500_000L,
            totalPayablePaise = 487_500L, totalPaidPaise = 200_000L, outstandingPayablePaise = 287_500L
        )
        val sales = listOf(
            ApmcSale(id = "s1", saleCode = "SAL-001", farmerId = "f1", commodityName = "Cotton", date = "2026-12-20", unit = "quintal", totalWeightGrams = 100_000L, grossSalePaise = 500_000L, commissionPaise = 12_500L, netFarmerPayablePaise = 487_500L),
            ApmcSale(id = "s_rev", saleCode = "SAL-002", farmerId = "f1", commodityName = "Cotton", date = "2026-12-21", unit = "quintal", totalWeightGrams = 50_000L, grossSalePaise = 250_000L, status = "reversed")
        )
        val fPays = listOf(
            FarmerPayment(id = "fp1", paymentCode = "FPY-001", farmerId = "f1", accountName = "Main Cash", date = "2026-12-21", amountPaise = 200_000L, paymentMethod = "Cash"),
            FarmerPayment(id = "fp_rev", paymentCode = "FPY-002", farmerId = "f1", accountName = "Main Cash", date = "2026-12-22", amountPaise = 100_000L, paymentMethod = "Cash", status = "reversed")
        )

        val fContent = ApmcPdfGenerator.buildFarmerStatementContent(farmer, sales, fPays)
        assertTrue(fContent.fileName.startsWith("farmer_FRM-001_"))
        assertTrue(fContent.fileName.endsWith(".pdf"))
        assertTrue(fContent.partyLine.contains("કિશોર દેસાઈ"))
        assertEquals(2, fContent.rows.size) // Reversed sale & payment excluded
        assertTrue(fContent.rows.any { it.second.contains("SAL-001") && it.third.contains("4,875.00") })
        assertTrue(fContent.rows.any { it.second.contains("FPY-001") && it.third.contains("2,000.00") })
        assertTrue(fContent.summaryPairs.any { it.first == "Balance Due" && it.second.contains("2,875.00") })

        val buyer = Buyer(
            id = "b1", buyerCode = "BUY-001", businessName = "Patel Agro Mills", village = "Rajkot",
            mobile = "9876500002", totalPurchasedGrams = 100_000L, totalPurchasePaise = 500_000L,
            totalReceivedPaise = 300_000L, outstandingReceivablePaise = 200_000L
        )
        val allocs = listOf(
            SaleAllocation(id = "a1", saleCode = "SAL-001", buyerId = "b1", commodityName = "Cotton", date = "2026-12-20", dueDate = "2026-12-27", unit = "quintal", quantityGrams = 100_000L, grossAmountPaise = 500_000L),
            SaleAllocation(id = "a_rev", saleCode = "SAL-002", buyerId = "b1", commodityName = "Cotton", date = "2026-12-21", dueDate = "2026-12-28", unit = "quintal", quantityGrams = 50_000L, grossAmountPaise = 250_000L, status = "reversed")
        )
        val bPays = listOf(
            BuyerPayment(id = "bp1", paymentCode = "BPY-001", buyerId = "b1", accountName = "Bank", date = "2026-12-21", amountPaise = 300_000L)
        )
        val bContent = ApmcPdfGenerator.buildBuyerStatementContent(buyer, allocs, bPays)
        assertTrue(bContent.fileName.startsWith("buyer_BUY-001_"))
        assertEquals(2, bContent.rows.size) // Reversed allocation excluded
        assertTrue(bContent.rows.any { it.second.contains("SAL-001") && it.third.contains("5,000.00") })
        assertTrue(bContent.summaryPairs.any { it.first == "Receivable" && it.second.contains("2,000.00") })
    }
}
