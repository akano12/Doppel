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

// The displays other than the screens of the device are left out (assets/screen_displays.lua)
public class ScreenDisplaysScriptTest {
    private static final String STUBS = String.join("\n",
            // The displays by id: 0 the screen, 1 a second screen of the device, 2 a TV (HDMI), 3 a virtual display of
            // the app, 4 one of another app the app is shown on, 5 a virtual display of another app
            "DISPLAYS = { [0] = { type = 1, ownerUid = 0 }, [1] = { type = 1, ownerUid = 0 }, [2] = { type = 2, ownerUid = 0 },",
            "  [3] = { type = 5, ownerUid = 10001 }, [4] = { type = 5, ownerUid = 10002 }, [5] = { type = 5, ownerUid = 10003 } }",
            "PRESENT = { [4] = true }",
            "local global = {",
            "  getDisplayInfo = function(self, id) return DISPLAYS[id] end,",
            "  isUidPresentOnDisplay = function(self, uid, id) return uid == 10001 and PRESENT[id] == true end }",
            "luajava = {",
            "  bindClass = function(name)",
            "    if name == 'android.hardware.display.DisplayManagerGlobal' then",
            "      return { getInstance = function(self) return global end }",
            "    elseif name == 'java.lang.reflect.Array' then",
            "      return { newInstance = function(self, type, length) return { length = length } end }",
            "    end",
            "    assert(name == 'java.lang.Integer', name)",
            "    return { TYPE = 'int' }",
            "  end }",
            "VALUES = {}",
            "function paramof(args, result)",
            "  return { args = args, result = result, set = false,",
            "    getUid = function(self) return 10001 end,",
            "    unhooked = function(self, f) return f() end,",
            "    getValue = function(self, name, scope) return VALUES[name] end,",
            "    putValue = function(self, name, value, scope) VALUES[name] = value end,",
            "    getArgument = function(self, index) return self.args[index + 1] end,",
            "    setArgument = function(self, index, value) self.args[index + 1] = value end,",
            "    getResult = function(self) return self.result end,",
            "    setResult = function(self, value) self.result = value self.set = true end }",
            "end",
            "function hookof(method) return { getMethodName = function(self) return method end } end",
            "function ids(array)",
            "  local list = {}",
            "  for index = 1, array.length do list[#list + 1] = tostring(array[index]) end",
            "  return table.concat(list, ',')",
            "end");

    private Globals globals;

    @Before
    public void load() throws Exception {
        globals = Scripts.load("screen_displays", Scripts.ARRAYOF + "\n" + STUBS);
    }

    // The TV and the display of another app are left out; the screens, the app's own display and the one it is
    // shown on stay
    @Test
    public void displayIdsLeaveOutOtherDisplays() {
        Varargs result = Scripts.run(globals, "local param = paramof({}, arrayof(0, 1, 2, 3, 4, 5))\n" +
                "return after(hookof('getDisplayIds'), param), ids(param.result)");
        assertTrue(result.arg1().toboolean());
        assertEquals("0,1,3,4", result.arg(2).tojstring());
    }

    @Test
    public void screensOnlyStay() {
        Varargs result = Scripts.run(globals, "local param = paramof({}, arrayof(0, 1))\n" +
                "return after(hookof('getDisplayIds'), param), param.set");
        assertFalse(result.arg1().toboolean());
        assertFalse(result.arg(2).toboolean());
    }

    // The events of a display left out are not delivered, also its removal; those of a display the app was told of are
    @Test
    public void eventsOfOtherDisplaysAreNotDelivered() {
        Varargs result = Scripts.run(globals,
                "local tv = paramof({ 2, 1 })\n" +
                "local own = paramof({ 3, 1 })\n" +
                "local a, b = before(hookof('onDisplayEvent'), tv), before(hookof('onDisplayEvent'), own)\n" +
                // Both displays are removed
                "DISPLAYS[2], DISPLAYS[3] = nil, nil\n" +
                "local c, d = before(hookof('onDisplayEvent'), paramof({ 2, 3 })), before(hookof('onDisplayEvent'), paramof({ 3, 3 }))\n" +
                // A display the app was never told of, gone before it was asked about
                "local e = before(hookof('onDisplayEvent'), paramof({ 9, 3 }))\n" +
                "return a, tv.set, b, c, d, e");
        assertTrue(result.arg(1).toboolean());
        assertTrue(result.arg(2).toboolean());
        assertFalse(result.arg(3).toboolean());
        assertTrue(result.arg(4).toboolean());
        assertFalse(result.arg(5).toboolean());
        assertTrue(result.arg(6).toboolean());
    }

    // The snapshot of the connected and added displays (Android 17), which fills the cache of ids
    @Test
    public void snapshotsLeaveOutOtherDisplays() {
        Varargs result = Scripts.run(globals, "local param = paramof({ arrayof(0, 2, 5), arrayof(0, 3) })\n" +
                "return before(hookof('onDisplaySnapshot'), param), ids(param.args[1]), ids(param.args[2])");
        assertTrue(result.arg1().toboolean());
        assertEquals("0", result.arg(2).tojstring());
        assertEquals("0,3", result.arg(3).tojstring());
    }
}
