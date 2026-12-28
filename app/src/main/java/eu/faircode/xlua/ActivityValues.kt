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
import android.util.Log
import com.google.android.material.snackbar.Snackbar
import java.util.function.Consumer

// Fake values read by the hook scripts (param:getSetting), for all apps or for a single app;
// each value tells which group reads it and whether that group is restricted
class ActivityValues : ActivityBase() {
    companion object {
        private const val TAG = "XLua.Values"

        private const val EXTRA_PACKAGE = "package"
        private const val EXTRA_LABEL = "label"

        // A recreation, like for another theme, keeps the values entered and the rows open, see onSaveInstanceState
        private const val STATE_KEYS = "keys"
        private const val STATE_VALUES = "values"
        private const val STATE_EXPANDED = "expanded"
        private const val STATE_OPENED = "opened"
        private const val STATE_PICKER = "picker"

        @JvmStatic
        fun getIntent(context: Context, packageName: String?, label: String?): Intent =
            Intent(context, ActivityValues::class.java).apply {
                putExtra(EXTRA_PACKAGE, packageName)
                putExtra(EXTRA_LABEL, label)
            }
    }

    private lateinit var state: ValuesState

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val packageName = intent.getStringExtra(EXTRA_PACKAGE)
        state = ValuesState(this, packageName, intent.getStringExtra(EXTRA_LABEL) ?: packageName.orEmpty())

        // The values entered are put back in the form when it is built, see load
        if (savedInstanceState != null) {
            val keys = savedInstanceState.getStringArray(STATE_KEYS)
            val entered = savedInstanceState.getStringArray(STATE_VALUES)
            state.form.restore(
                if (keys != null && entered != null && keys.size == entered.size)
                    keys.indices.associateTo(HashMap()) { keys[it] to entered[it] }
                else null,
                savedInstanceState.getStringArray(STATE_EXPANDED).orEmpty().toSet(),
                savedInstanceState.getStringArray(STATE_OPENED).orEmpty().toSet()
            )
            state.picker = savedInstanceState.getString(STATE_PICKER)
        }

        // Changes which are not saved ask first; the search and the pages close before, see ValuesScreen.kt and ValuePicker.kt
        confirmLeaving { state.form.changes().isNotEmpty() }

        val actions = ValuesActions(
            onRetry = ::load,
            onSave = ::validateAndSave,
            onRestrict = ::restrict,
            onChooseApps = ::openPicker,
            onGlobal = { startActivity(getIntent(this, null, null)) }
        )
        setContentView(composeView(this) { ValuesPages(state, onBackPressedDispatcher, actions) })

