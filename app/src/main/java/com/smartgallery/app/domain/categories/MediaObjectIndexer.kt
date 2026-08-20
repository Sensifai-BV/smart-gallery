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
        val typeFlags: Set<String>,
        val dominantKey: String?,
        val dominantScore: Float,
        val primaryKey: String, // alias for dominantKey.orEmpty() for backward compatibility
        val primaryScore: Float,
        val staticAlbums: List<String>,
        val dynamicAlbums: List<String>,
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
        val isClipHealthy = phraseBank.isHealthy

        // 1. Raw CLIP Scoring against all PhraseBank prototypes
        prototypes.forEach { (key, prototypeEmb) ->
            val sim = VectorMath.cosineSimilarity(signals.embedding, prototypeEmb)
            clipScores[key] = sim
        }

        // ====================================================================
        // ====================================================================
        // STAGE 1: TYPE FLAGS (Screenshots, Memes, Chats, Documents, Medicine, Books)
        // ====================================================================
        val typeFlags = mutableSetOf<String>()
        val isExplicitScreenshot = AlbumRules.isScreenshotPath(signals.relativePath, signals.displayName)
        if (isExplicitScreenshot) {
            typeFlags.add("screenshot")
        }
        if (signals.isVideo) {
            typeFlags.add("video")
        }

        val clipDoc = clipScores["document"] ?: 0f
        val clipExam = clipScores["exam_paper"] ?: 0f
        val clipBank = clipScores["bank_transfer"] ?: 0f
        val clipReceipt = clipScores["receipt"] ?: 0f
        val docAnalysis = AlbumRules.analyzeDocument(
            ocrText = signals.ocrText,
            relativePath = signals.relativePath,
            displayName = signals.displayName,
            clipDocScore = clipDoc,
            clipExamScore = clipExam,
            clipBankScore = clipBank,
            clipReceiptScore = clipReceipt,
            isClipHealthy = isClipHealthy
        )
        if (docAnalysis.isDocumentPrior && docAnalysis.specializedType != null) {
            typeFlags.add(docAnalysis.specializedType)
            typeFlags.add("document")
        }

        val isMedicine = AlbumRules.isMedicine(signals.ocrText)
        if (isMedicine) {
            typeFlags.add("medicine")
        }

        val isBook = AlbumRules.isBook(signals.ocrText, signals.relativePath, signals.displayName)
        if (isBook) {
            typeFlags.add("book")
        }

        val clipMeme = clipScores["meme"] ?: 0f
        val isMeme = AlbumRules.isMeme(
            ocrText = signals.ocrText,
            isExplicitScreenshot = isExplicitScreenshot,
            clipMemeScore = clipMeme,
            isClipHealthy = isClipHealthy,
            pathOrName = "${signals.relativePath}/${signals.displayName}",
            isDocumentPrior = docAnalysis.isDocumentPrior,
            hasCameraExif = signals.hasCameraExif
        )
        if (isMeme) {
            typeFlags.add("meme")
        }

        val isGraphicOrBanner = AlbumRules.isGraphicOrBanner(
            ocrText = signals.ocrText,
            relativePath = signals.relativePath,
            displayName = signals.displayName,
            hasCameraExif = signals.hasCameraExif
        )
        if (isGraphicOrBanner) {
            typeFlags.add("graphic")
        }

        val clipChat = clipScores["chat_screenshot"] ?: 0f
        val isChat = AlbumRules.isChat(
            ocrText = signals.ocrText,
            isScreenshot = isExplicitScreenshot,
            clipChatScore = clipChat,
            isClipHealthy = isClipHealthy
        )
        if (isChat) {
            typeFlags.add("chat")
            typeFlags.add("chat_screenshot")
        }

        val isNonPersonContext = isExplicitScreenshot || docAnalysis.isDocumentPrior ||
                isMedicine || isBook || isMeme || isGraphicOrBanner

        // ====================================================================
        // STAGE 2: YOLO FILTERING & DOCUMENT / CROSS-MODAL VETOES
        // ====================================================================
        val yoloKept = mutableListOf<DetectedObject>()
        val largePersonBoxes = rawObjects.filter {
            it.label.equals("person", ignoreCase = true) &&
                    ((it.right - it.left) * (it.bottom - it.top) >= 0.15f)
        }

        val maxClipVehicle = if (isClipHealthy) {
            AlbumRules.VEHICLE_KEYS.maxOfOrNull { clipScores[it] ?: 0f } ?: 0f
        } else 0f

        val bestFashionClipScore = if (isClipHealthy) {
            AlbumRules.FASHION_KEYS.maxOfOrNull { clipScores[it] ?: 0f } ?: 0f
        } else 0f
        val clipPersonScore = if (isClipHealthy) clipScores["person"] ?: 0f else 0f
        val isPureFashionSignal = isClipHealthy && faces.isEmpty() &&
                bestFashionClipScore >= AlbumRules.CLIP_MIN &&
                bestFashionClipScore > clipPersonScore

        for (obj in rawObjects) {
            val label = obj.label.lowercase(Locale.US)
            val area = ((obj.right - obj.left) * (obj.bottom - obj.top)).coerceIn(0f, 1f)

            // Veto 0: Strict Person Veto for non-photo contexts (Screenshots, IDs, Books, Pills, Memes, Graphics, Clothes without face)
            if (label == "person") {
                if (isNonPersonContext) {
                    val hasGoodFace = faces.any { it.confidence >= 0.60f && ((it.right - it.left) * (it.bottom - it.top)) >= 0.04f }
                    if (!signals.hasCameraExif || !hasGoodFace) {
                        continue
                    }
                }

                // If no face was detected at all by SCRFD (e.g. clothing, mannequin, drawing, silhouette):
                if (faces.isEmpty()) {
                    if (!signals.hasCameraExif || area < 0.35f || obj.confidence < 0.75f || signals.ocrText.length > 20) {
                        continue
                    }
                }
            }

            // Veto 1: Document paper vetoes vehicles, animals, fashion-false
            if (docAnalysis.isDocumentPrior) {
                if (label in AlbumRules.VEHICLE_KEYS || label in AlbumRules.ANIMAL_KEYS) {
                    continue
                }
            }

            // Veto 2: Bird / animal print on shirt
            if (label in AlbumRules.ANIMAL_KEYS && label != "person") {
                val isShirtPrint = largePersonBoxes.any { person ->
                    obj.left >= person.left && obj.right <= person.right &&
                            obj.top >= person.top && obj.bottom <= person.bottom &&
                            area < 0.08f
                }
                if (isShirtPrint) continue
            }

            // Veto 3: Clothes/Mannequin false person detection (0 faces + high CLIP fashion signal)
            if (label == "person" && isPureFashionSignal && obj.confidence < 0.70f) {
                continue
            }

            // Veto 4: Vehicle texture hallucination
            if (label in AlbumRules.VEHICLE_KEYS && isClipHealthy && obj.confidence < 0.60f && maxClipVehicle < AlbumRules.CLIP_MIN) {
                continue
            }

            // Veto 5: Screen/TV/Laptop/Monitor false positive on documents, receipts, bank transfers, memes, screenshots, book pages
            if (label == "tv" || label == "laptop" || label == "cell phone") {
                val hasTextLines = signals.ocrText.lines().count { it.isNotBlank() } >= 2
                val hasHeavyText = signals.ocrText.length >= 20 || hasTextLines
                if (docAnalysis.isDocumentPrior || isExplicitScreenshot || isMeme || isGraphicOrBanner || isBook || isMedicine || hasHeavyText) {
                    continue
                }
            }

            // Standard confidence & area gates for kept YOLO boxes
            val isPersonOrAnimal = label == "person" || label in AlbumRules.ANIMAL_KEYS
            val minConf = if (isPersonOrAnimal) 0.40f else 0.45f
            val minArea = if (isPersonOrAnimal) 0.03f else 0.04f

            if (obj.confidence >= minConf && area >= minArea) {
                yoloKept.add(obj)
            }
        }

        // ====================================================================
        // STAGE 3: DOMINANT OBJECT REFEREE (Section 2.4)
        // ====================================================================
        var dominantKey: String? = null
        var dominantScore = 0f
        var dominantSource = "none"
        var clipUsed = false

        // Candidate 0: Authoritative Document / Medicine / Book Prior
        if (docAnalysis.isDocumentPrior && docAnalysis.specializedType != null) {
            dominantKey = docAnalysis.specializedType
            dominantScore = 0.95f
            dominantSource = "doc_${docAnalysis.specializedType}"
        } else if (isMedicine) {
            dominantKey = "medicine"
            dominantScore = 0.90f
            dominantSource = "medicine_ocr"
        } else if (isBook) {
            dominantKey = "book"
            dominantScore = 0.90f
            dominantSource = "book_ocr"
        }

        // Candidate 0.5: Fashion & Clothing Prior (when clothes/shirt/outfit detected without a human face)
        if (dominantKey == null && faces.isEmpty() && !isNonPersonContext) {
            val fashionYolo = rawObjects.firstOrNull { it.label.lowercase(Locale.US) in AlbumRules.FASHION_KEYS || it.label.lowercase(Locale.US) in AlbumRules.FASHION_ACCESSORIES }
            val bestFashionClipEntry = if (isClipHealthy) {
                clipScores.filter { it.key in AlbumRules.FASHION_KEYS && it.value >= 0.18f }.maxByOrNull { it.value }
            } else null

            if (fashionYolo != null) {
                dominantKey = AlbumRules.mapCocoToKey(fashionYolo.label)
                dominantScore = fashionYolo.confidence
                dominantSource = "yolo_fashion"
            } else if (bestFashionClipEntry != null) {
                dominantKey = bestFashionClipEntry.key
                dominantScore = bestFashionClipEntry.value
                dominantSource = "clip_fashion"
                clipUsed = true
            } else if (rawObjects.any { it.label.equals("person", ignoreCase = true) }) {
                dominantKey = "shirt"
                dominantScore = 0.70f
                dominantSource = "fashion_torso"
            }
        }

        // Candidate 1: YOLO kept boxes (score = area * confidence)
        if (dominantKey == null) {
            val yoloWinners = yoloKept.filter { obj ->
                val label = obj.label.lowercase(Locale.US)
                val area = ((obj.right - obj.left) * (obj.bottom - obj.top)).coerceIn(0f, 1f)
                val isPerson = label == "person"
                val isAnimal = label in AlbumRules.ANIMAL_KEYS
                if (isPerson) {
                    if (isNonPersonContext && !signals.hasCameraExif) {
                        false
                    } else {
                        area >= 0.05f && obj.confidence >= 0.50f
                    }
                } else if (isAnimal) {
                    area >= 0.03f && obj.confidence >= 0.40f
                } else {
                    area >= 0.06f && obj.confidence >= 0.45f
                }
            }.sortedByDescending { obj ->
                val area = ((obj.right - obj.left) * (obj.bottom - obj.top)).coerceIn(0f, 1f)
                area * obj.confidence
            }

            val bestYolo = yoloWinners.firstOrNull()
            if (bestYolo != null) {
                val label = bestYolo.label.lowercase(Locale.US)
                val yoloTaxonomyKey = AlbumRules.mapCocoToKey(label)
                val yoloArea = ((bestYolo.right - bestYolo.left) * (bestYolo.bottom - bestYolo.top)).coerceIn(0f, 1f)
                val yoloClipScore = clipScores[yoloTaxonomyKey] ?: 0f

                val bestContentClipEntry = if (isClipHealthy) {
                    clipScores.filter { it.key !in TYPE_KEYS && it.key !in BANNED_KEYS && it.value >= AlbumRules.CLIP_MIN }
                        .maxByOrNull { it.value }
                } else null

                val shouldClipOverride = bestContentClipEntry != null && when {
                    yoloTaxonomyKey == "person" && isPureFashionSignal -> true
                    yoloTaxonomyKey in AlbumRules.VEHICLE_KEYS && yoloClipScore < AlbumRules.CLIP_MIN && bestYolo.confidence < 0.65f -> true
                    yoloTaxonomyKey in AlbumRules.ANIMAL_KEYS && (bestContentClipEntry.key in AlbumRules.ANIMAL_KEYS || bestContentClipEntry.key in listOf("toy", "figurine", "meme")) && bestContentClipEntry.value > yoloClipScore + 0.03f -> true
                    yoloArea < 0.08f && bestContentClipEntry.value >= yoloClipScore + 0.05f -> true
                    bestYolo.confidence < 0.70f && bestContentClipEntry.value >= yoloClipScore + 0.06f -> true
                    else -> false
                }

                if (shouldClipOverride) {
                    dominantKey = bestContentClipEntry.key
                    dominantScore = bestContentClipEntry.value
                    dominantSource = "clip_override_${bestContentClipEntry.key}"
                    clipUsed = true
                } else {
                    dominantKey = yoloTaxonomyKey
                    dominantScore = bestYolo.confidence
                    dominantSource = "yolo %.2f area=%.2f".format(bestYolo.confidence, yoloArea)
                }
            }
        }

        // Candidate 2: SCRFD faces >= 1 (ONLY for genuine real camera photos / non-document / non-meme / non-screenshot / non-medicine / non-book)
        if (dominantKey == null && faces.isNotEmpty() && !isNonPersonContext) {
            val validFaces = faces.filter { it.confidence >= 0.60f }
            if (validFaces.isNotEmpty()) {
                dominantKey = "person"
                dominantScore = validFaces.maxOf { it.confidence }
                dominantSource = "scrfd"
            }
        }

        // Candidate 3: CLIP content if best >= CLIP_MIN (0.22) and CLIP probe is healthy
        if (dominantKey == null && isClipHealthy) {
            val validContentScores = clipScores.filter { (k, v) ->
                k !in TYPE_KEYS && k !in BANNED_KEYS && v >= AlbumRules.CLIP_MIN
            }
            val bestClipEntry = validContentScores.maxByOrNull { it.value }
            if (bestClipEntry != null) {
                dominantKey = bestClipEntry.key
                dominantScore = bestClipEntry.value
                dominantSource = "clip %.2f".format(bestClipEntry.value)
                clipUsed = true
            }
        }

        // Candidate 4/5: Pure UI screenshots / text / noise -> dominantKey remains null.
        if (dominantKey in BANNED_KEYS) {
            dominantKey = null
            dominantScore = 0f
        }

        // ====================================================================
        // STAGE 4: TAGS (Union of type flags, dominant key, yolo labels, healthy clip >= 0.22)
        // ====================================================================
        val tagsMap = mutableMapOf<String, Float>()

        // 1. Type flags as tags
        if (isExplicitScreenshot || typeFlags.contains("screenshot")) {
            tagsMap["screenshot"] = 1.0f
        }
        if (isMeme) {
            tagsMap["meme"] = 1.0f
        }
        if (isChat) {
            tagsMap["chat"] = 1.0f
        }
        if (isMedicine) {
            tagsMap["medicine"] = 1.0f
        }
        if (isBook) {
            tagsMap["book"] = 1.0f
        }
        if (docAnalysis.specializedType != null) {
            tagsMap[docAnalysis.specializedType] = 1.0f
        }

        // 2. Dominant key
        if (dominantKey != null && dominantKey !in BANNED_KEYS) {
            tagsMap[dominantKey] = dominantScore.coerceAtLeast(0.5f)
        }

        // 3. Surviving YOLO labels (suppress non-document objects on documents)
        yoloKept.forEach { obj ->
            val mapped = AlbumRules.mapCocoToKey(obj.label)
            if (mapped !in BANNED_KEYS) {
                if (!docAnalysis.isDocumentPrior || (mapped != "car" && mapped != "truck" && mapped != "bird" && mapped != "dog" && mapped != "cat")) {
                    tagsMap[mapped] = maxOf(tagsMap[mapped] ?: 0f, obj.confidence)
                }
            }
        }

        // 4. Healthy CLIP keys >= CLIP_MIN (0.22)
        if (isClipHealthy) {
            clipScores.forEach { (key, score) ->
                if (score >= AlbumRules.CLIP_MIN && key !in BANNED_KEYS && key !in TYPE_KEYS) {
                    if (!docAnalysis.isDocumentPrior || (key in AlbumRules.NATURE_KEYS || key == "travel" || key == "classroom")) {
                        tagsMap[key] = maxOf(tagsMap[key] ?: 0f, score)
                    }
                }
            }
        }

        // Cap tags to ~16
        val finalTags = tagsMap.entries
            .filter { it.key !in BANNED_KEYS }
            .sortedByDescending { it.value }
            .take(16)
            .associate { it.key to it.value }

        // ====================================================================
        // STAGE 5: STATIC ALBUMS (Closed set of 20) & DYNAMIC ALBUMS
        // ====================================================================
        val staticAlbums = mutableSetOf<String>()
        val dynamicAlbums = mutableSetOf<String>()

        // 1. screenshots
        if (typeFlags.contains("screenshot")) {
            staticAlbums.add(AlbumTaxonomy.SCREENSHOTS)
        }

        // 2. memes
        if (typeFlags.contains("meme")) {
            staticAlbums.add(AlbumTaxonomy.MEMES)
        }

        // 3. chats
        if (typeFlags.contains("chat") || typeFlags.contains("chat_screenshot")) {
            staticAlbums.add(AlbumTaxonomy.CHATS)
        }

        // 4. documents, receipts, ids, classroom
        if (typeFlags.contains("document") || typeFlags.contains("receipt") ||
            typeFlags.contains("bank_transfer") || typeFlags.contains("exam_paper") ||
            typeFlags.contains("id_card") || typeFlags.contains("passport") ||
            typeFlags.contains("drivers_license") || typeFlags.contains("book")
        ) {
            staticAlbums.add(AlbumTaxonomy.DOCUMENTS)
        }
        if (typeFlags.contains("receipt")) {
            staticAlbums.add(AlbumTaxonomy.RECEIPTS)
        }
        if (typeFlags.contains("id_card") || typeFlags.contains("passport") || typeFlags.contains("drivers_license")) {
            staticAlbums.add(AlbumTaxonomy.IDS)
        }
        if (typeFlags.contains("exam_paper") || (isClipHealthy && (clipScores["classroom"] ?: 0f) >= AlbumRules.CLIP_MIN)) {
            staticAlbums.add(AlbumTaxonomy.CLASSROOM)
        }

        // 5. people & portraits (STRICTLY SUPPRESSED on documents, IDs, medicines, books, screenshots, memes, graphics, and clothes without faces)
        val validFaces = faces.filter { it.confidence >= 0.60f }
        val largestFaceArea = validFaces.maxOfOrNull { (it.right - it.left) * (it.bottom - it.top) } ?: 0f
        val isForbiddenPeople = isNonPersonContext || (faces.isEmpty() && !signals.hasCameraExif)

        val isPureClothing = isPureFashionSignal || (faces.isEmpty() && dominantKey in AlbumRules.FASHION_KEYS)
        val hasGenuineFace = validFaces.any { face ->
            val faceArea = (face.right - face.left) * (face.bottom - face.top)
            faceArea >= 0.02f && face.confidence >= 0.65f
        }
        val hasGenuineCameraFullBody = faces.isEmpty() && signals.hasCameraExif && yoloKept.any {
            it.label.equals("person", ignoreCase = true) &&
                    ((it.right - it.left) * (it.bottom - it.top)) >= 0.35f &&
                    it.confidence >= 0.75f
        }

        if (!isForbiddenPeople && !isPureClothing && (hasGenuineFace || hasGenuineCameraFullBody || (dominantKey == "person" && !isNonPersonContext))) {
            staticAlbums.add(AlbumTaxonomy.PEOPLE)
            val clipPortrait = if (isClipHealthy) (clipScores["portrait"] ?: 0f) else 0f
            val clipSelfie = if (isClipHealthy) (clipScores["selfie"] ?: 0f) else 0f
            if (largestFaceArea >= 0.10f || clipPortrait >= AlbumRules.CLIP_MIN || clipSelfie >= AlbumRules.CLIP_MIN) {
                staticAlbums.add(AlbumTaxonomy.PORTRAITS)
            }
        }

        // 6. animals
        val hasYoloAnimal = yoloKept.any { obj ->
            val label = obj.label.lowercase(Locale.US)
            label in AlbumRules.ANIMAL_KEYS && label != "person" &&
                    ((obj.right - obj.left) * (obj.bottom - obj.top)) >= 0.04f && obj.confidence >= 0.40f
        }
        val hasClipAnimal = isClipHealthy && AlbumRules.ANIMAL_KEYS.any { (clipScores[it] ?: 0f) >= AlbumRules.CLIP_MIN }
        val isDominantAnimal = dominantKey in AlbumRules.ANIMAL_KEYS && dominantKey != "person"

        if (!docAnalysis.isDocumentPrior && (hasYoloAnimal || hasClipAnimal || isDominantAnimal)) {
            staticAlbums.add(AlbumTaxonomy.ANIMALS)
        }

        // 7. vehicles
        val hasYoloVehicle = yoloKept.any { obj ->
            val label = obj.label.lowercase(Locale.US)
            label in AlbumRules.VEHICLE_KEYS &&
                    ((obj.right - obj.left) * (obj.bottom - obj.top)) >= 0.08f &&
                    (obj.confidence >= 0.60f || (obj.confidence >= 0.45f && maxClipVehicle >= 0.18f))
        }
        val hasClipVehicle = isClipHealthy && AlbumRules.VEHICLE_KEYS.any { (clipScores[it] ?: 0f) >= AlbumRules.CLIP_MIN }
        val isDominantVehicle = dominantKey in AlbumRules.VEHICLE_KEYS
        if ((hasYoloVehicle || hasClipVehicle || isDominantVehicle) && !docAnalysis.isDocumentPrior) {
            staticAlbums.add(AlbumTaxonomy.VEHICLES)
        }

        // 8. food
        val hasYoloFood = yoloKept.any { obj ->
            val label = obj.label.lowercase(Locale.US)
            label in AlbumRules.FOOD_KEYS &&
                    ((obj.right - obj.left) * (obj.bottom - obj.top)) >= 0.04f && obj.confidence >= 0.40f
        }
        val hasClipFood = isClipHealthy && AlbumRules.FOOD_KEYS.any { (clipScores[it] ?: 0f) >= AlbumRules.CLIP_MIN }
        if ((hasYoloFood || hasClipFood || dominantKey in AlbumRules.FOOD_KEYS) && !docAnalysis.isDocumentPrior) {
            staticAlbums.add(AlbumTaxonomy.FOOD)
        }

        // 9. nature & landscapes
        val hasClipNature = isClipHealthy && AlbumRules.NATURE_KEYS.any { (clipScores[it] ?: 0f) >= AlbumRules.CLIP_MIN }
        val hasClipLandscape = isClipHealthy && AlbumRules.LANDSCAPE_KEYS.any { (clipScores[it] ?: 0f) >= AlbumRules.CLIP_MIN }
        if ((hasClipNature || dominantKey in AlbumRules.NATURE_KEYS) && !docAnalysis.isDocumentPrior && !isExplicitScreenshot) {
            staticAlbums.add(AlbumTaxonomy.NATURE)
        }
        if ((hasClipLandscape || dominantKey in AlbumRules.LANDSCAPE_KEYS) && !docAnalysis.isDocumentPrior && !isExplicitScreenshot) {
            staticAlbums.add(AlbumTaxonomy.LANDSCAPES)
        }

        // 10. travel
        val hasClipTravel = isClipHealthy && ((clipScores["landmark"] ?: 0f) >= AlbumRules.CLIP_MIN || (clipScores["travel"] ?: 0f) >= AlbumRules.CLIP_MIN)
        if (hasClipTravel || finalTags.containsKey("suitcase") || dominantKey == "landmark" || dominantKey == "beach" || dominantKey == "passport") {
            staticAlbums.add(AlbumTaxonomy.TRAVEL)
        }

        // 11. fashion
        val hasClipFashion = isClipHealthy && AlbumRules.FASHION_KEYS.any { (clipScores[it] ?: 0f) >= 0.18f }
        if (hasClipFashion || dominantKey in AlbumRules.FASHION_KEYS || finalTags.keys.any { it in AlbumRules.FASHION_KEYS } || dominantKey == "clothing") {
            staticAlbums.add(AlbumTaxonomy.FASHION)
        }

        // 12. architecture
        val hasClipArch = isClipHealthy && ((clipScores["architecture"] ?: 0f) >= AlbumRules.CLIP_MIN ||
                (clipScores["skyscraper"] ?: 0f) >= AlbumRules.CLIP_MIN || (clipScores["bridge"] ?: 0f) >= AlbumRules.CLIP_MIN)
        if (hasClipArch || dominantKey == "architecture" || dominantKey == "skyscraper" || dominantKey == "bridge") {
            staticAlbums.add(AlbumTaxonomy.ARCHITECTURE)
        }

        // 13. videos
        if (signals.isVideo) {
            staticAlbums.add(AlbumTaxonomy.VIDEOS)
        }

        // 14. wallpapers (STRICTLY for actual wallpapers, NEVER for TV photos or skin selfies)
        val isWallpaperPath = signals.relativePath.lowercase(Locale.US).contains("wallpaper") ||
                signals.displayName.lowercase(Locale.US).contains("wallpaper")
        val isClipWallpaper = isClipHealthy && (clipScores["wallpaper"] ?: 0f) >= 0.30f &&
                (clipScores["wallpaper"] ?: 0f) > (clipScores["tv"] ?: 0f) &&
                (clipScores["wallpaper"] ?: 0f) > (clipScores["portrait"] ?: 0f)

        if (isWallpaperPath || isClipWallpaper) {
            staticAlbums.add(AlbumTaxonomy.WALLPAPERS)
        }

        // 15. fun
        val hasCake = yoloKept.any { it.label.equals("cake", ignoreCase = true) }
        val hasPeople = staticAlbums.contains(AlbumTaxonomy.PEOPLE)
        val clipFun = if (isClipHealthy) maxOf(
            clipScores["birthday"] ?: 0f,
            clipScores["party"] ?: 0f,
            clipScores["wedding"] ?: 0f
        ) else 0f
        if ((hasCake && hasPeople) || clipFun >= AlbumRules.CLIP_MIN) {
            staticAlbums.add(AlbumTaxonomy.FUN)
        }

        // Map families from dominantKey to static albums if available
        if (dominantKey != null) {
            assets.families[dominantKey]?.forEach { album ->
                if (album in AlbumTaxonomy.ALL_ALBUMS) {
                    staticAlbums.add(album)
                }
            }
            if (dominantKey !in AlbumTaxonomy.ALL_ALBUMS && dominantKey !in BANNED_KEYS) {
                dynamicAlbums.add(dominantKey)
            }
        }

        val filteredStaticAlbums = staticAlbums.filter { it in AlbumTaxonomy.ALL_ALBUMS && it !in BANNED_KEYS }
        val filteredDynamicAlbums = dynamicAlbums.filter { it !in AlbumTaxonomy.ALL_ALBUMS && it !in BANNED_KEYS }

        // Usefulness map
        val usefulness = mutableMapOf<String, Float>()
        if (filteredStaticAlbums.contains(AlbumTaxonomy.WALLPAPERS)) {
            usefulness["wallpaper"] = 0.85f
        }
        if (filteredStaticAlbums.contains(AlbumTaxonomy.PORTRAITS) && validFaces.size == 1) {
            usefulness["profile_picture"] = 0.85f
        }

        // Logcat Contract (Section 6)
        val top3Clip = clipScores.entries.sortedByDescending { it.value }.take(3)
            .joinToString { "${it.key}: ${"%.2f".format(it.value)}" }
        val yoloKeptStr = yoloKept.joinToString { "${it.label}:${"%.2f".format(it.confidence)}@${"%.2f".format((it.right - it.left) * (it.bottom - it.top))}" }

        Log.i(
            TAG,
            "path=${signals.relativePath}/${signals.displayName} " +
                    "typeFlags=[${typeFlags.joinToString(",")}] " +
                    "dominant=${dominantKey ?: "null"}($dominantSource) " +
                    "clipTop=[$top3Clip] " +
                    "clipUsed=$clipUsed " +
                    "yoloKept=[$yoloKeptStr] " +
                    "faces=${faces.size} " +
                    "albums=[${filteredStaticAlbums.joinToString(",")}] " +
                    "tags=[${finalTags.keys.joinToString(",")}]"
        )

        return FusedResult(
            typeFlags = typeFlags,
            dominantKey = dominantKey,
            dominantScore = dominantScore,
            primaryKey = dominantKey.orEmpty(),
            primaryScore = dominantScore,
            staticAlbums = filteredStaticAlbums,
            dynamicAlbums = filteredDynamicAlbums,
            tags = finalTags,
            usefulness = usefulness,
            filteredObjects = yoloKept
        )
    }

    companion object {
        private const val TAG = "MediaObjectIndexer"
        val BANNED_KEYS = setOf("other", "others", "unlabeled", "scene", "unknown")
        val TYPE_KEYS = setOf(
            "chat_screenshot", "screenshot", "meme", "document",
            "exam_paper", "receipt", "bank_transfer"
        )
    }
}
