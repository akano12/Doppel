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
import androidx.annotation.StringRes
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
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
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

private enum class DownloadFilter(@StringRes val title: Int) {
    ALL(R.string.title_all),
    AVAILABLE(R.string.title_not_installed),
    INSTALLED(R.string.title_installed),
    UPDATES(R.string.title_updates);

    // An update is installed too
    fun matches(state: DownloadState): Boolean = when (this) {
        ALL -> true
        AVAILABLE -> state == DownloadState.AVAILABLE
        INSTALLED -> state != DownloadState.AVAILABLE
        UPDATES -> state == DownloadState.UPDATE
    }
}

internal data class DownloadCollection(
    val name: String,
    val entries: List<DownloadEntry>,
    val expanded: Boolean
)

private sealed interface DownloadRow {
    data class Header(val collection: DownloadCollection) : DownloadRow
    data class Item(
        val entry: DownloadEntry,
        val first: Boolean,
        val last: Boolean
    ) : DownloadRow
}

@Composable
internal fun DownloadsScreen(
    data: DownloadsData,
    loading: Boolean,
    failure: String?,
    onRetry: () -> Unit,
    open: String?,
    expanded: Set<Int>,
    installRequest: InstallRequest?,
    dispatcher: OnBackPressedDispatcher,
    onBack: () -> Unit,
    onOpenGroup: (String) -> Unit,
    onExpandEntry: (Int) -> Unit,
    onOpenEntry: (DownloadEntry) -> Unit,
    onInstall: (DownloadEntry) -> Unit,
    onRemove: (DownloadEntry) -> Unit,
    onUpdateAll: () -> Unit,
    onInstallDone: (DownloadEntry, Boolean) -> Unit,
    onDismissInstall: () -> Unit
) {
    val context = LocalContext.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val largeText = density.fontScale > 1.3f

    // A search restored with the screen is shown again, without the keyboard
    var query by rememberSaveable { mutableStateOf("") }
    var searchOpen by remember { mutableStateOf(query.isNotEmpty()) }
    var filter by rememberSaveable { mutableStateOf(DownloadFilter.ALL) }
    val closed = remember { mutableStateListOf<String>() }
    val focusRequester = remember { FocusRequester() }

    val closeSearch = {
        closed.clear()
        query = ""
        searchOpen = false
    }
    val selectFilter: (DownloadFilter) -> Unit = { option ->
        // Checking the chip which is checked changes nothing
        if (option != filter) {
            closed.clear()
            filter = option
        }
    }
    val openSearch = { searchOpen = true }
    // Back closes the search first
    BackCallback(dispatcher, searchOpen) { closeSearch() }
    SearchKeyboard(searchOpen, focusRequester)

    // The summary, the chips and the updates count all definitions, whatever the search
    var available = 0
    var installed = 0
    var updates = 0
    for (entry in data.all)
        when (downloadState(entry, data.installed)) {
            DownloadState.AVAILABLE -> available++
            DownloadState.INSTALLED -> installed++
            DownloadState.UPDATE -> {
                installed++
                updates++
            }
        }
    val collections = data.all.map { it.collection }.toSet().size
    val definitionsText = pluralStringResource(
        R.plurals.title_definition_count,
        data.all.size,
        data.all.size
    )
    val collectionsText = pluralStringResource(
        R.plurals.title_collection_count,
        collections,
        collections
    )
    val installedText = if (installed > 0)
        pluralStringResource(R.plurals.title_installed_count, installed, installed)
    else
        null
    val summary = if (data.all.isEmpty())
        null
    else
        listOfNotNull(definitionsText, collectionsText, installedText).joinToString(" · ")
    val filterTitle = stringResource(filter.title)
    val compactSubtitle = stringResource(R.string.title_pair, definitionsText, filterTitle)

    // One collection is open at a time, like the groups of the Hooks tab, at first the first one;
    // searching or filtering shows all collections with matches
    val first = data.all.firstOrNull()?.collection ?: ""
    val q = query.trim()
    val filtering = filter != DownloadFilter.ALL || q.isNotEmpty()
    val isOpen: (String) -> Boolean = { key ->
        if (filtering) key !in closed else key == (open ?: first)
    }

    val search = Ui.Query(q)
    val groups = ArrayList<DownloadCollection>()
    var currentName: String? = null
    var currentEntries = ArrayList<DownloadEntry>()
    for (entry in data.all) {
        if (!filter.matches(downloadState(entry, data.installed)))
            continue
        if (q.isNotEmpty() &&
            !search.`in`(entry.key) &&
            !search.`in`(entry.group) &&
            !search.`in`(Groups.getTitle(context, entry.group)) &&
            !search.`in`(entry.author) &&
            !search.`in`(entry.description)
        )
            continue
        if (entry.collection != currentName) {
            val name = currentName
            if (name != null && currentEntries.isNotEmpty())
                groups.add(DownloadCollection(name, currentEntries, isOpen(name)))
            currentName = entry.collection
            currentEntries = ArrayList()
        }
        currentEntries.add(entry)
    }
    val lastName = currentName
    if (lastName != null && currentEntries.isNotEmpty())
        groups.add(DownloadCollection(lastName, currentEntries, isOpen(lastName)))

    val rows = ArrayList<DownloadRow>()
    for (group in groups) {
        rows.add(DownloadRow.Header(group))
        if (group.expanded)
            group.entries.forEachIndexed { index, entry ->
                rows.add(
                    DownloadRow.Item(
                        entry,
                        first = index == 0,
                        last = index == group.entries.lastIndex
                    )
                )
            }
    }

    // The list is empty when nothing matches the filter or the search
    val emptyText = when {
        !data.loaded -> 0
        rows.isNotEmpty() || data.all.isEmpty() -> 0
        filter == DownloadFilter.UPDATES && q.isEmpty() -> R.string.title_no_updates
        else -> R.string.title_no_matches
    }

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
            .windowInsetsPadding(screenInsets())
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 16.dp)
        ) {
            item(key = "header") {
                DownloadsHeader(
                    searchOpen = searchOpen,
                    query = query,
                    summary = summary,
                    filter = filter,
                    loaded = data.loaded,
                    all = data.all.size,
                    available = available,
                    installed = installed,
                    updates = updates,
                    focusRequester = focusRequester,
                    headerAlpha = 1f - compactAlpha,
                    onHeaderHeight = { height ->
                        if (height != headerHeight)
                            headerHeight = height
                    },
                    onQuery = {
                        // Another search opens all collections again
                        closed.clear()
                        query = it
                    },
                    onFilter = selectFilter,
                    onSearch = { if (searchOpen) closeSearch() else openSearch() },
                    onBack = onBack
                )
            }

            item(key = "notice") {
                Column(
                    Modifier.padding(start = 16.dp, top = 10.dp, end = 16.dp, bottom = 10.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Notice(R.string.title_downloads_notice)
                    if (!Data.canChangeHooks())
                        Notice(R.string.msg_hooks_owner)
                }
            }

            if (updates > 0)
                item(key = "updates") {
                    UpdatesBanner(
                        updates = updates,
                        onUpdateAll = onUpdateAll,
                        modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 10.dp)
                    )
                }

            if (emptyText != 0)
                item(key = "empty") {
                    EmptyMessage(
                        stringResource(emptyText),
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp)
                    )
                }

            // Keyed, so a row keeps its state when the rows before it change, like when a collection opens
            items(
                rows.size,
                key = { index ->
                    when (val row = rows[index]) {
                        is DownloadRow.Header -> "collection:" + row.collection.name
                        is DownloadRow.Item -> "entry:" + row.entry.id
                    }
                }
            ) { index ->
                when (val row = rows[index]) {
                    is DownloadRow.Header -> DownloadGroupRow(
                        collection = row.collection,
                        isFirst = index == 0,
                        isLast = index == rows.lastIndex,
                        enabled = data.collection.contains(row.collection.name),
                        installed = data.installed,
                        onToggle = {
                            if (filtering) {
                                if (!closed.remove(row.collection.name))
                                    closed.add(row.collection.name)
                            } else
                                onOpenGroup(
                                    if (isOpen(row.collection.name)) "" else row.collection.name
                                )
                        }
                    )

                    is DownloadRow.Item -> DownloadItemRow(
                        entry = row.entry,
                        first = row.first,
                        last = row.last,
                        isFirst = index == 0,
                        isLast = index == rows.lastIndex,
                        state = downloadState(row.entry, data.installed),
                        installedHook = data.installed[row.entry.key],
                        builtin = data.builtinIds.contains(row.entry.key),
                        // Of thousands of installed definitions, so not again for each frame of the header's fade
                        overlaps = remember(row.entry, data.installed, data.collection) {
                            downloadOverlaps(row.entry, data.installed, data.collection)
                        },
                        expanded = row.entry.id in expanded,
                        onOpen = {
                            if (downloadState(row.entry, data.installed) != DownloadState.AVAILABLE)
                                onOpenEntry(row.entry)
                            else
                                onExpandEntry(row.entry.id)
                        },
                        onExpand = { onExpandEntry(row.entry.id) },
                        onInstall = { onInstall(row.entry) },
                        onRemove = { onRemove(row.entry) }
                    )
                }
            }
        }

        if (compactAlpha > 0.01f)
            DownloadsCompactBar(
                subtitle = compactSubtitle,
                largeText = largeText,
                filter = filter,
                loaded = data.loaded,
                all = data.all.size,
                available = available,
                installed = installed,
                updates = updates,
                alpha = compactAlpha,
                onBack = onBack,
                onFilter = selectFilter,
                onSearch = {
                    // The field of the search is in the header, which takes the focus once it is back in view
                    scope.launch {
                        listState.animateScrollToItem(0)
                        if (!searchOpen)
                            openSearch()
                    }
                }
            )

        if (loading)
            Loading(Modifier.align(Alignment.Center))
        else if (failure != null)
            LoadFailed(failure, onRetry, Modifier.align(Alignment.Center))
    }

    installRequest?.let { request ->
        InstallDialog(
            request = request,
            onDismiss = onDismissInstall,
            onInstall = { restrict -> onInstallDone(request.entry, restrict) }
        )
    }
}

