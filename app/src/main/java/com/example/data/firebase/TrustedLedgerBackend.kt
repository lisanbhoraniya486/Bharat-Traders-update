package com.example.data.firebase

import android.util.Log
import com.example.data.model.LedgerTransaction
import com.example.data.model.TxDraft
import com.example.data.model.Worker
import com.google.firebase.Firebase
import com.google.firebase.functions.FirebaseFunctions
import com.google.firebase.functions.FirebaseFunctionsException
import com.google.firebase.functions.functions
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.tasks.await
import org.json.JSONArray
import org.json.JSONObject

private const val TAG = "TrustedLedgerBackend"

sealed interface BackendWriteResult {
    data class Synced(val txCode: String, val txId: String = "", val serverBalancePaise: Long? = null) : BackendWriteResult
    data class Conflict(val message: String, val serverSnapshotJson: String = "") : BackendWriteResult
    data object NotDeployed : BackendWriteResult
    data class Failed(val message: String) : BackendWriteResult
}

/**
 * Gateway to the trusted Firebase Cloud Functions v2 financial backend (located in /functions).
 * Enforces authenticated owner checks, App Check, server-side validation, idempotency keys,
 * and atomic Admin SDK database transactions when deployed.
 */
class TrustedLedgerBackend(
    private val functions: FirebaseFunctions = Firebase.functions("asia-south1")
) {
    private fun mapException(e: Exception): BackendWriteResult {
        if (e is FirebaseFunctionsException) {
            return when (e.code) {
                FirebaseFunctionsException.Code.NOT_FOUND,
                FirebaseFunctionsException.Code.UNIMPLEMENTED -> {
                    Log.i(TAG, "Trusted backend function not yet deployed (${e.code}); caller may fall back carefully.")
                    BackendWriteResult.NotDeployed
                }
                FirebaseFunctionsException.Code.ABORTED,
                FirebaseFunctionsException.Code.ALREADY_EXISTS,
                FirebaseFunctionsException.Code.FAILED_PRECONDITION -> {
                    BackendWriteResult.Conflict(
                        message = e.message ?: "Transaction conflict detected on server.",
                        serverSnapshotJson = e.details?.toString() ?: ""
                    )
                }
                else -> BackendWriteResult.Failed(e.message ?: "Backend request failed (${e.code}).")
            }
        }
        return BackendWriteResult.Failed(e.localizedMessage ?: "Network error contacting trusted backend.")
    }

    suspend fun createTransaction(
        worker: Worker,
        draft: TxDraft,
        amountPaise: Long,
        clientRequestId: String
    ): BackendWriteResult = try {
        val data = hashMapOf(
            "workerId" to worker.id,
            "type" to draft.type.value,
            "amountPaise" to amountPaise,
            "date" to draft.date,
            "time" to draft.time,
            "description" to draft.description.trim(),
            "workDetails" to draft.workDetails.trim(),
            "paymentMethod" to draft.paymentMethod.value,
            "referenceNumber" to draft.referenceNumber.trim(),
            "notes" to draft.notes.trim(),
            "clientRequestId" to clientRequestId
        )
        val res = functions.getHttpsCallable("createTransaction").call(data).await()
        val map = res.data as? Map<*, *>
        BackendWriteResult.Synced(
            txCode = map?.get("txCode")?.toString().orEmpty(),
            txId = map?.get("txId")?.toString().orEmpty(),
            serverBalancePaise = (map?.get("outstandingBalancePaise") as? Number)?.toLong()
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        mapException(e)
    }

    suspend fun editTransaction(
        txId: String,
        draft: TxDraft,
        amountPaise: Long,
        expectedUpdatedAtMs: Long,
        clientRequestId: String
    ): BackendWriteResult = try {
        val data = hashMapOf(
            "txId" to txId,
            "type" to draft.type.value,
            "amountPaise" to amountPaise,
            "date" to draft.date,
            "time" to draft.time,
            "description" to draft.description.trim(),
            "workDetails" to draft.workDetails.trim(),
            "paymentMethod" to draft.paymentMethod.value,
            "referenceNumber" to draft.referenceNumber.trim(),
            "notes" to draft.notes.trim(),
            "expectedUpdatedAtMs" to expectedUpdatedAtMs,
            "clientRequestId" to clientRequestId
        )
        val res = functions.getHttpsCallable("editTransaction").call(data).await()
        val map = res.data as? Map<*, *>
        BackendWriteResult.Synced(
            txCode = map?.get("txCode")?.toString().orEmpty(),
            txId = txId,
            serverBalancePaise = (map?.get("outstandingBalancePaise") as? Number)?.toLong()
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        mapException(e)
    }

    suspend fun reverseTransaction(
        txId: String,
        reason: String,
        expectedUpdatedAtMs: Long,
        clientRequestId: String
    ): BackendWriteResult = try {
        val data = hashMapOf(
            "txId" to txId,
            "reason" to reason.trim(),
            "expectedUpdatedAtMs" to expectedUpdatedAtMs,
            "clientRequestId" to clientRequestId
        )
        val res = functions.getHttpsCallable("reverseTransaction").call(data).await()
        val map = res.data as? Map<*, *>
        BackendWriteResult.Synced(
            txCode = map?.get("txCode")?.toString().orEmpty(),
            txId = txId,
            serverBalancePaise = (map?.get("outstandingBalancePaise") as? Number)?.toLong()
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        mapException(e)
    }

    suspend fun batchTransactions(items: List<Map<String, Any>>): BackendWriteResult = try {
        val res = functions.getHttpsCallable("batchTransactions").call(mapOf("items" to items)).await()
        val map = res.data as? Map<*, *>
        val codes = (map?.get("txCodes") as? List<*>)?.joinToString(", ").orEmpty()
        BackendWriteResult.Synced(txCode = codes)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        mapException(e)
    }

    suspend fun recalculateWorkerBalance(workerId: String): BackendWriteResult = try {
        val res = functions.getHttpsCallable("recalculateWorkerBalance").call(mapOf("workerId" to workerId)).await()
        val map = res.data as? Map<*, *>
        BackendWriteResult.Synced(
            txCode = "",
            serverBalancePaise = (map?.get("outstandingBalancePaise") as? Number)?.toLong()
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        mapException(e)
    }

    suspend fun restoreBackupAtomic(payloadJson: JSONObject): BackendWriteResult = try {
        val workersList = jsonArrayToMaps(payloadJson.optJSONArray("workers"))
        val txsList = jsonArrayToMaps(payloadJson.optJSONArray("transactions"))
        val res = functions.getHttpsCallable("restoreBackupAtomic").call(
            mapOf(
                "schemaVersion" to payloadJson.optInt("schemaVersion", 1),
                "ownerId" to payloadJson.optString("ownerId"),
                "workers" to workersList,
                "transactions" to txsList
            )
        ).await()
        val map = res.data as? Map<*, *>
        BackendWriteResult.Synced(txCode = "Imported ${map?.get("importedWorkers") ?: 0}w/${map?.get("importedTransactions") ?: 0}tx")
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        mapException(e)
    }

    private fun jsonArrayToMaps(arr: JSONArray?): List<Map<String, Any?>> {
        if (arr == null) return emptyList()
        val out = mutableListOf<Map<String, Any?>>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            out.add(jsonObjectToMap(obj))
        }
        return out
    }

    private fun jsonObjectToMap(obj: JSONObject): Map<String, Any?> {
        val map = mutableMapOf<String, Any?>()
        obj.keys().forEach { k ->
            val v = obj.opt(k)
            map[k] = when (v) {
                is JSONObject -> jsonObjectToMap(v)
                is JSONArray -> (0 until v.length()).map { idx ->
                    val el = v.opt(idx)
                    when (el) {
                        is JSONObject -> jsonObjectToMap(el)
                        JSONObject.NULL -> null
                        else -> el
                    }
                }
                JSONObject.NULL -> null
                else -> v
            }
        }
        return map
    }

    // --- APMC Trusted Backend Callables ---

    suspend fun recordApmcSale(payload: JSONObject, idempotencyKey: String): BackendWriteResult = try {
        val data = jsonObjectToMap(payload).toMutableMap().apply { put("idempotencyKey", idempotencyKey) }
        val res = functions.getHttpsCallable("recordApmcSale").call(data).await()
        val map = res.data as? Map<*, *>
        BackendWriteResult.Synced(
            txCode = map?.get("saleCode")?.toString().orEmpty(),
            txId = map?.get("saleId")?.toString().orEmpty()
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        mapException(e)
    }

    suspend fun reverseApmcSale(
        saleId: String,
        reason: String,
        restoreStock: Boolean,
        expectedUpdatedAtMs: Long,
        idempotencyKey: String
    ): BackendWriteResult = try {
        val data = hashMapOf(
            "saleId" to saleId,
            "reason" to reason.trim(),
            "restoreStock" to restoreStock,
            "expectedUpdatedAtMs" to expectedUpdatedAtMs,
            "idempotencyKey" to idempotencyKey
        )
        val res = functions.getHttpsCallable("reverseApmcSale").call(data).await()
        val map = res.data as? Map<*, *>
        BackendWriteResult.Synced(txCode = map?.get("saleCode")?.toString().orEmpty(), txId = saleId)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        mapException(e)
    }

    suspend fun recordApmcFarmerPayment(payload: JSONObject, idempotencyKey: String): BackendWriteResult = try {
        val data = jsonObjectToMap(payload).toMutableMap().apply { put("idempotencyKey", idempotencyKey) }
        val res = functions.getHttpsCallable("recordApmcFarmerPayment").call(data).await()
        val map = res.data as? Map<*, *>
        BackendWriteResult.Synced(
            txCode = map?.get("paymentCode")?.toString().orEmpty(),
            txId = map?.get("paymentId")?.toString().orEmpty()
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        mapException(e)
    }

    suspend fun recordApmcBuyerPayment(payload: JSONObject, idempotencyKey: String): BackendWriteResult = try {
        val data = jsonObjectToMap(payload).toMutableMap().apply { put("idempotencyKey", idempotencyKey) }
        val res = functions.getHttpsCallable("recordApmcBuyerPayment").call(data).await()
        val map = res.data as? Map<*, *>
        BackendWriteResult.Synced(
            txCode = map?.get("paymentCode")?.toString().orEmpty(),
            txId = map?.get("paymentId")?.toString().orEmpty()
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        mapException(e)
    }

    suspend fun recordApmcExpense(payload: JSONObject, idempotencyKey: String): BackendWriteResult = try {
        val data = jsonObjectToMap(payload).toMutableMap().apply { put("idempotencyKey", idempotencyKey) }
        val res = functions.getHttpsCallable("recordApmcExpense").call(data).await()
        val map = res.data as? Map<*, *>
        BackendWriteResult.Synced(
            txCode = map?.get("expenseCode")?.toString().orEmpty(),
            txId = map?.get("expenseId")?.toString().orEmpty()
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        mapException(e)
    }

    suspend fun upsertApmcMaster(collection: String, payload: JSONObject): BackendWriteResult = try {
        val data = hashMapOf(
            "collection" to collection,
            "record" to jsonObjectToMap(payload)
        )
        val res = functions.getHttpsCallable("upsertApmcMaster").call(data).await()
        val map = res.data as? Map<*, *>
        BackendWriteResult.Synced(
            txCode = map?.get("code")?.toString().orEmpty(),
            txId = map?.get("id")?.toString().orEmpty()
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        mapException(e)
    }

    suspend fun restoreFullBackupAtomic(payloadJson: JSONObject): BackendWriteResult = try {
        val res = functions.getHttpsCallable("restoreFullBackupAtomic").call(jsonObjectToMap(payloadJson)).await()
        val map = res.data as? Map<*, *>
        BackendWriteResult.Synced(
            txCode = "Imported ${map?.get("importedWorkers") ?: 0}w/${map?.get("importedTransactions") ?: 0}tx/${map?.get("importedApmc") ?: 0} apmc"
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        mapException(e)
    }
}
