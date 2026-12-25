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

import android.content.ActivityNotFoundException
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.text.format.DateUtils
import android.view.View
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.ViewCompositionStrategy
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.FileProvider
import java.io.File
import java.text.NumberFormat

// The problem report of an app, opened from its page, or of all restricted apps, opened from the Settings tab: shows what
// is in it, and copies, saves or shares its text
class ActivityReport : ActivityBase(), Ui.Anchored {
    companion object {
        private const val TAG = "XLua.Report"
        private const val EXTRA_PACKAGE = "package"
        private const val EXTRA_UID = "uid"
        private const val MIME = "text/plain"
        // Of the provider in the manifest, with its folder in the cache, see res/xml/report_paths.xml
        private const val AUTHORITY = BuildConfig.APPLICATION_ID + ".reports"
        private const val FOLDER = "reports"

        // Of all restricted apps
        @JvmStatic
        fun getIntent(context: Context): Intent = Intent(context, ActivityReport::class.java)

        @JvmStatic
        fun getIntent(context: Context, packageName: String, uid: Int): Intent =
            getIntent(context).putExtra(EXTRA_PACKAGE, packageName).putExtra(EXTRA_UID, uid)
    }

    private val state = ReportState()
    private var actions: View? = null // Behind the buttons, which messages must not cover, see getMessageAnchor
    private var saving: Uri? = null // Chosen before the report was made, after the screen was created again

