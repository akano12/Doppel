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
import android.view.View
import androidx.activity.OnBackPressedDispatcher
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.disabled
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.edit
import kotlinx.coroutines.launch
import java.util.IdentityHashMap

private enum class HookFilter(@StringRes val title: Int) {
    ALL(R.string.title_all),
    CUSTOM(R.string.title_hook_custom),
    DISABLED(R.string.title_hook_disabled),
    UNAVAILABLE(R.string.title_hook_unavailable);

    fun matches(hook: XHook): Boolean = when (this) {
        ALL -> true
        CUSTOM -> !hook.isBuiltin
        DISABLED -> !hook.isEnabled
        UNAVAILABLE -> !hook.isForThisSdk
    }
}

private data class HookGroup(
    val key: String,
    val title: String,
    val icon: Int,
    val hooks: List<XHook>
)

// Where a hook applies, like android.os.Build#SERIAL or android.telephony.TelephonyManager.getImei(int)
private fun hookTarget(hook: XHook): String {
    val sb = StringBuilder(hook.className)
    val method = hook.methodName
    if (method != null && method.startsWith("#"))
        return sb.append(method).toString()
    sb.append('.').append(method ?: "<init>").append('(')
    val params = hook.parameterTypes
    for (i in params.indices) {
        if (i > 0)
            sb.append(", ")
        sb.append(params[i].substring(params[i].lastIndexOf('.') + 1))
    }
    return sb.append(')').toString()
}

// The counts of the summary and of the filters, in the order of the filters
private class HookStats(hooks: List<XHook>) {
    val builtin = hooks.count { it.isBuiltin }
    val custom = hooks.size - builtin
    val groups = hooks.mapTo(HashSet()) { it.group }.size
    val counts = HookFilter.entries.map { filter -> hooks.count(filter::matches) }.toIntArray()
}

