package com.smartgallery.app.core.crypto

import java.io.InputStream
import java.io.OutputStream
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class VaultCryptoEngine @Inject constructor() {

    companion object {
        private const val ALGORITHM = "AES"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val KEY_DERIVATION_ALGORITHM = "PBKDF2WithHmacSHA256"
        private const val ITERATION_COUNT = 65536
        private const val KEY_LENGTH = 256
        private const val SALT_LENGTH = 16
        private const val IV_LENGTH = 12
        private const val TAG_LENGTH_BITS = 128
        private const val BUFFER_SIZE = 64 * 1024
    }

    private val secureRandom = SecureRandom()

    private fun deriveKey(password: CharArray, salt: ByteArray): SecretKey {
        val spec = PBEKeySpec(password, salt, ITERATION_COUNT, KEY_LENGTH)
        val factory = SecretKeyFactory.getInstance(KEY_DERIVATION_ALGORITHM)
        val keyBytes = factory.generateSecret(spec).encoded
        return SecretKeySpec(keyBytes, ALGORITHM)
    }

    fun encryptStream(
        input: InputStream,
        output: OutputStream,
        password: String
    ) {
        val salt = ByteArray(SALT_LENGTH).also { secureRandom.nextBytes(it) }
        val iv = ByteArray(IV_LENGTH).also { secureRandom.nextBytes(it) }

        // Write header: Salt (16 bytes) + IV (12 bytes)
        output.write(salt)
        output.write(iv)

        val key = deriveKey(password.toCharArray(), salt)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        val gcmSpec = GCMParameterSpec(TAG_LENGTH_BITS, iv)
        cipher.init(Cipher.ENCRYPT_MODE, key, gcmSpec)

        val cipherOut = CipherOutputStream(output, cipher)
        val buffer = ByteArray(BUFFER_SIZE)
        var bytesRead: Int
        while (input.read(buffer).also { bytesRead = it } != -1) {
            cipherOut.write(buffer, 0, bytesRead)
        }
        cipherOut.flush()
        cipherOut.close()
    }

    fun decryptStream(
        input: InputStream,
        output: OutputStream,
        password: String
    ) {
        val salt = ByteArray(SALT_LENGTH)
        val bytesSalt = input.read(salt)
        if (bytesSalt != SALT_LENGTH) throw IllegalArgumentException("Malformed vault stream: invalid salt")

        val iv = ByteArray(IV_LENGTH)
        val bytesIv = input.read(iv)
        if (bytesIv != IV_LENGTH) throw IllegalArgumentException("Malformed vault stream: invalid IV")

        val key = deriveKey(password.toCharArray(), salt)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        val gcmSpec = GCMParameterSpec(TAG_LENGTH_BITS, iv)
        cipher.init(Cipher.DECRYPT_MODE, key, gcmSpec)

        val cipherIn = CipherInputStream(input, cipher)
        val buffer = ByteArray(BUFFER_SIZE)
        var bytesRead: Int
        while (cipherIn.read(buffer).also { bytesRead = it } != -1) {
            output.write(buffer, 0, bytesRead)
        }
        output.flush()
    }

    fun encryptBytes(data: ByteArray, password: String): ByteArray {
        val salt = ByteArray(SALT_LENGTH).also { secureRandom.nextBytes(it) }
        val iv = ByteArray(IV_LENGTH).also { secureRandom.nextBytes(it) }

        val key = deriveKey(password.toCharArray(), salt)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        val gcmSpec = GCMParameterSpec(TAG_LENGTH_BITS, iv)
        cipher.init(Cipher.ENCRYPT_MODE, key, gcmSpec)

        val ciphertext = cipher.doFinal(data)
        val result = ByteArray(SALT_LENGTH + IV_LENGTH + ciphertext.size)
        System.arraycopy(salt, 0, result, 0, SALT_LENGTH)
        System.arraycopy(iv, 0, result, SALT_LENGTH, IV_LENGTH)
        System.arraycopy(ciphertext, 0, result, SALT_LENGTH + IV_LENGTH, ciphertext.size)
        return result
    }

    fun decryptBytes(encryptedData: ByteArray, password: String): ByteArray {
        if (encryptedData.size < SALT_LENGTH + IV_LENGTH + 16) {
            throw IllegalArgumentException("Data too short to be a valid encrypted payload")
        }

        val salt = ByteArray(SALT_LENGTH)
        val iv = ByteArray(IV_LENGTH)
        System.arraycopy(encryptedData, 0, salt, 0, SALT_LENGTH)
        System.arraycopy(encryptedData, SALT_LENGTH, iv, 0, IV_LENGTH)

        val ciphertextOffset = SALT_LENGTH + IV_LENGTH
        val ciphertextLength = encryptedData.size - ciphertextOffset

        val key = deriveKey(password.toCharArray(), salt)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        val gcmSpec = GCMParameterSpec(TAG_LENGTH_BITS, iv)
        cipher.init(Cipher.DECRYPT_MODE, key, gcmSpec)

        return cipher.doFinal(encryptedData, ciphertextOffset, ciphertextLength)
    }
}
