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
import androidx.activity.OnBackPressedDispatcher
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.selection.triStateToggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.text.NumberFormat
import java.util.IdentityHashMap
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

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
                val integrity = hasIntegrityProtection(context, app.packageName)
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

    private fun setScope(inScope: Boolean) {
        state.scopeVisible = true
        state.scopeChecked = inScope
    }

    // Turning it on asks the framework (which asks the user) and shows the real state in the callback;
    // turning it off removes the app
    private fun toggleScope(checked: Boolean) {
        val app = state.app ?: return
        val pkg = app.packageName
        if (checked) {
            Ui.message(this, getString(R.string.msg_scope_requested))
            val request = ++state.scopeRequests
            state.scopeChecked = true
            run(TAG) {
                Scope.add(pkg) { added, failure ->
                    val nowInScope = pkg in added
                    // Also when the screen is gone, since the user can approve in a notification after leaving it:
                    // the app should not keep running without its hooks
                    if (nowInScope && app.stopsAutomatically())
                        try {
                            Data.forceStop(applicationContext, app)
                        } catch (ex: Throwable) {
                            error(TAG, ex)
                        }
                    postUnlessGone {
                        // LSPosed fails a request still open when a newer one comes, which reports for itself (Vector
                        // drops it unanswered)
                        if (!nowInScope && request != state.scopeRequests)
                            return@postUnlessGone
                        setScope(nowInScope)
                        if (nowInScope) {
                            state.dirty = !app.stopsAutomatically()
                            state.tick++
                        } else if (failure != null)
                            Ui.message(this, getString(R.string.msg_scope_failed, failure))
                    }
                }
            }
        } else {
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
            assign(groups, false)
        else
            Ui.restrictAll(this, app) { assign(groups, true) }?.let(::track)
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
        assign(listOf(group), !AssignmentIndex(state.app, state.grouped).isComplete(group))
    }

    private fun toggleHook(group: String, hook: XHook, assign: Boolean) {
        assign(listOf(group), listOf(hook), assign)
    }

    private fun assign(groups: List<String>, assign: Boolean) {
        val candidates = ArrayList<XHook>()
        for (group in groups)
            state.grouped[group]?.let { candidates.addAll(it) }
        assign(groups, candidates, assign)
    }

    // Updates the assignments shown right away, the service in the background, with one call,
    // which stops the app once when it is stopped automatically
    private fun assign(groups: List<String>, candidates: List<XHook>, assign: Boolean) {
        val app = state.app ?: return
        // By id, once: a group can have hundreds of hooks and an app thousands of assignments
        val assigned = app.assignments.mapTo(HashSet()) { it.id }
        val hooks = candidates.filter { (it.id in assigned) != assign }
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
        run(TAG) {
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
        }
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

    // Reads the APKs of the app, so not on the main thread
    private fun hasIntegrityProtection(context: Context, packageName: String): Boolean {
        return try {
            Protection.detects(Util.getApplicationInfo(context.packageManager, packageName, 0))
        } catch (ignored: PackageManager.NameNotFoundException) {
            false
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

private class AppState(val packageName: String, var uid: Int) {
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
}

// The assignments of an app by hook and by group, which the rows look up, made again when they change (tick); else
// each row of a group of hundreds of hooks would go through the thousands of assignments of an app
private class AssignmentIndex(app: XApp?, private val grouped: Map<String, List<XHook>>) {
    val byId: Map<String, XAssignment>
    private val byGroup: Map<String, List<XAssignment>>

    init {
        val assignments = app?.assignments ?: emptyList()
        byId = assignments.associateBy { it.id }
        byGroup = assignments.groupBy { it.group }
    }

    fun of(group: String): List<XAssignment> = byGroup[group] ?: emptyList()

    // Whether all hooks of the group are assigned
    fun isComplete(group: String): Boolean = of(group).size >= (grouped[group]?.size ?: 0)

    fun isComplete(groups: Collection<String>): Boolean = groups.all { isComplete(it) }
}

private data class GroupInfo(val title: String, val description: String, val anchor: Rect)

// The rows of the screen, each an item of a lazy list, so a group of hundreds of hooks lays out the rows in view only:
// the cards of the sections are drawn by their rows, a group with its hooks, the last row with the bottom of the card
private sealed class AppItem(val key: String, val type: String) {
    object Overview : AppItem("overview", "overview")
    object Options : AppItem("options", "options")
    object Banners : AppItem("banners", "banners")
    class Section(val title: Int, val groups: List<String>) : AppItem("section:$title", "section")
    class Group(val group: String, val first: Boolean, val last: Boolean, val open: Boolean) :
        AppItem("group:$group", "group")

    class Hook(val group: String, val hook: XHook, val first: Boolean, val last: Boolean, val lastOfCard: Boolean) :
        AppItem(hookKey(group, hook.id), "hook")

    object Empty : AppItem("empty", "empty")
}

private fun hookKey(group: String, id: String) = "hook:$group/$id"

// The rows shown: the groups the search finds, a group found by its hooks with these, the hooks of the open groups in
// the order of their names
private fun appItems(context: Context, state: AppState): List<AppItem> {
    val items = ArrayList<AppItem>()
    items.add(AppItem.Overview)
    items.add(AppItem.Options)
    items.add(AppItem.Banners)
    var any = false
    val query = if (state.query.isEmpty()) null else Ui.Query(state.query)
    for ((section, allGroups) in state.sections) {
        val found = allGroups.associateWith { foundHooks(context, state, it, query) }
        val visible = allGroups.filter { group -> found[group]?.isNotEmpty() ?: true }
        if (visible.isEmpty())
            continue
        any = true
        items.add(AppItem.Section(section, allGroups))
        visible.forEachIndexed { index, group ->
            val byHooks = found[group]
            // A group the search found by its hooks is open and shows those
            val open = if (byHooks != null) group !in state.toggled else group in state.expanded
            val last = index == visible.lastIndex
            items.add(AppItem.Group(group, index == 0, last, open))
            if (open) {
                val sorted = (byHooks ?: state.grouped[group] ?: emptyList())
                    .sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { hook: XHook -> hook.name })
                sorted.forEachIndexed { i, hook ->
                    items.add(AppItem.Hook(group, hook, i == 0, i == sorted.lastIndex, last && i == sorted.lastIndex))
                }
            }
        }
    }
    if (!any)
        items.add(AppItem.Empty)
    return items
}

@Composable
private fun AppScreen(
    state: AppState,
    dispatcher: OnBackPressedDispatcher,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onLog: () -> Unit,
    onAppInfo: () -> Unit,
    onReport: () -> Unit,
    onLaunch: () -> Unit,
    onValues: () -> Unit,
    onRestrictAll: () -> Unit,
    onSection: (List<String>) -> Unit,
    onToggle: (String) -> Unit,
    onGroup: (String) -> Unit,
    onHook: (String, XHook, Boolean) -> Unit,
    onScope: (Boolean) -> Unit,
    onForceStop: (Boolean) -> Unit,
    onNotify: (Boolean) -> Unit,
    onForceStopNow: () -> Unit,
    onShowErrors: (String) -> Unit
) {
    val context = LocalContext.current
    val focusRequester = remember { FocusRequester() }
    val listState = rememberLazyListState()
    val tick = state.tick
    var info by remember { mutableStateOf<GroupInfo?>(null) }

    // The bar has the summary of the overview while the overview, the first row, is scrolled out of sight
    val scrolled by remember {
        derivedStateOf { listState.firstVisibleItemIndex > 0 }
    }

    // The rows, made again when what they show changes; not for each change of a switch, which the rows read themselves
    val items = remember(context, state.sections, state.grouped, state.query, state.expanded, state.toggled) {
        appItems(context, state)
    }
    val currentItems by rememberUpdatedState(items)

    fun closeSearch() {
        state.text = ""
        state.toggled = emptySet()
        state.searching = false
    }

    // Back closes the search first
    BackCallback(dispatcher, state.searching) { closeSearch() }

    // A tap outside the bubble and back close it
    BackCallback(dispatcher, info != null) { info = null }

    SearchKeyboard(state.searching, focusRequester)

    // A hook tapped in the log: its group is expanded, the hook scrolled to the middle and highlighted for a moment;
    // a hook which is not available anymore, like of a disabled collection, shows the screen only
    var revealId by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(state.reveal) {
        state.reveal?.let { id ->
            revealId = id
            state.reveal = null
        }
    }
    LaunchedEffect(revealId) {
        val id = revealId ?: return@LaunchedEffect
        if (!state.loaded)
            snapshotFlow { state.loaded }.first { it }
        val group = state.grouped.entries.firstOrNull { entry -> entry.value.any { it.id == id } }?.key
        if (group == null) {
            revealId = null
            return@LaunchedEffect
        }
        // A search left open could hide the hook, which would have no row to scroll to
        state.text = ""
        state.searching = false
        state.toggled = emptySet()
        state.expanded = state.expanded + group
        state.tick++

        // The row of the hook, once the rows of the expanded group are made
        val key = hookKey(group, id)
        val index = withTimeoutOrNull(1000) {
            snapshotFlow { currentItems.indexOfFirst { it.key == key } }.first { it >= 0 }
        }
        // The highlight starts with the scroll
        state.highlight = id
        coroutineScope {
            if (index != null)
                launch {
                    // To the row, then the row to the middle of the list, which its height tells once it is laid out
                    listState.animateScrollToItem(index)
                    val row = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == key }
                    if (row != null) {
                        val viewport = listState.layoutInfo.viewportEndOffset - listState.layoutInfo.viewportStartOffset
                        listState.animateScrollBy((row.offset - (viewport - row.size) / 2).toFloat())
                    }
                }
            delay(2500)
        }
        if (state.highlight == id)
            state.highlight = null
        revealId = null
    }

    val app = state.app
    val groups = state.grouped
    val lookup = remember(tick, app, groups) { AssignmentIndex(app, groups) }
    val restricted = groups.keys.count { lookup.of(it).isNotEmpty() }
    val complete = lookup.isComplete(groups.keys)
    val baseSummary = pluralStringResource(
        R.plurals.title_groups_restricted, groups.size, restricted, groups.size
    )
    val lastCall = remember(tick, groups, app) {
        var last = -1L
        var lastGroup: String? = null
        for (assignment in app?.assignments ?: emptyList()) {
            if (assignment.restricted && assignment.used > last) {
                last = assignment.used
                lastGroup = assignment.group
            }
        }
        if (last > 0 && lastGroup != null)
            last to lastGroup
        else
            null
    }
    val summary = if (lastCall == null) baseSummary else stringResource(
        R.string.title_pair,
        baseSummary,
        stringResource(
            R.string.title_last_call,
            Groups.getTitle(context, lastCall.second),
            Ui.ago(context, lastCall.first)
        )
    )

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .windowInsetsPadding(screenInsets())
    ) {
        AppBar(
            state = state,
            summary = if (scrolled) baseSummary else null,
            focusRequester = focusRequester,
            onBack = onBack,
            onLog = onLog,
            onAppInfo = onAppInfo,
            onReport = onReport,
            onLaunch = onLaunch,
            onToggleSearch = {
                if (state.searching)
                    closeSearch()
                else
                    state.searching = true
            }
        )

        Box(Modifier.fillMaxSize()) {
            if (state.loaded && app != null)
                LazyColumn(
                    state = listState,
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp)
                ) {
                    items(items, key = { it.key }, contentType = { it.type }) { item ->
                        when (item) {
                            AppItem.Overview -> OverviewCard(
                                state = state,
                                app = app,
                                restricted = restricted,
                                total = groups.size,
                                complete = complete,
                                summary = summary,
                                onRestrictAll = onRestrictAll
                            )

                            AppItem.Options -> OptionsCard(
                                state = state,
                                onValues = onValues,
                                onScope = onScope,
                                onForceStop = onForceStop,
                                onNotify = onNotify
                            )

                            AppItem.Banners -> Column {
                                if (app.isSystemServer())
                                    Banner(
                                        icon = R.drawable.ic_error,
                                        text = stringResource(R.string.title_bootloop)
                                    )

                                // Also while it is out of the scope, where adding it would crash it
                                if (state.integrity)
                                    Banner(
                                        icon = R.drawable.ic_error,
                                        text = stringResource(R.string.title_integrity_protection)
                                    )

                                // Not while it is known to be out of the scope, where no restriction applies
                                if (state.crashed > 0 && app.assignments.isNotEmpty() &&
                                    (state.scopeChecked || !state.scopeVisible)
                                )
                                    Banner(
                                        icon = R.drawable.ic_error,
                                        text = stringResource(
                                            R.string.title_crashed_restricted, Ui.ago(context, state.crashed)
                                        ),
                                        button = stringResource(R.string.title_report),
                                        onButton = onReport
                                    )

                                // Also once the app is stopped automatically, which the next change does
                                if (state.dirty)
                                    Banner(
                                        icon = R.drawable.ic_restart,
                                        text = stringResource(
                                            if (app.persistent) R.string.title_apply_reboot
                                            else R.string.title_apply_restart,
                                            state.label
                                        ),
                                        button = if (app.persistent) null
                                        else stringResource(R.string.title_force_stop_now),
                                        onButton = onForceStopNow
                                    )
                            }

                            is AppItem.Section -> SectionHeader(
                                section = item.title,
                                allGroups = item.groups,
                                lookup = lookup,
                                onSection = onSection
                            )

                            is AppItem.Group -> GroupRow(
                                item = item,
                                state = state,
                                lookup = lookup,
                                onToggle = onToggle,
                                onGroup = onGroup,
                                onShowErrors = onShowErrors,
                                onInfo = { info = it }
                            )

                            is AppItem.Hook -> HookPanelRow(item) {
                                HookRow(
                                    group = item.group,
                                    hook = item.hook,
                                    assignment = lookup.byId[item.hook.id],
                                    state = state,
                                    onHook = onHook
                                )
                            }

                            AppItem.Empty -> EmptyMessage(
                                stringResource(
                                    if (state.query.isEmpty()) R.string.title_no_available_hooks
                                    else R.string.title_no_matches
                                ),
                                Modifier.fillMaxWidth()
                            )
                        }
                    }
                }

            val failure = state.failure
            if (state.loading)
                Loading(Modifier.align(Alignment.Center))
            else if (failure != null)
                LoadFailed(failure, onRetry, Modifier.align(Alignment.Center))
        }
    }

    info?.let { InfoBubble(it) { info = null } }

    state.failed?.let { group ->
        val errors = remember(tick, app, group) {
            (app?.getAssignments(group) ?: emptyList()).mapNotNull { assignment ->
                assignment.exception?.let { assignment.id + "\n\n" + it.trim() }
            }.joinToString("\n\n")
        }
        // None until the app is loaded, after a recreation, and after a load which no longer has them
        if (errors.isNotEmpty())
            ErrorDialog(Groups.getTitle(context, group), errors) { state.failed = null }
    }
}

