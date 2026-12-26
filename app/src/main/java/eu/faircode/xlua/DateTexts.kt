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
import android.icu.text.DateFormatSymbols
import android.icu.text.RelativeDateTimeFormatter
import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalConfiguration
import java.util.Calendar

// The days and times of the automatic backups, on their page and in the Settings tab

// The days of the week in the order of the language, as Calendar.DAY_OF_WEEK
@Composable
internal fun weekDays(): List<Int> {
    val first = Calendar.getInstance(LocalConfiguration.current.locales[0]).firstDayOfWeek
    return List(7) { (first - 1 + it) % 7 + 1 }
}

// The names of the days of the week by Calendar.DAY_OF_WEEK, of the width of DateFormatSymbols
@Composable
internal fun dayNames(width: Int): Array<String> =
    DateFormatSymbols.getInstance(LocalConfiguration.current.locales[0])
        .getWeekdays(DateFormatSymbols.STANDALONE, width)

internal fun timeText(context: Context, minutes: Int): String {
    val cal = Calendar.getInstance()
    cal.set(Calendar.HOUR_OF_DAY, minutes / 60)
    cal.set(Calendar.MINUTE, minutes % 60)
    return DateFormat.getTimeFormat(context).format(cal.time)
}

// The word for today within a sentence
internal fun todayText(context: Context): String =
    relativeFormat(context).format(RelativeDateTimeFormatter.Direction.THIS, RelativeDateTimeFormatter.AbsoluteUnit.DAY)

private fun relativeFormat(context: Context) =
    RelativeDateTimeFormatter.getInstance(context.resources.configuration.locales[0])

// The day and time of the next backup: today by name, since its weekday reads like that of next week
internal fun nextText(context: Context, next: Long): String {
    if (!DateUtils.isToday(next))
        return DateUtils.formatDateTime(
            context, next,
            DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY or DateUtils.FORMAT_SHOW_TIME
        )
    return relativeFormat(context).combineDateAndTime(
        todayText(context), DateUtils.formatDateTime(context, next, DateUtils.FORMAT_SHOW_TIME)
    )
}
