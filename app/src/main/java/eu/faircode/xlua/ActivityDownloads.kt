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
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import org.json.JSONObject

// Community hook definitions of the repository (repo/), packaged with the app
class ActivityDownloads : ActivityBase() {
    companion object {
        private const val TAG = "XLua.Downloads"
        private const val STATE_OPEN = "open"
        private const val STATE_EXPANDED = "expanded"
        private const val STATE_INSTALL = "install"

        private const val REPO = "repo/"
    }

    // The repository and the definitions installed on the device
    private var data by mutableStateOf(DownloadsData())
    private var loading by mutableStateOf(true)
    private var failure by mutableStateOf<String?>(null) // Why there is no list, see LoadFailed

    // The open collection and the descriptions shown in full stay open when the screen is recreated
    private var open by mutableStateOf<String?>(null) // null: the first collection, empty: none
    private var expanded by mutableStateOf<Set<Int>>(emptySet())
    private var installRequest by mutableStateOf<InstallRequest?>(null)
    private var askAgain = -1 // The id of the definition whose install dialog a recreation closed, asked again once loaded

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        open = savedInstanceState?.getString(STATE_OPEN)
        expanded = savedInstanceState?.getIntegerArrayList(STATE_EXPANDED)?.toSet() ?: emptySet()
        askAgain = savedInstanceState?.getInt(STATE_INSTALL, -1) ?: -1

