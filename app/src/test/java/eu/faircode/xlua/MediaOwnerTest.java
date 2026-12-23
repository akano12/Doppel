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

import android.database.CharArrayBuffer;
import android.database.Cursor;

import org.junit.Test;
import org.luaj.vm2.Globals;
import org.luaj.vm2.Varargs;

import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

// The owners of media of hidden apps, see media_owner and OwnerCursor
public class MediaOwnerTest {
    private static final String STUBS = Scripts.ARRAYOF + "\n" + String.join("\n",
            "local bindClass = luajava.bindClass",
            "luajava.bindClass = function(name)",
            "  if name == 'android.os.Process' then return { myUid = function(self) return 10123 end } end",
            "  if name == 'android.net.Uri' then return { parse = function(self, text) return text end } end",
            "  return bindClass(name)",
            "end",
            "luajava.newInstance = function(name, other)", // Bundle() and Bundle(Bundle): a copy
            "  local copy = bundleof({})",
            "  for key, value in pairs(other and other.values or {}) do copy.values[key] = value end",
            "  return copy",
            "end",
            "function bundleof(values)",
            "  return { values = values,",
            "    getString = function(self, key) return self.values[key] end,",
            "    getStringArray = function(self, key) return self.values[key] end,",
            "    putString = function(self, key, value) self.values[key] = value end,",
            "    putStringArray = function(self, key, value) self.values[key] = value end }",
            "end",
            "visible = { ['com.example.app'] = true, ['com.other.visible'] = true }",
            "owners = { 'com.example.app', 'com.other.visible', 'com.other.hidden', 'null', 'com.other.hidden' }",
            "asked = nil", // The uri and the Bundle of the lookup of the owners
            "function uriof(authority)",
            "  return { getAuthority = function(self) return authority end,",
            "    getEncodedAuthority = function(self) return authority end,",
            "    getPathSegments = function(self)",
            "      return { size = function(self) return 2 end, get = function(self, i) return ({ [0] = 'external', 'images' })[i] end } end }",
            "end",
            "function paramof(uri, bundle, result, projection)",
            "  local param = { args = { [0] = uri, [1] = projection, [2] = bundle }, result = result }",
            "  param.getArgument = function(self, index) return self.args[index] end",
            "  param.setArgument = function(self, index, value) self.args[index] = value end",
            "  param.getResult = function(self) return self.result end",
            "  param.getException = function(self) return nil end",
            "  param.setResult = function(self, value) self.result = value end",
            "  param.isInstance = function(self, object, name) return false end",
            "  param.unhooked = function(self, f) return f() end",
            "  param.isPackageVisible = function(self, name) return visible[name] == true end",
            "  param.getPackageName = function(self) return 'com.example.app' end",
            "  param.withoutHiddenOwners = function(self, cursor) return cursor.owners and { owned = cursor } or nil end",
            "  param.getApplicationContext = function(self)",
            "    return {",
            "      getPackageManager = function(self)",
            "        return { getPackagesForUid = function(self, uid)",
            "          return uid == 10123 and arrayof('com.example.app', 'com.example.shared') or nil end } end,",
            "      getContentResolver = function(self)",
            "        return { query = function(self, uri, columns, args, signal)",
            "          if owners == nil then error('SQLiteException') end",
            "          asked = { uri = uri, column = columns[1], group = args.values['android:query-arg-sql-group-by'] }",
            "          local row = 0",
            "          return { moveToNext = function(self) row = row + 1 return row <= #owners end,",
            "            getString = function(self, i) return owners[row] end, close = function(self) end } end } end }",
            "  end",
            "  return param",
            "end",
            // The rewritten arguments of a query, the Bundle under key, else the projection
            "function rewritten(authority, values, projection, key)",
            "  local bundle = values and bundleof(values) or nil",
            "  local param = paramof(uriof(authority), bundle, nil, projection)",
            "  local done = before(nil, param)",
            "  local value = key and param.args[2].values[key] or param.args[1]",
            "  if type(value) ~= 'string' and value ~= nil then",
            "    local list = {}",
            "    for i = 1, value['length'] do list[i] = tostring(value[i]) end",
            "    value = table.concat(list, '|')",
            "  end",
            "  return done, value, param.args[2] ~= bundle",
            "end");

    private static final String HIDDEN = "(CASE WHEN %1$s IN ('com.other.hidden') THEN NULL ELSE %1$s END)";
    private static final String OWN = "(CASE WHEN %1$s IN ('com.example.app','com.example.shared') THEN %1$s ELSE NULL END)";

    private static String hidden(String column) {
        return String.format(HIDDEN, column);
    }