@Composable
private fun AppBar(
    state: AppState,
    summary: String?,
    focusRequester: FocusRequester,
    onBack: () -> Unit,
    onLog: () -> Unit,
    onAppInfo: () -> Unit,
    onReport: () -> Unit,
    onLaunch: () -> Unit,
    onToggleSearch: () -> Unit
) {
    var menu by remember { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack) {
            Icon(
                painterResource(R.drawable.ic_arrow_back),
                contentDescription = stringResource(R.string.title_back)
            )
        }
        if (state.searching)
            SearchField(
                query = state.text,
                hint = stringResource(R.string.title_search_log_app),
                onQueryChange = {
                    state.text = it
                    // Another search opens the groups found by their hooks again
                    state.toggled = emptySet()
                },
                modifier = Modifier.weight(1f),
                focusRequester = focusRequester
            )
        else
            Column(
                Modifier
                    .weight(1f)
                    // After the navigation icon, like the title of the toolbar
                    .padding(start = 16.dp, end = 8.dp)
            ) {
                Text(
                    state.label,
                    style = MaterialTheme.typography.titleLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                // The summary of the top while it is scrolled away
                if (summary != null)
                    Text(
                        summary,
                        style = MaterialTheme.typography.bodySmall.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
            }
        SearchToggleButton(state.searching, onToggleSearch)
        if (state.launchable)
            IconButton(onClick = onLaunch) {
                Icon(
                    painterResource(R.drawable.ic_open),
                    contentDescription = stringResource(R.string.menu_launch)
                )
            }
        Box {
            IconButton(onClick = { menu = true }) {
                Icon(
                    painterResource(R.drawable.ic_more),
                    contentDescription = stringResource(R.string.title_more)
                )
            }
            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.menu_view_log)) },
                    onClick = {
                        menu = false
                        onLog()
                    }
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.menu_app_info)) },
                    onClick = {
                        menu = false
                        onAppInfo()
                    }
                )
                DropdownMenuItem(
                    text = { Text(stringResource(R.string.title_problem_report)) },
                    onClick = {
                        menu = false
                        onReport()
                    }
                )
            }
        }
    }
}

