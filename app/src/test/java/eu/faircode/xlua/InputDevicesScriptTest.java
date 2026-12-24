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
import org.luaj.vm2.lib.OneArgFunction;

import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

// The input devices (assets/input_devices.lua) and the key maps: up to Android 13 KeyCharacterMap.load looks up
// the device of a key event with InputManager.getInputDevice, without it a keyboard types with the US layout
public class InputDevicesScriptTest {
    private static final String STUBS = String.join("\n",
            "function hookof(method)",
            "  return { getMethodName = function(self) return method end,",
            "    getClassName = function(self) return 'android.view.InputDevice' end }",
            "end",
            "function paramof(result)",
            "  return { result = result,",
            "    getResult = function(self) return self.result end,",
            "    setResult = function(self, value) self.result = value end,",
            "    unhooked = function(self, fn) return fn() end }",
            "end",
            "keyboard = { isExternal = function(self) return true end, getName = function(self) return 'keyboard' end }",
            // Frames named like class.method
            "function stackof(...)",
            "  local frames = { length = select('#', ...) }",
            "  for index, name in ipairs({ ... }) do",
            "    local class, method = string.match(name, '^(.*)%.([^.]*)$')",
            "    frames[index] = { getClassName = function(self) return class end,",
            "      getMethodName = function(self) return method end }",
            "  end",
            "  return frames",
            "end",
            "function callers() return stack end");

    private static Varargs lookup(Globals globals, String stack) {
        return Scripts.run(globals, "stack = stackof(" + stack + ")\n" +
                "local param = paramof(keyboard)\n" +
                "return after(hookof('getInputDevice'), param), param.result == keyboard");
    }

    @Test
    public void keyMapsGetExternalKeyboards() throws Exception {
        Globals globals = Scripts.load("input_devices", STUBS);
        Varargs keys = lookup(globals, "'android.hardware.input.InputManager.getInputDevice', " +
                "'android.view.KeyCharacterMap.load', 'android.view.KeyEvent.getUnicodeChar', " +
                "'android.widget.TextView.onKeyDown'");
        assertFalse("restricted for the key map", keys.arg1().toboolean());
        assertTrue(keys.arg(2).toboolean());

        // The app itself does not get it
        Varargs app = lookup(globals, "'android.hardware.input.InputManager.getInputDevice', " +
                "'com.example.app.Main.onCreate'");
        assertTrue(app.arg1().toboolean());
        assertFalse(app.arg(2).toboolean());
    }

    // The device of an event the app got stays, like on Android, where the code of the guide to game controllers,
    // event.getDevice().getMotionRange(axis, event.getSource()), would else crash on null
    @Test
    public void eventsKeepTheirDevice() throws Exception {
        Varargs event = lookup(Scripts.load("input_devices", STUBS), "'android.view.InputDevice.getDevice', " +
                "'android.view.InputEvent.getDevice', 'com.example.game.Main.onGenericMotionEvent'");
        assertFalse("restricted for an event", event.arg1().toboolean());
        assertTrue(event.arg(2).toboolean());
    }

    // A listener of the app hears nothing of external devices: not when they are added or changed, nor when they are
    // removed, when they can no longer be looked up, also those connected before the listener was registered
    @Test
    public void listenersHearNothingOfExternalDevices() throws Exception {
        Varargs result = Scripts.run(Scripts.load("input_devices", STUBS),
                "local function deviceof(external) return { isExternal = function(self) return external end } end\n" +
                        "local devices = { [1] = deviceof(false), [7] = deviceof(true), [8] = deviceof(true) }\n" +
                        "local unhooked = false\n" +
                        "luajava = { bindClass = function(name)\n" +
                        "  assert(name == 'android.view.InputDevice', name)\n" +
                        "  return { getDevice = function(self, id) assert(unhooked, 'hooked lookup') return devices[id] end,\n" +
                        "    getDeviceIds = function(self) assert(unhooked, 'hooked ids') return { length = 2, 1, 8 } end }\n" +
                        "end }\n" +
                        "local values = {}\n" +
                        "local function paramof(argument)\n" +
                        "  return { getArgument = function(self, index) return argument end,\n" +
                        "    getApplicationContext = function(self) return 'context' end,\n" +
                        "    getValue = function(self, name, scope) return values[name .. scope] end,\n" +
                        "    putValue = function(self, name, value, scope) values[name .. scope] = value end,\n" +
                        "    unhooked = function(self, fn) unhooked = true local value = fn() unhooked = false return value end,\n" +
                        "    setResult = function(self, value) self.skipped = true end }\n" +
                        "end\n" +
                        "local hooked = {}\n" +
                        "function hook(object, method, fn) assert(object == 'listener') hooked[method] = fn end\n" +
                        "local registered = before(hookof('registerInputDeviceListener'), paramof('listener'))\n" +
                        "local function call(method, id, when)\n" +
                        "  local param = paramof(id)\n" +
                        "  hooked[method](when or 'before', param)\n" +
                        "  return param.skipped == true\n" +
                        "end\n" +
                        "local added, builtin, after = call('onInputDeviceAdded', 7), call('onInputDeviceAdded', 1),\n" +
                        "  call('onInputDeviceAdded', 7, 'after')\n" +
                        "local changed = call('onInputDeviceChanged', 1)\n" +
                        "devices[7] = nil\n" +
                        "devices[8] = nil\n" +
                        "return registered, added, builtin, after, changed, call('onInputDeviceRemoved', 7),\n" +
                        "  call('onInputDeviceRemoved', 8), call('onInputDeviceRemoved', 9),\n" +
                        "  before(hookof('registerInputDeviceListener'), paramof(nil))");
        assertTrue(result.arg(1).toboolean());
        assertTrue("added", result.arg(2).toboolean());
        assertFalse("built-in", result.arg(3).toboolean());
        assertFalse("after", result.arg(4).toboolean());
        assertFalse("changed", result.arg(5).toboolean());
        assertTrue("removed after added", result.arg(6).toboolean());
        assertTrue("removed, connected before", result.arg(7).toboolean());
        assertFalse("unknown", result.arg(8).toboolean());
        assertFalse("without a listener", result.arg(9).toboolean());
    }

