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

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

// A value: its title and what applies, which opens to the editor of the value; for an app, the switch of its own
// value, which chooses the mode All apps or Fixed for an identifier and empties another value
@Composable
internal fun ValueRow(state: ValuesState, actions: ValuesActions, field: ValueField) {
    val own = state.form.isOwn(field)
    val open = field.key in state.form.expanded
    val (shown, tag) = state.rowDisplay(field)
    val mode = state.form.mode(field)
    val error = state.errorText(field)
    val resource = LocalResources.current
    val title = state.fieldTitle(field)

    Column {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 60.dp).alpha(if (state.form.isUsed(field)) 1f else 0.6f)
                .clickable {
                    if (field.kind.picked)
                        state.picker = field.key
                    else if (own)
                        state.form.expanded = if (open) state.form.expanded - field.key else state.form.expanded + field.key
                    else
                        state.form.setOwn(field, true)
                }
                .padding(start = 16.dp, top = 10.dp, end = 12.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            BesideOrBelow(
                Modifier.weight(1f),
                // An identifier has its choice in the row instead of the pill, so it changes without opening the row
                end = { if (own && field.isId) ModeSelector(state, field, mode) }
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
                            color = if (own && !state.global) MaterialTheme.colorScheme.primary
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
            else if (own && (state.global || !field.isId))
                ExpandArrow(open, Modifier.padding(start = 8.dp))

            if (!state.global) {
                Spacer(Modifier.size(8.dp))
                Switch(
                    checked = own,
                    // One with a page of its own is switched on by the choice there
                    onCheckedChange = { if (it && field.kind.picked) state.picker = field.key else state.form.setOwn(field, it) },
                    modifier = Modifier.semantics {
                        contentDescription = resource.getString(R.string.title_own_value, title)
                    }
                )
            }
        }

        if (open && own && !field.kind.picked) {
            Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 16.dp)) {
                when {
                    field.isId -> ModeEditor(state, field, mode, error)
                    field.kind.options.isNotEmpty() -> SelectValue(
                        state,
                        field,
                        state.dropdownLabels(field)[field.kind.options.indexOf(state.form.value(field)).coerceAtLeast(0)],
                        state.dropdownLabels(field),
                        onPick = { state.selectDropdown(field, it) }
                    )
                    field.key == XParam.VISIBLE_PACKAGES -> {
                        TextValue(state, field, error)
                        TextButton(onClick = { actions.onChooseApps() }) {
                            Icon(painterResource(R.drawable.ic_apps), null, Modifier.size(18.dp))
                            Spacer(Modifier.size(4.dp))
                            Text(stringResource(R.string.title_choose_apps))
                        }
                        state.pickerApps?.let { apps ->
                            AppsPicker(apps, state.form.draft(field),
                                onDismiss = { state.pickerApps = null },
                                onPick = { state.form.enter(field, it); state.pickerApps = null })
                        }
                    }
                    else -> TextValue(state, field, error)
                }

                ReaderLine(state, actions, field, mode)
            }
        }
    }
}

// The groups which read a value, with Restrict for those which do not restrict the app, and Random for a fixed identifier
@Composable
internal fun ReaderLine(state: ValuesState, actions: ValuesActions, field: ValueField, mode: String?) {
    val resource = LocalResources.current
    val (readersText, unrestricted) = state.readerText(field)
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
            if (state.loaded?.app != null && unrestricted.isNotEmpty()) {
                // Screen readers tell which groups a tap restricts
                val names = unrestricted.joinToString(resource.getString(R.string.title_list_separator)) {
                    state.groupTitle(it)
                }
                val description = resource.getString(
                    R.string.title_described,
                    resource.getString(R.string.title_restrict),
                    names
                )
                TextButton(
                    onClick = { unrestricted.forEach { actions.onRestrict(it) } },
                    modifier = Modifier.semantics { contentDescription = description }
                ) { Text(stringResource(R.string.title_restrict)) }
            }
            if (field.isId && mode == FakeIds.FIXED) {
                val description = resource.getString(R.string.title_randomize_field, state.fieldTitle(field))
                TextButton(
                    onClick = { state.randomize(field) },
                    modifier = Modifier.semantics { contentDescription = description }
                ) {
                    Icon(painterResource(R.drawable.ic_shuffle), null, Modifier.size(18.dp))
                    Spacer(Modifier.size(4.dp))
                    Text(stringResource(R.string.title_random))
                }
            }
        }
}

