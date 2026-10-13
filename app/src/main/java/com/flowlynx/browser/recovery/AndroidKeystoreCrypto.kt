package com.flowlynx.browser.recovery

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Platform-Keystore AES-GCM provider (no security-crypto dependency).
 *
 * 256-bit AES key in the Android Keystore, GCM/NoPadding, fresh 12-byte
 * nonce per commit. AAD binds the envelope/policy/engine/tab/workspace/
 * revision tuple supplied by [RecoveryStorage].
 */
class AndroidKeystoreCrypto(
    private val alias: String = DEFAULT_ALIAS,
) : RecoveryStorage.CryptoProvider {

    companion object {
        const val DEFAULT_ALIAS: String = "flowlynx_checkpoint_v1"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val NONCE_BYTES = 12
        private const val TAG_BITS = 128
    }

    private fun ensureKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        keyGenerator.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .setRandomizedEncryptionRequired(true)
                .build(),
        )
        return keyGenerator.generateKey()
    }

    override fun encrypt(plaintext: ByteArray, aad: ByteArray): RecoveryStorage.CryptoProvider.Payload {
        val key = ensureKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        // A randomized Keystore key requires the provider to generate the encryption IV.
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val nonce = cipher.iv
        check(nonce.size == NONCE_BYTES)
        cipher.updateAAD(aad)
        val ciphertext = cipher.doFinal(plaintext)
        return RecoveryStorage.CryptoProvider.Payload(nonce, ciphertext)
    }

    override fun decrypt(nonce: ByteArray, ciphertext: ByteArray, aad: ByteArray): ByteArray? {
        return try {
            val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            val key = (keyStore.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.secretKey
                ?: return null
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, nonce))
            cipher.updateAAD(aad)
            cipher.doFinal(ciphertext)
        } catch (_: Exception) {
            null
        }
    }
}
