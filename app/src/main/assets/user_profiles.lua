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

-- The other users and profiles of the device, like a work profile, a private space or a second user, tell how the
-- device is used and set it apart: the app sees its own user only, like on a device with one user, and when it runs
-- in a profile also the parent of the profile.
-- UserManager.getUserProfiles and LauncherApps.getProfiles keep the user of the app, getUserCount is 1,
-- CrossProfileApps.getTargetUserProfiles has no profile to switch to, and the serial numbers of other users, which
-- getUserForSerialNumber and getSerialNumberForUser convert, are like those of users which do not exist.
-- UserManager.isUserRunning, isUserRunningOrStopping, isUserUnlocked, isQuietModeEnabled and getUserRestrictions
-- answer for a handle an app can make itself, like
-- UserHandle.of(10): they are asked about a user which does not exist, so the app gets the answer of Android for that,
-- and so are the methods of LauncherApps for a user, like getActivityList and isPackageEnabled.
-- The hidden service UserManager asks (IUserManager) has the same methods with the ids of the users.

-- The parent of the user of the app when the app runs in a profile, like a work profile, a private space or a clone,
-- else nil: a device with one user and that profile, since the profile cannot be there without its parent. From
-- Android 11 an app can tell it runs in a profile (isProfile), and its group lists the parent, the first user of
-- the group, whose profiles come after it.
-- shortcut: before Android 11 the app sees its own user only, also in a profile; upgrade with a hidden way to the group
function parentof(param, own)
    local ok, parent = pcall(function()
        local users = param:getApplicationContext():getSystemService('user')
        if not users:isProfile() then
            return nil
        end
        local group = param:unhooked(function()
            return users:getUserProfiles()
        end)
        local first
        local iterator = group:iterator()
        while iterator:hasNext() do
            local user = iterator:next()
            if not user:equals(own) and (first == nil or user:getIdentifier() < first:getIdentifier()) then
                first = user
            end
        end
        return first
    end)
    return (ok and parent or nil)
end

-- The user id no device has, Android allows far fewer users
local NOUSER = 9999

local QUESTIONS = { isUserRunning = true, isUserRunningOrStopping = true, isUserUnlocked = true,
    isQuietModeEnabled = true, getUserRestrictions = true }

-- The hidden service, of which the users are ids
local SERVICE = 'android.os.IUserManager$Stub$Proxy'

-- The argument which is a user: the first of the questions of UserManager, the UserHandle of the methods of
-- LauncherApps, like getActivityList(package, user), which give the apps and shortcuts of a profile; nil for others
function userargument(hook)
    if QUESTIONS[hook:getMethodName()] then
        return 0
    end
    if hook:getClassName() ~= 'android.content.pm.LauncherApps' then
        return nil
    end
    local types = hook:getParameterTypes()
    for index = 1, types['length'] do
        if types[index] == 'android.os.UserHandle' then
            return index - 1
        end
    end
    return nil
end

function before(hook, param)
    local index = userargument(hook)
    if index == nil then
        return false
    end
    local user = param:getArgument(index)
    local handles = luajava.bindClass('android.os.UserHandle')
    local own = luajava.bindClass('android.os.Process'):myUserHandle()
    local service = (hook:getClassName() == SERVICE)
    if service then
        if user < 0 or user >= NOUSER then
            return false -- no user has such an id
        end
        user = handles:getUserHandleForUid(user * 100000)
    end
    if user == nil or user:equals(own) then
        return false
    end
    -- The parent of the profile the app runs in stays, like for the lists
    local parent = parentof(param, own)
    if parent ~= nil and user:equals(parent) then
        return false
    end
    param:setArgument(index, service and NOUSER or handles:getUserHandleForUid(NOUSER * 100000))
    return true, tostring(user)
end

-- The times and the build of a user (UserInfo) become those of a user who never logged in; whether they were others
function unlogged(info)
    if info.creationTime == 0 and info.lastLoggedInTime == 0 and info.lastLoggedInFingerprint == nil then
        return false
    end
    info.creationTime = 0
    info.lastLoggedInTime = 0
    info.lastLoggedInFingerprint = nil
    return true
