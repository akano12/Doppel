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

-- Fake time zone: setting value.timezone (like Europe/Amsterdam), default UTC

function fakeid(param)
    local id = param:getSetting('value.timezone')
    if id == nil or id == '' then
        id = 'UTC'
    end
    return id
end

-- The properties with the offset of the zone, which are not set. The same names as in systemproperties_get, which a test
-- compares.
local OFFSETS = { 'persist.sys.time.offset', 'persist.sys.time.dst_offset', 'persist.sys.time.dst_transition',
                  'qemu.timezone', 'vendor.qemu.timezone' }

function fakezone(param)
    return luajava.bindClass('java.util.TimeZone'):getTimeZone(fakeid(param))
end

-- Only the property areas run the script of the hooks of opening files, and only TZ the one of getenv
-- (see XCore.getFilter)
function filter(hook)
    if hook:getMethodName() == 'open' then
        return { '/dev/__properties__/*' }
    elseif hook:getMethodName() == 'getenv' then
        return { 'TZ' }
    end
    return nil
end

-- TimeZone.setDefault: the system resets the default with null, at the start and on a time zone change, which gives the
-- zone of the device, so null gives the fake zone. A zone the app sets itself stays, like on a device without Doppel,
-- and its id is kept for the getters, which give back the zone the app set, even the zone of the device (the app knows
-- that one already); any other zone is replaced, like the real zone the process had before the hooks.
function before(hook, param)
    local method = hook:getMethodName()
    if method == 'unsetenv' then
        -- An app removing TZ gives native code the zone of the device again, since tzset then reads the system property;
        -- the fake TZ stays, so localtime of bionic, which SQLite, Flutter and JNI libraries use, keeps the fake zone.
        -- A TZ the app sets itself stays (see below).
        if param:getArgument(0) ~= 'TZ' then
            return false
        end
        param:setResult(nil)
        return true, 'TZ', fakeid(param)
    elseif method ~= 'setDefault' then
        return false
    end

    local zone = param:getArgument(0)
    if zone ~= nil then
        param:putValue('timezone.app', zone:getID(), param:getApplicationContext())
        return false
    end

    param:putValue('timezone.app', nil, param:getApplicationContext())
    local id = fakeid(param)
    param:setArgument(0, fakezone(param))
    return true, nil, id
end

function after(hook, param)
    local method = hook:getMethodName()
    if method == 'setDefault' then
        return false
    elseif method == 'open' then
        -- The property of the zone in the property area apps can read as a file, like SystemProperties.get
        -- (systemproperties_get): timezone_prop from Android 14, before that with other properties
        local id = fakeid(param)
        local names, values = { 'persist.sys.timezone' }, { id }
        for _, name in ipairs(OFFSETS) do
            names[#names + 1] = name
            values[#values + 1] = ''
        end
        local olds = param:setPropertyValues(names, values)
        for index = 1, #names do
            if olds[index] ~= nil then
                return true, olds[index], values[index]
            end
        end
        return false
    elseif method == 'getenv' then
        -- The TZ set below is not there for Java, like on a device without Doppel; a TZ the app set itself stays
        local id = fakeid(param)
        if param:getArgument(0) ~= 'TZ' or param:getResult() ~= id then
            return false
        end
        param:setResult(nil)
        return true, id, nil
    elseif method == 'environ' and hook:getClassName() == 'java.lang.ProcessEnvironment' then
        -- The names and values in turn, as bytes, of which System.getenv() makes its map, each call from Android 13
        local result = param:getResult()
        local kept = {}
        for index = 1, result['length'] - 1, 2 do
            local name = tostring(luajava.newInstance('java.lang.String', result[index]))
            local value = tostring(luajava.newInstance('java.lang.String', result[index + 1]))
            if name ~= 'TZ' or value ~= fakeid(param) then
                kept[#kept + 1] = result[index]
                kept[#kept + 1] = result[index + 1]
            end
        end
        if #kept == result['length'] then
            return false
        end
        local fake = luajava.bindClass('java.lang.reflect.Array'):newInstance(
                luajava.bindClass('java.lang.Class'):forName('[B'), #kept)
        for index = 1, #kept do
            fake[index] = kept[index]
        end
        param:setResult(fake)
        return true, string.format('%d', result['length'] / 2), string.format('%d', #kept / 2)
    elseif method == 'environ' then
        local result = param:getResult()
        local kept = {}
        for index = 1, result['length'] do
            if result[index] ~= 'TZ=' .. fakeid(param) then
                kept[#kept + 1] = result[index]
            end
        end
        if #kept == result['length'] then
            return false
        end
        local fake = luajava.bindClass('java.lang.reflect.Array'):newInstance(
                luajava.bindClass('java.lang.String'), #kept)
        for index = 1, #kept do
            fake[index] = kept[index]
        end
        param:setResult(fake)
        return true, tostring(result['length']), tostring(#kept)
    elseif method == '#defaultTimeZone' then
        -- Once, at the start: native code, like localtime of bionic, which SQLite, Flutter and JNI libraries use, takes
        -- the zone from TZ before the property of the zone, which Java hooks cannot change. A TZ the app set itself
        -- stays. System.getenv() keeps the environment of the start, so it is read before.
        -- shortcut: an app setting TZ itself without overwriting, or to the fake zone, reads no TZ back; Os.unsetenv is
        -- hooked, which keeps the fake TZ here, but native code of the app (JNI) can still change or remove TZ itself
        luajava.bindClass('java.lang.System'):getenv()
        luajava.bindClass('android.system.Os'):setenv('TZ', fakeid(param), false)
    end

    local result = param:getResult()
    local id = fakeid(param)
    if result ~= nil and (result:getID() == id
            or result:getID() == param:getValue('timezone.app', param:getApplicationContext())) then
        return false
    end

    local fake
    if hook:getClassName() == 'android.icu.util.TimeZone' then
        fake = luajava.bindClass('android.icu.util.TimeZone'):getTimeZone(id)
    else
        -- getDefault, or the process default field used by Calendar and Date
        fake = fakezone(param)
    end
    param:setResult(fake)

    if result == nil then
        return true, nil, id
    else
        return true, result:getID(), id
    end
end
