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
import android.content.DialogInterface
import android.content.Intent
import android.graphics.Canvas
import android.icu.util.ULocale
import android.os.Build
import android.os.Bundle
import android.icu.text.DateFormatSymbols
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.createBitmap
import androidx.core.app.LocaleManagerCompat
import androidx.core.os.LocaleListCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.xmlpull.v1.XmlPullParser
import java.text.NumberFormat
import java.util.Calendar
import java.util.Locale
import java.util.TreeSet

private data class SettingsUi(
    val versionText: String = "",
    @StringRes val statusRes: Int? = null,
    val stats: List<Pair<Int, String>> = emptyList(),
    val enabledCollections: List<String> = emptyList(),
    val restrictNew: Boolean = false,
    val notifyNew: Boolean = false,
    val loaded: Boolean = false,
    val language: String = "",
    val theme: String = ApplicationEx.THEME_SYSTEM,
    val palette: String = ApplicationEx.PALETTE_DEFAULT,
    val palettes: List<PaletteOption> = emptyList(),
    val iconSelected: Int = -1,
    val black: Boolean = false,
    val blackEnabled: Boolean = false
)

private data class PaletteOption(
    val palette: String,
    @StringRes val title: Int,
    val container: Color,
    val primary: Color,
    val onPrimary: Color
)

// Module status, global settings, data and information
class FragmentSettings : FragmentBase() {
    companion object {
        private const val TAG = "XLua.Settings"
        private const val ANDROID_NS = "http://schemas.android.com/apk/res/android"
    }

    private var ui by mutableStateOf(SettingsUi())

