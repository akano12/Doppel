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

-- MediaStore tells which app added each photo, video, song and download (owner_package_name, Android 10 and later), so
-- the apps which Get.Applications hides (see package_probe) own none, like Android leaves the owner of the media of an
-- uninstalled app empty (MediaProvider.orphanEntries); the media themselves stay. The column is null for them, in the
-- cursor (see OwnerCursor) and wherever the SQL of the app uses it: its selection, sort, grouping, filter of groups and
-- expressions of its projection, like MediaProvider of Android 14 and later substitutes it for apps targeting it.
-- shortcut: the folders of media can still name an app, like Pictures/WhatsApp and Android/media/<package> in
-- relative_path and _data, upgrade when apps look for apps by them

local KEYS = { 'android:query-arg-sql-selection', 'android:query-arg-sql-sort-order', 'android:query-arg-sql-group-by',
               'android:query-arg-sql-having' }
-- Lists of SQL, which MediaProvider joins with commas and prefers to the keys above (DatabaseUtils.resolveQueryArgs)
local LISTS = { 'android:query-arg-sort-columns', 'android:query-arg-group-columns' }
local COLUMN = 'owner_package_name'

-- Words of SQL after which a name is a value, like latitude in AND latitude; after other words (like AS), names,
-- values and ) a name is an alias or a type, like la in latitude la and latitude AS la
local OPERATORS = { SELECT = true, DISTINCT = true, ALL = true, WHERE = true, AND = true, OR = true, NOT = true,
                    IS = true, LIKE = true, GLOB = true, MATCH = true, REGEXP = true, BETWEEN = true, ESCAPE = true,
                    CASE = true, WHEN = true, THEN = true, ELSE = true, BY = true, ON = true, HAVING = true,
                    COLLATE = true }
-- Words which are values themselves, never an alias, like NULL in latitude IS NULL
local VALUES = { NULL = true, END = true, ISNULL = true, NOTNULL = true, CURRENT_DATE = true, CURRENT_TIME = true,
                 CURRENT_TIMESTAMP = true }
-- Whether a uri is of the media provider, also with the user in front, like 0@media; a copy of media in photo_location,
-- whose comment tells why only a user Android reads as a number counts, since a script cannot call the functions of
-- another
function media(uri)
    local authority = (uri ~= nil and uri:getAuthority() or nil)
    local user = (authority ~= nil and string.match(authority, '^(.*)@media$') or nil)
    return authority == 'media' or (user ~= nil and (pcall(function()
        return luajava.bindClass('java.lang.Integer'):parseInt(user)
    end)))
end

-- The tokens of SQL; a copy of tokenize in photo_location, comments are part of the space before a token
function tokenize(sql)
    local tokens = {}
    local index = 1
    while true do
        local start = index
        while true do
            local _, e = string.find(sql, '^%s+', index)
            if e == nil then
                _, e = string.find(sql, '^%-%-[^\n]*', index)
            end
            if e == nil and string.sub(sql, index, index + 1) == '/*' then
                _, e = string.find(sql, '*/', index + 2, true)
                e = e or #sql
            end
            if e == nil then
                break
            end
            index = e + 1
        end
        local token = { space = string.sub(sql, start, index - 1), first = index }
        local c = string.sub(sql, index, index)
        local e
        if c == '' then
            token.kind, e = 'end', index - 1
        elseif string.find(c, '[%a_\128-\255]') then
            token.kind, e = 'word', select(2, string.find(sql, '^[%w_$\128-\255]+', index))
        elseif string.find(sql, '^%.?%d', index) then
            token.kind, e = 'number', select(2, string.find(sql, '^%.?[%w.]+', index))
        elseif c == '?' then
            -- Digits only, so ?AND is ? and AND (CC_VARNUM of tokenize.c)
            token.kind, e = 'variable', select(2, string.find(sql, '^%?%d*', index))
        elseif string.find(c, '[:@$]') then
            token.kind, e = 'variable', select(2, string.find(sql, '^.[%w_$]*', index))
        elseif string.find(c, '["`[\']') then
            -- Up to the closing quote, of which a doubled one is inside
            local close = (c == '[' and ']' or c)
            local doubled
            token.kind, e = (c == "'" and 'string' or 'quoted'), index
            repeat
                e = string.find(sql, close, e + 1, true) or #sql
                doubled = (close ~= ']' and string.sub(sql, e + 1, e + 1) == close)
                if doubled then
                    e = e + 1
                end
            until not doubled
        else
            token.kind, e = 'char', index
        end
        token.text, token.last = string.sub(sql, index, e), e
        table.insert(tokens, token)
        if token.kind == 'end' then
            return tokens
        end
        index = e + 1
    end
