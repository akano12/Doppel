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

import androidx.activity.OnBackPressedDispatcher
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope.SlideDirection
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull

// What the screen of the fake values asks of ActivityValues
internal class ValuesActions(
    val onRetry: () -> Unit,
    val onSave: () -> Boolean, // Whether the values are valid
    val onRestrict: (String) -> Unit, // All hooks of a group for the app
    val onChooseApps: () -> Unit, // For the visible apps, see AppsPicker
    val onGlobal: () -> Unit // To the values of all apps
)

// The values, or the page which chooses one of them, which comes from the side like a screen. The values keep their
// place and their search meanwhile
@Composable
internal fun ValuesPages(state: ValuesState, dispatcher: OnBackPressedDispatcher, actions: ValuesActions) {
    val saved = rememberSaveableStateHolder()
    // A form which could not load is told on the screen of the values
    val shown = if (state.loading || !state.form.isEmpty) state.picker else null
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
        if (field == null) saved.SaveableStateProvider("values") { ValuesScreen(state, dispatcher, actions) }
        else if (state.loading) Box(Modifier.fillMaxSize()) { Loading(Modifier.align(Alignment.Center)) }
        else ValuePage(state, dispatcher, actions, field)
    }
}

@Composable
private fun ValuePage(state: ValuesState, dispatcher: OnBackPressedDispatcher, actions: ValuesActions, field: ValueField) {
    val timezone = field.kind == ValueKind.TIMEZONE
    // The first row is no value, which for an app means the value for all apps
    val inherited = state.form.inherited(field)
    val default = if (timezone) field.builtin.orEmpty() else stringResource(R.string.title_test_network)
    val page = Picker(
        title = state.fieldTitle(field),
        none = stringResource(if (state.global) R.string.title_default else R.string.title_all_apps),
        noneText = when {
            inherited == null -> default
            timezone -> inherited
            else -> state.operatorLabel(inherited)
        },
        dispatcher = dispatcher,
        readers = { ReaderLine(state, actions, field, null) },
        onClose = { state.picker = null },
        onPick = {
            state.form.enter(field, it)
            state.picker = null
        }
    )
    if (timezone) {
        val operator = ValueFields.of(Operators.SETTING)?.let { state.form.value(it) ?: state.form.inherited(it) }
        TimeZonePicker(page, state.form.value(field), Operators.parse(operator)?.country)
    } else OperatorPicker(page, state.form.value(field))
}

@Composable
private fun ValuesScreen(state: ValuesState, dispatcher: OnBackPressedDispatcher, actions: ValuesActions) {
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
    // Back closes the search first, then asks about the changes which are not saved, see ActivityValues
    BackCallback(dispatcher, searchOpen) { closeSearch() }

    // The sections which have a row to show, by the search and the filter of own values; it reads the drafts and
    // modes only for the filter, so it is done again when those change while the filter is on
    val visible by remember {
        derivedStateOf {
            // By the title shown, in the language of the device, or by the key
            val search = query.trim().let { if (it.isEmpty()) null else Ui.Query(it) }
            state.form.sections.map { section ->
                section.copy(fields = section.fields.filter {
                    (!ownOnly || state.form.isOwn(it)) &&
                            (search == null || search.`in`(state.fieldTitle(it)) || search.`in`(it.key))
                })
            }.filter { it.fields.isNotEmpty() }
        }
    }
    // How many values changed, for the bar of the changes; worked out when what it reads changes, not at each
    // recomposition
    val changed by remember {
        derivedStateOf { state.form.changedCount() }
    }
    val selectedIndex = selected.coerceIn(0, (visible.size - 1).coerceAtLeast(0))
    val ownAt = if (state.packageName != null) 1 else 0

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
            summary = if (!scrolled) null else if (state.global) stringResource(R.string.title_all_apps) else state.label,
            focus = searchFocus,
            onBack = { dispatcher.onBackPressed() },
            onSearch = {
                if (searchOpen) closeSearch()
                else searchOpen = true
            },
            onQuery = { query = it }
        )

        // The values of the app only, and the sections, which scroll to their values
        if (!state.form.isEmpty) {
            LazyRow(
                state = chips,
                modifier = Modifier.fillMaxWidth(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (state.packageName != null)
                    item(key = "own") {
                        ChoiceChip(
                            ownOnly,
                            stringResource(R.string.title_own_count, state.form.ownCount()),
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
                    hintText(state, actions),
                    Modifier.fillMaxWidth()
                        .padding(start = 4.dp, top = 12.dp, bottom = 8.dp)
                        .onGloballyPositioned {
                            headerBottom = (it.positionInParent().y + it.size.height).toInt()
                        },
                    style = secondaryText()
                )

                visible.forEachIndexed { index, section ->
                    ValueSection(state, actions, section, onPosition = { y -> sectionTop[index] = y })
                }

                if (!state.loading && !state.form.isEmpty && visible.isEmpty())
                    EmptyMessage(stringResource(R.string.title_no_matches), Modifier.fillMaxWidth())
            }

            LoadState(state.loading, state.failure, actions.onRetry)
        }

        // The bar of the changes, while there are some, with how many values changed
        if (!state.loading && changed > 0)
            ChangesBar(
                count = changed,
                saving = state.saving,
                onDiscard = { state.form.discard() },
                onSave = {
                    // The search and the filter can hide the row of the value which is not valid
                    if (!actions.onSave() && visible.none { section -> section.fields.any { it.key == state.form.invalid } }) {
                        closeSearch()
                        ownOnly = false
                    }
                }
            )
    }
}

// The hint of the screen; for an app with the way to the values of all apps, which apply where it has none
@Composable
private fun hintText(state: ValuesState, actions: ValuesActions) = if (state.global)
    buildAnnotatedString { append(stringResource(R.string.title_values_global_hint)) }
else buildAnnotatedString {
    append(stringResource(R.string.title_values_app_switch_hint, state.label))
    append(" ")
    withLink(
        LinkAnnotation.Clickable(
            "global",
            TextLinkStyles(SpanStyle(color = MaterialTheme.colorScheme.primary))
        ) { actions.onGlobal() }
    ) {
        append(stringResource(R.string.title_values_global))
    }
}

@Composable
private fun ValueSection(state: ValuesState, actions: ValuesActions, section: FieldSection, onPosition: (Int) -> Unit) {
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
                    ValueRow(state, actions, field)
                    if (index != section.fields.lastIndex)
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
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
