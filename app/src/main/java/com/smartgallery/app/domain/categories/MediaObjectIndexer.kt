package com.smartgallery.app.domain.categories

import android.util.Log
import com.smartgallery.app.core.ai.YoloObjectDetector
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

        // 1. Raw CLIP Scoring against all PhraseBank prototypes
        prototypes.forEach { (key, prototypeEmb) ->
            val sim = VectorMath.cosineSimilarity(signals.embedding, prototypeEmb)
            clipScores[key] = sim
        }

        val ocrLower = signals.ocrText.lowercase(Locale.US)
        val numericTokens = signals.ocrText.split(Regex("[^0-9]+")).filter { it.length >= 2 }.size

        // Split candidate keys into TYPE keys and CONTENT keys
        val contentScores = clipScores.filter { it.key !in TYPE_KEYS && it.key !in BANNED_KEYS }
        val bestContentEntry = contentScores.maxByOrNull { it.value }
        val bestContentKey = bestContentEntry?.key ?: "photo"
        val bestContentScore = bestContentEntry?.value ?: 0f

        val screenshotClip = clipScores["screenshot"] ?: 0f
        val chatClip = clipScores["chat_screenshot"] ?: 0f
        val memeClip = clipScores["meme"] ?: 0f
        val bankClip = clipScores["bank_transfer"] ?: 0f
        val examClip = clipScores["exam_paper"] ?: 0f
        val receiptClip = clipScores["receipt"] ?: 0f
        val docClip = clipScores["document"] ?: 0f

        val isExplicitScreenshotPath = signals.isExplicitScreenshotPath
        val isChatOcr = CHAT_KEYWORDS.any { ocrLower.contains(it) }
        val hasFinanceDocKeywords = FINANCE_KEYWORDS.any { ocrLower.contains(it) }

        // ====================================================================
        // STAGE A — MEDIA TYPE (First match wins in strict order)
        // ====================================================================

        // A1: Chat Screenshot (Requires real chat OCR + screenshot CLIP >= 0.28 or explicit path)
        val isChat = (chatClip >= 0.28f || (isExplicitScreenshotPath && screenshotClip >= 0.25f)) &&
                isChatOcr && !hasFinanceDocKeywords

        // A3: Meme (Real meme CLIP >= 0.28 + overlay text)
        val isMeme = !isChat && memeClip >= 0.28f &&
                ocrLower.length in 5..200 && !hasFinanceDocKeywords

        // A4: Bank Transfer (IBAN / SWIFT + numbers, or bank CLIP >= 0.32)
        val isBankTransfer = !isChat && !isMeme && (
                (BANK_KEYWORDS.any { ocrLower.contains(it) } && numericTokens >= 2) ||
                bankClip >= 0.32f
        )

        // A5: Exam Paper (Exam keywords + numbers/?, or exam CLIP >= 0.32)
        val isExamPaper = !isChat && !isMeme && !isBankTransfer && (
                (EXAM_KEYWORDS.any { ocrLower.contains(it) } && (ocrLower.contains("?") || numericTokens >= 2)) ||
                examClip >= 0.32f
        )

        // A6: Receipt (Receipt keywords + numbers, or receipt CLIP >= 0.32)
        val isReceipt = !isChat && !isMeme && !isBankTransfer && !isExamPaper && (
                (RECEIPT_KEYWORDS.any { ocrLower.contains(it) } && numericTokens >= 2) ||
                receiptClip >= 0.32f
        )

        // A7: Document (Strict keywords + structured text >= 50, or doc CLIP >= 0.32)
        val isDocument = !isChat && !isMeme && !isBankTransfer && !isExamPaper && !isReceipt && (
                (STRICT_DOC_KEYWORDS.any { ocrLower.contains(it) } && signals.ocrText.length >= 50) ||
                docClip >= 0.32f
        )

        // A2: Screenshot type ONLY if strong screenshot CLIP >= 0.32 AND no content CLIP >= 0.22
        val isScreenshot = if (isChat || isBankTransfer || isExamPaper || isReceipt || isDocument || isMeme) {
            false
        } else if (signals.hasCameraExif || bestContentScore >= 0.22f) {
            false
        } else {
            screenshotClip >= 0.32f && bestContentScore < 0.20f
        }

        val mediaType = when {
            isChat -> "chat_screenshot"
            isBankTransfer -> "bank_transfer"
            isExamPaper -> "exam_paper"
            isReceipt -> "receipt"
            isDocument -> "document"
            isMeme -> "meme"
            isScreenshot -> "screenshot"
            else -> "photo"
        }

        // ====================================================================
        // STAGE B — CONTENT & YOLO GATE
        // ====================================================================

        // V1 YOLO Gate (YOLO mass = 0 for primary selection; boxes for tags & objects)
        val filteredObjects = rawObjects.filter { obj ->
            val label = obj.label.lowercase(Locale.US)
            if (label !in OFFICIAL_COCO) return@filter false

            val threshold = if (label in HIGH_BAR_COCO) 0.55f else 0.45f
            val areaFraction = ((obj.right - obj.left) * (obj.bottom - obj.top)).coerceIn(0f, 1f)

            val passesConfidence = obj.confidence >= threshold
            val passesArea = areaFraction >= 0.04f

            val clipVal = clipScores[label] ?: 0f
            val clipAgreement = clipVal >= 0.18f || (label == "person" && faces.any { it.confidence >= 0.50f })

            passesConfidence && passesArea && clipAgreement
        }

        // Screen boxes (V7) & Real Faces
        val screens = rawObjects.filter { it.label in SCREEN_LABELS }
        val realFaces = faces.filter { face ->
            screens.none { screen ->
                face.left >= (screen.left - 0.05f) && face.right <= (screen.right + 0.05f) &&
                face.top >= (screen.top - 0.05f) && face.bottom <= (screen.bottom + 0.05f)
            }
        }
        val hasStrongFace = realFaces.any { it.confidence >= 0.50f }
        val realFaceCount = realFaces.size

        // Candidate content scores map (YOLO mass = 0 for primary)
        val candidateContentScores = HashMap(contentScores)

        // V3 Fashion Veto (when photo)
        val maxFashionScore = FASHION_KEYS.map { clipScores[it] ?: 0f }.maxOrNull() ?: 0f
        val maxFashionTarget = FASHION_VETO_TARGETS.map { clipScores[it] ?: 0f }.maxOrNull() ?: 0f
        val fashionVeto = maxFashionScore >= maxFashionTarget + 0.03f && maxFashionScore >= 0.20f
        if (fashionVeto) {
            FASHION_VETO_TARGETS.forEach { candidateContentScores.remove(it) }
        }

        // V4 Human vs Animal
        val bestAnimalCLIP = ANIMALS.map { clipScores[it] ?: 0f }.maxOrNull() ?: 0f
        val passesAnimal = bestAnimalCLIP >= 0.26f && (!hasStrongFace || bestAnimalCLIP > (clipScores["person"] ?: 0f) + 0.04f)
        if (!passesAnimal) {
            ANIMALS.forEach { candidateContentScores.remove(it) }
        }

        // People Gate
        val passesPeople = hasStrongFace
        if (!passesPeople) {
            candidateContentScores.remove("person")
        }

        // Determine Primary Key
        val bestSurvivingContentEntry = candidateContentScores.maxByOrNull { it.value }
        val bestSurvivingKey = bestSurvivingContentEntry?.key ?: bestContentKey
        val bestSurvivingScore = bestSurvivingContentEntry?.value ?: 0f

        var primaryKey: String
        var primaryScore: Float

        if (mediaType == "photo") {
            // DO NOT ARGMAX NOISE: if best content score < 0.20, refuse primary key!
            if (bestSurvivingScore < 0.20f) {
                primaryKey = ""
                primaryScore = bestSurvivingScore
            } else {
                primaryKey = bestSurvivingKey
                primaryScore = bestSurvivingScore
            }
        } else {
            // Specific non-photo media type (bank_transfer, exam_paper, receipt, document, meme, chat, screenshot)
            val typeClip = clipScores[mediaType] ?: 0f
            if ((mediaType == "screenshot" || mediaType == "chat_screenshot") &&
                bestSurvivingScore >= 0.22f &&
                bestSurvivingScore >= typeClip + 0.04f) {
                primaryKey = bestSurvivingKey
                primaryScore = bestSurvivingScore
            } else {
                primaryKey = mediaType
                primaryScore = typeClip
            }
        }

        // Final safety: never return banned keys
        if (primaryKey in BANNED_KEYS) {
            primaryKey = ""
            primaryScore = 0f
        }

        // ====================================================================
        // TAGS & USEFULNESS
        // ====================================================================

        val candidateTags = mutableMapOf<String, Float>()

        // Path screenshot or strong screenshot CLIP adds tag "screenshot"
        if (isExplicitScreenshotPath || screenshotClip >= 0.25f || mediaType == "screenshot" || mediaType == "chat_screenshot") {
            candidateTags["screenshot"] = screenshotClip.coerceAtLeast(0.5f)
        }
        if (mediaType != "photo" && mediaType != "screenshot") {
            candidateTags[mediaType] = (clipScores[mediaType] ?: 0.5f).coerceAtLeast(0.35f)
        }

        // Content tags with CLIP >= 0.24 (only if primaryKey is non-empty or real signal exists)
        clipScores.forEach { (key, score) ->
            if (key != primaryKey && key !in BANNED_KEYS && key !in TYPE_KEYS && score >= 0.24f) {
                candidateTags[key] = score
            }
        }

        // Filtered YOLO object tags if clipSim >= 0.18
        filteredObjects.forEach { obj ->
            val key = obj.label.lowercase(Locale.US)
            if (key !in BANNED_KEYS) {
                val clipVal = clipScores[key] ?: 0f
                if (clipVal >= 0.18f || key == "person") {
                    candidateTags[key] = (candidateTags[key] ?: 0f).coerceAtLeast(obj.confidence * 0.5f + clipVal * 0.5f)
                }
            }
        }

        // Usefulness
        val usefulness = mutableMapOf<String, Float>()
        val aspect = if (signals.height > 0) signals.width.toFloat() / signals.height else 1f
        if (aspect in 0.4f..0.8f && mediaType == "photo" && primaryKey.isNotEmpty() && primaryScore >= 0.22f) {
            usefulness["wallpaper"] = 0.85f
        }
        if (passesPeople && realFaceCount == 1 && hasStrongFace) {
            usefulness["profile_picture"] = 0.85f
        }

        // ====================================================================
        // STATIC ALBUMS (Strict 16 official albums)
        // Hard rule: DO NOT add to family album unless primary_score >= 0.22 OR type CLIP >= 0.28
        // ====================================================================

        val staticAlbums = mutableSetOf<String>()
        if (primaryKey.isNotEmpty() && (primaryScore >= 0.22f || (clipScores[mediaType] ?: 0f) >= 0.28f)) {
            assets.families[primaryKey]?.forEach { album ->
                if (album in AlbumTaxonomy.ALL_ALBUMS) {
                    staticAlbums.add(album)
                }
            }
        }

        if (signals.isVideo) staticAlbums.add("videos")
        if (passesPeople && hasStrongFace) staticAlbums.add("people")
        if (passesPeople && realFaceCount == 1 && hasStrongFace && (aspect in 0.6f..1.4f)) staticAlbums.add("portraits")
        if (mediaType == "screenshot" || mediaType == "chat_screenshot" || (isExplicitScreenshotPath && primaryKey.isEmpty())) {
            staticAlbums.add("screenshots")
        }
        if (mediaType == "chat_screenshot") staticAlbums.add("chats")
        if (mediaType == "meme" && primaryScore >= 0.28f) staticAlbums.add("memes")
        if (mediaType in setOf("document", "receipt", "exam_paper", "bank_transfer") && primaryScore >= 0.28f) {
            staticAlbums.add("documents")
        }
        if (usefulness.containsKey("wallpaper")) staticAlbums.add("wallpapers")

        // Final Sanity Vetoes on Static Albums
        if (mediaType in setOf("document", "receipt", "exam_paper", "bank_transfer")) {
            staticAlbums.remove("vehicles")
            staticAlbums.remove("animals")
        }
        if (!passesAnimal && mediaType == "photo" && bestAnimalCLIP < 0.26f) {
            staticAlbums.remove("animals")
        }
        if (!passesPeople && !hasStrongFace) {
            staticAlbums.remove("people")
            staticAlbums.remove("portraits")
        }

        val filteredStaticAlbums = staticAlbums.filter { it in AlbumTaxonomy.ALL_ALBUMS }.toList()

        // Logcat Contract (Section 5)
        val top5Content = contentScores.entries.sortedByDescending { it.value }.take(5)
            .joinToString { "${it.key}: ${"%.3f".format(it.value)}" }
        val typeScoresStr = TYPE_KEYS.joinToString { "$it: ${"%.3f".format(clipScores[it] ?: 0f)}" }
        val yoloLabelsStr = filteredObjects.joinToString { "${it.label}(${"%.2f".format(it.confidence)})" }

        Log.i(
            TAG,
            "Asset [${signals.displayName.ifBlank { signals.relativePath }}] " +
                    "type=$mediaType (isScreenshot=$isScreenshot, isChat=$isChat, isDoc=$isDocument, isMeme=$isMeme), " +
                    "typeScores=[$typeScoresStr], " +
                    "top5Content=[$top5Content], " +
                    "yoloKept=[$yoloLabelsStr], " +
                    "primaryKey=$primaryKey(score=${"%.3f".format(primaryScore)}), " +
                    "tags=${candidateTags.keys.take(6)}"
        )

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

        val BANNED_KEYS = setOf("other", "others", "unlabeled", "scene", "unknown")

        val TYPE_KEYS = setOf(
            "chat_screenshot", "screenshot", "meme", "document",
            "exam_paper", "receipt", "bank_transfer"
        )

        private val HIGH_BAR_COCO = setOf(
            "car", "truck", "bus", "bird", "horse", "sheep", "cow", "elephant", "bear", "zebra", "giraffe",
            "umbrella", "tie", "handbag", "suitcase", "kite"
        )
        private val CHAT_KEYWORDS = setOf(
            "typing", "delivered", "seen", "whatsapp", "telegram", "imessage", "online", "message",
            "chat", "unread", "vu", "en ligne", "écrit", "verstuurd", "gelesen", "tippt", "schreibt"
        )
        private val FINANCE_KEYWORDS = setOf(
            "iban", "swift", "vat", "invoice", "subtotal", "rechnung", "facture", "überweisung", "virement"
        )
        private val BANK_KEYWORDS = setOf(
            "iban", "swift", "transfer", "überweisung", "virement", "bankoverschrijving",
            "account transfer", "wire transfer", "payment confirmed", "payment successful"
        )
        private val EXAM_KEYWORDS = setOf(
            "exam", "quiz", "homework", "midterm", "final exam", "examination", "prüfung",
            "examen", "devoir", "klausur"
        )
        private val RECEIPT_KEYWORDS = setOf(
            "receipt", "subtotal", "vat", "beleg", "quittung", "reçu", "bon de caisse",
            "tax invoice", "kassenzettel"
        )
        private val STRICT_DOC_KEYWORDS = setOf(
            "contract", "invoice", "agreement", "vertrag", "rechnung", "facture", "form 1040",
            "certificate", "statute", "affidavit", "terms and conditions", "privacy policy"
        )
        private val VEHICLES = setOf("car", "truck", "bus", "motorcycle", "bicycle", "train", "boat", "airplane", "vehicle")
        private val ANIMALS = setOf("bird", "cat", "dog", "horse", "sheep", "cow", "elephant", "bear", "zebra", "giraffe", "animal")
        private val FASHION_VETO_TARGETS = setOf("umbrella", "tie", "handbag", "bird")
        private val FASHION_KEYS = listOf("shirt", "tshirt", "outfit", "dress", "jacket", "jeans", "fashion")
        private val SCREEN_LABELS = setOf("tv", "laptop", "cell phone")
        val OFFICIAL_COCO = YoloObjectDetector.COCO.toSet()
    }
}

