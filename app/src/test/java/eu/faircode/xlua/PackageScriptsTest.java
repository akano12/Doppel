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

import java.util.HashMap;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

// The scripts of Get.Applications for single packages and user ids (package_probe, package_resolve)
// and for lists (generic_filter_by_uid, packagemanager_getchangedpackages), with Lua stand-ins like
// LocationScriptTest; lists and arrays are stand-ins too, which the tests read back as Lua tables,
// and the exceptions are of the test, because those of Android are stubs in unit tests
public class PackageScriptsTest {
    private static final String STUBS = String.join("\n",
            "function hookof(name, method, class)",
            "  return { getName = function(self) return name end,",
            "    getMethodName = function(self) return method end,",
            "    getClassName = function(self) return class end }",
            "end",
            // A call with arguments, the packages and user ids which stay visible and the values of the process
            "function paramof(args, visible, values)",
            "  local param = { args = args, result = nil, exception = nil }",
            "  function param:getArgument(index) return self.args[index] end",
            "  function param:setArgument(index, value) self.args[index] = value end",
            "  function param:getResult() return self.result end",
            "  function param:setResult(value) self.result = value end",
            "  function param:getException() return self.exception end",
            "  function param:getUid() return 10001 end",
            "  function param:isPackageVisible(name) return visible[name] == true end",
            "  function param:isUidVisible(uid) return visible[uid] == true end",
            "  function param:isVisible(ai) return ai.uid == 10001 or ai.system == true end",
            // XParam.isOwnPackage: the app itself, own.app, also in the lists of whole apps
            "  function param:isOwnPackage(name) return name == nil or name == 'own.app' end",
            "  function param:isInstance(object, name)",
            "    return name == '[Ljava.lang.String;' and type(object) == 'table' and object.length ~= nil end",
            "  function param:getApplicationContext() return values or {} end",
            "  function param:getValue(name, scope) return scope[name] end",
            "  function param:putValue(name, value, scope) scope[name] = value end",
            "  function param:getSetting(name) return self.settings and self.settings[name] end",
            // XParam.isAllowedPackage: the packages of the setting packages.visible, here one name
            "  function param:isAllowedPackage(name) return self.settings ~= nil and self.settings['packages.visible'] == name end",
            // XParam.plainIntent: the intent itself, which the tests of the copy replace
            "  function param:plainIntent(intent) return intent end",
            "  return param",
            "end",
            // A java.util.List and a Java array as Lua sees them
            "function listof(items)",
            "  return { items = items,",
            "    add = function(self, value) self.items[#self.items + 1] = value end,",
            "    get = function(self, index) return self.items[index + 1] end,",
            "    size = function(self) return #self.items end,",
            "    isEmpty = function(self) return #self.items == 0 end,",
            "    remove = function(self, index) table.remove(self.items, index + 1) end,",
            // subList(from, to):clear(), which the scripts use instead of the overloaded remove(int)
            "    subList = function(self, from, to) return { clear = function()",
            "      for i = to, from + 1, -1 do table.remove(self.items, i) end end } end,",
            "    toArray = function(self) return arrayof(table.unpack(self.items)) end }",
            "end",
            Scripts.ARRAYOF,
            // PackageManager.ResolveInfoFlags
            "function flagsof(value)",
            "  return { getValue = function(self) return value end }",
            "end",
            "callingUid = 10001", // Binder.getCallingUid
            // Thread.getStackTrace, with frames of a class and a method
            "frames = { length = 0 }",
            "function frameof(class, method)",
            "  return { getClassName = function(self) return class end, getMethodName = function(self) return method end }",
            "end",
            "local real = luajava",
            "luajava = { new = real.new,",
            "  newInstance = function(name, ...)",
            "    if name == 'java.util.ArrayList' then return listof({}) end",
            "    if name == 'android.content.pm.PackageManager$NameNotFoundException' then",
            "      return { exception = name, message = ... }",
            "    end",
            "    assert(name == 'android.content.pm.ChangedPackages', name)",
            "    local sequence, names = ...",
            "    return { sequence = sequence, names = names }",
            "  end,",
            "  bindClass = function(name)",
            "    if name == 'java.lang.reflect.Array' then",
            "      return { newInstance = function(self, type, length) return { length = length } end }",
            "    end",
            "    if name == 'android.os.Binder' then",
            "      return { getCallingUid = function(self) return callingUid end }",
            "    end",
            "    if name == 'java.lang.Thread' then",
            "      return { currentThread = function(self) return { getStackTrace = function(self) return frames end } end }",
            "    end",
            "    if name == 'android.content.pm.PackageManager$ResolveInfoFlags' then",
            "      return { of = function(self, value) return flagsof(value) end }",
            "    end",
            "    assert(name == 'java.lang.String', name)",
            "    return {}",
            "  end }");

    // An exception of Android, like PackageManager.NameNotFoundException
    public static class ProbeException extends Exception {
        public ProbeException(String message) {
            super(message);
        }
    }

    private static Globals load(String name) throws Exception {
        return Scripts.load(name, STUBS);
    }

    // A hidden package is looked up under a name which is not installed, so Android itself answers
    @Test
    public void hiddenPackageIsLookedUpAsMissing() throws Exception {
        Varargs result = Scripts.run(load("package_probe"),
                "local param = paramof({ [0] = 'com.example.bank', [1] = 0 }, {})\n" +
                        "local restricted, old = before(hookof('PackageManager.getPackageInfo', 'getPackageInfo'), param)\n" +
                        "return restricted, old, param.args[0], param.args[1]");
        assertTrue(result.arg(1).toboolean());
        assertEquals("com.example.bank", result.arg(2).tojstring());
        String substitute = result.arg(3).tojstring();
        assertTrue(substitute, substitute.matches("com\\.example\\.bank\\.x[0-9]{9}"));
        assertEquals(0, result.arg(4).toint());
    }

    @Test
    public void visiblePackageStays() throws Exception {
        Globals globals = load("package_probe");
        globals.set("genuine", CoerceJavaToLua.coerce(new ProbeException("com.android.vending")));
        Varargs result = Scripts.run(globals,
                "local hook = hookof('PackageManager.getPackageInfo', 'getPackageInfo')\n" +
                        "local param = paramof({ [0] = 'com.android.vending', [1] = 0 }, { ['com.android.vending'] = true })\n" +
                        "local restricted = before(hook, param)\n" +
                        "param.exception = genuine\n" +
                        "after(hook, param)\n" +
                        "return restricted, param.args[0], param.result");
        assertFalse(result.arg(1).toboolean());
        assertEquals("com.android.vending", result.arg(2).tojstring());
        assertTrue(result.arg(3).isnil());
    }

    // The exception of Android for the name which is not installed, with the name the app asked for,
    // like for createPackageContext, whose message is not just the name; the same class, stack trace and cause
    @Test
    public void exceptionHasNameOfApp() throws Exception {
        Globals globals = load("package_probe");
        String substitute = Scripts.run(globals,
                "hook = hookof('Context.createPackageContext', 'createPackageContext')\n" +
                        "param = paramof({ [0] = 'com.example.bank', [1] = 0 }, {})\n" +
                        "before(hook, param)\n" +
                        "return param.args[0]").arg1().tojstring();

        ProbeException genuine = new ProbeException("Application package " + substitute + " not found");
        genuine.initCause(new RuntimeException("Remote stack trace"));
        globals.set("genuine", CoerceJavaToLua.coerce(genuine));
        Varargs result = Scripts.run(globals,
                "param.exception = genuine\n" +
                        "return after(hook, param), param.result");

        assertFalse(result.arg(1).toboolean()); // Reported by before
        Throwable fake = (Throwable) result.arg(2).touserdata();
        assertEquals(ProbeException.class, fake.getClass());
        assertEquals("Application package com.example.bank not found", fake.getMessage());
        assertArrayEquals(genuine.getStackTrace(), fake.getStackTrace());
        assertSame(genuine.getCause(), fake.getCause());
    }

    // An exception without a constructor with a message, like ServiceSpecificException, which takes a code too and which
    // LuaJ would make with that constructor and no message: the app gets the exception itself, with the name it asked for,
    // which Java sets (XParam.setMessage), without an error of the script
    public static class CodedException extends Exception {
        public CodedException(int code, String message) {
            super(message);
        }
    }

    @Test
    public void exceptionWithoutMessageConstructor() throws Exception {
        Globals globals = load("package_probe");
        String substitute = Scripts.run(globals,
                "hook = hookof('PackageManager.getPackageInfo', 'getPackageInfo')\n" +
                        "param = paramof({ [0] = 'com.example.bank', [1] = 0 }, {})\n" +
                        "before(hook, param)\n" +
                        "return param.args[0]").arg1().tojstring();
        assertTrue(substitute.startsWith("com.example.bank.x"));
        CodedException genuine = new CodedException(1, "Package " + substitute + " not found");
        globals.set("genuine", CoerceJavaToLua.coerce(genuine));
        globals.set("xparam", CoerceJavaToLua.coerce(new XParam(null, PackageScriptsTest.class.getDeclaredField("STUBS"),
                new HashMap<>())));
        Varargs result = Scripts.run(globals, "param.exception = genuine\n" +
                "function param:setMessage(ex, message) xparam:setMessage(ex, message) end\n" +
                "return after(hook, param), param.result");
        assertFalse(result.arg(1).toboolean());
        assertTrue(result.arg(2).isnil());
        assertEquals("Package com.example.bank not found", genuine.getMessage());
    }

    // AppOpsManager answers differently for a package of the uid: the package is the third argument of the
    // checks of operations, the second of checkPackage
    @Test
    public void appOpsPackages() throws Exception {
        Globals globals = load("package_probe");
        Varargs result = Scripts.run(globals,
                "local op = paramof({ [0] = 'android:coarse_location', [1] = 10123, [2] = 'com.example.bank' }, {})\n" +
                        "before(hookof('AppOpsManager.checkOpNoThrow', 'checkOpNoThrow'), op)\n" +
                        "local unsafe = paramof({ [0] = 'android:coarse_location', [1] = 10123, [2] = 'com.example.bank' }, {})\n" +
                        "before(hookof('AppOpsManager.unsafeCheckOpNoThrow', 'unsafeCheckOpNoThrow'), unsafe)\n" +
                        "local check = paramof({ [0] = 10123, [1] = 'com.example.bank' }, {})\n" +
                        "before(hookof('AppOpsManager.checkPackage', 'checkPackage'), check)\n" +
                        "return op.args[0], op.args[2], unsafe.args[2], check.args[0], check.args[1]");
        assertEquals("android:coarse_location", result.arg(1).tojstring());
        for (int i : new int[]{2, 3, 5})
            assertTrue(String.valueOf(i), result.arg(i).tojstring().startsWith("com.example.bank.x"));
        assertEquals(10123, result.arg(4).toint());
    }

    // Usage access (android:get_usage_stats, code 43) of the app itself reads as not granted: an allowed check gets
    // MODE_DEFAULT (3), a note or start which Android would allow is not made, the other answers stay
    @Test
    public void usageAccessOfAppReadsAsNotGranted() throws Exception {
        Globals globals = load("package_probe");
        Scripts.run(globals, "mode = 0\n" +
                "sdk = 30\n" +
                "local bind = luajava.bindClass\n" +
                "luajava.bindClass = function(name)\n" +
                "  if name == 'android.os.Build$VERSION' then return { SDK_INT = sdk } end\n" +
                "  return bind(name)\n" +
                "end\n" +
                "local appops = { checkOpNoThrow = function(self, op, uid, package)\n" +
                "  asked = { op, uid, package }\n" +
                "  return mode\n" +
                "end }\n" +
                "function call(method, args, result)\n" +
                "  local param = paramof(args, { ['com.example.app'] = true },\n" +
                "    { getOpPackageName = function(self) return 'com.example.app' end })\n" +
                "  param.getThis = function(self) return appops end\n" +
                "  param.unhooked = function(self, fn) return fn() end\n" +
                "  asked = nil\n" +
                "  local restricted = before(hookof('AppOpsManager.' .. method, method), param)\n" +
                "  local answer = param.result\n" +
                "  if answer == nil then param.result = result end\n" +
                "  local changed = after(hookof('AppOpsManager.' .. method, method), param)\n" +
                "  return restricted, answer, changed, param.result, asked and asked[1], asked and asked[2], asked and asked[3]\n" +
                "end");
        String own = "[1] = 10001, [2] = 'com.example.app' }";
        for (String op : new String[]{"'android:get_usage_stats'", "43"})
            for (String method : new String[]{"checkOpNoThrow", "unsafeCheckOpRawNoThrow"}) {
                Varargs check = Scripts.run(globals, "return call('" + method + "', { [0] = " + op + ", " + own + ", 0)");
                assertFalse(method, check.arg(1).toboolean());
                assertTrue(method, check.arg(3).toboolean());
                assertEquals(method, 3, check.arg(4).toint());
            }
        // MODE_FOREGROUND of a raw check is allowed too; switched off, other ops and other uids stay
        assertEquals(3, Scripts.run(globals, "return call('unsafeCheckOpRaw', { [0] = 43, " + own + ", 4)").arg(4).toint());
        assertEquals(1, Scripts.run(globals, "return call('checkOp', { [0] = 43, " + own + ", 1)").arg(4).toint());
        assertEquals(0, Scripts.run(globals,
                "return call('checkOpNoThrow', { [0] = 'android:coarse_location', " + own + ", 0)").arg(4).toint());
        assertEquals(0, Scripts.run(globals,
                "return call('checkOpNoThrow', { [0] = 43, [1] = 10123, [2] = 'com.example.app' }, 0)").arg(4).toint());

        // A note or start which Android would allow answers MODE_DEFAULT without the call; asked without hooks
        for (String method : new String[]{"noteOp", "noteOpNoThrow", "startOp", "startOpNoThrow", "startProxyOp"}) {
            Varargs note = Scripts.run(globals, "return call('" + method + "', { [0] = 'android:get_usage_stats', " + own + ", 0)");
            assertTrue(method, note.arg(1).toboolean());
            assertEquals(method, 3, note.arg(2).toint());
            assertFalse(method, note.arg(3).toboolean());
            assertEquals(method, 3, note.arg(4).toint());
            assertEquals(method, "android:get_usage_stats", note.arg(5).tojstring());
            assertEquals(method, 10001, note.arg(6).toint());
            assertEquals(method, "com.example.app", note.arg(7).tojstring());
        }
        // A proxy note has the package first, and without a uid the uid calling
        Varargs proxy = Scripts.run(globals, "return call('noteProxyOp', { [0] = 43, [1] = 'com.example.app' }, 0)");
        assertTrue(proxy.arg(1).toboolean());
        assertEquals(3, proxy.arg(2).toint());
        assertEquals(10001, proxy.arg(6).toint());
        assertEquals("com.example.app", proxy.arg(7).tojstring());
        assertTrue(Scripts.run(globals,
                "return call('noteProxyOpNoThrow', { [0] = 43, [1] = 'com.example.app', [2] = 10001 }, 0)").arg(1).toboolean());
        // Not allowed by Android, other ops and other uids: the call is made as it is
        Varargs off = Scripts.run(globals, "mode = 1\nreturn call('noteOp', { [0] = 43, " + own + ", 1)");
        assertTrue(off.arg(2).isnil());
        assertEquals(1, off.arg(4).toint());
        Varargs camera = Scripts.run(globals, "mode = 0\nreturn call('noteOp', { [0] = 'android:camera', " + own + ", 0)");
        assertTrue(camera.arg(2).isnil());
        assertTrue(camera.arg(5).isnil());
        Varargs other = Scripts.run(globals, "return call('noteOp', { [0] = 43, [1] = 10123, [2] = 'com.example.bank' }, 0)");
        assertTrue(other.arg(2).isnil());
        assertEquals(0, other.arg(4).toint());
        // The package of a note is not looked up under another name when the framework of the app notes for an app
        // calling it, like a provider checks its caller: the calling uid is of that app
        Varargs caller = Scripts.run(globals,
                "callingUid = 10123\n" +
                        "local param = paramof({ [0] = 'android:read_contacts', [1] = 'com.example.bank', [2] = 10123 }, {})\n" +
                        "local restricted = before(hookof('AppOpsManager.noteProxyOp', 'noteProxyOp'), param)\n" +
                        "after(hookof('AppOpsManager.noteProxyOp', 'noteProxyOp'), param)\n" +
                        "callingUid = 10001\n" +
                        "return restricted, param.args[1]");
        assertFalse(caller.arg(1).toboolean());
        assertEquals("com.example.bank", caller.arg(2).tojstring());
        // A proxy note the app makes by itself for a hidden package is made under a name which is not installed, like
        // for a missing one, also of usage access (the message gets the name back like in exceptionHasNameOfApp)
        for (String op : new String[]{"'android:camera'", "43"}) {
            Varargs probe = Scripts.run(globals,
                    "local param = paramof({ [0] = " + op + ", [1] = 'com.example.bank' }, {})\n" +
                            "local restricted = before(hookof('AppOpsManager.noteProxyOpNoThrow', 'noteProxyOpNoThrow'), param)\n" +
                            "local sent = param.args[1]\n" +
                            "after(hookof('AppOpsManager.noteProxyOpNoThrow', 'noteProxyOpNoThrow'), param)\n" +
                            "return restricted, sent");
            assertTrue(op, probe.arg(1).toboolean());
            assertTrue(op, probe.arg(2).tojstring().startsWith("com.example.bank.x"));
        }
        // So is a note the app makes by itself, which Android 17 answers MODE_IGNORED for a missing package, but not one
        // the framework of the app makes for an app calling it
        for (String method : new String[]{"noteOp", "noteOpNoThrow"}) {
            Varargs probe = Scripts.run(globals,
                    "local param = paramof({ [0] = 27, [1] = 10123, [2] = 'com.example.bank' }, {})\n" +
                            "local restricted = before(hookof('AppOpsManager." + method + "', '" + method + "'), param)\n" +
                            "local sent = param.args[2]\n" +
                            "after(hookof('AppOpsManager." + method + "', '" + method + "'), param)\n" +
                            "callingUid = 10123\n" +
                            "local framework = paramof({ [0] = 27, [1] = 10123, [2] = 'com.example.bank' }, {})\n" +
                            "local made = before(hookof('AppOpsManager." + method + "', '" + method + "'), framework)\n" +
                            "after(hookof('AppOpsManager." + method + "', '" + method + "'), framework)\n" +
                            "callingUid = 10001\n" +
                            "return restricted, sent, made, framework.args[2]");
            assertTrue(method, probe.arg(1).toboolean());
            assertTrue(method, probe.arg(2).tojstring().startsWith("com.example.bank.x"));
            assertFalse(method, probe.arg(3).toboolean());
            assertEquals(method, "com.example.bank", probe.arg(4).tojstring());
        }
        // The audio checks have the package after the usage and the uid
        Varargs audio = Scripts.run(globals,
                "local param = paramof({ [0] = 27, [1] = 1, [2] = 10123, [3] = 'com.example.bank' }, {})\n" +
                        "local restricted = before(hookof('AppOpsManager.checkAudioOp', 'checkAudioOp'), param)\n" +
                        "local sent = param.args[3]\n" +
                        "after(hookof('AppOpsManager.checkAudioOp', 'checkAudioOp'), param)\n" +
                        "return restricted, sent");
        assertTrue(audio.arg(1).toboolean());
        assertTrue(audio.arg(2).tojstring().startsWith("com.example.bank.x"));

        // From Android 11 another app is not idle without usage access; the app itself and Android 10 stay
        Varargs idle = Scripts.run(globals, "return call('isAppInactive', { [0] = 'com.example.bank' }, true)");
        assertTrue(idle.arg(3).toboolean());
        assertFalse(idle.arg(4).toboolean());
        assertTrue(Scripts.run(globals, "return call('isAppInactive', { [0] = 'com.example.app' }, true)").arg(4).toboolean());
        assertTrue(Scripts.run(globals, "sdk = 29\nreturn call('isAppInactive', { [0] = 'com.example.bank' }, true)")
                .arg(4).toboolean());
    }

    // The standby bucket of a package of another uid throws the SecurityException of UsageStatsService, also where
    // Android, for an app with usage access, answered or found no such package (a hidden one is looked up under a name
    // which is not installed); a package of the app's own uid, and Android's own SecurityException keep
    // Android's answer
    @Test
    public void standbyBucketOfOtherUidIsRefused() throws Exception {
        Globals globals = load("package_probe");
        Scripts.run(globals, "local make = luajava.newInstance\n" +
                "luajava.newInstance = function(name, ...)\n" +
                "  if name == 'java.lang.SecurityException' then return { class = name, message = ... } end\n" +
                "  return make(name, ...)\n" +
                "end\n" +
                "local uids = { ['com.example.app'] = 10001, ['com.example.shared'] = 10001, ['com.android.settings'] = 1000 }\n" +
                "local pm = { getPackageUid = function(self, name, flags)\n" +
                "  assert(unhooked and flags == 0)\n" +
                "  if uids[name] == nil then error('NameNotFoundException') end\n" +
                "  return uids[name] end }\n" +
                "function exceptionof(class) return { class = class, getMessage = function(self) return 'message' end } end\n" +
                "method = 'getAppStandbyBucket'\n" +
                "function bucket(name, result, exception)\n" +
                "  local param = paramof({ [0] = name }, { ['com.example.app'] = true, ['com.example.shared'] = true,\n" +
                "    ['com.android.settings'] = true }, { getPackageManager = function(self) return pm end })\n" +
                "  param.unhooked = function(self, fn) unhooked = true local value = fn() unhooked = false return value end\n" +
                "  param.isInstance = function(self, object, class) return object.class == class end\n" +
                "  local hook = hookof('UsageStatsManager.' .. method, method)\n" +
                "  before(hook, param)\n" +
                "  param.result, param.exception = result, exception\n" +
                "  local restricted = after(hook, param)\n" +
                "  local r = param.result\n" +
                "  if type(r) == 'table' then return restricted, r.class, r.message end\n" +
                "  return restricted, r\n" +
                "end");
        for (String lua : new String[]{"'com.android.settings', 10", "'com.example.bank', nil, " +
                "exceptionof('java.lang.IllegalArgumentException')", "nil, nil, exceptionof('java.lang.IllegalArgumentException')"}) {
            Varargs refused = Scripts.run(globals, "return bucket(" + lua + ")");
            assertTrue(lua, refused.arg(1).toboolean());
            assertEquals(lua, "java.lang.SecurityException", refused.arg(2).tojstring());
            assertEquals(lua, "Don't have permission to query app standby bucket", refused.arg(3).tojstring());
        }
        for (String lua : new String[]{"'com.example.app', 10", "'com.example.shared', 20"}) {
            Varargs kept = Scripts.run(globals, "return bucket(" + lua + ")");
            assertFalse(lua, kept.arg(1).toboolean());
            assertTrue(lua, kept.arg(2).toint() >= 10);
        }
        Varargs denied = Scripts.run(globals, "return bucket('com.example.bank', nil, exceptionof('java.lang.SecurityException'))");
        assertFalse(denied.arg(1).toboolean());
        assertTrue(denied.arg(2).isnil());
        // The least bucket the app can be in, from Android 13, has a message of its own
        assertEquals("Don't have permission to query min app standby bucket", Scripts.run(globals,
                "method = 'getAppMinStandbyBucket' return bucket('com.android.settings', 10)").arg(3).tojstring());
    }

