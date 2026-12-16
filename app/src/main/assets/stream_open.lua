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

-- On Android 9 FileInputStream, which FileReader opens too, opens its file by its native open0 (AOSP pie-release
-- FileInputStream(File), io_util_md.c fileOpen), not by IoBridge.open like from Android 10, so the hooks of open, which
-- fake files like /proc/cpuinfo, boot_id and /proc/meminfo and hide others, did not see it. The stream opens here by
-- Libcore.os.open, which runs those hooks, and answers like open0: the path without slashes at its end, read-only, not
-- a folder (EISDIR), and on failure the FileNotFoundException of open0, the path of the app with the reason
-- (io_util.c throwFileNotFoundException), without a cause, and the frames of open0: the native open0 on top of the
-- frames of FileInputStream and the app below it, without those of the hook framework between them, which
-- XParam.withoutHookFrames does not know by their obfuscated names (seen on Android 9 with LSPosed).
-- The field fd of FileInputStream, found once. Lua sees a Class as its static members, so the methods of Class get the
-- class as the object; the fields are listed, which Android does not report as a use of a hidden API (see features)
local found = {}
function streamfd(stream)
    if found.field == nil then
        found.field = false
        local fields = luajava.bindClass('java.lang.Class').getDeclaredFields(luajava.bindClass('java.io.FileInputStream'))
        for index = 1, fields['length'] do
            if fields[index]:getName() == 'fd' then
                fields[index]:setAccessible(true)
                found.field = fields[index]
            end
        end
    end
    return found.field and found.field:get(stream)
end

function before(hook, param)
    local path = param:getArgument(0)
    -- A hook of open0 which hides the file (hardware_files) threw already
    if path == nil or param:getException() ~= nil then
        return false
    end
    local fd = streamfd(param:getThis())
    -- The hook of another group opened it already
    if not fd or fd:valid() then
        return false
    end

    local os = luajava.bindClass('libcore.io.Libcore').os
    local constants = luajava.bindClass('android.system.OsConstants')
    local opened
    local ok, err = pcall(function()
        opened = os:open(string.gsub(path, '(.)/+$', '%1'), constants.O_RDONLY, 438)
    end)
    local errno
    if not ok then
        local name = string.match(tostring(err), ' failed: (E%u+) ')
        local known
        known, errno = pcall(function() return constants[name] end)
        if name == nil or not known or type(errno) ~= 'number' then
            -- Not an error of the open, like a script failing: open0 opens as without Doppel
            return false
        end
    elseif constants:S_ISDIR(os:fstat(opened).st_mode) then
        os:close(opened)
        errno = constants.EISDIR
    end
    if errno ~= nil then
        local ex = luajava.newInstance('java.io.FileNotFoundException',
                path .. ' (' .. luajava.bindClass('android.system.Os'):strerror(errno) .. ')')
        pcall(open0frames, ex)
        param:setResult(ex)
        return false
    end
    fd['setInt$'](fd, opened['getInt$'](opened))
    param:setResult(nil)
    return false
end

-- Gives an exception made here the frames of the exception of open0: the native open0, then the frames from the
-- first of FileInputStream, which called it, down; unchanged when there is none of FileInputStream
function open0frames(ex)
    local frames = ex:getStackTrace()
    local first = nil
    for index = 1, frames['length'] do
        if frames[index]:getClassName() == 'java.io.FileInputStream' then
            first = index
            break
        end
    end
    if first == nil then
        return
    end
    local elementClass = luajava.bindClass('java.lang.StackTraceElement')
    local kept = luajava.bindClass('java.lang.reflect.Array'):newInstance(elementClass, frames['length'] - first + 2)
    -- -2 is the line number of a native method; its file is the one of its class, like ART gives it
    kept[1] = luajava.newInstance('java.lang.StackTraceElement', 'java.io.FileInputStream', 'open0',
            frames[first]:getFileName(), -2)
    for index = first, frames['length'] do
        kept[index - first + 2] = frames[index]
    end
    ex:setStackTrace(kept)
end
