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

import android.content.Intent
import android.text.format.DateUtils
import androidx.activity.OnBackPressedDispatcher
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.launch

private fun entryKey(entry: Entry): String =
    entry.app.packageName + "/" + entry.app.uid + "/" + entry.hook

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LogScreen(
    only: String?,
    label: String?,
    state: LogState,
    hidden: Boolean,
    dispatcher: OnBackPressedDispatcher,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onRetry: () -> Unit
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val focusRequester = remember { FocusRequester() }
    val largeText = density.fontScale > 1.3f
    val title = if (only == null) stringResource(R.string.nav_activity) else (label ?: "")

    val data = remember(state.entries, state.errors, state.errorsOnly, state.day, state.query) {
        buildScreenData(context, state.entries, state.errors, state.errorsOnly, state.day, state.query)
    }

    fun closeSearch() {
        state.updateQuery("")
        state.updateSearchOpen(false)
    }

    // Back closes the search first
    BackCallback(dispatcher, state.queryOpen && !hidden) { closeSearch() }

    SearchKeyboard(state.queryOpen, focusRequester)

    // The header scrolls away; the compact bar fades in over the last part of it, see LogCompactBar
    var headerHeight by remember { mutableIntStateOf(0) }
    val compactAlpha by remember {
        derivedStateOf {
            compactHeaderAlpha(
                listState.firstVisibleItemScrollOffset,
                headerHeight,
                pastHeader = listState.firstVisibleItemIndex > 0
            )
        }
    }

    val navSpace = rememberNavSpace()

    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
    ) {
        PullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = onRefresh,
            modifier = Modifier.fillMaxSize()
        ) {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 16.dp + if (only == null) navSpace else 0.dp)
            ) {
                item {
                    LogHeader(
                        only = only,
                        title = title,
                        data = data,
                        state = state,
                        largeText = largeText,
                        focusRequester = focusRequester,
                        onHeaderHeight = { height -> if (height != headerHeight) headerHeight = height },
                        onBack = onBack,
                        onToggleSearch = {
                            if (state.queryOpen)
                                closeSearch()
                            else
                                state.updateSearchOpen(true)
                        }
                    )
                }
                // Keyed, so a reload, which makes new items, keeps the rows in view where they are
                items(
                    data.items.size,
                    key = { index ->
                        when (val item = data.items[index]) {
                            is LogItem.Header -> "h:" + item.text
                            is LogItem.Row -> (if (item.error) "e:" else "d:") + entryKey(item.entry)
                        }
                    },
                    contentType = { index -> if (data.items[index] is LogItem.Header) "header" else "row" }
                ) { index ->
                    when (val item = data.items[index]) {
                        is LogItem.Header -> SectionLabel(
                            item.text,
                            Modifier
                                .fillMaxWidth()
                                .padding(start = 20.dp, top = 20.dp, end = 20.dp, bottom = 6.dp)
                        )

                        is LogItem.Row -> {
                            val key = entryKey(item.entry)
                            Box(Modifier.padding(horizontal = 16.dp)) {
                                LogRow(
                                    entry = item.entry,
                                    first = item.first,
                                    last = item.last,
                                    full = state.expanded.contains(key),
                                    clipped = state.clipped[key] == true,
                                    only = only,
                                    onToggle = { state.toggleExpanded(key) },
                                    onShowError = { state.updateDetail(key) },
                                    onClipped = {
                                        if (state.clipped[key] != true)
                                            state.clipped[key] = true
                                    }
                                )
                            }
                        }
                    }
                }
                // Below the header, which it would else be drawn over in a low window, like above a keyboard
                if (!state.loading && state.failure == null && data.items.isEmpty())
                    item(key = "empty") {
                        EmptyMessage(stringResource(data.emptyText), Modifier.fillMaxWidth())
                    }
            }
        }

        if (compactAlpha > 0.01f) {
            LogCompactBar(
                only = only,
                title = title,
                data = data,
                state = state,
                largeText = largeText,
                alpha = compactAlpha,
                onBack = onBack,
                onSearch = {
                    // The field of the search is in the header, which takes the focus once it is back in view
                    scope.launch {
                        listState.animateScrollToItem(0)
                        if (!state.queryOpen)
                            state.updateSearchOpen(true)
                    }
                }
            )
        }

        val failure = state.failure
        if (state.loading)
            Loading(Modifier.align(Alignment.Center))
        else if (failure != null)
            LoadFailed(failure, onRetry, Modifier.align(Alignment.Center))
    }

    // Shown again after a recreation, which a dialog of the platform would leak its window for; gone with a reload
    // which no longer has the error
    val detail = state.detail
    val failed = if (detail == null) null else state.errors.firstOrNull { entryKey(it) == detail }
    if (failed != null)
        ErrorDialog(failed.hook, failed.exception.orEmpty().trim()) { state.updateDetail(null) }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LogHeader(
    only: String?,
    title: String,
    data: ScreenData,
    state: LogState,
    largeText: Boolean,
    focusRequester: FocusRequester,
    onHeaderHeight: (Int) -> Unit,
    onBack: () -> Unit,
    onToggleSearch: () -> Unit
) {
    // Stays while it is on, also when a reload has no errors anymore, to switch it off
    val showErrors = state.failure == null && (data.hasErrors || state.errorsOnly)
    Column(
        Modifier
            .fillMaxWidth()
            .onGloballyPositioned { onHeaderHeight(it.size.height) }
    ) {
        // The title at the height of the title of the Apps tab; the log of one app has back and the app as the title
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(start = if (only == null) 20.dp else 4.dp, top = 26.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (only != null) {
                IconButton(onClick = onBack) {
                    Icon(
                        painterResource(R.drawable.ic_arrow_back),
                        contentDescription = stringResource(R.string.title_back)
                    )
                }
                Spacer(Modifier.width(8.dp))
            }

            if (state.queryOpen) {
                SearchField(
                    query = state.query,
                    hint = stringResource(if (only == null) R.string.title_search_log else R.string.title_search_log_app),
                    focusRequester = focusRequester,
                    onQueryChange = state::updateQuery,
                    modifier = Modifier.weight(1f)
                )
            } else
                Text(
                    text = title,
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() },
                    style = if (only == null)
                        MaterialTheme.typography.headlineMedium.copy(color = MaterialTheme.colorScheme.onSurface)
                    else
                        MaterialTheme.typography.titleLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )

            if (showErrors && !largeText)
                ErrorsChip(data, state)
            SearchToggleButton(state.queryOpen, onToggleSearch)
        }
        // The title has no room beside it in a large font
        if (showErrors && largeText)
            ErrorsChip(data, state, Modifier.padding(start = 16.dp))

        // Without a log its numbers would say that nothing was restricted
        if (state.failure == null)
            DaysRow(data, state, Modifier.padding(start = 16.dp, top = 10.dp, end = 16.dp, bottom = 8.dp))
    }
}

