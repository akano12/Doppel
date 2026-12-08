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

-- Copyright 2017-2019 Marcel Bokhorst (M66B)
-- Copyright 2026 akano12

-- An empty collection or array of the kind of the result, which stays when it is empty already:
-- a list, a set or an array like String[] or byte[], of the component type of the return type of the definition, or
-- the list of a ParceledListSlice
local PRIMITIVES = { byte = 'java.lang.Byte', int = 'java.lang.Integer', long = 'java.lang.Long',
                     float = 'java.lang.Float', double = 'java.lang.Double' }

function after(hook, param)
    local result = param:getResult()
    if result == nil then
        return false
    end

    local fake
    if param:isInstance(result, 'java.util.Collection') then
        if result:isEmpty() then
            return false
        end
        -- Android's ArraySet, like the concurrent camera ids, stays one, since its text is {} where a HashSet's is []
        local kind = 'java.util.ArrayList'
        if param:isInstance(result, 'android.util.ArraySet') then
            kind = 'android.util.ArraySet'
        elseif param:isInstance(result, 'java.util.Set') then
            kind = 'java.util.HashSet'
        end
        fake = emptylike(param, result, luajava.newInstance(kind))
    elseif result.length == nil and result.getList ~= nil then
        -- A ParceledListSlice of a hidden service, of a class the modules rename, like the Wi-Fi module (no Collection,
        -- no array, has getList): emptied in place, since getList gives its own list, which the manager returns
        local list = result:getList()
        if list:isEmpty() then
            return false
        end
        list:clear()
        return true
    else
        if result.length == 0 then
            return false
        end
        -- The type of the array, like java.lang.String[], or [Ljava.lang.String; of the JVM
        local returnType = hook:getReturnType()
        local component = string.match(returnType, '^(.*)%[%]$') or string.match(returnType, '^%[L(.*);$')
        local arrayClass = luajava.bindClass('java.lang.reflect.Array')
        local primitive = PRIMITIVES[component]
        fake = arrayClass:newInstance(primitive and luajava.bindClass(primitive).TYPE or luajava.bindClass(component), 0)
    end
    param:setResult(fake)
    return true
end

-- An empty collection like the one of Android: unmodifiable when Android's is, of the same kind; by the class all
-- unmodifiable ones of Collections extend, since luajava binds a class to its static members, not to its name
function emptylike(param, result, fake)
    local known, unmodifiable = pcall(function()
        return param:isInstance(result, 'java.util.Collections$UnmodifiableCollection')
    end)
    if not known or not unmodifiable then
        return fake
    end
    local collections = luajava.bindClass('java.util.Collections')
    if param:isInstance(result, 'java.util.Set') then
        return collections:unmodifiableSet(fake)
    elseif param:isInstance(result, 'java.util.List') then
        return collections:unmodifiableList(fake)
    end
    return collections:unmodifiableCollection(fake)
end
