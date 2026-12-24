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

package eu.faircode.xlua;

import org.junit.Test;
import org.luaj.vm2.Globals;
import org.luaj.vm2.Varargs;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

// Queries of restricted providers which skip ContentResolver select nothing, see provider_direct
public class ProviderDirectTest {
    private static final String STUBS = String.join("\n",
            "luajava.newInstance = function(name, other)",
            "  if name == 'android.database.MatrixCursor' then return { matrix = other } end",
            "  local copy = { values = {} }",
            "  for key, value in pairs(other and other.values or {}) do copy.values[key] = value end",
            "  copy.putString = function(self, key, value) self.values[key] = value end",
            "  copy.remove = function(self, key) self.values[key] = nil end",
            "  return copy",
            "end",
            "function ask(variant, authority, path, args)",
            "  local hook = { getName = function(self) return 'ContentProviderProxy.query31/' .. variant end,",
            "    getParameterTypes = function(self) return { length = 5, 'android.content.AttributionSource',",
            "      'android.net.Uri', 'java.lang.String[]', 'android.os.Bundle', 'android.os.ICancellationSignal' } end }",
            "  local segments = {}",
            "  for segment in string.gmatch(path, '[^/]+') do table.insert(segments, segment) end",
            "  local uri = { getAuthority = function(self) return authority end, getPathSegments = function(self)",
            "    return { size = function(self) return #segments end, get = function(self, i) return segments[i + 1] end } end }",
            "  local param = { args = { [1] = uri, [3] = args } }",
            "  param.getArgument = function(self, index) return self.args[index] end",
            "  param.setArgument = function(self, index, value) self.args[index] = value end",
            "  local done = before(hook, param)",
            "  local asked = param.args[3]",
            "  return done, asked ~= args, asked and asked.values['android:query-arg-sql-selection'],",
            "    asked and asked.values['android:query-arg-sql-selection-args'] ~= nil",
            "end",
            // A cursor of rows of values, or an exception, after a restricted query of the projection {'number'}
            "function answer(rows, thrown)",
            "  ask('call_log', 'call_log', 'calls', nil)",
            "  local position, closed = -1, false",
            "  local cursor = { getCount = function(self) return #rows end, getColumnCount = function(self) return 1 end,",
            "    moveToFirst = function(self) position = 0; return #rows > 0 end,",
            "    moveToPosition = function(self, p) position = p end,",
            "    isNull = function(self, c) return rows[position + 1] == nil end,",
            "    getString = function(self, c) return rows[position + 1] end,",
            "    getColumnNames = function(self) return 'names' end, close = function(self) closed = true end }",
            "  local param = { result = cursor }",
            "  param.getException = function(self) return thrown end",
            "  param.getResult = function(self) return self.result end",
            "  param.setResult = function(self, value) self.result = value end",
            "  local done = after(nil, param)",
            "  return done, param.result.matrix, closed",
            "end");

    private static boolean asked(Globals globals, String variant, String authority, String path) {
        Varargs result = Scripts.run(globals, "return ask('" + variant + "', '" + authority + "', '" + path + "', " +
                "{ values = { ['android:query-arg-sql-selection'] = 'number = ?', " +
                "['android:query-arg-sql-selection-args'] = 'x' } })");
        if (result.arg1().toboolean()) {
            assertTrue(result.arg(2).toboolean());
            assertEquals("0", result.arg(3).tojstring());
            assertFalse(result.arg(4).toboolean());
        }
        return result.arg1().toboolean();
    }

    @Test
    public void directQueriesOfRestrictedProvidersSelectNothing() throws Exception {
        Globals globals = Scripts.load("provider_direct", STUBS);
        assertTrue(asked(globals, "call_log", "call_log", "calls"));
        assertTrue(asked(globals, "call_log", "0@call_log", "calls/1"));
        assertTrue(asked(globals, "contacts", "com.android.contacts", "data/phones"));
        assertTrue(asked(globals, "calendars", "com.android.calendar", "events"));
        assertTrue(asked(globals, "mmssms", "sms", "inbox"));
        assertTrue(asked(globals, "mmssms", "cellbroadcasts", "history"));
        // What the groups keep: the status and directories of contacts, the properties of calendars
        assertFalse(asked(globals, "contacts", "com.android.contacts", "provider_status"));
        assertFalse(asked(globals, "contacts", "com.android.contacts", "directories"));
        assertFalse(asked(globals, "calendars", "com.android.calendar", "properties"));
        // Other providers and variants
        assertFalse(asked(globals, "call_log", "com.android.contacts", "data"));
        assertFalse(asked(globals, "contacts", "call_log", "calls"));
        // Without arguments: a Bundle of its own
        Varargs result = Scripts.run(globals, "return ask('call_log', 'call_log', 'calls', nil)");
        assertTrue(result.arg1().toboolean());
        assertEquals("0", result.arg(3).tojstring());
    }

    @Test
    public void providersWhichRefuseOrIgnoreTheSelectionAnswerNoRows() throws Exception {
        Globals globals = Scripts.load("provider_direct", STUBS);
        // No rows, and the row of an aggregate of no rows, stay
        assertFalse(Scripts.run(globals, "return answer({})").arg1().toboolean());
        assertFalse(Scripts.run(globals, "return answer({ '0' })").arg1().toboolean());
        // Rows of data: the columns of the provider without them
        Varargs result = Scripts.run(globals, "return answer({ '5551234', '5559876' })");
        assertTrue(result.arg1().toboolean());
        assertEquals("names", result.arg(2).tojstring());
        assertTrue(result.arg(3).toboolean());
        assertTrue(Scripts.run(globals, "return answer({ '5551234' })").arg1().toboolean());
        // An exception for the selection: the columns of the app (none given here)
        result = Scripts.run(globals, "return answer({}, 'refused')");
        assertTrue(result.arg1().toboolean());
        assertTrue(result.arg(2).isuserdata() || result.arg(2).istable() || !result.arg(2).isnil());
    }
}
