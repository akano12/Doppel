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

import android.content.DialogInterface
import android.content.Intent
import android.icu.util.ULocale
import android.os.Build
import android.os.Bundle
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.layout.size
import androidx.compose.material3.AlertDialog
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.core.app.LocaleManagerCompat
import androidx.core.os.LocaleListCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.xmlpull.v1.XmlPullParser
import java.text.NumberFormat
import java.util.Locale
import java.util.TreeSet

internal data class SettingsUi(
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

internal data class PaletteOption(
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
        val bar = (requireActivity() as ActivityMain).bar
        return ComposeView(context).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                // Not below another screen, like the page of backup and restore, which shows it; onResume loads then
                OnWorkDone { if (isResumed) load() }
                DoppelTheme {
                    SettingsScreen(
                        data = ui,
                        bar = bar,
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