    // The enabled settings of a package and an attribution check of a uid are looked up under a name which is not
    // installed, like the other checks of packages (package_probe)
    @Test
    public void enabledSettingsOfHiddenPackages() throws Exception {
        Globals globals = load("package_probe");
        Varargs result = Scripts.run(globals,
                "local op = paramof({ [0] = 'android:coarse_location', [1] = 10123, [2] = 'com.example.bank' }, {})\n" +
                        "before(hookof('AppOpsManager.checkOpRawNoThrow/attribution', 'checkOpRawNoThrow'), op)\n" +
                        "local enabled = paramof({ [0] = 'com.example.bank', [1] = 2, [2] = 0 }, {})\n" +
                        "before(hookof('PackageManager.setApplicationEnabledSetting', 'setApplicationEnabledSetting'), enabled)\n" +
                        "return op.args[2], enabled.args[0], enabled.args[1]");
        assertTrue(result.arg(1).tojstring().startsWith("com.example.bank.x"));
        assertTrue(result.arg(2).tojstring().startsWith("com.example.bank.x"));
        assertEquals(2, result.arg(3).toint());
    }

    // A provider of the app checks the app calling it (ContentProvider.getCallingPackage, getCallingAttributionSource
    // from Android 12), which is not a probe, with an entry for after like any other call, inside a call which was a
    // probe; the same check of the code of the app is a probe, also with a calling user id the app set itself
    @Test
    public void checkPackageOfCaller() throws Exception {
        Globals globals = load("package_probe");
        String substitute = Scripts.run(globals,
                "callingUid = 10123\n" +
                        "frames = { length = 1, frameof('android.content.ContentProvider', 'getCallingPackage') }\n" +
                        "hook = hookof('AppOpsManager.checkPackage', 'checkPackage')\n" +
                        "probe = paramof({ [0] = 10124, [1] = 'com.example.bank' }, {})\n" +
                        "before(hook, probe)\n" +
                        "return probe.args[1]").arg1().tojstring();
        assertTrue(substitute, substitute.startsWith("com.example.bank.x"));

        globals.set("genuine", CoerceJavaToLua.coerce(new ProbeException(substitute)));
        Varargs result = Scripts.run(globals,
                "local caller = paramof({ [0] = 10123, [1] = 'com.example.bank' }, {})\n" +
                        "local restricted = before(hook, caller)\n" +
                        "after(hook, caller)\n" +
                        "probe.exception = genuine\n" +
                        "after(hook, probe)\n" +
                        "return restricted, caller.args[1], probe.result");
        assertFalse(result.arg(1).toboolean());
        assertEquals("com.example.bank", result.arg(2).tojstring());
        assertEquals("com.example.bank", ((Throwable) result.arg(3).touserdata()).getMessage());

        Varargs checks = Scripts.run(load("package_probe"),
                "callingUid = 10123\n" +
                        "local function check(...)\n" +
                        "  frames = { length = select('#', ...), ... }\n" +
                        "  local param = paramof({ [0] = 10123, [1] = 'com.example.bank' }, {})\n" +
                        "  local hook = hookof('AppOpsManager.checkPackage', 'checkPackage')\n" +
                        "  local restricted = before(hook, param)\n" +
                        "  after(hook, param)\n" +
                        "  return restricted\n" +
                        "end\n" +
                        "return check(frameof('android.content.ContentProvider', 'getCallingAttributionSource')), check(),\n" +
                        "  check(frameof('com.example.Provider', 'getCallingPackage'))");
        assertFalse("getCallingAttributionSource", checks.arg(1).toboolean());
        assertTrue("code of the app", checks.arg(2).toboolean());
        assertTrue("class of the app", checks.arg(3).toboolean());
    }

    // Android checks the app calling the app inside the app, which are not probes: a slice of the app gets the label of
    // the app binding it for the slice which asks for the permission (SliceProvider.getPermissionString), with the
    // package asked without the hooks, and a speech recognizer of the app on Android 11 the app op to record audio of the
    // app calling it (RecognitionService.checkPermissions); the same lookups of the code of the app, of a package of
    // another user id, outside a call of another app and for another user id stay probes
    @Test
    public void checksOfCallerForAndroid() throws Exception {
        Varargs result = Scripts.run(load("package_probe"),
                "local unhooked = false\n" +
                        "local uids = { ['com.example.bank'] = 10123, ['com.example.other'] = 10124 }\n" +
                        "local context = { getPackageManager = function(self) return { getPackageUid = function(self, name, flags)\n" +
                        "  assert(unhooked, 'with the hooks') return uids[name] or error('NameNotFoundException') end } end }\n" +
                        "local function check(method, args, index, ...)\n" +
                        "  frames = { length = select('#', ...), ... }\n" +
                        "  local param = paramof(args, {}, context)\n" +
                        "  param.unhooked = function(self, fn)\n" +
                        "    unhooked = true\n" +
                        "    local ok, value = pcall(fn)\n" +
                        "    unhooked = false\n" +
                        "    if not ok then error(value, 0) end\n" +
                        "    return value\n" +
                        "  end\n" +
                        "  local hook = hookof('PackageManager.' .. method, method)\n" +
                        "  local restricted = before(hook, param)\n" +
                        "  after(hook, param)\n" +
                        "  return tostring(restricted) .. ':' .. tostring(param.args[index] == args.asked)\n" +
                        "end\n" +
                        "local function info(name) return { [0] = name, [1] = 0, asked = name } end\n" +
                        "local function op(uid) return { [0] = 'android:record_audio', [1] = uid, [2] = 'com.example.bank',\n" +
                        "  asked = 'com.example.bank' } end\n" +
                        "local slice = frameof('android.app.slice.SliceProvider', 'getPermissionString')\n" +
                        "local recognizer = frameof('android.speech.RecognitionService', 'checkPermissions')\n" +
                        "local own = frameof('com.example.Slices', 'getPermissionString')\n" +
                        "callingUid = 10123\n" +
                        "local calls = { check('getApplicationInfo', info('com.example.bank'), 0, slice),\n" +
                        "  check('getApplicationInfoAsUser', info('com.example.bank'), 0, slice),\n" +
                        "  check('getApplicationInfo', info('com.example.other'), 0, slice),\n" +
                        "  check('getApplicationInfo', info('com.example.bank'), 0),\n" +
                        "  check('getApplicationInfo', info('com.example.bank'), 0, own),\n" +
                        "  check('unsafeCheckOpRawNoThrow', op(10123), 2, recognizer),\n" +
                        "  check('unsafeCheckOpRawNoThrow', op(10124), 2, recognizer),\n" +
                        "  check('unsafeCheckOpRawNoThrow', op(10123), 2) }\n" +
                        "callingUid = 10001\n" +
                        "table.insert(calls, check('getApplicationInfo', info('com.example.bank'), 0, slice))\n" +
                        "return table.concat(calls, ' ')");
        assertEquals("false:true false:true true:false true:false true:false false:true true:false true:false true:false",
                result.arg1().tojstring());
    }

    // The package is the second argument of checkPermission, checkSignatures checks both
    @Test
    public void packageArguments() throws Exception {
        Globals globals = load("package_probe");
        Varargs permission = Scripts.run(globals,
                "local param = paramof({ [0] = 'android.permission.INTERNET', [1] = 'com.example.bank' }, {})\n" +
                        "before(hookof('PackageManager.checkPermission', 'checkPermission'), param)\n" +
                        "return param.args[0], param.args[1]");
        assertEquals("android.permission.INTERNET", permission.arg(1).tojstring());
        assertTrue(permission.arg(2).tojstring().startsWith("com.example.bank.x"));

        Varargs signatures = Scripts.run(globals,
                "local param = paramof({ [0] = 'com.example.app', [1] = 'com.example.bank' }, { ['com.example.app'] = true })\n" +
                        "before(hookof('PackageManager.checkSignatures', 'checkSignatures'), param)\n" +
                        "return param.args[0], param.args[1]");
        assertEquals("com.example.app", signatures.arg(1).tojstring());
        assertTrue(signatures.arg(2).tojstring().startsWith("com.example.bank.x"));
        // The storage of another app, like its sizes, by its package, the second argument (volume, package, user)
        Varargs storage = Scripts.run(globals,
                "local param = paramof({ [0] = 'uuid', [1] = 'com.example.bank', [2] = 'user' }, {})\n" +
                        "before(hookof('StorageStatsManager.queryStatsForPackage', 'queryStatsForPackage'), param)\n" +
                        "return param.args[0], param.args[1]");
        assertEquals("uuid", storage.arg(1).tojstring());
        assertTrue(storage.arg(2).tojstring().startsWith("com.example.bank.x"));
    }

    // An intent with a selector is sent by the selector, so the package of the intent itself does not count for it
    @Test
    public void selectorOfIntentIsSubstituted() throws Exception {
        Varargs result = Scripts.run(load("package_probe"),
                "local base = luajava.newInstance\n" +
                        "luajava.newInstance = function(name, ...)\n" +
                        "  if name == 'android.content.Intent' then\n" +
                        "    return { from = ..., setSelector = function(self, selector) self.selector = selector end,\n" +
                        "      setPackage = function(self, name) self.package = name return self end }\n" +
                        "  end\n" +
                        "  return base(name, ...)\n" +
                        "end\n" +
                        "function intentof(packageName, selector)\n" +
                        "  return { getComponent = function(self) return nil end,\n" +
                        "    getPackage = function(self) return packageName end,\n" +
                        "    getSelector = function(self) return selector end }\n" +
                        "end\n" +
                        "local hook = hookof('LauncherApps.resolveActivity', 'resolveActivity')\n" +
                        "local selector = intentof('com.example.bank', nil)\n" +
                        "local outer = intentof('com.example.app', selector)\n" +
                        "local hidden = paramof({ [0] = outer }, { ['com.example.app'] = true })\n" +
                        "hidden.isInstance = function(self, object, name) return name == 'android.content.Intent' end\n" +
                        "local restricted = before(hook, hidden)\n" +
                        "local copy = hidden.args[0]\n" +
                        "local visibleSelector = intentof('com.example.app', nil)\n" +
                        "local other = intentof('com.example.bank', visibleSelector)\n" +
                        "local visible = paramof({ [0] = other }, { ['com.example.app'] = true })\n" +
                        "visible.isInstance = hidden.isInstance\n" +
                        "local stays = before(hook, visible)\n" +
                        "return restricted, copy ~= outer, copy.from == outer, copy.selector.package,\n" +
                        "  stays, visible.args[0] == other");
        assertTrue(result.arg(1).toboolean());
        assertTrue(result.arg(2).toboolean());
        assertTrue(result.arg(3).toboolean());
        assertTrue(result.arg(4).tojstring().startsWith("com.example.bank.x"));
        // A visible selector gives nothing, whatever the package of the intent is
        assertFalse(result.arg(5).toboolean());
        assertTrue(result.arg(6).toboolean());
    }

    // Android moves the stream of a share to the clip data of the intent of an activity, with the permission to read it,
    // here on the copy with the substitute; the intent of the app gets both, like without Doppel, also when the call failed
    // after the move, and keeps its own clip data; other kinds of PendingIntent, which Android does not move, change nothing
    @Test
    public void streamOfShareMovesToIntentOfApp() throws Exception {
        Varargs result = Scripts.run(load("package_probe"),
                "local base = luajava.newInstance\n" +
                        "luajava.newInstance = function(name, ...)\n" +
                        "  if name == 'android.content.Intent' then\n" +
                        "    local from = ...\n" +
                        "    return intentof(from.package, from.clip, from.flags)\n" +
                        "  end\n" +
                        "  return base(name, ...)\n" +
                        "end\n" +
                        "function intentof(packageName, clip, flags)\n" +
                        "  return { package = packageName, clip = clip, flags = flags,\n" +
                        "    getComponent = function(self) return nil end,\n" +
                        "    getSelector = function(self) return nil end,\n" +
                        "    getPackage = function(self) return self.package end,\n" +
                        "    setPackage = function(self, name) self.package = name return self end,\n" +
                        "    getClipData = function(self) return self.clip end,\n" +
                        "    setClipData = function(self, clip) self.clip = clip end,\n" +
                        "    getFlags = function(self) return self.flags end,\n" +
                        "    setFlags = function(self, flags) self.flags = flags return self end }\n" +
                        "end\n" +
                        // The intent of the app for WhatsApp, which is hidden, after the call with what Android did on the copy
                        "function share(method, clip, failure)\n" +
                        "  local intent = intentof('com.whatsapp', clip, 268435456)\n" + // FLAG_ACTIVITY_NEW_TASK
                        "  local hook = hookof('PendingIntent.' .. method, method)\n" +
                        "  local param = paramof({ [0] = 'context', [1] = 0, [2] = intent, [3] = 67108864 }, {})\n" +
                        "  param.isInstance = function(self, object, name)\n" +
                        "    return name == 'android.content.Intent' and type(object) == 'table' end\n" +
                        "  before(hook, param)\n" +
                        "  local copy = param.args[2]\n" +
                        "  if method == 'getActivity' and copy.clip == nil then\n" +
                        "    copy.clip = 'stream'\n" +
                        "    copy.flags = copy.flags + 1\n" + // FLAG_GRANT_READ_URI_PERMISSION
                        "  end\n" +
                        "  param.exception = failure\n" +
                        "  after(hook, param)\n" +
                        "  return copy ~= intent and copy.package ~= 'com.whatsapp', intent.package, intent.clip, intent.flags\n" +
                        "end\n" +
                        "local failure = { getMessage = function(self) return nil end }\n" +
                        "local substituted, packageName, clip, flags = share('getActivity', nil, nil)\n" +
                        "local _, _, failedClip, failedFlags = share('getActivity', nil, failure)\n" +
                        "local _, _, ownClip, ownFlags = share('getActivity', 'own', nil)\n" +
                        "local _, _, broadcastClip, broadcastFlags = share('getBroadcast', nil, nil)\n" +
                        "return substituted, packageName, clip, flags, failedClip, failedFlags, ownClip, ownFlags,\n" +
                        "  broadcastClip, broadcastFlags");
        assertTrue(result.arg(1).toboolean());
        assertEquals("com.whatsapp", result.arg(2).tojstring());
        assertEquals("stream", result.arg(3).tojstring());
        assertEquals(268435457, result.arg(4).toint());
        assertEquals("stream", result.arg(5).tojstring());
        assertEquals(268435457, result.arg(6).toint());
        assertEquals("own", result.arg(7).tojstring());
        assertEquals(268435456, result.arg(8).toint());
        assertTrue(result.arg(9).isnil());
        assertEquals(268435456, result.arg(10).toint());
    }

    // The callback of a sent PendingIntent or IntentSender gets the intent Android sent with the names the app asked for,
    // of its package, component and selector; other names stay
    @Test
    public void callbackIntentHasNamesOfApp() throws Exception {
        Varargs result = Scripts.run(load("package_probe"),
                "local base = luajava.newInstance\n" +
                        "luajava.newInstance = function(name, ...)\n" +
                        "  if name == 'android.content.ComponentName' then return componentof(...) end\n" +
                        "  return base(name, ...)\n" +
                        "end\n" +
                        "function componentof(packageName, className)\n" +
                        "  return { getPackageName = function(self) return packageName end,\n" +
                        "    getClassName = function(self) return className end }\n" +
                        "end\n" +
                        "function intentof(packageName, component, selector)\n" +
                        "  return { package = packageName, component = component, selector = selector,\n" +
                        "    getPackage = function(self) return self.package end,\n" +
                        "    setPackage = function(self, name) self.package = name return self end,\n" +
                        "    getComponent = function(self) return self.component end,\n" +
                        "    setComponent = function(self, component) self.component = component return self end,\n" +
                        "    getSelector = function(self) return self.selector end }\n" +
                        "end\n" +
                        "function send(hook, intent)\n" +
                        "  local param = paramof({ [0] = intent, [1] = 0, [2] = nil, [3] = nil }, {})\n" +
                        "  param.settings = { ['package_probe.suffix'] = '.x123456789' }\n" +
                        "  local restricted = before(hook, param)\n" +
                        "  after(hook, param)\n" +
                        "  return restricted\n" +
                        "end\n" +
                        "local pending = hookof('PendingIntent.FinishedDispatcher.performReceive', 'performReceive')\n" +
                        "local sender = hookof('IntentSender.FinishedDispatcher.performReceive', 'performReceive')\n" +
                        "local activity = intentof(nil, componentof('com.example.bank.x123456789', 'com.example.bank.Main'), nil)\n" +
                        "local broadcast = intentof('com.example.bank.x123456789', nil, nil)\n" +
                        "local selector = intentof('com.example.bank.x123456789', nil, nil)\n" +
                        "local chooser = intentof(nil, nil, selector)\n" +
                        "local other = intentof('com.example.app', componentof('com.example.app', 'com.example.app.Main'), nil)\n" +
                        "return send(pending, activity), activity.component:getPackageName(), activity.component:getClassName(),\n" +
                        "  send(pending, broadcast), broadcast.package, send(sender, chooser), selector.package,\n" +
                        "  send(sender, other), other.package, other.component:getPackageName()");
        for (int i : new int[]{1, 4, 6, 8})
            assertFalse(String.valueOf(i), result.arg(i).toboolean());
        assertEquals("com.example.bank", result.arg(2).tojstring());
        assertEquals("com.example.bank.Main", result.arg(3).tojstring());
        assertEquals("com.example.bank", result.arg(5).tojstring());
        assertEquals("com.example.bank", result.arg(7).tojstring());
        assertEquals("com.example.app", result.arg(9).tojstring());
        assertEquals("com.example.app", result.arg(10).tojstring());
    }

    // A permission of a user id which is not in use is denied, like the ones of hidden apps; visible ones stay
    @Test
    public void permissionOfHiddenUidIsDenied() throws Exception {
        Varargs result = Scripts.run(load("package_resolve"),
                "local hook = hookof('Context.checkPermission', 'checkPermission')\n" +
                        "local granted = paramof({ [0] = 'android.permission.INTERNET', [1] = 1, [2] = 10060 }, {})\n" +
                        "granted.result = 0\n" +
                        "local visible = paramof({ [0] = 'android.permission.INTERNET', [1] = 1, [2] = 10050 }, { [10050] = true })\n" +
                        "visible.result = 0\n" +
                        "local denied = paramof({ [0] = 'android.permission.INTERNET', [1] = 1, [2] = 10060 }, {})\n" +
                        "denied.result = -1\n" +
                        "return after(hook, granted), granted.result, after(hook, visible), visible.result,\n" +
                        "  after(hook, denied), denied.result");
        assertTrue(result.arg(1).toboolean());
        assertEquals(-1, result.arg(2).toint());
        assertFalse(result.arg(3).toboolean());
        assertEquals(0, result.arg(4).toint());
        assertFalse(result.arg(5).toboolean());
        assertEquals(-1, result.arg(6).toint());
    }

    // The hidden checks of a uid which ask Android or the package manager themselves: the overload with a token
    // (uid third) and ActivityManager.checkComponentPermission (uid second), which grants root, the system, no
    // permission and the uid owning the component without asking, also for a user id which is not in use
    @Test
    public void componentPermissionOfHiddenUidIsDenied() throws Exception {
        Varargs result = Scripts.run(load("package_resolve"),
                "local function check(method, args)\n" +
                        "  local param = paramof(args, { [10050] = true })\n" +
                        "  param.result = 0\n" +
                        "  local restricted = after(hookof('Context.checkPermission', method), param)\n" +
                        "  return restricted, param.result\n" +
                        "end\n" +
                        "local p = 'android.permission.INTERNET'\n" +
                        "local token = { check('checkPermission', { [0] = p, [1] = 1, [2] = 10060, [3] = 'token' }) }\n" +
                        "local hidden = { check('checkComponentPermission', { [0] = p, [1] = 10060, [2] = -1, [3] = true }) }\n" +
                        "local visible = { check('checkComponentPermission', { [0] = p, [1] = 10050, [2] = -1, [3] = true }) }\n" +
                        "local owner = { check('checkComponentPermission', { [0] = p, [1] = 1010060, [2] = 10060, [3] = true }) }\n" +
                        "local none = { check('checkComponentPermission', { [0] = nil, [1] = 10060, [2] = -1, [3] = true }) }\n" +
                        "local system = { check('checkComponentPermission', { [0] = p, [1] = 1001000, [2] = -1, [3] = true }) }\n" +
                        // The one with a device in front of the owning uid, from Android 15
                        "local device = { check('checkComponentPermission', { [0] = p, [1] = 10060, [2] = 10060, [3] = -1, [4] = true }) " +
                                "}\n" +
                        "local deviceowner = { check('checkComponentPermission', { [0] = p, [1] = 1010060, [2] = 0, [3] = 10060, [4] = " +
                                "true }) }\n" +
                        // ActivityManager.checkUidPermission, without a process
                        "local uid = { check('checkUidPermission', { [0] = p, [1] = 10060 }) }\n" +
                        "local own = { check('checkUidPermission', { [0] = p, [1] = 10050 }) }\n" +
                        "return token[1], token[2], hidden[1], hidden[2], visible[1], visible[2], owner[1], owner[2],\n" +
                        "  none[1], none[2], system[1], system[2], deviceowner[1], deviceowner[2], device[1], device[2],\n" +
                        "  table.concat({ tostring(uid[1]), uid[2], tostring(own[1]), own[2] }, ' ')");
        assertTrue(result.arg(1).toboolean());
        assertEquals(-1, result.arg(2).toint());
        assertTrue(result.arg(3).toboolean());
        assertEquals(-1, result.arg(4).toint());
        for (int i = 5; i <= 13; i += 2) {
            assertFalse(String.valueOf(i), result.arg(i).toboolean());
            assertEquals(String.valueOf(i), 0, result.arg(i + 1).toint());
        }
        assertTrue(result.arg(15).toboolean());
        assertEquals(-1, result.arg(16).toint());
        assertEquals("true -1 false 0", result.arg(17).tojstring());
    }

    // A provider of the app checks the permission of the app calling it inside the app (checkPermissionAndAppOp of
    // ContentProvider until Android 11, checkPermission later), and until Android 11 a speech recognizer of the app the
    // permission to record audio of the app calling it (RecognitionService.checkPermissions), which get the real answer,
    // like Android gives; the checks of the code of the app, of other permissions below the recognizer and of other user
    // ids stay denied
    @Test
    public void permissionOfCallerForAndroid() throws Exception {
        Varargs result = Scripts.run(load("package_resolve"),
                "local function check(uid, permission, ...)\n" +
                        "  frames = { length = select('#', ...), ... }\n" +
                        "  local param = paramof({ [0] = permission, [1] = 1, [2] = uid, [3] = 'token' }, {})\n" +
                        "  param.result = 0\n" +
                        "  local restricted = after(hookof('Context.checkPermission/token', 'checkPermission'), param)\n" +
                        "  return tostring(restricted) .. ':' .. param.result\n" +
                        "end\n" +
                        "callingUid = 10060\n" +
                        "local read, audio = 'com.example.READ', 'android.permission.RECORD_AUDIO'\n" +
                        "local android = frameof('android.content.ContentProvider', 'checkPermissionAndAppOp')\n" +
                        "local recognizer = frameof('android.speech.RecognitionService', 'checkPermissions')\n" +
                        "return check(10060, read, frameof('dalvik.system.VMStack', 'getThreadStackTrace'), android),\n" +
                        "  check(10060, read, frameof('com.example.Provider', 'query')), check(10070, read, android),\n" +
                        "  check(10060, audio, recognizer), check(10060, read, recognizer), check(10070, audio, recognizer),\n" +
                        "  check(10060, audio, frameof('com.example.Recognizer', 'checkPermissions')),\n" +
                        "  check(10060, read, frameof('android.content.ContentProvider', 'checkPermission')),\n" +
                        "  check(10070, read, frameof('android.content.ContentProvider', 'checkPermission')),\n" +
                        "  check(10060, read, frameof('com.example.Provider', 'checkPermission'))");
        StringBuilder text = new StringBuilder();
        for (int i = 1; i <= result.narg(); i++)
            text.append(i > 1 ? " " : "").append(result.arg(i).tojstring());
        assertEquals("false:0 true:-1 true:-1 false:0 true:-1 true:-1 true:-1 false:0 true:-1 true:-1", text.toString());
    }

