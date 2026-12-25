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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

// The script of received intents (assets/intent_createfromparcel.lua), like broadcasts, with Lua stand-ins
// for the intent and its extras, like LocationScriptTest; arrays are stand-ins, because their types are of
// java.lang (String, Integer.TYPE), which luajava cannot read on a desktop JVM, and the tests read them back as tables
public class IntentScriptTest {
    private static final String STUBS = String.join("\n",
            "function hookof(name)",
            "  return { getName = function(self) return name end }",
            "end",
            // The values scripts keep per scope, like XParam.putValue, which a test can share with another script
            "context = { getContentResolver = function(self) return 'resolver' end }",
            "store = {}",
            // The packages which stay visible besides the app itself;
            // the result is the intent, or another value, which setResult replaces
            "function paramof(intent, visible, settings)",
            "  return { getResult = function(self) return intent end,",
            "    setResult = function(self, value) self.replaced = { value = value } end,",
            "    getApplicationContext = function(self) return context end,",
            "    putValue = function(self, name, value, scope) store[scope] = store[scope] or {} store[scope][name] = value end,",
            "    getValue = function(self, name, scope) return store[scope] and store[scope][name] end,",
            "    getPackageName = function(self) return 'com.example.app' end,",
            "    getUid = function(self) return 10001 end,",
            "    isPackageVisible = function(self, name)",
            "      return name == 'com.example.app' or (visible ~= nil and visible[name] == true) end,",
            "    getSetting = function(self, name) return settings and settings[name] end,",
            // XParam.isAllowedPackage, of names of the setting packages.visible
            "    isAllowedPackage = function(self, name) local value = settings and settings['packages.visible']",
            "      return value ~= nil and string.find(',' .. value .. ',', ',' .. name .. ',', 1, true) ~= nil end,",
            // XParam.unhooked, and XParam.uuidOf with an offset of the sequence of the battery of 0xc for the key, which
            // would be far larger if more than its first digit were read
            "    unhooked = function(self, fn) unhooked = true local value = fn() unhooked = false return value end,",
            "    uuidOf = function(self, seed) assert(seed == 'battery.seq/key', seed)",
            "      return 'c1f4c0de-0000-4000-8000-000000000000' end }",
            "end",
            // An intent with a copy of its extras, like Intent.getExtras, and the package of its data
            "function intentof(action, extras, package)",
            "  local intent = { action = action, extras = extras }",
            "  if package ~= nil then",
            "    intent.data = { getScheme = function(self) return 'package' end,",
            "      getSchemeSpecificPart = function(self) return package end }",
            "  end",
            "  function intent:getAction() return self.action end",
            "  function intent:getData() return self.data end",
            "  function intent:setData(uri) self.data = uri end",
            "  function intent:putExtra(name, value) self.extras[name] = value end",
            "  function intent:getStringExtra(name) return self.extras[name] end",
            "  function intent:replaceExtras(bundle) self.extras = bundle.values end",
            "  function intent:getExtras()",
            "    if self.extras == nil then return nil end",
            "    local bundle = { values = {} }",
            "    for key, value in pairs(self.extras) do bundle.values[key] = value end",
            "    function bundle:containsKey(key) return self.values[key] ~= nil end",
            "    function bundle:remove(key) self.values[key] = nil end",
            "    function bundle:getInt(key, default) return self.values[key] or default end",
            "    function bundle:getString(key) return self.values[key] end",
            "    function bundle:getBoolean(key, default) local v = self.values[key] if v == nil then return default end return v end",
            "    bundle.getStringArray = bundle.getString",
            "    bundle.getIntArray = bundle.getString",
            "    function bundle:getParcelable(key) local v = self.values[key] if v == NULL then return nil end return v end",
            "    function bundle:put(key, value) self.values[key] = value end",
            "    bundle.putInt = bundle.put",
            "    bundle.putString = bundle.put",
            "    bundle.putBoolean = bundle.put",
            "    bundle.putStringArray = bundle.put",
            "    bundle.putIntArray = bundle.put",
            "    bundle.putByteArray = bundle.put",
            "    bundle.putParcelable = bundle.put",
            "    return bundle",
            "  end",
            "  return intent",
            "end",
            // A null value of an extra, which a table cannot hold, and the version of Android
            "NULL = {}",
            "sdk = 34",
            // The Bluetooth adapter, which a test can take away, and its devices by their address
            "adapter = { getRemoteDevice = function(self, address) return 'device ' .. address end }",
            "luajava = { bindClass = function(name)",
            "  if name == 'android.net.Uri' then return { parse = function(self, text) return text end } end",
            // The lookup of the adapter is hooked itself (see features)
            "  if name == 'android.bluetooth.BluetoothAdapter' then",
            "    return { getDefaultAdapter = function(self) assert(unhooked, 'hooked lookup') return adapter end }",
            "  end",
            "  if name == 'android.net.NetworkInfo$DetailedState' then return { CONNECTED = 'CONNECTED' } end",
            "  if name == 'android.os.Build$VERSION' then return { SDK_INT = sdk } end",
            "  if name == 'android.media.AudioManager' then return { GET_DEVICES_ALL = 3 } end",
            "  if name == 'android.media.AudioDeviceInfo' then",
            "    return { TYPE_WIRED_HEADSET = 3, TYPE_WIRED_HEADPHONES = 4, TYPE_USB_HEADSET = 22 }",
            "  end",
            "  if name == 'java.lang.reflect.Array' then",
            "    return { newInstance = function(self, type, length) return { type = type, length = length } end }",
            "  end",
            "  if name == 'java.lang.Integer' then return { TYPE = 'int' } end",
            "  if name == 'java.lang.Byte' then return { TYPE = 'byte' } end",
            // The texts of Android without service and the levels of a low battery of Android 14, by their names
            // in the resources of the system, and the level of battery saver the user set, none (0) by default, -1 for
            // a setting the app cannot read, like an instant app
            "  if name == 'android.content.res.Resources' then",
            "    local ids = { lockscreen_carrier_default = 1, emergency_calls_only = 2, config_lowBatteryWarningLevel = 3,",
            "      config_criticalBatteryWarningLevel = 4, config_lowBatteryCloseWarningBump = 5 }",
            "    local values = { 'No service', 'Emergency calls only', 20, 10, 5 }",
            "    return { getSystem = function(self) return {",
            "      getIdentifier = function(self, name, type, package) return package == 'android' and ids[name] or 0 end,",
            "      getInteger = function(self, id) assert(id > 2) return values[id] end,",
            "      getString = function(self, id) return values[id] end } end }",
            "  end",
            "  if name == 'android.provider.Settings$Global' then",
            "    return { getInt = function(self, resolver, name, default)",
            "      assert(resolver == 'resolver' and name == 'low_power_trigger_level')",
            "      if TRIGGER == -1 then error('java.lang.SecurityException') end",
            "      return TRIGGER or default end }",
            "  end",
            "  return { name = name }",
            "end }");

    private Globals globals;

    @Before
    public void load() throws Exception {
        globals = Scripts.load("intent_createfromparcel", STUBS);
    }

    private Varargs run(String lua) {
        return Scripts.run(globals, lua);
    }

    // The changed components of a hidden app are the package of the app itself, like when all of it changed
    @Test
    public void changedPackageIsOwnPackage() {
        Varargs result = run(
                "local intent = intentof('android.intent.action.PACKAGE_CHANGED', {\n" +
                        "  ['android.intent.extra.UID'] = 10060,\n" +
                        "  ['android.intent.extra.changed_component_name'] = 'com.example.bank',\n" +
                        "  ['android.intent.extra.changed_component_name_list'] = { length = 1, 'com.example.bank' } },\n" +
                        "  'com.example.bank')\n" +
                        "local restricted = after(hookof('Intent.createFromParcel/package'), paramof(intent))\n" +
                        "local list = intent.extras['android.intent.extra.changed_component_name_list']\n" +
                        "return restricted, intent.data, intent.extras['android.intent.extra.UID'],\n" +
                        "  intent.extras['android.intent.extra.changed_component_name'], list.length, list[1]");
        assertTrue(result.arg(1).toboolean());
        assertEquals("package:com.example.app", result.arg(2).tojstring());
        assertEquals(10001, result.arg(3).toint());
        assertEquals("com.example.app", result.arg(4).tojstring());
        assertEquals(1, result.arg(5).toint());
        assertEquals("com.example.app", result.arg(6).tojstring());
    }

    // Broadcasts about the app itself, like about components it changed, stay; about system apps they keep their data,
    // where they still arrive (see hiddenPackageBroadcastsAreNotDelivered)
    @Test
    public void visiblePackagesStay() {
        Varargs own = run(
                "local intent = intentof('android.intent.action.PACKAGE_CHANGED', {\n" +
                        "  ['android.intent.extra.UID'] = 10001,\n" +
                        "  ['android.intent.extra.changed_component_name'] = 'com.example.app.Alias',\n" +
                        "  ['android.intent.extra.changed_component_name_list'] = { length = 1, 'com.example.app.Alias' } },\n" +
                        "  'com.example.app')\n" +
                        "local data = intent.data\n" +
                        "local restricted = after(hookof('Intent.createFromParcel/package'), paramof(intent))\n" +
                        "local list = intent.extras['android.intent.extra.changed_component_name_list']\n" +
                        "return restricted, intent.data == data, intent.extras['android.intent.extra.changed_component_name'],\n" +
                        "  list.length, list[1]");
        assertFalse(own.arg(1).toboolean());
        assertTrue(own.arg(2).toboolean());
        assertEquals("com.example.app.Alias", own.arg(3).tojstring());
        assertEquals(1, own.arg(4).toint());
        assertEquals("com.example.app.Alias", own.arg(5).tojstring());

        Varargs system = run(
                "local intent = intentof('android.intent.action.PACKAGE_REPLACED',\n" +
                        "  { ['android.intent.extra.UID'] = 10050 }, 'com.google.android.webview')\n" +
                        "local param = paramof(intent, { ['com.google.android.webview'] = true })\n" +
                        "return after(hookof('Intent.createFromParcel/package'), param),\n" +
                        "  intent.data:getSchemeSpecificPart(), intent.extras['android.intent.extra.UID']");
        assertTrue(system.arg(1).toboolean());
        assertEquals("com.google.android.webview", system.arg(2).tojstring());
        assertEquals(10050, system.arg(3).toint());
    }

