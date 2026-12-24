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

import org.junit.Before;
import org.junit.Test;
import org.luaj.vm2.Globals;
import org.luaj.vm2.Varargs;
import org.luaj.vm2.lib.jse.CoerceJavaToLua;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;

// The script of the search of the device: the documents of other apps, and the index Android keeps of all apps
public class AppSearchScriptTest {
    private static final String APP = "builtin:MobileApplication-";
    private Globals globals;

    // Stand-ins of SearchResult with its GenericDocument, AppSearchSchema and GetByDocumentIdRequest
    public static class Item {
        private final String packageName;
        private final String id;

        Item(String packageName, String id) {
            this.packageName = packageName;
            this.id = id;
        }

        public String getPackageName() {
            return packageName;
        }

        public Item getGenericDocument() {
            return this;
        }

        public String getId() {
            return id;
        }

        public String getSchemaType() {
            return id;
        }
    }

    public static class Request {
        private final Set<String> ids;

        Request(String... ids) {
            this.ids = new LinkedHashSet<>(Arrays.asList(ids));
        }

        public Set<String> getIds() {
            return ids;
        }
    }

    @Before
    public void load() throws Exception {
        // The app itself and system apps are visible, others are not, whether installed or not
        globals = Scripts.load("app_search", String.join("\n",
                "function run(method, name, result, ...)",
                "  local args, count = { ... }, select('#', ...)",
                "  local param = {",
                "    getArgument = function(self, index)",
                "      assert(index < count, 'no argument ' .. index) return args[index + 1] end,",
                "    setArgument = function(self, index, value) args[index + 1] = value end,",
                "    getResult = function(self) return result end,",
                "    setResult = function(self, value) result = value end,",
                "    isPackageVisible = function(self, name)",
                "      return name == 'android' or name == 'com.example.app' or name == 'com.android.settings' end }",
                "  local changed = method({ getName = function(self) return name end,",
                "    getParameterTypes = function(self) return { length = count } end }, param)",
                "  return changed, (method == before and args[1] or result)",
                "end"));
    }

    private Varargs run(String when, String name, Object result, Object... args) {
        org.luaj.vm2.LuaValue[] values = new org.luaj.vm2.LuaValue[3 + args.length];
        values[0] = globals.get(when);
        values[1] = CoerceJavaToLua.coerce(name);
        values[2] = CoerceJavaToLua.coerce(result);
        for (int index = 0; index < args.length; index++)
            values[3 + index] = CoerceJavaToLua.coerce(args[index]);
        return globals.get("run").invoke(values);
    }

    // The package Android is asked for
    private String asked(String name, String packageName, Object... args) {
        Object[] all = new Object[1 + args.length];
        all[0] = packageName;
        System.arraycopy(args, 0, all, 1, args.length);
        Varargs result = run("before", name, null, all);
        String asked = result.arg(2).tojstring();
        assertEquals(!asked.equals(packageName), result.arg1().toboolean());
        return asked;
    }

    @Test
    public void resultsOfHiddenAppsAreLeftOut() {
        Item own = new Item("com.example.app", "note1");
        Item system = new Item("android", "com.android.settings");
        Item function = new Item("android", "com.example.app/open");
        Item other = new Item("android", "settings"); // Not about an app
        List<Item> all = Arrays.asList(new Item("com.third.notes", "note2"), own, new Item("android", "com.third.hidden"), system,
                function, new Item("android", "com.third.hidden/send"), other);
        Varargs result = run("after", "AppSearch.getResults", all);
        assertEquals(true, result.arg1().toboolean());
        assertEquals(Arrays.asList(own, system, function, other), result.arg(2).touserdata());
        assertEquals("The list of the page stays", 7, all.size());

        // Before the call there is no argument to look at
        for (String name : new String[]{"getResults", "getSchemas", "getPubliclyVisibleSchemas"})
            assertEquals(false, run("before", "AppSearch." + name, null).arg1().toboolean());

        List<Item> visible = Arrays.asList(own, system);
        result = run("after", "AppSearch.getResults", visible);
        assertEquals(false, result.arg1().toboolean());
        assertSame(visible, result.arg(2).touserdata());
        assertEquals(false, run("after", "AppSearch.getResults", Collections.emptyList()).arg1().toboolean());
    }

    // Android answers "Document (apps, com.third.hidden) not found.", without the package asked for
    @Test
    public void documentsOfHiddenAppsAreNotFound() {
        for (String name : new String[]{"AppSearch.getByDocumentId", "AppSearch.getByDocumentId.34"}) {
            assertEquals("android.", asked(name, "android", "apps-db", new Request("com.third.hidden")));
            assertEquals("android.", asked(name, "android", "apps-db", new Request("com.example.app", "com.third.hidden/send")));
            assertEquals("android", asked(name, "android", "apps-db", new Request("com.example.app", "com.android.settings")));
            assertEquals("android", asked(name, "android", "apps-db", new Request("settings")));
            assertEquals("android.", asked(name, "com.third.notes", "notes", new Request("note2")));
            assertEquals("com.example.app", asked(name, "com.example.app", "notes", new Request("com.third.hidden")));
        }
    }

    @Test
    public void schemasAndObserversOfHiddenAppsAreEmpty() {
        for (String name : new String[]{"AppSearch.getSchema", "AppSearch.getSchema.34", "AppSearch.registerObserverCallback"}) {
            assertEquals("android.", asked(name, "com.third.notes", "notes"));
            assertEquals("com.example.app", asked(name, "com.example.app", "notes"));
        }
        // The schemas of the index are left out of the answer instead, an observer would hear of each app
        assertEquals("android", asked("AppSearch.getSchema.34", "android", "apps-db"));
        assertEquals("android.", asked("AppSearch.registerObserverCallback", "android", "apps-db"));
        // Android checks null itself
        assertEquals(false, run("before", "AppSearch.getSchema", null).arg1().toboolean());
    }

    @Test
    public void schemasNamedAfterHiddenAppsAreLeftOut() {
        Item own = new Item(null, APP + "com.example.app");
        Item system = new Item(null, "AppFunctionStaticMetadata-com.android.settings");
        Item base = new Item(null, "builtin:MobileApplication");
        Set<Item> all = Collections.unmodifiableSet(new HashSet<>(Arrays.asList(own, system, base,
                new Item(null, APP + "com.third.hidden"), new Item(null, "Send-com.third.hidden"))));
        Varargs result = run("after", "AppSearch.getSchemas", all);
        assertEquals(true, result.arg1().toboolean());
        assertEquals(new HashSet<>(Arrays.asList(own, system, base)), result.arg(2).touserdata());

        // The app's own schemas stay, whatever their names
        Set<Item> notes = new HashSet<>(Arrays.asList(new Item(null, "Note"), new Item(null, "Note-com.third.hidden")));
        result = run("after", "AppSearch.getSchemas", notes);
        assertEquals(false, result.arg1().toboolean());
        assertSame(notes, result.arg(2).touserdata());

        Map<String, String> map = new TreeMap<>();
        map.put(APP + "com.example.app", "com.example.app");
        map.put(APP + "com.third.hidden", "com.third.hidden");
        result = run("after", "AppSearch.getPubliclyVisibleSchemas", map);
        assertEquals(true, result.arg1().toboolean());
        assertEquals(Collections.singletonMap(APP + "com.example.app", "com.example.app"), result.arg(2).touserdata());
        assertEquals(2, map.size());
    }

    @Test
    public void callsWithoutResultStay() {
        assertEquals(false, run("after", "AppSearch.getSchema", null).arg1().toboolean());
    }
}
