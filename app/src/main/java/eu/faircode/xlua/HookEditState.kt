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
import androidx.annotation.StringRes
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.referentialEqualityPolicy
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.FocusRequester
import org.json.JSONObject
import org.luaj.vm2.LuaError

// How Lua names the script which ActivityHookEdit.check compiles
private val SCRIPT_ERROR = Regex("\\[string \"script\"\\]:(\\d+): (.*)", RegexOption.DOT_MATCHES_ALL)

// The line and the message of an error of ActivityHookEdit.check; without a line the whole message
internal fun scriptError(message: String): Pair<Int?, String> {
    val (line, text) = SCRIPT_ERROR.matchEntire(message)?.destructured ?: return null to message
    return line.toIntOrNull() to text
}

// Where a line of a text starts, the first one being 1, or its last line when it has fewer
internal fun lineStart(text: CharSequence, line: Int): Int {
    var start = 0
    for (i in 1 until line) {
        val end = text.indexOf('\n', start)
        if (end < 0)
            break
        start = end + 1
    }
    return start
}

// The fields of the editor which can have an error or take the focus
internal enum class HookField {
    Collection, Group, Name, Author, Version, ClassName, MinSdk, MaxSdk, MinApk, MaxApk, Script
}

// What the editor of a definition shows, and the checks of what was entered; ActivityHookEdit loads and saves
internal class HookEditState(private val context: Context) {
    // XHook.equals compares the id only, so a state compared by equals would drop a reload of changed definitions
    var hook by mutableStateOf<XHook?>(null, referentialEqualityPolicy()) // null for a new one or one loading
    var hookId by mutableStateOf<String?>(null) // Also while loading, null for a new definition which is not saved yet
    var builtinIds by mutableStateOf<Set<String>>(emptySet())
    val knownIds = mutableSetOf<String>() // The definitions a save under another id would replace
    var unchanged: String? = null // What was entered when loaded or saved, see HookForm.digest
    var loading by mutableStateOf(true) // Until the definition is loaded, saving cannot tell whether it is new
    var refill = false // The fields are replaced by the definition loading, see ActivityHookEdit.delete

    val form = HookForm()

    var tab by mutableIntStateOf(0)
    val errors = mutableStateMapOf<HookField, String>()
    // The target which was checked, see target, and what the check says; not shown for a target changed since
    var checked by mutableStateOf<Pair<List<String>, String>?>(null)
    var spinner by mutableStateOf(false)
    var groups by mutableStateOf<List<String>>(emptyList())

    var scriptFocusPending by mutableStateOf(false)
    var scriptLine: Int? = null // Where the cursor goes with the focus, see showScriptError
    var focusPending by mutableStateOf<HookField?>(null)

    val focusRequesters = HookField.entries.associateWith { FocusRequester() }
    val viewRequesters = HookField.entries.associateWith { BringIntoViewRequester() }

    fun fill(jhook: JSONObject) {
        errors.clear()
        form.fill(jhook)
        unchanged = form.digest()
    }

    // Shows the error at the field of a number
    private fun noNumber(field: HookField, text: String): Boolean {
        errors.remove(field)
        if (HookForm.number(text, 0) != null)
            return false
        errors[field] = context.getString(R.string.msg_invalid, text.trim())
        return true
    }

    // Shows the error at the field of the maximum when it is below the minimum
    private fun below(field: HookField, max: Int?, min: Int?): Boolean {
        if (max == null || min == null || max >= min)
            return false
        errors[field] = context.getString(R.string.msg_invalid_max, min.toString())
        focusField(field)
        return true
    }

    // The field takes the focus and is scrolled into view once its tab is composed, see DefinitionTab
    private fun focusField(field: HookField) {
        tab = 0
        focusPending = field
    }

    // Shows the error at the field, which takes the focus, and so scrolls into view; false when it is fine
    private fun invalid(field: HookField, bad: Boolean, @StringRes message: Int): Boolean {
        if (bad)
            errors[field] = context.getString(message)
        else
            errors.remove(field)
        if (bad) {
            if (field == HookField.Script) {
                tab = 1
                scriptFocusPending = true
            } else
                focusField(field)
        }
        return bad
    }

    // The fields which every definition needs, checked before the definition is built
    private fun requiredMissing(): Boolean {
        val collectionText = form.collection.trim()
        return invalid(HookField.Collection, collectionText.isEmpty(), R.string.msg_required) ||
                invalid(
                    HookField.Collection,
                    collectionText.contains(',') || form.collection != collectionText,
                    R.string.msg_collection_invalid
                ) ||
                invalid(HookField.Group, form.group.trim().isEmpty(), R.string.msg_required) ||
                invalid(HookField.Name, form.name.trim().isEmpty(), R.string.msg_required) ||
                invalid(HookField.Author, form.author.trim().isEmpty(), R.string.msg_required) ||
                invalid(HookField.ClassName, form.className.trim().isEmpty(), R.string.msg_required) ||
                invalid(HookField.Script, form.script.isEmpty(), R.string.msg_required)
    }

    // Whether there is a class to check, else with the error at its field
    fun hasClass(): Boolean = !invalid(HookField.ClassName, form.className.isBlank(), R.string.msg_required)

    // The definition as entered, null with an error shown at a field
    fun getDefinition(): JSONObject? {
        if (requiredMissing())
            return null
        // In the order of the screen: each has its error, the first one takes the focus
        val wrong = listOf(
            HookField.Version to form.version,
            HookField.MinSdk to form.minSdk,
            HookField.MaxSdk to form.maxSdk,
            HookField.MinApk to form.minApk,
            HookField.MaxApk to form.maxApk
        ).filter { (field, text) -> noNumber(field, text) }
        if (wrong.isNotEmpty()) {
            focusField(wrong.first().first)
            return null
        }
        // A maximum below the minimum would make the definition available nowhere
        if (below(HookField.MaxSdk, form.maxSdkNumber, form.minSdkNumber) ||
            below(HookField.MaxApk, form.maxApkNumber, form.minApkNumber)
        )
            return null
        return form.toDefinition(hook?.let { Data.toEditable(it) })
    }

    // A script which does not compile, at the script like the error of a field, with the cursor on the line
    fun showScriptError(ex: LuaError) {
        val (line, message) = scriptError(ex.message.orEmpty())
        errors[HookField.Script] = if (line == null) message else context.getString(R.string.msg_script_error, line, message)
        scriptLine = line
        tab = 1
        scriptFocusPending = true
    }

    // The fields which say what is hooked
    fun target(): List<String> = listOf(form.className, form.method, form.params, form.returnType)
}