    // Android 15 tells registered receivers which app is started after it was stopped
    @Test
    public void unstoppedPackageIsOwnPackage() {
        Varargs result = run(
                "local intent = intentof('android.intent.action.PACKAGE_UNSTOPPED', { ['android.intent.extra.UID'] = 10060 })\n" +
                        "return after(hookof('Intent.createFromParcel/package'), paramof(intent)), intent.data,\n" +
                        "  intent.extras['android.intent.extra.UID']");
        assertTrue(result.arg(1).toboolean());
        assertEquals("package:com.example.app", result.arg(2).tojstring());
        assertEquals(10001, result.arg(3).toint());
    }

    // Settings asks receivers whether a package may be restarted, by its data and its list of packages
    @Test
    public void restartQueryIsOfOwnPackage() {
        Varargs result = run(
                "local intent = intentof('android.intent.action.QUERY_PACKAGE_RESTART', {\n" +
                        "  ['android.intent.extra.PACKAGES'] = { length = 1, 'com.example.bank' },\n" +
                        "  ['android.intent.extra.UID'] = 10060 }, 'com.example.bank')\n" +
                        "local restricted = after(hookof('Intent.createFromParcel/package'), paramof(intent))\n" +
                        "local packages = intent.extras['android.intent.extra.PACKAGES']\n" +
                        "return restricted, intent.data, packages.length, packages[1], intent.extras['android.intent.extra.UID']");
        assertTrue(result.arg(1).toboolean());
        assertEquals("package:com.example.app", result.arg(2).tojstring());
        assertEquals(1, result.arg(3).toint());
        assertEquals("com.example.app", result.arg(4).tojstring());
        assertEquals(10001, result.arg(5).toint());
    }

    // A broadcast about another app, also one without extras and system apps too, is marked, so it does not reach the
    // receivers (see receiver_skip), like on a device without the app: a receiver of the manifest is finished first, a
    // registered one of an ordered broadcast after, by the PendingResult Android makes for it; so are the removal of another user id, also without its package, and a list without the app
    // itself, also of hidden packages only; broadcasts about the app itself and packages of its user id, lists with the
    // app itself are not marked
    @Test
    public void hiddenPackageBroadcastsAreNotDelivered() throws Exception {
        Varargs marks = run("removed = intentof('android.intent.action.PACKAGE_REMOVED',\n" +
                "  { ['android.intent.extra.UID'] = 10060, ['android.intent.extra.REPLACING'] = true }, 'com.example.bank')\n" +
                "cleared = intentof('android.intent.action.PACKAGE_DATA_CLEARED', nil, 'com.example.bank')\n" +
                "own = intentof('android.intent.action.PACKAGE_CHANGED', { ['android.intent.extra.UID'] = 10001 }, 'com.example.app')\n" +
                "sibling = intentof('android.intent.action.PACKAGE_REPLACED', { ['android.intent.extra.UID'] = 10001 },\n" +
                "  'com.example.app.plugin')\n" +
                "webview = intentof('android.intent.action.PACKAGE_REPLACED', {}, 'com.google.android.webview')\n" +
                "suspended = intentof('android.intent.action.PACKAGES_SUSPENDED',\n" +
                "  { ['android.intent.extra.changed_package_list'] = { length = 1, 'com.example.bank' } })\n" +
                "focus = intentof('android.intent.action.PACKAGES_SUSPENDED',\n" +
                "  { ['android.intent.extra.changed_package_list'] = { length = 1, 'com.google.android.youtube' } })\n" +
                "mine = intentof('android.intent.action.PACKAGES_UNSUSPENDED',\n" +
                "  { ['android.intent.extra.changed_package_list'] = { length = 2, 'com.example.app', 'com.example.bank' } })\n" +
                "uninstalled = intentof('android.intent.action.UID_REMOVED', { ['android.intent.extra.UID'] = 10060 })\n" +
                "hook = hookof('Intent.createFromParcel/package')\n" +
                "after(hook, paramof(removed))\n" +
                "after(hook, paramof(cleared))\n" +
                "after(hook, paramof(own))\n" +
                "after(hook, paramof(sibling))\n" +
                "after(hook, paramof(webview, { ['com.google.android.webview'] = true }))\n" +
                "after(hook, paramof(suspended))\n" +
                "after(hook, paramof(mine))\n" +
                "return store[removed]['package.hidden'], store[cleared]['package.hidden'], removed.data, cleared.data,\n" +
                "  store[own] == nil and store[sibling] == nil and store[mine] == nil,\n" +
                "  store[webview]['package.hidden'], webview.data:getSchemeSpecificPart(), store[suspended]['package.hidden'],\n" +
                "  after(hook, paramof(focus, { ['com.google.android.youtube'] = true })), store[focus]['package.hidden'],\n" +
                "  focus.extras['android.intent.extra.changed_package_list'].length, after(hook, paramof(uninstalled)),\n" +
                "  store[uninstalled]['package.hidden']");
        assertTrue(marks.arg(1).toboolean());
        assertTrue(marks.arg(2).toboolean());
        assertEquals("package:com.example.app", marks.arg(3).tojstring());
        assertEquals("package:com.example.app", marks.arg(4).tojstring());
        assertTrue(marks.arg(5).toboolean());
        assertTrue(marks.arg(6).toboolean());
        assertEquals("com.google.android.webview", marks.arg(7).tojstring());
        assertTrue(marks.arg(8).toboolean());
        assertTrue(marks.arg(9).toboolean());
        assertTrue(marks.arg(10).toboolean());
        assertEquals(1, marks.arg(11).toint());
        assertTrue(marks.arg(12).toboolean());
        assertTrue(marks.arg(13).toboolean());
        // The removal of the user id of the app itself is not marked; the uninstall of the updates of a system app, whose
        // user id stays, is marked like its PACKAGE_REMOVED, without its package
        assertTrue(run("local own = intentof('android.intent.action.UID_REMOVED', { ['android.intent.extra.UID'] = 10001 })\n" +
                "return not after(hook, paramof(own)) and store[own] == nil").arg1().toboolean());
        Varargs update = run("local update = intentof('android.intent.action.UID_REMOVED', { ['android.intent.extra.UID'] = 10050,\n" +
                "  ['android.intent.extra.REPLACING'] = true, ['android.intent.extra.PACKAGE_NAME'] = 'com.google.android.gms' })\n" +
                "return after(hook, paramof(update, { ['com.google.android.gms'] = true })), store[update]['package.hidden'],\n" +
                "  update.extras['android.intent.extra.PACKAGE_NAME'] == nil");
        assertTrue(update.arg(1).toboolean());
        assertTrue(update.arg(2).toboolean());
        assertTrue(update.arg(3).toboolean());
        String receive = "dispatchof('ReceiverDispatcher.performReceive/package', 'performReceive', 7), ";
        String sender = "dispatchof('ReceiverDispatcher.performReceive.sender/package', 'performReceive', 10), ";
        deliver(skipper("removed", "cleared", "own", "webview", "suspended", "uninstalled", "mine"), new String[][]{
                {"dispatchof('ActivityThread.handleReceiver/package', 'handleReceiver', 1), { [0] = dataof(cleared) }",
                        "true", "finish,skip"},
                {"dispatchof('ActivityThread.handleReceiver/package', 'handleReceiver', 1), { [0] = dataof(own) }",
                        "false", ""},
                {receive + "{ [0] = removed, [4] = false, [5] = false }", "true", "skip"},
                {receive + "{ [0] = removed, [1] = 0, [4] = true, [5] = false, [6] = 0 }", "true", "skip,args.finish"},
                {receive + "{ [0] = webview, [4] = false, [5] = false }", "true", "skip"},
                {receive + "{ [0] = suspended, [4] = false, [5] = false }", "true", "skip"},
                {receive + "{ [0] = mine, [4] = false, [5] = false }", "false", ""},
                {sender + "{ [0] = uninstalled, [4] = false, [5] = false, [6] = true }", "true", "skip"},
                {sender + "{ [0] = removed, [4] = false, [5] = false, [6] = true }", "true", "skip"},
                {sender + "{ [0] = removed, [4] = false, [5] = false, [6] = false }", "false", ""},
                {sender + "{ [0] = own, [4] = false, [5] = false, [6] = true }", "false", ""},
                {"dispatchof('ReceiverDispatcher.performReceive/network', 'performReceive', 7), " +
                        "{ [0] = removed, [4] = false, [5] = false }", "false", ""},
        });
    }

    // A package the user lets the app see (packages.visible) is like the app's own: its broadcasts arrive as they are
    @Test
    public void allowedPackageBroadcastsAreDelivered() throws Exception {
        Varargs result = run("added = intentof('android.intent.action.PACKAGE_ADDED', {}, 'com.example.module')\n" +
                "other = intentof('android.intent.action.PACKAGE_ADDED', {}, 'com.example.bank')\n" +
                "hook = hookof('Intent.createFromParcel/package')\n" +
                "local settings = { ['packages.visible'] = 'com.example.module' }\n" +
                "after(hook, paramof(added, nil, settings))\n" +
                "after(hook, paramof(other, nil, settings))\n" +
                "return store[added] == nil, added.data:getSchemeSpecificPart(), store[other]['package.hidden']");
        assertTrue("Not marked", result.arg1().toboolean());
        assertEquals("com.example.module", result.arg(2).tojstring());
        assertTrue("Other package marked", result.arg(3).toboolean());
    }

