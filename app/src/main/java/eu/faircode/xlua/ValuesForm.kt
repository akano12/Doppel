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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.util.Random
import java.util.TreeSet

// The values of all apps or of one app: what is saved, and what is entered on the screen of Fake values
internal class ValuesForm(private val global: Boolean) {
    // The fields, none until the values are loaded
    var sections by mutableStateOf<List<FieldSection>>(emptyList())
        private set
    private val fields: List<ValueField> get() = sections.flatMap { it.fields }
    val isEmpty: Boolean get() = sections.isEmpty()

    // What is saved, which a load replaces: state, so the rows show a new load
    private val values = mutableStateMapOf<String, String>()
    private val globals = mutableStateMapOf<String, String>() // Of all apps, none when these are the values
    private val bootValues = mutableStateMapOf<String, String>() // Of the app, see FakeIds

    // What is entered, and how an identifier gets its value, by key, see FakeIds
    private val drafts = mutableStateMapOf<String, String>()
    private val modes = mutableStateMapOf<String, String>()
    // The boot mode chosen last, which its choice keeps while the value is fixed or inherited
    private val bootModes = mutableStateMapOf<String, String>()

    // Entered before the screen was created again, until the fields are there; the same for the values switched on
    private var restored: Map<String, String?>? = null
    private var restoredOpened: Set<String> = emptySet()

    var expanded by mutableStateOf<Set<String>>(emptySet()) // Rows open, also after a new load
    private var opened by mutableStateOf<Set<String>>(emptySet()) // Own values switched on which are still empty
    var focus by mutableStateOf<String?>(null) // The value whose field takes the keyboard
    var invalid by mutableStateOf<String?>(null) // The value which is not valid, until something else is entered
        private set

    // Shows what is saved. What is entered stays, like values not saved or typed during a save
    fun show(values: Map<String, String>, globals: Map<String, String>, bootValues: Map<String, String>, custom: Collection<String>) {
        val kept = restored ?: entered()
        this.values.clear(); this.values.putAll(values)
        this.globals.clear(); this.globals.putAll(globals)
        this.bootValues.clear(); this.bootValues.putAll(bootValues)
        sections = ValueFields.sections(custom)
        fill()
        opened = opened + restoredOpened
        restoredOpened = emptySet()
        kept.forEach { (key, value) -> enterSetting(key, value) }
        restored = null
    }

    // What changes, expanded and switchedOn gave before the screen was created again
    fun restore(changes: Map<String, String?>?, expanded: Set<String>, opened: Set<String>) {
        restored = changes
        this.expanded = expanded
        restoredOpened = opened
    }

    fun switchedOn(): Set<String> = opened + restoredOpened

    // The settings to save, null for one to remove, like of an empty field
    fun changes(): Map<String, String?> = restored ?: entered()

    fun changedCount(): Int = entered().keys.map(FakeIds::baseKey).toSet().size

    private fun entered(): Map<String, String?> {
        val changed = HashMap<String, String?>()
        for (field in fields)
            FakeIds.putChanges(
                changed, field.key, if (field.isId) mode(field) else null, if (field.isId) savedMode(field) else null,
                value(field), values
            )
        return changed
    }

    // The fields as saved, for Discard
    fun discard() {
        fill()
        opened = emptySet()
        invalid = null
    }

    private fun fill() {
        drafts.clear()
        modes.clear()
        bootModes.clear()
        for (field in fields) {
            drafts[field.key] = values[field.key].orEmpty()
            if (field.isId) keepMode(field.key, savedMode(field))
        }
    }

    // Like entered by the user, an empty field for null; a mode like chosen
    private fun enterSetting(key: String, value: String?) {
        val base = FakeIds.baseKey(key)
        if (fields.none { it.key == base }) return
        if (key == base) drafts[key] = value.orEmpty()
        else keepMode(
            base,
            if (value != null && value != FakeIds.INHERIT) value
            else if (global) FakeIds.getMode(base, null, null)
            else FakeIds.INHERIT
        )
    }

    private fun keepMode(key: String, mode: String) {
        modes[key] = mode
        if (mode == FakeIds.BOOT || mode == FakeIds.BOOT_ALL) bootModes[key] = mode
    }

    // The text of the field
    fun draft(field: ValueField): String = drafts[field.key].orEmpty()

    // What is entered, trimmed and with a decimal point for numbers, null for an empty field
    fun value(field: ValueField): String? {
        val text = draft(field)
        if (!field.kind.typed) return text.ifEmpty { null }
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        return if (field.kind == ValueKind.NUMBER) ValueFields.decimal(trimmed) else trimmed
    }

    // The value of all apps, which an app gets without its own; none when these are the values of all apps
    fun inherited(field: ValueField): String? = globals[field.key]

    // The mode chosen, that of all apps, and that saved for the scope: of all apps with their default, else of the app,
    // INHERIT for none
    fun mode(field: ValueField): String = modes[field.key] ?: savedMode(field)
    fun inheritedMode(field: ValueField): String = FakeIds.getMode(field.key, globals, null)
    private fun savedMode(field: ValueField): String = FakeIds.getSavedMode(field.key, values, global)

    // The value the service makes for the app until the next restart, which is known for the mode which is saved
    fun bootValue(field: ValueField): String? = if (mode(field) == savedMode(field)) bootValues[field.key] else null

    fun enter(field: ValueField, text: String?) {
        drafts[field.key] = text.orEmpty()
        invalid = null
    }

    fun randomize(field: ValueField, random: Random) = enter(field, FakeIds.generate(field.key, random))

    // Whether the app has its own value, or one switched on which is still empty; always for all apps
    fun isOwn(field: ValueField): Boolean = when {
        global -> true
        field.isId -> modes[field.key] != FakeIds.INHERIT
        else -> value(field) != null || (field.kind.typed && field.key in opened)
    }

