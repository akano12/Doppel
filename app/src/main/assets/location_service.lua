-- This file is part of Doppel.

-- Doppel is free software: you can redistribute it and/or modify
-- it under the terms of the GNU General Public License as published by
-- the Free Software Foundation, either version 3 of the License, or
-- (at your option) any later version.

-- Doppel is distributed in the hope that it will be useful,
-- but WITHOUT ANY WARRANTY; without even the implied warranty of
-- MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
-- GNU General Public License for more details.

-- You should have received a copy of the GNU General Public License
-- along with Doppel.  If not, see <http://www.gnu.org/licenses/>.

-- Copyright 2026 akano12

-- An app past the limits of hidden APIs can ask the location service itself (ILocationManager) for the raw data of
-- the GNSS, whose NMEA sentences have the position as text, and for geofences (proximity alerts), whose intents tell
-- when the device enters a region. The registrations of such calls are skipped, with the answer of the service when
-- it registers (true up to Android 11, nothing from Android 12), so the listeners and intents get nothing, like
-- without a fix. Calls of LocationManager have their own hooks (gnss_register, LocationManager.addProximityAlert),
-- which answer like LocationManager, and pass. Without ACCESS_FINE_LOCATION the call runs, so the service refuses it,
-- and up to Android 11 without the GNSS too, for which the service answers false.
-- shortcut: the binder itself, by IBinder.transact, is out of reach of the hooks of Java
function before(hook, param)
    local context = param:getApplicationContext()
    if context:checkSelfPermission('android.permission.ACCESS_FINE_LOCATION') ~= 0 or managed() then
        return false
    end
    if hook:getReturnType() == 'boolean' then
        if not context:getSystemService('location'):getAllProviders():contains('gps') then
            return false
        end
        param:setResult(true)
    else
        param:setResult(nil)
    end
    return true
end

-- Whether LocationManager calls: a frame of it, or of a class within it, below this one
function managed()
    local frames = luajava.bindClass('java.lang.Thread'):currentThread():getStackTrace()
    for index = 1, frames['length'] do
        local class = frames[index]:getClassName()
        if class == 'android.location.LocationManager' or
                string.sub(class, 1, 33) == 'android.location.LocationManager$' then
            return true
        end
    end
    return false
end
