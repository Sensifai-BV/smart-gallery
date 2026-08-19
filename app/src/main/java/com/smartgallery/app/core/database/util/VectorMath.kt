package com.smartgallery.app.core.database.util

import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

object VectorMath {
    const val EMBEDDING_DIM = 512

    fun norm(input: FloatArray): Float {
        var sumSquares = 0.0
        for (value in input) {
            sumSquares += value * value
        }
        return sqrt(sumSquares).toFloat()
    }

    fun l2Normalize(input: FloatArray): FloatArray {
        var sumSquares = 0.0
        for (value in input) {
            sumSquares += value * value
        }
        val norm = sqrt(sumSquares)
        if (norm <= 1e-12) {
            return FloatArray(input.size)
        }
        val inverse = (1.0 / norm).toFloat()
        val out = FloatArray(input.size)
        for (i in input.indices) {
            out[i] = input[i] * inverse
        }
        return out
    }

    fun l2NormalizeInPlace(input: FloatArray): FloatArray {
        var sumSquares = 0.0
        for (value in input) {
            sumSquares += value * value
        }
        val norm = sqrt(sumSquares)
        if (norm <= 1e-12) {
            for (i in input.indices) input[i] = 0f
            return input
        }
        val inverse = (1.0 / norm).toFloat()
        for (i in input.indices) {
            input[i] *= inverse
        }
        return input
    }

    fun dot(u: FloatArray, v: FloatArray): Float {
        val n = minOf(u.size, v.size)
        var acc = 0.0
        var i = 0
        while (i + 3 < n) {
            acc += u[i].toDouble() * v[i].toDouble()
            acc += u[i + 1].toDouble() * v[i + 1].toDouble()
            acc += u[i + 2].toDouble() * v[i + 2].toDouble()
            acc += u[i + 3].toDouble() * v[i + 3].toDouble()
            i += 4
        }
        while (i < n) {
            acc += u[i].toDouble() * v[i].toDouble()
            i++
        }
        return acc.toFloat()
    }

    fun cosineSimilarity(u: FloatArray, v: FloatArray): Float {
        val n = minOf(u.size, v.size)
        var dot = 0.0
        var nu = 0.0
        var nv = 0.0
        for (i in 0 until n) {
            val a = u[i].toDouble()
            val b = v[i].toDouble()
            dot += a * b
            nu += a * a
            nv += b * b
        }
        val denom = sqrt(nu) * sqrt(nv)
        if (denom <= 1e-12) return 0f
        return (dot / denom).toFloat().coerceIn(-1f, 1f)
    }

    fun cosineDistance(u: FloatArray, v: FloatArray): Float = 1f - cosineSimilarity(u, v)

    fun floatArrayToBytes(values: FloatArray): ByteArray {
        val buffer = ByteBuffer.allocate(values.size * 4).order(ByteOrder.LITTLE_ENDIAN)
        for (value in values) {
            buffer.putFloat(value)
        }
        return buffer.array()
    }

    fun bytesToFloatArray(bytes: ByteArray?): FloatArray? {
        if (bytes == null || bytes.size < 4 || bytes.size % 4 != 0) return null
        val buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
        val out = FloatArray(bytes.size / 4)
        for (i in out.indices) {
            out[i] = buffer.float
        }
        return out
    }

    fun reciprocalRankFusion(ranks: List<Map<Long, Int>>, k: Int = 60): Map<Long, Double> {
        val scores = LinkedHashMap<Long, Double>()
        for (rankMap in ranks) {
            for ((id, rank) in rankMap) {
                val contribution = 1.0 / (k + rank)
                scores[id] = (scores[id] ?: 0.0) + contribution
            }
        }
        return scores
    }

    fun topKCosine(
        query: FloatArray,
        candidates: List<Pair<Long, FloatArray>>,
        k: Int
    ): List<Pair<Long, Float>> {
        if (candidates.isEmpty() || k <= 0) return emptyList()
        val scored = ArrayList<Pair<Long, Float>>(candidates.size)
        for ((id, vector) in candidates) {
            scored += id to cosineSimilarity(query, vector)
        }
        scored.sortByDescending { it.second }
        return if (scored.size <= k) scored else scored.subList(0, k)
    }
}
