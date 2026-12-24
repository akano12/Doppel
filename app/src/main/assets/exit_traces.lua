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

-- The traces Android keeps of how the app ended (ApplicationExitInfo.getTraceInputStream): of a process which did not
-- respond a text of the runtime, and from Android 12 of a native crash a tombstone (tombstone.proto). Both have the
-- real fingerprint of the build in their head, the tombstone the revision of the board too; they become the fakes of
-- Build.FINGERPRINT and ro.revision (see systemproperties_get). The rest, which is about the app, stays.
-- shortcut: the paths of the libraries in the stacks can name the vendor, like /vendor/lib64/hw/vulkan.adreno.so;
-- replace them once apps are seen to read the maker there.
local HEAD = 4096
local LINE = "Build fingerprint: '"

-- The fingerprint Android makes of the faked build properties, the same as in systemproperties_get
function fingerprint()
    local version = luajava.bindClass('android.os.Build$VERSION')
    local release = (version.SDK_INT >= 31 and version.RELEASE_OR_CODENAME or version.RELEASE)
    return 'unknown/unknown/unknown:' .. release .. '/unknown/unknown:unknown/unknown'
end

-- A number of a protocol buffer (varint) at a place of the bytes, and the place after it, nil when it is not whole
function varint(bytes, at, size)
    local value, factor = 0, 1
    while at <= size and factor < 2 ^ 35 do
        local byte = bytes[at] % 256
        value = value + (byte % 128) * factor
        at = at + 1
        if byte < 128 then
            return value, at
        end
        factor = factor * 128
    end
    return nil
end

-- The head of a tombstone in parts, the first and last place of bytes which stay or a text in between, nil when it is
-- none: its first fields are the architecture (1, a number, which 32-bit ARM leaves out), the fingerprint (2) and the
-- revision (3)
function tombstone(bytes, size)
    local at = 1
    if bytes[1] == 0x08 then
        local value, after = varint(bytes, 2, size)
        if value == nil then
            return nil
        end
        at = after
    end
    if at > size or bytes[at] ~= 0x12 then
        return nil
    end
    local parts = { { 1, at - 1 } }
    for _, field in ipairs({ { 0x12, fingerprint() }, { 0x1a, 'unknown' } }) do
        if at <= size and bytes[at] == field[1] then
            local length, after = varint(bytes, at + 1, size)
            if length == nil or after + length - 1 > size then
                return nil
            end
            -- The fakes are short, so their length takes one byte
            parts[#parts + 1] = string.char(field[1], #field[2]) .. field[2]
            at = after + length
        end
    end
    parts[#parts + 1] = { at, size }
    return parts
end

-- The head of a text of the runtime in parts like above, nil when it has no fingerprint
function text(bytes, size)
    for at = 1, size - #LINE do
        local found = 0
        while found < #LINE and bytes[at + found] == string.byte(LINE, found + 1) do
            found = found + 1
        end
        if found == #LINE then
            local last = at + found
            while last <= size and bytes[last] ~= 39 and bytes[last] ~= 10 do
                last = last + 1
            end
            return { { 1, at + found - 1 }, fingerprint(), { last, size } }
        end
    end
    return nil
end

function after(hook, param)
    local stream = param:getResult()
    if stream == nil then
        return false
    end

    local bytes = luajava.bindClass('java.lang.reflect.Array'):newInstance(luajava.bindClass('java.lang.Byte').TYPE, HEAD)
    local size = 0
    while size < HEAD do
        -- A broken trace throws again when the app reads on
        local ok, count = pcall(stream.read, stream, bytes, size, HEAD - size)
        if not ok or count <= 0 then
            break
        end
        size = size + count
    end

    -- The head, changed or the same, and what was not read yet
    local out = luajava.newInstance('java.io.ByteArrayOutputStream')
    local parts = (size > 0 and (tombstone(bytes, size) or text(bytes, size)) or nil)
    for _, part in ipairs(parts or { { 1, size } }) do
        if type(part) == 'string' then
            for index = 1, #part do
                out:write(string.byte(part, index))
            end
        else
            out:write(bytes, part[1] - 1, part[2] - part[1] + 1)
        end
    end
    param:setResult(luajava.newInstance('java.io.SequenceInputStream',
            luajava.newInstance('java.io.ByteArrayInputStream', out:toByteArray()), stream))
    return parts ~= nil
end
