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
import androidx.activity.OnBackPressedDispatcher
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.triStateToggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.text.NumberFormat
import kotlin.math.min

// The assignments of an app by hook and by group, which the rows look up, made again when they change (tick); else
// each row of a group of hundreds of hooks would go through the thousands of assignments of an app
internal class AssignmentIndex(app: XApp?, private val grouped: Map<String, List<XHook>>) {
    val byId: Map<String, XAssignment>
    private val byGroup: Map<String, List<XAssignment>>

    init {
        val assignments = app?.assignments ?: emptyList()
        byId = assignments.associateBy { it.id }
        byGroup = assignments.groupBy { it.group }
    }

    fun of(group: String): List<XAssignment> = byGroup[group] ?: emptyList()

    // Whether all hooks of the group are assigned
    fun isComplete(group: String): Boolean = of(group).size >= (grouped[group]?.size ?: 0)

    fun isComplete(groups: Collection<String>): Boolean = groups.all { isComplete(it) }
}

internal data class GroupInfo(val title: String, val description: String, val anchor: Rect)

// The rows of the screen, each an item of a lazy list, so a group of hundreds of hooks lays out the rows in view only:
// the cards of the sections are drawn by their rows, a group with its hooks, the last row with the bottom of the card
internal sealed class AppItem(val key: String, val type: String) {
    object Overview : AppItem("overview", "overview")
    object Options : AppItem("options", "options")
    object Banners : AppItem("banners", "banners")

    // whole when all its groups are shown, not only the ones a search finds
    class Section(val title: Int, val groups: List<String>, val whole: Boolean) : AppItem("section:$title", "section")
    class Group(val group: String, val first: Boolean, val last: Boolean, val open: Boolean) :
        AppItem("group:$group", "group")

    class Hook(val group: String, val hook: XHook, val first: Boolean, val last: Boolean, val lastOfCard: Boolean) :
        AppItem(hookKey(group, hook.id), "hook")

    object Empty : AppItem("empty", "empty")
}

private fun hookKey(group: String, id: String) = "hook:$group/$id"

// The rows shown: the groups the search finds, a group found by its hooks with these, the hooks of the open groups in
// the order of their names. The search takes the place of the cards above the groups, else its results would be below them,
// behind the keyboard
private fun appItems(context: Context, state: AppState): List<AppItem> {
    val items = ArrayList<AppItem>()
    if (!state.searching) {
        items.add(AppItem.Overview)
        items.add(AppItem.Options)
        items.add(AppItem.Banners)
    }
    var any = false
    val query = if (state.query.isEmpty()) null else Ui.Query(state.query)
    for ((section, allGroups) in state.sections) {
        val found = allGroups.associateWith { foundHooks(context, state, it, query) }
        val visible = allGroups.filter { group -> found[group]?.isNotEmpty() ?: true }
        if (visible.isEmpty())
            continue
        any = true
        items.add(AppItem.Section(section, allGroups, query == null))
        visible.forEachIndexed { index, group ->
            val byHooks = found[group]
            // A group the search found by its hooks is open and shows those
            val open = if (byHooks != null) group !in state.toggled else group in state.expanded
            val last = index == visible.lastIndex
            items.add(AppItem.Group(group, index == 0, last, open))
            if (open) {
                val sorted = (byHooks ?: state.grouped[group] ?: emptyList())
                    .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { hook: XHook -> hook.name })
                sorted.forEachIndexed { i, hook ->
                    items.add(AppItem.Hook(group, hook, i == 0, i == sorted.lastIndex, last && i == sorted.lastIndex))
                }
            }
        }
    }
    if (!any)
        items.add(AppItem.Empty)
    return items
}

