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

-- The shell commands of the system services, which the program cmd runs (Run.Commands blocks it), apps can send
-- themselves by the binder of a service (SHELL_COMMAND_TRANSACTION, '_CMD'): many services answer any caller, like
-- package with the list of packages and activity with the configuration of the device. A restricted app gets the
-- refusal of a service without shell commands of its own (Binder.onShellCommand): -1 to its result receiver, then
-- the SecurityException in the reply, and nothing written to its output.
-- shortcut: the result receiver gets -1 on this thread, where a service sends it on a binder thread; upgrade should
-- apps tell them apart.
local SHELL_COMMAND_TRANSACTION = 1598246212

-- BinderProxy.transact runs for every binder call, so the hook runs for this code only
function filter(hook)
    return { tostring(SHELL_COMMAND_TRANSACTION) }
end

function before(hook, param)
    if param:getArgument(0) ~= SHELL_COMMAND_TRANSACTION then
        return false
    end
    local data = param:getArgument(1)
    local reply = param:getArgument(2)
    -- The command, as the service reads it (Binder.onTransact): the descriptors of in, out and err, the arguments,
    -- the shell callback and the result receiver
    local command = nil
    if data ~= nil then
        pcall(function()
            local at = data:dataPosition()
            data:setDataPosition(0)
            for _ = 1, 3 do
                local fd = data:readFileDescriptor()
                if fd ~= nil then
                    fd:close()
                end
            end
            local args = data:createStringArray()
            luajava.bindClass('android.os.ShellCallback').CREATOR:createFromParcel(data)
            local receiver = luajava.bindClass('android.os.ResultReceiver').CREATOR:createFromParcel(data)
            data:setDataPosition(at)
            command = (args ~= nil and args['length'] > 0 and args[1] or '')
            if receiver ~= nil then
                receiver:send(-1, nil)
            end
        end)
    end
    if reply ~= nil then
        reply:writeException(luajava.newInstance('java.lang.SecurityException', 'Shell commands are only callable by ADB'))
    end
    param:setResult(true)
    return true, command, nil
end
