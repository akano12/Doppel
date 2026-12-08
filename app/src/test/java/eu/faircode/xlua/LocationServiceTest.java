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

import static org.junit.Assert.assertEquals;

// Registrations for GNSS data and geofences at the location service itself are skipped, see location_service
public class LocationServiceTest {
    // register(return type, granted, frames, has gps) gives whether it was skipped and the result
    private static final String STUBS = String.join("\n",
            "function register(returnType, granted, frames, gps)",
            "  luajava.bindClass = function(name) return { currentThread = function(self) return {",
            "    getStackTrace = function(self)",
            "      local list = { length = #frames }",
            "      for i, class in ipairs(frames) do list[i] = { getClassName = function() return class end } end",
            "      return list end } end } end",
            "  local manager = { getAllProviders = function(self)",
            "    return { contains = function(self, name) return gps and name == 'gps' end } end }",
            "  local context = { checkSelfPermission = function(self, p) return granted and 0 or -1 end,",
            "    getSystemService = function(self, name) return manager end }",
            "  local hook = { getReturnType = function(self) return returnType end }",
            "  local param = { result = 'unset' }",
            "  param.getApplicationContext = function(self) return context end",
            "  param.setResult = function(self, value) self.result = value end",
            "  return tostring(before(hook, param)) .. ':' .. tostring(param.result)",
            "end");

    private static final String HIDDEN = "{ 'dalvik.system.VMStack', 'android.location.ILocationManager$Stub$Proxy', 'app.Spy' }";

    @Test
    public void hiddenRegistrationsAreSkipped() throws Exception {
        Globals globals = Scripts.load("location_service", STUBS);
        // Android 12 and later: void; up to Android 11 true, false without the GNSS (the call runs)
        assertEquals("true:nil", run(globals, "'void', true, " + HIDDEN + ", true"));
        assertEquals("true:true", run(globals, "'boolean', true, " + HIDDEN + ", true"));
        assertEquals("false:unset", run(globals, "'boolean', true, " + HIDDEN + ", false"));
        // Without ACCESS_FINE_LOCATION the service refuses, so the call runs
        assertEquals("false:unset", run(globals, "'void', false, " + HIDDEN + ", true"));
        // LocationManager and its inner classes have their own hooks
        assertEquals("false:unset", run(globals, "'void', true, { 'android.location.LocationManager', 'app.Main' }, true"));
        assertEquals("false:unset", run(globals,
                "'boolean', true, { 'android.location.LocationManager$GnssStatusListenerManager', 'app.Main' }, true"));
        // A class of the app named like it is not LocationManager
        assertEquals("true:nil", run(globals, "'void', true, { 'android.location.LocationManagerSpy' }, true"));
    }

    private static String run(Globals globals, String args) {
        return Scripts.run(globals, "return register(" + args + ")").arg1().tojstring();
    }
}