end

-- Whether a name after a token is an alias or a type, like la in latitude la and latitude AS la; a copy of alias in
-- photo_location
function alias(before, token)
    if before == nil or token.column ~= nil or (token.kind == 'word' and VALUES[string.upper(token.text)]) or
            (token.kind ~= 'word' and token.kind ~= 'quoted' and token.kind ~= 'string') then
        return false
    end
    if before.kind == 'word' then
        return not OPERATORS[string.upper(before.text)]
    end
    return before.kind ~= 'char' or before.text == ')'
end

-- A Java array of n strings of a list, where nil is null; a copy of stringarray in photo_location
function stringarray(list, n)
    local array = luajava.bindClass('java.lang.reflect.Array'):newInstance(luajava.bindClass('java.lang.String'), n)
    for index = 1, n do
        if list[index] ~= nil then
            array[index] = list[index]
        end
    end
    return array
end

-- Whether a token is the owner column, also quoted as a name, like "owner_package_name"
function owner(token)
    return (token.kind == 'word' and string.lower(token.text) == COLUMN) or
            (token.kind == 'quoted' and string.lower(string.sub(token.text, 2, -2)) == COLUMN)
end

function named(sql)
    return sql ~= nil and string.find(string.lower(sql), COLUMN, 1, true) ~= nil
end

-- The packages of the app, which share its user id, quoted for SQL; package names have no quotes, doubled anyway
function own(param)
    local context = param:getApplicationContext()
    local packages = param:unhooked(function()
        return context:getPackageManager():getPackagesForUid(luajava.bindClass('android.os.Process'):myUid())
    end)
    local names = {}
    for index = 1, (packages ~= nil and packages['length'] or 0) do
        table.insert(names, packages[index])
    end
    if #names == 0 then
        names[1] = param:getPackageName()
    end
    return names
end

function quoted(names)
    local list = {}
    for _, name in ipairs(names) do
        table.insert(list, "'" .. (string.gsub(name, "'", "''")) .. "'")
    end
    return table.concat(list, ',')
end

-- The owner column as the app may see it: SQL which is null for the owners which are hidden, found in the media of the
-- volume of the uri, asked without the hooks and grouped by owner like MediaProvider does itself (getAllOwnerPackageNames);
-- when they cannot be read, null for all owners but the app's own packages
function ownerof(param, uri)
    local hidden = param:unhooked(function()
        local ok, names = pcall(function()
            local segments = uri:getPathSegments()
            if segments:size() == 0 then
                return nil
            end
            local files = luajava.bindClass('android.net.Uri'):parse('content://' .. uri:getEncodedAuthority() .. '/' ..
                    segments:get(0) .. '/file')
            local resolver = param:getApplicationContext():getContentResolver()
            local args = luajava.newInstance('android.os.Bundle')
            args:putString('android:query-arg-sql-group-by', COLUMN)
            local cursor = resolver:query(files, stringarray({ COLUMN }, 1), args, nil)
            if cursor == nil then
                return nil
            end
            local seen, names = {}, {}
            while cursor:moveToNext() do
                local name = cursor:getString(0)
                -- MediaProvider writes the text null for some rows it takes the owner of, which stays (see OwnerCursor)
                if name ~= nil and name ~= '' and name ~= 'null' and not seen[name] then
                    seen[name] = true
                    if not param:isPackageVisible(name) then
                        table.insert(names, name)
                    end
                end
            end
            cursor:close()
            return names
        end)
        return (ok and names or nil)
    end)
    if hidden == nil then
        local list = quoted(own(param))
        return function(column)
            return '(CASE WHEN ' .. column .. ' IN (' .. list .. ') THEN ' .. column .. ' ELSE NULL END)'
        end
    end
    if #hidden == 0 then
        return nil
    end
    local list = quoted(hidden)
    return function(column)
        return '(CASE WHEN ' .. column .. ' IN (' .. list .. ') THEN NULL ELSE ' .. column .. ' END)'
    end