// A text with its controls beside it, or below it when they leave too little room for the text, like with the long
// words of some languages, a large font or a small screen
@Composable
internal fun BesideOrBelow(modifier: Modifier, end: @Composable () -> Unit, text: @Composable () -> Unit) {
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
private fun ModeSelector(state: ValuesState, field: ValueField, mode: String) {
    FlowRow(
        Modifier.clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh).padding(3.dp)
            .selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        if (!state.global)
            ModeOption(stringResource(R.string.title_mode_inherit), mode == FakeIds.INHERIT) {
                state.form.setMode(field, FakeIds.INHERIT)
            }
        ModeOption(stringResource(R.string.title_mode_fixed), mode == FakeIds.FIXED) {
            state.form.setMode(field, FakeIds.FIXED)
        }
        ModeOption(stringResource(R.string.title_mode_boot), mode == FakeIds.BOOT || mode == FakeIds.BOOT_ALL) {
            state.form.setBootMode(field)
        }
    }
}

@Composable
private fun ModeOption(label: String, selected: Boolean, onClick: () -> Unit) {
    // The padding is inside the surface, so the selected option is a pill and the whole of it is the target.
    // At the sides it leaves room for both options beside the name on a screen of 360 dp
    Surface(
        Modifier.clip(RoundedCornerShape(11.dp))
            .selectable(selected = selected, role = Role.RadioButton, onClick = onClick),
        shape = RoundedCornerShape(11.dp),
        color = if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent
    ) {
        Text(
            label,
            Modifier.padding(horizontal = 8.dp, vertical = 7.dp),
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
private fun ModeEditor(state: ValuesState, field: ValueField, mode: String, error: String?) {
    if (mode == FakeIds.FIXED) {
        TextValue(state, field, error)
        return
    }

    val boot = mode == FakeIds.BOOT || mode == FakeIds.BOOT_ALL
    val inherited = state.form.inheritedMode(field)
    var value = state.form.bootValue(field)
    var text: String
    if (mode == FakeIds.INHERIT) {
        if (inherited == FakeIds.FIXED) {
            text = stringResource(R.string.title_box_inherit_fixed)
            // The default Android ID is the one the service derives for the app
            value = state.form.inherited(field) ?: field.builtin ?: value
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
                        state.form.setMode(field, if (it) FakeIds.BOOT_ALL else FakeIds.BOOT)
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
private fun TextValue(state: ValuesState, field: ValueField, error: String?) {
    val text = state.form.draft(field)
    val label = state.fieldTitle(field)
    val focus = remember(field.key) { FocusRequester() }
    val view = remember(field.key) { BringIntoViewRequester() }
    val limit = field.limitOf(text)
    val support = error ?: state.fieldHint(field)
    OutlinedTextField(
        value = text,
        onValueChange = { state.form.enter(field, field.filtered(it)) },
        Modifier.fillMaxWidth().padding(top = 10.dp).bringIntoViewRequester(view).focusRequester(focus).semantics {
            contentDescription = label
        },
        placeholder = {
            Text(
                state.placeholder(field),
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
                IconButton(onClick = { state.form.enter(field, "") }) {
                    Icon(
                        painterResource(R.drawable.ic_close),
                        stringResource(R.string.title_clear_field, label)
                    )
                }
            }
        }
    )
    TakeFocus(state.form, field, focus, view)
}

// A value switched on opens with the keyboard, and so does one which is not valid, scrolled into view: its field can have
// the focus already
@Composable
private fun TakeFocus(form: ValuesForm, field: ValueField, focus: FocusRequester, view: BringIntoViewRequester) {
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
    state: ValuesState,
    field: ValueField,
    text: String,
    options: List<String>,
    onPick: (String) -> Unit
) {
    var menu by remember(field.key) { mutableStateOf(false) }
    val label = state.fieldTitle(field)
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