    fun ownCount(): Int = fields.count(::isOwn)

    // Switching on an own value of the app chooses Fixed, or the choice of all apps of a list, and opens the editor;
    // switching it off chooses the values of all apps, which empties the field, except for an identifier, which keeps
    // what was entered until saved. A value with a page of its own is switched on by the choice there
    fun setOwn(field: ValueField, own: Boolean) {
        val options = field.kind.options
        if (field.isId)
            modes[field.key] = if (own) FakeIds.FIXED else FakeIds.INHERIT
        else if (options.isNotEmpty())
            drafts[field.key] = (if (own) inherited(field).takeIf { it in options } ?: options[1] else null).orEmpty()
        else if (own) {
            opened = opened + field.key
            focus = field.key
        } else {
            opened = opened - field.key
            drafts[field.key] = ""
        }
        expanded = if (own) expanded + field.key else expanded - field.key
        invalid = null
    }

    fun setMode(field: ValueField, mode: String) {
        keepMode(field.key, mode)
        // An app's value switched off has nothing to edit
        if (mode == FakeIds.INHERIT) expanded = expanded - field.key
        invalid = null
    }

    // New each boot, like it was chosen last
    fun setBootMode(field: ValueField) = setMode(field, bootModes[field.key] ?: FakeIds.BOOT)

    // Whether the values are valid; the field of the first one which is not takes the focus, which scrolls to it
    fun validate(): Boolean {
        val field = fields.firstOrNull { !isValid(it) }
        invalid = field?.key
        if (field == null) return true
        expanded = expanded + field.key
        focus = field.key
        return false
    }

    // The field of an identifier is hidden unless it is fixed: what it keeps of before is not checked then; a value saved
    // before is not checked either, so it does not stop saving the other values
    private fun isValid(field: ValueField): Boolean {
        val entered = value(field) ?: return true
        if (field.isId && mode(field) != FakeIds.FIXED) return true
        return entered == values[field.key] || field.isValid(entered)
    }

    // The location type which applies: the one entered for this scope, else the one of all apps
    private fun locationType(): String? {
        val field = fields.firstOrNull { it.kind == ValueKind.LOCATION } ?: return null
        return value(field) ?: inherited(field)
    }

    // The coordinates are used for a fixed location only, the accuracy for a coarse real location only, see location.lua
    fun isUsed(field: ValueField): Boolean = field.locationType == null || field.locationType == locationType()
}

// What the service has for the screen of Fake values
internal class LoadedValues private constructor(
    val values: Map<String, String>,
    val globals: Map<String, String>,
    val bootValues: Map<String, String>,
    val custom: Collection<String>, // Settings of custom definitions
    // The groups which read a value, by its key, and which restrict the app
    val readers: Map<String, List<String>>,
    val restricted: Set<String>,
    val app: XApp?, // The app of the values, when they are of one app
    val hooks: List<XHook>,
    val collection: List<String>
) {
    companion object {
        // In the background; without a package the values of all apps
        fun load(context: Context, packageName: String?): LoadedValues {
            val values = Data.getSettings(context, packageName ?: Data.GLOBAL)
            val globals = if (packageName == null) emptyMap() else Data.getSettings(context, Data.GLOBAL)
            val hooks = Data.getHooks(context)
            val collection = Data.getCollection(context)

            val readers = readersOf(hooks)
            val localized = ApplicationEx.localized(context)
            readers.values.forEach { Groups.sortByTitle(localized, it) }

            val app = if (packageName == null) null else Data.getApp(context, packageName, -1)

            return LoadedValues(
                values, globals,
                // What the app gets of the identifiers the service derives, new each boot and the default Android ID
                if (app == null) emptyMap() else Data.getBootValues(context, app.packageName, app.uid),
                customOf(readers.keys), readers,
                app?.assignments.orEmpty().mapTo(HashSet()) { it.group }, app, hooks, collection
            )
        }

        // How many apps each group restricts; reads all apps, see Ui.submitList
        fun countRestricting(context: Context): Map<String, Int> {
            val counts = HashMap<String, Int>()
            for (app in Data.getApps(context))
                app.assignments.mapTo(HashSet()) { it.group }.forEach { counts.merge(it, 1, Int::plus) }
            return counts
        }

        // The groups which read each setting
        fun readersOf(hooks: List<XHook>): Map<String, MutableList<String>> {
            val readers = HashMap<String, MutableList<String>>()
            for (hook in hooks)
                for (name in hook.settings) {
                    val groups = readers.getOrPut(name) { mutableListOf() }
                    if (hook.group !in groups) groups.add(hook.group)
                }
            return readers
        }

        // Settings which have no field yet, but not those of the service only
        fun customOf(settings: Set<String>): Set<String> = settings.filterTo(TreeSet()) {
            ValueFields.of(it) == null && it != FakeIds.DRM_ID && it != FakeIds.LOCATION_KEY
        }

        // Saves the changes and stops the app once, so it starts with the new values, and gives the message of it; in the
        // background. In one transaction: a failure saves none of them, so the app does not need to be stopped for it
        @StringRes
        fun save(context: Context, packageName: String?, changes: Map<String, String?>): Int {
            // Like for restrictions, the app is stopped when it is stopped automatically
            val app = if (packageName == null) null else Data.getApp(context, packageName, -1)
            Data.putSettings(context, changes.map { (key, value) -> arrayOf(packageName ?: Data.GLOBAL, key, value) })
            if (app != null && app.stopsAutomatically()) {
                Data.forceStop(context, app)
                return R.string.msg_saved
            }
            // Persistent apps restart with the device only
            return if (app != null && app.persistent) R.string.msg_saved_reboot else R.string.msg_saved_restart
        }
    }
}
