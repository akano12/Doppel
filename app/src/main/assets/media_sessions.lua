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

-- The media sessions of other apps are hidden, the app's own stay, which Android lists to the app too: a notification
-- listener gets its own session among the ones of all apps, and any app may ask for the sessions of its own package.
-- Android gives a new ArrayList of the sessions, like the one of the sessions kept. The hidden services, which the
-- managers call and apps reach by reflection, give the same: ISessionManager.getSessions the tokens of the sessions
-- (on Android 9 the binders of their controllers), and getSession2Tokens of ISessionManager (Android 10 and 11) and
-- IMediaCommunicationService (from Android 12) a list slice of Session2Tokens, whose list is filtered in it.

-- The package of a session; tokens and binders do not tell it, so their session is asked, like a MediaController does;
-- nil for a session which died
function packageof(param, session)
    local ok, name = pcall(function()
        if param:isInstance(session, 'android.media.session.MediaSession$Token') then
            return luajava.newInstance('android.media.session.MediaController', param:getApplicationContext(), session):getPackageName()
        elseif param:isInstance(session, 'android.os.IBinder') then
            return luajava.bindClass('android.media.session.ISessionController$Stub'):asInterface(session):getPackageName()
        end
        return session:getPackageName()
    end)
    return (ok and name or nil)
end

-- The sessions of a list of the own package, in a new ArrayList
function ownof(param, list, own)
    local kept = luajava.newInstance('java.util.ArrayList')
    for index = 0, list:size() - 1 do
        local session = list:get(index)
        if session ~= nil and packageof(param, session) == own then
            kept:add(session)
        end
    end
    return kept
end

function after(hook, param)
    local result = param:getResult()
    if result == nil then
        return false
    end
    local own = param:getPackageName()

    if hook:getMethodName() == 'getSession2Tokens' and string.find(hook:getClassName(), '$Stub$Proxy', 1, true) then
        local list = result:getList()
        local count = list:size()
        local kept = ownof(param, list, own)
        if kept:size() == count then
            return false
        end
        list:clear()
        list:addAll(kept)
        return true, tostring(count), tostring(kept:size())
    end
    if result:isEmpty() then
        return false
    end

    -- MediaSessionManager.getActiveSessionsForPackage: the tokens of the package asked for, which do not tell
    -- their package themselves
    -- shortcut: an ArrayList without the source of Android 17, use emptylike of generic_empty when its list is unmodifiable
    if hook:getMethodName() == 'getActiveSessionsForPackage' then
        if param:getArgument(0) == own then
            return false
        end
        param:setResult(luajava.newInstance('java.util.ArrayList'))
        return true
    end

    -- MediaSessionManager.getActiveSessions and getSession2Tokens, and ISessionManager.getSessions: a session which
    -- died tells no package and is dropped
    local count = result:size()
    local kept = ownof(param, result, own)
    if kept:size() == count then
        return false
    end
    param:setResult(kept)
    return true, tostring(count), tostring(kept:size())
end
