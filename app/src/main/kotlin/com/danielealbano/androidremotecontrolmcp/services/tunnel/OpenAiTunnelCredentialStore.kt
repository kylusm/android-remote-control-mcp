package com.danielealbano.androidremotecontrolmcp.services.tunnel

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.annotation.VisibleForTesting
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Stores the OpenAI Tunnel runtime key as AES-GCM ciphertext protected by an Android Keystore key.
 *
 * The plaintext is returned only to the tunnel process launcher and is never persisted in DataStore,
 * YAML, command-line arguments, or logs.
 */
@Singleton
class OpenAiTunnelCredentialStore
    @Inject
    constructor(
        @ApplicationContext context: Context,
    ) {
        private val preferences =
            context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)

        @Synchronized
        fun saveRuntimeApiKey(apiKey: String) {
            require(apiKey.isNotBlank()) { "OpenAI Tunnel runtime API key cannot be blank" }
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            val ciphertext = cipher.doFinal(apiKey.toByteArray(Charsets.UTF_8))
            val combined = cipher.iv + ciphertext
            val encoded = Base64.encodeToString(combined, Base64.NO_WRAP)
            check(preferences.edit().putString(KEY_CIPHERTEXT, encoded).commit()) {
                "Could not persist the encrypted OpenAI Tunnel credential"
            }
        }

        @Synchronized
        fun readRuntimeApiKey(): String? {
            val encoded = preferences.getString(KEY_CIPHERTEXT, null) ?: return null
            val combined =
                try {
                    Base64.decode(encoded, Base64.NO_WRAP)
                } catch (_: IllegalArgumentException) {
                    clear()
                    return null
                }
            if (combined.size <= GCM_IV_LENGTH_BYTES) {
                clear()
                return null
            }

            val iv = combined.copyOfRange(0, GCM_IV_LENGTH_BYTES)
            val ciphertext = combined.copyOfRange(GCM_IV_LENGTH_BYTES, combined.size)
            val plain =
                try {
                    Cipher.getInstance(TRANSFORMATION).run {
                        init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
                        doFinal(ciphertext)
                    }
                } catch (_: Exception) {
                    clear()
                    return null
                }
            return try {
                String(plain, Charsets.UTF_8)
            } finally {
                plain.fill(0)
            }
        }

        @Synchronized
        fun hasRuntimeApiKey(): Boolean = preferences.contains(KEY_CIPHERTEXT)

        @Synchronized
        fun clear() {
            preferences.edit().remove(KEY_CIPHERTEXT).commit()
        }

        private fun getOrCreateKey(): SecretKey {
            val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
            val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
            if (existing != null) return existing

            return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER).run {
                init(
                    KeyGenParameterSpec
                        .Builder(
                            KEY_ALIAS,
                            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                        ).setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setRandomizedEncryptionRequired(true)
                        .build(),
                )
                generateKey()
            }
        }

        private companion object {
            const val PREFERENCES_NAME = "openai_secure_tunnel_credentials"
            const val KEY_CIPHERTEXT = "runtime_api_key_ciphertext"
            const val KEY_ALIAS = "arc_mcp_openai_tunnel_runtime_key"
            const val KEYSTORE_PROVIDER = "AndroidKeyStore"
            const val TRANSFORMATION = "AES/GCM/NoPadding"
            const val GCM_IV_LENGTH_BYTES = 12
            const val GCM_TAG_LENGTH_BITS = 128
        }
    }