end

-- SQL with every use of the owner column, also with its table in front, as the app may see it; an alias stays, and so
-- does the name of a column of a projection (item), which an expression without an alias gets from its text
function rewrite(sql, column, item)
    local tokens = tokenize(sql)
    local stop = #tokens - 1
    local aliased = false
    if item and stop >= 2 then
        local last, before = tokens[stop], tokens[stop - 1]
        if before.kind == 'word' and string.upper(before.text) == 'AS' then
            aliased, stop = true, stop - 2
        elseif alias(before, last) then
            aliased, stop = true, stop - 1
        end
    end
    local out = {}
    local changed = false
    for index, token in ipairs(tokens) do
        local previous = tokens[index - 1]
        if index <= stop and owner(token) and
                not (previous ~= nil and previous.kind == 'word' and string.upper(previous.text) == 'AS') then
            local name, space = token.text, token.space
            local table_ = tokens[index - 2]
            if previous ~= nil and previous.kind == 'char' and previous.text == '.' and previous.space == '' and
                    space == '' and table_ ~= nil and (table_.kind == 'word' or table_.kind == 'quoted') then
                table.remove(out)
                table.remove(out)
                name, space = table_.text .. '.' .. name, table_.space
            end
            table.insert(out, space .. column(name))
            changed = true
        else
            table.insert(out, token.space .. token.text)
        end
    end
    if not changed then
        return sql
    end
    local text = table.concat(out)
    if item and not aliased then
        local trimmed = string.match(sql, '^%s*(.-)%s*$')
        text = text .. ' AS "' .. string.gsub(trimmed, '"', '""') .. '"'
    end
    return text
end

-- Whether an item of a projection is the owner column alone, also with its table in front, which OwnerCursor hides,
-- and which a strict projection of MediaProvider would refuse as an expression
function plain(item)
    local tokens = tokenize(item)
    local n = #tokens - 1
    return (n == 1 and owner(tokens[1])) or
            (n == 3 and owner(tokens[3]) and tokens[2].text == '.' and tokens[2].space == '' and tokens[3].space == '')
end

-- The class of Android which asks a provider, of the resolver of a context (see asker)
local RESOLVER = 'android.app.ContextImpl$ApplicationContentResolver'
-- The projection and Bundle of the app, when before changed them, for after when the provider refuses the changed SQL
local asked = nil

-- The resolver to ask the media provider with, without the hooks; a copy of asker in photo_location, which tells why
function asker(param)
    local function framework(object)
        local ok, same = pcall(function()
            return object:getClass() == luajava.bindClass(RESOLVER)
        end)
        return ok and same
    end
    local this = param:getThis()
    if not framework(this) then
        this = param:getApplicationContext():getContentResolver()
    end
    return (framework(this) and this or nil)
end

-- The cursor or the exception of the query with the arguments of the app, unhooked; a copy of original in photo_location
function original(param, arguments)
    local this, uri, signal = asker(param), param:getArgument(0), param:getArgument(3)
    local cursor, thrown
    if this == nil then
        return nil, nil
    end
    local bundle = param:plainQueryArgs(arguments.bundle)
    local run = luajava.createProxy('java.util.function.Function', { apply = function()
        return this:query(uri, arguments.projection, bundle, signal)
    end })
    -- The exception comes wrapped in a CompletionException
    local keep = luajava.createProxy('java.util.function.BiFunction', { apply = function(value, ex)
        cursor, thrown = value, (ex ~= nil and ex:getCause() or nil)
    end })
    param:unhooked(function()
        luajava.bindClass('java.util.concurrent.CompletableFuture'):completedFuture(nil):thenApply(run):handle(keep)
    end)
    return cursor, thrown
end

