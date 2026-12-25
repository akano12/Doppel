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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch
import kotlin.enums.enumEntries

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
