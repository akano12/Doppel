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
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

// What the hook editor reads from a definition and writes back
class HookFormTest {
    // With a value which is not the default for every property a definition can have
    private val full = JSONObject()
        .put("collection", "Mine").put("group", "Read.Something").put("name", "Some.thing").put("author", "someone")
        .put("version", 7).put("description", "What it does").put("className", "com.example.Some").put("methodName", "get")
        .put("parameterTypes", JSONArray(listOf("int", "java.lang.String"))).put("returnType", "long")
        .put("minSdk", 28).put("maxSdk", 36).put("minApk", 5).put("maxApk", 90)
        .put("excludePackages", "com.example.a,com\\.example\\.b.*")
        .put("enabled", false).put("optional", true).put("usage", false).put("notify", true)
        .put("luaScript", "function after(hook, param)\nend\n")
        .put("settings", JSONArray(listOf("value.one", "value.two")))
        .put("deoptimize", JSONArray(listOf("com.example.Some.call")))

    private fun editable(definition: JSONObject): JSONObject = Data.toEditable(XHook.fromJSONObject(definition))

    private fun form(definition: JSONObject) = HookForm().apply { fill(definition) }

    // To compare definitions, which JSONObject and JSONArray do not do by what they hold
    private fun values(definition: JSONObject): Map<String, Any> = definition.keys().asSequence().associateWith { key ->
        definition.get(key).let { value -> if (value is JSONArray) List(value.length()) { value.get(it) } else value }
    }

    private fun assertSame(expected: JSONObject, actual: JSONObject) = assertEquals(values(expected), values(actual))

    // A property which XHook writes for each definition has to be added here, and so is checked below
    @Test fun fullDefinitionHasEveryProperty() {
        assertSame(full, editable(full))
    }

    @Test fun savedAsLoaded() = assertSame(full, form(full).toDefinition(full))

    @Test fun builtinDefinitionsSavedAsLoaded() {
        val definitions = JSONArray(HookDefinitionsTest.readLikeAndroid(File("src/main/assets/hooks.json")))
        assertTrue(definitions.length() > 3000)
        for (i in 0 until definitions.length()) {
            val definition = editable(definitions.getJSONObject(i))
            assertSame(definition, form(definition).toDefinition(definition))
        }
    }

    // Also one which only a later version knows
    @Test fun keepsWhatItHasNoFieldFor() {
        val later = JSONObject(full.toString()).put("later", "kept")
        val saved = form(later).apply { name = "Other" }.toDefinition(later)
        assertEquals("kept", saved.getString("later"))
        assertEquals("com.example.Some.call", saved.getJSONArray("deoptimize").getString(0))
        assertEquals("Other", saved.getString("name"))
    }

    // Each field on its own, so none is written to the property of another or left out
    @Test fun everyFieldIsSaved() {
        val properties = HashSet<String>()
        for (index in form(full).texts.indices) {
            val form = form(full)
            val field = form.texts[index]
            field.set(if (field.get().toIntOrNull() == null) "changed" else "55")
            properties += onlyChange(form, field.name)
        }
        for (index in form(full).switches.indices) {
            val form = form(full)
            val field = form.switches[index]
            field.set(!field.get())
            properties += onlyChange(form, field.name)
        }
        assertEquals(values(full).keys - "deoptimize", properties)
    }

    private fun onlyChange(form: HookForm, field: String): String {
        assertNotEquals(field, form(full).digest(), form.digest())
        val before = values(full)
        val saved = values(form.toDefinition(full))
        assertEquals(field, before.keys, saved.keys)
        return before.keys.filter { before[it] != saved[it] }.also { assertEquals(field, 1, it.size) }.single()
    }

    // An emptied field does not keep what the definition had
    @Test fun emptyFields() {
        val form = form(full)
        form.texts.filter { it.name in listOf("description", "method", "params", "returnType", "exclude", "settings") }
            .forEach { it.set(" ") }
        form.texts.filter { it.name in listOf("version", "minSdk", "maxSdk", "minApk", "maxApk") }.forEach { it.set("") }
        val saved = form.toDefinition(full)
        for (left in listOf("description", "methodName", "returnType", "excludePackages", "settings"))
            assertFalse(left, saved.has(left))
        assertEquals(0, saved.getJSONArray("parameterTypes").length())
        assertEquals(listOf(0, 1, 999, 0, Int.MAX_VALUE), listOf("version", "minSdk", "maxSdk", "minApk", "maxApk").map(saved::getInt))
    }

    @Test fun trimsAndSplits() {
        val form = form(full)
        form.className = " com.example.Other "
        form.params = " int ,, long "
        form.exclude = " a.b , c.d "
        val saved = form.toDefinition(full)
        assertEquals("com.example.Other", saved.getString("className"))
        assertEquals(listOf("int", "long"), values(saved)["parameterTypes"])
        assertEquals("a.b,c.d", saved.getString("excludePackages"))
    }

    @Test fun numbers() {
        assertEquals(12, HookForm.number(" 12 ", 1))
        assertEquals(1, HookForm.number(" ", 1))
        assertNull(HookForm.number("99999999999", 1))
        assertNull(HookForm.number("1.5", 1))
        assertThrows(IllegalStateException::class.java) { form(full).apply { maxSdk = "x" }.toDefinition(full) }
    }

    @Test fun newDefinition() {
        val form = HookForm().apply { fillNew() }
        val before = form.digest()
        form.name = "Some.thing"
        form.className = "com.example.Some"
        assertNotEquals(before, form.digest())
        val saved = form.toDefinition(null)
        XHook.fromJSONObject(saved).validate()
        assertTrue(saved.getBoolean("enabled") && saved.getBoolean("usage"))
        assertFalse(saved.has("deoptimize"))
    }
}