    private var collections: List<String> = emptyList() // Known collections
    private var enabled: List<String> = emptyList() // Enabled collections
    private var launcherIcon = -1 // The icon of the launcher, see load and LauncherIcons.getEnabled
    private var changes = 0 // The settings tapped, see put

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        val context = requireContext()
        ui = SettingsUi(
            versionText = getString(
                R.string.title_version,
                BuildConfig.VERSION_NAME,
                BuildConfig.VERSION_CODE
            ),
            // A new language recreates the screen, so it is read once here
            language = currentLanguage(languageTags())?.let(::languageName) ?: systemLanguage(),
            palette = ApplicationEx.getPalette(context),
            palettes = buildPalettes(),
            iconSelected = LauncherIcons.getSelected(context, -1),
            black = ApplicationEx.isBlack(context)
        )
        return ComposeView(context).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                // Not below another screen, like the page of backup and restore, which shows it; onResume loads then
                OnWorkDone { if (isResumed) load() }
                DoppelTheme {
                    SettingsScreen(
                        data = ui,
                        onRestrictNew = ::setRestrictNew,
                        onNotifyNew = ::setNotifyNew,
                        onCollections = ::selectCollections,
                        onValues = {
                            startActivity(ActivityValues.getIntent(requireActivity(), null, null))
                        },
                        onBackupOpen = {
                            startActivity(Intent(requireActivity(), ActivityBackup::class.java))
                        },
                        onClear = {
                            track(
                                Ui.areYouSureAfter(
                                    requireActivity(),
                                    getString(R.string.msg_clear_sure),
                                    R.string.title_reset,
                                    5,
                                    ::clear
                                ),
                                Runnable {}
                            )
                        },
                        onLink = { Ui.browse(requireActivity(), it) },
                        onReport = { startActivity(ActivityReport.getIntent(requireActivity())) },
                        onLicense = {
                            track(
                                Ui.getLicenseDialog(requireActivity())
                                    .setPositiveButton(android.R.string.ok, null)
                                    .show(),
                                Runnable {}
                            )
                        },
                        onLanguage = ::selectLanguage,
                        onTheme = ::selectTheme,
                        onPalette = ::selectPalette,
                        onIcon = ::selectIcon,
                        onBlack = ::selectBlack
                    )
                }
            }
        }
    }

    override fun load() {
        val context = requireContext().applicationContext
        // A switch or theme tapped while this loads is stored after it, so what was read is older than what is shown
        val before = changes
        submit {
            try {
                val version = Data.getVersion(context)
                val icon = LauncherIcons.getEnabled(context)
                val hooks = Data.getAllHooks(context, null)
                val known = TreeSet(String.CASE_INSENSITIVE_ORDER)
                for (hook in hooks)
                    known.add(hook.getCollection())
                val enabled = Data.getCollection(context)
                known.addAll(enabled)
                val restrictNew = Data.getSettingBoolean(context, Data.GLOBAL, Data.RESTRICT_NEW_APPS)
                val notifyNew = Data.getSettingBoolean(context, Data.GLOBAL, Data.NOTIFY_NEW_APPS)
                val colors = ApplicationEx.Colors.get(context)

                post {
                    // Restoring a backup or clearing data can change the colors and the theme
                    if (ApplicationEx.sync(context, colors)) {
                        (requireActivity() as ActivityBase).recreateSmoothly()
                        return@post
                    }
                    // Of a restore whose page was closed meanwhile. Not below that page, where a change of the theme
                    // recreates this screen, which resumes it for a moment
                    if (isResumed && !hasDialog())
                        showRestored(requireActivity(), colors.theme)
                            ?.let { track(it, Runnable { BackupState.restored = null }) }

                    val current = (before == changes)
                    this.collections = ArrayList(known)
                    this.enabled = enabled
                    launcherIcon = icon

                    // Digits of the language, like the counts of the Activity tab
                    val nf = NumberFormat.getIntegerInstance()
                    nf.isGroupingUsed = false
                    val stats = listOf(
                        R.string.title_status_service to (if (version < 0) "-" else nf.format(version)),
                        R.string.title_status_hooks to nf.format(hooks.size),
                        R.string.title_collections to nf.format(enabled.size),
                        R.string.title_status_android to getString(
                            R.string.title_android_sdk,
                            Build.VERSION.RELEASE,
                            Build.VERSION.SDK_INT
                        )
                    )

                    // The theme of a chip, the system theme for no or an unknown setting
                    val theme = when (colors.theme) {
                        ApplicationEx.THEME_DARK -> ApplicationEx.THEME_DARK
                        ApplicationEx.THEME_LIGHT -> ApplicationEx.THEME_LIGHT
                        else -> ApplicationEx.THEME_SYSTEM
                    }
                    // Only the dark theme has a black background, also when the system theme is dark;
                    // the screen is recreated when a theme or the system theme changes between light and dark
                    val dark = ApplicationEx.isNight(resources.configuration)

                    ui = ui.copy(
                        statusRes = R.string.title_module_active,
                        stats = stats,
                        enabledCollections = enabled,
                        restrictNew = if (current) restrictNew else ui.restrictNew,
                        notifyNew = if (current) notifyNew else ui.notifyNew,
                        loaded = true,
                        theme = if (current) theme else ui.theme,
                        palette = ApplicationEx.getPalette(context),
                        iconSelected = LauncherIcons.getSelected(context, icon),
                        black = if (current) colors.black else ui.black,
                        blackEnabled = dark
                    )
                }
            } catch (ex: Throwable) {
                // The rest of the tab does not need the service; the message tells why
                post { if (!ui.loaded) ui = ui.copy(statusRes = R.string.msg_no_service) }
                loadError(TAG, ex, true) { }
            }
        }
        // Last, since it asks the app which provides the folder of the backups, which can take its time
        submit { BackupState.loadAuto(context) }
    }

    private fun setRestrictNew(checked: Boolean) {
        ui = ui.copy(restrictNew = checked)
        put(Data.RESTRICT_NEW_APPS, checked.toString())
    }

    private fun setNotifyNew(checked: Boolean) {
        ui = ui.copy(notifyNew = checked)
        put(Data.NOTIFY_NEW_APPS, checked.toString())
    }

    // The languages of locales_config, which Android 13 and later also offer in the settings of the app; no tag is the
    // language of the device
    private fun languageTags(): List<String> {
        val tags = ArrayList<String>()
        val parser = resources.getXml(R.xml.locales_config)
        try {
            while (parser.next() != XmlPullParser.END_DOCUMENT)
                if (parser.eventType == XmlPullParser.START_TAG && parser.name == "locale")
                    parser.getAttributeValue(ANDROID_NS, "name")?.let { tags.add(it) }
        } finally {
            parser.close()
        }
        return tags
    }

    // The language chosen for the app, also in the settings of Android, of the tags; null for the language of the device
    private fun currentLanguage(tags: List<String>): String? {
        val current = AppCompatDelegate.getApplicationLocales()[0] ?: return null
        return tags.firstOrNull { Locale.forLanguageTag(it) == current }
            ?: tags.firstOrNull { Locale.forLanguageTag(it).language == current.language }
    }

    // A language in its own words, so it can be found whichever language is shown; Chinese is named by its script,
    // like simplified Chinese for zh-CN, any other language by itself, like English for en-US
    private fun languageName(tag: String): String {
        val locale = ULocale.addLikelySubtags(ULocale.forLanguageTag(tag))
        val name = if (locale.language == "zh")
            ULocale(locale.language + "_" + locale.script).let { it.getDisplayName(it) }
        else
            locale.getDisplayLanguage(locale)
        return name.replaceFirstChar { it.titlecase(locale.toLocale()) }
    }

    // The system default with the first language of the device, else it reads like the English it often is; from
    // Android 13 the configuration of the system in the app has the language of the app, so it is asked for
    private fun systemLanguage(): String {
        val device = LocaleManagerCompat.getSystemLocales(requireContext())[0] ?: Locale.getDefault()
        return getString(R.string.title_language_system, languageName(device.toLanguageTag()))
    }

    // AppCompat applies the language before Android 13 and keeps it, see AppLocalesMetadataHolderService in the
    // manifest; the screens are recreated in it, like for dark mode
    private fun selectLanguage() {
        val tags = languageTags()
        val current = currentLanguage(tags)
        val names = arrayOf(systemLanguage()) + tags.map(::languageName)
        val checked = if (current == null) 0 else tags.indexOf(current) + 1
        val dialog: AlertDialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.title_language)
            .setSingleChoiceItems(names, checked) { d, which ->
                d.dismiss()
                if (which == checked)
                    return@setSingleChoiceItems
                val locales = if (which == 0)
                    LocaleListCompat.getEmptyLocaleList()
                else
                    LocaleListCompat.forLanguageTags(tags[which - 1])
                val activity = activity
                if (activity is ActivityBase)
                    activity.recreateSmoothly(Runnable { AppCompatDelegate.setApplicationLocales(locales) })
                else
                    AppCompatDelegate.setApplicationLocales(locales)
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
        track(dialog, Runnable {})
    }

    private fun selectTheme(theme: String) {
        if (theme == ui.theme)
            return
        ui = ui.copy(theme = theme)
        val context = requireContext().applicationContext
        put(Data.THEME, theme) {
            val activity = activity
            if (activity is ActivityBase && ApplicationEx.changesNight(activity, theme))
                activity.recreateSmoothly(Runnable { ApplicationEx.setTheme(context, theme) })
            else
                ApplicationEx.setTheme(context, theme)
        }
    }

    // A swatch per color theme in its own colors, of the light or dark theme shown
    private fun buildPalettes(): List<PaletteOption> {
        val context = requireContext()
        return ApplicationEx.PALETTES.mapIndexed { index, palette ->
            val colors = ContextThemeWrapper(context, R.style.Theme_XLua)
            val style = ApplicationEx.getPaletteStyle(palette)
            if (style != 0)
                colors.theme.applyStyle(style, true)
            PaletteOption(
                palette = palette,
                title = ApplicationEx.PALETTE_TITLES[index],
                container = resolveColor(colors, com.google.android.material.R.attr.colorPrimaryContainer),
                primary = resolveColor(colors, androidx.appcompat.R.attr.colorPrimary),
                onPrimary = resolveColor(colors, com.google.android.material.R.attr.colorOnPrimary)
            )
        }
    }

    private fun selectIcon(index: Int) {
        val context = requireContext()
        // Until the icon of the launcher is loaded
        if (launcherIcon < 0 || index == LauncherIcons.getSelected(context, launcherIcon))
            return
        val pending = LauncherIcons.choose(context, index, launcherIcon)
        ui = ui.copy(iconSelected = LauncherIcons.getSelected(context, launcherIcon))
        // Going back to the icon of the launcher changes nothing
        if (pending)
            Ui.message(requireActivity(), getString(R.string.msg_launcher_icon))
    }

    // The default palette is no setting; screens are recreated with the new colors
    private fun selectPalette(palette: String) {
        val context = requireContext().applicationContext
        val value = if (ApplicationEx.PALETTE_DEFAULT == palette) null else palette
        run(TAG, Ui.Task {
            Data.putSetting(context, Data.GLOBAL, Data.PALETTE, value)
            // Remembered also when the screen is gone meanwhile, which then shows the new colors when it is created
            if (ApplicationEx.setPalette(context, value))
                post { (requireActivity() as ActivityBase).recreateSmoothly() }
        })
    }

    // Black instead of dark grey backgrounds in the dark theme, with any palette; off is no setting
    private fun selectBlack(black: Boolean) {
        ui = ui.copy(black = black)
        val context = requireContext().applicationContext
        put(Data.BLACK, if (black) "true" else null) {
            if (ApplicationEx.setBlack(context, black))
                (requireActivity() as ActivityBase).recreateSmoothly()
        }
    }

    private fun put(name: String, value: String?, stored: (() -> Unit)? = null) {
        val context = requireContext().applicationContext
        // A load which runs shows what it read before this, see load
        changes++
        run(TAG, Ui.Task {
            try {
                Data.putSetting(context, Data.GLOBAL, name, value)
            } catch (ex: Throwable) {
                // Else the switch or chip shows the change which was not stored
                post { load() }
                throw ex
            }
            if (stored != null)
                post { stored() }
        })
    }

    // Hooks of disabled collections are not offered and not applied
    private fun selectCollections() {
        if (collections.isEmpty())
            return
        val names = collections.toTypedArray()
        val checked = BooleanArray(names.size) { names[it] in enabled }
        // At least one collection, because no setting is the default collection
        val dialog: AlertDialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.title_collections)
            .setMultiChoiceItems(names, checked) { d, which, isChecked ->
                checked[which] = isChecked
                (d as AlertDialog).getButton(DialogInterface.BUTTON_POSITIVE).isEnabled = checked.any { it }
            }
            .setPositiveButton(android.R.string.ok) { _, _ ->
                val selected = names.filterIndexed { index, _ -> checked[index] }
                val context = requireContext().applicationContext
                run(TAG, Ui.Task {
                    Data.putCollection(context, selected)
                    post { load() }
                })
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
        dialog.getButton(DialogInterface.BUTTON_POSITIVE).isEnabled = checked.any { it }
        track(dialog, Runnable {})
    }

    // Restrictions and settings of the current user; custom definitions are kept
    private fun clear() {
        val activity = requireActivity()
        BackupState.work(activity, TAG, Ui.Task {
            Data.clearData(activity)
            Ui.message(activity, activity.getString(R.string.msg_cleared))
        })
    }
}

