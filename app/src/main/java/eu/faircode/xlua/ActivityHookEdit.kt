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
import android.net.Uri
import android.os.Bundle
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import com.google.android.material.snackbar.Snackbar
import java.io.ByteArrayInputStream
import java.nio.charset.StandardCharsets
import java.util.function.Consumer
import java.util.function.Supplier
import org.json.JSONObject
import org.luaj.vm2.LuaError
import org.luaj.vm2.compiler.LuaC

// Edit a hook definition; saving creates or updates a custom definition
class ActivityHookEdit : ActivityBase() {
    companion object {
        private const val TAG = "XLua.HookEdit"

        private const val EXTRA_ID = "id"

        // A recreation, like for another theme, keeps what was entered, see onSaveInstanceState
        private const val STATE_ID = "id"
        private const val STATE_UNCHANGED = "unchanged"
        private const val STATE_TAB = "tab"
        private const val STATE_FIELDS = "fields"

        private val NOT_FILE_NAME = Regex("[^A-Za-z0-9._-]")

        @JvmStatic
        fun getIntent(context: Context, id: String?): Intent {
            val intent = Intent(context, ActivityHookEdit::class.java)
            intent.putExtra(EXTRA_ID, id)
            return intent
        }

        // Like Data.putCustom stores it, with a script which compiles, which would else only fail in the apps; the error
        // shows where. Also for import. Only built-in definitions resolve a script '@name', see XHook.readHooks.
        @JvmStatic
        @Throws(Exception::class)
        fun check(jhook: JSONObject) {
            XHook.fromJSONObject(jhook).validate()
            val script = jhook.getString("luaScript")
            LuaC.instance.compile(
                ByteArrayInputStream(script.toByteArray(StandardCharsets.UTF_8)),
                "script"
            )
        }
    }

    private lateinit var state: HookEditState

    private val exportLauncher: ActivityResultLauncher<String> = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        // The file can come back to a screen which was created again and still loads its definition, on the same
        // background thread; what has no field, like deoptimize, would be missing in the file
        if (uri != null)
            submit { runOnUiThread { if (state.hookId == null || !state.loading) export(uri) } }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        state = HookEditState(this)

        // A definition saved meanwhile can have another id than the one the screen was started with
        state.hookId = if (savedInstanceState == null)
            intent.getStringExtra(EXTRA_ID)
        else
            savedInstanceState.getString(STATE_ID)
        state.tab = savedInstanceState?.getInt(STATE_TAB, 0) ?: 0

        if (savedInstanceState != null) {
            val fields = savedInstanceState.getBundle(STATE_FIELDS)
            state.form.texts.forEach { it.set(fields?.getString(it.name) ?: "") }
            state.form.switches.forEach { it.set(fields?.getBoolean(it.name, false) ?: false) }
        } else if (state.hookId == null) {
            state.form.fillNew()
            state.unchanged = state.form.digest()
        }

        // The fields are restored above, the loaded definition does not replace them then
        val restored = (savedInstanceState != null && savedInstanceState.containsKey(STATE_UNCHANGED))
        if (restored)
            state.unchanged = savedInstanceState.getString(STATE_UNCHANGED)

        state.spinner = (state.hookId != null)

        val actions = HookEditActions(
            onBack = { onBackPressedDispatcher.onBackPressed() },
            onSave = ::save,
            onExport = {
                Ui.pick(this, exportLauncher, state.form.name.trim().replace(NOT_FILE_NAME, "_") + ".json")
            },
            onDelete = ::delete,
            onCheck = ::checkTarget
        )
        setContentView(composeView(this) { HookEditScreen(state, actions) })

        // A definition which is still loading has no changes
        confirmLeaving(Supplier { state.unchanged != null && state.unchanged != state.form.digest() })

