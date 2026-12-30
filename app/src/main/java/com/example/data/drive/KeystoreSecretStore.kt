package com.example.data.drive

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Hardware/OS Keystore-backed AES-256-GCM store for keeping the user's optional
 * Mode B automatic Drive backup passphrase encrypted at rest (never stored in plaintext),
 * plus cached single-file Drive metadata and auto-update-on-change preference.
 */
object KeystoreSecretStore {
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "bharat_hisab_drive_passphrase_key"
    private const val PREFS = "bharat_hisab_secure_backup"
    private const val KEY_CIPHER = "enc_passphrase"
    private const val KEY_IV = "enc_passphrase_iv"
    private const val KEY_DRIVE_ENABLED = "auto_drive_enabled"
    private const val KEY_DRIVE_FREQ = "auto_drive_frequency"
    private const val KEY_DRIVE_AUTO_ON_CHANGE = "auto_drive_on_change"
    private const val KEY_DRIVE_FILE_ID = "drive_single_file_id"
    private const val KEY_DRIVE_FOLDER_ID = "drive_folder_id"

    private fun getOrCreateKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        (ks.getKey(KEY_ALIAS, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        gen.init(spec)
        return gen.generateKey()
    }

    fun saveBackupPassphrase(context: Context, passphrase: String) {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        if (passphrase.isBlank()) {
            prefs.edit().remove(KEY_CIPHER).remove(KEY_IV).apply()
            return
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val ct = cipher.doFinal(passphrase.toByteArray(Charsets.UTF_8))
        prefs.edit()
            .putString(KEY_CIPHER, Base64.encodeToString(ct, Base64.NO_WRAP))
            .putString(KEY_IV, Base64.encodeToString(cipher.iv, Base64.NO_WRAP))
            .apply()
    }

    fun loadBackupPassphrase(context: Context): String? {
        val prefs = context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val ctB64 = prefs.getString(KEY_CIPHER, null) ?: return null
        val ivB64 = prefs.getString(KEY_IV, null) ?: return null
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                getOrCreateKey(),
                GCMParameterSpec(128, Base64.decode(ivB64, Base64.NO_WRAP))
            )
            String(cipher.doFinal(Base64.decode(ctB64, Base64.NO_WRAP)), Charsets.UTF_8)
        } catch (_: Exception) {
            null
        }
    }

    fun setAutoDriveConfig(context: Context, enabled: Boolean, frequency: String) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_DRIVE_ENABLED, enabled)
            .putString(KEY_DRIVE_FREQ, frequency)
            .apply()
    }

    fun isAutoDriveEnabled(context: Context): Boolean =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_DRIVE_ENABLED, false)

    fun getAutoDriveFrequency(context: Context): String =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_DRIVE_FREQ, "off") ?: "off"

    fun setAutoBackupOnChange(context: Context, enabled: Boolean) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putBoolean(KEY_DRIVE_AUTO_ON_CHANGE, enabled)
            .apply()
    }

    fun isAutoBackupOnChangeEnabled(context: Context): Boolean =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getBoolean(KEY_DRIVE_AUTO_ON_CHANGE, true)

    fun saveDriveBackupFileId(context: Context, fileId: String) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_DRIVE_FILE_ID, fileId.trim())
            .apply()
    }

    fun loadDriveBackupFileId(context: Context): String =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_DRIVE_FILE_ID, "") ?: ""

    fun saveDriveFolderId(context: Context, folderId: String) {
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_DRIVE_FOLDER_ID, folderId.trim())
            .apply()
    }

    fun loadDriveFolderId(context: Context): String =
        context.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .getString(KEY_DRIVE_FOLDER_ID, "") ?: ""
}
