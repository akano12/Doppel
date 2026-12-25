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
import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import java.text.NumberFormat

private const val MAX_LINES = 4 // Of a value in an opened row, see ValueSheet for all of it
private const val MAX_CHANGE_LINES = 2
private const val MAX_CHANGES = 5

// A restriction or a failed hook: the kind of data, the app and what it got. Each has the same height, however long its
// values are; a tap opens the details of a restriction below it, and the whole error of a failed hook.
@Composable
internal fun LogRow(
    entry: Entry,
    first: Boolean,
    last: Boolean,
    open: Boolean,
    only: String?,
    onToggle: () -> Unit,
    onShowError: () -> Unit,
    onShowValues: () -> Unit
) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val exception = entry.exception
    val error = exception != null
    val background = if (error) scheme.errorContainer else scheme.surfaceContainerLowest
    val meta = if (error) scheme.onErrorContainer else scheme.onSurfaceVariant
    val action = if (error) null else stringResource(if (open) R.string.title_collapse else R.string.title_expand)
    val expanded = stringResource(if (open) R.string.title_expanded else R.string.title_collapsed)

    Column(
        Modifier
            .fillMaxWidth()
            .clip(blockShape(first, last))
            .background(background)
    ) {
        if (!first)
            HorizontalDivider(
                modifier = Modifier.padding(horizontal = 14.dp),
                thickness = 1.dp,
                color = blockDividerColor(background)
            )

        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClickLabel = action, onClick = if (error) onShowError else onToggle)
                .semantics { if (!error) stateDescription = expanded }
                .heightIn(min = 60.dp)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(38.dp)
                    .background(
                        if (error) lerp(background, scheme.error, 0.15f) else scheme.secondaryContainer,
                        RoundedCornerShape(12.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    painterResource(if (error) R.drawable.ic_error else Groups.getIcon(entry.group)),
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = if (error) meta else scheme.onSecondaryContainer
                )
            }

            Column(
                Modifier
                    .weight(1f)
                    .padding(start = 12.dp)
            ) {
                Row(Modifier.fillMaxWidth()) {
                    Text(
                        text = entry.title(context),
                        modifier = Modifier
                            .weight(1f)
                            .alignByBaseline(),
                        style = MaterialTheme.typography.titleMedium.copy(color = scheme.onSurface),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (entry.time > 0)
                        Text(
                            text = if (error) dayTime(context, entry.time)
                            else DateUtils.formatDateTime(context, entry.time, DateUtils.FORMAT_SHOW_TIME),
                            modifier = Modifier
                                .padding(start = 8.dp)
                                .alignByBaseline(),
                            style = MaterialTheme.typography.bodySmall.copy(color = meta)
                        )
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 3.dp)
                        .heightIn(min = 22.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // The log of one app has its name in the header
                    if (only == null) {
                        AppIcon(entry.app.packageName, entry.app.icon, 16.dp)
                        Text(
                            text = entry.app.getLabel(),
                            modifier = Modifier.atMostHalf(),
                            style = MaterialTheme.typography.bodyMedium.copy(color = scheme.onSurface),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (exception != null) {
                        val message = exception.trim().split("\n", limit = 2)[0]
                        val failed = stringResource(R.string.title_hook_failed, message)
                        Text(
                            text = message,
                            modifier = Modifier
                                .weight(1f)
                                .semantics { contentDescription = failed },
                            style = MaterialTheme.typography.bodySmall.copy(color = meta),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    } else if (entry.hasValues) {
                        ValuePill(entry.summary(), Modifier.weight(1f, fill = false))
                        val others = (entry.changes?.changes?.size ?: 1) - 1
                        if (others > 0)
                            Text(more(others), style = MaterialTheme.typography.bodySmall.copy(color = meta))
                    } else
                        Text(
                            text = shortName(entry.hookName),
                            modifier = Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall.copy(fontFamily = Mono, color = meta),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                }
            }
        }

        if (open && !error)
            Details(
                entry = entry,
                onShowValues = onShowValues,
                onOpenApp = {
                    // The screen of the app with the hook; the log of one app is opened from that screen,
                    // which is shown again instead of another one on top of the log
                    val intent = ActivityApp.getIntent(context, entry.app.packageName, entry.app.uid, entry.hook)
                    if (only != null)
                        intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    context.startActivity(intent)
                }
            )
    }
}

// The values of an opened row and its hook. Of two long texts only what differs, since the hook left the rest as it is.
@Composable
private fun Details(entry: Entry, onShowValues: () -> Unit, onOpenApp: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val density = LocalDensity.current
    val measurer = rememberTextMeasurer()
    val real = stringResource(R.string.title_log_real)
    val fake = stringResource(R.string.title_log_fake)
    val hook = stringResource(R.string.title_log_hook)
    val changes = entry.changes
    val shown = changes?.changes?.take(MAX_CHANGES).orEmpty()
    // The names are a column as wide as the widest one, unless it would leave the values no room
    val style = metaStyle()
    val names = when {
        changes != null -> shown.map { it.label } + hook
        entry.hasValues -> listOf(real, fake, hook)
        else -> listOf(hook)
    }
    val width = with(density) { names.maxOf { measurer.measure(it, style).size.width }.toDp() }.coerceAtMost(104.dp)
    var clipped by remember(entry) { mutableStateOf(false) }
    val onLayout: (TextLayoutResult) -> Unit = { if (it.hasVisualOverflow) clipped = true }

    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, bottom = 12.dp)
            .background(scheme.surface, RoundedCornerShape(14.dp))
            .padding(start = 14.dp, top = 8.dp, end = 14.dp)
    ) {
        if (changes != null) {
            for (change in shown)
                Field(change.label, width) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (change.real.isNotBlank())
                            RealValue(change.real.trim(), MAX_CHANGE_LINES)
                        if (change.fake.isNotBlank())
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (change.real.isNotBlank())
                                    Text(
                                        text = stringResource(R.string.title_value_arrow),
                                        modifier = Modifier
                                            .padding(end = 6.dp)
                                            .clearAndSetSemantics {},
                                        style = style
                                    )
                                ValuePill(change.fake.trim(), maxLines = MAX_CHANGE_LINES)
                            }
                    }
                }
            // Of a text which was cut off this is not known
            if (changes.changes.size > shown.size)
                Text(more(changes.changes.size - shown.size), Modifier.padding(vertical = 4.dp), style = style)
            else if (changes.complete)
                Text(stringResource(R.string.title_log_same), Modifier.padding(vertical = 4.dp), style = style)
        } else if (entry.hasValues) {
            Field(real, width) { RealValue(entry.realValue, MAX_LINES, onLayout) }
            Field(fake, width) { ValuePill(entry.fakeValue, maxLines = MAX_LINES, onLayout = onLayout) }
        }
        Field(hook, width) {
            Text(
                entry.hookName,
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = Mono, color = scheme.onSurface)
            )
        }
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Action(stringResource(R.string.title_sheet_more), onOpenApp)
            if (changes != null || clipped)
                Action(stringResource(R.string.title_log_whole), onShowValues)
        }
    }
}

