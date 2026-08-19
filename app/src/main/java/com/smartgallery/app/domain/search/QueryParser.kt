package com.smartgallery.app.domain.search

import com.smartgallery.app.core.model.MediaKind
import com.smartgallery.app.core.model.SearchFilters
import com.smartgallery.app.domain.categories.TaxonomyAssets
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.inject.Inject

data class ParsedQuery(
    val residualText: String,
    val filters: SearchFilters,
    val boostKeys: List<String> = emptyList()
)

class QueryParser @Inject constructor(
    private val assets: TaxonomyAssets,
    private val zoneId: ZoneId = ZoneId.systemDefault()
) {
    fun parse(raw: String, base: SearchFilters = SearchFilters()): ParsedQuery {
        var text = raw.trim()
        var from = base.fromEpochMs
        var to = base.toEpochMs
        var city = base.city
        var documentsOnly = base.documentsOnly
        var peopleOnly = base.peopleOnly
        var kind = base.kind
        var category = base.category

        val today = LocalDate.now(zoneId)

        MONTH_YEAR.find(text)?.let { match ->
            val month = monthNumber(match.groupValues[1])
            val year = match.groupValues[2].toInt()
            if (month != null) {
                val ym = YearMonth.of(year, month)
                from = startOf(ym.atDay(1))
                to = endOf(ym.atEndOfMonth())
                text = text.removeRange(match.range)
            }
        }

        ISO_DATE.find(text)?.let { match ->
            val date = LocalDate.parse(match.value)
            from = startOf(date)
            to = endOf(date)
            text = text.removeRange(match.range)
        }

        YEAR_ONLY.find(text)?.let { match ->
            val year = match.groupValues[1].toInt()
            from = startOf(LocalDate.of(year, 1, 1))
            to = endOf(LocalDate.of(year, 12, 31))
            text = text.removeRange(match.range)
        }

        when {
            containsAny(text, "today", "aujourd'hui", "vandaag", "heute", "今天") -> {
                from = startOf(today)
                to = endOf(today)
                text = stripWords(text, listOf("today", "aujourd'hui", "vandaag", "heute", "今天"))
            }
            containsAny(text, "yesterday", "hier", "gisteren", "gestern", "昨天") -> {
                val day = today.minusDays(1)
                from = startOf(day)
                to = endOf(day)
                text = stripWords(text, listOf("yesterday", "hier", "gisteren", "gestern", "昨天"))
            }
            containsAny(text, "this week", "cette semaine", "deze week", "diese woche", "本周") -> {
                val start = today.minusDays((today.dayOfWeek.value - 1).toLong())
                from = startOf(start)
                to = endOf(today)
                text = stripWords(text, listOf("this week", "cette semaine", "deze week", "diese woche", "本周"))
            }
            containsAny(text, "last week", "la semaine dernière", "vorige week", "letzte woche", "上周") -> {
                val start = today.minusDays((today.dayOfWeek.value - 1).toLong() + 7)
                from = startOf(start)
                to = endOf(start.plusDays(6))
                text = stripWords(text, listOf("last week", "la semaine dernière", "vorige week", "letzte woche", "上周"))
            }
            containsAny(text, "this month", "ce mois", "deze maand", "diesen monat", "本月") -> {
                from = startOf(today.withDayOfMonth(1))
                to = endOf(today)
                text = stripWords(text, listOf("this month", "ce mois", "deze maand", "diesen monat", "本月"))
            }
            containsAny(text, "last summer", "été dernier", "afgelopen zomer", "letzten sommer", "去年夏天") -> {
                val year = if (today.monthValue >= 9) today.year else today.year - 1
                from = startOf(LocalDate.of(year, 6, 1))
                to = endOf(LocalDate.of(year, 8, 31))
                text = stripWords(text, listOf("last summer", "été dernier", "afgelopen zomer", "letzten sommer", "去年夏天"))
            }
        }

        if (containsAny(text, "receipt", "invoice", "document", "reçu", "beleg", "bon", "收据", "文档")) {
            documentsOnly = true
            category = category ?: "documents"
            text = stripWords(
                text,
                listOf("receipt", "invoice", "document", "reçu", "beleg", "bon", "收据", "文档")
            )
        }
        if (containsAny(text, "screenshot", "capture", "截图")) {
            category = "screenshots"
            text = stripWords(text, listOf("screenshot", "screenshots", "capture", "截图"))
        }
        if (containsAny(text, "video", "vidéos", "video's", "视频")) {
            kind = MediaKind.VIDEO
            text = stripWords(text, listOf("video", "videos", "vidéos", "视频"))
        }
        if (containsAny(text, "people", "person", "faces", "personnes", "mensen", "personen", "人物", "人脸")) {
            peopleOnly = true
            text = stripWords(text, listOf("people", "person", "faces", "personnes", "mensen", "personen", "人物", "人脸"))
        }

        IN_CITY.find(text)?.let { match ->
            city = match.groupValues[1].trim()
            text = text.removeRange(match.range)
        }

        val boostKeys = mutableListOf<String>()
        assets.aliases.forEach { (key, aliases) ->
            if (aliases.any { text.contains(it, ignoreCase = true) }) {
                boostKeys.add(key)
                text = stripWords(text, aliases)
            }
        }

        val residual = text.replace(Regex("\\s+"), " ").trim()
        return ParsedQuery(
            residualText = residual,
            filters = base.copy(
                kind = kind,
                fromEpochMs = from,
                toEpochMs = to,
                city = city,
                documentsOnly = documentsOnly,
                peopleOnly = peopleOnly,
                category = category
            ),
            boostKeys = boostKeys
        )
    }

    private fun startOf(date: LocalDate): Long =
        date.atStartOfDay(zoneId).toInstant().toEpochMilli()

    private fun endOf(date: LocalDate): Long =
        date.plusDays(1).atStartOfDay(zoneId).toInstant().toEpochMilli() - 1

    private fun containsAny(text: String, vararg needles: String): Boolean {
        val lower = text.lowercase(Locale.getDefault())
        return needles.any { lower.contains(it.lowercase(Locale.getDefault())) }
    }

    private fun stripWords(text: String, words: List<String>): String {
        var out = text
        for (word in words) {
            out = out.replace(Regex("(?i)\\b${Regex.escape(word)}\\b"), " ")
            out = out.replace(word, " ")
        }
        return out
    }

    private fun monthNumber(raw: String): Int? {
        val key = raw.lowercase(Locale.US)
        return MONTHS[key]
    }

    companion object {
        private val MONTH_YEAR = Regex(
            "(?i)\\b(january|february|march|april|may|june|july|august|september|october|november|december|" +
                "jan|feb|mar|apr|jun|jul|aug|sep|sept|oct|nov|dec|" +
                "janvier|février|mars|avril|mai|juin|juillet|août|septembre|octobre|novembre|décembre|" +
                "januari|februari|maart|april|mei|juni|juli|augustus|september|oktober|" +
                "januar|februar|märz|mai|juni|juli|oktober|dezember)\\s+(20\\d{2})\\b"
        )
        private val ISO_DATE = Regex("\\b(20\\d{2})-(0[1-9]|1[0-2])-(0[1-9]|[12]\\d|3[01])\\b")
        private val YEAR_ONLY = Regex("\\b(20\\d{2})\\b")
        private val IN_CITY = Regex("(?i)\\b(?:in|à|in de|in der|在)\\s+([\\p{L}][\\p{L}\\s-]{1,40})")
        private val MONTHS = mapOf(
            "january" to 1, "jan" to 1, "janvier" to 1, "januari" to 1, "januar" to 1,
            "february" to 2, "feb" to 2, "février" to 2, "februari" to 2, "februar" to 2,
            "march" to 3, "mar" to 3, "mars" to 3, "maart" to 3, "märz" to 3,
            "april" to 4, "apr" to 4, "avril" to 4,
            "may" to 5, "mai" to 5, "mei" to 5,
            "june" to 6, "jun" to 6, "juin" to 6, "juni" to 6,
            "july" to 7, "jul" to 7, "juillet" to 7, "juli" to 7,
            "august" to 8, "aug" to 8, "août" to 8, "augustus" to 8,
            "september" to 9, "sep" to 9, "sept" to 9, "septembre" to 9,
            "october" to 10, "oct" to 10, "octobre" to 10, "oktober" to 10,
            "november" to 11, "nov" to 11, "novembre" to 11,
            "december" to 12, "dec" to 12, "décembre" to 12, "dezember" to 12
        )
    }
}