@Composable
private fun SettingsScreen(
    data: SettingsUi,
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

@Composable
internal fun SectionTitle(@StringRes title: Int) {
    SectionLabel(stringResource(title), Modifier.padding(start = 4.dp, top = 20.dp, bottom = 6.dp))
}

@Composable
internal fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        content = content
    )
}

@Composable
internal fun ColumnScope.RowDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 14.dp),
        thickness = 1.dp,
        color = MaterialTheme.colorScheme.outlineVariant
    )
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

// A row which is not available, dimmed to the 38% of Material 3 for disabled content
internal fun Modifier.dimmed(enabled: Boolean): Modifier =
    if (enabled) this else graphicsLayer { alpha = 0.38f }

@Composable
internal fun SettingsRow(
    @StringRes title: Int,
    onClick: () -> Unit,
    @StringRes subtitle: Int? = null,
    extra: String? = null,
    titleColor: Color? = null,
    enabled: Boolean = true,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        Modifier
            .fillMaxWidth()
            .dimmed(enabled)
            .heightIn(min = 56.dp)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(start = 16.dp, top = 8.dp, end = 12.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = stringResource(title),
                style = MaterialTheme.typography.bodyLarge.copy(
                    color = titleColor ?: MaterialTheme.colorScheme.onSurface
                )
            )
            if (subtitle != null)
                Text(
                    text = stringResource(subtitle),
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
            if (!extra.isNullOrEmpty())
                Text(
                    text = extra,
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
        }
        if (trailing != null) {
            Spacer(Modifier.width(12.dp))
            trailing()
        }
    }
}

