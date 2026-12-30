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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel

// The question to add restricted apps to the scope of the framework
internal fun scopeOffer(context: Context, apps: List<XApp>): String = context.resources.getQuantityString(
    R.plurals.msg_scope_offer, apps.size, apps.first().getLabel(), apps.size
)

// Asks the framework to add the apps to its scope, which asks the user, and stops the added ones, so they start in it.
// The framework answers when it likes, also when the screen is gone, and maybe more than once, see Scope.add: answered gets
// the packages it added, or why it failed, to show
internal fun addToScope(activity: Activity, apps: List<XApp>, answered: (added: List<String>, failure: String?) -> Unit) {
    val context = activity.applicationContext
    Ui.message(activity, activity.getString(R.string.msg_scope_requested))
    Ui.submit(Ui.Task {
        Scope.add(apps.map { it.packageName }) { added, failure ->
            apps.filter { it.packageName in added && it.stopsAutomatically() }.forEach { app ->
                runCatching { Data.forceStop(context, app) }.onFailure { ex -> Ui.error(activity, "XLua.Scope", ex) }
            }
            answered(added, failure?.let { activity.getString(R.string.msg_scope_failed, it) })
        }
    }) { ex -> Ui.error(activity, "XLua.Scope", ex) }
}

// The apps the framework was asked to add to the scope and gave no answer for yet. LSPosed drops a request which is still
// open when a newer one comes, so each request has the apps of the ones before it too: tapping several apps in a row asks
// for all of them, and one approval adds them all. Vector asks for each app on its own. Used on the main thread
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

// The requests of the Apps tab. They are kept when the tab is created again while the framework asks the user, like for dark
// mode: the next request then still asks for the apps of the ones before it, and the new tab shows which apps wait and what
// an answer changed. Not private, since the ViewModel factory creates it by reflection
class AppsScope : ViewModel() {
    internal val requests = ScopeRequests()
    internal var waiting by mutableStateOf<Set<String>>(emptySet()) // The packages the framework was asked to add
        private set
    internal var load: (() -> Unit)? = null // Of the tab which is shown

    internal fun changed() {
        waiting = requests.packages()
    }
}
