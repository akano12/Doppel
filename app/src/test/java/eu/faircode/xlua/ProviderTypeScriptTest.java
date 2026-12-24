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

// The type of an entry of a contact and of a part of a multimedia message is the one of a missing one, see provider_type
public class ProviderTypeScriptTest {
    private static final String STUBS = String.join("\n",
            "luajava.newInstance = function(name)",
            "  assert(name == 'android.os.Bundle')",
            "  return { putString = function(self, key, value) self.key, self.value = key, value end }",
            "end",
            // The type of a uri asked by a method of the given parameter types; starred is the setting, and found the count of
            // rows the query of the app finds, nil when it is refused
            "function ask(variant, authority, path, types, starred, found)",
            "  local hook = { getName = function(self) return 'ContentProviderProxy.getType/' .. variant end,",
            "    getParameterTypes = function(self) return types end }",
            "  local uri = { getAuthority = function(self) return authority end, getPath = function(self) return path end }",
            "  local callback = { sendResult = function(self, bundle) self.sent = bundle end }",
            "  local param = { result = 'unset' }",
            "  param.getArgument = function(self, index)",
            "    return types[index + 1] == 'android.net.Uri' and uri or types[index + 1] == 'android.os.RemoteCallback' and callback or nil",
            "  end",
            "  param.getSetting = function(self, name) return name == 'contacts.starred' and starred or nil end",
            "  param.setResult = function(self, value) self.result = value end",
            "  param.getApplicationContext = function(self) return { getContentResolver = function(self) return {",
            "    query = function(self, asked, projection, where)",
            "      assert(asked == uri and where == 'starred = ' .. starred)",
            "      if found == nil then error('SecurityException') end",
            "      return { getCount = function(self) return found end, close = function(self) end }",
            "    end } end } end",
            "  local done = before(hook, param)",
            "  return done, param.result, callback.sent ~= nil and callback.sent.key or nil, callback.sent and callback.sent.value",
            "end",
            "SYNC = { length = 2, 'android.content.AttributionSource', 'android.net.Uri' }",
            "ASYNC = { length = 3, 'android.net.Uri', 'int', 'android.os.RemoteCallback' }");

    private static Varargs ask(String arguments) throws Exception {
        Globals globals = Scripts.load("provider_type", STUBS);
        return Scripts.run(globals, "return ask(" + arguments + ")");
    }

    @Test
    public void rowsHaveTheTypeOfMissingOnes() throws Exception {
        for (String authority : new String[]{"com.android.contacts", "0@com.android.contacts"}) {
            Varargs result = ask("'contacts', '" + authority + "', '/data/17', SYNC");
            assertTrue(result.arg(1).toboolean());
            assertTrue(result.arg(2).isnil());
        }
        Varargs result = ask("'mmssms', 'mms', '/part/3', SYNC");
        assertTrue(result.arg(1).toboolean());
        assertEquals("*/*", result.arg(2).tojstring());
        // Other uris have the same type whatever is there, and those of other groups and providers stay
        for (String uri : new String[]{"'contacts', 'com.android.contacts', '/data'", "'contacts', 'com.android.contacts', '/contacts/1'",
                "'contacts', 'com.android.contacts', '/data/phones'", "'contacts', 'com.example', '/data/17'",
                "'contacts', 'mms', '/part/3'", "'mmssms', 'com.android.contacts', '/data/17'", "'mmssms', 'mms', '/3/part'",
                "'mmssms', 'mms', nil", "'contacts', nil, '/data/17'"})
            assertFalse(uri, ask(uri + ", SYNC").arg1().toboolean());
    }

    // The calls which answer later get the same type by their callback, like the provider sends it
    @Test
    public void callbacksGetTheTypeOfMissingOnes() throws Exception {
        Varargs result = ask("'mmssms', 'mms', '/part/3', ASYNC");
        assertTrue(result.arg(1).toboolean());
        assertTrue(result.arg(2).isnil());
        assertEquals("result", result.arg(3).tojstring());
        assertEquals("*/*", result.arg(4).tojstring());
        result = ask("'contacts', 'com.android.contacts', '/data/17', ASYNC");
        assertTrue(result.arg(1).toboolean());
        assertEquals("result", result.arg(3).tojstring());
        assertTrue(result.arg(4).isnil());
        assertFalse(ask("'contacts', 'com.android.contacts', '/data', ASYNC").arg1().toboolean());
    }

    // With contacts.starred the entries the queries of the app find keep their type
    @Test
    public void shownContactsKeepTheirTypes() throws Exception {
        String entry = "'contacts', 'com.android.contacts', '/data/17', SYNC, ";
        assertFalse(ask(entry + "'1', 1").arg1().toboolean());
        assertFalse(ask(entry + "'0', 1").arg1().toboolean());
        assertTrue(ask(entry + "'1', 0").arg1().toboolean());
        assertTrue(ask(entry + "'1', nil").arg1().toboolean());
        assertTrue(ask(entry + "'2', 1").arg1().toboolean());
    }
}