// How many hooks failed, which shows them only, or everything again
@Composable
private fun ErrorsChip(data: ScreenData, state: LogState, modifier: Modifier = Modifier) {
    FilterChip(
        selected = state.errorsOnly,
        onClick = { if (state.errorsOnly) state.showAll() else state.showErrors() },
        label = { Text(data.errorsText, maxLines = 1) },
        modifier = modifier,
        shape = CircleShape,
        colors = FilterChipDefaults.filterChipColors(
            containerColor = MaterialTheme.colorScheme.errorContainer,
            labelColor = MaterialTheme.colorScheme.onErrorContainer,
            selectedContainerColor = MaterialTheme.colorScheme.error,
            selectedLabelColor = MaterialTheme.colorScheme.onError
        ),
        border = null
    )
}

// The last week, each day with a bar for how much was restricted on it: a day shows its entries only, and all of them when tapped again
@Composable
private fun DaysRow(data: ScreenData, state: LogState, modifier: Modifier) {
    val scheme = MaterialTheme.colorScheme
    val max = data.week.maxOf { it.count }
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        for (day in data.week) {
            val selected = day === data.day
            val content = when {
                selected -> scheme.onPrimary
                day === data.week.last() -> scheme.primary
                else -> scheme.onSurfaceVariant
            }
            Column(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(16.dp))
                    .background(if (selected) scheme.primary else scheme.surfaceContainerLowest)
                    .selectable(selected, role = Role.Button) {
                        if (selected) state.showAll() else state.showDay(day.start)
                    }
                    .clearAndSetSemantics { contentDescription = day.description }
                    .padding(horizontal = 2.dp, vertical = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                DayText(day.weekday, MaterialTheme.typography.labelSmall, content)
                DayText(day.date, MaterialTheme.typography.titleMedium, content)
                Box(Modifier.padding(top = 2.dp).height(20.dp), contentAlignment = Alignment.BottomCenter) {
                    Box(
                        Modifier
                            .size(8.dp, if (day.count == 0) 2.dp else maxOf(4.dp, 20.dp * day.count / max))
                            .background(
                                when {
                                    selected -> scheme.inversePrimary
                                    day.count == 0 -> scheme.surfaceContainerHighest
                                    else -> scheme.primaryContainer
                                },
                                RoundedCornerShape(2.dp)
                            )
                    )
                }
            }
        }
    }
}