// The groups shown, in the order of the hooks, which are sorted by group: the hooks of the filter which the search
// finds by their id, their class or their group, by name and by the title shown, like 'call log' for Get.Call.log
private fun hookGroups(
    context: Context,
    hooks: List<XHook>,
    filter: HookFilter,
    q: String,
    texts: MutableMap<XHook, Ui.Haystack>
): List<HookGroup> {
    val search = Ui.Query(q)
    val groupTexts = HashMap<String, Ui.Haystack>()
    val groups = ArrayList<HookGroup>()
    var currentKey: String? = null
    var current = ArrayList<XHook>()
    // The hooks of the group being collected, added when another group starts or at the end
    fun flush() {
        val key = currentKey ?: return
        if (current.isNotEmpty())
            groups.add(HookGroup(key, Groups.getTitle(context, key), Groups.getIcon(key), LoadedList(current)))
    }
    for (hook in hooks) {
        if (!filter.matches(hook))
            continue
        if (q.isNotEmpty() &&
            !texts.getOrPut(hook) { Ui.Haystack(hook.id, hook.className) }.has(search) &&
            !groupTexts.getOrPut(hook.group) { Ui.Haystack(hook.group, Groups.getTitle(context, hook.group)) }.has(search)
        )
            continue
        if (hook.group != currentKey) {
            flush()
            currentKey = hook.group
            current = ArrayList()
        }
        current.add(hook)
    }
    flush()
    return groups
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun HooksScreen(
    data: HooksUi,
    hidden: Boolean,
    dispatcher: OnBackPressedDispatcher,
    onAnchor: (View) -> Unit,
    onRetry: () -> Unit,
    onAdd: () -> Unit,
    onDownloads: () -> Unit,
    onImport: () -> Unit,
    onExport: () -> Unit,
    onOpen: (String) -> Unit
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val largeText = density.fontScale > 1.3f
    val navSpace = rememberNavSpace()

    var query by rememberSaveable { mutableStateOf("") }
    var searchOpen by rememberSaveable { mutableStateOf(false) }
    var filterIndex by rememberSaveable { mutableIntStateOf(0) }
    val filter = HookFilter.entries[filterIndex]
    val focusRequester = remember { FocusRequester() }

    val closeSearch = {
        query = ""
        searchOpen = false
    }
    val openSearch = { searchOpen = true }
    BackCallback(dispatcher, searchOpen && !hidden) { closeSearch() }
    SearchKeyboard(searchOpen, focusRequester)

    // Of the thousands of definitions once per load, filter and search, not again for each frame of a scroll, which
    // changes the header of the screen
    val stats = remember(data.hooks) { HookStats(data.hooks) }
    val builtin = stats.builtin
    val custom = stats.custom
    val groupCount = stats.groups
    val counts = stats.counts

    val q = query.trim()
    // Each definition is lower-cased once for all searches of a load, instead of for each letter typed
    val texts = remember(data.hooks) { IdentityHashMap<XHook, Ui.Haystack>() }
    val groups = remember(data.hooks, filter, q) { hookGroups(context, data.hooks, filter, q, texts) }

    val preferences = remember { ApplicationEx.getPreferences(context) }
    var open by rememberSaveable {
        mutableStateOf(preferences.getString(PREF_EXPANDED, null))
    }
    val closed = remember { mutableStateListOf<String>() }
    LaunchedEffect(filterIndex, query) { closed.clear() }
    val filtering = filter != HookFilter.ALL || q.isNotEmpty()
    val first = groups.firstOrNull()?.key
    val isOpen: (String) -> Boolean = { key ->
        if (filtering) key !in closed else key == (open ?: first)
    }
    val toggle: (String) -> Unit = { key ->
        if (filtering) {
            if (!closed.remove(key))
                closed.add(key)
        } else {
            val value = if (isOpen(key)) "" else key
            open = value
            preferences.edit { putString(PREF_EXPANDED, value) }
        }
    }

    val summary = pluralStringResource(
        R.plurals.title_hooks_summary,
        groupCount,
        builtin,
        custom,
        groupCount
    )
    val compactSubtitle = stringResource(
        R.string.title_pair,
        stringResource(
            R.string.title_pair,
            pluralStringResource(R.plurals.title_hook_count, data.hooks.size, data.hooks.size),
            pluralStringResource(R.plurals.title_group_count, groupCount, groupCount)
        ),
        stringResource(filter.title)
    )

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

    var fabExpanded by remember { mutableStateOf(true) }
    LaunchedEffect(listState) {
        var previous = listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        snapshotFlow { listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset }
            .collect { now ->
                val delta = (now.first - previous.first) * 10000 + (now.second - previous.second)
                if (delta > 0) fabExpanded = false
                else if (delta < 0) fabExpanded = true
                previous = now
            }
    }
    LaunchedEffect(filterIndex, query) { fabExpanded = true }

    val emptyText = when {
        data.hooks.isEmpty() -> R.string.title_no_hooks
        filter == HookFilter.CUSTOM && q.isEmpty() -> R.string.title_no_custom_hooks
        q.isEmpty() -> R.string.title_filter_empty
        else -> R.string.title_no_matches
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 96.dp + navSpace)
        ) {
            item {
                HooksHeader(
                    searchOpen = searchOpen,
                    query = query,
                    title = stringResource(R.string.nav_hooks),
                    summary = summary,
                    filter = filter,
                    counts = counts,
                    focusRequester = focusRequester,
                    headerAlpha = 1f - compactAlpha,
                    onHeaderHeight = { height -> if (height != headerHeight) headerHeight = height },
                    onQuery = { query = it },
                    onFilter = { filterIndex = it.ordinal },
                    onDownloads = onDownloads,
                    onSearch = { if (searchOpen) closeSearch() else openSearch() },
                    onImport = onImport,
                    onExport = onExport
                )
            }

            if (!Data.canChangeHooks())
                item(key = "owner") {
                    Notice(
                        R.string.msg_hooks_owner,
                        Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp)
                    )
                }

            // A group is a card of rows, each an item of the list, so a group of hundreds of hooks lays out the rows in view
            // only, not all of them when it opens
            groups.forEach { group ->
                val expanded = isOpen(group.key)
                // With a prefix: a custom group can be named like the row of a hook in another group
                item(key = "group:" + group.key, contentType = "group") {
                    HookGroupHeader(
                        group = group,
                        expanded = expanded,
                        onToggle = { toggle(group.key) }
                    )
                }
                if (expanded)
                    itemsIndexed(
                        group.hooks,
                        key = { _, hook -> group.key + "/" + hook.id },
                        contentType = { _, _ -> "hook" }
                    ) { index, hook ->
                        HookGroupRow(
                            hook = hook,
                            first = index == 0,
                            last = index == group.hooks.lastIndex,
                            builtinIds = data.builtinIds,
                            collection = data.collection,
                            onOpen = onOpen
                        )
                    }
            }

            // Below the header, which it would else be drawn over in a low window, like above a keyboard
            if (!data.loading && data.failure == null && groups.isEmpty())
                item(key = "empty") {
                    EmptyMessage(stringResource(emptyText), Modifier.fillMaxWidth())
                }
        }

        if (compactAlpha > 0.01f)
            HooksCompactBar(
                hasCustom = custom > 0,
                title = stringResource(R.string.nav_hooks),
                subtitle = compactSubtitle,
                largeText = largeText,
                filter = filter,
                counts = counts,
                alpha = compactAlpha,
                onFilter = { filterIndex = it.ordinal },
                onSearch = {
                    // The field of the search is in the header, which takes the focus once it is back in view
                    scope.launch {
                        listState.animateScrollToItem(0)
                        if (!searchOpen)
                            openSearch()
                    }
                },
                onImport = onImport,
                onExport = onExport
            )

        if (data.loading)
            Loading(Modifier.align(Alignment.Center))
        else if (data.failure != null)
            LoadFailed(data.failure, onRetry, Modifier.align(Alignment.Center))

        val canAdd = Data.canChangeHooks()
        val scheme = MaterialTheme.colorScheme
        // This button cannot be switched off, so it gets the colors of one which is, and neither a ripple nor an action
        CompositionLocalProvider(
            LocalRippleConfiguration provides if (canAdd) LocalRippleConfiguration.current else null
        ) {
            Box(
                Modifier
                    .align(Alignment.BottomEnd)
                    .padding(end = 16.dp, bottom = 16.dp + navSpace)
            ) {
                // The anchor of messages: a view of the size of the button, since a Snackbar takes a view only
                AndroidView(
                    factory = { context ->
                        View(context).apply {
                            importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                            onAnchor(this)
                        }
                    },
                    modifier = Modifier.matchParentSize()
                )
                ExtendedFloatingActionButton(
                    text = { Text(stringResource(R.string.menu_add)) },
                    icon = {
                        Icon(
                            painterResource(R.drawable.ic_add),
                            // The extended button hides its text from screen readers, so the icon names it
                            contentDescription = stringResource(R.string.menu_add)
                        )
                    },
                    onClick = { if (canAdd) onAdd() },
                    expanded = fabExpanded,
                    containerColor = if (canAdd) FloatingActionButtonDefaults.containerColor
                    else scheme.surfaceContainerHighest,
                    contentColor = if (canAdd) contentColorFor(FloatingActionButtonDefaults.containerColor)
                    else scheme.onSurface.copy(alpha = 0.38f),
                    modifier = Modifier.semantics { if (!canAdd) disabled() }
                )
            }
        }
    }
}