    @Test
    public void suspendedPackagesWithoutUids() {
        Varargs result = run(
                "local intent = intentof('android.intent.action.PACKAGES_SUSPENDED', {\n" +
                        "  ['android.intent.extra.changed_package_list'] = { length = 1, 'com.example.bank' },\n" +
                        "  ['android.intent.extra.changed_uid_list'] = { length = 1, 10060 } })\n" +
                        "local restricted = after(hookof('Intent.createFromParcel/package'), paramof(intent))\n" +
                        "local uids = intent.extras['android.intent.extra.changed_uid_list']\n" +
                        "return restricted, intent.extras['android.intent.extra.changed_package_list'].length,\n" +
                        "  uids.length, uids.type");
        assertTrue(result.arg(1).toboolean());
        assertEquals(0, result.arg(2).toint());
        assertEquals(0, result.arg(3).toint());
        assertEquals("int", result.arg(4).tojstring());
    }

    // The visible packages of a list stay with their user ids, like the app itself
    @Test
    public void suspendedPackagesKeepVisibleOnes() {
        Varargs result = run(
                "local intent = intentof('android.intent.action.PACKAGES_SUSPENDED', {\n" +
                        "  ['android.intent.extra.changed_package_list'] = { length = 2, 'com.example.app', 'com.example.bank' },\n" +
                        "  ['android.intent.extra.changed_uid_list'] = { length = 2, 10001, 10060 } })\n" +
                        "local restricted = after(hookof('Intent.createFromParcel/package'), paramof(intent))\n" +
                        "local packages = intent.extras['android.intent.extra.changed_package_list']\n" +
                        "local uids = intent.extras['android.intent.extra.changed_uid_list']\n" +
                        "return restricted, packages.length, packages[1], uids.length, uids[1]");
        assertTrue(result.arg(1).toboolean());
        assertEquals(1, result.arg(2).toint());
        assertEquals("com.example.app", result.arg(3).tojstring());
        assertEquals(1, result.arg(4).toint());
        assertEquals(10001, result.arg(5).toint());
        // Only visible packages: nothing changes
        Varargs same = run(
                "local intent = intentof('android.intent.action.PACKAGES_UNSUSPENDED', {\n" +
                        "  ['android.intent.extra.changed_package_list'] = { length = 1, 'com.example.app' } })\n" +
                        "return after(hookof('Intent.createFromParcel/package'), paramof(intent))");
        assertFalse(same.arg(1).toboolean());
    }

    // With USB debugging off the USB state has the function mtp for charging only
    @Test
    public void usbStateWithoutDebugging() {
        Varargs charging = run(
                "local intent = intentof('android.hardware.usb.action.USB_STATE', { connected = true, adb = true })\n" +
                        "return after(hookof('Intent.createFromParcel/debugging'), paramof(intent)),\n" +
                        "  intent.extras.adb, intent.extras.mtp, intent.extras.connected");
        assertTrue(charging.arg(1).toboolean());
        assertTrue(charging.arg(2).isnil());
        assertTrue(charging.arg(3).toboolean());
        assertTrue(charging.arg(4).toboolean());

        Varargs ptp = run(
                "local intent = intentof('android.hardware.usb.action.USB_STATE', { ptp = true, adb = true })\n" +
                        "after(hookof('Intent.createFromParcel/debugging'), paramof(intent))\n" +
                        "return intent.extras.adb, intent.extras.mtp, intent.extras.ptp");
        assertTrue(ptp.arg(1).isnil());
        assertTrue(ptp.arg(2).isnil());
        assertTrue(ptp.arg(3).toboolean());

        Varargs off = run(
                "local intent = intentof('android.hardware.usb.action.USB_STATE', { mtp = true })\n" +
                        "return after(hookof('Intent.createFromParcel/debugging'), paramof(intent))");
        assertFalse(off.arg(1).toboolean());

        // The variant of the battery does not apply
        Varargs battery = run(
                "local intent = intentof('android.hardware.usb.action.USB_STATE', { adb = true })\n" +
                        "return after(hookof('Intent.createFromParcel/battery'), paramof(intent)), intent.extras.adb");
        assertFalse(battery.arg(1).toboolean());
        assertTrue(battery.arg(2).toboolean());
    }

    // Broadcasts of Bluetooth name the devices around, which the hooks of Bluetooth hide, and have a device of the address
    // Android gives for hidden ones, since Android always sends one; the broadcast of the connectivity has the network name
    // (extraInfo), and the Wi-Fi state, of which Android 9 and later send only the network info, stays
    @Test
    public void networkExtrasAreLeftOut() {
        String device = "['android.bluetooth.device.extra.DEVICE']";
        Varargs bond = run(
                "local intent = intentof('android.bluetooth.device.action.BOND_STATE_CHANGED', { " + device + " = 'AA:BB',\n" +
                        "  ['android.bluetooth.device.extra.BOND_STATE'] = 12 })\n" +
                        "return after(hookof('Intent.createFromParcel/network'), paramof(intent)),\n" +
                        "  intent.extras" + device + ", intent.extras['android.bluetooth.device.extra.BOND_STATE']");
        assertTrue(bond.arg(1).toboolean());
        assertEquals("device 02:00:00:00:00:00", bond.arg(2).tojstring());
        assertEquals(12, bond.arg(3).toint());
        Varargs found = run(
                "local intent = intentof('android.bluetooth.device.action.FOUND', { " + device + " = 'AA:BB',\n" +
                        "  ['android.bluetooth.device.extra.NAME'] = 'Headphones of Alice' })\n" +
                        "after(hookof('Intent.createFromParcel/network'), paramof(intent))\n" +
                        "return intent.extras" + device + ", intent.extras['android.bluetooth.device.extra.NAME']");
        assertEquals("device 02:00:00:00:00:00", found.arg(1).tojstring());
        assertTrue(found.arg(2).isnil());
        // The name of the device, which BluetoothAdapter.getName hides
        Varargs name = run(
                "local intent = intentof('android.bluetooth.adapter.action.LOCAL_NAME_CHANGED',\n" +
                        "  { ['android.bluetooth.adapter.extra.LOCAL_NAME'] = 'Phone of Alice' })\n" +
                        "after(hookof('Intent.createFromParcel/network'), paramof(intent))\n" +
                        "return intent.extras['android.bluetooth.adapter.extra.LOCAL_NAME']");
        assertTrue(name.arg1().isnil());
        Varargs wifi = run(
                "local state = intentof('android.net.wifi.STATE_CHANGE', { networkInfo = 'info' })\n" +
                        "local connectivity = intentof('android.net.conn.CONNECTIVITY_CHANGE', { extraInfo = 'Home', networkType = 1 })\n" +
                        "return after(hookof('Intent.createFromParcel/network'), paramof(state)), state.extras.bssid,\n" +
                        "  state.extras.networkInfo, after(hookof('Intent.createFromParcel/network'), paramof(connectivity)),\n" +
                        "  connectivity.extras.extraInfo, connectivity.extras.networkType");
        assertFalse(wifi.arg(1).toboolean());
        assertEquals("info", wifi.arg(3).tojstring());
        assertTrue(wifi.arg(4).toboolean());
        assertTrue(wifi.arg(5).isnil());
        assertEquals(1, wifi.arg(6).toint());
        // The access point of the mobile data, which names the operator
        Varargs data = run(
                "local data = intentof('android.intent.action.ANY_DATA_STATE', { apn = 'epc.tmobile.com', apnType = 'default',\n" +
                        "  state = 'CONNECTED' })\n" +
                        "return after(hookof('Intent.createFromParcel/network'), paramof(data)), data.extras.apn,\n" +
                        "  data.extras.apnType, data.extras.state");
        assertTrue(data.arg(1).toboolean());
        assertTrue(data.arg(2).isnil());
        assertEquals("default", data.arg(3).tojstring());
        assertEquals("CONNECTED", data.arg(4).tojstring());
        // The saved network that changed, like the broadcast of Android when several networks changed
        Varargs saved = run(
                "local changed = intentof('android.net.wifi.CONFIGURED_NETWORKS_CHANGE', { wifiConfiguration = 'Home',\n" +
                        "  multipleChanges = false, changeReason = 2 })\n" +
                        "return after(hookof('Intent.createFromParcel/network'), paramof(changed)), changed.extras.wifiConfiguration,\n" +
                        "  changed.extras.multipleChanges, changed.extras.changeReason");
        assertTrue(saved.arg(1).toboolean());
        assertTrue(saved.arg(2).isnil());
        assertTrue(saved.arg(3).toboolean());
        assertEquals(2, saved.arg(4).toint());
        // Nothing to leave out, and other variants
        assertFalse(run("return after(hookof('Intent.createFromParcel/network'),\n" +
                "  paramof(intentof('android.bluetooth.adapter.action.STATE_CHANGED', { ['android.bluetooth.adapter.extra.STATE'] = 12 })))")
                .arg1().toboolean());
        assertFalse(run("return after(hookof('Intent.createFromParcel/battery'),\n" +
                "  paramof(intentof('android.bluetooth.device.action.FOUND', { " + device + " = 'AA:BB' })))").arg1().toboolean());
    }

