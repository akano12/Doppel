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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue

// Which chip is selected in a row of chips for the sections of a list: the one of the section the list is scrolled to, or
// the one which was tapped, until the list is scrolled from where that brought it
internal class SectionChips {
    var selected by mutableIntStateOf(0)
        private set

    // Where the sections start in the list; a plain map, since layout writes it without a repaint
    private val tops = HashMap<Int, Int>()
    private var jumps = 0
    private var jumping = false
    private var landed = NOWHERE

    fun place(index: Int, top: Int) {
        tops[index] = top
    }

    fun top(index: Int): Int? = tops[index]

    // A chip was tapped, to which the list scrolls now; gives what to end this jump with
    fun jump(index: Int): Int {
        selected = index
        jumping = true
        return ++jumps
    }

    // The list arrived, or was stopped on the way, like by a touch; not for a jump which a newer one replaced
    fun land(jump: Int, position: Int) {
        if (jump != jumps)
            return
        jumping = false
        landed = position
    }

    // The section at a line which moves from the top of the screen to its bottom while the list is scrolled from its start
    // to its end: the last sections can be too short to ever get to the top
    fun scrolled(position: Int, max: Int, viewport: Int, count: Int) {
        if (jumping || position == landed)
            return
        landed = NOWHERE
        val line = if (max > 0) position + viewport.toFloat() * position / max else 0f
        selected = (0 until count).lastOrNull { index -> tops[index]?.let { it <= line } == true } ?: 0
    }

    private companion object {
        const val NOWHERE = -1
    }
}
