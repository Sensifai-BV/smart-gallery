package com.smartgallery.app.domain.categories

import android.util.Log
import com.smartgallery.app.core.database.util.VectorMath
import com.smartgallery.app.core.model.DetectedFace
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
        val usefulness: Map<String, Float>,
        val filteredObjects: List<DetectedObject>
    )

    fun index(
        signals: TaxonomySignals,
        rawObjects: List<DetectedObject>,
        faces: List<DetectedFace> = emptyList()
    ): FusedResult {
        val prototypes = phraseBank.getPrototypes()
        val clipScores = mutableMapOf<String, Float>()
        
        // 1. Raw CLIP Scoring (Pillar B referee)
        prototypes.forEach { (key, prototypeEmb) ->
            val sim = VectorMath.cosineSimilarity(signals.embedding, prototypeEmb)
            clipScores[key] = sim
        }

        // 2. Early Priors
        val ocrLower = signals.ocrText.lowercase(Locale.US)
        val ocrWords = ocrLower.split(Regex("[^a-z0-9_]+")).filter { it.isNotEmpty() }.toSet()
        val numericTokens = signals.ocrText.split(Regex("[^0-9]+")).filter { it.length >= 2 }.size
        val hasDocKeywords = DOCUMENT_KEYWORDS.any { kw ->
            if (kw.contains(" ")) ocrLower.contains(kw) else ocrWords.contains(kw)
        }
        val highClipDoc = (clipScores["document"] ?: 0f) >= 0.27f ||
                (clipScores["receipt"] ?: 0f) >= 0.27f ||
                (clipScores["exam_paper"] ?: 0f) >= 0.27f ||
                (clipScores["bank_transfer"] ?: 0f) >= 0.27f

        val memeClip = clipScores["meme"] ?: 0f
        val screenshotPrior = signals.screenshotPrior
        val isMeme = memeClip >= 0.26f && (ocrLower.length in 5..200 || screenshotPrior)

        // Document prior check (Section 7A R5)
        val ocrDocumentPrior = !isMeme && (signals.ocrText.length >= 40 ||
                numericTokens >= 6 ||
                hasDocKeywords ||
                highClipDoc)

        // 3. Filter YOLO Objects (Section 7A R4)
        // Ignore a YOLO box unless ALL of these hold:
        // - confidence >= 0.45 (raise to 0.55 for car, truck, bus, bird, horse, sheep, cow, elephant, bear, zebra, giraffe, umbrella, tie, handbag, suitcase, kite)
        // - box area fraction >= 0.04 (tiny corner blobs are noise)
        // - CLIP cosine(image, "a photo of a {label}") >= 0.18 OR label is person and SCRFD found face conf >= 0.5
        val filteredObjects = rawObjects.filter { obj ->
            val label = obj.label.lowercase(Locale.US)
            val threshold = if (label in HIGH_BAR_COCO) 0.55f else 0.45f
            val areaFraction = ((obj.right - obj.left) * (obj.bottom - obj.top)).coerceIn(0f, 1f)
            
            val passesConfidence = obj.confidence >= threshold
            val passesArea = areaFraction >= 0.04f
            
            val clipVal = clipScores[label] ?: 0f
            val clipAgreement = clipVal >= 0.18f || (label == "person" && faces.any { it.confidence >= 0.5f })
            
            passesConfidence && passesArea && clipAgreement
        }

        // 4. Compute Fused Scores
        // score(key) = 0.55 * clipCosine + 0.30 * yoloMassNormalized + 0.15 * ocrBoost
        val fusedScores = mutableMapOf<String, Float>()
        clipScores.forEach { (key, score) ->
            fusedScores[key] = score * 0.55f
        }
        
        filteredObjects.forEach { obj ->
            val key = obj.label.lowercase(Locale.US)
            val areaFraction = ((obj.right - obj.left) * (obj.bottom - obj.top)).coerceIn(0f, 1f)
            val yoloMass = (areaFraction * obj.confidence).coerceIn(0f, 1f)
            fusedScores[key] = (fusedScores[key] ?: 0f) + yoloMass * 0.30f
        }

        assets.aliases.forEach { (key, tokens) ->
            if (tokens.any { ocrLower.contains(it) }) {
                fusedScores[key] = (fusedScores[key] ?: 0f) + 0.15f
            }
        }

        // 5. Apply Vetoes

        // Check screen boxes (faces inside TV/monitor/laptop/cell phone)
        val screens = rawObjects.filter { it.label in SCREEN_LABELS }
        val realFaces = faces.filter { face ->
            screens.none { screen -> 
                face.left >= (screen.left - 0.05f) && face.right <= (screen.right + 0.05f) &&
                face.top >= (screen.top - 0.05f) && face.bottom <= (screen.bottom + 0.05f)
            }
        }
        val hasStrongFace = realFaces.any { it.confidence >= 0.5f }
        val realFaceCount = realFaces.size

        // Section 7.6: Chat Check
        val isChatOcr = CHAT_KEYWORDS.any { ocrLower.contains(it) }
        val isChat = (screenshotPrior || (clipScores["chat_screenshot"] ?: 0f) >= 0.26f) && isChatOcr

        // R5: DOCUMENT / TEXT / EXAM / BANK RECEIPT VETO
        if (ocrDocumentPrior) {
            VEHICLES.forEach { fusedScores.remove(it) }
            ANIMALS.forEach { fusedScores.remove(it) }
            DOC_VETO_KEYS.forEach { fusedScores.remove(it) }
        }

        // R6: FASHION VETO against tie / umbrella / handbag / bird
        val fashionScores = FASHION_KEYS.map { it to (clipScores[it] ?: 0f) }
        val maxFashion = fashionScores.maxByOrNull { it.second }
        val maxFashionScore = maxFashion?.second ?: 0f
        val maxFashionKey = maxFashion?.first ?: "shirt"

        val fashionBeatsTargets = FASHION_VETO_TARGETS.any { target ->
            maxFashionScore >= (clipScores[target] ?: 0f) + 0.03f
        }
        val fashionWithPerson = maxFashionScore >= 0.24f && (filteredObjects.any { it.label == "person" } || realFaceCount > 0)
        val fashionVeto = (fashionBeatsTargets && maxFashionScore >= 0.22f) || fashionWithPerson

        if (fashionVeto) {
            FASHION_VETO_TARGETS.forEach { fusedScores.remove(it) }
        }

        // R7: HUMAN versus ANIMAL Agreement
        val bestAnimalCLIP = ANIMALS.map { it to (clipScores[it] ?: 0f) }.maxByOrNull { it.second }
        val bestAnimalYOLO = filteredObjects.filter { it.label in ANIMALS }.maxByOrNull { it.confidence }
        
        val passesAnimal = (bestAnimalYOLO != null && bestAnimalYOLO.confidence >= 0.50f && (bestAnimalCLIP?.second ?: 0f) >= 0.26f && (clipScores["person"] ?: 0f) < (bestAnimalCLIP?.second ?: 0f) + 0.02f) ||
                           ((bestAnimalCLIP?.second ?: 0f) >= 0.32f && !hasStrongFace && !ocrDocumentPrior)

        if (!passesAnimal) {
            ANIMALS.forEach { fusedScores.remove(it) }
        }

        // R7: People Gate
        val passesPeople = (hasStrongFace || (filteredObjects.any { it.label == "person" && it.confidence >= 0.50f } && (clipScores["person"] ?: 0f) >= 0.26f)) &&
                           !isMeme && !isChat && !ocrDocumentPrior
        
        if (!passesPeople) {
            fusedScores.remove("person")
        }

        // 6. Final Decision & Priority Selection
        var primaryKey = "unlabeled"
        var primaryScore = 0f

        if (isChat) {
            primaryKey = "chat_screenshot"
            primaryScore = (clipScores["chat_screenshot"] ?: 0.5f).coerceAtLeast(0.35f)
        } else if (isMeme && (memeClip >= (clipScores["person"] ?: 0f) || !passesPeople)) {
            primaryKey = "meme"
            primaryScore = memeClip
        } else if (ocrDocumentPrior) {
            // Pick primary_key IN {document, receipt, exam_paper, bank_transfer, screenshot, chat_screenshot}
            val isBank = ocrLower.contains("iban") || ocrLower.contains("transfer") || ocrLower.contains("swift") ||
                    ocrLower.contains("virement") || ocrLower.contains("überweisung") || ocrLower.contains("card") ||
                    ocrLower.contains("payment") || (clipScores["bank_transfer"] ?: 0f) >= 0.27f
            val isExam = ocrLower.contains("exam") || ocrLower.contains("quiz") || ocrLower.contains("homework") ||
                    ocrLower.contains("score") || ocrLower.contains("question") || ocrLower.contains("answer") ||
                    ocrLower.contains("student") || (clipScores["exam_paper"] ?: 0f) >= 0.27f
            val isReceipt = ocrLower.contains("receipt") || ocrLower.contains("total") || ocrLower.contains("vat") ||
                    ocrLower.contains("tax") || ocrLower.contains("beleg") || ocrLower.contains("reçu") ||
                    (clipScores["receipt"] ?: 0f) >= 0.27f

            primaryKey = when {
                isBank -> "bank_transfer"
                isExam -> "exam_paper"
                isReceipt -> "receipt"
                screenshotPrior -> "screenshot"
                else -> {
                    val docBest = listOf("document", "receipt", "exam_paper", "bank_transfer")
                        .maxByOrNull { clipScores[it] ?: 0f } ?: "document"
                    docBest
                }
            }
            primaryScore = (clipScores[primaryKey] ?: 0.5f).coerceAtLeast(0.35f)
        } else if (fashionVeto && maxFashionScore >= 0.24f && (fusedScores.maxByOrNull { it.value }?.value ?: 0f) < maxFashionScore * 0.55f + 0.1f) {
            primaryKey = maxFashionKey
            primaryScore = maxFashionScore
        } else {
            // Find top candidate from fusedScores
            val topEntry = fusedScores.maxByOrNull { it.value }
            if (topEntry != null && topEntry.value >= 0.22f) {
                primaryKey = topEntry.key
                primaryScore = topEntry.value

                // Runner-up check:
                // If runner-up within 0.04 with a much larger surviving box, prefer that box subject UNLESS ocrDocumentPrior or fashion veto fired.
                val sortedEntries = fusedScores.entries.sortedByDescending { it.value }
                if (sortedEntries.size >= 2) {
                    val runnerUp = sortedEntries[1]
                    if (topEntry.value - runnerUp.value <= 0.04f && runnerUp.value >= 0.22f) {
                        val runnerUpBox = filteredObjects.find { it.label.equals(runnerUp.key, ignoreCase = true) }
                        val topBox = filteredObjects.find { it.label.equals(topEntry.key, ignoreCase = true) }
                        val runnerUpArea = runnerUpBox?.let { (it.right - it.left) * (it.bottom - it.top) } ?: 0f
                        val topArea = topBox?.let { (it.right - it.left) * (it.bottom - it.top) } ?: 0f
                        if (runnerUpArea > topArea * 1.5f && runnerUpArea >= 0.15f) {
                            primaryKey = runnerUp.key
                            primaryScore = runnerUp.value
                        }
                    }
                }
            } else {
                primaryKey = "unlabeled"
                primaryScore = topEntry?.value ?: 0f
            }
        }

        // R1: YOLO never writes primary_key by itself.
        // A YOLO label may become primary ONLY if CLIP cosine for that same canonical key is >= 0.18 AND (ocrDocumentPrior == false).
        if (primaryKey in OFFICIAL_COCO && (clipScores[primaryKey] ?: 0f) < 0.18f && primaryKey != "person") {
            if (maxFashionScore >= 0.22f && !ocrDocumentPrior) {
                primaryKey = maxFashionKey
                primaryScore = maxFashionScore
            } else {
                primaryKey = "unlabeled"
                primaryScore = 0f
            }
        }

        // 7. Usefulness
        val usefulness = mutableMapOf<String, Float>()
        val aspect = if (signals.height > 0) signals.width.toFloat() / signals.height else 1f
        if (aspect in 0.4f..0.8f && !screenshotPrior && !ocrDocumentPrior && primaryKey != "meme" && primaryKey != "chat_screenshot") {
            usefulness["wallpaper"] = 0.85f
        }
        if (passesPeople && realFaceCount == 1 && hasStrongFace) {
            usefulness["profile_picture"] = 0.85f
        }

        // 8. Tags: other keys >= 0.20 (max ~16)
        val candidateTags = fusedScores.filter { it.key != primaryKey && it.value >= 0.20f }
            .entries.sortedByDescending { it.value }
            .take(16)
            .associate { it.key to it.value }
            .toMutableMap()

        if (screenshotPrior && !candidateTags.containsKey("screenshot") && primaryKey != "screenshot") {
            candidateTags["screenshot"] = (clipScores["screenshot"] ?: 0.5f).coerceAtLeast(0.3f)
        }

        // 9. Static Albums: union of families.json[primary] and families.json[each tag]
        val staticAlbums = mutableSetOf<String>()
        
        assets.families[primaryKey]?.let { staticAlbums.addAll(it) }
        candidateTags.keys.forEach { tag ->
            assets.families[tag]?.let { staticAlbums.addAll(it) }
        }
        
        if (signals.isVideo) staticAlbums.add("videos")
        if (passesPeople) staticAlbums.add("people")
        if (passesPeople && realFaceCount == 1 && hasStrongFace && (aspect in 0.6f..1.4f)) staticAlbums.add("portraits")
        if (screenshotPrior || isChat) staticAlbums.add("screenshots")
        if (isChat) staticAlbums.add("chats")
        if (isMeme) staticAlbums.add("memes")
        if (ocrDocumentPrior) staticAlbums.add("documents")
        if (usefulness.containsKey("wallpaper")) staticAlbums.add("wallpapers")

        // Final Sanity Veto on Static Albums:
        if (ocrDocumentPrior) {
            staticAlbums.remove("vehicles")
            staticAlbums.remove("animals")
        }
        if (!passesAnimal) {
            staticAlbums.remove("animals")
        }
        if (!passesPeople) {
            staticAlbums.remove("people")
            staticAlbums.remove("portraits")
        }

        // Restrict static albums strictly to the official 17 albums
        val filteredStaticAlbums = staticAlbums.filter { it in OFFICIAL_STATIC_ALBUMS }.toList()

        // Log decisions in debug
        val topClip = clipScores.entries.sortedByDescending { it.value }.take(5).joinToString { "${it.key}:${"%.2f".format(it.value)}" }
        Log.d(TAG, "Asset Indexing [${signals.uri?.lastPathSegment ?: signals.relativePath}]: primary=$primaryKey (score=${"%.2f".format(primaryScore)}) " +
            "vetoDoc=$ocrDocumentPrior fashionVeto=$fashionVeto passesAnimal=$passesAnimal passesPeople=$passesPeople " +
            "top5Clip=[$topClip] survivingYolo=${filteredObjects.map { "${it.label}(${"%.2f".format(it.confidence)})" }} " +
            "albums=$filteredStaticAlbums")

        return FusedResult(
            primaryKey = primaryKey,
            primaryScore = primaryScore,
            staticAlbums = filteredStaticAlbums,
            tags = candidateTags,
            usefulness = usefulness,
            filteredObjects = filteredObjects
        )
    }

    companion object {
        private const val TAG = "MediaObjectIndexer"
        
        val OFFICIAL_STATIC_ALBUMS = setOf(
            "people", "animals", "vehicles", "food", "nature", "travel", "documents", "screenshots",
            "wallpapers", "memes", "videos", "portraits", "landscapes", "chats", "classroom",
            "fashion", "other"
        )
        
        private val HIGH_BAR_COCO = setOf(
            "car", "truck", "bus", "bird", "horse", "sheep", "cow", "elephant", "bear", "zebra", "giraffe",
            "umbrella", "tie", "handbag", "suitcase", "kite"
        )
        private val DOCUMENT_KEYWORDS = setOf(
            "invoice", "receipt", "total", "tax", "vat", "iban", "swift", "account",
            "transfer", "payment", "bank", "card", "exam", "test", "quiz", "score", "question", "answer", "page",
            "form", "contract", "agreement", "homework", "student", "quittance", "beleg", "reçu", "bon",
            "prüfung", "examen", "überweisung", "virement", "bankoverschrijving", "dokument", "document"
        )
        private val CHAT_KEYWORDS = setOf(
            "typing", "delivered", "read", "online", "yesterday", "today", "pm", "am", "message",
            "chat", "unread", "vu", "en ligne", "écrit", "verstuurd", "gelesen", "tippt", "schreibt"
        )
        private val VEHICLES = setOf("car", "truck", "bus", "motorcycle", "bicycle", "train", "boat", "airplane", "vehicle")
        private val ANIMALS = setOf("bird", "cat", "dog", "horse", "sheep", "cow", "elephant", "bear", "zebra", "giraffe", "animal")
        private val DOC_VETO_KEYS = setOf("umbrella", "tie", "handbag", "suitcase", "kite", "sports ball", "frisbee")
        private val FASHION_VETO_TARGETS = setOf("umbrella", "tie", "handbag", "bird")
        private val FASHION_KEYS = listOf("shirt", "tshirt", "outfit", "dress", "jacket", "jeans", "fashion")
        private val SCREEN_LABELS = setOf("tv", "laptop", "cell phone")
        private val OFFICIAL_COCO = setOf(
            "person", "bicycle", "car", "motorcycle", "airplane", "bus", "train", "truck", "boat",
            "traffic light", "fire hydrant", "stop sign", "parking meter", "bench", "bird", "cat",
            "dog", "horse", "sheep", "cow", "elephant", "bear", "zebra", "giraffe", "backpack",
            "umbrella", "handbag", "tie", "suitcase", "frisbee", "skis", "snowboard", "sports ball",
            "kite", "baseball bat", "baseball glove", "skateboard", "surfboard", "tennis racket",
            "bottle", "wine glass", "cup", "fork", "knife", "spoon", "bowl", "banana", "apple",
            "sandwich", "orange", "broccoli", "carrot", "hot dog", "pizza", "donut", "cake", "chair",
            "couch", "potted plant", "bed", "dining table", "toilet", "tv", "laptop", "mouse",
            "remote", "keyboard", "cell phone", "microwave", "oven", "toaster", "sink", "refrigerator",
            "book", "clock", "vase", "scissors", "teddy bear", "hair drier", "toothbrush"
        )
    }
}