    private static Varargs rewritten(Globals globals, String authority, String values, String projection, String key) {
        return Scripts.run(globals, "return rewritten(" + authority + ", " + values + ", " + projection + ", " + key + ")");
    }

    private static String selection(Globals globals, String sql) {
        Varargs result = rewritten(globals, "'media'", "{ ['android:query-arg-sql-selection'] = " + sql + " }", "nil",
                "'android:query-arg-sql-selection'");
        return result.arg(2).tojstring();
    }

    // Wherever the SQL of the app uses the owner, the hidden apps are no owner, like uninstalled ones
    @Test
    public void sqlSeesNoHiddenOwners() throws Exception {
        Globals globals = Scripts.load("media_owner", STUBS);

        // The owners are looked up once, grouped, in the files of the volume, without the hooks
        Varargs result = rewritten(globals, "'10@media'", "{ ['android:query-arg-sql-selection'] = 'OWNER_PACKAGE_NAME = ?' }",
                "nil", "'android:query-arg-sql-selection'");
        assertTrue(result.arg(1).toboolean());
        assertEquals(hidden("OWNER_PACKAGE_NAME") + " = ?", result.arg(2).tojstring());
        assertTrue(result.arg(3).toboolean());
        Varargs asked = Scripts.run(globals, "return asked.uri, asked.column, asked.group");
        assertEquals("content://10@media/external/file", asked.arg(1).tojstring());
        assertEquals("owner_package_name", asked.arg(2).tojstring());
        assertEquals("owner_package_name", asked.arg(3).tojstring());

        // Escapes, a table in front, quoted names; text stays text
        assertEquals("1) OR (" + hidden("owner_package_name") + " = ?", selection(globals, "'1) OR (owner_package_name = ?'"));
        assertEquals(hidden("files.owner_package_name") + " IS NULL", selection(globals, "'files.owner_package_name IS NULL'"));
        assertEquals(hidden("\"owner_package_name\"") + " = " + hidden("[owner_package_name]"),
                selection(globals, "'\"owner_package_name\" = [owner_package_name]'"));
        assertEquals("title = 'owner_package_name' /* owner_package_name */",
                selection(globals, "\"title = 'owner_package_name' /* owner_package_name */\""));

        // A sort, a grouping and a filter of groups, also as lists of SQL
        for (String key : new String[]{"sort-order", "group-by", "having"})
            assertEquals(key, hidden("owner_package_name") + " DESC", rewritten(globals, "'media'",
                    "{ ['android:query-arg-sql-" + key + "'] = 'owner_package_name DESC' }", "nil",
                    "'android:query-arg-sql-" + key + "'").arg(2).tojstring());
        for (String key : new String[]{"sort-columns", "group-columns"})
            assertEquals(key, "_id|" + hidden("owner_package_name"), rewritten(globals, "'media'",
                    "{ ['android:query-arg-" + key + "'] = arrayof('_id', 'owner_package_name') }", "nil",
                    "'android:query-arg-" + key + "'").arg(2).tojstring());

        // Expressions of the projection keep their name or alias; the column alone stays for OwnerCursor
        result = rewritten(globals, "'media'", "nil", "arrayof('_id', 'owner_package_name', 'f.owner_package_name', " +
                "'upper(owner_package_name)', 'owner_package_name AS p', 'owner_package_name p')", "nil");
        assertTrue(result.arg(1).toboolean());
        assertEquals(String.join("|", "_id", "owner_package_name", "f.owner_package_name",
                "upper(" + hidden("owner_package_name") + ") AS \"upper(owner_package_name)\"",
                hidden("owner_package_name") + " AS p", hidden("owner_package_name") + " p"), result.arg(2).tojstring());
        assertFalse(rewritten(globals, "'media'", "nil", "arrayof('_id', 'owner_package_name')", "nil").arg(1).toboolean());

        // Nothing about the owner, not the media provider, or no hidden owner: as it is
        assertFalse(rewritten(globals, "'media'", "{ ['android:query-arg-sql-selection'] = 'title = ?' }", "nil", "nil")
                .arg(1).toboolean());
        assertFalse(rewritten(globals, "'x@media'", "{ ['android:query-arg-sql-selection'] = 'owner_package_name = ?' }",
                "nil", "nil").arg(1).toboolean());
        Scripts.run(globals, "visible['com.other.hidden'] = true");
        assertFalse(rewritten(globals, "'media'", "{ ['android:query-arg-sql-selection'] = 'owner_package_name = ?' }",
                "nil", "nil").arg(1).toboolean());

        // Owners which cannot be looked up: only the app's own stay
        Scripts.run(globals, "owners = nil");
        assertEquals(String.format(OWN, "owner_package_name") + " = ?", selection(globals, "'owner_package_name = ?'"));
    }

