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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import org.luaj.vm2.LuaError
import org.luaj.vm2.compiler.LuaC
import java.io.ByteArrayInputStream

// What the hook editor tells about a script which does not compile, see ActivityHookEdit.showScriptError
class ScriptErrorTest {
    private fun errorOf(script: String): Pair<Int?, String> {
        try {
            LuaC.instance.compile(ByteArrayInputStream(script.toByteArray()), "script")
        } catch (ex: LuaError) {
            return scriptError(ex.message.orEmpty())
        }
        fail("Compiled: $script")
        throw AssertionError()
    }

    @Test fun lineAndWordWhichIsWrong() {
        assertEquals(2 to "unexpected 'then'", errorOf("local a = 1\nif a == then\nend\n"))
        assertEquals(1 to "unexpected ')'", errorOf("local a = )"))
        val (line, message) = errorOf("function after(hook, param)\n  if true then\n  end\n")
        assertEquals(4, line)
        assertTrue(message, message.contains("'end' expected"))
    }

    @Test fun messageWithoutALineStays() {
        val (line, message) = scriptError("no script")
        assertNull(line)
        assertEquals("no script", message)
    }

    @Test fun startOfALine() {
        val script = "one\ntwo\n\nfour\n"
        assertEquals(0, lineStart(script, 1))
        assertEquals(4, lineStart(script, 2))
        assertEquals(8, lineStart(script, 3))
        assertEquals(9, lineStart(script, 4))
        assertEquals(script.length, lineStart(script, 5))
        // Fewer lines than when it was checked
        assertEquals(script.length, lineStart(script, 9))
        assertEquals(0, lineStart("", 3))
    }
}
