package com.smartgallery.app.domain.categories

import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

data class ResolvedTag(
    val canonicalKey: String,
    val localizedLabel: String,
    val confidence: Float,
    val source: String,
    val parentCategory: String?
)

@Singleton
class CanonicalTagResolver @Inject constructor(
    private val assets: TaxonomyAssets
) {
    private val aliasMap = mutableMapOf<String, String>()
    private val familyMap = mutableMapOf<String, String>()

    init {
        initializeMaps()
    }

    private fun initializeMaps() {
        // Build reverse alias lookup
        assets.aliases.forEach { (canonical, aliasList) ->
            aliasMap[canonical.lowercase(Locale.US)] = canonical
            aliasList.forEach { alias ->
                aliasMap[alias.lowercase(Locale.US)] = canonical
            }
        }

        // Hardcoded authoritative domain aliases
        val domainAliases = mapOf(
            "automobile" to "car",
            "auto" to "car",
            "sedan" to "car",
            "suv" to "car",
            "motorcar" to "car",
            "mercedes" to "car",
            "mercedes_benz" to "car",
            "mercedes-benz" to "car",
            "bmw" to "car",
            "audi" to "car",
            "cell phone" to "phone",
            "cellphone" to "phone",
            "smartphone" to "phone",
            "iphone" to "phone",
            "dining table" to "dining_table",
            "potted plant" to "potted_plant",
            "sports ball" to "sports_ball",
            "teddy bear" to "teddy_bear",
            "wine glass" to "bottle_wine",
            "national_id" to "id_card",
            "driver_license" to "drivers_license",
            "driving_licence" to "drivers_license"
        )
        domainAliases.forEach { (k, v) ->
            aliasMap[k] = v
        }

        assets.families.forEach { (key, familyList) ->
            familyList.firstOrNull()?.let { primaryFamily ->
                familyMap[key.lowercase(Locale.US)] = primaryFamily
            }
        }
    }

    fun resolve(rawCandidate: String, rawConfidence: Float, source: String): ResolvedTag? {
        val clean = rawCandidate.lowercase(Locale.US).trim().replace("-", "_").replace(" ", "_")
        if (clean.isBlank() || clean in MediaObjectIndexer.BANNED_KEYS) return null

        val canonical = aliasMap[clean] ?: aliasMap[clean.replace("_", " ")] ?: clean
        if (canonical in MediaObjectIndexer.BANNED_KEYS) return null

        val parent = familyMap[canonical] ?: assets.families[canonical]?.firstOrNull()
        val label = assets.keyLabels[canonical]?.get("en") ?: canonical.replace("_", " ").capitalizeWords()

        return ResolvedTag(
            canonicalKey = canonical,
            localizedLabel = label,
            confidence = rawConfidence.coerceIn(0f, 1f),
            source = source,
            parentCategory = parent
        )
    }

    private fun String.capitalizeWords(): String {
        return split(" ").joinToString(" ") { word ->
            word.replaceFirstChar { if (it.isLowerCase()) it.titlecase(Locale.US) else it.toString() }
        }
    }
}
