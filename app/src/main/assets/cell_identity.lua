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

-- Copyright 2017-2019 Marcel Bokhorst (M66B)

-- The cell of ITelephony.getCellLocation from Android 11, which TelephonyManager.getCellLocation makes a CellLocation
-- of (it does not expect null): the empty cell the phone service gives an app without location access, of CDMA on a
-- CDMA phone, else of GSM (PhoneInterfaceManager.getCellLocation, Android 11 to 16)
function after(hook, param)
    local result = param:getResult()
    if result == nil then
        return false
    end
    local kind = 'android.telephony.CellIdentityGsm'
    if param:isInstance(result, 'android.telephony.CellIdentityCdma') then
        kind = 'android.telephony.CellIdentityCdma'
    end
    local fake = luajava.newInstance(kind)
    if fake:equals(result) then
        return false
    end
    param:setResult(fake)
    return true
end
