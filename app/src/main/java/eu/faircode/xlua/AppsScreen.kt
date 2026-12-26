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
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.triStateToggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import java.text.NumberFormat

internal sealed interface AppListItem {
    data class Header(val section: AdapterApp.Section, val count: Int, val expanded: Boolean) : AppListItem
    data class App(val row: AdapterApp.Row, val section: AdapterApp.Section, val first: Boolean, val last: Boolean) : AppListItem
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AppsScreen(
    state: AppsState,
    bar: NavBarState,
    hidden: Boolean,
    dispatcher: OnBackPressedDispatcher,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
    onApp: (XApp) -> Unit,
    onLaunch: (XApp) -> Unit,
    onRestrict: (AdapterApp.Row) -> Unit,
    onBulk: () -> Unit
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    val resources = LocalResources.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val focusRequester = remember { FocusRequester() }
    val navSpace = rememberNavSpace()
    val largeText = density.fontScale > 1.3f
    val buttonWidth = rememberRowButtonWidth()
    val showOverview = remember(configuration) { resources.getBoolean(R.bool.show_overview) }

    // The order of the rows, which a letter typed in the search does not change
    val sections = remember(state.rows, state.sort) {
        AdapterApp.bySection(state.rows, state.sort, Groups.collator(), System.currentTimeMillis())
    }
    val items = remember(
        sections, state.filter, state.query,
        state.collapsed.toList(), state.searchClosed
    ) { state.data(sections) }
    val summary = remember(state.rows, state.filter) { state.summary() }
    // Each filter chip counts the apps of its filter, whatever the search
    val counts = remember(state.rows) {
        AdapterApp.Filter.entries.map { filter -> state.rows.count { filter.includes(it.app) } }.toIntArray()
    }

    fun closeSearch() {
        state.query = ""
        state.searchOpen = false
    }

    // Back closes the search first
    BackCallback(dispatcher, state.searchOpen && !hidden) { closeSearch() }

    SearchKeyboard(state.searchOpen, focusRequester)

    LaunchedEffect(state.filter, state.sort, state.query) { bar.show() }

    // The header scrolls away; the compact bar fades in over the last part of it, see AppsCompactBar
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
                contentPadding = PaddingValues(top = 2.dp, bottom = 16.dp + navSpace)
            ) {
                item(key = "header") {
                    AppsHeader(
                        state = state,
                        summary = summary,
                        counts = counts,
                        showOverview = showOverview,
                        focusRequester = focusRequester,
                        alpha = 1f - compactAlpha,
                        onHeight = { height -> if (height != headerHeight) headerHeight = height },
                        onOverview = {
                            (context as? ActivityMain)?.selectTab(R.id.nav_activity)
                        },
                        onToggleSearch = {
                            if (state.searchOpen)
                                closeSearch()
                            else
                                state.searchOpen = true
                        },
                        onBulk = onBulk
                    )
                }
                items(
                    items = items,
                    key = { item ->
                        when (item) {
                            is AppListItem.Header -> "header-${item.section}"
                            is AppListItem.App -> "${item.section}-${item.row.app.packageName}:${item.row.app.uid}"
                        }
                    }
                ) { item ->
                    Box(Modifier.padding(horizontal = 16.dp)) {
                        when (item) {
                            is AppListItem.Header -> SectionHeader(item) {
                                // A section closed while searching is not remembered, like in the Hooks tab
                                if (state.query.isNotBlank())
                                    state.searchClosed = if (item.section in state.searchClosed)
                                        state.searchClosed - item.section
                                    else
                                        state.searchClosed + item.section
                                else
                                    state.toggle(item.section)
                            }

                            is AppListItem.App -> AppRow(
                                item = item,
                                largeText = largeText,
                                buttonWidth = buttonWidth,
                                waiting = item.row.app.packageName in state.waiting && item.row.inScope == false,
                                onApp = onApp,
                                onLaunch = onLaunch,
                                onRestrict = onRestrict
                            )
                        }
                    }
                }
                // Below the header, which it would else be drawn over in a low window, like above a keyboard
                if (state.loaded && !state.loading && state.failure == null && items.isEmpty())
                    item(key = "empty") {
                        EmptyMessage(
                            stringResource(
                                if (state.query.isNotBlank()) R.string.title_no_matches else R.string.title_no_apps
                            ),
                            Modifier.fillMaxWidth()
                        )
                    }
            }
        }

        if (compactAlpha > 0.01f)
            AppsCompactBar(
                state = state,
                summary = summary,
                counts = counts,
                largeText = largeText,
                alpha = compactAlpha,
                onSearch = {
                    // The field of the search is in the header, which takes the focus once it is back in view
                    scope.launch {
                        listState.animateScrollToItem(0)
                        if (!state.searchOpen)
                            state.searchOpen = true
                    }
                },
                onBulk = onBulk
            )

        val failure = state.failure
        if (state.loading)
            Loading(Modifier.align(Alignment.Center))
        else if (failure != null)
            LoadFailed(failure, onRetry, Modifier.align(Alignment.Center))
    }
}

