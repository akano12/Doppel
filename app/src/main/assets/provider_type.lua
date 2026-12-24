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

-- The type of a uri (ContentResolver.getType) needs no permission, and two providers look in their data for it: the
-- contacts provider for an entry of a contact (content://com.android.contacts/data/1), whose type tells what it is, like
-- a phone number or the profile of a messenger, and MmsProvider for a part of a multimedia message
-- (content://mms/part/1). An app which asks for one id after the other counts them, and learns which messengers the
-- contacts of the user are in. Such an entry or part has the type of one which is not there: none, or */*. From Android 14
-- an app without the permission gets the same types from getTypeAnonymous, which neither provider changes.
-- With contacts.starred, an entry of a contact which the queries keep keeps its type (see contentresolver_query).
-- ContentResolver and ContentProviderClient end in these calls of the binder of the provider or, for a provider the app
-- does not use yet, of ActivityManager, which answer or, as of Android 11, call back with a bundle.

-- The provider of each variant, the folder of its rows as a pattern and the type of a row which is not there
local ROWS = {
    contacts = { authority = 'com.android.contacts', path = '^/+data/+%d+/*$' },
    mmssms = { authority = 'mms', path = '^/+part/+%d+/*$', missing = '*/*' },
}
-- ContentResolver.REMOTE_CALLBACK_RESULT
local RESULT = 'result'

-- The index of the argument of a type, nil when the method has none
function argumentof(hook, class)
    local types = hook:getParameterTypes()
    for index = 1, types['length'] do
        if types[index] == class then
            return index - 1
        end
    end
    return nil
end

-- Whether the queries of the app find the entry of a contact, which are hooked too and filter the same way
function kept(param, uri)
    local starred = param:getSetting('contacts.starred')
    if starred ~= '0' and starred ~= '1' then
        return false
    end
    local ok, found = pcall(function()
        local resolver = param:getApplicationContext():getContentResolver()
        local cursor = resolver:query(uri, nil, 'starred = ' .. starred, nil, nil)
        if cursor == nil then
            return false
        end
        local count = cursor:getCount()
        cursor:close()
        return count > 0
    end)
    return ok and found
end

function before(hook, param)
    local variant = string.match(hook:getName(), '/(.*)$')
    local rows = ROWS[variant]
    local uri = param:getArgument(argumentof(hook, 'android.net.Uri'))
    if uri == nil or uri:getAuthority() == nil or uri:getPath() == nil then
        return false
    end
    -- Without the user in front, like 0@com.android.contacts
    local authority = string.gsub(uri:getAuthority(), '^.*@', '')
    if authority ~= rows.authority or not string.match(uri:getPath(), rows.path) then
        return false
    end
    if variant == 'contacts' and kept(param, uri) then
        return false
    end

    local callback = argumentof(hook, 'android.os.RemoteCallback')
    if callback ~= nil then
        callback = param:getArgument(callback)
        if callback == nil then
            return false
        end
        local bundle = luajava.newInstance('android.os.Bundle')
        bundle:putString(RESULT, rows.missing)
        callback:sendResult(bundle)
        param:setResult(nil)
        return true
    end
    param:setResult(rows.missing)
    return true
end
