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

import org.json.JSONArray
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// What is entered in Fake values and what is saved of it
class ValuesFormTest {
    private val email = field("value.email")
    private val latitude = field("location.latitude")
    private val accuracy = field("location.accuracy")
    private val location = field("location.type")
    private val timezone = field(TimeZones.SETTING)
    private val serial = field(FakeIds.SERIAL)
    private val serialMode = FakeIds.SERIAL + FakeIds.MODE

    private fun field(key: String): ValueField = ValueFields.of(key)!!

    private fun ofAllApps(vararg saved: Pair<String, String>) =
        ValuesForm(true).apply { show(mapOf(*saved), emptyMap(), emptyMap(), emptyList()) }

    private fun ofApp(saved: Map<String, String> = emptyMap(), all: Map<String, String> = emptyMap(), boot: Map<String, String> = emptyMap()) =
        ValuesForm(false).apply { show(saved, all, boot, emptyList()) }

    @Test fun nothingEnteredChangesNothing() {
        assertTrue(ofAllApps("value.email" to "a@b", serialMode to FakeIds.BOOT).changes().isEmpty())
        assertTrue(ofApp(mapOf(FakeIds.SERIAL to "ABC123"), mapOf("value.email" to "a@b")).changes().isEmpty())
        assertTrue(ValuesForm(true).changes().isEmpty())
    }

    // Trimmed, numbers with a decimal point, and null for an emptied field, which removes the value
    @Test fun changes() {
        val form = ofAllApps("value.email" to "a@b", "location.latitude" to "1.5")
        form.enter(email, " a@b ")
        form.enter(latitude, "1,5")
        assertTrue(form.changes().isEmpty())
        form.enter(email, " ")
        form.enter(latitude, " 48,1 ")
        assertEquals(mapOf("value.email" to null, "location.latitude" to "48.1"), form.changes())
        assertEquals(2, form.changedCount())
    }

    // An identifier with its mode is one value
    @Test fun valueAndModeCountOnce() {
        val form = ofApp()
        form.setOwn(serial, true)
        form.enter(serial, "ABC123")
        assertEquals(mapOf(FakeIds.SERIAL to "ABC123", serialMode to FakeIds.FIXED), form.changes())
        assertEquals(1, form.changedCount())
    }

    @Test fun ownTextOfAnApp() {
        val form = ofApp(all = mapOf("value.email" to "all@b"))
        assertFalse(form.isOwn(email))
        assertEquals("all@b", form.inherited(email))

        // Switched on and still empty: open, with the keyboard, and nothing to save
        form.setOwn(email, true)
        assertTrue(form.isOwn(email))
        assertEquals(email.key, form.focus)
        assertTrue(email.key in form.expanded)
        assertTrue(form.changes().isEmpty())

        form.enter(email, "app@b")
        assertEquals(1, form.ownCount())
        form.setOwn(email, false)
        assertFalse(form.isOwn(email))
        assertFalse(email.key in form.expanded)
        assertTrue(form.changes().isEmpty())
    }

    // The choice of all apps, else the first one which is a value
    @Test fun ownChoiceOfAnApp() {
        val form = ofApp(all = mapOf("location.type" to "coarse"))
        form.setOwn(location, true)
        assertEquals("coarse", form.value(location))
        form.setOwn(location, false)
        assertNull(form.value(location))
        assertEquals("set", ofApp().apply { setOwn(location, true) }.value(location))
    }

    // What was entered stays until it is saved, so it is there again when the identifier is switched on again
    @Test fun identifierSwitchedOffKeepsItsText() {
        val form = ofApp(mapOf(FakeIds.SERIAL to "ABC123"))
        assertTrue(form.isOwn(serial))
        form.setOwn(serial, false)
        assertEquals(FakeIds.INHERIT, form.mode(serial))
        assertEquals(mapOf(FakeIds.SERIAL to null, serialMode to null), form.changes())
        form.setOwn(serial, true)
        assertEquals("ABC123", form.draft(serial))
        assertTrue(form.changes().isEmpty())
    }

    @Test fun bootModeChosenLastIsKept() {
        val form = ofAllApps(serialMode to FakeIds.BOOT_ALL)
        form.setMode(serial, FakeIds.FIXED)
        form.setBootMode(serial)
        assertEquals(FakeIds.BOOT_ALL, form.mode(serial))
        assertEquals(FakeIds.BOOT, ofAllApps().apply { setBootMode(serial) }.mode(serial))
    }

    // The value the service made is of the mode which is saved
    @Test fun bootValue() {
        val form = ofApp(mapOf(serialMode to FakeIds.BOOT), boot = mapOf(FakeIds.SERIAL to "BOOT123"))
        assertEquals("BOOT123", form.bootValue(serial))
        form.setMode(serial, FakeIds.BOOT_ALL)
        assertNull(form.bootValue(serial))
    }

