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

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max

// What a problem report tells, of one app or of all restricted apps, and its text. The text is in English, whatever the
// language of the app, since who investigates the problem reads it. It has no real or fake values, identifiers, accounts or
// the model of the device, and names only apps with a problem; see Crashes for what is left of a crash.
internal object ProblemReport {
    private const val MAX_GROUPS = 10 // Different errors with their calls, so the text fits an issue on GitHub
    private const val MAX_TIMES = 10

    // What is known to crash an app
    enum class Cause { DEBUG_BUILD, INTEGRITY }

    class Versions(val doppel: String, val android: String, val framework: String?)

    // The crashes with the same error, the newest first
    class Group(val crashes: List<Crashes.Crash>) {
        val newest: Crashes.Crash get() = crashes.first()
        val error: String get() = newest.error
        val packages: Map<String, Int> = crashes.groupingBy { it.packageName }.eachCount()
    }

    // A hook which failed, with the packages it failed in; the error is the one in the first of them
    class Failure(val hook: String, val packages: List<String>, val error: Crashes.Crash)

    // The hooks of a group which are assigned to an app; the names of the hooks when not all are
    class Restriction(val group: String, val assigned: Int, val total: Int, val hooks: List<String>)

    class App(
        val label: String,
        val packageName: String,
        val version: String?,
        val debuggable: Boolean,
        val targetSdk: Int,
        val system: Boolean,
        val integrity: Boolean, // See Protection
        val inScope: Boolean?, // Null when the framework does not tell
        val groups: Int, // Groups which can be restricted
        val hooks: Int, // Assigned hooks
        val restrictions: List<Restriction>,
        val failures: List<Failure>,
        val crashes: List<Group>
    ) {
        val count: Int get() = crashes.sumOf { it.crashes.size }
        val cause: Cause? get() = crashes.firstOrNull()?.let { cause(it.newest, debuggable) }
    }

    class Phone(
        val restricted: Int, // Restricted apps
        val outside: List<String>, // The packages of those which are not in the scope
        val custom: Int, // Custom definitions of hooks
        val failures: List<Failure>,
        val crashes: List<Group>,
        val system: List<Group>, // Of Android and of Doppel itself
        val labels: Map<String, String>
    ) {
        fun label(packageName: String): String = labels[packageName] ?: packageName
    }

    fun group(crashes: List<Crashes.Crash>): List<Group> =
        crashes.groupBy { it.isNative to it.error }.values.map { Group(it) }

    // Android checks the calls of a debug build more. On the way it looks up the compiled code of a native method, which it
    // does not find for the copy of the method through which the framework calls the original of a hooked one, and stops the
    // app (Android 14 and later). The library of Doppel makes its copies without that, see HookAll in hook_all.inc, so this is
    // left for the methods the framework hooks.
    fun cause(crash: Crashes.Crash, debuggable: Boolean): Cause? = when {
        !crash.isNative -> null
        crash.calls.contains(Protection.LIBRARY) -> Cause.INTEGRITY
        debuggable && crash.where != Crashes.WHERE_APP && crash.error.startsWith("Check failed: code != nullptr") ->
            Cause.DEBUG_BUILD
        else -> null
    }

    // The failed hooks of apps, by hook, those which fail in the most apps first
    fun failures(apps: List<XApp>): List<Failure> {
        val errors = LinkedHashMap<String, Crashes.Crash>()
        val packages = HashMap<String, MutableList<String>>()
        for (app in apps)
            for (assignment in app.assignments) {
                val exception = assignment.exception ?: continue
                if (assignment.id !in errors)
                    errors[assignment.id] = Crashes.parseHookError(exception)
                packages.getOrPut(assignment.id) { ArrayList() }.add(app.packageName)
            }
        return errors.map { Failure(it.key, packages.getValue(it.key), it.value) }
            .sortedWith(compareBy({ -it.packages.size }, { it.hook }))
    }

    fun restrictions(app: XApp, available: List<XHook>): List<Restriction> {
        val total = available.groupingBy { it.group }.eachCount()
        return app.assignments.groupBy { it.group }.toSortedMap().map { (group, assigned) ->
            val all = total[group] ?: assigned.size
            Restriction(group, assigned.size, all, if (assigned.size < all) assigned.map { it.id }.sorted() else emptyList())
        }
    }

    fun text(app: App, versions: Versions, now: Long): String = buildString {
        header(versions, now)
        line("App", app.label)
        line("Package", app.packageName)
        line("Version", app.version ?: "unknown")
        line("Debug build", yes(app.debuggable))
        line("Target SDK", app.targetSdk)
        line("System app", yes(app.system))
        line("Integrity protection", yes(app.integrity))
        line("In scope", app.inScope?.let { yes(it) } ?: "unknown")
        line("Restrictions", "${app.restrictions.size} of ${app.groups} groups, ${app.hooks} hooks")
        // Which ones, unless it is all of them
        val (whole, partial) = app.restrictions.partition { it.hooks.isEmpty() }
        if (whole.isNotEmpty() && whole.size < app.groups)
            line("Whole groups", whole.joinToString { it.group })
        for (each in partial)
            line("${each.assigned} of ${each.total} hooks of ${each.group}", each.hooks.joinToString())
        crashes(app.crashes) { null }
        app.cause?.let { line("Likely cause", describe(it)) }
        failures(app.failures) { null }
    }

