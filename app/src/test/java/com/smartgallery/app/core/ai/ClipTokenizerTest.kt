package com.smartgallery.app.core.ai

import org.json.JSONObject
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import java.io.File

class ClipTokenizerTest {

    private lateinit var tokenizer: ClipTokenizer

    @Before
    fun setup() {
        val tokenizerFile = File("src/main/assets/models/tokenizer.json").takeIf { it.exists() }
            ?: File("app/src/main/assets/models/tokenizer.json")
        val jsonStr = tokenizerFile.readText()
        tokenizer = ClipTokenizer(null)
        tokenizer.loadJson(jsonStr)
    }

    @Test
    fun testCanonicalDogEncoding() {
        val encoded = tokenizer.encode("a photo of a dog")
        println("Encoded dog: " + encoded.take(10).joinToString())
        val expectedPrefix = longArrayOf(49406L, 320L, 1125L, 539L, 320L, 1929L, 49407L)
        val actualPrefix = encoded.copyOfRange(0, expectedPrefix.size)
        assertArrayEquals(expectedPrefix, actualPrefix)
    }

    @Test
    fun testCanonicalBeachEncoding() {
        val encoded = tokenizer.encode("a photo of a beach")
        val expectedPrefix = longArrayOf(49406L, 320L, 1125L, 539L, 320L, 2117L, 49407L)
        val actualPrefix = encoded.copyOfRange(0, expectedPrefix.size)
        assertArrayEquals(expectedPrefix, actualPrefix)
    }
}
