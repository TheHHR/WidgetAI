package com.widgetai.app.data

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

internal class SecretStorageException(message: String) : IllegalStateException(message)

internal object ProviderSecretCipher {
    private const val KEYSTORE = "AndroidKeyStore"
    private const val ALIAS = "com.widgetai.app.provider_credentials.v1"
    private const val NONCE_BYTES = 12
    private const val TAG_BITS = 128
    private const val VERSION: Byte = 1

    fun encrypt(endpoint: String, field: String, value: String): String = try {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(create = true))
        check(cipher.iv.size == NONCE_BYTES)
        cipher.updateAAD(aad(endpoint, field))
        Base64.encodeToString(byteArrayOf(VERSION) + cipher.iv + cipher.doFinal(value.toByteArray()), Base64.NO_WRAP)
    } catch (_: Exception) {
        throw SecretStorageException("Could not encrypt provider credentials on this device.")
    }

    fun decrypt(endpoint: String, field: String, value: String): String = try {
        val payload = Base64.decode(value, Base64.NO_WRAP)
        check(payload.size >= 1 + NONCE_BYTES + TAG_BITS / 8 && payload[0] == VERSION)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(create = false), GCMParameterSpec(TAG_BITS, payload, 1, NONCE_BYTES))
        cipher.updateAAD(aad(endpoint, field))
        cipher.doFinal(payload, 1 + NONCE_BYTES, payload.size - 1 - NONCE_BYTES).decodeToString()
    } catch (_: Exception) {
        throw SecretStorageException("Saved provider credentials are unavailable. Replace or remove them and try again.")
    }

    private fun aad(endpoint: String, field: String) = "$ALIAS\n$field\n$endpoint".toByteArray()

    @Synchronized
    private fun key(create: Boolean): SecretKey {
        val store = KeyStore.getInstance(KEYSTORE).apply { load(null) }
        (store.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        check(create)
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE).apply {
            init(
                KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .setRandomizedEncryptionRequired(true)
                    .build(),
            )
        }.generateKey()
    }
}
