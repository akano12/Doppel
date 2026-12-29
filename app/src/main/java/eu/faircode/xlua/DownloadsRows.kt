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

import android.text.BidiFormatter
import android.text.format.DateUtils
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@Composable
internal fun UpdatesBanner(
    updates: Int,
    onUpdateAll: () -> Unit,
    modifier: Modifier
) {
    val accent = MaterialTheme.colorScheme.onSecondaryContainer
    Row(
        modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .heightIn(min = 56.dp)
            .padding(start = 14.dp, top = 10.dp, end = 10.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        GroupIcon(R.drawable.ic_update, MaterialTheme.colorScheme.surfaceContainerLowest, accent)
        Column(
            Modifier
                .weight(1f)
                .padding(start = 12.dp)
        ) {
            Text(
                text = pluralStringResource(R.plurals.title_update_count, updates, updates),
                style = MaterialTheme.typography.titleMedium.copy(color = accent),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = stringResource(R.string.title_updates_snapshot),
                modifier = Modifier.padding(top = 2.dp),
                style = MaterialTheme.typography.bodySmall.copy(color = accent),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        Button(
            onClick = onUpdateAll,
            enabled = Data.canChangeHooks(),
            modifier = Modifier.padding(start = 8.dp)
        ) {
            Text(stringResource(R.string.title_update_all))
        }
    }
}

@Composable
internal fun DownloadGroupRow(
    collection: DownloadCollection,
    isFirst: Boolean,
    isLast: Boolean,
    enabled: Boolean,
    installed: Map<String, XHook>,
    onToggle: () -> Unit
) {
    val counts = remember(collection.entries, installed) { DownloadCounts(collection.entries, installed) }

    val definitionsText = pluralStringResource(
        R.plurals.title_hook_count,
        collection.entries.size,
        collection.entries.size
    )
    val installedText = if (counts.installed > 0)
        pluralStringResource(R.plurals.title_installed_count, counts.installed, counts.installed)
    else
        null
    val updatesText = if (counts.updates > 0)
        pluralStringResource(R.plurals.title_update_count, counts.updates, counts.updates)
    else
        null
    val offText = if (enabled) null else stringResource(R.string.title_collection_off)
    val meta = listOfNotNull(definitionsText, installedText, updatesText, offText)
        .joinToString(stringResource(R.string.title_part_separator))
    val description = stringResource(
        if (collection.expanded) R.string.title_hide_hooks else R.string.title_show_hooks,
        collection.name
    )
    val described = stringResource(
        R.string.title_described3,
        collection.name,
        meta,
        description
    )

    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(blockShape(isFirst, isLast))
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .clickable(onClick = onToggle)
            .semantics { contentDescription = described }
    ) {
        Column {
            if (!isFirst)
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 14.dp),
                    thickness = 1.dp,
                    color = blockDividerColor(MaterialTheme.colorScheme.surfaceContainerLowest)
                )
            CollapsibleRow(R.drawable.ic_group_custom, collection.name, meta, collection.expanded) {
                if (!enabled)
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        shape = CircleShape,
                        modifier = Modifier.padding(start = 8.dp)
                    ) {
                        Box(
                            Modifier
                                .heightIn(min = 26.dp)
                                .padding(horizontal = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = stringResource(R.string.title_off),
                                style = MaterialTheme.typography.titleMedium.copy(
                                    fontSize = 12.sp,
                                    fontWeight = FontWeight.Bold,
                                    fontFeatureSettings = "tnum"
                                )
                            )
                        }
                    }
            }
        }
    }
}

