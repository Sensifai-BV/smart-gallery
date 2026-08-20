package com.smartgallery.app.core.crypto

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream

class VaultCryptoEngineTest {

    private val engine = VaultCryptoEngine()

    @Test
    fun testBytesEncryptionAndDecryption() {
        val originalText = "SensifAI SmartGallery Top Secret Media & Tags 12345"
        val password = "SuperSecretPassword123!"

        val encrypted = engine.encryptBytes(originalText.toByteArray(Charsets.UTF_8), password)
        assertTrue(encrypted.size > originalText.length)

        val decryptedBytes = engine.decryptBytes(encrypted, password)
        val decryptedText = String(decryptedBytes, Charsets.UTF_8)

        assertEquals(originalText, decryptedText)
    }

    @Test
    fun testWrongPasswordFails() {
        val originalText = "Confidential OCR Text: IBAN CH93 0000 0000 0000"
        val correctPassword = "CorrectPassword123"
        val wrongPassword = "WrongPassword999"

        val encrypted = engine.encryptBytes(originalText.toByteArray(Charsets.UTF_8), correctPassword)

        assertThrows(Exception::class.java) {
            engine.decryptBytes(encrypted, wrongPassword)
        }
    }

    @Test
    fun testStreamEncryptionAndDecryption() {
        val originalData = ByteArray(1024 * 128) { (it % 256).toByte() }
        val password = "StreamPassword2026!"

        val input = ByteArrayInputStream(originalData)
        val cipherOut = ByteArrayOutputStream()

        engine.encryptStream(input, cipherOut, password)
        val ciphertext = cipherOut.toByteArray()
        assertTrue(ciphertext.size > originalData.size)

        val cipherIn = ByteArrayInputStream(ciphertext)
        val plainOut = ByteArrayOutputStream()

        engine.decryptStream(cipherIn, plainOut, password)
        val decryptedData = plainOut.toByteArray()

        assertArrayEquals(originalData, decryptedData)
    }

    @Test
    fun testTamperedCiphertextFailsAuthentication() {
        val originalText = "Original Content"
        val password = "Password"

        val encrypted = engine.encryptBytes(originalText.toByteArray(Charsets.UTF_8), password)

        // Tamper with the ciphertext byte
        encrypted[encrypted.size - 1] = (encrypted[encrypted.size - 1].toInt() xor 0xFF).toByte()

        assertThrows(Exception::class.java) {
            engine.decryptBytes(encrypted, password)
        }
    }
}