@Composable
private fun HooksHeader(
    searchOpen: Boolean,
    query: String,
    title: String,
    summary: String,
    filter: HookFilter,
    counts: IntArray,
    focusRequester: FocusRequester,
    headerAlpha: Float,
    onHeaderHeight: (Int) -> Unit,
    onQuery: (String) -> Unit,
    onFilter: (HookFilter) -> Unit,
    onDownloads: () -> Unit,
    onSearch: () -> Unit,
    onImport: () -> Unit,
    onExport: () -> Unit
) {
    var menu by remember { mutableStateOf(false) }
    Column(
        Modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = headerAlpha }
            .onGloballyPositioned { onHeaderHeight(it.size.height) }
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(start = if (searchOpen) 4.dp else 20.dp, top = 26.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (searchOpen) {
                SearchBackButton(onSearch)
                SearchField(
                    query = query,
                    hint = stringResource(R.string.title_search_hooks),
                    onQueryChange = onQuery,
                    modifier = Modifier.weight(1f).padding(start = 4.dp),
                    focusRequester = focusRequester
                )
            } else
                Column(Modifier.weight(1f)) {
                    Text(
                        text = title,
                        modifier = Modifier.semantics { heading() },
                        style = MaterialTheme.typography.headlineMedium.copy(
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    )
                    Text(
                        text = summary,
                        modifier = Modifier.padding(top = 2.dp),
                        style = MaterialTheme.typography.bodySmall.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    )
                }
            IconButton(onClick = onDownloads) {
                Icon(
                    painterResource(R.drawable.ic_download),
                    contentDescription = stringResource(R.string.title_downloads)
                )
            }
            if (!searchOpen)
                SearchButton(onSearch)
            Box {
                IconButton(onClick = { menu = true }) {
                    Icon(
                        painterResource(R.drawable.ic_more),
                        contentDescription = stringResource(R.string.title_more)
                    )
                }
                HooksMenu(menu, { menu = false }, counts[HookFilter.CUSTOM.ordinal] > 0, onImport, onExport)
            }
        }

        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(start = 16.dp, top = 12.dp, end = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            HookFilter.entries.forEach { option ->
                val count = counts[option.ordinal]
                FilterChip(
                    selected = option == filter,
                    onClick = { onFilter(option) },
                    label = {
                        Text(stringResource(R.string.title_count, stringResource(option.title), count))
                    },
                    shape = CircleShape,
                    colors = chipColors(),
                    border = null
                )
            }
        }
    }
}

