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

-- The mobile country and network code of the configuration of the app (Configuration.mcc and mnc), which apps read
-- and select resources by, like of a country or operator: those of the operator chosen in Mobile operator of Fake
-- values, else of the test network, MCC 001 and MNC 01, like the getters of test_network give them. Without a SIM they
-- are 0, which stays, like test_network leaves the codes empty then. Android writes an MNC of 00 as MNC_ZERO, since 0
-- is no MNC.
-- The configuration of the launch (bindApplication) is made from its parcel before the hooks are there, and so are the
-- resources of the system and of the app, which have it: once when the hooks are installed (the field hook of
-- Resources.mSystem) they get the codes by updateConfiguration, like locale pushes the languages, and from then on the
-- codes are faked where the resources get a configuration (ResourcesImpl.updateConfiguration, also when they are made),
-- as a copy, since the caller keeps its own.
-- The configuration of the process, which apps read by reflection (ActivityThread.mConfiguration, of
-- ConfigurationController from Android 12, and ResourcesManager.mResConfiguration), gets them once too (see
-- processcodes): each later one comes from its parcel, like the one of the activity manager.
-- The configuration of the first activity can be read from its parcel while the hooks are being installed, so the one of
-- its display (Display.getDisplayAdjustments, hidden, but for every app) gets the codes when an app reads it.

local MNC_ZERO = 0xffff

-- The operator of the setting sim.operator (Fake values, Mobile operator), its MCC, MNC, country, carrier id, carrier
-- id of the codes alone, carrier name and name separated by tabs (see Operators): a table of those, the ids numbers and
-- the carrier name nil for an unknown carrier (-1), nil without one, or for a value which is not so
function chosen(param)
    local value = param:getSetting('sim.operator')
    if value == nil then
        return nil
    end
    local mcc, mnc, country, carrier, codes, carriername, name = string.match(value,
        '^(%d%d%d)\t(%d%d%d?)\t(%l%l)\t(%-?%d+)\t(%-?%d+)\t([^\t]*)\t([^\t]+)$')
    if mcc == nil or string.match(name, '^%s*$') ~= nil or (carrier == '-1') ~= (carriername == '') then
        return nil
    end
    return { mcc = mcc, mnc = mnc, country = country, carrier = tonumber(carrier), codes = tonumber(codes),
             carriername = (carriername ~= '' and carriername or nil), name = name }
end

-- The fake codes of a configuration, nil when they stay
function fakecodes(param, configuration)
    if configuration == nil or (configuration.mcc == 0 and configuration.mnc == 0) then
        return nil
    end
    local operator = chosen(param)
    local mcc = operator == nil and 1 or tonumber(operator.mcc)
    local mnc = operator == nil and 1 or tonumber(operator.mnc)
    if mnc == 0 then
        mnc = MNC_ZERO
    end
    if configuration.mcc == mcc and configuration.mnc == mnc then
        return nil
    end
    return mcc, mnc
end

-- The configuration the resources get (ResourcesImpl.updateConfiguration and updateConfigurationImpl)
function before(hook, param)
    if string.find(hook:getMethodName(), 'updateConfiguration', 1, true) ~= 1 then
        return false
    end
    local configuration = param:getArgument(0)
    local mcc, mnc = fakecodes(param, configuration)
    if mcc == nil then
        return false
    end
    local old = configuration.mcc .. ' ' .. configuration.mnc
    local copy = luajava.newInstance('android.content.res.Configuration', configuration)
    copy.mcc = mcc
    copy.mnc = mnc
    param:setArgument(0, copy)
    return true, old, mcc .. ' ' .. mnc
end

-- The resources of the system and of the app, made before the hooks: their configuration with the fake codes, as a copy
-- like the system gives one, which passes the hook of updateConfiguration with them already; whether one changed
function push(param)
    local ok, changed = pcall(param.unhooked, param, function()
        local changed = false
        local all = { luajava.bindClass('android.content.res.Resources'):getSystem(),
                      param:getApplicationContext():getResources() }
        for _, resources in ipairs(all) do
            local configuration = resources:getConfiguration()
            local mcc, mnc = fakecodes(param, configuration)
            if mcc ~= nil then
                local copy = luajava.newInstance('android.content.res.Configuration', configuration)
                copy.mcc = mcc
                copy.mnc = mnc
                resources:updateConfiguration(copy, nil)
                changed = true
            end
        end
        return changed
    end)
    return ok and changed
end

-- The field of a class, also a private one, nil when there is none
function declared(class, name)
    -- Lua sees a Class as its static members, so the methods of Class get the class as the object
    local fields = luajava.bindClass('java.lang.Class').getDeclaredFields(class)
    for index = 1, fields['length'] do
        if fields[index]:getName() == name then
            fields[index]:setAccessible(true)
            return fields[index]
        end
    end
    return nil
end

-- The configurations of the process, which are its own and not of a caller, with the fake codes in place; each apart, as
-- a version can lack one of them
function processcodes(param)
    local function fake(class, name, owner)
        pcall(function()
            local found = luajava.bindClass(class)
            local object = owner(found)
            local field = object and declared(found, name)
            local configuration = field and field:get(object)
            local mcc, mnc = fakecodes(param, configuration)
            if mcc ~= nil then
                configuration.mcc = mcc
                configuration.mnc = mnc
            end
        end)
    end
    local thread = function(class) return class:currentActivityThread() end
    fake('android.app.ActivityThread', 'mConfiguration', thread)
    fake('android.app.ConfigurationController', 'mConfiguration', function()
        local class = luajava.bindClass('android.app.ActivityThread')
        local field = declared(class, 'mConfigurationController')
        return field and field:get(thread(class))
    end)
    fake('android.app.ResourcesManager', 'mResConfiguration', function(class) return class:getInstance() end)
end

-- A configuration made from its parcel (Configuration.CREATOR.createFromParcel) or read into one which is there already
-- (readFromParcel), like the one in the information of a task (TaskInfo), the one of a display
-- (DisplayAdjustments.getConfiguration), and once the field hook, which leaves the field
function after(hook, param)
    if hook:getMethodName() == '#mSystem' then
        push(param)
        processcodes(param)
        return false
    end
    local configuration = param:getResult()
    if hook:getMethodName() == 'readFromParcel' then
        configuration = param:getThis()
    end
    local mcc, mnc = fakecodes(param, configuration)
    if mcc == nil then
        return false
    end
    local old = configuration.mcc .. ' ' .. configuration.mnc
    configuration.mcc = mcc
    configuration.mnc = mnc
    return true, old, mcc .. ' ' .. mnc
end
