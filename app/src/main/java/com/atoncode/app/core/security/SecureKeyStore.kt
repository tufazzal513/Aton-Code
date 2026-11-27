package com.atoncode.app.core.security

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Hardware-backed Android Keystore AES-256-GCM encryption for API keys and credentials.
 * Stores encrypted secrets exclusively in private SharedPreferences outside Room and DataStore.
 * Never logs raw key values.
 */
class SecureKeyStore(context: Context? = null) {

    private val appContext = context?.applicationContext

    private val vaultPrefs: SharedPreferences? by lazy {
        appContext?.getSharedPreferences(VAULT_PREFS_NAME, Context.MODE_PRIVATE)
    }

    companion object {
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        private const val KEY_ALIAS = "aton_code_api_key_master"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_LENGTH_BITS = 128
        private const val VAULT_PREFS_NAME = "aton_secure_key_vault"
        private const val KEY_PREFIX = "secret_"
    }

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existingKey = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existingKey != null) return existingKey

        val keyGenerator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            KEYSTORE_PROVIDER
        )
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()

        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    fun encrypt(plaintext: String): String {
        if (plaintext.isEmpty()) return ""
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
        val iv = Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
        val encryptedBytes = cipher.doFinal(plaintext.toByteArray(StandardCharsets.UTF_8))
        val payload = Base64.encodeToString(encryptedBytes, Base64.NO_WRAP)
        return "$iv:$payload"
    }

    fun decrypt(encryptedPayload: String): String {
        if (encryptedPayload.isEmpty()) return ""
        val parts = encryptedPayload.split(":")
        if (parts.size != 2) return ""
        return try {
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val cipherBytes = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance(TRANSFORMATION)
            val spec = GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv)
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), spec)
            String(cipher.doFinal(cipherBytes), StandardCharsets.UTF_8)
        } catch (_: Exception) {
            ""
        }
    }

    fun storeSecret(keyId: String, rawSecret: String): Boolean {
        val prefs = vaultPrefs ?: return false
        val trimmed = rawSecret.trim()
        if (trimmed.isEmpty()) return false
        val encrypted = encrypt(trimmed)
        return prefs.edit().putString("$KEY_PREFIX$keyId", encrypted).commit()
    }

    fun retrieveSecret(keyId: String): String {
        val prefs = vaultPrefs ?: return ""
        val encrypted = prefs.getString("$KEY_PREFIX$keyId", null).orEmpty()
        return if (encrypted.isEmpty()) "" else decrypt(encrypted)
    }

    fun deleteSecret(keyId: String) {
        vaultPrefs?.edit()?.remove("$KEY_PREFIX$keyId")?.apply()
    }

    fun maskKey(rawKey: String): String {
        val trimmed = rawKey.trim()
        if (trimmed.length <= 8) return "••••••••"
        val prefix = trimmed.take(4)
        val suffix = trimmed.takeLast(4)
        return "$prefix••••$suffix"
    }
}
