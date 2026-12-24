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

-- Calls which tell something about an app without naming it in their answer, asked with an object which names it, or
-- about the payment app of the user: the answer of Android for an app which is not installed (see package_probe).

-- Whether the app has met the controller of a media session, which Android tells it with its real user id, like for the
-- callbacks of its own session: it cannot get that user id of a hidden app otherwise, and refusing a controller which
-- Android trusts, like a car or a watch, would keep it from controlling the media.
-- shortcut: an app allowed to read notifications can find the user id by trying them all; upgrade when apps do
function met(param, info)
    local context = param:getApplicationContext()
    local ok, uid = pcall(param.unhooked, param, function()
        return context:getPackageManager():getPackageUid(info:getPackageName(), 0)
    end)
    return ok and uid == info:getUid()
end

-- Whether the payment app of the user is visible, by the setting which names it and which Android lets apps read
-- shortcut: none is visible while an app has the wallet role of Android 15 without that setting; upgrade with the role
-- when apps are seen asking about themselves
function payment(param)
    local component = param:unhooked(function()
        return luajava.bindClass('android.provider.Settings$Secure'):getString(
                param:getApplicationContext():getContentResolver(), 'nfc_payment_default_component')
    end)
    local packageName = (component ~= nil and string.match(component, '^[^/]+') or nil)
    return packageName ~= nil and param:isPackageVisible(packageName)
end

function after(hook, param)
    local result = param:getResult()
    if result == nil or result == false or param:getException() ~= nil then
        return false
    end

    local method = hook:getMethodName()
    if method == 'isTrustedForMediaControl' then
        local info = param:getArgument(0)
        if param:isPackageVisible(info:getPackageName()) or met(param, info) then
            return false
        end
        param:setResult(false)
        return true, info:getPackageName()
    end

    -- The languages of a keyboard, which an app can ask for with an InputMethodInfo it made or with an identifier like
    -- com.example/.Keyboard; without one Android gives those of the current keyboard
    if string.find(method, 'getEnabledInputMethodSubtypeList', 1, true) then
        local keyboard = param:getArgument(0)
        if keyboard == nil or result:size() == 0 then
            return false
        end
        local packageName = (type(keyboard) == 'string' and string.match(keyboard, '^[^/]*') or nil)
        if packageName == nil then
            packageName = keyboard:getPackageName()
        end
        if param:isPackageVisible(packageName) then
            return false
        end
        param:setResult(luajava.newInstance('java.util.ArrayList'))
        return true, packageName
    end

    -- The label, the card identifiers and the route of the payment app
    if payment(param) then
        return false
    end
    param:setResult(nil)
    return true
end
