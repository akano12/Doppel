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
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.OnBackPressedDispatcher
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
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
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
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
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch
import kotlin.enums.enumEntries
import java.text.NumberFormat

private const val TAG = "XLua.Apps"
private const val PREF_FILTER = "apps_filter"
private const val PREF_SORT = "apps_sort"
// Collapsed sections, comma separated; at first none, else a first start, with all apps the only section, shows no app
private const val PREF_COLLAPSED = "apps_collapsed"

private const val STATE_GROUPS = "apps_groups"
private const val STATE_BULK = "apps_bulk"

class FragmentApps : FragmentBase() {
    private lateinit var state: AppsState
    private var hiddenNow by mutableStateOf(false)
    // The row of the sheet of the groups of an app, while it is open
    private var groupsRow by mutableStateOf<AdapterApp.Row?>(null)
    // The shown apps of the sheet of groups for them, while it is open
    private var bulkApps by mutableStateOf<List<XApp>?>(null)
    // The sheet which was open before a recreation, like for dark mode, opened again once the apps are loaded
    private var reopenGroups: String? = null // The app, see AppsState.key
    private var reopenBulk = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        state = AppsState(ApplicationEx.getPreferences(requireContext())).apply {
            savedInstanceState?.let { restore(it) }
        }
        reopenGroups = savedInstanceState?.getString(STATE_GROUPS)
        reopenBulk = savedInstanceState?.getBoolean(STATE_BULK) ?: false
        hiddenNow = isHidden
    }

    override fun onSaveInstanceState(outState: Bundle) {
        state.save(outState)
        outState.putString(STATE_GROUPS, groupsRow?.let(state::key) ?: reopenGroups)
        outState.putBoolean(STATE_BULK, bulkApps != null || reopenBulk)
        super.onSaveInstanceState(outState)
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        hiddenNow = hidden
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val context = requireContext()
        return ComposeView(context).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                DoppelTheme {
                    AppsScreen(
                        state = state,
                        hidden = hiddenNow,
                        dispatcher = requireActivity().onBackPressedDispatcher,
                        onRefresh = { state.refreshing = true; load() },
                        onRetry = { state.failure = null; state.loading = true; load() },
                        onApp = { app -> startActivity(ActivityApp.getIntent(context, app.packageName, app.uid)) },
                        onLaunch = { app -> Ui.launch(requireActivity(), app.packageName, app.getLabel()) },
                        onRestrictAll = ::confirmRestrictAll,
                        onGroups = ::showGroups,
                        onBulk = ::bulk
                    )
                    val sheetRow = groupsRow
                    if (sheetRow != null)
                        GroupsSheet(
                            activity = requireActivity(),
                            app = sheetRow.app,
                            hooks = state.hooks,
                            collection = state.collection,
                            unscoped = sheetRow.unscoped,
                            onBackground = { run(TAG, it) },
                            onDialog = ::track,
                            onChanged = { before, after, available ->
                                sheetChanged(sheetRow.app, before, after, available)
                            },
                            onMore = {
                                groupsRow = null
                                startActivity(
                                    ActivityApp.getIntent(context, sheetRow.app.packageName, sheetRow.app.uid)
                                )
                            },
                            onClosed = { groupsRow = null }
                        )
                    bulkApps?.let { apps ->
                        BulkSheet(
                            apps = apps,
                            hooks = state.hooks,
                            onApply = ::bulk,
                            onClosed = { bulkApps = null }
                        )
                    }
                }
            }
        }
    }

    override fun load() {
        val context = requireContext().applicationContext
        val started = state.changes
        submit {
            try {
                val hooks = Data.getHooks(context)
                val collection = Data.getCollection(context)
                val scope = Scope.getScope()
                // Which groups the hooks have for an app, once for all apps
                val availability = AdapterApp.Availability(hooks, collection)
                val rows = Data.getApps(context).map { app ->
                    AdapterApp.Row.summarize(app, availability).apply {
                        unscoped = restricted > 0 && Scope.isMissing(app, scope)
                    }
                }
                Log.i(TAG, "Loaded apps=${rows.size} hooks=${hooks.size}")
                post {
                    if (state.changes != started) {
                        load()
                        return@post
                    }
                    state.hooks = LoadedList(hooks)
                    state.collection = collection
                    state.scopeUnknown = scope == null
                    state.loaded = true
                    state.failure = null
                    state.loading = false
                    state.refreshing = false
                    state.rows = rows
                    reopenSheet()
                    // The framework connected while this loaded, which it does at each start of the app: the rows get
                    // the scope, instead of a load of all apps again
                    if (scope == null && Scope.available())
                        refreshScope()
                }
            } catch (ex: Throwable) {
                post { state.loading = false; state.refreshing = false }
                loadError(TAG, ex, state.loaded) { state.failure = it }
            }
        }
    }

    override fun onResume() {
        // An app updated meanwhile can have another icon
        AppIcons.clear()
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addAction(Intent.ACTION_PACKAGE_FULLY_REMOVED)
            addDataScheme("package")
        }
        ContextCompat.registerReceiver(requireContext(), packageChangedReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        Scope.setOnBound {
            if (state.loaded && state.scopeUnknown)
                refreshScope()
        }
        super.onResume()
    }

    // The scope, which the rows did not have, because the framework connected after the apps were read: only whether
    // each restricted app is in it changes
    private fun refreshScope() {
        submit {
            val scope = Scope.getScope() ?: return@submit
            post {
                if (!state.scopeUnknown)
                    return@post
                state.scopeUnknown = false
                state.rows = state.rows.map { row ->
                    row.withUnscoped(row.restricted > 0 && Scope.isMissing(row.app, scope))
                }
            }
        }
    }

    override fun onPause() {
        super.onPause()
        Scope.setOnBound(null)
        requireContext().unregisterReceiver(packageChangedReceiver)
    }

    private val packageChangedReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            Log.i(TAG, "Received $intent")
            AppIcons.clear()
            scheduleReload()
        }
    }

    // One load for a burst of changes, like a store updating many apps, instead of one load each
    private val handler = Handler(Looper.getMainLooper())

    private fun scheduleReload() {
        handler.removeCallbacks(reload)
        handler.postDelayed(reload, 500)
    }

    private val reload = Runnable {
        if (isResumed && !isHidden) load()
    }

    override fun onDestroyView() {
        // Without a message with Undo; what changed is saved already
        groupsRow = null
        bulkApps = null
        super.onDestroyView()
    }

    private fun confirmRestrictAll(row: AdapterApp.Row) {
        val app = row.app
        Ui.restrictAll(requireContext(), app) { restrictAll(app) }?.let(::track)
    }

    private fun showGroups(row: AdapterApp.Row) {
        if (groupsRow != null) return
        groupsRow = row
    }

    private fun reopenSheet() {
        val groups = reopenGroups
        val bulk = reopenBulk
        reopenGroups = null
        reopenBulk = false
        if (groups != null)
            state.rows.firstOrNull { state.key(it) == groups }?.let(::showGroups)
        else if (bulk)
            bulk()
    }

    // The sheet closed after changes, with the hooks assigned before and now
    private fun sheetChanged(app: XApp, before: Set<String>, after: Set<String>, available: List<XHook>) {
        val activity = requireActivity()
        val groups = available.mapTo(HashSet()) { it.group }
        val restricted = available.filter { after.contains(it.id) }.mapTo(HashSet()) { it.group }
        assigned(app, available, after)
        run(TAG) { post { load() } }
        val text = resources.getQuantityString(R.plurals.msg_groups_restricted, groups.size,
            app.getLabel(), restricted.size, groups.size)
        val undo = { showUndo(activity, text, app, after, before, available) }
        if (after.isNotEmpty()) run(TAG) { offerScope(activity, listOf(app), undo) } else undo()
    }

    private fun restrictAll(app: XApp) {
        val activity = requireActivity()
        val context = activity.applicationContext
        val available = Data.getAvailable(state.hooks, app, state.collection, null)
        val before = app.assignments.mapTo(HashSet()) { it.id }
        val after = available.mapTo(HashSet()) { it.id }
        val text = getString(R.string.msg_restricted_all, app.getLabel())
        assigned(app, available, after)
        run(TAG) {
            try {
                change(context, app, available, before, after)
                offerScope(activity, listOf(app)) { showUndo(activity, text, app, after, before, available) }
            } finally { post { load() } }
        }
    }

    private fun showUndo(activity: Activity, text: String, app: XApp, after: Set<String>, before: Set<String>, available: List<XHook>) {
        Ui.message(activity, text, activity.getString(R.string.title_undo)) {
            assigned(app, available, before)
            run(TAG) {
                try { change(activity.applicationContext, app, available, after, before) }
                finally { post { load() } }
            }
        }
    }

    private fun assigned(app: XApp, available: List<XHook>, to: Set<String>) {
        state.changes++
        AdapterApp.setAssigned(app, available, to)
    }

    private fun change(context: Context, app: XApp, available: List<XHook>, from: Set<String>, to: Set<String>) {
        val add = ArrayList<String>()
        val remove = ArrayList<String>()
        for (hook in available) {
            val was = from.contains(hook.id)
            val now = to.contains(hook.id)
            if (now && !was) add.add(hook.id) else if (was && !now) remove.add(hook.id)
        }
        val kill = app.stopsAutomatically()
        if (remove.isNotEmpty()) Data.assignHooks(context, remove, app.packageName, app.uid, true, kill && add.isEmpty(), false)
        if (add.isNotEmpty()) Data.assignHooks(context, add, app.packageName, app.uid, false, kill, false)
    }

    private fun bulk() {
        if (bulkApps == null && Data.getGroupNames(state.hooks).isNotEmpty())
            bulkApps = state.shownRows().map { it.app }
    }

    private fun bulk(groups: List<String>, title: String, apps: List<XApp>, assign: Boolean) {
        val activity = requireActivity()
        val context = activity.applicationContext
        val hooks = state.hooks
        val collection = state.collection
        run(TAG) {
            try {
                val done = ArrayList<Bulked>()
                var failure = ""
                for (app in apps) {
                    val available = groups.flatMap { Data.getAvailable(hooks, app, collection, it) }
                    if (available.isNotEmpty()) {
                        val was = app.assignments.mapTo(HashSet()) { it.id }
                        val now = if (assign) available.mapTo(HashSet()) { it.id } else HashSet()
                        try {
                            Data.assign(context, app, available, assign)
                        } catch (ex: Throwable) {
                            // The apps before it are changed, which the message tells too and can undo
                            if (done.isEmpty())
                                throw ex
                            failure = Ui.failure(activity, TAG, ex) + "\n"
                            break
                        }
                        done.add(Bulked(app, available, was, now))
                    }
                }
                val undo = {
                    Ui.message(activity, failure + activity.resources.getQuantityString(
                        if (assign) R.plurals.msg_bulk_added else R.plurals.msg_bulk_removed, done.size, title, done.size),
                        activity.getString(R.string.title_undo)) {
                        done.forEach { assigned(it.app, it.available, it.before) }
                        run(TAG) {
                            try { done.forEach { change(context, it.app, it.available, it.after, it.before) } }
                            finally { post { load() } }
                        }
                    }
                }
                if (assign) offerScope(activity, done.map { it.app }, undo) else undo()
            } finally { post { load() } }
        }
    }

    // The message with Undo follows the question, which would cover it until it times out; adding to the scope shows
    // what to do next in its place
    private fun offerScope(activity: Activity, apps: List<XApp>, undo: () -> Unit) {
        val scope = Scope.getScope()
        val missing = apps.filter { Scope.isMissing(it, scope) }
        if (missing.isEmpty()) {
            undo()
            return
        }
        activity.runOnUiThread {
            // Not for a tab without its view, whose dialog would not be closed with it, see FragmentBase.track
            if (activity.isFinishing || activity.isDestroyed || view == null) {
                undo()
                return@runOnUiThread
            }
            var adding = false
            val dialog = MaterialAlertDialogBuilder(activity)
                .setMessage(scopeOffer(activity, missing))
                .setPositiveButton(R.string.title_add_to_scope) { _, _ ->
                    adding = true
                    addToScope(activity, missing) { post { load() } }
                }
                .setNegativeButton(R.string.title_not_now, null)
                .show()
            track(dialog) { if (!adding) undo() }
        }
    }

    private data class Bulked(val app: XApp, val available: List<XHook>, val before: Set<String>, val after: Set<String>)
}