    // receiver_skip with stand-ins of the dispatch of each kind, which reads the marks of this script (store) and the
    // named globals of it
    private Globals skipper(String... names) throws Exception {
        Globals skip = Scripts.load("receiver_skip", "realjava = luajava\n" + STUBS + "\n" + String.join("\n",
                "calls = {}",
                "function dispatchof(name, method, count)",
                "  return { getName = function(self) return name end, getMethodName = function(self) return method end,",
                "    getParameterTypes = function(self) return { length = count } end }",
                "end",
                // The dispatcher of registered receivers, whose Args count when they finish (see finished)
                // Reflection on it with the real luajava, the rest with the stand-ins
                "local stub = luajava.bindClass",
                "luajava = { bindClass = function(name)",
                "  if name == 'java.lang.Class' or name == 'java.lang.Object' or name == 'java.lang.reflect.Array' or",
                "      name == 'android.app.LoadedApk$ReceiverDispatcher$Args' then return realjava.bindClass(name) end",
                "  return stub(name) end, newInstance = realjava.newInstance }",
                "DISPATCHER = realjava.newInstance('android.app.LoadedApk$ReceiverDispatcher')",
                "function callof(args)",
                "  return { getArgument = function(self, index) return args[index] end,",
                "    getThis = function(self) return DISPATCHER end,",
                "    getValue = function(self, name, scope) return store[scope] and store[scope][name] end,",
                "    setResult = function(self, value) calls[#calls + 1] = 'skip' end }",
                "end",
                "function dataof(intent)",
                "  return { intent = intent, finish = function(self) calls[#calls + 1] = 'finish' end }",
                "end",
                "function deliver(hook, args)",
                "  calls = {}",
                "  local before_ = DISPATCHER.finished",
                "  local skipped = before(hook, callof(args))",
                "  if DISPATCHER.finished > before_ then calls[#calls + 1] = 'args.finish' end",
                "  return skipped, table.concat(calls, ',')",
                "end"));
        skip.set("store", globals.get("store"));
        for (String name : names)
            skip.set(name, globals.get(name));
        return skip;
    }

    // Each case is the hook and the arguments of a dispatch, whether it is left out and what it did
    private static void deliver(Globals skip, String[][] cases) {
        for (String[] test : cases) {
            Varargs result = Scripts.run(skip, "return deliver(" + test[0] + ")");
            assertEquals(test[0], Boolean.parseBoolean(test[1]), result.arg(1).toboolean());
            assertEquals(test[0], test[2], result.arg(2).tojstring());
        }
    }

    @Test
    public void registeredReceiverFinishesWithController() throws Exception {
        Globals skip = skipper();
        Scripts.run(skip, String.join("\n",
                "local bind = luajava.bindClass",
                "luajava.bindClass = function(name)",
                "  if name == 'android.app.LoadedApk$ReceiverDispatcher$Args' then",
                "    return realjava.bindClass('android.app.LoadedApk$ReceiverDispatcher$SenderArgs') end",
                "  return bind(name) end",
                "zone = intentof('android.intent.action.TIMEZONE_CHANGED', {})",
                "sender = dispatchof('ReceiverDispatcher.performReceive.sender/timezone', 'performReceive', 10)",
                "controller = dispatchof('ReceiverDispatcher.performReceive.controller/timezone', 'performReceive', 11)"));
        deliver(skip, new String[][]{
                {"sender, { [0] = zone, 0, nil, nil, false, false, false, 0, 1000, 'android' }", "true", "skip,args.finish"},
                {"controller, { [0] = zone, 0, nil, nil, true, false, true, 0, 1000, 'android', 'ordered' }", "true", "skip,args.finish"},
        });
        assertEquals("ordered", Scripts.run(skip, "return DISPATCHER.controller").arg1().tojstring());
        deliver(skip, new String[][]{
                {"controller, { [0] = zone, 0, nil, nil, false, false, false, 0, 1000, 'android', 'wait' }", "true", "skip,args.finish"},
                {"controller, { [0] = zone, 0, nil, nil, false, false, true, 0, 1000, 'android', 'assumed' }", "true", "skip"},
        });
        assertEquals("wait", Scripts.run(skip, "return DISPATCHER.controller").arg1().tojstring());
    }

    // A broadcast of Bluetooth about a device does not reach the receivers (see receiver_skip), like on a device without
    // the devices around: a receiver of the manifest is finished first, a registered one of an ordered broadcast after,
    // by the PendingResult Android makes for it; broadcasts of the adapter and the time zone
    // variant are delivered, also without a Bluetooth adapter the device is left out
    @Test
    public void bluetoothDeviceBroadcastsAreNotDelivered() throws Exception {
        run("connected = intentof('android.bluetooth.device.action.ACL_CONNECTED',\n" +
                "  { ['android.bluetooth.device.extra.DEVICE'] = 'AA:BB', ['android.bluetooth.device.extra.TRANSPORT'] = 2 })\n" +
                "adapterstate = intentof('android.bluetooth.adapter.action.STATE_CHANGED',\n" +
                "  { ['android.bluetooth.adapter.extra.STATE'] = 12 })\n" +
                "after(hookof('Intent.createFromParcel/network'), paramof(connected))\n" +
                "after(hookof('Intent.createFromParcel/network'), paramof(adapterstate))");
        assertEquals(2, run("return connected.extras['android.bluetooth.device.extra.TRANSPORT']").arg1().toint());
        deliver(skipper("connected", "adapterstate"), new String[][]{
                {"dispatchof('ActivityThread.handleReceiver/network', 'handleReceiver', 1), { [0] = dataof(connected) }",
                        "true", "finish,skip"},
                {"dispatchof('ActivityThread.handleReceiver/network', 'handleReceiver', 1), { [0] = dataof(adapterstate) }",
                        "false", ""},
                {"dispatchof('ActivityThread.handleReceiver/timezone', 'handleReceiver', 1), { [0] = dataof(connected) }",
                        "false", ""},
                {"dispatchof('ReceiverDispatcher.performReceive/network', 'performReceive', 7), " +
                        "{ [0] = connected, [4] = false, [5] = false }", "true", "skip"},
                {"dispatchof('ReceiverDispatcher.performReceive/network', 'performReceive', 7), " +
                        "{ [0] = connected, [1] = 0, [4] = true, [5] = false, [6] = 0 }", "true", "skip,args.finish"},
                {"dispatchof('ReceiverDispatcher.performReceive.sender/network', 'performReceive', 10), " +
                        "{ [0] = connected, [4] = false, [6] = true }", "true", "skip"},
                {"dispatchof('ReceiverDispatcher.performReceive.sender/network', 'performReceive', 10), " +
                        "{ [0] = connected, [4] = false, [6] = false }", "false", ""},
                {"dispatchof('ReceiverDispatcher.performReceive.sender/network', 'performReceive', 10), " +
                        "{ [0] = adapterstate, [4] = false, [6] = true }", "false", ""},
        });
        Varargs none = run("adapter = nil\n" +
                "local intent = intentof('android.bluetooth.device.action.ACL_CONNECTED',\n" +
                "  { ['android.bluetooth.device.extra.DEVICE'] = 'AA:BB' })\n" +
                "return after(hookof('Intent.createFromParcel/network'), paramof(intent)),\n" +
                "  intent.extras['android.bluetooth.device.extra.DEVICE'], store[intent]['bluetooth.device']");
        assertTrue(none.arg(1).toboolean());
        assertTrue(none.arg(2).isnil());
        assertTrue(none.arg(3).toboolean());
    }

    // A null device, like when the active device of a profile goes away, stays null and is not delivered either (see
    // receiver_skip), since Android sends it only after a device was active; but not the null active device which Android
    // sends also without devices when a wired headset is attached, of Headset and of A2DP up to Android 10, while the
    // audio devices have one; a lookup which fails marks it
    @Test
    public void nullBluetoothDevicesAreNotDelivered() throws Exception {
        run("speaker = { getType = function(self) return 2 end }\n" +
                "function context:getSystemService(name)\n" +
                "  if name ~= 'audio' then return nil end\n" +
                "  if audio == false then error('android.os.DeadObjectException') end\n" +
                "  return { getDevices = function(self, flags) asked = flags return audio end }\n" +
                "end\n" +
                "function wired(type) return { length = 2, speaker, { getType = function(self) return type end } } end\n" +
                "function read(profile)\n" +
                "  last = intentof('android.bluetooth.' .. profile .. '.profile.action.ACTIVE_DEVICE_CHANGED',\n" +
                "    { ['android.bluetooth.device.extra.DEVICE'] = NULL })\n" +
                "  local restricted = after(hookof('Intent.createFromParcel/network'), paramof(last))\n" +
                "  return restricted, last.extras['android.bluetooth.device.extra.DEVICE'] == NULL,\n" +
                "    store[last] ~= nil and store[last]['bluetooth.device'] == true\n" +
                "end");
        // The version, the audio devices, the profile and whether it is marked
        String[][] cases = {
                {"34", "{ length = 1, speaker }", "headset", "true"},
                {"34", "wired(3)", "a2dp", "true"},
                {"34", "wired(4)", "headset", "false"},
                {"29", "wired(22)", "a2dp", "false"},
                {"29", "{ length = 1, speaker }", "a2dp", "true"},
                {"29", "false", "headset", "true"},
        };
        for (String[] test : cases) {
            String name = String.join(" ", test);
            Varargs result = run("sdk = " + test[0] + " audio = " + test[1] + "\nreturn read('" + test[2] + "')");
            assertEquals(name, Boolean.parseBoolean(test[3]), result.arg(1).toboolean());
            assertTrue(name, result.arg(2).toboolean());
            assertEquals(name, Boolean.parseBoolean(test[3]), result.arg(3).toboolean());
        }
        // All audio devices, like ActiveDeviceManager gets them
        assertEquals(3, run("return asked").arg1().toint());
        run("sdk = 34 audio = { length = 1, speaker } read('headset')");
        deliver(skipper("last"), new String[][]{
                {"dispatchof('ReceiverDispatcher.performReceive.sender/network', 'performReceive', 10), " +
                        "{ [0] = last, [4] = false, [5] = false, [6] = true }", "true", "skip"},
        });
    }

