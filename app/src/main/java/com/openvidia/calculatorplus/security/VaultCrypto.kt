package com.openvidia.calculatorplus.security

import android.content.Context
import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.io.*
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * File format:
 * 4-byte magic | 1-byte version | 12-byte nonce | ciphertext | 16-byte GCM tag
 *
 * AAD binds the ciphertext to the format/version. Every encryption uses a fresh nonce.
 * The Android Keystore key is non-exportable and requires recent device authentication.
 */
class VaultCrypto(private val context: Context) {
    companion object {
        private const val ALIAS = "calculatorplus_vault_aes256_v1"
        private const val MAGIC = "CPV1"
        private const val VERSION = 1
        private const val NONCE_BYTES = 12
        private const val TAG_BITS = 128
        private const val BUFFER_SIZE = 64 * 1024
        private val AAD = "CalculatorPlus:Vault:v1".toByteArray(Charsets.UTF_8)
    }

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }

        val generator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore"
        )
        val spec = KeyGenParameterSpec.Builder(
            ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setKeySize(256)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .setUserAuthenticationRequired(true)
            .apply {
                if (Build.VERSION.SDK_INT >= 30) {
                    setUserAuthenticationParameters(
                        30,
                        KeyProperties.AUTH_BIOMETRIC_STRONG or
                            KeyProperties.AUTH_DEVICE_CREDENTIAL
                    )
                } else {
                    @Suppress("DEPRECATION")
                    setUserAuthenticationValidityDurationSeconds(30)
                }
            }
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    fun encrypt(input: InputStream, outputFile: File) {
        outputFile.parentFile?.mkdirs()
        val nonce = ByteArray(NONCE_BYTES).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, nonce))
        cipher.updateAAD(AAD)

        val temp = File(outputFile.parentFile, outputFile.name + ".tmp")
        try {
            FileOutputStream(temp).use { raw ->
                raw.write(MAGIC.toByteArray(Charsets.US_ASCII))
                raw.write(VERSION)
                raw.write(nonce)
                CipherOutputStream(raw, cipher).use { encrypted ->
                    input.copyTo(encrypted, BUFFER_SIZE)
                }
            }
            if (!temp.renameTo(outputFile)) throw IOException("Could not commit encrypted file")
        } catch (t: Throwable) {
            temp.delete()
            throw t
        } finally {
            input.close()
        }
    }

    /**
     * Decrypts into a private temporary file. CipherInputStream may not reliably
     * surface GCM tag failures on every Android provider; this implementation
     * uses Cipher.doFinal so authentication failure is explicit before commit.
     */
    fun decryptToFile(encryptedFile: File, destination: File) {
        val temp = File(destination.parentFile, destination.name + ".partial")
        try {
            FileInputStream(encryptedFile).use { raw ->
                val header = ByteArray(4)
                readFully(raw, header)
                if (!header.contentEquals(MAGIC.toByteArray(Charsets.US_ASCII))) {
                    throw IOException("Not a Calculator Plus vault item")
                }
                if (raw.read() != VERSION) throw IOException("Unsupported vault format")
                val nonce = ByteArray(NONCE_BYTES)
                readFully(raw, nonce)

                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(TAG_BITS, nonce))
                cipher.updateAAD(AAD)

                // Android GCM providers buffer plaintext until doFinal validates the tag.
                val encrypted = raw.readBytes()
                val plaintext = cipher.doFinal(encrypted)

                temp.parentFile?.mkdirs()
                FileOutputStream(temp).use { it.write(plaintext) }
                plaintext.fill(0)
            }
            if (!temp.renameTo(destination)) throw IOException("Could not finalize decrypted file")
        } catch (t: Throwable) {
            temp.delete()
            throw IOException("Decryption failed: wrong key, damaged file, or authentication failure", t)
        }
    }

    fun encryptBytes(bytes: ByteArray, destination: File) =
        encrypt(ByteArrayInputStream(bytes), destination)

    fun decryptBytes(file: File): ByteArray {
        val temp = File.createTempFile("cpv_", ".tmp", context.cacheDir)
        return try {
            decryptToFile(file, temp)
            temp.readBytes()
        } finally {
            temp.delete()
        }
    }

    private fun readFully(input: InputStream, bytes: ByteArray) {
        var offset = 0
        while (offset < bytes.size) {
            val count = input.read(bytes, offset, bytes.size - offset)
            if (count < 0) throw EOFException("Truncated vault file")
            offset += count
        }
    }
}
