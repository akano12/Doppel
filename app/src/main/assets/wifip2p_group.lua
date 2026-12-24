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

-- A group of Wi-Fi Direct another device owns, like a television or a printer the user connected to: requestGroupInfo
-- and the broadcast CONNECTION_STATE_CHANGE give its owner with the name and the address, and its network name, which
-- ends in the name of the owner. The owner stays without its name and with the address Android gives for one it
-- hides, and the network name keeps DIRECT- and its two random characters, like of an owner without a name. The clients
-- are empty (see generic_empty), and a group this device owns has no other device in these (see wifip2pdevice_name).
-- shortcut: an app which joined a group by its network name (WifiP2pConfig.Builder) gets another name back; keep it like
-- wifip2pdevice_name does when apps are seen comparing it.
local ANONYMOUS = '02:00:00:00:00:00'

function after(hook, param)
    local group = param:getResult()
    if group == nil or group:isGroupOwner() then
        return false
    end
    local changed = false
    -- The object of the group itself, made from the parcel for the app
    local owner = group:getOwner()
    if owner ~= nil then
        if owner.deviceName ~= nil and owner.deviceName ~= '' then
            owner.deviceName = ''
            changed = true
        end
        if owner.deviceAddress ~= nil and owner.deviceAddress ~= '' and owner.deviceAddress ~= ANONYMOUS then
            owner.deviceAddress = ANONYMOUS
            changed = true
        end
    end
    local made = remade(param, group, luajava.bindClass(hook:getClassName()).CREATOR, network)
    if made == nil then
        return changed
    end
    param:setResult(made)
    return true
end

-- The network name of a group, which Android writes first on every version, without the name of its owner; the old and
-- the new name, nil when it stays
function network(param, group, real, fake)
    local name = real:readString()
    local new = string.match(name or '', '^DIRECT%-%w%w')
    if new == nil or new == name or name ~= group:getNetworkName() then
        return nil
    end
    fake:writeString(new)
    return name, new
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
