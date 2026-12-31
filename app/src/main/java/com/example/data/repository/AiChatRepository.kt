package com.example.data.repository

import android.content.Context
import android.content.SharedPreferences
import android.util.Log
import com.example.R
import com.example.data.model.AiConversationRecord
import com.example.data.model.AiMessage
import com.example.data.model.AiMessageSyncStatus
import com.example.data.model.OperatorModule
import com.example.data.model.PendingOpStatus
import com.example.data.model.UniversalPendingOp
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.snapshots
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.tasks.await
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

private const val TAG = "AiChatRepository"

/**
 * Persistent AI Conversation & Message repository matching SOURCE src/lib/aiChatDb.ts:
 * - Firestore path: users/{uid}/aiConversations/{convId}/messages/{msgId}
 * - Per-user local SharedPreferences cache for instant reopen & offline durability
 * - Deduplicated offline sync queue (by deterministic messageId / opKey)
 * - Last active conversation restore + conversation switching + pagination helper
 * - Pending UniversalPendingOp persistence inside message metaJson
 */
class AiChatRepository(
    private val db: FirebaseFirestore?,
    private val prefs: SharedPreferences
) {
    constructor(context: Context) : this(
        runCatching {
            FirebaseFirestore.getInstance(
                context.applicationContext.getString(R.string.firestore_database_id)
            )
        }.getOrNull(),
        context.applicationContext.getSharedPreferences("bt_ai_chat_cache_v1", Context.MODE_PRIVATE)
    )

    private fun convsCol(uid: String) =
        db!!.collection("users").document(uid).collection("aiConversations")

    private fun msgsCol(uid: String, convId: String) =
        convsCol(uid).document(convId).collection("messages")

    private fun lastConvKey(uid: String) = "last_conv_$uid"
    private fun cacheConvsKey(uid: String) = "convs_$uid"
    private fun cacheMsgsKey(uid: String, convId: String) = "msgs_${uid}_$convId"
    private fun queueKey(uid: String) = "queue_$uid"
    private fun executedKeysKey(uid: String) = "exec_keys_$uid"

    fun generateConversationId(): String =
        "conv_${System.currentTimeMillis().toString(36)}_${UUID.randomUUID().toString().take(8)}"

    fun generateMessageId(isUser: Boolean): String =
        "${if (isUser) "msg_u" else "msg_a"}_${System.currentTimeMillis().toString(36)}_${UUID.randomUUID().toString().take(8)}"

    fun makeTitle(firstMessage: String): String {
        val clean = firstMessage.replace(Regex("\\s+"), " ").trim()
        if (clean.isEmpty()) return "New Chat"
        return if (clean.length <= 56) clean else "${clean.take(53)}..."
    }

    // --- Last active conversation & local cache ---

    fun getLastActiveConversationId(uid: String): String? =
        prefs.getString(lastConvKey(uid), null)?.takeIf { it.isNotBlank() }

    fun setLastActiveConversationId(uid: String, convId: String?) {
        prefs.edit().apply {
            if (convId.isNullOrBlank()) remove(lastConvKey(uid))
            else putString(lastConvKey(uid), convId)
        }.apply()
    }

    fun readCachedConversations(uid: String): List<AiConversationRecord> {
        val raw = prefs.getString(cacheConvsKey(uid), null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                AiConversationRecord(
                    id = o.optString("id"),
                    ownerId = o.optString("ownerId"),
                    title = o.optString("title", "Chat"),
                    lastMessagePreview = o.optString("lastMessagePreview"),
                    messageCount = o.optInt("messageCount", 0),
                    lastActiveAtMs = o.optLong("lastActiveAtMs", 0L),
                    pendingWorkflowJson = o.optString("pendingWorkflowJson").takeIf { it.isNotBlank() },
                    status = o.optString("status", "active"),
                    hasPendingWrites = o.optBoolean("hasPendingWrites", false)
                )
            }.filter { it.ownerId == uid && it.id.isNotBlank() }
                .sortedByDescending { it.lastActiveAtMs }
        }.getOrDefault(emptyList())
    }

    fun writeCachedConversations(uid: String, convs: List<AiConversationRecord>) {
        val arr = JSONArray()
        convs.sortedByDescending { it.lastActiveAtMs }.take(60).forEach { c ->
            arr.put(
                JSONObject()
                    .put("id", c.id)
                    .put("ownerId", c.ownerId)
                    .put("title", c.title)
                    .put("lastMessagePreview", c.lastMessagePreview)
                    .put("messageCount", c.messageCount)
                    .put("lastActiveAtMs", c.lastActiveAtMs)
                    .put("pendingWorkflowJson", c.pendingWorkflowJson ?: "")
                    .put("status", c.status)
                    .put("hasPendingWrites", c.hasPendingWrites)
            )
        }
        prefs.edit().putString(cacheConvsKey(uid), arr.toString()).apply()
    }

    fun readCachedMessages(uid: String, convId: String): List<AiMessage> {
        val raw = prefs.getString(cacheMsgsKey(uid, convId), null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { i ->
                val o = arr.optJSONObject(i) ?: return@mapNotNull null
                val ops = parseUniversalOpsJson(o.optString("universalOpsJson"))
                val actions = PendingActionCodec.parse(o.optString("pendingActionsJson"))
                AiMessage(
                    id = o.optString("id"),
                    conversationId = o.optString("conversationId", convId),
                    isUser = o.optBoolean("isUser", false),
                    content = o.optString("content"),
                    dataPeriod = o.optString("dataPeriod").takeIf { it.isNotBlank() },
                    timestamp = o.optString("timestamp"),
                    createdAtMs = o.optLong("createdAtMs", 0L),
                    isError = o.optBoolean("isError", false),
                    syncStatus = AiMessageSyncStatus.fromValue(o.optString("syncStatus", "synced")),
                    pendingActions = actions,
                    universalOps = ops
                )
            }.filter { it.id.isNotBlank() }
                .distinctBy { it.id }
                .sortedBy { it.createdAtMs }
        }.getOrDefault(emptyList())
    }

    fun writeCachedMessages(uid: String, convId: String, msgs: List<AiMessage>) {
        val arr = JSONArray()
        msgs.distinctBy { it.id }.sortedBy { it.createdAtMs }.takeLast(200).forEach { m ->
            arr.put(
                JSONObject()
                    .put("id", m.id)
                    .put("conversationId", convId)
                    .put("isUser", m.isUser)
                    .put("content", m.content)
                    .put("dataPeriod", m.dataPeriod ?: "")
                    .put("timestamp", m.timestamp)
                    .put("createdAtMs", m.createdAtMs)
                    .put("isError", m.isError)
                    .put("syncStatus", m.syncStatus.value)
                    .put("pendingActionsJson", PendingActionCodec.serialize(m.pendingActions, ownerId = uid, createdAtMs = if (m.createdAtMs > 0L) m.createdAtMs else System.currentTimeMillis()))
                    .put("universalOpsJson", serializeUniversalOpsJson(m.universalOps))
            )
        }
        prefs.edit().putString(cacheMsgsKey(uid, convId), arr.toString()).apply()
    }

    // --- Executed idempotency keys (prevents double confirmation across restarts) ---

    fun isOpKeyExecuted(uid: String, key: String): Boolean {
        if (key.isBlank()) return false
        val raw = prefs.getString(executedKeysKey(uid), null) ?: return false
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).any { arr.optString(it) == key }
        }.getOrDefault(false)
    }

    fun markOpKeyExecuted(uid: String, key: String) {
        if (key.isBlank()) return
        val existing = runCatching {
            val arr = JSONArray(prefs.getString(executedKeysKey(uid), "[]"))
            (0 until arr.length()).map { arr.optString(it) }.toMutableSet()
        }.getOrDefault(mutableSetOf())
        existing.add(key)
        val trimmed = existing.toList().takeLast(300)
        val out = JSONArray()
        trimmed.forEach { out.put(it) }
        prefs.edit().putString(executedKeysKey(uid), out.toString()).apply()
    }

    // --- Offline Queue ---

    fun enqueueOfflineMessage(uid: String, convId: String, msg: AiMessage) {
        val current = readOfflineQueue(uid).toMutableList()
        val key = "save_msg:$convId:${msg.id}"
        current.removeAll { it.optString("opKey") == key }
        current.add(
            JSONObject()
                .put("opKey", key)
                .put("conversationId", convId)
                .put("messageId", msg.id)
                .put("isUser", msg.isUser)
                .put("content", msg.content)
                .put("timestamp", msg.timestamp)
                .put("createdAtMs", msg.createdAtMs)
                .put("isError", msg.isError)
                .put("pendingActionsJson", PendingActionCodec.serialize(msg.pendingActions, ownerId = uid, createdAtMs = if (msg.createdAtMs > 0L) msg.createdAtMs else System.currentTimeMillis()))
                .put("universalOpsJson", serializeUniversalOpsJson(msg.universalOps))
        )
        val arr = JSONArray()
        current.takeLast(200).forEach { arr.put(it) }
        prefs.edit().putString(queueKey(uid), arr.toString()).apply()
    }

    fun readOfflineQueue(uid: String): List<JSONObject> {
        val raw = prefs.getString(queueKey(uid), null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            (0 until arr.length()).mapNotNull { arr.optJSONObject(it) }
        }.getOrDefault(emptyList())
    }

    private fun removeFromOfflineQueue(uid: String, opKey: String) {
        val next = readOfflineQueue(uid).filterNot { it.optString("opKey") == opKey }
        val arr = JSONArray()
        next.forEach { arr.put(it) }
        prefs.edit().putString(queueKey(uid), arr.toString()).apply()
    }

    // --- Real-time Firestore Observers ---

    fun observeConversations(uid: String): Flow<List<AiConversationRecord>> {
        val firestore = db ?: return kotlinx.coroutines.flow.flowOf(readCachedConversations(uid))
        return convsCol(uid)
            .whereEqualTo("ownerId", uid)
            .snapshots()
            .map { snap ->
                val list = snap.documents.mapNotNull { d -> docToConv(d) }
                    .sortedByDescending { it.lastActiveAtMs }
                writeCachedConversations(uid, list)
                list
            }
            .catch { err ->
                if (err is CancellationException) throw err
                Log.w(TAG, "observeConversations fallback to cache: ${err.localizedMessage}")
                emit(readCachedConversations(uid))
            }
    }

    fun observeMessages(uid: String, convId: String, pageLimit: Int = 80): Flow<List<AiMessage>> {
        val firestore = db ?: return kotlinx.coroutines.flow.flowOf(readCachedMessages(uid, convId))
        return msgsCol(uid, convId)
            .whereEqualTo("ownerId", uid)
            .snapshots()
            .map { snap ->
                val sorted = snap.documents.mapNotNull { d -> docToMsg(d, convId) }
                    .distinctBy { it.id }
                    .sortedBy { it.createdAtMs }
                val rows = if (sorted.size > pageLimit) sorted.takeLast(pageLimit) else sorted
                writeCachedMessages(uid, convId, rows)
                rows
            }
            .catch { err ->
                if (err is CancellationException) throw err
                Log.w(TAG, "observeMessages fallback to cache: ${err.localizedMessage}")
                emit(readCachedMessages(uid, convId))
            }
    }

    // --- Writes (with offline fallback + deterministic dedup) ---

    suspend fun ensureConversationExists(uid: String, convId: String, title: String, preview: String = "") {
        val firestore = db ?: return
        val ref = convsCol(uid).document(convId)
        val now = System.currentTimeMillis()
        runCatching {
            val snap = ref.get().await()
            if (!snap.exists()) {
                ref.set(
                    mapOf(
                        "id" to convId,
                        "ownerId" to uid,
                        "title" to title.trim().ifBlank { "New Chat" }.take(120),
                        "lastMessagePreview" to preview.trim().take(240),
                        "messageCount" to 0L,
                        "lastActiveAtMs" to now,
                        "status" to "active",
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }
        }.onFailure { err ->
            Log.w(TAG, "ensureConversationExists deferred: ${err.localizedMessage}")
        }
    }

    suspend fun saveWorkflowState(uid: String, convId: String, workflowJson: String?) {
        val cached = readCachedConversations(uid).map {
            if (it.id == convId) it.copy(pendingWorkflowJson = workflowJson) else it
        }
        writeCachedConversations(uid, cached)
        val firestore = db ?: return
        runCatching {
            convsCol(uid).document(convId).update(
                mapOf(
                    "pendingWorkflowJson" to (workflowJson ?: "").take(16000),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
            ).await()
        }.onFailure { Log.w(TAG, "saveWorkflowState failed: ${it.localizedMessage}") }
    }

    suspend fun persistMessage(uid: String, convId: String, msg: AiMessage, titleHint: String? = null): AiMessageSyncStatus {
        val firestore = db
        if (firestore == null) {
            enqueueOfflineMessage(uid, convId, msg)
            return AiMessageSyncStatus.PENDING
        }
        val cleanContent = msg.content.trim().take(20000)
        if (cleanContent.isEmpty()) return AiMessageSyncStatus.SYNCED
        val createdAtMs = if (msg.createdAtMs > 0L) msg.createdAtMs else System.currentTimeMillis()
        val preview = cleanContent.replace(Regex("\\s+"), " ").take(240)
        val metaJson = buildMetaJson(uid, msg)

        return try {
            val convRef = convsCol(uid).document(convId)
            val convSnap = convRef.get().await()
            if (!convSnap.exists()) {
                convRef.set(
                    mapOf(
                        "id" to convId,
                        "ownerId" to uid,
                        "title" to (titleHint ?: makeTitle(cleanContent)).take(120),
                        "lastMessagePreview" to preview,
                        "messageCount" to 1L,
                        "lastActiveAtMs" to createdAtMs,
                        "status" to "active",
                        "createdAt" to FieldValue.serverTimestamp(),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            } else {
                val prevCount = convSnap.getLong("messageCount") ?: 0L
                val prevTitle = convSnap.getString("title") ?: "New Chat"
                val nextTitle = if (prevTitle == "New Chat" && msg.isUser) makeTitle(cleanContent) else prevTitle
                convRef.update(
                    mapOf(
                        "title" to nextTitle,
                        "lastMessagePreview" to preview,
                        "messageCount" to (prevCount + 1L),
                        "lastActiveAtMs" to maxOf(createdAtMs, convSnap.getLong("lastActiveAtMs") ?: 0L),
                        "updatedAt" to FieldValue.serverTimestamp()
                    )
                ).await()
            }

            val mRef = msgsCol(uid, convId).document(msg.id)
            val mSnap = mRef.get().await()
            if (!mSnap.exists()) {
                val data = mutableMapOf<String, Any>(
                    "id" to msg.id,
                    "ownerId" to uid,
                    "conversationId" to convId,
                    "role" to if (msg.isUser) "user" else "assistant",
                    "content" to cleanContent,
                    "timestampLabel" to msg.timestamp.take(40),
                    "createdAtMs" to createdAtMs,
                    "msgStatus" to if (msg.isError) "error" else "normal",
                    "syncStatus" to "synced",
                    "createdAt" to FieldValue.serverTimestamp(),
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                msg.dataPeriod?.takeIf { it.isNotBlank() }?.let { data["dataPeriod"] = it.take(160) }
                if (metaJson.isNotBlank()) data["metaJson"] = metaJson
                mRef.set(data).await()
            } else {
                val patch = mutableMapOf<String, Any>(
                    "syncStatus" to "synced",
                    "msgStatus" to if (msg.isError) "error" else "normal",
                    "updatedAt" to FieldValue.serverTimestamp()
                )
                if (metaJson.isNotBlank()) patch["metaJson"] = metaJson
                mRef.update(patch).await()
            }
            removeFromOfflineQueue(uid, "save_msg:$convId:${msg.id}")
            AiMessageSyncStatus.SYNCED
        } catch (e: Exception) {
            Log.w(TAG, "persistMessage queued offline: ${e.localizedMessage}")
            enqueueOfflineMessage(uid, convId, msg)
            AiMessageSyncStatus.PENDING
        }
    }

    suspend fun updateMessageUniversalOps(uid: String, convId: String, msg: AiMessage) {
        updateMessageConfirmationCards(uid, convId, msg)
    }

    suspend fun updateMessagePendingActions(uid: String, convId: String, msg: AiMessage) {
        updateMessageConfirmationCards(uid, convId, msg)
    }

    private suspend fun updateMessageConfirmationCards(uid: String, convId: String, msg: AiMessage) {
        val cached = readCachedMessages(uid, convId).map { if (it.id == msg.id) msg else it }
        writeCachedMessages(uid, convId, cached)
        val firestore = db ?: return
        val metaJson = buildMetaJson(uid, msg)
        if (metaJson.isBlank()) return
        runCatching {
            msgsCol(uid, convId).document(msg.id).update(
                mapOf("metaJson" to metaJson, "updatedAt" to FieldValue.serverTimestamp())
            ).await()
        }.onFailure { Log.w(TAG, "updateMessageConfirmationCards deferred: ${it.localizedMessage}") }
    }

    suspend fun flushOfflineQueue(uid: String): Int {
        val queued = readOfflineQueue(uid)
        if (queued.isEmpty()) return 0
        var flushed = 0
        for (item in queued) {
            val convId = item.optString("conversationId")
            val msgId = item.optString("messageId")
            if (convId.isBlank() || msgId.isBlank()) continue
            val msg = AiMessage(
                id = msgId,
                conversationId = convId,
                isUser = item.optBoolean("isUser", false),
                content = item.optString("content"),
                timestamp = item.optString("timestamp"),
                createdAtMs = item.optLong("createdAtMs", System.currentTimeMillis()),
                isError = item.optBoolean("isError", false),
                syncStatus = AiMessageSyncStatus.PENDING,
                pendingActions = PendingActionCodec.parse(item.optString("pendingActionsJson")),
                universalOps = parseUniversalOpsJson(item.optString("universalOpsJson"))
            )
            if (persistMessage(uid, convId, msg) == AiMessageSyncStatus.SYNCED) {
                flushed++
            }
        }
        return flushed
    }

    // --- Serialization helpers ---

    private fun buildMetaJson(uid: String, msg: AiMessage): String {
        if (msg.universalOps.isEmpty() && msg.pendingActions.isEmpty()) return ""
        val obj = JSONObject()
        if (msg.universalOps.isNotEmpty()) {
            obj.put("universalOps", JSONArray(serializeUniversalOpsJson(msg.universalOps)))
        }
        if (msg.pendingActions.isNotEmpty()) {
            val createdMs = if (msg.createdAtMs > 0L) msg.createdAtMs else System.currentTimeMillis()
            obj.put("pendingActions", JSONArray(PendingActionCodec.serialize(msg.pendingActions, ownerId = uid, createdAtMs = createdMs)))
        }
        return obj.toString().take(195000)
    }

    private fun docToConv(doc: DocumentSnapshot): AiConversationRecord? {
        val id = doc.getString("id")?.takeIf { it.isNotBlank() } ?: doc.id
        return AiConversationRecord(
            id = id,
            ownerId = doc.getString("ownerId") ?: "",
            title = doc.getString("title") ?: "Chat",
            lastMessagePreview = doc.getString("lastMessagePreview") ?: "",
            messageCount = (doc.getLong("messageCount") ?: 0L).toInt(),
            lastActiveAtMs = doc.getLong("lastActiveAtMs") ?: 0L,
            pendingWorkflowJson = doc.getString("pendingWorkflowJson")?.takeIf { it.isNotBlank() },
            status = doc.getString("status") ?: "active",
            hasPendingWrites = doc.metadata.hasPendingWrites()
        )
    }

    private fun docToMsg(doc: DocumentSnapshot, convId: String): AiMessage? {
        val id = doc.getString("id")?.takeIf { it.isNotBlank() } ?: doc.id
        val metaRaw = doc.getString("metaJson").orEmpty()
        var ops: List<UniversalPendingOp> = emptyList()
        var actions: List<com.example.data.model.AiPendingAction> = emptyList()
        if (metaRaw.isNotBlank()) {
            runCatching {
                val obj = JSONObject(metaRaw)
                obj.optJSONArray("universalOps")?.let { ops = parseUniversalOpsJson(it.toString()) }
                obj.optJSONArray("pendingActions")?.let { actions = PendingActionCodec.parse(it.toString()) }
            }
        }
        val rawSync = doc.getString("syncStatus") ?: "synced"
        val syncStatus = if (doc.metadata.hasPendingWrites()) AiMessageSyncStatus.PENDING else AiMessageSyncStatus.fromValue(rawSync)
        return AiMessage(
            id = id,
            conversationId = doc.getString("conversationId") ?: convId,
            isUser = doc.getString("role") == "user",
            content = doc.getString("content") ?: "",
            dataPeriod = doc.getString("dataPeriod"),
            timestamp = doc.getString("timestampLabel") ?: "",
            createdAtMs = doc.getLong("createdAtMs") ?: 0L,
            isError = doc.getString("msgStatus") == "error",
            syncStatus = syncStatus,
            pendingActions = actions,
            universalOps = ops
        )
    }

    companion object {
        fun serializeUniversalOpsJson(ops: List<UniversalPendingOp>): String {
            if (ops.isEmpty()) return "[]"
            val arr = JSONArray()
            ops.forEach { op ->
                arr.put(
                    JSONObject()
                        .put("operationId", op.operationId)
                        .put("idempotencyKey", op.idempotencyKey)
                        .put("module", op.module.value)
                        .put("opType", op.opType)
                        .put("title", op.title)
                        .put("summary", op.summary)
                        .put("affectedRecords", JSONArray(op.affectedRecords))
                        .put("beforeValues", JSONObject(op.beforeValues))
                        .put("proposedValues", JSONObject(op.proposedValues))
                        .put("financialImpact", op.financialImpact)
                        .put("warnings", JSONArray(op.warnings))
                        .put("validationErrors", JSONArray(op.validationErrors))
                        .put("expectedVersionHash", op.expectedVersionHash)
                        .put("expiresAtMs", op.expiresAtMs)
                        .put("payloadJson", op.payloadJson)
                        .put("status", op.status.value)
                        .put("workflowId", op.workflowId ?: "")
                        .put("workflowDependencyIndex", op.workflowDependencyIndex ?: -1)
                        .put("workflowStepLabel", op.workflowStepLabel ?: "")
                        .put("resultSummary", op.resultSummary ?: "")
                        .put("resultRef", op.resultRef ?: "")
                        .put("error", op.error ?: "")
                )
            }
            return arr.toString()
        }

        fun parseUniversalOpsJson(raw: String?): List<UniversalPendingOp> {
            if (raw.isNullOrBlank() || raw == "[]") return emptyList()
            return runCatching {
                val arr = JSONArray(raw)
                (0 until arr.length()).mapNotNull { i ->
                    val o = arr.optJSONObject(i) ?: return@mapNotNull null
                    val aff = o.optJSONArray("affectedRecords")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()
                    val warn = o.optJSONArray("warnings")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()
                    val errs = o.optJSONArray("validationErrors")?.let { a -> (0 until a.length()).map { a.optString(it) } } ?: emptyList()
                    val before = jsonObjToMap(o.optJSONObject("beforeValues"))
                    val after = jsonObjToMap(o.optJSONObject("proposedValues"))
                    val wfIdx = o.optInt("workflowDependencyIndex", -1)
                    UniversalPendingOp(
                        operationId = o.optString("operationId"),
                        idempotencyKey = o.optString("idempotencyKey"),
                        module = OperatorModule.fromValue(o.optString("module")),
                        opType = o.optString("opType"),
                        title = o.optString("title"),
                        summary = o.optString("summary"),
                        affectedRecords = aff,
                        beforeValues = before,
                        proposedValues = after,
                        financialImpact = o.optString("financialImpact"),
                        warnings = warn,
                        validationErrors = errs,
                        expectedVersionHash = o.optString("expectedVersionHash"),
                        expiresAtMs = o.optLong("expiresAtMs", 0L),
                        payloadJson = o.optString("payloadJson", "{}"),
                        status = PendingOpStatus.fromValue(o.optString("status", "pending")),
                        workflowId = o.optString("workflowId").takeIf { it.isNotBlank() },
                        workflowDependencyIndex = if (wfIdx >= 0) wfIdx else null,
                        workflowStepLabel = o.optString("workflowStepLabel").takeIf { it.isNotBlank() },
                        resultSummary = o.optString("resultSummary").takeIf { it.isNotBlank() },
                        resultRef = o.optString("resultRef").takeIf { it.isNotBlank() },
                        error = o.optString("error").takeIf { it.isNotBlank() }
                    )
                }
            }.getOrDefault(emptyList())
        }

        private fun jsonObjToMap(obj: JSONObject?): Map<String, String> {
            if (obj == null) return emptyMap()
            val out = linkedMapOf<String, String>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val k = keys.next()
                out[k] = obj.optString(k)
            }
            return out
        }
    }
}
