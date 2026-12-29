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
import android.content.pm.ApplicationInfo
import android.os.Build

// A problem report with its facts, of an app or of the phone, see ProblemReport
internal class Report(
    val app: ProblemReport.App? = null,
    val phone: ProblemReport.Phone? = null,
    val apps: Map<String, XApp> = emptyMap(), // Those which have a page, by package
    val versions: ProblemReport.Versions,
    val text: String,
    val fileName: String
)

private fun versions() = ProblemReport.Versions(
    "${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})",
    "${Build.VERSION.RELEASE} (SDK ${Build.VERSION.SDK_INT})",
    Scope.getFramework()
)

// Null when the app is gone; calls into the service and the framework, like the one of the phone, so not on the main thread
internal fun reportOf(context: Context, packageName: String, uid: Int): Report? {
    val app = Data.getApp(context, packageName, uid) ?: return null
    val hooks = Data.getAvailable(Data.getHooks(context), app, Data.getCollection(context), null)
    val info = Util.getPackageInfo(context.packageManager, packageName, 0)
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

internal fun reportOfPhone(context: Context): Report {
    val apps = Data.getApps(context)
    val restricted = apps.filter { it.assignments.isNotEmpty() }
    val scope = Scope.getScope()
    val collator = Groups.collator()
    val (system, crashes) = Data.getCrashes(context, null)
        .partition { it.packageName == Crashes.SYSTEM_SERVER || it.packageName == BuildConfig.APPLICATION_ID }
    val phone = ProblemReport.Phone(
        restricted = restricted.size,
        outside = restricted.filter { Scope.isMissing(it, scope) }
            .sortedWith { a, b -> collator.compare(a.getLabel(), b.getLabel()) }.map { it.packageName },
        custom = Data.getCustomHooks(context).length(),
        failures = ProblemReport.failures(restricted),
        crashes = ProblemReport.group(crashes),
        system = ProblemReport.group(system),
        labels = apps.associate { it.packageName to it.getLabel() } +
                (BuildConfig.APPLICATION_ID to context.getString(R.string.app_name))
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
