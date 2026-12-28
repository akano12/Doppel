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

import android.content.ContextWrapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

// The checks of the editor of a definition, see ScriptErrorTest for those of its script
class HookEditStateTest {
    @Test fun targetIsNotCheckedWithoutAClass() {
        val state = HookEditState(ContextWrapper(null))
        state.form.className = " "
        assertFalse(state.hasClass())
        assertEquals("the field to fill in", HookField.ClassName, state.focusPending)
        assertTrue(HookField.ClassName in state.errors)

        state.form.className = "android.location.Location"
        assertTrue(state.hasClass())
        assertFalse(HookField.ClassName in state.errors)
    }
}
