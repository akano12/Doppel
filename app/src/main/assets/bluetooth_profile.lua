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

-- The connection to a Bluetooth profile (BluetoothAdapter.getProfileProxy), which lists the devices connected to it. The
-- lists of the public profiles are empty (see generic_empty); the hidden ones, like of keyboards and mice (HID host),
-- tethering, messages and contacts, have classes of their own per version, which apps reach with the permission of
-- Bluetooth until Android 11 and some of them later. They are not there, like on a device without the profile, so an
-- app gets no object to ask.

-- HEADSET, A2DP, HEALTH, GATT, GATT_SERVER, HID_DEVICE, HEARING_AID, LE_AUDIO and CSIP_SET_COORDINATOR of
-- BluetoothProfile; GATT and GATT_SERVER have no such connection, and Android says so itself
local PUBLIC = { [1] = true, [2] = true, [3] = true, [7] = true, [8] = true, [19] = true, [21] = true, [22] = true,
                 [25] = true }

function before(hook, param)
    if PUBLIC[param:getArgument(2)] then
        return false
    end
    param:setResult(false)
    return true
end
