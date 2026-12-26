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

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.absolutePadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.AbsoluteAlignment
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// The title of a section, with how many of its groups are restricted and a button for all of them, above its card. Only the
// title when a search leaves groups out, which the button would change too without showing them
@Composable
internal fun AppSectionHeader(
    section: Int,
    allGroups: List<String>,
    whole: Boolean,
    enabled: Boolean,
    lookup: AssignmentIndex,
    onSection: (List<String>) -> Unit
) {
    val title = stringResource(section)
    if (!whole) {
        SectionLabel(title, Modifier.padding(start = 4.dp, top = 20.dp, end = 4.dp, bottom = 10.dp))
        return
    }
    val restricted = allGroups.count { lookup.of(it).isNotEmpty() }
    val complete = lookup.isComplete(allGroups)
    val button = stringResource(if (complete) R.string.title_section_none else R.string.title_restrict)
    val described = stringResource(
        if (complete) R.string.title_section_none_of else R.string.title_section_all_of,
        title
    )
    // The title has a line of its own with a large font, which breaks it in the middle of a word beside the button
    val largeText = LocalDensity.current.fontScale > 1.3f
    Column(
        Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, top = 20.dp, end = 4.dp, bottom = 6.dp)
    ) {
        if (largeText)
            SectionLabel(title)
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (!largeText)
                SectionLabel(title, Modifier.weight(1f))
            SectionLabel(
                stringResource(R.string.title_of, restricted, allGroups.size),
                if (largeText) Modifier.weight(1f) else Modifier.padding(start = 8.dp),
                heading = false
            )
            OutlinedButton(
                onClick = { onSection(allGroups) },
                modifier = Modifier
                    .padding(start = 8.dp)
                    .semantics { contentDescription = described },
                enabled = enabled,
                contentPadding = PaddingValues(horizontal = 12.dp)
            ) {
                Text(button)
            }
        }
    }
}

// A hook of an open group: a row of the panel of the hooks inside the card, which the last hook of the card closes
@Composable
internal fun HookPanelRow(item: AppItem.Hook, content: @Composable () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(blockShape(first = false, last = item.lastOfCard))
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .padding(start = 14.dp, end = 14.dp, bottom = if (item.last) 12.dp else 0.dp)
    ) {
        Box(
            Modifier
                .fillMaxWidth()
                .clip(panelShape(item.first, item.last))
                .background(MaterialTheme.colorScheme.surface)
                .padding(
                    start = 4.dp,
                    top = if (item.first) 4.dp else 0.dp,
                    end = 4.dp,
                    bottom = if (item.last) 4.dp else 0.dp
                )
        ) {
            content()
        }
    }
}