@Composable
private fun OverviewCard(
    state: AppState,
    app: XApp,
    restricted: Int,
    total: Int,
    complete: Boolean,
    summary: String,
    onRestrictAll: () -> Unit
) {
    val progress by animateFloatAsState(
        targetValue = if (total == 0) 0f else restricted.toFloat() / total,
        animationSpec = tween(),
        label = "restricted"
    )
    Card(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        elevation = CardDefaults.cardElevation(0.dp)
    ) {
        Column(Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp, bottom = 6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(app.packageName, app.icon, 52.dp)
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    SelectionContainer {
                        Text(
                            app.packageName,
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = Mono,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        )
                    }
                    // On more lines with a large font, else the version is cut off
                    FlowRow(
                        Modifier.padding(top = 6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        AppBadge(stringResource(if (app.system) R.string.title_filter_system else R.string.title_filter_user))
                        AppBadge(stringResource(R.string.title_uid, app.uid), code = true)
                        state.version?.let { AppBadge(it, code = true) }
                    }
                }
            }

            HorizontalDivider(
                Modifier.padding(top = 14.dp),
                color = MaterialTheme.colorScheme.outlineVariant
            )

            // The share of the groups restricted and the last call, with a dash when not all hooks are
            Row(
                Modifier
                    .fillMaxWidth()
                    .heightIn(min = 64.dp)
                    .triStateToggleable(
                        state = toggleState(restricted > 0, restricted > 0 && !complete),
                        role = Role.Switch,
                        onClick = onRestrictAll
                    ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(
                        progress = { progress },
                        modifier = Modifier.fillMaxSize(),
                        strokeWidth = 5.dp,
                        color = MaterialTheme.colorScheme.primary,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHigh
                    )
                    Text(
                        NumberFormat.getIntegerInstance().format(restricted),
                        style = MaterialTheme.typography.labelMedium.copy(
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    )
                }
                Column(Modifier.weight(1f).padding(start = 14.dp)) {
                    Text(
                        stringResource(R.string.title_restrict_all_groups),
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        summary,
                        Modifier.padding(top = 2.dp),
                        style = MaterialTheme.typography.bodySmall.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    )
                }
                AppSwitch(
                    checked = restricted > 0,
                    partial = restricted > 0 && !complete,
                    modifier = Modifier.padding(start = 8.dp)
                )
            }
        }
    }
}

