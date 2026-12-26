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

import androidx.annotation.DrawableRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// What the rows of the lists have in common: the blocks and panels they are in, and their icons, badges and switches

// The corners of a block of rows: rounded at the top of the first row and at the bottom of the last one
internal fun blockShape(first: Boolean, last: Boolean) = RoundedCornerShape(
    topStart = if (first) 20.dp else 0.dp,
    topEnd = if (first) 20.dp else 0.dp,
    bottomStart = if (last) 20.dp else 0.dp,
    bottomEnd = if (last) 20.dp else 0.dp
)

// The corners of a panel of rows inside a block or a card, like the hooks of a group
internal fun panelShape(first: Boolean, last: Boolean) = RoundedCornerShape(
    topStart = if (first) 14.dp else 0.dp,
    topEnd = if (first) 14.dp else 0.dp,
    bottomStart = if (last) 14.dp else 0.dp,
    bottomEnd = if (last) 14.dp else 0.dp
)

// The hairline between the rows of a block, a shade of the background of its rows, which differs by section
@Composable
internal fun blockDividerColor(background: Color): Color =
    lerp(background, MaterialTheme.colorScheme.onSurface, 0.08f)

// The hairline between the rows of a panel, whose rows are on the surface
@Composable
internal fun panelDividerColor(): Color = blockDividerColor(MaterialTheme.colorScheme.surface)

// The round icon of a group of hooks, or of what looks like one
@Composable
internal fun GroupIcon(
    @DrawableRes icon: Int,
    background: Color,
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 36.dp
) {
    Box(
        modifier
            .size(size)
            .background(background, CircleShape),
        contentAlignment = Alignment.Center
    ) {
        Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(size / 2), tint = tint)
    }
}

// The arrow of a row which shows more below it
@Composable
internal fun ExpandArrow(open: Boolean, modifier: Modifier = Modifier, tint: Color = MaterialTheme.colorScheme.outline) {
    val rotation by animateFloatAsState(
        targetValue = if (open) 180f else 0f,
        animationSpec = tween(durationMillis = 200),
        label = "expand"
    )
    Icon(
        painterResource(R.drawable.ic_expand),
        contentDescription = null,
        modifier = modifier
            .size(20.dp)
            .rotate(rotation),
        tint = tint
    )
}

// What the end of a row which opens something shows
@Composable
internal fun RowChevron(modifier: Modifier = Modifier) {
    Icon(
        painterResource(R.drawable.ic_chevron_right),
        contentDescription = null,
        modifier = modifier.size(18.dp),
        tint = MaterialTheme.colorScheme.outline
    )
}

// The row of a group of definitions, whose definitions show below it when it is open
@Composable
internal fun CollapsibleRow(
    @DrawableRes icon: Int,
    title: String,
    meta: String,
    open: Boolean,
    modifier: Modifier = Modifier,
    badge: @Composable () -> Unit = {}
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = 58.dp)
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        GroupIcon(
            icon,
            background = if (open) scheme.secondaryContainer else scheme.surfaceContainerHigh,
            tint = if (open) scheme.onSecondaryContainer else scheme.onSurfaceVariant
        )
        Column(
            Modifier
                .weight(1f)
                .padding(start = 12.dp)
        ) {
            Text(
                title,
                style = MaterialTheme.typography.titleMedium.copy(color = scheme.onSurface),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                meta,
                Modifier.padding(top = 2.dp),
                style = secondaryText(),
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }
        badge()
        ExpandArrow(open, Modifier.padding(start = 8.dp), if (open) scheme.primary else scheme.outline)
    }
}

// A definition of an open group: a row of the panel inside the card, which the last row of the card closes
@Composable
internal fun PanelRow(
    first: Boolean,
    last: Boolean,
    lastOfCard: Boolean = last,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Box(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(blockShape(first = false, last = lastOfCard))
            .background(MaterialTheme.colorScheme.surfaceContainerLowest)
            .then(if (onClick == null) Modifier else Modifier.clickable(onClick = onClick))
            .padding(start = 10.dp, end = 10.dp, bottom = if (last) 10.dp else 0.dp)
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .clip(panelShape(first, last))
                .background(MaterialTheme.colorScheme.surface)
        ) {
            if (!first)
                HorizontalDivider(
                    modifier = Modifier.padding(horizontal = 12.dp),
                    thickness = 1.dp,
                    color = panelDividerColor()
                )
            content()
        }
    }
}

// A round label of an app, like that it is a system app, of the shape of the pills beside it; codes, like its uid, in
// the monospace font
@Composable
internal fun AppBadge(text: String, description: String? = null, code: Boolean = false) {
    Box(Modifier.padding(end = 6.dp)) {
        Text(
            text,
            Modifier
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .then(
                    if (description == null) Modifier
                    else Modifier.clearAndSetSemantics { contentDescription = description }
                )
                .padding(horizontal = 10.dp, vertical = 5.dp),
            style = MaterialTheme.typography.labelMedium.copy(
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontFamily = if (code) Mono else null
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

// A switch of a group or a hook: part of a group shows the icon of a partial state on a track of its own. In a row which
// toggles as a whole it has no description and no action, else screen readers get the row and the switch; it keeps the room
@Composable
internal fun AppSwitch(
    checked: Boolean,
    partial: Boolean,
    modifier: Modifier = Modifier,
    description: String? = null,
    enabled: Boolean = true,
    onCheckedChange: ((Boolean) -> Unit)? = null
) {
    val primary = MaterialTheme.colorScheme.primary
    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier
            .then(if (onCheckedChange == null) Modifier.minimumInteractiveComponentSize() else Modifier)
            .then(if (description == null) Modifier else Modifier.semantics { contentDescription = description }),
        thumbContent = if (partial) {
            {
                Icon(
                    painterResource(R.drawable.ic_partial),
                    contentDescription = null,
                    modifier = Modifier.size(SwitchDefaults.IconSize)
                )
            }
        } else null,
        enabled = enabled,
        colors = SwitchDefaults.colors(
            checkedTrackColor = if (partial) primary.copy(alpha = 0x80 / 255f) else primary,
            // The default is as light or dark as the thumb it is on in most palettes
            checkedIconColor = primary
        )
    )
}

// Whether all, some or none of something is restricted, for a row which toggles it
internal fun toggleState(checked: Boolean, partial: Boolean): ToggleableState = when {
    partial -> ToggleableState.Indeterminate
    else -> ToggleableState(checked)
}