    // Calls which name the app after the permission or the context
    @Test
    public void secondArgumentIsHidden() throws Exception {
        for (String method : new String[]{"checkPackageNamePermission", "createSpeechRecognizer", "isAppFunctionEnabled"}) {
            Varargs result = Scripts.run(load("package_probe"),
                    "local param = paramof({ [0] = 'com.example.bank', [1] = 'com.example.bank' }, {})\n" +
                            "local changed = before(hookof('Some." + method + "', '" + method + "'), param)\n" +
                            "return changed, param.args[0], param.args[1]");
            assertTrue(method, result.arg1().toboolean());
            assertEquals(method, "com.example.bank", result.arg(2).tojstring());
            assertTrue(method, result.arg(3).tojstring().startsWith("com.example.bank.x"));
        }
    }

    // An array of targets is copied, the array of the app stays as it is
    @Test
    public void arrayOfAppStays() throws Exception {
        Varargs result = Scripts.run(load("package_probe"),
                "local targets = arrayof('com.android.vending', 'com.example.bank')\n" +
                        "local param = paramof({ [0] = 'com.example.app', [1] = targets },\n" +
                        "  { ['com.example.app'] = true, ['com.android.vending'] = true })\n" +
                        "before(hookof('PackageManager.canPackageQuery/targets', 'canPackageQuery'), param)\n" +
                        "return targets[2], param.args[1] ~= targets, param.args[1][1], param.args[1][2]");
        assertEquals("com.example.bank", result.arg(1).tojstring());
        assertTrue(result.arg(2).toboolean());
        assertEquals("com.android.vending", result.arg(3).tojstring());
        assertTrue(result.arg(4).tojstring().startsWith("com.example.bank.x"));
    }

    // Hooks of methods which the hooked method calls, like getPackageInfoAsUser, leave the substitute
    // and the exception to the hook which made it; the calls on a thread end in reverse order
    @Test
    public void nestedHooksLeaveSubstitute() throws Exception {
        Globals globals = load("package_probe");
        String substitute = Scripts.run(globals,
                "values = {}\n" +
                        "hook = hookof('PackageManager.getPackageInfo', 'getPackageInfo')\n" +
                        "outer = paramof({ [0] = 'com.example.bank', [1] = 0 }, {}, values)\n" +
                        "before(hook, outer)\n" +
                        "return outer.args[0]").arg1().tojstring();

        globals.set("genuine", CoerceJavaToLua.coerce(new ProbeException(substitute)));
        Varargs result = Scripts.run(globals,
                "local inner = paramof({ [0] = outer.args[0], [1] = 0 }, {}, values)\n" +
                        "local nested = before(hook, inner)\n" +
                        "inner.exception = genuine\n" +
                        "after(hook, inner)\n" +
                        "outer.exception = genuine\n" +
                        "after(hook, outer)\n" +
                        "return nested, inner.args[0] == outer.args[0], inner.result, outer.result");
        assertFalse(result.arg(1).toboolean());
        assertTrue(result.arg(2).toboolean());
        assertTrue(result.arg(3).isnil());
        assertEquals("com.example.bank", ((Throwable) result.arg(4).touserdata()).getMessage());
    }

    // The suffix is random, so apps cannot ask for a substitute: the one of the app for the boot (see FakeIds), the same
    // in every process of the app, else the same for the process
    @Test
    public void suffixIsRandom() throws Exception {
        Globals globals = load("package_probe");
        String suffix = "local param = paramof({}, {}, values)\nreturn suffixof(param)";
        String one = Scripts.run(globals, "local values = {}\n" + suffix).arg1().tojstring();
        String two = Scripts.run(globals, "local values = {}\n" + suffix).arg1().tojstring();
        String same = Scripts.run(globals, "local values = { ['package_probe.suffix'] = '" + one + "' }\n" + suffix)
                .arg1().tojstring();
        assertTrue(one, one.matches("\\.x[0-9]{9}"));
        assertNotEquals(one, two);
        assertEquals(one, same);
        String boot = Scripts.run(globals, "local param = paramof({}, {}, { ['package_probe.suffix'] = '" + one + "' })\n" +
                "param.settings = { ['package_probe.suffix'] = '.x123456789' }\n" +
                "return suffixof(param)").arg1().tojstring();
        assertEquals(".x123456789", boot);
    }

    // A shared user id of a visible app, like of Google Play services, stays visible
    @Test
    public void sharedUserOfVisibleApp() throws Exception {
        Globals globals = load("package_resolve");
        Varargs visible = Scripts.run(globals,
                "local param = paramof({ [0] = 10050 }, { [10050] = true })\n" +
                        "param.result = 'com.google.uid.shared:10050'\n" +
                        "local restricted = after(hookof('PackageManager.getNameForUid', 'getNameForUid'), param)\n" +
                        "return restricted, param.result");
        assertFalse(visible.arg(1).toboolean());
        assertEquals("com.google.uid.shared:10050", visible.arg(2).tojstring());

        Varargs hidden = Scripts.run(globals,
                "local param = paramof({ [0] = 10060 }, {})\n" +
                        "param.result = 'com.example.shared:10060'\n" +
                        "local restricted = after(hookof('PackageManager.getNameForUid', 'getNameForUid'), param)\n" +
                        "return restricted, param.result");
        assertTrue(hidden.arg(1).toboolean());
        assertTrue(hidden.arg(2).isnil());
    }

    // An intent any app may handle, like a link, resolves like on a device without the hidden apps, so it agrees with
    // queryIntentActivities: nothing when only a hidden app handles it, the only visible app, or the chooser of
    // Android when several visible apps can and the hidden one was the default; an intent for a hidden app gives nothing
    @Test
    public void linksResolveLikeWithoutHiddenApps() throws Exception {
        Globals globals = load("package_resolve");
        // The Android classes are stand-ins, like the rest of the stubs
        String setup = "local base, bind = luajava.newInstance, luajava.bindClass\n" +
                "luajava.newInstance = function(name, from)\n" +
                "  if name == 'android.content.Intent' then\n" +
                "    return { setClassName = function(self, p, c) self.target = p .. '/' .. c return self end } end\n" +
                "  if name == 'android.os.Bundle' then return { values = {},\n" +
                "    putBoolean = function(self, key, value) self.values[key] = value end } end\n" +
                "  if name == 'android.content.pm.ResolveInfo' then\n" +
                "    local copy = { copied = true } for key, value in pairs(from) do copy[key] = value end return copy end\n" +
                "  return base(name, from) end\n" +
                // The release of Android, the system apps and the default browser of the device (config_defaultBrowser)
                "local sdk, system, priorities, config = 34, {}, {}\n" +
                // A Parcel gives back a Bundle of its own with what was written to it
                "local parcel\n" +
                "luajava.bindClass = function(name)\n" +
                "  if name == 'android.os.Build$VERSION' then return { SDK_INT = sdk } end\n" +
                "  if name == 'android.os.Parcel' then return { obtain = function() parcel = {\n" +
                "    writeBundle = function(self, bundle) self.bundle = bundle end,\n" +
                "    setDataPosition = function(self, position) self.position = position end,\n" +
                "    readBundle = function(self) assert(self.position == 0) return { read = true, values = self.bundle.values } end,\n" +
                "    recycle = function(self) self.recycled = true end } return parcel end } end\n" +
                "  return bind(name) end\n" +
                "local context = { getResources = function() return {\n" +
                "  getIdentifier = function(self, name, type, package)\n" +
                "    assert(name == 'config_defaultBrowser' and type == 'string' and package == 'android')\n" +
                "    return config and 17 or 0 end,\n" +
                "  getString = function(self, id) assert(id == 17) return config end } end }\n" +
                "local function infoof(name, web) return { priority = priorities[name] or 0, preferredOrder = 0,\n" +
                "  isDefault = true, handleAllWebDataURI = web, activityInfo = { packageName = name, name = name .. '.Main',\n" +
                "  exported = true, applicationInfo = { flags = (system[name] and 1 or 0) } } } end\n" +
                "local candidates, default\n" +
                "local queries = 0\n" +
                // Of a link Android gives only the default app, which the hidden one can be, unless asked for all
                "local pm = { queryIntentActivities = function(self, intent, flags)\n" +
                "    local value = (type(flags) == 'number' and flags or flags:getValue())\n" +
                "    assert(value == 65536 or value == 196608, value)\n" +
                "    queries = queries + 1\n" +
                "    if default ~= nil and value == 65536 then return listof({ infoof(default, true) }) end\n" +
                "    return listof(candidates) end,\n" +
                "  resolveActivity = function(self, intent, flags)\n" +
                "    assert(intent.target == 'android/com.android.internal.app.ResolverActivity')\n" +
                "    return { activityInfo = { packageName = 'android', name = 'com.android.internal.app.ResolverActivity'," +
                " processName = 'system:ui' } } end }\n" +
                // A link of the web unless another scheme is given
                "local function intentof(package, scheme) return { getComponent = function(self) return nil end,\n" +
                "  getPackage = function(self) return package end, getScheme = function(self) return scheme or 'https' end } end\n" +
                "local function resolve(intent, result, names, flags)\n" +
                "  candidates = {}\n" +
                "  for _, name in ipairs(names) do candidates[#candidates + 1] = infoof(name, name ~= 'com.whatsapp') end\n" +
                "  default = (result ~= 'android' and result or nil)\n" +
                "  local param = paramof({ [0] = intent, [1] = flags or 65536 }, { ['org.mozilla.firefox'] = true," +
                " ['com.android.chrome'] = true }, context)\n" +
                "  param.unhooked = function(self, fn) return fn() end\n" +
                "  param.getThis = function(self) return pm end\n" +
                "  param.result = infoof(result)\n" +
                "  if result == 'android' then param.result.activityInfo.name = 'com.android.internal.app.ResolverActivity' end\n" +
                "  local restricted = after(hookof('PackageManager.resolveActivity', 'resolveActivity'), param)\n" +
                "  return restricted, param.result\n" +
                "end\n";
        Varargs only = Scripts.run(globals, setup +
                "return resolve(intentof(nil), 'com.whatsapp', { 'com.whatsapp' })");
        assertTrue(only.arg(1).toboolean());
        assertTrue(only.arg(2).isnil());
        Varargs several = Scripts.run(globals, setup +
                "local restricted, result = resolve(intentof(nil), 'com.hidden.browser'," +
                " { 'com.hidden.browser', 'org.mozilla.firefox', 'com.android.chrome' })\n" +
                "return restricted, result.activityInfo.name, result.activityInfo.processName, result.handleAllWebDataURI,\n" +
                "  result.activityInfo.metaData.values['android.dock_home'], result.activityInfo.metaData.read, parcel.recycled");
        assertTrue(several.arg(1).toboolean());
        assertEquals("com.android.internal.app.ResolverActivity", several.arg(2).tojstring());
        assertEquals("system:ui", several.arg(3).tojstring());
        assertTrue(several.arg(4).toboolean());
        // The meta-data which shows it in car mode, parcelled like the one of the chooser of Android
        assertTrue(several.arg(5).toboolean());
        assertTrue(several.arg(6).toboolean());
        assertTrue(several.arg(7).toboolean());
        // Android 12 and later give the role of a hidden default browser to another one, which a link resolves to: the
        // only system browser, else the default of the device when a system app or named with its certificate, unless
        // another browser has a higher priority; none of them, or Android 11 and earlier, leave the chooser
        String link = "local function browser(...)\n" +
                "  local restricted, result = resolve(intentof(nil, 'https'), 'com.hidden.browser'," +
                " { 'com.hidden.browser', 'org.mozilla.firefox', 'com.android.chrome' })\n" +
                "  return result.activityInfo.packageName end\n";
        String[][] browsers = {
                {"", "android"},
                {"system['com.android.chrome'] = true", "com.android.chrome"},
                {"system['com.android.chrome'] = true system['org.mozilla.firefox'] = true", "android"},
                {"system['com.android.chrome'] = true system['org.mozilla.firefox'] = true config = 'org.mozilla.firefox'",
                        "org.mozilla.firefox"},
                {"config = 'org.mozilla.firefox'", "android"},
                {"config = 'org.mozilla.firefox:3082'", "org.mozilla.firefox"},
                {"config = 'com.example.missing:3082'", "android"},
                {"system['com.android.chrome'] = true priorities['org.mozilla.firefox'] = 1", "org.mozilla.firefox"},
                {"system['com.android.chrome'] = true sdk = 30", "android"}};
        for (String[] browser : browsers) {
            Varargs result = Scripts.run(globals, setup + link + browser[0] + "\nreturn browser()");
            assertEquals(browser[0], browser[1], result.arg1().tojstring());
        }
        Varargs one = Scripts.run(globals, setup +
                "local restricted, result = resolve(intentof(nil), 'com.hidden.browser'," +
                " { 'com.hidden.browser', 'org.mozilla.firefox' })\n" +
                "return restricted, result.activityInfo.packageName");
        assertTrue(one.arg(1).toboolean());
        assertEquals("org.mozilla.firefox", one.arg(2).tojstring());
        // The default browser is hidden: the flags as ResolveInfoFlags of Android 13 and later too
        Varargs flags = Scripts.run(globals, setup +
                "local restricted, result = resolve(intentof(nil), 'com.hidden.browser'," +
                " { 'com.android.chrome', 'com.hidden.browser' }, flagsof(65536))\n" +
                "return restricted, result.activityInfo.packageName, queries");
        assertTrue(flags.arg(1).toboolean());
        assertEquals("com.android.chrome", flags.arg(2).tojstring());
        assertEquals(2, flags.arg(3).toint());
        // An intent which is no link of the web, which Android filters by nothing another app has: asked once
        Varargs other = Scripts.run(globals, setup +
                "local restricted, result = resolve(intentof(nil, 'tg'), 'com.whatsapp', { 'com.whatsapp' })\n" +
                "return restricted, result, queries");
        assertTrue(other.arg(1).toboolean());
        assertTrue(other.arg(2).isnil());
        assertEquals(1, other.arg(3).toint());
        // The chooser for a hidden and a visible app is that app, like without the hidden one, with one query
        Varargs chooser = Scripts.run(globals, setup +
                "local restricted, result = resolve(intentof(nil), 'android'," +
                " { 'com.hidden.browser', 'org.mozilla.firefox' })\n" +
                "return restricted, result.activityInfo.packageName, queries");
        assertTrue(chooser.arg(1).toboolean());
        assertEquals("org.mozilla.firefox", chooser.arg(2).tojstring());
        assertEquals(1, chooser.arg(3).toint());
        // The chooser of Android for a hidden app which is no browser and two browsers is marked as a browser, like
        // without that app, on a copy of it
        String kept = "local restricted, result = resolve(intentof(nil), 'android', %s)\n" +
                "return restricted, result.activityInfo.name, result.handleAllWebDataURI, result.copied";
        Varargs marked = Scripts.run(globals, setup +
                String.format(kept, "{ 'com.whatsapp', 'org.mozilla.firefox', 'com.android.chrome' }"));
        assertTrue(marked.arg(1).toboolean());
        assertEquals("com.android.internal.app.ResolverActivity", marked.arg(2).tojstring());
        assertTrue(marked.arg(3).toboolean());
        assertTrue(marked.arg(4).toboolean());
        Varargs app = Scripts.run(globals, setup +
                "return resolve(intentof('com.whatsapp'), 'com.whatsapp', { 'com.whatsapp' })");
        assertTrue(app.arg(1).toboolean());
        assertTrue(app.arg(2).isnil());
        // The chooser between the screens of a hidden app gives nothing, of a visible app it stays
        Varargs screens = Scripts.run(globals, setup +
                "return resolve(intentof('com.whatsapp'), 'android', { 'com.whatsapp', 'com.whatsapp' })");
        assertTrue(screens.arg(1).toboolean());
        assertTrue(screens.arg(2).isnil());
        Varargs own = Scripts.run(globals, setup +
                "local restricted, result = resolve(intentof('org.mozilla.firefox'), 'android', {})\n" +
                "return restricted, result.activityInfo.packageName");
        assertFalse(own.arg(1).toboolean());
        assertEquals("android", own.arg(2).tojstring());
    }

    // A link which only a hidden app is approved for, like its verified links, of which Android gives only that app,
    // also when asked for all: like without that app, the visible browsers, which a link of a host no app claims finds:
    // the default one, else the only one, else the chooser; nothing without a visible browser
    @Test
    public void verifiedLinksOfHiddenAppsResolveToBrowsers() throws Exception {
        Globals globals = load("package_resolve");
        String setup = "local base = luajava.newInstance\n" +
                "luajava.newInstance = function(name, from)\n" +
                "  if name == 'android.content.Intent' then return { from = from,\n" +
                "    setClassName = function(self, p, c) self.target = p .. '/' .. c return self end,\n" +
                "    setDataAndType = function(self, data, type) self.data = data self.type = type return self end } end\n" +
                "  if name == 'android.os.Bundle' then return { putBoolean = function() end } end\n" +
                "  return base(name, from) end\n" +
                "local bind = luajava.bindClass\n" +
                "luajava.bindClass = function(name)\n" +
                "  if name == 'android.os.Parcel' then return { obtain = function() return { writeBundle = function() end,\n" +
                "    setDataPosition = function() end, readBundle = function() return {} end, recycle = function() end } end } end\n" +
                "  return bind(name) end\n" +
                "local function infoof(name, web) return { priority = 0, preferredOrder = 0, isDefault = true,\n" +
                "  handleAllWebDataURI = web, activityInfo = { packageName = name, name = name .. '.Main' } } end\n" +
                "local link = { getComponent = function() return nil end, getPackage = function() return nil end,\n" +
                "  getAction = function() return 'android.intent.action.VIEW' end, getScheme = function() return 'https' end,\n" +
                "  getType = function() return nil end, getData = function() return { buildUpon = function()\n" +
                "    return { authority = function(self, host) self.host = host return self end,\n" +
                "      build = function(self) return { host = self.host } end } end } end }\n" +
                "local browsers, default, asked\n" +
                // The link of the app gives only the approved app, whatever the flags
                "local pm = { queryIntentActivities = function(self, intent, flags)\n" +
                "    if intent == link then return listof({ infoof('com.twitter.android', false) }) end\n" +
                "    assert(intent.from == link and intent.data.host == 'example.invalid' and intent.type == nil)\n" +
                "    asked = flags\n" +
                "    if default ~= nil and flags == 65536 then return listof({ infoof(default, true) }) end\n" +
                "    local all = {}\n" +
                "    for _, name in ipairs(browsers) do all[#all + 1] = infoof(name, name ~= 'com.example.app') end\n" +
                "    return listof(all) end,\n" +
                "  resolveActivity = function(self, intent, flags)\n" +
                "    return { activityInfo = { packageName = 'android', name = 'com.android.internal.app.ResolverActivity' } } end }\n" +
                "local function resolve(names, defaultBrowser)\n" +
                "  browsers, default, asked = names, defaultBrowser, nil\n" +
                "  local param = paramof({ [0] = link, [1] = 65536 }, { ['org.mozilla.firefox'] = true,\n" +
                "    ['com.android.chrome'] = true, ['com.example.app'] = true })\n" +
                "  param.unhooked = function(self, fn) return fn() end\n" +
                "  param.getThis = function(self) return pm end\n" +
                "  param.result = infoof('com.twitter.android', false)\n" +
                "  local restricted = after(hookof('PackageManager.resolveActivity', 'resolveActivity'), param)\n" +
                "  local info = param.result\n" +
                "  return restricted, info and info.activityInfo.packageName, info and info.activityInfo.name, asked,\n" +
                "    info and info.handleAllWebDataURI\n" +
                "end\n";
        Varargs chrome = Scripts.run(globals, setup +
                "return resolve({ 'com.android.chrome', 'org.mozilla.firefox' }, 'com.android.chrome')");
        assertTrue(chrome.arg(1).toboolean());
        assertEquals("com.android.chrome", chrome.arg(2).tojstring());
        assertEquals(65536, chrome.arg(4).toint());
        Varargs chooser = Scripts.run(globals, setup + "return resolve({ 'com.android.chrome', 'org.mozilla.firefox' })");
        assertTrue(chooser.arg(1).toboolean());
        assertEquals("com.android.internal.app.ResolverActivity", chooser.arg(3).tojstring());
        assertTrue(chooser.arg(5).toboolean());
        Varargs only = Scripts.run(globals, setup + "return resolve({ 'org.mozilla.firefox' })");
        assertEquals("org.mozilla.firefox", only.arg(2).tojstring());
        // A hidden default browser leaves the others, an app of the reserved host is not a browser
        Varargs hidden = Scripts.run(globals, setup +
                "return resolve({ 'com.hidden.browser', 'org.mozilla.firefox' }, 'com.hidden.browser')");
        assertEquals("org.mozilla.firefox", hidden.arg(2).tojstring());
        assertEquals(196608, hidden.arg(4).toint());
        Varargs claimed = Scripts.run(globals, setup + "return resolve({ 'com.example.app', 'org.mozilla.firefox' })");
        assertEquals("org.mozilla.firefox", claimed.arg(2).tojstring());
        Varargs none = Scripts.run(globals, setup + "return resolve({ 'com.hidden.browser' })");
        assertTrue(none.arg(1).toboolean());
        assertTrue(none.arg(2).isnil());
    }

    // MATCH_ALL once, also with the bits of a long, which bit32 would lose
    @Test
    public void matchAllKeepsFlags() throws Exception {
        assertEquals(Scripts.function("package_resolve", "matchall"), Scripts.function("generic_filter_by_uid", "matchall"));
        for (String script : new String[]{"package_resolve", "generic_filter_by_uid"}) {
            Globals globals = load(script);
            Varargs result = Scripts.run(globals, "return matchall(65536), matchall(196608), " +
                    "matchall(flagsof(4294967296 + 65536)):getValue(), matchall(flagsof(131072)):getValue()");
            assertEquals(script, 196608, result.arg(1).toint());
            assertEquals(script, 196608, result.arg(2).toint());
            assertEquals(script, 4295163904L, result.arg(3).tolong());
            assertEquals(script, 131072, result.arg(4).toint());
        }
    }

    // Of a link Android gives only the default browser: when it is hidden the visible apps of all, like on a device
    // without it, for each way to ask, and only then
    @Test
    public void linksOfAHiddenDefaultBrowser() throws Exception {
        Globals globals = load("generic_filter_by_uid");
        String run = "local function activity(uid) return { activityInfo = { packageName = 'app' .. uid," +
                " applicationInfo = { uid = uid, system = (uid == 10010) } } } end\n" +
                "local asked\n" +
                "local link = { getScheme = function() return 'https' end, getPackage = function() return nil end,\n" +
                "  getComponent = function() return nil end }\n" +
                "local param = paramof({ [0] = link, [1] = %s }, { app10010 = true })\n" +
                "param.result = listof({ activity(10060) })\n" +
                "function param:unhooked(fn) return fn() end\n" +
                "function param:getThis() return { queryIntentActivities = function(self, intent, flags)\n" +
                "  assert(intent == link)\n" +
                "  asked = (type(flags) == 'number' and flags or flags:getValue())\n" +
                "  if asked == 65536 then return listof({ activity(10060) }) end\n" +
                "  return listof({ activity(10010), activity(10060) }) end } end\n" +
                "local restricted = after(hookof('%s'), param)\n" +
                "return restricted, param.result:size(), param.result:get(0).activityInfo.applicationInfo.uid, asked";
        String[][] calls = {{"65536", "PackageManager.queryIntentActivities"},
                {"flagsof(65536)", "PackageManager.queryIntentActivities.33"},
                {"65536", "PackageManager.queryIntentActivitiesAsUser"},
                {"flagsof(65536)", "PackageManager.queryIntentActivitiesAsUser.33"}};
        for (String[] call : calls) {
            Varargs result = Scripts.run(globals, String.format(run, call[0], call[1]));
            assertTrue(call[1], result.arg(1).toboolean());
            assertEquals(call[1], 1, result.arg(2).toint());
            assertEquals(call[1], 10010, result.arg(3).toint());
            assertEquals(call[1], 196608, result.arg(4).toint());
        }

        // Nor for an intent which is no link of the web, or names a package: Android filters it by nothing another app
        // has, so asking again would find only the hidden apps and take longer than for an app which is not installed
        for (String intent : new String[]{"{ getScheme = function() return 'tg' end }",
                "{ getScheme = function() return 'https' end, getPackage = function() return 'app10060' end }"}) {
            Varargs other = Scripts.run(globals,
                    "local param = paramof({ [0] = " + intent + ", [1] = 0 }, {})\n" +
                            "param.result = listof({ { activityInfo = { applicationInfo = { uid = 10060 } } } })\n" +
                            "function param:getThis() error('asked again') end\n" +
                            "return after(hookof('PackageManager.queryIntentActivities'), param), param.result:size()");
            assertTrue(intent, other.arg(1).toboolean());
            assertEquals(intent, 0, other.arg(2).toint());
        }

        // Nothing to find for other lists
        Varargs services = Scripts.run(globals,
                "local param = paramof({ [0] = 'link', [1] = 0 }, {})\n" +
                        "param.result = listof({ { serviceInfo = { applicationInfo = { uid = 10060 } } } })\n" +
                        "after(hookof('PackageManager.queryIntentServices'), param)\n" +
                        "return param.result:size()");
        assertEquals(0, services.arg(1).toint());
    }