    private val saveLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument(MIME)
    ) { uri ->
        saving = uri
        save()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(ComposeView(this).apply {
            setViewCompositionStrategy(ViewCompositionStrategy.DisposeOnViewTreeLifecycleDestroyed)
            setContent {
                DoppelTheme {
                    ReportScreen(
                        state = state,
                        onBack = { onBackPressedDispatcher.onBackPressed() },
                        onRetry = ::load,
                        onApp = { startActivity(getIntent(this@ActivityReport, it.packageName, it.uid)) },
                        onCopy = ::copy,
                        onSave = { state.report?.let { Ui.pick(this@ActivityReport, saveLauncher, it.fileName) } },
                        onShare = ::share,
                        onActions = { actions = it }
                    )
                }
            }
        })
        load()
    }

    override fun getMessageAnchor(): View? = actions?.takeIf { it.isAttachedToWindow }

    private fun load() {
        state.loading = true
        state.failure = null
        submit {
            try {
                val packageName = intent.getStringExtra(EXTRA_PACKAGE)
                val report = if (packageName == null) ofPhone() else ofApp(packageName, intent.getIntExtra(EXTRA_UID, -1))
                postUnlessGone {
                    state.loading = false
                    if (report == null)
                        state.failure = getString(R.string.msg_app_not_found, packageName)
                    else {
                        state.report = report
                        save()
                    }
                }
            } catch (ex: Throwable) {
                val text = Ui.failure(this, TAG, ex)
                postUnlessGone {
                    state.loading = false
                    state.failure = text
                }
            }
        }
    }

    private fun versions() = ProblemReport.Versions(
        "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
        "${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})",
        Scope.getFramework()
    )

    private fun ofApp(packageName: String, uid: Int): Report? {
        val context = applicationContext
        val app = Data.getApp(context, packageName, uid) ?: return null
        val hooks = Data.getAvailable(Data.getHooks(context), app, Data.getCollection(context), null)
        val info = Util.getPackageInfo(packageManager, packageName, 0)
        val ai = info.applicationInfo
        val scope = Scope.getScope()
        val facts = ProblemReport.App(
            label = app.getLabel(),
            packageName = packageName,
            version = info.versionName?.let { "$it (${info.longVersionCode})" },
            debuggable = ai != null && (ai.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0,
            targetSdk = ai?.targetSdkVersion ?: 0,
            system = app.system,
            integrity = ai != null && Protection.detects(ai),
            // System server is in the scope when the service answers
            inScope = if (app.isSystemServer) true else scope?.contains(packageName),
            groups = hooks.distinctBy { it.group }.size,
            hooks = app.assignments.size,
            restrictions = ProblemReport.restrictions(app, hooks),
            failures = ProblemReport.failures(listOf(app)),
            crashes = ProblemReport.group(Data.getCrashes(context, packageName))
        )
        val versions = versions()
        val now = System.currentTimeMillis()
        return Report(
            app = facts,
            versions = versions,
            text = ProblemReport.text(facts, versions, now),
            fileName = ProblemReport.fileName(facts.label, packageName, now)
        )
    }

    private fun ofPhone(): Report {
        val context = applicationContext
        val apps = Data.getApps(context)
        val restricted = apps.filter { it.assignments.isNotEmpty() }
        val scope = Scope.getScope()
        val (system, crashes) = Data.getCrashes(context, null)
            .partition { it.packageName == Crashes.SYSTEM_SERVER || it.packageName == BuildConfig.APPLICATION_ID }
        val phone = ProblemReport.Phone(
            restricted = restricted.size,
            outside = restricted.filter { Scope.isMissing(it, scope) }.sortedBy { it.getLabel() }.map { it.packageName },
            custom = Data.getCustomHooks(context).length(),
            failures = ProblemReport.failures(restricted),
            crashes = ProblemReport.group(crashes),
            system = ProblemReport.group(system),
            labels = apps.associate { it.packageName to it.getLabel() } +
                    (BuildConfig.APPLICATION_ID to getString(R.string.app_name))
        )
        val versions = versions()
        val now = System.currentTimeMillis()
        return Report(
            phone = phone,
            apps = apps.associateBy { it.packageName },
            versions = versions,
            text = ProblemReport.text(phone, versions, now),
            fileName = ProblemReport.fileName(null, null, now)
        )
    }

    private fun copy() {
        val report = state.report ?: return
        getSystemService(ClipboardManager::class.java)
            .setPrimaryClip(ClipData.newPlainText(getString(R.string.title_problem_report), report.text))
        // Android 13 and later show themselves what was copied
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU)
            Ui.message(this, getString(R.string.msg_report_copied))
    }

    // Once there are both a file and a report
    private fun save() {
        val uri = saving ?: return
        val report = state.report ?: return
        saving = null
        val context = applicationContext
        run(TAG, Ui.Task {
            Util.writeText(context, uri, report.text)
            Ui.message(this, getString(R.string.msg_report_saved))
        })
    }

    // As a file, since apps for messages cut a long text; only the app the user chooses can read it, and none else, since the
    // provider is not exported
    private fun share() {
        val report = state.report ?: return
        val context = applicationContext
        run(TAG, Ui.Task {
            val folder = File(context.cacheDir, FOLDER)
            // Those shared before
            folder.listFiles()?.forEach { it.delete() }
            folder.mkdirs()
            val file = File(folder, report.fileName)
            file.writeText(report.text)
            val uri = FileProvider.getUriForFile(context, AUTHORITY, file)
            postUnlessGone {
                val send = Intent(Intent.ACTION_SEND)
                    .setType(MIME)
                    .putExtra(Intent.EXTRA_STREAM, uri)
                    .putExtra(Intent.EXTRA_SUBJECT, report.fileName.removeSuffix(".txt"))
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                send.clipData = ClipData.newRawUri(null, uri)
                try {
                    startActivity(Intent.createChooser(send, null))
                } catch (_: ActivityNotFoundException) {
                    Ui.message(this, getString(R.string.msg_no_share))
                }
            }
        })
    }
}

// Of an app or of the phone
private class Report(
    val app: ProblemReport.App? = null,
    val phone: ProblemReport.Phone? = null,
    val apps: Map<String, XApp> = emptyMap(), // Those which have a page, by package
    val versions: ProblemReport.Versions,
    val text: String,
    val fileName: String
)

private class ReportState {
    var report by mutableStateOf<Report?>(null)
    var loading by mutableStateOf(true)
    var failure by mutableStateOf<String?>(null)
}

