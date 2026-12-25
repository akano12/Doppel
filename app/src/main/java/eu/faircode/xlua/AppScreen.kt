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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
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
    class Section(val title: Int, val groups: List<String>) : AppItem("section:$title", "section")
    class Group(val group: String, val first: Boolean, val last: Boolean, val open: Boolean) :
        AppItem("group:$group", "group")

    class Hook(val group: String, val hook: XHook, val first: Boolean, val last: Boolean, val lastOfCard: Boolean) :
        AppItem(hookKey(group, hook.id), "hook")

    object Empty : AppItem("empty", "empty")
}

private fun hookKey(group: String, id: String) = "hook:$group/$id"

// The rows shown: the groups the search finds, a group found by its hooks with these, the hooks of the open groups in
// the order of their names
private fun appItems(context: Context, state: AppState): List<AppItem> {
    val items = ArrayList<AppItem>()
    items.add(AppItem.Overview)
    items.add(AppItem.Options)
    items.add(AppItem.Banners)
    var any = false
    val query = if (state.query.isEmpty()) null else Ui.Query(state.query)
    for ((section, allGroups) in state.sections) {
        val found = allGroups.associateWith { foundHooks(context, state, it, query) }
        val visible = allGroups.filter { group -> found[group]?.isNotEmpty() ?: true }
        if (visible.isEmpty())
            continue
        any = true
        items.add(AppItem.Section(section, allGroups))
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
    onHook: (String, XHook, Boolean) -> Unit,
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
    val items = remember(context, state.sections, state.grouped, state.query, state.expanded, state.toggled) {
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
    val summary = if (lastCall == null) baseSummary else stringResource(
        R.string.title_pair,
        baseSummary,
        stringResource(
            R.string.title_last_call,
            Groups.getTitle(context, lastCall.second),
            Ui.ago(context, lastCall.first)
        )
    )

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
            onLog = onLog,
            onAppInfo = onAppInfo,
            onReport = onReport,
            onLaunch = onLaunch,
            onToggleSearch = {
                if (state.searching)
                    closeSearch()
                else
                    state.searching = true
            }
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
                                onRestrictAll = onRestrictAll
                            )

                            AppItem.Options -> OptionsCard(
                                state = state,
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

                                // Not while it is known to be out of the scope, where no restriction applies
                                if (state.crashed > 0 && app.assignments.isNotEmpty() &&
                                    (state.scopeChecked || !state.scopeVisible)
                                )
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
                                    group = item.group,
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

@Composable
private fun AppBar(
    state: AppState,
    summary: String?,
    focusRequester: FocusRequester,
    onBack: () -> Unit,
    onLog: () -> Unit,
    onAppInfo: () -> Unit,
    onReport: () -> Unit,
    onLaunch: () -> Unit,
    onToggleSearch: () -> Unit
) {
    var menu by remember { mutableStateOf(false) }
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
                modifier = Modifier.weight(1f),
                focusRequester = focusRequester
            )
        else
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
        SearchToggleButton(state.searching, onToggleSearch)
        if (state.launchable)
            IconButton(onClick = onLaunch) {
                Icon(
                    painterResource(R.drawable.ic_open),
                    contentDescription = stringResource(R.string.menu_launch)
                )
            }
        Box {
            IconButton(onClick = { menu = true }) {
                Icon(
                    painterResource(R.drawable.ic_more),
                    contentDescription = stringResource(R.string.title_more)
                )
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.menu_view_log)) },
                    onClick = {
                        menu = false
                        onLog()
                    }
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.menu_app_info)) },
                    onClick = {
                        menu = false
                        onAppInfo()
                    }
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.title_problem_report)) },
                    onClick = {
                        menu = false
                        onReport()
                    }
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
    onRestrictAll: () -> Unit
) {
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
        Column(Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 6.dp)) {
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
            }

            HorizontalDivider(
                Modifier.padding(top = 14.dp),
                color = MaterialTheme.colorScheme.outlineVariant
            )

            // The share of the groups restricted and the last call, with a dash when not all hooks are
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 64.dp)
                    .triStateToggleable(
                        state = toggleState(restricted > 0, restricted > 0 && !complete),
                        role = Role.Switch,
                        onClick = onRestrictAll
                    ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxSize(),
                        strokeWidth = 5.dp,
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    )
                    Text(
                        NumberFormat.getIntegerInstance().format(restricted),
                        style = MaterialTheme.typography.labelMedium.copy(
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    )
                }
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    Text(
                        stringResource(R.string.title_restrict_all_groups),
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        summary,
                        Modifier.padding(top = 2.dp),
                        style = MaterialTheme.typography.bodySmall.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    )
                }
                AppSwitch(
                    checked = restricted > 0,
                    partial = restricted > 0 && !complete,
                    modifier = Modifier.padding(start = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun OptionsCard(
    state: AppState,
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
            // libxposed service is connected, not for system server or Doppel itself, see Scope and refreshScope
            if (state.scopeVisible)
                CheckRow(
                    title = stringResource(R.string.title_scope),
                    subtitle = stringResource(R.string.title_scope_hint),
                    checked = state.scopeChecked,
                    onChange = onScope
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

            if (state.hasValues) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                val values = if (state.values == 0)
                    stringResource(R.string.title_values_none)
                else
                    pluralStringResource(R.plurals.title_values_own, state.values, state.values)
                OptionRow(
                    title = stringResource(R.string.title_values_app),
                    subtitle = values,
                    modifier = Modifier.clickable(onClick = onValues)
                ) {
                    Icon(
                        painterResource(R.drawable.ic_chevron_right),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.outline
                    )
                }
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
    enabled: Boolean = true
) {
    OptionRow(
        title = title,
        subtitle = subtitle,
        modifier = Modifier.toggleable(
            value = checked,
            enabled = enabled,
            role = Role.Checkbox,
            onValueChange = onChange
        )
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = null,
            modifier = Modifier.minimumInteractiveComponentSize(),
            enabled = enabled
        )
    }
}

@Composable
private fun OptionRow(
    title: String,
    subtitle: String,
    modifier: Modifier,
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
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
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
