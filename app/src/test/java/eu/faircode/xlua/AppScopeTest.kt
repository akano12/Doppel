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

// Whether the screen of an app knows it to be outside the scope, where its switches are off
class AppScopeTest {
    private val state = AppState("com.example", 10123)

    @Test fun onlyOutsideWhenTheScopeIsKnown() {
        assertFalse(state.outside)
        state.tellScope(false)
        assertTrue(state.outside)
        state.tellScope(true)
        assertFalse(state.outside)
    }

    @Test fun requestStaysOpenUntilTheAppIsAdded() {
        state.asked = true
        // Reading the scope while the request is open changes nothing
        state.tellScope(false)
        assertTrue(state.asked)
        state.tellScope(true)
        assertFalse(state.asked)
    }
}