    // A link of hidden apps lists what resolveActivity resolves it to, like a device without them: the browsers of a
    // link which only a hidden app is approved for, whatever the flags, and on Android 12 and later the one browser
    // which gets the role of a hidden default browser; all visible browsers when resolveActivity gives the chooser
    @Test
    public void linksOfHiddenAppsListWhatTheyResolveTo() throws Exception {
        for (String copy : new String[]{"visibleof", "fallback", "weblink", "unclaimed"})
            assertEquals(copy, Scripts.function("package_resolve", copy), Scripts.function("generic_filter_by_uid", copy));
        String setup = "local base, bind = luajava.newInstance, luajava.bindClass\n" +
                "luajava.newInstance = function(name, from)\n" +
                "  if name == 'android.content.Intent' then return { from = from,\n" +
                "    setClassName = function(self) return self end,\n" +
                "    setDataAndType = function(self, data, type) self.data = data return self end } end\n" +
                "  if name == 'android.os.Bundle' then return { putBoolean = function() end } end\n" +
                "  return base(name, from) end\n" +
                "local sdk, approved, default = 34\n" +
                "local browsers = { 'com.hidden.browser', 'com.android.chrome', 'org.mozilla.firefox' }\n" +
                "luajava.bindClass = function(name)\n" +
                "  if name == 'android.os.Build$VERSION' then return { SDK_INT = sdk } end\n" +
                "  if name == 'android.os.Parcel' then return { obtain = function() return { writeBundle = function() end,\n" +
                "    setDataPosition = function() end, readBundle = function() return {} end, recycle = function() end } end } end\n" +
                "  return bind(name) end\n" +
                // Chrome is the only system browser, which gets the browser role of a hidden one
                "local function infoof(name) return { priority = 0, preferredOrder = 0, isDefault = true,\n" +
                "  handleAllWebDataURI = (name ~= approved), activityInfo = { packageName = name, name = name .. '.Main',\n" +
                "  exported = true, applicationInfo = { uid = 10060, flags = (name == 'com.android.chrome' and 1 or 0) } } } end\n" +
                "local link = { getComponent = function() return nil end, getPackage = function() return nil end,\n" +
                "  getAction = function() return 'android.intent.action.VIEW' end, getScheme = function() return 'https' end,\n" +
                "  getType = function() return nil end, getData = function() return { buildUpon = function()\n" +
                "    return { authority = function(self, host) self.host = host return self end,\n" +
                "      build = function(self) return { host = self.host } end } end } end }\n" +
                // The link gives only the approved app whatever the flags, else the default browser unless asked for all
                "local pm = { queryIntentActivities = function(self, intent, flags)\n" +
                "    local value = (type(flags) == 'number' and flags or flags:getValue())\n" +
                "    if intent == link and approved ~= nil then return listof({ infoof(approved) }) end\n" +
                "    assert(intent == link or intent.data.host == 'example.invalid')\n" +
                "    if default ~= nil and value == 65536 then return listof({ infoof(default) }) end\n" +
                "    local all = {}\n" +
                "    for _, name in ipairs(browsers) do all[#all + 1] = infoof(name) end\n" +
                "    return listof(all) end,\n" +
                "  resolveActivity = function(self, intent, flags)\n" +
                "    return { activityInfo = { packageName = 'android', name = 'com.android.internal.app.ResolverActivity' } } end }\n" +
                "local function call(hook, result)\n" +
                "  local param = paramof({ [0] = link, [1] = 65536 }, { ['com.android.chrome'] = true,\n" +
                "    ['org.mozilla.firefox'] = true }, { getResources = function() return {\n" +
                "    getIdentifier = function() return 0 end } end })\n" +
                "  param.unhooked = function(self, fn) return fn() end\n" +
                "  param.getThis = function(self) return pm end\n" +
                "  param.result = result\n" +
                "  return after(hook, param), param.result\n" +
                "end\n" +
                "local function listed()\n" +
                "  local restricted, list = call(hookof('PackageManager.queryIntentActivities'), pm:queryIntentActivities(link, 65536))\n" +
                "  local names = {}\n" +
                "  for index = 0, list:size() - 1 do names[#names + 1] = list:get(index).activityInfo.packageName end\n" +
                "  return table.concat(names, ','), restricted\n" +
                "end\n" +
                "local function resolved()\n" +
                "  local restricted, info = call(hookof('PackageManager.resolveActivity', 'resolveActivity'),\n" +
                "    pm:queryIntentActivities(link, 65536):get(0))\n" +
                "  return info and info.activityInfo.packageName or '', restricted\n" +
                "end\n";
        // The apps approved for the host and the default browser; the list, and what resolveActivity gives
        String[][] links = {
                {"approved = 'com.twitter.android' default = 'com.android.chrome'", "com.android.chrome", "com.android.chrome"},
                {"approved = 'com.twitter.android'", "com.android.chrome,org.mozilla.firefox", "android"},
                {"approved = 'com.twitter.android' default = 'com.hidden.browser'", "com.android.chrome", "com.android.chrome"},
                {"default = 'com.hidden.browser'", "com.android.chrome", "com.android.chrome"},
                {"default = 'com.hidden.browser' sdk = 30", "com.android.chrome,org.mozilla.firefox", "android"},
                {"approved = 'com.twitter.android' browsers = { 'com.hidden.browser' }", "", ""}};
        Globals list = load("generic_filter_by_uid");
        Globals resolve = load("package_resolve");
        for (String[] link : links) {
            Varargs listed = Scripts.run(list, setup + link[0] + "\nreturn listed()");
            assertEquals(link[0], link[1], listed.arg(1).tojstring());
            assertTrue(link[0], listed.arg(2).toboolean());
            Varargs resolved = Scripts.run(resolve, setup + link[0] + "\nreturn resolved()");
            assertEquals(link[0], link[2], resolved.arg(1).tojstring());
            assertTrue(link[0], resolved.arg(2).toboolean());
        }
    }

    // The lookups without the hooks of resolveActivity, resolveService and queryIntentActivities get a copy of the
    // intent of Android's own class (XParam.plainIntent), so no method of an intent of the app runs without the hooks,
    // like resolveTypeIfNeeded, which the package manager calls. Without a copy, resolveActivity and resolveService ask
    // with the intent of the app and the hooks, so they give the visible app the list has, and queryIntentActivities,
    // whose own hook that lookup would be, leaves its list as the hooks filtered it
    @Test
    public void lookupsWithoutTheHooksGetAPlainIntent() throws Exception {
        String setup = "local unhooked, queries, copies = false, 0, true\n" +
                // An intent of a subclass of the app, implicit, whose methods must not run without the hooks
                "local app = {}\n" +
                "for _, method in ipairs({ 'getComponent', 'getPackage', 'getScheme', 'resolveTypeIfNeeded' }) do\n" +
                "  app[method] = function() assert(not unhooked, method .. ' of the app without the hooks') return nil end\n" +
                "end\n" +
                // A link of the web, which queryIntentActivities looks up again (asked of the app's intent with the hooks)
                "app.getScheme = function() assert(not unhooked, 'getScheme of the app without the hooks') return 'https' end\n" +
                "local plain = { getScheme = function() return nil end, resolveTypeIfNeeded = function() return nil end }\n" +
                "local function infoof(name) return { priority = 0, preferredOrder = 0, isDefault = true,\n" +
                "  activityInfo = { packageName = name, applicationInfo = { uid = 10060 } },\n" +
                "  serviceInfo = { packageName = name, applicationInfo = { uid = 10060 } } } end\n" +
                // Like ApplicationPackageManager, which resolves the type of the intent first
                "local function query(self, intent, flags)\n" +
                "  intent:resolveTypeIfNeeded(nil)\n" +
                // The copy without the hooks, else the intent of the app with them
                "  assert(intent == (copies and plain or app) and unhooked == copies)\n" +
                "  queries = queries + 1\n" +
                "  return listof({ infoof('com.hidden.app'), infoof('org.mozilla.firefox') })\n" +
                "end\n" +
                "local pm = { queryIntentActivities = query, queryIntentServices = query }\n" +
                "local function call(hook, result)\n" +
                "  local param = paramof({ [0] = app, [1] = 65536 }, { ['org.mozilla.firefox'] = true })\n" +
                "  param.unhooked = function(self, fn)\n" +
                "    unhooked = true\n" +
                "    local ok, value = pcall(fn)\n" +
                "    unhooked = false\n" +
                "    if not ok then error(value, 0) end\n" +
                "    return value\n" +
                "  end\n" +
                "  param.plainIntent = function(self, intent) assert(intent == app) return copies and plain or nil end\n" +
                "  param.getThis = function(self) return pm end\n" +
                "  param.result = result\n" +
                "  local restricted = after(hook, param)\n" +
                "  return restricted, param.result\n" +
                "end\n" +
                "local function name(info) return info and (info.activityInfo or info.serviceInfo).packageName or '' end\n";
        Globals resolve = load("package_resolve");
        Globals list = load("generic_filter_by_uid");
        for (boolean copies : new boolean[]{true, false}) {
            String run = setup + "copies = " + copies + "\n";
            Varargs activity = Scripts.run(resolve, run +
                    "local restricted, info = call(hookof('PackageManager.resolveActivity', 'resolveActivity')," +
                    " infoof('com.hidden.app'))\n" +
                    "return restricted, name(info), queries");
            Varargs service = Scripts.run(resolve, run +
                    "local restricted, info = call(hookof('PackageManager.resolveService', 'resolveService')," +
                    " { serviceInfo = { packageName = 'com.hidden.app' } })\n" +
                    "return restricted, name(info), queries");
            Varargs listed = Scripts.run(list, run +
                    "local restricted, all = call(hookof('PackageManager.queryIntentActivities'), listof({ infoof('com.hidden.app') }))\n" +
                    "return restricted, all:isEmpty() and '' or name(all:get(0)), queries");
            for (Varargs result : new Varargs[]{activity, service}) {
                assertTrue(result.arg(1).toboolean());
                assertEquals("org.mozilla.firefox", result.arg(2).tojstring());
                assertEquals(1, result.arg(3).toint());
            }
            assertTrue(listed.arg(1).toboolean());
            assertEquals(copies ? "org.mozilla.firefox" : "", listed.arg(2).tojstring());
            assertEquals(copies ? 1 : 0, listed.arg(3).toint());
        }
    }

    // Without a copy, which is for a uri of content:, resolveActivity does not look for the browsers of a link when the
    // hooked query finds no visible app, whatever getScheme of the intent of the app says, because the copy of the link
    // would be of the intent of the app, with its extras and clip data, and asked without the hooks: nothing resolves
    @Test
    public void contentOfTheAppIsNoLink() throws Exception {
        Varargs result = Scripts.run(load("package_resolve"),
                "local unhooked, hooked, plain, asked = false, 0, 0, false\n" +
                        "local uri = { buildUpon = function(self) return self end, authority = function(self) return self end,\n" +
                        "  build = function(self) return self end }\n" +
                        "local app = { getComponent = function() return nil end, getPackage = function() return nil end,\n" +
                        "  getScheme = function() asked = true return 'https' end, getData = function() return uri end,\n" +
                        "  getType = function() return nil end, resolveTypeIfNeeded = function() return nil end }\n" +
                        // The copy constructor of Intent, which keeps the extras and the clip data of the app
                        "luajava.newInstance = function(class, intent) return { setDataAndType = function(self) return self end,\n" +
                        "  resolveTypeIfNeeded = function() return nil end } end\n" +
                        "local function query(self, intent, flags)\n" +
                        "  intent:resolveTypeIfNeeded(nil)\n" +
                        "  if unhooked then plain = plain + 1 else hooked = hooked + 1 end\n" +
                        "  return listof({ { priority = 0, preferredOrder = 0, isDefault = true, handleAllWebDataURI = true,\n" +
                        "    activityInfo = { packageName = 'com.hidden.app', applicationInfo = { uid = 10060 } } } })\n" +
                        "end\n" +
                        "local param = paramof({ [0] = app, [1] = 65536 }, {})\n" +
                        "param.unhooked = function(self, fn)\n" +
                        "  unhooked = true\n" +
                        "  local ok, value = pcall(fn)\n" +
                        "  unhooked = false\n" +
                        "  if not ok then error(value, 0) end\n" +
                        "  return value\n" +
                        "end\n" +
                        "param.plainIntent = function() return nil end\n" +
                        "param.getThis = function() return { queryIntentActivities = query } end\n" +
                        "param.result = { activityInfo = { packageName = 'com.hidden.app', name = 'com.hidden.app.Open' } }\n" +
                        "local restricted = after(hookof('PackageManager.resolveActivity', 'resolveActivity'), param)\n" +
                        "return restricted, param.result == nil, hooked, plain, asked");
        assertTrue(result.arg(1).toboolean());
        assertTrue("nothing resolves", result.arg(2).toboolean());
        assertEquals("one query with the hooks, a uri of content: is no link", 1, result.arg(3).toint());
        assertEquals("no query without the hooks", 0, result.arg(4).toint());
        assertFalse("getScheme of the app", result.arg(5).toboolean());
    }

    // The activities of hidden apps are left out of both lists, which are filled by Android and of the app
    @Test
    public void preferredActivitiesOfHiddenApps() throws Exception {
        Globals globals = load("generic_filter_by_uid");
        String run = "local function activity(name) return { getPackageName = function(self) return name end } end\n" +
                "local filters = listof({ 'chrome', 'bank', 'mail' })\n" +
                "local activities = listof({ activity('com.android.chrome'), activity('com.example.bank'), activity('com.example.mail') })\n" +
                "local param = paramof({ [0] = filters, [1] = activities }, %s)\n" +
                "param.result = %d\n" +
                "local restricted = after(hookof('PackageManager.getPreferredActivities', 'getPreferredActivities'), param)\n" +
                "return restricted, param.result, filters:size(), activities:size(), filters:get(0), activities:get(0):getPackageName()";
        Varargs result = Scripts.run(globals, String.format(run, "{ ['com.android.chrome'] = true }", 3));
        assertTrue(result.arg(1).toboolean());
        assertEquals(1, result.arg(2).toint());
        assertEquals(1, result.arg(3).toint());
        assertEquals(1, result.arg(4).toint());
        assertEquals("chrome", result.arg(5).tojstring());
        assertEquals("com.android.chrome", result.arg(6).tojstring());

        // Android itself returns 0, whatever it found
        assertEquals(0, Scripts.run(globals, String.format(run, "{ ['com.android.chrome'] = true }", 0)).arg(2).toint());

        Varargs all = Scripts.run(globals, String.format(run, "{ ['com.android.chrome'] = true, " +
                "['com.example.bank'] = true, ['com.example.mail'] = true }", 3));
        assertFalse(all.arg(1).toboolean());
        assertEquals(3, all.arg(2).toint());
        assertEquals(3, all.arg(3).toint());
    }

    // The apps which sync, like com.whatsapp, of which those of other apps, also of the system, are left out
    @Test
    public void syncAdaptersOfHiddenAppsAreLeftOut() throws Exception {
        Varargs result = Scripts.run(load("package_resolve"),
                "local function syncof(name) return { getPackageName = function(self) return name end } end\n" +
                        "local param = paramof({}, { ['com.google.android.gms'] = true })\n" +
                        "param.findClass = function(self, name) return name end\n" +
                        "param.result = { length = 4, syncof('com.google.android.gms'), syncof('com.whatsapp'), syncof('own.app'),\n" +
                        "  syncof(nil) }\n" +
                        "local restricted = after(hookof('ContentResolver.getSyncAdapterTypes', 'getSyncAdapterTypes'), param)\n" +
                        "return restricted, param.result['length']");
        assertTrue(result.arg(1).toboolean());
        assertEquals(2, result.arg(2).toint());

        // For a user, the hidden overloads: the types, and the packages which sync an authority
        Varargs user = Scripts.run(load("package_resolve"),
                "local function syncof(name) return { getPackageName = function(self) return name end } end\n" +
                        "local types = paramof({}, { ['com.google.android.gms'] = true })\n" +
                        "types.findClass = function(self, name) return name end\n" +
                        "types.result = { length = 3, syncof('com.google.android.gms'), syncof('com.whatsapp'), syncof('own.app') }\n" +
                        "local packages = paramof({}, { ['com.google.android.gms'] = true })\n" +
                        "packages.result = arrayof('com.whatsapp', 'com.google.android.gms', 'own.app')\n" +
                        "return after(hookof('ContentResolver.getSyncAdapterTypesAsUser', 'getSyncAdapterTypesAsUser'), types),\n" +
                        "  types.result['length'],\n" +
                        "  after(hookof('ContentResolver.getSyncAdapterPackagesForAuthorityAsUser',\n" +
                        "    'getSyncAdapterPackagesForAuthorityAsUser'), packages), packages.result.length, packages.result[1]");
        assertTrue(user.arg(1).toboolean());
        assertEquals(1, user.arg(2).toint());
        assertTrue(user.arg(3).toboolean());
        assertEquals(1, user.arg(4).toint());
        assertEquals("own.app", user.arg(5).tojstring());
    }

    // An account syncs no authority of another app's sync adapter, also of the system (0, like an authority without
    // one); the app's own stay
    @Test
    public void syncableOfHiddenSyncAdapter() throws Exception {
        Varargs result = Scripts.run(load("package_resolve"),
                "local function syncof(name, authority, account)\n" +
                        "  return { authority = authority, accountType = account, getPackageName = function(self) return name end } end\n" +
                        "local types = { length = 3, syncof('com.whatsapp', 'com.whatsapp.provider.contact', 'com.whatsapp'),\n" +
                        "  syncof('own.app', 'own.app.provider', 'own.account'),\n" +
                        "  syncof('com.google.android.gms', 'com.android.contacts', 'com.google') }\n" +
                        "luajava = { bindClass = function(name) return { getSyncAdapterTypes = function(self) return types end } end }\n" +
                        "local function syncable(type, authority, result)\n" +
                        "  local param = paramof({ [0] = { type = type }, [1] = authority }, { ['com.google.android.gms'] = true })\n" +
                        "  param.unhooked = function(self, f) return f() end\n" +
                        "  param.result = result\n" +
                        "  local restricted = after(hookof('ContentResolver.getIsSyncable', 'getIsSyncable'), param)\n" +
                        "  return restricted, param.result end\n" +
                        "local hidden, hiddenResult = syncable('com.whatsapp', 'com.whatsapp.provider.contact', -1)\n" +
                        "local shown, shownResult = syncable('own.account', 'own.app.provider', 1)\n" +
                        "local none, noneResult = syncable('com.whatsapp', 'com.whatsapp.provider.contact', 0)\n" +
                        "local system, systemResult = syncable('com.google', 'com.android.contacts', 1)\n" +
                        "return hidden, hiddenResult, shown, shownResult, none, noneResult, system, systemResult");
        assertTrue(result.arg(1).toboolean());
        assertEquals(0, result.arg(2).toint());
        assertFalse(result.arg(3).toboolean());
        assertEquals(1, result.arg(4).toint());
        assertFalse(result.arg(5).toboolean());
        assertEquals(0, result.arg(6).toint());
        assertTrue("a sync adapter of the system", result.arg(7).toboolean());
        assertEquals(0, result.arg(8).toint());
    }

    // Like for a user id which is not in use
    @Test
    public void signaturesOfHiddenUid() throws Exception {
        Varargs result = Scripts.run(load("package_resolve"),
                "local param = paramof({ [0] = 10001, [1] = 10060 }, { [10001] = true })\n" +
                        "param.result = -3\n" +
                        "local restricted = after(hookof('PackageManager.checkSignatures/uid', 'checkSignatures'), param)\n" +
                        "return restricted, param.result");
        assertTrue(result.arg(1).toboolean());
        assertEquals(-4, result.arg(2).toint());
    }

    // A hidden user id has no certificate, also like for a user id which is not in use
    @Test
    public void signingCertificateOfHiddenUid() throws Exception {
        Varargs result = Scripts.run(load("package_resolve"),
                "local hook = hookof('PackageManager.hasSigningCertificate/uid', 'hasSigningCertificate')\n" +
                        "local hidden = paramof({ [0] = 10060 }, { [10001] = true })\n" +
                        "hidden.result = true\n" +
                        "local visible = paramof({ [0] = 10001 }, { [10001] = true })\n" +
                        "visible.result = true\n" +
                        "local none = paramof({ [0] = 10060 }, {})\n" +
                        "none.result = false\n" +
                        "return after(hook, hidden), hidden.result, after(hook, visible), visible.result, after(hook, none)");
        assertTrue(result.arg(1).toboolean());
        assertFalse(result.arg(2).toboolean());
        assertFalse(result.arg(3).toboolean());
        assertTrue(result.arg(4).toboolean());
        assertFalse(result.arg(5).toboolean());
    }

    // The packages of a hidden user id are null, like of a user id which is not in use; the first one is reported
    @Test
    public void packagesOfHiddenUid() throws Exception {
        Varargs result = Scripts.run(load("package_resolve"),
                "local hook = hookof('PackageManager.getPackagesForUid', 'getPackagesForUid')\n" +
                        "local hidden = paramof({ [0] = 10060 }, { [10001] = true })\n" +
                        "hidden.result = arrayof('com.whatsapp', 'com.whatsapp.w4b')\n" +
                        "local visible = paramof({ [0] = 10001 }, { [10001] = true })\n" +
                        "visible.result = arrayof('com.example')\n" +
                        "local none = paramof({ [0] = 10060 }, {})\n" +
                        "none.result = arrayof()\n" +
                        "local restricted, name = after(hook, hidden)\n" +
                        "return restricted, name, hidden.result, after(hook, visible), visible.result[1], after(hook, none)");
        assertTrue(result.arg(1).toboolean());
        assertEquals("com.whatsapp", result.arg(2).tojstring());
        assertTrue(result.arg(3).isnil());
        assertFalse(result.arg(4).toboolean());
        assertEquals("com.example", result.arg(5).tojstring());
        assertFalse(result.arg(6).toboolean());

        // A shared user id with a visible app: its other packages stay hidden, like for their lookups
        Varargs shared = Scripts.run(load("package_resolve"),
                "local hook = hookof('PackageManager.getPackagesForUid', 'getPackagesForUid')\n" +
                        "local param = paramof({ [0] = 10070 }, { [10070] = true, ['com.example.shared'] = true })\n" +
                        "param.result = arrayof('com.example.shared', 'com.third.hidden')\n" +
                        "local all = paramof({ [0] = 10070 }, { [10070] = true, ['com.a'] = true, ['com.b'] = true })\n" +
                        "all.result = arrayof('com.a', 'com.b')\n" +
                        "local restricted, old, new = after(hook, param)\n" +
                        "return restricted, old, new, param.result.length, param.result[1], after(hook, all)");
        assertTrue(shared.arg(1).toboolean());
        assertEquals("2", shared.arg(2).tojstring());
        assertEquals("1", shared.arg(3).tojstring());
        assertEquals(1, shared.arg(4).toint());
        assertEquals("com.example.shared", shared.arg(5).tojstring());
        assertFalse(shared.arg(6).toboolean());
    }

