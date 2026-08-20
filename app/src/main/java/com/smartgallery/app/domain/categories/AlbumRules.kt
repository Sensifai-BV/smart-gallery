package com.smartgallery.app.domain.categories

import com.smartgallery.app.core.model.DetectedFace
import com.smartgallery.app.core.model.DetectedObject
import java.util.Locale

object AlbumRules {

    const val CLIP_MIN = 0.22f

    val COCO_TO_TAXONOMY = mapOf(
        "cell phone" to "phone",
        "dining table" to "dining_table",
        "potted plant" to "potted_plant",
        "sports ball" to "sports_ball",
        "teddy bear" to "teddy_bear",
        "wine glass" to "bottle_wine"
    )

    val ANIMAL_KEYS = setOf(
        "cat", "dog", "bird", "horse", "sheep", "cow", "elephant", "bear", "zebra", "giraffe", "animal"
    )

    val VEHICLE_KEYS = setOf(
        "car", "truck", "bus", "motorcycle", "bicycle", "train", "boat", "airplane", "vehicle"
    )

    val FOOD_KEYS = setOf(
        "banana", "apple", "sandwich", "orange", "broccoli", "carrot", "hot dog", "pizza",
        "donut", "cake", "bowl", "food", "burger", "sushi", "salad", "dessert"
    )

    val FASHION_KEYS = setOf(
        "shirt", "tshirt", "outfit", "dress", "jacket", "jeans", "hoodie", "sweater",
        "skirt", "pants", "shoes", "sneakers", "boots", "hat", "scarf", "glasses", "fashion"
    )

    val FASHION_ACCESSORIES = setOf("tie", "handbag", "umbrella")

    val NATURE_KEYS = setOf(
        "tree", "flower", "mountain", "sea", "beach", "forest", "lake", "sunset", "snow", "sky", "landscape", "nature"
    )

    val LANDSCAPE_KEYS = setOf(
        "mountain", "sea", "beach", "forest", "lake", "sunset", "sky", "landscape"
    )

    private val SCREENSHOT_PATH_REGEX = Regex(
        """(?i)/(screenshots?|screen[._ -]?shots?|screen[._ -]?recordings?|screenrecorder)/"""
    )

    private val SCREENSHOT_NAME_REGEX = Regex(
        """(?i)(^screenshot[-_ ]|^screen[-_ ]?shot|^screen[-_ ]?record|_screenshot\.)"""
    )

    private val CHAT_TOKENS = setOf(
        "typing", "delivered", "seen", "whatsapp", "telegram", "imessage", "wechat",
        "online", "message", "chat", "unread", "whatsapp", "vu", "en ligne", "écrit",
        "verstuurd", "gelesen", "tippt", "schreibt"
    )

    private val STRONG_DOC_KEYWORDS = setOf(
        "invoice", "agreement", "iban", "swift", "vat", "subtotal", "question 1",
        "multiple choice", "signature", "contract", "vertrag", "rechnung", "facture",
        "terms and conditions", "privacy policy", "certificate", "statute", "affidavit"
    )

    private val BANK_KEYWORDS = setOf(
        "iban", "swift", "card to card", "transfer successful", "payment successful",
        "überweisung", "virement", "bankoverschrijving", "wire transfer", "payment confirmed"
    )

    private val EXAM_KEYWORDS = setOf(
        "exam", "quiz", "homework", "question 1", "question 2", "question 3",
        "multiple choice", "examination", "prüfung", "klausur", "devoir", "midterm", "final exam"
    )

    private val RECEIPT_KEYWORDS = setOf(
        "receipt", "subtotal", "vat", "tax invoice", "kassenzettel",
        "beleg", "quittung", "reçu", "bon de caisse", "pos receipt", "cashier"
    )

    private val ID_KEYWORDS = setOf(
        "passport", "identity card", "driver's license", "drivers license",
        "national id", "republic of", "date of birth", "expiry date", "mrz"
    )

    fun isScreenshotPath(relativePath: String, displayName: String): Boolean {
        val relLower = relativePath.lowercase(Locale.US)
        val nameLower = displayName.lowercase(Locale.US)

        // Hard negatives: folders that are NOT screenshots
        if (relLower.contains("whatsapp images") || relLower.contains("whatsapp video") ||
            relLower.contains("telegram images") || relLower.contains("telegram video")
        ) {
            return false
        }

        if ((relLower.startsWith("dcim/camera") || relLower.startsWith("pictures/camera") ||
                relLower.startsWith("download/")) && !SCREENSHOT_NAME_REGEX.containsMatchIn(nameLower)
        ) {
            return false
        }

        val fullPath = if (relLower.endsWith("/")) relLower + nameLower else "$relLower/$nameLower"
        return SCREENSHOT_PATH_REGEX.containsMatchIn("/$fullPath") || SCREENSHOT_NAME_REGEX.containsMatchIn(nameLower)
    }