// Smaller where a seventh of the width has no room for it, like a weekday in a large font
@Composable
private fun DayText(text: String, style: TextStyle, color: Color) {
    Text(
        text = text,
        style = style.copy(color = color),
        autoSize = TextAutoSize.StepBased(minFontSize = style.fontSize * 0.5f, maxFontSize = style.fontSize),
        maxLines = 1
    )
}

@Composable
private fun Bars(values: IntArray, modifier: Modifier) {
    val none = MaterialTheme.colorScheme.surfaceContainerHigh
    val some = MaterialTheme.colorScheme.primaryContainer
    val most = MaterialTheme.colorScheme.primary
    val rtl = LocalLayoutDirection.current == androidx.compose.ui.unit.LayoutDirection.Rtl
    Canvas(modifier.clearAndSetSemantics {}) {
        if (values.isEmpty())
            return@Canvas
        val max = values.max()
        // Narrow views have narrower gaps, like the bars in the compact bar
        val gap = minOf(3.dp.toPx(), size.width / (values.size * 4f))
        val barWidth = (size.width - gap * (values.size - 1)) / values.size
        val line = 2.dp.toPx()
        val radius = CornerRadius(1.dp.toPx())
        for (i in values.indices) {
            val x = if (rtl) size.width - barWidth - i * (barWidth + gap) else i * (barWidth + gap)
            val height = if (values[i] == 0) line else maxOf(line, size.height * values[i] / max)
            drawRoundRect(
                color = if (values[i] == 0) none else if (values[i] == max) most else some,
                topLeft = androidx.compose.ui.geometry.Offset(x, size.height - height),
                size = androidx.compose.ui.geometry.Size(barWidth, height),
                cornerRadius = radius
            )
        }
    }
}

