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
import org.junit.Rule
import org.junit.Test
import org.json.JSONArray
import org.json.JSONObject

// The groups an app can have hooks of, made once per load (AdapterApp.Availability), are those of going through all
// hooks for the app, like the Apps tab did
class AvailabilityTest {
    @get:Rule
    val sdk = SdkRule()

    private fun hook(
        group: String,
        name: String,
        collection: String = "Privacy",
        exclude: String? = null,
        enabled: Boolean = true,
        minSdk: Int = 28
    ): XHook {
        val json = JSONObject()
            .put("collection", collection)
            .put("group", group)
            .put("name", name)
            .put("author", "Test")
            .put("className", "android.location.Location")
            .put("parameterTypes", JSONArray())
            .put("minSdk", minSdk)
            .put("enabled", enabled)
            .put("luaScript", "")
        if (exclude != null)
            json.put("excludePackages", exclude)
        return XHook.fromJSONObject(json)
    }

    // Every hook for the app, like the summary before the availability
    private fun naive(hooks: List<XHook>, collection: List<String>, packageName: String): Set<String> =
        hooks.filter { it.isAvailable(packageName, collection) }.mapTo(HashSet()) { it.group }

    @Test
    fun sameGroupsAsEachHook() {
        sdk.set(33)
        val hooks = listOf(
            hook("Get.Location", "a"),
            // Leaves out Google apps, a group of its own and one with a hook which leaves out none
            hook("Read.Identifiers", "b", exclude = "com\\.google\\..*"),
            hook("Get.Applications", "c", exclude = "com\\.google\\..*"),
            hook("Get.Applications", "d"),
            // Leaves out one app with two patterns
            hook("Use.Tracking", "e", exclude = "com\\.example\\.one, org\\..*"),
            // Not available for any app: disabled, of another collection, of a later Android version
            hook("Read.Clipboard", "f", enabled = false),
            hook("Use.Analytics", "g", collection = "Other"),
            hook("Read.Network", "h", minSdk = 35)
        )
        val collection = listOf("Privacy")
        val availability = AdapterApp.Availability(hooks, collection)
        for (packageName in listOf("com.google.android.gms", "com.example.one", "com.example.two", "org.example", "android"))
            assertEquals(packageName, naive(hooks, collection, packageName), availability.groups(packageName))
        assertEquals(
            setOf("Get.Location", "Get.Applications", "Use.Tracking"),
            availability.groups("com.google.android.gms")
        )
        assertEquals(setOf("Get.Location", "Read.Identifiers", "Get.Applications"), availability.groups("com.example.one"))
    }

    @Test
    fun summaryCountsTheGroups() {
        sdk.set(33)
        val hooks = listOf(hook("Get.Location", "a"), hook("Read.Identifiers", "b", exclude = "com\\.example\\..*"))
        val app = XApp().apply {
            packageName = "com.example.app"
            uid = 10123
            assignments = arrayListOf(XAssignment(hooks[0]))
        }
        val row = AdapterApp.Row.summarize(app, AdapterApp.Availability(hooks, listOf("Privacy")))
        assertEquals(1, row.groups)
        assertEquals(1, row.restricted)
    }
}