@Composable
private fun OptionsCard(
    state: AppState,
    onValues: () -> Unit,
    onScope: (Boolean) -> Unit,
    onForceStop: (Boolean) -> Unit,
    onNotify: (Boolean) -> Unit
) {
    val app = state.app ?: return
    // The setting changes in the app itself, like its assignments, which tick tells; else the card would be skipped and
    // keep showing the setting of before
    val stops = remember(state.tick, app) { app.stopsAutomatically() }
    Card(
        Modifier
            .fillMaxWidth()
            .padding(top = 12.dp),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLowest),
        elevation = CardDefaults.cardElevation(0.dp)
    ) {
        Column {
            // Add the app to Doppel's scope without opening the framework; shown when a framework with the
            // libxposed service is connected, not for system server or Doppel itself, see Scope and refreshScope
            if (state.scopeVisible)
                CheckRow(
                    title = stringResource(R.string.title_scope),
                    subtitle = stringResource(R.string.title_scope_hint),
                    checked = state.scopeChecked,
                    onChange = onScope
                )

            if (state.scopeVisible)
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            CheckRow(
                title = stringResource(R.string.title_force_stop),
                subtitle = stringResource(
                    if (app.persistent) R.string.title_force_stop_persistent else R.string.title_force_stop_hint
                ),
                checked = stops,
                onChange = onForceStop,
                enabled = !app.persistent
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            CheckRow(
                title = stringResource(R.string.title_notify_usage),
                subtitle = stringResource(R.string.title_notify_usage_hint),
                checked = state.notify,
                onChange = onNotify
            )

            if (state.hasValues) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                val values = if (state.values == 0)
                    stringResource(R.string.title_values_none)
                else
                    pluralStringResource(R.plurals.title_values_own, state.values, state.values)
                OptionRow(
                    title = stringResource(R.string.title_values_app),
                    subtitle = values,
                    modifier = Modifier.clickable(onClick = onValues)
                ) {
                    Icon(
                        painterResource(R.drawable.ic_chevron_right),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = MaterialTheme.colorScheme.outline
                    )
                }
            }
        }
    }
}