    // Like after saving, or when the values of all apps were changed on another screen
    @Test fun whatIsEnteredStaysWithANewLoad() {
        val form = ofApp()
        form.enter(email, "app@b")
        form.setOwn(serial, true)
        form.enter(serial, "ABC123")
        form.show(mapOf("value.email" to "app@b"), mapOf("location.latitude" to "5"), emptyMap(), emptyList())
        assertEquals("5", form.inherited(latitude))
        assertEquals(mapOf(FakeIds.SERIAL to "ABC123", serialMode to FakeIds.FIXED), form.changes())
    }

    @Test fun restoredAfterTheScreenIsCreatedAgain() {
        val before = ofApp(mapOf("value.email" to "a@b", FakeIds.SERIAL to "ABC123"))
        before.enter(email, "")
        before.setMode(serial, FakeIds.BOOT)
        before.setOwn(latitude, true)

        val form = ValuesForm(false)
        form.restore(before.changes(), before.expanded, before.switchedOn())
        // Also when the screen is created again before the values are loaded
        assertEquals(before.changes(), form.changes())
        assertEquals(before.switchedOn(), form.switchedOn())
        assertEquals(0, form.changedCount())

        form.show(mapOf("value.email" to "a@b", FakeIds.SERIAL to "ABC123"), emptyMap(), emptyMap(), emptyList())
        assertEquals(before.changes(), form.changes())
        assertEquals(before.expanded, form.expanded)
        assertTrue(form.isOwn(latitude))
        assertFalse(form.isOwn(email))
    }

    @Test fun discard() {
        val form = ofApp(mapOf("value.email" to "a@b"))
        form.enter(email, "x")
        form.setOwn(latitude, true)
        form.setMode(serial, FakeIds.BOOT)
        assertFalse(form.validate())
        form.discard()
        assertNull(form.invalid)
        assertTrue(form.changes().isEmpty())
        assertEquals("a@b", form.draft(email))
        assertEquals(1, form.ownCount())
    }

    // The first one in the order of the screen is opened and takes the keyboard, and is no longer marked once it changes
    @Test fun invalidValue() {
        val form = ofAllApps()
        form.enter(latitude, "91")
        form.enter(email, "x")
        assertFalse(form.validate())
        assertEquals(email.key, form.invalid)
        assertEquals(email.key, form.focus)
        assertTrue(email.key in form.expanded)
        form.enter(email, "a@b")
        assertNull(form.invalid)
        assertFalse(form.validate())
        assertEquals(latitude.key, form.invalid)
        form.enter(latitude, "-90")
        assertTrue(form.validate())
    }

    // Neither a value saved before nor the hidden text of an identifier which is not fixed stops saving the others
    @Test fun notChecked() {
        val form = ofAllApps("value.timezone" to "Mars/Olympus")
        form.enter(serial, "ABC")
        assertFalse(form.validate())
        form.setMode(serial, FakeIds.BOOT)
        assertTrue(form.validate())
        form.enter(timezone, "Mars/Other")
        assertFalse(form.validate())
    }

    // The coordinates are for a fixed location, the accuracy for a coarse one, also when all apps have the type
    @Test fun usedWithTheLocationType() {
        val form = ofApp(all = mapOf("location.type" to "coarse"))
        assertFalse(form.isUsed(latitude))
        assertTrue(form.isUsed(accuracy))
        form.enter(location, "set")
        assertTrue(form.isUsed(latitude))
        assertFalse(form.isUsed(accuracy))
        assertTrue(form.isUsed(email))
    }

    @Test fun settingOfACustomDefinition() {
        val form = ValuesForm(true)
        form.show(mapOf("my.setting" to "1"), emptyMap(), emptyMap(), listOf("my.setting"))
        val custom = form.sections.last().fields.single()
        assertEquals("1", form.value(custom))
        form.enter(custom, "2")
        assertTrue(form.validate())
        assertEquals(mapOf("my.setting" to "2"), form.changes())
    }

    // Each setting of the built-in definitions has a field, and each field a definition which reads it
    @Test fun builtinSettingsHaveAField() {
        val definitions = JSONArray(HookDefinitionsTest.readLikeAndroid(File("src/main/assets/hooks.json")))
        val readers = LoadedValues.readersOf(List(definitions.length()) { XHook.fromJSONObject(definitions.getJSONObject(it)) })
        assertEquals(emptySet<String>(), LoadedValues.customOf(readers.keys))
        assertEquals(listOf("Use.Tracking"), readers[Operators.SETTING])
        for (field in ValueFields.sections(emptyList()).flatMap { it.fields })
            assertTrue(field.key, field.key in readers)
        assertEquals(setOf("my.setting"), LoadedValues.customOf(readers.keys + "my.setting"))
    }
}