    // A media browser service of the app checks the packages of the app calling it inside the app (isValidPackage, in
    // later versions in a nested class, below MediaBrowserService$ServiceBinder.connect), and on Android 9 to 11 a
    // speech recognizer of the app (RecognitionService.checkPermissions), which get the real ones, like Android gives;
    // the lookups of the code of the app, also of classes named like those of Android, and those of other user ids stay
    // hidden
    @Test
    public void packagesOfCallerForAndroid() throws Exception {
        Varargs result = Scripts.run(load("package_resolve"),
                "local function call(uid, ...)\n" +
                        "  frames = { length = select('#', ...), ... }\n" +
                        "  local param = paramof({ [0] = uid }, { [10001] = true })\n" +
                        "  param.result = arrayof('com.example.car')\n" +
                        "  local restricted = after(hookof('PackageManager.getPackagesForUid', 'getPackagesForUid'), param)\n" +
                        "  return tostring(restricted) .. ':' .. (param.result and param.result[1] or 'nil')\n" +
                        "end\n" +
                        "callingUid = 10060\n" +
                        "local service = 'android.service.media.MediaBrowserService'\n" +
                        "local connect = frameof(service .. '$ServiceBinder', 'connect')\n" +
                        "return call(10060, frameof(service, 'isValidPackage'), connect),\n" +
                        "  call(10060, frameof(service .. '$ServiceState', 'isValidPackage'), connect),\n" +
                        "  call(10060, frameof(service .. '$ServiceState', 'isValidPackage')),\n" +
                        "  call(10060, frameof(service .. '$ServiceBinder$1', 'connect')),\n" +
                        "  call(10060, frameof('com.example.Service', 'connect')), call(10060), call(10070, connect),\n" +
                        "  call(10060, frameof('android.speech.RecognitionService', 'checkPermissions')),\n" +
                        "  call(10070, frameof('android.speech.RecognitionService', 'checkPermissions')),\n" +
                        "  call(10060, frameof('com.example.Recognizer', 'checkPermissions'))");
        StringBuilder text = new StringBuilder();
        for (int i = 1; i <= result.narg(); i++)
            text.append(i > 1 ? " " : "").append(result.arg(i).tojstring());
        assertEquals("false:com.example.car false:com.example.car true:nil true:nil true:nil true:nil true:nil " +
                "false:com.example.car true:nil true:nil", text.toString());
    }

    // The binder proxies, which apps call by reflection, answer like the hooks above them; through those hooks both run,
    // and the second leaves what the first answered. The own user id and those of the system keep their real answer.
    // ApplicationPackageManager.getPackagesForUid leaves its call of the proxy to its own hook, see onstack.
    @Test
    public void binderProxiesOfHiddenUids() throws Exception {
        String pm = "'android.content.pm.IPackageManager$Stub$Proxy'";
        Varargs result = Scripts.run(load("package_resolve"),
                "local frames = { length = 0 }\n" +
                        "luajava.bindClass = function(name)\n" +
                        "  if name == 'java.lang.reflect.Array' then\n" +
                        "    return { newInstance = function(self, type, length) return { length = length } end } end\n" +
                        "  if name == 'android.os.Binder' then return { getCallingUid = function(self) return callingUid end } end\n" +
                        "  assert(name == 'java.lang.Thread', name)\n" +
                        "  return { currentThread = function(self) return { getStackTrace = function(self) return frames end } end }\n" +
                        "end\n" +
                        "local function frameof(class, method)\n" +
                        "  return { getClassName = function(self) return class end, getMethodName = function(self) return method end }\n" +
                        "end\n" +
                        "local visible = { [10001] = true, [1000] = true }\n" +
                        "local function twice(proxy, wrapper, args, value)\n" +
                        "  local param = paramof(args, visible)\n" +
                        "  param.result = value\n" +
                        "  local first = after(proxy, param)\n" +
                        "  local second = after(wrapper, param)\n" +
                        "  return first, second, param.result\n" +
                        "end\n" +
                        "local packages = hookof('IPackageManager.getPackagesForUid', 'getPackagesForUid', " + pm + ")\n" +
                        "local name = hookof('IPackageManager.getNameForUid', 'getNameForUid', " + pm + ")\n" +
                        "local signatures = hookof('IPackageManager.checkUidSignatures', 'checkUidSignatures', " + pm + ")\n" +
                        "local packagesOuter = hookof('PackageManager.getPackagesForUid', 'getPackagesForUid')\n" +
                        "local nameOuter = hookof('PackageManager.getNameForUid', 'getNameForUid')\n" +
                        "local signaturesOuter = hookof('PackageManager.checkSignatures/uid', 'checkSignatures')\n" +
                        "local r = {}\n" +
                        "local function addall(a, b, c) r[#r + 1] = a; r[#r + 1] = b; r[#r + 1] = (c == nil and 'nil' or c) end\n" +
                        // 1-3: a hidden uid, the proxy answers null and the hook of PackageManager leaves it
                        "local a, b, c = twice(packages, packagesOuter, { [0] = 10060 }, arrayof('com.whatsapp'))\n" +
                        "addall(a, b, c)\n" +
                        // 4-6: the name of a hidden uid
                        "a, b, c = twice(name, nameOuter, { [0] = 10060 }, 'com.whatsapp')\n" +
                        "addall(a, b, c)\n" +
                        // 7-9: the own and a hidden uid, like for a uid which is not in use
                        "a, b, c = twice(signatures, signaturesOuter, { [0] = 10001, [1] = 10060 }, -3)\n" +
                        "addall(a, b, c)\n" +
                        // 10-12: the own uid and the system keep their names
                        "a, b, c = twice(name, nameOuter, { [0] = 10001 }, 'com.example')\n" +
                        "addall(a, b, c)\n" +
                        "a, b, c = twice(name, nameOuter, { [0] = 1000 }, 'android.uid.system:1000')\n" +
                        "addall(a, b, c)\n" +
                        "a, b, c = twice(signatures, signaturesOuter, { [0] = 10001, [1] = 1000 }, -3)\n" +
                        "addall(a, b, c)\n" +
                        // 19-21: called through ApplicationPackageManager, below the frames of the cache, the proxy
                        // leaves the call to the hook of PackageManager, which restricts it
                        "frames = { length = 3, frameof('LSPHooker_', 'getPackagesForUid'),\n" +
                        "  frameof('android.app.ApplicationPackageManager$1', 'recompute'),\n" +
                        "  frameof('android.app.ApplicationPackageManager', 'getPackagesForUid') }\n" +
                        "a, b, c = twice(packages, packagesOuter, { [0] = 10060 }, arrayof('com.whatsapp'))\n" +
                        "addall(a, b, c)\n" +
                        // 22-24: a class of the app named like a nested class of ApplicationPackageManager is restricted
                        "frames = { length = 1, frameof('android.app.ApplicationPackageManager$Evil', 'getPackagesForUid') }\n" +
                        "a, b, c = twice(packages, packagesOuter, { [0] = 10060 }, arrayof('com.whatsapp'))\n" +
                        "addall(a, b, c)\n" +
                        "return table.unpack(r)");
        assertTrue(result.arg(1).toboolean());
        assertFalse(result.arg(2).toboolean());
        assertEquals("nil", result.arg(3).tojstring());
        assertTrue(result.arg(4).toboolean());
        assertFalse(result.arg(5).toboolean());
        assertEquals("nil", result.arg(6).tojstring());
        assertTrue(result.arg(7).toboolean());
        assertFalse(result.arg(8).toboolean());
        assertEquals(-4, result.arg(9).toint());
        for (int i = 10; i <= 16; i += 3) {
            assertFalse(result.arg(i).toboolean());
            assertFalse(result.arg(i + 1).toboolean());
        }
        assertEquals("com.example", result.arg(12).tojstring());
        assertEquals("android.uid.system:1000", result.arg(15).tojstring());
        assertEquals(-3, result.arg(18).toint());
        assertFalse(result.arg(19).toboolean());
        assertTrue(result.arg(20).toboolean());
        assertEquals("nil", result.arg(21).tojstring());
        assertTrue(result.arg(22).toboolean());
        assertFalse(result.arg(23).toboolean());
        assertEquals("nil", result.arg(24).tojstring());

        // The own user id and the system through the proxy itself, also the packages of the system
        Varargs own = Scripts.run(load("package_resolve"),
                "local thread = { getStackTrace = function(self) return { length = 0 } end }\n" +
                        "luajava.bindClass = function(name) return { currentThread = function(self) return thread end } end\n" +
                        "local hook = hookof('IPackageManager.getPackagesForUid', 'getPackagesForUid', " + pm + ")\n" +
                        "local own = paramof({ [0] = 10001 }, { [10001] = true, ['com.example'] = true })\n" +
                        "own.result = arrayof('com.example')\n" +
                        "local system = paramof({ [0] = 1000 }, { [1000] = true, ['android'] = true, ['com.android.settings'] = true })\n" +
                        "system.result = arrayof('android', 'com.android.settings')\n" +
                        "return after(hook, own), own.result[1], after(hook, system), system.result.length");
        assertFalse(own.arg(1).toboolean());
        assertEquals("com.example", own.arg(2).tojstring());
        assertFalse(own.arg(3).toboolean());
        assertEquals(2, own.arg(4).toint());

        // The sync adapters of hidden apps through the proxy of the content service, which the hook of ContentResolver
        // above it leaves then
        Varargs sync = Scripts.run(load("package_resolve"),
                "local function syncof(name) return { getPackageName = function(self) return name end } end\n" +
                        "local param = paramof({}, { ['com.google.android.gms'] = true })\n" +
                        "param.findClass = function(self, name) return name end\n" +
                        "param.result = { length = 2, syncof('own.app'), syncof('com.whatsapp') }\n" +
                        "local proxy = after(hookof('IContentService.getSyncAdapterTypes', 'getSyncAdapterTypes',\n" +
                        "  'android.content.IContentService$Stub$Proxy'), param)\n" +
                        "local outer = after(hookof('ContentResolver.getSyncAdapterTypes', 'getSyncAdapterTypes'), param)\n" +
                        "return proxy, outer, param.result['length'], param.result[1]:getPackageName()");
        assertTrue(sync.arg(1).toboolean());
        assertFalse(sync.arg(2).toboolean());
        assertEquals(1, sync.arg(3).toint());
        assertEquals("own.app", sync.arg(4).tojstring());
    }

    // A permission which a hidden app defines, like the own permission of a messenger, is denied to the app like a
    // permission no app defines; asked once per process, by Context.checkPermission and PackageManager.checkPermission
    @Test
    public void permissionsOfHiddenAppsAreDenied() throws Exception {
        String context = "local owners = { ['com.whatsapp.permission.X'] = 'com.whatsapp',\n" +
                "  ['android.permission.CAMERA'] = 'android' }\n" +
                "asked = 0\n" +
                "local values = { getPackageManager = function(self) return { getPermissionInfo = function(self, name, flags)\n" +
                "  asked = asked + 1\n" +
                "  if owners[name] == nil then error('NameNotFoundException') end\n" +
                "  return { packageName = owners[name] } end } end }\n" +
                "local function check(args, visible)\n" +
                "  local param = paramof(args, visible, values)\n" +
                "  param.result = 0\n" +
                "  param.unhooked = function(self, fn) return fn() end\n" +
                "  return param\n" +
                "end\n";
        Varargs resolve = Scripts.run(load("package_resolve"), context +
                "local hook = hookof('Context.checkPermission', 'checkPermission')\n" +
                "local hidden = check({ [0] = 'com.whatsapp.permission.X', [2] = 10001 }, { [10001] = true, android = true })\n" +
                "local again = check({ [0] = 'com.whatsapp.permission.X', [2] = 10001 }, { [10001] = true, android = true })\n" +
                "local system = check({ [0] = 'android.permission.CAMERA', [2] = 10001 }, { [10001] = true, android = true })\n" +
                "local none = check({ [0] = 'com.example.UNDEFINED', [2] = 10001 }, { [10001] = true })\n" +
                "local r1, owner = after(hook, hidden)\n" +
                "after(hook, again)\n" +
                "return r1, owner, hidden.result, again.result, after(hook, system), system.result, after(hook, none), asked");
        assertTrue(resolve.arg(1).toboolean());
        assertEquals("com.whatsapp", resolve.arg(2).tojstring());
        assertEquals(-1, resolve.arg(3).toint());
        assertEquals(-1, resolve.arg(4).toint());
        assertFalse(resolve.arg(5).toboolean());
        assertEquals(0, resolve.arg(6).toint());
        assertFalse(resolve.arg(7).toboolean());
        // Once per permission and process: whatsapp, camera, the undefined one
        assertEquals(3, resolve.arg(8).toint());

        Varargs probe = Scripts.run(load("package_probe"), context +
                "local hook = hookof('PackageManager.checkPermission', 'checkPermission')\n" +
                "local param = check({ [0] = 'com.whatsapp.permission.X', [1] = 'test.app' }, { ['test.app'] = true })\n" +
                "param.getPackageName = function() return 'test.app' end\n" +
                "before(hook, param)\n" +
                "local restricted, owner = after(hook, param)\n" +
                "return restricted, owner, param.result");
        assertTrue(probe.arg(1).toboolean());
        assertEquals("com.whatsapp", probe.arg(2).tojstring());
        assertEquals(-1, probe.arg(3).toint());
        // The two copies of the lookup stay the same
        assertEquals(Scripts.function("package_probe", "permissionowner"), Scripts.function("package_resolve", "permissionowner"));
    }

    // The names of several user ids: null for the user ids of hidden apps, like for user ids which are not in use
    @Test
    public void namesOfHiddenUids() throws Exception {
        Varargs result = Scripts.run(load("package_resolve"),
                "local hook = hookof('PackageManager.getNamesForUids', 'getNamesForUids')\n" +
                        "local param = paramof({ [0] = arrayof(10001, 10060, 1000) }, { [10001] = true, [1000] = true })\n" +
                        "param.result = arrayof('test.app', 'com.hidden', 'android')\n" +
                        "local visible = paramof({ [0] = arrayof(10001) }, { [10001] = true })\n" +
                        "visible.result = arrayof('test.app')\n" +
                        "return after(hook, param), param.result.length, param.result[1], param.result[2], param.result[3],\n" +
                        "  after(hook, visible)");
        assertTrue(result.arg(1).toboolean());
        assertEquals(3, result.arg(2).toint());
        assertEquals("test.app", result.arg(3).tojstring());
        assertTrue(result.arg(4).isnil());
        assertEquals("android", result.arg(5).tojstring());
        assertFalse(result.arg(6).toboolean());
    }

    // A service resolved for a user, like resolveService: an implicit intent gets the first visible service,
    // an intent naming a hidden app gets none
    @Test
    public void servicesResolvedForUser() throws Exception {
        Varargs result = Scripts.run(load("package_resolve"),
                "local function service(name) return { serviceInfo = { packageName = name } } end\n" +
                        "local hidden, visible = service('com.hidden'), service('com.visible')\n" +
                        "local implicit = { getComponent = function() return nil end, getPackage = function() return nil end }\n" +
                        "local explicit = { getComponent = function() return nil end, getPackage = function() return 'com.hidden' end }\n" +
                        "local function call(intent)\n" +
                        "  local param = paramof({ [0] = intent, [1] = 0, [2] = 0 }, { ['com.visible'] = true })\n" +
                        "  param.result = hidden\n" +
                        "  param.getThis = function() return { queryIntentServices = function(self, i, f)\n" +
                        "    return listof({ hidden, visible }) end } end\n" +
                        "  param.unhooked = function(self, fn) return fn() end\n" +
                        "  return param\n" +
                        "end\n" +
                        "local hook = hookof('PackageManager.resolveServiceAsUser', 'resolveServiceAsUser')\n" +
                        "local any, named = call(implicit), call(explicit)\n" +
                        "local r1, old, new = after(hook, any)\n" +
                        "return r1, old, new, any.result == visible, after(hook, named), named.result");
        assertTrue(result.arg(1).toboolean());
        assertEquals("com.hidden", result.arg(2).tojstring());
        assertEquals("com.visible", result.arg(3).tojstring());
        assertTrue(result.arg(4).toboolean());
        assertTrue(result.arg(5).toboolean());
        assertTrue(result.arg(6).isnil());
    }

    // An accessibility service of another app, also of a system app like a preinstalled TalkBack, is left out by
    // PackageManager like by AccessibilityManager: from the services of an intent, from what resolveService resolves an
    // intent to, which then gets the next service the list keeps, or none for an intent naming it, and from getServiceInfo,
    // which looks it up under a class its package does not have, so Android throws, with the name the app asked for. A
    // system service of another kind, and the app's own accessibility service stay.
    @Test
    public void accessibilityServicesOfOtherAppsAreHidden() throws Exception {
        for (String script : new String[]{"package_resolve", "package_probe"})
            assertEquals(script, Scripts.function("generic_filter_by_uid", "otheraccessibility"),
                    Scripts.function(script, "otheraccessibility"));
        String services = "local BIND = 'android.permission.BIND_ACCESSIBILITY_SERVICE'\n" +
                "local function service(name, uid, permission) return { serviceInfo = { packageName = name,\n" +
                "  name = name .. '.Service', permission = permission, applicationInfo = { uid = uid, system = (uid ~= 10001) } } } end\n" +
                "local talkback = service('com.google.android.marvin.talkback', 10050, BIND)\n" +
                "local keyboard = service('com.android.inputmethod.latin', 10051, 'android.permission.BIND_INPUT_METHOD')\n" +
                "local own = service('com.example.app', 10001, BIND)\n" +
                "local VISIBLE = { ['com.google.android.marvin.talkback'] = true, ['com.android.inputmethod.latin'] = true,\n" +
                "  ['com.example.app'] = true }\n";

        Varargs listed = Scripts.run(load("generic_filter_by_uid"), services +
                "local function query()\n" +
                "  local param = paramof({ [0] = 'intent', [1] = 0 }, VISIBLE)\n" +
                "  param.result = listof({ talkback, keyboard, own })\n" +
                "  local restricted = after(hookof('PackageManager.queryIntentServicesAsUser'), param)\n" +
                "  local names = {}\n" +
                "  for index = 0, param.result:size() - 1 do\n" +
                "    names[#names + 1] = param.result:get(index).serviceInfo.packageName end\n" +
                "  return tostring(restricted) .. ' ' .. table.concat(names, ',')\n" +
                "end\n" +
                "return query()");
        assertEquals("true com.android.inputmethod.latin,com.example.app", listed.arg1().tojstring());

        Varargs resolved = Scripts.run(load("package_resolve"), services +
                "local implicit = { getComponent = function() return nil end, getPackage = function() return nil end }\n" +
                "local explicit = { getComponent = function() return 'talkback' end, getPackage = function() return nil end }\n" +
                "local function resolve(intent, result)\n" +
                "  local param = paramof({ [0] = intent, [1] = 0 }, VISIBLE)\n" +
                "  param.result = result\n" +
                "  param.getThis = function() return { queryIntentServices = function(self, i, f)\n" +
                "    return listof({ talkback, keyboard }) end } end\n" +
                "  param.unhooked = function(self, fn) return fn() end\n" +
                "  local restricted = after(hookof('PackageManager.resolveService', 'resolveService'), param)\n" +
                "  return tostring(restricted) .. ' ' .. (param.result and param.result.serviceInfo.packageName or 'nil')\n" +
                "end\n" +
                "return resolve(implicit, talkback), resolve(explicit, talkback), resolve(implicit, own)");
        assertEquals("true com.android.inputmethod.latin", resolved.arg1().tojstring());
        assertEquals("true nil", resolved.arg(2).tojstring());
        assertEquals("false com.example.app", resolved.arg(3).tojstring());

        Globals probe = load("package_probe");
        String name = "com.google.android.marvin.talkback.Service";
        ProbeException genuine = new ProbeException("ComponentInfo{com.google.android.marvin.talkback/" + name + ".x123456789}");
        probe.set("genuine", CoerceJavaToLua.coerce(genuine));
        Varargs looked = Scripts.run(probe, services +
                "local base = luajava.newInstance\n" +
                "luajava.newInstance = function(name, ...)\n" +
                "  if name == 'android.content.ComponentName' then return componentof(...) end\n" +
                "  return base(name, ...)\n" +
                "end\n" +
                "function componentof(packageName, className)\n" +
                "  return { getPackageName = function(self) return packageName end,\n" +
                "    getClassName = function(self) return className end }\n" +
                "end\n" +
                "local lookups = 0\n" +
                "local pm = { getServiceInfo = function(self, component, flags) lookups = lookups + 1 assert(flags == 128)\n" +
                "  for _, item in ipairs({ talkback, keyboard, own }) do\n" +
                "    if item.serviceInfo.name == component:getClassName() then return item.serviceInfo end end\n" +
                "  error('NameNotFoundException') end }\n" +
                "local function info(packageName, className)\n" +
                "  local param = paramof({ [0] = componentof(packageName, className), [1] = 128 }, VISIBLE)\n" +
                "  param.settings = { ['package_probe.suffix'] = '.x123456789' }\n" +
                "  param.getThis = function() return pm end\n" +
                "  param.unhooked = function(self, fn) return fn() end\n" +
                "  param.getPackageName = function() return 'com.example.app' end\n" +
                "  local hook = hookof('PackageManager.getServiceInfo', 'getServiceInfo')\n" +
                "  local restricted = before(hook, param)\n" +
                "  local asked = param.args[0]:getClassName()\n" +
                "  if restricted then param.exception = genuine end\n" +
                "  after(hook, param)\n" +
                "  return tostring(restricted) .. ' ' .. asked .. ' ' ..\n" +
                "    (param.result and param.result:getMessage() or 'nil')\n" +
                "end\n" +
                "local talkbacks = info(talkback.serviceInfo.packageName, talkback.serviceInfo.name)\n" +
                "return talkbacks, lookups, info(keyboard.serviceInfo.packageName, keyboard.serviceInfo.name),\n" +
                "  info(own.serviceInfo.packageName, own.serviceInfo.name),\n" +
                "  info(talkback.serviceInfo.packageName, talkback.serviceInfo.name .. '.x123456789'), lookups");
        assertEquals("true " + name + ".x123456789 ComponentInfo{com.google.android.marvin.talkback/" + name + "}",
                looked.arg1().tojstring());
        assertEquals(1, looked.arg(2).toint());
        assertEquals("false com.android.inputmethod.latin.Service nil", looked.arg(3).tojstring());
        assertEquals("false com.example.app.Service nil", looked.arg(4).tojstring());
        assertEquals("false " + name + ".x123456789 nil", looked.arg(5).tojstring());
        // The keyboard looked the service up, the app's own package and a substitute did not
        assertEquals(2, looked.arg(6).toint());
    }