    // The devices of a configuration: the built-in ones of every device, a touch screen, the buttons and the virtual
    // keyboard, and more by id; a Configuration and its text of keyboard, keyboardHidden, hardKeyboardHidden, navigation
    // and navigationHidden; read(config) is what a configuration read from a parcel becomes and whether it was restricted
    private static final String CONFIGURATIONS = String.join("\n",
            Scripts.ARRAYOF,
            "function deviceof(sources, keyboardType, external, virtual)",
            "  return { getSources = function(self) return sources end,",
            "    getKeyboardType = function(self) return keyboardType end,",
            "    isExternal = function(self) return external end,",
            "    isVirtual = function(self) return virtual == true end }",
            "end",
            "devices = { [1] = deviceof(0x1002, 0), [2] = deviceof(0x101, 1), [-1] = deviceof(0x301, 2, false, true) }",
            "ids, permanent, ime, depth = arrayof(1, 2, -1), false, 'com.example/.Ime', 0",
            "luajava = { bindClass = function(name)",
            "  assert(depth > 0, 'hooked ' .. name)",
            "  if name == 'android.view.InputDevice' then",
            "    return { getDeviceIds = function(self) return ids end, getDevice = function(self, id) return devices[id] end }",
            "  elseif name == 'android.content.res.Resources' then",
            "    return { getSystem = function(self) return { getIdentifier = function(self, name, type, package)",
            "      assert(name == 'config_hasPermanentDpad' and type == 'bool' and package == 'android') return 17 end,",
            "      getBoolean = function(self, id) assert(id == 17) return permanent end } end }",
            "  end",
            "  assert(name == 'android.provider.Settings$Secure', name)",
            "  return { getString = function(self, resolver, setting)",
            "    assert(resolver == 'resolver' and setting == 'default_input_method') return ime end }",
            "end, newInstance = function(name, from)",
            "  assert(name == 'android.content.res.Configuration', name)",
            "  local copy = {}",
            "  for key, value in pairs(from) do copy[key] = value end",
            "  return copy",
            "end }",
            "function configof(keyboard, keyboardHidden, hardKeyboardHidden, navigation, navigationHidden)",
            "  return { keyboard = keyboard, keyboardHidden = keyboardHidden, hardKeyboardHidden = hardKeyboardHidden,",
            "    navigation = navigation, navigationHidden = navigationHidden }",
            "end",
            "function textof(config)",
            "  return table.concat({ config.keyboard, config.keyboardHidden, config.hardKeyboardHidden, config.navigation,",
            "    config.navigationHidden }, ' ')",
            "end",
            "function configparam(this, argument, result)",
            "  return { this = this, argument = argument, result = result,",
            "    getThis = function(self) return self.this end,",
            "    getArgument = function(self, index) assert(index == 0) return self.argument end,",
            "    setArgument = function(self, index, value) assert(index == 0) self.argument = value end,",
            "    getResult = function(self) return self.result end,",
            "    getException = function(self) return nil end,",
            "    getApplicationContext = function(self) return { getContentResolver = function(self) return 'resolver' end,",
            "      getResources = function(self) return app end } end,",
            "    unhooked = function(self, fn) depth = depth + 1 local value = fn() depth = depth - 1 return value end }",
            "end",
            "function read(config)",
            "  local restricted = after(hookof('readFromParcel'), configparam(config))",
            "  return textof(config), restricted",
            "end");

