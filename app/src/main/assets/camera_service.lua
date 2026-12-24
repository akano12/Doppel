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

-- The camera service, which an app can call by its hidden binder (ICameraService), answers like on a device without
-- cameras: no cameras, no statuses for a listener, which is not added, and no combinations of cameras. A call for a
-- camera id goes to the service for an id no device has, so the app gets the answer of the service for that, with its
-- own id in the message. CameraManager and Camera call the service themselves and have hooks of their own, see internal.
local PROBE = '1234567' -- a number, since the service parses the ids as numbers (see camera2_open)
local AT = { connect = 1, connectLegacy = 1, connectDevice = 1 } -- the argument with the id, else the first
local KEY = 'camera.service'

function internal()
    local frames = luajava.bindClass('java.lang.Thread'):currentThread():getStackTrace()
    for index = 1, frames['length'] do
        local class = frames[index]:getClassName()
        if class == 'android.hardware.Camera' or string.sub(class, 1, 25) == 'android.hardware.camera2.' then
            return true
        end
    end
    return false
end

function before(hook, param)
    if internal() then
        return false
    end
    local method = hook:getMethodName()
    local array = luajava.bindClass('java.lang.reflect.Array')
    if method == 'getNumberOfCameras' then
        return false
    elseif method == 'addListener' or method == 'getConcurrentCameraIds' then
        local class = luajava.bindClass(string.sub(hook:getReturnType(), 1, -3))
        param:setResult(array:newInstance(class, 0))
        return true
    end

    local at = AT[method] or 0
    local id = param:getArgument(at)
    if id == nil then
        return false
    end
    local name, probe
    if method == 'isConcurrentSessionConfigurationSupported' then
        -- The combination names each camera with its session, the service checks them in order
        if id['length'] == 0 or id[1] == nil then
            return false
        end
        name = id[1]:getCameraId()
        local class = 'android.hardware.camera2.utils.CameraIdAndSessionConfiguration'
        probe = array:newInstance(luajava.bindClass(class), id['length'])
        for index = 1, id['length'] do
            local each = id[index]
            probe[index] = luajava.newInstance(class, PROBE, each ~= nil and each:getSessionConfiguration() or nil)
        end
    elseif type(id) == 'number' then
        name, probe = tostring(id), tonumber(PROBE)
    else
        name, probe = tostring(id), PROBE
    end
    param:putValue(KEY, name, luajava.bindClass('java.lang.Thread'):currentThread())
    param:setArgument(at, probe)
    return true
end

function after(hook, param)
    -- The count of cameras is none, after Android checked the type of camera asked for, which it refuses with an error
    if hook:getMethodName() == 'getNumberOfCameras' then
        if param:getException() ~= nil or param:getResult() == 0 or internal() then
            return false
        end
        param:setResult(0)
        return true
    end
    local thread = luajava.bindClass('java.lang.Thread'):currentThread()
    local name = param:getValue(KEY, thread)
    if name == nil then
        return false
    end
    param:putValue(KEY, nil, thread)
    local ex = param:getException()
    local message = ex ~= nil and ex:getMessage() or nil
    local at, to = string.find(message or '', PROBE, 1, true)
    if at == nil then
        return false
    end
    param:setMessage(ex, string.sub(message, 1, at - 1) .. name .. string.sub(message, to + 1))
    return true
end
