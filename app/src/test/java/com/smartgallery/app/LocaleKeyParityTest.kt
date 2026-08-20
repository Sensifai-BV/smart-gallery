package com.smartgallery.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.util.regex.Pattern

class LocaleKeyParityTest {

    private fun extractStringKeys(file: File): Set<String> {
        if (!file.exists()) return emptySet()
        val text = file.readText()
        val keys = mutableSetOf<String>()
        val matcher = Pattern.compile("""<string\s+name="([^"]+)"""").matcher(text)
        while (matcher.find()) {
            matcher.group(1)?.let { keys.add(it) }
        }

        return keys
    }

    @Test
    fun testAllLocalesHaveIdenticalKeys() {
        val rootDir = File("src/main/res")
        val baseFile = File(rootDir, "values/strings.xml")
        val deFile = File(rootDir, "values-de/strings.xml")
        val frFile = File(rootDir, "values-fr/strings.xml")
        val nlFile = File(rootDir, "values-nl/strings.xml")
        val zhFile = File(rootDir, "values-zh/strings.xml")

        assertTrue("values/strings.xml must exist", baseFile.exists())
        val baseKeys = extractStringKeys(baseFile)
        assertTrue("Base strings must not be empty", baseKeys.isNotEmpty())

        val deKeys = extractStringKeys(deFile)
        val frKeys = extractStringKeys(frFile)
        val nlKeys = extractStringKeys(nlFile)
        val zhKeys = extractStringKeys(zhFile)

        val missingDe = baseKeys - deKeys
        val missingFr = baseKeys - frKeys
        val missingNl = baseKeys - nlKeys
        val missingZh = baseKeys - zhKeys

        assertTrue("Missing in values-de: $missingDe", missingDe.isEmpty())
        assertTrue("Missing in values-fr: $missingFr", missingFr.isEmpty())
        assertTrue("Missing in values-nl: $missingNl", missingNl.isEmpty())
        assertTrue("Missing in values-zh: $missingZh", missingZh.isEmpty())

        assertEquals("values-de key count mismatch", baseKeys.size, deKeys.size)
        assertEquals("values-fr key count mismatch", baseKeys.size, frKeys.size)
        assertEquals("values-nl key count mismatch", baseKeys.size, nlKeys.size)
        assertEquals("values-zh key count mismatch", baseKeys.size, zhKeys.size)
    }
}