    // A phone with a keyboard with arrow keys connected has the configuration of a phone without it, the one of the
    // built-in devices (see DisplayContent.computeScreenConfiguration): no keys and no navigation, hidden (see
    // PhoneWindowManager.adjustConfigurationLw), the keys of letters too without a default input method
    @Test
    public void configurationsHaveNoExternalKeys() throws Exception {
        Globals globals = Scripts.load("input_devices", STUBS + "\n" + CONFIGURATIONS);
        String[][] cases = {
                // An external keyboard, with and without an input method
                {"devices[5] = deviceof(0x301, 2, true) ids = arrayof(1, 2, -1, 5)", "2 1 1 2 1", "1 1 2 1 2 true"},
                {"ime = nil", "2 1 1 2 1", "1 2 2 1 2 true"},
                {"ime = ''", "2 1 1 2 1", "1 2 2 1 2 true"},
                // A configuration of an activity, which overrides only some values, and a phone without external devices
                {"", "0 0 0 0 0", "0 0 0 0 0 false"},
                {"", "1 1 2 1 2", "1 1 2 1 2 false"},
                // A device which always has a d-pad, like a TV
                {"ime = 'ime' permanent = true", "2 1 1 2 1", "1 1 2 2 1 true"},
                // A built-in keyboard with arrow keys, like the one of the emulator
                {"permanent = false devices[3] = deviceof(0x301, 2, false) ids = arrayof(1, 2, -1, 3, 5)",
                        "2 1 1 2 1", "2 1 1 2 1 false"},
                // An external trackball and built-in arrow keys
                {"devices[3] = deviceof(0x201, 1, false) devices[5] = deviceof(0x10004, 0, true)",
                        "1 1 2 3 1", "1 1 2 2 1 true"},
        };
        for (String[] c : cases) {
            Varargs result = Scripts.run(globals, c[0] + "\nlocal text, restricted = read(configof(" +
                    c[1].replace(" ", ", ") + "))\nreturn text .. ' ' .. tostring(restricted)");
            assertEquals(c[0], c[2], result.arg1().tojstring());
            // The one of a display (DisplayAdjustments.getConfiguration)
            result = Scripts.run(globals, "local config = configof(" + c[1].replace(" ", ", ") + ")\n" +
                    "local restricted = after(hookof('getConfiguration'), configparam(nil, nil, config))\n" +
                    "return textof(config) .. ' ' .. tostring(restricted)");
            assertEquals(c[0], c[2], result.arg1().tojstring());
        }
    }

    // The resources get a copy of their configuration without the external devices, also those made before the hooks
    // were installed (Resources.mSystem), and so does getDeviceConfigurationInfo, with the features of the keys and the
    // navigation (INPUT_FEATURE_HARD_KEYBOARD and INPUT_FEATURE_FIVE_WAY_NAV)
    @Test
    public void resourcesAndConfigurationInfoHaveNoExternalKeys() throws Exception {
        Varargs result = Scripts.run(Scripts.load("input_devices", STUBS + "\n" + CONFIGURATIONS),
                "devices[5] = deviceof(0x301, 2, true)\n" +
                        "ids = arrayof(1, 2, -1, 5)\n" +
                        "local config = configof(2, 1, 1, 2, 1)\n" +
                        "local update = configparam(nil, config)\n" +
                        "local updated = before(hookof('updateConfigurationImpl'), update)\n" +
                        "local function resourcesof(config)\n" +
                        "  return { config = config, getConfiguration = function(self) return self.config end,\n" +
                        "    updateConfiguration = function(self, config, metrics)\n" +
                        "      assert(depth > 0 and metrics == nil) self.config = config end }\n" +
                        "end\n" +
                        "app = resourcesof(configof(2, 1, 1, 2, 1))\n" +
                        "local system = resourcesof(configof(2, 1, 1, 2, 1))\n" +
                        "local installed = after(hookof('#mSystem'), configparam(nil, nil, system))\n" +
                        "local info = { reqKeyboardType = 2, reqNavigation = 2, reqInputFeatures = 3, reqTouchScreen = 3 }\n" +
                        "local asked = after(hookof('getDeviceConfigurationInfo'), configparam(nil, nil, info))\n" +
                        "permanent = true\n" +
                        "local tv = { reqKeyboardType = 2, reqNavigation = 2, reqInputFeatures = 3, reqTouchScreen = 1 }\n" +
                        "after(hookof('getDeviceConfigurationInfo'), configparam(nil, nil, tv))\n" +
                        "devices[5] = nil\n" +
                        "ids = arrayof(1, 2, -1)\n" +
                        "local unchanged = resourcesof(configof(1, 1, 2, 1, 2))\n" +
                        "app = unchanged\n" +
                        "local none = after(hookof('#mSystem'), configparam(nil, nil, nil))\n" +
                        "return updated, textof(update.argument), textof(config), installed, textof(app.config),\n" +
                        "  textof(system.config), asked, table.concat({ info.reqKeyboardType, info.reqNavigation,\n" +
                        "  info.reqInputFeatures, info.reqTouchScreen }, ' '), table.concat({ tv.reqKeyboardType,\n" +
                        "  tv.reqNavigation, tv.reqInputFeatures }, ' '), none, textof(unchanged.config)");
        assertTrue("updated", result.arg(1).toboolean());
        assertEquals("1 1 2 1 2", result.arg(2).tojstring());
        assertEquals("the configuration of the caller stays", "2 1 1 2 1", result.arg(3).tojstring());
        assertTrue("installed", result.arg(4).toboolean());
        assertEquals("1 1 2 1 2", result.arg(5).tojstring());
        assertEquals("1 1 2 1 2", result.arg(6).tojstring());
        assertTrue("asked", result.arg(7).toboolean());
        assertEquals("1 1 0 3", result.arg(8).tojstring());
        assertEquals("1 2 2", result.arg(9).tojstring());
        assertFalse("without external devices", result.arg(10).toboolean());
        assertEquals("1 1 2 1 2", result.arg(11).tojstring());
    }

