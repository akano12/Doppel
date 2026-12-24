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

-- The audio devices as the audio service tells them (AudioDeviceAttributes), by their type, address and name: those a
-- sound plays on, from Android 13 (getDevicesForAttributesUnprotected), and those of calls, from Android 17
-- (getCommunicationDevice, getAvailableCommunicationDevices). AudioManager looks them up among the devices of the app by
-- the type and the address, so a Bluetooth device gets no address, and the name of a device without one, the model, like
-- bluetooth_audio gives them for the class of the app (AudioDeviceInfo) in the same group. The service names the devices
-- of the phone itself, like the speaker, by the real model, which Use.Tracking gives as Build.MODEL.
-- shortcut: of two Bluetooth devices of the same type, AudioManager takes the first one, upgrade with an address made up
-- for each when apps are seen with two headsets at once.

-- The types of AudioDeviceInfo for Bluetooth, the same as in bluetooth_audio, which a test compares
local TYPES = { [7] = true, [8] = true, [23] = true, [26] = true, [27] = true, [30] = true }

function after(hook, param)
    local device = param:getResult()
    if device == nil then
        return false
    end
    local made, old, new = remade(param, device, param:getThis(), hook:getGroup() == 'Read.Network' and nearby or own)
    if made == nil then
        return false
    end
    param:setResult(made)
    return true, old, new
end

function model()
    return luajava.bindClass('android.os.Build').MODEL
end

-- A Bluetooth device without its address and name; the old and the new name, nil when it stays
function nearby(param, device, real, fake)
    local role, kind, address, name = real:readInt(), real:readInt(), real:readString(), real:readString()
    if not TYPES[kind] or address == '' and (name == '' or name == model()) then
        return nil
    end
    return fields(fake, role, kind, '', name, name ~= '' and model() or '')
end

-- A device of the phone itself without the real model as its name
function own(param, device, real, fake)
    local role, kind, address, name = real:readInt(), real:readInt(), real:readString(), real:readString()
    local actual = param:unhooked(function()
        return luajava.bindClass('android.os.SystemProperties'):get('ro.product.model')
    end)
    if TYPES[kind] or name == '' or name ~= actual or name == model() then
        return nil
    end
    return fields(fake, role, kind, address, name, model())
end

-- The first fields as every version since Android 13 has them
function fields(parcel, role, kind, address, old, new)
    parcel:writeInt(role)
    parcel:writeInt(kind)
    parcel:writeString(address)
    parcel:writeString(new)
    return old, new
end

-- The object made again by the creator from the parcel of the object, of which write copies the first fields into
-- the new parcel with the fake values; nil when they stay or the new parcel does not read back whole
function remade(param, object, creator, write)
    local parcel = luajava.bindClass('android.os.Parcel')
    local real = parcel:obtain()
    local fake = parcel:obtain()
    local ok, made, old, new = pcall(function()
        param:unhooked(function()
            object:writeToParcel(real, 0)
        end)
        real:setDataPosition(0)
        local old, new = write(param, object, real, fake)
        if old == nil then
            return nil
        end
        local rest = real:dataPosition()
        fake:appendFrom(real, rest, real:dataSize() - rest)
        fake:setDataPosition(0)
        local made = param:unhooked(function()
            return creator:createFromParcel(fake)
        end)
        if fake:dataPosition() ~= fake:dataSize() then
            return nil
        end
        return made, old, new
    end)
    real:recycle()
    fake:recycle()
    -- The app gets the object of Android, the error goes to the log of the hook
    if not ok then
        error(made, 0)
    end
    return made, old, new
end