        setContentView(ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                DoppelTheme {
                    DownloadsScreen(
                        data = data,
                        loading = loading,
                        failure = failure,
                        onRetry = ::load,
                        open = open,
                        expanded = expanded,
                        installRequest = installRequest,
                        dispatcher = onBackPressedDispatcher,
                        onBack = { onBackPressedDispatcher.onBackPressed() },
                        onOpenGroup = { open = it },
                        onExpandEntry = { id ->
                            expanded = if (id in expanded) expanded - id else expanded + id
                        },
                        onOpenEntry = { entry ->
                            startActivity(
                                ActivityHookEdit.getIntent(this@ActivityDownloads, entry.key)
                            )
                        },
                        onInstall = { confirmInstall(it) },
                        onRemove = { confirmRemove(it) },
                        onUpdateAll = { confirmUpdateAll() },
                        onInstallDone = { entry, restrict ->
                            installRequest = null
                            install(entry, restrict)
                        },
                        onDismissInstall = { installRequest = null }
                    )
                }
            }
        })
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_OPEN, open)
        outState.putIntegerArrayList(STATE_EXPANDED, ArrayList(expanded))
        installRequest?.let { outState.putInt(STATE_INSTALL, it.entry.id) }
    }

    // The first load, and again after it failed; the editor can change or delete an installed definition
    override fun onResume() {
        super.onResume()
        if (!data.loaded) {
            load()
            return
        }
        val context = applicationContext
        run(TAG, Ui.Task { showInstalled(context) })
    }

    // An error is shown with a retry, since the screen has nothing to show without the list
    private fun load() {
        val context = applicationContext
        loading = true
        failure = null
        Ui.submit(Ui.Task {
            // The list has the time of the update, the definition files, as installed, the rest
            val entries = ArrayList<DownloadEntry>()
            val jlist = JSONObject(readAsset(context, REPO + "list.json")).getJSONArray("list")
            for (i in 0 until jlist.length()) {
                val jentry = jlist.getJSONObject(i)
                val id = jentry.getInt("id")
                val updated = jentry.optLong("updated") * 1000L

                val jhook = readDefinition(context, id)
                val jparams = jhook.getJSONArray("parameterTypes")
                val parameterTypes = Array(jparams.length()) { jparams.getString(it) }

                entries.add(
                    DownloadEntry(
                        id = id,
                        collection = jhook.getString("collection"),
                        group = jhook.getString("group"),
                        name = jhook.getString("name"),
                        author = jhook.optString("author"),
                        version = jhook.optInt("version"),
                        description = jhook.optNullableString("description"),
                        updated = updated,
                        className = jhook.getString("className"),
                        methodName = jhook.optNullableString("methodName"),
                        parameterTypes = parameterTypes
                    )
                )
            }
            entries.sortWith { e1, e2 ->
                val c = e1.collection.compareTo(e2.collection, ignoreCase = true)
                if (c == 0) e1.name.compareTo(e2.name, ignoreCase = true) else c
            }

            val installed = getInstalled(context)
            val builtinIds = Data.getBuiltinIds(context)
            val collection = Data.getCollection(context)

            postUnlessGone {
                data = DownloadsData(entries, installed, builtinIds, collection, loaded = true)
                loading = false
                entries.firstOrNull { it.id == askAgain }?.let { confirmInstall(it) }
                askAgain = -1
            }
        }, { ex ->
            val text = Ui.failure(this, TAG, ex)
            postUnlessGone {
                loading = false
                failure = text
            }
        })
    }

    // All definitions by id, built-in and custom
    private fun getInstalled(context: Context): Map<String, XHook> {
        val installed = HashMap<String, XHook>()
        for (hook in Data.getAllHooks(context, null))
            installed[hook.id] = hook
        return LoadedMap(installed)
    }

    // The list after the installed definitions changed, from the background thread
    private fun showInstalled(context: Context) {
        val installed = getInstalled(context)
        postUnlessGone {
            data = data.copy(installed = installed)
        }
    }

    // A shared definition, by its entry of the list
    private fun readDefinition(context: Context, id: Int): JSONObject =
        JSONObject(readAsset(context, REPO + "hook_" + id + ".json"))

    private fun readAsset(context: Context, name: String): String =
        context.assets.open(name).use { Util.readText(it) }

    // Installing replaces a built-in definition with the same id and adds to definitions hooking the same member;
    // apps restricting the group of the definition can get it too, like for built-in definitions added by updates
    private fun confirmInstall(entry: DownloadEntry) {
        // An update or installing again replaces the definition, also changes made to it with the editor
        if (downloadState(entry, data.installed) != DownloadState.AVAILABLE) {
            track(
                Ui.areYouSure(
                    this,
                    getString(R.string.msg_update_sure, entry.key),
                    R.string.title_update
                ) { install(entry, false) }
            )
            return
        }

        val sb = StringBuilder()
        if (data.builtinIds.contains(entry.key))
            sb.append(getString(R.string.msg_install_replaces, entry.key))
        val overlaps = downloadOverlaps(entry, data.installed, data.collection)
        if (overlaps.isNotEmpty()) {
            if (sb.isNotEmpty())
                sb.append("\n\n")
            sb.append(getString(R.string.msg_install_overlaps))
            for (hook in overlaps)
                sb.append("\n• ").append(hook.id).append(" (")
                    .append(Groups.getTitle(this, hook.group)).append(')')
        }

        installRequest = InstallRequest(entry, sb.toString())
    }

    private fun install(entry: DownloadEntry, restrict: Boolean) {
        val context = applicationContext
        val enabled = data.collection.contains(entry.collection)
        run(TAG, Ui.Task {
            val apps: Int
            try {
                val jhook = readDefinition(context, entry.id)
                val hook = Data.putCustom(context, jhook)
                apps = if (restrict)
                    Data.assignRestricting(context, arrayListOf(hook.id))
                else
                    0
            } finally {
                // Also after an error, which can come after the definition was stored
                showInstalled(context)
            }

            // Hooks of disabled collections are not applied, also not when they are assigned already
            if (!enabled)
                Ui.message(
                    this,
                    getString(R.string.msg_installed_collection, entry.name, entry.collection),
                    getString(R.string.title_enable)
                ) { enableCollection(entry.collection) }
            else if (apps > 0)
                Ui.message(
                    this,
                    resources.getQuantityString(
                        R.plurals.msg_installed_restricted,
                        apps,
                        entry.name,
                        apps
                    )
                )
            else
                Ui.message(this, getString(R.string.msg_installed, entry.name))
        })
    }

    // Updating keeps the id of a definition, so the apps restricting it keep it
    private fun confirmUpdateAll() {
        val entries = data.all.filter { downloadState(it, data.installed) == DownloadState.UPDATE }
        if (entries.isEmpty())
            return
        val count = entries.size
        Ui.areYouSure(
            this,
            resources.getQuantityString(R.plurals.msg_update_all, count, count),
            R.string.title_update
        ) {
            val context = applicationContext
            run(TAG, Ui.Task {
                try {
                    for (entry in entries)
                        Data.putCustom(context, readDefinition(context, entry.id))
                } finally {
                    // Also after an error, which can come after some were updated
                    showInstalled(context)
                }
                Ui.message(
                    this,
                    resources.getQuantityString(R.plurals.msg_updated, count, count)
                )
            })
        }.also(::track)
    }

    // Deleting an installed definition restores the built-in definition it replaced
    private fun confirmRemove(entry: DownloadEntry) {
        val message = getString(
            if (data.builtinIds.contains(entry.key))
                R.string.msg_remove_restores
            else
                R.string.msg_remove_sure,
            entry.name
        )
        Ui.areYouSure(this, message, R.string.title_remove) {
            val context = applicationContext
            run(TAG, Ui.Task {
                try {
                    Data.putHook(context, entry.key, null)
                } finally {
                    // Also after an error, like a failed call of which the service removed the definition
                    showInstalled(context)
                }
                Ui.message(this, getString(R.string.msg_removed, entry.name))
            })
        }.also(::track)
    }

    private fun enableCollection(name: String) {
        val context = applicationContext
        val enabled = ArrayList(data.collection)
        if (!enabled.contains(name))
            enabled.add(name)
        run(TAG, Ui.Task {
            Data.putCollection(context, enabled)
            runOnUiThread {
                data = data.copy(collection = enabled)
            }
            Ui.message(this, getString(R.string.msg_collection_enabled, name))
        })
    }
}

