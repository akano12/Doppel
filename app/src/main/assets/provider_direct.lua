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

-- An app can ask a provider without ContentResolver and ContentProviderClient, whose queries the groups restrict (see
-- contentresolver_query): the hidden ContentResolver.acquireProvider gives the binder of the provider, whose query it
-- calls itself. Such a query of a restricted provider selects no rows, so the app gets the columns of the provider
-- without its data, like an empty one; aggregates count none. A provider which refuses the selection (like the search
-- of messages) or ignores it (like a lookup of a phone number) answers no rows with the columns of the app instead.
-- A query of ContentResolver or ContentProviderClient below it is restricted by the hooks of those already.
-- shortcut: the binder itself, by IBinder.transact, is out of reach of the hooks of Java

-- The authorities per variant, like restricted of contentresolver_query: of contacts not the status of the provider and
-- the directories, of calendars not the properties (time zones, see Read.Timezone)
local AUTHORITIES = {
    blockednumber = { ['com.android.blockednumber'] = true },
    calendars = { ['com.android.calendar'] = 'properties' },
    call_log = { call_log = true, call_log_shadow = true, call_composer_locations = true },
    contacts = { ['com.android.contacts'] = 'contacts', icc = true, ['com.android.simphonebook'] = true,
                 contacts = true },
    mmssms = { mms = true, sms = true, ['mms-sms'] = true, cellbroadcasts = true,
               ['com.google.android.apps.messaging.shared.datamodel.BugleContentProvider'] = true },
    voicemail = { ['com.android.voicemail'] = true },
}
local CONTACTS_KEPT = { provider_status = true, directories = true, directories_enterprise = true }
-- The projection of the app, when before changed the query, for after
local asked = nil

-- Whether a uri is of a provider the variant restricts
function restricted(variant, uri)
    local authority = uri:getAuthority()
    if authority == nil then
        return false
    end
    authority = string.gsub(authority, '^.*@', '')
    local rule = (AUTHORITIES[variant] or {})[authority]
    if rule == nil then
        return false
    end
    local segments = uri:getPathSegments()
    local first = (segments:size() > 0 and segments:get(0) or nil)
    if rule == 'contacts' then
        return first ~= nil and not CONTACTS_KEPT[first]
    elseif rule == 'properties' then
        return first ~= 'properties'
    end
    return true
end

-- Whether ContentResolver or ContentProviderClient asks: a frame of their query below this one
function resolved()
    local frames = luajava.bindClass('java.lang.Thread'):currentThread():getStackTrace()
    for index = 1, frames['length'] do
        local frame = frames[index]
        local class = frame:getClassName()
        if (class == 'android.content.ContentResolver' or class == 'android.content.ContentProviderClient') and
                frame:getMethodName() == 'query' then
            return true
        end
    end
    return false
end

function before(hook, param)
    asked = nil
    local types = hook:getParameterTypes()
    local uri, args, projection = nil, nil, nil
    for index = 1, types['length'] do
        local name = types[index]
        if name == 'android.net.Uri' then
            uri = index - 1
        elseif name == 'android.os.Bundle' then
            args = index - 1
        elseif name == 'java.lang.String[]' then
            projection = index - 1
        end
    end
    local target = (uri ~= nil and param:getArgument(uri) or nil)
    if target == nil or args == nil or not restricted(string.match(hook:getName(), '/(.*)$'), target) or resolved() then
        return false
    end
    -- A copy: the app could read its arguments back
    local bundle = param:getArgument(args)
    bundle = (bundle == nil and luajava.newInstance('android.os.Bundle') or luajava.newInstance('android.os.Bundle', bundle))
    bundle:putString('android:query-arg-sql-selection', '0')
    bundle:remove('android:query-arg-sql-selection-args')
    param:setArgument(args, bundle)
    asked = { projection = (projection ~= nil and param:getArgument(projection) or nil) }
    return true
end

-- Whether a cursor has no data: no rows, or the one row of an aggregate of no rows, whose values are null or 0
function empty(cursor)
    local count = cursor:getCount()
    if count == 0 then
        return true
    elseif count > 1 or not cursor:moveToFirst() then
        return false
    end
    for column = 0, cursor:getColumnCount() - 1 do
        if not cursor:isNull(column) and cursor:getString(column) ~= '0' then
            return false
        end
    end
    cursor:moveToPosition(-1)
    return true
end

function after(hook, param)
    local changed = asked
    asked = nil
    if changed == nil then
        return false
    end
    local cursor, columns = nil, changed.projection
    if param:getException() == nil then
        cursor = param:getResult()
        if cursor == nil or empty(cursor) then
            return false
        end
        columns = cursor:getColumnNames()
        cursor:close()
    end
    if columns == nil then
        columns = luajava.bindClass('java.lang.reflect.Array'):newInstance(luajava.bindClass('java.lang.String'), 0)
    end
    param:setResult(luajava.newInstance('android.database.MatrixCursor', columns))
    return true
end