@Composable
private fun HooksMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    hasCustom: Boolean,
    onImport: () -> Unit,
    onExport: () -> Unit
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(
            text = { Text(stringResource(R.string.menu_import)) },
            enabled = Data.canChangeHooks(),
            onClick = {
                onDismiss()
                onImport()
            }
        )
        DropdownMenuItem(
            text = { Text(stringResource(R.string.menu_export_custom)) },
            // A file without any is not one which can be imported
            enabled = hasCustom,
            onClick = {
                onDismiss()
                onExport()
            }
        )
    }
}

// The top of the card of a group, which is the whole card when it is closed
@Composable
private fun HookGroupHeader(
    group: HookGroup,
    expanded: Boolean,
    onToggle: () -> Unit
) {
    val meta = hookGroupMeta(group.hooks)
    val description = stringResource(
        if (expanded) R.string.title_hide_hooks else R.string.title_show_hooks,
        group.title
    )
    val described = stringResource(R.string.title_described3, group.title, meta, description)
    val accent = MaterialTheme.colorScheme.secondaryContainer
    val accentText = MaterialTheme.colorScheme.onSecondaryContainer
    val neutral = MaterialTheme.colorScheme.surfaceContainerHigh
    val neutralText = MaterialTheme.colorScheme.onSurfaceVariant

    Box(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, top = 10.dp, end = 16.dp)
            .clip(blockShape(first = true, last = !expanded))
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggle)
                .heightIn(min = 58.dp)
                .padding(start = 14.dp, top = 10.dp, end = 14.dp, bottom = 10.dp)
                .semantics { contentDescription = described },
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(36.dp)
                    .background(if (expanded) accent else neutral, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painterResource(group.icon),
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                    tint = if (expanded) accentText else neutralText
                )
            }
            Column(
                Modifier
                    .weight(1f)
                    .padding(start = 12.dp)
            ) {
                Text(
                    text = group.title,
                    style = MaterialTheme.typography.titleMedium.copy(
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = meta,
                    modifier = Modifier.padding(top = 2.dp),
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    ),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                painterResource(R.drawable.ic_expand),
                contentDescription = null,
                modifier = Modifier
                    .padding(start = 8.dp)
                    .size(20.dp)
                    .rotate(if (expanded) 180f else 0f),
                tint = if (expanded) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.outline
            )
        }
    }
}

// A hook of an open group: a row of the panel inside the card, which the last row closes
@Composable
private fun HookGroupRow(
    hook: XHook,
    first: Boolean,
    last: Boolean,
    builtinIds: Set<String>,
    collection: List<String>,
    onOpen: (String) -> Unit
) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(blockShape(first = false, last = last))
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .padding(start = 10.dp, end = 10.dp, bottom = if (last) 10.dp else 0.dp)
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(panelShape(first, last))
                .background(MaterialTheme.colorScheme.surface)
        ) {
            if (!first)
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 12.dp),
                    thickness = 1.dp,
                    color = MaterialTheme.colorScheme.surfaceContainerHighest
                )
            HookRow(
                hook = hook,
                builtinIds = builtinIds,
                collection = collection,
                onClick = { onOpen(hook.id) }
            )
        }
    }
}