    // The connectivity broadcast of a VPN which connects or disconnects, of the type VPN (17), which a device without a VPN
    // never sends, is the one of the network the VPN runs over connecting, the active network info the app gets, with
    // its extras by its getters; without that info only the type is the one of Wi-Fi; other networks stay
    @Test
    public void vpnConnectivityIsOfTheNetworkBelow() {
        run("wifi = { name = 'wifi', state = 'CONNECTED' }\n" +
                "function wifi:isConnected() return self.state == 'CONNECTED' end\n" +
                "function wifi:getReason() return self.reason end\n" +
                "function wifi:getExtraInfo() return self.extra end\n" +
                "function wifi:getType() return 1 end\n" +
                "function wifi:setDetailedState(state, reason, extra) self.state = state self.reason = reason self.extra = extra end\n" +
                "active = wifi\n" +
                // The info of the VPN, whose type the hooks of NetworkInfo fake while it is connected
                "connectedvpn = { name = 'vpn', getType = function(self) return 1 end }\n" +
                "disconnectedvpn = { name = 'vpn disconnected', getType = function(self) return 17 end }\n" +
                "function context:getSystemService(name)\n" +
                "  return name == 'connectivity' and { getActiveNetworkInfo = function(self)\n" +
                "    if active == false then error('java.lang.SecurityException') end return active end } or nil\n" +
                "end\n" +
                "function vpnof(extras, info)\n" +
                "  extras.networkInfo = info or connectedvpn extras.networkType = 17 extras.inetCondition = 100\n" +
                "  return intentof('android.net.conn.CONNECTIVITY_CHANGE', extras)\n" +
                "end");
        String read = "local intent = %s\n" +
                "local restricted, old, new = after(hookof('Intent.createFromParcel/vpn'), paramof(intent))\n" +
                "local e = intent.extras\n" +
                "return restricted, old, new, e.networkInfo.name, e.networkType, e.extraInfo,\n" +
                "  e.reason, e.isFailover, e.inetCondition, wifi.state, wifi.reason";
        Varargs connect = run(String.format(read, "vpnof({ extraInfo = '' })"));
        assertTrue(connect.arg(1).toboolean());
        assertEquals("17", connect.arg(2).tojstring());
        assertEquals("1", connect.arg(3).tojstring());
        assertEquals("wifi", connect.arg(4).tojstring());
        assertEquals(1, connect.arg(5).toint());
        assertTrue(connect.arg(6).isnil());
        assertEquals(100, connect.arg(9).toint());
        // The disconnect of the VPN with its reason, while the info of Wi-Fi is blocked for the app and has a reason and the
        // network name: connected without a reason, like Android broadcasts it
        Varargs disconnect = run("wifi.state = 'BLOCKED' wifi.reason = 'connected' wifi.extra = '\"Home\"'\n" +
                String.format(read, "vpnof({ extraInfo = '', reason = 'agentDisconnect', isFailover = true })"));
        assertTrue(disconnect.arg(1).toboolean());
        assertEquals("wifi", disconnect.arg(4).tojstring());
        assertEquals(1, disconnect.arg(5).toint());
        assertEquals("\"Home\"", disconnect.arg(6).tojstring());
        assertTrue(disconnect.arg(7).isnil());
        assertTrue(disconnect.arg(8).isnil());
        assertEquals("CONNECTED", disconnect.arg(10).tojstring());
        assertTrue(disconnect.arg(11).isnil());
        // Without the permission to read the active network, or without one: the type the hooks of the info of a connected
        // VPN give, while the broadcast of one which disconnected stays, since the info keeps its type then
        for (String active : new String[]{"false", "nil"}) {
            Varargs alone = run("active = " + active + "\n" + String.format(read, "vpnof({})"));
            assertTrue(active, alone.arg(1).toboolean());
            assertEquals(active, "vpn", alone.arg(4).tojstring());
            assertEquals(active, 1, alone.arg(5).toint());
            Varargs down = run("active = " + active + "\n" + String.format(read, "vpnof({ reason = 'agentDisconnect' }, disconnectedvpn)"));
            assertFalse(active, down.arg(1).toboolean());
            assertEquals(active, "vpn disconnected", down.arg(4).tojstring());
            assertEquals(active, 17, down.arg(5).toint());
            assertEquals(active, "agentDisconnect", down.arg(7).tojstring());
        }
        // A connectivity broadcast of another network
        assertFalse(run("return after(hookof('Intent.createFromParcel/vpn'),\n" +
                "  paramof(intentof('android.net.conn.CONNECTIVITY_CHANGE', { networkInfo = wifi, networkType = 1 })))")
                .arg1().toboolean());
    }

    // The connectivity broadcast of a VPN is marked, also one which stays of the type VPN, so it reaches a registered
    // receiver only as its first sticky broadcast when it registers (see receiver_skip), as the one of the network below;
    // a receiver of the manifest never gets it so; ordered ones are finished by the PendingResult Android makes for
    // them, and from Android 14 ones Android waits for whose PendingResult is not the one of Android 9 to 13 of the
    // stand-in are delivered; other networks are not marked
    @Test
    public void vpnConnectivityReachesOnlyNewReceivers() throws Exception {
        Varargs marks = run("connect = intentof('android.net.conn.CONNECTIVITY_CHANGE',\n" +
                "  { networkInfo = { getType = function(self) return 17 end }, networkType = 17 })\n" +
                "wifi = intentof('android.net.conn.CONNECTIVITY_CHANGE', { networkType = 1 })\n" +
                "local stays = after(hookof('Intent.createFromParcel/vpn'), paramof(connect))\n" +
                "after(hookof('Intent.createFromParcel/vpn'), paramof(wifi))\n" +
                "return stays, connect.extras.networkType, store[connect]['vpn.connectivity'], store[wifi] == nil");
        assertFalse(marks.arg(1).toboolean());
        assertEquals(17, marks.arg(2).toint());
        assertTrue(marks.arg(3).toboolean());
        assertTrue(marks.arg(4).toboolean());
        String receive = "dispatchof('ReceiverDispatcher.performReceive/vpn', 'performReceive', 7), ";
        String sender = "dispatchof('ReceiverDispatcher.performReceive.sender/vpn', 'performReceive', 10), ";
        deliver(skipper("connect", "wifi"), new String[][]{
                {"dispatchof('ActivityThread.handleReceiver/vpn', 'handleReceiver', 1), { [0] = dataof(connect) }",
                        "true", "finish,skip"},
                {"dispatchof('ActivityThread.handleReceiver/vpn', 'handleReceiver', 1), { [0] = dataof(wifi) }", "false", ""},
                {receive + "{ [0] = connect, [4] = false, [5] = false }", "true", "skip"},
                {receive + "{ [0] = connect, [4] = false, [5] = true }", "false", ""},
                {receive + "{ [0] = connect, [1] = 0, [4] = true, [5] = false, [6] = 0 }", "true", "skip,args.finish"},
                {receive + "{ [0] = wifi, [4] = false, [5] = false }", "false", ""},
                {sender + "{ [0] = connect, [4] = false, [5] = false, [6] = true }", "true", "skip"},
                {sender + "{ [0] = connect, [4] = false, [5] = true, [6] = true }", "false", ""},
                {sender + "{ [0] = connect, [4] = false, [5] = false, [6] = false }", "false", ""},
                {"dispatchof('ReceiverDispatcher.performReceive/network', 'performReceive', 7), " +
                        "{ [0] = connect, [4] = false, [5] = false }", "false", ""},
        });
    }

    // The number of a call in the broadcasts of the call state and of outgoing calls, like the call log
    @Test
    public void callNumbersAreLeftOut() {
        Varargs incoming = run(
                "local intent = intentof('android.intent.action.PHONE_STATE', { state = 'RINGING', incoming_number = '+3161234' })\n" +
                        "return after(hookof('Intent.createFromParcel/call_log'), paramof(intent)), intent.extras.incoming_number,\n" +
                        "  intent.extras.state");
        assertTrue(incoming.arg(1).toboolean());
        assertTrue(incoming.arg(2).isnil());
        assertEquals("RINGING", incoming.arg(3).tojstring());
        Varargs outgoing = run(
                "local intent = intentof('android.intent.action.NEW_OUTGOING_CALL', { ['android.intent.extra.PHONE_NUMBER'] = '+3161234' })\n" +
                        "return after(hookof('Intent.createFromParcel/call_log'), paramof(intent)),\n" +
                        "  intent.extras['android.intent.extra.PHONE_NUMBER']");
        assertTrue(outgoing.arg(1).toboolean());
        assertTrue(outgoing.arg(2).isnil());
        assertFalse(run("return after(hookof('Intent.createFromParcel/call_log'),\n" +
                "  paramof(intentof('android.intent.action.PHONE_STATE', { state = 'IDLE' })))").arg1().toboolean());
    }

    // The number of an outgoing call is also the result data of its broadcast (Telecom), which the app reads as none,
    // like the extra; the data the app set itself and none stay (see receiver_resultdata). An app which passes the
    // broadcast on with setResultData(getResultData()) so sets none, which cancels the call (shortcut there).
    @Test
    public void outgoingCallResultDataIsLeftOut() throws Exception {
        Globals receiver = Scripts.load("receiver_resultdata", STUBS);
        receiver.set("context", globals.get("context"));
        receiver.set("store", globals.get("store"));
        String read = "local param = paramof(%s)\n" +
                "return after(hookof('BroadcastReceiver.getResultData/call_log'), param), param.replaced ~= nil,\n" +
                "  param.replaced and param.replaced.value";
        assertFalse(Scripts.run(receiver, String.format(read, "'+3161234'")).arg1().toboolean());
        run("after(hookof('Intent.createFromParcel/call_log'), paramof(intentof('android.intent.action.NEW_OUTGOING_CALL',\n" +
                "  { ['android.intent.extra.PHONE_NUMBER'] = '+3161234' })))");
        Varargs number = Scripts.run(receiver, String.format(read, "'+3161234'"));
        assertTrue(number.arg(1).toboolean());
        assertTrue(number.arg(2).toboolean());
        assertTrue(number.arg(3).isnil());
        for (String data : new String[]{"'+3199999'", "nil"}) {
            Varargs other = Scripts.run(receiver, String.format(read, data));
            assertFalse(data, other.arg(1).toboolean());
            assertFalse(data, other.arg(2).toboolean());
        }
    }