@Composable
internal fun DownloadItemRow(
    entry: DownloadEntry,
    first: Boolean,
    last: Boolean,
    isLast: Boolean,
    state: DownloadState,
    installedHook: XHook?,
    builtin: Boolean,
    overlaps: List<XHook>,
    expanded: Boolean,
    onOpen: () -> Unit,
    onExpand: () -> Unit,
    onInstall: () -> Unit,
    onRemove: () -> Unit
) {
    val context = LocalContext.current
    val date = DateUtils.formatDateTime(
        context,
        entry.updated,
        DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_YEAR or
                DateUtils.FORMAT_NO_MONTH_DAY or DateUtils.FORMAT_ABBREV_MONTH
    )
    // Keeps the signs at the end of a Latin name, like of Fif_, in their place in Arabic
    val bidi = BidiFormatter.getInstance(LocalLayoutDirection.current == LayoutDirection.Rtl)
    val meta = buildAnnotatedString {
        withStyle(SpanStyle(color = MaterialTheme.colorScheme.onSurface)) {
            append(bidi.unicodeWrap(Groups.getTitle(context, entry.group)))
        }
        append(stringResource(R.string.title_part_separator))
        append(
            stringResource(
                R.string.title_download_meta,
                bidi.unicodeWrap(entry.author),
                entry.version,
                date
            )
        )
    }

    val badges = ArrayList<Pair<String, Ui.Badge>>()
    if (builtin)
        badges.add(stringResource(R.string.title_replaces_builtin) to Ui.Badge.WARNING)
    if (overlaps.isNotEmpty())
        badges.add(
            pluralStringResource(R.plurals.title_overlaps, overlaps.size, overlaps.size) to
                    Ui.Badge.WARNING
        )
    if (state == DownloadState.UPDATE && installedHook != null)
        badges.add(
            stringResource(
                R.string.title_version_change,
                installedHook.version,
                entry.version
            ) to Ui.Badge.NEUTRAL
        )

    val hasDescription = !entry.description.isNullOrEmpty()
    // Screen readers tell which definition the buttons are for
    val removeDescription = stringResource(
        R.string.title_described,
        stringResource(R.string.title_remove),
        entry.name
    )
    val installDescription = stringResource(
        R.string.title_described,
        stringResource(R.string.title_install),
        entry.name
    )
    val updateDescription = stringResource(
        R.string.title_described,
        stringResource(R.string.title_update),
        entry.name
    )
    PanelRow(first, last, lastOfCard = isLast, onClick = onOpen) {
        Column(Modifier.padding(start = 12.dp, top = 10.dp, end = 8.dp, bottom = 4.dp)) {
            Text(
                text = entry.name,
                style = MaterialTheme.typography.bodyMedium.copy(fontFamily = Mono),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = meta,
                modifier = Modifier.padding(top = 2.dp),
                style = secondaryText(),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            // Shows all of it, also when a tap on the row opens the editor
            if (hasDescription)
                Text(
                    text = entry.description.trim(),
                    modifier = Modifier.fillMaxWidth().clickable(onClick = onExpand).padding(top = 6.dp),
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        // The descriptions are in English in every language
                        textDirection = TextDirection.Content
                    ),
                    maxLines = if (expanded) Int.MAX_VALUE else 2,
                    overflow = TextOverflow.Ellipsis
                )

            // The badges and the actions share a line; the badges wrap to the next line instead of being
            // cut off, and their row stays, also without badges, to keep the actions at the end
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 2.dp)
                    .heightIn(min = 40.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FlowRow(
                    modifier = Modifier.weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    badges.forEach { (text, style) -> DownloadBadge(text, style) }
                }

                val canChange = Data.canChangeHooks()
                // Installed definitions can be removed, also when there is an update
                if (state != DownloadState.AVAILABLE)
                    TextButton(
                        onClick = onRemove,
                        enabled = canChange,
                        modifier = Modifier
                            .padding(start = 6.dp)
                            .semantics { contentDescription = removeDescription }
                    ) {
                        Text(stringResource(R.string.title_remove))
                    }
                if (state == DownloadState.INSTALLED)
                    InstalledLabel()
                if (state == DownloadState.AVAILABLE)
                    FilledTonalButton(
                        onClick = onInstall,
                        enabled = canChange,
                        modifier = Modifier.semantics {
                            contentDescription = installDescription
                        }
                    ) {
                        Text(stringResource(R.string.title_install))
                    }
                if (state == DownloadState.UPDATE)
                    Button(
                        onClick = onInstall,
                        enabled = canChange,
                        modifier = Modifier.semantics {
                            contentDescription = updateDescription
                        }
                    ) {
                        Text(stringResource(R.string.title_update))
                    }
            }
        }
    }
}

@Composable
private fun InstalledLabel() {
    Surface(
        color = themeColor(R.attr.colorSuccessContainer),
        contentColor = themeColor(R.attr.colorOnSuccessContainer),
        shape = CircleShape
    ) {
        Row(
            Modifier
                .heightIn(min = 28.dp)
                .padding(start = 8.dp, end = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                painterResource(R.drawable.ic_check),
                contentDescription = null,
                modifier = Modifier.size(15.dp),
                tint = themeColor(R.attr.colorOnSuccessContainer)
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = stringResource(R.string.title_installed),
                style = MaterialTheme.typography.titleMedium.copy(
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
            )
        }
    }
}

@Composable
private fun DownloadBadge(text: String, style: Ui.Badge) {
    Surface(
        color = themeColor(style.background),
        contentColor = themeColor(style.text),
        shape = RoundedCornerShape(6.dp)
    ) {
        Text(
            text = text,
            modifier = Modifier.padding(start = 7.dp, top = 2.dp, end = 7.dp, bottom = 2.dp),
            style = MaterialTheme.typography.labelSmall.copy(
                fontSize = 11.sp,
                fontFamily = Mono,
                fontWeight = FontWeight.Normal
            )
        )
    }
}

@Composable
internal fun InstallDialog(
    request: InstallRequest,
    onDismiss: () -> Unit,
    onInstall: (Boolean) -> Unit
) {
    val context = LocalContext.current
    var restrict by remember(request) { mutableStateOf(true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(R.string.title_install_name, request.entry.name)
            )
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (request.message.isNotEmpty())
                    Text(
                        text = request.message,
                        modifier = Modifier.padding(bottom = 8.dp),
                        style = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    )
                Row(
                    Modifier
                        .fillMaxWidth()
                        .toggleable(
                            value = restrict,
                            role = Role.Checkbox,
                            onValueChange = { restrict = it }
                        ),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = restrict,
                        onCheckedChange = null,
                        modifier = Modifier.offset(x = (-8).dp)
                    )
                    Text(
                        text = stringResource(
                            R.string.title_install_restrict,
                            Groups.getTitle(context, request.entry.group)
                        ),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium
                    )
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onInstall(restrict) }) {
                Text(stringResource(R.string.title_install))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(android.R.string.cancel))
            }
        }
    )
}
