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

-- The security state of the device (SecurityStateManager, Android 15 and later) has the version of each app which can
-- be the WebView, like the beta of Chrome, and an empty one for those which are not installed: so have the hidden ones
function after(hook, param)
    local state = param:getResult()
    if state == nil then
        return false
    end
    local names = {}
    local iterator = state:keySet():iterator()
    while iterator:hasNext() do
        names[#names + 1] = iterator:next()
    end
    local changed = false
    for _, name in ipairs(names) do
        -- The other keys, like system_spl, have no dot
        if string.find(name, '.', 1, true) and state:getString(name) ~= '' and not param:isPackageVisible(name) then
            state:putString(name, '')
            changed = true
        end
    end
    return changed
end
