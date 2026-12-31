package com.example.data.firebase

import android.util.Log
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.FirebaseFirestoreException
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject

enum class OperationType(val value: String) {
    CREATE("create"),
    UPDATE("update"),
    DELETE("delete"),
    LIST("list"),
    GET("get"),
    WRITE("write"),
}

fun handleFirestoreError(
    exception: Throwable,
    operationType: OperationType,
    path: String?
): String {
    val causes = generateSequence(exception) { it.cause }
    val rootError = causes.firstOrNull { it is FirebaseFirestoreException }
        ?: causes.firstOrNull { it !is CancellationException }
        ?: exception

    val currentUser = try {
        FirebaseAuth.getInstance().currentUser
    } catch (_: Exception) {
        null
    }

    val providerInfoList = currentUser?.providerData?.map { provider ->
        JSONObject().apply {
            put("providerId", provider.providerId)
            put("email", provider.email)
        }
    } ?: emptyList()

    val authInfoJson = JSONObject().apply {
        put("userId", currentUser?.uid)
        put("email", currentUser?.email)
        put("emailVerified", currentUser?.isEmailVerified)
        put("tenantId", currentUser?.tenantId)
        put("providerInfo", JSONArray(providerInfoList))
    }

    val errorInfoJson = JSONObject().apply {
        put("error", rootError.message ?: rootError.toString())
        put("operationType", operationType.value)
        put("path", path)
        put("authInfo", authInfoJson)
    }

    val jsonString = errorInfoJson.toString()
    Log.e("FirestoreError", "Firestore Error: $jsonString")
    return jsonString
}

fun friendlyFirestoreMessage(
    exception: Throwable,
    fallback: String = "Unable to complete this operation."
): String {
    val causes = generateSequence(exception) { it.cause }
    val fsError = causes.filterIsInstance<FirebaseFirestoreException>().firstOrNull()
    val rootError = fsError ?: causes.firstOrNull { it !is CancellationException } ?: exception
    val hasSignedInUser = try {
        FirebaseAuth.getInstance().currentUser != null
    } catch (_: Exception) {
        true
    }

    if (fsError != null) {
        return when (fsError.code) {
            FirebaseFirestoreException.Code.PERMISSION_DENIED ->
                if (!hasSignedInUser) {
                    "Your Google session expired. Please sign in again and retry."
                } else {
                    "Could not save right now (access check failed). Please sign out and sign in again, or try again shortly."
                }
            FirebaseFirestoreException.Code.UNAUTHENTICATED ->
                "Please sign in with Google to save changes."
            FirebaseFirestoreException.Code.UNAVAILABLE,
            FirebaseFirestoreException.Code.DEADLINE_EXCEEDED ->
                "Unable to reach cloud database. Please check your internet connection and try again."
            FirebaseFirestoreException.Code.ABORTED ->
                "Another update occurred at the same time. Please try again."
            FirebaseFirestoreException.Code.NOT_FOUND ->
                "The selected record could not be found. Please refresh and try again."
            else -> {
                val msg = fsError.message.orEmpty()
                if (msg.contains("PERMISSION_DENIED", ignoreCase = true) ||
                    msg.contains("Missing or insufficient permissions", ignoreCase = true)
                ) {
                    if (!hasSignedInUser) {
                        "Your Google session expired. Please sign in again and retry."
                    } else {
                        "Could not save right now (access check failed). Please sign out and sign in again, or try again shortly."
                    }
                } else {
                    msg.ifBlank { fallback }
                }
            }
        }
    }

    val msg = rootError.message?.trim().orEmpty()
    if (msg.contains("PERMISSION_DENIED", ignoreCase = true) ||
        msg.contains("Missing or insufficient permissions", ignoreCase = true)
    ) {
        return if (!hasSignedInUser) {
            "Your Google session expired. Please sign in again and retry."
        } else {
            "Could not save right now (access check failed). Please sign out and sign in again, or try again shortly."
        }
    }
    return msg.ifBlank { fallback }
}
