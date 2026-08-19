package com.smartgallery.app.domain.categories

import com.smartgallery.app.core.database.MediaMappers
import com.smartgallery.app.core.database.entity.MediaEntity
import com.smartgallery.app.core.model.CategoryBucket
import com.smartgallery.app.core.model.CategoryKind
import com.smartgallery.app.core.model.MediaKind
import com.smartgallery.app.core.model.TimelineEvent
import java.time.ZoneId
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SmartCategoryClassifier @Inject constructor() {

    fun buckets(media: List<MediaEntity>): List<CategoryBucket> {
        val albums = linkedMapOf(
            "videos" to "category_videos",
            "animals" to "category_animals",
            "screenshots" to "category_screenshots",
            "chats" to "category_chats",
            "documents" to "category_documents",
            "ids" to "category_ids",
            "memes" to "category_memes",
            "fashion" to "category_fashion",
            "food" to "category_food",
            "vehicles" to "category_vehicles",
            "nature" to "category_nature"
        )
        
        val out = ArrayList<CategoryBucket>()
        
        for ((key, hint) in albums) {
            val matches = if (key == "videos") {
                media.filter { it.kind == MediaKind.VIDEO }
            } else {
                media.filter { entity ->
                    MediaMappers.decodeStringList(entity.categoriesJson).any { it.equals(key, ignoreCase = true) }
                }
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
        
        val cities = media.filter { !it.city.isNullOrBlank() }.groupBy { it.city.orEmpty() }
        if (cities.isNotEmpty()) {
            val totalItems = cities.values.sumOf { it.size }
            out += CategoryBucket(
                key = "places",
                titleResHint = "categories_places",
                itemCount = totalItems,
                coverUriString = cities.values.first().first().uriString,
                kind = CategoryKind.PLACES
            )
        }
        
        return out
    }

    // Timeline and events are removed
    fun events(media: List<MediaEntity>, zoneId: ZoneId = ZoneId.systemDefault()): List<TimelineEvent> {
        return emptyList()
    }
}