@Composable
private fun AppsHeader(
    state: AppsState,
    summary: AdapterApp.Summary,
    counts: IntArray,
    showOverview: Boolean,
    focusRequester: FocusRequester,
    alpha: Float,
    onHeight: (Int) -> Unit,
    onOverview: () -> Unit,
    onToggleSearch: () -> Unit,
    onBulk: () -> Unit
) {
    var sortMenu by remember { mutableStateOf(false) }
    var moreMenu by remember { mutableStateOf(false) }
    // Screen readers tell the order
    val sortDescription = stringResource(R.string.title_sorted_by, stringResource(sortTitle(state.sort)))

    Column(
        Modifier
            .fillMaxWidth()
            .graphicsLayer { this.alpha = alpha }
            .onGloballyPositioned { onHeight(it.size.height) }
    ) {
        // The title at the height of the title of the Activity tab
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(start = if (state.searchOpen) 4.dp else 20.dp, top = 26.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (state.searchOpen) {
                SearchBackButton(onToggleSearch)
                SearchField(
                    query = state.query,
                    hint = stringResource(R.string.title_search_apps),
                    onQueryChange = {
                        state.query = it
                        // Another search opens all sections again
                        state.searchClosed = emptySet()
                    },
                    modifier = Modifier.weight(1f).padding(start = 4.dp),
                    focusRequester = focusRequester
                )
            } else {
                Text(
                    text = stringResource(R.string.nav_apps),
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() },
                    style = MaterialTheme.typography.headlineMedium.copy(color = MaterialTheme.colorScheme.onSurface)
                )
                SearchButton(onToggleSearch)
            }
            Box {
                IconButton(onClick = { moreMenu = true }) {
                    Icon(
                        painterResource(R.drawable.ic_more),
                        contentDescription = stringResource(R.string.title_more)
                    )
                }
                DropdownMenu(expanded = moreMenu, onDismissRequest = { moreMenu = false }) {
                    DropdownMenuItem(
                        text = { Text(stringResource(R.string.menu_bulk)) },
                        onClick = {
                            moreMenu = false
                            onBulk()
                        }
                    )
                }
            }
        }

        // How many apps of the filter are restricted and what there is to look at; opens the Activity tab. The search has
        // its room for the results
        if (state.searchOpen) {
            if (state.query.isEmpty())
                Text(
                    stringResource(R.string.title_search_signs),
                    Modifier.padding(start = 20.dp, top = 8.dp, end = 20.dp, bottom = 4.dp),
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
        } else if (showOverview)
            OverviewCard(if (state.loaded) summary else null, state.filter, onOverview)

        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, top = 4.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                AdapterApp.Filter.entries.forEach { option ->
                    FilterChip(
                        selected = state.filter == option,
                        onClick = { state.updateFilter(option) },
                        label = { Text(filterText(option, state, counts)) },
                        shape = CircleShape,
                        border = null,
                        colors = chipColors()
                    )
                }
            }
            Box {
                IconButton(onClick = { sortMenu = true }) {
                    Icon(painterResource(R.drawable.ic_sort), contentDescription = sortDescription)
                }
                DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                    AdapterApp.Sort.entries.forEach { option ->
                        DropdownMenuItem(
                            text = { Text(stringResource(sortTitle(option))) },
                            onClick = {
                                state.updateSort(option)
                                sortMenu = false
                            },
                            trailingIcon = if (state.sort == option) {
                                { Icon(painterResource(R.drawable.ic_check), contentDescription = null) }
                            } else null
                        )
                    }
                }
            }
        }
    }
}

