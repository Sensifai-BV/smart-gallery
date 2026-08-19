package com.smartgallery.app.core.ai

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import org.json.JSONObject
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject
import javax.inject.Singleton

@kotlinx.serialization.Serializable
private data class TokenizerConfig(
    val vocab: Map<String, Long> = emptyMap(),
    val merges: List<String> = emptyList()
)

@Singleton
class ClipTokenizer @Inject constructor(
    @ApplicationContext private val context: Context?
) {
    private val vocab = HashMap<String, Long>(50000)
    private val bpeRanks = HashMap<Pair<String, String>, Int>(50000)
    private val byteEncoder = HashMap<Int, Char>(256)
    private val cache = ConcurrentHashMap<String, String>()
    private var isLoaded = false
    private val json = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }

    init {
        initByteEncoder()
        loadTokenizerJson()
    }

    constructor() : this(null)

    private fun initByteEncoder() {
        val bs = ArrayList<Int>()
        for (b in '!'.code..'~'.code) bs.add(b)
        for (b in '¡'.code..'¬'.code) bs.add(b)
        for (b in '®'.code..'ÿ'.code) bs.add(b)
        val cs = ArrayList(bs)
        var n = 0
        for (b in 0..255) {
            if (!bs.contains(b)) {
                bs.add(b)
                cs.add(256 + n)
                n++
            }
        }
        for (i in bs.indices) {
            byteEncoder[bs[i]] = cs[i].toChar()
        }
    }

    @Synchronized
    fun loadJson(jsonStr: String) {
        if (isLoaded) return
        try {
            val config = json.decodeFromString<TokenizerConfig>(jsonStr)
            vocab.putAll(config.vocab)
            for (i in config.merges.indices) {
                val parts = config.merges[i].split(" ")
                if (parts.size == 2) {
                    bpeRanks[Pair(parts[0], parts[1])] = i
                }
            }
            isLoaded = true
        } catch (_: Exception) {
            // Fallback gracefully
        }
    }

    @Synchronized
    private fun loadTokenizerJson() {
        if (isLoaded) return
        val ctx = context ?: return
        try {
            val jsonStr = ctx.assets.open("models/tokenizer.json").bufferedReader().use { it.readText() }
            loadJson(jsonStr)
        } catch (_: Exception) {
            // Fallback gracefully
        }
    }

    fun encode(text: String): LongArray {
        loadTokenizerJson()
        val tokens = LongArray(CONTEXT_LENGTH)
        tokens[0] = BOS
        if (!isLoaded || text.isBlank()) {
            tokens[1] = EOS
            return tokens
        }

        val cleaned = text.trim().lowercase(Locale.US)
        val words = cleaned.split(Regex("\\s+")).filter { it.isNotBlank() }
        var cursor = 1

        for (word in words) {
            if (cursor >= CONTEXT_LENGTH - 1) break
            val utf8Bytes = word.toByteArray(Charsets.UTF_8)
            val sb = StringBuilder()
            for (b in utf8Bytes) {
                val ub = b.toInt() and 0xFF
                sb.append(byteEncoder[ub] ?: '?')
            }
            val tokenStr = sb.toString()
            val bpeResult = bpe(tokenStr)
            val subwords = bpeResult.split(" ")
            for (sub in subwords) {
                if (cursor >= CONTEXT_LENGTH - 1) break
                val id = vocab[sub] ?: vocab["<|endoftext|>"] ?: EOS
                tokens[cursor++] = id
            }
        }
        tokens[minOf(cursor, CONTEXT_LENGTH - 1)] = EOS
        return tokens
    }

    private fun bpe(token: String): String {
        cache[token]?.let { return it }
        if (token.isEmpty()) return ""
        val word = ArrayList<String>()
        for (i in 0 until token.length - 1) {
            word.add(token[i].toString())
        }
        word.add(token.last().toString() + "</w>")

        var pairs = getPairs(word)
        if (pairs.isEmpty()) {
            return token + "</w>"
        }

        while (true) {
            var minRank = Int.MAX_VALUE
            var bigram: Pair<String, String>? = null
            for (pair in pairs) {
                val rank = bpeRanks[pair] ?: Int.MAX_VALUE
                if (rank < minRank) {
                    minRank = rank
                    bigram = pair
                }
            }
            if (bigram == null || minRank == Int.MAX_VALUE) {
                break
            }
            val first = bigram.first
            val second = bigram.second
            val newWord = ArrayList<String>()
            var i = 0
            while (i < word.size) {
                var j = -1
                for (k in i until word.size) {
                    if (word[k] == first) {
                        j = k
                        break
                    }
                }
                if (j == -1) {
                    newWord.addAll(word.subList(i, word.size))
                    break
                }
                newWord.addAll(word.subList(i, j))
                i = j
                if (word[i] == first && i < word.size - 1 && word[i + 1] == second) {
                    newWord.add(first + second)
                    i += 2
                } else {
                    newWord.add(word[i])
                    i += 1
                }
            }
            word.clear()
            word.addAll(newWord)
            if (word.size == 1) break
            pairs = getPairs(word)
        }

        val result = word.joinToString(" ")
        cache[token] = result
        return result
    }

    private fun getPairs(word: List<String>): Set<Pair<String, String>> {
        val pairs = HashSet<Pair<String, String>>()
        var prev = word[0]
        for (i in 1 until word.size) {
            pairs.add(Pair(prev, word[i]))
            prev = word[i]
        }
        return pairs
    }

    companion object {
        const val CONTEXT_LENGTH = 77
        const val VOCAB_SIZE = 49408L
        const val BOS = 49406L
        const val EOS = 49407L
    }
}
