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
@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package eu.faircode.xlua

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExposedDropdownMenu
import androidx.compose.material3.ExposedDropdownMenuAnchorType
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp

// What the editor of a definition asks of ActivityHookEdit
internal class HookEditActions(
    val onBack: () -> Unit,
    val onSave: () -> Unit,
    val onExport: () -> Unit,
    val onDelete: () -> Unit,
    val onCheck: () -> Unit // Of the target, see describeTarget
)

@Composable
internal fun HookEditScreen(state: HookEditState, actions: HookEditActions) {
    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .windowInsetsPadding(screenInsets())
    ) {
        EditorBar(state, actions)
        PrimaryTabRow(
            selectedTabIndex = state.tab,
            modifier = Modifier.padding(horizontal = 16.dp),
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.primary,
            divider = {}
        ) {
            Tab(
                selected = state.tab == 0,
                onClick = { state.tab = 0 },
                text = {
                    Text(
                        stringResource(R.string.title_tab_definition),
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1
                    )
                }
            )
            Tab(
                selected = state.tab == 1,
                onClick = { state.tab = 1 },
                text = {
                    Text(
                        stringResource(R.string.title_tab_script),
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1
                    )
                }
            )
        }
        Box(Modifier.fillMaxSize().weight(1f)) {
            val holder = rememberSaveableStateHolder()
            if (state.tab == 0)
                holder.SaveableStateProvider("definition") { DefinitionTab(state, actions) }
            else
                holder.SaveableStateProvider("script") { ScriptTab(state) }

            if (state.spinner)
                Loading(Modifier.align(Alignment.Center))
        }
    }
}

@Composable
private fun EditorBar(state: HookEditState, actions: HookEditActions) {
    val current = state.hook
    val title = state.hookId ?: stringResource(R.string.title_hook_new)
    val subtitle = when {
        current == null -> null
        current.isBuiltin -> R.string.title_hook_builtin
        state.builtinIds.contains(current.id) -> R.string.title_hook_overridden
        else -> R.string.title_hook_custom
    }
    Toolbar(title, subtitle?.let { stringResource(it) }, actions.onBack) {
        ActionButton(
            R.drawable.ic_check,
            stringResource(R.string.menu_save),
            enabled = (state.hookId == null || !state.loading) && Data.canChangeHooks()
        ) { actions.onSave() }
        if (current != null) {
            val export = MenuAction(R.string.menu_export) { actions.onExport() }
            if (current.isBuiltin)
                MoreMenu(export)
            else
                MoreMenu(
                    export,
                    MenuAction(
                        if (state.builtinIds.contains(current.id)) R.string.menu_restore_builtin else R.string.menu_delete,
                        enabled = Data.canChangeHooks()
                    ) { actions.onDelete() }
                )
        }
    }
}

