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

import android.app.Activity
import android.content.Context
import android.icu.text.DateFormatSymbols
import android.icu.text.RelativeDateTimeFormatter
import android.net.Uri
import android.os.Bundle
import android.text.format.DateFormat
import android.text.format.DateUtils
import android.util.Log
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import java.text.NumberFormat
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import org.json.JSONObject

// The automatic backup, see AutoBackup
internal data class AutoUi(
    val on: Boolean = false,
    val chosen: Boolean = false, // A folder was chosen
    val folder: String? = null, // The name of the folder, null when none or it cannot be read
    val days: Int = 1, // See AutoBackup
    val time: Int = 0, // Minutes of the day
    val keep: Int = 0,
    val last: Long = 0,
    val checked: Long = 0, // When an automatic backup found nothing new, 0 when it wrote the last one
    val next: Long = 0,
    val backups: List<AutoBackup.Entry> = emptyList()
)

// What the page of backup and restore and the Settings tab both show, which outlives them: they can be closed or
// recreated meanwhile
internal object BackupState {
    private const val TAG = "XLua.BackupState"

    // A backup, restore or clear is running: they change what the others read and write, so one at a time
    var working by mutableStateOf(false)
        private set

    // Counts those which ended, see OnWorkDone
    var ended by mutableIntStateOf(0)
        private set

    // The app a restore is at: the number of apps done, of how many, and its label
    var progress by mutableStateOf<Triple<Int, Int, String>?>(null)

    var auto by mutableStateOf(AutoUi())
        private set

    // What the last restore did, until it is seen: shown once the restored colors do not recreate the screen anymore,
    // which would close the dialog, see showRestored
    var restored: Backup.Result? = null

    // Not a restore which was confirmed before another work started
    fun work(activity: Activity, tag: String, task: Ui.Task) {
        if (working)
            return
        working = true
        Ui.submit(Ui.Task {
            try {
                task.run()
            } finally {
                working = false
                ended++
            }
        }) { ex -> Ui.error(activity, tag, ex) }
    }

    // An automatic backup ran: a screen which is open shows it, see OnWorkDone
    fun autoDone() {
        Ui.submit { ended++ }
    }

    // On the background thread. The folder can be gone or its permission taken back, which shows as a folder without
    // name and backups
    fun loadAuto(context: Context) {
        val state = AutoBackup.state(context)
        val folder = state.folder
        val name = folder?.let { AutoBackup.folderName(context, it) }
        val backups = try {
            if (name == null) emptyList() else AutoBackup.backups(context, folder)
        } catch (ex: Throwable) {
            Log.w(TAG, "Backups: $ex")
            emptyList()
        }
        auto = AutoUi(
            state.on, folder != null, name, state.days, state.time, state.keep, state.last, state.checked, state.next,
            backups
        )
    }
}

// A backup, restore or clear ended, also one which another screen started, or this one before it was recreated
@Composable
internal fun OnWorkDone(done: () -> Unit) {
    val current by rememberUpdatedState(done)
    LaunchedEffect(Unit) {
        snapshotFlow { BackupState.ended }.drop(1).collect { current() }
    }
}

// Backup and restore of the settings, custom hooks and restrictions, opened from the Settings tab
class ActivityBackup : ActivityBase() {
    companion object {
        private const val TAG = "XLua.BackupPage"
        private const val STATE_RESTORING = "restoring"
        private const val STATE_DELETING = "deleting"
    }

    // The files of a restore and of a deletion which wait for their confirmation, asked again after a recreation
    private var restoring: Uri? = null
    private var deleting: Uri? = null

