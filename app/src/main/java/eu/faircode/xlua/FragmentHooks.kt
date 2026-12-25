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

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.ViewCompositionStrategy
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
import androidx.core.net.toUri
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.util.IdentityHashMap

// The group which shows its hooks, the others show only their row
private const val PREF_EXPANDED = "hooks_group"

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

private data class HooksUi(
    val hooks: List<XHook> = emptyList(),
    val builtinIds: Set<String> = emptySet(),
    val collection: List<String> = emptyList(),
    val loading: Boolean = true,
    val loaded: Boolean = false,
    val failure: String? = null // Why there are no hooks, see LoadFailed
)

private data class HookGroup(
    val key: String,
    val title: String,
    val icon: Int,
    val hooks: List<XHook>
)

// All hook definitions: built-in, custom and custom replacing built-in, under their groups
class FragmentHooks : FragmentBase() {
    companion object {
        private const val TAG = "XLua.Hooks"

        private const val STATE_IMPORTING = "importing"
        // A larger file is not imported, since reading it whole could run out of memory
        private const val MAX_IMPORT = 8L * 1024 * 1024

        // The resumed tab, which an import reloads when it ends
        @Volatile
        private var shown: FragmentHooks? = null
    }

    private var ui by mutableStateOf(HooksUi())
    private var hidden by mutableStateOf(false)
    private var importing: Uri? = null // The file of an import which waits for its confirmation, asked again after a recreation

