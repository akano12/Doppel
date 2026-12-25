@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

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
import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

// Groups for the apps the Apps tab shows: groups are chosen by section, then added to all of these apps, or removed
// from those which restrict any of them, after a question which names the groups and the apps
@Composable
internal fun BulkSheet(
    apps: List<XApp>,
    hooks: List<XHook>,
    onApply: (groups: List<String>, title: String, apps: List<XApp>, assign: Boolean) -> Unit,
    onClosed: () -> Unit
) {
    val context = LocalContext.current
    val sections = remember(apps, hooks) {
        groupsBySection(context, Data.getGroupNames(hooks)).map { (title, names) ->
            title to names.map { name ->
                BulkGroup(
                    name,
                    Groups.getTitle(context, name),
                    Groups.getIcon(name),
                    apps.count { it.getAssignments(name).isNotEmpty() }
                )
            }
        }
    }
    // By name, so the choice stays when the apps load again and when the screen is recreated, like for dark mode
    var names by rememberSaveable { mutableStateOf(emptyList<String>()) }
    val chosen = remember(sections, names) {
        val groups = sections.flatMap { it.second }.associateBy { it.name }
        names.mapNotNull { groups[it] }
    }
    // Whether the question is open, and for adding or removing
    var asking by remember { mutableStateOf<Boolean?>(null) }
    val sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    val scope = rememberCoroutineScope()
    val closing = remember { booleanArrayOf(false) }
    val separator = stringResource(R.string.title_list_separator)

    val adding = remember(apps) { apps.filterNot { it.isSystemServer() } }
    val restricting = apps.filter { app -> chosen.any { app.getAssignments(it.name).isNotEmpty() } }

    fun close(then: () -> Unit = {}) {
        if (closing[0])
            return
        closing[0] = true
        scope.launch { sheetState.hide() }.invokeOnCompletion {
            onClosed()
            then()
        }
    }

    ModalBottomSheet(onDismissRequest = { close() }, sheetState = sheetState) {
        BoxWithConstraints {
            Column(
                Modifier
                    .fillMaxWidth()
                    .height(maxHeight * 0.85f)
            ) {
                Text(
                    stringResource(R.string.title_bulk),
                    Modifier.padding(horizontal = 20.dp),
                    style = MaterialTheme.typography.titleLarge
                )
                Text(
                    if (chosen.isEmpty()) pluralStringResource(R.plurals.title_bulk_apps, apps.size, apps.size)
                    else pluralStringResource(R.plurals.title_bulk_chosen, chosen.size, chosen.size),
                    Modifier.padding(start = 20.dp, top = 2.dp, end = 20.dp, bottom = 8.dp),
                    style = bulkMeta()
                )

                LazyColumn(
                    Modifier.weight(1f),
                    contentPadding = PaddingValues(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(sections, key = { it.first }) { (title, groups) ->
                        ElevatedCard(Modifier.fillMaxWidth()) {
                            Text(
                                stringResource(title),
                                Modifier
                                    .padding(start = 16.dp, top = 14.dp, end = 16.dp, bottom = 6.dp)
                                    .semantics { heading() },
                                style = MaterialTheme.typography.titleSmall.copy(
                                    color = MaterialTheme.colorScheme.primary
                                )
                            )
                            groups.forEachIndexed { index, group ->
                                if (index > 0)
                                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                BulkGroupRow(group, group in chosen, apps.size) { on ->
                                    names = if (on) names + group.name else names - group.name
                                }
                            }
                        }
                    }
                }

                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 16.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    OutlinedButton(
                        onClick = { asking = false },
                        enabled = restricting.isNotEmpty(),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 52.dp),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error)
                    ) {
                        Text(stringResource(R.string.title_remove))
                    }
                    Button(
                        onClick = { asking = true },
                        enabled = chosen.isNotEmpty() && adding.isNotEmpty(),
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 52.dp)
                    ) {
                        Text(pluralStringResource(R.plurals.title_bulk_add_to, adding.size, adding.size))
                    }
                }
            }
        }
    }

    asking?.let { assign ->
        val targets = if (assign) adding else restricting
        val title = chosen.joinToString(separator) { it.title }
        BulkQuestion(
            assign = assign,
            groups = chosen,
            apps = targets,
            onDismiss = { asking = null },
            onConfirm = {
                asking = null
                close { onApply(chosen.map { it.name }, title, targets, assign) }
            }
        )
    }
}