        load()
    }

    // Empty fields are kept too, as null values, they remove a value when saved
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        val changes = state.form.changes()
        outState.putStringArray(STATE_KEYS, changes.keys.toTypedArray())
        outState.putStringArray(STATE_VALUES, changes.values.toTypedArray())
        outState.putStringArray(STATE_EXPANDED, state.form.expanded.toTypedArray())
        outState.putStringArray(STATE_OPENED, state.form.switchedOn().toTypedArray())
        outState.putString(STATE_PICKER, state.picker)
    }

    // Also when the screen comes back, so the values of all apps, which it shows for an app, are those which another
    // screen may have saved meanwhile; what is entered stays, see load
    override fun onRestart() {
        super.onRestart()
        load()
    }

    // The form cannot be saved until it is built (see validateAndSave), so a failed load is retried; only the first
    // load shows that it loads, later ones show the form as it is until they are done
    private fun load() {
        val requested = state.packageName
        val context = applicationContext
        state.loading = state.form.isEmpty
        state.failure = null
        Ui.submit(Ui.Task {
            val result = LoadedValues.load(context, requested)
            runOnUiThread {
                state.form.show(result.values, result.globals, result.bootValues, result.custom)
                state.loaded = result
                state.restricted.clear(); state.restricted.addAll(result.restricted)
                state.loading = false
            }
            // After the form, which does not need them: all apps take a while to load
            if (requested == null)
                Ui.submitList(Ui.Task {
                    val counts = LoadedValues.countRestricting(context)
                    runOnUiThread { state.restricting = counts }
                }) { ex -> Log.e(TAG, Log.getStackTraceString(ex)) }
        }, Consumer { ex ->
            // Without the form there is nothing to show; the form shown before stays
            if (state.form.isEmpty)
                loadFailed(TAG, ex) {
                    state.loading = false
                    state.failure = it
                }
            else {
                postUnlessGone { state.loading = false }
                // This screen does not load again by itself
                Ui.error(this, TAG, ex, Runnable { load() }, Snackbar.LENGTH_INDEFINITE)
            }
        })
    }

    // Whether the values are valid, see ValuesForm.validate
    private fun validateAndSave(): Boolean {
        // Not before the form is built and its values are read
        if (state.loading) return true
        if (!state.form.validate()) return false

        val changed = state.form.changes()
        if (changed.isEmpty()) {
            Ui.message(this, getString(R.string.msg_no_changes))
            return true
        }

        state.saving = true
        val target = state.packageName
        val hooks = state.loaded?.hooks.orEmpty()
        val context = applicationContext
        run(TAG, Ui.Task {
            val message = try {
                getString(LoadedValues.save(context, target, changed))
            } finally {
                // Also after a failure: the form shows what is saved, the values not saved stay entered, see load
                postUnlessGone {
                    state.saving = false
                    load()
                }
            }
            if (target == null)
                offerStop(message, hooks, changed.keys)
            else
                Ui.message(this, message)
        })
        return true
    }

    // Values for all apps stop none by themselves, since it can be many, one of them in use
    private fun offerStop(message: String, hooks: List<XHook>, changed: Set<String>) {
        val context = applicationContext
        Ui.submitList(Ui.Task {
            val outdated = Data.getOutdated(context, hooks, changed)
            if (outdated.isEmpty())
                Ui.message(this, message)
            else
                Ui.message(this, message, resources.getQuantityString(R.plurals.title_stop_apps, outdated.size, outdated.size)) {
                    stop(outdated)
                }
        }) { ex -> Ui.error(this, TAG, ex) }
    }

    // The apps start with the new values when they are opened again
    private fun stop(apps: List<XApp>) {
        val context = applicationContext
        run(TAG, Ui.Task {
            for (app in apps)
                Data.forceStop(context, app)
            Ui.message(this, resources.getQuantityString(R.plurals.msg_apps_stopped, apps.size, apps.size))
        })
    }

    // All hooks of the group for the app, like the switch of the group on the screen of the app
    private fun restrict(group: String) {
        val current = state.loaded ?: return
        val app = current.app ?: return
        val title = Groups.getTitle(this, group)
        state.restricted.add(group)
        val context = applicationContext
        run(TAG, Ui.Task {
            try {
                Data.assign(context, app, Data.getAvailable(current.hooks, app, current.collection, group), true)
            } catch (ex: Throwable) {
                // Else the hint would say restricted while nothing was assigned
                postUnlessGone { state.restricted.remove(group) }
                throw ex
            }
            Ui.message(this, getString(R.string.msg_group_restricted, title, state.label))
        })
    }

    // The installed apps for the picker of the visible apps, by label, without the app itself, which sees itself
    private fun openPicker() {
        val context = applicationContext
        val own = state.packageName
        Ui.submitList(Ui.Task {
            val collator = Groups.collator()
            val apps = Data.getApps(context)
                .filter { it.packageName != own && !it.isSystemServer() }
                .distinctBy { it.packageName }
                .sortedWith { a, b -> collator.compare(a.label ?: a.packageName, b.label ?: b.packageName) }
            runOnUiThread { state.pickerApps = apps }
        }) { ex -> Ui.error(this, TAG, ex) }
    }
}