end

function after(hook, param)
    local result = param:getResult()
    local method = hook:getMethodName()
    if result == nil or param:getException() ~= nil or userargument(hook) ~= nil then
        return false
    end
    if method == 'CREATOR:createFromParcel' then
        return unlogged(result)
    end

    local own = luajava.bindClass('android.os.Process'):myUserHandle()
    local parent = parentof(param, own)
    local function shown(user)
        return user:equals(own) or (parent ~= nil and user:equals(parent))
    end
    if method == 'getUserCount' then
        local count = (parent ~= nil and 2 or 1)
        if result <= count then
            return false
        end
        param:setResult(count)
        return true, tostring(result), tostring(count)
    end
    -- The service gives and takes ids, -1 for no user
    if method == 'getUserHandle' or method == 'getUserSerialNumber' then
        local id = (method == 'getUserHandle' and result or param:getArgument(0))
        if result == -1 or shown(luajava.bindClass('android.os.UserHandle'):getUserHandleForUid(id * 100000)) then
            return false
        end
        param:setResult(-1)
        return true, tostring(result), '-1'
    end
    if method == 'getUserForSerialNumber' then
        if shown(result) then
            return false
        end
        param:setResult(nil)
        return true, tostring(result), nil
    elseif method == 'getSerialNumberForUser' then
        if result == -1 or shown(param:getArgument(0)) then
            return false
        end
        param:setResult(-1)
        return true, tostring(result), '-1'
    end

    -- Lists of UserHandle
    -- The hidden lists of the profiles of a user, which apps reach for their own user: getProfiles of UserManager and
    -- getEnabledProfiles of the users themselves (UserInfo), with the time the user was made, of the setup of the
    -- device, like getUserCreationTime gives it (0), and the time and the fingerprint of the build of the last login,
    -- like of a user who never logged in, and getProfileIds, getProfileIdsWithDisabled and getProfileIdsExcludingHidden
    -- of their ids
    local users = (hook:getClassName() == 'android.os.UserManager' or hook:getClassName() == SERVICE)
    if users and (method == 'getProfiles' or method == 'getEnabledProfiles') then
        local kept = luajava.newInstance('java.util.ArrayList')
        local changed = false
        local iterator = result:iterator()
        while iterator:hasNext() do
            local info = iterator:next()
            if info.id == own:getIdentifier() or (parent ~= nil and info.id == parent:getIdentifier()) then
                changed = unlogged(info) or changed
                kept:add(info)
            end
        end
        if kept:size() == result:size() and not changed then
            return false
        end
        param:setResult(kept)
        return true, tostring(result:size()), tostring(kept:size())
    elseif users and string.find(method, '^getProfileIds') then
        local ids = {}
        for index = 1, result['length'] do
            if result[index] == own:getIdentifier() or (parent ~= nil and result[index] == parent:getIdentifier()) then
                ids[#ids + 1] = result[index]
            end
        end
        if #ids == result['length'] then
            return false
        end
        local fake = luajava.bindClass('java.lang.reflect.Array'):newInstance(luajava.bindClass('java.lang.Integer').TYPE, #ids)
        for index = 1, #ids do
            fake[index] = ids[index]
        end
        param:setResult(fake)
        return true, tostring(result['length']), tostring(#ids)
    end

    -- The profiles to switch to are the other ones of the group, of an app in a profile its parent
    local kept = luajava.newInstance('java.util.ArrayList')
    local iterator = result:iterator()
    while iterator:hasNext() do
        local user = iterator:next()
        if shown(user) and not (method == 'getTargetUserProfiles' and user:equals(own)) then
            kept:add(user)
        end
    end
    if kept:size() == result:size() then
        return false
    end
    param:setResult(kept)
    return true, tostring(result:size()), tostring(kept:size())
end
