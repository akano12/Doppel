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

-- Apps can offer virtual MIDI devices, like a synthesizer, which every app lists without a permission, each with the
-- service of its app in the properties (MidiDeviceInfo.PROPERTY_SERVICE_INFO). The devices of hidden apps are left out,
-- and so are the callbacks which tell that one was added or removed or changed its state, like on a device without the
-- app. USB and Bluetooth devices have no service and stay.
-- shortcut: a device is opened by the MidiDeviceInfo, which an app could make up from a parcel with a number it tries;
-- answer openDevice like for a device which is gone when apps are seen doing that

-- Whether a device is of a hidden app. The properties are read from a copy: reading them changes how the ones the app
-- gets are printed.
function hiddendevice(param, info)
    local properties = (info ~= nil and info:getProperties() or nil)
    if properties == nil then
        return false
    end
    local service = luajava.newInstance('android.os.Bundle', properties):getParcelable('service_info')
    return service ~= nil and not param:isPackageVisible(service.packageName)
end

-- The listener of MidiManager, which passes the events on to the callback of the app
function before(hook, param)
    local method = hook:getMethodName()
    if method ~= 'onDeviceAdded' and method ~= 'onDeviceRemoved' and method ~= 'onDeviceStatusChanged' then
        return false
    end
    local info = param:getArgument(0)
    if info ~= nil and method == 'onDeviceStatusChanged' then
        info = info:getDeviceInfo()
    end
    if not hiddendevice(param, info) then
        return false
    end
    param:setResult(nil)
    return true
end

function after(hook, param)
    local method = hook:getMethodName()
    local result = param:getResult()
    if result == nil or method ~= 'getDevices' and method ~= 'getDevicesForTransport' then
        return false
    end
    local devices = (method == 'getDevices' and result or result:toArray())
    local kept = {}
    for index = 1, devices['length'] do
        if not hiddendevice(param, devices[index]) then
            kept[#kept + 1] = devices[index]
        elseif method == 'getDevicesForTransport' then
            result:remove(devices[index]) -- A set MidiManager made for this call
        end
    end
    if #kept == devices['length'] then
        return false
    end
    if method == 'getDevices' then
        local fake = luajava.bindClass('java.lang.reflect.Array'):newInstance(
                param:findClass('android.media.midi.MidiDeviceInfo'), #kept)
        for index = 1, #kept do
            fake[index] = kept[index]
        end
        param:setResult(fake)
    end
    return true, tostring(devices['length']), tostring(#kept)
end