@Composable
internal fun SettingsSwitchRow(
    @StringRes title: Int,
    @StringRes subtitle: Int,
    checked: Boolean,
    enabled: Boolean,
    onChange: (Boolean) -> Unit
) {
    // The row toggles, so screen readers get the switch with its title
    Row(
        Modifier
            .fillMaxWidth()
            .dimmed(enabled)
            .heightIn(min = 56.dp)
            .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onChange)
            .padding(start = 16.dp, top = 8.dp, end = 12.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                text = stringResource(title),
                style = MaterialTheme.typography.bodyLarge.copy(
                    color = MaterialTheme.colorScheme.onSurface
                )
            )
            Text(
                text = stringResource(subtitle),
                style = MaterialTheme.typography.bodySmall.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )
        }
        Switch(checked = checked, onCheckedChange = null, enabled = enabled)
    }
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

// What the end of a row which opens something shows
@Composable
internal fun RowChevron() {
    Icon(
        painterResource(R.drawable.ic_chevron_right),
        contentDescription = null,
        modifier = Modifier.size(18.dp),
        tint = MaterialTheme.colorScheme.outline
    )
}

private val THEMES = listOf(
    ApplicationEx.THEME_SYSTEM to R.string.title_theme_system,
    ApplicationEx.THEME_LIGHT to R.string.title_theme_light,
    ApplicationEx.THEME_DARK to R.string.title_theme_dark
)

