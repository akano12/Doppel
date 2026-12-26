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
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope.SlideDirection
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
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
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.android.material.snackbar.Snackbar
import java.security.SecureRandom
import java.util.Locale
import java.util.function.Consumer
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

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

    private var packageName: String? = null // null for the values of all apps
    private var label: String = ""
    private val global: Boolean get() = packageName == null

    // What is saved and entered, and what else the service has for the screen, null until it is loaded
    private lateinit var form: ValuesForm
    private var loaded by mutableStateOf<LoadedValues?>(null)
    private val restricted = mutableStateListOf<String>() // The groups which restrict the app
    private val random = SecureRandom()

    private var loading by mutableStateOf(true)
    private var failure by mutableStateOf<String?>(null) // Why there is no form, see LoadFailed
    private var saving by mutableStateOf(false)
    private var picker by mutableStateOf<String?>(null) // The value chosen on its page, which replaces the values
    // The apps of the picker of the visible apps while it is open, by label, see AppsPicker
    private var pickerApps by mutableStateOf<List<XApp>?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        packageName = intent.getStringExtra(EXTRA_PACKAGE)
        label = intent.getStringExtra(EXTRA_LABEL) ?: packageName.orEmpty()
        form = ValuesForm(global)

        // The values entered are put back in the form when it is built, see load
        if (savedInstanceState != null) {
            val keys = savedInstanceState.getStringArray(STATE_KEYS)
            val entered = savedInstanceState.getStringArray(STATE_VALUES)
            form.restore(
                if (keys != null && entered != null && keys.size == entered.size)
                    keys.indices.associateTo(HashMap()) { keys[it] to entered[it] }
                else null,
                savedInstanceState.getStringArray(STATE_EXPANDED).orEmpty().toSet(),
                savedInstanceState.getStringArray(STATE_OPENED).orEmpty().toSet()
            )
            picker = savedInstanceState.getString(STATE_PICKER)
        }

        // Changes which are not saved ask first; the search and the pages close before, see ValuesScreen and ValuePicker.kt
        confirmLeaving { form.changes().isNotEmpty() }

        setContentView(composeView(this) { ValuesPages() })

        load()
    }

    // Empty fields are kept too, as null values, they remove a value when saved
    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        val changes = form.changes()
        outState.putStringArray(STATE_KEYS, changes.keys.toTypedArray())
        outState.putStringArray(STATE_VALUES, changes.values.toTypedArray())
        outState.putStringArray(STATE_EXPANDED, form.expanded.toTypedArray())
        outState.putStringArray(STATE_OPENED, form.switchedOn().toTypedArray())
        outState.putString(STATE_PICKER, picker)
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
        val requested = packageName
        val context = applicationContext
        loading = form.isEmpty
        failure = null
        Ui.submit(Ui.Task {
            val result = LoadedValues.load(context, requested)
            runOnUiThread {
                form.show(result.values, result.globals, result.bootValues, result.custom)
                loaded = result
                restricted.clear(); restricted.addAll(result.restricted)
                loading = false
            }
        }, Consumer { ex ->
            // Without the form there is nothing to show; the form shown before stays
            if (form.isEmpty)
                loadFailed(TAG, ex) {
                    loading = false
                    failure = it
                }
            else {
                postUnlessGone { loading = false }
                // This screen does not load again by itself
                Ui.error(this, TAG, ex, Runnable { load() }, Snackbar.LENGTH_INDEFINITE)
            }
        })
    }

    private fun fieldTitle(field: ValueField): String =
        if (field.title == 0) field.key else getString(field.title)

    private fun appLocale(): java.util.Locale = resources.configuration.locales[0]

    // The first item is no value, which for an app means the value for all apps, when there is one
    private fun dropdownLabels(field: ValueField): List<String> {
        val names = resources.getStringArray(field.kind.labels)
        val inherited = field.kind.options.indexOf(form.inherited(field))
        if (inherited > 0) names[0] = getString(R.string.title_global, names[inherited])
        return names.toList()
    }

    // The operator of a value, like "Germany · Telekom.de (262 01)", the test network for none
    private fun operatorLabel(value: String?): String =
        Operators.parse(value)?.let { Operators.label(this, it, appLocale()) }
            ?: getString(R.string.title_operator_default)

    private fun selectDropdown(field: ValueField, label: String) {
        val index = dropdownLabels(field).indexOf(label).coerceAtLeast(0)
        form.enter(field, field.kind.options[index])
    }

    // What an empty field gives: for an app the value for all apps, else the default of the script, else none
    private fun placeholder(field: ValueField): String = form.inherited(field) ?: field.builtin ?: getString(
        when {
            field.key == FakeIds.ANDROID_ID -> R.string.title_value_android_id_short
            field.title == 0 -> R.string.title_value_not_set
            else -> R.string.title_value_none
        }
    )

    // What applies in the row: the value entered or chosen, else the value for all apps or the default, with a tag
    // which tells which
    private fun rowDisplay(field: ValueField): Pair<String, Int?> {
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
                    else boot ?: getString(R.string.title_mode_boot)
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
                else -> shown = boot ?: getString(R.string.title_mode_boot)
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
    private fun errorText(field: ValueField): String? =
        if (form.invalid != field.key) null
        else if (field.rule != null) getString(field.rule)
        else getString(R.string.msg_invalid, form.value(field))

    // Whether the values are valid, see ValuesForm.validate
    private fun validateAndSave(): Boolean {
        // Not before the form is built and its values are read
        if (loading) return true
        if (!form.validate()) return false

        val changed = form.changes()
        if (changed.isEmpty()) {
            Ui.message(this, getString(R.string.msg_no_changes))
            return true
        }

        saving = true
        val target = packageName
        val hooks = loaded?.hooks.orEmpty()
        val context = applicationContext
        run(TAG, Ui.Task {
            val message = try {
                getString(LoadedValues.save(context, target, changed))
            } finally {
                // Also after a failure: the form shows what is saved, the values not saved stay entered, see load
                postUnlessGone {
                    saving = false
                    load()
                }
            }
            // Values for all apps stop none by themselves, since it can be many, one of them in use
            val outdated = if (target == null) Data.getOutdated(context, hooks, changed.keys) else emptyList()
            if (outdated.isEmpty())
                Ui.message(this, message)
            else
                Ui.message(this, message, resources.getQuantityString(R.plurals.title_stop_apps, outdated.size, outdated.size)) {
                    stop(outdated)
                }
        })
        return true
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
        val current = loaded ?: return
        val app = current.app ?: return
        val title = Groups.getTitle(this, group)
        restricted.add(group)
        val context = applicationContext
        run(TAG, Ui.Task {
            try {
                Data.assign(context, app, Data.getAvailable(current.hooks, app, current.collection, group), true)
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
    private fun readerText(field: ValueField): Pair<String?, List<String>> {
        val groups = loaded?.readers?.get(field.key) ?: return null to emptyList()
        val separator = getString(R.string.title_list_separator)
        if (global) {
            val restricting = loaded?.restricting.orEmpty()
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

    // The note under a field: what applies when it is empty is its placeholder, see placeholder, so only the
    // format of a list of features, which has no default, or the location type it is used with
    private fun fieldHint(field: ValueField): String? {
        if (field.locationType == null) return field.hint?.let(::getString)
        if (form.isUsed(field)) return null
        val titles = resources.getStringArray(ValueKind.LOCATION.labels)
        return getString(R.string.title_value_used_with, titles[ValueKind.LOCATION.options.indexOf(field.locationType)])
    }

    // The values, or the page which chooses one of them, which comes from the side like a screen. The values keep their
    // place and their search meanwhile
    @Composable
    private fun ValuesPages() {
        val saved = rememberSaveableStateHolder()
        // A form which could not load is told on the screen of the values
        val shown = if (loading || !form.isEmpty) picker else null
        AnimatedContent(
            shown,
            transitionSpec = {
                val opens = targetState != null
                val slide = if (opens) slideIntoContainer(SlideDirection.Start) togetherWith fadeOut()
                else fadeIn() togetherWith slideOutOfContainer(SlideDirection.End)
                // The page is above the values, also while it goes
                slide.apply { targetContentZIndex = if (opens) 1f else 0f }
            },
            label = "page"
        ) { key ->
            val field = key?.let(ValueFields::of)
            if (field == null) saved.SaveableStateProvider("values") { ValuesScreen() }
            else if (loading) Box(Modifier.fillMaxSize()) { Loading(Modifier.align(Alignment.Center)) }
            else ValuePage(field)
        }
    }

    @Composable
    private fun ValuePage(field: ValueField) {
        val timezone = field.kind == ValueKind.TIMEZONE
        // The first row is no value, which for an app means the value for all apps
        val inherited = form.inherited(field)
        val default = if (timezone) field.builtin.orEmpty() else getString(R.string.title_test_network)
        val page = Picker(
            title = fieldTitle(field),
            none = getString(if (global) R.string.title_default else R.string.title_all_apps),
            noneText = when {
                inherited == null -> default
                timezone -> inherited
                else -> operatorLabel(inherited)
            },
            dispatcher = onBackPressedDispatcher,
            readers = { ReaderLine(field, null) },
            onClose = { picker = null },
            onPick = {
                form.enter(field, it)
                picker = null
            }
        )
        if (timezone) {
            val operator = ValueFields.of(Operators.SETTING)?.let { form.value(it) ?: form.inherited(it) }
            TimeZonePicker(page, form.value(field), Operators.parse(operator)?.country)
        } else OperatorPicker(page, form.value(field))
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
                form.sections.map { section ->
                    section.copy(fields = section.fields.filter {
                        (!ownOnly || form.isOwn(it)) &&
                                (search == null || search.`in`(fieldTitle(it)) || search.`in`(it.key))
                    })
                }.filter { it.fields.isNotEmpty() }
            }
        }
        // How many values changed, for the bar of the changes; worked out when what it reads changes, not at each
        // recomposition
        val changed by remember {
            derivedStateOf { form.changedCount() }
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
            SearchToolbar(
                title = stringResource(R.string.title_values),
                hint = stringResource(R.string.title_search_values),
                searchOpen = searchOpen,
                query = query,
                // The summary of the top while that is scrolled away
                summary = if (!scrolled) null else if (global) stringResource(R.string.title_all_apps) else label,
                focus = searchFocus,
                onBack = { onBackPressedDispatcher.onBackPressed() },
                onSearch = {
                    if (searchOpen) closeSearch()
                    else searchOpen = true
                },
                onQuery = { query = it }
            )

            // The values of the app only, and the sections, which scroll to their values
            if (!form.isEmpty) {
                LazyRow(
                    state = chips,
                    modifier = Modifier.fillMaxWidth(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (packageName != null)
                        item(key = "own") {
                            ChoiceChip(
                                ownOnly,
                                stringResource(R.string.title_own_count, form.ownCount()),
                                Modifier.semantics {
                                    contentDescription = resources.getString(R.string.title_own_filter)
                                },
                                leadingIcon = {
                                    Icon(painterResource(R.drawable.ic_filter), null, Modifier.size(16.dp))
                                }
                            ) { ownOnly = !ownOnly }
                        }
                    items(visible.size, key = { visible[it].title }) { index ->
                        ChoiceChip(selectedIndex == index, stringResource(visible[index].title)) { jumpTo(index) }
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
                        style = secondaryText()
                    )

                    visible.forEachIndexed { index, section ->
                        ValueSection(section, onPosition = { y -> sectionTop[index] = y })
                    }

                    if (!loading && !form.isEmpty && visible.isEmpty())
                        EmptyMessage(stringResource(R.string.title_no_matches), Modifier.fillMaxWidth())
                }

                LoadState(loading, failure, ::load)
            }

            // The bar of the changes, while there are some, with how many values changed
            if (!loading && changed > 0)
                ChangesBar(
                    count = changed,
                    saving = saving,
                    onDiscard = { form.discard() },
                    onSave = {
                        // The search and the filter can hide the row of the value which is not valid
                        if (!validateAndSave() && visible.none { section -> section.fields.any { it.key == form.invalid } }) {
                            closeSearch()
                            ownOnly = false
                        }
                    }
                )
        }
    }

    // The hint of the screen; for an app with the way to the values of all apps, which apply where it has none
    @Composable
    private fun hintText() = if (global)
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
    private fun ValueSection(section: FieldSection, onPosition: (Int) -> Unit) {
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
                    section.fields.forEachIndexed { index, field ->
                        ValueRow(field)
                        if (index != section.fields.lastIndex)
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                }
            }
        }
    }

    // A value: its title and what applies, which opens to the editor of the value; for an app, the switch of its own
    // value, which chooses the mode All apps or Fixed for an identifier and empties another value
    @Composable
    private fun ValueRow(field: ValueField) {
        val own = form.isOwn(field)
        val open = field.key in form.expanded
        val (shown, tag) = rowDisplay(field)
        val mode = form.mode(field)
        val error = errorText(field)
        val resource = LocalResources.current
        val title = fieldTitle(field)

        Column {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 60.dp).alpha(if (form.isUsed(field)) 1f else 0.6f)
                    .clickable {
                        if (field.kind.picked)
                            picker = field.key
                        else if (own)
                            form.expanded = if (open) form.expanded - field.key else form.expanded + field.key
                        else
                            form.setOwn(field, true)
                    }
                    .padding(start = 16.dp, top = 10.dp, end = 12.dp, bottom = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                BesideOrBelow(
                    Modifier.weight(1f),
                    // An identifier has its choice in the row instead of the pill, so it changes without opening the row
                    end = { if (own && field.isId) ModeSelector(field, mode) }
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

                // An identifier on the screen of an app has no arrow: its row has the choice and the switch, for room
                if (field.kind.picked)
                    Icon(
                        painterResource(R.drawable.ic_chevron_right),
                        null,
                        Modifier.padding(start = 8.dp).size(20.dp),
                        tint = MaterialTheme.colorScheme.outline
                    )
                else if (own && (global || !field.isId))
                    ExpandArrow(open, Modifier.padding(start = 8.dp))

                if (!global) {
                    Spacer(Modifier.size(8.dp))
                    Switch(
                        checked = own,
                        // One with a page of its own is switched on by the choice there
                        onCheckedChange = { if (it && field.kind.picked) picker = field.key else form.setOwn(field, it) },
                        modifier = Modifier.semantics {
                            contentDescription = resource.getString(R.string.title_own_value, title)
                        }
                    )
                }
            }

            if (open && own && !field.kind.picked) {
                Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
                    when {
                        field.isId -> ModeEditor(field, mode, error)
                        field.kind.options.isNotEmpty() -> SelectValue(
                            field,
                            dropdownLabels(field)[field.kind.options.indexOf(form.value(field)).coerceAtLeast(0)],
                            dropdownLabels(field),
                            onPick = { selectDropdown(field, it) }
                        )
                        field.key == XParam.VISIBLE_PACKAGES -> {
                            TextValue(field, error)
                            TextButton(onClick = { openPicker() }) {
                                Icon(painterResource(R.drawable.ic_apps), null, Modifier.size(18.dp))
                                Spacer(Modifier.size(4.dp))
                                Text(stringResource(R.string.title_choose_apps))
                            }
                            pickerApps?.let { apps ->
                                AppsPicker(apps, form.draft(field),
                                    onDismiss = { pickerApps = null },
                                    onPick = { form.enter(field, it); pickerApps = null })
                            }
                        }
                        else -> TextValue(field, error)
                    }

                    ReaderLine(field, mode)
                }
            }
        }
    }

    // The groups which read a value, with Restrict for those which do not restrict the app, and Random for a fixed identifier
    @Composable
    private fun ReaderLine(field: ValueField, mode: String?) {
        val resource = LocalResources.current
        val (readersText, unrestricted) = readerText(field)
        if (readersText != null || field.isId)
            Row(
                Modifier.fillMaxWidth().heightIn(min = 44.dp).padding(start = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    readersText.orEmpty(),
                    Modifier.weight(1f),
                    style = secondaryText()
                )
                if (loaded?.app != null && unrestricted.isNotEmpty()) {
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
                if (field.isId && mode == FakeIds.FIXED) {
                    val description = resource.getString(R.string.title_randomize_field, fieldTitle(field))
                    TextButton(
                        onClick = { form.randomize(field, random) },
                        modifier = Modifier.semantics { contentDescription = description }
                    ) {
                        Icon(painterResource(R.drawable.ic_shuffle), null, Modifier.size(18.dp))
                        Spacer(Modifier.size(4.dp))
                        Text(stringResource(R.string.title_random))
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
        val shown = remember(apps, query) {
            val typed = query.trim()
            val search = Ui.Query(typed)
            apps.filter { search.`in`(it.label) || search.`in`(it.packageName) || it.uid.toString() == typed }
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
    private fun ModeSelector(field: ValueField, mode: String) {
        FlowRow(
            Modifier.clip(RoundedCornerShape(14.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(3.dp)
                .selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            if (!global)
                ModeOption(stringResource(R.string.title_mode_inherit), mode == FakeIds.INHERIT) {
                    form.setMode(field, FakeIds.INHERIT)
                }
            ModeOption(stringResource(R.string.title_mode_fixed), mode == FakeIds.FIXED) {
                form.setMode(field, FakeIds.FIXED)
            }
            ModeOption(stringResource(R.string.title_mode_boot), mode == FakeIds.BOOT || mode == FakeIds.BOOT_ALL) {
                form.setBootMode(field)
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
    private fun ModeEditor(field: ValueField, mode: String, error: String?) {
        if (mode == FakeIds.FIXED) {
            TextValue(field, error)
            return
        }

        val boot = mode == FakeIds.BOOT || mode == FakeIds.BOOT_ALL
        val inherited = form.inheritedMode(field)
        var value = form.bootValue(field)
        var text: String
        if (mode == FakeIds.INHERIT) {
            if (inherited == FakeIds.FIXED) {
                text = stringResource(R.string.title_box_inherit_fixed)
                // The default Android ID is the one the service derives for the app
                value = form.inherited(field) ?: field.builtin ?: value
            } else {
                text = stringResource(
                    if (inherited == FakeIds.BOOT_ALL) R.string.title_box_inherit_boot_all
                    else R.string.title_box_inherit_boot
                )
                // Without a value the service makes for what was saved, the box tells that one applies
                if (value == null)
                    text = stringResource(
                        if (inherited == FakeIds.BOOT_ALL) R.string.title_box_inherit_boot_all_short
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
                            form.setMode(field, if (it) FakeIds.BOOT_ALL else FakeIds.BOOT)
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
    private fun TextValue(field: ValueField, error: String?) {
        val text = form.draft(field)
        val label = fieldTitle(field)
        val focus = remember(field.key) { FocusRequester() }
        val view = remember(field.key) { BringIntoViewRequester() }
        val limit = field.limitOf(text)
        val support = error ?: fieldHint(field)
        OutlinedTextField(
            value = text,
            onValueChange = { form.enter(field, field.filtered(it)) },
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
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = field.keyboard),
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                errorContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest
            ),
            // A value can be cleared by itself, an empty field removes the value when saved
            trailingIcon = if (text.isEmpty()) null else {
                {
                    IconButton(onClick = { form.enter(field, "") }) {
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
    private fun TakeFocus(field: ValueField, focus: FocusRequester, view: BringIntoViewRequester) {
        val keyboard = LocalSoftwareKeyboardController.current
        LaunchedEffect(form.focus) {
            if (form.focus == field.key) {
                focus.requestFocus()
                keyboard?.show()
                view.bringIntoView()
                form.focus = null
            }
        }
    }

    // A choice of a short list
    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    private fun SelectValue(
        field: ValueField,
        text: String,
        options: List<String>,
        onPick: (String) -> Unit
    ) {
        var menu by remember(field.key) { mutableStateOf(false) }
        val label = fieldTitle(field)
        ExposedDropdownMenuBox(
            expanded = menu,
            onExpandedChange = { menu = !menu }
        ) {
            OutlinedTextField(
                value = text,
                onValueChange = {},
                Modifier.fillMaxWidth().padding(top = 10.dp)
                    .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryNotEditable)
                    .semantics { contentDescription = label },
                readOnly = true,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodyMedium,
                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(menu) },
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest
                )
            )
            ExposedDropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                options.forEach { option ->
                    DropdownMenuItem(
                        text = { Text(option) },
                        onClick = {
                            onPick(option)
                            menu = false
                        }
                    )
                }
            }
        }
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
}
