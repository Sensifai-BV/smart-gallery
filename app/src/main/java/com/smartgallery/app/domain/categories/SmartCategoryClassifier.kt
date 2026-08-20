package com.smartgallery.app.domain.categories

import com.smartgallery.app.core.database.MediaMappers
import com.smartgallery.app.core.database.dao.CategorySignal
import com.smartgallery.app.core.model.CategoryBucket
import com.smartgallery.app.core.model.CategoryKind
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SmartCategoryClassifier @Inject constructor(
    private val assets: TaxonomyAssets
) {

    fun families(signals: List<CategorySignal>): List<CategoryBucket> {
        val staticDefs = linkedMapOf(
            AlbumTaxonomy.PEOPLE to "category_people",
            AlbumTaxonomy.PORTRAITS to "category_portraits",
            AlbumTaxonomy.ANIMALS to "category_animals",
            AlbumTaxonomy.VEHICLES to "category_vehicles",
            AlbumTaxonomy.FOOD to "category_food",
            AlbumTaxonomy.NATURE to "category_nature",
            AlbumTaxonomy.LANDSCAPES to "category_landscapes",
            AlbumTaxonomy.TRAVEL to "category_travel",
            AlbumTaxonomy.DOCUMENTS to "category_documents",
            AlbumTaxonomy.RECEIPTS to "category_receipts",
            AlbumTaxonomy.SCREENSHOTS to "category_screenshots",
            AlbumTaxonomy.CHATS to "category_chats",
            AlbumTaxonomy.MEMES to "category_memes",
            AlbumTaxonomy.FASHION to "category_fashion",
            AlbumTaxonomy.CLASSROOM to "category_classroom",
            AlbumTaxonomy.ARCHITECTURE to "category_architecture",
            AlbumTaxonomy.VIDEOS to "category_videos",
            AlbumTaxonomy.WALLPAPERS to "category_wallpapers",
            AlbumTaxonomy.FUN to "category_fun",
            AlbumTaxonomy.IDS to "category_ids"
        )

        val out = ArrayList<CategoryBucket>()

        for ((key, hint) in staticDefs) {
            val matches = signals.filter { signal ->
                MediaMappers.decodeStringList(signal.staticCategoriesJson).any { it.equals(key, ignoreCase = true) }
            }

            if (matches.isNotEmpty()) {
                out += CategoryBucket(
                    key = key,
                    titleResHint = hint,
                    itemCount = matches.size,
                    coverUriString = matches.first().uriString,
                    kind = CategoryKind.OBJECTS
                )
            }
        }
        return out
    }

    fun keys(signals: List<CategorySignal>): List<CategoryBucket> {
        val grouped = signals.filter {
            !it.primaryKey.isNullOrBlank() &&
                    it.primaryKey !in MediaObjectIndexer.BANNED_KEYS &&
                    it.primaryKey !in AlbumTaxonomy.ALL_ALBUMS
        }
            .groupBy { it.primaryKey!! }
            .filter { it.value.isNotEmpty() } // Dynamic albums shown for any recognized key
            .toList()
            .sortedByDescending { it.second.size }

        val lang = Locale.getDefault().language

        return grouped.map { (key, items) ->
            val localized = assets.keyLabels[key]?.get(lang) ?:
            assets.keyLabels[key]?.get("en") ?:
            key.replaceFirstChar { it.uppercase() }

            CategoryBucket(
                key = key,
                titleResHint = key,
                localizedTitle = localized,
                itemCount = items.size,
                coverUriString = items.first().uriString,
                kind = CategoryKind.KEYS
            )
        }
    }
}
