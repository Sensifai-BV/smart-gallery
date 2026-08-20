package com.smartgallery.app.domain.duplicates

import android.graphics.Bitmap
import com.smartgallery.app.core.database.util.VectorMath
import com.smartgallery.app.core.model.MediaItem
import kotlin.math.abs

data class DuplicateGroup(
    val primaryId: Long,
    val memberIds: List<Long>,
    val items: List<MediaItem>
)

object DuplicateDetector {

    /**
     * Compute 64-bit difference hash (dHash) from a bitmap:
     * 1. Scale bitmap to 9x8.
     * 2. Compare adjacent horizontal pixel luminances.
     * 3. 8 rows * 8 comparisons = 64 bits.
     */
    fun computeDHash(bitmap: Bitmap): Long {
        val width = 9
        val height = 8
        val scaled = Bitmap.createScaledBitmap(bitmap, width, height, true)
        val pixels = IntArray(width * height)
        scaled.getPixels(pixels, 0, width, 0, 0, width, height)
        if (scaled !== bitmap) {
            scaled.recycle()
        }

        var hash = 0L
        for (y in 0 until height) {
            for (x in 0 until 8) {
                val pLeft = pixels[y * width + x]
                val pRight = pixels[y * width + x + 1]
                val lumLeft = luminance(pLeft)
                val lumRight = luminance(pRight)
                if (lumLeft > lumRight) {
                    val bitIndex = y * 8 + x
                    hash = hash or (1L shl bitIndex)
                }
            }
        }
        return hash
    }

    fun hammingDistance(hash1: Long, hash2: Long): Int {
        return java.lang.Long.bitCount(hash1 xor hash2)
    }

    private fun luminance(pixel: Int): Int {
        val r = (pixel shr 16) and 0xFF
        val g = (pixel shr 8) and 0xFF
        val b = pixel and 0xFF
        return (299 * r + 587 * g + 114 * b) / 1000
    }

    /**
     * Group items into duplicate clusters using Union-Find (Section 8).
     */
    fun findDuplicateGroups(
        items: List<MediaItem>,
        dhashes: Map<Long, Long>,
        embeddings: Map<Long, FloatArray>
    ): List<DuplicateGroup> {
        val n = items.size
        if (n < 2) return emptyList()

        val parent = IntArray(n) { it }
        fun find(i: Int): Int {
            var root = i
            while (root != parent[root]) root = parent[root]
            var curr = i
            while (curr != root) {
                val next = parent[curr]
                parent[curr] = root
                curr = next
            }
            return root
        }

        fun union(i: Int, j: Int) {
            val rootI = find(i)
            val rootJ = find(j)
            if (rootI != rootJ) {
                parent[rootI] = rootJ
            }
        }

        for (i in 0 until n) {
            val itemA = items[i]
            val hashA = dhashes[itemA.id]
            val embA = embeddings[itemA.id]

            for (j in i + 1 until n) {
                val itemB = items[j]
                val hashB = dhashes[itemB.id]
                val embB = embeddings[itemB.id]

                val isExact = itemA.sizeBytes > 0 && itemA.sizeBytes == itemB.sizeBytes &&
                        itemA.width > 0 && itemA.width == itemB.width && itemA.height == itemB.height

                val hamming = if (hashA != null && hashB != null) hammingDistance(hashA, hashB) else Int.MAX_VALUE
                val clipCos = if (embA != null && embB != null && embA.isNotEmpty() && embB.isNotEmpty()) {
                    VectorMath.cosineSimilarity(embA, embB)
                } else 0f

                val timeDiffMs = abs(itemA.dateTakenEpochMs - itemB.dateTakenEpochMs)
                val isBurst = timeDiffMs <= 2000L

                val isDuplicate = isExact ||
                        hamming <= 8 ||
                        clipCos >= 0.92f ||
                        (isBurst && (hamming <= 12 || clipCos >= 0.88f))

                if (isDuplicate) {
                    union(i, j)
                }
            }
        }

        val groupsMap = mutableMapOf<Int, MutableList<MediaItem>>()
        for (i in 0 until n) {
            val root = find(i)
            groupsMap.getOrPut(root) { mutableListOf() }.add(items[i])
        }

        return groupsMap.values.filter { it.size >= 2 }.map { groupMembers ->
            // Sort by file size descending, then resolution descending, then id
            val sorted = groupMembers.sortedWith(
                compareByDescending<MediaItem> { it.sizeBytes }
                    .thenByDescending { it.width * it.height }
                    .thenBy { it.id }
            )
            DuplicateGroup(
                primaryId = sorted.first().id,
                memberIds = sorted.map { it.id },
                items = sorted
            )
        }
    }
}