@Composable
private fun LogCompactBar(
    only: String?,
    title: String,
    data: ScreenData,
    state: LogState,
    largeText: Boolean,
    alpha: Float,
    onBack: () -> Unit,
    onSearch: () -> Unit
) {
    var menu by remember { mutableStateOf(false) }
    // Screen readers tell the filter
    val all = stringResource(R.string.title_all)
    val errors = stringResource(R.string.title_stat_errors)
    val filterDescription = stringResource(
        R.string.title_filter_by,
        if (state.errorsOnly) errors else data.day?.title ?: all
    )
    CompactBar(
        alpha = alpha,
        startPadding = if (only == null) 20.dp else 4.dp
    ) {
        if (only != null) {
            IconButton(onClick = onBack) {
                Icon(
                    painterResource(R.drawable.ic_arrow_back),
                    contentDescription = stringResource(R.string.title_back)
                )
            }
            Spacer(Modifier.width(8.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!largeText)
                Text(
                    text = data.compactSummary,
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
        }
        Bars(
            values = remember(data) { IntArray(data.week.size) { data.week[it].count } },
            modifier = Modifier
                .padding(start = 8.dp)
                .size(64.dp, 24.dp)
        )
        Box {
            IconButton(onClick = { menu = true }) {
                Icon(
                    painterResource(R.drawable.ic_filter),
                    contentDescription = filterDescription
                )
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                @Composable
                fun option(text: String, selected: Boolean, onSelect: () -> Unit) = DropdownMenuItem(
                    text = { Text(text) },
                    onClick = {
                        onSelect()
                        menu = false
                    },
                    trailingIcon = if (selected) {
                        {
                            Icon(
                                painterResource(R.drawable.ic_check),
                                contentDescription = null
                            )
                        }
                    } else null
                )
                option(all, !state.errorsOnly && data.day == null) { state.showAll() }
                // The days which have something to show, the newest first
                data.week.asReversed().filter { it.count > 0 || it === data.day }.forEach { day ->
                    option(day.title, day === data.day) { state.showDay(day.start) }
                }
                option(errors, state.errorsOnly) { state.showErrors() }
            }
        }
        IconButton(onClick = onSearch) {
            Icon(
                painterResource(R.drawable.ic_search),
                contentDescription = stringResource(R.string.menu_search)
            )
        }
    }
}

@Composable
private fun LogRow(
    entry: Entry,
    first: Boolean,
    last: Boolean,
    full: Boolean,
    clipped: Boolean,
    only: String?,
    onToggle: () -> Unit,
    onShowError: () -> Unit,
    onClipped: () -> Unit
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val exception = entry.exception
    val error = exception != null
    val background = if (error) scheme.errorContainer else scheme.surfaceContainerLowest
    val meta = if (error) scheme.onErrorContainer else scheme.onSurfaceVariant
    val shape = blockShape(first, last)
    val onLayout: (TextLayoutResult) -> Unit = { result ->
        if (!error && !full && result.hasVisualOverflow)
            onClipped()
    }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(background)
            .clickable {
                if (exception != null)
                    onShowError()
                else {
                    // The screen of the app with the hook; the log of one app is opened from that screen,
                    // which is shown again instead of another one on top of the log
                    val intent = ActivityApp.getIntent(context, entry.app.packageName, entry.app.uid, entry.hook)
                    if (only != null)
                        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    context.startActivity(intent)
                }
            }
    ) {
        if (!first)
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 14.dp),
                thickness = 1.dp,
                color = blockDividerColor(background)
            )

        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 14.dp, top = 12.dp, end = 14.dp, bottom = 12.dp)
        ) {
            AppIcon(
                packageName = entry.app.packageName,
                icon = entry.app.icon,
                size = 38.dp,
                modifier = Modifier.padding(top = 1.dp)
            )

            Column(
                Modifier
                    .weight(1f)
                    .padding(start = 12.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = entry.app.getLabel(),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.titleMedium.copy(color = scheme.onSurface),
                        maxLines = if (full) Int.MAX_VALUE else 1,
                        overflow = TextOverflow.Ellipsis,
                        onTextLayout = onLayout
                    )
                    if (entry.time > 0) {
                        Text(
                            text = if (error) dayTime(context, entry.time)
                            else DateUtils.formatDateTime(context, entry.time, DateUtils.FORMAT_SHOW_TIME),
                            modifier = Modifier.padding(start = 8.dp),
                            style = MaterialTheme.typography.bodySmall.copy(color = meta)
                        )
                    }
                }

                val group = entry.group?.let { Groups.getTitle(context, it) }
                val what = if (exception != null) {
                    val line = exception.trim().split("\n", limit = 2)[0]
                    stringResource(R.string.title_hook_failed, line)
                } else group ?: entry.hook
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        painterResource(if (error) R.drawable.ic_error else Groups.getIcon(entry.group)),
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = if (error) scheme.error else scheme.primary
                    )
                    Text(
                        text = what,
                        modifier = Modifier.padding(start = 6.dp),
                        style = MaterialTheme.typography.bodyMedium.copy(
                            color = if (error) meta else scheme.onSurface
                        )
                    )
                }

                val values = !error && (entry.oldValue != null || entry.newValue != null)
                val oldValue = entry.oldValue ?: "null"
                val newValue = entry.newValue ?: "null"
                val hook = entry.hook.substringAfter('.', entry.hook)
                if (values && !full)
                    ValueLine(
                        oldValue = oldValue,
                        newValue = newValue,
                        hook = hook,
                        showExpand = clipped,
                        onToggle = onToggle,
                        onLayout = onLayout
                    )
                else {
                    if (values)
                        Column(Modifier.padding(top = 4.dp)) {
                            ValueText(
                                oldValue, true,
                                stringResource(R.string.title_real_value, oldValue)
                            )
                            Spacer(Modifier.height(4.dp))
                            ValuePill(
                                newValue,
                                description = stringResource(R.string.title_fake_value, newValue)
                            )
                        }
                    // The hook on its own line, wrapped when the row is expanded
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 3.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = hook,
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = Mono,
                                color = meta,
                                fontSize = 11.sp
                            ),
                            maxLines = if (full) Int.MAX_VALUE else 1,
                            overflow = TextOverflow.Ellipsis,
                            onTextLayout = onLayout
                        )
                        if (full || clipped)
                            ExpandButton(full = full, onToggle = onToggle)
                    }
                }
            }
        }
    }
}

