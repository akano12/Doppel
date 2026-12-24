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

-- The next alarm of the user, which any app may ask for, tells when they get up. There is none, like on a device
-- without an alarm, so no time and no app which set it; the text of it in the settings is empty as well (see next_alarm
-- of settingssecure_getstring) and its broadcast is not received (see receiver_skip). The alarm itself still rings.

function after(hook, param)
    if param:getResult() == nil then
        return false
    end
    param:setResult(nil)
    return true
end