@Composable
private fun hookGroupMeta(hooks: List<XHook>): String {
    // Not again for each recomposition of the header, which a group of hundreds of hooks would count three times
    val (custom, disabled, unavailable) = remember(hooks) {
        Triple(hooks.count { !it.isBuiltin }, hooks.count { !it.isEnabled }, hooks.count { !it.isForThisSdk })
    }
    val parts = ArrayList<String>()
    parts.add(pluralStringResource(R.plurals.title_hook_count, hooks.size, hooks.size))
    if (custom > 0)
        parts.add(pluralStringResource(R.plurals.title_hook_custom_count, custom, custom))
    if (disabled > 0)
        parts.add(pluralStringResource(R.plurals.title_hook_disabled_count, disabled, disabled))
    if (unavailable > 0)
        parts.add(pluralStringResource(R.plurals.title_hook_unavailable_count, unavailable, unavailable))
    return parts.joinToString(" · ")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun HookRow(
    hook: XHook,
    builtinIds: Set<String>,
    collection: List<String>,
    onClick: () -> Unit
) {
    val runs = hook.isAvailable(null, collection)
    val badges = ArrayList<Pair<String, Ui.Badge>>()
    // Built-in definitions, which most are, have no badge of their own
    if (!hook.isBuiltin)
        badges.add(
            stringResource(
                if (builtinIds.contains(hook.id)) R.string.title_hook_overridden
                else R.string.title_hook_custom
            ) to Ui.Badge.ACCENT
        )
    if (!hook.isEnabled)
        badges.add(stringResource(R.string.title_hook_disabled) to Ui.Badge.NEUTRAL)
    if (!hook.isForThisSdk)
        badges.add(stringResource(R.string.title_hook_unavailable) to Ui.Badge.WARNING)
    if (!collection.contains(hook.collection))
        badges.add(
            stringResource(R.string.title_hook_collection_off, hook.collection) to Ui.Badge.NEUTRAL
        )

    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = 56.dp)
            .padding(start = 12.dp, top = 10.dp, end = 8.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            Modifier
                .weight(1f)
        ) {
            Text(
                text = hook.name,
                style = MaterialTheme.typography.bodyMedium.copy(
                    fontFamily = Mono,
                    color = if (runs) MaterialTheme.colorScheme.onSurface
                    else MaterialTheme.colorScheme.onSurfaceVariant
                ),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = hookTarget(hook),
                modifier = Modifier.padding(top = 2.dp),
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFamily = Mono,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 11.sp
                ),
                maxLines = 1,
                overflow = TextOverflow.MiddleEllipsis
            )
            if (badges.isNotEmpty()) {
                FlowRow(
                    modifier = Modifier.padding(top = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    badges.forEach { (text, style) -> HookBadge(text, style) }
                }
            }
        }
        Icon(
            painterResource(R.drawable.ic_chevron_right),
            contentDescription = null,
            modifier = Modifier
                .padding(start = 8.dp)
                .size(18.dp),
            tint = MaterialTheme.colorScheme.outline
        )
    }
}

@Composable
private fun HookBadge(text: String, style: Ui.Badge) {
    Surface(
        color = themeColor(style.background),
        contentColor = themeColor(style.text),
        shape = CircleShape
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(start = 7.dp, top = 2.dp, end = 7.dp, bottom = 2.dp),
            style = MaterialTheme.typography.labelSmall.copy(fontSize = 11.sp)
        )
    }
}

@Composable
private fun HooksCompactBar(
    hasCustom: Boolean,
    title: String,
    subtitle: String,
    largeText: Boolean,
    filter: HookFilter,
    counts: IntArray,
    alpha: Float,
    onFilter: (HookFilter) -> Unit,
    onSearch: () -> Unit,
    onImport: () -> Unit,
    onExport: () -> Unit
) {
    var filterMenu by remember { mutableStateOf(false) }
    var moreMenu by remember { mutableStateOf(false) }
    // Screen readers tell the filter
    val filterDescription = stringResource(R.string.title_filter_by, stringResource(filter.title))
    CompactBar(alpha = alpha) {
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge.copy(
                    color = MaterialTheme.colorScheme.onSurface
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!largeText)
                Text(
                    text = subtitle,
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
                    contentDescription = filterDescription
                )
            }
            DropdownMenu(expanded = filterMenu, onDismissRequest = { filterMenu = false }) {
                HookFilter.entries.forEach { option ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                stringResource(
                                    R.string.title_count,
                                    stringResource(option.title),
                                    counts[option.ordinal]
                                )
                            )
                        },
                        onClick = {
                            filterMenu = false
                            onFilter(option)
                        },
                        trailingIcon = if (option == filter) {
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
            HooksMenu(moreMenu, { moreMenu = false }, hasCustom, onImport, onExport)
        }
    }
}
