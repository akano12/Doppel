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
import android.graphics.Canvas
import android.icu.util.ULocale
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.icu.text.DateFormatSymbols
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.util.Log
import android.view.ContextThemeWrapper
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.Image
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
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
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.createBitmap
import androidx.core.app.LocaleManagerCompat
import androidx.core.net.toUri
import androidx.core.os.LocaleListCompat
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import kotlinx.coroutines.launch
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
    val blackEnabled: Boolean = false,
    val working: Boolean = false,
    val progress: String? = null, // The app a restore is at, see FragmentSettings.restore
    val fraction: Float = 0f,
    val backupOpen: Boolean = false, // The page of backup and restore is shown
    val auto: AutoUi = AutoUi()
)

// The automatic backup, see AutoBackup
private data class AutoUi(
    val on: Boolean = false,
    val chosen: Boolean = false, // A folder was chosen
    val folder: String? = null, // The name of the folder, null when none or it cannot be read
    val days: Int = 1, // See AutoBackup
    val time: Int = 0, // Minutes of the day
    val keep: Int = 0,
    val last: Long = 0,
    val next: Long = 0,
    val backups: List<AutoBackup.Entry> = emptyList()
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
        private const val STATE_RESTORING = "restoring"
        private const val STATE_BACKUP = "backup"
        private const val ANDROID_NS = "http://schemas.android.com/apk/res/android"

        // What the last restore did, shown by load once the restored colors do not recreate the screen anymore,
        // which would close the dialog
        private var restored: Backup.Result? = null

        // A backup, restore or clear is running: they change what the others read and write, so one at a time;
        // static like the result, the screen can be recreated meanwhile
        @Volatile
        private var working = false

        // The app a restore is at: the number of apps done, of how many, and its label; static like working
        @Volatile
        private var progress: Triple<Int, Int, String>? = null
    }

    private var ui by mutableStateOf(SettingsUi())
    private var hiddenNow by mutableStateOf(false) // Another tab is shown, which gets back then

    private var collections: List<String> = emptyList() // Known collections
    private var enabled: List<String> = emptyList() // Enabled collections
    private var launcherIcon = -1 // The icon of the launcher, see load and LauncherIcons.getEnabled
    private var changes = 0 // The settings tapped, see put
    private var restoring: Uri? = null // The file of a restore which waits for its confirmation, asked again after a recreation

    private val restoreLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let { confirmRestore(it) } }

    private val folderLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri -> uri?.let { setFolder(it) } }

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
            black = ApplicationEx.isBlack(context),
            working = working,
            backupOpen = savedInstanceState?.getBoolean(STATE_BACKUP) == true
        )
        hiddenNow = isHidden
        return ComposeView(context).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                // Outside the pages, so the settings are where they were when the backup page closes
                val scroll = rememberScrollState()
                DoppelTheme {
                    BackCallback(requireActivity().onBackPressedDispatcher, ui.backupOpen && !hiddenNow) {
                        ui = ui.copy(backupOpen = false)
                    }
                    if (ui.backupOpen)
                        BackupScreen(
                            data = ui,
                            onBack = { ui = ui.copy(backupOpen = false) },
                            onRestore = {
                                Ui.pick(requireActivity(), restoreLauncher, Ui.MIME_JSON)
                            },
                            onAuto = { on -> auto { AutoBackup.setOn(it, on) } },
                            onFolder = { Ui.pick(requireActivity(), folderLauncher, null) },
                            onDays = { days -> auto { AutoBackup.setDays(it, days) } },
                            onTime = { time -> auto { AutoBackup.setTime(it, time) } },
                            onKeep = { keep -> auto { AutoBackup.setKeep(it, keep) } },
                            onNow = ::backupNow,
                            onFile = ::confirmRestore,
                            onDelete = ::confirmDelete
                        )
                    else SettingsScreen(
                        data = ui,
                        scroll = scroll,
                        onRestrictNew = ::setRestrictNew,
                        onNotifyNew = ::setNotifyNew,
                        onCollections = ::selectCollections,
                        onValues = {
                            startActivity(ActivityValues.getIntent(requireActivity(), null, null))
                        },
                        onBackupOpen = {
                            ui = ui.copy(backupOpen = true)
                            loadAuto()
                        },
                        onClear = {
                            track(
                                Ui.areYouSure(
                                    requireActivity(),
                                    getString(R.string.msg_clear_sure),
                                    R.string.title_reset,
                                    ::clear
                                ),
                                Runnable {}
                            )
                        },
                        onDocs = { Ui.browse(requireActivity(), Ui.URL_README) },
                        onFaq = { Ui.browse(requireActivity(), Ui.URL_FAQ) },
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

    override fun onViewStateRestored(savedInstanceState: Bundle?) {
        super.onViewStateRestored(savedInstanceState)
        savedInstanceState?.getString(STATE_RESTORING)?.let { confirmRestore(it.toUri()) }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        restoring?.let { outState.putString(STATE_RESTORING, it.toString()) }
        outState.putBoolean(STATE_BACKUP, ui.backupOpen)
    }

    override fun onHiddenChanged(hidden: Boolean) {
        super.onHiddenChanged(hidden)
        hiddenNow = hidden
    }

    override fun load() {
        loadAuto()
        val context = requireContext().applicationContext
        // A switch or theme tapped while this loads is stored after it, so what was read is older than what is shown
        val before = changes
        submit {
            try {
                val version = Data.getVersion(context)
                val available = Data.isAvailable(version)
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
                    // Until it is closed, so also a screen recreated with the dialog open shows it again
                    if (restored != null && !hasDialog() &&
                        !ApplicationEx.changesNight(requireActivity(), colors.theme)
                    )
                        track(showRestored(requireActivity(), restored!!), Runnable { restored = null })

                    showWorking()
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
                        statusRes = if (available) R.string.title_module_active else R.string.msg_no_service,
                        stats = stats,
                        enabledCollections = enabled,
                        restrictNew = if (current) restrictNew else ui.restrictNew,
                        notifyNew = if (current) notifyNew else ui.notifyNew,
                        loaded = true,
                        theme = if (current) theme else ui.theme,
                        palette = ApplicationEx.getPalette(context),
                        iconSelected = LauncherIcons.getSelected(context, icon),
                        black = if (current) colors.black else ui.black,
                        blackEnabled = dark,
                        working = working
                    )
                }
            } catch (ex: Throwable) {
                loadError(TAG, ex)
            }
        }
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

    // The folder can be gone or its permission taken back, which shows as a folder without name and backups
    private fun loadAuto() {
        val context = requireContext().applicationContext
        submit {
            val state = AutoBackup.state(context)
            val folder = state.folder
            val name = folder?.let { AutoBackup.folderName(context, it) }
            val backups = try {
                if (name == null) emptyList() else AutoBackup.backups(context, folder)
            } catch (ex: Throwable) {
                Log.w(TAG, "Backups: $ex")
                emptyList()
            }
            post {
                ui = ui.copy(
                    auto = AutoUi(
                        state.on, folder != null, name, state.days, state.time, state.keep, state.last, state.next,
                        backups
                    )
                )
            }
        }
    }

    // A change of the automatic backup, then shown
    private fun auto(change: (Context) -> Unit) {
        val context = requireContext().applicationContext
        run(TAG, Ui.Task {
            change(context)
            post { loadAuto() }
        })
    }

    // Keeps whether automatic backups are on
    private fun setFolder(folder: Uri) = auto { AutoBackup.setFolder(it, folder, ui.auto.on) }

    private fun confirmDelete(backup: AutoBackup.Entry) {
        val context = requireContext().applicationContext
        track(
            Ui.areYouSure(
                requireActivity(),
                getString(R.string.msg_auto_delete_sure, backupTitle(context, backup)),
                R.string.title_auto_delete
            ) {
                run(TAG, Ui.Task {
                    AutoBackup.delete(context, backup.uri)
                    post { loadAuto() }
                })
            },
            Runnable {}
        )
    }

    private fun backupNow() {
        val activity = requireActivity()
        work(Ui.Task {
            val counts = AutoBackup.run(activity, false)
            Ui.message(
                activity,
                if (counts == null) activity.getString(R.string.msg_auto_unchanged)
                else activity.getString(R.string.msg_backup_done, counts[0], counts[1], counts[2])
            )
            post { loadAuto() }
        })
    }

    // The question has what the file does beyond setting values, so it is read first
    private fun confirmRestore(uri: Uri) {
        val activity = requireActivity()
        run(TAG, Ui.Task {
            // Read once: the restore applies the file which the question was about
            val jroot = Backup.read(activity, uri)
            val preview = Backup.preview(activity, jroot)
            post {
                val question = StringBuilder(getString(R.string.msg_restore_sure))
                if (!preview.replaced.isEmpty())
                    question.append("\n\n")
                        .append(getString(R.string.msg_import_replaces, Ui.bullets(preview.replaced)))
                if (!preview.added.isEmpty())
                    question.append("\n\n")
                        .append(getString(R.string.msg_restore_scripts, Ui.bullets(preview.added)))
                if (preview.android)
                    question.append("\n\n").append(getString(R.string.msg_restore_android))
                restoring = uri
                track(
                    Ui.areYouSure(requireContext(), question, R.string.title_restore) { restore(jroot) },
                    Runnable { restoring = null }
                )
            }
        })
    }

    // shortcut: a screen recreated meanwhile, like rotated, shows the app of the restore when it loads, not each next
    // one, since the restore posts to the screen it started on; upgrade if restores of many apps are often rotated
    private fun restore(jroot: JSONObject) {
        val activity = requireActivity()
        work(Ui.Task {
            Backup.started(activity)
            try {
                restored = Backup.restore(activity, jroot) { done, total, app ->
                    progress = Triple(done, total, app)
                    post { showWorking() }
                }
            } finally {
                progress = null
                Backup.ended(activity)
            }
            post { load() }
        })
    }

    // Run a backup, restore or clear with progress shown, and none other started meanwhile; also not a restore which
    // was confirmed before another work started
    private fun work(task: Ui.Task) {
        if (working)
            return
        working = true
        showWorking()
        run(TAG, Ui.Task {
            try {
                task.run()
            } finally {
                working = false
                post { showWorking() }
            }
        })
    }

    private fun showWorking() {
        val at = progress
        ui = ui.copy(
            working = working,
            progress = at?.let { getString(R.string.title_restoring, it.first + 1, it.second, it.third) },
            fraction = at?.let { it.first.toFloat() / it.second } ?: 0f
        )
    }

    // What a restore did, a line each; the lines without anything to say are left out
    private fun showRestored(context: Context, r: Backup.Result): AlertDialog {
        val lines = ArrayList<String>()
        if (r.version > 0 && r.version != BuildConfig.VERSION_CODE)
            lines.add(context.getString(R.string.title_restore_version, r.version, BuildConfig.VERSION_CODE))
        lines.add(context.resources.getQuantityString(R.plurals.title_restore_settings, r.settings, r.settings))
        lines.add(context.resources.getQuantityString(R.plurals.title_restore_hooks, r.hooks, r.hooks))
        if (r.hooksFailed > 0)
            lines.add(
                context.resources.getQuantityString(
                    R.plurals.title_restore_hooks_failed,
                    r.hooksFailed,
                    r.hooksFailed
                )
            )
        if (r.replaced.isNotEmpty())
            lines.add(context.getString(R.string.title_restore_replaced, names(context, r.replaced)))
        if (r.failed > 0)
            lines.add(context.resources.getQuantityString(R.plurals.title_restore_failed, r.failed, r.failed))
        lines.add(
            context.resources.getQuantityString(
                R.plurals.title_restore_apps,
                r.apps,
                r.apps,
                r.added
            )
        )
        if (r.missing.isNotEmpty())
            lines.add(
                context.resources.getQuantityString(
                    R.plurals.title_restore_missing,
                    r.missing.size,
                    r.missing.size,
                    names(context, r.missing)
                )
            )
        if (r.renamed > 0)
            lines.add(context.resources.getQuantityString(R.plurals.title_restore_renamed, r.renamed, r.renamed))
        if (r.removed > 0)
            lines.add(context.resources.getQuantityString(R.plurals.title_restore_removed, r.removed, r.removed))
        if (r.completed > 0)
            lines.add(context.resources.getQuantityString(R.plurals.title_restore_completed, r.completed, r.completed))
        if (r.partial > 0)
            lines.add(context.resources.getQuantityString(R.plurals.title_restore_partial, r.partial, r.partial))
        if (r.stopped.isNotEmpty())
            lines.add(context.getString(R.string.title_restore_stopped, names(context, r.stopped)))
        if (r.reboot.isNotEmpty())
            lines.add(context.getString(R.string.title_restore_reboot, names(context, r.reboot)))

        return MaterialAlertDialogBuilder(context)
            .setTitle(R.string.title_restore_done)
            .setMessage(lines.joinToString("\n\n"))
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    // At most a few names, which can be many, like the apps of another device
    private fun names(context: Context, names: List<String>): String {
        val max = 5
        val separator = context.getString(R.string.title_list_separator)
        val shown = names.take(max).joinToString(separator)
        return if (names.size > max) shown + separator + "…" else shown
    }

    // Restrictions and settings of the current user; custom definitions are kept
    private fun clear() {
        val activity = requireActivity()
        work(Ui.Task {
            Data.clearData(activity)
            Ui.message(activity, activity.getString(R.string.msg_cleared))
            post { load() }
        })
    }
}

@Composable
private fun SettingsScreen(
    data: SettingsUi,
    scroll: ScrollState,
    onRestrictNew: (Boolean) -> Unit,
    onNotifyNew: (Boolean) -> Unit,
    onCollections: () -> Unit,
    onValues: () -> Unit,
    onBackupOpen: () -> Unit,
    onClear: () -> Unit,
    onDocs: () -> Unit,
    onFaq: () -> Unit,
    onLicense: () -> Unit,
    onLanguage: () -> Unit,
    onTheme: (String) -> Unit,
    onPalette: (String) -> Unit,
    onIcon: (Int) -> Unit,
    onBlack: (Boolean) -> Unit
) {
    val largeText = LocalDensity.current.fontScale > 1.3f
    val navSpace = rememberNavSpace()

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
                WorkingIndicator(data)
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
                        extra = autoSummary(data.auto),
                        onClick = onBackupOpen
                    ) { RowChevron() }
                    RowDivider()
                    SettingsRow(
                        title = R.string.title_clear_data,
                        subtitle = R.string.title_clear_data_hint,
                        titleColor = MaterialTheme.colorScheme.error,
                        onClick = onClear,
                        enabled = !data.working
                    )
                }

                SectionTitle(R.string.section_about)
                SettingsCard {
                    SettingsRow(
                        title = R.string.title_readme,
                        onClick = onDocs
                    ) { RowChevron(R.drawable.ic_open) }
                    RowDivider()
                    SettingsRow(
                        title = R.string.title_faq,
                        onClick = onFaq
                    ) { RowChevron(R.drawable.ic_open) }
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
private fun SectionTitle(@StringRes title: Int) {
    SectionLabel(stringResource(title), Modifier.padding(start = 4.dp, top = 20.dp, bottom = 6.dp))
}

@Composable
private fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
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
private fun ColumnScope.RowDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = 14.dp),
        thickness = 1.dp,
        color = MaterialTheme.colorScheme.outlineVariant
    )
}

