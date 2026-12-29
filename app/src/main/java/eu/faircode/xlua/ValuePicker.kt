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
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.withContext

// The pages of Fake values which choose a time zone and a mobile operator: lists of hundreds of rows, with a search and the
// room of a whole screen. A choice goes back to the values, where it is one of the changes to save.

// What a page is for: its title, the row for no value, which is the default or for an app the value of all apps, and what
// it says about the groups which read the value
internal class Picker(
    val title: String,
    val none: String,
    val noneText: String,
    val dispatcher: OnBackPressedDispatcher,
    val readers: @Composable () -> Unit,
    val onClose: () -> Unit,
    val onPick: (String?) -> Unit
)

// A row of a page: a choice, or with a count the way to the choices of a country
private class PickerRow(
    val title: String,
    val text: String = "",
    val end: String = "",
    val selected: Boolean = false,
    val opens: Boolean = false,
    val onClick: () -> Unit
)

private class PickerSection(val title: String?, val rows: List<PickerRow>)

// A choice of apps for the visible apps: the packages chosen replace the names of the field, and the entries with
// a wildcard and the packages which are not installed stay, since the list cannot show them
@Composable
internal fun AppsPicker(apps: List<XApp>, text: String, onDismiss: () -> Unit, onPick: (String) -> Unit) {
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

// The time zones: those of the country of the mobile operator first, since a device mostly is in the country of its SIM,
// then all of them, or those of an area
@Composable
internal fun TimeZonePicker(picker: Picker, value: String?, country: String?) {
    val context = LocalContext.current.applicationContext
    val locale = LocalConfiguration.current.locales[0]
    var zones by remember(locale) { mutableStateOf(TimeZones.loaded(locale)) }
    LaunchedEffect(locale) {
        if (zones == null) zones = withContext(Dispatchers.Default) { TimeZones.load(context, locale) }
    }
    var query by rememberSaveable { mutableStateOf("") }
    var area by rememberSaveable { mutableIntStateOf(-1) } // Of TimeZones.AREAS, -1 for all
    val list = rememberLazyListState()
    val now = remember { System.currentTimeMillis() }
    val sameCountry = stringResource(R.string.title_timezones_same_country)
    val all = stringResource(R.string.title_timezones_all)

    val sections = remember(zones, query, area, value, country, picker.none, picker.noneText) {
        val loaded = zones ?: return@remember null
        fun rows(zones: List<TimeZones.Zone>) = zones.map { zone ->
            PickerRow(
                zone.city, listOf(zone.id, zone.countryName).filter { it.isNotEmpty() }.joinToString(" · "),
                TimeZones.offset(zone.id, now), zone.id == value
            ) { picker.onPick(zone.id) }
        }
        if (query.isNotBlank()) listOf(PickerSection(null, rows(TimeZones.find(loaded, query))))
        else if (area >= 0) listOf(PickerSection(null, rows(loaded.filter { it.area == area })))
        else {
            // Not other names of the same, like GB
            val near = loaded.filter { it.country == country && it.area < TimeZones.AREAS.size }
            val none = PickerRow(picker.none, picker.noneText, selected = value == null) { picker.onPick(null) }
            listOf(
                PickerSection(null, listOf(none) + rows(loaded.filter { it.id == value && it !in near })),
                PickerSection(sameCountry, rows(near)),
                PickerSection(all, rows(loaded))
            )
        }
    }

    PickerPage(
        picker, picker.title, stringResource(R.string.title_search_timezone), sections, list, query,
        onQuery = { query = it }, onBack = picker.onClose, filter = area
    ) {
        if (query.isBlank()) Areas(area) { area = it }
    }
}

// The areas of the time zones, which the list shows one of or all
@Composable
private fun Areas(area: Int, onArea: (Int) -> Unit) {
    val names = LocalResources.current.getStringArray(R.array.timezone_areas)
    LazyRow(
        Modifier.fillMaxWidth(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        items((-1..names.lastIndex).toList()) { index ->
            ChoiceChip(
                index == area,
                if (index < 0) stringResource(R.string.title_section_all) else names[index]
            ) { onArea(index) }
        }
    }
}

// The countries, each of which opens its operators; the search also finds the operators of all countries
@Composable
internal fun OperatorPicker(picker: Picker, value: String?) {
    val context = LocalContext.current.applicationContext
    val locale = LocalConfiguration.current.locales[0]
    val current = remember(value) { Operators.parse(value) }
    var choices by remember(locale) { mutableStateOf(Operators.loaded(locale)) }
    LaunchedEffect(locale) {
        if (choices == null) choices = withContext(Dispatchers.Default) { Operators.load(context, locale) }
    }
    val counts = remember(choices) { choices?.operators.orEmpty().groupingBy { it.country }.eachCount() }
    var country by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    val list = rememberLazyListState()
    val ofCountry = rememberLazyListState()
    val countriesTitle = stringResource(R.string.title_operator_countries)
    val operatorsTitle = stringResource(R.string.title_operators)

    fun row(operator: Operators.Operator, named: Boolean) = PickerRow(
        operator.name,
        "${operator.mcc} ${operator.mnc}" + if (named) " · " + Operators.countryName(context, operator.country, locale) else "",
        selected = operator.value == current?.value
    ) { picker.onPick(operator.value) }

    val sections = remember(choices, query, country, value, locale, picker.none, picker.noneText) {
        val loaded = choices ?: return@remember null
        val typed = query.trim()
        val opened = country
        if (opened != null) {
            val ofOpened = Operators.of(loaded.operators, opened)
            // The one chosen first, which a long list would hide
            val rows = if (typed.isEmpty()) ofOpened.sortedByDescending { it.value == current?.value }
            else Operators.find(ofOpened, typed)
            listOf(PickerSection(null, rows.map { row(it, false) }))
        } else {
            val search = Ui.Query(typed)
            val shown = loaded.countries.filter { search.`in`(it.name) }.map {
                PickerRow(it.name, end = counts[it.code].toString(), opens = true) {
                    country = it.code
                    query = ""
                }
            }
            if (typed.isEmpty()) {
                val none = PickerRow(picker.none, picker.noneText, selected = current == null) { picker.onPick(null) }
                listOf(
                    PickerSection(null, listOfNotNull(none, current?.let { row(it, true) })),
                    PickerSection(countriesTitle, shown)
                )
            } else listOf(
                PickerSection(countriesTitle, shown),
                PickerSection(operatorsTitle, Operators.find(loaded.operators, typed).map { row(it, true) })
            )
        }
    }

    val opened = country
    PickerPage(
        picker,
        if (opened == null) picker.title else Operators.countryName(context, opened, locale),
        stringResource(if (opened == null) R.string.title_search_operator else R.string.title_search_country_operator),
        sections, if (opened == null) list else ofCountry, query,
        onQuery = { query = it },
        onBack = { if (country == null) picker.onClose() else country = null },
        filter = 0
    ) {}
    // Another country starts at its top
    LaunchedEffect(country) { if (country == null) ofCountry.scrollToItem(0) }
}

// The toolbar with the search, what filters the list, and the list, which starts at its top for another search or filter
@Composable
private fun PickerPage(
    picker: Picker,
    title: String,
    hint: String,
    sections: List<PickerSection>?,
    list: LazyListState,
    query: String,
    onQuery: (String) -> Unit,
    onBack: () -> Unit,
    filter: Int,
    chips: @Composable () -> Unit
) {
    // A search restored with the screen is shown again, without the keyboard, like that of the values. It closes with
    // another title, like of the country it found
    var searchOpen by remember(title) { mutableStateOf(query.isNotEmpty()) }
    val focus = remember { FocusRequester() }
    val closeSearch = {
        searchOpen = false
        onQuery("")
    }
    BackCallback(picker.dispatcher, true) { if (searchOpen) closeSearch() else onBack() }
    SearchKeyboard(searchOpen, focus)
    // As a state, since the effect keeps what it was started with
    val shownFor by rememberUpdatedState(query to filter)
    LaunchedEffect(list) {
        snapshotFlow { shownFor }.drop(1).collect { list.scrollToItem(0) }
    }

    Column(
        Modifier.fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .windowInsetsPadding(screenInsets())
    ) {
        SearchToolbar(
            title, hint, searchOpen, query, focus,
            onBack = { picker.dispatcher.onBackPressed() },
            onSearch = { if (searchOpen) closeSearch() else searchOpen = true },
            onQuery = onQuery
        )
        chips()
        Box(Modifier.weight(1f).fillMaxWidth()) {
            val shown = sections?.filter { it.rows.isNotEmpty() }
            if (shown == null)
                Loading(Modifier.align(Alignment.Center))
            else if (shown.isEmpty())
                EmptyMessage(stringResource(R.string.title_no_matches), Modifier.align(Alignment.TopCenter))
            else
                LazyColumn(
                    Modifier.fillMaxSize(),
                    state = list,
                    contentPadding = PaddingValues(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 24.dp)
                ) {
                    if (query.isBlank())
                        item(contentType = "readers") { picker.readers() }
                    shown.forEachIndexed { index, section ->
                        if (section.title != null)
                            item(contentType = "title") {
                                SectionLabel(section.title, Modifier.padding(start = 4.dp, top = 20.dp, bottom = 6.dp))
                            }
                        else if (index > 0)
                            item(contentType = "space") { Box(Modifier.size(12.dp)) }
                        itemsIndexed(section.rows, contentType = { _, _ -> "row" }) { at, row ->
                            PickerRowItem(row, at == 0, at == section.rows.lastIndex)
                        }
                    }
                }
        }
    }
}

@Composable
private fun PickerRowItem(row: PickerRow, first: Boolean, last: Boolean) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        Modifier.fillMaxWidth()
            .clip(blockShape(first, last))
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .clip(shape)
            .background(if (row.selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .then(
                if (row.opens) Modifier.clickable(onClick = row.onClick)
                else Modifier.selectable(row.selected, role = Role.RadioButton, onClick = row.onClick)
            )
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val soft = if (row.selected) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
        Column(Modifier.weight(1f)) {
            Text(
                row.title,
                style = MaterialTheme.typography.bodyLarge.copy(
                    color = if (row.selected) MaterialTheme.colorScheme.onSecondaryContainer
                    else MaterialTheme.colorScheme.onSurface,
                    // The names of operators are not translated, so in Arabic most are Latin
                    textDirection = TextDirection.Content
                ),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (row.text.isNotEmpty())
                Text(
                    row.text,
                    // The codes of an operator are two numbers, which would change places in Arabic
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = soft, fontFamily = Mono, textDirection = TextDirection.Ltr
                    ),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
        }
        if (row.end.isNotEmpty())
            Text(row.end, style = MaterialTheme.typography.bodyMedium.copy(color = soft, textDirection = TextDirection.Ltr))
        if (row.selected)
            Icon(painterResource(R.drawable.ic_check), null, tint = MaterialTheme.colorScheme.primary)
        else if (row.opens)
            Icon(
                painterResource(R.drawable.ic_chevron_right), null, Modifier.size(20.dp),
                tint = MaterialTheme.colorScheme.outline
            )
    }
}