// Without a summary, until the apps are loaded, the card keeps its place and says nothing
@Composable
private fun OverviewCard(summary: AdapterApp.Summary?, filter: AdapterApp.Filter, onClick: () -> Unit) {
    val restricted = if (summary == null) "" else pluralStringResource(
        overviewTitle(filter), summary.total, summary.restricted, summary.total
    )
    val parts = buildList {
        if (summary != null && summary.review > 0)
            add(pluralStringResource(R.plurals.title_overview_review, summary.review, summary.review))
        if (summary != null && summary.recent > 0)
            add(pluralStringResource(R.plurals.title_overview_recent, summary.recent, summary.recent))
    }
    val meta = when {
        summary == null -> ""
        parts.isEmpty() -> stringResource(R.string.title_overview_none)
        else -> parts.joinToString(" · ")
    }
    val title = stringResource(R.string.title_overview)
    // Screen readers hear what the card opens, as its description
    val described = if (summary == null) title
    else stringResource(R.string.title_described3, title, restricted, meta)
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, top = 10.dp, end = 16.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = described },
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        elevation = CardDefaults.cardElevation(0.dp)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 16.dp, top = 14.dp, end = 12.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(56.dp)
                    .clearAndSetSemantics {},
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator(
                    progress = { (summary?.percent ?: 0) / 100f },
                    modifier = Modifier.fillMaxSize(),
                    strokeWidth = 6.dp
                )
                if (summary != null)
                    Text(
                        NumberFormat.getPercentInstance().format(summary.percent / 100.0),
                        style = MaterialTheme.typography.labelLarge
                    )
            }
            Column(Modifier.weight(1f).padding(start = 14.dp)) {
                Text(restricted, style = MaterialTheme.typography.titleMedium)
                Text(
                    meta,
                    Modifier.padding(top = 2.dp),
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
            }
            Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null)
        }
    }
}

