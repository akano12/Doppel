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

import android.text.format.DateUtils
import androidx.activity.OnBackPressedDispatcher
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch

// The Activity tab: each hook which restricted an app or failed, by day, the last first. One app can be chosen, which the
// page of an app does when it opens the log above it (over), with a way back.
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun LogScreen(
    state: LogState,
    bar: NavBarState?,
    over: Boolean,
    hidden: Boolean,
    dispatcher: OnBackPressedDispatcher,
    onBack: () -> Unit,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
    onOpenApp: (Entry) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val focusRequester = remember { FocusRequester() }
    var choosing by rememberSaveable { mutableStateOf(false) }

    val chosen = state.app
    val query = remember(state.query) { state.query.trim().let { if (it.isEmpty()) null else Ui.Query(it) } }
    val items = remember(state.entries, state.errors, chosen, query) {
        fun shown(list: List<Entry>) = list.filter {
            (chosen == null || it.app.packageName == chosen) && (query == null || it.matches(context, query))
        }
        logItems(logOf(shown(state.entries), shown(state.errors)))
    }

    fun closeSearch() {
        state.updateQuery("")
        state.updateSearchOpen(false)
    }

    // Back closes the search first
    BackCallback(dispatcher, state.queryOpen && !hidden) { closeSearch() }

    SearchKeyboard(state.queryOpen, focusRequester)

    // Another app starts at the top. Not another search: its field is in the list, which would lose letters typed while the
    // list scrolls.
    LaunchedEffect(Unit) {
        snapshotFlow { state.app }.drop(1).collect { listState.scrollToItem(0) }
    }

    LaunchedEffect(state.app, state.query) { bar?.show() }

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
                modifier = Modifier.fillMaxSize().nestedScroll(rememberNavBarScroll(bar, listState)),
                contentPadding = PaddingValues(bottom = 16.dp + if (over) 0.dp else navSpace)
            ) {
                item(key = "header") {
                    LogHeader(
                        state = state,
                        over = over,
                        focusRequester = focusRequester,
                        modifier = Modifier.onGloballyPositioned { headerHeight = it.size.height },
                        onBack = onBack,
                        onToggleSearch = {
                            if (state.queryOpen)
                                closeSearch()
                            else
                                state.updateSearchOpen(true)
                        },
                        onChoose = { choosing = true }
                    )
                }
                // Keyed, so a reload, which makes new rows, keeps those in view where they are
                items(items, key = { it.key }, contentType = { it.type }) { item ->
                    when (item) {
                        is LogItem.Day -> SectionLabel(
                            dayTitle(context, item.start),
                            Modifier
                                .fillMaxWidth()
                                .padding(start = 20.dp, top = 20.dp, end = 20.dp, bottom = 6.dp)
                        )

                        is LogItem.Row -> Box(Modifier.padding(horizontal = 16.dp)) {
                            val key = entryKey(item.entry)
                            LogRow(
                                entry = item.entry,
                                first = item.first,
                                last = item.last,
                                open = state.expanded.contains(key),
                                showApp = chosen == null,
                                onToggle = { state.toggleExpanded(key) },
                                onShowError = { state.updateDetail(key) },
                                onShowValues = { state.updateValues(key) },
                                onOpenApp = { onOpenApp(item.entry) }
                            )
                        }
                    }
                }
                // Below the header, which it would else be drawn over in a low window, like above a keyboard
                if (!state.loading && state.failure == null && items.isEmpty())
                    item(key = "empty") {
                        // Nothing logged, or nothing which the search matches
                        val nothing = query == null || (state.entries.isEmpty() && state.errors.isEmpty())
                        EmptyMessage(
                            stringResource(if (nothing) R.string.title_log_empty else R.string.title_no_matches),
                            Modifier.fillMaxWidth()
                        )
                    }
            }
        }

        if (compactAlpha > 0.01f)
            LogCompactBar(
                state = state,
                over = over,
                alpha = compactAlpha,
                onBack = onBack,
                onSearch = {
                    // The field of the search is in the header, which takes the focus once it is back in view
                    scope.launch {
                        listState.animateScrollToItem(0)
                        if (!state.queryOpen)
                            state.updateSearchOpen(true)
                    }
                },
                onChoose = { choosing = true }
            )

        val failure = state.failure
        if (state.loading)
            Loading(Modifier.align(Alignment.Center))
        else if (failure != null)
            LoadFailed(failure, onRetry, Modifier.align(Alignment.Center))
    }

    if (choosing)
        AppsSheet(state) { choosing = false }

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

