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

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

// The text of the problem report of an app and of all apps, and what it takes from the crashes
class ProblemReportTest {
    private val versions = ProblemReport.Versions("2.4 (204)", "17 (SDK 37)", "LSPosed 2.2.1 (7654), API 101")

    private fun crash(
        packageName: String, time: Long, error: String, native: Boolean = false, where: Int = Crashes.WHERE_APP,
        calls: String = "calls of $error"
    ) = Crashes.Crash().also {
        it.packageName = packageName
        it.uid = 10123
        it.version = "1.0 (1)"
        it.time = time
        it.isNative = native
        it.where = where
        it.error = error
        it.calls = calls
    }

    private fun app(
        crashes: List<Crashes.Crash> = emptyList(), debuggable: Boolean = false, failures: List<ProblemReport.Failure> = emptyList()
    ) = ProblemReport.App(
        "Web", "com.example.web", "1.0 (1)", debuggable, 35, false, false, true, 3, 5,
        listOf(
            ProblemReport.Restriction("Get.Location", 4, 4, emptyList()),
            ProblemReport.Restriction("Use.Camera", 1, 2, listOf("Camera.open"))
        ),
        failures, ProblemReport.group(crashes)
    )

    private val abort = "Check failed: code != nullptr java.lang.String android.os.SystemProperties.native_get(java.lang.String)"

    @Test
    fun crashesWithTheSameErrorAreOne() {
        val groups = ProblemReport.group(
            listOf(crash("a", 9, "x"), crash("b", 8, "y"), crash("c", 7, "x"), crash("a", 6, "x"), crash("a", 5, "x", true))
        )
        assertEquals(listOf("x", "y", "x"), groups.map { it.error })
        assertEquals(9L, groups[0].newest.time)
        assertEquals(mapOf("a" to 2, "c" to 1), groups[0].packages)
        assertTrue(groups[2].newest.isNative)
    }

    // Only what was seen to crash an app is told as the cause
    @Test
    fun likelyCause() {
        val debug = crash("a", 1, abort, true, Crashes.WHERE_START)
        assertEquals(ProblemReport.Cause.DEBUG_BUILD, ProblemReport.cause(debug, true))
        assertNull(ProblemReport.cause(debug, false))
        assertNull(ProblemReport.cause(crash("a", 1, abort, true), true))
        assertNull(ProblemReport.cause(crash("a", 1, "java.lang.Error", false, Crashes.WHERE_HOOK), true))
        assertEquals(
            ProblemReport.Cause.INTEGRITY,
            ProblemReport.cause(crash("a", 1, "", true, calls = "signal 11 (SIGSEGV)\n#00 pc 0123 libpairipcore.so"), false)
        )
    }

    @Test
    fun textOfAnApp() {
        val before = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
        try {
            val minute = 60_000L
            val crashes = listOf(
                crash("com.example.web", 3 * minute, abort, true, Crashes.WHERE_START, "signal 6 (SIGABRT)\n#00 abort libc.so"),
                crash("com.example.web", 2 * minute, abort, true, Crashes.WHERE_START)
            )
            val failure = ProblemReport.Failure(
                "Camera.open", listOf("com.example.web"), Crashes.parseHookError("Exception:\na.B: failed\n\nArguments:\n0: secret")
            )
            assertEquals(
                """
                Doppel problem report
                Made: 1970-01-01 00:04

                Doppel: 2.4 (204)
                Android: 17 (SDK 37)
                Framework: LSPosed 2.2.1 (7654), API 101

                App: Web
                Package: com.example.web
                Version: 1.0 (1)
                Debug build: yes
                Target SDK: 35
                System app: no
                Integrity protection: no
                In scope: yes
                Restrictions: 2 of 3 groups, 5 hooks
                Whole groups: Get.Location
                1 of 2 hooks of Use.Camera: Camera.open

                Crashes: 2

                Native crash: $abort
                Version: 1.0 (1)
                Times: 1970-01-01 00:03, 1970-01-01 00:02
                Where: at the start, while Doppel installed the hooks
                signal 6 (SIGABRT)
                #00 abort libc.so
                Likely cause: debug build, which Android checks more than Doppel's hooks can stand

                Failed hooks: 1

                Hook: Camera.open
                a.B: failed

                """.trimIndent(),
                ProblemReport.text(app(crashes, true, listOf(failure)), versions, 4 * minute)
            )
        } finally {
            TimeZone.setDefault(before)
        }
    }