// The row toggles, so screen readers get the box with its title and what it does
@Composable
private fun CheckRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
    enabled: Boolean = true
) {
    OptionRow(
        title = title,
        subtitle = subtitle,
        modifier = Modifier.toggleable(
            value = checked,
            enabled = enabled,
            role = Role.Checkbox,
            onValueChange = onChange
        )
    ) {
        Checkbox(
            checked = checked,
            onCheckedChange = null,
            modifier = Modifier.minimumInteractiveComponentSize(),
            enabled = enabled
        )
    }
}

@Composable
private fun OptionRow(
    title: String,
    subtitle: String,
    modifier: Modifier,
    trailing: @Composable () -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .then(modifier)
            .padding(start = 16.dp, top = 8.dp, end = 12.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )
        }
        Box(Modifier.padding(start = 8.dp), contentAlignment = Alignment.Center) {
            trailing()
        }
    }
}

@Composable
private fun Banner(
    icon: Int,
    text: String,
    button: String? = null,
    onButton: (() -> Unit)? = null
) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 12.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(themeColor(R.attr.colorWarningContainer))
            .padding(start = 14.dp, top = 10.dp, end = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painterResource(icon),
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = themeColor(R.attr.colorWarning)
        )
        Text(
            text,
            Modifier
                .weight(1f)
                .padding(start = 12.dp, end = if (button == null) 0.dp else 8.dp),
            style = MaterialTheme.typography.bodyMedium.copy(color = themeColor(R.attr.colorOnWarningContainer))
        )
        if (button != null && onButton != null)
            Button(
                onClick = onButton,
                colors = ButtonDefaults.buttonColors(
                    containerColor = themeColor(R.attr.colorWarning),
                    contentColor = themeColor(R.attr.colorWarningContainer)
                )
            ) {
                Text(button)
            }
    }
}

