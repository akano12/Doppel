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

-- The status of wireless displays (Miracast), which any app gets without a permission: from the display service
-- (DisplayManager.getWifiDisplayStatus, hidden) and from the broadcast ACTION_WIFI_DISPLAY_STATUS_CHANGED, which
-- MediaRouter makes routes of. It has the display the screen is cast to and the displays the user connected to before
-- or which a scan found, with their names and addresses. The app gets the status without displays, like on a device
-- whose screen was never cast; whether the device supports it (the feature state) and is scanning stay. The status is
-- read from its parcel and made again by its creator, since its constructor and fields are hidden: the layout is the
-- same from AOSP pie to android16 (writeToParcel of WifiDisplayStatus and WifiDisplaySessionInfo).

local NOT_CONNECTED = 0 -- WifiDisplayStatus.DISPLAY_STATE_NOT_CONNECTED
-- The position of the status in the parcel, see before; the runtime of a script is per hook and thread
local start = nil

function before(hook, param)
    start = param:getArgument(0):dataPosition()
    return false
end

function after(hook, param)
    local from = start
    start = nil
    local parcel = param:getArgument(0)
    if from == nil or param:getResult() == nil then
        return false
    end

    local position = parcel:dataPosition()
    parcel:setDataPosition(from)
    local feature = parcel:readInt()
    local scan = parcel:readInt()
    local state = parcel:readInt()
    local active = parcel:readInt()
    local displays = (active == 0 and parcel:readInt() or nil)
    parcel:setDataPosition(position)
    if state == NOT_CONNECTED and active == 0 and displays == 0 then
        return false
    end

    local clean = luajava.bindClass('android.os.Parcel'):obtain()
    clean:writeInt(feature)
    clean:writeInt(scan)
    clean:writeInt(NOT_CONNECTED)
    clean:writeInt(0) -- no active display
    clean:writeInt(0) -- no displays
    -- new WifiDisplaySessionInfo(): client, session id 0, empty group id, passphrase and address
    clean:writeInt(1)
    clean:writeInt(0)
    clean:writeString('')
    clean:writeString('')
    clean:writeString('')
    clean:setDataPosition(0)
    local creator = param:getThis()
    local status = param:unhooked(function()
        return creator:createFromParcel(clean)
    end)
    clean:recycle()
    param:setResult(status)
    return true, 'state=' .. state .. (displays and ' displays=' .. displays or ''), 'state=' .. NOT_CONNECTED
end