@Composable
private fun LogHeader(
    state: LogState,
    over: Boolean,
    focusRequester: FocusRequester,
    modifier: Modifier,
    onBack: () -> Unit,
    onToggleSearch: () -> Unit,
    onChoose: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val chosen = state.app
    Column(modifier.fillMaxWidth()) {
        // The title at the height of the title of the Apps tab
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(start = if (over || state.queryOpen) 4.dp else 20.dp, top = 26.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Back closes the search first, see LogScreen
            if (over)
                BackButton(onBack)
            else if (state.queryOpen)
                SearchBackButton(onToggleSearch)
            if (state.queryOpen)
                SearchField(
                    query = state.query,
                    hint = stringResource(if (chosen == null) R.string.title_search_log else R.string.title_search_log_app),
                    focusRequester = focusRequester,
                    onQueryChange = state::updateQuery,
                    modifier = Modifier.weight(1f).padding(start = if (over) 0.dp else 4.dp, end = 8.dp)
                )
            else {
                Text(
                    text = stringResource(R.string.nav_activity),
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() },
                    style = (if (over) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium)
                        .copy(color = scheme.onSurface),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                SearchButton(onToggleSearch)
                ChooseButton(state, onChoose)
            }
        }

        // Known once the apps are loaded
        if (chosen != null && state.loadedOnce)
            FilterChip(
                selected = true,
                onClick = { state.choose(null) },
                label = { Text(state.label(chosen), maxLines = 1, overflow = TextOverflow.Ellipsis) },
                modifier = Modifier.padding(start = 16.dp, top = 4.dp, end = 16.dp),
                leadingIcon = state.apps[chosen]?.let { app -> { AppIcon(app.packageName, app.icon, 24.dp) } },
                trailingIcon = {
                    Icon(
                        painterResource(R.drawable.ic_close),
                        contentDescription = stringResource(R.string.section_apps_all),
                        modifier = Modifier.size(18.dp)
                    )
                },
                shape = CircleShape
            )
        else if (chosen == null && !over && !state.queryOpen)
            Text(
                text = stringResource(R.string.title_history),
                modifier = Modifier.padding(horizontal = 20.dp),
                style = MaterialTheme.typography.bodyMedium.copy(color = scheme.onSurfaceVariant)
            )
    }
}

@Composable
private fun LogCompactBar(
    state: LogState,
    over: Boolean,
    alpha: Float,
    onBack: () -> Unit,
    onSearch: () -> Unit,
    onChoose: () -> Unit
) {
    CompactBar(alpha = alpha, startPadding = if (over) 4.dp else 20.dp) {
        if (over)
            BackButton(onBack)
        Column(Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.nav_activity),
                style = MaterialTheme.typography.titleLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            // No room for it in a large font
            if (LocalDensity.current.fontScale <= 1.3f)
                Text(
                    text = state.app?.let { state.label(it) } ?: stringResource(R.string.title_history),
                    style = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
        }
        SearchButton(onSearch)
        ChooseButton(state, onChoose)
    }
}

@Composable
private fun BackButton(onBack: () -> Unit) {
    IconButton(onClick = onBack) {
        Icon(painterResource(R.drawable.ic_arrow_back), contentDescription = stringResource(R.string.title_back))
    }
    Spacer(Modifier.width(8.dp))
}

// Screen readers tell the app chosen
@Composable
private fun ChooseButton(state: LogState, onChoose: () -> Unit) {
    val app = state.app
    IconButton(onClick = onChoose) {
        Icon(
            painterResource(R.drawable.ic_filter),
            contentDescription = stringResource(
                R.string.title_filter_by,
                if (app == null) stringResource(R.string.section_apps_all) else state.label(app)
            ),
            tint = if (app == null) LocalContentColor.current else MaterialTheme.colorScheme.primary
        )
    }
}

// The apps which have something in the log, the last active one first, of which one is chosen
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppsSheet(state: LogState, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    val today = remember { Ui.startOfDay(System.currentTimeMillis()) }
    val apps = remember(state.entries, state.errors) {
        (state.errors + state.entries).sortedByDescending { it.time }.distinctBy { it.app.packageName }
    }

    fun choose(packageName: String?) {
        state.choose(packageName)
        scope.launch { sheetState.hide() }.invokeOnCompletion { onDismiss() }
    }

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Text(
            stringResource(R.string.title_log_apps),
            Modifier
                .padding(start = 24.dp, end = 24.dp, bottom = 8.dp)
                .semantics { heading() },
            style = MaterialTheme.typography.titleLarge
        )
        LazyColumn(contentPadding = PaddingValues(bottom = 16.dp)) {
            item {
                ChoiceRow(stringResource(R.string.section_apps_all), null, state.app == null, { choose(null) }) {
                    Box(
                        Modifier
                            .size(36.dp)
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_grid_view),
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            items(apps, key = { it.app.packageName }) { entry ->
                val app = entry.app
                val time = if (entry.time >= today)
                    DateUtils.formatDateTime(context, entry.time, DateUtils.FORMAT_SHOW_TIME)
                else dayTitle(context, entry.time)
                ChoiceRow(app.getLabel(), time, state.app == app.packageName, { choose(app.packageName) }) {
                    AppIcon(app.packageName, app.icon, 36.dp)
                }
            }
        }
    }
}

@Composable
private fun ChoiceRow(name: String, time: String?, selected: Boolean, onClick: () -> Unit, icon: @Composable () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .selectable(selected, role = Role.RadioButton, onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(horizontal = 24.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        icon()
        Text(
            text = name,
            modifier = Modifier.weight(1f),
            style = MaterialTheme.typography.bodyLarge.copy(color = scheme.onSurface),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (time != null)
            Text(time, style = MaterialTheme.typography.bodySmall.copy(color = scheme.onSurfaceVariant))
        if (selected)
            Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = scheme.primary)
    }
}