    private val importLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let { importHooks(it) } }

    private val exportLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> uri?.let { exportHooks(it) } }

    override fun onResume() {
        shown = this
        hidden = isHidden
        super.onResume()
    }

    override fun onPause() {
        if (shown == this)
            shown = null
        super.onPause()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        this.hidden = hidden
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val context = requireContext()
        hidden = isHidden
        return ComposeView(context).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                DoppelTheme {
                    HooksScreen(
                        data = ui,
                        hidden = hidden,
                        dispatcher = requireActivity().onBackPressedDispatcher,
                        onAnchor = { view -> (activity as? ActivityMain)?.addButton = view },
                        onRetry = {
                            ui = ui.copy(loading = true, failure = null)
                            load()
                        },
                        onAdd = {
                            startActivity(Intent(requireContext(), ActivityHookEdit::class.java))
                        },
                        onDownloads = {
                            startActivity(Intent(requireContext(), ActivityDownloads::class.java))
                        },
                        onImport = {
                            Ui.pick(requireActivity(), importLauncher, Ui.MIME_JSON)
                        },
                        onExport = {
                            Ui.pick(requireActivity(), exportLauncher, Ui.datedFileName("hooks"))
                        },
                        onOpen = { id ->
                            startActivity(ActivityHookEdit.getIntent(requireContext(), id))
                        }
                    )
                }
            }
        }
    }

    override fun onViewStateRestored(savedInstanceState: Bundle?) {
        super.onViewStateRestored(savedInstanceState)
        savedInstanceState?.getString(STATE_IMPORTING)?.let { importHooks(it.toUri()) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (importing != null)
            outState.putString(STATE_IMPORTING, importing.toString())
    }

    override fun load() {
        val context = requireContext().applicationContext
        submit {
            try {
                val hooks = Data.getAllHooks(context, null)
                val ids = Data.getBuiltinIds(context)
                val collection = Data.getCollection(context)
                // In the order of the group titles shown, like Groups.sortByTitle;
                // by group next, so the hooks of a custom group with the title of another group stay together
                val titles = HashMap<String, String>()
                val localized = ApplicationEx.localized(context)
                for (group in hooks.mapTo(HashSet()) { it.group })
                    titles[group] = Groups.getTitle(localized, group)
                val collator = Groups.collator()
                val sorted = hooks.sortedWith { h1, h2 ->
                    var c = collator.compare(titles[h1.group], titles[h2.group])
                    if (c == 0)
                        c = h1.group.compareTo(h2.group)
                    if (c == 0) h1.name.compareTo(h2.name, ignoreCase = true) else c
                }
                post {
                    ui = HooksUi(LoadedList(sorted), ids, collection, loading = false, loaded = true)
                }
            } catch (ex: Throwable) {
                post { ui = ui.copy(loading = false) }
                loadError(TAG, ex, ui.loaded) { ui = ui.copy(failure = it) }
            }
        }
    }

    // A file with a definition or an array of definitions
    private fun importHooks(uri: Uri) {
        val activity = requireActivity()
        val context = activity.applicationContext
        run(TAG, Ui.Task {
            val text = try {
                Util.readText(context, uri, MAX_IMPORT)
            } catch (ex: Util.FileTooLargeException) {
                Ui.message(activity, ex.message ?: "")
                return@Task
            }
            val parsed: JSONArray? = try {
                if (text.trim().startsWith("["))
                    JSONArray(text)
                else
                    JSONArray().put(JSONObject(text))
            } catch (ex: JSONException) {
                Log.w(TAG, "Import: $ex")
                null
            }
            if (parsed == null || parsed.length() == 0) {
                Ui.message(activity, activity.getString(R.string.msg_no_hooks_file))
                return@Task
            }
            val jarray: JSONArray = parsed
            // Backups and exported definitions are both JSON files with a similar name, see Ui.datedFileName
            for (i in 0 until jarray.length()) {
                val jhook = jarray.optJSONObject(i)
                if (jhook == null || !jhook.has("collection")) {
                    Ui.message(
                        activity,
                        activity.getString(
                            if (jhook != null && jhook.has("format"))
                                R.string.msg_import_backup
                            else
                                R.string.msg_no_hooks_file
                        )
                    )
                    return@Task
                }
                // Like the editor checks it; nothing is imported from a file with a definition which would fail
                try {
                    ActivityHookEdit.check(jhook)
                } catch (ex: Throwable) {
                    Log.w(TAG, "Import: $ex")
                    Ui.message(
                        activity,
                        activity.getString(
                            R.string.msg_error,
                            XHook.id(jhook.optString("collection"), jhook.optString("name")) + ": " + ex.message
                        )
                    )
                    return@Task
                }
            }
            // A definition with the id of a built-in one replaces it in all apps, which Downloads tells too,
            // and one with the id of a custom one replaces its script, which the editor asks about too; a new one comes with
            // a script of someone else, like the ones of a backup
            val preview = Backup.preview(jarray, Data.getBuiltinIds(context), Data.getCustomIds(context))
            post {
                val questions = ArrayList<String>()
                if (preview.replaced.isNotEmpty())
                    questions.add(getString(R.string.msg_import_replaces, Ui.bullets(preview.replaced)))
                if (preview.existing.isNotEmpty())
                    questions.add(getString(R.string.msg_import_existing, Ui.bullets(preview.existing)))
                if (preview.added.isNotEmpty())
                    questions.add(getString(R.string.msg_import_scripts, Ui.bullets(preview.added)))
                importing = uri
                track(
                    Ui.areYouSure(
                        activity,
                        questions.joinToString("\n\n"),
                        R.string.menu_import
                    ) { run(TAG, Ui.Task { putImported(activity, jarray) }) },
                    Runnable { importing = null }
                )
            }
        })
    }

    private fun putImported(activity: Activity, jarray: JSONArray) {
        val context = activity.applicationContext
        try {
            val imported = ArrayList<XHook>()
            var failure = ""
            for (i in 0 until jarray.length())
                try {
                    imported.add(Data.putCustom(context, jarray.getJSONObject(i)))
                } catch (ex: Throwable) {
                    // The definitions before it are stored, which the message tells too
                    if (imported.isEmpty())
                        throw ex
                    failure = Ui.failure(activity, TAG, ex) + "\n"
                    break
                }
            // Apps get the definitions when asked, like when installing from Downloads
            Ui.message(
                activity,
                failure + activity.resources.getQuantityString(
                    R.plurals.msg_hooks_imported,
                    imported.size,
                    imported.size
                ),
                activity.getString(R.string.title_restrict_too)
            ) {
                run(TAG, Ui.Task {
                    Ui.message(activity, Data.restrictForGroups(context, imported))
                })
            }
        } finally {
            // Also the definitions imported before an error
            val tab = shown
            if (tab != null && tab !== this)
                tab.post(tab::load)
            post(this::load)
        }
    }

    // Custom definitions only; built-in definitions are part of the app
    private fun exportHooks(uri: Uri) {
        val activity = requireActivity()
        val context = activity.applicationContext
        run(TAG, Ui.Task {
            val jarray = Data.getCustomHooks(context)
            Util.writeText(context, uri, Util.jsonText(jarray))
            Ui.message(
                activity,
                activity.resources.getQuantityString(
                    R.plurals.msg_hooks_exported,
                    jarray.length(),
                    jarray.length()
                )
            )
        })
    }
}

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
private fun HooksScreen(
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
                .padding(start = 20.dp, top = 26.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (searchOpen)
                SearchField(
                    query = query,
                    hint = stringResource(R.string.title_search_hooks),
                    onQueryChange = onQuery,
                    modifier = Modifier.weight(1f),
                    focusRequester = focusRequester
                )
            else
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
            SearchToggleButton(searchOpen, onSearch)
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