    // The configuration of the process, which was read before the hooks were installed, is unplugged in place when an
    // activity starts with a copy of it (by setTo in ActivityThread.performLaunchActivity), so the activity and those after it start
    // without the external devices, like the configurations they get later; copies the app or other framework code
    // makes stay, and a configuration without keys or navigation does not read the stack
    @Test
    public void activitiesStartWithoutExternalKeys() throws Exception {
        Globals globals = Scripts.load("input_devices", STUBS + "\n" + CONFIGURATIONS);
        String hook = "'java.lang.Thread.getStackTrace', 'org.luaj.vm2.LuaValue.call', 'eu.faircode.xlua.XHook.before', " +
                "'LSPHooker_.init', 'android.content.res.Configuration.<init>', ";
        String[][] cases = {
                {hook + "'android.app.ActivityThread.performLaunchActivity', 'android.app.ActivityThread.handleLaunchActivity'",
                        "2 1 1 2 1", "1 1 2 1 2 true"},
                // The constructor compiled into performLaunchActivity, with the trackball of a device connected
                {"'java.lang.Thread.getStackTrace', 'LSPHooker_.setTo', 'android.app.ActivityThread.performLaunchActivity'",
                        "1 1 1 3 1", "1 1 1 1 2 true"},
                {hook + "'com.example.Main.onCreate', 'android.app.Activity.performCreate', " +
                        "'android.app.ActivityThread.performLaunchActivity'", "2 1 1 2 1", "2 1 1 2 1 false"},
                {hook + "'android.app.ResourcesManager.generateConfig', 'android.app.ActivityThread.performLaunchActivity'",
                        "2 1 1 2 1", "2 1 1 2 1 false"},
                // A copy in the app's own code which performLaunchActivity calls, by the constructor and by setTo
                {hook + "'com.example.Factory.instantiateActivity', 'android.app.ActivityThread.performLaunchActivity'",
                        "2 1 1 2 1", "2 1 1 2 1 false"},
                {"'java.lang.Thread.getStackTrace', 'LSPHooker_.setTo', 'com.example.Factory.instantiateActivity', " +
                        "'android.app.ActivityThread.performLaunchActivity'", "2 1 1 2 1", "2 1 1 2 1 false"},
                {"", "1 1 2 1 2", "1 1 2 1 2 false"},
        };
        for (String[] c : cases) {
            Varargs result = Scripts.run(globals, "devices[5] = deviceof(0x301, 2, true) ids = arrayof(1, 2, -1, 5)\n" +
                    "stack = " + (c[0].isEmpty() ? "nil" : "stackof(" + c[0] + ")") + "\n" +
                    "local config = configof(" + c[1].replace(" ", ", ") + ")\n" +
                    "local restricted = before(hookof('setTo'), configparam(nil, config))\n" +
                    "return textof(config) .. ' ' .. tostring(restricted)");
            assertEquals(c[0], c[2], result.arg1().tojstring());
        }
        assertFalse(Scripts.run(globals, "return before(hookof('setTo'), configparam(nil, nil))").arg1().toboolean());
    }

    // KeyCharacterMap.deviceHasKey and deviceHasKeys, and hasKeys of the virtual keyboard, which asks the same, answer for
    // the built-in devices only, each asked by InputDevice.hasKeys with a Java int[] and answered in a new boolean[]: the
    // buttons have the volume keys, the keyboard connected has letters and Enter, and the virtual keyboard, which would
    // ask all devices again, is not asked; hasKeys of the other devices stays
    @Test
    public void deviceHasNoExternalKeys() throws Exception {
        Globals globals = Scripts.load("input_devices", STUBS + "\n" +
                "local device = 'eu.faircode.xlua.InputDevicesScriptTest$Device'\n" +
                "devices = { [1] = luajava.newInstance(device, '', false, false),\n" +
                "  [2] = luajava.newInstance(device, '24', false, false),\n" +
                "  [5] = luajava.newInstance(device, '45,66', true, false), [-1] = luajava.newInstance(device, '', false, true) }\n" +
                "depth = 0\n" +
                "local bind = luajava.bindClass\n" +
                "luajava.bindClass = function(name)\n" +
                "  if name ~= 'android.view.InputDevice' then return bind(name) end\n" +
                "  assert(depth > 0, name)\n" +
                "  local ids = bind('java.lang.reflect.Array'):newInstance(bind('java.lang.Integer').TYPE, 4)\n" +
                "  ids[1], ids[2], ids[3], ids[4] = 1, 2, 5, -1\n" +
                "  return { getDeviceIds = function(self) return ids end, getDevice = function(self, id) return devices[id] end }\n" +
                "end\n" +
                "function javaof(type, ...)\n" +
                "  local values = { ... }\n" +
                "  local array = bind('java.lang.reflect.Array'):newInstance(bind(type).TYPE, #values)\n" +
                "  for index, value in ipairs(values) do array[index] = value end\n" +
                "  return array\n" +
                "end\n" +
                "function haskey(method, argument, result, exception, id)\n" +
                "  local param = { result = result, getResult = function(self) return self.result end,\n" +
                "    getThis = function(self) return { getId = function(self) return id end } end,\n" +
                "    setResult = function(self, value) self.result = value end,\n" +
                "    getException = function(self) return exception end,\n" +
                "    getArgument = function(self, index) assert(index == 0) return argument end,\n" +
                "    unhooked = function(self, fn) depth = depth + 1 local value = fn() depth = depth - 1 return value end }\n" +
                "  local restricted = after(hookof(method), param)\n" +
                "  local answer = param.result\n" +
                "  if type(answer) == 'userdata' then\n" +
                "    local text = { answer == result and 'same' or 'new' }\n" +
                "    for index = 1, answer['length'] do text[#text + 1] = tostring(answer[index]) end\n" +
                "    answer = table.concat(text, ' ')\n" +
                "  end\n" +
                "  return tostring(restricted) .. ' ' .. tostring(answer)\n" +
                "end");
        String[][] cases = {
                {"'deviceHasKey', 45, true", "true false"},
                {"'deviceHasKey', 24, true", "false true"},
                {"'deviceHasKey', 4, false", "false false"},
                {"'deviceHasKey', 45, true, 'exception'", "false true"},
                {"'deviceHasKeys', javaof('java.lang.Integer', 45, 24, 66), javaof('java.lang.Boolean', true, true, true)",
                        "true new false true false"},
                {"'deviceHasKeys', javaof('java.lang.Integer', 24, 4), javaof('java.lang.Boolean', true, false)",
                        "false same true false"},
                {"'deviceHasKeys', javaof('java.lang.Integer', 4), javaof('java.lang.Boolean', false)", "false same false"},
                {"'deviceHasKeys', javaof('java.lang.Integer'), javaof('java.lang.Boolean')", "false same"},
                {"'hasKeys', javaof('java.lang.Integer', 45, 24, 66), javaof('java.lang.Boolean', true, true, true), nil, -1",
                        "true new false true false"},
                {"'hasKeys', javaof('java.lang.Integer', 24, 4), javaof('java.lang.Boolean', true, false), nil, -1",
                        "false same true false"},
                {"'hasKeys', javaof('java.lang.Integer', 45), javaof('java.lang.Boolean', true), 'exception', -1", "false same true"},
                {"'hasKeys', javaof('java.lang.Integer', 45, 66), javaof('java.lang.Boolean', true, true), nil, 5",
                        "false same true true"},
        };
        for (String[] c : cases)
            assertEquals(c[0], c[1], Scripts.run(globals, "return haskey(" + c[0] + ")").arg1().tojstring());
    }

