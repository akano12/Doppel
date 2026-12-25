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
import org.junit.Assert.assertTrue
import org.junit.Test

// What is turned on in the screen of an app outside the scope, which is restricted once the framework adds the app
class AppScopeTest {
    private val state = AppState("com.example", 10123)

    private fun hook(name: String) = XHook.fromJSON(
        """{"collection":"Test","group":"Test","name":"$name","author":"Test","className":"java.lang.Object",""" +
                """"methodName":"toString","parameterTypes":[],"returnType":"java.lang.String","minSdk":1,"luaScript":""}"""
    )

    @Test fun onlyOutsideWhenTheScopeIsKnown() {
        assertFalse(state.outside)
        state.tellScope(false)
        assertTrue(state.outside)
        state.tellScope(true)
        assertFalse(state.outside)
    }

    @Test fun hooksWaitForTheApproval() {
        val first = hook("a")
        val second = hook("b")
        state.wait(listOf(first))
        state.wait(listOf(first, second))
        // Reading the scope while the request is open changes nothing
        assertEquals(emptySet<String>(), state.tellScope(false))
        assertTrue(state.asked)
        assertEquals(setOf(first.id, second.id), state.waiting)
        assertEquals(setOf(first.id, second.id), state.tellScope(true))
        assertFalse(state.asked)
        // Not once more
        assertEquals(emptySet<String>(), state.tellScope(true))
    }

    @Test fun declinedHooksAreForgotten() {
        state.wait(listOf(hook("a")))
        state.stopWaiting()
        assertFalse(state.asked)
        // Added to the scope later, without them
        assertEquals(emptySet<String>(), state.tellScope(true))
    }
}