    private val restoreLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> uri?.let { confirmRestore(it) } }

    private val folderLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri -> uri?.let { setFolder(it) } }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                // Not in the background; onResume loads then
                OnWorkDone { if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) load() }
                DoppelTheme {
                    BackupScreen(
                        auto = BackupState.auto,
                        working = BackupState.working,
                        onBack = { onBackPressedDispatcher.onBackPressed() },
                        onRestore = { Ui.pick(this@ActivityBackup, restoreLauncher, Ui.MIME_JSON) },
                        onAuto = { on -> auto { AutoBackup.setOn(it, on) } },
                        onFolder = { Ui.pick(this@ActivityBackup, folderLauncher, null) },
                        onDays = { days -> auto { AutoBackup.setDays(it, days) } },
                        onTime = { time -> auto { AutoBackup.setTime(it, time) } },
                        onKeep = { keep -> auto { AutoBackup.setKeep(it, keep) } },
                        onNow = ::backupNow,
                        onFile = ::confirmRestore,
                        onDelete = ::confirmDelete
                    )
                }
            }
        })
        savedInstanceState?.getString(STATE_RESTORING)?.let { confirmRestore(it.toUri()) }
        // Without the list, like in a new process, it is not asked again: nothing was deleted
        savedInstanceState?.getString(STATE_DELETING)?.let { uri ->
            BackupState.auto.backups.firstOrNull { it.uri.toString() == uri }?.let(::confirmDelete)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        restoring?.let { outState.putString(STATE_RESTORING, it.toString()) }
        deleting?.let { outState.putString(STATE_DELETING, it.toString()) }
    }

    override fun onResume() {
        super.onResume()
        load()
    }

    private fun load() {
        val context = applicationContext
        submit { BackupState.loadAuto(context) }
        run(TAG, Ui.Task {
            val colors = ApplicationEx.Colors.get(context)
            postUnlessGone {
                // Restoring a backup can change the colors and the theme
                if (ApplicationEx.sync(context, colors))
                    recreateSmoothly()
                else if (!hasDialog())
                    showRestored(this, colors.theme)?.let { track(it) { BackupState.restored = null } }
            }
        })
    }

    // A change of the automatic backup, then shown
    private fun auto(change: (Context) -> Unit) {
        val context = applicationContext
        run(TAG, Ui.Task {
            change(context)
            BackupState.loadAuto(context)
        })
    }

    // Keeps whether automatic backups are on
    private fun setFolder(folder: Uri) = auto { AutoBackup.setFolder(it, folder, BackupState.auto.on) }

    private fun confirmDelete(backup: AutoBackup.Entry) {
        val context = applicationContext
        deleting = backup.uri
        track(
            Ui.areYouSure(
                this,
                getString(R.string.msg_auto_delete_sure, backupTitle(context, backup)),
                R.string.title_auto_delete
            ) {
                run(TAG, Ui.Task {
                    AutoBackup.delete(context, backup.uri)
                    BackupState.loadAuto(context)
                })
            },
            Runnable { deleting = null }
        )
    }

    private fun backupNow() {
        BackupState.work(this, TAG, Ui.Task {
            val counts = AutoBackup.run(this, false)
            Ui.message(
                this,
                if (counts == null) getString(R.string.msg_auto_unchanged)
                else getString(R.string.msg_backup_done, counts[0], counts[1], counts[2])
            )
        })
    }

    // The question has what the file does beyond setting values, so it is read first
    private fun confirmRestore(uri: Uri) {
        run(TAG, Ui.Task {
            // Read once: the restore applies the file which the question was about
            val jroot = Backup.read(this, uri)
            val preview = Backup.preview(this, jroot)
            val time = AutoBackup.timeOf(this, uri)
            postUnlessGone {
                // What matters most first: the lists below it can be longer than the screen
                val question = StringBuilder(getString(R.string.msg_restore_sure)).append("\n")
                if (time > 0)
                    question.append("\n").append(getString(R.string.title_restore_made, backupTime(this, time)))
                if (preview.version > 0)
                    question.append("\n")
                        .append(getString(R.string.title_restore_version, preview.version, BuildConfig.VERSION_CODE))
                question.append("\n").append(
                    resources.getQuantityString(R.plurals.title_restore_restricts, preview.apps, preview.apps)
                )
                if (preview.android)
                    question.append("\n\n").append(getString(R.string.msg_restore_android))
                if (!preview.replaced.isEmpty())
                    question.append("\n\n")
                        .append(getString(R.string.msg_import_replaces, Ui.bullets(preview.replaced)))
                if (!preview.existing.isEmpty())
                    question.append("\n\n")
                        .append(getString(R.string.msg_import_existing, Ui.bullets(preview.existing)))
                if (!preview.added.isEmpty())
                    question.append("\n\n")
                        .append(getString(R.string.msg_restore_scripts, Ui.bullets(preview.added)))
                restoring = uri
                track(
                    Ui.areYouSure(this, question, R.string.title_restore) { restore(jroot) },
                    Runnable { restoring = null }
                )
            }
        })
    }

    private fun restore(jroot: JSONObject) {
        BackupState.work(this, TAG, Ui.Task {
            // After an automatic backup which runs now, which would have a part of what is restored; one which starts
            // meanwhile waits, see AutoBackupReceiver
            synchronized(AutoBackup) {
                Backup.started(this)
                try {
                    BackupState.restored = Backup.restore(this, jroot) { done, total, app ->
                        BackupState.progress = Triple(done, total, app)
                    }
                } finally {
                    BackupState.progress = null
                    Backup.ended(this)
                }
            }
        })
    }
}