    // A cursor of media gets its owners hidden, others and cursors without the column stay
    @Test
    public void cursorsOfMediaGetOwnersHidden() throws Exception {
        Globals globals = Scripts.load("media_owner", STUBS);
        Varargs result = Scripts.run(globals, String.join("\n",
                "local cursor = { owners = true }",
                "local param = paramof(uriof('media'), nil, cursor)",
                "local done = after(nil, param)",
                "local plain = paramof(uriof('media'), nil, {})",
                "local other = paramof(uriof('com.other.provider'), nil, cursor)",
                "return done, param.result.owned == cursor, after(nil, plain), after(nil, other), other.result == cursor"));
        assertTrue(result.arg(1).toboolean());
        assertTrue(result.arg(2).toboolean());
        assertFalse(result.arg(3).toboolean());
        assertFalse(result.arg(4).toboolean());
        assertTrue(result.arg(5).toboolean());
    }

    // A row of the provider: a title and an owner; calls before a row fail like the window of a cursor does
    private static Cursor rows(String owner, boolean[] onRow) {
        // Asked for twice, like an app can
        String[] row = {"title", owner, owner};
        return (Cursor) Proxy.newProxyInstance(Cursor.class.getClassLoader(), new Class<?>[]{Cursor.class},
                (proxy, method, args) -> {
                    if (method.getName().equals("getColumnNames"))
                        return new String[]{"title", "owner_package_name", "OWNER_PACKAGE_NAME"};
                    if (!onRow[0])
                        throw new IllegalStateException("before the first row");
                    int index = (int) args[0];
                    switch (method.getName()) {
                        case "getString":
                            return row[index];
                        case "isNull":
                            return row[index] == null;
                        case "getType":
                            return (row[index] == null ? Cursor.FIELD_TYPE_NULL : Cursor.FIELD_TYPE_STRING);
                        case "getBlob":
                            return (row[index] == null ? null : row[index].getBytes());
                        case "copyStringToBuffer":
                            CharArrayBuffer buffer = (CharArrayBuffer) args[1];
                            if (buffer == null)
                                throw new IllegalArgumentException("CharArrayBuffer should not be null");
                            buffer.sizeCopied = row[index].length();
                            return null;
                        default:
                            throw new UnsupportedOperationException(method.getName());
                    }
                });
    }

    @Test
    public void ownersOfHiddenAppsAreNull() {
        boolean[] onRow = {true};
        Cursor hidden = OwnerCursor.of(rows("com.other.hidden", onRow), name -> false);
        for (int column = 1; column <= 2; column++) {
            assertNull(hidden.getString(column));
            assertTrue(hidden.isNull(column));
            assertEquals(Cursor.FIELD_TYPE_NULL, hidden.getType(column));
            assertNull(hidden.getBlob(column));
            CharArrayBuffer buffer = new CharArrayBuffer(0);
            buffer.sizeCopied = 9;
            hidden.copyStringToBuffer(column, buffer);
            assertEquals(0, buffer.sizeCopied);
        }
        // The other column stays, and the cursor of the provider cannot be taken out
        assertEquals("title", hidden.getString(0));
        assertFalse(hidden.isNull(0));
        assertNull(((OwnerCursor) hidden).getWrappedCursor());

        // Visible owners, none and the text null of the provider stay
        for (String owner : new String[]{"com.example.app", null, "null"}) {
            Cursor shown = OwnerCursor.of(rows(owner, onRow), name -> name.equals("com.example.app"));
            assertEquals(owner, shown.getString(1));
            assertEquals(owner == null, shown.isNull(1));
            assertEquals(owner == null ? Cursor.FIELD_TYPE_NULL : Cursor.FIELD_TYPE_STRING, shown.getType(1));
        }

        // The cursor raises its own exceptions first, for a missing buffer too, without the frames of Doppel
        try {
            hidden.copyStringToBuffer(1, null);
            fail();
        } catch (IllegalArgumentException ex) {
            assertEquals("CharArrayBuffer should not be null", ex.getMessage());
            for (StackTraceElement frame : ex.getStackTrace())
                assertFalse(frame.toString(), frame.getClassName().startsWith("eu.faircode.xlua."));
        }
        onRow[0] = false;
        for (int index = 0; index < 2; index++)
            try {
                hidden.getString(index);
                fail();
            } catch (IllegalStateException ex) {
                for (StackTraceElement frame : ex.getStackTrace())
                    assertFalse(frame.toString(), frame.getClassName().startsWith("eu.faircode.xlua."));
            }
    }
}