@Composable
private fun Field(name: String, width: Dp, value: @Composable () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp)
    ) {
        Text(
            name,
            Modifier
                .width(width)
                .alignByBaseline(),
            style = metaStyle()
        )
        Box(
            Modifier
                .weight(1f)
                .padding(start = 10.dp)
                .alignByBaseline()
        ) {
            value()
        }
    }
}

@Composable
private fun Action(text: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, contentPadding = PaddingValues(0.dp)) {
        Text(text, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// All of the real and the fake value, with what differs between them marked
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ValueSheet(entry: Entry, onDismiss: () -> Unit) {
    val context = LocalContext.current
    val scheme = MaterialTheme.colorScheme
    val parts = entry.changes?.parts

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 20.dp, end = 20.dp, bottom = 24.dp)
        ) {
            Text(
                entry.title(context),
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                stringResource(R.string.title_pair, entry.app.getLabel(), entry.hookName),
                Modifier.padding(top = 2.dp),
                style = metaStyle()
            )
            WholeValue(
                stringResource(R.string.title_log_real),
                if (parts == null) AnnotatedString(entry.realValue)
                else marked(parts, SpanStyle(scheme.onErrorContainer, background = scheme.errorContainer)) { it.real }
            )
            WholeValue(
                stringResource(R.string.title_log_fake),
                if (parts == null) AnnotatedString(entry.fakeValue)
                else marked(parts, SpanStyle(scheme.onSecondaryContainer, background = scheme.secondaryContainer)) { it.fake }
            )
        }
    }
}

