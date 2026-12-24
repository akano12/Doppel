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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

// The script of the virtual MIDI devices apps offer, which name the service of their app; Android classes are Lua stand-ins
public class MidiDevicesScriptTest {
    private Globals globals;

    @Before
    public void load() throws Exception {
        globals = Scripts.load("midi_devices", Scripts.ARRAYOF + "\n" + String.join("\n",
                "luajava = {",
                // The properties are read from a copy
                "  newInstance = function(name, bundle)",
                "    assert(name == 'android.os.Bundle', name)",
                "    return { getParcelable = function(self, key) assert(key == 'service_info') return bundle.service end } end,",
                "  bindClass = function(name)",
                "    assert(name == 'java.lang.reflect.Array', name)",
                "    return { newInstance = function(self, class, size) return { class = class, length = size } end } end }",
                // A device of an app, of the app itself, and one on USB, which has no service
                "function deviceof(name, package)",
                "  local properties = { service = package and { packageName = package } or nil }",
                "  return { name = name, getProperties = function(self) return properties end }",
                "end",
                "bank, own, usb = deviceof('bank', 'com.bank'), deviceof('own', 'com.example.app'), deviceof('usb')",
                "function setof(...)",
                "  local items = { ... }",
                "  return { toArray = function(self) return arrayof(table.unpack(items)) end,",
                "    remove = function(self, item) for index, value in ipairs(items) do",
                "      if value == item then table.remove(items, index) return true end end return false end }",
                "end",
                "function names(array)",
                "  local texts = {}",
                "  for index = 1, array.length do texts[index] = array[index].name end",
                "  return table.concat(texts, ' ')",
                "end",
                "function paramof(result, argument)",
                "  return { result = result, set = false,",
                "    getResult = function(self) return self.result end,",
                "    setResult = function(self, value) self.result, self.set = value, true end,",
                "    getArgument = function(self, index) assert(index == 0) return argument end,",
                "    findClass = function(self, name) return name end,",
                "    isPackageVisible = function(self, name) return name ~= 'com.bank' end }",
                "end",
                "function hookof(method) return { getMethodName = function(self) return method end } end"));
    }

    @Test
    public void devicesOfHiddenApps() throws Exception {
        assertEquals("true 3 2 own usb android.media.midi.MidiDeviceInfo", Scripts.run(globals,
                "local param = paramof(arrayof(bank, own, usb))\n" +
                        "local changed, old, new = after(hookof('getDevices'), param)\n" +
                        "return tostring(changed) .. ' ' .. old .. ' ' .. new .. ' ' .. names(param.result) .. ' ' .. " +
                                "param.result.class").tojstring());
        // The set of Android stays, without the device
        assertEquals("true true own usb", Scripts.run(globals,
                "local set = setof(own, bank, usb)\n" +
                        "local param = paramof(set)\n" +
                        "local changed = after(hookof('getDevicesForTransport'), param)\n" +
                        "return tostring(changed) .. ' ' .. tostring(param.result == set) .. ' ' .. names(set:toArray())").tojstring());
        // Nothing to hide, nothing listed
        for (String result : new String[]{"arrayof(own, usb)", "arrayof()", "nil"})
            assertFalse(result, Scripts.run(globals, "local param = paramof(" + result + ")\n" +
                    "return after(hookof('getDevices'), param) or param.set").arg1().toboolean());
        assertFalse(Scripts.run(globals, "return after(hookof('getDevicesForTransport'), paramof(setof(usb)))").arg1().toboolean());
    }

    @Test
    public void eventsOfHiddenApps() throws Exception {
        for (String method : new String[]{"onDeviceAdded", "onDeviceRemoved", "onDeviceStatusChanged"}) {
            String ask = "local function ask(device)\n" +
                    "  local argument = device\n" +
                    "  if '" + method + "' == 'onDeviceStatusChanged' then\n" +
                    "    argument = { getDeviceInfo = function(self) return device end } end\n" +
                    "  local param = paramof(nil, argument)\n" +
                    "  local changed = before(hookof('" + method + "'), param)\n" +
                    "  assert(changed == param.set) return changed end\n";
            assertTrue(method, Scripts.run(globals, ask + "return ask(bank)").arg1().toboolean());
            assertFalse(method, Scripts.run(globals, ask + "return ask(own)").arg1().toboolean());
            assertFalse(method, Scripts.run(globals, ask + "return ask(usb)").arg1().toboolean());
        }
        assertFalse(Scripts.run(globals, "return before(hookof('onDeviceAdded'), paramof(nil, nil))").arg1().toboolean());
        assertFalse(Scripts.run(globals, "return before(hookof('getDevices'), paramof(nil, nil))").arg1().toboolean());
    }
}