@Composable
internal fun AppScreen(
    state: AppState,
    dispatcher: OnBackPressedDispatcher,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onLog: () -> Unit,
    onAppInfo: () -> Unit,
    onReport: () -> Unit,
    onLaunch: () -> Unit,
    onValues: () -> Unit,
    onRestrictAll: () -> Unit,
    onSection: (List<String>) -> Unit,
    onToggle: (String) -> Unit,
    onGroup: (String) -> Unit,
    onHook: (XHook, Boolean) -> Unit,
    onScope: (Boolean) -> Unit,
    onForceStop: (Boolean) -> Unit,
    onNotify: (Boolean) -> Unit,
    onForceStopNow: () -> Unit,
    onShowErrors: (String) -> Unit
) {
    val context = LocalContext.current
    val focusRequester = remember { FocusRequester() }
    val listState = rememberLazyListState()
    val tick = state.tick
    var info by remember { mutableStateOf<GroupInfo?>(null) }

    // The bar has the summary of the overview while the overview, the first row, is scrolled out of sight
    val scrolled by remember {
        derivedStateOf { listState.firstVisibleItemIndex > 0 }
    }

    // The rows, made again when what they show changes; not for each change of a switch, which the rows read themselves
    val items = remember(
        context, state.sections, state.grouped, state.searching, state.query, state.expanded, state.toggled
    ) {
        appItems(context, state)
    }
    val currentItems by rememberUpdatedState(items)

    fun closeSearch() {
        state.text = ""
        state.toggled = emptySet()
        state.searching = false
    }

    // Back closes the search first
    BackCallback(dispatcher, state.searching) { closeSearch() }

    // A tap outside the bubble and back close it
    BackCallback(dispatcher, info != null) { info = null }

    SearchKeyboard(state.searching, focusRequester)

    // A hook tapped in the log: its group is expanded, the hook scrolled to the middle and highlighted for a moment;
    // a hook which is not available anymore, like of a disabled collection, shows the screen only
    var revealId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(state.reveal) {
        state.reveal?.let { id ->
            revealId = id
            state.reveal = null
        }
    }
    // The results show from the first one, and the cards again once the search is closed: the list would stay at the row
    // it was at. Not for a hook tapped in the log, which closes the search and is scrolled to
    LaunchedEffect(Unit) {
        snapshotFlow { state.searching to state.query }.drop(1).collect {
            if (revealId == null)
                listState.scrollToItem(0)
        }
    }
    LaunchedEffect(revealId) {
        val id = revealId ?: return@LaunchedEffect
        if (!state.loaded)
            snapshotFlow { state.loaded }.first { it }
        val group = state.grouped.entries.firstOrNull { entry -> entry.value.any { it.id == id } }?.key
        if (group == null) {
            revealId = null
            return@LaunchedEffect
        }
        // A search left open could hide the hook, which would have no row to scroll to
        state.text = ""
        state.searching = false
        state.toggled = emptySet()
        state.expanded = state.expanded + group
        state.tick++

        // The row of the hook, once the rows of the expanded group are made
        val key = hookKey(group, id)
        val index = withTimeoutOrNull(1000) {
            snapshotFlow { currentItems.indexOfFirst { it.key == key } }.first { it >= 0 }
        }
        // The highlight starts with the scroll
        state.highlight = id
        coroutineScope {
            if (index != null)
                launch {
                    // To the row, then the row to the middle of the list, which its height tells once it is laid out
                    listState.animateScrollToItem(index)
                    val row = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }
                    if (row != null) {
                        val viewport = listState.layoutInfo.viewportEndOffset - listState.layoutInfo.viewportStartOffset
                        listState.animateScrollBy((row.offset - (viewport - row.size) / 2).toFloat())
                    }
                }
            delay(2500)
        }
        if (state.highlight == id)
            state.highlight = null
        revealId = null
    }

    val app = state.app
    val groups = state.grouped
    val lookup = remember(tick, app, groups) { AssignmentIndex(app, groups) }
    val restricted = groups.keys.count { lookup.of(it).isNotEmpty() }
    val complete = lookup.isComplete(groups.keys)
    val baseSummary = pluralStringResource(
        R.plurals.title_groups_restricted, groups.size, restricted, groups.size
    )
    val lastCall = remember(tick, groups, app) {
        var last = -1L
        var lastGroup: String? = null
        for (assignment in app?.assignments ?: emptyList()) {
            if (assignment.restricted && assignment.used > last) {
                last = assignment.used
                lastGroup = assignment.group
            }
        }
        if (last > 0 && lastGroup != null)
            last to lastGroup
        else
            null
    }
    val unscoped = restricted > 0 && state.outside
    val summary = if (unscoped)
        stringResource(R.string.title_pair, baseSummary, stringResource(R.string.title_nothing_applied))
    else
        baseSummary

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .windowInsetsPadding(screenInsets())
    ) {
        AppBar(
            state = state,
            summary = if (scrolled) baseSummary else null,
            focusRequester = focusRequester,
            onBack = onBack,
            onReport = onReport,
            onLaunch = onLaunch,
            onSearch = { state.searching = true }
        )

        Box(Modifier.fillMaxSize()) {
            if (state.loaded && app != null)
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)
                ) {
                    items(items, key = { it.key }, contentType = { it.type }) { item ->
                        when (item) {
                            AppItem.Overview -> OverviewCard(
                                state = state,
                                app = app,
                                restricted = restricted,
                                total = groups.size,
                                complete = complete,
                                summary = summary,
                                unscoped = unscoped,
                                onAppInfo = onAppInfo,
                                onRestrictAll = onRestrictAll
                            )

                            AppItem.Options -> OptionsCard(
                                state = state,
                                unscoped = unscoped,
                                lastCall = if (lastCall == null) stringResource(R.string.title_log_empty)
                                else stringResource(
                                    R.string.title_last_call,
                                    Groups.getTitle(context, lastCall.second),
                                    Ui.ago(context, lastCall.first)
                                ),
                                onLog = onLog,
                                onValues = onValues,
                                onScope = onScope,
                                onForceStop = onForceStop,
                                onNotify = onNotify
                            )

                            AppItem.Banners -> Column {
                                if (app.isSystemServer())
                                    Banner(
                                        icon = R.drawable.ic_error,
                                        text = stringResource(R.string.title_bootloop)
                                    )

                                // Also while it is out of the scope, where adding it would crash it
                                if (state.integrity)
                                    Banner(
                                        icon = R.drawable.ic_error,
                                        text = stringResource(R.string.title_integrity_protection)
                                    )

                                if (state.crashed > 0 && app.assignments.isNotEmpty() && !state.outside)
                                    Banner(
                                        icon = R.drawable.ic_error,
                                        text = stringResource(
                                            R.string.title_crashed_restricted, Ui.ago(context, state.crashed)
                                        ),
                                        button = stringResource(R.string.title_report),
                                        onButton = onReport
                                    )

                                // Also once the app is stopped automatically, which the next change does
                                if (state.dirty)
                                    Banner(
                                        icon = R.drawable.ic_restart,
                                        text = stringResource(
                                            if (app.persistent) R.string.title_apply_reboot
                                            else R.string.title_apply_restart,
                                            state.label
                                        ),
                                        button = if (app.persistent) null
                                        else stringResource(R.string.title_force_stop_now),
                                        onButton = onForceStopNow
                                    )
                            }

                            is AppItem.Section -> AppSectionHeader(
                                section = item.title,
                                allGroups = item.groups,
                                whole = item.whole,
                                enabled = !state.outside,
                                lookup = lookup,
                                onSection = onSection
                            )

                            is AppItem.Group -> AppGroupRow(
                                item = item,
                                state = state,
                                lookup = lookup,
                                onToggle = onToggle,
                                onGroup = onGroup,
                                onShowErrors = onShowErrors,
                                onInfo = { info = it }
                            )

                            is AppItem.Hook -> HookPanelRow(item) {
                                AppHookRow(
                                    hook = item.hook,
                                    assignment = lookup.byId[item.hook.id],
                                    state = state,
                                    onHook = onHook
                                )
                            }

                            AppItem.Empty -> EmptyMessage(
                                stringResource(
                                    if (state.query.isEmpty()) R.string.title_no_available_hooks
                                    else R.string.title_no_matches
                                ),
                                Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

            val failure = state.failure
            if (state.loading)
                Loading(Modifier.align(Alignment.Center))
            else if (failure != null)
                LoadFailed(failure, onRetry, Modifier.align(Alignment.Center))
        }
    }

    info?.let { InfoBubble(it) { info = null } }

    state.failed?.let { group ->
        val errors = remember(tick, app, group) {
            (app?.getAssignments(group) ?: emptyList()).mapNotNull { assignment ->
                assignment.exception?.let { assignment.id + "\n\n" + it.trim() }
            }.joinToString("\n\n")
        }
        // None until the app is loaded, after a recreation, and after a load which no longer has them
        if (errors.isNotEmpty())
            ErrorDialog(Groups.getTitle(context, group), errors) { state.failed = null }
    }
}

// The arrow closes the search too, which has the whole width beside it
@Composable
private fun AppBar(
    state: AppState,
    summary: String?,
    focusRequester: FocusRequester,
    onBack: () -> Unit,
    onReport: () -> Unit,
    onLaunch: () -> Unit,
    onSearch: () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack) {
            Icon(
                painterResource(R.drawable.ic_arrow_back),
                contentDescription = stringResource(R.string.title_back)
            )
        }
        if (state.searching)
            SearchField(
                query = state.text,
                hint = stringResource(R.string.title_search_log_app),
                onQueryChange = {
                    state.text = it
                    // Another search opens the groups found by their hooks again
                    state.toggled = emptySet()
                },
                // As far as the cards below it
                modifier = Modifier.weight(1f).padding(end = 12.dp),
                focusRequester = focusRequester
            )
        else {
            Column(
                Modifier
                    .weight(1f)
                    // After the navigation icon, like the title of the toolbar
                    .padding(start = 16.dp, end = 8.dp)
            ) {
                Text(
                    state.label,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                // The summary of the top while it is scrolled away
                if (summary != null)
                    Text(
                        summary,
                        style = MaterialTheme.typography.bodySmall.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
            }
            SearchButton(onSearch)
            if (state.launchable)
                IconButton(onClick = onLaunch) {
                    Icon(
                        painterResource(R.drawable.ic_open),
                        contentDescription = stringResource(R.string.menu_launch)
                    )
                }
            IconButton(onClick = onReport) {
                Icon(
                    painterResource(R.drawable.ic_bug),
                    contentDescription = stringResource(R.string.title_problem_report)
                )
            }
        }
    }
}

@Composable
private fun OverviewCard(
    state: AppState,
    app: XApp,
    restricted: Int,
    total: Int,
    complete: Boolean,
    summary: String,
    unscoped: Boolean,
    onAppInfo: () -> Unit,
    onRestrictAll: () -> Unit
) {
    val warning = themeColor(R.attr.colorWarning)
    val progress by animateFloatAsState(
        targetValue = if (total == 0) 0f else restricted.toFloat() / total,
        animationSpec = tween(),
        label = "restricted"
    )
    Card(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        elevation = CardDefaults.cardElevation(0.dp)
    ) {
        // The touch target of App info is larger than its icon, which ends where the switch below it does
        Column(Modifier.padding(start = 16.dp, top = 16.dp, end = 4.dp, bottom = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(app.packageName, app.icon, 52.dp)
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    SelectionContainer {
                        Text(
                            app.packageName,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = Mono,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        )
                    }
                    // On more lines with a large font, else the version is cut off
                    FlowRow(
                        Modifier.padding(top = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        AppBadge(stringResource(if (app.system) R.string.title_filter_system else R.string.title_filter_user))
                        AppBadge(stringResource(R.string.title_uid, app.uid), code = true)
                        state.version?.let { AppBadge(it, code = true) }
                    }
                }
                IconButton(onClick = onAppInfo) {
                    Icon(
                        painterResource(R.drawable.ic_info),
                        contentDescription = stringResource(R.string.menu_app_info),
                        modifier = Modifier.size(24.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            HorizontalDivider(
                Modifier.padding(top = 14.dp, end = 12.dp),
                color = MaterialTheme.colorScheme.outlineVariant
            )

            // The share of the groups restricted, with a dash when not all hooks are
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(end = 12.dp)
                    .heightIn(min = 64.dp)
                    .triStateToggleable(
                        state = toggleState(restricted > 0, restricted > 0 && !complete),
                        enabled = !state.outside,
                        role = Role.Switch,
                        onClick = onRestrictAll
                    ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(44.dp).dimmed(!state.outside), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxSize(),
                        strokeWidth = 5.dp,
                        color = if (unscoped) warning else MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    )
                    Text(
                        NumberFormat.getIntegerInstance().format(restricted),
                        style = MaterialTheme.typography.labelMedium.copy(
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    )
                }
                Column(Modifier.weight(1f).padding(start = 14.dp).dimmed(!state.outside)) {
                    Text(
                        stringResource(R.string.title_restrict_all_groups),
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        summary,
                        Modifier.padding(top = 2.dp),
                        style = MaterialTheme.typography.bodySmall.copy(
                            color = if (unscoped) warning else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    )
                }
                AppSwitch(
                    checked = restricted > 0,
                    partial = restricted > 0 && !complete,
                    modifier = Modifier.padding(start = 8.dp),
                    enabled = !state.outside
                )
            }
        }
    }
}

@Composable
private fun OptionsCard(
    state: AppState,
    unscoped: Boolean,
    lastCall: String,
    onLog: () -> Unit,
    onValues: () -> Unit,
    onScope: (Boolean) -> Unit,
    onForceStop: (Boolean) -> Unit,
    onNotify: (Boolean) -> Unit
) {
    val app = state.app ?: return
    // The setting changes in the app itself, like its assignments, which tick tells; else the card would be skipped and
    // keep showing the setting of before
    val stops = remember(state.tick, app) { app.stopsAutomatically() }
    Card(
        Modifier
            .fillMaxWidth()
            .padding(top = 12.dp),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        elevation = CardDefaults.cardElevation(0.dp)
    ) {
        Column {
            // Add the app to Doppel's scope without opening the framework; shown when a framework with the
            // libxposed service is connected, not for system server or Doppel itself, see Scope and refreshScope.
            // Outside the scope the row stands out and tells why the switches are off, the only one to add the app with. It
            // has restrictions there like of a restored backup, or after it was removed from the scope
            if (state.scopeVisible)
                CheckRow(
                    title = stringResource(R.string.title_scope),
                    subtitle = stringResource(
                        when {
                            state.asked -> R.string.title_scope_waiting
                            unscoped -> R.string.title_not_in_scope_hint
                            state.outside -> R.string.title_scope_needed
                            else -> R.string.title_scope_hint
                        }
                    ),
                    checked = state.scopeChecked,
                    onChange = onScope,
                    waiting = state.asked,
                    attention = state.outside && !state.asked
                )

            if (state.scopeVisible)
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            CheckRow(
                title = stringResource(R.string.title_force_stop),
                subtitle = stringResource(
                    if (app.persistent) R.string.title_force_stop_persistent else R.string.title_force_stop_hint
                ),
                checked = stops,
                onChange = onForceStop,
                enabled = !app.persistent
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            CheckRow(
                title = stringResource(R.string.title_notify_usage),
                subtitle = stringResource(R.string.title_notify_usage_hint),
                checked = state.notify,
                onChange = onNotify
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            LinkRow(
                title = stringResource(R.string.menu_view_log),
                subtitle = lastCall,
                onClick = onLog
            )

            if (state.hasValues) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                val values = when {
                    state.outside -> stringResource(R.string.title_values_scope)
                    state.values == 0 -> stringResource(R.string.title_values_none)
                    else -> pluralStringResource(R.plurals.title_values_own, state.values, state.values)
                }
                LinkRow(
                    title = stringResource(R.string.title_values_app),
                    subtitle = values,
                    onClick = onValues,
                    enabled = !state.outside
                )
            }
        }
    }
}

// The row toggles, so screen readers get the box with its title and what it does
@Composable
private fun CheckRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    enabled: Boolean = true,
    waiting: Boolean = false,
    attention: Boolean = false
) {
    val primary = MaterialTheme.colorScheme.primary
    val onWarning = themeColor(R.attr.colorOnWarningContainer)
    OptionRow(
        title = title,
        subtitle = subtitle,
        titleColor = if (attention) onWarning else Color.Unspecified,
        subtitleColor = when {
            waiting -> primary
            attention -> onWarning
            else -> MaterialTheme.colorScheme.onSurfaceVariant
        },
        modifier = Modifier
            .then(if (attention) Modifier.background(themeColor(R.attr.colorWarningContainer)) else Modifier)
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Checkbox,
                onValueChange = onChange
            )
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = null,
            modifier = Modifier
                .minimumInteractiveComponentSize()
                .then(if (waiting) Modifier.dashedOutline(primary, DpSize(20.dp, 20.dp), 3.dp) else Modifier),
            enabled = enabled,
            colors = when {
                waiting -> CheckboxDefaults.colors(uncheckedColor = Color.Transparent)
                attention -> CheckboxDefaults.colors(uncheckedColor = themeColor(R.attr.colorWarning))
                else -> CheckboxDefaults.colors()
            }
        )
    }
}

// A row which opens another screen
@Composable
private fun LinkRow(title: String, subtitle: String, onClick: () -> Unit, enabled: Boolean = true) {
    OptionRow(
        title = title,
        subtitle = subtitle,
        modifier = Modifier.dimmed(enabled).clickable(enabled = enabled, onClick = onClick)
    ) {
        Icon(
            painterResource(R.drawable.ic_chevron_right),
            contentDescription = null,
            modifier = Modifier.size(18.dp),
            tint = MaterialTheme.colorScheme.outline
        )
    }
}

@Composable
private fun OptionRow(
    title: String,
    subtitle: String,
    modifier: Modifier,
    titleColor: Color = Color.Unspecified,
    subtitleColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    trailing: @Composable () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .then(modifier)
            .padding(start = 16.dp, top = 8.dp, end = 12.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge.copy(color = titleColor))
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall.copy(color = subtitleColor)
            )
        }
        Box(Modifier.padding(start = 8.dp), contentAlignment = Alignment.Center) {
            trailing()
        }
    }
}