    // Apps without a problem are counted, not named
    @Test
    fun textOfThePhone() {
        val phone = ProblemReport.Phone(
            12, listOf("com.example.notes"), 1,
            listOf(ProblemReport.Failure("WifiInfo.getSSID", listOf("com.example.web"), Crashes.parseHookError("a.B: failed"))),
            ProblemReport.group(listOf(crash("com.example.web", 2, "x"), crash("com.example.gone", 1, "x"))), emptyList(),
            mapOf("com.example.web" to "Web", "com.example.notes" to "Notes", "com.example.fine" to "Fine")
        )
        val text = ProblemReport.text(phone, versions, 0)
        assertTrue(text, text.contains("Restricted apps: 12\nNot in scope: Notes (com.example.notes)\nCustom hooks: 1\n"))
        assertTrue(text, text.contains("Crashes of apps: 2\n\nCrash: x\nApps: Web (com.example.web): 1, com.example.gone: 1\n"))
        assertTrue(text, text.contains("Crashes of Android and Doppel: none recorded\n"))
        assertTrue(text, text.contains("Hook: WifiInfo.getSSID\nApps: Web (com.example.web)\na.B: failed\n"))
        assertFalse(text, text.contains("Fine"))
    }

    // An issue on GitHub has room for 65,536 characters
    @Test
    fun textFitsAnIssue() {
        val calls = (1..60).joinToString("\n") { "x".repeat(80) }
        val crashes = (1..100).map { crash("com.example.web", 1000L - it, "error $it", calls = calls) }
        val text = ProblemReport.text(app(crashes), versions, 0)
        assertTrue(text.length.toString(), text.length < 65_536)
        assertTrue(text, text.contains("\n90 other errors\n"))
        val same = ProblemReport.text(app((1..100).map { crash("com.example.web", 1000L - it, "error") }), versions, 0)
        assertTrue(same, same.contains(" and 90 more\n"))
    }

    @Test
    fun fileNames() {
        assertEquals("doppel-weather-map-1970-01-02.txt", ProblemReport.fileName("Weather / Map!", "a.b", 100_000_000))
        assertEquals("doppel-a.b-1970-01-02.txt", ProblemReport.fileName("…", "a.b", 100_000_000))
        assertEquals("doppel-report-1970-01-02.txt", ProblemReport.fileName(null, null, 100_000_000))
    }

    private fun hook(name: String): XHook = XHook.fromJSON(
        """{"collection": "Privacy", "group": "Get.Location", "name": "$name", "author": "a", "className": "a.B",
            "methodName": "c", "parameterTypes": [], "returnType": "int", "minSdk": 28, "luaScript": ""}"""
    )

    private fun restricted(vararg assigned: Long) = XApp().also { app ->
        app.packageName = "com.example.web"
        app.assignments = assigned.mapIndexed { index, time ->
            XAssignment(hook("hook$index")).also { it.assigned = time }
        }
    }

    // Offered on the page of an app for a crash of the last day, not for one before its restrictions
    @Test
    fun recentCrash() {
        val day = 24 * 60 * 60 * 1000L
        val now = 10 * day
        val crash = crash("com.example.web", now - 1000, "x")
        assertEquals(crash, ProblemReport.recent(listOf(crash), restricted(now - 2000, now - 500), now))
        assertNull(ProblemReport.recent(listOf(crash), restricted(now - 500), now))
        assertNull(ProblemReport.recent(listOf(crash), restricted(), now))
        assertNull(ProblemReport.recent(emptyList(), restricted(1), now))
        assertNull(ProblemReport.recent(listOf(crash("com.example.web", now - day - 1, "x")), restricted(1), now))
        // Unknown when it was restricted, like for former versions
        assertEquals(crash, ProblemReport.recent(listOf(crash), restricted(-1), now))
    }

    @Test
    fun failedHooksOfAllApps() {
        val first = restricted(1, 1)
        val second = restricted(1, 1).also { it.packageName = "com.example.other" }
        first.assignments[0].exception = "a.B: one"
        first.assignments[1].exception = "a.B: two"
        second.assignments[1].exception = "a.B: three"
        val failures = ProblemReport.failures(listOf(first, second))
        assertEquals(listOf("Privacy.hook1", "Privacy.hook0"), failures.map { it.hook })
        assertEquals(listOf("com.example.web", "com.example.other"), failures[0].packages)
        assertEquals("a.B: two", failures[0].error.error)
    }
}
