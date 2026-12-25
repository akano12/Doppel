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

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.util.Log
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import kotlinx.coroutines.launch
import java.util.IdentityHashMap

private const val TAG = "XLua.App"
private const val STATE_DIRTY = "dirty"
private const val STATE_EXPANDED = "expanded"
private const val STATE_QUERY = "query"
private const val STATE_FAILED = "failed"

// Restrictions of one app, by group
class ActivityApp : ActivityBase() {
    companion object {
        const val EXTRA_PACKAGE = "package"
        const val EXTRA_UID = "uid"
        private const val EXTRA_HOOK = "hook"

        // Settings of an app which are no fake values, see ActivityValues
        private val OPTIONS = setOf(Data.FORCE_STOP, Data.NOTIFY)

        @JvmStatic
        fun getIntent(context: Context, packageName: String, uid: Int): Intent {
            return Intent(context, ActivityApp::class.java).apply {
                putExtra(EXTRA_PACKAGE, packageName)
                putExtra(EXTRA_UID, uid)
            }
        }

        // With the group of the hook expanded and the hook highlighted, like a restriction tapped in the log
        @JvmStatic
        fun getIntent(context: Context, packageName: String, uid: Int, hook: String?): Intent {
            return getIntent(context, packageName, uid).putExtra(EXTRA_HOOK, hook)
        }
    }

    private lateinit var state: AppState

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val packageName = intent.getStringExtra(EXTRA_PACKAGE) ?: run {
            finish()
            return
        }
        state = AppState(packageName, intent.getIntExtra(EXTRA_UID, -1))
        if (savedInstanceState == null)
            // Not again when the screen is restored
            state.reveal = intent.getStringExtra(EXTRA_HOOK)
        else {
            // The restart still needed, the open groups and the search, also after the process was ended in the
            // background; the search is shown again without the keyboard, like before
            state.dirty = savedInstanceState.getBoolean(STATE_DIRTY)
            savedInstanceState.getStringArrayList(STATE_EXPANDED)?.let { state.expanded = it.toSet() }
            state.text = savedInstanceState.getString(STATE_QUERY) ?: ""
            state.searching = state.text.isNotEmpty()
            state.failed = savedInstanceState.getString(STATE_FAILED)
        }

