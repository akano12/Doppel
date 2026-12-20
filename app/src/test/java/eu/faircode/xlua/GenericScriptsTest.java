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
import org.luaj.vm2.lib.jse.CoerceJavaToLua;

import java.util.Collection;
import java.util.List;
import java.util.ArrayList;
import java.util.Collections;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

// The generic scripts which many definitions share: skipping a method and emptying its result,
// with the value of the return type of the definition
public class GenericScriptsTest {
    // XParam.isInstance for Java objects, which Lua cannot do itself (Lua sees a Class as its static members)
    public static class Checks {
        public boolean isInstance(Object object, String className) throws ClassNotFoundException {
            return Class.forName(className).isInstance(object);
        }
    }

    // Lua tables stand for the collections of the results, with the class they are an instance of
    // and whether they are empty, which is all the script reads of them
    private static final String STUBS = String.join("\n",
            "function hookof(returnType)",
            "  return { getReturnType = function(self) return returnType end }",
            "end",
            // A param with a result, which tells whether a result was set
            "function paramof(result)",
            "  return { result = result, set = false,",
            "    getResult = function(self) return self.result end,",
            "    setResult = function(self, value) self.result = value self.set = true end,",
            "    isInstance = function(self, object, name)",
            "      if type(object) == 'table' then",
            "        return object.kind == name or (name == 'java.util.Collection' and object.kind ~= nil)",
            "      end",
            "      return checks:isInstance(object, name)",
            "    end }",
            "end",
            "function collectionof(kind, empty)",
            "  return { kind = kind, isEmpty = function(self) return empty end }",
            "end");

    private static Globals load(String script) throws Exception {
        Globals globals = Scripts.load(script, STUBS);
        globals.set("checks", CoerceJavaToLua.coerce(new Checks()));
        return globals;
    }

    // The keyboard is asked not to learn, also when the options have the sign bit set (IME_FLAG_FORCE_ASCII); the app's
    // own EditorInfo has its options back after it was written
    @Test
    public void keyboardIsAskedNotToLearn() throws Exception {
        Globals globals = Scripts.load("keyboard_incognito", "");
        for (int options : new int[]{0, 6, 0x80000000, 0x80000006, 0x1000000}) {
            Varargs result = Scripts.run(globals, "local info = { imeOptions = " + options + " }\n" +
                    "local param = { getThis = function(self) return info end }\n" +
                    "local restricted = before(nil, param)\n" +
                    "local written = info.imeOptions\n" +
                    "return restricted, written, after(nil, param), info.imeOptions");
            assertEquals("options " + options, options != 0x1000000, result.arg(1).toboolean());
            assertEquals("options " + options, options | 0x1000000, result.arg(2).toint());
            assertFalse("options " + options, result.arg(3).toboolean());
            assertEquals("options " + options, options, result.arg(4).toint());
        }
    }

    @Test
    public void blockedMethodsReturnTheValueOfTheirType() throws Exception {
        Globals globals = load("generic_block");
        for (String[] type : new String[][]{{"boolean", "false"}, {"java.lang.Boolean", "false"}, {"int", "0"}, {"void", "nil"}}) {
            Varargs result = Scripts.run(globals, "local param = paramof('real')\n" +
                    "local restricted = before(hookof('" + type[0] + "'), param)\n" +
                    "return restricted, param.set, param.result");
            assertTrue(type[0], result.arg(1).toboolean());
            assertTrue(type[0], result.arg(2).toboolean());
            assertEquals(type[0], type[1], result.arg(3).tojstring());
        }
    }