    // A stand-in of InputDevice with the keys of hasKeys(int...), which the virtual keyboard must not be asked
    public static class Device {
        private final Set<Integer> keys = new HashSet<>();
        private final boolean external;
        private final boolean virtual;

        public Device(String keys, boolean external, boolean virtual) {
            for (String key : keys.split(","))
                if (!key.isEmpty())
                    this.keys.add(Integer.parseInt(key));
            this.external = external;
            this.virtual = virtual;
        }

        public boolean isExternal() {
            return external;
        }

        public boolean isVirtual() {
            return virtual;
        }

        public boolean[] hasKeys(int... codes) {
            if (virtual)
                throw new IllegalStateException("asked");
            boolean[] has = new boolean[codes.length];
            for (int i = 0; i < codes.length; i++)
                has[i] = keys.contains(codes[i]);
            return has;
        }
    }

    // A getter of a device: get(method, device, value, package) gives what the app gets for the value
    private static final String GETTERS = String.join("\n",
            "local values = {}",
            "function deviceof(id, sources, external)",
            "  return { getId = function(self) return id end,",
            "    getSources = function(self) return sources end,",
            "    isExternal = function(self) return external end }",
            "end",
            "function get(method, device, value, package)",
            "  local param = { result = value,",
            "    getResult = function(self) return self.result end,",
            "    setResult = function(self, v) self.result = v end,",
            "    getThis = function(self) return device end,",
            "    getPackageName = function(self) return package or 'com.example' end,",
            "    getApplicationContext = function(self) return package or 'com.example' end,",
            "    getValue = function(self, name, scope) return values[name .. scope] end,",
            "    putValue = function(self, name, value, scope) values[name .. scope] = value end,",
            // A stand-in of a hash
            "    uuidOf = function(self, seed) local sum = 0",
            "      for i = 1, #seed do sum = (sum * 31 + string.byte(seed, i)) % 4294967296 end",
            "      return string.format('%08x-1111-4111-8111-%012x', sum, sum) end }",
            "  after(hookof(method), param)",
            "  return param.result",
            "end");

    // Built-in devices get a generic name, no vendor and product id and a descriptor of the app, also in their text;
    // so do external ones (of events and key maps), and the virtual keyboard stays
    @Test
    public void builtInDevicesHaveNoIdentity() throws Exception {
        Varargs result = Scripts.run(Scripts.load("input_devices", STUBS + "\n" + GETTERS),
                "local touch = deviceof(3, 0x1002, false)\n" +
                        "local keys = deviceof(4, 0x101, false)\n" +
                        "local real = 'a1b2c3d4e5f60718293a4b5c6d7e8f9012345678'\n" +
                        "local text = 'Input Device 3: sec_touchscreen\\n  Descriptor: ' .. real .. '\\n  Generation: 7\\n'\n" +
                        "return get('getName', touch, 'sec_touchscreen'), get('getName', keys, 'qpnp_pon'),\n" +
                        "  get('getVendorId', touch, 0x1234), get('getProductId', touch, 0x5678),\n" +
                        "  get('getDescriptor', touch, real), get('toString', touch, text),\n" +
                        "  get('getName', deviceof(9, 0x5002, true), 'Pen'), get('getName', deviceof(-1, 0x101, false), 'Virtual'),\n" +
                        "  get('getDescriptor', touch, real, 'com.other'),\n" +
                        // A device read back from a parcel has the fake descriptor already
                        "  get('getDescriptor', touch, get('getDescriptor', touch, real))");
        assertEquals("touchscreen", result.arg(1).tojstring());
        assertEquals("gpio-keys", result.arg(2).tojstring());
        assertEquals(0, result.arg(3).toint());
        assertEquals(0, result.arg(4).toint());
        String descriptor = result.arg(5).tojstring();
        assertTrue(descriptor, descriptor.matches("[0-9a-f]{40}"));
        assertEquals("Input Device 3: touchscreen\n  Descriptor: " + descriptor + "\n  Generation: 7\n",
                result.arg(6).tojstring());
        assertEquals("stylus", result.arg(7).tojstring());
        assertEquals("Virtual", result.arg(8).tojstring());
        assertNotEquals("the same for other apps", descriptor, result.arg(9).tojstring());
        assertEquals("a fake of the fake", descriptor, result.arg(10).tojstring());
    }