        setContentView(ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                DoppelTheme {
                    AppScreen(
                        state = state,
                        dispatcher = onBackPressedDispatcher,
                        onBack = { onBackPressedDispatcher.onBackPressed() },
                        onRetry = {
                            state.failure = null
                            state.loading = true
                            load()
                        },
                        onLog = {
                            startActivity(ActivityLog.getIntent(this@ActivityApp, state.packageName, state.uid, state.label))
                        },
                        onAppInfo = ::showAppInfo,
                        onReport = {
                            startActivity(ActivityReport.getIntent(this@ActivityApp, state.packageName, state.uid))
                        },
                        onLaunch = { Ui.launch(this@ActivityApp, state.packageName, state.label) },
                        onValues = {
                            state.app?.let { app ->
                                startActivity(ActivityValues.getIntent(this@ActivityApp, app.packageName, state.label))
                            }
                        },
                        onRestrictAll = ::restrictAll,
                        onSection = ::toggleSection,
                        onToggle = ::toggleExpand,
                        onGroup = ::toggleGroup,
                        onHook = ::toggleHook,
                        onScope = ::toggleScope,
                        onForceStop = ::writeForceStop,
                        onNotify = ::writeNotify,
                        onForceStopNow = ::forceStop,
                        onShowErrors = { state.failed = it }
                    )
                }
            }
        })
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putBoolean(STATE_DIRTY, state.dirty)
        outState.putStringArrayList(STATE_EXPANDED, ArrayList(state.expanded))
        outState.putString(STATE_QUERY, state.text)
        outState.putString(STATE_FAILED, state.failed)
    }

    private fun load() {
        val context = applicationContext
        val started = state.changes
        submit {
            try {
                val app = Data.getApp(context, state.packageName, state.uid)
                if (app == null) {
                    // The service gives no app on an error too, which should not close the screen
                    val installed = isInstalled(context, state.packageName, state.uid)
                    postUnlessGone {
                        // Uninstalled meanwhile, like with App info: its restrictions cannot be changed anymore
                        if (state.app != null && !installed) {
                            finish()
                            return@postUnlessGone
                        }
                        state.loading = false
                        val text = getString(R.string.msg_app_not_found, state.packageName)
                        if (state.loaded)
                            Ui.message(this, text)
                        else
                            state.failure = text
                    }
                    return@submit
                }
                val hooks = Data.getAvailable(Data.getHooks(context), app, Data.getCollection(context), null)
                val settings = Data.getSettings(context, app.packageName)
                val notify = settings[Data.NOTIFY].toBoolean()
                // The fake values of the app itself, the rest come from the values for all apps;
                // a value and its mode count once
                val own = HashSet<String>()
                for (name in settings.keys)
                    if (name !in OPTIONS)
                        own.add(FakeIds.baseKey(name))
                val values = own.size
                // Most system apps cannot be opened
                val launchable = context.packageManager.getLaunchIntentForPackage(app.packageName) != null
                val version = getVersionName(context, app.packageName)
                val integrity = Protection.detects(context, app.packageName)
                val crashed = getCrashed(context, app)
                postUnlessGone {
                    // Changed while loading, which was sent after the data was read, on the same background thread;
                    // loading again shows the change, else the switches would go back
                    if (state.changes != started)
                        load()
                    else
                        show(app, hooks, notify, values, launchable, version, integrity, crashed)
                }
            } catch (ex: Throwable) {
                if (state.loaded)
                    Ui.error(this, TAG, ex) {
                        if (!isDestroyed)
                            load()
                    }
                else {
                    val text = Ui.failure(this, TAG, ex)
                    postUnlessGone {
                        state.loading = false
                        state.failure = text
                    }
                }
            }
        }
    }

    private fun show(
        app: XApp,
        hooks: List<XHook>,
        notify: Boolean,
        values: Int,
        launchable: Boolean,
        version: String?,
        integrity: Boolean,
        crashed: Long
    ) {
        state.app = app
        state.uid = app.uid
        state.label = app.getLabel()
        state.notify = notify
        state.values = values
        state.launchable = launchable
        state.version = version
        state.integrity = integrity
        state.crashed = crashed

        // Group the hooks
        val grouped = LinkedHashMap<String, MutableList<XHook>>()
        for (hook in hooks)
            grouped.getOrPut(hook.group) { ArrayList() }.add(hook)
        state.names.clear()
        state.grouped = grouped
        state.sections = groupsBySection(this, grouped.keys)
            .entries.map { it.key to it.value }
        state.hasValues = hooks.any { it.settings.isNotEmpty() }

        refreshScope()
        state.loading = false
        state.loaded = true
        state.failure = null
        state.tick++
    }

    private fun refreshScope() {
        val app = state.app ?: return
        val pkg = app.packageName
        if (!Scope.available() || app.isSystemServer() || BuildConfig.APPLICATION_ID == pkg) {
            state.scopeVisible = false
            return
        }
        submit {
            val inScope = Scope.inScope(pkg)
            postUnlessGone {
                if (state.app?.packageName == pkg)
                    setScope(inScope)
            }
        }
    }

    // In the scope, what was turned on outside it is restricted now
    private fun setScope(inScope: Boolean) {
        val waited = state.tellScope(inScope)
        if (waited.isNotEmpty())
            assign(state.grouped.values.flatten().filter { it.id in waited }, true)
    }

    // Asks the framework to add the app to its scope, which asks the user. The box and the hooks to restrict with it wait
    // for the answer, since a restriction does nothing outside the scope
    private fun askScope(hooks: List<XHook>) {
        val app = state.app ?: return
        state.wait(hooks)
        val request = ++state.scopeRequests
        addToScope(this, listOf(app)) { added, failure ->
            if (app.packageName in added)
                // Also when the screen is gone, since the user can approve in a notification after leaving it: the app
                // should not be in the scope without what was turned on for it
                runOnUiThread {
                    state.dirty = !app.stopsAutomatically()
                    state.tick++
                    setScope(true)
                }
            else if (failure != null)
                postUnlessGone {
                    // LSPosed fails a request still open when a newer one comes, which reports for itself (Vector drops
                    // it unanswered)
                    if (request == state.scopeRequests) {
                        state.stopWaiting()
                        Ui.message(this, failure)
                    }
                }
        }
    }

    // Turning it on asks the framework (which asks the user) and shows the real state in the callback;
    // turning it off removes the app
    private fun toggleScope(checked: Boolean) {
        val app = state.app ?: return
        val pkg = app.packageName
        if (checked)
            askScope(emptyList())
        else {
            state.scopeChecked = false
            scopeChanged {
                Scope.remove(pkg)
                // A removal which failed leaves the app in the scope, which the box must show
                val inScope = Scope.inScope(pkg)
                postUnlessGone {
                    if (state.app?.packageName == pkg)
                        setScope(inScope)
                }
            }
        }
    }

    // A scope change applies when the app's process next starts, like a restriction: the app is stopped after the
    // change when it is stopped automatically, else the restart hint shows
    private fun scopeChanged(change: () -> Unit) {
        val app = state.app ?: return
        state.dirty = !app.stopsAutomatically()
        state.tick++
        val context = applicationContext
        run(TAG) {
            change()
            if (app.stopsAutomatically())
                Data.forceStop(context, app)
        }
    }

    private fun writeForceStop(checked: Boolean) {
        val app = state.app ?: return
        app.forceStop = checked
        state.changes++
        state.tick++
        val context = applicationContext
        run(TAG) {
            try {
                Data.putSettingBoolean(context, app.packageName, Data.FORCE_STOP, checked)
            } catch (ex: Throwable) {
                // Else the checkbox shows the change which was not stored
                postUnlessGone { load() }
                throw ex
            }
        }
    }

    // Read by the service when a hook restricts something, see XProvider.Report.write
    private fun writeNotify(checked: Boolean) {
        val app = state.app ?: return
        state.notify = checked
        state.changes++
        val context = applicationContext
        run(TAG) {
            try {
                Data.putSettingBoolean(context, app.packageName, Data.NOTIFY, checked)
            } catch (ex: Throwable) {
                postUnlessGone { load() }
                throw ex
            }
        }
    }

    // The screen of Android about the app, which a device may not have, see the documentation of the action
    private fun showAppInfo() {
        try {
            startActivity(
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.fromParts("package", state.packageName, null)
                )
            )
        } catch (_: ActivityNotFoundException) {
            Ui.message(this, getString(R.string.msg_cannot_open, state.label))
        }
    }

    // Restrict all hooks of all groups, or remove all restrictions when all hooks are restricted
    private fun restrictAll() = toggleSection(state.grouped.keys.toList())

    // The button of a section restricts or removes all of the section, like Restrict all
    private fun toggleSection(groups: List<String>) {
        val app = state.app ?: return
        if (AssignmentIndex(app, state.grouped).isComplete(groups))
            assignGroups(groups, false)
        else
            Ui.restrictAll(this, app) { assignGroups(groups, true) }?.let(::track)
    }

    // The row of a group opens its hooks; a group the search found by its hooks opens them instead of the ones of the
    // group, and can be closed again
    private fun toggleExpand(group: String) {
        val query = if (state.query.isEmpty()) null else Ui.Query(state.query)
        if (foundHooks(this, state, group, query) != null)
            state.toggled = if (group in state.toggled)
                state.toggled - group
            else
                state.toggled + group
        else
            state.expanded = if (group in state.expanded)
                state.expanded - group
            else
                state.expanded + group
    }

    // A switch with a dash applies all hooks of the group, like Restrict all; only a complete group is switched off
    private fun toggleGroup(group: String) {
        assignGroups(listOf(group), !AssignmentIndex(state.app, state.grouped).isComplete(group))
    }

    private fun toggleHook(hook: XHook, assign: Boolean) {
        assign(listOf(hook), assign)
    }

    private fun assignGroups(groups: List<String>, assign: Boolean) {
        val candidates = ArrayList<XHook>()
        for (group in groups)
            state.grouped[group]?.let { candidates.addAll(it) }
        assign(candidates, assign)
    }

    // Updates the assignments shown right away, the service in the background, with one call,
    // which stops the app once when it is stopped automatically
    private fun assign(candidates: List<XHook>, assign: Boolean) {
        val app = state.app ?: return
        // By id, once: a group can have hundreds of hooks and an app thousands of assignments
        val assigned = app.assignments.mapTo(HashSet()) { it.id }
        val hooks = candidates.filter { (it.id in assigned) != assign }
        // Removing needs no scope
        if (assign && hooks.isNotEmpty() && state.outside) {
            askScope(hooks)
            return
        }
        if (assign)
            hooks.forEach { app.assignments.add(XAssignment(it)) }
        else {
            val removed = hooks.mapTo(HashSet()) { it.id }
            app.assignments.removeAll { it.id in removed }
        }
        state.tick++
        if (hooks.isEmpty())
            return

        // An app which is stopped after the change also starts with the changes made before, when it was not stopped
        val pending = state.dirty
        state.dirty = !app.stopsAutomatically()
        state.changes++
        val context = applicationContext
        // Not run, which does nothing when the screen is gone, see askScope
        Ui.submit(Ui.Task {
            try {
                Data.assign(context, app, hooks, assign)
            } catch (ex: Throwable) {
                // Else the switches show the change which was not stored; only then, as the screen shows it already
                postUnlessGone {
                    state.dirty = pending
                    load()
                }
                throw ex
            }
        }) { ex -> error(TAG, ex) }
    }

    private fun forceStop() {
        val app = state.app ?: return
        val context = applicationContext
        val started = state.changes
        run(TAG) {
            Data.forceStop(context, app)
            // Not before, a failed stop needs the hint; a change made meanwhile needs another restart
            postUnlessGone {
                if (state.changes == started)
                    state.dirty = false
                state.tick++
            }
            Ui.message(this, getString(R.string.msg_stopped, state.label))
        }
    }

    // A restriction tapped in the log of this app, which closed the log, see FragmentLog;
    // the restrictions are loaded again when the screen resumes
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        state.reveal = intent.getStringExtra(EXTRA_HOOK)
    }

    override fun onResume() {
        super.onResume()
        // The service updates usage and errors while the app runs; changes made here are sent before,
        // on the same background thread. Also the first load, and again after it failed
        load()
        // Opened from a notification, the screen can load before the framework connects, which the switch waits for
        Scope.setOnBound { refreshScope() }
    }

    override fun onPause() {
        super.onPause()
        Scope.setOnBound(null)
    }

    private fun getVersionName(context: Context, packageName: String): String? {
        return try {
            Util.getPackageInfo(context.packageManager, packageName, 0).versionName
        } catch (ignored: PackageManager.NameNotFoundException) {
            null
        }
    }

    // The page of the app does not depend on it
    private fun getCrashed(context: Context, app: XApp): Long {
        if (app.assignments.isEmpty())
            return 0
        return try {
            ProblemReport.recent(Data.getCrashes(context, app.packageName), app, System.currentTimeMillis())?.time ?: 0
        } catch (ex: Throwable) {
            Log.w(TAG, "Crashes: $ex")
            0
        }
    }

    private fun isInstalled(context: Context, packageName: String, uid: Int): Boolean {
        return try {
            val ai: ApplicationInfo = Util.getApplicationInfo(context.packageManager, packageName, 0)
            uid < 0 || ai.uid == uid
        } catch (ignored: PackageManager.NameNotFoundException) {
            false
        }
    }
}

