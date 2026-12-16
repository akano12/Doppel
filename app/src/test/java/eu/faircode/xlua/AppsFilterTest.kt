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

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Test

// The rows the filter and the search of the Apps tab show, which the bulk action changes, see AppsState.shownRows;
// and the sections collapsed at first
class AppsFilterTest {
    private fun row(name: String, uid: Int, system: Boolean, restricted: Int, unscoped: Boolean = false) =
        AdapterApp.Row().apply {
            app = XApp().apply {
                packageName = "com.example.$name"
                label = name.replaceFirstChar { it.uppercase() }
                this.uid = uid
                this.system = system
                assignments = ArrayList()
            }
            groups = 29
            this.restricted = restricted
            this.unscoped = unscoped
        }

    private val rows = listOf(
        row("maps", 10100, system = false, restricted = 29),
        row("chat", 10101, system = false, restricted = 0),
        row("camera", 10102, system = true, restricted = 3),
        row("clock", 10103, system = true, restricted = 0),
        row("shop", 10104, system = false, restricted = 29, unscoped = true)
    )

    private fun shown(filter: AdapterApp.Filter, query: String): List<String> =
        AppsState(Prefs(mapOf("apps_filter" to filter.name))).apply {
            rows = this@AppsFilterTest.rows
            this.query = query
        }.shownRows().map { it.app.label }

    @Test fun filterAlone() {
        assertEquals(listOf("Maps", "Chat", "Shop"), shown(AdapterApp.Filter.USER, ""))
        assertEquals(listOf("Camera", "Clock"), shown(AdapterApp.Filter.SYSTEM, ""))
        assertEquals(5, shown(AdapterApp.Filter.ALL, "").size)
    }

    // An app outside the framework scope is not restricted, also for the search
    @Test fun restrictedAndUnrestricted() {
        assertEquals(listOf("Maps", "Camera"), shown(AdapterApp.Filter.ALL, "!"))
        assertEquals(listOf("Chat", "Clock", "Shop"), shown(AdapterApp.Filter.ALL, "?"))
    }

    @Test fun systemAndUser() {
        assertEquals(listOf("Camera", "Clock"), shown(AdapterApp.Filter.ALL, "#"))
        assertEquals(listOf("Maps", "Chat", "Shop"), shown(AdapterApp.Filter.ALL, "@"))
        assertEquals(listOf("Camera"), shown(AdapterApp.Filter.ALL, "!#"))
        assertEquals(listOf("Chat", "Shop"), shown(AdapterApp.Filter.ALL, " ?@ "))
        // Within the filter only
        assertEquals(emptyList<String>(), shown(AdapterApp.Filter.USER, "#"))
    }

    @Test fun textAndUid() {
        assertEquals(listOf("Camera"), shown(AdapterApp.Filter.ALL, "CAM"))
        assertEquals(listOf("Clock"), shown(AdapterApp.Filter.ALL, "?#CL"))
        assertEquals(listOf("Chat"), shown(AdapterApp.Filter.ALL, "10101"))
        assertEquals(listOf("Maps"), shown(AdapterApp.Filter.ALL, "com.example.maps"))
        assertEquals(emptyList<String>(), shown(AdapterApp.Filter.ALL, "!chat"))
    }

    // A first start shows its apps: all apps is the only section then
    @Test fun noSectionCollapsedAtFirst() {
        assertEquals(emptyList<AdapterApp.Section>(), AppsState(Prefs(emptyMap())).collapsed.toList())
        assertEquals(listOf(AdapterApp.Section.ALL), AppsState(Prefs(mapOf("apps_collapsed" to "ALL"))).collapsed.toList())
    }

    // Read only: AppsState reads the filter, the sort and the collapsed sections
    private class Prefs(private val values: Map<String, String>) : SharedPreferences {
        override fun getString(key: String?, defValue: String?): String? = values[key] ?: defValue
        override fun getAll(): Map<String, *> = values
        override fun getStringSet(key: String?, defValues: Set<String>?): Set<String>? = defValues
        override fun getInt(key: String?, defValue: Int): Int = defValue
        override fun getLong(key: String?, defValue: Long): Long = defValue
        override fun getFloat(key: String?, defValue: Float): Float = defValue
        override fun getBoolean(key: String?, defValue: Boolean): Boolean = defValue
        override fun contains(key: String?): Boolean = values.containsKey(key)
        override fun edit(): SharedPreferences.Editor = throw UnsupportedOperationException()
        override fun registerOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
        override fun unregisterOnSharedPreferenceChangeListener(l: SharedPreferences.OnSharedPreferenceChangeListener?) {}
    }
}