@Composable
private fun Banner(
    icon: Int,
    text: String,
    button: String? = null,
    onButton: (() -> Unit)? = null
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 12.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(themeColor(R.attr.colorWarningContainer))
            .padding(start = 14.dp, top = 10.dp, end = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painterResource(icon),
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = themeColor(R.attr.colorWarning)
        )
        Text(
            text,
            Modifier
                .weight(1f)
                .padding(start = 12.dp, end = if (button == null) 0.dp else 8.dp),
            style = MaterialTheme.typography.bodyMedium.copy(color = themeColor(R.attr.colorOnWarningContainer))
        )
        if (button != null && onButton != null)
            Button(
                onClick = onButton,
                colors = ButtonDefaults.buttonColors(
                    containerColor = themeColor(R.attr.colorWarning),
                    contentColor = themeColor(R.attr.colorWarningContainer)
                )
            ) {
                Text(button)
            }
    }
}

// The hooks of a group which the search finds by their name; null without a search or when it finds the group
// itself, by its title, name or description
internal fun foundHooks(context: Context, state: AppState, group: String, query: Ui.Query?): List<XHook>? {
    val hooks = state.grouped[group] ?: return null
    if (query == null ||
        query.`in`(Groups.getTitle(context, group)) ||
        query.`in`(group) ||
        query.`in`(Groups.getDescription(context, group))
    )
        return null
    return hooks.filter { hook -> state.names.getOrPut(hook) { Ui.Haystack(hook.name) }.has(query) }
}
