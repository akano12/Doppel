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
import java.text.Collator
import java.util.Locale

// The sections of the Apps tab, see AdapterApp.Row.getSection
class AppSectionsTest {
    private fun row(): AdapterApp.Row = AdapterApp.Row().apply {
        app = XApp().apply {
            packageName = "com.example"
            uid = 10123
            installed = NOW - 30 * DAY
            assignments = ArrayList()
        }
        groups = 29
    }

    @Test fun failedHookNeedsAttention() {
        val row = row().apply { restricted = 29; assigned = NOW - HOUR; error = true }
        assertEquals(AdapterApp.Section.ATTENTION, row.getSection(NOW))
    }

    @Test fun newAppWithoutRestrictions() {
        val row = row()
        row.app.installed = NOW - 6 * DAY
        assertEquals(AdapterApp.Section.NEW, row.getSection(NOW))
        row.app.installed = NOW - 8 * DAY
        assertEquals(AdapterApp.Section.ALL, row.getSection(NOW))
    }

    @Test fun newSystemAppIsNotNew() {
        val row = row()
        row.app.installed = NOW - HOUR
        row.app.system = true
        assertEquals(AdapterApp.Section.ALL, row.getSection(NOW))
    }

    @Test fun restrictedNewApp() {
        val row = row().apply { app.installed = NOW - HOUR; restricted = 29; assigned = NOW - HOUR }
        assertEquals(AdapterApp.Section.RECENT, row.getSection(NOW))
    }

    @Test fun recentForOneDay() {
        val row = row().apply { restricted = 3; used = NOW - 23 * HOUR }
        assertEquals(AdapterApp.Section.RECENT, row.getSection(NOW))
        row.used = NOW - 25 * HOUR
        assertEquals(AdapterApp.Section.ALL, row.getSection(NOW))
        row.assigned = -1
        assertEquals(AdapterApp.Section.ALL, row.getSection(NOW))
        row.assigned = NOW - HOUR
        assertEquals(AdapterApp.Section.RECENT, row.getSection(NOW))
        assertEquals(NOW - HOUR, row.getRecent())
    }

    // Nothing is restricted there, whatever was before; unknown is not outside
    @Test fun notRecentOutsideTheScope() {
        val row = row().apply { restricted = 3; used = NOW - HOUR; assigned = NOW - HOUR }
        assertEquals(AdapterApp.Section.ALL, row.withScope(false).getSection(NOW))
        assertEquals(AdapterApp.Section.RECENT, row.withScope(true).getSection(NOW))
        assertEquals(AdapterApp.Section.RECENT, row.withScope(null).getSection(NOW))
        assertEquals(0, AdapterApp.Summary.of(listOf(row.withScope(false)), AdapterApp.Filter.USER, NOW).recent)
        // What failed is still told
        row.error = true
        assertEquals(AdapterApp.Section.ATTENTION, row.withScope(false).getSection(NOW))
    }

    @Test fun unrestrictedAppIgnoresAssignedTime() {
        val row = row().apply { assigned = NOW - HOUR }
        assertEquals(AdapterApp.Section.ALL, row.getSection(NOW))
    }

    private fun hook(group: String, name: String) = XHook.fromJSON(
        "{\"collection\": \"Privacy\", \"group\": \"$group\", \"name\": \"$name\"," +
                " \"author\": \"Test\", \"className\": \"android.location.Location\", \"parameterTypes\": []," +
                " \"minSdk\": 1, \"luaScript\": \"\"}"
    )

    @Test fun assignedFollowsAChange() {
        val location = hook("Get.Location", "LocationManager.getLastKnownLocation")
        val camera = hook("Use.Camera", "Camera.open")
        val other = hook("Read.Clipboard", "ClipboardManager.getPrimaryClip")
        val app = row().app
        val kept = XAssignment(location).apply { used = NOW }
        app.assignments.add(kept)
        app.assignments.add(XAssignment(other))
        val available = listOf(location, camera)
        AdapterApp.setAssigned(app, available, setOf(location.id, camera.id))
        assertEquals(3, app.assignments.size)
        assertTrue(app.assignments.contains(XAssignment(camera)))
        assertEquals(NOW, app.assignments[app.assignments.indexOf(kept)].used)
        AdapterApp.setAssigned(app, available, emptySet())
        assertEquals(listOf(XAssignment(other)), app.assignments)
    }

    @Test fun scopeOfAnApp() {
        val row = row()
        val scope = setOf("com.example", "com.example.other")
        assertEquals(true, Scope.isIn(row.app, scope))
        assertEquals(false, Scope.isIn(row.app, emptySet()))
        // Not known without a framework, and not offered for system server and Doppel itself
        assertNull(Scope.isIn(row.app, null))
        for (name in listOf("android", BuildConfig.APPLICATION_ID))
            assertNull(Scope.isIn(XApp().apply { packageName = name }, scope))
    }

    @Test fun shieldTellsTheScopeAndTheRestrictions() {
        val row = row()
        assertEquals(AdapterApp.Shield.OUTSIDE, row.withScope(false).shield)
        assertEquals(AdapterApp.Shield.OUTSIDE, row.withScope(null).shield)
        assertEquals(AdapterApp.Shield.NONE, row.withScope(true).shield)
        row.restricted = 3
        assertEquals(AdapterApp.Shield.UNSCOPED, row.withScope(false).shield)
        assertEquals(AdapterApp.Shield.SOME, row.withScope(null).shield)
        assertEquals(AdapterApp.Shield.SOME, row.withScope(true).shield)
        row.restricted = 29
        assertEquals(AdapterApp.Shield.UNSCOPED, row.withScope(false).shield)
        assertEquals(AdapterApp.Shield.ALL, row.withScope(true).shield)
    }