    fun isMeme(
        ocrText: String,
        isExplicitScreenshot: Boolean,
        clipMemeScore: Float,
        isClipHealthy: Boolean,
        pathOrName: String,
        isDocumentPrior: Boolean
    ): Boolean {
        if (isDocumentPrior) return false

        val lower = ocrText.lowercase(Locale.US).trim()
        val lines = lower.split("\n").filter { it.isNotBlank() }
        val lineCount = lines.size
        val length = lower.length

        // Hard negatives
        if (length >= 400 || lineCount >= 12) return false
        if (STRONG_DOC_KEYWORDS.any { lower.contains(it) } ||
            BANK_KEYWORDS.any { lower.contains(it) } ||
            EXAM_KEYWORDS.any { lower.contains(it) } ||
            RECEIPT_KEYWORDS.any { lower.contains(it) } ||
            ID_KEYWORDS.any { lower.contains(it) }
        ) {
            return false
        }

        var signals = 0

        // Signal 1: Short OCR lines (1-8 lines, length 8-280)
        if (lineCount in 1..8 && length in 8..280) {
            signals++
        }

        // Signal 2: Filename/path contains "meme"
        if (pathOrName.lowercase(Locale.US).contains("meme")) {
            signals++
        }

        // Signal 3: CLIP meme score >= CLIP_MIN when healthy
        if (isClipHealthy && clipMemeScore >= CLIP_MIN) {
            signals++
        }

        return signals >= 2
    }



    fun isChat(
        ocrText: String,
        isScreenshot: Boolean,
        clipChatScore: Float,
        isClipHealthy: Boolean
    ): Boolean {
        val lower = ocrText.lowercase(Locale.US)
        val hasChatToken = CHAT_TOKENS.any { lower.contains(it) }
        val hasClipChat = isClipHealthy && clipChatScore >= CLIP_MIN

        return hasChatToken || (isScreenshot && hasClipChat)
    }

    data class DocumentAnalysis(
        val isDocumentPrior: Boolean,
        val specializedType: String? // "bank_transfer", "exam_paper", "receipt", "id_card", "passport", "drivers_license", "document"
    )

    fun analyzeDocument(
        ocrText: String,
        clipDocScore: Float = 0f,
        clipExamScore: Float = 0f,
        clipBankScore: Float = 0f,
        clipReceiptScore: Float = 0f,
        isClipHealthy: Boolean = false
    ): DocumentAnalysis {
        val lower = ocrText.lowercase(Locale.US).trim()
        val lines = lower.split("\n").filter { it.isNotBlank() }
        val length = lower.length

        var signals = 0

        // Direct Definitive Gate: If strong document/ID/Bank/Receipt/Exam keywords exist, satisfy prior immediately
        val hasStrongId = ID_KEYWORDS.any { lower.contains(it) } || lower.contains("id card") || lower.contains("identity card")
        val hasStrongBank = BANK_KEYWORDS.any { lower.contains(it) } || (lower.contains("transfer") && lower.contains("amount"))
        val hasStrongExam = EXAM_KEYWORDS.any { lower.contains(it) } || (isClipHealthy && clipExamScore >= 0.27f)
        val hasStrongReceipt = RECEIPT_KEYWORDS.any { lower.contains(it) } || (lower.contains("receipt") && lower.contains("total"))
        val hasStrongDoc = STRONG_DOC_KEYWORDS.any { lower.contains(it) }

        if (hasStrongId || hasStrongBank || hasStrongExam || hasStrongReceipt || hasStrongDoc) {
            signals += 2
        }

        // 1. Length >= 120 or >= 8 lines with median line length >= 24
        val medianLineLen = if (lines.isNotEmpty()) {
            val sortedLens = lines.map { it.length }.sorted()
            sortedLens[sortedLens.size / 2]
        } else 0

        if (length >= 120 || (lines.size >= 8 && medianLineLen >= 24)) {
            signals++
        }

        // 2. Digit groups: >= 6 tokens of \d{2,} or IBAN account numbers
        val digitGroups = Regex("""\b\d{2,}\b""").findAll(lower).count()
        val hasIbanOrAccount = lower.contains("iban") || lower.contains("swift") || lower.contains("card to card")
        if (digitGroups >= 6 || (digitGroups >= 2 && hasIbanOrAccount)) {
            signals++
        }

        // 3. CLIP document/exam_paper/bank_transfer/receipt >= 0.27 if healthy
        if (isClipHealthy && (clipDocScore >= 0.27f || clipExamScore >= 0.27f || clipBankScore >= 0.27f || clipReceiptScore >= 0.27f)) {
            signals++
        }

        val isDocPrior = signals >= 2
        if (!isDocPrior) {
            return DocumentAnalysis(isDocumentPrior = false, specializedType = null)
        }

        // Specialization
        val specialized = when {
            hasStrongId -> {
                when {
                    lower.contains("passport") || lower.contains("mrz") || lower.contains("p<") -> "passport"
                    lower.contains("license") || lower.contains("driver") || lower.contains("licence") || lower.contains("rijbewijs") || lower.contains("permis") -> "drivers_license"
                    else -> "id_card"
                }
            }
            hasStrongBank -> "bank_transfer"
            hasStrongExam -> "exam_paper"
            hasStrongReceipt -> "receipt"
            lower.contains("contract") || lower.contains("agreement") || lower.contains("vertrag") || lower.contains("contrat") -> "contract"
            else -> "document"
        }

        return DocumentAnalysis(isDocumentPrior = true, specializedType = specialized)
    }

    fun mapCocoToKey(cocoLabel: String): String {
        val lower = cocoLabel.lowercase(Locale.US).trim()
        return COCO_TO_TAXONOMY[lower] ?: lower.replace(" ", "_")
    }
}
