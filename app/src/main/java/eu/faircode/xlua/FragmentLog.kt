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
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider

// What hooks did: the last restriction of each hook per app, and hooks which failed, see LogScreen. The Activity tab of the
// main screen, or the same above the page of an app, with that app chosen, see ActivityLog.
class FragmentLog : FragmentBase() {
    private var from: String? = null // The app whose page is below
    private lateinit var state: LogState
    // Back closes the search of the tab shown only
    private var hiddenNow by mutableStateOf(false)

    companion object {
        private const val TAG = "XLua.Log"
        private const val ARG_PACKAGE = "package"

        // Above the page of an app, see ActivityLog
        @JvmStatic
        fun forApp(packageName: String?): FragmentLog {
            val args = Bundle()
            args.putString(ARG_PACKAGE, packageName)
            return FragmentLog().apply { arguments = args }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        from = arguments?.getString(ARG_PACKAGE)
        // Keeps the search, the app chosen and the rows shown in full when the screen is recreated
        state = ViewModelProvider(this)[LogState::class.java]
        if (savedInstanceState == null && from != null)
            state.choose(from)
        hiddenNow = isHidden
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        hiddenNow = hidden
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val dispatcher = requireActivity().onBackPressedDispatcher
        val bar = (requireActivity() as? ActivityMain)?.bar
        return ComposeView(requireContext()).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                DoppelTheme {
                    LogScreen(
                        state = state,
                        bar = bar,
                        over = from != null,
                        hidden = hiddenNow,
                        dispatcher = dispatcher,
                        onBack = { dispatcher.onBackPressed() },
                        onRefresh = {
                            state.refreshing = true
                            load()
                        },
                        onRetry = {
                            state.failure = null
                            load()
                        },
                        onOpenApp = ::openApp
                    )
                }
            }
        }
    }

    // The page of the app with the hook. The one below is shown again instead of another one on top of the log; it takes the
    // hook only, so another app gets a page of its own.
    private fun openApp(entry: Entry) {
        val intent = ActivityApp.getIntent(requireContext(), entry.app.packageName, entry.app.uid, entry.hook)
        if (entry.app.packageName == from)
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        startActivity(intent)
    }

    override fun load() {
        val context = requireContext()
        val appContext = context.applicationContext
        if (!state.loadedOnce)
            state.loading = true
        submit {
            try {
                val apps = HashMap<String, XApp>()
                val groups = HashMap<String, String>() // By hook id, of the hooks available
                val errors = ArrayList<Entry>()
                // Restrictions of other apps are left out, like of uninstalled ones
                val list = Data.getApps(appContext)
                for (app in list) {
                    apps[app.packageName + ":" + app.uid] = app
                    for (assignment in app.assignments) {
                        groups[assignment.id] = assignment.group
                        if (assignment.exception != null) {
                            val entry = Entry()
                            entry.app = app
                            entry.hook = assignment.id
                            entry.group = assignment.group
                            // The time of the last error, see XProvider.Report.write; a restriction can be later
                            entry.time = assignment.installed
                            entry.exception = assignment.exception
                            errors.add(entry)
                        }
                    }
                }

                val entries = ArrayList<Entry>()
                Data.getLog(appContext).use { cursor ->
                    while (cursor.moveToNext()) {
                        val pkg = cursor.getString(cursor.getColumnIndexOrThrow("package"))
                        val uid = cursor.getInt(cursor.getColumnIndexOrThrow("uid"))
                        val app = apps[pkg + ":" + uid] ?: continue // Uninstalled
                        val entry = Entry()
                        entry.app = app
                        entry.hook = cursor.getString(cursor.getColumnIndexOrThrow("hook"))
                        entry.time = cursor.getLong(cursor.getColumnIndexOrThrow("used"))
                        entry.oldValue = cursor.getString(cursor.getColumnIndexOrThrow("old"))
                        entry.newValue = cursor.getString(cursor.getColumnIndexOrThrow("new"))
                        entry.group = groups[entry.hook]
                        entries.add(entry)
                    }
                }
                errors.sortByDescending { it.time }
                val localized = ApplicationEx.localized(appContext)
                for (entry in entries)
                    entry.prepare(localized)
                for (entry in errors)
                    entry.prepare(localized)

                post {
                    state.entries = entries
                    state.errors = errors
                    state.apps = list.associateBy { it.packageName }
                    state.loadedOnce = true
                    state.failure = null
                    state.loading = false
                    state.refreshing = false
                }
            } catch (ex: Throwable) {
                post {
                    state.loading = false
                    state.refreshing = false
                }
                loadError(TAG, ex, state.loadedOnce) { state.failure = it }
            }
        }
    }
}