    // The names of the carrier the status bar shows, by the extras of Android 11 and later and of 9 to 10, and the
    // strings beside the service state are those of the fake operator, like getNetworkOperatorName (see test_network);
    // empty names, the flags and the texts of Android without service stay
    @Test
    public void carrierOfBroadcastsIsFake() {
        String extra = "android.telephony.extra.";
        Varargs providers = run(
                "local intent = intentof('android.telephony.action.SERVICE_PROVIDERS_UPDATED', {\n" +
                        "  ['" + extra + "PLMN'] = 'T-Mobile', ['" + extra + "SPN'] = 'T-Mobile Wi-Fi Calling',\n" +
                        "  ['" + extra + "DATA_SPN'] = '', ['" + extra + "SHOW_PLMN'] = true })\n" +
                        "local restricted, old, new = after(hookof('Intent.createFromParcel/operator'), paramof(intent))\n" +
                        "return restricted, old, new, intent.extras['" + extra + "PLMN'], intent.extras['" + extra + "SPN'],\n" +
                        "  intent.extras['" + extra + "DATA_SPN'], intent.extras['" + extra + "SHOW_PLMN']");
        assertTrue(providers.arg(1).toboolean());
        assertEquals("T-Mobile,T-Mobile Wi-Fi Calling", providers.arg(2).tojstring());
        assertEquals("unknown,unknown", providers.arg(3).tojstring());
        assertEquals("unknown", providers.arg(4).tojstring());
        assertEquals("unknown", providers.arg(5).tojstring());
        assertEquals("", providers.arg(6).tojstring());
        assertTrue(providers.arg(7).toboolean());

        Varargs spn = run(
                "local intent = intentof('android.provider.Telephony.SPN_STRINGS_UPDATED',\n" +
                        "  { plmn = 'No service', spn = 'T-Mobile', spnData = 'T-Mobile' })\n" +
                        "return after(hookof('Intent.createFromParcel/operator'), paramof(intent)),\n" +
                        "  intent.extras.plmn, intent.extras.spn, intent.extras.spnData");
        assertTrue(spn.arg(1).toboolean());
        assertEquals("No service", spn.arg(2).tojstring());
        assertEquals("unknown", spn.arg(3).tojstring());
        assertEquals("unknown", spn.arg(4).tojstring());
        Varargs emergency = run(
                "local intent = intentof('android.provider.Telephony.SPN_STRINGS_UPDATED',\n" +
                        "  { plmn = 'Emergency calls only', spn = '' })\n" +
                        "return after(hookof('Intent.createFromParcel/operator'), paramof(intent)), intent.extras.plmn");
        assertFalse(emergency.arg(1).toboolean());
        assertEquals("Emergency calls only", emergency.arg(2).tojstring());

        Varargs state = run(
                "local intent = intentof('android.intent.action.SERVICE_STATE', { ['operator-numeric'] = '310260',\n" +
                        "  ['data-operator-numeric'] = '310260', ['operator-alpha-long'] = 'T-Mobile',\n" +
                        "  ['operator-alpha-short'] = 'TMO', ['data-operator-alpha-long'] = 'T-Mobile',\n" +
                        "  ['operator-alpha-long-raw'] = 'T-Mobile', voiceRegState = 0 })\n" +
                        "local restricted = after(hookof('Intent.createFromParcel/operator'), paramof(intent))\n" +
                        "local e = intent.extras\n" +
                        "return restricted, e['operator-numeric'], e['data-operator-numeric'], e['operator-alpha-long'],\n" +
                        "  e['operator-alpha-short'], e['data-operator-alpha-long'], e['operator-alpha-long-raw'],\n" +
                        "  e['data-operator-alpha-short'], e.voiceRegState");
        assertTrue(state.arg(1).toboolean());
        assertEquals("00101", state.arg(2).tojstring());
        assertEquals("00101", state.arg(3).tojstring());
        for (int i = 4; i <= 7; i++)
            assertEquals("unknown", state.arg(i).tojstring());
        assertTrue(state.arg(8).isnil());
        assertEquals(0, state.arg(9).toint());

        // The copy without the operator, which Android sends to apps without the location permission, and other
        // variants stay
        Varargs sanitized = run(
                "local intent = intentof('android.intent.action.SERVICE_STATE', { voiceRegState = 0 })\n" +
                        "return after(hookof('Intent.createFromParcel/operator'), paramof(intent))");
        assertFalse(sanitized.arg1().toboolean());
        Varargs other = run(
                "local intent = intentof('android.intent.action.SERVICE_STATE', { ['operator-numeric'] = '310260' })\n" +
                        "return after(hookof('Intent.createFromParcel/network'), paramof(intent)), " +
                        "intent.extras['operator-numeric']");
        assertFalse(other.arg(1).toboolean());
        assertEquals("310260", other.arg(2).tojstring());
    }

    // The battery level in steps of 10 percent of its scale, but at least 15 percent, like BatteryManager (see battery)
    @Test
    public void batteryLevelIsRounded() {
        for (int[] level : new int[][]{{57, 100, 60}, {12, 100, 15}, {3, 100, 15}, {0, 100, 15}, {114, 200, 120}, {9, 200, 30}}) {
            Varargs result = run(String.format(
                    "local intent = intentof('android.intent.action.BATTERY_CHANGED', { level = %d, scale = %d })\n" +
                            "after(hookof('Intent.createFromParcel/battery'), paramof(intent))\n" +
                            "return intent.extras.level", level[0], level[1]));
            assertEquals(level[0] + "/" + level[1], level[2], result.arg1().toint());
        }
    }

    // The fake level is on the same side as the real one of the level at which Android warns of a low battery and of
    // the one 5 higher at which it stops, so battery_low and BATTERY_LOW and BATTERY_OKAY agree with it, keeps the order
    // of the levels and stays when faked again, for the configured level (20), levels the user set for battery saver,
    // one below the critical level (10) and a setting the app cannot read; BatteryManager has the same copy
    @Test
    public void batteryLevelKeepsTheWarnings() throws Exception {
        for (int[] c : new int[][]{{0, 20}, {15, 15}, {50, 50}, {5, 10}, {-1, 20}}) {
            String[] text = run(String.format("TRIGGER = %d\n" +
                    "local levels = {}\n" +
                    "for real = 0, 100 do levels[#levels + 1] = batterylevel(paramof(nil), real, 100) end\n" +
                    "return table.concat(levels, ',')", c[0])).arg1().tojstring().split(",");
            int warning = c[1];
            int close = warning + 5;
            for (int real = 0; real <= 100; real++) {
                int fake = Integer.parseInt(text[real]);
                String at = c[0] + "/" + real + "=" + fake;
                assertEquals(at, real <= warning, fake <= warning);
                assertEquals(at, real >= close, fake >= close);
                assertEquals(at, fake, Integer.parseInt(text[fake]));
                if (real > 0)
                    assertTrue(at, fake >= Integer.parseInt(text[real - 1]));
            }
        }
        // Android 14 at 22 percent without a warning yet, and Android 9 to 13 (15) at 15 percent just after one
        assertEquals(21, run("TRIGGER = 0 return batterylevel(paramof(nil), 22, 100)").arg1().toint());
        assertEquals(15, run("TRIGGER = 15 return batterylevel(paramof(nil), 15, 100)").arg1().toint());
        assertEquals(Scripts.function("intent_createfromparcel", "batterylevel"), Scripts.function("battery", "batterylevel"));
    }

    // The voltage of a typical battery at the fake level, so it changes with it; the sequence number of the updates of
    // the battery with an offset of the app by its key, the same in BATTERY_CHANGED and in the broadcasts of the plug
    // and of a low battery, at most 15 so it stays near what Android counts soon after a boot, and the real one
    // without a key
    @Test
    public void batteryVoltageAndSequenceAreOfTheApp() {
        Varargs result = run(
                "local settings = { ['location.key'] = 'key' }\n" +
                        "local full = intentof('android.intent.action.BATTERY_CHANGED', { level = 90, scale = 100,\n" +
                        "  voltage = 4321, temperature = 287, seq = 4817 })\n" +
                        "local low = intentof('android.intent.action.BATTERY_CHANGED', { level = 20, scale = 100, voltage = 3700,\n" +
                        "  seq = 4818 })\n" +
                        "after(hookof('Intent.createFromParcel/battery'), paramof(full, nil, settings))\n" +
                        "after(hookof('Intent.createFromParcel/battery'), paramof(low, nil, settings))\n" +
                        "local warning = intentof('android.intent.action.BATTERY_LOW', { seq = 4818 })\n" +
                        "local restricted = after(hookof('Intent.createFromParcel/battery'), paramof(warning, nil, settings))\n" +
                        "local plug = intentof('android.intent.action.ACTION_POWER_CONNECTED', { seq = 4819 })\n" +
                        "local keyless = after(hookof('Intent.createFromParcel/battery'), paramof(plug))\n" +
                        "return full.extras.voltage, low.extras.voltage, full.extras.temperature, full.extras.seq,\n" +
                        "  low.extras.seq, restricted, warning.extras.seq, keyless, plug.extras.seq");
        assertEquals(4140, result.arg(1).toint());
        assertEquals(3720, result.arg(2).toint());
        assertEquals(250, result.arg(3).toint());
        assertEquals(4817 + 0xc, result.arg(4).toint());
        assertEquals(4818 + 0xc, result.arg(5).toint());
        assertTrue(result.arg(6).toboolean());
        assertEquals(4818 + 0xc, result.arg(7).toint());
        assertFalse(result.arg(8).toboolean());
        assertEquals(4819, result.arg(9).toint());
    }

