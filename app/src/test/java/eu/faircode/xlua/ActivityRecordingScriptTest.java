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
import org.luaj.vm2.LuaValue;
import org.luaj.vm2.Varargs;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

// The Recording API on mobile with Lua stand-ins for the hook, the parameter, the tasks and the Play services classes,
// because the Android and Play services classes are stubs in unit tests
public class ActivityRecordingScriptTest {
    private static final String STUBS = String.join("\n",
            "function hookof(method)",
            "  return { getMethodName = function(self) return method end }",
            "end",
            "function contextof()",
            "  return { checkSelfPermission = function(self, permission)",
            "    if permission == 'android.permission.ACTIVITY_RECOGNITION' then",
            "      return granted and 0 or -1",
            "    elseif permission == 'com.google.android.gms.permission.ACTIVITY_RECOGNITION' then",
            "      return legacy and 0 or -1",
            "    end",
            "    return -1",
            "  end }",
            "end",
            "function paramof(this, args, result, context)",
            "  return { result = result, set = false, args = args or {},",
            "    getThis = function(self) return this end,",
            "    getArgument = function(self, index) return self.args[index] end,",
            "    getResult = function(self) return self.result end,",
            "    setResult = function(self, value) self.result = value self.set = true end,",
            "    getApplicationContext = function(self) return context end,",
            "    unhooked = function(self, fn) return fn() end,",
            "    findClass = function(self, name) assert(classes[name], name) return classes[name] end }",
            "end",
            "function setup(sdkValue, grantedValue, legacyValue, availabilityValue)",
            "  sdk = sdkValue granted = grantedValue legacy = legacyValue availability = availabilityValue",
            "  classes = {",
            "    ['android.os.Build$VERSION'] = { SDK_INT = sdkValue },",
            "    ['com.google.android.gms.tasks.Tasks'] = {",
            "      forResult = function(self, value)",
            "        return { task = value, successful = true }",
            "      end },",
            "    ['com.google.android.gms.fitness.result.DataReadResult'] = 'DataReadResult',",
            "    ['com.google.android.gms.fitness.result.LocalDataReadResponse'] = 'LocalDataReadResponse',",
            "    ['com.google.android.gms.fitness.LocalRecordingClient'] = {",
            "      LOCAL_RECORDING_CLIENT_MIN_VERSION_CODE = 241500000 },",
            "    ['com.google.android.gms.common.api.Status'] = 'Status',",
            "    ['com.google.android.gms.common.GoogleApiAvailability'] = {",
            "      getInstance = function(self) return self end,",
            "      isGooglePlayServicesAvailable = function(self, context, min) return availability end }", 
            "  }",
            "  luajava = {",
            "    bindClass = function(name) assert(classes[name], name) return classes[name] end,",
            "    newInstance = function(name)",
            "      assert(name == 'java.util.ArrayList', name)",
            "      return {}",
            "    end,",
            "    new = function(class, ...)",
            "      if class == 'Status' then",
            "        return { class = class, code = select(1, ...) }",
            "      elseif class == 'DataReadResult' then",
            "        return { class = class, dataSets = select(1, ...), buckets = select(2, ...), status = select(3, ...) }",
            "      elseif class == 'LocalDataReadResponse' then",
            "        return { class = class, data = select(1, ...) }",
            "      end",
            "      error('unknown class ' .. tostring(class))",
            "    end }",
            "end");

    private static Globals load(int sdk, boolean granted, boolean legacy, int availability) throws Exception {
        Globals globals = Scripts.load("activityrecording", STUBS);
        Scripts.run(globals, "setup(" + sdk + ", " + granted + ", " + legacy + ", " + availability + ")");
        return globals;
    }

    private static Varargs read(Globals globals) {
        return Scripts.run(globals,
                "local param = paramof({}, {}, 'real', contextof())\n" +
                        "local restricted = before(hookof('readData'), param)\n" +
                        "return restricted, param.set, param.result");
    }

    private static Varargs subscribe(Globals globals) {
        return Scripts.run(globals,
                "local param = paramof({}, {}, 'real', contextof())\n" +
                        "local restricted = before(hookof('subscribe'), param)\n" +
                        "return restricted, param.set, param.result");
    }

    // A read with the permission and Play services gives an empty successful result, which no longer counts steps
    @Test
    public void readDataReturnsNoData() throws Exception {
        Varargs result = read(load(34, true, true, 0));
        assertTrue(result.arg(1).toboolean());
        assertTrue(result.arg(2).toboolean());

        LuaValue task = result.arg(3);
        assertTrue(task.get("successful").toboolean());
        LuaValue data = task.get("task").get("data");
        assertEquals(0, data.get("status").get("code").toint());
        assertEquals(0, data.get("dataSets").length());
        assertEquals(0, data.get("buckets").length());
    }

    // A subscription succeeds without being registered, so later reads record nothing
    @Test
    public void subscribeIsNotRegistered() throws Exception {
        Varargs result = subscribe(load(34, true, true, 0));
        assertTrue(result.arg(1).toboolean());
        assertTrue(result.arg(2).toboolean());

        LuaValue task = result.arg(3);
        assertTrue(task.get("successful").toboolean());
        assertTrue(task.get("task").isnil());
    }

    // Without the permission the real call keeps the permission failure of Play services
    @Test
    public void missingPermissionKeepsTheFailure() throws Exception {
        Varargs result = read(load(34, false, true, 0));
        assertFalse(result.arg(1).toboolean());
        assertFalse(result.arg(2).toboolean());
    }

    // Android 9 has no ACTIVITY_RECOGNITION of Android: the legacy permission of Play services is the one to check
    @Test
    public void android9UsesTheLegacyPermission() throws Exception {
        Varargs result = read(load(28, false, true, 0));
        assertTrue(result.arg(1).toboolean());
        assertTrue(result.arg(2).toboolean());

        Varargs denied = read(load(28, true, false, 0));
        assertFalse(denied.arg(1).toboolean());
        assertFalse(denied.arg(2).toboolean());
    }

    // Play services unavailable, to be updated or disabled keeps its failure, like without the restriction
    @Test
    public void unavailablePlayServicesKeepsTheFailure() throws Exception {
        for (int status : new int[]{1, 2, 3, 9}) {
            Varargs result = read(load(34, true, true, status));
            assertFalse("status " + status, result.arg(1).toboolean());
            assertFalse("status " + status, result.arg(2).toboolean());
        }
    }

    // Other methods of the client, like unsubscribe, are not changed
    @Test
    public void otherMethodsAreNotChanged() throws Exception {
        Globals globals = load(34, true, true, 0);
        Varargs result = Scripts.run(globals,
                "local param = paramof({}, {}, 'real', contextof())\n" +
                        "return before(hookof('unsubscribe'), param), param.set");
        assertFalse(result.arg(1).toboolean());
        assertFalse(result.arg(2).toboolean());
    }

    // If the classes of the empty result cannot be resolved, the real call runs instead of failing the app
    @Test
    public void unresolvableResultKeepsTheRealCall() throws Exception {
        Globals globals = load(34, true, true, 0);
        Scripts.run(globals, "classes['com.google.android.gms.fitness.result.DataReadResult'] = nil");
        Varargs result = read(globals);
        assertFalse(result.arg(1).toboolean());
        assertFalse(result.arg(2).toboolean());
    }
}