    // A package the user lets the app see (packages.visible) stays in the lists of packages, like the app itself,
    // by its PackageInfo and its ApplicationInfo; other apps and items without a package name are still left out
    @Test
    public void packageListsKeepAllowedPackages() throws Exception {
        Globals globals = load("generic_filter_by_uid");
        String items = "local own = { uid = 10001, packageName = 'com.example.app' }\n" +
                "local module = { uid = 10077, packageName = 'com.example.module' }\n" +
                "local other = { uid = 10078, packageName = 'com.example.bank' }\n";
        Varargs packages = Scripts.run(globals, items +
                "local list = listof({ { applicationInfo = other, packageName = other.packageName },\n" +
                "  { applicationInfo = module, packageName = module.packageName },\n" +
                "  { applicationInfo = own, packageName = own.packageName } })\n" +
                "local param = paramof({}, {})\n" +
                "param.settings = { ['packages.visible'] = 'com.example.module' }\n" +
                "param.result = list\n" +
                "return after(hookof('PackageManager.getInstalledPackages'), param), list:size(),\n" +
                "  list:get(0).packageName, list:get(1).packageName");
        assertTrue(packages.arg(1).toboolean());
        assertEquals(2, packages.arg(2).toint());
        assertEquals("com.example.module", packages.arg(3).tojstring());
        assertEquals("com.example.app", packages.arg(4).tojstring());
        Varargs applications = Scripts.run(globals, items +
                "local list = listof({ other, module, own, { uid = 10079 } })\n" +
                "local param = paramof({}, {})\n" +
                "param.settings = { ['packages.visible'] = 'com.example.module' }\n" +
                "param.result = list\n" +
                "return after(hookof('PackageManager.getInstalledApplications.33'), param), list:size(),\n" +
                "  list:get(0) == module, list:get(1) == own");
        assertTrue(applications.arg(1).toboolean());
        assertEquals(2, applications.arg(2).toint());
        assertTrue(applications.arg(3).toboolean());
        assertTrue(applications.arg(4).toboolean());
    }

    // Lists of packages leave out every other app, also the framework package android and Settings, which have the
    // system uid 1000, so the app sees no other app at all, only itself, though the uids of the system stay visible
    @Test
    public void packageListsLeaveOutTheSystem() throws Exception {
        Globals globals = load("generic_filter_by_uid");
        String items = "local own = { uid = 10001 }\n" +
                "local android = { uid = 1000, system = true }\n" +
                "local settings = { uid = 1000, system = true }\n";
        for (String hook : new String[]{"PackageManager.getInstalledPackages", "PackageManager.getPackagesHoldingPermissions.33",
                "PackageManager.getInstalledPackagesAsUser"}) {
            Varargs result = Scripts.run(globals, items +
                    "local list = listof({ { applicationInfo = android }, { applicationInfo = own }, { applicationInfo = settings } })\n" +
                    "local param = paramof({}, { [1000] = true })\n" +
                    "param.result = list\n" +
                    "return after(hookof('" + hook + "'), param), list:size(), list:get(0).applicationInfo == own");
            assertTrue(hook, result.arg(1).toboolean());
            assertEquals(hook, 1, result.arg(2).toint());
            assertTrue(hook, result.arg(3).toboolean());
        }
        Varargs applications = Scripts.run(globals, items +
                "local list = listof({ android, own, settings })\n" +
                "local param = paramof({}, { [1000] = true })\n" +
                "param.result = list\n" +
                "return after(hookof('PackageManager.getInstalledApplications.33'), param), list:size(), list:get(0) == own");
        assertTrue(applications.arg(1).toboolean());
        assertEquals(1, applications.arg(2).toint());
        assertTrue(applications.arg(3).toboolean());

        // The same lists by the binder proxy, which apps reach by reflection: a ParceledListSlice, whose list is
        // filtered in place, so PackageManager, which returns that list, gets it filtered too
        String proxy = "android.content.pm.IPackageManager$Stub$Proxy";
        for (String[] hook : new String[][]{{"IPackageManager.getInstalledPackages", "{ applicationInfo = android }",
                "{ applicationInfo = own }", ".applicationInfo"},
                {"IPackageManager.getInstalledApplications.33", "android", "own", ""}}) {
            Varargs result = Scripts.run(globals, items +
                    "local list = listof({ " + hook[1] + ", " + hook[2] + " })\n" +
                    "local slice = { getList = function(self) return list end }\n" +
                    "local param = paramof({}, { [1000] = true })\n" +
                    "param.result = slice\n" +
                    "return after(hookof('" + hook[0] + "', nil, '" + proxy + "'), param), list:size(),\n" +
                    "  list:get(0)" + hook[3] + " == own, param.result == slice");
            assertTrue(hook[0], result.arg(1).toboolean());
            assertEquals(hook[0], 1, result.arg(2).toint());
            assertTrue(hook[0], result.arg(3).toboolean());
            assertTrue(hook[0], result.arg(4).toboolean());
        }
    }

    // A hidden package looked up by the binder proxy, which apps reach by reflection, is looked up under a name which
    // is not installed, so the proxy answers null or -1 like Android; the name PackageManager already replaced stays
    @Test
    public void proxyLookupOfHiddenPackage() throws Exception {
        String proxy = "android.content.pm.IPackageManager$Stub$Proxy";
        for (String method : new String[]{"getPackageInfo", "getApplicationInfo", "getPackageUid"}) {
            Varargs result = Scripts.run(load("package_probe"),
                    "local param = paramof({ [0] = 'com.example.bank', [1] = 0, [2] = 0 }, {})\n" +
                            "param.settings = { ['package_probe.suffix'] = '.x1' }\n" +
                            "local hook = hookof('IPackageManager." + method + "', '" + method + "', '" + proxy + "')\n" +
                            "local restricted, old = before(hook, param)\n" +
                            "local renamed = param.args[0]\n" +
                            "after(hook, param)\n" +
                            "local again = paramof({ [0] = renamed, [1] = 0, [2] = 0 }, {})\n" +
                            "again.settings = param.settings\n" +
                            "local twice = before(hook, again)\n" +
                            "after(hook, again)\n" +
                            "return restricted, old, renamed, twice, again.args[0]");
            assertTrue(method, result.arg(1).toboolean());
            assertEquals(method, "com.example.bank", result.arg(2).tojstring());
            assertEquals(method, "com.example.bank.x1", result.arg(3).tojstring());
            assertFalse(method, result.arg(4).toboolean());
            assertEquals(method, "com.example.bank.x1", result.arg(5).tojstring());
        }
    }

    // Lists of components keep system apps, which the Android framework uses, lists of packages do not
    @Test
    public void componentsOfSystemAppsStay() throws Exception {
        Globals globals = load("generic_filter_by_uid");
        String items = "local own = { uid = 10001 }\n" +
                "local system = { uid = 10010, system = true }\n" +
                "local other = { uid = 10060 }\n";
        Varargs activities = Scripts.run(globals, items +
                "local list = listof({ { activityInfo = { applicationInfo = own } },\n" +
                "  { activityInfo = { applicationInfo = system } }, { activityInfo = { applicationInfo = other } } })\n" +
                "local param = paramof({}, {})\n" +
                "param.result = list\n" +
                "local restricted = after(hookof('PackageManager.queryIntentActivities.33'), param)\n" +
                "return restricted, list:size(), list:get(1).activityInfo.applicationInfo == system");
        assertTrue(activities.arg(1).toboolean());
        assertEquals(2, activities.arg(2).toint());
        assertTrue(activities.arg(3).toboolean());

        for (String name : new String[]{"", ".33", ".key", ".key.33"}) {
            Varargs providers = Scripts.run(globals, items +
                    "local list = listof({ { applicationInfo = system }, { applicationInfo = other } })\n" +
                    "local param = paramof({}, {})\n" +
                    "param.result = list\n" +
                    "after(hookof('PackageManager.queryContentProviders" + name + "'), param)\n" +
                    "return list:size()");
            assertEquals(name, 1, providers.arg(1).toint());
        }

        Varargs packages = Scripts.run(globals, items +
                "local list = listof({ { applicationInfo = own }, { applicationInfo = system } })\n" +
                "local param = paramof({}, {})\n" +
                "param.result = list\n" +
                "after(hookof('PackageManager.getInstalledPackages'), param)\n" +
                "return list:size()");
        assertEquals(1, packages.arg(1).toint());

        // Properties have a package, like the lookups of single packages
        Varargs properties = Scripts.run(globals,
                "local function property(name) return { getPackageName = function(self) return name end } end\n" +
                        "local list = listof({ property('com.android.vending'), property('com.example.bank') })\n" +
                        "local param = paramof({}, { ['com.android.vending'] = true })\n" +
                        "param.result = list\n" +
                        "after(hookof('PackageManager.queryApplicationProperty'), param)\n" +
                        "return list:size(), list:get(0):getPackageName()");
        assertEquals(1, properties.arg(1).toint());
        assertEquals("com.android.vending", properties.arg(2).tojstring());

        // Device admins are components, by their package
        Varargs admins = Scripts.run(globals,
                "local function admin(name) return { getPackageName = function(self) return name end } end\n" +
                        "local list = listof({ admin('com.google.android.gms'), admin('com.example.mdm') })\n" +
                        "local param = paramof({}, { ['com.google.android.gms'] = true })\n" +
                        "param.result = list\n" +
                        "after(hookof('DevicePolicyManager.getActiveAdmins'), param)\n" +
                        "return list:size(), list:get(0):getPackageName()");
        assertEquals(1, admins.arg(1).toint());
        assertEquals("com.google.android.gms", admins.arg(2).tojstring());

        // The hidden overloads of the widgets and the admins, like their public twins
        Varargs overloads = Scripts.run(globals,
                "local function widget(name) return { provider = { getPackageName = function(self) return name end } } end\n" +
                        "local function admin(name) return { getPackageName = function(self) return name end } end\n" +
                        "local widgets = listof({ widget('com.hidden'), widget('com.system'), widget('own.app') })\n" +
                        "local w = paramof({}, { ['com.system'] = true })\n" +
                        "w.result = widgets\n" +
                        "local a = paramof({}, {})\n" +
                        "a.result = listof({ admin('com.example.mdm') })\n" +
                        "return after(hookof('AppWidgetManager.getInstalledProvidersForProfile.category'), w), widgets:size(),\n" +
                        "  after(hookof('DevicePolicyManager.getActiveAdminsAsUser'), a), a.result == nil,\n" +
                        "  widgets:get(0).provider:getPackageName()");
        assertTrue(overloads.arg(1).toboolean());
        assertEquals("only the app's own widgets, not those of system apps", 1, overloads.arg(2).toint());
        assertEquals("own.app", overloads.arg(5).tojstring());
        assertTrue(overloads.arg(3).toboolean());
        assertTrue(overloads.arg(4).toboolean());

        // The search providers of the global search, by the package of their screen
        Varargs searches = Scripts.run(globals,
                "local function searchable(name) return { getSearchActivity = function(self)\n" +
                        "  return { getPackageName = function(self) return name end } end } end\n" +
                        "local list = listof({ searchable('com.hidden'), searchable('com.google.android.googlequicksearchbox'),\n" +
                        "  searchable('own.app') })\n" +
                        "local param = paramof({}, { ['com.google.android.googlequicksearchbox'] = true })\n" +
                        "param.result = list\n" +
                        "local activities = listof({ { activityInfo = { applicationInfo = { uid = 10060 } } },\n" +
                        "  { activityInfo = { applicationInfo = { uid = 10010, system = true } } },\n" +
                        "  { activityInfo = { applicationInfo = { uid = 10001 } } } })\n" +
                        "local global = paramof({}, {})\n" +
                        "global.result = activities\n" +
                        "return after(hookof('SearchManager.getSearchablesInGlobalSearch'), param), list:size(),\n" +
                        "  after(hookof('SearchManager.getGlobalSearchActivities'), global), activities:size()");
        assertTrue(searches.arg(1).toboolean());
        assertEquals(1, searches.arg(2).toint());
        assertTrue(searches.arg(3).toboolean());
        assertEquals(1, searches.arg(4).toint());

        // A list of activities left empty is Collections.EMPTY_LIST from Android 12, like Android answers for none, and
        // before that the list itself; a hidden package is asked under another name by package_probe
        for (int sdk : new int[]{30, 31}) {
            Varargs launcher = Scripts.run(globals,
                    "local EMPTY = {}\n" +
                            "local bind = luajava.bindClass\n" +
                            "luajava.bindClass = function(name)\n" +
                            "  if name == 'java.util.Collections' then return { EMPTY_LIST = EMPTY } end\n" +
                            "  if name == 'android.os.Build$VERSION' then return { SDK_INT = " + sdk + " } end\n" +
                            "  return bind(name) end\n" +
                            "local results = {}\n" +
                            "for _, hook in ipairs({ 'LauncherApps.getActivityList', 'LauncherApps.getShortcutConfigActivityList' }) do\n" +
                            "  local list = listof({ { getApplicationInfo = function(self) return { uid = 10060 } end },\n" +
                            "    { getApplicationInfo = function(self) return { uid = 10010, system = true } end } })\n" +
                            "  local param = paramof({ [1] = 'user' }, {})\n" +
                            "  param.result = list\n" +
                            "  assert(after(hookof(hook), param))\n" +
                            "  results[#results + 1] = (param.result == EMPTY and 'empty' or param.result == list and list:size())\n" +
                            "end\n" +
                            "return results[1], results[2]");
            String expected = (sdk >= 31 ? "empty" : "0");
            assertEquals(String.valueOf(sdk), expected, launcher.arg(1).tojstring());
            assertEquals(String.valueOf(sdk), expected, launcher.arg(2).tojstring());
        }

        // The tasks of the device keep those of visible apps, by their first or top activity
        Varargs tasks = Scripts.run(globals,
                "local function comp(name) return { getPackageName = function(self) return name end } end\n" +
                        "local list = listof({ { baseActivity = comp('com.system.launcher') }, { topActivity = comp('own.app') }, {} })\n" +
                        "local param = paramof({}, { ['com.system.launcher'] = true, ['own.app'] = true })\n" +
                        "param.getPackageName = function() return 'own.app' end\n" +
                        "param.result = list\n" +
                        "return after(hookof('ActivityManager.getRunningTasks.27'), param), list:size()");
        assertTrue(tasks.arg(1).toboolean());
        assertEquals("the task of a system launcher is left out", 2, tasks.arg(2).toint());

        // The launchers: the hidden ones leave the list of the app, a hidden default launcher is none
        Varargs homes = Scripts.run(globals,
                "local function home(uid, system) return { activityInfo = { applicationInfo = { uid = uid, system = system } } } end\n" +
                        "local activities = listof({ home(10060), home(10010, true), home(10001) })\n" +
                        "local param = paramof({ [0] = activities }, { ['com.system.launcher'] = true })\n" +
                        "param.result = { getPackageName = function(self) return 'com.system.launcher' end }\n" +
                        "local restricted, old = after(hookof('PackageManager.getHomeActivities'), param)\n" +
                        "local own = paramof({ [0] = listof({ home(10001) }) }, {})\n" +
                        "own.result = { getPackageName = function(self) return 'own.app' end }\n" +
                        "return restricted, old, param.result, activities:size(),\n" +
                        "  after(hookof('PackageManager.getHomeActivities'), own), own.result ~= nil");
        assertTrue(homes.arg(1).toboolean());
        assertEquals("a system launcher is hidden too", "com.system.launcher", homes.arg(2).tojstring());
        assertTrue(homes.arg(3).isnil());
        assertEquals(1, homes.arg(4).toint());
        assertFalse("the app itself as the launcher stays", homes.arg(5).toboolean());
        assertTrue(homes.arg(6).toboolean());

        // The phone accounts of VoIP apps, by the package of their connection service
        Varargs accounts = Scripts.run(globals,
                "local function handle(name) return { getComponentName = function(self)\n" +
                        "  return { getPackageName = function(self) return name end } end } end\n" +
                        "local list = listof({ handle('com.hidden.voip'), handle('com.visible.voip') })\n" +
                        "local param = paramof({}, { ['com.visible.voip'] = true })\n" +
                        "param.result = list\n" +
                        "return after(hookof('TelecomManager.getSelfManagedPhoneAccounts'), param), list:size(),\n" +
                        "  list:get(0):getComponentName():getPackageName()");
        assertTrue(accounts.arg(1).toboolean());
        assertEquals(1, accounts.arg(2).toint());
        assertEquals("com.visible.voip", accounts.arg(3).tojstring());

        // The calling accounts too, of a SIP or VoIP app the user turned on, also with the disabled ones; the SIMs of
        // the phone app, a system app, stay
        for (String name : new String[]{"TelecomManager.getCallCapablePhoneAccounts/apps",
                "TelecomManager.getCallCapablePhoneAccounts/disabled/apps",
                "TelecomManager.getCallCapablePhoneAccountsAcrossProfiles",
                "TelecomManager.getCallCapablePhoneAccountsAcrossProfiles/disabled"}) {
            Varargs calling = Scripts.run(globals,
                    "local function handle(name) return { getComponentName = function(self)\n" +
                            "  return { getPackageName = function(self) return name end } end } end\n" +
                            "local list = listof({ handle('com.android.phone'), handle('com.hidden.sip') })\n" +
                            "local param = paramof({}, { ['com.android.phone'] = true })\n" +
                            "param.result = list\n" +
                            "return after(hookof('" + name + "'), param), list:size(),\n" +
                            "  list:get(0):getComponentName():getPackageName()");
            assertTrue(name, calling.arg(1).toboolean());
            assertEquals(name, 1, calling.arg(2).toint());
            assertEquals(name, "com.android.phone", calling.arg(3).tojstring());
        }

        // The processes in error of other apps go, and none left is null, like Android answers without errors
        Varargs errors = Scripts.run(globals,
                "local list = listof({ { uid = 10060 }, { uid = 10001 } })\n" +
                        "local param = paramof({}, {})\n" +
                        "param.result = list\n" +
                        "local none = paramof({}, {})\n" +
                        "none.result = listof({ { uid = 10060 } })\n" +
                        "return after(hookof('ActivityManager.getProcessesInErrorState'), param), list:size(),\n" +
                        "  after(hookof('ActivityManager.getProcessesInErrorState'), none), none.result == nil");
        assertTrue(errors.arg(1).toboolean());
        assertEquals(1, errors.arg(2).toint());
        assertTrue(errors.arg(3).toboolean());
        assertTrue(errors.arg(4).toboolean());

        // No admins left is null, like Android answers without admins (DevicePolicyManagerService.getActiveAdmins)
        Varargs noadmins = Scripts.run(globals,
                "local list = listof({ { getPackageName = function(self) return 'com.example.mdm' end } })\n" +
                        "local param = paramof({}, {})\n" +
                        "param.result = list\n" +
                        "return after(hookof('DevicePolicyManager.getActiveAdmins'), param), param.result == nil");
        assertTrue(noadmins.arg(1).toboolean());
        assertTrue(noadmins.arg(2).toboolean());

        // Instrumentations stay when both the test runner and the package it tests are visible
        Varargs instrumentations = Scripts.run(globals,
                "local function instrumentation(name, target) return { packageName = name, targetPackage = target } end\n" +
                        "local list = listof({ instrumentation('com.example.test', 'com.example'),\n" +
                        "  instrumentation('com.example.test', 'com.example.bank'),\n" +
                        "  instrumentation('com.example.bank.test', 'com.example') })\n" +
                        "local param = paramof({}, { ['com.example'] = true, ['com.example.test'] = true })\n" +
                        "param.result = list\n" +
                        "after(hookof('PackageManager.queryInstrumentation'), param)\n" +
                        "return list:size(), list:get(0).targetPackage");
        assertEquals(1, instrumentations.arg(1).toint());
        assertEquals("com.example", instrumentations.arg(2).tojstring());
    }

    // Only visible packages are changed packages; none left is null on Android 9 to 12 and changes with an empty list
    // from Android 13 (PackageManagerService.getChangedPackages)
    @Test
    public void changedPackages() throws Exception {
        Globals globals = load("packagemanager_getchangedpackages");
        String changed = "sdk = 32\n" +
                "local bind = luajava.bindClass\n" +
                "luajava.bindClass = function(name)\n" +
                "  if name == 'android.os.Build$VERSION' then return { SDK_INT = sdk } end\n" +
                "  return bind(name)\n" +
                "end\n" +
                "local result = { names = listof({ 'com.android.vending', 'com.example.bank' }),\n" +
                "  getPackageNames = function(self) return self.names end,\n" +
                "  getSequenceNumber = function(self) return 5 end }\n" +
                "local hook = hookof('PackageManager.getChangedPackages')\n";
        Varargs some = Scripts.run(globals, changed +
                "local param = paramof({ [0] = 0 }, { ['com.android.vending'] = true })\n" +
                "param.result = result\n" +
                "return after(hook, param), param.result.sequence, param.result.names:size(), param.result.names:get(0)");
        assertTrue(some.arg(1).toboolean());
        assertEquals(5, some.arg(2).toint());
        assertEquals(1, some.arg(3).toint());
        assertEquals("com.android.vending", some.arg(4).tojstring());

        Varargs none = Scripts.run(globals, changed +
                "local param = paramof({ [0] = 0 }, {})\n" +
                "param.result = result\n" +
                "return after(hook, param), param.result");
        assertTrue(none.arg(1).toboolean());
        assertTrue(none.arg(2).isnil());

        Varargs empty = Scripts.run(globals, changed +
                "sdk = 33\n" +
                "local param = paramof({ [0] = 0 }, {})\n" +
                "param.result = result\n" +
                "return after(hook, param), param.result.sequence, param.result.names:size()");
        assertTrue(empty.arg(1).toboolean());
        assertEquals(5, empty.arg(2).toint());
        assertEquals(0, empty.arg(3).toint());

        Varargs all = Scripts.run(globals, changed +
                "local param = paramof({ [0] = 0 }, { ['com.android.vending'] = true, ['com.example.bank'] = true })\n" +
                "param.result = result\n" +
                "return after(hook, param), param.result == result");
        assertFalse(all.arg(1).toboolean());
        assertTrue(all.arg(2).toboolean());
    }