// The row of a group, a part of the card of its section: the top of the card for the first group, its bottom for the last
// one when it is closed, else the hooks below it close the card
@Composable
internal fun AppGroupRow(
    item: AppItem.Group,
    state: AppState,
    lookup: AssignmentIndex,
    onToggle: (String) -> Unit,
    onGroup: (String) -> Unit,
    onShowErrors: (String) -> Unit,
    onInfo: (GroupInfo) -> Unit
) {
    val group = item.group
    val open = item.open
    if (state.app == null)
        return
    val context = LocalContext.current
    val hooks = state.grouped[group] ?: return
    val title = Groups.getTitle(context, group)
    val description = Groups.getDescription(context, group)
    val assignments = lookup.of(group)
    var used = -1L
    var failed = false
    for (assignment in assignments) {
        if (assignment.restricted)
            used = max(used, assignment.used)
        if (assignment.exception != null)
            failed = true
    }
    val restricted = assignments.isNotEmpty()
    val background = when {
        failed -> MaterialTheme.colorScheme.errorContainer
        restricted -> MaterialTheme.colorScheme.secondaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
    val foreground = when {
        failed -> MaterialTheme.colorScheme.onErrorContainer
        restricted -> MaterialTheme.colorScheme.onSecondaryContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    val metaColor = when {
        failed -> MaterialTheme.colorScheme.error
        restricted && state.outside -> themeColor(R.attr.colorWarning)
        restricted -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    // A restricted group which did not restrict anything yet has nothing to say, the switch tells
    val meta = when {
        assignments.isEmpty() -> stringResource(R.string.title_not_restricted)
        failed -> stringResource(R.string.title_group_error)
        state.outside -> stringResource(R.string.title_nothing_applied)
        assignments.size < hooks.size -> pluralStringResource(
            R.plurals.title_group_partial, hooks.size, assignments.size, hooks.size
        )
        used > 0 -> stringResource(R.string.title_restricted_when, Ui.ago(context, used))
        else -> null
    }
    val describeClick = stringResource(
        if (open) R.string.title_hide_hooks else R.string.title_show_hooks, title
    )
    val rotation by animateFloatAsState(
        targetValue = if (open) 180f else 0f,
        animationSpec = tween(durationMillis = 200),
        label = "expand"
    )
    // The icon is placed again by each scroll: its place is asked when it is tapped, not kept up to date
    var iconPlace by remember(group) { mutableStateOf<LayoutCoordinates?>(null) }
    val groupInfo = if (description == null) null else stringResource(R.string.title_group_info, title)
    val switchDescription = title
    val errorDescription = stringResource(R.string.title_described, stringResource(R.string.title_show_error), title)

    Column(
        Modifier
            .fillMaxWidth()
            .clip(blockShape(item.first, item.last && !open))
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
    ) {
        if (!item.first)
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 64.dp)
                .clickable(onClickLabel = describeClick) { onToggle(group) }
                .padding(start = 10.dp, top = 11.dp, end = 10.dp, bottom = 11.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Tapping the icon shows the whole description in a bubble; a touch target of 48dp around it
            Box(
                Modifier
                    .size(48.dp)
                    .then(
                        if (groupInfo == null) Modifier
                        else Modifier
                            .clickable {
                                iconPlace?.takeIf { it.isAttached }?.let {
                                    onInfo(GroupInfo(title, description ?: "", it.boundsInRoot()))
                                }
                            }
                            .semantics { contentDescription = groupInfo }
                    ),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    Modifier
                        .size(36.dp)
                        .dimmed(!state.outside)
                        .clip(CircleShape)
                        .background(background)
                        .onGloballyPositioned { iconPlace = it },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painterResource(Groups.getIcon(group)),
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                        tint = foreground
                    )
                }
            }

            // Dimmed with its switch, which alone looks much like one which can be turned on; not the arrow, since the hooks
            // can still be shown
            Column(Modifier.weight(1f).padding(start = 8.dp).dimmed(!state.outside)) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (description != null)
                    Text(
                        description,
                        style = MaterialTheme.typography.bodySmall.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        ),
                        // All of it once the group is open
                        maxLines = if (open) Int.MAX_VALUE else 1,
                        overflow = TextOverflow.Ellipsis
                    )
                if (meta != null)
                    Text(
                        meta,
                        Modifier.padding(top = 2.dp),
                        style = MaterialTheme.typography.labelMedium.copy(color = metaColor)
                    )
            }

            // Screen readers tell which group failed
            if (failed)
                IconButton(
                    onClick = { onShowErrors(group) },
                    modifier = Modifier.semantics { contentDescription = errorDescription }
                ) {
                    Icon(
                        painterResource(R.drawable.ic_error),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error
                    )
                }

            Icon(
                painterResource(R.drawable.ic_expand),
                contentDescription = null,
                modifier = Modifier
                    .padding(start = 4.dp, end = 6.dp)
                    .size(20.dp)
                    .rotate(rotation),
                tint = MaterialTheme.colorScheme.outline
            )

            AppSwitch(
                checked = restricted,
                partial = restricted && assignments.size < hooks.size,
                description = switchDescription,
                enabled = !state.outside,
                onCheckedChange = { onGroup(group) }
            )
        }
    }
}