@Composable
private fun ReportScreen(
    state: ReportState,
    onBack: () -> Unit,
    onRetry: () -> Unit,
    onApp: (XApp) -> Unit,
    onCopy: () -> Unit,
    onSave: () -> Unit,
    onShare: () -> Unit,
    onActions: (View) -> Unit
) {
    val report = state.report
    Box(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .windowInsetsPadding(screenInsets())
    ) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
        ) {
            Header(
                when {
                    report?.app != null -> report.app.label
                    report != null -> stringResource(R.string.title_all_apps)
                    else -> null
                },
                onBack
            )
            if (report != null)
                Column(Modifier.padding(horizontal = 16.dp)) {
                    if (report.app != null)
                        AppReport(report.app)
                    else if (report.phone != null)
                        PhoneReport(report.phone, report.apps, onApp)
                    AlsoInReport(report)
                    LeftOut(report.phone != null)
                    // Below the buttons
                    Spacer(Modifier.height(104.dp))
                }
        }

        val failure = state.failure
        if (state.loading)
            Loading(Modifier.align(Alignment.Center))
        else if (failure != null)
            LoadFailed(failure, onRetry, Modifier.align(Alignment.Center))
        if (report != null)
            Box(Modifier.align(Alignment.BottomCenter)) {
                AndroidView(factory = { View(it).also(onActions) }, modifier = Modifier.matchParentSize())
                Actions(onCopy, onSave, onShare)
            }
    }
}

@Composable
private fun Header(subtitle: String?, onBack: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .padding(start = 4.dp, top = 26.dp, end = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack) {
            Icon(
                painterResource(R.drawable.ic_arrow_back),
                contentDescription = stringResource(R.string.title_back)
            )
        }
        Spacer(Modifier.width(8.dp))
        Column {
            Text(
                stringResource(R.string.title_problem_report),
                Modifier.semantics { heading() },
                style = MaterialTheme.typography.headlineMedium.copy(color = MaterialTheme.colorScheme.onSurface)
            )
            if (subtitle != null)
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurfaceVariant),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
        }
    }
}

@Composable
private fun AppReport(app: ProblemReport.App) {
    app.cause?.let {
        SectionTitle(R.string.section_report_cause)
        when (it) {
            ProblemReport.Cause.DEBUG_BUILD -> CauseCard(R.string.title_report_debug, R.string.title_report_debug_hint)
            ProblemReport.Cause.INTEGRITY ->
                CauseCard(R.string.title_report_integrity, R.string.title_integrity_protection)
        }
    }
    if (app.inScope == false && app.hooks > 0) {
        SectionTitle(R.string.section_report_setup)
        CauseCard(R.string.title_not_in_scope, R.string.title_not_in_scope_hint)
    }

    SectionTitle(R.string.section_report_crashes)
    SettingsCard {
        if (app.crashes.isEmpty())
            StatusRow(true, stringResource(R.string.title_no_crashes), stringResource(R.string.title_no_crashes_hint))
        app.crashes.forEachIndexed { index, group ->
            if (index > 0)
                RowDivider()
            CrashRow(group)
        }
    }

    if (app.failures.isNotEmpty())
        Failures(app.failures) { null }
}

