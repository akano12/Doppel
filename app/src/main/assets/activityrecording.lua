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

-- The Recording API on mobile (FitnessLocal and LocalRecordingClient) records steps, distance and calories in the
-- background, data which Google requires ACTIVITY_RECOGNITION to record or read because it derives from activity
-- recognition. While Determine.Activity is restricted, a subscription succeeds without being registered, and a read
-- succeeds without data, like a device which counts no steps; an app without the permission, or with Play services
-- missing, to be updated or disabled, gets the failure of Play services, like without Doppel. The task is completed
-- at once, where Play services completes it after its call, like the requests of activity updates (see
-- activityrecognition_getclient).
-- The parameter is not named hook, the function to hook a method is.

-- The results of isGooglePlayServicesAvailable for which the library does not call Play services: missing, to be
-- updated, disabled and invalid
local UNAVAILABLE = { [1] = true, [2] = true, [3] = true, [9] = true }

-- Whether the app lacks the permission of activity recognition, which the Recording API requires: from Android 10 the
-- one of Android, before 10 the one of Play services, like the requests of activity updates
local function denied(param)
    local context = param:getApplicationContext()
    local permission = (luajava.bindClass('android.os.Build$VERSION').SDK_INT >= 29 and
            'android.permission.ACTIVITY_RECOGNITION' or
            'com.google.android.gms.permission.ACTIVITY_RECOGNITION')
    return param:unhooked(function()
        return context:checkSelfPermission(permission) ~= 0
    end)
end

-- Whether Play services is unavailable or too old for the Recording API, in which case the real call keeps its
-- failure. The check is not unhooked, so it agrees with what GoogleApiAvailability tells the app; without the class,
-- which R8 can remove, the call goes on.
local function refused(param)
    if denied(param) then
        return true
    end
    local context = param:getApplicationContext()
    local ok, status = pcall(function()
        local availability = param:findClass('com.google.android.gms.common.GoogleApiAvailability')
        local min = param:findClass('com.google.android.gms.fitness.LocalRecordingClient').LOCAL_RECORDING_CLIENT_MIN_VERSION_CODE
        return availability:getInstance():isGooglePlayServicesAvailable(context, min)
    end)
    return ok and UNAVAILABLE[status] == true
end

-- A successful subscription is not registered, and a successful read has no data: empty data sets and buckets, in a
-- successful response, like a subscription which recorded nothing. Failures stay those of Play services, and a request
-- which cannot be faked runs like without the hook.
function before(hook, param)
    local method = hook:getMethodName()
    if (method ~= 'subscribe' and method ~= 'readData') or refused(param) then
        return false
    end

    local ok, result = pcall(function()
        local tasks = param:findClass('com.google.android.gms.tasks.Tasks')
        if method == 'subscribe' then
            return tasks:forResult(nil)
        end
        local status = luajava.new(param:findClass('com.google.android.gms.common.api.Status'), 0)
        local data = luajava.new(param:findClass('com.google.android.gms.fitness.result.DataReadResult'),
                luajava.newInstance('java.util.ArrayList'),
                luajava.newInstance('java.util.ArrayList'), status)
        local response = luajava.new(
                param:findClass('com.google.android.gms.fitness.result.LocalDataReadResponse'), data)
        return tasks:forResult(response)
    end)
    if not ok then
        return false
    end
    param:setResult(result)
    return true, method
end