// What a preference stored as the name of a value, or the default when it has none or the value no longer exists
private inline fun <reified E : Enum<E>> SharedPreferences.getEnum(key: String, default: E): E {
    val name = getString(key, null)
    return enumEntries<E>().firstOrNull { it.name == name } ?: default
}

internal class AppsState(private val prefs: SharedPreferences) {
    fun restore(bundle: Bundle) {
        query = bundle.getString("apps_query", "")
        // The field is shown for the text restored with it
        searchOpen = query.isNotEmpty()
    }

    fun save(bundle: Bundle) {
        bundle.putString("apps_query", query)
    }

    var rows by mutableStateOf<List<AdapterApp.Row>>(emptyList())
    var hooks by mutableStateOf<List<XHook>>(emptyList())
    var collection by mutableStateOf<List<String>>(emptyList())
    var loaded by mutableStateOf(false)
    var loading by mutableStateOf(true)
    var failure by mutableStateOf<String?>(null) // Why there are no apps, see LoadFailed
    var refreshing by mutableStateOf(false)
    var scopeUnknown by mutableStateOf(false)
    var changes by mutableIntStateOf(0)
    // A stored filter which no longer exists falls back to user apps, like the former filter restricted
    var filter by mutableStateOf(prefs.getEnum(PREF_FILTER, AdapterApp.Filter.USER))
        private set
    var sort by mutableStateOf(prefs.getEnum(PREF_SORT, AdapterApp.Sort.NAME))
        private set
    val collapsed = mutableStateListOf<AdapterApp.Section>().apply {
        val saved = prefs.getString(PREF_COLLAPSED, null) ?: ""
        saved.split(',').forEach { name -> AdapterApp.Section.entries.firstOrNull { it.name == name }?.let(::add) }
    }
    var query by mutableStateOf("")
    var searchOpen by mutableStateOf(false)
    var searchClosed by mutableStateOf<Set<AdapterApp.Section>>(emptySet())