    @Test fun onlyARestrictedAppNeedsTheScope() {
        val row = row()
        assertFalse(row.withScope(false).unscoped)
        row.restricted = 3
        assertTrue(row.withScope(false).unscoped)
        assertFalse(row.withScope(true).unscoped)
        assertFalse(row.withScope(null).unscoped)
        assertFalse(row.allRestricted())
        row.restricted = 29
        assertTrue(row.withScope(false).allRestricted())
        // An app no hook is available for
        assertFalse(AdapterApp.Row().allRestricted())
    }

    @Test fun overviewCountsTheFilter() {
        val restrictedRow = row().apply { restricted = 29; used = NOW - HOUR }
        val fresh = row().apply { app.installed = NOW - HOUR }
        val system = row().apply { app.system = true; restricted = 3 }
        val idle = row()
        val rows = listOf(restrictedRow, fresh, system, idle)
        val user = AdapterApp.Summary.of(rows, AdapterApp.Filter.USER, NOW)
        assertEquals(3, user.total)
        assertEquals(1, user.restricted)
        assertEquals(1, user.review)
        assertEquals(1, user.recent)
        assertEquals(33, user.percent)
        val all = AdapterApp.Summary.of(rows, AdapterApp.Filter.ALL, NOW)
        assertEquals(4, all.total)
        assertEquals(2, all.restricted)
        assertEquals(50, all.percent)
        assertEquals(0, AdapterApp.Summary.of(emptyList(), AdapterApp.Filter.ALL, NOW).percent)
    }

    @Test fun allAppsAreSorted() {
        val collator = Collator.getInstance(Locale.ENGLISH)
        val older = row().apply { app.label = "Beta"; restricted = 2; used = NOW - 2 * DAY }
        val newer = row().apply { app.label = "alpha"; app.installed = NOW - DAY; restricted = 2; used = NOW - DAY }
        val never = row().apply { app.label = "Gamma" }
        val rows = arrayListOf(older, newer, never)
        rows.sortWith(AdapterApp.comparator(AdapterApp.Sort.NAME, collator))
        assertEquals(listOf(newer, older, never), rows)
        rows.sortWith(AdapterApp.comparator(AdapterApp.Sort.RECENT, collator))
        assertEquals(listOf(newer, older, never), rows)
        rows.sortWith(AdapterApp.comparator(AdapterApp.Sort.INSTALLED, collator))
        assertEquals(listOf(newer, older, never), rows)
        never.app.installed = older.app.installed
        rows.sortWith(AdapterApp.comparator(AdapterApp.Sort.INSTALLED, collator))
        assertEquals(listOf(newer, older, never), rows)
    }

    @Test fun sectionsAreOrderedOnceForTheRows() {
        val collator = Collator.getInstance(Locale.ENGLISH)
        val failedB = row().apply { app.label = "Beta"; restricted = 2; error = true }
        val failedA = row().apply { app.label = "alpha"; restricted = 2; error = true }
        val olderNew = row().apply { app.label = "Delta"; app.installed = NOW - 3 * DAY }
        val newerNew = row().apply { app.label = "Eta"; app.installed = NOW - DAY }
        val usedEarlier = row().apply { app.label = "Zeta"; restricted = 1; used = NOW - 5 * HOUR }
        val usedLater = row().apply { app.label = "Theta"; restricted = 1; used = NOW - HOUR }
        val idle = row().apply { app.label = "Gamma" }
        val rows = listOf(failedB, olderNew, usedEarlier, idle, newerNew, failedA, usedLater)

        val sections = AdapterApp.bySection(rows, AdapterApp.Sort.NAME, collator, NOW)
        assertEquals(listOf(failedA, failedB), sections.getValue(AdapterApp.Section.ATTENTION))
        assertEquals(listOf(newerNew, olderNew), sections.getValue(AdapterApp.Section.NEW))
        assertEquals(listOf(usedLater, usedEarlier), sections.getValue(AdapterApp.Section.RECENT))
        // All of the rows, also the ones of the other sections, by the sort
        assertEquals(
            listOf("alpha", "Beta", "Delta", "Eta", "Gamma", "Theta", "Zeta"),
            sections.getValue(AdapterApp.Section.ALL).map { it.app.label }
        )

        // The sort of the tab does not change the order of the other sections
        val byInstall = AdapterApp.bySection(rows, AdapterApp.Sort.INSTALLED, collator, NOW)
        assertEquals(listOf(failedA, failedB), byInstall.getValue(AdapterApp.Section.ATTENTION))
        assertEquals(listOf(newerNew, olderNew), byInstall.getValue(AdapterApp.Section.NEW))
        assertEquals(7, byInstall.getValue(AdapterApp.Section.ALL).size)
    }

    companion object {
        private const val NOW = 1_800_000_000_000L
        private const val HOUR = 60 * 60 * 1000L
        private const val DAY = 24 * HOUR
    }
}
