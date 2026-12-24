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

-- The number of the wallpaper goes up with each wallpaper which was ever set (WallpaperManagerService), the same for all
-- apps, which may ask for it without a permission. The home screen gets 1, the first one, which a new device has, and the
-- lock screen -1, for none of its own. Android throws itself for another kind of wallpaper.
-- shortcut: an app which sets a wallpaper gets the real number from that call (setBitmap), upgrade when others than
-- wallpaper apps are seen setting one to read it
local FLAG_LOCK = 2 -- WallpaperManager

function after(hook, param)
    local result = param:getResult()
    if result == nil or result < 0 then
        return false
    end
    local fake = (param:getArgument(0) == FLAG_LOCK and -1 or 1)
    if result == fake then
        return false
    end
    param:setResult(fake)
    return true
end
