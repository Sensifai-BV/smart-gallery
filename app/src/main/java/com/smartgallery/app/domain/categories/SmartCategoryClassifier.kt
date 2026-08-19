package com.smartgallery.app.domain.categories

import com.smartgallery.app.core.database.MediaMappers
import com.smartgallery.app.core.database.entity.MediaEntity
import com.smartgallery.app.core.model.CategoryBucket
import com.smartgallery.app.core.model.CategoryKind
import com.smartgallery.app.core.model.TimelineEvent
import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.TextStyle
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SmartCategoryClassifier @Inject constructor() {

    fun buckets(media: List<MediaEntity>): List<CategoryBucket> {
        val objects = linkedMapOf(
            "vehicles" to "category_vehicles",
            "animals" to "category_animals",
            "food" to "category_food",
            "architecture" to "category_architecture",
            "nature" to "category_nature",
            "screenshots" to "category_screenshots",
            "memes" to "category_memes",
            "documents" to "category_documents",
            "receipts" to "category_receipts"
        )
        val out = ArrayList<CategoryBucket>()
        for ((key, hint) in objects) {
            val matches = media.filter { entity ->
                MediaMappers.decodeStringList(entity.categoriesJson).any { it.equals(key, ignoreCase = true) }
            }
            if (matches.isNotEmpty()) {
                out += CategoryBucket(
                    key = key,
                    titleResHint = hint,
                    itemCount = matches.size,
                    coverUriString = matches.first().uriString,
                    kind = if (key == "documents" || key == "receipts") CategoryKind.DOCUMENTS else CategoryKind.OBJECTS
                )
            }
        }
        val cities = media.filter { !it.city.isNullOrBlank() }.groupBy { it.city.orEmpty() }
        for ((city, items) in cities.entries.sortedByDescending { it.value.size }) {
            out += CategoryBucket(
                key = "place:$city",
                titleResHint = city,
                itemCount = items.size,
                coverUriString = items.first().uriString,
                kind = CategoryKind.PLACES
            )
        }
        return out
    }

    fun events(media: List<MediaEntity>, zoneId: ZoneId = ZoneId.systemDefault()): List<TimelineEvent> {
        if (media.isEmpty()) return emptyList()
        val sorted = media.sortedBy { it.dateTakenEpochMs }
        val clusters = ArrayList<MutableList<MediaEntity>>()
        var current = ArrayList<MediaEntity>()
        current += sorted.first()
        for (i in 1 until sorted.size) {
            val prev = sorted[i - 1]
            val item = sorted[i]
            val gap = item.dateTakenEpochMs - prev.dateTakenEpochMs
            val sameCity = item.city != null && item.city == prev.city
            if (gap <= TWO_DAYS || (sameCity && gap <= FIVE_DAYS)) {
                current += item
            } else {
                clusters += current
                current = ArrayList()
                current += item
            }
        }
        clusters += current
        return clusters.mapNotNull { group ->
            if (group.size < 3) return@mapNotNull null
            val start = group.minOf { it.dateTakenEpochMs }
            val end = group.maxOf { it.dateTakenEpochMs }
            val startDate = Instant.ofEpochMilli(start).atZone(zoneId).toLocalDate()
            val endDate = Instant.ofEpochMilli(end).atZone(zoneId).toLocalDate()
            val city = group.mapNotNull { it.city }.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key
            val weekend = group.all {
                val day = Instant.ofEpochMilli(it.dateTakenEpochMs).atZone(zoneId).dayOfWeek
                day == DayOfWeek.SATURDAY || day == DayOfWeek.SUNDAY || day == DayOfWeek.FRIDAY
            }
            val title = when {
                city != null && endDate.toEpochDay() - startDate.toEpochDay() >= 2 -> city
                weekend && group.size >= 4 -> "event_weekend"
                city != null -> city
                else -> monthLabel(startDate)
            }
            TimelineEvent(
                id = "evt-$start-$end",
                title = title,
                startEpochMs = start,
                endEpochMs = end,
                itemCount = group.size,
                coverUriString = group.maxByOrNull { it.sizeBytes }?.uriString ?: group.first().uriString,
                city = city
            )
        }.sortedByDescending { it.startEpochMs }
    }

    private fun monthLabel(date: LocalDate): String {
        val month = YearMonth.from(date).month.getDisplayName(TextStyle.FULL, Locale.getDefault())
        return "$month ${date.year}"
    }

    companion object {
        private const val TWO_DAYS = 2L * 24L * 60L * 60L * 1000L
        private const val FIVE_DAYS = 5L * 24L * 60L * 60L * 1000L
    }
}