// A backup, restore or clear which runs, with the app a restore is at
@Composable
internal fun WorkingIndicator() {
    val at = BackupState.progress
    if (BackupState.working && at != null) {
        val (done, total, app) = at
        val progress = stringResource(R.string.title_restoring, done + 1, total, app)
        LinearProgressIndicator(
            progress = { done.toFloat() / total },
            modifier = Modifier
                .fillMaxWidth()
                .semantics { contentDescription = progress }
        )
        Text(
            text = progress,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
            style = MaterialTheme.typography.bodySmall.copy(
                color = MaterialTheme.colorScheme.onSurfaceVariant
            ),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    } else if (BackupState.working) {
        val workingLabel = stringResource(R.string.title_working)
        LinearProgressIndicator(
            modifier = Modifier
                .fillMaxWidth()
                .semantics { contentDescription = workingLabel }
        )
    }
}

// Backups to a file and from one, and the automatic backup with the backups in its folder
@Composable
private fun BackupScreen(
    auto: AutoUi,
    working: Boolean,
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
    val nf = remember { NumberFormat.getIntegerInstance() }
    var timeOpen by remember { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .windowInsetsPadding(screenInsets())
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

        // Why there is no backup without a folder, one which was never chosen or one which is gone
        val noFolder = if (auto.chosen) R.string.title_backup_folder_gone else R.string.title_backup_folder_first
        Column(Modifier.padding(horizontal = 16.dp)) {
            WorkingIndicator()

            SectionTitle(R.string.section_backup_files)
            SettingsCard {
                SettingsRow(
                    title = R.string.title_auto_folder,
                    subtitle = R.string.title_backup_folder_hint,
                    extra = auto.folder ?: stringResource(
                        if (auto.chosen) R.string.title_auto_folder_missing else R.string.title_backup_folder_none
                    ),
                    onClick = onFolder,
                    enabled = !working
                ) { RowChevron() }
                RowDivider()
                // Into the folder, so only with one which can be opened
                SettingsRow(
                    title = R.string.title_auto_now,
                    subtitle = if (auto.folder == null) noFolder else R.string.title_backup_hint,
                    extra = auto.folder?.let { stringResource(R.string.title_backup_into, it) },
                    onClick = onNow,
                    enabled = !working && auto.folder != null
                )
                RowDivider()
                SettingsRow(
                    title = R.string.title_restore,
                    subtitle = R.string.title_restore_hint,
                    onClick = onRestore,
                    enabled = !working
                ) { RowChevron() }
            }

            SectionTitle(R.string.section_auto_backup)
            SettingsCard {
                SettingsSwitchRow(
                    title = R.string.title_auto_backup,
                    subtitle = if (auto.folder == null) noFolder else R.string.title_auto_backup_hint,
                    checked = auto.on,
                    // Also switched off when the folder is gone, without which each backup fails
                    enabled = auto.on || auto.folder != null,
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
                    val times = stringResource(
                        R.string.title_pair,
                        if (auto.last > 0) stringResource(R.string.title_auto_last, Ui.ago(context, auto.last))
                        else stringResource(R.string.title_auto_never),
                        stringResource(R.string.title_auto_next, nextText(context, auto.next))
                    )
                    Text(
                        text = if (auto.checked == 0L) times
                        else times + "\n" + stringResource(
                            R.string.title_auto_on,
                            Ui.ago(context, auto.checked),
                            stringResource(R.string.msg_auto_unchanged)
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
                            BackupFileRow(backup, !working, { onFile(backup.uri) }, { onDelete(backup) })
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

            Spacer(Modifier.height(24.dp))
        }
    }

    if (timeOpen)
        TimeDialog(auto.time, onDismiss = { timeOpen = false }) {
            timeOpen = false
            onTime(it)
        }
}

// The day and time of the next backup: today by name, since its weekday reads like that of next week
private fun nextText(context: Context, next: Long): String {
    if (!DateUtils.isToday(next))
        return DateUtils.formatDateTime(
            context, next,
            DateUtils.FORMAT_SHOW_WEEKDAY or DateUtils.FORMAT_ABBREV_WEEKDAY or DateUtils.FORMAT_SHOW_TIME
        )
    return relativeFormat(context).combineDateAndTime(
        todayText(context), DateUtils.formatDateTime(context, next, DateUtils.FORMAT_SHOW_TIME)
    )
}

private fun relativeFormat(context: Context) =
    RelativeDateTimeFormatter.getInstance(context.resources.configuration.locales[0])

// The word for today within a sentence
internal fun todayText(context: Context): String =
    relativeFormat(context).format(RelativeDateTimeFormatter.Direction.THIS, RelativeDateTimeFormatter.AbsoluteUnit.DAY)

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
    if (backup.time > 0) backupTime(context, backup.time) else backup.name

private fun backupTime(context: Context, time: Long): String = DateUtils.formatDateTime(
    context, time,
    DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_MONTH
)

// A backup in the folder: tapped or swiped to the end it is restored, swiped to the start deleted, each after a question,
// while the row goes back; screen readers get both as actions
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
                .clickable(enabled = enabled, onClickLabel = restore, onClick = onRestore)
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

// What the last restore did, a line each, without those with nothing to say; null without a restore, and while the
// screen is about to be recreated for the theme, which shows it then. Kept until it is closed, see BackupState.restored
internal fun showRestored(activity: Activity, theme: String?): AlertDialog? {
    val context: Context = activity
    val r = BackupState.restored
    if (r == null || ApplicationEx.changesNight(context, theme))
        return null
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
    if (r.ownerOnly)
        lines.add(context.getString(R.string.title_restore_owner))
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

    val builder = MaterialAlertDialogBuilder(context).setTitle(R.string.title_restore_done)
    if (r.unscoped.isEmpty())
        builder.setPositiveButton(android.R.string.ok, null)
    else {
        // The scope of the framework is in no backup, so on another device nothing is applied yet
        lines.add(scopeOffer(context, r.unscoped))
        builder.setPositiveButton(R.string.title_add_to_scope) { _, _ ->
            addToScope(activity, r.unscoped) { _, failure -> failure?.let { Ui.message(activity, it) } }
        }
            .setNegativeButton(R.string.title_not_now, null)
    }
    return builder.setMessage(lines.joinToString("\n\n")).show()
}

// The question to add restricted apps to the scope of the framework
internal fun scopeOffer(context: Context, apps: List<XApp>): String = context.resources.getQuantityString(
    R.plurals.msg_scope_offer, apps.size, apps.first().getLabel(), apps.size
)

// Asks the framework to add the apps to its scope, which asks the user, and stops the added ones, so they start in it.
// The framework answers when it likes, also when the screen is gone, and maybe more than once, see Scope.add: answered gets
// the packages it added, or why it failed, to show
internal fun addToScope(activity: Activity, apps: List<XApp>, answered: (added: List<String>, failure: String?) -> Unit) {
    val context = activity.applicationContext
    Ui.message(activity, activity.getString(R.string.msg_scope_requested))
    Ui.submit(Ui.Task {
        Scope.add(apps.map { it.packageName }) { added, failure ->
            apps.filter { it.packageName in added && it.stopsAutomatically() }.forEach { app ->
                runCatching { Data.forceStop(context, app) }.onFailure { ex -> Ui.error(activity, "XLua.Scope", ex) }
            }
            answered(added, failure?.let { activity.getString(R.string.msg_scope_failed, it) })
        }
    }) { ex -> Ui.error(activity, "XLua.Scope", ex) }
}

// At most a few names, which can be many, like the apps of another device
internal fun names(context: Context, names: List<String>): String {
    val max = 5
    val separator = context.getString(R.string.title_list_separator)
    val shown = names.take(max).joinToString(separator)
    return if (names.size > max) shown + separator + "…" else shown
}
