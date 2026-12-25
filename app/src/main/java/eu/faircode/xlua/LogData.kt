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

internal class ScreenData(
    val items: List<LogItem>,
    val countText: String,
    val callsLabel: String,
    val stats: String,
    val statsError: Boolean,
    val bars: IntArray,
    val barsDescription: String,
    val axis: List<String?>,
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

// The entries by hour of the day
private fun byHour(entries: List<Entry>): IntArray {
    val hours = IntArray(24)
    val calendar = Calendar.getInstance()
    for (entry in entries) {
        calendar.timeInMillis = entry.time
        hours[calendar.get(Calendar.HOUR_OF_DAY)]++
    }
    return hours
}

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
    only: String?,
    entries: List<Entry>,
    errors: List<Entry>,
    filter: LogFilter,
    queryText: String
): ScreenData {
    val today = Ui.startOfDay(System.currentTimeMillis())
    val yesterday = Ui.startOfDay(today - 1)
    val q = queryText.trim()
    val query = if (q.isEmpty()) null else Ui.Query(q)
    val counted = (if (filter == LogFilter.ERRORS) errors else entries)
        .filter { (filter != LogFilter.TODAY || it.time >= today) && matches(context, it, query) }
    val packages = counted.map { it.app.packageName }.toSet()
    val byHour = filter == LogFilter.TODAY
    val bars = if (byHour) byHour(counted) else byDay(counted, today)
    val count = counted.size
    val nf = NumberFormat.getIntegerInstance()
    val countText = nf.format(count)
    val callsLabel = context.resources.getQuantityString(
        when {
            filter == LogFilter.ERRORS -> R.plurals.title_failed_hooks
            byHour -> R.plurals.title_calls_today
            else -> R.plurals.title_calls_all
        },
        count
    )
    val errorCount = context.resources.getQuantityString(
        R.plurals.title_stat_errors_count,
        errors.size,
        errors.size
    )
    val stats = if (only != null) errorCount else context.getString(
        R.string.title_pair,
        context.resources.getQuantityString(R.plurals.title_stat_apps, packages.size, packages.size),
        errorCount
    )

    // Screen readers get the bars which are not empty, with their hour or day
    var described = context.getString(
        when {
            filter == LogFilter.ERRORS -> R.string.title_errors_by_day
            byHour -> R.string.title_calls_by_hour
            else -> R.string.title_calls_by_day
        }
    )
    for (i in bars.indices)
        if (bars[i] > 0) {
            val at = Calendar.getInstance()
            at.timeInMillis = if (byHour) today else addDays(today, i + 1 - bars.size)
            if (byHour)
                at.set(Calendar.HOUR_OF_DAY, i)
            val label = DateUtils.formatDateTime(
                context,
                at.timeInMillis,
                if (byHour) DateUtils.FORMAT_SHOW_TIME else DateUtils.FORMAT_SHOW_WEEKDAY
            )
            described = context.getString(
                R.string.title_pair,
                described,
                context.getString(R.string.title_bar, label, nf.format(bars[i]))
            )
        }

    // Under the bars: the hours in the digits of the language, or the first and the last day
    val axis = (0..4).map { i ->
        when {
            byHour -> nf.format(i * 6)
            i == 0 -> DateUtils.formatDateTime(
                context,
                addDays(today, 1 - bars.size),
                DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY
            )
            i == 4 -> context.getString(R.string.title_today)
            else -> null
        }
    }

    val compactSummary = context.getString(
        R.string.title_pair,
        if (filter == LogFilter.ERRORS) errorCount else context.getString(
            R.string.title_pair,
            context.resources.getQuantityString(
                if (byHour) R.plurals.title_compact_calls else R.plurals.title_compact_all,
                count,
                count
            ),
            errorCount
        ),
        context.getString(FILTER_TITLES[filter.ordinal])
    )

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

    if (filter == LogFilter.ERRORS || (filter == LogFilter.ALL && failed.isNotEmpty()))
        addBlock(
            if (filter == LogFilter.ALL)
                context.getString(R.string.title_count, context.getString(R.string.title_stat_errors), failed.size)
            else null,
            failed,
            true
        )
    if (filter != LogFilter.ERRORS) {
        val days = LinkedHashMap<String, MutableList<Entry>>()
        // The name of a day is made once for its entries, which follow each other, not for each entry
        var name: String? = null
        var from = 0L
        var until = 0L
        for (entry in counted) {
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
        for ((day, list) in days)
            addBlock(context.getString(R.string.title_count, day, list.size), list, false)
    }

    // Nothing logged, or nothing which the filter or the search matches
    val emptyText = when {
        entries.isEmpty() && errors.isEmpty() -> R.string.title_log_empty
        filter == LogFilter.ERRORS && q.isEmpty() -> R.string.title_log_no_errors
        q.isEmpty() -> R.string.title_filter_empty
        else -> R.string.title_no_matches
    }

    return ScreenData(
        items = items,
        countText = countText,
        callsLabel = callsLabel,
        stats = stats,
        statsError = errors.isNotEmpty(),
        bars = bars,
        barsDescription = described,
        axis = axis,
        compactSummary = compactSummary,
        emptyText = emptyText
    )
}
