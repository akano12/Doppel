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

import androidx.lifecycle.SavedStateHandle
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// What the log keeps when its screen is recreated, also after the process was killed
class LogStateTest {
    @Test fun filterAndDetailComeBackFromTheSavedState() {
        val saved = SavedStateHandle()
        val state = LogState(saved)
        state.showErrors()
        state.updateDetail("com.example/10123/Get.Location")

        val restored = LogState(saved)
        assertTrue(restored.errorsOnly)
        assertEquals("com.example/10123/Get.Location", restored.detail)

        restored.updateDetail(null)
        assertNull(LogState(saved).detail)
    }

    @Test fun openedRowsAndValuesComeBackFromTheSavedState() {
        val saved = SavedStateHandle()
        val state = LogState(saved)
        state.toggleExpanded("com.example/10123/Get.Location")
        state.toggleExpanded("com.example/10123/Read.Network")
        state.toggleExpanded("com.example/10123/Get.Location")
        state.updateValues("com.example/10123/Read.Network")

        val restored = LogState(saved)
        assertEquals(listOf("com.example/10123/Read.Network"), restored.expanded.toList())
        assertEquals("com.example/10123/Read.Network", restored.values)

        restored.updateValues(null)
        assertNull(LogState(saved).values)
    }

    // Beside the kind of data the class says little, and it would push the method out of the row
    @Test fun hookWithoutItsClass() {
        assertEquals("getInstalledPackages", shortName("IPackageManager.getInstalledPackages"))
        assertEquals("getString/android_id", shortName("Settings.Secure.getString/android_id"))
        assertEquals("query/com.example.data", shortName("ContentResolver.query/com.example.data"))
        assertEquals("custom", shortName("custom"))
    }

    // The errors and a day are not shown at once, and everything is shown again without either
    @Test fun errorsAndDayReplaceEachOther() {
        val saved = SavedStateHandle()
        val state = LogState(saved)
        assertFalse(state.errorsOnly)
        assertNull(state.day)

        state.showErrors()
        state.showDay(1_766_620_800_000)
        val restored = LogState(saved)
        assertFalse(restored.errorsOnly)
        assertEquals(1_766_620_800_000, restored.day)

        restored.showErrors()
        assertNull(LogState(saved).day)
        restored.showAll()
        assertFalse(LogState(saved).errorsOnly)
        assertNull(LogState(saved).day)
    }
}