internal class AppState(val packageName: String, var uid: Int) {
    var app by mutableStateOf<XApp?>(null)
    var label by mutableStateOf(packageName)
    var grouped by mutableStateOf<Map<String, List<XHook>>>(emptyMap())
    // The names of the hooks, lower-cased once for all searches
    val names = IdentityHashMap<XHook, Ui.Haystack>()
    var sections by mutableStateOf<List<Pair<Int, List<String>>>>(emptyList())
    var expanded by mutableStateOf<Set<String>>(emptySet()) // Groups which show their hooks
    var toggled by mutableStateOf<Set<String>>(emptySet()) // Groups the search opened, which were closed again
    var text by mutableStateOf("") // Of the search
    var searching by mutableStateOf(false) // The search replaces the title
    var dirty by mutableStateOf(false) // Changed restrictions which do not apply yet
    var changes by mutableIntStateOf(0) // Changes made here, which a reload started before does not show yet
    var scopeRequests by mutableIntStateOf(0) // Scope requests made here, a newer one supersedes the ones before
    var scopeVisible by mutableStateOf(false)
    var scopeChecked by mutableStateOf(false)
    var asked by mutableStateOf(false) // The framework was asked for the scope and gave no answer yet
        private set
    var waiting by mutableStateOf<Set<String>>(emptySet()) // The ids of the hooks to restrict once it adds the app
        private set
    var loading by mutableStateOf(true)
    var loaded by mutableStateOf(false)
    var failure by mutableStateOf<String?>(null) // Why the app is not shown, see LoadFailed
    var notify by mutableStateOf(false)
    var values by mutableIntStateOf(0)
    var hasValues by mutableStateOf(false)
    var launchable by mutableStateOf(false)
    var version by mutableStateOf<String?>(null)
    var integrity by mutableStateOf(false) // The app has the integrity protection of Google Play, see Protection
    var crashed by mutableLongStateOf(0L) // When it crashed while restricted, 0 when it did not, see ProblemReport.recent
    var reveal by mutableStateOf<String?>(null) // The id of a hook tapped in the log
    var highlight by mutableStateOf<String?>(null)
    var failed by mutableStateOf<String?>(null) // The group whose errors are shown
    var tick by mutableIntStateOf(0) // The assignments change in place

    val query: String get() = text.trim()

    // Known to be outside the scope, where no restriction applies
    val outside: Boolean get() = scopeVisible && !scopeChecked

    fun wait(hooks: List<XHook>) {
        asked = true
        waiting = waiting + hooks.map { it.id }
    }

    // Returns the ids which waited
    fun stopWaiting(): Set<String> {
        val waited = waiting
        asked = false
        waiting = emptySet()
        return waited
    }

    // Whether the app is in the scope; returns the ids of the hooks which waited for it. Outside it they still wait, since
    // the screen also reads the scope while the request is open
    fun tellScope(inScope: Boolean): Set<String> {
        scopeVisible = true
        scopeChecked = inScope
        return if (inScope) stopWaiting() else emptySet()
    }
}
