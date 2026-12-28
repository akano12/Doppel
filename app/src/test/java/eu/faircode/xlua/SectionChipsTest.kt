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

// Which chip of the sections of Fake values is selected, see SectionChips
class SectionChipsTest {
    // Two long sections and two short ones, which are all on the screen at the end of the list, like on a phone
    private val chips = SectionChips().apply {
        listOf(100, 1500, 2300, 2900).forEachIndexed { index, top -> place(index, top) }
    }

    private fun scroll(position: Int) = chips.scrolled(position, MAX, VIEWPORT, 4)

    @Test fun everySectionGetsItsTurn() {
        val seen = (0..MAX step 10).map { scroll(it); chips.selected }
        assertEquals(listOf(0, 1, 2, 3), seen.distinct())
        assertEquals(seen.sorted(), seen)
        assertEquals(3, seen.last())
    }

    // The list ends before the section is at the top, where another one would be selected
    @Test fun tappedChipStaysUntilScrolled() {
        val jump = chips.jump(2)
        scroll(800)
        assertEquals(2, chips.selected)
        chips.land(jump, MAX)
        scroll(MAX)
        assertEquals(2, chips.selected)
        scroll(0)
        assertEquals(0, chips.selected)
        scroll(MAX)
        assertEquals(3, chips.selected)
    }

    // The first jump is stopped by the second one, and ends after that started
    @Test fun secondTapReplacesTheFirst() {
        val first = chips.jump(1)
        val second = chips.jump(3)
        chips.land(first, 400)
        scroll(900)
        assertEquals(3, chips.selected)
        chips.land(second, MAX)
        scroll(MAX)
        assertEquals(3, chips.selected)
    }

    @Test fun firstChipWhenAllFits() {
        chips.scrolled(0, 0, VIEWPORT, 4)
        assertEquals(0, chips.selected)
    }

    private companion object {
        const val VIEWPORT = 2000
        const val MAX = 1500
    }
}
