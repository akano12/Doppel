/*
    This file is part of Doppel.

    Doppel is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    (at your option) any later version.

    Doppel is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with Doppel.  If not, see <http://www.gnu.org/licenses/>.

    Copyright 2026 akano12
 */

package eu.faircode.xlua

import android.content.Context
import android.icu.text.TimeZoneNames
import java.text.Collator
import java.util.Locale
import java.util.TimeZone
import kotlin.math.abs

// The time zones the fake value Time zone offers: those of Java, with the city and the country of each in the language of
// the app, by which they are found, see TimeZonePicker
internal object TimeZones {
    const val SETTING = "value.timezone"

    // The areas the names of time zones start with, in the order of R.array.timezone_areas, whose last item is the rest,
    // like Etc/GMT+1 and US/Pacific
    val AREAS = listOf(
        "Africa", "America", "Antarctica", "Arctic", "Asia", "Atlantic", "Australia", "Europe", "Indian", "Pacific"
    )

    // The country is its code (ISO 3166, lowercase like for operators), empty for a time zone of none, like UTC
    class Zone(val id: String, val area: Int, val city: String, val country: String, val countryName: String) {
        // Also as the city is written, like new york
        private val text = Ui.Haystack(id, id.replace('_', ' '), city, countryName)

        fun matches(query: Ui.Query): Boolean = text.has(query)
    }

    // A copy, which a call of getAvailableIDs would make each time
    val ids: List<String> by lazy { TimeZone.getAvailableIDs().asList() }

    @Volatile
    private var zones: Pair<Locale, List<Zone>>? = null

    // The list when it was made for the language before, see load
    fun loaded(locale: Locale): List<Zone>? = zones?.takeIf { it.first == locale }?.second

    // Once for each language; it asks ICU for the names of hundreds of time zones, so not on the main thread
    fun load(context: Context, locale: Locale): List<Zone> {
        loaded(locale)?.let { return it }
        val names = TimeZoneNames.getInstance(locale)
        val list = build(
            ids, locale,
            // Its own names only: for another one, like Europe/Belfast, it has the city of the one it stands for
            { id -> if (android.icu.util.TimeZone.getCanonicalID(id) == id) names.getExemplarLocationName(id) else null },
            // An unknown time zone has none, which it throws for
            { id -> runCatching { android.icu.util.TimeZone.getRegion(id) }.getOrNull() },
            { code -> Operators.countryName(context, code, locale) }
        )
        zones = Pair(locale, list)
        return list
    }

    // The time zones by city
    fun build(
        ids: List<String>, locale: Locale, city: (String) -> String?, region: (String) -> String?, country: (String) -> String
    ): List<Zone> {
        val collator = Collator.getInstance(locale)
        return ids.map { id ->
            val area = AREAS.indexOf(id.substringBefore('/'))
            // The region of a time zone of no country is the world, 001
            val code = region(id)?.takeIf { it.matches(Regex("[A-Z]{2}")) }?.lowercase(Locale.ROOT).orEmpty()
            Zone(
                id, if (area < 0) AREAS.size else area, if (area < 0) id else city(id) ?: cityOf(id),
                code, if (code.isEmpty()) "" else country(code)
            )
        }.sortedWith { a, b -> collator.compare(a.city, b.city).let { if (it == 0) a.id.compareTo(b.id) else it } }
    }

    // The city in the name of a time zone, like "Louisville, Kentucky" of America/Kentucky/Louisville
    private fun cityOf(id: String): String =
        id.split('/').drop(1).asReversed().joinToString(", ").replace('_', ' ').ifEmpty { id }

    // The time zones for what is typed, a city, a country or a name; the cities which start with it come first
    fun find(zones: List<Zone>, typed: String): List<Zone> {
        val text = typed.trim()
        val query = Ui.Query(text)
        return zones.filter { it.matches(query) }.sortedByDescending { it.city.startsWith(text, ignoreCase = true) }
    }

    // What a time zone differs from GMT by at a time, like GMT+5:30
    fun offset(id: String, time: Long): String {
        val minutes = TimeZone.getTimeZone(id).getOffset(time) / 60_000
        if (minutes == 0) return "GMT"
        val rest = abs(minutes) % 60
        return "GMT" + (if (minutes < 0) "\u2212" else "+") + abs(minutes) / 60 +
                if (rest == 0) "" else ":" + rest.toString().padStart(2, '0')
    }
}
