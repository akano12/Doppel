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
import androidx.activity.OnBackPressedCallback
import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.android.material.snackbar.Snackbar
import java.security.SecureRandom
import java.util.Locale
import java.util.TimeZone
import java.util.TreeSet
import java.util.function.Consumer
import kotlin.math.abs
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

// Fake values read by the hook scripts (param:getSetting), for all apps or for a single app;
// each value tells which group reads it and whether that group is restricted
class ActivityValues : ActivityBase() {
    companion object {
        private const val TAG = "XLua.Values"

        private const val EXTRA_PACKAGE = "package"
        private const val EXTRA_LABEL = "label"

        private const val GLOBAL = Data.GLOBAL

        // A recreation, like for another theme, keeps the values entered and the rows open, see onSaveInstanceState
        private const val STATE_KEYS = "keys"
        private const val STATE_VALUES = "values"
        private const val STATE_EXPANDED = "expanded"
        private const val STATE_OPENED = "opened"

        // The options of a menu from which on it is a lazy list, see SelectValue
        private const val LONG_MENU = 50

        private const val TYPE_TEXT = 0
        private const val TYPE_NUMBER = 1
        private const val TYPE_TIMEZONE = 2
        private const val TYPE_LOCATION = 3
        private const val TYPE_CONTACTS = 4
        private const val TYPE_OPERATOR = 5

        // The country of the editor of the mobile operator, which is not a setting of its own
        private val OPERATOR_COUNTRY by lazy {
            Field(Operators.SETTING + ".country", R.string.title_operator_country, TYPE_OPERATOR, null)
        }

        private const val INHERIT = FakeIds.INHERIT

        // The longest value of an identifier, which its field takes, and which characters it takes; a value of another
        // form would tell the app it is fake. The serial number is that of the compatibility test of Android (CTS
        // BuildTest.SERIAL_NUMBER_PATTERN, 6 to 20 letters and digits), an IMEI that of 3GPP TS 23.003 (14 digits and a
        // Luhn check digit), a phone number that of ITU E.164 (up to 15 digits) and an email address that of RFC 5321
        // (254 characters, which are the 256 of a path without its angle brackets)
        private const val SERIAL_MAX = 20
        private const val ANDROID_ID_MAX = 16
        private const val IMEI_LENGTH = 15
        private const val MEID_LENGTH = 14
        private const val PHONE_MAX = 15
        private const val EMAIL_MAX = 254
        private const val DIGITS = "0123456789"
        private const val HEX = "0123456789abcdefABCDEF"

        // Dropdown positions to setting values; the first item is no value, which for an app means the value of all apps
        private val LOCATION_VALUES = arrayOf<String?>(null, "set", "coarse")
        private val CONTACTS_VALUES = arrayOf<String?>(null, "1", "0")

        private data class Field(
            val key: String,
            @StringRes val title: Int, // 0 for settings of custom definitions, which show the key
            val type: Int,
            val builtin: String? // Value used by the script when there is no setting
        )

        private data class Section(@StringRes val title: Int)

        // Settings used by the scripts in assets, with their built-in defaults
        private val SECTIONS = listOf<Any>(
            Section(R.string.title_values_identifiers),
            Field(FakeIds.SERIAL, R.string.title_value_serial, TYPE_TEXT, "unknown"),
            // Fixed without a value, the app gets one of its developer which stays, see FakeIds.getBootValues
            Field(FakeIds.ANDROID_ID, R.string.title_value_android_id, TYPE_TEXT, null),
            Field(FakeIds.IMEI, R.string.title_value_imei, TYPE_TEXT, null),
            Field(FakeIds.MEID, R.string.title_value_meid, TYPE_TEXT, null),
            Field("value.phone_number", R.string.title_value_phone_number, TYPE_TEXT, null),
            Field("value.email", R.string.title_value_email, TYPE_TEXT, "private@example.com"),
            Section(R.string.title_values_location),
            Field("location.type", R.string.title_values_location, TYPE_LOCATION, null),
            Field("location.latitude", R.string.title_value_latitude, TYPE_NUMBER, "0"),
            Field("location.longitude", R.string.title_value_longitude, TYPE_NUMBER, "0"),
            Field("location.accuracy", R.string.title_value_accuracy, TYPE_NUMBER, "10000"),
            Section(R.string.section_region),
            Field("value.timezone", R.string.title_value_timezone, TYPE_TIMEZONE, "UTC"),
            Field("value.locale", R.string.title_value_locale, TYPE_TEXT, "en-US"),
            Field(Operators.SETTING, R.string.title_value_operator, TYPE_OPERATOR, null),
            Section(R.string.section_device),
            Field("features.keep", R.string.title_value_features, TYPE_TEXT, null),
            Field("contacts.starred", R.string.title_value_contacts, TYPE_CONTACTS, null),
            Field(XParam.VISIBLE_PACKAGES, R.string.title_value_packages, TYPE_TEXT, null)
        )

        @JvmStatic
        fun getIntent(context: Context, packageName: String?, label: String?): Intent =
            Intent(context, ActivityValues::class.java).apply {
                putExtra(EXTRA_PACKAGE, packageName)
                putExtra(EXTRA_LABEL, label)
            }

        // Keyboards of languages like German and French type a decimal comma, which Java and the scripts (tonumber)
        // do not read, so numbers are saved with a decimal point, see ActivityValuesTest
        @JvmStatic
        fun decimal(value: String): String = value.replace(',', '.')

        // The characters and the length of a field, which its filter takes, also of a paste
        @JvmStatic
        fun filtered(key: String, text: String): String = when (key) {
            FakeIds.SERIAL -> text.filter { it in DIGITS || it in 'a'..'z' || it in 'A'..'Z' }
                .take(SERIAL_MAX).uppercase(Locale.ROOT)
            FakeIds.ANDROID_ID -> text.filter { it in HEX }.take(ANDROID_ID_MAX).lowercase(Locale.ROOT)
            FakeIds.IMEI -> text.filter { it in DIGITS }.take(IMEI_LENGTH)
            FakeIds.MEID -> text.filter { it in HEX }.take(MEID_LENGTH).uppercase(Locale.ROOT)
            // A plus sign only before the first digit, like E.164 writes it; a pasted number can start with a space or
            // with the invisible mark of its direction
            "value.phone_number" ->
                (if (text.firstOrNull { it == '+' || it in DIGITS } == '+') "+" else "") +
                        text.filter { it in DIGITS }.take(PHONE_MAX)
            "value.email" -> text.take(EMAIL_MAX)
            else -> text
        }

        private val SERIAL_RULE = Regex("[0-9A-Za-z]{6,$SERIAL_MAX}")
        private val IMEI_RULE = Regex("[0-9]{$IMEI_LENGTH}")
        private val MEID_RULE = Regex("[0-9A-Fa-f]{$MEID_LENGTH}")
        private val PHONE_RULE = Regex("\\+?[0-9]{1,$PHONE_MAX}")
        private val EMAIL_RULE = Regex("[^@\\s]+@[^@\\s]+")
        // Lowercase hexadecimal like Android gives, 16 digits, fewer for the id which a device updated from before
        // Android 8 keeps for the apps it had: Android made it with Long.toHexString, without leading zeros
        // (SettingsProvider.java at android-7.1.2_r1, and at android-9.0.0_r1 the step of settings version 136)
        private val ANDROID_ID_RULE = Regex("[0-9a-f]{1,$ANDROID_ID_MAX}")

        // The time zones of Java, which a call of getAvailableIDs would copy each time
        private val TIMEZONES: List<String> by lazy { TimeZone.getAvailableIDs().asList() }

        // The time zones for what is typed, also a city like new york; all of them while the field has one, so another can
        // be chosen without clearing it
        @JvmStatic
        fun timezones(typed: String): List<String> {
            val text = typed.trim().replace(' ', '_')
            return if (text in TIMEZONES) TIMEZONES else TIMEZONES.filter { it.contains(text, ignoreCase = true) }
        }

        @JvmStatic
        fun isValid(key: String, value: String): Boolean = try {
            when (key) {
                FakeIds.SERIAL -> value.matches(SERIAL_RULE)
                FakeIds.IMEI -> value.matches(IMEI_RULE) &&
                        FakeIds.luhn(value.substring(0, IMEI_LENGTH - 1)) == value.last() - '0'
                FakeIds.MEID -> value.matches(MEID_RULE)
                "value.phone_number" -> value.matches(PHONE_RULE)
                "value.email" -> value.length <= EMAIL_MAX && value.matches(EMAIL_RULE)
                "value.timezone" -> value in TIMEZONES
                "value.locale" -> {
                    // Tags of languages (BCP 47) without repeats, like locale.lua reads them
                    val tags = HashSet<String>()
                    value.split(',').all { tag ->
                        val locale = Locale.forLanguageTag(tag.trim())
                        locale.language.isNotEmpty() && tags.add(locale.toLanguageTag())
                    }
                }
                "location.latitude" -> abs(finite(value)) <= 90
                "location.longitude" -> abs(finite(value)) <= 180
                "location.accuracy" -> finite(value) > 0
                FakeIds.ANDROID_ID -> value.matches(ANDROID_ID_RULE)
                else -> true
            }
        } catch (_: NumberFormatException) {
            false
        }

        // A number which is not Infinity or NaN, which toDouble takes, also as text, and which no location has
        private fun finite(value: String): Double {
            val number = value.toDouble()
            if (!number.isFinite())
                throw NumberFormatException(value)
            return number
        }

        // The length which a field takes for the text in it, 0 for no limit
        private fun limitOf(key: String, text: String): Int = when (key) {
            FakeIds.SERIAL -> SERIAL_MAX
            FakeIds.ANDROID_ID -> ANDROID_ID_MAX
            FakeIds.IMEI -> IMEI_LENGTH
            FakeIds.MEID -> MEID_LENGTH
            "value.phone_number" -> if (text.startsWith('+')) PHONE_MAX + 1 else PHONE_MAX
            "value.email" -> EMAIL_MAX
            else -> 0
        }

        private fun isDropdown(field: Field): Boolean =
            field.type == TYPE_LOCATION || field.type == TYPE_CONTACTS || field.type == TYPE_OPERATOR

        // The location type which the script uses the value for, null when it is always used
        private fun locationTypeOf(key: String): String? = when (key) {
            "location.latitude", "location.longitude" -> "set"
            "location.accuracy" -> "coarse"
            else -> null
        }
    }

