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

    @Test fun digitsInNamesAreNotNumbers() {
        assertEquals(listOf("2"), numbers("local x1, y2z = a2, 2"))
    }
}
