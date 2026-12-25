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

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.Log
import androidx.core.content.edit
import androidx.core.net.toUri
import java.io.FileNotFoundException
import java.io.IOException
import java.security.MessageDigest
import java.text.ParsePosition
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

// The backup of Settings, written at a time of the chosen days to a folder the user chose, which outlives the app,
// unlike its own files. The settings are of this app on this device, not of the service, so a backup does not hold
// them and a restore on another device does not point at a folder there.
internal object AutoBackup {
    private const val TAG = "XLua.AutoBackup"
    private const val PREFIX = "doppel-auto-"
    private const val MANUAL_PREFIX = "doppel-backup-"
    private const val SUFFIX = ".json"

    private const val PREF_FOLDER = "auto_backup_folder"
    private const val PREF_ON = "auto_backup_on" // Off keeps the folder, see setOn
    private const val PREF_DAYS = "auto_backup_days"
    private const val PREF_TIME = "auto_backup_time"
    private const val PREF_KEEP = "auto_backup_keep"
    private const val PREF_LAST = "auto_backup_last"
    private const val PREF_CHECKED = "auto_backup_checked" // When the alarm last found nothing new to back up
    private const val PREF_HASH = "auto_backup_hash"
    private const val PREF_NAME = "auto_backup_name"
    private const val PREF_NEXT = "auto_backup_next" // The time of the alarm, see schedule
    private const val PREF_WRITING = "auto_backup_writing" // The name of a backup which is being written, see store

    // The days of the week, a bit each, of Calendar.DAY_OF_WEEK - 1: Sunday is 1
    private const val DEFAULT_DAYS = 1
    private const val DEFAULT_TIME = 3 * 60 // Minutes of the day

    // The alarm is not exact, which needs a permission from Android 12 on, which Android 14 and later do not give before
    // the user allows it, so it comes within this window, or, when the device sleeps (Doze), at its next maintenance window
    private const val WINDOW = 10L * 60 * 1000

    // The time a backup was made, as its name has it
    private const val NAME_TIME = "yyyy-MM-dd-HHmmss"
    private val TIME = Regex("\\d{4}-\\d{2}-\\d{2}-\\d{6}")

    // The names of automatic backups, not a copy the user gave a name of their own, which Keep would delete
    private val AUTOMATIC = Regex("$PREFIX\\d{4}-\\d{2}-\\d{2}-\\d{6}\\$SUFFIX")

    // The automatic backups kept, 0 for all
    val KEEPS = intArrayOf(3, 5, 10, 0)
    private const val DEFAULT_KEEP = 5

    class State(
        val on: Boolean, val folder: Uri?, val days: Int, val time: Int, val keep: Int,
        val last: Long, val checked: Long, val next: Long
    )

    // The time is when the backup was made, 0 when it is not known
    class Entry(val name: String, val uri: Uri, val time: Long) {
        val automatic get() = name.startsWith(PREFIX)
    }

    fun state(context: Context): State {
        val prefs = ApplicationEx.getPreferences(context)
        val folder = prefs.getString(PREF_FOLDER, null)?.toUri()
        return State(
            // A folder chosen before there was a switch is on
            folder != null && prefs.getBoolean(PREF_ON, true),
            folder,
            prefs.getInt(PREF_DAYS, DEFAULT_DAYS),
            prefs.getInt(PREF_TIME, DEFAULT_TIME),
            prefs.getInt(PREF_KEEP, DEFAULT_KEEP),
            prefs.getLong(PREF_LAST, 0),
            prefs.getLong(PREF_CHECKED, 0),
            prefs.getLong(PREF_NEXT, 0)
        )
    }

    // The folder of Back up now and of automatic backups, which on turns on; the permission to the folder is kept across
    // restarts
    fun setFolder(context: Context, folder: Uri, on: Boolean) {
        val resolver = context.contentResolver
        val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
        val old = state(context).folder
        resolver.takePersistableUriPermission(folder, flags)
        if (old != null && old != folder)
            try {
                resolver.releasePersistableUriPermission(old, flags)
            } catch (ex: SecurityException) {
                Log.w(TAG, "Release folder: $ex")
            }
        // The last backup is of the old folder: the next one is written, also when nothing changed
        ApplicationEx.getPreferences(context).edit {
            putString(PREF_FOLDER, folder.toString())
            putBoolean(PREF_ON, on)
            remove(PREF_LAST)
            remove(PREF_CHECKED)
            remove(PREF_HASH)
            remove(PREF_NAME)
            remove(PREF_WRITING)
        }
        schedule(context, true)
    }

