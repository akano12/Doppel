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

private const val STATE_BULK = "apps_bulk"

class FragmentApps : FragmentBase() {
    private lateinit var state: AppsState
    private var hiddenNow by mutableStateOf(false)
    // The shown apps of the sheet of groups for them, while it is open
    private var bulkApps by mutableStateOf<List<XApp>?>(null)
    // The sheet was open before a recreation, like for dark mode, and is opened again once the apps are loaded
    private var reopenBulk = false
    private val scopeRequests = ScopeRequests()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        state = AppsState(ApplicationEx.getPreferences(requireContext())).apply {
            savedInstanceState?.let { restore(it) }
        }
        reopenBulk = savedInstanceState?.getBoolean(STATE_BULK) ?: false
        hiddenNow = isHidden
    }

    override fun onSaveInstanceState(outState: Bundle) {
        state.save(outState)
        outState.putBoolean(STATE_BULK, bulkApps != null || reopenBulk)
        super.onSaveInstanceState(outState)
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        hiddenNow = hidden
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        val context = requireContext()
        val bar = (requireActivity() as ActivityMain).bar
        return ComposeView(context).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                DoppelTheme {
                    AppsScreen(
                        state = state,
                        bar = bar,
                        hidden = hiddenNow,
                        dispatcher = requireActivity().onBackPressedDispatcher,
                        onRefresh = { state.refreshing = true; load() },
                        onRetry = { state.failure = null; state.loading = true; load() },
                        onApp = { app -> startActivity(ActivityApp.getIntent(context, app.packageName, app.uid)) },
                        onLaunch = { app -> Ui.launch(requireActivity(), app.packageName, app.getLabel()) },
                        onRestrict = ::toggle,
                        onBulk = ::bulk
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
                        inScope = Scope.isIn(app, scope)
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
    // each app is in it changes
    private fun refreshScope() {
        submit {
            val scope = Scope.getScope() ?: return@submit
            post {
                if (!state.scopeUnknown)
                    return@post
                state.scopeUnknown = false
                state.rows = state.rows.map { row -> row.withScope(Scope.isIn(row.app, scope)) }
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
        bulkApps = null
        super.onDestroyView()
    }

    private fun reopenSheet() {
        if (reopenBulk) {
            reopenBulk = false
            bulk()
        }
    }

    // The button of a row. The scope comes first: a restriction does nothing outside it, so the framework is asked to add
    // the app and nothing is restricted before it did. In the scope, or when that cannot be told, all groups are
    // restricted, or the restrictions removed when all are. The app stays in the scope without them, so restricting it
    // again needs no approval
    private fun toggle(row: AdapterApp.Row) {
        if (row.inScope == false) {
            askOrWarn(listOf(row.app))
            return
        }
        val restrict = !row.allRestricted()
        val text = if (restrict) R.string.msg_restricted_all else R.string.msg_removed_all
        apply(requireActivity(), listOf(changed(row.app, restrict)), getString(text, row.app.getLabel()))
    }

    // Asks for the scope of apps, to restrict all their groups or the given ones once they are in it. An app with the
    // integrity protection of Google Play can crash in the scope, which its page tells too, so that comes before the
    // request, and the other apps can be asked for without it. cancelled runs when nothing is asked
    private fun askOrWarn(apps: List<XApp>, groups: Set<String>? = null, cancelled: () -> Unit = {}) {
        val context = requireContext().applicationContext
        val waiting = state.waiting
        run(TAG) {
            val warned = apps.filter { it.packageName !in waiting && Protection.detects(context, it.packageName) }
            post {
                if (warned.isEmpty())
                    askScope(apps, groups)
                else if (hasDialog())
                    cancelled()
                else {
                    val others = apps.filter { it !in warned }
                    var asked = false
                    fun ask(chosen: List<XApp>) {
                        asked = true
                        askScope(chosen, groups)
                    }

                    val labels = warned.map { it.getLabel() }
                    val dialog = MaterialAlertDialogBuilder(requireContext())
                        .setTitle(labels.singleOrNull())
                        .setMessage(
                            if (labels.size == 1) getString(R.string.title_integrity_protection)
                            else getString(R.string.title_integrity_protection_apps) + "\n\n" + names(requireContext(), labels)
                        )
                        .setPositiveButton(R.string.title_restrict) { _, _ -> ask(apps) }
                        .setNegativeButton(if (others.isEmpty()) android.R.string.cancel else R.string.title_leave_out) { _, _ ->
                            if (others.isNotEmpty())
                                ask(others)
                        }
                        .show()
                    track(dialog) { if (!asked) cancelled() }
                }
            }
        }
    }

    private fun askScope(apps: List<XApp>, groups: Set<String>?) {
        val activity = requireActivity()
        val request = scopeRequests.ask(apps, groups)
        state.waiting = scopeRequests.packages()
        addToScope(activity, request.apps) { added, failure ->
            // Not post, which does nothing when the tab is gone, since the user can approve in a notification after leaving
            // it: the apps should not be in the scope without what was asked for them
            activity.runOnUiThread {
                if (failure == null)
                    approved(activity, scopeRequests.added(added))
                else if (scopeRequests.failed(request))
                    Ui.message(activity, failure)
                state.waiting = scopeRequests.packages()
            }
        }
    }

    // The framework added the apps to the scope, so now they are restricted. One which had restrictions already, like of a
    // restored backup, keeps them as they are when all groups were asked for, and gets the groups chosen for it in addition.
    // The tab can be gone, so with the activity it was on
    private fun approved(activity: Activity, apps: List<ScopeRequests.Wanted>) {
        val wanted = apps.associateBy { it.app.packageName }
        state.changes++
        state.rows = state.rows.map { if (it.app.packageName in wanted) it.withScope(true) else it }
        // By the rows of now, since the apps can be loaded again while the request is open
        val restrict = state.rows.mapNotNull { row ->
            val app = wanted[row.app.packageName]?.takeIf { it.app.uid == row.app.uid }
            when {
                app == null -> null
                app.all && row.restricted == 0 -> changed(row.app, true)
                app.groups.isNotEmpty() -> changed(row.app, true, app.groups)
                else -> null
            }
        }.filterNot { it.before.containsAll(it.after) }
        if (restrict.isEmpty()) {
            post { load() }
            return
        }
        val text = if (apps.any { it.all })
            activity.getString(R.string.msg_restricted_all, names(activity, restrict.map { it.app.getLabel() }))
        else {
            val groups = apps.flatMapTo(LinkedHashSet()) { it.groups }.map { Groups.getTitle(activity, it) }
            activity.resources.getQuantityString(
                R.plurals.msg_bulk_added, restrict.size, names(activity, groups), restrict.size
            )
        }
        apply(activity, restrict, text)
    }

    // All groups of an app restricted, or none; or only the given groups, the others stay as they are
    private fun changed(app: XApp, restrict: Boolean, groups: Set<String>? = null): Changed {
        val available = Data.getAvailable(state.hooks, app, state.collection, null)
            .filter { groups == null || it.group in groups }
        return Changed(
            app, available, app.assignments.mapTo(HashSet()) { it.id },
            if (restrict) available.mapTo(HashSet()) { it.id } else HashSet()
        )
    }

    private fun apply(activity: Activity, changes: List<Changed>, text: String) {
        show(changes) { it.after }
        // Not run, which does nothing when the tab is gone, see askScope
        Ui.submit(Ui.Task {
            try {
                changes.forEach { change(activity.applicationContext, it.app, it.available, it.before, it.after) }
                showUndo(activity, text, changes)
            } finally { post { load() } }
        }) { ex -> Ui.error(activity, TAG, ex) }
    }

    private fun showUndo(activity: Activity, text: String, changes: List<Changed>) {
        Ui.message(activity, text, activity.getString(R.string.title_undo)) {
            show(changes) { it.before }
            run(TAG) {
                try { changes.forEach { change(activity.applicationContext, it.app, it.available, it.after, it.before) } }
                finally { post { load() } }
            }
        }
    }

    // The rows show changes at once, not only when they are saved and all apps are loaded again. By name and uid, since the
    // apps can be loaded again before an Undo
    private fun show(changes: List<Changed>, to: (Changed) -> Set<String>) {
        state.changes++
        val byApp = changes.associateBy { it.app.packageName to it.app.uid }
        val availability = AdapterApp.Availability(state.hooks, state.collection)
        state.rows = state.rows.map { row ->
            val change = byApp[row.app.packageName to row.app.uid] ?: return@map row
            AdapterApp.setAssigned(row.app, change.available, to(change))
            AdapterApp.Row.summarize(row.app, availability).withScope(row.inScope)
        }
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

    // Like the button of a row: apps outside the scope are asked for first, once for all of them, and the others are
    // restricted at once. Removing needs no scope
    private fun bulk(groups: List<String>, title: String, apps: List<XApp>, assign: Boolean) {
        val activity = requireActivity()
        val context = activity.applicationContext
        val hooks = state.hooks
        val collection = state.collection
        run(TAG) {
            try {
                val scope = if (assign) Scope.getScope() else null
                val (outside, others) = apps.partition { Scope.isMissing(it, scope) }
                val ask = outside.filter { app -> groups.any { Data.getAvailable(hooks, app, collection, it).isNotEmpty() } }
                val done = ArrayList<Changed>()
                var failure = ""
                for (app in others) {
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
                        done.add(Changed(app, available, was, now))
                    }
                }
                val undo = {
                    showUndo(activity, failure + activity.resources.getQuantityString(
                        if (assign) R.plurals.msg_bulk_added else R.plurals.msg_bulk_removed, done.size, title, done.size), done)
                }
                if (ask.isEmpty() || failure.isNotEmpty())
                    undo()
                else
                    activity.runOnUiThread {
                        // The message with Undo comes when nothing is asked, else what to do next shows in its place. A tab
                        // without its view cannot ask, see FragmentBase.track
                        val undoDone = { if (done.isNotEmpty()) undo() }
                        if (activity.isFinishing || activity.isDestroyed || view == null)
                            undoDone()
                        else
                            askOrWarn(ask, groups.toSet(), undoDone)
                    }
            } finally { post { load() } }
        }
    }

    // The hooks assigned to an app before and after a change of the available ones
    private class Changed(val app: XApp, val available: List<XHook>, val before: Set<String>, val after: Set<String>)
}

// The apps the framework was asked to add to the scope and gave no answer for yet. It drops a request which is still open
// when a newer one comes, so each request has the apps of the ones before it too: tapping several apps in a row asks for all
// of them, and one approval adds them all. Used on the main thread
internal class ScopeRequests {
    class Request(val number: Int, val apps: List<XApp>)

    // What to restrict in an app once it is in the scope: all groups, these groups, or both when it was asked for twice
    class Wanted(val app: XApp, val all: Boolean, val groups: Set<String>)

    private val open = LinkedHashMap<String, Wanted>()
    private val declined = HashMap<String, Wanted>()
    private var last = 0

    fun packages(): Set<String> = open.keys.toSet()

    // For all groups without groups
    fun ask(apps: List<XApp>, groups: Set<String>? = null): Request {
        for (app in apps) {
            val before = open[app.packageName]
            open[app.packageName] =
                Wanted(app, groups == null || before?.all == true, before?.groups.orEmpty() + groups.orEmpty())
            declined.remove(app.packageName)
        }
        return Request(++last, open.values.map { it.app })
    }

    // The apps which waited for an answer that added packages, which can be some of those asked for, see Scope.add
    fun added(packages: List<String>): List<Wanted> = packages.mapNotNull { open.remove(it) ?: declined.remove(it) }

    // No app of a failed request waits anymore; false for a dropped request, for whose apps the newer one asks. Vector fails
    // a request for each app declined, without telling which, and can still add the others, so what they get is kept
    fun failed(request: Request): Boolean {
        if (request.number != last)
            return false
        declined.putAll(open)
        open.clear()
        return true
    }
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
    var waiting by mutableStateOf<Set<String>>(emptySet()) // The packages the framework was asked to add to the scope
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
