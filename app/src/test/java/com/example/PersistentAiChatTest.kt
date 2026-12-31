package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.data.model.AiConversationRecord
import com.example.data.model.AiMessage
import com.example.data.model.AiMessageSyncStatus
import com.example.data.model.OperatorModule
import com.example.data.model.PendingOpStatus
import com.example.data.model.UniversalPendingOp
import com.example.data.repository.AiChatRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class PersistentAiChatTest {

    private lateinit var repo: AiChatRepository
    private val uid = "owner_test_uid"

    @Before
    fun setup() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val prefs = ctx.getSharedPreferences("bt_ai_chat_test_prefs", Context.MODE_PRIVATE)
        prefs.edit().clear().commit()
        repo = AiChatRepository(db = null, prefs = prefs)
    }

    @Test
    fun cacheAndRestore_lastConversation_dedupMessages_andUniversalOpRoundTrip() {
        val convId = repo.generateConversationId()
        repo.setLastActiveConversationId(uid, convId)
        assertEquals(convId, repo.getLastActiveConversationId(uid))

        val conv = AiConversationRecord(
            id = convId,
            ownerId = uid,
            title = "Cotton Sale",
            lastMessagePreview = "Staged sale",
            messageCount = 1,
            lastActiveAtMs = 1_735_000_000_000L
        )
        repo.writeCachedConversations(uid, listOf(conv))
        assertEquals(1, repo.readCachedConversations(uid).size)
        assertEquals("Cotton Sale", repo.readCachedConversations(uid).first().title)

        val op = UniversalPendingOp(
            operationId = "op_123",
            idempotencyKey = "idem_abc",
            module = OperatorModule.SALES,
            opType = "record_sale",
            title = "Post Sale",
            summary = "2 qtl Cotton",
            proposedValues = mapOf("Gross" to "₹14,000.00"),
            financialImpact = "Dr Buyer ₹14,000.00",
            expectedVersionHash = "vh_deadbeef",
            expiresAtMs = System.currentTimeMillis() + 600_000L,
            payloadJson = """{"arrivalId":"arr1"}""",
            status = PendingOpStatus.PENDING
        )
        val m1 = AiMessage(
            id = "msg_1", conversationId = convId, isUser = false,
            content = "Please confirm sale", timestamp = "10:15",
            createdAtMs = 1000L, syncStatus = AiMessageSyncStatus.PENDING,
            universalOps = listOf(op)
        )
        // Duplicate ID should be deduplicated
        repo.writeCachedMessages(uid, convId, listOf(m1, m1))
        val restored = repo.readCachedMessages(uid, convId)
        assertEquals(1, restored.size)
        assertEquals(1, restored.first().universalOps.size)
        assertEquals("op_123", restored.first().universalOps.first().operationId)
        assertEquals("vh_deadbeef", restored.first().universalOps.first().expectedVersionHash)
        assertEquals("₹14,000.00", restored.first().universalOps.first().proposedValues["Gross"])
    }

    @Test
    fun offlineQueue_andExecutedIdempotencyKeys_preventDuplicates() {
        val convId = "conv_offline"
        val msg = AiMessage(
            id = "msg_off_1", conversationId = convId, isUser = true,
            content = "Add farmer Kishore", timestamp = "11:00", createdAtMs = 2000L
        )
        repo.enqueueOfflineMessage(uid, convId, msg)
        repo.enqueueOfflineMessage(uid, convId, msg) // duplicate enqueue replaces by opKey
        assertEquals(1, repo.readOfflineQueue(uid).size)

        assertFalse(repo.isOpKeyExecuted(uid, "idem_xyz"))
        repo.markOpKeyExecuted(uid, "idem_xyz")
        assertTrue(repo.isOpKeyExecuted(uid, "idem_xyz"))
    }
}
