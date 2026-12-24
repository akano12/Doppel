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

-- AppSearch, the search of the device, gives apps the documents other apps share. From Android 15 the system keeps an
-- index of all apps with a launcher icon in it, with their names, and of the functions they offer (AppsIndexer), which
-- each app can read without a permission as far as Android lets it see the apps: documents of the package android, with
-- the package of an app as identifier, like com.example or com.example/function, and with a schema for each app, like
-- builtin:MobileApplication-com.example. The apps which Get.Applications hides (see package_probe) are left out.
-- shortcut: documents joined to a found one (SearchResult.getJoinedResults) stay, which are of the same app in the
-- index; upgrade when apps are seen joining documents of other apps to their own

local INDEXER = 'android'
local INDEX = '^builtin:MobileApplication%-'

-- Not the name of a package, so nothing is found under it; the answers do not name the package asked for
local NOBODY = 'android.'

-- The package a document or schema of the index is about, nil for another one
function appof(name, pattern)
    local packageName = string.match(name, pattern)
    if packageName ~= nil and string.find(packageName, '.', 1, true) then
        return packageName
    end
    return nil
end

-- Whether a document is of an app which is hidden, or about one
function hiddendocument(param, packageName, id)
    if packageName == INDEXER then
        packageName = appof(id, '^[^/]+')
    end
    return not (packageName == nil or param:isPackageVisible(packageName))
end

function before(hook, param)
    if hook:getParameterTypes()['length'] == 0 then
        return false -- The results of a page and the schemas in an answer, see after
    end
    local packageName = param:getArgument(0)
    if packageName == nil then
        return false
    end
    if packageName ~= INDEXER then
        if param:isPackageVisible(packageName) then
            return false
        end
    elseif string.find(hook:getName(), 'getByDocumentId', 1, true) then
        -- shortcut: visible apps asked for together with a hidden one are not found either, since the identifiers are
        -- the keys of the answer; upgrade when apps are seen asking for more than one at once
        local request = param:getArgument(2)
        local ids = (request ~= nil and request:getIds():toArray() or nil)
        local hidden = false
        for index = 1, (ids ~= nil and ids['length'] or 0) do
            hidden = hidden or hiddendocument(param, INDEXER, ids[index])
        end
        if not hidden then
            return false
        end
    elseif not string.find(hook:getName(), 'registerObserverCallback', 1, true) then
        return false -- The schemas of the index, see after
    end
    -- An observer of the index hears of each app installed, updated and removed
    param:setArgument(0, NOBODY)
    return true
end

function after(hook, param)
    local result = param:getResult()
    if result == nil then
        return false
    end
    local name = hook:getName()
    if string.find(name, 'getResults', 1, true) then
        local kept = luajava.newInstance('java.util.ArrayList')
        for index = 0, result:size() - 1 do
            local item = result:get(index)
            if not hiddendocument(param, item:getPackageName(), item:getGenericDocument():getId()) then
                kept:add(item)
            end
        end
        if kept:size() == result:size() then
            return false
        end
        param:setResult(kept)
        return true
    elseif not string.find(name, 'Schemas', 1, true) then
        return false
    end

    -- The schemas of an app itself can have any name, so only those of the index, which has one for each app
    local map = string.find(name, 'getPubliclyVisibleSchemas', 1, true) ~= nil
    local items = (map and result:keySet() or result):toArray()
    local hidden = {}
    local indexed = false
    for index = 1, items['length'] do
        local schema = (map and items[index] or items[index]:getSchemaType())
        indexed = indexed or string.find(schema, INDEX) ~= nil
        local packageName = appof(schema, '%-([%w_%.]+)$')
        hidden[index] = (packageName ~= nil and not param:isPackageVisible(packageName))
    end
    local changed = false
    local kept = luajava.newInstance(map and 'java.util.HashMap' or 'java.util.HashSet', result)
    for index = 1, (indexed and items['length'] or 0) do
        if hidden[index] then
            kept:remove(items[index])
            changed = true
        end
    end
    if changed then
        param:setResult(kept)
    end
    return changed
end
