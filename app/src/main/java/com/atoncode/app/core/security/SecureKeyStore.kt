package com.atoncode.app.core.security

import android.content.Context
import android.content.SharedPreferences
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.charset.StandardCharsets
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec

/**
 * Hardware-backed Android Keystore AES-256-GCM encryption for API keys and credentials.
 * Supports StrongBox with seamless TEE fallback, hardware-backing verification via KeyInfo,
 * and dual-tier authentication policies for interactive vs background service execution.
 */
class SecureKeyStore(context: Context? = null) {

    private val appContext = context?.applicationContext

    private val vaultPrefs: SharedPreferences? by lazy {
        appContext?.getSharedPreferences(VAULT_PREFS_NAME, Context.MODE_PRIVATE)
    }

    enum class KeySecurityLevel(val label: String) {
        STRONGBOX("Hardware-backed (StrongBox Keymaster)"),
        TEE("Hardware-backed (Trusted Execution Environment)"),
        SOFTWARE("Software Emulated"),
        UNKNOWN("Unverified / Simulated")
    }

    enum class AuthenticationTier(val label: String) {
        BACKGROUND_SERVICE("Background-Safe (No interactive biometric required)"),
        INTERACTIVE_BIOMETRIC("Interactive Biometric Protected")
    }

    companion object {
        private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
        const val KEY_ALIAS = "aton_code_api_key_master"
        const val BIOMETRIC_KEY_ALIAS = "aton_code_biometric_vault_key"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val GCM_TAG_LENGTH_BITS = 128
        private const val VAULT_PREFS_NAME = "aton_secure_key_vault"
        private const val KEY_PREFIX = "secret_"
    }

    fun getOrCreateSecretKey(
        alias: String = KEY_ALIAS,
        requireUserAuth: Boolean = false,
        authValiditySeconds: Int = -1
    ): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existingKey = keyStore.getKey(alias, null) as? SecretKey
        if (existingKey != null) return existingKey

        val keyGenerator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            KEYSTORE_PROVIDER
        )

        fun buildSpec(strongBox: Boolean): KeyGenParameterSpec {
            val builder = KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && strongBox) {
                builder.setIsStrongBoxBacked(true)
            }

            if (requireUserAuth) {
                builder.setUserAuthenticationRequired(true)
                if (authValiditySeconds > 0) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                        builder.setUserAuthenticationParameters(
                            authValiditySeconds,
                            KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL
                        )
                    } else {
                        @Suppress("DEPRECATION")
                        builder.setUserAuthenticationValidityDurationSeconds(authValiditySeconds)
                    }
                }
            }
            return builder.build()
        }

        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                keyGenerator.init(buildSpec(strongBox = true))
                keyGenerator.generateKey()
            } else {
                keyGenerator.init(buildSpec(strongBox = false))
                keyGenerator.generateKey()
            }
        } catch (_: Exception) {
            keyGenerator.init(buildSpec(strongBox = false))
            keyGenerator.generateKey()
        }
    }

    fun getKeySecurityLevel(alias: String = KEY_ALIAS): KeySecurityLevel {
        return try {
            val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
            val secretKey = keyStore.getKey(alias, null) as? SecretKey ?: return KeySecurityLevel.UNKNOWN
            val factory = SecretKeyFactory.getInstance(secretKey.algorithm, KEYSTORE_PROVIDER)
            val keyInfo = factory.getKeySpec(secretKey, KeyInfo::class.java) as? KeyInfo ?: return KeySecurityLevel.UNKNOWN

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                when (keyInfo.securityLevel) {
                    KeyProperties.SECURITY_LEVEL_STRONGBOX -> KeySecurityLevel.STRONGBOX
                    KeyProperties.SECURITY_LEVEL_TRUSTED_ENVIRONMENT -> KeySecurityLevel.TEE
                    else -> if (keyInfo.isInsideSecureHardware) KeySecurityLevel.TEE else KeySecurityLevel.SOFTWARE
                }
            } else {
                if (keyInfo.isInsideSecureHardware) KeySecurityLevel.TEE else KeySecurityLevel.SOFTWARE
            }
        } catch (_: Exception) {
            KeySecurityLevel.UNKNOWN
        }
    }

    fun isHardwareBacked(alias: String = KEY_ALIAS): Boolean {
        val level = getKeySecurityLevel(alias)
        return level == KeySecurityLevel.STRONGBOX || level == KeySecurityLevel.TEE
    }

    fun isStrongBoxBacked(alias: String = KEY_ALIAS): Boolean {
        return getKeySecurityLevel(alias) == KeySecurityLevel.STRONGBOX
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