@Composable
private fun DownloadsHeader(
    searchOpen: Boolean,
    query: String,
    summary: String?,
    filter: DownloadFilter,
    loaded: Boolean,
    all: Int,
    available: Int,
    installed: Int,
    updates: Int,
    focusRequester: FocusRequester,
    headerAlpha: Float,
    onHeaderHeight: (Int) -> Unit,
    onQuery: (String) -> Unit,
    onFilter: (DownloadFilter) -> Unit,
    onSearch: () -> Unit,
    onBack: () -> Unit
) {
    Column(
        Modifier
            .fillMaxWidth()
            .graphicsLayer { alpha = headerAlpha }
            .onGloballyPositioned { onHeaderHeight(it.size.height) }
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .padding(start = 4.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    painterResource(R.drawable.ic_arrow_back),
                    contentDescription = stringResource(R.string.title_back)
                )
            }
            if (searchOpen)
                SearchField(
                    query = query,
                    hint = stringResource(R.string.title_search_downloads),
                    onQueryChange = onQuery,
                    modifier = Modifier.weight(1f).padding(start = 4.dp, end = 8.dp),
                    focusRequester = focusRequester
                )
            else {
                Column(Modifier.weight(1f).padding(start = 8.dp)) {
                    Text(
                        text = stringResource(R.string.title_downloads),
                        modifier = Modifier.semantics { heading() },
                        style = MaterialTheme.typography.titleLarge.copy(
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    )
                    if (summary != null)
                        Text(
                            text = summary,
                            modifier = Modifier.padding(top = 2.dp),
                            style = MaterialTheme.typography.bodySmall.copy(
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                }
                SearchButton(onSearch)
            }
        }

        Row(
            Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(start = 16.dp, top = 8.dp, end = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            DownloadFilter.entries.forEach { option ->
                FilterChip(
                    selected = option == filter,
                    onClick = { onFilter(option) },
                    label = {
                        Text(
                            downloadFilterLabel(
                                option,
                                loaded,
                                all,
                                available,
                                installed,
                                updates
                            )
                        )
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
private fun DownloadsCompactBar(
    subtitle: String,
    largeText: Boolean,
    filter: DownloadFilter,
    loaded: Boolean,
    all: Int,
    available: Int,
    installed: Int,
    updates: Int,
    alpha: Float,
    onBack: () -> Unit,
    onFilter: (DownloadFilter) -> Unit,
    onSearch: () -> Unit
) {
    var filterMenu by remember { mutableStateOf(false) }
    val filterDescription = stringResource(
        if (loaded) R.string.title_filter_by else R.string.title_filter,
        downloadFilterLabel(filter, loaded, all, available, installed, updates)
    )
    CompactBar(alpha = alpha, startPadding = 4.dp) {
        IconButton(onClick = onBack) {
            Icon(
                painterResource(R.drawable.ic_arrow_back),
                contentDescription = stringResource(R.string.title_back)
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = stringResource(R.string.title_downloads),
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
            DropdownMenu(
                expanded = filterMenu,
                onDismissRequest = { filterMenu = false }
            ) {
                DownloadFilter.entries.forEach { option ->
                    DropdownMenuItem(
                        text = {
                            Text(
                                downloadFilterLabel(
                                    option,
                                    loaded,
                                    all,
                                    available,
                                    installed,
                                    updates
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
    }
}

@Composable
private fun downloadFilterLabel(
    option: DownloadFilter,
    loaded: Boolean,
    all: Int,
    available: Int,
    installed: Int,
    updates: Int
): String {
    val title = stringResource(option.title)
    if (!loaded)
        return title
    val count = when (option) {
        DownloadFilter.ALL -> all
        DownloadFilter.AVAILABLE -> available
        DownloadFilter.INSTALLED -> installed
        DownloadFilter.UPDATES -> updates
    }
    return stringResource(R.string.title_count, title, count)
}