    fun updateFilter(value: AdapterApp.Filter) {
        filter = value
        prefs.edit { putString(PREF_FILTER, value.name) }
    }

    fun updateSort(value: AdapterApp.Sort) {
        sort = value
        prefs.edit { putString(PREF_SORT, value.name) }
    }

    fun toggle(section: AdapterApp.Section) {
        if (!collapsed.remove(section)) collapsed.add(section)
        prefs.edit { putString(PREF_COLLAPSED, collapsed.joinToString(",") { it.name }) }
    }

    // Whether the filter and the search show a row, like the bulk action takes them; read only, so the list can call it
    // while it is composed
    private fun shows(): (AdapterApp.Row) -> Boolean {
        var q = query.trim()
        var restricted = false; var unrestricted = false; var system = false; var user = false
        while (q.isNotEmpty()) when (q.first()) {
            '!' -> { restricted = true; q = q.drop(1) }
            '?' -> { unrestricted = true; q = q.drop(1) }
            '#' -> { system = true; q = q.drop(1) }
            '@' -> { user = true; q = q.drop(1) }
            else -> break
        }
        val uid = q.toIntOrNull()
        val queryObject = Ui.Query(q)
        val filter = filter
        return { row ->
            val app = row.app
            filter.includes(app) && !(restricted && !row.isRestricted()) && !(unrestricted && row.isRestricted()) &&
                    !(system && !app.system) && !(user && app.system) &&
                    (q.isEmpty() || app.uid == uid || row.matches(queryObject))
        }
    }