// A group with a box: its icon in the color of whether it is chosen, and in how many of the apps it is
@Composable
private fun BulkGroupRow(group: BulkGroup, on: Boolean, total: Int, onChange: (Boolean) -> Unit) {
    val badge = if (on) Ui.Badge.ACCENT else Ui.Badge.NEUTRAL
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 60.dp)
            .toggleable(on, role = Role.Checkbox, onValueChange = onChange)
            .padding(start = 12.dp, top = 8.dp, end = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        GroupIcon(group.icon, themeColor(badge.background), themeColor(badge.text), 36)
        Column(
            Modifier
                .weight(1f)
                .padding(start = 12.dp)
        ) {
            Text(
                group.title,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                when (group.restricting) {
                    0 -> stringResource(R.string.title_bulk_in_none)
                    total -> stringResource(R.string.title_bulk_in_all)
                    else -> pluralStringResource(R.plurals.title_bulk_in, total, group.restricting, total)
                },
                style = bulkMeta()
            )
        }
        Checkbox(checked = on, onCheckedChange = null, modifier = Modifier.padding(horizontal = 12.dp))
    }
}

// The question before a change of many apps: the groups as chips, and the apps by name
@Composable
private fun BulkQuestion(
    assign: Boolean,
    groups: List<BulkGroup>,
    apps: List<XApp>,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit
) {
    val separator = stringResource(R.string.title_list_separator)
    val names = apps.joinToString(separator, limit = 6, truncated = "…") { it.getLabel() }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(painterResource(if (assign) R.drawable.ic_add else R.drawable.ic_delete), null) },
        title = {
            Text(
                if (assign) pluralStringResource(R.plurals.title_bulk_add_groups, groups.size, groups.size)
                else pluralStringResource(R.plurals.title_bulk_remove_groups, groups.size, groups.size)
            )
        },
        text = {
            // Many groups would push the apps out of the dialog
            Column(Modifier.verticalScroll(rememberScrollState())) {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    for (group in groups)
                        Row(
                            Modifier
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                                .padding(start = 4.dp, top = 4.dp, end = 12.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            GroupIcon(
                                group.icon,
                                themeColor(Ui.Badge.ACCENT.background),
                                themeColor(Ui.Badge.ACCENT.text),
                                24
                            )
                            Text(
                                group.title,
                                Modifier.padding(start = 6.dp),
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                }
                Text(
                    if (assign) pluralStringResource(R.plurals.msg_bulk_to, apps.size, apps.size, names)
                    else pluralStringResource(R.plurals.msg_bulk_from, apps.size, apps.size, names),
                    Modifier.padding(top = 16.dp),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                colors = if (assign) ButtonDefaults.textButtonColors()
                else ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
            ) {
                Text(stringResource(if (assign) R.string.menu_add else R.string.title_remove))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
        }
    )
}

@Composable
private fun GroupIcon(@DrawableRes icon: Int, background: Color, tint: Color, size: Int) {
    Box(
        Modifier
            .size(size.dp)
            .clip(CircleShape)
            .background(background),
        contentAlignment = Alignment.Center
    ) {
        Icon(painterResource(icon), null, Modifier.size((size / 2).dp), tint = tint)
    }
}

@Composable
private fun bulkMeta() = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)

// restricting: of the shown apps, how many have a hook of the group
private class BulkGroup(val name: String, val title: String, @DrawableRes val icon: Int, val restricting: Int)

// The groups by section, in the order of the sections, each by title, which the screen of the app uses too
internal fun groupsBySection(context: Context, groups: Collection<String>): Map<Int, List<String>> {
    val ordered = LinkedHashMap<Int, List<String>>()
    for (section in Groups.SECTIONS) {
        val names = groups.filter { Groups.getSection(it) == section }.toMutableList()
        if (names.isEmpty())
            continue
        Groups.sortByTitle(context, names)
        ordered[section] = names
    }
    return ordered
}
