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
-- (io_util.c throwFileNotFoundException), without a cause.
-- shortcut: the exception is made here, with the frames of the script in its stack trace (see hardware_files), make it
-- by a real call if apps compare traces.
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
        param:setResult(luajava.newInstance('java.io.FileNotFoundException',
                path .. ' (' .. luajava.bindClass('android.system.Os'):strerror(errno) .. ')'))
        return false
    end
    fd['setInt$'](fd, opened['getInt$'](opened))
    param:setResult(nil)
    return false
end