@Composable
private fun SectionHeader(item: AppListItem.Header, onToggle: () -> Unit) {
    val text = stringResource(
        R.string.title_count,
        stringResource(sectionTitle(item.section)),
        item.count
    )
    val action = stringResource(if (item.expanded) R.string.title_collapse else R.string.title_expand)
    val described = stringResource(R.string.title_described, text, action)
    // Turning the arrow when the section is toggled, not when the header is shown
    val rotation by animateFloatAsState(
        targetValue = if (item.expanded) 180f else 0f,
        animationSpec = tween(durationMillis = 200),
        label = "expand"
    )
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(role = Role.Button, onClick = onToggle)
            .semantics(mergeDescendants = true) {
                heading()
                contentDescription = described
            }
            .padding(start = 4.dp, top = 6.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text,
            Modifier.weight(1f),
            style = MaterialTheme.typography.titleSmall.copy(color = themeColor(sectionColor(item.section)))
        )
        Icon(
            painterResource(R.drawable.ic_expand),
            contentDescription = null,
            modifier = Modifier
                .padding(start = 8.dp)
                .size(20.dp)
                .rotate(rotation),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun AppRow(
    item: AppListItem.App,
    largeText: Boolean,
    buttonWidth: Dp,
    waiting: Boolean,
    onApp: (XApp) -> Unit,
    onLaunch: (XApp) -> Unit,
    onRestrict: (AdapterApp.Row) -> Unit
) {
    val row = item.row
    val app = row.app
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    // The apps of a section form one rounded block: failed hooks on the error color, new apps on the warning color
    val (background, metaColor) = when (item.section) {
        AdapterApp.Section.ATTENTION -> MaterialTheme.colorScheme.errorContainer to
                MaterialTheme.colorScheme.onErrorContainer
        AdapterApp.Section.NEW -> themeColor(R.attr.colorWarningContainer) to
                themeColor(R.attr.colorOnWarningContainer)
        else -> scheme.surfaceContainerLowest to scheme.onSurfaceVariant
    }
    val shape = blockShape(item.first, item.last)
    val appName = app.getLabel()
    val review = item.section == AdapterApp.Section.ATTENTION || item.section == AdapterApp.Section.NEW
    val summary = when {
        // Until the framework added it to the scope, nothing is restricted
        waiting -> stringResource(R.string.title_scope_waiting)
        review ->
            if (row.error) stringResource(R.string.title_review_error)
            else stringResource(R.string.title_installed_ago, Ui.ago(context, app.installed))
        row.unscoped -> stringResource(R.string.title_nothing_applied)
        item.section == AdapterApp.Section.RECENT ->
            // What was restricted last, else that the app was restricted, and when
            stringResource(
                R.string.title_pair,
                if (row.used > 0 && row.used >= row.assigned) Groups.getTitle(context, row.usedGroup)
                else stringResource(R.string.title_restrictions_added),
                Ui.ago(context, row.getRecent())
            )
        row.restricted == 0 -> stringResource(R.string.title_not_restricted)
        row.used > 0 -> stringResource(
            R.string.title_pair,
            Groups.getTitle(context, row.usedGroup),
            Ui.ago(context, row.used)
        )
        else -> stringResource(R.string.title_no_calls)
    }
    val persistentLabel = stringResource(R.string.badge_persistent)
    val launchLabel = stringResource(R.string.menu_launch)
    val actionText = stringResource(
        if (row.canRestrictAll()) R.string.title_restrict_all_groups else R.string.title_review
    )
    // Screen readers tell which app the button is for
    val actionDescription = stringResource(R.string.title_described, actionText, appName)
    val action: @Composable () -> Unit = {
        if (review)
            Button(
                onClick = { if (row.canRestrictAll()) onRestrict(row) else onApp(app) },
                colors = ButtonDefaults.buttonColors(
                    containerColor = scheme.primary,
                    contentColor = scheme.onPrimary
                ),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
            ) {
                Text(
                    actionText,
                    Modifier.semantics { contentDescription = actionDescription },
                    maxLines = if (largeText) 2 else 1
                )
            }
        else
            RestrictButton(row, buttonWidth) {
                // Restricting all of system server can cause a bootloop, so not with one tap
                if (app.isSystemServer() || row.groups == 0) onApp(app) else onRestrict(row)
            }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(background)
    ) {
        // Between the rows of a section, a shade of their background
        if (!item.first)
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 14.dp),
                color = blockDividerColor(background)
            )
        // The badge of a system app in the top corner, over the row, which is a little higher for it
        val badge = app.persistent || app.system
        Box(
            Modifier
                .fillMaxWidth()
                .combinedClickable(
                    role = Role.Button,
                    onClick = { onApp(app) },
                    onLongClickLabel = launchLabel,
                    onLongClick = { onLaunch(app) }
                )
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 66.dp)
                    .padding(
                        start = 16.dp,
                        top = if (badge) 18.dp else 4.dp,
                        // The button has a space of its own around it
                        end = if (review || largeText) 14.dp else 6.dp,
                        bottom = 4.dp
                    ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AppIcon(app.packageName, app.icon, 42.dp)
                Column(Modifier.weight(1f).padding(start = 12.dp, top = 7.dp, bottom = 7.dp)) {
                    Text(
                        appName,
                        style = MaterialTheme.typography.titleMedium.copy(color = scheme.onSurface),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        summary,
                        Modifier.padding(top = 2.dp),
                        style = MaterialTheme.typography.bodySmall.copy(color = metaColor),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    // Below the name with a large font, which it would leave a few letters a line beside it
                    if (largeText)
                        action()
                }
                if (!largeText) {
                    Spacer(Modifier.width(if (review) 10.dp else 2.dp))
                    action()
                }
            }
            // Persistent apps are system apps, so one badge
            if (app.persistent)
                CornerBadge(
                    persistentLabel,
                    Modifier.align(Alignment.TopEnd),
                    stringResource(
                        R.string.title_described,
                        persistentLabel,
                        stringResource(R.string.title_apply_reboot)
                    )
                )
            else if (app.system)
                CornerBadge(stringResource(R.string.title_filter_system), Modifier.align(Alignment.TopEnd))
        }
        if (item.last)
            Spacer(Modifier.height(2.dp))
    }
}

