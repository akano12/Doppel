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

-- The displays other than the screens of the device tell that the user casts or mirrors the screen: a TV or monitor
-- (HDMI, USB-C), a wireless display (Miracast) and the public virtual displays of other apps, like of screen sharing
-- (Presentation, DisplayManager.getDisplays, MediaRouter). Those are left out of the displays the app is told of, as if
-- the device had its screens only; a screen of the device (TYPE_INTERNAL, like the second screen of a foldable), a
-- display the app made itself and a display the app is shown on stay, since the app runs there. The ids come from
-- the display service (getDisplayIds) and from the events of its callback, from Android 17 also from its snapshots,
-- which fill the cache of ids of DisplayManagerGlobal; an event of a display left out is not delivered, also its
-- removal, which is told apart from that of a display the app was told of by what the script decided before.
-- shortcut: a display the app asks for by its id, which it can only guess (they count up from 0), is still found
-- (getDisplayInfo), since the app could be shown on it; so is the arrangement of displays of the desktop
-- (onTopologyChanged, Android 16+), which only apps with access to the desktop get.

local DEFAULT_DISPLAY = 0 -- Display.DEFAULT_DISPLAY
local TYPE_INTERNAL = 1 -- Display.TYPE_INTERNAL

-- Whether the app is told of a display: by what the script decided before when the display is gone, the default
-- display and the screens of the device, those of the app and those it is shown on. Fields the hidden API rules
-- refuse read as nil, which keeps the display: the script then hides less, never a display of the app.
function shown(param, id)
    if id == DEFAULT_DISPLAY then
        return true
    end
    local key = 'display.shown.' .. id
    local result = param:unhooked(function()
        local global = luajava.bindClass('android.hardware.display.DisplayManagerGlobal'):getInstance()
        local info = global:getDisplayInfo(id)
        if info == nil then
            return nil -- gone
        end
        local uid = param:getUid()
        if info.type == nil or info.type == TYPE_INTERNAL or info.ownerUid == nil or info.ownerUid == uid then
            return true
        end
        if global.isUidPresentOnDisplay == nil then
            -- Android 9 refuses it to apps (hidden API): the displays of the activities of the process instead
            return activityOn(id)
        end
        return global:isUidPresentOnDisplay(uid, id)
    end)
    if result == nil then
        -- A display which is gone: as it was decided, and hidden when the app was never told of it
        return (param:getValue(key, nil) == true)
    end
    param:putValue(key, result, nil)
    return result
end

-- Whether an activity of the process is on the display, or true when the activities cannot be read
function activityOn(id)
    local thread = luajava.bindClass('android.app.ActivityThread'):currentActivityThread()
    local records = thread and thread.mActivities
    if records == nil then
        return true
    end
    local iterator = records:values():iterator()
    while iterator:hasNext() do
        local activity = iterator:next().activity
        if activity == nil then
            return true
        end
        local manager = activity:getWindowManager()
        if manager ~= nil and manager:getDefaultDisplay():getDisplayId() == id then
            return true
        end
    end
    return false
end

-- The ids of an int[] which the app is told of, a new array, or nil when all are
function filtered(param, ids)
    if ids == nil then
        return nil
    end
    local kept = {}
    local length = ids['length']
    for index = 1, length do
        if shown(param, ids[index]) then
            kept[#kept + 1] = ids[index]
        end
    end
    if #kept == length then
        return nil
    end
    local result = luajava.bindClass('java.lang.reflect.Array'):newInstance(
            luajava.bindClass('java.lang.Integer').TYPE, #kept)
    for index = 1, #kept do
        result[index] = kept[index]
    end
    return result
end

function before(hook, param)
    local method = hook:getMethodName()
    if method == 'onDisplayEvent' then
        -- An event of a display left out is not delivered
        local id = param:getArgument(0)
        if not shown(param, id) then
            param:setResult(nil)
            return true, tostring(id), nil
        end
    elseif method == 'onDisplaySnapshot' then
        local changed = false
        for index = 0, 1 do
            local ids = filtered(param, param:getArgument(index))
            if ids ~= nil then
                param:setArgument(index, ids)
                changed = true
            end
        end
        return changed
    end
    return false
end

function after(hook, param)
    if hook:getMethodName() ~= 'getDisplayIds' then
        return false
    end
    local result = param:getResult()
    local ids = filtered(param, result)
    if ids == nil then
        return false
    end
    param:setResult(ids)
    return true, tostring(result['length']), tostring(ids['length'])
end
