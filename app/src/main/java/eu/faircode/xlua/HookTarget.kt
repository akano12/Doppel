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
import org.json.JSONArray
import org.json.JSONObject

// What a definition with this target would hook, or why nothing: in this app, which has the framework classes, but not the
// classes of other apps, with the resolution of the engine, see XResolver.resolveTarget, so what is found here is what is
// hooked
internal fun describeTarget(
    context: Context,
    className: String,
    member: String,
    params: JSONArray,
    returnType: String
): String {
    val loader = context.classLoader
    var resolving = className // For the message when a class is missing
    try {
        // System services are hooked in their implementation, like the engine does, see XHook.resolveClassName
        val target = XHook.fromJSONObject(
            JSONObject()
                .put("collection", "").put("group", "").put("name", "").put("author", "")
                .put("className", className).put("parameterTypes", JSONArray())
                .put("minSdk", 1).put("luaScript", "")
        )
        target.resolveClassName(context)
        val cls = XResolver.resolveClass(target.resolvedClassName, loader)

        val types = Array(params.length()) { i ->
            resolving = params.getString(i)
            XResolver.resolveClass(resolving, loader)
        }
        resolving = returnType
        val ret = if (returnType.isEmpty()) null else XResolver.resolveClass(returnType, loader)
        resolving = className

        val name = if (member.isEmpty()) null else member
        try {
            return context.getString(
                R.string.title_check_found,
                XResolver.resolveTarget(cls, name, types, ret).toString()
            )
        } catch (ex: Throwable) {
            // Tell when only the return type does not fit
            if (ret != null)
                try {
                    val other = XResolver.resolveTarget(cls, name, types, null)
                    return context.getString(
                        R.string.title_check_return_type,
                        other.toString(),
                        returnType
                    )
                } catch (ignored: Throwable) {
                }
            throw ex
        }
    } catch (ex: Throwable) {
        return when (ex) {
            // The engine refuses a field with parameter types too
            is NoSuchFieldException, is NoSuchMethodException ->
                if (member.startsWith("#") && params.length() > 0)
                    context.getString(R.string.title_check_field_params)
                else
                    context.getString(R.string.title_check_no_member, if (member.isEmpty()) "<init>" else member)
            // field:method with a field which is null or not static
            is NullPointerException -> context.getString(R.string.title_check_no_member, member)
            is ClassNotFoundException, is NoClassDefFoundError ->
                context.getString(R.string.title_check_no_class, resolving)
            else -> context.getString(R.string.msg_error, ex.toString())
        }
    }
}
