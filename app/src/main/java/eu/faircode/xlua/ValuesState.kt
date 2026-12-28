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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.security.SecureRandom
import java.util.Locale

// What the screen of the fake values shows, and the texts it makes of that; ActivityValues loads and saves
internal class ValuesState(
    private val context: Context,
    val packageName: String?, // null for the values of all apps
    val label: String
) {
    val global: Boolean get() = packageName == null

    // What is saved and entered, and what else the service has for the screen, null until it is loaded
    val form = ValuesForm(packageName == null)
    var loaded by mutableStateOf<LoadedValues?>(null)
    val restricted = mutableStateListOf<String>() // The groups which restrict the app
    // For the values of all apps how many apps each group restricts, null until they are counted
    var restricting by mutableStateOf<Map<String, Int>?>(null)
    private val random = SecureRandom()

    var loading by mutableStateOf(true)
    var failure by mutableStateOf<String?>(null) // Why there is no form, see LoadFailed
    var saving by mutableStateOf(false)
    var picker by mutableStateOf<String?>(null) // The value chosen on its page, which replaces the values
    // The apps of the picker of the visible apps while it is open, by label, see AppsPicker
    var pickerApps by mutableStateOf<List<XApp>?>(null)

    fun randomize(field: ValueField) = form.randomize(field, random)

    fun groupTitle(group: String): String = Groups.getTitle(context, group)

    fun fieldTitle(field: ValueField): String =
        if (field.title == 0) field.key else context.getString(field.title)

    private fun appLocale(): Locale = context.resources.configuration.locales[0]

    // The first item is no value, which for an app means the value for all apps, when there is one
    fun dropdownLabels(field: ValueField): List<String> {
        val names = context.resources.getStringArray(field.kind.labels)
        val inherited = field.kind.options.indexOf(form.inherited(field))
        if (inherited > 0) names[0] = context.getString(R.string.title_global, names[inherited])
        return names.toList()
    }

    // The operator of a value, like "Germany · Telekom.de (262 01)", the test network for none
    fun operatorLabel(value: String?): String =
        Operators.parse(value)?.let { Operators.label(context, it, appLocale()) }
            ?: context.getString(R.string.title_operator_default)

    fun selectDropdown(field: ValueField, label: String) {
        val index = dropdownLabels(field).indexOf(label).coerceAtLeast(0)
        form.enter(field, field.kind.options[index])
    }

    // What an empty field gives: for an app the value for all apps, else the default of the script, else none
    fun placeholder(field: ValueField): String = form.inherited(field) ?: field.builtin ?: context.getString(
        when {
            field.key == FakeIds.ANDROID_ID -> R.string.title_value_android_id_short
            field.title == 0 -> R.string.title_value_not_set
            else -> R.string.title_value_none
        }
    )

    // What applies in the row: the value entered or chosen, else the value for all apps or the default, with a tag
    // which tells which
    fun rowDisplay(field: ValueField): Pair<String, Int?> {
        var tag: Int? = null
        val shown: String
        val options = field.kind.options
        val entered = form.value(field)?.takeIf { options.isEmpty() || it in options }
        val inherited = form.inherited(field)
        if (field.isId) {
            val mode = form.mode(field)
            // The value the app gets, which the service derives for it when all apps have none
            val boot = form.bootValue(field)
            when (mode) {
                FakeIds.INHERIT -> {
                    shown = if (form.inheritedMode(field) == FakeIds.FIXED)
                        if (inherited == null && field.builtin == null && boot != null) boot else placeholder(field)
                    else boot ?: context.getString(R.string.title_mode_boot)
                    tag = R.string.title_tag_all_apps
                }
                FakeIds.FIXED -> {
                    if (entered == null) {
                        // An app's fixed value which is empty is the one of all apps, like the placeholder of its field
                        if (inherited != null) tag = R.string.title_tag_all_apps
                        else if (field.builtin != null || field.key == FakeIds.ANDROID_ID)
                            tag = R.string.title_tag_default
                    }
                    shown = entered ?: placeholder(field)
                }
                else -> shown = boot ?: context.getString(R.string.title_mode_boot)
            }
        } else {
            shown = when {
                field.kind == ValueKind.OPERATOR -> operatorLabel(entered ?: inherited)
                options.isNotEmpty() -> dropdownLabels(field)[options.indexOf(entered ?: inherited).coerceAtLeast(0)]
                else -> entered ?: placeholder(field)
            }
            // An app without its own value gets the one of all apps, also where that is the default
            if (entered == null)
                if (!global) tag = R.string.title_tag_all_apps
                else if (field.builtin != null) tag = R.string.title_tag_default
        }
        return shown to tag
    }

    // Why the value is not valid, null for one which is or which was not checked yet
    fun errorText(field: ValueField): String? =
        if (form.invalid != field.key) null
        else if (field.rule != null) context.getString(field.rule)
        else context.getString(R.string.msg_invalid, form.value(field))

    // Under each value: the group which reads it and whether it restricts the app, or for all apps how many apps it
    // restricts; a value no group reads has no line. For all apps the groups with how many apps they restrict, the
    // same number once; for an app the groups, those which do not restrict it marked, with Restrict for them
    fun readerText(field: ValueField): Pair<String?, List<String>> {
        val groups = loaded?.readers?.get(field.key) ?: return null to emptyList()
        val separator = context.getString(R.string.title_list_separator)
        if (global) {
            val restricting = restricting
                ?: return groups.joinToString(separator) { groupTitle(it) } to emptyList()
            val counts = groups.map { restricting[it] ?: 0 }.toSet()
            val same = counts.size == 1
            val titles = groups.map { group ->
                val title = groupTitle(group)
                val apps = restricting[group] ?: 0
                when {
                    same -> title
                    apps == 0 -> context.getString(R.string.title_hint_no_apps, title)
                    else -> context.resources.getQuantityString(R.plurals.title_reader_apps, apps, title, apps)
                }
            }
            var text = titles.joinToString(separator)
            if (same) {
                val apps = counts.first()
                text = if (apps == 0) context.getString(R.string.title_hint_no_apps, text)
                else context.resources.getQuantityString(R.plurals.title_reader_apps, apps, text, apps)
            }
            return text to emptyList()
        }
        val unrestricted = mutableListOf<String>()
        val titles = groups.map { group ->
            val title = groupTitle(group)
            if (group in restricted) title
            else {
                unrestricted.add(group)
                context.getString(R.string.title_reader_unrestricted, title)
            }
        }
        return titles.joinToString(separator) to unrestricted
    }

    // The note under a field: what applies when it is empty is its placeholder, see placeholder, so only the
    // format of a list of features, which has no default, or the location type it is used with
    fun fieldHint(field: ValueField): String? {
        if (field.locationType == null) return field.hint?.let(context::getString)
        if (form.isUsed(field)) return null
        val titles = context.resources.getStringArray(ValueKind.LOCATION.labels)
        return context.getString(R.string.title_value_used_with, titles[ValueKind.LOCATION.options.indexOf(field.locationType)])
    }
}
