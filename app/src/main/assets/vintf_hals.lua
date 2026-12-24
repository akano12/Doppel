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

-- The hardware services (HALs) of the device in VintfObject, a hidden test API which every app reaches on Android 9 and
-- 10, and later ones where the hidden API rules let them. Those of makers, like vendor.qti.hardware.fm@1.0 and
-- vendor.samsung.hardware.radio@2.0, name the maker and the chip; the ones of Android itself stay, which every device
-- has. The files behind it are hidden by hardware_files.
function after(hook, param)
    local result = param:getResult()
    if result == nil then
        return false
    end
    local report = (hook:getMethodName() == 'report')
    local kept = {}
    for index = 1, result.length do
        local text = result[index]
        local vendor
        if report then
            -- The manifests and matrices as XML: the ones of the device, not those of the framework
            vendor = (string.find(text, '^%s*<[%w-]+[^>]*type="device"') ~= nil)
        else
            vendor = (string.find(text, 'android.', 1, true) ~= 1)
        end
        if not vendor then
            kept[#kept + 1] = text
        end
    end
    if #kept == result.length then
        return false
    end
    local fake = luajava.bindClass('java.lang.reflect.Array'):newInstance(luajava.bindClass('java.lang.String'), #kept)
    for index = 1, #kept do
        fake[index] = kept[index]
    end
    param:setResult(fake)
    return true
end
