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

// What hooks did: the last restriction of each hook per app, and hooks which failed; of all apps or of one app.
// The screen is the Activity tab of the main screen and the log of one app, see ActivityLog.
class FragmentLog : FragmentBase() {
    private var only: String? = null
    private var onlyUid = -1
    private var label: String? = null
    private lateinit var state: LogState
    // Back closes the search of the tab shown only
    private var hiddenNow by mutableStateOf(false)

    companion object {
        private const val TAG = "XLua.Log"
        private const val ARG_PACKAGE = "package"
        private const val ARG_UID = "uid"
        private const val ARG_LABEL = "label"

        // The log of one app, see ActivityLog
        @JvmStatic
        fun forApp(packageName: String?, uid: Int, label: String?): FragmentLog {
            val args = Bundle()
            args.putString(ARG_PACKAGE, packageName)
            args.putInt(ARG_UID, uid)
            args.putString(ARG_LABEL, label)
            return FragmentLog().apply { arguments = args }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        arguments?.let { args ->
            only = args.getString(ARG_PACKAGE)
            onlyUid = args.getInt(ARG_UID, -1)
            label = args.getString(ARG_LABEL)
        }
        // Keeps the search and the rows shown in full when the screen is recreated
        state = ViewModelProvider(this)[LogState::class.java]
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
        return ComposeView(requireContext()).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                DoppelTheme {
                    LogScreen(
                        only = only,
                        label = label,
                        state = state,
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
                        }
                    )
                }
            }
        }
    }

    override fun load() {
        val context = requireContext()
        val appContext = context.applicationContext
        val only = this.only
        val onlyUid = this.onlyUid
        if (!state.loadedOnce)
            state.loading = true
        submit {
            try {
                val apps = HashMap<String, XApp>()
                val groups = HashMap<String, String>() // By hook id, of the hooks available
                val errors = ArrayList<Entry>()
                // The log of one app needs only that app; restrictions of other apps are left out, like of uninstalled apps
                val list = ArrayList<XApp>()
                if (only == null)
                    list.addAll(Data.getApps(appContext))
                else {
                    val app = Data.getApp(appContext, only, onlyUid)
                    if (app != null)
                        list.add(app)
                }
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
    // Either the hooks which failed, or the restrictions of a day by its start, or all of both
    internal var errorsOnly by mutableStateOf(saved.get<Boolean>(STATE_ERRORS) ?: false)
        private set
    internal var day by mutableStateOf(saved.get<Long>(STATE_DAY))
        private set
    internal var queryOpen by mutableStateOf(saved.get<Boolean>(STATE_SEARCH) ?: false)
    internal var query by mutableStateOf(saved.get<String>(STATE_QUERY) ?: "")
    internal var loading by mutableStateOf(true)
    internal var failure by mutableStateOf<String?>(null) // Why there is no log, see LoadFailed
    internal var refreshing by mutableStateOf(false)
    internal var loadedOnce by mutableStateOf(false)
    internal var entries by mutableStateOf<List<Entry>>(emptyList())
    internal var errors by mutableStateOf<List<Entry>>(emptyList())
    // The key of the entry whose error is shown in full, see entryKey
    internal var detail by mutableStateOf(saved.get<String>(STATE_DETAIL))
    // The key of the entry whose values are shown in full
    internal var values by mutableStateOf(saved.get<String>(STATE_VALUES))
        private set
    internal val expanded = mutableStateListOf<String>().apply {
        saved.get<ArrayList<String>>(STATE_EXPANDED)?.let { addAll(it) }
    }

    internal fun showAll() = show(errors = false, start = null)

    internal fun showErrors() = show(errors = true, start = null)

    internal fun showDay(start: Long) = show(errors = false, start = start)

    private fun show(errors: Boolean, start: Long?) {
        errorsOnly = errors
        day = start
        saved[STATE_ERRORS] = errors
        saved[STATE_DAY] = start
    }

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
        private const val STATE_ERRORS = "errors"
        private const val STATE_DAY = "day"
        private const val STATE_DETAIL = "detail"
        private const val STATE_VALUES = "values"
        private const val STATE_SEARCH = "search"
        private const val STATE_QUERY = "query"
        private const val STATE_EXPANDED = "expanded"
    }
}
