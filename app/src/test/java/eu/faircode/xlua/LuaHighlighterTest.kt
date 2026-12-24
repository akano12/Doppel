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
import org.junit.Test

// The numbers the editor of a script colors
class LuaHighlighterTest {
    private fun numbers(text: String): List<String> {
        val matcher = LuaHighlighter.NUMBER.matcher(text)
        val found = ArrayList<String>()
        while (matcher.find())
            found.add(matcher.group())
        return found
    }

    @Test fun decimalHexadecimalAndExponent() {
        assertEquals(listOf("5", "3.14", "0xFF", "1e5", "2.5E-3"), numbers("a = 5 + 3.14 - 0xFF * 1e5 / 2.5E-3"))
    }

    private fun strings(script: String): List<String> {
        val matcher = LuaHighlighter.STRING_COMMENT.matcher(script)
        return generateSequence { if (matcher.find()) matcher.group() else null }.toList()
    }

    @Test fun stringsAndComments() {
        assertEquals(listOf("'it\\'s'", "\"a -- b\"", "-- it's"), strings("x = 'it\\'s' .. \"a -- b\" -- it's\n"))
        assertEquals(listOf("'open", "''"), strings("x = 'open\ny = ''"))
        assertEquals(listOf("--[=[ a ]] ' ]=]", "[[it's]]"), strings("--[=[ a ]] ' ]=] x = [[it's]]"))
    }

    // Like an image or a certificate in a script, which ended the search with the choice of characters of before
    @Test fun veryLongString() {
        val string = "'" + "ab\\n".repeat(100_000) + "'"
        assertEquals(listOf(string, "-- end"), strings("x = $string -- end"))
    }

    @Test fun digitsInNamesAreNotNumbers() {
        assertEquals(listOf("2"), numbers("local x1, y2z = a2, 2"))
    }
}
