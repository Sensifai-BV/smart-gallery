package com.smartgallery.app.domain.categories

import com.smartgallery.app.core.database.util.VectorMath
import com.smartgallery.app.core.model.DetectedObject
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class MediaObjectIndexer @Inject constructor(
    private val phraseBank: PhraseBank,
    private val assets: TaxonomyAssets
) {
    data class FusedResult(
        val primaryKey: String,
        val primaryScore: Float,
        val staticAlbums: List<String>,
        val tags: Map<String, Float>,
        val usefulness: Map<String, Float>
    )

    fun index(
        signals: TaxonomySignals,
        objects: List<DetectedObject>
    ): FusedResult {
        val prototypes = phraseBank.getPrototypes()
        val scores = mutableMapOf<String, Float>()
        
        // 1. CLIP Scoring
        prototypes.forEach { (key, phraseEmbeddings) ->
            var maxSim = 0f
            phraseEmbeddings.forEach { phraseEmb ->
                val sim = VectorMath.cosineSimilarity(signals.embedding, phraseEmb)
                if (sim > maxSim) maxSim = sim
            }
            scores[key] = maxSim * 0.55f
        }
        
        // 2. YOLO Boost
        objects.forEach { obj ->
            val key = obj.label.lowercase(Locale.US)
            val areaFraction = (obj.right - obj.left) * (obj.bottom - obj.top)
            val yoloMass = areaFraction * obj.confidence
            scores[key] = (scores[key] ?: 0f) + yoloMass * 0.30f
        }
        
        // 3. OCR Boost
        val ocrLower = signals.ocrText.lowercase(Locale.US)
        assets.aliases.forEach { (key, tokens) ->
            if (tokens.any { ocrLower.contains(it) }) {
                scores[key] = (scores[key] ?: 0f) + 0.15f
            }
        }
        
        // 4. Rule Overrides (Section 7)
        val screenshotPrior = signals.screenshotPrior
        var finalPrimaryKey = scores.maxByOrNull { it.value }?.key ?: "unlabeled"
        var finalPrimaryScore = scores[finalPrimaryKey] ?: 0f
        
        // Chat Override
        if (screenshotPrior && (ocrLower.contains("online") || ocrLower.contains("typing") || ocrLower.contains("delivered"))) {
            finalPrimaryKey = "chat_screenshot"
            finalPrimaryScore = 1.0f
        }
        
        // Meme Override
        if (finalPrimaryKey == "meme" || (screenshotPrior && ocrLower.length > 20 && scores["meme"] ?: 0f > 0.2f)) {
            finalPrimaryKey = "meme"
        }

        // 5. Usefulness (Section 7.4)
        val usefulness = mutableMapOf<String, Float>()
        val aspect = if (signals.height > 0) signals.width.toFloat() / signals.height else 1f
        if (aspect in 0.4f..0.8f && !screenshotPrior && finalPrimaryKey != "meme" && finalPrimaryKey != "document") {
             usefulness["wallpaper"] = 0.8f
        }

        // 6. Static Albums (Derived via Families)
        val staticAlbums = mutableSetOf<String>()
        scores.filter { it.value > 0.2f }.forEach { (key, _) ->
            assets.families[key]?.let { staticAlbums.addAll(it) }
        }
        assets.families[finalPrimaryKey]?.let { staticAlbums.addAll(it) }
        
        if (signals.isVideo) staticAlbums.add("videos")
        if (signals.faceCount > 0) staticAlbums.add("people")
        if (screenshotPrior) staticAlbums.add("screenshots")

        return FusedResult(
            primaryKey = finalPrimaryKey,
            primaryScore = finalPrimaryScore,
            staticAlbums = staticAlbums.toList(),
            tags = scores.filter { it.value > 0.1f },
            usefulness = usefulness
        )
    }
}
