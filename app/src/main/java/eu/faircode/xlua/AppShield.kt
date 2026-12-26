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
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// How many groups the apps of the legend have, an example
private const val LEGEND_GROUPS = 33

@Composable
internal fun shieldStyle() = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Medium)

// The digits of the language shown, read so the count follows a change of the language
@Composable
internal fun shieldCount(restricted: Int, groups: Int): String =
    String.format(LocalConfiguration.current.locales[0], "%d/%d", restricted, groups)

// A shield in a pill with a word below it. The colors tell about the scope: grey for an app outside it, the primary one for
// an app in it, filled when all groups are restricted, and the warning color for a restricted app outside it, for which
// nothing is applied. ShieldLegend tells the same to the user
@Composable
internal fun Shield(shield: AdapterApp.Shield, word: String, width: Dp, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val warning = themeColor(R.attr.colorOnWarningContainer)
    val (background, foreground, outline) = when (shield) {
        AdapterApp.Shield.OUTSIDE -> Triple(Color.Transparent, scheme.onSurfaceVariant, scheme.outline)
        AdapterApp.Shield.NONE, AdapterApp.Shield.SOME -> Triple(Color.Transparent, scheme.primary, scheme.primary)
        AdapterApp.Shield.ALL ->
            Triple(scheme.secondaryContainer, scheme.onSecondaryContainer, scheme.secondaryContainer)
        AdapterApp.Shield.UNSCOPED -> Triple(themeColor(R.attr.colorWarningContainer), warning, warning)
    }
    Column(
        modifier
            .width(width)
            .heightIn(min = 52.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Box(
            Modifier
                .size(44.dp, 26.dp)
                .clip(CircleShape)
                .background(background)
                .border(1.dp, outline, CircleShape),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painterResource(R.drawable.ic_shield),
                contentDescription = null,
                modifier = Modifier.size(16.dp),
                tint = foreground
            )
        }
        Text(
            word,
            Modifier.padding(top = 3.dp).clearAndSetSemantics {},
            style = shieldStyle().copy(
                color = if (shield == AdapterApp.Shield.ALL) scheme.onSurface else foreground
            ),
            maxLines = 1,
            softWrap = false
        )
    }
}

// What each shield in the list of apps means, drawn like there
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ShieldLegend(width: Dp, onDismiss: () -> Unit) {
    val sheetState = rememberBottomSheetState(SheetValue.Hidden, setOf(SheetValue.Hidden, SheetValue.Expanded))
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(start = 24.dp, end = 24.dp, bottom = 16.dp)
        ) {
            Text(
                stringResource(R.string.title_shields),
                Modifier
                    .padding(bottom = 8.dp)
                    .semantics { heading() },
                style = MaterialTheme.typography.titleLarge
            )
            AdapterApp.Shield.entries.forEach { shield ->
                val (word, text) = when (shield) {
                    AdapterApp.Shield.OUTSIDE ->
                        stringResource(R.string.title_restrict) to R.string.title_shield_outside
                    AdapterApp.Shield.NONE -> shieldCount(0, LEGEND_GROUPS) to R.string.title_shield_none
                    AdapterApp.Shield.SOME -> shieldCount(5, LEGEND_GROUPS) to R.string.title_shield_some
                    AdapterApp.Shield.ALL ->
                        shieldCount(LEGEND_GROUPS, LEGEND_GROUPS) to R.string.title_shield_all
                    AdapterApp.Shield.UNSCOPED ->
                        stringResource(R.string.title_not_in_scope) to R.string.title_not_in_scope_hint
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 64.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Shield(shield, word, width)
                    Text(
                        stringResource(text),
                        Modifier.weight(1f).padding(start = 18.dp),
                        style = MaterialTheme.typography.bodyLarge
                    )
                }
            }
        }
    }
}