    // A permission which a hidden app defines, like com.example.bank.permission.C2D_MESSAGE, is not found,
    // like of an app which is not installed; those of Android and of visible apps stay
    @Test
    public void permissionsOfHiddenAppsAreNotFound() throws Exception {
        Globals globals = load("package_resolve");
        Varargs single = Scripts.run(globals,
                "local param = paramof({ [0] = 'com.example.bank.permission.C2D_MESSAGE', [1] = 0 }, {})\n" +
                        "param.result = { name = 'com.example.bank.permission.C2D_MESSAGE', packageName = 'com.example.bank' }\n" +
                        "local restricted, old = after(hookof('PackageManager.getPermissionInfo', 'getPermissionInfo'), param)\n" +
                        "return restricted, old, param.result.exception, param.result.message");
        assertTrue(single.arg(1).toboolean());
        assertEquals("com.example.bank", single.arg(2).tojstring());
        assertEquals("android.content.pm.PackageManager$NameNotFoundException", single.arg(3).tojstring());
        assertEquals("com.example.bank.permission.C2D_MESSAGE", single.arg(4).tojstring());

        Varargs own = Scripts.run(globals,
                "local param = paramof({ [0] = 'android.permission.CAMERA', [1] = 0 }, { android = true })\n" +
                        "param.result = { name = 'android.permission.CAMERA', packageName = 'android' }\n" +
                        "return after(hookof('PackageManager.getPermissionInfo', 'getPermissionInfo'), param), param.result.name");
        assertFalse(own.arg(1).toboolean());
        assertEquals("android.permission.CAMERA", own.arg(2).tojstring());

        Varargs list = Scripts.run(globals,
                "local list = listof({ { packageName = 'android' }, { packageName = 'com.example.bank' } })\n" +
                        "local param = paramof({ [0] = nil, [1] = 0 }, { android = true })\n" +
                        "param.result = list\n" +
                        "local restricted = after(hookof('PackageManager.queryPermissionsByGroup', 'queryPermissionsByGroup'), param)\n" +
                        "return restricted, list:size(), list:get(0).packageName");
        assertTrue(list.arg(1).toboolean());
        assertEquals(1, list.arg(2).toint());
        assertEquals("android", list.arg(3).tojstring());

        // The permissions of a group of a hidden app: the group is looked up under a name no app defines, so the
        // exception is of Android, like for getPermissionGroupInfo; those of a group of Android stay
        String byGroup = "values = {}\n" +
                "hook = hookof('PackageManager.queryPermissionsByGroup', 'queryPermissionsByGroup')\n" +
                "param = paramof({ [0] = '%s', [1] = 0 }, { android = true }, values)\n" +
                "param.result = listof({ { packageName = 'android' } })\n" +
                "function param:unhooked(fn) return fn() end\n" +
                "function param:getThis() return { getPermissionGroupInfo = function(self, name, flags)\n" +
                "  assert(flags == 0)\n" +
                "  if name ~= 'android.permission-group.CAMERA' and name ~= 'com.example.bank.permission-group.API' then\n" +
                "    error('NameNotFoundException') end\n" +
                "  return { packageName = (name == 'android.permission-group.CAMERA' and 'android' or 'com.example.bank') } end } end\n" +
                "local restricted, old = before(hook, param)\n" +
                "return restricted, old, param.args[0]";
        Varargs hidden = Scripts.run(globals, String.format(byGroup, "com.example.bank.permission-group.API"));
        assertTrue(hidden.arg(1).toboolean());
        assertEquals("com.example.bank", hidden.arg(2).tojstring());
        String substitute = hidden.arg(3).tojstring();
        assertTrue(substitute, substitute.matches("com\\.example\\.bank\\.permission-group\\.API\\.x[0-9]{9}"));
        ProbeException genuine = new ProbeException(substitute);
        globals.set("genuine", CoerceJavaToLua.coerce(genuine));
        Varargs thrown = Scripts.run(globals, "param.exception = genuine\nreturn after(hook, param), param.result");
        assertFalse(thrown.arg(1).toboolean()); // Reported by before
        Throwable fake = (Throwable) thrown.arg(2).touserdata();
        assertEquals(ProbeException.class, fake.getClass());
        assertEquals("com.example.bank.permission-group.API", fake.getMessage());
        assertArrayEquals(genuine.getStackTrace(), fake.getStackTrace());

        Varargs camera = Scripts.run(globals, String.format(byGroup, "android.permission-group.CAMERA") +
                ", after(hook, param)");
        assertFalse(camera.arg(1).toboolean());
        assertEquals("android.permission-group.CAMERA", camera.arg(3).tojstring());
        assertFalse(camera.arg(4).toboolean());
        // A group no app defines, and all permissions without a group, are asked as they are
        Varargs none = Scripts.run(globals, String.format(byGroup, "com.example.UNDEFINED"));
        assertFalse(none.arg(1).toboolean());
        assertEquals("com.example.UNDEFINED", none.arg(3).tojstring());
        Varargs ungrouped = Scripts.run(globals, "local param = paramof({ [1] = 0 }, {})\n" +
                "return before(hookof('PackageManager.queryPermissionsByGroup', 'queryPermissionsByGroup'), param)");
        assertFalse(ungrouped.arg(1).toboolean());
        // The copies of the substitutes stay the same, so both scripts use the same suffix
        assertEquals(Scripts.function("package_probe", "suffixof"), Scripts.function("package_resolve", "suffixof"));
        assertEquals(Scripts.function("package_probe", "replace"), Scripts.function("package_resolve", "replace"));
    }

    // A permission or a group which a hidden app defines is looked up under a name no app defines, so Android itself
    // throws, with its own stack trace instead of one of the script; other exceptions and other hooks stay
    @Test
    public void permissionLookupsThrowLikeAndroid() throws Exception {
        Globals globals = load("package_resolve");
        String lookup = "values = {}\n" +
                "hook = hookof('PackageManager.%1$s', '%1$s')\n" +
                "param = paramof({ [0] = '%2$s', [1] = 128 }, { android = true }, values)\n" +
                "function param:unhooked(fn) return fn() end\n" +
                "local function find(self, name, flags)\n" +
                "  local owners = { ['com.example.bank.permission.C2D_MESSAGE'] = 'com.example.bank',\n" +
                "    ['com.example.bank.permission-group.API'] = 'com.example.bank', ['android.permission.CAMERA'] = 'android' }\n" +
                "  if owners[name] == nil then error('NameNotFoundException') end\n" +
                "  return { packageName = owners[name] } end\n" +
                "function param:getThis() return { getPermissionInfo = find, getPermissionGroupInfo = find } end\n" +
                "local restricted, old = before(hook, param)\n" +
                "return restricted, old, param.args[0], param.args[1]";
        String[][] calls = {{"getPermissionInfo", "com.example.bank.permission.C2D_MESSAGE"},
                {"getPermissionGroupInfo", "com.example.bank.permission-group.API"}};
        for (String[] call : calls) {
            Varargs before = Scripts.run(globals, String.format(lookup, call[0], call[1]));
            assertTrue(call[0], before.arg(1).toboolean());
            assertEquals(call[0], "com.example.bank", before.arg(2).tojstring());
            String substitute = before.arg(3).tojstring();
            assertTrue(substitute, substitute.startsWith(call[1] + ".x"));
            assertEquals(call[0], 128, before.arg(4).toint());

            ProbeException genuine = new ProbeException(substitute);
            genuine.initCause(new RuntimeException("Remote stack trace"));
            globals.set("genuine", CoerceJavaToLua.coerce(genuine));
            Varargs after = Scripts.run(globals, "param.exception = genuine\nreturn after(hook, param), param.result");
            assertFalse(call[0], after.arg(1).toboolean());
            Throwable fake = (Throwable) after.arg(2).touserdata();
            assertEquals(call[0], ProbeException.class, fake.getClass());
            assertEquals(call[0], call[1], fake.getMessage());
            assertArrayEquals(call[0], genuine.getStackTrace(), fake.getStackTrace());
            assertSame(call[0], genuine.getCause(), fake.getCause());
        }

        // A permission of Android is asked as it is, and an exception for a name the app asked for stays
        Varargs camera = Scripts.run(globals, String.format(lookup, "getPermissionInfo", "android.permission.CAMERA"));
        assertFalse(camera.arg(1).toboolean());
        assertEquals("android.permission.CAMERA", camera.arg(3).tojstring());
        Varargs missing = Scripts.run(globals, String.format(lookup, "getPermissionInfo", "com.example.UNDEFINED"));
        assertFalse(missing.arg(1).toboolean());
        globals.set("genuine", CoerceJavaToLua.coerce(new ProbeException("com.example.UNDEFINED")));
        Varargs stays = Scripts.run(globals, "param.exception = genuine\nreturn after(hook, param), param.result");
        assertFalse(stays.arg(1).toboolean());
        assertTrue(stays.arg(2).isnil());

        // The other hooks of the script have nothing to look up
        Varargs other = Scripts.run(globals, "local param = paramof({}, {})\n" +
                "return before(hookof('ContentResolver.getSyncAdapterTypes', 'getSyncAdapterTypes'), param)");
        assertFalse(other.arg(1).toboolean());
    }

    // Permission groups name the app which defines them too, like getAllPermissionGroups an app's own group
    @Test
    public void permissionGroupsOfHiddenAppsAreNotFound() throws Exception {
        Globals globals = load("package_resolve");
        Varargs single = Scripts.run(globals,
                "local param = paramof({ [0] = 'com.example.bank.permission-group.API', [1] = 0 }, {})\n" +
                        "param.result = { name = 'com.example.bank.permission-group.API', packageName = 'com.example.bank' }\n" +
                        "local restricted, old = after(hookof('PackageManager.getPermissionGroupInfo', 'getPermissionGroupInfo'), param)\n" +
                        "return restricted, old, param.result.exception, param.result.message");
        assertTrue(single.arg(1).toboolean());
        assertEquals("com.example.bank", single.arg(2).tojstring());
        assertEquals("android.content.pm.PackageManager$NameNotFoundException", single.arg(3).tojstring());
        assertEquals("com.example.bank.permission-group.API", single.arg(4).tojstring());

        Varargs list = Scripts.run(globals,
                "local list = listof({ { packageName = 'android' }, { packageName = 'com.example.bank' } })\n" +
                        "local param = paramof({ [0] = 0 }, { android = true })\n" +
                        "param.result = list\n" +
                        "local restricted = after(hookof('PackageManager.getAllPermissionGroups', 'getAllPermissionGroups'), param)\n" +
                        "return restricted, list:size(), list:get(0).packageName");
        assertTrue(list.arg(1).toboolean());
        assertEquals(1, list.arg(2).toint());
        assertEquals("android", list.arg(3).tojstring());
    }

    // The hidden methods for a user have the items of their public twins, also when filtered twice
    @Test
    public void listsForUser() throws Exception {
        Globals globals = load("generic_filter_by_uid");
        String items = "local own = { uid = 10001 }\n" +
                "local system = { uid = 10010, system = true }\n" +
                "local other = { uid = 10060 }\n";
        Varargs services = Scripts.run(globals, items +
                "local list = listof({ { serviceInfo = { applicationInfo = own } },\n" +
                "  { serviceInfo = { applicationInfo = system } }, { serviceInfo = { applicationInfo = other } } })\n" +
                "local param = paramof({}, {})\n" +
                "param.result = list\n" +
                "local restricted = after(hookof('PackageManager.queryIntentServicesAsUser.33'), param)\n" +
                "local again = after(hookof('PackageManager.queryIntentServices.33'), param)\n" +
                "return restricted, again, list:size()");
        assertTrue(services.arg(1).toboolean());
        assertFalse(services.arg(2).toboolean());
        assertEquals(2, services.arg(3).toint());

        Varargs packages = Scripts.run(globals, items +
                "local list = listof({ { applicationInfo = own }, { applicationInfo = other } })\n" +
                "local param = paramof({}, {})\n" +
                "param.result = list\n" +
                "after(hookof('PackageManager.getInstalledPackagesAsUser'), param)\n" +
                "return list:size(), list:get(0).applicationInfo == own");
        assertEquals(1, packages.arg(1).toint());
        assertTrue(packages.arg(2).toboolean());
    }

    // A document picked from a provider with several authorities: the grant of one of them counts, nothing without one
    @Test
    public void pickedDocumentsOfAProviderWithAuthorities() throws Exception {
        Globals globals = load("generic_filter_by_uid");
        Varargs result = Scripts.run(globals,
                "local grants = { { getUri = function(self) return { getAuthority = function(self) return 'com.example.docs.legacy' end } end } }\n" +
                        "local param = { getApplicationContext = function(self) return { getContentResolver = function(self)\n" +
                        "  return { getPersistedUriPermissions = function(self) return { size = function(self) return #grants end,\n" +
                        "    get = function(self, index) return grants[index + 1] end } end } end } end }\n" +
                        "return picked(param, 'com.example.docs;com.example.docs.legacy'), picked(param, 'com.example.docs'),\n" +
                        "  picked(param, nil)");
        assertTrue(result.arg(1).toboolean());
        assertFalse(result.arg(2).toboolean());
        assertFalse(result.arg(3).toboolean());
    }

    // A provider of a hidden app is not found, also for a user
    @Test
    public void providerForUser() throws Exception {
        Varargs result = Scripts.run(load("package_resolve"),
                "local param = paramof({ [0] = 'com.example.bank.provider' }, {})\n" +
                        "param.result = { packageName = 'com.example.bank' }\n" +
                        "local restricted, pkg = after(hookof('PackageManager.resolveContentProviderAsUser', 'resolveContentProviderAsUser'), param)\n" +
                        "return restricted, param.result, pkg");
        assertTrue(result.arg(1).toboolean());
        assertTrue(result.arg(2).isnil());
        assertEquals("com.example.bank", result.arg(3).tojstring());
    }

    // PackageManager.setComponentEnabledSettings, which throws another exception for an installed app: a copy of the
    // list with the hidden app under the missing name, for a component and for a whole app, with its state and flags
    @Test
    public void settingsOfSeveralComponents() throws Exception {
        Globals globals = load("package_probe");
        Scripts.run(globals, "values = { ['package_probe.suffix'] = '.x123' }\n" +
                "function componentof(package, class) return { component = true, getPackageName = function(self) return package end,\n" +
                "  getClassName = function(self) return class end } end\n" +
                "function settingof(component, package, state, flags) return { setting = true,\n" +
                "  getComponentName = function(self) return component end, getPackageName = function(self) return package end,\n" +
                "  getEnabledState = function(self) return state end, getEnabledFlags = function(self) return flags end } end\n" +
                "luajava.newInstance = function(name, first, second, third)\n" +
                "  if name == 'java.util.ArrayList' then local copy = listof({ table.unpack(first.items) })\n" +
                "    copy.set = function(self, index, value) self.items[index + 1] = value end return copy end\n" +
                "  if name == 'android.content.ComponentName' then return componentof(first, second) end\n" +
                "  assert(name == 'android.content.pm.PackageManager$ComponentEnabledSetting', name)\n" +
                "  if type(first) == 'string' then return settingof(nil, first, second, third) end\n" +
                "  return settingof(first, first:getPackageName(), second, third) end\n" +
                "function set(...) local list = listof({ ... })\n" +
                "  local param = paramof({ [0] = list }, { ['own.app'] = true }, values)\n" +
                "  param.isInstance = function(self, object, name) return type(object) == 'table' and\n" +
                "    (name == 'java.util.List' and object.items ~= nil or name == 'android.content.ComponentName' and object.component " +
                        "== true or\n" +
                "    name == 'android.content.pm.PackageManager$ComponentEnabledSetting' and object.setting == true) end\n" +
                "  local restricted, name = before(hookof('PackageManager.setComponentEnabledSettings', 'setComponentEnabledSettings'), " +
                        "param)\n" +
                "  return restricted, name, param.args[0], list end");
        assertEquals("true com.bank own.app/A 1 0, com.bank.x123/B 2 1, com.bank.x123/- 0 1; com.bank", Scripts.run(globals,
                "local restricted, name, sent, list = set(settingof(componentof('own.app', 'A'), 'own.app', 1, 0),\n" +
                "  settingof(componentof('com.bank', 'B'), 'com.bank', 2, 1), settingof(nil, 'com.bank', 0, 1))\n" +
                "local texts = {}\n" +
                "for index, item in ipairs(sent.items) do local component = item:getComponentName()\n" +
                "  texts[index] = item:getPackageName() .. '/' .. (component and component:getClassName() or '-') .. ' ' ..\n" +
                "    item:getEnabledState() .. ' ' .. item:getEnabledFlags() end\n" +
                // The list of the app stays as it is
                "return tostring(restricted) .. ' ' .. name .. ' ' .. table.concat(texts, ', ') .. '; ' .. list.items[2]:getPackageName()")
                .tojstring());
        // Of the app itself the same list goes to Android
        assertTrue(Scripts.run(globals, "local restricted, name, sent, list = set(settingof(componentof('own.app', 'A'), 'own.app', 1, " +
                "0))\n" +
                "return restricted == false and sent == list").arg1().toboolean());
    }

    // JobScheduler.schedule and enqueue, which refuse a service of an installed app in another way than a missing one: a copy
    // of the job, made from its parcel, for the service under the missing name, and the message with the name asked for
    @Test
    public void jobsForServicesOfOtherApps() throws Exception {
        Globals globals = load("package_probe");
        Scripts.run(globals, "values = { ['package_probe.suffix'] = '.x123' }\n" +
                "function componentof(package, class) return { component = true, getPackageName = function() return package end,\n" +
                "  getClassName = function() return class end } end\n" +
                "luajava.newInstance = function(name, first, second)\n" +
                "  assert(name == 'android.content.ComponentName', name) return componentof(first, second) end\n" +
                "recycled = 0\n" +
                "function jobof_(service) local job = { job = true, service = service, id = 7 }\n" +
                "  job.getService = function(self) return self.service end\n" +
                "  job.writeToParcel = function(self, parcel, flags) parcel.written = self end\n" +
                "  job.CREATOR = { createFromParcel = function(_, parcel) assert(parcel.position == 0)\n" +
                "    local copy = jobof_(parcel.written.service) copy.id = parcel.written.id return copy end }\n" +
                "  return job end\n" +
                "luajava.bindClass = function(name)\n" +
                "  if name == 'android.os.Parcel' then return { obtain = function() return { recycle = function() recycled = recycled + " +
                        "1 end,\n" +
                "    setDataPosition = function(self, position) self.position = position end } end } end\n" +
                "  if name == 'java.lang.Object' then return { getClass = function(object) return object end } end\n" +
                "  assert(name == 'java.lang.Class', name)\n" +
                "  return { getDeclaredFields = function() local fields = {}\n" +
                "    for index, field in ipairs({ 'jobId', 'service' }) do local open = false\n" +
                "      fields[index] = { getName = function() return field end, setAccessible = function(self, value) open = value end,\n" +
                "        set = function(self, object, value) assert(open) object[field] = value end } end\n" +
                "    return arrayof(table.unpack(fields)) end } end\n" +
                "function job(method, package) local asked = jobof_(componentof(package, 'Service'))\n" +
                "  local param = paramof({ [0] = asked }, { ['own.app'] = true, ['com.visible'] = true }, values)\n" +
                "  param.isInstance = function(self, object, name) return type(object) == 'table' and\n" +
                "    (name == 'android.app.job.JobInfo' and object.job == true or name == 'android.content.ComponentName' and " +
                        "object.component == true) end\n" +
                "  local restricted, name = before(hookof('JobScheduler.' .. method, method), param)\n" +
                "  after(hookof('JobScheduler.' .. method, method), param)\n" +
                "  return tostring(restricted) .. ' ' .. tostring(name) .. ' ' .. param.args[0].service:getPackageName() .. '/' ..\n" +
                "    param.args[0].service:getClassName() .. ' ' .. param.args[0].id .. ' ' .. asked.service:getPackageName() .. ' ' ..\n" +
                "    tostring(param.args[0] == asked) end");
        for (String method : new String[]{"schedule", "enqueue"}) {
            assertEquals("true com.bank com.bank.x123/Service 7 com.bank false",
                    Scripts.run(globals, "return job('" + method + "', 'com.bank')").tojstring());
            // The app itself and a visible app: the job of the app goes to Android
            for (String name : new String[]{"own.app", "com.visible"})
                assertEquals("false nil " + name + "/Service 7 " + name + " true",
                        Scripts.run(globals, "return job('" + method + "', '" + name + "')").tojstring());
        }
        assertEquals(2, Scripts.run(globals, "return recycled").arg1().toint());
    }

    // Providers of Android which an app asks about another: the gallery by the argument, the keys of contacts by the extras,
    // of which the answer has the keys of all apps
    @Test
    public void providersToldAnApp() throws Exception {
        Globals globals = load("package_probe");
        Scripts.run(globals, "values = { ['package_probe.suffix'] = '.x123' }\n" +
                "function bundleof(items) return { bundle = true, items = items, getString = function(self, key) return self.items[key] " +
                        "end,\n" +
                "  putString = function(self, key, value) self.items[key] = value end,\n" +
                "  getParcelableArrayList = function(self, key) return self.items[key] end,\n" +
                "  putParcelableArrayList = function(self, key, value) self.items[key] = value end } end\n" +
                "function keyof(name) return { getOwnerPackageName = function() return name end } end\n" +
                "local new = luajava.newInstance\n" +
                "luajava.newInstance = function(name, ...) if name ~= 'android.os.Bundle' then return new(name, ...) end\n" +
                "  local items = {} for key, value in pairs((...).items) do items[key] = value end return bundleof(items) end\n" +
                "function call(args, result, class) local param = paramof(args, { ['own.app'] = true, ['com.visible'] = true }, values)\n" +
                "  param.isInstance = function(self, object, name) return name == 'android.os.Bundle' and type(object) == 'table' and " +
                        "object.bundle == true end\n" +
                "  local hook = hookof('call', 'call', class or 'android.content.ContentResolver')\n" +
                "  local restricted, name = before(hook, param) param.result = result\n" +
                "  local changed, found = after(hook, param)\n" +
                "  return tostring(restricted) .. ' ' .. tostring(name) .. ' ' .. tostring(changed) .. ' ' .. tostring(found), " +
                        "param.args end\n" +
                "keys = 'com.android.contactkeys.contactkeysprovider'\n" +
                "function owner(name, authority) local extras = bundleof({ owner_package_name = name, lookup = 'key' })\n" +
                "  local answer, args = call({ [0] = authority or keys, [1] = 'updateContactKeyLocalVerificationState', [3] = extras }, " +
                        "bundleof({}))\n" +
                "  return answer .. ' ' .. tostring(args[3].items.owner_package_name) .. ' ' .. args[3].items.lookup .. ' ' ..\n" +
                "    tostring(extras.items.owner_package_name) end\n" +
                "function gallery(name, authority, method) local answer, args = call({ [0] = authority or 'media', [1] = method or " +
                        "'is_system_gallery', [2] = name })\n" +
                "  return answer .. ' ' .. args[2] end");
        assertEquals("true com.bank false nil com.bank.x123 key com.bank", Scripts.run(globals, "return owner('com.bank')").tojstring());
        assertEquals("true com.bank false nil com.bank.x123 key com.bank", Scripts.run(globals, "return owner('com.bank', '0@' .. " +
                "keys)").tojstring());
        assertEquals("false nil false nil com.visible key com.visible", Scripts.run(globals, "return owner('com.visible')").tojstring());
        assertEquals("false nil false nil nil key nil", Scripts.run(globals, "return owner(nil)").tojstring());
        assertEquals("true com.bank false nil com.bank.x123", Scripts.run(globals, "return gallery('com.bank')").tojstring());
        // Other providers and calls stay, also when they name an app
        assertEquals("false nil false nil com.bank key com.bank", Scripts.run(globals, "return owner('com.bank', 'settings')").tojstring());
        assertEquals("false nil false nil com.bank", Scripts.run(globals, "return gallery('com.bank', 'media', " +
                "'get_version')").tojstring());
        assertEquals("false nil false nil com.bank", Scripts.run(globals, "return gallery('com.bank', 'com.example')").tojstring());
        // The keys of hidden apps are not in the answer
        assertEquals("false nil true com.bank 2 own.app com.visible", Scripts.run(globals,
                "local answer = bundleof({ key_contact_keys = listof({ keyof('own.app'), keyof('com.bank'), keyof('com.visible') }) })\n" +
                        "local text = call({ [0] = keys, [1] = 'getAllContactKeys', [3] = bundleof({ lookup = 'key' }) }, answer)\n" +
                        "local left = answer.items.key_contact_keys\n" +
                        "return text .. ' ' .. left:size() .. ' ' .. left:get(0):getOwnerPackageName() .. ' ' .. " +
                                "left:get(1):getOwnerPackageName()").tojstring());
        // TelephonyManager.call has the app first
        assertEquals("true com.bank false nil com.bank.x123", Scripts.run(globals,
                "local text, args = call({ [0] = 'com.bank', [1] = '123' }, nil, 'android.telephony.TelephonyManager')\n" +
                        "return text .. ' ' .. args[0]").tojstring());
    }

