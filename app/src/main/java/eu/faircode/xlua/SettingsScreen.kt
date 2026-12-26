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
import android.graphics.Canvas
import android.icu.text.DateFormatSymbols
import android.text.format.DateFormat
import android.text.format.DateUtils
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.createBitmap
import java.util.Calendar

@Composable
internal fun SettingsScreen(
    data: SettingsUi,
    bar: NavBarState,
    onRestrictNew: (Boolean) -> Unit,
    onNotifyNew: (Boolean) -> Unit,
    onCollections: () -> Unit,
    onValues: () -> Unit,
    onBackupOpen: () -> Unit,
    onClear: () -> Unit,
    onLink: (String) -> Unit,
    onLicense: () -> Unit,
    onReport: () -> Unit,
    onLanguage: () -> Unit,
    onTheme: (String) -> Unit,
    onPalette: (String) -> Unit,
    onIcon: (Int) -> Unit,
    onBlack: (Boolean) -> Unit
) {
    val largeText = LocalDensity.current.fontScale > 1.3f
    val navSpace = rememberNavSpace()
    val scroll = rememberScrollState()

    // The header scrolls away; the compact bar fades in over the last part of it, see SettingsCompactBar
    var headerHeight by remember { mutableIntStateOf(0) }
    val compactAlpha by remember {
        derivedStateOf { compactHeaderAlpha(scroll.value, headerHeight) }
    }

    val status = data.statusRes?.let { stringResource(it) }
    val compactSubtitle = if (status == null) data.versionText
    else stringResource(R.string.title_pair, status, data.versionText)

    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .nestedScroll(rememberNavBarScroll(bar, scroll))
                .verticalScroll(scroll)
        ) {
            // The title at the height of the title of the Apps tab
            Column(
                Modifier
                    .fillMaxWidth()
                    .graphicsLayer { alpha = 1f - compactAlpha }
                    .onGloballyPositioned { headerHeight = it.size.height }
                    .padding(start = 20.dp, top = 32.dp, end = 20.dp, bottom = 12.dp)
            ) {
                Text(
                    text = stringResource(R.string.nav_settings),
                    modifier = Modifier.semantics { heading() },
                    style = MaterialTheme.typography.headlineMedium.copy(
                        color = MaterialTheme.colorScheme.onSurface
                    )
                )
            }

            Column(Modifier.padding(horizontal = 16.dp)) {
                StatusCard(data, largeText)

                SectionTitle(R.string.section_new_apps)
                SettingsCard {
                    SettingsSwitchRow(
                        title = R.string.title_restrict_new,
                        subtitle = R.string.title_restrict_new_hint,
                        checked = data.restrictNew,
                        enabled = data.loaded,
                        onChange = onRestrictNew
                    )
                    RowDivider()
                    SettingsSwitchRow(
                        title = R.string.title_notify_new,
                        subtitle = R.string.title_notify_new_hint,
                        checked = data.notifyNew,
                        enabled = data.loaded,
                        onChange = onNotifyNew
                    )
                }

                SectionTitle(R.string.section_hooks)
                SettingsCard {
                    SettingsRow(
                        title = R.string.title_collections,
                        subtitle = R.string.title_collections_hint,
                        extra = data.enabledCollections.joinToString(
                            stringResource(R.string.title_list_separator)
                        ),
                        onClick = onCollections,
                        enabled = data.enabledCollections.isNotEmpty()
                    ) { RowChevron() }
                }

                SectionTitle(R.string.section_appearance)
                SettingsCard {
                    SettingsRow(
                        title = R.string.title_language,
                        extra = data.language,
                        onClick = onLanguage
                    ) { RowChevron() }
                    RowDivider()
                    ThemeRow(data.theme, data.loaded, onTheme)
                    RowDivider()
                    PaletteRow(data.palettes, data.palette, onPalette)
                    RowDivider()
                    IconRow(data.iconSelected, onIcon)
                    RowDivider()
                    SettingsSwitchRow(
                        title = R.string.title_black,
                        subtitle = R.string.title_black_hint,
                        checked = data.black,
                        enabled = data.blackEnabled,
                        onChange = onBlack
                    )
                }

                SectionTitle(R.string.section_data)
                WorkingIndicator()
                SettingsCard {
                    SettingsRow(
                        title = R.string.title_values_global,
                        subtitle = R.string.title_values_global_sub,
                        onClick = onValues
                    ) { RowChevron() }
                    RowDivider()
                    SettingsRow(
                        title = R.string.title_backup_restore,
                        subtitle = R.string.title_backup_restore_hint,
                        extra = autoSummary(BackupState.auto),
                        onClick = onBackupOpen
                    ) { RowChevron() }
                    RowDivider()
                    SettingsRow(
                        title = R.string.title_clear_data,
                        subtitle = R.string.title_clear_data_hint,
                        titleColor = MaterialTheme.colorScheme.error,
                        onClick = onClear,
                        enabled = !BackupState.working
                    )
                }

                SectionTitle(R.string.section_about)
                SettingsCard {
                    SettingsRow(
                        title = R.string.title_problem_report,
                        subtitle = R.string.title_problem_report_hint,
                        onClick = onReport
                    ) { RowChevron() }
                    RowDivider()
                    LinkTiles(if (largeText) 1 else 2, onLink)
                    RowDivider()
                    SettingsRow(
                        title = R.string.title_license_row,
                        onClick = onLicense
                    ) { RowChevron() }
                }

                Spacer(Modifier.height(24.dp + navSpace))
            }
        }

        if (compactAlpha > 0.01f)
            SettingsCompactBar(
                title = stringResource(R.string.nav_settings),
                subtitle = compactSubtitle,
                showSubtitle = !largeText,
                alpha = compactAlpha
            )
    }
}

