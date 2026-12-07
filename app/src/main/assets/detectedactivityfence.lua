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

-- Play services evaluates the activity fences of Awareness on the real activity, the state of a fence it sends to the app
-- tells whether and when the user moved, also for fences the app combines with others. The fake activity of the snapshots
-- is unknown, which never changes, so a fence of the fake activity is true of during(UNKNOWN) alone, and the others are
-- false: each primitive fence is replaced by itself AND its negation, which is false at any evaluation, or by itself OR
-- its negation, which is true, for the unknown activity of during, whose fence tells the fake activity. Combinations of
-- these fences with others keep their meaning, like a fence of an activity and a time. The callback intents and the
-- answers of queryFences, which give the state of a registered fence, then agree with the snapshots.
-- shortcut: the state of a combination of fences which are all false may stay unknown instead of false, like a device
-- which never reports such an activity; write the state too when apps read it.
-- shortcut: a fence the app makes with parceled fences, or with the fences of a version which R8 renamed, is not seen;
-- compare the parcel of the registration when apps do that.
local UNKNOWN = 4 -- DetectedActivityFence.UNKNOWN

function after(hook, param)
    local fence = param:getResult()
    local method = hook:getMethodName()
    if fence == nil or param:getException() ~= nil or
            (method ~= 'during' and method ~= 'starting' and method ~= 'stopping') then
        return false
    end

    -- The fake activity changes never, so a fence about a change is false: only a fence of the current, fake activity is
    -- true, and of the activities the app asked for only the unknown one is, by which the fake of during is chosen
    local unknown = false
    local types = param:getArgument(0)
    if method == 'during' and types ~= nil then
        for index = 1, types['length'] do
            if types[index] == UNKNOWN then
                unknown = true
                break
            end
        end
    end

    -- The class of the app, which luajava.bindClass cannot see; its static methods are called with the class first,
    -- since LuaJ takes the first argument of a call as the object. Without the class, which R8 can rename, the real
    -- fence stays.
    local ok, fake = pcall(function()
        local awareness = param:findClass('com.google.android.gms.awareness.fence.AwarenessFence')
        local fences = luajava.newInstance('java.util.ArrayList')
        fences:add(fence)
        fences:add(awareness['not'](awareness, fence))
        return awareness[unknown and 'or' or 'and'](awareness, fences)
    end)
    if not ok then
        return false
    end
    param:setResult(fake)
    return true, method
end