        load(state.hookId, !restored)
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_ID, state.hookId)
        // Not while loading, the fields are filled after a recreation then
        if (state.unchanged != null && !state.refill)
            outState.putString(STATE_UNCHANGED, state.unchanged)
        outState.putInt(STATE_TAB, state.tab)
        outState.putBundle(STATE_FIELDS, Bundle().apply {
            state.form.texts.forEach { putString(it.name, it.get()) }
            state.form.switches.forEach { putBoolean(it.name, it.get()) }
        })
    }

    // The fields show the definition, unless they show what was entered before a recreation.
    // An existing definition cannot be saved until it is loaded (see EditorBar), so a failed load is retried.
    private fun load(id: String?, fill: Boolean) {
        val context = applicationContext
        // Until the fields show the definition the first time, also on a retry; a later load, see delete, runs in the
        // background and leaves the spinner alone
        if (state.loading && id != null)
            runOnUiThread { state.spinner = true }
        Ui.submit(Ui.Task {
            // Only an existing definition needs its script, the others none
            val hooks = Data.getAllHooks(context, id)
            val ids = Data.getBuiltinIds(context)
            val names = Data.getGroupNames(hooks)
            val loadedHook = if (id == null) null else hooks.firstOrNull { it.id == id }
            val jhook = if (loadedHook == null) null else Data.toEditable(loadedHook)
            runOnUiThread {
                state.builtinIds = ids.toSet()
                state.knownIds.clear()
                state.knownIds.addAll(hooks.map { it.id })
                state.groups = names
                if (jhook != null) {
                    state.hook = loadedHook
                    if (fill)
                        state.fill(jhook)
                }
                state.loading = false
                state.refill = false
                state.spinner = false
            }
        }, Consumer { ex ->
            postUnlessGone { state.spinner = false }
            // This screen does not load again by itself
            Ui.error(this, TAG, ex, Runnable { load(id, fill) }, Snackbar.LENGTH_INDEFINITE)
        })
    }

    // The definition as entered, null with an error shown at a field or as a message
    private fun getDefinitionOrShowError(): JSONObject? = try {
        state.getDefinition()
    } catch (ex: Throwable) {
        Ui.message(this, getString(R.string.msg_error, Ui.describe(this, ex)))
        null
    }

    // The enabled switch of the definition enables or disables it
    private fun save() {
        val jhook = getDefinitionOrShowError() ?: return

        // The fields as saved, also when they change meanwhile
        val entered = state.form.digest()
        // A built-in definition saved unchanged would become a custom copy, which updates of the app no longer reach
        if (state.hook?.isBuiltin == true && entered == state.unchanged) {
            Ui.message(this, getString(R.string.msg_no_changes))
            return
        }
        val context = applicationContext
        // A new definition, also one saved with another name, is not assigned to apps yet
        val before = state.hook?.id
        val store = Runnable {
            run(TAG, Ui.Task {
                try {
                    check(jhook)
                } catch (ex: LuaError) {
                    postUnlessGone { state.showScriptError(ex) }
                    return@Task
                }
                val saved = Data.putCustom(context, jhook)
                runOnUiThread {
                    state.knownIds.add(saved.id)
                    state.hook = saved
                    state.hookId = saved.id
                    state.unchanged = entered
                }
                if (saved.id == before)
                    Ui.message(this, getString(R.string.msg_saved_restart))
                else
                    Ui.message(
                        this,
                        if (before == null)
                            getString(R.string.msg_saved_restart)
                        else
                            getString(R.string.msg_hook_saved_as, saved.id, before),
                        getString(R.string.title_restrict_too),
                        Runnable {
                            run(TAG, Ui.Task {
                                Ui.message(
                                    this,
                                    Data.restrictForGroups(context, listOf(saved))
                                )
                            })
                        }
                    )
            })
        }
        // Another definition with the id entered would be gone: a custom one with its script, a built-in one in
        // all apps which have it, which import, Downloads and a restore ask about too
        val id = XHook.id(jhook.optString("collection"), jhook.optString("name"))
        if (id == before || !state.knownIds.contains(id))
            store.run()
        else
            Ui.areYouSure(
                this,
                if (state.builtinIds.contains(id))
                    getString(R.string.msg_import_replaces, "\n• $id")
                else
                    getString(R.string.msg_hook_replaces, id),
                R.string.menu_save,
                store
            ).also(::track)
    }

    // Deleting a definition which replaces a built-in one brings back the built-in one, which is shown then
    private fun delete() {
        val current = state.hook ?: return
        val id = current.id
        val restores = state.builtinIds.contains(id)
        Ui.areYouSure(
            this,
            getString(
                if (restores) R.string.msg_remove_restores else R.string.msg_delete_sure,
                id
            ),
            if (restores) R.string.menu_restore_builtin else R.string.menu_delete,
            Runnable {
                // A recreation before the built-in one is shown shows it too, not what was deleted
                state.refill = restores
                val context = applicationContext
                run(TAG, Ui.Task {
                    try {
                        Data.putHook(context, id, null)
                    } catch (ex: Throwable) {
                        // Nothing replaces the fields, so a recreation keeps what is entered
                        runOnUiThread { state.refill = false }
                        throw ex
                    }
                    if (restores) {
                        load(id, true)
                        Ui.message(this, getString(R.string.msg_builtin_restored, id))
                    } else
                        runOnUiThread { finish() }
                })
            }
        ).also(::track)
    }

    private fun export(uri: Uri) {
        val jhook = getDefinitionOrShowError() ?: return
        val context = applicationContext
        run(TAG, Ui.Task {
            Util.writeText(context, uri, Util.jsonText(jhook))
            Ui.message(this, resources.getQuantityString(R.plurals.msg_hooks_exported, 1, 1))
        })
    }

    private fun checkTarget() {
        if (!state.hasClass())
            return
        val className = state.form.className.trim()
        val member = state.form.method.trim()
        val params = state.form.parameterTypes
        val returnType = state.form.returnType.trim()
        val context = applicationContext
        val target = state.target()
        state.checked = target to getString(R.string.title_checking)
        submit(Runnable {
            val result = describeTarget(context, className, member, params, returnType)
            runOnUiThread { state.checked = target to result }
        })
    }
}
