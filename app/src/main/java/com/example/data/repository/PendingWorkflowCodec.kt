package com.example.data.repository

import com.example.data.model.PendingWorkflow
import com.example.data.model.PendingWorkflowDependency
import com.example.data.model.WorkflowDependencyKind
import org.json.JSONArray
import org.json.JSONObject

/**
 * Pure JSON codec and argument patcher for [PendingWorkflow], enabling missing-record
 * workflows (Workers + all APMC master entities) to survive app restarts and safely
 * patch nested array slots like `allocations[1].buyerNameOrId` or `items[0].workerId`.
 */
object PendingWorkflowCodec {

    private val INDEXED_SLOT_REGEX = Regex("^([a-zA-Z0-9_]+)\\[(\\d+)]\\.([a-zA-Z0-9_]+)$")

    fun toJson(wf: PendingWorkflow): String {
        val depsArr = JSONArray()
        wf.missingDependencies.forEach { d ->
            depsArr.put(
                JSONObject()
                    .put("kind", d.kind.value)
                    .put("requestedName", d.requestedName)
                    .put("whyNeeded", d.whyNeeded)
                    .put("requiredFields", JSONArray(d.requiredFields))
                    .put("status", d.status)
                    .put("collectedData", JSONObject(d.collectedData))
                    .put("missingFields", JSONArray(d.missingFields))
                    .put("argSlot", d.argSlot ?: "")
                    .put("createdRecordId", d.createdRecordId ?: "")
                    .put("createdRecordLabel", d.createdRecordLabel ?: "")
            )
        }
        return JSONObject()
            .put("workflowId", wf.workflowId)
            .put("originalMessage", wf.originalMessage)
            .put("originalToolName", wf.originalToolName)
            .put("originalArgsJson", wf.originalArgsJson)
            .put("missingDependencies", depsArr)
            .put("activeDependencyIndex", wf.activeDependencyIndex)
            .put("status", wf.status)
            .put("resolvedIds", JSONObject(wf.resolvedIds))
            .put("createdAtMs", wf.createdAtMs)
            .put("updatedAtMs", wf.updatedAtMs)
            .toString()
    }

    fun fromJson(raw: String?): PendingWorkflow? {
        if (raw.isNullOrBlank()) return null
        return runCatching {
            val o = JSONObject(raw)
            val wfId = o.optString("workflowId")
            val toolName = o.optString("originalToolName")
            if (wfId.isBlank() || toolName.isBlank()) return null
            val depsArr = o.optJSONArray("missingDependencies") ?: JSONArray()
            val deps = (0 until depsArr.length()).mapNotNull { i ->
                val d = depsArr.optJSONObject(i) ?: return@mapNotNull null
                PendingWorkflowDependency(
                    kind = WorkflowDependencyKind.fromValue(d.optString("kind")),
                    requestedName = d.optString("requestedName"),
                    whyNeeded = d.optString("whyNeeded"),
                    requiredFields = d.optJSONArray("requiredFields")?.toStringList().orEmpty(),
                    status = d.optString("status", "pending"),
                    collectedData = d.optJSONObject("collectedData").toStringMap(),
                    missingFields = d.optJSONArray("missingFields")?.toStringList().orEmpty(),
                    argSlot = d.optString("argSlot").takeIf { it.isNotBlank() },
                    createdRecordId = d.optString("createdRecordId").takeIf { it.isNotBlank() },
                    createdRecordLabel = d.optString("createdRecordLabel").takeIf { it.isNotBlank() }
                )
            }
            if (deps.isEmpty()) return null
            PendingWorkflow(
                workflowId = wfId,
                originalMessage = o.optString("originalMessage"),
                originalToolName = toolName,
                originalArgsJson = o.optString("originalArgsJson", "{}"),
                missingDependencies = deps,
                activeDependencyIndex = o.optInt("activeDependencyIndex", 0).coerceIn(0, deps.lastIndex),
                status = o.optString("status", "awaiting_permission"),
                resolvedIds = o.optJSONObject("resolvedIds").toStringMap(),
                createdAtMs = o.optLong("createdAtMs", System.currentTimeMillis()),
                updatedAtMs = o.optLong("updatedAtMs", System.currentTimeMillis())
            )
        }.getOrNull()
    }

    /**
     * Patches flat keys (`buyerNameOrId`) and indexed nested array keys
     * (`allocations[1].buyerNameOrId`, `items[0].workerId`) with real verified record IDs.
     */
    fun patchOriginalArgs(originalArgsJson: String, resolvedIds: Map<String, String>): JSONObject {
        val patched = runCatching { JSONObject(originalArgsJson) }.getOrDefault(JSONObject())
        resolvedIds.forEach { (slot, realId) ->
            val match = INDEXED_SLOT_REGEX.matchEntire(slot)
            if (match != null) {
                val arrKey = match.groupValues[1]
                val idx = match.groupValues[2].toIntOrNull() ?: return@forEach
                val field = match.groupValues[3]
                val arr = patched.optJSONArray(arrKey) ?: return@forEach
                val elem = arr.optJSONObject(idx) ?: return@forEach
                elem.put(field, realId)
            } else {
                patched.put(slot, realId)
            }
        }
        return patched
    }

    private fun JSONArray.toStringList(): List<String> =
        (0 until length()).mapNotNull { optString(it).takeIf(String::isNotBlank) }

    private fun JSONObject?.toStringMap(): Map<String, String> {
        if (this == null) return emptyMap()
        val out = linkedMapOf<String, String>()
        keys().forEach { k -> out[k] = optString(k) }
        return out
    }
}
