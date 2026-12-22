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

-- An app past the limits of hidden APIs can ask the settings provider itself, by the binder ContentResolver gives
-- (acquireProvider), whose call and query it makes without ContentResolver, ContentProviderClient and Settings, which
-- the groups fake settings at (settingssecure_getstring): such a read is asked again through ContentResolver, so it
-- gets the same answer, faked by each group the app is restricted in, like the real ANDROID_ID would else tell the fake
-- apart. Calls of Android itself (ContentResolver, ContentProviderClient and the caches of Settings) and writes pass.
-- shortcut: a read which fails through ContentResolver runs as the app made it, upgrade when one is seen failing
-- shortcut: the binder itself, by IBinder.transact, is out of reach of the hooks of Java

-- The methods of the settings provider which read settings; up to Android 9 call has no authority, these tell it
local GETTERS = {
    GET_secure = true, GET_system = true, GET_global = true,
    LIST_secure = true, LIST_system = true, LIST_global = true,
}

-- Each group which fakes settings has the same hooks of this script, which act the same whatever their group, so only one
-- hook of each method is installed (see XCore.installMethod): each reading of a setting by Android which no cache answers
-- passes here, and walking the stack (see internal) once for each restricted group took most of its time
function shared(hook)
    return true
end

function before(hook, param)
    local types = hook:getParameterTypes()
    local count = types['length']
    local resolver = param:getApplicationContext():getContentResolver()
    local uri = luajava.bindClass('android.net.Uri')
    if hook:getMethodName() == 'call' then
        -- (..., [authority,] method, arg, extras)
        local method = param:getArgument(count - 3)
        local authority = (count >= 5 and param:getArgument(count - 4) or 'settings')
        if type(method) ~= 'string' or not GETTERS[method] or not settings(authority) or internal() then
            return false
        end
        local ok, result = pcall(function()
            return resolver:call(uri:parse('content://' .. authority), method, param:getArgument(count - 2),
                    param:getArgument(count - 1))
        end)
        if not ok then
            return false
        end
        param:setResult(result)
        return true
    end

    -- query(..., uri, projection, queryArgs, cancellationSignal)
    local target = param:getArgument(count - 4)
    if target == nil or not settings(target:getAuthority()) or internal() then
        return false
    end
    local ok, result = pcall(function()
        return resolver:query(target, param:getArgument(count - 3), param:getArgument(count - 2), nil)
    end)
    if not ok then
        return false
    end
    param:setResult(result)
    return true
end

-- Whether an authority is of the settings provider, also with a user, like 0@settings
function settings(authority)
    return type(authority) == 'string' and string.gsub(authority, '^.*@', '') == 'settings'
end

-- Whether Android asks: a frame of ContentResolver, ContentProviderClient or Settings (its caches) below this one
function internal()
    local frames = luajava.bindClass('java.lang.Thread'):currentThread():getStackTrace()
    for index = 1, frames['length'] do
        local class = frames[index]:getClassName()
        if class == 'android.content.ContentResolver' or class == 'android.content.ContentProviderClient' or
                class == 'android.provider.Settings' or string.sub(class, 1, 26) == 'android.provider.Settings$' then
            return true
        end
    end
    return false
end
