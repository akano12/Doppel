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

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// When the bar of the tabs and the button to add a hook make room, see NavBarState
class NavBarStateTest {
    private val bar = NavBarState()

    private fun scroll(pixels: Float) = bar.scrolled(pixels, LEAST)

    @Test fun downHidesAndUpShows() {
        assertTrue(bar.shown)
        repeat(3) { scroll(-LEAST / 2) }
        assertFalse(bar.shown)
        // Up again after a long way down needs no long way back
        scroll(-100 * LEAST)
        scroll(LEAST)
        assertTrue(bar.shown)
    }

    @Test fun smallMovementChangesNothing() {
        repeat(10) {
            scroll(-LEAST / 2)
            scroll(LEAST / 2)
        }
        assertTrue(bar.shown)
        scroll(-LEAST)
        assertFalse(bar.shown)
        repeat(10) {
            scroll(LEAST / 2)
            scroll(-LEAST / 2)
        }
        assertFalse(bar.shown)
    }

    // Like of another tab or filter, from where scrolling is counted again
    @Test fun shownStartsAgain() {
        scroll(-10 * LEAST)
        bar.show()
        assertTrue(bar.shown)
        scroll(-LEAST / 2)
        assertTrue(bar.shown)
        scroll(-LEAST / 2)
        assertFalse(bar.shown)
    }

    companion object {
        private const val LEAST = 48f
    }
}