// The title of a section, with how many of its groups are restricted and a button for all of them, above its card
@Composable
private fun SectionHeader(
    section: Int,
    allGroups: List<String>,
    lookup: AssignmentIndex,
    onSection: (List<String>) -> Unit
) {
    val title = stringResource(section)
    val restricted = allGroups.count { lookup.of(it).isNotEmpty() }
    val complete = lookup.isComplete(allGroups)
    val button = stringResource(if (complete) R.string.title_section_none else R.string.title_section_all)
    val described = stringResource(
        if (complete) R.string.title_section_none_of else R.string.title_section_all_of,
        title
    )
    // The title has a line of its own with a large font, which breaks it in the middle of a word beside the button
    val largeText = LocalDensity.current.fontScale > 1.3f
    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, top = 20.dp, end = 4.dp, bottom = 6.dp)
    ) {
        if (largeText)
            SectionLabel(title)
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!largeText)
                SectionLabel(title, Modifier.weight(1f))
            SectionLabel(
                stringResource(R.string.title_of, restricted, allGroups.size),
                if (largeText) Modifier.weight(1f) else Modifier.padding(start = 8.dp),
                heading = false
            )
            OutlinedButton(
                onClick = { onSection(allGroups) },
                modifier = Modifier
                    .padding(start = 8.dp)
                    .semantics { contentDescription = described },
                contentPadding = PaddingValues(horizontal = 12.dp)
            ) {
                Text(button)
            }
        }
    }
}

// A hook of an open group: a row of the panel of the hooks inside the card, which the last hook of the card closes
@Composable
private fun HookPanelRow(item: AppItem.Hook, content: @Composable () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(blockShape(first = false, last = item.lastOfCard))
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .padding(start = 14.dp, end = 14.dp, bottom = if (item.last) 12.dp else 0.dp)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .clip(panelShape(item.first, item.last))
                .background(MaterialTheme.colorScheme.surface)
                .padding(
                    start = 4.dp,
                    top = if (item.first) 4.dp else 0.dp,
                    end = 4.dp,
                    bottom = if (item.last) 4.dp else 0.dp
                )
        ) {
            content()
        }
    }
}