@Composable
private fun ThemeRow(selected: String, enabled: Boolean, onTheme: (String) -> Unit) =
    ChoiceRow(R.string.title_theme, THEMES.map { it.first to stringResource(it.second) }, selected, enabled, onTheme)

// A title and a chip for each choice, of which one is selected
@Composable
internal fun <T> ChoiceRow(
    @StringRes title: Int,
    choices: List<Pair<T, String>>,
    selected: T,
    enabled: Boolean,
    onSelect: (T) -> Unit,
    // As wide as other choices beside their title, like the days, from the end, else after the title
    width: Dp? = null
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(start = 16.dp, top = 8.dp, end = 12.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringResource(title),
            modifier = Modifier.padding(end = 12.dp),
            style = MaterialTheme.typography.bodyLarge.copy(
                color = MaterialTheme.colorScheme.onSurface
            )
        )
        Row(
            Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = if (width == null) Arrangement.Start else Arrangement.End
        ) {
            Row(
                if (width == null) Modifier else Modifier.widthIn(min = width),
                horizontalArrangement = if (width == null) Arrangement.spacedBy(8.dp) else Arrangement.SpaceBetween
            ) {
                choices.forEach { (choice, label) ->
                    FilterChip(
                        selected = selected == choice,
                        onClick = { onSelect(choice) },
                        enabled = enabled,
                        label = { Text(label) },
                        shape = CircleShape,
                        colors = chipColors(),
                        border = null
                    )
                }
            }
        }
    }
}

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