// A label of an app in the top corner of its row, like a clip: flush with the corner, rounded toward the row; the corner
// of the first row of a section is cut by the shape of the row
@Composable
private fun CornerBadge(text: String, modifier: Modifier, description: String? = null) {
    Text(
        text,
        modifier
            .clip(RoundedCornerShape(bottomStart = 10.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .then(
                if (description == null) Modifier
                else Modifier.clearAndSetSemantics { contentDescription = description }
            )
            .padding(start = 10.dp, top = 2.dp, end = 12.dp, bottom = 3.dp),
        style = MaterialTheme.typography.labelSmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
        maxLines = 1
    )
}

@Composable
private fun rowButtonStyle() = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium)

// The width of the longest word below the button, the same in all rows, so they line up in each language
@Composable
private fun rememberRowButtonWidth(): Dp {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val style = rowButtonStyle()
    val restrict = stringResource(R.string.title_restrict)
    val unscoped = stringResource(R.string.title_not_in_scope)
    return remember(restrict, unscoped, style, density) {
        val longest = listOf(restrict, unscoped, "88/88").maxOf { measurer.measure(it, style, maxLines = 1).size.width }
        with(density) { longest.toDp() + 10.dp }.coerceAtLeast(56.dp)
    }
}

// How much of the app is restricted: a shield in a pill with a word below it. The colors tell about the scope: grey for an
// app outside it, the primary one for an app in it, filled when all groups are restricted, and the warning color for a
// restricted app outside it, for which nothing is applied. What a tap does, see FragmentApps.toggle
@Composable
private fun RestrictButton(row: AdapterApp.Row, width: Dp, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val warning = themeColor(R.attr.colorOnWarningContainer)
    val opensPage = row.app.isSystemServer() || row.groups == 0
    val outside = row.restricted == 0 && row.inScope != true
    val (background, foreground, outline) = when {
        row.unscoped -> Triple(themeColor(R.attr.colorWarningContainer), warning, warning)
        outside -> Triple(Color.Transparent, scheme.onSurfaceVariant, scheme.outline)
        row.allRestricted() ->
            Triple(scheme.secondaryContainer, scheme.onSecondaryContainer, scheme.secondaryContainer)
        else -> Triple(Color.Transparent, scheme.primary, scheme.primary)
    }
    val word = when {
        row.unscoped -> stringResource(R.string.title_not_in_scope)
        outside && !opensPage -> stringResource(R.string.title_restrict)
        // The digits of the language shown, read so the count follows a change of the language
        else -> String.format(LocalConfiguration.current.locales[0], "%d/%d", row.restricted, row.groups)
    }
    val described = stringResource(
        R.string.title_described,
        when {
            row.unscoped -> stringResource(R.string.title_not_in_scope_hint)
            outside -> stringResource(R.string.title_not_restricted)
            else -> pluralStringResource(R.plurals.title_groups_restricted, row.groups, row.restricted, row.groups)
        },
        row.app.getLabel()
    )
    Column(
        Modifier
            .clip(RoundedCornerShape(12.dp))
            .then(
                if (opensPage || row.inScope == false) Modifier.clickable(
                    role = Role.Button,
                    onClickLabel = stringResource(
                        if (opensPage) R.string.title_sheet_more else R.string.title_add_to_scope
                    ),
                    onClick = onClick
                )
                else Modifier.triStateToggleable(
                    state = when {
                        row.restricted == 0 -> ToggleableState.Off
                        row.allRestricted() -> ToggleableState.On
                        else -> ToggleableState.Indeterminate
                    },
                    role = Role.Checkbox,
                    onClick = onClick
                )
            )
            .semantics { contentDescription = described }
            .width(width)
            .heightIn(min = 52.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            Modifier
                .size(44.dp, 26.dp)
                .clip(CircleShape)
                .background(background)
                .border(1.dp, outline, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painterResource(R.drawable.ic_shield),
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = foreground
            )
        }
        Text(
            word,
            Modifier.padding(top = 3.dp).clearAndSetSemantics {},
            style = rowButtonStyle().copy(
                color = if (row.unscoped || !row.allRestricted()) foreground else scheme.onSurface
            ),
            maxLines = 1,
            softWrap = false
        )
    }
}

@Composable
private fun AppsCompactBar(
    state: AppsState,
    summary: AdapterApp.Summary,
    counts: IntArray,
    largeText: Boolean,
    alpha: Float,
    onSearch: () -> Unit,
    onBulk: () -> Unit
) {
    var filterMenu by remember { mutableStateOf(false) }
    var moreMenu by remember { mutableStateOf(false) }
    val filterText = filterText(state.filter, state, counts)
    val subtitle = if (state.loaded)
        stringResource(
            R.string.title_pair,
            stringResource(R.string.title_compact_apps, summary.restricted, summary.total),
            filterText
        )
    else
        filterText
    CompactBar(alpha = alpha) {
        // A small form of the overview, before the title
        Box(
            Modifier
                .size(32.dp)
                .clearAndSetSemantics {},
            contentAlignment = Alignment.Center
        ) {
            CircularProgressIndicator(
                progress = { summary.percent / 100f },
                modifier = Modifier.fillMaxSize(),
                strokeWidth = 4.dp,
                color = MaterialTheme.colorScheme.primary,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
            )
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                stringResource(R.string.nav_apps),
                style = MaterialTheme.typography.titleLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            // With large text both lines do not fit in the fixed height of the bar
            if (!largeText)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
        }
        Box {
            IconButton(onClick = { filterMenu = true }) {
                Icon(
                    painterResource(R.drawable.ic_filter),
                    contentDescription = stringResource(R.string.title_filter_by, filterText)
                )
            }
            DropdownMenu(expanded = filterMenu, onDismissRequest = { filterMenu = false }) {
                AdapterApp.Filter.entries.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(filterText(option, state, counts)) },
                        onClick = {
                            filterMenu = false
                            state.updateFilter(option)
                        },
                        trailingIcon = if (state.filter == option) {
                            { Icon(painterResource(R.drawable.ic_check), contentDescription = null) }
                        } else null
                    )
                }
            }
        }
        IconButton(onClick = onSearch) {
            Icon(
                painterResource(R.drawable.ic_search),
                contentDescription = stringResource(R.string.menu_search)
            )
        }
        Box {
            IconButton(onClick = { moreMenu = true }) {
                Icon(
                    painterResource(R.drawable.ic_more),
                    contentDescription = stringResource(R.string.title_more)
                )
            }
            DropdownMenu(expanded = moreMenu, onDismissRequest = { moreMenu = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.menu_bulk)) },
                    onClick = {
                        moreMenu = false
                        onBulk()
                    }
                )
            }
        }
    }
}

