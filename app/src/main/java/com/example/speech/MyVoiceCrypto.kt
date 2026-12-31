package com.example.speech

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import java.util.Arrays
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypts and decrypts "My Voice" reference WAV recordings on-device using an
 * Android Keystore AES-256-GCM key. Binary wire format:
 * `[version: 1 byte][ivLength: 1 byte][iv][ciphertext + 16-byte GCM tag]`.
 */
object MyVoiceCrypto {

    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "stardive_my_voice_key_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val FORMAT_VERSION: Byte = 1
    private const val GCM_TAG_BITS = 128

    fun encrypt(plaintext: ByteArray, keyProvider: () -> SecretKey = ::getOrCreateKeystoreKey): ByteArray {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, keyProvider())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext)
        val out = ByteArray(2 + iv.size + ciphertext.size)
        out[0] = FORMAT_VERSION
        out[1] = iv.size.toByte()
        System.arraycopy(iv, 0, out, 2, iv.size)
        System.arraycopy(ciphertext, 0, out, 2 + iv.size, ciphertext.size)
        return out
    }

    fun decrypt(payload: ByteArray, keyProvider: () -> SecretKey = ::getOrCreateKeystoreKey): ByteArray {
        require(payload.size > 18) { "Encrypted voice payload is truncated." }
        require(payload[0] == FORMAT_VERSION) { "Unsupported encrypted voice format version." }
        val ivSize = payload[1].toInt() and 0xFF
        require(ivSize in 12..16 && payload.size > 2 + ivSize + 16) {
            "Invalid IV length in encrypted voice payload."
        }
        val iv = payload.copyOfRange(2, 2 + ivSize)
        val ciphertext = payload.copyOfRange(2 + ivSize, payload.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, keyProvider(), GCMParameterSpec(GCM_TAG_BITS, iv))
        return cipher.doFinal(ciphertext)
    }

    private val keyLock = Any()

    fun getOrCreateKeystoreKey(): SecretKey = synchronized(keyLock) {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = runCatching { ks.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry }.getOrNull()
        if (existing != null) return@synchronized existing.secretKey

        return@synchronized generateNewKey()
    }

    /** Replaces a corrupted or permanently invalidated Keystore key so the user can re-record cleanly. */
    fun resetKeystoreKey(): Unit = synchronized(keyLock) {
        runCatching {
            val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
            if (ks.containsAlias(KEY_ALIAS)) {
                ks.deleteEntry(KEY_ALIAS)
            }
        }
    }

    private fun generateNewKey(): SecretKey {
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    fun zeroOut(bytes: ByteArray?) {
        if (bytes != null) {
            Arrays.fill(bytes, 0.toByte())
        }
    }

    fun zeroOut(floats: FloatArray?) {
        if (floats != null) {
            Arrays.fill(floats, 0f)
        }
    }
}
