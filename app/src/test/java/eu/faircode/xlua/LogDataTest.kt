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

import java.util.Calendar
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// The rows of the Activity tab: the hooks of all apps below their days, in the order of time
class LogDataTest {
    private val maps = app("maps", 10100)
    private val chat = app("chat", 10101)

    private fun app(name: String, uid: Int) = XApp().apply {
        packageName = "com.example.$name"
        label = name
        this.uid = uid
        assignments = ArrayList()
    }

    // A time of a day in December 2026
    private fun at(day: Int, hour: Int): Long = Calendar.getInstance().run {
        clear()
        set(2026, Calendar.DECEMBER, day, hour, 0)
        timeInMillis
    }

    private fun entry(app: XApp, group: String?, hook: String, time: Long, error: String? = null) = Entry().apply {
        this.app = app
        this.group = group
        this.hook = hook
        this.time = time
        exception = error
    }

    private fun rows(entries: List<Entry>, errors: List<Entry> = emptyList()) = logItems(logOf(entries, errors)).map { item ->
        when (item) {
            is LogItem.Day -> if (item.start == at(26, 0)) "26" else if (item.start == at(24, 0)) "24" else "?"
            is LogItem.Row -> item.entry.app.label + " " + item.entry.hook
        }
    }

    // Not by app or by kind of data
    @Test fun hooksOfAllAppsInTheOrderOfTime() {
        assertEquals(
            listOf("26", "chat query", "maps location", "chat ssid", "maps last", "24", "maps sensors"),
            rows(
                listOf(
                    entry(chat, "Get.Contacts", "query", at(26, 11)),
                    entry(maps, "Get.Location", "location", at(26, 10)),
                    entry(chat, "Read.Network", "ssid", at(26, 9)),
                    entry(maps, "Get.Location", "last", at(26, 0)),
                    entry(maps, "Get.Sensors", "sensors", at(24, 23))
                )
            )
        )
    }

    // Of their day; also when nothing was restricted that day, else the error would not be seen
    @Test fun failedHooksComeFirst() {
        assertEquals(
            listOf("26", "maps link", "chat mac", "chat query", "24", "maps location"),
            rows(
                listOf(entry(chat, "Get.Contacts", "query", at(26, 11))),
                listOf(
                    entry(chat, "Read.Network", "mac", at(26, 8), "failed"),
                    entry(maps, "Read.Network", "link", at(26, 9), "failed"),
                    entry(maps, "Get.Location", "location", at(24, 9), "failed")
                )
            )
        )
    }

    @Test fun eachDayIsABlock() {
        val items = logItems(
            logOf(
                listOf(
                    entry(maps, "Get.Location", "location", at(26, 10)),
                    entry(chat, "Read.Network", "ssid", at(26, 9)),
                    entry(maps, "Get.Sensors", "sensors", at(24, 23))
                ),
                emptyList()
            )
        )
        assertEquals(
            listOf(true to false, false to true, true to true),
            items.filterIsInstance<LogItem.Row>().map { it.first to it.last }
        )
    }

    // The list crashes when two rows have the same key
    @Test fun hookWhichRestrictedAndFailedHasTwoKeys() {
        val keys = logItems(
            logOf(
                listOf(entry(maps, "Get.Location", "location", at(26, 10))),
                listOf(entry(maps, "Get.Location", "location", at(26, 9), "failed"))
            )
        ).map { it.key }
        assertEquals(3, keys.size)
        assertEquals(keys, keys.distinct())
    }

    @Test fun nothingLogged() {
        assertTrue(rows(emptyList()).isEmpty())
    }
}