    // InputDevice.getIdentifier gives an object with the same ids and no device
    @Test
    public void identifiersHaveTheIdsOfTheDevice() throws Exception {
        Varargs result = Scripts.run(Scripts.load("input_devices", STUBS + "\n" + GETTERS),
                "local real = 'a1b2c3d4e5f60718293a4b5c6d7e8f9012345678'\n" +
                        "local virtual = 'a718a782d34bc767f4689c232d64d527998ea7fd'\n" +
                        "local text = 'InputDeviceIdentifier: vendorId: 1575, productId: 12, descriptor: '\n" +
                        "local fake = get('getDescriptor', deviceof(3, 0x1002, false), real)\n" +
                        "local plain = hookof\n" +
                        "hookof = function(...) local hook = plain(...)\n" +
                        "  hook.getClassName = function(self) return 'android.hardware.input.InputDeviceIdentifier' end return hook end\n" +
                        "return get('getDescriptor', nil, real) == fake, get('getVendorId', nil, 1575), get('getProductId', nil, 12),\n" +
                        "  get('getDescriptor', nil, virtual) == virtual,\n" +
                        "  get('toString', nil, text .. real) == 'InputDeviceIdentifier: vendorId: 0, productId: 0, descriptor: ' .. fake");
        assertTrue(result.arg(1).toboolean());
        assertEquals(0, result.arg(2).toint());
        assertEquals(0, result.arg(3).toint());
        assertTrue(result.arg(4).toboolean());
        assertTrue(result.arg(5).toboolean());
    }

    // The parcel of the identifier has the same fakes, in the place of the real ones; the virtual keyboard, and a parcel
    // with other fields, stay
    @Test
    public void parcelsOfIdentifiersHaveNoIds() throws Exception {
        Varargs result = Scripts.run(Scripts.load("input_devices", STUBS + "\n" + GETTERS),
                "local real = 'a1b2c3d4e5f60718293a4b5c6d7e8f9012345678'\n" +
                        "local virtual = 'a718a782d34bc767f4689c232d64d527998ea7fd'\n" +
                        "local plain = hookof\n" +
                        "hookof = function(...) local hook = plain(...)\n" +
                        "  hook.getClassName = function(self) return 'android.hardware.input.InputDeviceIdentifier' end return hook end\n" +
                        // Fields by their position, a string of 40 characters takes 88 bytes and an int 4
                        "local function parceled(descriptor, more)\n" +
                        "  local fields, at, kept = { [8] = descriptor, [96] = 1575, [100] = 12 }, 104 + (more or 0), {}\n" +
                        "  local parcel = { dataPosition = function(self) return at end,\n" +
                        "    setDataPosition = function(self, to) at = to end,\n" +
                        "    readString = function(self) local value = fields[at] at = at + 88 return value end,\n" +
                        "    writeString = function(self, value) fields[at] = value at = at + 8 + 2 * #value end,\n" +
                        "    writeInt = function(self, value) fields[at] = value at = at + 4 end }\n" +
                        "  local param = { getArgument = function(self, index) return parcel end,\n" +
                        "    getException = function(self) return nil end,\n" +
                        "    getPackageName = function(self) return 'com.example' end,\n" +
                        "    getApplicationContext = function(self) return 'context' end,\n" +
                        "    getValue = function(self, name, scope) return kept[name] end,\n" +
                        "    putValue = function(self, name, value, scope) kept[name] = value end,\n" +
                        "    uuidOf = function(self, seed) return '12345678-9abc-4def-8123-456789abcdef' end }\n" +
                        "  local stop = at\n" +
                        "  at = 8\n" +
                        "  before(hookof('writeToParcel'), param)\n" +
                        "  at = stop\n" +
                        "  return after(hookof('writeToParcel'), param), fields[8], fields[96], fields[100], at == stop\n" +
                        "end\n" +
                        "local changed, descriptor, vendor, product, at = parceled(real)\n" +
                        "local stays, same = parceled(virtual)\n" +
                        "local other, whole, id = parceled(real, 4)\n" +
                        "return changed, descriptor, vendor, product, at, stays, same == virtual, other, whole == real, id");
        assertTrue(result.arg(1).toboolean());
        String descriptor = result.arg(2).tojstring();
        assertTrue(descriptor, descriptor.matches("[0-9a-f]{40}"));
        assertNotEquals("a1b2c3d4e5f60718293a4b5c6d7e8f9012345678", descriptor);
        assertEquals(0, result.arg(3).toint());
        assertEquals(0, result.arg(4).toint());
        assertTrue("the position", result.arg(5).toboolean());
        assertFalse(result.arg(6).toboolean());
        assertTrue(result.arg(7).toboolean());
        assertFalse(result.arg(8).toboolean());
        assertTrue(result.arg(9).toboolean());
        assertEquals(1575, result.arg(10).toint());
    }