    // The details of charging have neutral values instead of none, since Android always sends them; the level of the
    // capacity follows the fake level; the battery saver going on is off
    @Test
    public void batteryDetailsAreNeutral() {
        Varargs result = run(
                "local intent = intentof('android.intent.action.BATTERY_CHANGED', { level = 4, scale = 100, charge_counter = 123456,\n" +
                        "  max_charging_current = 500000, ['android.os.extra.CYCLE_COUNT'] = 321, ['android.os.extra.CHARGING_STATUS'] = 4,\n" +
                        "  ['android.os.extra.CAPACITY_LEVEL'] = 1 })\n" +
                        "after(hookof('Intent.createFromParcel/battery'), paramof(intent))\n" +
                        "local e = intent.extras\n" +
                        "local saver = intentof('android.os.action.POWER_SAVE_MODE_CHANGING', { mode = true })\n" +
                        "local restricted = after(hookof('Intent.createFromParcel/battery'), paramof(saver))\n" +
                        "return e.level, e.charge_counter, e.max_charging_current, e['android.os.extra.CYCLE_COUNT'],\n" +
                        "  e['android.os.extra.CHARGING_STATUS'], e['android.os.extra.CAPACITY_LEVEL'], restricted, saver.extras.mode");
        assertEquals(15, result.arg(1).toint());
        assertEquals(150000, result.arg(2).toint());
        assertEquals(0, result.arg(3).toint());
        assertEquals(0, result.arg(4).toint());
        assertEquals(1, result.arg(5).toint());
        assertEquals(2, result.arg(6).toint());
        assertTrue(result.arg(7).toboolean());
        assertFalse(result.arg(8).toboolean());
        // A device without policies of charging (0) keeps it
        assertEquals(0, run("local intent = intentof('android.intent.action.BATTERY_CHANGED', { level = 50, scale = 100,\n" +
                "  ['android.os.extra.CHARGING_STATUS'] = 0 })\n" +
                "after(hookof('Intent.createFromParcel/battery'), paramof(intent))\n" +
                "return intent.extras['android.os.extra.CHARGING_STATUS']").arg1().toint());
    }

    // The notification of an MMS message has the sender and the subject
    @Test
    public void wapPushIsEmpty() {
        Varargs result = run(
                "local intent = intentof('android.provider.Telephony.WAP_PUSH_RECEIVED', {\n" +
                        "  data = 'pdu', header = 'wsp', address = '+31612345678', transactionId = 1 })\n" +
                        "local restricted = after(hookof('Intent.createFromParcel/message'), paramof(intent))\n" +
                        "return restricted, intent.extras.data.length, intent.extras.data.type,\n" +
                        "  intent.extras.header.length, intent.extras.address, intent.extras.transactionId");
        assertTrue(result.arg(1).toboolean());
        assertEquals(0, result.arg(2).toint());
        assertEquals("byte", result.arg(3).tojstring());
        assertEquals(0, result.arg(4).toint());
        assertTrue(result.arg(5).isnil());
        assertEquals(1, result.arg(6).toint());
    }

    @Test
    public void dataMessageIsEmpty() {
        Varargs result = run(
                "local intent = intentof('android.intent.action.DATA_SMS_RECEIVED', { pdus = { length = 1, 'pdu' } })\n" +
                        "return after(hookof('Intent.createFromParcel/message'), paramof(intent)), intent.extras.pdus.length,\n" +
                        "  intent.extras.pdus.type.name");
        assertTrue(result.arg(1).toboolean());
        assertEquals(0, result.arg(2).toint());
        // A byte[][], like the messages Android sends, which getSerializableExtra(name, byte[][].class) finds
        assertEquals("[B", result.arg(3).tojstring());
    }

    // An alert to all phones of a cell has the cell too
    @Test
    public void alertIsEmpty() {
        Varargs result = run(
                "local intent = intentof('android.provider.Telephony.SMS_CB_RECEIVED', { message = 'alert', phone = 1 })\n" +
                        "local restricted = after(hookof('Intent.createFromParcel/message'), paramof(intent))\n" +
                        "local again = after(hookof('Intent.createFromParcel/message'), paramof(intent))\n" +
                        "return restricted, intent.extras.message, intent.extras.phone, again");
        assertTrue(result.arg(1).toboolean());
        assertTrue(result.arg(2).isnil());
        assertEquals(1, result.arg(3).toint());
        assertFalse(result.arg(4).toboolean());
    }

    // The messages for the default SMS app are like the received ones
    @Test
    public void deliveredMessagesAreEmpty() {
        Varargs sms = run(
                "local intent = intentof('android.provider.Telephony.SMS_DELIVER', { pdus = { length = 1, 'pdu' } })\n" +
                        "return after(hookof('Intent.createFromParcel/message'), paramof(intent)), intent.extras.pdus.length,\n" +
                        "  intent.extras.pdus.type.name");
        assertTrue(sms.arg(1).toboolean());
        assertEquals(0, sms.arg(2).toint());
        assertEquals("[B", sms.arg(3).tojstring());

        Varargs wap = run(
                "local intent = intentof('android.provider.Telephony.WAP_PUSH_DELIVER', { data = 'pdu', address = '+31612345678' })\n" +
                        "return after(hookof('Intent.createFromParcel/message'), paramof(intent)), intent.extras.data.length,\n" +
                        "  intent.extras.address");
        assertTrue(wap.arg(1).toboolean());
        assertEquals(0, wap.arg(2).toint());
        assertTrue(wap.arg(3).isnil());
    }

    // The broadcast of a time zone change has the fake zone, UTC without a setting
    @Test
    public void timeZoneChangeIsFake() {
        Varargs fake = run(
                "local intent = intentof('android.intent.action.TIMEZONE_CHANGED', { ['time-zone'] = 'Europe/Amsterdam' })\n" +
                        "local restricted, old, new = after(hookof('Intent.createFromParcel/timezone'),\n" +
                        "  paramof(intent, nil, { ['value.timezone'] = 'America/New_York' }))\n" +
                        "return restricted, old, new, intent.extras['time-zone']");
        assertTrue(fake.arg(1).toboolean());
        assertEquals("Europe/Amsterdam", fake.arg(2).tojstring());
        assertEquals("America/New_York", fake.arg(3).tojstring());
        assertEquals("America/New_York", fake.arg(4).tojstring());

        Varargs utc = run(
                "local intent = intentof('android.intent.action.TIMEZONE_CHANGED', { ['time-zone'] = 'Europe/Amsterdam' })\n" +
                        "after(hookof('Intent.createFromParcel/timezone'), paramof(intent))\n" +
                        "return intent.extras['time-zone']");
        assertEquals("UTC", utc.arg1().tojstring());

        // The zone of the mobile network, which Android 9 and 10 give each app that registers for it
        Varargs network = run(
                "local intent = intentof('android.intent.action.NETWORK_SET_TIMEZONE', { ['time-zone'] = 'Europe/Amsterdam' })\n" +
                        "after(hookof('Intent.createFromParcel/timezone'), paramof(intent))\n" +
                        "return intent.extras['time-zone']");
        assertEquals("UTC", network.arg1().tojstring());
    }

    // Huawei's documented activity callback action is skipped by the existing activity receiver hooks
    @Test
    public void huaweiActivityCallbacksAreNotDelivered() throws Exception {
        Globals skip = skipper();
        String action = "com.huawei.hms.location.ACTION_PROCESS_LOCATION";
        deliver(skip, new String[][]{
                {"dispatchof('ActivityThread.handleReceiver/activity', 'handleReceiver', 1), " +
                        "{ [0] = dataof(intentof('" + action + "', {})) }", "true", "finish,skip"},
                {"dispatchof('ActivityThread.handleReceiver/activity', 'handleReceiver', 1), " +
                        "{ [0] = dataof(intentof('com.example.OTHER', {})) }", "false", ""},
                {"dispatchof('ActivityThread.handleReceiver/other', 'handleReceiver', 1), " +
                        "{ [0] = dataof(intentof('" + action + "', {})) }", "false", ""},
                {"dispatchof('ReceiverDispatcher.performReceive/activity', 'performReceive', 7), " +
                        "{ [0] = intentof('" + action + "', {}), [4] = false, [5] = false }", "true", "skip"},
                {"dispatchof('ReceiverDispatcher.performReceive/activity', 'performReceive', 7), " +
                        "{ [0] = intentof('" + action + "', {}), [1] = 0, [4] = true, [5] = false, [6] = 0 }", "true", "skip,args.finish"},
                {"dispatchof('ReceiverDispatcher.performReceive.sender/activity', 'performReceive', 10), " +
                        "{ [0] = intentof('" + action + "', {}), [4] = false, [6] = true }", "true", "skip"},
                {"dispatchof('ReceiverDispatcher.performReceive.sender/activity', 'performReceive', 10), " +
                        "{ [0] = intentof('" + action + "', {}), [4] = false, [6] = false }", "false", ""},
        });
    }

