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
import android.icu.text.RelativeDateTimeFormatter
import android.text.format.DateUtils
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import java.text.NumberFormat
import java.util.Calendar
import java.util.Locale

internal sealed interface LogItem {
    class Header(val text: String) : LogItem
    // An error shows in the block of the errors and its restriction under its day, so the key has the block
    class Row(val entry: Entry, val first: Boolean, val last: Boolean, val error: Boolean) : LogItem
}

// A day of the last week: how many hooks restricted last on it, as the log keeps the last restriction of each hook only
internal class LogDay(
    val start: Long,
    val title: String, // Today, Yesterday or the weekday
    val weekday: String, // Abbreviated
    val date: String,
    val count: Int,
    val description: String // For screen readers
)

internal class ScreenData(
    val items: List<LogItem>,
    val week: List<LogDay>, // Today last
    val day: LogDay?, // The one shown, null for all
    val errorsText: String,
    val hasErrors: Boolean,
    val compactSummary: String,
    val emptyText: Int
)

// The day relative to today and the time with the 24-hour setting
internal fun dayTime(context: Context, time: Long): String {
    val day = DateUtils.getRelativeTimeSpanString(
        time,
        System.currentTimeMillis(),
        DateUtils.DAY_IN_MILLIS,
        DateUtils.FORMAT_ABBREV_ALL
    ).toString()
    val clock = DateUtils.formatDateTime(context, time, DateUtils.FORMAT_SHOW_TIME)
    return RelativeDateTimeFormatter.getInstance(Locale.getDefault()).combineDateAndTime(day, clock)
}

internal fun matches(context: Context, entry: Entry, query: Ui.Query?): Boolean =
    query == null || entry.matches(context, query)

// The entries by day of the last week, today last; older ones are left out
private fun byDay(entries: List<Entry>, today: Long): IntArray {
    val days = IntArray(7)
    val starts = LongArray(days.size) { addDays(today, it + 1 - days.size) }
    for (entry in entries)
        for (i in days.indices.reversed())
            if (entry.time >= starts[i]) {
                days[i]++
                break
            }
    return days
}

// The start of a day some days later or earlier, also across a change of the clock
private fun addDays(day: Long, days: Int): Long {
    val calendar = Calendar.getInstance()
    calendar.timeInMillis = day
    calendar.add(Calendar.DAY_OF_MONTH, days)
    return calendar.timeInMillis
}

internal fun buildScreenData(
    context: Context,
    entries: List<Entry>,
    errors: List<Entry>,
    errorsOnly: Boolean,
    selected: Long?,
    queryText: String
): ScreenData {
    val today = Ui.startOfDay(System.currentTimeMillis())
    val yesterday = Ui.startOfDay(today - 1)
    val q = queryText.trim()
    val query = if (q.isEmpty()) null else Ui.Query(q)
    val matching = entries.filter { matches(context, it, query) }
    val nf = NumberFormat.getIntegerInstance()
    val counts = byDay(matching, today)
    val calendar = Calendar.getInstance()
    val week = counts.mapIndexed { i, count ->
        val start = addDays(today, i + 1 - counts.size)
        calendar.timeInMillis = start
        val title = when (start) {
            today -> context.getString(R.string.title_today)
            yesterday -> context.getString(R.string.title_yesterday)
            else -> DateUtils.formatDateTime(context, start, DateUtils.FORMAT_SHOW_WEEKDAY)
        }
        LogDay(
            start = start,
            title = title,
            weekday = DateUtils.formatDateTime(
                context, start, DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY
            ),
            date = nf.format(calendar.get(Calendar.DAY_OF_MONTH)),
            count = count,
            description = context.getString(R.string.title_bar, title, nf.format(count))
        )
    }
    // A day chosen more than a week ago is not in the row anymore, where it could be switched off
    val day = week.firstOrNull { it.start == selected }
    val shown = if (day == null) matching
    else matching.filter { it.time >= day.start && it.time < addDays(day.start, 1) }

    val errorsText = context.resources.getQuantityString(
        R.plurals.title_stat_errors_count,
        errors.size,
        errors.size
    )
    val compactSummary = when {
        errorsOnly -> errorsText
        day != null -> context.getString(R.string.title_count, day.title, day.count)
        else -> context.getString(
            R.string.title_pair,
            context.resources.getQuantityString(R.plurals.title_compact_all, shown.size, shown.size),
            errorsText
        )
    }

    // Items are entries under the headers of their days, with the number of entries
    val failed = errors.filter { matches(context, it, query) }
    val items = ArrayList<LogItem>()
    fun addBlock(header: String?, list: List<Entry>, error: Boolean) {
        if (header != null)
            items.add(LogItem.Header(header))
        list.forEachIndexed { index, entry ->
            items.add(LogItem.Row(entry, index == 0, index == list.lastIndex, error))
        }
    }

    if (errorsOnly || (day == null && failed.isNotEmpty()))
        addBlock(
            if (!errorsOnly)
                context.getString(R.string.title_count, context.getString(R.string.title_stat_errors), failed.size)
            else null,
            failed,
            true
        )
    if (!errorsOnly) {
        val days = LinkedHashMap<String, MutableList<Entry>>()
        // The name of a day is made once for its entries, which follow each other, not for each entry
        var name: String? = null
        var from = 0L
        var until = 0L
        for (entry in shown) {
            if (name == null || entry.time < from || entry.time >= until) {
                from = Ui.startOfDay(entry.time)
                until = addDays(from, 1)
                name = when {
                    entry.time >= today -> context.getString(R.string.title_today)
                    entry.time >= yesterday -> context.getString(R.string.title_yesterday)
                    else -> DateUtils.formatDateTime(
                        context,
                        entry.time,
                        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_ALL
                    )
                }
            }
            days.getOrPut(name!!) { ArrayList() }.add(entry)
        }
        for ((title, list) in days)
            addBlock(context.getString(R.string.title_count, title, list.size), list, false)
    }

    // Nothing logged, or nothing which the filter or the search matches
    val emptyText = when {
        entries.isEmpty() && errors.isEmpty() -> R.string.title_log_empty
        errorsOnly && q.isEmpty() -> R.string.title_log_no_errors
        q.isEmpty() -> R.string.title_filter_empty
        else -> R.string.title_no_matches
    }

    return ScreenData(
        items = items,
        week = week,
        day = day,
        errorsText = errorsText,
        hasErrors = errors.isNotEmpty(),
        compactSummary = compactSummary,
        emptyText = emptyText
    )
}
