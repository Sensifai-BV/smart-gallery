package com.smartgallery.app.domain.categories

import com.smartgallery.app.core.database.MediaMappers
import com.smartgallery.app.core.database.dao.CategorySignal
import com.smartgallery.app.core.model.CategoryBucket
import com.smartgallery.app.core.model.CategoryKind
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SmartCategoryClassifier @Inject constructor(
    private val assets: TaxonomyAssets
) {

    fun families(signals: List<CategorySignal>): List<CategoryBucket> {
        val familyDefs = linkedMapOf(
            "people" to "category_people",
            "animals" to "category_animals",
            "vehicles" to "category_vehicles",
            "food" to "category_food",
            "nature" to "category_nature",
            "travel" to "category_travel",
            "documents" to "category_documents",
            "screenshots" to "category_screenshots",
            "wallpapers" to "category_wallpapers",
            "memes" to "category_memes",
            "videos" to "category_videos",
            "portraits" to "category_portraits",
            "landscapes" to "category_landscapes",
            "chats" to "category_chats",
            "classroom" to "category_classroom",
            "fashion" to "category_fashion",
            "other" to "category_other"
        )
        
        val out = ArrayList<CategoryBucket>()
        
        for ((key, hint) in familyDefs) {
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
        val grouped = signals.filter { it.primaryKey != null && it.primaryKey != "unlabeled" }
            .groupBy { it.primaryKey!! }
            .toList()
            .sortedByDescending { it.second.size }

        val lang = java.util.Locale.getDefault().language
        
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
                kind = CategoryKind.OBJECTS
            )
        }
    }
}
