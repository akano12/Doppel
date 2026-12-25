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

import androidx.activity.OnBackPressedDispatcher
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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
                                    open = state.expanded.contains(key),
                                    only = only,
                                    onToggle = { state.toggleExpanded(key) },
                                    onShowError = { state.updateDetail(key) },
                                    onShowValues = { state.updateValues(key) }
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

    val values = state.values
    val restricted = if (values == null) null else state.entries.firstOrNull { entryKey(it) == values }
    if (restricted != null)
        ValueSheet(restricted) { state.updateValues(null) }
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