internal enum class DownloadState { AVAILABLE, INSTALLED, UPDATE }

// optString with a null fallback; unlike the one of Android, a JSON null is null too
private fun JSONObject.optNullableString(name: String): String? {
    val value = opt(name)
    if (value == null || value === JSONObject.NULL)
        return null
    return value.toString()
}

internal class DownloadEntry(
    val id: Int,
    val collection: String,
    val group: String,
    val name: String,
    val author: String,
    val version: Int,
    val description: String?,
    val updated: Long,
    val className: String,
    val methodName: String?,
    val parameterTypes: Array<String>
) {
    val key: String
        get() = XHook.id(collection, name)
}

internal data class DownloadsData(
    val all: List<DownloadEntry> = emptyList(),
    val installed: Map<String, XHook> = emptyMap(),
    val builtinIds: Set<String> = emptySet(),
    val collection: List<String> = emptyList(),
    val loaded: Boolean = false
)

internal data class InstallRequest(val entry: DownloadEntry, val message: String)

// Built-in definitions do not count as installed, installing replaces them
internal fun downloadState(entry: DownloadEntry, installed: Map<String, XHook>): DownloadState {
    val hook = installed[entry.key]
    if (hook == null || hook.isBuiltin)
        return DownloadState.AVAILABLE
    return if (hook.version < entry.version) DownloadState.UPDATE else DownloadState.INSTALLED
}

// Other active definitions hooking the same member: both run, one after the other,
// and can undo or break the changes of the other
internal fun downloadOverlaps(
    entry: DownloadEntry,
    installed: Map<String, XHook>,
    collection: List<String>
): List<XHook> {
    val overlaps = installed.values.filter { hook ->
        hook.id != entry.key &&
                hook.isAvailable(null, collection) &&
                hook.className == entry.className &&
                hook.methodName == entry.methodName &&
                hook.parameterTypes.contentEquals(entry.parameterTypes)
    }
    return overlaps.sortedWith { h1, h2 -> h1.id.compareTo(h2.id, ignoreCase = true) }
}