    // The camera callbacks are skipped like on a device without cameras, but the call runs where Android throws
    // before it registers: a null executor, a null Handler on a thread without a Looper, a null callback from Android 15
    @Test
    public void cameraCallbacksKeepTheChecksOfAndroid() throws Exception {
        Globals globals = Scripts.load("camera2_register", String.join("\n",
                "sdk = 34 looper = {}",
                "luajava = { bindClass = function(name)",
                "  if name == 'android.os.Build$VERSION' then return { SDK_INT = sdk } end",
                "  assert(name == 'android.os.Looper', name)",
                "  return { myLooper = function(self) return looper end } end }",
                "function register(types, args)",
                "  types.length = #types",
                "  local hook = { getParameterTypes = function(self) return types end }",
                "  local param = { result = 'none', getArgument = function(self, index) return args[index + 1] end,",
                "    setResult = function(self, value) self.result = value end }",
                "  return tostring(before(hook, param)) .. ' ' .. tostring(param.result)",
                "end",
                "EX, H = 'java.util.concurrent.Executor', 'android.os.Handler'",
                "CB = 'android.hardware.camera2.CameraManager$TorchCallback'"));
        Varargs result = Scripts.run(globals, "local out = {}\n" +
                "local function add(text) out[#out + 1] = text end\n" +
                "add(register({ CB, H }, { {}, nil }))\n" +
                "add(register({ CB, H }, { {}, {} }))\n" +
                "add(register({ EX, CB }, { {}, {} }))\n" +
                "add(register({ EX, CB }, { nil, {} }))\n" +
                "add(register({ CB, H }, { nil, {} }))\n" +
                "looper = nil\n" +
                "add(register({ CB, H }, { {}, nil }))\n" +
                "add(register({ CB, H }, { {}, {} }))\n" +
                "sdk = 35\n" +
                "add(register({ CB, H }, { nil, {} }))\n" +
                "add(register({ EX, CB }, { {}, nil }))\n" +
                "return table.concat(out, ', ')");
        assertEquals(String.join(", ",
                "true nil", // A null Handler on a thread with a Looper: skipped
                "true nil", "true nil", // A Handler or an executor: skipped
                "false none", // A null executor: IllegalArgumentException
                "true nil", // A null callback up to Android 14, which Android only keeps
                "false none", // A null Handler without a Looper: IllegalArgumentException
                "true nil", // A Handler on a thread without a Looper: skipped
                "false none", "false none"), // A null callback from Android 15: NullPointerException
                result.arg(1).tojstring());
    }

    // Like the ParceledListSlice of the Wi-Fi module, whose class it renames
    public static class ParceledListSlice {
        final List<String> list = new ArrayList<>();

        public List<String> getList() {
            return list;
        }
    }

    // The cell of the phone service becomes the empty one it gives an app without location access: CDMA or GSM
    @Test
    public void cellIdentityIsTheEmptyOne() throws Exception {
        Globals globals = Scripts.load("cell_identity", String.join("\n",
                "luajava.newInstance = function(kind) return { kind = kind, equals = function(self, o) return o.empty and o.kind == kind end } end",
                "function cell(kind, empty) return { kind = kind, empty = empty } end",
                "function run(result)",
                "  local param = { result = result }",
                "  param.getResult = function(self) return self.result end",
                "  param.setResult = function(self, value) self.result = value end",
                "  param.isInstance = function(self, object, name) return object.kind == name end",
                "  local changed = after({}, param)",
                "  return tostring(changed) .. ':' .. (param.result and param.result.kind or 'nil')",
                "end"));
        assertEquals("true:android.telephony.CellIdentityGsm", run(globals, "cell('android.telephony.CellIdentityLte', false)"));
        assertEquals("true:android.telephony.CellIdentityCdma", run(globals, "cell('android.telephony.CellIdentityCdma', false)"));
        assertEquals("false:android.telephony.CellIdentityGsm", run(globals, "cell('android.telephony.CellIdentityGsm', true)"));
        assertEquals("false:nil", run(globals, "nil"));
    }

    private static String run(Globals globals, String result) {
        return Scripts.run(globals, "return run(" + result + ")").arg1().tojstring();
    }

