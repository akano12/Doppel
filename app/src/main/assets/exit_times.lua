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

-- The traces Android keeps of how the app ended (ApplicationExitInfo.getTraceInputStream) have local times: the head of
-- the text of a process which did not respond, which the runtime of the app writes, so in the real zone when it was
-- written before the restriction, and from Android 12 the tombstone of a native crash (tombstone.proto), which a program
-- of Android writes, without the TZ of the app (see timezone). Both tell the offset of the zone after the time, and on a
-- debuggable device the tombstone has the lines of the log too, whose times are without one. They become the times of
-- the fake zone (setting value.timezone), which are as long, so everything else stays in its place.
local HEAD = 4096
local TIMESTAMP, LOGS = 4, 18 -- Fields of Tombstone
local LINES, TIME = 2, 1 -- Fields of LogBuffer and LogMessage

-- A number of a protocol buffer (varint) at a place of the bytes, and the place after it, nil when it is not whole
function varint(bytes, at, last)
    local value, factor = 0, 1
    for place = at, math.min(at + 9, last) do
        local byte = bytes[place] % 256
        value = value + (byte % 128) * factor
        if byte < 128 then
            return value, place + 1
        end
        factor = factor * 128
    end
    return nil
end

-- Calls visit with the number and the first and last place of each text or message in the bytes of a message, until they
-- are no fields anymore
function fields(bytes, at, last, visit)
    while at <= last do
        local tag, after = varint(bytes, at, last)
        if tag == nil then
            return
        end
        local kind = tag % 8
        if kind == 0 then
            local value, from = varint(bytes, after, last)
            if value == nil then
                return
            end
            after = from
        elseif kind == 1 then
            after = after + 8
        elseif kind == 5 then
            after = after + 4
        elseif kind == 2 then
            local size, from = varint(bytes, after, last)
            if size == nil or from + size - 1 > last then
                return
            end
            visit((tag - kind) / 8, from, from + size - 1)
            after = from + size
        else
            return
        end
        at = after
    end
end

-- The bytes between two places as a text; the texts read here are ASCII
function textof(bytes, from, to)
    local chars = {}
    for at = from, to do
        chars[#chars + 1] = string.char(bytes[at] % 256)
    end
    return table.concat(chars)
end

-- Puts a text of the same length at a place
function put(bytes, from, text)
    for index = 1, #text do
        bytes[from + index - 1] = string.byte(text, index)
    end
end

-- A format of times in a zone, in ASCII digits
function formatof(pattern, zone)
    local format = luajava.newInstance('java.text.SimpleDateFormat', pattern, luajava.bindClass('java.util.Locale').ROOT)
    format:setTimeZone(luajava.bindClass('java.util.TimeZone'):getTimeZone(zone))
    return format
end

-- The milliseconds of an offset like +0100
function offsetof(text)
    local sign, hours, minutes = string.match(text, '^([+-])(%d%d)(%d%d)$')
    return (hours * 60 + minutes) * 60000 * (sign == '-' and -1 or 1)
end

-- A local time without its zone moved by milliseconds, nil when it is none
function moved(time, millis)
    local ok, text = pcall(function()
        local format = formatof('yyyy-MM-dd HH:mm:ss', 'UTC')
        return format:format(luajava.newInstance('java.util.Date', format:parse(time):getTime() + millis))
    end)
    return (ok and #text == #time and text or nil)
end

-- A time like 2026-12-24 01:02:03.000000000+0100 in the fake zone, by how many milliseconds it moved and its year, nil
-- when it is none
function faketime(param, text)
    local time, fraction, zone = string.match(text, '^(%d%d%d%d%-%d%d%-%d%d %d%d:%d%d:%d%d)(%.?%d*)([+-]%d%d%d%d)$')
    if time == nil then
        return nil
    end
    -- The offset of the fake zone by a format: the class of a zone is hidden, and so can be its methods
    local ok, fake = pcall(function()
        local id = param:getSetting('value.timezone')
        local millis = formatof('yyyy-MM-dd HH:mm:ss', 'UTC'):parse(time):getTime() - offsetof(zone)
        return formatof('Z', (id == nil or id == '') and 'UTC' or id):format(luajava.newInstance('java.util.Date', millis))
    end)
    local millis = (ok and offsetof(fake) - offsetof(zone) or nil)
    local result = (ok and moved(time, millis) or nil)
    if result == nil then
        return nil
    end
    return result .. fraction .. fake, millis, string.sub(time, 1, 4)
end

-- The times of a tombstone, whose own time comes before the ones of its log
function tombstone(param, bytes, size)
    local old, new, millis, year = nil, nil, nil, nil
    fields(bytes, 1, size, function(number, from, to)
        if number == TIMESTAMP and old == nil then
            old = textof(bytes, from, to)
            new, millis, year = faketime(param, old)
            if new ~= nil then
                put(bytes, from, new)
            end
        elseif number == LOGS and new ~= nil and millis ~= 0 then
            fields(bytes, from, to, function(line, start, stop)
                if line ~= LINES then
                    return
                end
                fields(bytes, start, stop, function(part, first, last)
                    if part ~= TIME then
                        return
                    end
                    -- Like 12-24 01:02:03.000
                    local time, rest = string.match(textof(bytes, first, last), '^(%d%d%-%d%d %d%d:%d%d:%d%d)(.*)$')
                    local fake = (time ~= nil and moved(year .. '-' .. time, millis) or nil)
                    if fake ~= nil then
                        put(bytes, first, string.sub(fake, 6) .. rest)
                    end
                end)
            end)
        end
    end)
    if new == nil or new == old then
        return false
    end
    return true, old, new
end

-- The time in the head of a text of the runtime, like ----- pid 4711 at 2026-12-24 01:02:03.000000000+0100 -----
function text(param, bytes, head)
    local start, time = string.match(head, '^(%s*%-%-%-%-%- pid %d+ at )([%d%-]+ [%d:.]+[+-]%d+) %-%-%-%-%-')
    local fake = (time ~= nil and faketime(param, time) or nil)
    if fake == nil or fake == time then
        return false
    end
    put(bytes, #start + 1, fake)
    return true, time, fake
end

function after(hook, param)
    local stream = param:getResult()
    if stream == nil then
        return false
    end

    -- The head, and all of a tombstone, whose log comes last. A broken trace throws again when the app reads on.
    local out = luajava.newInstance('java.io.ByteArrayOutputStream')
    local buffer = luajava.bindClass('java.lang.reflect.Array'):newInstance(luajava.bindClass('java.lang.Byte').TYPE, HEAD)
    local function fill(size)
        while size == nil or out:size() < size do
            local ok, count = pcall(stream.read, stream, buffer, 0, HEAD)
            if not ok or count <= 0 then
                return
            end
            out:write(buffer, 0, count)
        end
    end
    fill(HEAD)
    local bytes = out:toByteArray()
    local head = textof(bytes, 1, math.min(bytes['length'], 200))
    local changed, old, new
    if string.match(head, '^%s*%-%-%-%-%- pid ') then
        changed, old, new = text(param, bytes, head)
    else
        fill(nil)
        bytes = out:toByteArray()
        changed, old, new = tombstone(param, bytes, bytes['length'])
    end
    param:setResult(luajava.newInstance('java.io.SequenceInputStream',
            luajava.newInstance('java.io.ByteArrayInputStream', bytes), stream))
    return changed, old, new
end
