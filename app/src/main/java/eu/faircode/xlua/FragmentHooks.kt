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
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.util.Log
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.net.toUri
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

// The group which shows its hooks, the others show only their row
internal const val PREF_EXPANDED = "hooks_group"

internal data class HooksUi(
    val hooks: List<XHook> = emptyList(),
    val builtinIds: Set<String> = emptySet(),
    val collection: List<String> = emptyList(),
    val loading: Boolean = true,
    val loaded: Boolean = false,
    val failure: String? = null // Why there are no hooks, see LoadFailed
)

// All hook definitions: built-in, custom and custom replacing built-in, under their groups
class FragmentHooks : FragmentBase() {
    companion object {
        private const val TAG = "XLua.Hooks"

        private const val STATE_IMPORTING = "importing"
        // A larger file is not imported, since reading it whole could run out of memory
        private const val MAX_IMPORT = 8L * 1024 * 1024

        // The resumed tab, which an import reloads when it ends
        @Volatile
        private var shown: FragmentHooks? = null
    }

    private var ui by mutableStateOf(HooksUi())
    private var hidden by mutableStateOf(false)
    private var importing: Uri? = null // The file of an import which waits for its confirmation, asked again after a recreation

    private val importLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let { importHooks(it) } }

    private val exportLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> uri?.let { exportHooks(it) } }

    override fun onResume() {
        shown = this
        hidden = isHidden
        super.onResume()
    }

    override fun onPause() {
        if (shown == this)
            shown = null
        super.onPause()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        this.hidden = hidden
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val context = requireContext()
        val bar = (requireActivity() as ActivityMain).bar
        hidden = isHidden
        return ComposeView(context).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                DoppelTheme {
                    HooksScreen(
                        data = ui,
                        bar = bar,
                        hidden = hidden,
                        dispatcher = requireActivity().onBackPressedDispatcher,
                        onAnchor = { view -> (activity as? ActivityMain)?.addButton = view },
                        onRetry = {
                            ui = ui.copy(loading = true, failure = null)
                            load()
                        },
                        onAdd = {
                            startActivity(Intent(requireContext(), ActivityHookEdit::class.java))
                        },
                        onDownloads = {
                            startActivity(Intent(requireContext(), ActivityDownloads::class.java))
                        },
                        onImport = {
                            Ui.pick(requireActivity(), importLauncher, Ui.MIME_JSON)
                        },
                        onExport = {
                            Ui.pick(requireActivity(), exportLauncher, Ui.datedFileName("hooks"))
                        },
                        onOpen = { id ->
                            startActivity(ActivityHookEdit.getIntent(requireContext(), id))
                        }
                    )
                }
            }
        }
    }

    override fun onViewStateRestored(savedInstanceState: Bundle?) {
        super.onViewStateRestored(savedInstanceState)
        savedInstanceState?.getString(STATE_IMPORTING)?.let { importHooks(it.toUri()) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        if (importing != null)
            outState.putString(STATE_IMPORTING, importing.toString())
    }

    override fun load() {
        val context = requireContext().applicationContext
        submit {
            try {
                val hooks = Data.getAllHooks(context, null)
                val ids = Data.getBuiltinIds(context)
                val collection = Data.getCollection(context)
                // In the order of the group titles shown, like Groups.sortByTitle;
                // by group next, so the hooks of a custom group with the title of another group stay together
                val titles = HashMap<String, String>()
                val localized = ApplicationEx.localized(context)
                for (group in hooks.mapTo(HashSet()) { it.group })
                    titles[group] = Groups.getTitle(localized, group)
                val collator = Groups.collator()
                val sorted = hooks.sortedWith { h1, h2 ->
                    var c = collator.compare(titles[h1.group], titles[h2.group])
                    if (c == 0)
                        c = h1.group.compareTo(h2.group)
                    if (c == 0) h1.name.compareTo(h2.name, ignoreCase = true) else c
                }
                post {
                    ui = HooksUi(LoadedList(sorted), ids, collection, loading = false, loaded = true)
                }
            } catch (ex: Throwable) {
                post { ui = ui.copy(loading = false) }
                loadError(TAG, ex, ui.loaded) { ui = ui.copy(failure = it) }
            }
        }
    }

    // A file with a definition or an array of definitions
    private fun importHooks(uri: Uri) {
        val activity = requireActivity()
        val context = activity.applicationContext
        run(TAG, Ui.Task {
            val text = try {
                Util.readText(context, uri, MAX_IMPORT)
            } catch (ex: Util.FileTooLargeException) {
                Ui.message(activity, ex.message ?: "")
                return@Task
            }
            val parsed: JSONArray? = try {
                if (text.trim().startsWith("["))
                    JSONArray(text)
                else
                    JSONArray().put(JSONObject(text))
            } catch (ex: JSONException) {
                Log.w(TAG, "Import: $ex")
                null
            }
            if (parsed == null || parsed.length() == 0) {
                Ui.message(activity, activity.getString(R.string.msg_no_hooks_file))
                return@Task
            }
            val jarray: JSONArray = parsed
            // Backups and exported definitions are both JSON files with a similar name, see Ui.datedFileName
            for (i in 0 until jarray.length()) {
                val jhook = jarray.optJSONObject(i)
                if (jhook == null || !jhook.has("collection")) {
                    Ui.message(
                        activity,
                        activity.getString(
                            if (jhook != null && jhook.has("format"))
                                R.string.msg_import_backup
                            else
                                R.string.msg_no_hooks_file
                        )
                    )
                    return@Task
                }
                // Like the editor checks it; nothing is imported from a file with a definition which would fail
                try {
                    ActivityHookEdit.check(jhook)
                } catch (ex: Throwable) {
                    Log.w(TAG, "Import: $ex")
                    Ui.message(
                        activity,
                        activity.getString(
                            R.string.msg_error,
                            XHook.id(jhook.optString("collection"), jhook.optString("name")) + ": " + ex.message
                        )
                    )
                    return@Task
                }
            }
            // A definition with the id of a built-in one replaces it in all apps, which Downloads tells too,
            // and one with the id of a custom one replaces its script, which the editor asks about too; a new one comes with
            // a script of someone else, like the ones of a backup
            val preview = Backup.preview(jarray, Data.getBuiltinIds(context), Data.getCustomIds(context))
            post {
                val questions = ArrayList<String>()
                if (preview.replaced.isNotEmpty())
                    questions.add(getString(R.string.msg_import_replaces, Ui.bullets(preview.replaced)))
                if (preview.existing.isNotEmpty())
                    questions.add(getString(R.string.msg_import_existing, Ui.bullets(preview.existing)))
                if (preview.added.isNotEmpty())
                    questions.add(getString(R.string.msg_import_scripts, Ui.bullets(preview.added)))
                importing = uri
                track(
                    Ui.areYouSure(
                        activity,
                        questions.joinToString("\n\n"),
                        R.string.menu_import
                    ) { run(TAG, Ui.Task { putImported(activity, jarray) }) },
                    Runnable { importing = null }
                )
            }
        })
    }

    private fun putImported(activity: Activity, jarray: JSONArray) {
        val context = activity.applicationContext
        try {
            val imported = ArrayList<XHook>()
            var failure = ""
            for (i in 0 until jarray.length())
                try {
                    imported.add(Data.putCustom(context, jarray.getJSONObject(i)))
                } catch (ex: Throwable) {
                    // The definitions before it are stored, which the message tells too
                    if (imported.isEmpty())
                        throw ex
                    failure = Ui.failure(activity, TAG, ex) + "\n"
                    break
                }
            // Apps get the definitions when asked, like when installing from Downloads
            Ui.message(
                activity,
                failure + activity.resources.getQuantityString(
                    R.plurals.msg_hooks_imported,
                    imported.size,
                    imported.size
                ),
                activity.getString(R.string.title_restrict_too)
            ) {
                run(TAG, Ui.Task {
                    Ui.message(activity, Data.restrictForGroups(context, imported))
                })
            }
        } finally {
            // Also the definitions imported before an error
            val tab = shown
            if (tab != null && tab !== this)
                tab.post(tab::load)
            post(this::load)
        }
    }

    // Custom definitions only; built-in definitions are part of the app
    private fun exportHooks(uri: Uri) {
        val activity = requireActivity()
        val context = activity.applicationContext
        run(TAG, Ui.Task {
            val jarray = Data.getCustomHooks(context)
            Util.writeText(context, uri, Util.jsonText(jarray))
            Ui.message(
                activity,
                activity.resources.getQuantityString(
                    R.plurals.msg_hooks_exported,
                    jarray.length(),
                    jarray.length()
                )
            )
        })
    }
}