    @Test
    public void listsSetsAndArraysAreEmptied() throws Exception {
        Globals globals = load("generic_empty");

        // A list and a set with items become empty Java collections of their kind
        for (String[] kind : new String[][]{{"java.util.List", "java.util.ArrayList"}, {"java.util.Set", "java.util.HashSet"}}) {
            Varargs result = Scripts.run(globals, "local param = paramof(collectionof('" + kind[0] + "', false))\n" +
                    "local restricted = after(hookof('" + kind[0] + "'), param)\n" +
                    "return restricted, param.result");
            assertTrue(kind[0], result.arg(1).toboolean());
            Object fake = result.arg(2).checkuserdata();
            assertEquals(kind[0], kind[1], fake.getClass().getName());
            assertTrue(kind[0], ((Collection<?>) fake).isEmpty());
        }

        // An array becomes an empty array of the component type of the return type,
        // named like Class.getName or like the built-in definitions
        globals.set("array", CoerceJavaToLua.coerce(new String[]{"a"}));
        Varargs result;
        for (String type : new String[]{"[Ljava.lang.String;", "java.lang.String[]"}) {
            result = Scripts.run(globals, "local param = paramof(array)\n" +
                    "local restricted = after(hookof('" + type + "'), param)\n" +
                    "return restricted, param.result");
            assertTrue(type, result.arg(1).toboolean());
            assertEquals(type, 0, ((String[]) result.arg(2).checkuserdata()).length);
        }

        // An array of a primitive type, like the LCI of a ranging result
        globals.set("bytes", CoerceJavaToLua.coerce(new byte[]{1, 2}));
        result = Scripts.run(globals, "local param = paramof(bytes)\n" +
                "local restricted = after(hookof('byte[]'), param)\n" +
                "return restricted, param.result");
        assertTrue(result.arg(1).toboolean());
        assertEquals(0, ((byte[]) result.arg(2).checkuserdata()).length);

        // The list of a ParceledListSlice of a hidden service is emptied in place, an empty one stays
        ParceledListSlice slice = new ParceledListSlice();
        slice.list.add("network");
        globals.set("slice", CoerceJavaToLua.coerce(slice));
        result = Scripts.run(globals, "local param = paramof(slice)\n" +
                "return after(hookof('java.lang.Object'), param), param.set, after(hookof('java.lang.Object'), param)");
        assertTrue(result.arg(1).toboolean());
        assertFalse(result.arg(2).toboolean());
        assertTrue(slice.list.isEmpty());
        assertFalse(result.arg(3).toboolean());

        // Empty results and no result stay
        globals.set("empty", CoerceJavaToLua.coerce(new String[0]));
        for (String value : new String[]{"collectionof('java.util.List', true)", "empty", "nil"}) {
            result = Scripts.run(globals, "local param = paramof(" + value + ")\n" +
                    "local restricted = after(hookof('java.util.List'), param)\n" +
                    "return restricted, param.set");
            assertFalse(value, result.arg(1).toboolean());
            assertFalse(value, result.arg(2).toboolean());
        }
    }

    // The subscriptions of Android 12 for a caller who cannot read the phone state are Collections.emptyList, which an
    // ArrayList would differ from in its class and in taking changes; an empty list and no list stay
    @Test
    public void listsBecomeCollectionsEmptyList() throws Exception {
        Globals globals = load("generic_empty_list");
        Varargs result = Scripts.run(globals, "local param = paramof(collectionof('java.util.List', false))\n" +
                "return after(nil, param), param.result");
        assertTrue(result.arg(1).toboolean());
        assertSame(Collections.emptyList(), result.arg(2).checkuserdata());
        for (String value : new String[]{"collectionof('java.util.List', true)", "nil"}) {
            result = Scripts.run(globals, "local param = paramof(" + value + ")\nreturn after(nil, param), param.set");
            assertFalse(value, result.arg(1).toboolean());
            assertFalse(value, result.arg(2).toboolean());
        }
    }

