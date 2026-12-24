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

-- The version of the media database (MediaStore.getVersion) has a random id of the database, like
-- 1404:5f0c1a2e-..., which every app gets from Android 10 without a permission, the same in all of them until the
-- storage of the media provider is cleared. The updated media provider of Android 15 gives apps which target Android 16
-- a hash of the id and the app instead; so do these: an id made of the real one, which no app can find from it, and the
-- app. It stays as long as the real one does, so an app still sees when it has to read the media again.
-- All ways to the provider end in the call of its proxy, whose arguments differ per version:
-- (..., authority, method, arg, extras).
-- shortcut: the generation of the database (MediaStore.getGeneration), a count of its changes which is the same in all
-- apps too, stays, since apps compare it with the one of each file to find the changed ones.
local TEXT = 'android.intent.extra.TEXT'

function after(hook, param)
    local count = hook:getParameterTypes()['length']
    local result = param:getResult()
    if result == nil or param:getArgument(count - 3) ~= 'get_version' then
        return false
    end
    -- Without the user, like 0@media, which apps can add for their own user
    local authority = param:getArgument(count - 4)
    if type(authority) ~= 'string' or string.gsub(authority, '^.*@', '') ~= 'media' then
        return false
    end
    local version = result:getString(TEXT)
    local number, id = string.match(version or '', '^(%d+:)(%x+%-%x+%-%x+%-%x+%-%x+)$')
    if id == nil then
        return false
    end
    -- The text goes to Java as its bytes
    local made = luajava.bindClass('java.util.UUID'):nameUUIDFromBytes(id .. '/' .. param:getPackageName()):toString()
    -- A random id, like the real one, has the version 4 where one made of a name has 3
    local fake = number .. string.sub(made, 1, 14) .. '4' .. string.sub(made, 16)
    result:putString(TEXT, fake)
    return true
end