internal class Entry {
    lateinit var app: XApp
    lateinit var hook: String
    var group: String? = null
    var time: Long = 0
    var oldValue: String? = null
    var newValue: String? = null
    var exception: String? = null
    val changes: ValueChanges? by lazy { ValueChanges.of(oldValue, newValue) }
    private var haystack: Ui.Haystack? = null

    // Lower-cased once, since a search matches each entry for each letter typed; made by the load, which is not on the
    // main thread, so the first letter typed does not wait for the thousands of entries
    fun prepare(context: Context): Ui.Haystack {
        var haystack = this.haystack
        if (haystack == null) {
            haystack = Ui.Haystack(
                app.getLabel(),
                app.packageName,
                hook,
                group,
                group?.let { Groups.getTitle(context, it) }
            )
            this.haystack = haystack
        }
        return haystack
    }

    fun matches(context: Context, query: Ui.Query): Boolean = prepare(context).has(query)
}

// Not private, since the ViewModel factory creates it by reflection
class LogState(private val saved: SavedStateHandle) : ViewModel() {
    // The package name of the app whose activity is shown, else of all apps
    internal var app by mutableStateOf(saved.get<String>(STATE_APP))
        private set
    internal var queryOpen by mutableStateOf(saved.get<Boolean>(STATE_SEARCH) ?: false)
    internal var query by mutableStateOf(saved.get<String>(STATE_QUERY) ?: "")
    internal var loading by mutableStateOf(true)
    internal var failure by mutableStateOf<String?>(null) // Why there is no log, see LoadFailed
    internal var refreshing by mutableStateOf(false)
    internal var loadedOnce by mutableStateOf(false)
    internal var entries by mutableStateOf<List<Entry>>(emptyList())
    internal var errors by mutableStateOf<List<Entry>>(emptyList())
    internal var apps by mutableStateOf<Map<String, XApp>>(emptyMap()) // By package name
    // The key of the entry whose error is shown in full, see entryKey
    internal var detail by mutableStateOf(saved.get<String>(STATE_DETAIL))
    // The key of the entry whose values are shown in full
    internal var values by mutableStateOf(saved.get<String>(STATE_VALUES))
        private set
    internal val expanded = mutableStateListOf<String>().apply {
        saved.get<ArrayList<String>>(STATE_EXPANDED)?.let { addAll(it) }
    }

    internal fun choose(packageName: String?) {
        app = packageName
        saved[STATE_APP] = packageName
    }

    internal fun label(packageName: String): String = apps[packageName]?.getLabel() ?: packageName

    internal fun updateDetail(key: String?) {
        detail = key
        saved[STATE_DETAIL] = key
    }

    internal fun updateValues(key: String?) {
        values = key
        saved[STATE_VALUES] = key
    }

    internal fun updateQuery(text: String) {
        query = text
        saved[STATE_QUERY] = text
    }

    internal fun updateSearchOpen(open: Boolean) {
        queryOpen = open
        saved[STATE_SEARCH] = open
    }

    internal fun toggleExpanded(key: String) {
        if (!expanded.remove(key))
            expanded.add(key)
        saved[STATE_EXPANDED] = ArrayList(expanded)
    }

    companion object {
        private const val STATE_APP = "app"
        private const val STATE_DETAIL = "detail"
        private const val STATE_VALUES = "values"
        private const val STATE_SEARCH = "search"
        private const val STATE_QUERY = "query"
        private const val STATE_EXPANDED = "expanded"
    }
}