@Composable
private fun DefinitionTab(state: HookEditState, actions: HookEditActions) {
    LaunchedEffect(state.focusPending) {
        state.focusPending?.let {
            state.focusRequesters.getValue(it).requestFocus()
            // A field which has the focus already does not scroll by taking it
            state.viewRequesters.getValue(it).bringIntoView()
            state.focusPending = null
        }
    }

    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
    ) {
        Column(
            Modifier.padding(start = 16.dp, end = 16.dp, bottom = 24.dp)
        ) {
            if (!Data.canChangeHooks())
                Notice(R.string.msg_hooks_owner, Modifier.padding(top = 12.dp))
            else if (state.hook?.isBuiltin == true) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(MaterialTheme.colorScheme.secondaryContainer)
                        .padding(start = 14.dp, top = 10.dp, end = 10.dp, bottom = 10.dp)
                ) {
                    Text(
                        stringResource(R.string.title_hook_edit_builtin),
                        style = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSecondaryContainer
                        )
                    )
                }
            }

            SectionTitle(R.string.title_section_target)
            FormCard {
                FormField(
                    state = state,
                    value = state.form.className,
                    onValueChange = { state.form.className = it },
                    label = R.string.title_field_class,
                    modifier = Modifier.fillMaxWidth(),
                    mono = true,
                    ltr = true,
                    field = HookField.ClassName
                )
                FormField(
                    state = state,
                    value = state.form.method,
                    onValueChange = { state.form.method = it },
                    label = R.string.title_field_member,
                    helper = R.string.title_field_member_hint,
                    modifier = Modifier.fillMaxWidth(),
                    mono = true,
                    ltr = true
                )
                FormField(
                    state = state,
                    value = state.form.params,
                    onValueChange = { state.form.params = it },
                    label = R.string.title_field_params,
                    helper = R.string.title_field_params_hint,
                    modifier = Modifier.fillMaxWidth(),
                    mono = true,
                    ltr = true
                )
                FormField(
                    state = state,
                    value = state.form.returnType,
                    onValueChange = { state.form.returnType = it },
                    label = R.string.title_field_return,
                    modifier = Modifier.fillMaxWidth(),
                    mono = true,
                    ltr = true
                )
                CheckStrip(state, actions)
            }

            SectionTitle(R.string.title_tab_definition)
            FormCard {
                FormField(
                    state = state,
                    value = state.form.collection,
                    onValueChange = { state.form.collection = it },
                    label = R.string.title_field_collection,
                    modifier = Modifier.fillMaxWidth(),
                    field = HookField.Collection
                )
                GroupField(state)
                FormField(
                    state = state,
                    value = state.form.name,
                    onValueChange = { state.form.name = it },
                    label = R.string.title_field_name,
                    helper = R.string.title_field_name_hint,
                    modifier = Modifier.fillMaxWidth(),
                    mono = true,
                    field = HookField.Name
                )
                Row(Modifier.fillMaxWidth()) {
                    FormField(
                        state = state,
                        value = state.form.author,
                        onValueChange = { state.form.author = it },
                        label = R.string.title_field_author,
                        modifier = Modifier
                            .weight(2f)
                            .padding(end = 8.dp),
                        field = HookField.Author
                    )
                    FormField(
                        state = state,
                        value = state.form.version,
                        onValueChange = { state.form.version = it },
                        label = R.string.title_field_version,
                        keyboardType = KeyboardType.Number,
                        modifier = Modifier.weight(1f),
                        field = HookField.Version
                    )
                }
                FormField(
                    state = state,
                    value = state.form.description,
                    onValueChange = { state.form.description = it },
                    label = R.string.title_field_description,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = false,
                    maxLines = 8
                )
            }

            SectionTitle(R.string.title_section_availability)
            FormCard {
                Row(Modifier.fillMaxWidth()) {
                    FormField(
                        state = state,
                        value = state.form.minSdk,
                        onValueChange = { state.form.minSdk = it },
                        label = R.string.title_field_min_sdk,
                        keyboardType = KeyboardType.Number,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp),
                        field = HookField.MinSdk
                    )
                    FormField(
                        state = state,
                        value = state.form.maxSdk,
                        onValueChange = { state.form.maxSdk = it },
                        label = R.string.title_field_max_sdk,
                        keyboardType = KeyboardType.Number,
                        modifier = Modifier.weight(1f),
                        field = HookField.MaxSdk
                    )
                }
                Row(Modifier.fillMaxWidth()) {
                    FormField(
                        state = state,
                        value = state.form.minApk,
                        onValueChange = { state.form.minApk = it },
                        label = R.string.title_field_min_apk,
                        keyboardType = KeyboardType.Number,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = 8.dp),
                        field = HookField.MinApk
                    )
                    FormField(
                        state = state,
                        value = state.form.maxApk,
                        onValueChange = { state.form.maxApk = it },
                        label = R.string.title_field_max_apk,
                        keyboardType = KeyboardType.Number,
                        modifier = Modifier.weight(1f),
                        field = HookField.MaxApk
                    )
                }
                FormField(
                    state = state,
                    value = state.form.exclude,
                    onValueChange = { state.form.exclude = it },
                    label = R.string.title_field_exclude,
                    helper = R.string.title_field_comma,
                    modifier = Modifier.fillMaxWidth(),
                    mono = true,
                    ltr = true
                )
                FormField(
                    state = state,
                    value = state.form.settings,
                    onValueChange = { state.form.settings = it },
                    label = R.string.title_field_settings,
                    helper = R.string.title_field_settings_hint,
                    modifier = Modifier.fillMaxWidth(),
                    mono = true,
                    ltr = true
                )
            }

            SectionTitle(R.string.title_section_behavior)
            SettingsCard {
                SettingsSwitchRow(
                    title = R.string.title_hook_enabled,
                    subtitle = R.string.title_hook_enabled_hint,
                    checked = state.form.enabled,
                    enabled = true,
                    onChange = { state.form.enabled = it }
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsSwitchRow(
                    title = R.string.title_hook_optional,
                    subtitle = R.string.title_hook_optional_hint,
                    checked = state.form.optional,
                    enabled = true,
                    onChange = { state.form.optional = it }
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsSwitchRow(
                    title = R.string.title_hook_usage,
                    subtitle = R.string.title_hook_usage_hint,
                    checked = state.form.usage,
                    enabled = true,
                    onChange = { state.form.usage = it }
                )
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                SettingsSwitchRow(
                    title = R.string.title_hook_notify,
                    subtitle = R.string.title_hook_notify_hint,
                    checked = state.form.notify,
                    enabled = true,
                    onChange = { state.form.notify = it }
                )
            }
        }
    }
}

@Composable
private fun FormCard(content: @Composable () -> Unit) {
    SettingsCard {
        Column(
            Modifier.padding(start = 14.dp, end = 14.dp, bottom = 14.dp)
        ) {
            content()
        }
    }
}

