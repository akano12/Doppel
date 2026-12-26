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
import android.text.format.DateUtils

// What the apps last asked for on a day, the last first, with the hooks which failed before those which restricted
internal class LogDay(val start: Long) {
    val failed = ArrayList<Entry>()
    val restricted = ArrayList<Entry>()
}

internal sealed class LogItem(val key: String, val type: String) {
    class Day(val start: Long) : LogItem("day:$start", "day")

    // A hook which restricted and failed is there twice, so the key has which one it is
    class Row(val entry: Entry, val first: Boolean, val last: Boolean) :
        LogItem((if (entry.exception == null) "hook:" else "failed:") + entryKey(entry), "row")
}

internal fun entryKey(entry: Entry): String =
    entry.app.packageName + "/" + entry.app.uid + "/" + entry.hook

// The service keeps the last use of each hook only, so a day has the hooks which were not used again later
internal fun logOf(entries: List<Entry>, errors: List<Entry>): List<LogDay> {
    val days = ArrayList<LogDay>()
    for (entry in (errors + entries).sortedByDescending { it.time }) {
        // The start of a day is made once for its entries, which follow each other, not for each entry
        if (days.isEmpty() || entry.time < days.last().start)
            days.add(LogDay(Ui.startOfDay(entry.time)))
        (if (entry.exception == null) days.last().restricted else days.last().failed).add(entry)
    }
    return days
}

internal fun logItems(days: List<LogDay>): List<LogItem> {
    val items = ArrayList<LogItem>()
    for (day in days) {
        items.add(LogItem.Day(day.start))
        val entries = day.failed + day.restricted
        entries.mapIndexedTo(items) { i, entry -> LogItem.Row(entry, i == 0, i == entries.lastIndex) }
    }
    return items
}

// Today, Yesterday or the date
internal fun dayTitle(context: Context, time: Long): String {
    val today = Ui.startOfDay(System.currentTimeMillis())
    return when {
        time >= today -> context.getString(R.string.title_today)
        time >= Ui.startOfDay(today - 1) -> context.getString(R.string.title_yesterday)
        else -> DateUtils.formatDateTime(
            context,
            time,
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_ALL
        )
    }
}