@Composable
internal fun AppHookRow(
    hook: XHook,
    assignment: XAssignment?,
    state: AppState,
    onHook: (XHook, Boolean) -> Unit
) {
    val context = LocalContext.current
    val color = when {
        assignment == null -> MaterialTheme.colorScheme.onSurfaceVariant
        assignment.exception != null -> MaterialTheme.colorScheme.error
        assignment.restricted && assignment.used > 0 -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    // The dot of a hook which is not restricted is fainter than its text
    val dot = if (assignment == null) MaterialTheme.colorScheme.outline else color
    val status = when {
        assignment == null -> stringResource(R.string.title_not_restricted)
        assignment.exception != null -> stringResource(R.string.title_hook_state_failed)
        assignment.restricted && assignment.used > 0 ->
            stringResource(R.string.title_restricted_when, Ui.ago(context, assignment.used))
        else -> stringResource(R.string.title_hook_not_used)
    }
    val highlighted = state.highlight == hook.id
    val glow = remember(hook.id) { Animatable(0f) }
    LaunchedEffect(highlighted) {
        if (highlighted) {
            glow.snapTo(0f)
            glow.animateTo(1f, tween(durationMillis = 500))
            delay(1500)
            glow.animateTo(0f, tween(durationMillis = 500))
        } else
            glow.snapTo(0f)
    }
    Box(
        Modifier
            .fillMaxWidth()
            .background(
                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = glow.value),
                RoundedCornerShape(10.dp)
            )
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .toggleable(value = assignment != null, enabled = !state.outside, role = Role.Switch) { onHook(hook, it) }
                .padding(start = 8.dp, top = 4.dp, end = 4.dp, bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(6.dp)
                    .dimmed(!state.outside)
                    .clip(CircleShape)
                    .background(dot)
            )
            Column(Modifier.weight(1f).padding(start = 10.dp).dimmed(!state.outside)) {
                Text(
                    hook.name,
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFamily = Mono,
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.MiddleEllipsis
                )
                Text(
                    status,
                    style = MaterialTheme.typography.bodySmall.copy(color = color),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            AppSwitch(
                checked = assignment != null,
                partial = false,
                enabled = !state.outside,
                modifier = Modifier
                    .padding(start = 8.dp)
                    .graphicsLayer {
                        scaleX = 0.75f
                        scaleY = 0.75f
                    }
            )
        }
    }
}

// The description of a group in a bubble pointing at its icon: below it, or above it when there is no room below;
// a tap outside it and back close it
@Composable
internal fun InfoBubble(info: GroupInfo, onDismiss: () -> Unit) {
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
    // The part of the window apps can draw in, without the system bars, the display cutouts and the keyboard
    val insets = screenInsets()
    val description = stringResource(R.string.title_described, info.title, info.description)
    // The arrow is placed from the left too, the text of the bubble follows the language
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = AbsoluteAlignment.TopLeft) {
        val frameWidth = with(density) { maxWidth.toPx() }
        val frameHeight = with(density) { maxHeight.toPx() }
        val frameLeft = insets.getLeft(density, layoutDirection).toFloat()
        val frameTop = insets.getTop(density).toFloat()
        val frameRight = frameWidth - insets.getRight(density, layoutDirection)
        val frameBottom = frameHeight - insets.getBottom(density)
        val margin = with(density) { 16.dp.toPx() }
        val maxWidth = with(density) { 320.dp.toPx() }
        val leftInset = with(density) { 8.dp.toPx() }
        val rightInset = with(density) { 8.dp.toPx() }
        val topInset = with(density) { 4.dp.toPx() }
        val bottomInset = with(density) { 10.dp.toPx() }
        val bodyWidth = min(frameRight - frameLeft - 2 * margin, maxWidth)
        var height by remember(info) { mutableIntStateOf(0) }
        val above = height > 0 &&
                info.anchor.bottom + height - topInset > frameBottom - margin &&
                info.anchor.top - height + bottomInset >= frameTop + margin
        val center = info.anchor.left + info.anchor.width / 2
        val x = max(
            frameLeft + margin,
            min(center - with(density) { 29.dp.toPx() }, frameRight - margin - bodyWidth)
        )
        val y = if (above) info.anchor.top - height + bottomInset else info.anchor.bottom - topInset
        val arrow = center - x - with(density) { 9.dp.toPx() }

        Box(
            Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                )
        )
        Column(
            Modifier
                // The place of the icon counts from the left, also in languages written from right to left
                .absoluteOffset { IntOffset((x - leftInset).roundToInt(), y.roundToInt()) }
                .width(with(density) { (leftInset + bodyWidth + rightInset).toDp() })
                .padding(start = with(density) { leftInset.toDp() }, end = with(density) { rightInset.toDp() })
                .graphicsLayer { alpha = if (height > 0) 1f else 0f }
                .onGloballyPositioned { height = it.size.height }
                // Read by screen readers when it opens
                .semantics { paneTitle = description }
        ) {
            Spacer(Modifier.height(with(density) { topInset.toDp() }))
            if (!above)
                BubbleArrow(up = true, offset = with(density) { arrow.toDp() })
            Surface(
                Modifier
                    .width(with(density) { bodyWidth.toDp() })
                    .shadow(3.dp, RoundedCornerShape(14.dp)),
                color = MaterialTheme.colorScheme.surfaceContainerHighest,
                shape = RoundedCornerShape(14.dp)
            ) {
                Column(Modifier.padding(start = 14.dp, top = 12.dp, end = 14.dp, bottom = 12.dp)) {
                    Text(
                        info.title,
                        style = MaterialTheme.typography.titleSmall.copy(
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Bold
                        )
                    )
                    Text(
                        info.description,
                        Modifier.padding(top = 4.dp),
                        style = MaterialTheme.typography.bodyMedium.copy(
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    )
                }
            }
            if (above)
                BubbleArrow(up = false, offset = with(density) { arrow.toDp() })
            Spacer(Modifier.height(with(density) { bottomInset.toDp() }))
        }
    }
}

@Composable
private fun BubbleArrow(up: Boolean, offset: Dp) {
    Box(Modifier.fillMaxWidth(), contentAlignment = AbsoluteAlignment.TopLeft) {
        Image(
            painterResource(R.drawable.bg_bubble_arrow),
            contentDescription = null,
            modifier = Modifier
                .absolutePadding(left = offset)
                .size(18.dp, 9.dp)
                .rotate(if (up) 0f else 180f),
            colorFilter = ColorFilter.tint(MaterialTheme.colorScheme.surfaceContainerHighest)
        )
    }
}