@Composable
private fun PhoneReport(phone: ProblemReport.Phone, apps: Map<String, XApp>, onApp: (XApp) -> Unit) {
    SectionTitle(R.string.section_report_setup)
    SettingsCard {
        StatusRow(
            true,
            stringResource(R.string.title_module_active),
            stringResource(R.string.title_version, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE)
        )
        if (phone.outside.isNotEmpty()) {
            RowDivider()
            StatusRow(
                false,
                pluralStringResource(R.plurals.title_report_unscoped, phone.outside.size, phone.outside.size),
                stringResource(R.string.title_report_unscoped_hint, phone.outside.joinToString { phone.label(it) })
            )
        }
    }

    SectionTitle(R.string.section_report_crashes)
    SettingsCard {
        if (phone.crashes.isEmpty())
            StatusRow(true, stringResource(R.string.title_no_crashes), stringResource(R.string.title_no_crashes_hint))
        phone.crashes.forEachIndexed { index, group ->
            if (index > 0)
                RowDivider()
            ExpandRow(
                key = group.error,
                head = {
                    ErrorText(group.error)
                    Detail(
                        pluralStringResource(R.plurals.title_stat_apps, group.packages.size, group.packages.size) + " · " +
                                pluralStringResource(R.plurals.title_crash_count, group.crashes.size, group.crashes.size)
                    )
                }
            ) {
                for ((packageName, count) in group.packages)
                    AppRow(phone.label(packageName), count, apps[packageName], onApp)
            }
        }
    }

    Failures(phone.failures) { packages -> packages.joinToString { phone.label(it) } }

    SectionTitle(R.string.section_report_system)
    SettingsCard {
        if (phone.system.isEmpty())
            StatusRow(true, stringResource(R.string.title_no_system_crashes), null)
        phone.system.forEachIndexed { index, group ->
            if (index > 0)
                RowDivider()
            CrashRow(group, group.packages.keys.joinToString { phone.label(it) })
        }
    }
}

// The crashes with one error, which open their calls
@Composable
private fun CrashRow(group: ProblemReport.Group, title: String? = null) {
    val context = LocalContext.current
    val crash = group.newest
    ExpandRow(
        key = group.error,
        head = {
            val time = DateUtils.formatDateTime(
                context, crash.time, DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_SHOW_TIME or DateUtils.FORMAT_ABBREV_ALL
            )
            Title(if (title == null) time else "$title · $time")
            val where = when (crash.where) {
                Crashes.WHERE_START -> stringResource(R.string.title_crash_start)
                Crashes.WHERE_HOOK -> stringResource(R.string.title_crash_hook)
                else -> null
            }
            val count = if (group.crashes.size > 1)
                pluralStringResource(R.plurals.title_crash_count, group.crashes.size, group.crashes.size) else null
            if (where != null || count != null)
                Detail(listOfNotNull(count, where).joinToString(" · "))
            ErrorText(crash.error)
        }
    ) { CodeBlock(crash.calls.ifEmpty { crash.error }) }
}

@Composable
private fun Failures(failures: List<ProblemReport.Failure>, packages: (List<String>) -> String?) {
    SectionTitle(R.string.section_report_failed)
    SettingsCard {
        if (failures.isEmpty())
            StatusRow(true, stringResource(R.string.title_log_no_errors), null)
        failures.forEachIndexed { index, failure ->
            if (index > 0)
                RowDivider()
            ExpandRow(
                key = failure.hook,
                head = {
                    Title(failure.hook)
                    packages(failure.packages)?.let { Detail(it) }
                    ErrorText(failure.error.error)
                }
            ) { CodeBlock(failure.error.calls.ifEmpty { failure.error.error }) }
        }
    }
}

@Composable
private fun AlsoInReport(report: Report) {
    SectionTitle(R.string.section_report_more)
    SettingsCard {
        val app = report.app
        if (app != null) {
            InfoRow(
                R.string.title_report_app,
                listOfNotNull(
                    app.packageName,
                    app.version,
                    if (app.debuggable) stringResource(R.string.title_report_debug) else null,
                    "SDK ${app.targetSdk}"
                ).joinToString(" · ")
            )
            RowDivider()
            InfoRow(
                R.string.title_report_restrictions,
                pluralStringResource(
                    R.plurals.title_groups_restricted, app.groups, app.restrictions.size, app.groups
                ) + " · " + pluralStringResource(R.plurals.title_hook_count, app.hooks, app.hooks)
            )
            RowDivider()
        }
        val phone = report.phone
        if (phone != null) {
            InfoRow(
                R.string.title_report_restrictions,
                pluralStringResource(R.plurals.title_stat_apps, phone.restricted, phone.restricted) + " · " +
                        pluralStringResource(R.plurals.title_report_custom, phone.custom, phone.custom)
            )
            RowDivider()
        }
        InfoRow(
            R.string.title_report_versions,
            listOfNotNull(
                "Doppel " + report.versions.doppel,
                "Android " + report.versions.android,
                report.versions.framework
            ).joinToString(" · ")
        )
        RowDivider()
        ExpandRow(
            key = "text",
            head = {
                Title(stringResource(R.string.title_report_text))
                Detail(stringResource(R.string.title_report_text_hint))
            }
        ) { CodeBlock(report.text) }
    }
}

