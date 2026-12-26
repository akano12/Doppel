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

import java.io.File
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// What the pages of the time zone and the mobile operator find, and the names of the time zones
class PickerSearchTest {
    private val cities = mapOf("Europe/Kiev" to "Kyiv")
    private val regions = mapOf(
        "Europe/Berlin" to "DE", "Europe/Busingen" to "DE", "Europe/London" to "GB", "GB" to "GB", "Etc/UTC" to "001",
        "America/New_York" to "US", "Arctic/Longyearbyen" to "SJ", "America/Blanc-Sablon" to "CA"
    )
    private val zones = TimeZones.build(
        listOf(
            "America/Blanc-Sablon", "America/Kentucky/Louisville", "America/New_York", "Arctic/Longyearbyen", "Etc/UTC",
            "Europe/Berlin", "Europe/Busingen", "Europe/Kiev", "Europe/London", "GB"
        ),
        Locale.ENGLISH, cities::get, regions::get
    ) { if (it == "de") "Germany" else "Country " + it }

    private fun found(typed: String) = TimeZones.find(zones, typed).map { it.id }

    @Test fun timeZonesByCityCountryAndName() {
        assertEquals(listOf("America/New_York"), found(" new york"))
        assertEquals(listOf("America/New_York"), found("New_York"))
        assertEquals(listOf("Europe/Berlin", "Europe/Busingen"), found("germany"))
        assertEquals(listOf("Europe/Kiev"), found("kyiv"))
        assertEquals(listOf("Europe/Kiev"), found("europe/ki"))
        assertTrue(found("Europe/Foo").isEmpty())
        // The cities which start with it first
        assertEquals(listOf("Europe/London", "Arctic/Longyearbyen", "America/Blanc-Sablon").toSet(), found("lon").toSet())
        assertEquals("America/Blanc-Sablon", found("lon").last())
    }

    @Test fun namesOfTimeZones() {
        val named = zones.associateBy { it.id }
        assertEquals("Louisville, Kentucky", named["America/Kentucky/Louisville"]!!.city)
        // Another name of a time zone, which is not a city, and one of no country
        assertEquals("GB", named["GB"]!!.city)
        assertEquals(TimeZones.AREAS.size, named["GB"]!!.area)
        assertEquals("gb", named["GB"]!!.country)
        assertEquals("", named["Etc/UTC"]!!.country)
        assertEquals("Europe", TimeZones.AREAS[named["Europe/Berlin"]!!.area])
        // By city
        assertEquals(zones.map { it.city }.sorted(), zones.map { it.city })
    }

    // Each area is the start of a name of a time zone, and has its name in each language, as has the rest
    @Test fun areasHaveNames() {
        assertTrue(TimeZones.AREAS.all { area -> TimeZones.ids.any { it.startsWith("$area/") } })
        // Without the arrows of languages written from right to left
        val languages = File("src/main/res").listFiles { file -> File(file, "strings.xml").exists() && file.name != "values-ldrtl" }!!
        assertEquals(8, languages.size)
        for (language in languages) {
            val names = File(language, "strings.xml").readText().substringAfter("<string-array name=\"timezone_areas\">")
                .substringBefore("</string-array>")
            assertEquals(language.name, TimeZones.AREAS.size + 1, names.split("<item>").size - 1)
        }
    }

    @Test fun offsets() {
        val winter = 1_766_620_800_000L // 2025-12-25
        assertEquals("GMT+1", TimeZones.offset("Europe/Berlin", winter))
        assertEquals("GMT+2", TimeZones.offset("Europe/Berlin", winter + 183L * 86_400_000))
        assertEquals("GMT+5:30", TimeZones.offset("Asia/Kolkata", winter))
        assertEquals("GMT\u22123:30", TimeZones.offset("America/St_Johns", winter))
        assertEquals("GMT", TimeZones.offset("UTC", winter))
    }

    @Test fun operatorsByNameAndCodes() {
        val operators = File("src/main/res/raw/operators.tsv").inputStream().use { Operators.read(it) }.operators
        fun codes(typed: String) = Operators.find(operators, typed).map { it.mcc + it.mnc }
        assertEquals(listOf("26201"), codes("telekom.de"))
        assertEquals(listOf("26201"), codes("262 01"))
        assertEquals(codes("262 01"), codes(" 26201 "))
        val names = Operators.find(operators, "vodafone").map { it.name.startsWith("vodafone", ignoreCase = true) }
        assertTrue(names.first() && !names.last())
        assertEquals(names.sortedDescending(), names)
        val german = Operators.of(operators, "de")
        assertTrue(german.isNotEmpty() && german.all { it.country == "de" })
        assertEquals(german.map { it.name.lowercase(Locale.ROOT) }.sorted(), german.map { it.name.lowercase(Locale.ROOT) })
    }
}