    // The external device of an event, which the app gets, has a generic name by kind, no vendor and product id and a
    // descriptor of the app, like a built-in one, so the hidden game controller or keyboard is not named by its event
    @Test
    public void devicesOfEventsHaveNoIdentity() throws Exception {
        Varargs result = Scripts.run(Scripts.load("input_devices", STUBS + "\n" + GETTERS),
                "stack = stackof('android.view.InputDevice.getDevice', 'android.view.InputEvent.getDevice',\n" +
                        "  'com.example.game.Main.onGenericMotionEvent')\n" +
                        // Keys, a gamepad and a joystick, like an Xbox controller
                        "local pad = deviceof(7, 0x1000511, true)\n" +
                        "local lookup = paramof(pad)\n" +
                        "after(hookof('getDevice'), lookup)\n" +
                        "local real = 'a1b2c3d4e5f60718293a4b5c6d7e8f9012345678'\n" +
                        "local text = 'Input Device 7: Xbox Wireless Controller\\n  Descriptor: ' .. real .. '\\n'\n" +
                        "return lookup.result == pad, get('getName', pad, 'Xbox Wireless Controller'),\n" +
                        "  get('getVendorId', pad, 0x045e), get('getProductId', pad, 0x0b13), get('getDescriptor', pad, real),\n" +
                        "  get('toString', pad, text), get('getName', deviceof(8, 0x1000010, true), 'Thrustmaster'),\n" +
                        "  get('getName', deviceof(9, 0x301, true), 'Logitech K380'),\n" +
                        "  get('getName', deviceof(10, 0x2002, true), 'Logitech M720'),\n" +
                        "  get('getName', deviceof(11, 0x10200a, true), 'Apple Magic Trackpad')");
        assertTrue("the device of the event", result.arg1().toboolean());
        assertEquals("gamepad", result.arg(2).tojstring());
        assertEquals(0, result.arg(3).toint());
        assertEquals(0, result.arg(4).toint());
        String descriptor = result.arg(5).tojstring();
        assertTrue(descriptor, descriptor.matches("[0-9a-f]{40}"));
        assertNotEquals("a1b2c3d4e5f60718293a4b5c6d7e8f9012345678", descriptor);
        assertEquals("Input Device 7: gamepad\n  Descriptor: " + descriptor + "\n", result.arg(6).tojstring());
        assertEquals("gamepad", result.arg(7).tojstring());
        assertEquals("keyboard", result.arg(8).tojstring());
        assertEquals("mouse", result.arg(9).tojstring());
        assertEquals("touchpad", result.arg(10).tojstring());
    }

    // A real descriptor is a SHA-1 in hex without fixed digits, so a fake made of the UUIDs of XParam.uuidOf has
    // neither their version (4 at index 12) nor their variant (8 to b at index 16), which would tell the hook is there
    @Test
    public void fakeDescriptorsHaveNoFixedDigits() throws Exception {
        Globals globals = Scripts.load("input_devices", STUBS);
        globals.set("uuid", new OneArgFunction() {
            @Override
            public LuaValue call(LuaValue seed) {
                try {
                    return LuaValue.valueOf(XParam.uuid(seed.checkjstring()));
                } catch (Throwable ex) {
                    throw new AssertionError(ex);
                }
            }
        });
        String[] fakes = Scripts.run(globals,
                "local param = { getApplicationContext = function(self) return 'context' end,\n" +
                        "  getPackageName = function(self) return 'com.example' end,\n" +
                        "  getValue = function(self, name, scope) return nil end,\n" +
                        "  putValue = function(self, name, value, scope) end,\n" +
                        "  uuidOf = function(self, seed) return uuid(seed) end }\n" +
                        "local fakes = {}\n" +
                        "for index = 1, 50 do fakes[index] = fakedescriptor('device' .. index, param) end\n" +
                        "return table.concat(fakes, ' ')").arg1().tojstring().split(" ");
        for (String fake : fakes)
            assertTrue(fake, fake.matches("[0-9a-f]{40}"));
        // A digit with two fixed bits takes at most 4 values
        for (int i = 0; i < 40; i++) {
            Set<Character> digits = new HashSet<>();
            for (String fake : fakes)
                digits.add(fake.charAt(i));
            assertTrue("index " + i + ": " + digits, digits.size() > 4);
        }
    }