    // The subscription methods for which the service throws at a caller who fails the phone state check throw its
    // SecurityException, with the message of each; a call which Android refused keeps its exception. The system and
    // apps with READ_PRIVILEGED_PHONE_STATE, which Android never refuses, get the answer of a device without a SIM.
    @Test
    public void subscriptionChecksThrowLikeAFailedPhoneStateCheck() throws Exception {
        Globals globals = Scripts.load("subscription_denied", "function paramof(exception, system, granted, result)\n" +
                "  return { result = result, getException = function(self) return exception end,\n" +
                "    getResult = function(self) return self.result end, isSystem = function(self) return system end,\n" +
                "    unhooked = function(self, f) unhooked = true local value = f() unhooked = false return value end,\n" +
                "    getApplicationContext = function(self) return { checkSelfPermission = function(self, name)\n" +
                "      assert(unhooked) if granted == nil then error('dead') end\n" +
                "      return (granted and name == 'android.permission.READ_PRIVILEGED_PHONE_STATE') and 0 or -1 end } end,\n" +
                "    setResult = function(self, value) self.set = true self.result = value end }\n" +
                "end\n" +
                "function hookof(method) return { getMethodName = function(self) return method end } end");
        for (String caller : new String[]{"true, false", "false, true", "false, nil"})
            for (String[] method : new String[][]{{"isActiveSubId", "true", "false"},
                    {"isActiveSubscriptionId", "false", "false"},
                    {"getAvailableSubscriptionInfoList", "{}", "nil"}, {"getAvailableSubscriptionInfoList", "nil", "nil"}}) {
                Varargs result = Scripts.run(globals, "local param = paramof(nil, " + caller + ", " + method[1] + ")\n" +
                        "return after(hookof('" + method[0] + "'), param), param.result, param.set");
                String label = caller + " " + method[0] + " " + method[1];
                assertEquals(label, !method[1].equals(method[2]), result.arg(1).toboolean());
                assertEquals(label, method[2], result.arg(2).tojstring());
                assertEquals(label, result.arg(1).toboolean(), result.arg(3).toboolean());
            }
        for (String[] method : new String[][]{{"isActiveSubscriptionId", "Requires READ_PHONE_STATE permission."},
                {"isActiveSubId", "Requires READ_PHONE_STATE permission."},
                {"getAvailableSubscriptionInfoList", "Need READ_PHONE_STATE to call  getAvailableSubscriptionInfoList"}}) {
            Varargs result = Scripts.run(globals, "local param = paramof(nil, false, false, true)\n" +
                    "return after(hookof('" + method[0] + "'), param), param.result");
            assertTrue(method[0], result.arg(1).toboolean());
            Object fake = result.arg(2).checkuserdata();
            assertEquals(method[0], SecurityException.class, fake.getClass());
            assertEquals(method[0], method[1], ((SecurityException) fake).getMessage());
        }
        Varargs result = Scripts.run(globals, "local param = paramof('refused', true)\n" +
                "return after(hookof('isActiveSubId'), param), param.set");
        assertFalse(result.arg(1).toboolean());
        assertFalse(result.arg(2).toboolean());
    }

    // No value stays, like Build.getRadioVersion of a device without a radio, while a value becomes unknown, which
    // Android gives for a property which is not set
    @Test
    public void emptyValuesStayUnknownValuesAreFaked() throws Exception {
        Globals globals = load("generic_unknown_value");
        for (String value : new String[]{"''", "nil"}) {
            Varargs result = Scripts.run(globals, "local param = paramof(" + value + ")\n" +
                    "local restricted = after(hookof('java.lang.String'), param)\n" +
                    "return restricted, param.set");
            assertFalse(value, result.arg(1).toboolean());
            assertFalse(value, result.arg(2).toboolean());
        }
        Varargs result = Scripts.run(globals, "local param = paramof('g5300g-230512')\n" +
                "local restricted = after(hookof('java.lang.String'), param)\n" +
                "return restricted, param.result");
        assertTrue(result.arg(1).toboolean());
        assertEquals("unknown", result.arg(2).tojstring());
    }
}