@Composable
private fun LeftOut(phone: Boolean) {
    Row(Modifier.padding(start = 4.dp, top = 14.dp, end = 4.dp)) {
        Icon(
            painterResource(R.drawable.ic_lock),
            contentDescription = null,
            modifier = Modifier
                .padding(top = 1.dp)
                .size(16.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            stringResource(R.string.title_report_left_out) +
                    if (phone) " " + stringResource(R.string.title_report_counted) else "",
            Modifier.padding(start = 10.dp),
            style = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
        )
    }
}

@Composable
private fun Title(text: String) {
    Text(text, style = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface))
}

@Composable
private fun Detail(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurfaceVariant))
}

@Composable
private fun ErrorText(text: String) {
    if (text.isNotEmpty())
        Text(
            text,
            Modifier.padding(top = 2.dp),
            style = MaterialTheme.typography.bodySmall.copy(
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontFamily = Mono,
                // Like code, also in a language which is written from right to left
                textDirection = TextDirection.Ltr
            ),
            maxLines = 3,
            overflow = TextOverflow.Ellipsis
        )
}

@Composable
private fun InfoRow(@StringRes title: Int, text: String) {
    Column(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp)
    ) {
        Title(stringResource(title))
        Detail(text)
    }
}

// Something which is fine, or not
@Composable
private fun StatusRow(fine: Boolean, title: String, text: String?) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 56.dp)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Icon(
            painterResource(if (fine) R.drawable.ic_check else R.drawable.ic_error),
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = if (fine) MaterialTheme.colorScheme.primary else themeColor(R.attr.colorWarning)
        )
        Column(Modifier.padding(start = 14.dp)) {
            Title(title)
            if (text != null)
                Detail(text)
        }
    }
}

@Composable
private fun CauseCard(@StringRes title: Int, @StringRes text: Int) {
    val color = themeColor(R.attr.colorOnWarningContainer)
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(20.dp))
            .background(themeColor(R.attr.colorWarningContainer))
            .padding(16.dp)
    ) {
        Icon(
            painterResource(R.drawable.ic_error),
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = themeColor(R.attr.colorWarning)
        )
        Column(Modifier.padding(start = 12.dp)) {
            Text(stringResource(title), style = MaterialTheme.typography.titleMedium.copy(color = color))
            Text(
                stringResource(text),
                Modifier.padding(top = 2.dp),
                style = MaterialTheme.typography.bodyMedium.copy(color = color)
            )
        }
    }
}

// A row which shows more below it when it is tapped; the key keeps it open when the screen is created again
@Composable
private fun ExpandRow(key: String, head: @Composable () -> Unit, body: @Composable () -> Unit) {
    var open by rememberSaveable(key) { mutableStateOf(false) }
    val rotation by animateFloatAsState(if (open) 180f else 0f, label = "expand")
    val expanded = stringResource(if (open) R.string.title_expanded else R.string.title_collapsed)
    Column {
        Row(
            Modifier
                .fillMaxWidth()
                .heightIn(min = 56.dp)
                .semantics { stateDescription = expanded }
                .clickable(role = Role.Button) { open = !open }
                .padding(start = 16.dp, top = 10.dp, end = 12.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) { head() }
            Icon(
                painterResource(R.drawable.ic_expand),
                contentDescription = null,
                modifier = Modifier
                    .padding(start = 8.dp)
                    .size(20.dp)
                    .rotate(rotation),
                tint = MaterialTheme.colorScheme.outline
            )
        }
        if (open)
            Column(
                Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) { body() }
    }
}