    // A parcel of a device, built-in or external, has the fake name, ids and descriptor, by the layout of each version:
    // the fields first up to Android 11, after the key map from Android 12, with the bus before the descriptor from
    // Android 14 QPR2 (SDK 34 with and without the bus); a parcel of another layout stays
    @Test
    public void parcelsOfDevicesHaveNoIdentity() throws Exception {
        Globals globals = Scripts.load("input_devices", STUBS + "\n" + String.join("\n",
                // A parcel of values, one at each position
                "function parcelof(...)",
                "  local parcel = { items = { ... }, position = 0 }",
                "  function parcel:dataPosition() return self.position end",
                "  function parcel:setDataPosition(position) self.position = position end",
                "  function parcel:dataSize() return #self.items end",
                "  function parcel:setDataSize(size) while #self.items > size do table.remove(self.items) end end",
                "  function parcel:write(value) self.position = self.position + 1 self.items[self.position] = value end",
                "  function parcel:read() self.position = self.position + 1 return self.items[self.position] end",
                // An int read at a string is its length, like the first int of a string in a Parcel
                "  function parcel:readInt() local value = self:read() return type(value) == 'string' and #value or value end",
                "  parcel.writeInt, parcel.writeString, parcel.readString = parcel.write, parcel.write, parcel.read",
                "  function parcel:appendFrom(from, offset, length)",
                "    for index = 1, length do self:write(from.items[offset + index]) end",
                "  end",
                "  function parcel:recycle() end",
                "  return parcel",
                "end",
                "luajava = { bindClass = function(name)",
                "  if name == 'android.os.Build$VERSION' then return { SDK_INT = sdk }",
                "  elseif name == 'android.os.Parcel' then return { obtain = function(self) return parcelof() end }",
                "  end",
                "  assert(name == 'android.view.KeyCharacterMap', name)",
                "  return { CREATOR = { createFromParcel = function(self, parcel) assert(parcel:read() == 'map') end } }",
                "end }",
                "real = 'a1b2c3d4e5f60718293a4b5c6d7e8f9012345678'",
                "function write(version, external, ...)",
                "  sdk = version",
                "  local device = { getId = function(self) return 3 end, getSources = function(self) return 0x1002 end,",
                "    isExternal = function(self) return external end,",
                "    getName = function(self) return 'sec_touchscreen' end, getVendorId = function(self) return 0x1234 end,",
                "    getProductId = function(self) return 0x5678 end, getDescriptor = function(self) return real end }",
                // The device is written after a value of the app, and the app wrote one more after it
                "  local parcel = parcelof('app', ...)",
                "  parcel.items[#parcel.items + 1] = 'more'",
                "  local values = {}",
                "  local param = { getArgument = function(self, index) return parcel end,",
                "    getThis = function(self) return device end, getException = function(self) return nil end,",
                "    getApplicationContext = function(self) return 'context' end,",
                "    getPackageName = function(self) return 'com.example' end,",
                "    uuidOf = function(self, seed) return '11111111-2222-4333-8444-' .. string.rep('5', 12) end,",
                "    getValue = function(self, name, scope) return values[name .. tostring(scope)] end,",
                "    putValue = function(self, name, value, scope) values[name .. tostring(scope)] = value end,",
                "    unhooked = function(self, fn) return fn() end }",
                "  parcel:setDataPosition(1)",
                "  before(hookof('writeToParcel'), param)",
                "  parcel:setDataPosition(#parcel.items - 1)",
                "  local restricted = after(hookof('writeToParcel'), param)",
                "  assert(parcel:dataPosition() == #parcel.items - 1, 'end of the device')",
                "  return restricted, table.concat(parcel.items, ' ')",
                "end"));
        String fake = "111111112222333444555555555555" + "1111111122";
        String[][] cases = {
                {"29, false, 3, 7, 0, 'sec_touchscreen', 0x1234, 0x5678, real, 0, 0x1002, 'map'",
                        "app 3 7 0 touchscreen 0 0 " + fake + " 0 4098 map more"},
                {"34, false, 'map', 3, 7, 0, 'sec_touchscreen', 0x1234, 0x5678, real, 0, 0x1002",
                        "app map 3 7 0 touchscreen 0 0 " + fake + " 0 4098 more"},
                {"34, false, 'map', 3, 7, 0, 'sec_touchscreen', 0x1234, 0x5678, 0x18, real, 0, 0x1002",
                        "app map 3 7 0 touchscreen 0 0 24 " + fake + " 0 4098 more"},
                {"35, false, 'map', 3, 7, 0, 'sec_touchscreen', 0x1234, 0x5678, 0x18, real, 0, 0x1002",
                        "app map 3 7 0 touchscreen 0 0 24 " + fake + " 0 4098 more"},
                {"35, true, 'map', 3, 7, 0, 'sec_touchscreen', 0x1234, 0x5678, 0x18, real, 1",
                        "app map 3 7 0 touchscreen 0 0 24 " + fake + " 1 more"},
        };
        for (String[] c : cases) {
            Varargs result = Scripts.run(globals, "return write(" + c[0] + ")");
            assertTrue(c[0], result.arg1().toboolean());
            assertEquals(c[0], c[1], result.arg(2).tojstring());
        }
        // The layout of Android 14 QPR2 on Android 13
        for (String c : new String[]{"33, false, 'map', 3, 7, 0, 'sec_touchscreen', 0x1234, 0x5678, 0x18, real, 0"}) {
            Varargs result = Scripts.run(globals, "return write(" + c + ")");
            assertFalse(c, result.arg1().toboolean());
            assertEquals(c, "app " + c.substring(c.indexOf("'map'")).replace("'", "").replace(", ", " ")
                    .replace("0x1234", "4660").replace("0x5678", "22136").replace("0x18", "24")
                    .replace("real", "a1b2c3d4e5f60718293a4b5c6d7e8f9012345678") + " more", result.arg(2).tojstring());
        }
    }
}