    // Built-in fields and the settings of custom definitions, see load
    private var form by mutableStateOf<List<Any>>(emptyList())

    private var packageName: String? = null // null for the values of all apps
    private var label: String = ""
    private val category: String get() = packageName ?: GLOBAL

    // What the form shows besides what is entered, which a load replaces: state, so the rows show a new load
    private val values = mutableStateMapOf<String, String>()
    private val globals = mutableStateMapOf<String, String>()
    private val bootValues = mutableStateMapOf<String, String>() // Of the app, see FakeIds
    private var restored: Map<String, String?>? = null // Entered for the scope, until its form is built
    private var restoredOpened: Set<String> = emptySet() // The same for the values switched on, see opened
    private val random = SecureRandom()

    // The groups which read a value, by its key, and whether they restrict the app, or how many apps they restrict
    private val readers = mutableStateMapOf<String, List<String>>()
    private val restricting = mutableStateMapOf<String, Int>()
    private var app: XApp? = null // The app of the values, when they are of one app
    private var hooks: List<XHook> = emptyList()
    private var collection: List<String> = emptyList()

    // What is entered, and how an identifier gets its value, by key, see FakeIds
    private val drafts = mutableStateMapOf<String, String>()
    private val modes = mutableStateMapOf<String, String>()
    // The boot mode chosen last, which its choice keeps while the value is fixed or inherited, like the switch of
    // the views did
    private val bootModes = mutableStateMapOf<String, String>()
    private val restricted = mutableStateListOf<String>()
    private var expanded by mutableStateOf<Set<String>>(emptySet()) // Rows open, also after the form is built again
    private var opened by mutableStateOf<Set<String>>(emptySet()) // Own values switched on which are still empty

    private var loading by mutableStateOf(true)
    private var failure by mutableStateOf<String?>(null) // Why there is no form, see LoadFailed
    private var saving by mutableStateOf(false)
    private var errorKey by mutableStateOf<String?>(null)
    private var errorText by mutableStateOf<String?>(null)
    private var focusKey by mutableStateOf<String?>(null) // A value switched on, whose field takes the keyboard
    // The apps of the picker of the visible apps while it is open, by label, see AppsPicker
    private var pickerApps by mutableStateOf<List<XApp>?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        packageName = intent.getStringExtra(EXTRA_PACKAGE)
        label = intent.getStringExtra(EXTRA_LABEL) ?: packageName.orEmpty()

        // The values entered are put back in the form when it is built, see load
        if (savedInstanceState != null) {
            val keys = savedInstanceState.getStringArray(STATE_KEYS)
            val entered = savedInstanceState.getStringArray(STATE_VALUES)
            if (keys != null && entered != null && keys.size == entered.size)
                restored = keys.indices.associateTo(HashMap()) { keys[it] to entered[it] }
            expanded = savedInstanceState.getStringArray(STATE_EXPANDED).orEmpty().toSet()
            restoredOpened = savedInstanceState.getStringArray(STATE_OPENED).orEmpty().toSet()
        }