    // Off stops the alarm and keeps the folder with its permission, so on uses it again
    fun setOn(context: Context, on: Boolean) {
        ApplicationEx.getPreferences(context).edit { putBoolean(PREF_ON, on) }
        schedule(context, true)
    }

    // At least one day
    fun setDays(context: Context, days: Int) {
        require(days in 1..0x7f)
        ApplicationEx.getPreferences(context).edit { putInt(PREF_DAYS, days) }
        schedule(context, true)
    }

    fun setTime(context: Context, minutes: Int) {
        ApplicationEx.getPreferences(context).edit { putInt(PREF_TIME, minutes) }
        schedule(context, true)
    }

    // Applied by the next backup
    fun setKeep(context: Context, keep: Int) {
        ApplicationEx.getPreferences(context).edit { putInt(PREF_KEEP, keep) }
    }

    // The alarm of the next backup, none when off. Also when the app starts and after a restart of the device, which
    // remove alarms (a force stop, a restart): the time of the alarm is kept, so a backup which was due meanwhile runs
    // at once. Again, from now, after a backup, so a late one does not make the next one sooner than its time, and
    // when a setting or the time zone changes, since the alarm is of a moment, not of a time of day.
    @JvmStatic
    @JvmOverloads
    fun schedule(context: Context, again: Boolean = false) {
        val alarms = context.getSystemService(AlarmManager::class.java)
        val intent = PendingIntent.getBroadcast(
            context, 0,
            Intent(context, AutoBackupReceiver::class.java).setAction(AutoBackupReceiver.ACTION),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val prefs = ApplicationEx.getPreferences(context)
        val state = state(context)
        if (!state.on) {
            alarms.cancel(intent)
            prefs.edit { remove(PREF_NEXT) }
            return
        }
        val at = at(if (again) 0 else state.next, System.currentTimeMillis(), state.days, state.time)
        prefs.edit { putLong(PREF_NEXT, at) }
        alarms.setWindow(AlarmManager.RTC_WAKEUP, at, WINDOW, intent)
    }

    // The time of the alarm: the kept one, 0 for none, unless it is after the next time, like when the clock was wrong as
    // it was kept, which would stop the backups until then
    fun at(kept: Long, now: Long, days: Int, minutes: Int, zone: TimeZone = TimeZone.getDefault()): Long {
        val next = next(now, days, minutes, zone)
        return if (kept == 0L) next else minOf(kept, next)
    }

    // The alarm came while a restore runs, of which a backup would have a part: a while later
    fun postpone(context: Context) {
        ApplicationEx.getPreferences(context).edit { putLong(PREF_NEXT, System.currentTimeMillis() + WINDOW) }
        schedule(context)
    }

    // The first time of day of one of the days after now, in the time zone of the device; a time which a change to
    // summer time skips is an hour later
    fun next(now: Long, days: Int, minutes: Int, zone: TimeZone = TimeZone.getDefault()): Long {
        require(days in 1..0x7f)
        val cal = Calendar.getInstance(zone)
        for (i in 0..7) {
            cal.timeInMillis = now
            cal.add(Calendar.DAY_OF_YEAR, i)
            cal.set(Calendar.HOUR_OF_DAY, minutes / 60)
            cal.set(Calendar.MINUTE, minutes % 60)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            if (days and (1 shl (cal.get(Calendar.DAY_OF_WEEK) - 1)) != 0 && cal.timeInMillis > now)
                return cal.timeInMillis
        }
        throw IllegalStateException("No next day")
    }

    // Writes a backup unless it is the same as the last one, which is still there; what it holds, see Backup.counts, when
    // written, else null. Of the alarm, automatic, and of Back up now, which is named like a backup made by hand, so
    // Keep does not delete it; one at a time.
    @Synchronized
    fun run(context: Context, automatic: Boolean = true): IntArray? {
        val prefs = ApplicationEx.getPreferences(context)
        val folder = prefs.getString(PREF_FOLDER, null)?.toUri() ?: return null
        val documents = Documents(context, folder)
        // Of a process which ended while it wrote, like when the device was switched off
        prefs.getString(PREF_WRITING, null)?.let {
            if (discard(documents, it))
                prefs.edit { remove(PREF_WRITING) }
        }

        val jroot = Backup.build(context)
        val json = Backup.text(jroot)
        val hash = sha256(json)
        if (hash == prefs.getString(PREF_HASH, null) && documents.names().contains(prefs.getString(PREF_NAME, null))) {
            Log.i(TAG, "Nothing changed since the last backup")
            // Shown on the page, else a backup which was due looks like one which did not run
            if (automatic)
                prefs.edit { putLong(PREF_CHECKED, System.currentTimeMillis()) }
            return null
        }

        val name = (if (automatic) PREFIX else MANUAL_PREFIX) +
                SimpleDateFormat(NAME_TIME, Locale.ROOT).format(Date()) + SUFFIX
        prefs.edit(commit = true) { putString(PREF_WRITING, name) }
        val written = store(documents, name, json, prefs.getInt(PREF_KEEP, DEFAULT_KEEP)) {
            prefs.edit { remove(PREF_WRITING) }
        }
        prefs.edit {
            putLong(PREF_LAST, written)
            remove(PREF_CHECKED)
            putString(PREF_HASH, hash)
            putString(PREF_NAME, name)
        }
        Log.i(TAG, "Backup written $name")
        return Backup.counts(jroot)
    }

    // The files in the folder by their names, in one place, so a backup which fails is tested with a folder which fails
    interface Files {
        fun names(): List<String>
        fun write(name: String, text: String)
        fun read(name: String): String
        fun delete(name: String)
    }

    private class Documents(private val context: Context, private val folder: Uri) : Files {
        private val resolver = context.contentResolver
        private val uris = HashMap<String, Uri>()

        override fun names(): List<String> {
            uris.clear()
            backups(context, folder).associateTo(uris) { it.name to it.uri }
            return uris.keys.toList()
        }

        override fun write(name: String, text: String) {
            val parent = DocumentsContract.buildDocumentUriUsingTree(folder, DocumentsContract.getTreeDocumentId(folder))
            val file = DocumentsContract.createDocument(resolver, parent, "application/json", name)
                ?: throw IOException("Cannot create $name")
            uris[name] = file
            Util.writeText(context, file, text)
        }

        override fun read(name: String): String = Util.readText(context, uris.getValue(name))

        override fun delete(name: String) {
            uris[name]?.let { DocumentsContract.deleteDocument(resolver, it) }
        }
    }

    // Writes a backup and then deletes the automatic ones beyond those kept, and returns its time. A file which was not
    // written in full, which some providers do not tell, like when the storage is full, does not stay: it would be
    // listed like a backup, and Keep would delete a good one for it. gone: called when no such file can be left.
    fun store(files: Files, name: String, text: String, keep: Int, gone: () -> Unit): Long {
        val backups = files.names()
        try {
            files.write(name, text)
            if (files.read(name) != text)
                throw IOException("Not written in full: $name")
        } catch (ex: Throwable) {
            if (discard(files, name))
                gone()
            throw ex
        }
        gone()
        for (old in outdated(backups + name, keep, name))
            try {
                files.delete(old)
            } catch (ex: Throwable) {
                Log.w(TAG, "Delete $old: $ex")
            }
        return System.currentTimeMillis()
    }

    // Deletes a file which was not written in full, whether it is there or not; false when that failed
    private fun discard(files: Files, name: String): Boolean = try {
        if (files.names().contains(name))
            files.delete(name)
        true
    } catch (ex: Throwable) {
        Log.w(TAG, "Discard $name: $ex")
        false
    }

    // The automatic backups beyond the newest ones kept; the names sort by their time. Not the ones of a time after the
    // backup which was just written, also by hand: the clock was wrong when they were.
    fun outdated(names: List<String>, keep: Int, written: String): List<String> {
        val newest = written.replaceFirst(MANUAL_PREFIX, PREFIX)
        return if (keep <= 0) emptyList()
        else names.filter { AUTOMATIC.matches(it) && it <= newest }.sortedDescending().drop(keep)
    }

    fun delete(context: Context, backup: Uri) {
        if (!DocumentsContract.deleteDocument(context.contentResolver, backup))
            throw IOException("Cannot delete $backup")
    }

    // The backups in the folder, automatic and made by hand, the newest first
    fun backups(context: Context, folder: Uri): List<Entry> {
        val children = DocumentsContract.buildChildDocumentsUriUsingTree(
            folder,
            DocumentsContract.getTreeDocumentId(folder)
        )
        val result = ArrayList<Entry>()
        context.contentResolver.query(
            children, arrayOf(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
                DocumentsContract.Document.COLUMN_LAST_MODIFIED
            ), null, null, null
        )?.use { cursor ->
            while (cursor.moveToNext()) {
                val name = cursor.getString(1) ?: continue
                if (isBackup(name))
                    result.add(
                        Entry(
                            name,
                            DocumentsContract.buildDocumentUriUsingTree(folder, cursor.getString(0)),
                            timeOf(name, cursor.getLong(2))
                        )
                    )
            }
        }
        return result.sortedByDescending { it.time }
    }

    // When a backup was made: by its name, since a copy, like on a new phone, has the time of the copying; else, for a name
    // the user chose, the time of the file
    fun timeOf(name: String, modified: Long): Long {
        val time = TIME.find(name)?.value ?: return modified
        return SimpleDateFormat(NAME_TIME, Locale.ROOT).apply { isLenient = false }
            .parse(time, ParsePosition(0))?.time ?: modified
    }

    // When the backup in a file the user picked was made, 0 when its name does not tell: the time of the file can be the one
    // of a download or a copy, which a question before a restore must not show as the time of the backup
    fun timeOf(context: Context, file: Uri): Long = try {
        context.contentResolver.query(file, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use {
            if (it.moveToFirst()) timeOf(it.getString(0).orEmpty(), 0) else 0
        } ?: 0
    } catch (ex: Throwable) {
        Log.w(TAG, "Name of the file: $ex")
        0
    }

    fun isBackup(name: String) = (name.startsWith(PREFIX) || name.startsWith(MANUAL_PREFIX)) && name.endsWith(SUFFIX)

    // The name of the folder as its app shows it, null when it cannot be read anymore
    fun folderName(context: Context, folder: Uri): String? = try {
        val root = DocumentsContract.buildDocumentUriUsingTree(folder, DocumentsContract.getTreeDocumentId(folder))
        context.contentResolver.query(
            root, arrayOf(DocumentsContract.Document.COLUMN_DISPLAY_NAME), null, null, null
        )?.use { if (it.moveToFirst()) it.getString(0) else null }
    } catch (ex: Throwable) {
        Log.w(TAG, "Folder name: $ex")
        null
    }

    private fun sha256(text: String): String =
        MessageDigest.getInstance("SHA-256").digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
}

// The alarm of the automatic backup, and what removes or moves it, see AutoBackup.schedule. Not exported: the system
// delivers its broadcasts to any receiver
class AutoBackupReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION = "sk.akano12.doppel.AUTO_BACKUP"
    }

    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        if (intent.action != ACTION) {
            AutoBackup.schedule(app, intent.action == Intent.ACTION_TIMEZONE_CHANGED)
            return
        }
        if (BackupState.working) {
            AutoBackup.postpone(app)
            return
        }
        val pending = goAsync()
        Thread({
            try {
                AutoBackup.run(app)
            } catch (ex: Throwable) {
                Log.e("XLua.AutoBackup", Log.getStackTraceString(ex))
                // The folder was deleted, its permission taken back, or its app cannot reach it now. When the service does
                // not run, it cannot post this either
                val reason = if (ex is FileNotFoundException || ex is SecurityException)
                    ApplicationEx.localized(app).getString(R.string.msg_auto_no_folder)
                else Ui.describe(ApplicationEx.localized(app), ex)
                try {
                    Data.notifyBackup(app, reason)
                } catch (nex: Throwable) {
                    Log.e("XLua.AutoBackup", "Notify: $nex")
                }
            } finally {
                AutoBackup.schedule(app, true)
                BackupState.autoDone()
                pending.finish()
            }
        }, "XLua.AutoBackup").start()
    }
}