function before(hook, param)
    asked = nil
    local uri = param:getArgument(0)
    if not media(uri) then
        return false
    end
    local projection = param:getArgument(1)
    local bundle = param:getArgument(2)
    local keys, lists, items = {}, {}, {}
    local any = false
    for _, key in ipairs(KEYS) do
        local value = (bundle ~= nil and bundle:getString(key) or nil)
        if named(value) then
            keys[key], any = value, true
        end
    end
    for _, key in ipairs(LISTS) do
        local value = (bundle ~= nil and bundle:getStringArray(key) or nil)
        for index = 1, (value ~= nil and value['length'] or 0) do
            if named(value[index]) then
                lists[key], any = value, true
            end
        end
    end
    for index = 1, (projection ~= nil and projection['length'] or 0) do
        local item = projection[index]
        if named(item) and not plain(item) then
            items[index], any = item, true
        end
    end
    if not any then
        return false
    end
    local column = ownerof(param, uri)
    if column == nil then
        return false
    end

    -- Copies: the app could read its arguments back, and reused ones would be changed again
    asked = { projection = projection, bundle = bundle }
    if next(keys) ~= nil or next(lists) ~= nil then
        local copy = luajava.newInstance('android.os.Bundle', bundle)
        for key, value in pairs(keys) do
            copy:putString(key, rewrite(value, column, false))
        end
        for key, value in pairs(lists) do
            local list = {}
            for index = 1, value['length'] do
                list[index] = (value[index] ~= nil and rewrite(value[index], column, false) or nil)
            end
            copy:putStringArray(key, stringarray(list, value['length']))
        end
        param:setArgument(2, copy)
    end
    if next(items) ~= nil then
        local list = {}
        for index = 1, projection['length'] do
            list[index] = (items[index] ~= nil and rewrite(items[index], column, true) or projection[index])
        end
        param:setArgument(1, stringarray(list, projection['length']))
    end
    return true
end

-- When the provider refuses the changed SQL, its message shows that SQL, with the hidden owners: the app gets the error
-- of its own arguments, and when those work, the columns of its query without rows, so no owner shows
function refused(param, ex, arguments)
    local cursor, thrown = original(param, arguments)
    if thrown ~= nil then
        thrown:setStackTrace(ex:getStackTrace())
        param:setResult(thrown)
        return true
    end
    if cursor ~= nil then
        param:unhooked(function()
            cursor:close()
        end)
    end
    local bundle = (arguments.bundle ~= nil and param:plainQueryArgs(arguments.bundle) or
            luajava.newInstance('android.os.Bundle'))
    bundle:putString('android:query-arg-sql-selection', '0')
    bundle:remove('android:query-arg-sql-selection-args')
    cursor = original(param, { projection = arguments.projection, bundle = bundle })
    if cursor ~= nil then
        param:setResult(cursor)
    end
    return true
end

function after(hook, param)
    local arguments = asked
    asked = nil
    local ex = param:getException()
    if ex ~= nil then
        return arguments ~= nil and refused(param, ex, arguments)
    end
    local result = param:getResult()
    if result == nil or not media(param:getArgument(0)) then
        return false
    end
    -- The cursor of the provider goes into the wrapper of the resolver and of a client (CursorWrapperInner), so the app
    -- gets the class of Android
    if param:isInstance(result, 'android.database.CursorWrapper') then
        local inner = result:getWrappedCursor()
        local owned = (inner ~= nil and param:withoutHiddenOwners(inner) or nil)
        if owned == nil then
            return false
        end
        local ok, done = pcall(function()
            -- Lua sees a Class as its static members, so the methods of Class get the class as the object
            local fields = luajava.bindClass('java.lang.Class').getDeclaredFields(luajava.bindClass('android.database.CursorWrapper'))
            for index = 1, fields['length'] do
                local field = fields[index]
                if field:getName() == 'mCursor' then
                    field:setAccessible(true)
                    field:set(result, owned)
                    return true
                end
            end
            return false
        end)
        if ok and done then
            return true
        end
    end
    -- A cursor of another class, or a wrapper which Android does not let change, gets the owners hidden itself
    local owned = param:withoutHiddenOwners(result)
    if owned == nil then
        return false
    end
    param:setResult(owned)
    return true
end