    // The broadcast of a time zone change, which Android sends only when the zone changed, does not reach the receivers,
    // since the fake zone stays the same (see receiver_skip): a receiver of the manifest is finished first, a registered
    // one of an ordered broadcast after, by the PendingResult Android makes for it (LoadedApk.ReceiverDispatcher.Args, of
    // Android 9 to 13 in the stand-in, so one of Android 14 which Android does not assume delivered is delivered); other broadcasts and other variants are delivered; a change of the languages likewise, and
    // the reminders and changes of the calendar provider, but not a change of another provider, and received SMS messages
    @Test
    public void timeZoneChangeIsNotDelivered() throws Exception {
        Globals skip = Scripts.load("receiver_skip", "realjava = luajava\n" + STUBS + "\n" + String.join("\n",
                "calls = {}",
                "function dispatchof(name, method, count)",
                "  return { getName = function(self) return name end, getMethodName = function(self) return method end,",
                "    getParameterTypes = function(self) return { length = count } end }",
                "end",
                // The dispatcher of registered receivers, whose Args count when they finish (see finished)
                // Reflection on it with the real luajava, the rest with the stand-ins
                "local stub = luajava.bindClass",
                "luajava = { bindClass = function(name)",
                "  if name == 'java.lang.Class' or name == 'java.lang.Object' or name == 'java.lang.reflect.Array' or",
                "      name == 'android.app.LoadedApk$ReceiverDispatcher$Args' then return realjava.bindClass(name) end",
                "  return stub(name) end, newInstance = realjava.newInstance }",
                "DISPATCHER = realjava.newInstance('android.app.LoadedApk$ReceiverDispatcher')",
                "function callof(args)",
                "  return { getArgument = function(self, index) return args[index] end,",
                "    getThis = function(self) return DISPATCHER end,",
                "    setResult = function(self, value) calls[#calls + 1] = 'skip' end }",
                "end",
                "function dataof(action)",
                "  return { intent = intentof(action, {}), finish = function(self) calls[#calls + 1] = 'finish' end }",
                "end",
                "function deliver(hook, args)",
                "  calls = {}",
                "  local before_ = DISPATCHER.finished",
                "  local skipped = before(hook, callof(args))",
                "  if DISPATCHER.finished > before_ then calls[#calls + 1] = 'args.finish' end",
                "  return skipped, table.concat(calls, ',')",
                "end",
                "zone = 'android.intent.action.TIMEZONE_CHANGED'",
                "function calendarof(action, authority) local intent = intentof(action, {})",
                "  intent:setData({ getAuthority = function(self) return authority end }) return intent end"));
        String[][] cases = {
                {"dispatchof('ActivityThread.handleReceiver/timezone', 'handleReceiver', 1), { [0] = dataof(zone) }",
                        "true", "finish,skip"},
                {"dispatchof('ActivityThread.handleReceiver/timezone', 'handleReceiver', 1), " +
                        "{ [0] = dataof('android.intent.action.NETWORK_SET_TIMEZONE') }", "true", "finish,skip"},
                {"dispatchof('ActivityThread.handleReceiver/timezone', 'handleReceiver', 1), " +
                        "{ [0] = dataof('android.intent.action.TIME_SET') }", "false", ""},
                {"dispatchof('ActivityThread.handleReceiver/timezone', 'handleReceiver', 1), { [0] = nil }", "false", ""},
                {"dispatchof('ActivityThread.handleReceiver/battery', 'handleReceiver', 1), { [0] = dataof(zone) }",
                        "false", ""},
                {"dispatchof('ReceiverDispatcher.performReceive/timezone', 'performReceive', 7), " +
                        "{ [0] = intentof(zone, {}), [4] = false, [5] = false }", "true", "skip"},
                {"dispatchof('ReceiverDispatcher.performReceive/timezone', 'performReceive', 7), " +
                        "{ [0] = intentof(zone, {}), [1] = 0, [4] = true, [5] = false, [6] = 0 }", "true", "skip,args.finish"},
                {"dispatchof('ReceiverDispatcher.performReceive/timezone', 'performReceive', 7), " +
                        "{ [0] = intentof('android.intent.action.SCREEN_ON', {}), [4] = false }", "false", ""},
                {"dispatchof('ReceiverDispatcher.performReceive.sender/timezone', 'performReceive', 10), " +
                        "{ [0] = intentof(zone, {}), [4] = false, [6] = true }", "true", "skip"},
                {"dispatchof('ReceiverDispatcher.performReceive.sender/timezone', 'performReceive', 10), " +
                        "{ [0] = intentof(zone, {}), [4] = false, [6] = false }", "false", ""},
                {"dispatchof('ReceiverDispatcher.performReceive.sender/timezone', 'performReceive', 10), " +
                        "{ [0] = intentof(zone, {}), [4] = true, [6] = true }", "false", ""},
                // The same for a change of the languages, of which the fake ones stay the same
                {"dispatchof('ActivityThread.handleReceiver/locale', 'handleReceiver', 1), " +
                        "{ [0] = dataof('android.intent.action.LOCALE_CHANGED') }", "true", "finish,skip"},
                {"dispatchof('ReceiverDispatcher.performReceive/locale', 'performReceive', 7), " +
                        "{ [0] = intentof('android.intent.action.LOCALE_CHANGED', {}), [4] = false, [5] = false }", "true", "skip"},
                {"dispatchof('ActivityThread.handleReceiver/locale', 'handleReceiver', 1), { [0] = dataof(zone) }",
                        "false", ""},
                {"dispatchof('ActivityThread.handleReceiver/calendars', 'handleReceiver', 1), { [0] = { intent =\n" +
                        "calendarof('android.intent.action.EVENT_REMINDER', 'com.android.calendar'), finish = function(self)\n" +
                        "calls[#calls + 1] = 'finish' end } }", "true", "finish,skip"},
                {"dispatchof('ReceiverDispatcher.performReceive/calendars', 'performReceive', 7), { [0] = " +
                        "calendarof('android.intent.action.PROVIDER_CHANGED', 'com.android.calendar'), [4] = false, [5] = false }",
                        "true", "skip"},
                {"dispatchof('ReceiverDispatcher.performReceive.sender/calendars', 'performReceive', 10), { [0] = " +
                        "calendarof('android.intent.action.EVENT_REMINDER', 'com.android.calendar'), [4] = false, [6] = true }",
                        "true", "skip"},
                {"dispatchof('ReceiverDispatcher.performReceive/calendars', 'performReceive', 7), { [0] = " +
                        "calendarof('android.intent.action.PROVIDER_CHANGED', 'com.android.contacts'), [4] = false, [5] = false }",
                        "false", ""},
                {"dispatchof('ReceiverDispatcher.performReceive/calendars', 'performReceive', 7), { [0] = " +
                        "intentof('android.intent.action.PROVIDER_CHANGED', {}), [4] = false, [5] = false }", "false", ""},
                {"dispatchof('ReceiverDispatcher.performReceive/calendars', 'performReceive', 7), " +
                        "{ [0] = intentof(zone, {}), [4] = false, [5] = false }", "false", ""},
                {"dispatchof('ActivityThread.handleReceiver/message', 'handleReceiver', 1), " +
                        "{ [0] = dataof('android.provider.Telephony.SMS_RECEIVED') }", "true", "finish,skip"},
                {"dispatchof('ReceiverDispatcher.performReceive/message', 'performReceive', 7), { [0] = " +
                        "intentof('android.provider.Telephony.SMS_DELIVER', {}), [4] = false, [5] = false }", "true", "skip"},
                {"dispatchof('ReceiverDispatcher.performReceive.sender/message', 'performReceive', 10), { [0] = " +
                        "intentof('android.intent.action.DATA_SMS_RECEIVED', {}), [4] = false, [6] = true }", "true", "skip"},
                {"dispatchof('ReceiverDispatcher.performReceive/message', 'performReceive', 7), { [0] = " +
                        "intentof('android.provider.Telephony.WAP_PUSH_RECEIVED', {}), [4] = false, [5] = false }", "true", "skip"},
                {"dispatchof('ActivityThread.handleReceiver/message', 'handleReceiver', 1), " +
                        "{ [0] = dataof('android.provider.Telephony.SMS_CB_RECEIVED') }", "true", "finish,skip"},
                {"dispatchof('ReceiverDispatcher.performReceive/message', 'performReceive', 7), { [0] = " +
                        "intentof('android.provider.Telephony.SIM_FULL', {}), [4] = false, [5] = false }", "false", ""},
                {"dispatchof('ReceiverDispatcher.performReceive/battery', 'performReceive', 7), { [0] = " +
                        "intentof('android.os.action.POWER_SAVE_MODE_CHANGED', {}), [4] = false, [5] = false }", "true", "skip"},
                {"dispatchof('ReceiverDispatcher.performReceive/battery', 'performReceive', 7), { [0] = " +
                        "intentof('android.intent.action.BATTERY_CHANGED', {}), [4] = false, [5] = false }", "false", ""},
                {"dispatchof('ReceiverDispatcher.performReceive/next_alarm', 'performReceive', 7), { [0] = " +
                        "intentof('android.app.action.NEXT_ALARM_CLOCK_CHANGED', {}), [4] = false, [5] = false }", "true", "skip"},
                {"dispatchof('ActivityThread.handleReceiver/next_alarm', 'handleReceiver', 1), " +
                        "{ [0] = dataof('android.app.action.NEXT_ALARM_CLOCK_CHANGED') }", "true", "finish,skip"},
                {"dispatchof('ReceiverDispatcher.performReceive/next_alarm', 'performReceive', 7), { [0] = " +
                        "intentof('android.intent.action.BATTERY_CHANGED', {}), [4] = false, [5] = false }", "false", ""},
        };
        for (String[] test : cases) {
            Varargs result = Scripts.run(skip, "return deliver(" + test[0] + ")");
            assertEquals(test[0], Boolean.parseBoolean(test[1]), result.arg(1).toboolean());
            assertEquals(test[0], test[2], result.arg(2).tojstring());
        }
    }
}