    // A rule of Do not disturb names an app by its owner, from Android 10 also by its screen: a copy of the rule gets both
    @Test
    public void rulesForComponentsOfOtherApps() throws Exception {
        for (int sdk : new int[]{28, 29, 37}) {
            Globals globals = load("package_probe");
            Scripts.run(globals, "values = { ['package_probe.suffix'] = '.x123' }\n" +
                    "function componentof(package, class) return { component = true, getPackageName = function() return package end,\n" +
                    "  getClassName = function() return class end } end\n" +
                    "luajava.newInstance = function(name, first, second)\n" +
                    "  assert(name == 'android.content.ComponentName', name) return componentof(first, second) end\n" +
                    "function ruleof(owner, screen) local rule = { rule = true, owner = owner, configurationActivity = screen }\n" +
                    "  rule.getOwner = function(self) return self.owner end\n" +
                    (sdk >= 29 ? "  rule.getConfigurationActivity = function(self) return self.configurationActivity end\n" : "") +
                    "  rule.writeToParcel = function(self, parcel, flags) parcel.written = self end\n" +
                    "  rule.CREATOR = { createFromParcel = function(_, parcel) assert(parcel.position == 0)\n" +
                    "    return ruleof(parcel.written.owner, parcel.written.configurationActivity) end }\n" +
                    "  return rule end\n" +
                    "luajava.bindClass = function(name)\n" +
                    "  if name == 'android.os.Build$VERSION' then return { SDK_INT = " + sdk + " } end\n" +
                    "  if name == 'android.os.Parcel' then return { obtain = function() return { recycle = function() end,\n" +
                    "    setDataPosition = function(self, position) self.position = position end } end } end\n" +
                    "  if name == 'java.lang.Object' then return { getClass = function(object) return object end } end\n" +
                    "  assert(name == 'java.lang.Class', name)\n" +
                    "  return { getDeclaredFields = function() local fields = {}\n" +
                    "    for index, field in ipairs({ 'name', 'owner', 'configurationActivity' }) do local open = false\n" +
                    "      fields[index] = { getName = function() return field end, setAccessible = function(self, value) open = value " +
                            "end,\n" +
                    "        set = function(self, object, value) assert(open) object[field] = value end } end\n" +
                    "    return arrayof(table.unpack(fields)) end } end\n" +
                    "function shown(component) return component and component:getPackageName() or '-' end\n" +
                    "function rule(method, index, owner, screen)\n" +
                    "  local asked = ruleof(owner and componentof(owner, 'A'), screen and componentof(screen, 'B'))\n" +
                    "  local param = paramof({ [0] = 'id', [index] = asked }, { ['own.app'] = true }, values)\n" +
                    "  param.isInstance = function(self, object, name) return type(object) == 'table' and\n" +
                    "    (name == 'android.app.AutomaticZenRule' and object.rule == true or name == 'android.content.ComponentName' and " +
                            "object.component == true) end\n" +
                    "  local restricted = before(hookof('NotificationManager.' .. method, method), param)\n" +
                    "  after(hookof('NotificationManager.' .. method, method), param)\n" +
                    "  local sent = param.args[index]\n" +
                    "  return tostring(restricted) .. ' ' .. shown(sent.owner) .. ' ' .. shown(sent.configurationActivity) .. ' ' ..\n" +
                    "    shown(asked.owner) .. ' ' .. tostring(sent == asked) end");
            for (String method : new String[]{"'addAutomaticZenRule', 0", "'updateAutomaticZenRule', 1"}) {
                assertEquals("true com.bank.x123 - com.bank false", Scripts.run(globals, "return rule(" + method + ", " +
                        "'com.bank')").tojstring());
                assertEquals("false own.app - own.app true", Scripts.run(globals, "return rule(" + method + ", 'own.app')").tojstring());
                if (sdk >= 29)
                    assertEquals("true own.app com.bank.x123 own.app false",
                            Scripts.run(globals, "return rule(" + method + ", 'own.app', 'com.bank')").tojstring());
            }
        }
    }

    // NotificationManager.setNotificationDelegate keeps an installed app only, and the one kept before is not named
    @Test
    public void notificationDelegateOfAHiddenApp() throws Exception {
        Globals probe = load("package_probe");
        assertEquals("com.bank.x123 own.app", Scripts.run(probe, "values = { ['package_probe.suffix'] = '.x123' }\n" +
                "local names = {}\n" +
                "for index, name in ipairs({ 'com.bank', 'own.app' }) do\n" +
                "  local param = paramof({ [0] = name }, { ['own.app'] = true }, values)\n" +
                "  before(hookof('NotificationManager.setNotificationDelegate', 'setNotificationDelegate'), param)\n" +
                "  after(hookof('NotificationManager.setNotificationDelegate', 'setNotificationDelegate'), param)\n" +
                "  names[index] = param.args[0] end\n" +
                "return table.concat(names, ' ')").tojstring());
        Globals result = load("package_result");
        assertEquals("nil own.app nil", Scripts.run(result, "local names = {}\n" +
                "for index, name in ipairs({ 'com.bank', 'own.app', false }) do\n" +
                "  local param = paramof({}, { ['own.app'] = true }) param.result = name or nil\n" +
                "  after(hookof('NotificationManager.getNotificationDelegate', 'getNotificationDelegate'), param)\n" +
                "  names[index] = tostring(param.result) end\n" +
                "return table.concat(names, ' ')").tojstring());
    }

    // The calls of binder proxies with a user id, which Android answers for one which is not in use with no flags and false
    @Test
    public void proxyCallsWithHiddenUserIds() throws Exception {
        for (String method : new String[]{"getFlagsForUid", "isAppForeground"}) {
            Globals globals = load("package_probe");
            Scripts.run(globals, "function check(uid) local param = paramof({ [0] = uid }, { [10001] = true }, {})\n" +
                    "  local restricted = before(hookof('proxy', '" + method + "'), param)\n" +
                    "  after(hookof('proxy', '" + method + "'), param)\n" +
                    "  return tostring(restricted) .. ' ' .. param.args[0] end");
            assertEquals(method, "true 19999", Scripts.run(globals, "return check(10050)").tojstring());
            assertEquals(method, "false 10001", Scripts.run(globals, "return check(10001)").tojstring());
        }
    }

    // The permission of a slice for a user id: Android fails for one which is not in use, which a hidden one becomes
    @Test
    public void slicePermissionsOfHiddenUserIds() throws Exception {
        Globals globals = load("package_probe");
        String check = "function check(uid) local param = paramof({ [0] = 'content://own.app/x', [1] = 1, [2] = uid }, { [10001] = true " +
                "}, {})\n" +
                "  local restricted = before(hookof('SliceManager.checkSlicePermission', 'checkSlicePermission'), param)\n" +
                "  after(hookof('SliceManager.checkSlicePermission', 'checkSlicePermission'), param)\n" +
                "  return tostring(restricted) .. ' ' .. param.args[2] end\n";
        assertEquals("true 19999", Scripts.run(globals, check + "return check(10050)").tojstring());
        assertEquals("true 1019999", Scripts.run(globals, "return check(1010050)").tojstring()); // Of another user
        assertEquals("false 10001", Scripts.run(globals, "return check(10001)").tojstring());
        // The app which asks a slice provider of the app, which Android checks inside the app, but not without it
        Scripts.run(globals, "callingUid = 10050");
        assertEquals("true 19999", Scripts.run(globals, "return check(10050)").tojstring());
        Scripts.run(globals, "frames = arrayof(frameof('android.app.slice.SliceProvider', 'handleBindSlice'))");
        assertEquals("false 10050", Scripts.run(globals, "return check(10050)").tojstring());
        assertEquals("true 19999", Scripts.run(globals, "return check(10051)").tojstring());
        // Until Android 13 with a package too, and the user id is in the exception, which keeps the one asked for
        globals.set("genuine", CoerceJavaToLua.coerce(new ProbeException("User 19999 does not have slice permission for uri.")));
        Varargs denied = Scripts.run(globals, "local param = paramof({ [0] = 'uri', [1] = 'com.bank', [2] = 1, [3] = 10051 }, {}," +
                " { ['package_probe.suffix'] = '.x123' })\n" +
                "local hook = hookof('SliceManager.enforceSlicePermission', 'enforceSlicePermission')\n" +
                "before(hook, param)\n" +
                "local package, uid = param.args[1], param.args[3]\n" +
                "param.exception = genuine\n" +
                "after(hook, param) return package, uid, param.result:getMessage()");
        assertEquals("com.bank.x123", denied.arg(1).tojstring());
        assertEquals(19999, denied.arg(2).toint());
        assertEquals("User 10051 does not have slice permission for uri.", denied.arg(3).tojstring());
        // Also with the user id of the app itself, which Android 9 grants when the package owns the slice
        assertEquals("true com.bank.x123 10001", Scripts.run(globals, "local param = paramof({ [0] = 'uri', [1] = 'com.bank', [2] = 1," +
                " [3] = 10001 }, { [10001] = true }, { ['package_probe.suffix'] = '.x123' })\n" +
                "local restricted = before(hookof('SliceManager.enforceSlicePermission', 'enforceSlicePermission'), param)\n" +
                "return tostring(restricted) .. ' ' .. param.args[1] .. ' ' .. param.args[3]").tojstring());
    }

    // An attribution source names an app by its user id and package: hidden ones are asked as unused ones, and the object
    // of the app gets back what was there; the app which calls the app stays, which Android checks inside the app
    @Test
    public void appsOfAttributionSources() throws Exception {
        Globals globals = load("package_probe");
        Scripts.run(globals, "function stateof(uid, name, next)\n" +
                "  return { uid = uid, packageName = name, next = next and arrayof(next) or { length = 0 } } end\n" +
                "function text(state) return state.uid .. ' ' .. tostring(state.packageName) .. (state.next.length > 0 and ' > ' .. " +
                        "text(state.next[1]) or '') end\n" +
                "function ask(name, index, asked, state, result, exception)\n" +
                "  local source = { asState = function(self) return state end }\n" +
                "  local wrapped = string.find(name, '/source') ~= nil\n" +
                "  local param = paramof({ [index - 1] = asked, [index] = wrapped and source or state }, { [10001] = true, ['own.app'] = " +
                        "true },\n" +
                "    { ['package_probe.suffix'] = '.x123' })\n" +
                "  param.isInstance = function(self, object, class) return object == source and class == " +
                        "'android.content.AttributionSource' end\n" +
                "  local hook = hookof(name, 'any')\n" +
                "  local restricted = before(hook, param)\n" +
                "  local during = text(state)\n" +
                "  param.result, param.exception = result, exception\n" +
                "  local changed = after(hook, param)\n" +
                "  return tostring(restricted) .. ' | ' .. during .. ' | ' .. text(state) .. ' | ' .. tostring(changed) .. ' ' .. " +
                        "tostring(param.result)\n" +
                "end");
        assertEquals("true | 19999 com.bank.x123 | 10050 com.bank | false 2", Scripts.run(globals,
                "return ask('PermissionCheckerManager.checkPermission', 1, 'android.permission.CAMERA', stateof(10050, 'com.bank'), " +
                        "2)").tojstring());
        assertEquals("true | 10001 own.app > 19999 nil | 10001 own.app > 10050 nil | false 2", Scripts.run(globals,
                "return ask('AppOpsManager.noteProxyOpNoThrow/source', 1, 26, stateof(10001, 'own.app', stateof(10050)), 2)").tojstring());
        // The own user id with a package of another app, behind a token
        assertEquals("true | 10001 com.bank.x123 | 10001 com.bank | false 2", Scripts.run(globals,
                "return ask('AppOpsManager.startOpNoThrow/source', 2, 26, stateof(10001, 'com.bank'), 2)").tojstring());
        assertEquals("false | 10001 own.app | 10001 own.app | false 0", Scripts.run(globals,
                "return ask('AppOpsManager.checkOpNoThrow/source', 1, 26, stateof(10001, 'own.app'), 0)").tojstring());
        // Usage access of the app itself
        assertEquals("false | 10001 own.app | 10001 own.app | true 3", Scripts.run(globals,
                "return ask('AppOpsManager.checkOpNoThrow/source', 1, 43, stateof(10001, 'own.app'), 0)").tojstring());
        assertEquals("false | 10001 own.app | 10001 own.app | true 2", Scripts.run(globals, "return ask('PermissionCheckerManager." +
                "checkPermission', 1, 'android.permission.PACKAGE_USAGE_STATS', stateof(10001, 'own.app'), 0)").tojstring());
        // The app which calls the app
        assertEquals("false | 10001 own.app > 10050 com.bank | 10001 own.app > 10050 com.bank | false 0", Scripts.run(globals,
                "callingUid = 10050 return ask('PermissionCheckerManager.checkPermission', 1, 'android.permission.CAMERA'," +
                        " stateof(10001, 'own.app', stateof(10050, 'com.bank')), 0)").tojstring());
        // With the app it acts for
        assertEquals("false | 10050 com.bank > 10060 com.shop | 10050 com.bank > 10060 com.shop | false 0", Scripts.run(globals,
                "return ask('PermissionCheckerManager.checkPermission', 1, 'android.permission.CAMERA'," +
                        " stateof(10050, 'com.bank', stateof(10060, 'com.shop')), 0)").tojstring());
        // Which a speech recognizer of the app checks on its main thread
        for (String method : new String[]{"checkPermissionForPreflight", "checkPermissionForPreflightNotHardDenied",
                "checkPermissionAndStartDataDelivery", "onStartListening"})
            assertEquals(method, method.startsWith("check") ? "false | 10050 com.bank | 10050 com.bank | false 0" :
                    "true | 19999 com.bank.x123 | 10050 com.bank | false 0", Scripts.run(globals,
                    "callingUid = 10001 frames = arrayof(frameof('android.speech.RecognitionService', '" + method + "'))\n" +
                            "return ask('PermissionCheckerManager.checkPermission', 1, 'android.permission.RECORD_AUDIO'," +
                            " stateof(10050, 'com.bank'), 0)").tojstring());
    }

    // How packages and user ids run needs usage access, which reads as not granted: the exception of Android without it
    @Test
    public void runningAppsAreRefused() throws Exception {
        Globals globals = load("package_probe");
        Scripts.run(globals, "local make, bind = luajava.newInstance, luajava.bindClass\n" +
                "luajava.newInstance = function(name, ...)\n" +
                "  if name == 'java.lang.SecurityException' then return { message = ... } end\n" +
                "  return make(name, ...)\n" +
                "end\n" +
                "luajava.bindClass = function(name)\n" +
                "  if name == 'android.os.Process' then return { myPid = function(self) return 4711 end } end\n" +
                "  return bind(name)\n" +
                "end\n" +
                "function run(method, result, exception)\n" +
                "  local param, hook = paramof({ [0] = 10001 }, { [10001] = true }, {}), hookof('ActivityManager.' .. method, method)\n" +
                "  local early = before(hook, param)\n" +
                "  local r = param.result\n" +
                "  if not early then\n" +
                "    param.result, param.exception = result, exception\n" +
                "    early = after(hook, param)\n" +
                "    r = param.result\n" +
                "    return tostring(early) .. ' after ' .. (type(r) == 'table' and r.message or tostring(r))\n" +
                "  end\n" +
                "  return 'before ' .. r.message\n" +
                "end");
        String denial = "Permission Denial: %s from pid=4711, uid=10001 requires android.permission.PACKAGE_USAGE_STATS";
        for (String[] call : new String[][]{{"getPackageImportance", "getPackageProcessState"},
                {"getPackageProcessState", "getPackageProcessState"}, {"getUidImportance", "getUidProcessState"},
                {"getUidProcessState", "getUidProcessState"}, {"getUidProcessCapabilities", "getUidProcessState"}}) {
            assertEquals("true after " + String.format(denial, call[1]), Scripts.run(globals, "return run('" + call[0] + "', " +
                    "100)").tojstring());
            // Without usage access Android throws itself
            assertEquals("false after nil", Scripts.run(globals, "return run('" + call[0] + "', nil, {})").tojstring());
        }
        for (String method : new String[]{"addOnUidImportanceListener", "addOnUidImportanceListenerInternal"})
            assertEquals("before " + String.format(denial, "registerUidObserver"), Scripts.run(globals, "return run('" + method +
                    "')").tojstring());
    }

    // The arguments of the methods which do not name the app first; the keys of AccountManager are no packages
    @Test
    public void packagesAtOtherArguments() throws Exception {
        Globals globals = load("package_probe");
        String ask = "function ask(method, index, name) local args = { [index] = name }\n" +
                "  local param = paramof(args, { ['own.app'] = true }, { ['package_probe.suffix'] = '.x123' })\n" +
                "  before(hookof('any', method), param) return param.args[index] end\n";
        Scripts.run(globals, ask);
        assertEquals("com.bank.x123", Scripts.run(globals, "return ask('getPropertyAsUser', 1, 'com.bank')").tojstring());
        assertEquals("com.bank.x123", Scripts.run(globals, "return ask('getAccountVisibility', 1, 'com.bank')").tojstring());
        assertEquals("com.bank.x123", Scripts.run(globals, "return ask('setAccountVisibility', 1, 'com.bank')").tojstring());
        assertEquals("com.bank.x123", Scripts.run(globals, "return ask('grantUriPermission', 0, 'com.bank')").tojstring());
        assertEquals("com.bank.x123", Scripts.run(globals, "return ask('getIntentSender', 1, 'com.bank')").tojstring());
        assertEquals("com.bank.x123", Scripts.run(globals, "return ask('cancelNotificationWithTag', 0, 'com.bank')").tojstring());
        assertEquals("own.app", Scripts.run(globals, "return ask('setAccountVisibility', 1, 'own.app')").tojstring());
        for (String key : new String[]{"android:accounts:key_legacy_visible", "android:accounts:key_legacy_not_visible"})
            assertEquals(key, Scripts.run(globals, "return ask('setAccountVisibility', 1, '" + key + "')").tojstring());
    }

    // The app which syncs an authority: only the app itself, like in the list of all of them
    @Test
    public void syncAdapterAppOfAnAuthority() throws Exception {
        Globals globals = load("package_resolve");
        String ask = "function ask(result) local param = paramof({ [0] = 'com.google', [1] = 'com.android.contacts', [2] = 0 }, {}, {})\n" +
                "  param.result = result\n" +
                "  local restricted = after(hookof('ContentResolver.getSyncAdapterPackageAsUser', 'getSyncAdapterPackageAsUser'), " +
                        "param)\n" +
                "  return tostring(restricted) .. ' ' .. tostring(param.result) end\n";
        assertEquals("true nil", Scripts.run(globals, ask + "return ask('com.google.android.syncadapters.contacts')").tojstring());
        assertEquals("false own.app", Scripts.run(globals, "return ask('own.app')").tojstring());
        assertEquals("false nil", Scripts.run(globals, "return ask(nil)").tojstring());
    }

    // The flags come after the type of the data in the methods of Android 16 beneath the others
    @Test
    public void flagsOfLookups() throws Exception {
        Globals globals = load("package_resolve");
        assertEquals("65536 65536 65536 0", Scripts.run(globals, "return lookupflags(paramof({ [0] = 'intent', [1] = 65536 })) .. ' ' " +
                "..\n" +
                "  lookupflags(paramof({ [0] = 'intent', [1] = 'text/plain', [2] = 65536, [3] = 0 })) .. ' ' ..\n" +
                "  lookupflags(paramof({ [0] = 'intent', [1] = nil, [2] = 65536, [3] = 0 })) .. ' ' ..\n" +
                "  lookupflags(paramof({ [0] = 'intent', [1] = 0 }))").tojstring());
    }

    // The lists of whole apps which only hidden methods of the services give keep the app itself and the package the user
    // lets it see: all package names, the apps with a launcher icon (Android 12 has a class of its own for them) and the
    // ones which ask for a permission
    @Test
    public void wholeListsOfTheServicesAreOfTheApp() throws Exception {
        String pm = "android.content.pm.IPackageManager$Stub$Proxy";
        Varargs result = Scripts.run(load("generic_filter_by_uid"),
                "local param = paramof({}, { ['com.system'] = true })\n" +
                        "param.result = listof({ 'com.system', 'own.app', 'com.hidden' })\n" +
                        "local hook = hookof('IPackageManager.getAllPackages', 'getAllPackages', '" + pm + "')\n" +
                        "local restricted, again = after(hook, param), after(hook, param)\n" +
                        "return restricted, table.concat(param.result.items, ' '), again");
        assertTrue(result.arg(1).toboolean());
        assertEquals("own.app", result.arg(2).tojstring());
        assertFalse(result.arg(3).toboolean());

        for (int sdk : new int[]{30, 31}) {
            result = Scripts.run(load("generic_filter_by_uid"),
                    "local bind = luajava.bindClass\n" +
                            "luajava.bindClass = function(name)\n" +
                            "  if name == 'android.os.Build$VERSION' then return { SDK_INT = " + sdk + " } end\n" +
                            "  return bind(name) end\n" +
                            "local function app(uid)\n" +
                            "  local info = { applicationInfo = { uid = uid, system = uid == 10050 } }\n" +
                            "  if " + sdk + " >= 31 then return { uid = uid, getActivityInfo = function() return info end } end\n" +
                            "  return { uid = uid, activityInfo = info } end\n" +
                            "local list = listof({ app(10050), app(10001), app(10060) })\n" +
                            "local param = paramof({}, {})\n" +
                            "param.result = { getList = function(self) return list end }\n" +
                            "local hook = hookof('ILauncherApps.getLauncherActivities', 'getLauncherActivities',\n" +
                            "  'android.content.pm.ILauncherApps$Stub$Proxy')\n" +
                            "return after(hook, param), #list.items, list.items[1].uid, after(hook, param)");
            assertTrue("" + sdk, result.arg(1).toboolean());
            assertEquals("" + sdk, 1, result.arg(2).toint());
            assertEquals("" + sdk, 10001, result.arg(3).toint());
            assertFalse("" + sdk, result.arg(4).toboolean());
        }

        result = Scripts.run(load("package_resolve"),
                "local hook = hookof('IPackageManager.getAppOpPermissionPackages', 'getAppOpPermissionPackages', '" + pm + "')\n" +
                        "local param = paramof({ [0] = 'android.permission.SYSTEM_ALERT_WINDOW' }, { ['com.system'] = true })\n" +
                        "param.result = arrayof('com.system', 'own.app', 'com.hidden')\n" +
                        "return after(hook, param), param.result.length, param.result[1], after(hook, param)");
        assertTrue(result.arg(1).toboolean());
        assertEquals(1, result.arg(2).toint());
        assertEquals("own.app", result.arg(3).tojstring());
        assertFalse(result.arg(4).toboolean());
    }

    // The test runners of a user from Android 14, and the packages of a user id by the service of permissions
    @Test
    public void hiddenTwinsOfTheListsAreFiltered() throws Exception {
        for (String version : new String[]{"", ".37"}) {
            Varargs result = Scripts.run(load("generic_filter_by_uid"),
                    "local list = listof({ { packageName = 'com.test', targetPackage = 'com.hidden' },\n" +
                            "  { packageName = 'own.app', targetPackage = 'own.app' } })\n" +
                            "local param = paramof({}, { ['own.app'] = true, ['com.test'] = true })\n" +
                            "param.result = { getList = function(self) return list end }\n" +
                            "return after(hookof('IPackageManager.queryInstrumentationAsUser" + version + "',\n" +
                            "  'queryInstrumentationAsUser', 'proxy'), param), #list.items, list.items[1].packageName");
            assertTrue(version, result.arg(1).toboolean());
            assertEquals(version, 1, result.arg(2).toint());
            assertEquals(version, "own.app", result.arg(3).tojstring());
        }
        Varargs result = Scripts.run(load("package_resolve"),
                "local hook = hookof('IPermissionController.getPackagesForUid', 'getPackagesForUid',\n" +
                        "  'android.os.IPermissionController$Stub$Proxy')\n" +
                        "local hidden = paramof({ [0] = 10060 }, { [10001] = true })\n" +
                        "hidden.result = arrayof('com.hidden')\n" +
                        "local own = paramof({ [0] = 10001 }, { [10001] = true })\n" +
                        "own.result = arrayof('own.app')\n" +
                        "return after(hook, hidden), hidden.result == nil, after(hook, own)");
        assertTrue(result.arg(1).toboolean());
        assertTrue(result.arg(2).toboolean());
        assertFalse(result.arg(3).toboolean());
    }
}