// An app with the number of its crashes, which opens its own report; one without a page, like a removed one, does not
@Composable
private fun AppRow(label: String, count: Int, app: XApp?, onApp: (XApp) -> Unit) {
    val nf = remember { NumberFormat.getIntegerInstance() }
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .clickable(enabled = app != null, role = Role.Button) { app?.let(onApp) }
            .padding(start = 14.dp, end = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            label,
            Modifier.weight(1f),
            style = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface)
        )
        Text(
            nf.format(count),
            Modifier.padding(horizontal = 8.dp),
            style = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurfaceVariant)
        )
        if (app != null)
            RowChevron()
    }
}

// Code and the text of the report are from left to right in each language; long lines scroll instead of wrap
@Composable
private fun CodeBlock(text: String) {
    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
        Box(
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                .horizontalScroll(rememberScrollState())
                .padding(12.dp)
        ) {
            Text(
                text,
                style = MaterialTheme.typography.bodySmall.copy(
                    color = MaterialTheme.colorScheme.onSurface,
                    fontFamily = Mono
                ),
                softWrap = false
            )
        }
    }
}

@Composable
private fun Actions(onCopy: () -> Unit, onSave: () -> Unit, onShare: () -> Unit) {
    val labels = listOf(R.string.title_copy, R.string.menu_save, R.string.title_share).map { stringResource(it) }
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelLarge
    val density = LocalDensity.current
    val widest = remember(labels, measurer, style, density) {
        with(density) { labels.maxOf { measurer.measure(it, style, softWrap = false, maxLines = 1).size.width }.toDp() }
    }
    val spacing = 4.dp
    val padding = PaddingValues(horizontal = 8.dp)
    BoxWithConstraints(
        Modifier
            .padding(horizontal = 16.dp, vertical = 14.dp)
            .fillMaxWidth()
            .shadow(6.dp, CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape)
            .padding(horizontal = 6.dp, vertical = 4.dp)
    ) {
        // Three buttons in a row have no room for their icons too on a narrow screen, in some languages or with a large text
        val icons = widest + ActionIcon + ActionIconSpacing + 16.dp <= (maxWidth - spacing * 2) / 3
        Row(
            horizontalArrangement = Arrangement.spacedBy(spacing),
            verticalAlignment = Alignment.CenterVertically
        ) {
            TextButton(onClick = onCopy, modifier = Modifier.weight(1f), contentPadding = padding) {
                ActionLabel(R.drawable.ic_copy, labels[0], icons, MaterialTheme.colorScheme.primary)
            }
            TextButton(onClick = onSave, modifier = Modifier.weight(1f), contentPadding = padding) {
                ActionLabel(R.drawable.ic_download, labels[1], icons, MaterialTheme.colorScheme.primary)
            }
            Button(onClick = onShare, modifier = Modifier.weight(1f), contentPadding = padding) {
                ActionLabel(R.drawable.ic_share, labels[2], icons, MaterialTheme.colorScheme.onPrimary)
            }
        }
    }
}

private val ActionIcon = 18.dp
private val ActionIconSpacing = 8.dp

@Composable
private fun ActionLabel(icon: Int, text: String, icons: Boolean, color: Color) {
    if (icons) {
        Icon(painterResource(icon), contentDescription = null, modifier = Modifier.size(ActionIcon), tint = color)
        Spacer(Modifier.width(ActionIconSpacing))
    }
    val style = MaterialTheme.typography.labelLarge
    Text(
        text,
        style = style,
        color = color,
        // Smaller when the button has no room for it, like a long label in a large font
        autoSize = TextAutoSize.StepBased(minFontSize = style.fontSize * 0.6f, maxFontSize = style.fontSize),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}