    fun shownRows(): List<AdapterApp.Row> = rows.filter(shows())

    // An app by name and uid, which the same app of another profile does not share
    fun key(row: AdapterApp.Row): String = row.app.packageName + ":" + row.app.uid

    // The list of the sections the rows are in, see AdapterApp.bySection, which the filter and the search leave rows out of
    fun data(sections: Map<AdapterApp.Section, List<AdapterApp.Row>>): List<AppListItem> {
        val shows = shows()
        val searching = query.isNotBlank()
        val items = ArrayList<AppListItem>()
        AdapterApp.Section.entries.forEach { section ->
            val sectionRows = sections.getValue(section).filter(shows)
            if (sectionRows.isEmpty()) return@forEach
            val open = if (searching) section !in searchClosed else section !in collapsed
            items.add(AppListItem.Header(section, sectionRows.size, open))
            if (open) sectionRows.forEachIndexed { index, row ->
                items.add(AppListItem.App(row, section, index == 0, index == sectionRows.lastIndex))
            }
        }
        return items
    }

    fun summary(): AdapterApp.Summary = AdapterApp.Summary.of(rows, filter, System.currentTimeMillis())
}

internal sealed interface AppListItem {
    data class Header(val section: AdapterApp.Section, val count: Int, val expanded: Boolean) : AppListItem
    data class App(val row: AdapterApp.Row, val section: AdapterApp.Section, val first: Boolean, val last: Boolean) : AppListItem
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AppsScreen(
    state: AppsState,
    hidden: Boolean,
    dispatcher: OnBackPressedDispatcher,
    onRefresh: () -> Unit,
    onRetry: () -> Unit,
    onApp: (XApp) -> Unit,
    onLaunch: (XApp) -> Unit,
    onRestrictAll: (AdapterApp.Row) -> Unit,
    onGroups: (AdapterApp.Row) -> Unit,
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
                modifier = Modifier.fillMaxSize(),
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
                                onApp = onApp,
                                onLaunch = onLaunch,
                                onRestrictAll = onRestrictAll,
                                onGroups = onGroups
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
                .padding(start = 20.dp, top = 26.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (state.searchOpen)
                SearchField(
                    query = state.query,
                    hint = stringResource(R.string.title_search_apps),
                    onQueryChange = {
                        state.query = it
                        // Another search opens all sections again
                        state.searchClosed = emptySet()
                    },
                    modifier = Modifier.weight(1f),
                    focusRequester = focusRequester
                )
            else
                Text(
                    text = stringResource(R.string.nav_apps),
                    modifier = Modifier
                        .weight(1f)
                        .semantics { heading() },
                    style = MaterialTheme.typography.headlineMedium.copy(color = MaterialTheme.colorScheme.onSurface)
                )
            SearchToggleButton(state.searchOpen, onToggleSearch)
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

        // How many apps of the filter are restricted and what there is to look at; opens the Activity tab
        if (showOverview)
            OverviewCard(summary, state.filter, onOverview)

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
                        label = {
                            // The count follows the first load; the chips have their title until then
                            Text(
                                if (state.loaded)
                                    stringResource(
                                        R.string.title_count,
                                        stringResource(filterTitle(option)),
                                        counts[option.ordinal]
                                    )
                                else
                                    stringResource(filterTitle(option))
                            )
                        },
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

@Composable
private fun OverviewCard(summary: AdapterApp.Summary, filter: AdapterApp.Filter, onClick: () -> Unit) {
    val restricted = pluralStringResource(
        overviewTitle(filter), summary.total, summary.restricted, summary.total
    )
    val parts = buildList {
        if (summary.review > 0)
            add(pluralStringResource(R.plurals.title_overview_review, summary.review, summary.review))
        if (summary.recent > 0)
            add(pluralStringResource(R.plurals.title_overview_recent, summary.recent, summary.recent))
    }
    val meta = if (parts.isEmpty()) stringResource(R.string.title_overview_none) else parts.joinToString(" · ")
    // Screen readers hear what the card opens, as its description
    val described = stringResource(
        R.string.title_described3,
        stringResource(R.string.title_overview),
        restricted,
        meta
    )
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
                    progress = { summary.percent / 100f },
                    modifier = Modifier.fillMaxSize(),
                    strokeWidth = 6.dp
                )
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
    onApp: (XApp) -> Unit,
    onLaunch: (XApp) -> Unit,
    onRestrictAll: (AdapterApp.Row) -> Unit,
    onGroups: (AdapterApp.Row) -> Unit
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
    val summary = when (item.section) {
        AdapterApp.Section.ATTENTION, AdapterApp.Section.NEW ->
            if (row.error) stringResource(R.string.title_review_error)
            else stringResource(R.string.title_installed_ago, Ui.ago(context, app.installed))
        AdapterApp.Section.RECENT ->
            // What was restricted last, else that the app was restricted, and when
            stringResource(
                R.string.title_pair,
                if (row.used > 0 && row.used >= row.assigned) Groups.getTitle(context, row.usedGroup)
                else stringResource(R.string.title_restrictions_added),
                Ui.ago(context, row.getRecent())
            )
        AdapterApp.Section.ALL -> when {
            row.restricted == 0 -> stringResource(R.string.title_not_restricted)
            row.used > 0 -> stringResource(
                R.string.title_pair,
                Groups.getTitle(context, row.usedGroup),
                Ui.ago(context, row.used)
            )
            else -> stringResource(R.string.title_no_calls)
        }
    }
    val coverage = when {
        row.restricted == 0 -> stringResource(R.string.title_not_restricted)
        row.unscoped -> stringResource(R.string.title_not_in_scope_hint)
        else -> pluralStringResource(R.plurals.title_groups_restricted, row.groups, row.restricted, row.groups)
    }
    val persistentLabel = stringResource(R.string.badge_persistent)
    val launchLabel = stringResource(R.string.menu_launch)
    val groupsLabel = stringResource(R.string.title_groups)
    val showGroupsLabel = stringResource(R.string.title_show_groups)
    val actionText = stringResource(
        if (row.canRestrictAll()) R.string.title_restrict_all_groups else R.string.title_review
    )
    // Screen readers tell which app the button is for
    val actionDescription = stringResource(R.string.title_described, actionText, appName)
    val review = item.section == AdapterApp.Section.ATTENTION || item.section == AdapterApp.Section.NEW
    val action: @Composable () -> Unit = {
        if (review)
            Button(
                onClick = { if (row.canRestrictAll()) onRestrictAll(row) else onApp(app) },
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
            CoveragePill(row, coverage, showGroupsLabel) { onGroups(row) }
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
                .semantics {
                    // Screen readers offer the groups of the app too
                    customActions = listOf(
                        CustomAccessibilityAction(groupsLabel) {
                            onGroups(row)
                            true
                        }
                    )
                }
        ) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 66.dp)
                    .padding(start = 16.dp, top = if (badge) 18.dp else 11.dp, end = 14.dp, bottom = 11.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AppIcon(app.packageName, app.icon, 42.dp)
                Column(Modifier.weight(1f).padding(start = 12.dp)) {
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

// How much of the app is restricted: all groups on the secondary color, some on the warning color, none in grey;
// screen readers get the words, and tapping it shows the groups of the app, see GroupsSheet
@Composable
private fun CoveragePill(
    row: AdapterApp.Row,
    description: String,
    showGroups: String,
    onClick: () -> Unit
) {
    // An app outside the scope is not restricted at all, like one which restricts some groups only
    val (background, foreground) = when {
        row.restricted == 0 ->
            MaterialTheme.colorScheme.surfaceContainerHigh to MaterialTheme.colorScheme.onSurfaceVariant
        !row.unscoped && row.restricted >= row.groups ->
            MaterialTheme.colorScheme.secondaryContainer to MaterialTheme.colorScheme.onSecondaryContainer
        else -> themeColor(R.attr.colorWarningContainer) to themeColor(R.attr.colorOnWarningContainer)
    }
    val text = when {
        row.restricted == 0 -> stringResource(R.string.title_off)
        row.unscoped -> stringResource(R.string.title_not_in_scope)
        // The digits of the language shown, read so the pill follows a change of the language
        else -> String.format(LocalConfiguration.current.locales[0], "%d/%d", row.restricted, row.groups)
    }
    val described = stringResource(R.string.title_described, description, showGroups)
    Box(
        Modifier
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .semantics(mergeDescendants = true) { contentDescription = described },
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier
                .heightIn(min = 26.dp)
                .clip(CircleShape)
                .background(background)
                .clearAndSetSemantics {}
                .padding(horizontal = 10.dp, vertical = 2.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text,
                style = MaterialTheme.typography.labelMedium.copy(
                    color = foreground,
                    fontWeight = FontWeight.Bold
                )
            )
        }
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
    val filterText = stringResource(
        R.string.title_count,
        stringResource(filterTitle(state.filter)),
        counts[state.filter.ordinal]
    )
    val subtitle = stringResource(
        R.string.title_pair,
        stringResource(R.string.title_compact_apps, summary.restricted, summary.total),
        filterText
    )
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
                    val text = stringResource(
                        R.string.title_count,
                        stringResource(filterTitle(option)),
                        counts[option.ordinal]
                    )
                    DropdownMenuItem(
                        text = { Text(text) },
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