// Where HookEditState.focusField goes to
private fun Modifier.focusTarget(state: HookEditState, field: HookField): Modifier =
    bringIntoViewRequester(state.viewRequesters.getValue(field)).focusRequester(state.focusRequesters.getValue(field))

@Composable
private fun FormField(
    state: HookEditState,
    value: String,
    onValueChange: (String) -> Unit,
    @StringRes label: Int,
    modifier: Modifier,
    @StringRes helper: Int? = null,
    mono: Boolean = false,
    ltr: Boolean = false,
    keyboardType: KeyboardType = KeyboardType.Text,
    singleLine: Boolean = true,
    maxLines: Int = 1,
    field: HookField? = null
) {
    val errorMessage = field?.let { state.errors[it] }
    val supporting = errorMessage ?: helper?.let { stringResource(it) }
    val baseStyle = MaterialTheme.typography.bodyMedium
    val style = baseStyle.copy(
        fontFamily = if (mono) Mono else baseStyle.fontFamily,
        textDirection = if (ltr) TextDirection.Ltr else TextDirection.Unspecified
    )
    OutlinedTextField(
        value = value,
        onValueChange = {
            onValueChange(it)
            if (field != null) state.errors.remove(field)
        },
        modifier = modifier
            .padding(top = 10.dp)
            .then(
                if (field == null) Modifier
                else Modifier.focusTarget(state, field)
            )
            .then(
                if (errorMessage == null) Modifier
                else Modifier.semantics { error(errorMessage) }
            ),
        label = { Text(stringResource(label)) },
        supportingText = if (supporting == null) null else {
            { Text(supporting) }
        },
        isError = (errorMessage != null),
        singleLine = singleLine,
        maxLines = maxLines,
        textStyle = style,
        shape = RoundedCornerShape(12.dp),
        // Only prose is corrected by the keyboard, which makes Java. of java. in the name of a class
        keyboardOptions = KeyboardOptions(autoCorrectEnabled = !singleLine, keyboardType = keyboardType),
        colors = OutlinedTextFieldDefaults.colors(
            focusedContainerColor = Color.Transparent,
            unfocusedContainerColor = Color.Transparent,
            errorContainerColor = Color.Transparent
        )
    )
}

@Composable
private fun GroupField(state: HookEditState) {
    var expanded by remember { mutableStateOf(false) }
    val error = state.errors[HookField.Group]
    // All groups while the field has one of them, so another can be chosen without clearing it
    val matches = if (state.form.group in state.groups) state.groups else state.groups.filter { it.contains(state.form.group.trim(), ignoreCase = true) }
    val open = expanded && matches.isNotEmpty()
    ExposedDropdownMenuBox(
        expanded = open,
        onExpandedChange = { expanded = it },
        modifier = Modifier.padding(top = 10.dp)
    ) {
        OutlinedTextField(
            value = state.form.group,
            onValueChange = {
                state.form.group = it
                state.errors.remove(HookField.Group)
                expanded = true
            },
            modifier = Modifier
                .fillMaxWidth()
                .menuAnchor(ExposedDropdownMenuAnchorType.PrimaryEditable)
                .then(
                    if (error == null) Modifier
                    else Modifier.semantics { error(error) }
                )
                .focusTarget(state, HookField.Group),
            label = { Text(stringResource(R.string.title_field_group)) },
            supportingText = error?.let { message -> { Text(message) } },
            isError = (error != null),
            singleLine = true,
            textStyle = MaterialTheme.typography.bodyMedium,
            shape = RoundedCornerShape(12.dp),
            keyboardOptions = KeyboardOptions(autoCorrectEnabled = false, keyboardType = KeyboardType.Text),
            trailingIcon = {
                ExposedDropdownMenuDefaults.TrailingIcon(
                    expanded = open
                )
            },
            colors = OutlinedTextFieldDefaults.colors(
                focusedContainerColor = Color.Transparent,
                unfocusedContainerColor = Color.Transparent,
                errorContainerColor = Color.Transparent
            )
        )
        ExposedDropdownMenu(
            expanded = open,
            onDismissRequest = { expanded = false }
        ) {
            matches.forEach { item ->
                DropdownMenuItem(
                    text = { Text(item) },
                    onClick = {
                        state.form.group = item
                        state.errors.remove(HookField.Group)
                        expanded = false
                    }
                )
            }
        }
    }
}

@Composable
private fun CheckStrip(state: HookEditState, actions: HookEditActions) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(top = 12.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            state.checked?.takeIf { it.first == state.target() }?.second ?: stringResource(R.string.title_check_hint),
            Modifier
                .weight(1f)
                .padding(vertical = 6.dp)
                .semantics { liveRegion = LiveRegionMode.Polite },
            style = MaterialTheme.typography.bodySmall
        )
        TextButton(onClick = actions.onCheck) {
            Text(stringResource(R.string.title_check))
        }
    }
}