// A filter with how many apps it has, once they are loaded
@Composable
private fun filterText(value: AdapterApp.Filter, state: AppsState, counts: IntArray): String {
    val title = stringResource(filterTitle(value))
    return if (state.loaded) stringResource(R.string.title_count, title, counts[value.ordinal]) else title
}

private fun filterTitle(value: AdapterApp.Filter) = when (value) {
    AdapterApp.Filter.USER -> R.string.title_filter_user
    AdapterApp.Filter.SYSTEM -> R.string.title_filter_system
    AdapterApp.Filter.ALL -> R.string.title_all
}

private fun sortTitle(value: AdapterApp.Sort) = when (value) {
    AdapterApp.Sort.NAME -> R.string.sort_name
    AdapterApp.Sort.RECENT -> R.string.sort_recent
    AdapterApp.Sort.INSTALLED -> R.string.sort_installed
}

private fun overviewTitle(value: AdapterApp.Filter) = when (value) {
    AdapterApp.Filter.USER -> R.plurals.title_overview_user
    AdapterApp.Filter.SYSTEM -> R.plurals.title_overview_system
    AdapterApp.Filter.ALL -> R.plurals.title_overview_all
}

private fun sectionTitle(value: AdapterApp.Section) = when (value) {
    AdapterApp.Section.ATTENTION -> R.string.section_apps_attention
    AdapterApp.Section.NEW -> R.string.section_apps_new
    AdapterApp.Section.RECENT -> R.string.section_apps_recent
    AdapterApp.Section.ALL -> R.string.section_apps_all
}

private fun sectionColor(value: AdapterApp.Section) = when (value) {
    AdapterApp.Section.ATTENTION -> androidx.appcompat.R.attr.colorError
    AdapterApp.Section.NEW -> R.attr.colorWarning
    else -> androidx.appcompat.R.attr.colorPrimary
}