@Composable
private fun ValueLine(
    oldValue: String,
    newValue: String,
    hook: String,
    showExpand: Boolean,
    onToggle: () -> Unit,
    onLayout: (TextLayoutResult) -> Unit
) {
    // The two values share the room which is left after the arrow and the expand button
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val density = LocalDensity.current
        val measurer = rememberTextMeasurer()
        val oldStyle = monoStrike()
        val newStyle = MaterialTheme.typography.bodySmall.copy(
            fontFamily = Mono,
            color = MaterialTheme.colorScheme.onSecondaryContainer
        )
        val arrowStyle = MaterialTheme.typography.bodySmall.copy(
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        val arrow = stringResource(R.string.title_value_arrow)
        val oldNatural = measurer.measure(
            AnnotatedString(oldValue), oldStyle, maxLines = 1, softWrap = false
        ).size.width
        // The padding of the pill is part of the width which its text needs
        val newNatural = measurer.measure(
            AnnotatedString(newValue), newStyle, maxLines = 1, softWrap = false
        ).size.width + with(density) { 14.dp.roundToPx() }
        // The arrow is reserved with its margins, the button also while it is hidden
        val arrowWidth = measurer.measure(
            AnnotatedString(arrow), arrowStyle, maxLines = 1, softWrap = false
        ).size.width + with(density) { 12.dp.roundToPx() }
        val room = with(density) { maxWidth.roundToPx() } - arrowWidth -
                with(density) { 48.dp.roundToPx() }
        val caps = share(room, oldNatural, newNatural)
        val oldCap = if (caps[0] == Int.MAX_VALUE) Dp.Unspecified
        else with(density) { caps[0].toDp() }
        val newCap = if (caps[1] == Int.MAX_VALUE) Dp.Unspecified
        else with(density) { caps[1].toDp() }
        val real = stringResource(R.string.title_real_value, oldValue)
        val fake = stringResource(R.string.title_fake_value, newValue)
        Row(
            Modifier
                .fillMaxWidth()
                .padding(top = 3.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = oldValue,
                modifier = Modifier
                    .widthIn(max = oldCap)
                    .semantics { contentDescription = real },
                style = oldStyle,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                onTextLayout = onLayout
            )
            Text(
                text = arrow,
                modifier = Modifier
                    .padding(horizontal = 6.dp)
                    .clearAndSetSemantics {},
                style = arrowStyle
            )
            ValuePill(
                newValue,
                modifier = Modifier.widthIn(max = newCap),
                onLayout = onLayout,
                description = fake
            )
            Text(
                text = hook,
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 6.dp),
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = Mono,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 11.sp
                ),
                maxLines = 1,
                overflow = TextOverflow.MiddleEllipsis,
                onTextLayout = onLayout
            )
            if (showExpand)
                ExpandButton(full = false, onToggle = onToggle)
        }
    }
}

// Each value gets what it needs, or half of the room when both need more
internal fun share(room: Int, old: Int, new: Int): IntArray {
    val space = room.coerceAtLeast(0)
    if (old + new <= space)
        return intArrayOf(Int.MAX_VALUE, Int.MAX_VALUE)
    val half = space / 2
    if (old <= half)
        return intArrayOf(old, space - old)
    if (new <= half)
        return intArrayOf(space - new, new)
    return intArrayOf(half, space - half)
}

@Composable
private fun monoStrike() = MaterialTheme.typography.bodySmall.copy(
    fontFamily = Mono,
    // Without it an ellipsis cuts off the start of a value in Arabic
    textDirection = TextDirection.Content,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    textDecoration = TextDecoration.LineThrough
)

@Composable
private fun ValueText(value: String, struck: Boolean, description: String? = null) {
    Text(
        text = value,
        modifier = if (description == null) Modifier
        else Modifier.semantics { contentDescription = description },
        style = if (struck) monoStrike()
        else MaterialTheme.typography.bodySmall.copy(
            fontFamily = Mono,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    )
}

@Composable
private fun ValuePill(
    value: String,
    modifier: Modifier = Modifier,
    onLayout: ((TextLayoutResult) -> Unit)? = null,
    description: String? = null
) {
    Text(
        text = value,
        modifier = modifier
            .semantics { if (description != null) contentDescription = description }
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .padding(horizontal = 7.dp, vertical = 1.dp),
        style = MaterialTheme.typography.bodySmall.copy(
            fontFamily = Mono,
            textDirection = TextDirection.Content,
            color = MaterialTheme.colorScheme.onSecondaryContainer
        ),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
        onTextLayout = onLayout ?: {}
    )
}

@Composable
private fun ExpandButton(full: Boolean, onToggle: () -> Unit) {
    IconButton(
        onClick = onToggle,
        modifier = Modifier.size(48.dp)
    ) {
        Box(
            Modifier
                .size(22.dp)
                .background(MaterialTheme.colorScheme.secondaryContainer, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painterResource(R.drawable.ic_expand),
                contentDescription = stringResource(
                    if (full) R.string.title_hide_values else R.string.title_show_values
                ),
                modifier = Modifier
                    .size(16.dp)
                    .rotate(if (full) 180f else 0f),
                tint = MaterialTheme.colorScheme.onSecondaryContainer
            )
        }
    }
}
