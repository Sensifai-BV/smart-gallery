package com.smartgallery.app.ui.util

import android.content.Context
import com.smartgallery.app.R
import com.smartgallery.app.core.model.MediaItem
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object DateHeaders {
    fun keyFor(epochMs: Long, zoneId: ZoneId = ZoneId.systemDefault()): String {
        val date = Instant.ofEpochMilli(epochMs).atZone(zoneId).toLocalDate()
        return date.toString()
    }

    fun label(context: Context, epochMs: Long, zoneId: ZoneId = ZoneId.systemDefault()): String {
        val date = Instant.ofEpochMilli(epochMs).atZone(zoneId).toLocalDate()
        val today = LocalDate.now(zoneId)
        return when (date) {
            today -> context.getString(R.string.date_today)
            today.minusDays(1) -> context.getString(R.string.date_yesterday)
            else -> {
                val month = YearMonth.from(date)
                if (month == YearMonth.from(today) && date.isAfter(today.minusDays(7))) {
                    context.getString(R.string.date_this_week)
                } else {
                    val pattern = if (date.year == today.year) "MMMM d" else "MMMM yyyy"
                    date.format(DateTimeFormatter.ofPattern(pattern, Locale.getDefault()))
                }
            }
        }
    }

    fun group(items: List<MediaItem>): List<GalleryRow> {
        if (items.isEmpty()) return emptyList()
        val zone = ZoneId.systemDefault()
        val rows = ArrayList<GalleryRow>(items.size + 16)
        var lastKey: String? = null
        for (item in items) {
            val key = keyFor(item.dateTakenEpochMs, zone)
            if (key != lastKey) {
                rows += GalleryRow.Header(key = key, epochMs = item.dateTakenEpochMs)
                lastKey = key
            }
            rows += GalleryRow.Photo(item)
        }
        return rows
    }

    fun isSameDay(ms1: Long, ms2: Long, zoneId: ZoneId = ZoneId.systemDefault()): Boolean {
        val d1 = Instant.ofEpochMilli(ms1).atZone(zoneId).toLocalDate()
        val d2 = Instant.ofEpochMilli(ms2).atZone(zoneId).toLocalDate()
        return d1 == d2
    }
}

sealed interface GalleryRow {
    val key: String

    data class Header(override val key: String, val epochMs: Long) : GalleryRow
    data class Photo(val item: MediaItem) : GalleryRow {
        override val key: String = "media-${item.id}"
    }
}