// The row of a group, a part of the card of its section: the top of the card for the first group, its bottom for the last
// one when it is closed, else the hooks below it close the card
@Composable
private fun GroupRow(
    item: AppItem.Group,
    state: AppState,
    lookup: AssignmentIndex,
    onToggle: (String) -> Unit,
    onGroup: (String) -> Unit,
    onShowErrors: (String) -> Unit,
    onInfo: (GroupInfo) -> Unit
) {
    val group = item.group
    val open = item.open
    if (state.app == null)
        return
    val context = LocalContext.current
    val hooks = state.grouped[group] ?: return
    val title = Groups.getTitle(context, group)
    val description = Groups.getDescription(context, group)
    val assignments = lookup.of(group)
    var used = -1L
    var failed = false
    for (assignment in assignments) {
        if (assignment.restricted)
            used = max(used, assignment.used)
        if (assignment.exception != null)
            failed = true
    }
    val restricted = assignments.isNotEmpty()
    val background = when {
        failed -> MaterialTheme.colorScheme.errorContainer
        restricted -> MaterialTheme.colorScheme.secondaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val foreground = when {
        failed -> MaterialTheme.colorScheme.onErrorContainer
        restricted -> MaterialTheme.colorScheme.onSecondaryContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val metaColor = when {
        failed -> MaterialTheme.colorScheme.error
        restricted -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    // A restricted group which did not restrict anything yet has nothing to say, the switch tells
    val meta = when {
        assignments.isEmpty() -> stringResource(R.string.title_not_restricted)
        failed -> stringResource(R.string.title_group_error)
        assignments.size < hooks.size -> pluralStringResource(
            R.plurals.title_group_partial, hooks.size, assignments.size, hooks.size
        )
        used > 0 -> stringResource(R.string.title_restricted_when, Ui.ago(context, used))
        else -> null
    }
    val describeClick = stringResource(
        if (open) R.string.title_hide_hooks else R.string.title_show_hooks, title
    )
    val rotation by animateFloatAsState(
        targetValue = if (open) 180f else 0f,
        animationSpec = tween(durationMillis = 200),
        label = "expand"
    )
    // The icon is placed again by each scroll: its place is asked when it is tapped, not kept up to date
    var iconPlace by remember(group) { mutableStateOf<LayoutCoordinates?>(null) }
    val groupInfo = if (description == null) null else stringResource(R.string.title_group_info, title)
    val switchDescription = title
    val errorDescription = stringResource(R.string.title_described, stringResource(R.string.title_show_error), title)

    Column(
        Modifier
            .fillMaxWidth()
            .clip(blockShape(item.first, item.last && !open))
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
    ) {
        if (!item.first)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .clickable(onClickLabel = describeClick) { onToggle(group) }
                .padding(start = 10.dp, top = 11.dp, end = 10.dp, bottom = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Tapping the icon shows the whole description in a bubble; a touch target of 48dp around it
            Box(
                Modifier
                    .size(48.dp)
                    .then(
                        if (groupInfo == null) Modifier
                        else Modifier
                            .clickable {
                                iconPlace?.takeIf { it.isAttached }?.let {
                                    onInfo(GroupInfo(title, description ?: "", it.boundsInRoot()))
                                }
                            }
                            .semantics { contentDescription = groupInfo }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(background)
                        .onGloballyPositioned { iconPlace = it },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painterResource(Groups.getIcon(group)),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = foreground
                    )
                }
            }

            Column(Modifier.weight(1f).padding(start = 8.dp)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (description != null)
                    Text(
                        description,
                        style = MaterialTheme.typography.bodySmall.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                if (meta != null)
                    Text(
                        meta,
                        Modifier.padding(top = 2.dp),
                        style = MaterialTheme.typography.labelMedium.copy(color = metaColor)
                    )
            }

            // Screen readers tell which group failed
            if (failed)
                IconButton(
                    onClick = { onShowErrors(group) },
                    modifier = Modifier.semantics { contentDescription = errorDescription }
                ) {
                    Icon(
                        painterResource(R.drawable.ic_error),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error
                    )
                }

            Icon(
                painterResource(R.drawable.ic_expand),
                contentDescription = null,
                modifier = Modifier
                    .padding(start = 4.dp, end = 6.dp)
                    .size(20.dp)
                    .rotate(rotation),
                tint = MaterialTheme.colorScheme.outline
            )

            AppSwitch(
                checked = restricted,
                partial = restricted && assignments.size < hooks.size,
                description = switchDescription,
                onCheckedChange = { onGroup(group) }
            )
        }
    }
}

@Composable
private fun HookRow(
    group: String,
    hook: XHook,
    assignment: XAssignment?,
    state: AppState,
    onHook: (String, XHook, Boolean) -> Unit
) {
    val context = LocalContext.current
    val color = when {
        assignment == null -> MaterialTheme.colorScheme.onSurfaceVariant
        assignment.exception != null -> MaterialTheme.colorScheme.error
        assignment.restricted && assignment.used > 0 -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    // The dot of a hook which is not restricted is fainter than its text
    val dot = if (assignment == null) MaterialTheme.colorScheme.outline else color
    val status = when {
        assignment == null -> stringResource(R.string.title_not_restricted)
        assignment.exception != null -> stringResource(R.string.title_hook_state_failed)
        assignment.restricted && assignment.used > 0 ->
            stringResource(R.string.title_restricted_when, Ui.ago(context, assignment.used))
        else -> stringResource(R.string.title_hook_not_used)
    }
    val highlighted = state.highlight == hook.id
    val glow = remember(hook.id) { Animatable(0f) }
    LaunchedEffect(highlighted) {
        if (highlighted) {
            glow.snapTo(0f)
            glow.animateTo(1f, tween(durationMillis = 500))
            delay(1500)
            glow.animateTo(0f, tween(durationMillis = 500))
        } else
            glow.snapTo(0f)
    }
    Box(
        Modifier
            .fillMaxWidth()
            .background(
                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = glow.value),
                RoundedCornerShape(10.dp)
            )
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .toggleable(value = assignment != null, role = Role.Switch) { onHook(group, hook, it) }
                .padding(start = 8.dp, top = 4.dp, end = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(dot)
            )
            Column(Modifier.weight(1f).padding(start = 10.dp)) {
                Text(
                    hook.name,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = Mono,
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis
                )
                Text(
                    status,
                    style = MaterialTheme.typography.bodySmall.copy(color = color),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            AppSwitch(
                checked = assignment != null,
                partial = false,
                modifier = Modifier
                    .padding(start = 8.dp)
                    .graphicsLayer {
                        scaleX = 0.75f
                        scaleY = 0.75f
                    }
            )
        }
    }
}

// The description of a group in a bubble pointing at its icon: below it, or above it when there is no room below;
// a tap outside it and back close it
@Composable
private fun InfoBubble(info: GroupInfo, onDismiss: () -> Unit) {
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    // The part of the window apps can draw in, without the system bars, the display cutouts and the keyboard
    val insets = screenInsets()
    val description = stringResource(R.string.title_described, info.title, info.description)
    // The arrow is placed from the left too, the text of the bubble follows the language
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = AbsoluteAlignment.TopLeft) {
        val frameWidth = with(density) { maxWidth.toPx() }
        val frameHeight = with(density) { maxHeight.toPx() }
        val frameLeft = insets.getLeft(density, layoutDirection).toFloat()
        val frameTop = insets.getTop(density).toFloat()
        val frameRight = frameWidth - insets.getRight(density, layoutDirection)
        val frameBottom = frameHeight - insets.getBottom(density)
        val margin = with(density) { 16.dp.toPx() }
        val maxWidth = with(density) { 320.dp.toPx() }
        val leftInset = with(density) { 8.dp.toPx() }
        val rightInset = with(density) { 8.dp.toPx() }
        val topInset = with(density) { 4.dp.toPx() }
        val bottomInset = with(density) { 10.dp.toPx() }
        val bodyWidth = min(frameRight - frameLeft - 2 * margin, maxWidth)
        var height by remember(info) { mutableIntStateOf(0) }
        val above = height > 0 &&
                info.anchor.bottom + height - topInset > frameBottom - margin &&
                info.anchor.top - height + bottomInset >= frameTop + margin
        val center = info.anchor.left + info.anchor.width / 2
        val x = max(
            frameLeft + margin,
            min(center - with(density) { 29.dp.toPx() }, frameRight - margin - bodyWidth)
        )
        val y = if (above) info.anchor.top - height + bottomInset else info.anchor.bottom - topInset
        val arrow = center - x - with(density) { 9.dp.toPx() }

        Box(
            Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
        )
        Column(
            Modifier
                // The place of the icon counts from the left, also in languages written from right to left
                .absoluteOffset { IntOffset((x - leftInset).roundToInt(), y.roundToInt()) }
                .width(with(density) { (leftInset + bodyWidth + rightInset).toDp() })
                .padding(start = with(density) { leftInset.toDp() }, end = with(density) { rightInset.toDp() })
                .graphicsLayer { alpha = if (height > 0) 1f else 0f }
                .onGloballyPositioned { height = it.size.height }
                // Read by screen readers when it opens
                .semantics { paneTitle = description }
        ) {
            Spacer(Modifier.height(with(density) { topInset.toDp() }))
            if (!above)
                BubbleArrow(up = true, offset = with(density) { arrow.toDp() })
            Surface(
                Modifier
                    .width(with(density) { bodyWidth.toDp() })
                    .shadow(3.dp, RoundedCornerShape(14.dp)),
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(Modifier.padding(start = 14.dp, top = 12.dp, end = 14.dp, bottom = 12.dp)) {
                    Text(
                        info.title,
                        style = MaterialTheme.typography.titleSmall.copy(
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                    )
                    Text(
                        info.description,
                        Modifier.padding(top = 4.dp),
                        style = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    )
                }
            }
            if (above)
                BubbleArrow(up = false, offset = with(density) { arrow.toDp() })
            Spacer(Modifier.height(with(density) { bottomInset.toDp() }))
        }
    }
}

@Composable
private fun BubbleArrow(up: Boolean, offset: Dp) {
    Box(Modifier.fillMaxWidth(), contentAlignment = AbsoluteAlignment.TopLeft) {
        Image(
            painterResource(R.drawable.bg_bubble_arrow),
            contentDescription = null,
            modifier = Modifier
                .absolutePadding(left = offset)
                .size(18.dp, 9.dp)
                .rotate(if (up) 0f else 180f),
            colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.surfaceContainerHighest)
        )
    }
}

// The hooks of a group which the search finds by their name; null without a search or when it finds the group
// itself, by its title, name or description
private fun foundHooks(context: Context, state: AppState, group: String, query: Ui.Query?): List<XHook>? {
    val hooks = state.grouped[group] ?: return null
    if (query == null ||
        query.`in`(Groups.getTitle(context, group)) ||
        query.`in`(group) ||
        query.`in`(Groups.getDescription(context, group))
    )
        return null
    return hooks.filter { hook -> state.names.getOrPut(hook) { Ui.Haystack(hook.name) }.has(query) }
}
