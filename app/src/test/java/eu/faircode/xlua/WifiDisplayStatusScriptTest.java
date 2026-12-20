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

// The wireless displays are left out of their status (assets/wifidisplay_status.lua)
public class WifiDisplayStatusScriptTest {
    // A parcel as a list of values, one per int or string; the creator reads a status as a table of what it read
    private static final String STUBS = String.join("\n",
            "function parcelof(...)",
            "  local parcel = { values = {...}, position = 0, recycled = false }",
            "  function parcel:dataPosition() return self.position end",
            "  function parcel:setDataPosition(position) self.position = position end",
            "  function parcel:read() self.position = self.position + 1 return self.values[self.position] end",
            "  parcel.readInt = parcel.read",
            "  function parcel:writeInt(value) self.position = self.position + 1 self.values[self.position] = value end",
            "  parcel.writeString = parcel.writeInt",
            "  function parcel:recycle() self.recycled = true end",
            "  return parcel",
            "end",
            "OBTAINED = nil",
            "luajava = { bindClass = function(name)",
            "  assert(name == 'android.os.Parcel', name)",
            "  return { obtain = function(self) OBTAINED = parcelof() return OBTAINED end } end }",
            // Reads the rest of the parcel, like the creator reads a status
            "creator = { createFromParcel = function(self, parcel)",
            "  local read = {}",
            "  while parcel.position < #parcel.values do read[#read + 1] = tostring(parcel:read()) end",
            "  return table.concat(read, ',') end }",
            "function paramof(parcel)",
            "  return { parcel = parcel, set = false, unhooked = function(self, f) return f() end,",
            "    getThis = function(self) return creator end,",
            "    getArgument = function(self, index) return self.parcel end,",
            "    getResult = function(self) return self.result end,",
            "    setResult = function(self, value) self.result = value self.set = true end }",
            "end",
            // The creator reads the status from where the parcel is, like a reply or the extras of a broadcast
            "function read(parcel)",
            "  local param = paramof(parcel)",
            "  before(nil, param)",
            "  param.result = creator:createFromParcel(parcel)",
            "  return after(nil, param), param.set, param.result, parcel.position, OBTAINED and OBTAINED.recycled",
            "end");

    private Globals globals;

    @Before
    public void load() throws Exception {
        globals = Scripts.load("wifidisplay_status", STUBS);
    }

    // A status of a device casting to a TV, with another TV it connected to before, after another value in the parcel:
    // the app gets one without displays, with the feature and scan state, and the parcel is read to its end
    @Test
    public void castingIsLeftOut() {
        Varargs result = Scripts.run(globals, "local parcel = parcelof('other', 3, 0, 2, 1, " +
                "'02:00:00:00:00:01', 'Living room', 'TV', 1, 1, 1, 1, '02:00:00:00:00:02', 'Bedroom', '', 0, 1, 1, " +
                "0, 7, 'group', 'secret', '192.168.49.1')\n" +
                "parcel.position = 1\n" +
                "return read(parcel)");
        assertTrue(result.arg(1).toboolean());
        assertTrue(result.arg(2).toboolean());
        assertEquals("3,0,0,0,0,1,0,,,", result.arg(3).tojstring());
        assertEquals(23, result.arg(4).toint());
        assertTrue(result.arg(5).toboolean());
    }

    // Remembered displays alone are left out too
    @Test
    public void rememberedDisplaysAreLeftOut() {
        Varargs result = Scripts.run(globals, "return read(parcelof(2, 0, 0, 0, 1, " +
                "'02:00:00:00:00:02', 'Bedroom', '', 0, 1, 1, 1, 0, '', '', ''))");
        assertTrue(result.arg(1).toboolean());
        assertEquals("2,0,0,0,0,1,0,,,", result.arg(3).tojstring());
    }

    // A status without displays, like of a device without the feature, stays as it is
    @Test
    public void noDisplaysStay() {
        Varargs result = Scripts.run(globals, "return read(parcelof(0, 0, 0, 0, 0, 1, 0, '', '', ''))");
        assertFalse(result.arg(1).toboolean());
        assertFalse(result.arg(2).toboolean());
        assertEquals("0,0,0,0,0,1,0,,,", result.arg(3).tojstring());
    }
}