@Composable
private fun WholeValue(name: String, value: AnnotatedString) {
    SectionLabel(name, Modifier.padding(top = 18.dp, bottom = 6.dp))
    Text(
        value,
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainerLowest, RoundedCornerShape(14.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        style = MaterialTheme.typography.bodySmall.copy(
            fontFamily = Mono,
            color = MaterialTheme.colorScheme.onSurface,
            lineHeight = 1.6.em
        )
    )
}

private fun marked(parts: List<ValueChanges.Part>, style: SpanStyle, text: (ValueChanges.Part) -> String) =
    buildAnnotatedString {
        for (part in parts)
            if (part.changed) withStyle(style) { append(text(part)) } else append(text(part))
    }

@Composable
private fun metaStyle() = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)

// Screen readers do not tell the struck through real value from the fake value on its pill
@Composable
private fun RealValue(value: String, maxLines: Int, onLayout: (TextLayoutResult) -> Unit = {}) {
    val description = stringResource(R.string.title_real_value, value)
    Text(
        text = value,
        modifier = Modifier.semantics { contentDescription = description },
        style = metaStyle().copy(
            fontFamily = Mono,
            textDirection = TextDirection.Content,
            textDecoration = TextDecoration.LineThrough
        ),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        onTextLayout = onLayout
    )
}

@Composable
private fun ValuePill(
    value: String,
    modifier: Modifier = Modifier,
    maxLines: Int = 1,
    onLayout: (TextLayoutResult) -> Unit = {}
) {
    val description = stringResource(R.string.title_fake_value, value)
    Text(
        text = value,
        modifier = modifier
            .semantics { contentDescription = description }
            .background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(10.dp))
            .padding(horizontal = 7.dp, vertical = 1.dp),
        style = MaterialTheme.typography.bodySmall.copy(
            fontFamily = Mono,
            textDirection = TextDirection.Content,
            color = MaterialTheme.colorScheme.onSecondaryContainer
        ),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        onTextLayout = onLayout
    )
}

// A long name leaves the value beside it half of the room, a short one all the rest
private fun Modifier.atMostHalf() = layout { measurable, constraints ->
    val placeable = measurable.measure(constraints.copy(minWidth = 0, maxWidth = constraints.maxWidth / 2))
    layout(placeable.width, placeable.height) { placeable.place(0, 0) }
}

// How many more there are than shown
private fun more(count: Int) = "+" + NumberFormat.getIntegerInstance().format(count)

private fun Entry.title(context: Context): String = group?.let { Groups.getTitle(context, it) } ?: hook

private val Entry.hookName: String get() = hook.substringAfter('.', hook)

private val Entry.hasValues: Boolean get() = oldValue != null || newValue != null

private val Entry.realValue: String get() = shown(oldValue)

private val Entry.fakeValue: String get() = shown(newValue)

// Without the quotes an empty text would show nothing
private fun shown(value: String?) = if (value == null) "null" else value.ifEmpty { "\"\"" }

// What a closed row shows of the fake value: of a long text the first part which the hook replaced, not its beginning,
// which often is as it was
private fun Entry.summary(): String {
    val changes = this.changes?.changes ?: return fakeValue
    val change = changes.firstOrNull { it.fake.isNotBlank() } ?: changes.first()
    return listOf(change.label, change.fake.trim()).filter { it.isNotEmpty() }.joinToString(": ").ifEmpty { fakeValue }
}

// The method without its class, which the details have; what follows a slash can have dots too
internal fun shortName(hook: String): String {
    val method = hook.substringBefore('/')
    return method.substringAfterLast('.') + hook.substring(method.length)
}
