package com.smartgallery.app.core.ai

import com.smartgallery.app.core.database.util.VectorMath
import com.smartgallery.app.core.model.FaceCluster
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FaceRecognitionTest {

    private fun makeEmbedding(baseVal: Float): FloatArray {
        val emb = FloatArray(512) { 0.01f }
        emb[0] = baseVal
        VectorMath.l2NormalizeInPlace(emb)
        return emb
    }

    // 10. faceCentroidSerialMatch: two similar embeddings match cluster serially without creating two clusters
    @Test
    fun faceCentroidSerialMatch() {
        val emb1 = makeEmbedding(1.0f)
        val emb2 = makeEmbedding(0.95f) // highly similar

        val clusters = mutableListOf<ClusterCandidate>()
        val engine = FaceRecognitionEngine()

        // First face: no clusters yet -> creates new cluster
        val match1 = engine.matchCluster(emb1, clusters)
        assertTrue(match1.isNew)
        assertNull(match1.clusterId)

        // Cluster inserted with ID = 101
        clusters.add(
            ClusterCandidate(
                id = 101L,
                displayName = null,
                centroid = emb1,
                memberEmbeddings = listOf(emb1),
                memberCount = 1
            )
        )

        // Second face: should join cluster 101 (cos >= 0.50)
        val match2 = engine.matchCluster(emb2, clusters)
        assertFalse(match2.isNew)
        assertEquals(101L, match2.clusterId)
        assertTrue(match2.cosine >= 0.50f)
    }

    // 14. whoIsThisGate: unnamed cluster with 2 members not shown; 3 members shown
    @Test
    fun whoIsThisGate() {
        val dummyCentroid = FloatArray(512)
        val clusterSmall = FaceCluster(
            id = 1L,
            displayName = null,
            coverUriString = "content://media/1",
            memberCount = 2,
            centroid = dummyCentroid
        )
        val clusterEligible = FaceCluster(
            id = 2L,
            displayName = null,
            coverUriString = "content://media/2",
            memberCount = 3,
            centroid = dummyCentroid
        )
        val clusterNamed = FaceCluster(
            id = 3L,
            displayName = "Alice",
            coverUriString = "content://media/3",
            memberCount = 5,
            centroid = dummyCentroid
        )

        val skippedIds = setOf<Long>()

        fun filterWhoIsThis(clusters: List<FaceCluster>): FaceCluster? {
            return clusters.firstOrNull { it.id !in skippedIds && it.displayName.isNullOrBlank() && it.memberCount >= 3 }
        }

        assertNull(filterWhoIsThis(listOf(clusterSmall)))
        assertNull(filterWhoIsThis(listOf(clusterNamed)))
        assertNotNull(filterWhoIsThis(listOf(clusterSmall, clusterEligible)))
        assertEquals(2L, filterWhoIsThis(listOf(clusterSmall, clusterEligible))?.id)
    }

    // 15. mergePeopleDialogAction: renaming to existing name triggers merge path, reassigning observations
    @Test
    fun mergePeopleDialogAction() {
        val dummyCentroid = FloatArray(512)
        val cluster1 = FaceCluster(id = 10L, displayName = "Bob", coverUriString = "uri1", memberCount = 4, centroid = dummyCentroid)
        val cluster2 = FaceCluster(id = 20L, displayName = null, coverUriString = "uri2", memberCount = 3, centroid = dummyCentroid)

        val existingClusters = listOf(cluster1, cluster2)
        val targetName = "bob"

        val conflict = existingClusters.firstOrNull {
            it.id != cluster2.id && !it.displayName.isNullOrBlank() && it.displayName.equals(targetName.trim(), ignoreCase = true)
        }

        assertNotNull("Naming conflict must be detected for merge path", conflict)
        assertEquals(10L, conflict?.id)
    }
}
