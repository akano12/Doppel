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
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp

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

    fun of(counts: DownloadCounts): Int = when (this) {
        ALL -> counts.all
        AVAILABLE -> counts.available
        INSTALLED -> counts.installed
        UPDATES -> counts.updates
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
    val listState = rememberLazyListState()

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
    // Back closes the search first
    BackCallback(dispatcher, searchOpen) { closeSearch() }
    SearchKeyboard(searchOpen, focusRequester)

    // The summary, the chips and the updates count all definitions, whatever the search
    val counts = remember(data.all, data.installed) { DownloadCounts(data.all, data.installed) }
    val updates = counts.updates
    val filterLabel: @Composable (DownloadFilter) -> String = { option ->
        val title = stringResource(option.title)
        if (data.loaded) stringResource(R.string.title_count, title, option.of(counts)) else title
    }
    val collections = data.all.map { it.collection }.toSet().size
    val definitionsText = pluralStringResource(
        R.plurals.title_hook_count,
        data.all.size,
        data.all.size
    )
    val collectionsText = pluralStringResource(
        R.plurals.title_collection_count,
        collections,
        collections
    )
    val installedText = if (counts.installed > 0)
        pluralStringResource(R.plurals.title_installed_count, counts.installed, counts.installed)
    else
        null
    val summary = if (data.all.isEmpty())
        null
    else
        listOfNotNull(definitionsText, collectionsText, installedText)
            .joinToString(stringResource(R.string.title_part_separator))
    val compactSubtitle = stringResource(R.string.title_pair, definitionsText, stringResource(filter.title))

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

    val header = rememberFadingHeader(listState)
    val openSearch = rememberSearchOpener(listState) { searchOpen = true }

    Screen {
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
                    filterLabel = filterLabel,
                    focusRequester = focusRequester,
                    modifier = header.fadingOut,
                    onQuery = {
                        // Another search opens all collections again
                        closed.clear()
                        query = it
                    },
                    onFilter = selectFilter,
                    onSearch = { if (searchOpen) closeSearch() else searchOpen = true },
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
                        isLast = index == rows.lastIndex,
                        state = downloadState(row.entry, data.installed),
                        installedHook = data.installed[row.entry.key],
                        builtin = data.builtinIds.contains(row.entry.key),
                        // Of thousands of installed definitions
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

        CompactBar(header, stringResource(R.string.title_downloads), compactSubtitle, onBack) {
            ChoiceMenu(
                R.drawable.ic_filter,
                stringResource(if (data.loaded) R.string.title_filter_by else R.string.title_filter, filterLabel(filter)),
                DownloadFilter.entries,
                filter,
                label = filterLabel,
                onSelect = selectFilter
            )
            SearchButton(openSearch)
        }

        LoadState(loading, failure, onRetry)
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
    filterLabel: @Composable (DownloadFilter) -> String,
    focusRequester: FocusRequester,
    modifier: Modifier,
    onQuery: (String) -> Unit,
    onFilter: (DownloadFilter) -> Unit,
    onSearch: () -> Unit,
    onBack: () -> Unit
) {
    Column(modifier.fillMaxWidth()) {
        SearchToolbar(
            title = stringResource(R.string.title_downloads),
            hint = stringResource(R.string.title_search_downloads),
            searchOpen = searchOpen,
            query = query,
            focus = focusRequester,
            onBack = onBack,
            onSearch = onSearch,
            onQuery = onQuery,
            summary = summary
        )
        FilterChips(
            DownloadFilter.entries,
            filter,
            label = filterLabel,
            modifier = Modifier.fillMaxWidth(),
            padding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp),
            onSelect = onFilter
        )
    }
}