    fun text(phone: Phone, versions: Versions, now: Long): String = buildString {
        fun name(packageName: String): String = phone.labels[packageName]?.let { "$it ($packageName)" } ?: packageName

        header(versions, now)
        line("Restricted apps", phone.restricted)
        line("Not in scope", if (phone.outside.isEmpty()) "none" else phone.outside.joinToString { name(it) })
        line("Custom hooks", phone.custom)
        val packages: (Map<String, Int>) -> String = { each ->
            each.entries.joinToString { (packageName, count) -> name(packageName) + ": " + count }
        }
        crashes(phone.crashes, "Crashes of apps", packages)
        crashes(phone.system, "Crashes of Android and Doppel", packages)
        failures(phone.failures) { each -> each.joinToString { name(it) } }
    }

    private fun describe(cause: Cause) = when (cause) {
        Cause.DEBUG_BUILD -> "debug build, which Android checks more than Doppel's hooks can stand"
        Cause.INTEGRITY -> "integrity protection of Google Play, which reacts to the framework"
    }

    private fun StringBuilder.header(versions: Versions, now: Long) {
        append("Doppel problem report\n")
        line("Made", format(now))
        append('\n')
        line("Doppel", versions.doppel)
        line("Android", versions.android)
        line("Framework", versions.framework ?: "unknown")
        append('\n')
    }

    private fun StringBuilder.crashes(
        groups: List<Group>,
        title: String = "Crashes",
        packages: (Map<String, Int>) -> String?
    ) {
        append('\n')
        line(title, if (groups.isEmpty()) "none recorded" else groups.sumOf { it.crashes.size })
        for (group in groups.take(MAX_GROUPS)) {
            val crash = group.newest
            append('\n')
            line(if (crash.isNative) "Native crash" else "Crash", crash.error)
            packages(group.packages)?.let { line("Apps", it) }
            line("Version", group.crashes.mapNotNull { it.version }.distinct().take(MAX_TIMES).joinToString().ifEmpty { "unknown" })
            line("Times", group.crashes.take(MAX_TIMES).joinToString { format(it.time) } +
                    (if (group.crashes.size > MAX_TIMES) " and ${group.crashes.size - MAX_TIMES} more" else ""))
            line("Where", when (crash.where) {
                Crashes.WHERE_START -> "at the start, while Doppel installed the hooks"
                Crashes.WHERE_HOOK -> "in a call which Doppel hooks"
                else -> "no code of Doppel in the calls"
            })
            if (crash.calls.isNotEmpty())
                append(crash.calls).append('\n')
        }
        if (groups.size > MAX_GROUPS)
            append("\n${groups.size - MAX_GROUPS} other errors\n")
    }

    private fun StringBuilder.failures(failures: List<Failure>, packages: (List<String>) -> String?) {
        append('\n')
        line("Failed hooks", if (failures.isEmpty()) "none" else failures.size)
        for (failure in failures.take(MAX_GROUPS)) {
            append('\n')
            line("Hook", failure.hook)
            packages(failure.packages)?.let { line("Apps", it) }
            append(failure.error.calls.ifEmpty { failure.error.error }).append('\n')
        }
        if (failures.size > MAX_GROUPS)
            append("\nOther failed hooks: ").append(failures.drop(MAX_GROUPS).joinToString { it.hook }).append('\n')
    }

    private fun StringBuilder.line(name: String, value: Any) {
        append(name).append(": ").append(value).append('\n')
    }

    private fun yes(value: Boolean) = if (value) "yes" else "no"

    private fun format(time: Long): String = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.ROOT).format(Date(time))

    // Like doppel-weather-2026-12-25.txt; an app whose label has no letters is named after its package
    fun fileName(label: String?, packageName: String?, now: Long): String {
        val name = label?.lowercase(Locale.ROOT)?.replace(Regex("[^\\p{L}\\p{N}]+"), "-")?.trim('-')?.take(40)
        return "doppel-" + (if (name.isNullOrEmpty()) packageName ?: "report" else name) + "-" +
                SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(Date(now)) + ".txt"
    }

    // The newest crash of the last day of an app which was restricted already then, to offer a report on its page
    fun recent(crashes: List<Crashes.Crash>, app: XApp, now: Long): Crashes.Crash? {
        val since = app.assignments.minOfOrNull { it.assigned } ?: return null
        return crashes.firstOrNull()?.takeIf { it.time in max(since, now - DAY)..now }
    }

    private const val DAY = 24 * 60 * 60 * 1000L
}
