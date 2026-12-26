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

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.nio.charset.StandardCharsets
import java.util.UUID

// What is entered in the hook editor: read from a definition with fill and written back as one with toDefinition. The number
// fields hold plain digits, not numbers in the format of the language
internal class HookForm {
    companion object {
        // Of a new definition; the group is a name like the ones of the built-in definitions, not text which is translated
        private const val GROUP_DEFAULT = "Custom"
        private const val AUTHOR_DEFAULT = "me"
        private const val TEMPLATE_SCRIPT = "function after(hook, param)\n" +
                "    local result = param:getResult()\n" +
                "    if result == nil then\n" +
                "        return false\n" +
                "    end\n" +
                "\n" +
                "    local fake = 'private'\n" +
                "    param:setResult(fake)\n" +
                "    return true, result, fake\n" +
                "end\n"

        private val SPACES = Regex("\\s+")

        // The number in a field, or what an empty field stands for; null for what is no number
        fun number(text: String, empty: Int): Int? {
            val trimmed = text.trim()
            return if (trimmed.isEmpty()) empty else trimmed.toIntOrNull()
        }

        private fun join(jarray: JSONArray?): String =
            if (jarray == null) "" else (0 until jarray.length()).joinToString(", ") { jarray.optString(it) }

        private fun split(value: String): JSONArray = JSONArray(Util.split(value))
    }

    var collection by mutableStateOf("")
    var group by mutableStateOf("")
    var name by mutableStateOf("")
    var author by mutableStateOf("")
    var version by mutableStateOf("")
    var description by mutableStateOf("")
    var className by mutableStateOf("")
    var method by mutableStateOf("")
    var params by mutableStateOf("")
    var returnType by mutableStateOf("")
    var minSdk by mutableStateOf("")
    var maxSdk by mutableStateOf("")
    var minApk by mutableStateOf("")
    var maxApk by mutableStateOf("")
    var exclude by mutableStateOf("")
    var settings by mutableStateOf("")
    var script by mutableStateOf("")

    var enabled by mutableStateOf(false)
    var optional by mutableStateOf(false)
    var usage by mutableStateOf(false)
    var notify by mutableStateOf(false)

    // The text fields and the switches, by the names the state of the screen is saved with
    val texts = listOf(
        ::collection, ::group, ::name, ::author, ::version, ::description, ::className, ::method, ::params,
        ::returnType, ::minSdk, ::maxSdk, ::minApk, ::maxApk, ::exclude, ::settings, ::script
    )
    val switches = listOf(::enabled, ::optional, ::usage, ::notify)

    val versionNumber: Int? get() = number(version, 0)
    val minSdkNumber: Int? get() = number(minSdk, 1)
    val maxSdkNumber: Int? get() = number(maxSdk, 999)
    val minApkNumber: Int? get() = number(minApk, 0)
    val maxApkNumber: Int? get() = number(maxApk, Int.MAX_VALUE)

    val parameterTypes: JSONArray get() = split(params)

    // What a new definition starts with
    fun fillNew() {
        collection = Util.COLLECTION_DEFAULT
        group = GROUP_DEFAULT
        author = AUTHOR_DEFAULT
        version = "1"
        minSdk = "1"
        enabled = true
        usage = true
        script = TEMPLATE_SCRIPT
    }

    fun fill(jhook: JSONObject) {
        collection = jhook.optString("collection")
        group = jhook.optString("group")
        name = jhook.optString("name")
        author = jhook.optString("author")
        version = jhook.optInt("version", 0).toString()
        description = jhook.optString("description", "")
        className = jhook.optString("className")
        method = jhook.optString("methodName", "")
        params = join(jhook.optJSONArray("parameterTypes"))
        returnType = jhook.optString("returnType", "")
        minSdk = jhook.optInt("minSdk", 1).toString()
        maxSdk = jhook.optInt("maxSdk", 999).toString()
        minApk = jhook.optInt("minApk", 0).let { if (it == 0) "" else it.toString() }
        maxApk = jhook.optInt("maxApk", Int.MAX_VALUE).let { if (it == Int.MAX_VALUE) "" else it.toString() }
        exclude = jhook.optString("excludePackages", "")
        settings = join(jhook.optJSONArray("settings"))
        enabled = jhook.optBoolean("enabled", true)
        optional = jhook.optBoolean("optional", false)
        usage = jhook.optBoolean("usage", true)
        notify = jhook.optBoolean("notify", false)
        script = jhook.optString("luaScript")
    }

    // The definition as entered. What the form does not have, like deoptimize, stays as it is in the definition which is
    // edited, null for a new one. The numbers have to be valid
    fun toDefinition(edited: JSONObject?): JSONObject {
        // Null for what is left out of the definition
        val entered = linkedMapOf(
            "collection" to collection.trim(),
            "group" to group.trim(),
            "name" to name.trim(),
            "author" to author.trim(),
            "version" to checkNotNull(versionNumber),
            "description" to description.ifBlank { null },
            "className" to className.trim(),
            "methodName" to method.trim().ifEmpty { null },
            "parameterTypes" to parameterTypes,
            "returnType" to returnType.trim().ifEmpty { null },
            "minSdk" to checkNotNull(minSdkNumber),
            "maxSdk" to checkNotNull(maxSdkNumber),
            "minApk" to checkNotNull(minApkNumber),
            "maxApk" to checkNotNull(maxApkNumber),
            "excludePackages" to exclude.replace(SPACES, "").ifEmpty { null },
            "enabled" to enabled,
            "optional" to optional,
            "usage" to usage,
            "notify" to notify,
            "luaScript" to script,
            "settings" to split(settings).takeIf { it.length() > 0 }
        )
        val jhook = JSONObject()
        for ((key, value) in entered)
            if (value != null)
                jhook.put(key, value)
        if (edited != null)
            for (key in edited.keys())
                if (key !in entered)
                    jhook.put(key, edited.get(key))
        return jhook
    }

    // All fields and switches, to tell whether something was changed, as a digest: the text has the script, which the
    // state of its field has already, and the saved state of a screen is limited to about 1 MB
    fun digest(): String {
        val text = StringBuilder()
        for (field in texts)
            text.append(field.get()).append('\u0000')
        for (field in switches)
            text.append(field.get())
        return UUID.nameUUIDFromBytes(text.toString().toByteArray(StandardCharsets.UTF_8)).toString()
    }
}