// A backup, restore or clear which runs, with the app a restore is at
@Composable
private fun WorkingIndicator(data: SettingsUi) {
    if (data.working && data.progress != null) {
        LinearProgressIndicator(
            progress = { data.fraction },
            modifier = Modifier
                .fillMaxWidth()
                .semantics { contentDescription = data.progress }
        )
        Text(
            text = data.progress,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            style = MaterialTheme.typography.bodySmall.copy(
                color = MaterialTheme.colorScheme.onSurfaceVariant
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    } else if (data.working) {
        val workingLabel = stringResource(R.string.title_working)
        LinearProgressIndicator(
            modifier = Modifier
                .fillMaxWidth()
                .semantics { contentDescription = workingLabel }
        )
    }
}

// The days of the week in the order of the language, as Calendar.DAY_OF_WEEK
@Composable
private fun weekDays(): List<Int> {
    val first = Calendar.getInstance(LocalConfiguration.current.locales[0]).firstDayOfWeek
    return List(7) { (first - 1 + it) % 7 + 1 }
}

// The names of the days of the week by Calendar.DAY_OF_WEEK, of the width of DateFormatSymbols
@Composable
private fun dayNames(width: Int): Array<String> =
    DateFormatSymbols.getInstance(LocalConfiguration.current.locales[0])
        .getWeekdays(DateFormatSymbols.STANDALONE, width)

private fun timeText(context: Context, minutes: Int): String {
    val cal = Calendar.getInstance()
    cal.set(Calendar.HOUR_OF_DAY, minutes / 60)
    cal.set(Calendar.MINUTE, minutes % 60)
    return DateFormat.getTimeFormat(context).format(cal.time)
}

@Composable
private fun autoSummary(auto: AutoUi): String {
    if (!auto.on)
        return stringResource(R.string.title_auto_off)
    val days = if (auto.days == 0x7f) stringResource(R.string.title_auto_every_day)
    else {
        val names = dayNames(DateFormatSymbols.ABBREVIATED)
        weekDays().filter { auto.days and (1 shl (it - 1)) != 0 }
            .joinToString(stringResource(R.string.title_list_separator)) { names[it] }
    }
    return stringResource(R.string.title_auto_on, days, timeText(LocalContext.current, auto.time))
}

// Backups to a file and from one, and the automatic backup with the backups in its folder
@Composable
private fun BackupScreen(
    data: SettingsUi,
    onBack: () -> Unit,
    onRestore: () -> Unit,
    onAuto: (Boolean) -> Unit,
    onFolder: () -> Unit,
    onDays: (Int) -> Unit,
    onTime: (Int) -> Unit,
    onKeep: (Int) -> Unit,
    onNow: () -> Unit,
    onFile: (Uri) -> Unit,
    onDelete: (AutoBackup.Entry) -> Unit
) {
    val context = LocalContext.current
    val navSpace = rememberNavSpace()
    val auto = data.auto
    val nf = remember { NumberFormat.getIntegerInstance() }
    var timeOpen by remember { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .verticalScroll(rememberScrollState())
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(start = 4.dp, top = 26.dp, end = 8.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    painterResource(R.drawable.ic_arrow_back),
                    contentDescription = stringResource(R.string.title_back)
                )
            }
            Spacer(Modifier.width(8.dp))
            Text(
                text = stringResource(R.string.title_backup_restore),
                modifier = Modifier.semantics { heading() },
                style = MaterialTheme.typography.headlineMedium.copy(
                    color = MaterialTheme.colorScheme.onSurface
                )
            )
        }

        Column(Modifier.padding(horizontal = 16.dp)) {
            WorkingIndicator(data)

            SectionTitle(R.string.section_backup_files)
            SettingsCard {
                SettingsRow(
                    title = R.string.title_auto_folder,
                    subtitle = R.string.title_backup_folder_hint,
                    extra = auto.folder ?: stringResource(
                        if (auto.chosen) R.string.title_auto_folder_missing else R.string.title_backup_folder_none
                    ),
                    onClick = onFolder,
                    enabled = !data.working
                ) { RowChevron() }
                RowDivider()
                // Into the folder, so only with one which can be opened
                SettingsRow(
                    title = R.string.title_auto_now,
                    subtitle = R.string.title_backup_hint,
                    extra = auto.folder?.let { stringResource(R.string.title_backup_into, it) },
                    onClick = onNow,
                    enabled = !data.working && auto.folder != null
                )
                RowDivider()
                SettingsRow(
                    title = R.string.title_restore,
                    subtitle = R.string.title_restore_hint,
                    onClick = onRestore,
                    enabled = !data.working
                ) { RowChevron() }
            }

            SectionTitle(R.string.section_auto_backup)
            SettingsCard {
                SettingsSwitchRow(
                    title = R.string.title_auto_backup,
                    subtitle = R.string.title_auto_backup_hint,
                    checked = auto.on,
                    enabled = auto.folder != null,
                    onChange = onAuto
                )
                if (auto.on) {
                    RowDivider()
                    DaysRow(auto.days, onDays)
                    RowDivider()
                    SettingsRow(
                        title = R.string.title_auto_time,
                        extra = timeText(context, auto.time),
                        onClick = { timeOpen = true }
                    ) { RowChevron() }
                    RowDivider()
                    ChoiceRow(
                        R.string.title_auto_keep,
                        AutoBackup.KEEPS.map {
                            it to if (it == 0) stringResource(R.string.title_auto_keep_all) else nf.format(it)
                        },
                        auto.keep,
                        true,
                        onKeep,
                        width = DAYS_WIDTH
                    )
                    RowDivider()
                    // When the alarm writes the next one
                    Text(
                        text = stringResource(
                            R.string.title_pair,
                            if (auto.last > 0) stringResource(R.string.title_auto_last, Ui.ago(context, auto.last))
                            else stringResource(R.string.title_auto_never),
                            stringResource(
                                R.string.title_auto_next,
                                DateUtils.formatDateTime(
                                    context, auto.next,
                                    DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY or
                                            DateUtils.FORMAT_SHOW_TIME
                                )
                            )
                        ),
                        modifier = Modifier.padding(start = 16.dp, top = 12.dp, end = 12.dp, bottom = 14.dp),
                        style = MaterialTheme.typography.bodySmall.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    )
                }
            }

            if (auto.folder != null) {
                SectionTitle(R.string.section_auto_files)
                SettingsCard {
                    if (auto.backups.isEmpty())
                        Text(
                            text = stringResource(R.string.title_auto_none),
                            modifier = Modifier.padding(16.dp),
                            style = MaterialTheme.typography.bodyMedium.copy(
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        )
                    auto.backups.forEachIndexed { index, backup ->
                        if (index > 0)
                            RowDivider()
                        // By name, so a row which is deleted does not leave its swipe to the next one
                        key(backup.name) {
                            BackupFileRow(backup, !data.working, { onFile(backup.uri) }, { onDelete(backup) })
                        }
                    }
                }
                if (auto.backups.isNotEmpty())
                    Text(
                        text = stringResource(R.string.title_auto_swipe_hint),
                        modifier = Modifier.padding(start = 16.dp, top = 6.dp, end = 16.dp),
                        style = MaterialTheme.typography.bodySmall.copy(
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    )
            }

            Spacer(Modifier.height(24.dp + navSpace))
        }
    }

    if (timeOpen)
        TimeDialog(auto.time, onDismiss = { timeOpen = false }) {
            timeOpen = false
            onTime(it)
        }
}

// The circles of the days, which the choices of Keep line up with
private val DAY_SIZE = 32.dp
private val DAY_GAP = 4.dp
private val DAYS_WIDTH = DAY_SIZE * 7 + DAY_GAP * 6

// A circle for each day of the week, which turns the day on or off; at least one stays on. Beside the title like the
// choices of Keep, and scrolled when they do not fit, like with large text
@Composable
private fun DaysRow(days: Int, onDays: (Int) -> Unit) {
    val narrow = dayNames(DateFormatSymbols.NARROW)
    val wide = dayNames(DateFormatSymbols.WIDE)
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(start = 16.dp, top = 8.dp, end = 12.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = stringResource(R.string.title_auto_days),
            modifier = Modifier.padding(end = 12.dp),
            style = MaterialTheme.typography.bodyLarge.copy(
                color = MaterialTheme.colorScheme.onSurface
            )
        )
        Row(
            Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(DAY_GAP, Alignment.End)
        ) {
            weekDays().forEach { day ->
                val bit = 1 shl (day - 1)
                val on = days and bit != 0
                Box(
                    Modifier
                        .size(DAY_SIZE)
                        .clip(CircleShape)
                        .background(
                            if (on) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.surfaceContainerHigh
                        )
                        .toggleable(value = on, role = Role.Checkbox) {
                            val changed = days xor bit
                            if (changed != 0)
                                onDays(changed)
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = narrow[day],
                        // The letter of a day can be of several, which screen readers read by its name
                        modifier = Modifier.semantics { contentDescription = wide[day] },
                        style = MaterialTheme.typography.labelMedium.copy(
                            color = if (on) MaterialTheme.colorScheme.onPrimary
                            else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimeDialog(minutes: Int, onDismiss: () -> Unit, onTime: (Int) -> Unit) {
    val state = rememberTimePickerState(minutes / 60, minutes % 60, DateFormat.is24HourFormat(LocalContext.current))
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            TextButton(onClick = { onTime(state.hour * 60 + state.minute) }) {
                Text(stringResource(android.R.string.ok))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) }
        },
        text = { TimePicker(state) }
    )
}

// The date of a backup in the folder, else its name
private fun backupTitle(context: Context, backup: AutoBackup.Entry): String =
    if (backup.modified > 0)
        DateUtils.formatDateTime(
            context, backup.modified,
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH
        )
    else backup.name

// A backup in the folder: swiped to the end it is restored, to the start deleted, each after a question, while the row
// goes back; screen readers get both as actions
@Composable
private fun BackupFileRow(backup: AutoBackup.Entry, enabled: Boolean, onRestore: () -> Unit, onDelete: () -> Unit) {
    val context = LocalContext.current
    val state = rememberSwipeToDismissBoxState()
    val scope = rememberCoroutineScope()
    val restore = stringResource(R.string.title_restore)
    val delete = stringResource(R.string.title_auto_delete)
    SwipeToDismissBox(
        state = state,
        backgroundContent = { BackupSwipeBackground(state.dismissDirection) },
        gesturesEnabled = enabled,
        onDismiss = { value ->
            scope.launch { state.reset() }
            if (value == SwipeToDismissBoxValue.StartToEnd) onRestore() else onDelete()
        }
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainerLowest)
                .dimmed(enabled)
                .heightIn(min = 56.dp)
                .semantics {
                    if (enabled)
                        customActions = listOf(
                            CustomAccessibilityAction(restore) { onRestore(); true },
                            CustomAccessibilityAction(delete) { onDelete(); true }
                        )
                }
                .padding(start = 16.dp, top = 8.dp, end = 12.dp, bottom = 8.dp),
            verticalArrangement = Arrangement.Center
        ) {
            Text(
                text = backupTitle(context, backup),
                style = MaterialTheme.typography.bodyLarge.copy(
                    color = MaterialTheme.colorScheme.onSurface
                )
            )
            Text(
                text = stringResource(
                    if (backup.automatic) R.string.title_auto_file_automatic else R.string.title_auto_file_yours
                ),
                style = MaterialTheme.typography.bodySmall.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )
        }
    }
}

// The side of a row which is swiped: restore at its start, delete at its end
@Composable
private fun BackupSwipeBackground(direction: SwipeToDismissBoxValue) {
    if (direction == SwipeToDismissBoxValue.Settled)
        return
    val restore = direction == SwipeToDismissBoxValue.StartToEnd
    val scheme = MaterialTheme.colorScheme
    Box(
        Modifier
            .fillMaxSize()
            .background(if (restore) scheme.primaryContainer else scheme.errorContainer)
            .padding(horizontal = 20.dp),
        contentAlignment = if (restore) Alignment.CenterStart else Alignment.CenterEnd
    ) {
        Icon(
            painterResource(if (restore) R.drawable.ic_history else R.drawable.ic_delete),
            contentDescription = null,
            tint = if (restore) scheme.onPrimaryContainer else scheme.onErrorContainer
        )
    }
}

// A row which is not available, dimmed to the 38% of Material 3 for disabled content
private fun Modifier.dimmed(enabled: Boolean): Modifier =
    if (enabled) this else graphicsLayer { alpha = 0.38f }

@Composable
private fun SettingsRow(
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
private fun SettingsSwitchRow(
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

// What the end of a row which opens something shows: a chevron, or another icon like the one of a link
@Composable
private fun RowChevron(@DrawableRes icon: Int = R.drawable.ic_chevron_right) {
    Icon(
        painterResource(icon),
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
private fun <T> ChoiceRow(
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
