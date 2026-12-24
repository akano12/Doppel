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

-- The Bluetooth devices the device plays on or records with, by the classes of audio and calls, which tell them to every
-- app without a permission, unlike the ones of Bluetooth: their names, often with the one of a person, like Max's
-- AirPods, and up to Android 13 also their addresses (AudioDeviceInfo). The devices stay, since apps choose where to
-- play by their type; the name becomes the one Android gives a device without a name: the model for AudioDeviceInfo, and
-- for the routes of MediaRouter and MediaRouter2 and the endpoints of calls (CallEndpoint) the text Android describes a
-- Bluetooth route with. The audio state of a call (CallAudioState), which apps with calls of their own get, keeps its
-- route, without the devices behind it, like Android makes one for a route alone.
-- shortcut: the id of a route of MediaRouter2, which up to Android 13 is the address of the device, stays, since Android
-- finds the route by it; only apps with the permission of Bluetooth get such routes, the others get one default route.
-- shortcut: AudioDevicePort, a hidden class below AudioDeviceInfo, keeps the values; hook it when apps are seen
-- reading them there.

-- The address Android gives for one it hides, and the types of AudioDeviceInfo and MediaRoute2Info for Bluetooth: SCO,
-- A2DP, hearing aid, and of LE Audio headset, speaker and broadcast
local ANONYMOUS = '02:00:00:00:00:00'
local TYPES = { [7] = true, [8] = true, [23] = true, [26] = true, [27] = true, [30] = true }

-- The text Android describes a Bluetooth route with, like Bluetooth audio, in the language of the system
function described()
    local resources = luajava.bindClass('android.content.res.Resources'):getSystem()
    local id = resources:getIdentifier('bluetooth_a2dp_audio_route_name', 'string', 'android')
    return id ~= 0 and resources:getString(id) or 'Bluetooth'
end

-- What a class calls the name in its text, and whether an object of it is a Bluetooth device
local CLASSES = {
    ['android.media.AudioDeviceInfo'] = { bluetooth = function(device) return TYPES[device:getType()] end },
    ['android.media.MediaRoute2Info'] = { label = 'name=', name = 'getName',
        bluetooth = function(route) return TYPES[route:getType()] end },
    ['android.telecom.CallEndpoint'] = { label = 'Name: ', name = 'getEndpointName',
        bluetooth = function(endpoint) return endpoint:getEndpointType() == 2 end }
}

-- The text of an object with the fake name, and without an address
function renamed(param, object, class, text, fake)
    local name = param:unhooked(function()
        return tostring(object[class.name](object))
    end)
    local first, last = string.find(text, class.label .. name, 1, true)
    if first ~= nil then
        text = string.sub(text, 1, first - 1) .. class.label .. fake .. string.sub(text, last + 1)
    end
    return (string.gsub(text, '%x%x:%x%x:%x%x:%x%x:%x%x:%x%x', ANONYMOUS))
end

function after(hook, param)
    local result = param:getResult()
    if result == nil then
        return false
    end
    local method = hook:getMethodName()

    if hook:getClassName() == 'android.media.AudioRoutesInfo' then
        -- What the audio service tells MediaRouter; without a name there is no Bluetooth device
        if result.bluetoothName == nil then
            return false
        end
        local old, fake = tostring(result.bluetoothName), described()
        if old == fake then
            return false
        end
        result.bluetoothName = fake
        return true, old, fake
    end

    if hook:getClassName() == 'android.telecom.CallAudioState' then
        if result:getActiveBluetoothDevice() == nil and result:getSupportedBluetoothDevices():isEmpty() then
            return false
        end
        param:setResult(luajava.newInstance('android.telecom.CallAudioState', result:isMuted(), result:getRoute(),
            result:getSupportedRouteMask()))
        return true
    end

    local object, class = param:getThis(), CLASSES[hook:getClassName()]
    if not class.bluetooth(object) then
        return false
    end
    local old, fake = tostring(result), nil
    if class.name == nil then
        -- No address, like of the devices which have none
        fake = (method == 'getAddress' and '' or luajava.bindClass('android.os.Build').MODEL)
    elseif method == 'getAddress' then
        fake = ANONYMOUS
    elseif method == 'toString' then
        fake = renamed(param, object, class, old, described())
    else
        fake = described()
    end
    if fake == old then
        return false
    end
    param:setResult(fake)
    return true, old, fake
end