@Composable
private fun StatusCard(data: SettingsUi, largeText: Boolean) {
    val available = data.statusRes == R.string.title_module_active
    val container = if (available)
        MaterialTheme.colorScheme.primaryContainer
    else themeColor(R.attr.colorWarningContainer)
    val content = if (available)
        MaterialTheme.colorScheme.onPrimaryContainer
    else themeColor(R.attr.colorOnWarningContainer)

    SettingsCard {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(44.dp)
                        .background(container, RoundedCornerShape(14.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        painterResource(
                            if (available) R.drawable.ic_shield else R.drawable.ic_shield_off
                        ),
                        contentDescription = null,
                        modifier = Modifier.size(24.dp),
                        tint = content
                    )
                }
                Column(
                    Modifier
                        .weight(1f)
                        .padding(start = 14.dp)
                ) {
                    if (data.statusRes != null)
                        Text(
                            text = stringResource(data.statusRes),
                            style = MaterialTheme.typography.titleMedium.copy(
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        )
                    Text(
                        text = data.versionText,
                        modifier = Modifier.padding(top = 2.dp),
                        style = MaterialTheme.typography.bodySmall.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    )
                }
            }

            if (data.stats.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                val columns = if (largeText) 1 else 2
                data.stats.chunked(columns).forEach { row ->
                    Row(Modifier.fillMaxWidth()) {
                        row.forEach { (key, value) ->
                            StatCell(key, value, Modifier.weight(1f))
                        }
                        if (row.size < columns)
                            Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

@Composable
private fun StatCell(@StringRes key: Int, value: String, modifier: Modifier) {
    Column(
        modifier.padding(top = 4.dp, end = 8.dp, bottom = 4.dp)
    ) {
        Text(
            text = stringResource(key).uppercase(LocalConfiguration.current.locales[0]),
            style = MaterialTheme.typography.labelSmall.copy(
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                letterSpacing = 0.06.em
            )
        )
        Text(
            text = value,
            modifier = Modifier.padding(top = 1.dp),
            style = MaterialTheme.typography.titleSmall.copy(
                color = MaterialTheme.colorScheme.onSurface
            )
        )
    }
}

// The days of the week in the order of the language, as Calendar.DAY_OF_WEEK
@Composable
internal fun weekDays(): List<Int> {
    val first = Calendar.getInstance(LocalConfiguration.current.locales[0]).firstDayOfWeek
    return List(7) { (first - 1 + it) % 7 + 1 }
}

// The names of the days of the week by Calendar.DAY_OF_WEEK, of the width of DateFormatSymbols
@Composable
internal fun dayNames(width: Int): Array<String> =
    DateFormatSymbols.getInstance(LocalConfiguration.current.locales[0])
        .getWeekdays(DateFormatSymbols.STANDALONE, width)

internal fun timeText(context: Context, minutes: Int): String {
    val cal = Calendar.getInstance()
    cal.set(Calendar.HOUR_OF_DAY, minutes / 60)
    cal.set(Calendar.MINUTE, minutes % 60)
    return DateFormat.getTimeFormat(context).format(cal.time)
}

@Composable
private fun autoSummary(auto: AutoUi): String {
    if (!auto.on)
        return stringResource(R.string.title_auto_off)
    // Today by name while its backup is to come, like on the page of the backups
    val days = if (DateUtils.isToday(auto.next)) todayText(LocalContext.current)
    else if (auto.days == 0x7f) stringResource(R.string.title_auto_every_day)
    else {
        val names = dayNames(DateFormatSymbols.ABBREVIATED)
        weekDays().filter { auto.days and (1 shl (it - 1)) != 0 }
            .joinToString(stringResource(R.string.title_list_separator)) { names[it] }
    }
    return stringResource(R.string.title_auto_on, days, timeText(LocalContext.current, auto.time))
}

private class Link(@DrawableRes val icon: Int, @StringRes val title: Int, val url: String)

private val LINKS = listOf(
    Link(R.drawable.ic_github, R.string.title_github, Ui.URL_GITHUB),
    Link(R.drawable.ic_xda, R.string.title_xda, Ui.URL_XDA),
    Link(R.drawable.ic_docs, R.string.title_readme, Ui.URL_README),
    Link(R.drawable.ic_help, R.string.title_faq, Ui.URL_FAQ)
)

// The pages of Doppel, which open in the browser, as tiles, which take less room than a row each
@Composable
private fun LinkTiles(columns: Int, onLink: (String) -> Unit) {
    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        LINKS.chunked(columns).forEach { row ->
            // As high as the highest, when a title takes two lines
            Row(Modifier.height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { link ->
                    Row(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .heightIn(min = 48.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                            .clickable(role = Role.Button) { onLink(link.url) }
                            .padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            painterResource(link.icon),
                            contentDescription = null,
                            modifier = Modifier.size(20.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Text(
                            text = stringResource(link.title),
                            modifier = Modifier.padding(start = 12.dp),
                            style = MaterialTheme.typography.labelLarge.copy(
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        )
                    }
                }
            }
        }
    }
}

private val THEMES = listOf(
    ApplicationEx.THEME_SYSTEM to R.string.title_theme_system,
    ApplicationEx.THEME_LIGHT to R.string.title_theme_light,
    ApplicationEx.THEME_DARK to R.string.title_theme_dark
)

@Composable
private fun ThemeRow(selected: String, enabled: Boolean, onTheme: (String) -> Unit) =
    ChoiceRow(R.string.title_theme, THEMES.map { it.first to stringResource(it.second) }, selected, enabled, onTheme)

@Composable
private fun PaletteRow(
    palettes: List<PaletteOption>,
    selected: String,
    onPalette: (String) -> Unit
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(start = 16.dp, top = 4.dp, end = 12.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringResource(R.string.title_palette),
            modifier = Modifier.padding(end = 12.dp),
            style = MaterialTheme.typography.bodyLarge.copy(
                color = MaterialTheme.colorScheme.onSurface
            )
        )
        Row(
            Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState())
        ) {
            palettes.forEach { option ->
                val title = stringResource(option.title)
                Box(
                    Modifier
                        .size(48.dp)
                        .selectable(
                            selected = option.palette == selected,
                            role = Role.Button,
                            onClick = { onPalette(option.palette) }
                        )
                        .semantics { contentDescription = title },
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        Modifier
                            .size(36.dp)
                            .background(option.container, CircleShape)
                            .padding(8.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            Modifier
                                .fillMaxSize()
                                .background(option.primary, CircleShape),
                            contentAlignment = Alignment.Center
                        ) {
                            if (option.palette == selected)
                                Icon(
                                    painterResource(R.drawable.ic_check),
                                    contentDescription = null,
                                    modifier = Modifier.size(14.dp),
                                    tint = option.onPrimary
                                )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LauncherIcon(@DrawableRes icon: Int, modifier: Modifier = Modifier) {
    val resources = LocalResources.current
    val density = LocalDensity.current
    val size = with(density) { 40.dp.roundToPx() }
    val bitmap = remember(icon, size, resources) {
        createBitmap(size, size).also { bitmap ->
            ResourcesCompat.getDrawable(resources, icon, null)?.let { drawable ->
                drawable.setBounds(0, 0, size, size)
                drawable.draw(Canvas(bitmap))
            }
        }.asImageBitmap()
    }
    Image(bitmap, contentDescription = null, modifier = modifier)
}

@Composable
private fun IconRow(selected: Int, onIcon: (Int) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(start = 16.dp, top = 2.dp, end = 12.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringResource(R.string.title_launcher_icon),
            modifier = Modifier.padding(end = 12.dp),
            style = MaterialTheme.typography.bodyLarge.copy(
                color = MaterialTheme.colorScheme.onSurface
            )
        )
        Row(
            Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState())
        ) {
            LauncherIcons.ICONS.forEachIndexed { index, icon ->
                val title = stringResource(LauncherIcons.TITLES[index])
                Box(
                    Modifier
                        .size(52.dp)
                        .selectable(
                            selected = index == selected,
                            role = Role.Button,
                            onClick = { onIcon(index) }
                        )
                        .semantics { contentDescription = title },
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        Modifier
                            .size(48.dp)
                            .then(
                                if (index == selected)
                                    Modifier.border(
                                        2.5.dp,
                                        MaterialTheme.colorScheme.primary,
                                        CircleShape
                                    )
                                else Modifier
                            )
                            .padding(4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        LauncherIcon(icon, Modifier.fillMaxSize())
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsCompactBar(
    title: String,
    subtitle: String,
    showSubtitle: Boolean,
    alpha: Float
) {
    CompactBar(alpha = alpha) {
        Column(Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge.copy(
                    color = MaterialTheme.colorScheme.onSurface
                ),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (showSubtitle)
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
        }
    }
}