        // Changes which are not saved ask first; the search closes before, see ValuesScreen
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                if (hasChanges()) confirmDiscard(this@ActivityValues::finish, null)
                else finish()
            }
        })

        setContentView(ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent { DoppelTheme { ValuesScreen() } }
        })

        load()
    }

    // Empty fields are kept too, as null values, they remove a value when saved
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        val changes = restored ?: getChanges()
        outState.putStringArray(STATE_KEYS, changes.keys.toTypedArray())
        outState.putStringArray(STATE_VALUES, changes.values.toTypedArray())
        outState.putStringArray(STATE_EXPANDED, expanded.toTypedArray())
        outState.putStringArray(STATE_OPENED, (opened + restoredOpened).toTypedArray())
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
        val requested = category
        val global = requested == GLOBAL
        val context = applicationContext
        loading = form.isEmpty()
        failure = null
        Ui.submit(Ui.Task {
            val settings = Data.getSettings(context, requested)
            val globalSettings = if (global) HashMap() else Data.getSettings(context, GLOBAL)
            val loadedHooks = Data.getHooks(context)
            val loadedCollection = Data.getCollection(context)

            // Settings which have no field yet, but not those of the service only, and the groups which read each setting
            val known = SECTIONS.filterIsInstance<Field>().mapTo(HashSet()) { it.key }
            val custom = TreeSet<String>()
            val loadedReaders = HashMap<String, MutableList<String>>()
            for (hook in loadedHooks)
                for (name in hook.settings) {
                    if (name !in known && name != FakeIds.DRM_ID && name != FakeIds.LOCATION_KEY) custom.add(name)
                    val groups = loadedReaders.getOrPut(name) { mutableListOf() }
                    if (hook.group !in groups) groups.add(hook.group)
                }
            val localized = ApplicationEx.localized(context)
            loadedReaders.values.forEach { Groups.sortByTitle(localized, it) }

            // Whether the groups restrict the app, or how many apps they restrict
            val loadedRestricted = HashSet<String>()
            val loadedRestricting = HashMap<String, Int>()
            val loadedApp = if (global) null else Data.getApp(context, requested, -1)
            if (global)
                for (other in Data.getApps(context))
                    other.assignments.map { it.group }.toSet().forEach { group ->
                        loadedRestricting.merge(group, 1, Int::plus)
                    }
            else loadedApp?.assignments?.forEach { loadedRestricted.add(it.group) }

            // What the app gets of the identifiers the service derives, new each boot and the default Android ID
            val boot = if (loadedApp == null) HashMap<String, String>()
            else Data.getBootValues(context, requested, loadedApp.uid)

            runOnUiThread {
                // What is entered stays, like values not saved or typed during a save
                if (restored == null) restored = getChanges()

                values.clear(); values.putAll(settings)
                globals.clear(); globals.putAll(globalSettings)
                bootValues.clear(); bootValues.putAll(boot)
                readers.clear(); readers.putAll(loadedReaders)
                restricting.clear(); restricting.putAll(loadedRestricting)
                restricted.clear(); restricted.addAll(loadedRestricted)
                app = loadedApp
                hooks = loadedHooks
                collection = loadedCollection
                form = buildForm(custom)
                fillDrafts()
                opened = opened + restoredOpened
                restoredOpened = emptySet()

                restored?.forEach { (key, value) -> setEntered(key, value) }
                restored = null
                loading = false
            }
        }, Consumer { ex ->
            // Without the form there is nothing to show; the form shown before stays
            val text = if (form.isEmpty()) Ui.failure(this, TAG, ex) else null
            postUnlessGone {
                loading = false
                failure = text
            }
            // This screen does not load again by itself
            if (text == null)
                Ui.error(this, TAG, ex, Runnable { load() }, Snackbar.LENGTH_INDEFINITE)
        })
    }

    private fun buildForm(custom: Set<String>): List<Any> = buildList {
        addAll(SECTIONS)
        if (custom.isNotEmpty()) {
            add(Section(R.string.title_values_custom))
            custom.forEach { add(Field(it, 0, TYPE_TEXT, null)) }
        }
    }

    // Values entered which are not saved, null for an empty field
    private fun getChanges(): MutableMap<String, String?> {
        val changed = HashMap<String, String?>()
        for (field in form.filterIsInstance<Field>()) {
            val mode = if (FakeIds.isId(field.key)) modes[field.key] ?: savedMode(field.key) else null
            FakeIds.putChanges(changed, field.key, mode, mode?.let { savedMode(field.key) }, value(field), values)
        }
        return changed
    }

    private fun hasChanges(): Boolean = (restored ?: getChanges()).isNotEmpty()

    // The mode saved for the scope, of all apps with their default, else of the app, INHERIT for none
    private fun savedMode(key: String): String = FakeIds.getSavedMode(key, values, category == GLOBAL)

    // What is entered, trimmed and with a decimal point for numbers, null for an empty field
    private fun value(field: Field): String? {
        val text = drafts[field.key].orEmpty()
        if (isDropdown(field)) return text.ifEmpty { null }
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        return if (field.type == TYPE_NUMBER) decimal(trimmed) else trimmed
    }

    private fun setDraft(field: Field, text: String?) {
        drafts[field.key] = text.orEmpty()
        // An error is of the text it was given for
        errorKey = null
        errorText = null
    }

    // Like entered by the user, an empty field for null; a mode like chosen
    private fun setEntered(key: String, value: String?) {
        if (key.endsWith(FakeIds.MODE)) {
            val base = FakeIds.baseKey(key)
            if (form.any { it is Field && it.key == base }) {
                modes[base] = when (value) {
                    null, INHERIT -> if (category == GLOBAL) FakeIds.getMode(base, null, null) else INHERIT
                    else -> value
                }
                if (value == FakeIds.BOOT || value == FakeIds.BOOT_ALL) bootModes[base] = value
            }
            return
        }
        if (form.any { it is Field && it.key == key })
            drafts[key] = value.orEmpty()
    }

    // Whether the app has its own value, or one switched on which is still empty; always for all apps
    private fun isOwn(field: Field): Boolean {
        if (category == GLOBAL) return true
        if (FakeIds.isId(field.key)) return modes[field.key] != INHERIT
        return value(field) != null || (!isDropdown(field) && field.key in opened)
    }

    private fun ownCount(): Int =
        form.filterIsInstance<Field>().count { isOwn(it) }

    // Switching on an own value of the app chooses Fixed, or the choice of all apps of a list, and opens the editor;
    // switching it off chooses the values of all apps, which empties the field, except for an identifier, which keeps
    // what was entered until saved
    private fun setOwn(field: Field, own: Boolean) {
        if (FakeIds.isId(field.key))
            modes[field.key] = if (own) FakeIds.FIXED else INHERIT
        else if (field.type == TYPE_OPERATOR)
            drafts[field.key] = if (own) startOperator() else ""
        else if (isDropdown(field)) {
            val options = dropdownValues(field)
            val index = if (own) {
                val inherited = options.indexOf(globals[field.key])
                if (inherited <= 0) 1 else inherited
            } else 0
            drafts[field.key] = options[index].orEmpty()
        } else if (own) {
            opened = opened + field.key
            // The field of a value switched on takes the keyboard, like it did for the views
            focusKey = field.key
        } else {
            opened = opened - field.key
            drafts[field.key] = ""
        }
        expanded = if (own) expanded + field.key else expanded - field.key
        errorKey = null
        errorText = null
    }

    private fun setMode(field: Field, mode: String) {
        modes[field.key] = mode
        if (mode == FakeIds.BOOT || mode == FakeIds.BOOT_ALL) bootModes[field.key] = mode
        // An app's value switched off has nothing to edit
        if (mode == INHERIT) expanded = expanded - field.key
        errorKey = null
        errorText = null
    }

    private fun fieldTitle(field: Field): String =
        if (field.title == 0) field.key else getString(field.title)

    private fun dropdownValues(field: Field): List<String?> =
        when (field.type) {
            TYPE_LOCATION -> LOCATION_VALUES
            else -> CONTACTS_VALUES
        }.toList()

    private fun appLocale(): java.util.Locale = resources.configuration.locales[0]

    // The first item is no value, which for an app means the value for all apps, when there is one
    private fun dropdownLabels(field: Field): List<String> {
        val names = resources.getStringArray(
            when (field.type) {
                TYPE_LOCATION -> R.array.location_types
                else -> R.array.contacts_types
            }
        )
        val global = dropdownValues(field).indexOf(globals[field.key])
        if (global > 0) names[0] = getString(R.string.title_global, names[global])
        return names.toList()
    }

    // The operator of a value, like "Germany · Telekom.de (262 01)", the test network for none
    private fun operatorLabel(value: String?): String =
        Operators.parse(value)?.let { Operators.label(this, it, appLocale()) }
            ?: getString(R.string.title_operator_default)

    // The operator an app's own value starts with: the one of all apps, else the main one of the country of the
    // language of the app, else the first of all
    private fun startOperator(): String {
        Operators.parse(globals[Operators.SETTING])?.let { return it.value }
        val country = appLocale().country.lowercase(java.util.Locale.ROOT)
        if (Operators.of(this, country).isNotEmpty()) return Operators.first(this, country).value
        return Operators.table(this).operators.first().value
    }

    private fun selectDropdown(field: Field, label: String) {
        val index = dropdownLabels(field).indexOf(label).coerceAtLeast(0)
        setDraft(field, dropdownValues(field)[index])
    }

    // What an empty field gives: for an app the value for all apps, else the default of the script, else none
    private fun placeholder(field: Field): String =
        getDefault(field, if (category == GLOBAL) null else globals[field.key])

    // A value which is not set: the value for all apps (inherited), else the default of the script, else none
    private fun getDefault(field: Field, inherited: String?): String = when {
        inherited != null -> inherited
        field.builtin != null -> field.builtin
        field.key == FakeIds.ANDROID_ID -> getString(R.string.title_value_android_id_short)
        else -> getString(if (field.title == 0) R.string.title_value_not_set else R.string.title_value_none)
    }

    // What applies in the row: the value entered or chosen, else the value for all apps or the default, with a tag
    // which tells which; for an identifier also its mode
    private fun rowDisplay(field: Field): Triple<String, Int?, Int?> {
        val global = category == GLOBAL
        var tag: Int? = null
        var pill: Int? = null
        val shown: String
        if (FakeIds.isId(field.key)) {
            val mode = modes[field.key] ?: savedMode(field.key)
            when (mode) {
                INHERIT -> {
                    val inherited = FakeIds.getMode(field.key, globals, null)
                    // The value the app gets, which the service derives for it when all apps have none
                    val boot = if (savedMode(field.key) == INHERIT) bootValues[field.key] else null
                    shown = if (inherited == FakeIds.FIXED)
                        if (globals[field.key] == null && field.builtin == null && boot != null) boot
                        else getDefault(field, globals[field.key])
                    else boot ?: getString(R.string.title_mode_boot)
                    tag = R.string.title_tag_all_apps
                }
                FakeIds.FIXED -> {
                    val entered = value(field)
                    if (entered == null) {
                        // An app's fixed value which is empty is the one of all apps, like the placeholder of its field
                        val inherited = if (global) null else globals[field.key]
                        if (inherited != null) tag = R.string.title_tag_all_apps
                        else if (field.builtin != null || field.key == FakeIds.ANDROID_ID)
                            tag = R.string.title_tag_default
                        shown = getDefault(field, inherited)
                    } else shown = entered
                    pill = R.string.title_mode_fixed
                }
                else -> {
                    val boot = if (mode == savedMode(field.key)) bootValues[field.key] else null
                    shown = boot ?: getString(R.string.title_mode_boot)
                    pill = R.string.title_mode_boot
                }
            }
        } else if (field.type == TYPE_OPERATOR) {
            val entered = value(field)
            if (entered == null && !global) tag = R.string.title_tag_all_apps
            shown = operatorLabel(entered ?: if (global) null else globals[field.key])
        } else if (isDropdown(field)) {
            val labels = dropdownLabels(field)
            val index = dropdownValues(field).indexOf(value(field)).coerceAtLeast(0)
            if (index == 0 && !global) {
                val inherited = dropdownValues(field).indexOf(globals[field.key]).coerceAtLeast(0)
                shown = labels[inherited]
                tag = R.string.title_tag_all_apps
            } else shown = labels[index]
        } else {
            val entered = value(field)
            shown = when {
                entered != null -> entered
                // An app without its own value gets the one of all apps, also where that is the default
                !global -> {
                    tag = R.string.title_tag_all_apps
                    getDefault(field, globals[field.key])
                }
                field.builtin != null -> {
                    tag = R.string.title_tag_default
                    field.builtin
                }
                else -> getDefault(field, null)
            }
        }
        return Triple(shown, tag, pill)
    }

    private fun validationRule(key: String): Int? = when (key) {
        FakeIds.SERIAL -> R.string.rule_serial
        FakeIds.ANDROID_ID -> R.string.rule_android_id
        FakeIds.IMEI -> R.string.rule_imei
        FakeIds.MEID -> R.string.rule_meid
        "value.phone_number" -> R.string.rule_phone_number
        "value.email" -> R.string.rule_email
        else -> null
    }

    // Whether the values are valid; the field of the first one which is not takes the focus, which scrolls to it
    private fun validateAndSave(): Boolean {
        // Not before the form is built and its values are read
        if (loading) return true
        errorKey = null
        errorText = null
        for (field in form.filterIsInstance<Field>()) {
            val entered = value(field)
            // The field of an identifier is hidden unless it is fixed: what it keeps of before is not checked then;
            // a value saved before is not checked either, so it does not stop saving the other values
            val mode = if (FakeIds.isId(field.key)) modes[field.key] ?: savedMode(field.key) else null
            if (entered != null && (mode == null || mode == FakeIds.FIXED) &&
                entered != values[field.key] && !isValid(field.key, entered)
            ) {
                errorKey = field.key
                val rule = validationRule(field.key)
                errorText = if (rule != null) getString(rule) else getString(R.string.msg_invalid, entered)
                expanded = expanded + field.key
                focusKey = field.key
                return false
            }
        }

        val changed = getChanges()
        if (changed.isEmpty()) {
            Ui.message(this, getString(R.string.msg_no_changes))
            return true
        }

        saving = true
        val savedCategory = category
        val context = applicationContext
        run(TAG, Ui.Task {
            val target: XApp?
            val stop: Boolean
            try {
                // Like for restrictions, the app is stopped when it is stopped automatically
                target = if (savedCategory == GLOBAL) null else Data.getApp(context, savedCategory, -1)
                stop = target != null && target.stopsAutomatically()
                // In one transaction: a failure saves none of them, so the app does not need to be stopped for it
                Data.putSettings(context, changed.map { (key, entered) -> arrayOf(savedCategory, key, entered) })
                // Stop the app once, so it starts with the new values
                if (stop) Data.forceStop(context, target)
            } finally {
                // Also after a failure: the form shows what is saved, the values not saved stay entered, see load
                postUnlessGone {
                    saving = false
                    load()
                }
            }
            // Persistent apps restart with the device only
            Ui.message(this, getString(
                when {
                    stop -> R.string.msg_saved
                    target != null && target.persistent -> R.string.msg_saved_reboot
                    else -> R.string.msg_saved_restart
                }
            ))
        })
        return true
    }

    // All hooks of the group for the app, like the switch of the group on the screen of the app
    private fun restrict(group: String) {
        val current = app ?: return
        val title = Groups.getTitle(this, group)
        restricted.add(group)
        val context = applicationContext
        val loadedHooks = hooks
        val enabled = collection
        run(TAG, Ui.Task {
            try {
                Data.assign(context, current, Data.getAvailable(loadedHooks, current, enabled, group), true)
            } catch (ex: Throwable) {
                // Else the hint would say restricted while nothing was assigned
                postUnlessGone { restricted.remove(group) }
                throw ex
            }
            Ui.message(this, getString(R.string.msg_group_restricted, title, label))
        })
    }

    // Under each value: the group which reads it and whether it restricts the app, or for all apps how many apps it
    // restricts; a value no group reads has no line. For all apps the groups with how many apps they restrict, the
    // same number once; for an app the groups, those which do not restrict it marked, with Restrict for them
    private fun readerText(field: Field): Pair<String?, List<String>> {
        val groups = readers[field.key] ?: return null to emptyList()
        val separator = getString(R.string.title_list_separator)
        if (category == GLOBAL) {
            val counts = groups.map { restricting[it] ?: 0 }.toSet()
            val same = counts.size == 1
            val titles = groups.map { group ->
                val title = Groups.getTitle(this, group)
                val apps = restricting[group] ?: 0
                when {
                    same -> title
                    apps == 0 -> getString(R.string.title_hint_no_apps, title)
                    else -> resources.getQuantityString(R.plurals.title_reader_apps, apps, title, apps)
                }
            }
            var text = titles.joinToString(separator)
            if (same) {
                val apps = counts.first()
                text = if (apps == 0) getString(R.string.title_hint_no_apps, text)
                else resources.getQuantityString(R.plurals.title_reader_apps, apps, text, apps)
            }
            return text to emptyList()
        }
        val unrestricted = mutableListOf<String>()
        val titles = groups.map { group ->
            val title = Groups.getTitle(this, group)
            if (group in restricted) title
            else {
                unrestricted.add(group)
                getString(R.string.title_reader_unrestricted, title)
            }
        }
        return titles.joinToString(separator) to unrestricted
    }

    // The location type which applies: the one entered for this scope, else the one of all apps
    private fun locationType(): String? {
        val field = form.filterIsInstance<Field>().firstOrNull { it.type == TYPE_LOCATION } ?: return null
        return value(field) ?: globals[field.key]
    }

    // The coordinates are used for a fixed location only, the accuracy for a coarse real location only,
    // see location.lua; a value which the location type does not use is dimmed
    private fun locationDimmed(field: Field): Boolean {
        val needed = locationTypeOf(field.key) ?: return false
        return needed != locationType()
    }

    // The note under a field: what applies when it is empty is its placeholder, see placeholder, so only the
    // format of a list of features, which has no default, or the location type it is used with
    private fun fieldHint(field: Field): String? {
        val needed = locationTypeOf(field.key)
        if (needed == null)
            return when (field.key) {
                "features.keep" -> getString(R.string.title_value_features_hint)
                XParam.VISIBLE_PACKAGES -> getString(R.string.title_value_packages_hint)
                else -> null
            }
        if (needed == locationType()) return null
        val titles = resources.getStringArray(R.array.location_types)
        return getString(R.string.title_value_used_with, titles[LOCATION_VALUES.indexOf(needed)])
    }

    private fun randomize(field: Field) {
        setDraft(field, FakeIds.generate(field.key, random))
    }

    @Composable
    private fun ValuesScreen() {
        val resources = LocalResources.current
        val scope = rememberCoroutineScope()
        val scroll = rememberScrollState()
        val chips = rememberLazyListState()
        val searchFocus = remember { FocusRequester() }

        // A search restored with the screen is shown again, without the keyboard, like in Downloads
        var query by rememberSaveable { mutableStateOf("") }
        var searchOpen by remember { mutableStateOf(query.isNotEmpty()) }
        var ownOnly by rememberSaveable { mutableStateOf(false) }
        var selected by remember { mutableIntStateOf(0) }
        var jumping by remember { mutableStateOf(false) }
        var headerBottom by remember { mutableIntStateOf(0) }
        // The summary appears once the hint is scrolled away; only that change repaints
        val scrolled by remember {
            derivedStateOf { headerBottom > 0 && scroll.value > headerBottom }
        }
        // Positions in the scroll content, for the chips; plain map, since layout writes it without a repaint
        val sectionTop = remember { HashMap<Int, Int>() }

        val closeSearch = {
            searchOpen = false
            query = ""
        }
        // Back closes the search first, then asks about the changes which are not saved, see onCreate
        BackCallback(onBackPressedDispatcher, searchOpen) { closeSearch() }

        // The sections which have a row to show, by the search and the filter of own values; it reads the drafts and
        // modes only for the filter, so it is done again when those change while the filter is on
        val visible by remember {
            derivedStateOf {
                // By the title shown, in the language of the device, or by the key
                val search = query.trim().let { if (it.isEmpty()) null else Ui.Query(it) }
                val sections = mutableListOf<Pair<Section, MutableList<Field>>>()
                for (item in form) when (item) {
                    is Section -> sections.add(item to mutableListOf())
                    is Field ->
                        if ((!ownOnly || isOwn(item)) &&
                            (search == null || search.`in`(fieldTitle(item)) || search.`in`(item.key))
                        ) sections.last().second.add(item)
                }
                sections.filter { it.second.isNotEmpty() }
            }
        }
        // How many values changed, for the bar of the changes; worked out when what it reads changes, not at each
        // recomposition
        val changed by remember {
            derivedStateOf { getChanges().keys.map(FakeIds::baseKey).toSet().size }
        }
        val selectedIndex = selected.coerceIn(0, (visible.size - 1).coerceAtLeast(0))
        val ownAt = if (packageName != null) 1 else 0

        // The chip of the last section which starts above the middle of the top half of the list, except while a
        // chip scrolls to its section
        LaunchedEffect(scroll, visible.size, jumping) {
            snapshotFlow { scroll.value + scroll.viewportSize / 4 }.collect { line ->
                if (jumping || visible.isEmpty()) return@collect
                var active = 0
                for (index in visible.indices) {
                    val top = sectionTop[index] ?: continue
                    if (top <= line) active = index
                }
                selected = active
            }
        }

        // The chip is shown, also when the row of chips is scrolled
        LaunchedEffect(selectedIndex, visible.size) {
            val index = selectedIndex + ownAt
            if (chips.layoutInfo.visibleItemsInfo.none { it.index == index })
                chips.animateScrollToItem(index)
        }

        SearchKeyboard(searchOpen, searchFocus)

        fun jumpTo(index: Int) {
            selected = index
            jumping = true
            val target = sectionTop[index]
            scope.launch {
                try {
                    // A scroll which is stopped before it gets there, like by a touch, ends the jump too
                    if (target != null) withTimeoutOrNull(800) { scroll.animateScrollTo(target) }
                } finally {
                    jumping = false
                }
            }
        }

        Column(
            Modifier.fillMaxSize()
                .background(MaterialTheme.colorScheme.surface)
                .windowInsetsPadding(screenInsets())
        ) {
            ValuesToolbar(
                searchOpen = searchOpen,
                query = query,
                summary = if (category == GLOBAL) stringResource(R.string.title_all_apps) else label,
                summaryShown = scrolled,
                focus = searchFocus,
                onBack = { onBackPressedDispatcher.onBackPressed() },
                onSearch = {
                    if (searchOpen) closeSearch()
                    else searchOpen = true
                },
                onQuery = { query = it }
            )

            // The values of the app only, and the sections, which scroll to their values
            if (form.isNotEmpty()) {
                LazyRow(
                    state = chips,
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (packageName != null)
                        item(key = "own") {
                            FilterChip(
                                selected = ownOnly,
                                onClick = { ownOnly = !ownOnly },
                                label = { Text(stringResource(R.string.title_own_count, ownCount())) },
                                leadingIcon = {
                                    Icon(painterResource(R.drawable.ic_filter), null, Modifier.size(16.dp))
                                },
                                modifier = Modifier.semantics {
                                    contentDescription = resources.getString(R.string.title_own_filter)
                                },
                                shape = CircleShape,
                                colors = chipColors(),
                                border = null
                            )
                        }
                    items(visible.size, key = { visible[it].first.title }) { index ->
                        FilterChip(
                            selected = selectedIndex == index,
                            onClick = { jumpTo(index) },
                            label = { Text(stringResource(visible[index].first.title)) },
                            shape = CircleShape,
                            colors = chipColors(),
                            border = null
                        )
                    }
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.surfaceContainerHigh)
            }

            Box(Modifier.weight(1f).fillMaxWidth()) {
                Column(
                    Modifier.fillMaxSize().verticalScroll(scroll)
                        .padding(start = 16.dp, end = 16.dp, bottom = 24.dp)
                ) {
                    Text(
                        hintText(),
                        Modifier.fillMaxWidth()
                            .padding(start = 4.dp, top = 12.dp, bottom = 8.dp)
                            .onGloballyPositioned {
                                headerBottom = (it.positionInParent().y + it.size.height).toInt()
                            },
                        style = MaterialTheme.typography.bodySmall.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    )

                    visible.forEachIndexed { index, (section, fields) ->
                        ValueSection(
                            section = section,
                            fields = fields,
                            onPosition = { y -> sectionTop[index] = y }
                        )
                    }

                    if (!loading && form.isNotEmpty() && visible.isEmpty())
                        EmptyMessage(stringResource(R.string.title_no_matches), Modifier.fillMaxWidth())
                }

                val problem = failure
                if (loading)
                    Loading(Modifier.align(Alignment.Center))
                else if (problem != null)
                    LoadFailed(problem, ::load, Modifier.align(Alignment.Center))
            }

            // The bar of the changes, while there are some, with how many values changed
            if (!loading && changed > 0)
                ChangesBar(
                    count = changed,
                    saving = saving,
                    onDiscard = { resetDrafts() },
                    onSave = {
                        // The search and the filter can hide the row of the value which is not valid
                        if (!validateAndSave() && visible.none { (_, fields) -> fields.any { it.key == errorKey } }) {
                            closeSearch()
                            ownOnly = false
                        }
                    }
                )
        }
    }

    // The hint of the screen; for an app with the way to the values of all apps, which apply where it has none
    @Composable
    private fun hintText() = if (category == GLOBAL)
        buildAnnotatedString { append(stringResource(R.string.title_values_global_hint)) }
    else buildAnnotatedString {
        append(stringResource(R.string.title_values_app_switch_hint, label))
        append(" ")
        withLink(
            LinkAnnotation.Clickable(
                "global",
                TextLinkStyles(SpanStyle(color = MaterialTheme.colorScheme.primary))
            ) { startActivity(getIntent(this@ActivityValues, null, null)) }
        ) {
            append(stringResource(R.string.title_values_global))
        }
    }

    @Composable
    private fun ValuesToolbar(
        searchOpen: Boolean,
        query: String,
        summary: String,
        summaryShown: Boolean,
        focus: FocusRequester,
        onBack: () -> Unit,
        onSearch: () -> Unit,
        onQuery: (String) -> Unit
    ) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).padding(start = 4.dp, end = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(painterResource(R.drawable.ic_arrow_back), stringResource(R.string.title_back))
            }
            if (searchOpen)
                SearchField(
                    query = query,
                    hint = stringResource(R.string.title_search_values),
                    onQueryChange = onQuery,
                    modifier = Modifier.weight(1f).padding(start = 4.dp),
                    focusRequester = focus
                )
            else
                Column(Modifier.weight(1f).padding(start = 16.dp)) {
                    Text(
                        stringResource(R.string.title_values),
                        style = MaterialTheme.typography.titleLarge.copy(
                            color = MaterialTheme.colorScheme.onSurface
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    // The summary of the top while that is scrolled away
                    if (summaryShown)
                        Text(
                            summary,
                            Modifier.padding(top = 2.dp),
                            style = MaterialTheme.typography.bodySmall.copy(
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                }
            SearchToggleButton(searchOpen, onSearch)
        }
    }

    @Composable
    private fun ValueSection(section: Section, fields: List<Field>, onPosition: (Int) -> Unit) {
        Column(Modifier.fillMaxWidth().onGloballyPositioned {
            onPosition(it.positionInParent().y.toInt())
        }) {
            SectionLabel(stringResource(section.title), Modifier.padding(start = 4.dp, top = 20.dp, bottom = 6.dp))
            Card(
                Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                )
            ) {
                Column {
                    fields.forEachIndexed { index, field ->
                        ValueRow(field)
                        if (index != fields.lastIndex)
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
        }
    }

    // A value: its title and what applies, which opens to the editor of the value; for an app, the switch of its own
    // value, which chooses the mode All apps or Fixed for an identifier and empties another value
    @Composable
    private fun ValueRow(field: Field) {
        val global = category == GLOBAL
        val own = isOwn(field)
        val open = field.key in expanded
        val (shown, tag, pill) = rowDisplay(field)
        val mode = modes[field.key] ?: savedMode(field.key)
        val error = if (errorKey == field.key) errorText else null
        val dimmed = locationDimmed(field)
        val resource = LocalResources.current
        val title = fieldTitle(field)

        Column {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 60.dp).alpha(if (dimmed) 0.6f else 1f)
                    .clickable {
                        if (global || own)
                            expanded = if (open) expanded - field.key else expanded + field.key
                        else
                            setOwn(field, true)
                    }
                    .padding(start = 16.dp, top = 10.dp, end = 12.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BesideOrBelow(
                    Modifier.weight(1f),
                    // An identifier has its choice in the row instead of the pill, so it changes without opening the row
                    end = { if (own && FakeIds.isId(field.key)) ModeSelector(field, mode, global) }
                ) {
                    Text(
                        title,
                        style = MaterialTheme.typography.bodyLarge.copy(
                            textDirection = if (field.title == 0) TextDirection.Ltr else TextDirection.Unspecified
                        ),
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    // The tag follows the value, which shrinks for it when it is long
                    Row(Modifier.fillMaxWidth().padding(top = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            shown,
                            Modifier.weight(1f, fill = false),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                color = if (own && !global) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurfaceVariant,
                                fontFamily = Mono,
                                textDirection = TextDirection.Ltr
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (tag != null) {
                            Spacer(Modifier.size(8.dp))
                            ValuePill(stringResource(tag))
                        }
                    }
                }

                if (pill != null && own && !FakeIds.isId(field.key)) {
                    Spacer(Modifier.size(8.dp))
                    ValuePill(stringResource(pill))
                }

                // An identifier on the screen of an app has no arrow: its row has the choice and the switch, for room
                if (own && (global || !FakeIds.isId(field.key)))
                    Icon(
                        painterResource(R.drawable.ic_expand),
                        null,
                        Modifier.padding(start = 8.dp).size(20.dp).rotate(if (open) 180f else 0f),
                        tint = MaterialTheme.colorScheme.outline
                    )

                if (!global) {
                    Spacer(Modifier.size(8.dp))
                    Switch(
                        checked = own,
                        onCheckedChange = { setOwn(field, it) },
                        modifier = Modifier.semantics {
                            contentDescription = resource.getString(R.string.title_own_value, title)
                        }
                    )
                }
            }

            if (open && own) {
                Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
                    when {
                        FakeIds.isId(field.key) -> ModeEditor(field, mode, error)
                        field.type == TYPE_OPERATOR -> OperatorValue(field, global, error)
                        isDropdown(field) -> SelectValue(
                            field,
                            dropdownLabels(field)[dropdownValues(field).indexOf(drafts[field.key].orEmpty())
                                .coerceAtLeast(0)],
                            dropdownLabels(field),
                            error,
                            onPick = { selectDropdown(field, it) },
                            onText = null
                        )
                        field.type == TYPE_TIMEZONE -> SelectValue(
                            field,
                            drafts[field.key].orEmpty(),
                            timezones(drafts[field.key].orEmpty()),
                            error,
                            onPick = { setDraft(field, it) },
                            onText = { setDraft(field, it) }
                        )
                        field.key == XParam.VISIBLE_PACKAGES -> {
                            TextValue(field, drafts[field.key].orEmpty(), error, fieldHint(field))
                            TextButton(onClick = { openPicker() }) {
                                Icon(painterResource(R.drawable.ic_apps), null, Modifier.size(18.dp))
                                Spacer(Modifier.size(4.dp))
                                Text(stringResource(R.string.title_choose_apps))
                            }
                            pickerApps?.let { apps ->
                                AppsPicker(apps, drafts[field.key].orEmpty(),
                                    onDismiss = { pickerApps = null },
                                    onPick = { setDraft(field, it); pickerApps = null })
                            }
                        }
                        else -> TextValue(field, drafts[field.key].orEmpty(), error, fieldHint(field))
                    }

                    // One line under the field: the groups which read the value, and Random for a fixed identifier
                    val (readersText, unrestricted) = readerText(field)
                    if (readersText != null || FakeIds.isId(field.key))
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(start = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                readersText.orEmpty(),
                                Modifier.weight(1f),
                                style = MaterialTheme.typography.bodySmall.copy(
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            )
                            if (!global && app != null && unrestricted.isNotEmpty()) {
                                // Screen readers tell which groups a tap restricts
                                val names = unrestricted.joinToString(resource.getString(R.string.title_list_separator)) {
                                    Groups.getTitle(this@ActivityValues, it)
                                }
                                val description = resource.getString(
                                    R.string.title_described,
                                    resource.getString(R.string.title_restrict),
                                    names
                                )
                                TextButton(
                                    onClick = { unrestricted.forEach { restrict(it) } },
                                    modifier = Modifier.semantics { contentDescription = description }
                                ) { Text(stringResource(R.string.title_restrict)) }
                            }
                            if (FakeIds.isId(field.key) && mode == FakeIds.FIXED) {
                                val description = resource.getString(R.string.title_randomize_field, title)
                                TextButton(
                                    onClick = { randomize(field) },
                                    modifier = Modifier.semantics { contentDescription = description }
                                ) {
                                    Icon(painterResource(R.drawable.ic_shuffle), null, Modifier.size(18.dp))
                                    Spacer(Modifier.size(4.dp))
                                    Text(stringResource(R.string.title_random))
                                }
                            }
                        }
                }
            }
        }
    }

    // The installed apps for the picker of the visible apps, by label, without the app itself, which sees itself
    private fun openPicker() {
        val context = applicationContext
        val own = packageName
        Ui.submit(Ui.Task {
            val collator = Groups.collator()
            val apps = Data.getApps(context)
                .filter { it.packageName != own && !it.isSystemServer() }
                .distinctBy { it.packageName }
                .sortedWith { a, b -> collator.compare(a.label ?: a.packageName, b.label ?: b.packageName) }
            runOnUiThread { pickerApps = apps }
        }) { ex -> Ui.error(this, TAG, ex) }
    }

    // A choice of apps for the visible apps: the packages chosen replace the names of the field, and the entries with
    // a wildcard and the packages which are not installed stay, since the list cannot show them
    @Composable
    private fun AppsPicker(apps: List<XApp>, text: String, onDismiss: () -> Unit, onPick: (String) -> Unit) {
        val entries = remember(text) { text.split(',').map { it.trim() }.filter { it.isNotEmpty() } }
        val installed = remember(apps) { apps.mapTo(HashSet()) { it.packageName } }
        var chosen by remember(text) { mutableStateOf(entries.filter { it in installed }.toSet()) }
        var query by remember { mutableStateOf("") }
        val search = query.trim()
        val shown = apps.filter {
            search.isEmpty() || (it.label ?: "").contains(search, true) || it.packageName.contains(search, true) ||
                    it.uid.toString() == search
        }
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(stringResource(R.string.title_value_packages)) },
            text = {
                Column {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        Modifier.fillMaxWidth(),
                        placeholder = { Text(stringResource(R.string.title_search_apps)) },
                        leadingIcon = { Icon(painterResource(R.drawable.ic_search), null) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                        shape = RoundedCornerShape(14.dp)
                    )
                    LazyColumn(Modifier.padding(top = 8.dp).heightIn(max = 420.dp)) {
                        items(shown, key = { it.packageName }) { app ->
                            val checked = app.packageName in chosen
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 56.dp)
                                    .toggleable(value = checked, role = Role.Checkbox) {
                                        chosen = if (it) chosen + app.packageName else chosen - app.packageName
                                    },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                AppIcon(app.packageName, app.icon, 32.dp)
                                Column(Modifier.weight(1f).padding(horizontal = 12.dp)) {
                                    Text(app.label ?: app.packageName, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(
                                        app.packageName,
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            fontFamily = Mono,
                                            textDirection = TextDirection.Ltr
                                        ),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Checkbox(checked = checked, onCheckedChange = null)
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val kept = entries.filter { it !in installed }
                    val picked = apps.map { it.packageName }.filter { it in chosen }
                    onPick((kept + picked).distinct().joinToString(","))
                }) { Text(stringResource(android.R.string.ok)) }
            },
            dismissButton = {
                TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
            }
        )
    }

    // A text with its controls beside it, or below it when they leave too little room for the text, like with the long
    // words of some languages, a large font or a small screen
    @Composable
    private fun BesideOrBelow(modifier: Modifier, end: @Composable () -> Unit, text: @Composable () -> Unit) {
        Layout(
            content = {
                Column { text() }
                Box { end() }
            },
            modifier = modifier
        ) { (textItem, endItem), constraints ->
            val loose = constraints.copy(minWidth = 0, minHeight = 0)
            val side = endItem.measure(loose)
            val gap = if (side.width == 0) 0 else 8.dp.roundToPx()
            val room = constraints.maxWidth - side.width - gap
            val beside = side.width == 0 || room >= 120.sp.roundToPx()
            val main = textItem.measure(loose.copy(maxWidth = if (beside) room else constraints.maxWidth))
            val height = if (beside) maxOf(main.height, side.height) else main.height + gap + side.height
            layout(constraints.maxWidth, height) {
                main.placeRelative(0, if (beside) (height - main.height) / 2 else 0)
                side.placeRelative(
                    if (beside) constraints.maxWidth - side.width else 0,
                    if (beside) (height - side.height) / 2 else main.height + gap
                )
            }
        }
    }

    // The choice of how an identifier gets its value: fixed, like all apps (for an app) or new each boot
    @Composable
    private fun ModeSelector(field: Field, mode: String, global: Boolean) {
        FlowRow(
            Modifier.clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(3.dp)
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            if (!global)
                ModeOption(stringResource(R.string.title_mode_inherit), mode == INHERIT) {
                    setMode(field, INHERIT)
                }
            ModeOption(stringResource(R.string.title_mode_fixed), mode == FakeIds.FIXED) {
                setMode(field, FakeIds.FIXED)
            }
            ModeOption(stringResource(R.string.title_mode_boot), mode == FakeIds.BOOT || mode == FakeIds.BOOT_ALL) {
                setMode(field, bootModes[field.key] ?: FakeIds.BOOT)
            }
        }
    }

    @Composable
    private fun ModeOption(label: String, selected: Boolean, onClick: () -> Unit) {
        // The padding is inside the surface, so the selected option is a pill and the whole of it is the target
        Surface(
            Modifier.clip(RoundedCornerShape(11.dp))
                .selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
            shape = RoundedCornerShape(11.dp),
            color = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent
        ) {
            Text(
                label,
                Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                style = MaterialTheme.typography.labelLarge.copy(
                    color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
            )
        }
    }

    // The field for a fixed value, else what applies, with the value the app gets until the next restart when it is
    // known: the one the service makes for what was saved
    @Composable
    private fun ModeEditor(field: Field, mode: String, error: String?) {
        if (mode == FakeIds.FIXED) {
            TextValue(field, drafts[field.key].orEmpty(), error, fieldHint(field))
            return
        }

        val key = field.key
        val saved = mode == savedMode(key)
        val boot = mode == FakeIds.BOOT || mode == FakeIds.BOOT_ALL
        val global = FakeIds.getMode(key, globals, null)
        var value: String? = if (saved) bootValues[key] else null
        var text: String
        if (mode == INHERIT) {
            if (global == FakeIds.FIXED) {
                text = stringResource(R.string.title_box_inherit_fixed)
                // The default Android ID is the one the service derives for the app
                value = globals[key] ?: field.builtin ?: (if (saved) bootValues[key] else null)
            } else {
                text = stringResource(
                    if (global == FakeIds.BOOT_ALL) R.string.title_box_inherit_boot_all
                    else R.string.title_box_inherit_boot
                )
                // Without a value the service makes for what was saved, the box tells that one applies
                if (value == null)
                    text = stringResource(
                        if (global == FakeIds.BOOT_ALL) R.string.title_box_inherit_boot_all_short
                        else R.string.title_box_inherit_boot_short
                    )
            }
        } else {
            text = stringResource(if (mode == FakeIds.BOOT_ALL) R.string.title_box_boot_all else R.string.title_box_boot)
            if (value != null) text += "\n" + stringResource(R.string.title_box_saved)
        }

        Column(Modifier.padding(start = 4.dp, top = 4.dp)) {
            Text(
                text,
                style = MaterialTheme.typography.bodyMedium.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )
            if (value != null)
                SelectionContainer {
                    Text(
                        value,
                        Modifier.padding(top = 2.dp),
                        style = MaterialTheme.typography.bodyLarge.copy(
                            fontFamily = Mono,
                            textDirection = TextDirection.Ltr
                        )
                    )
                }
            if (boot)
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(top = 4.dp)
                        .toggleable(value = mode == FakeIds.BOOT_ALL, role = Role.Switch) {
                            setMode(field, if (it) FakeIds.BOOT_ALL else FakeIds.BOOT)
                        },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        stringResource(R.string.title_mode_all),
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyLarge
                    )
                    // The row toggles, so screen readers get the switch with its label
                    Switch(checked = mode == FakeIds.BOOT_ALL, onCheckedChange = null)
                }
        }
    }

    @Composable
    private fun ValuePill(text: String) {
        Text(
            text,
            Modifier.clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .padding(horizontal = 10.dp, vertical = 2.dp),
            style = MaterialTheme.typography.labelMedium.copy(
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.Bold
            ),
            maxLines = 1
        )
    }

    // The field of a value, which the row names for screen readers; an empty field shows what applies then
    @Composable
    private fun TextValue(field: Field, text: String, error: String?, helper: String?) {
        val label = fieldTitle(field)
        val focus = remember(field.key) { FocusRequester() }
        val view = remember(field.key) { BringIntoViewRequester() }
        val limit = limitOf(field.key, text)
        val support = error ?: helper
        OutlinedTextField(
            value = text,
            onValueChange = { setDraft(field, filtered(field.key, it)) },
            Modifier.fillMaxWidth().padding(top = 10.dp).bringIntoViewRequester(view).focusRequester(focus).semantics {
                contentDescription = label
            },
            placeholder = {
                Text(
                    placeholder(field),
                    style = MaterialTheme.typography.bodyMedium.copy(
                        fontFamily = Mono,
                        textDirection = TextDirection.Ltr
                    )
                )
            },
            supportingText = if (support == null) null else ({ Text(support) }),
            isError = error != null,
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium.copy(
                fontFamily = Mono,
                textDirection = TextDirection.Ltr
            ),
            // The count at the end of the field, which needs no line of its own
            suffix = if (limit > 0 && error == null) {
                { Text(stringResource(R.string.title_fraction, text.length, limit), style = MaterialTheme.typography.labelSmall) }
            } else null,
            shape = RoundedCornerShape(14.dp),
            // Values are names and codes, which the correction of the keyboard would change
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = when {
                // West and south are negative, which the keys of some keyboards leave out for a decimal without a sign
                field.key == "location.latitude" || field.key == "location.longitude" -> KeyboardType.DecimalSigned
                field.type == TYPE_NUMBER -> KeyboardType.Decimal
                field.key == "value.phone_number" -> KeyboardType.Phone
                field.key == "value.email" -> KeyboardType.Email
                else -> KeyboardType.Text
            }),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                errorContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest
            ),
            // A value can be cleared by itself, an empty field removes the value when saved
            trailingIcon = if (text.isEmpty()) null else {
                {
                    IconButton(onClick = { setDraft(field, "") }) {
                        Icon(
                            painterResource(R.drawable.ic_close),
                            stringResource(R.string.title_clear_field, label)
                        )
                    }
                }
            }
        )
        TakeFocus(field, focus, view)
    }

    // A value switched on opens with the keyboard, and so does one which is not valid, scrolled into view: its field can have
    // the focus already
    @Composable
    private fun TakeFocus(field: Field, focus: FocusRequester, view: BringIntoViewRequester) {
        val keyboard = LocalSoftwareKeyboardController.current
        LaunchedEffect(focusKey) {
            if (focusKey == field.key) {
                focus.requestFocus()
                keyboard?.show()
                view.bringIntoView()
                focusKey = null
            }
        }
    }

    // A choice of a list, or a value of a list of time zones, which is typed
    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun SelectValue(
        field: Field,
        text: String,
        options: List<String>,
        error: String?,
        onPick: (String) -> Unit,
        onText: ((String) -> Unit)?
    ) {
        var menu by remember(field.key) { mutableStateOf(false) }
        var width by remember(field.key) { mutableIntStateOf(0) }
        val label = fieldTitle(field)
        val timezone = field.type == TYPE_TIMEZONE
        val focus = remember(field.key) { FocusRequester() }
        val view = remember(field.key) { BringIntoViewRequester() }
        ExposedDropdownMenuBox(
            expanded = menu,
            onExpandedChange = { menu = if (menu) false else options.isNotEmpty() }
        ) {
            OutlinedTextField(
                value = text,
                // Typing filters the options
                onValueChange = { value ->
                    onText?.invoke(value)
                    menu = value.isNotEmpty()
                },
                Modifier.fillMaxWidth().padding(top = 10.dp)
                    .onSizeChanged { width = it.width }
                    .bringIntoViewRequester(view)
                    .focusRequester(focus)
                    .menuAnchor(
                        if (onText == null) ExposedDropdownMenuAnchorType.PrimaryNotEditable
                        else ExposedDropdownMenuAnchorType.PrimaryEditable
                    )
                    .semantics { contentDescription = label },
                readOnly = onText == null,
                supportingText = if (error == null) null else ({ Text(error) }),
                isError = error != null,
                singleLine = true,
                textStyle = if (timezone) MaterialTheme.typography.bodyMedium.copy(
                    fontFamily = Mono,
                    textDirection = TextDirection.Ltr
                ) else MaterialTheme.typography.bodyMedium,
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(menu) },
                keyboardOptions = KeyboardOptions(autoCorrectEnabled = false),
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    errorContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest
                )
            )
            ExposedDropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                val row: @Composable (String) -> Unit = { option ->
                    DropdownMenuItem(
                        text = { Text(option) },
                        onClick = {
                            onPick(option)
                            menu = false
                        }
                    )
                }
                // Hundreds of time zones or countries, all of which laid out at once hold up the screen: the rows in view
                // only. The menu asks for the width of its rows, which a lazy list cannot tell, so it has a size.
                if (options.size > LONG_MENU)
                    LazyColumn(Modifier.size(with(LocalDensity.current) { width.toDp() }, 288.dp)) {
                        items(options) { row(it) }
                    }
                else
                    options.forEach { row(it) }
            }
        }
        if (onText != null)
            TakeFocus(field, focus, view)
    }

    // A country, then one of its operators; choosing a country chooses its main operator, the first item of the
    // countries is no value, which for an app means the value for all apps. Typing in the country filters the countries
    @Composable
    private fun OperatorValue(field: Field, global: Boolean, error: String?) {
        val locale = appLocale()
        val operator = Operators.parse(value(field))
        val countries = Operators.countries(this, locale)
        val inherited = if (global) null else Operators.parse(globals[field.key])
        val none = if (inherited == null) getString(R.string.title_operator_default)
        else getString(R.string.title_global, Operators.label(this, inherited, locale))
        val labels = listOf(none) + countries.map { it.name }
        var query by remember(field.key) { mutableStateOf<String?>(null) }
        SelectValue(
            OPERATOR_COUNTRY,
            query ?: operator?.let { Operators.countryName(this, it.country, locale) } ?: none,
            query?.let { typed -> labels.drop(1).filter { it.contains(typed.trim(), ignoreCase = true) } } ?: labels,
            null,
            onPick = { label ->
                query = null
                val index = labels.indexOf(label)
                setDraft(field, if (index <= 0) null else Operators.first(this, countries[index - 1].code).value)
            },
            onText = { query = it }
        )
        if (operator == null) return
        val operators = Operators.of(this, operator.country)
        SelectValue(
            field,
            operator.label,
            operators.map { it.label },
            error,
            onPick = { label -> operators.firstOrNull { it.label == label }?.let { setDraft(field, it.value) } },
            onText = null
        )
    }

    @Composable
    private fun ChangesBar(count: Int, saving: Boolean, onDiscard: () -> Unit, onSave: () -> Unit) {
        Surface(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHighest,
            shadowElevation = 3.dp
        ) {
            BesideOrBelow(
                Modifier.fillMaxWidth().padding(start = 20.dp, top = 6.dp, end = 6.dp, bottom = 6.dp),
                end = {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = onDiscard) {
                            Text(stringResource(R.string.title_discard))
                        }
                        Button(onClick = onSave, enabled = !saving) {
                            Text(stringResource(R.string.menu_save))
                        }
                    }
                }
            ) {
                Text(
                    pluralStringResource(R.plurals.title_changes, count, count),
                    Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.bodyLarge
                )
            }
        }
    }

    // The drafts of the fields of the form, from the values of the scope, for a form just built
    private fun fillDrafts() {
        drafts.clear()
        modes.clear()
        bootModes.clear()
        form.filterIsInstance<Field>().forEach { field ->
            drafts[field.key] = values[field.key].orEmpty()
            if (FakeIds.isId(field.key)) {
                modes[field.key] = savedMode(field.key)
                if (modes[field.key] == FakeIds.BOOT || modes[field.key] == FakeIds.BOOT_ALL)
                    bootModes[field.key] = modes[field.key]!!
            }
        }
    }

    // What is saved again, for Discard
    private fun resetDrafts() {
        fillDrafts()
        opened = emptySet()
        errorKey = null
        errorText = null
    }
}
