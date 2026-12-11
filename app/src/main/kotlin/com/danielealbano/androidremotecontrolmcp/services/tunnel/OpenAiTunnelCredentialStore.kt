package com.danielealbano.androidremotecontrolmcp.services.tunnel

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import dagger.hilt.android.qualifiers.ApplicationContext
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import javax.inject.Inject
import javax.inject.Singleton

class OpenAiTunnelCredentialException(
    message: String,
    cause: Throwable? = null,
) : Exception(message, cause)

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

        @Suppress("ThrowsCount")
        @Synchronized
        fun saveRuntimeApiKey(apiKey: String) {
            if (apiKey.isBlank()) {
                throw OpenAiTunnelCredentialException("OpenAI Tunnel runtime API key cannot be blank")
            }

            try {
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
                val ciphertext = cipher.doFinal(apiKey.toByteArray(Charsets.UTF_8))
                val encoded = Base64.encodeToString(cipher.iv + ciphertext, Base64.NO_WRAP)
                if (!preferences.edit().putString(KEY_CIPHERTEXT, encoded).commit()) {
                    throw OpenAiTunnelCredentialException("Could not persist the encrypted OpenAI Tunnel credential")
                }
            } catch (e: GeneralSecurityException) {
                throw OpenAiTunnelCredentialException("Could not encrypt the OpenAI Tunnel runtime key", e)
            } catch (e: SecurityException) {
                throw OpenAiTunnelCredentialException("Could not access secure storage for the OpenAI Tunnel key", e)
            }
        }

        @Synchronized
        fun readRuntimeApiKey(): String? = preferences.getString(KEY_CIPHERTEXT, null)?.let(::decryptEncodedCredential)

        // Invalid Base64, lost Keystore keys, and authentication-tag failures intentionally clear the
        // unusable ciphertext and return null; the UI then asks the user to save the key again.
        @Suppress("SwallowedException")
        private fun decryptEncodedCredential(encoded: String): String? =
            try {
                val combined = Base64.decode(encoded, Base64.NO_WRAP)
                if (combined.size <= GCM_IV_LENGTH_BYTES) {
                    clear()
                    null
                } else {
                    decryptCombinedCredential(combined)
                }
            } catch (e: IllegalArgumentException) {
                clear()
                null
            } catch (e: GeneralSecurityException) {
                clear()
                null
            } catch (e: SecurityException) {
                clear()
                null
            }

        private fun decryptCombinedCredential(combined: ByteArray): String? {
            val iv = combined.copyOfRange(0, GCM_IV_LENGTH_BYTES)
            val ciphertext = combined.copyOfRange(GCM_IV_LENGTH_BYTES, combined.size)
            val plain =
                Cipher.getInstance(TRANSFORMATION).run {
                    init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
                    doFinal(ciphertext)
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
