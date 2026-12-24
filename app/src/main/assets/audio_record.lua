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

-- An AudioRecord the app starts does not record and gives silence, like a client Android silences from Android 10
-- (the microphone used by another app, or off by its privacy toggle): the state is recording and the reads give
-- zeros at the pace of the sample rate, a blocking read waiting for its frames. Skipping only the start made every
-- read return 0 at once, so recording loops spun. Calls Android refuses, like a start of a record which is not
-- initialized or a read with bad arguments, go to Android, which answers them without recording. The listener of the
-- position is told like Android tells it, see pace, so an app which reads in its callbacks gets silence too.
local STATE_INITIALIZED = 1
local RECORDSTATE_RECORDING = 3
local READ_NON_BLOCKING = 1
local ENCODING_PCM_FLOAT = 4
local SAMPLE_BYTES = { [2] = 2, [3] = 1, [4] = 4, [21] = 3, [22] = 4 } -- PCM 16 bit, 8 bit, float, 24 bit, 32 bit
local ELEMENT_BYTES = { byte = 1, short = 2, float = 4, buffer = 1 }
-- The messages the native record posts to the handler of the listener (AudioRecord.NATIVE_EVENT_MARKER, _NEW_POS)
local EVENT_MARKER = 2
local EVENT_NEW_POS = 3
-- Milliseconds the pace waits at most, so it sees a new period or marker of the app soon
local PACE_MAX = 100

function before(hook, param)
    local record = param:getThis()
    local method = hook:getMethodName()
    if record:getState() ~= STATE_INITIALIZED then
        return false
    end

    -- The natives beneath start, stop and read, which apps may call by reflection, act like them: native_start returns
    -- the status of a start which worked (SUCCESS), the reads take whether they block instead of a mode
    if method == 'startRecording' or method == 'native_start' then
        local start = clock()
        -- Marked when the record stops or starts again, which ends its pace
        local token = {}
        finish(param, record)
        param:putValue('audio.start', start, record)
        param:putValue('audio.frames', 0, record)
        param:putValue('audio.pace', token, record)
        pace(param, record, start, token)
        param:setResult(method == 'native_start' and 0 or nil)
        return true
    elseif method == 'stop' or method == 'native_stop' then
        -- The events due before the stop, which Android's thread posts also while the looper of the listener is busy
        local tick = param:getValue('audio.tick', record)
        if tick ~= nil then
            tick:run()
        end
        finish(param, record)
        param:putValue('audio.start', nil, record)
        param:putValue('audio.pace', nil, record)
        param:putValue('audio.tick', nil, record)
        param:setResult(nil)
        return true
    end

    local start = param:getValue('audio.start', record)
    if start == nil then
        return false
    end
    if method == 'getRecordingState' then
        param:setResult(RECORDSTATE_RECORDING)
        return true
    end

    -- read: AudioRecord.read/<byte|short|float|buffer>[/mode] and AudioRecord.native_read_in_<...>/<kind>
    local kind = string.match(hook:getName(), '/(%a+)')
    local data = param:getArgument(0)
    local native = (string.sub(method, 1, 7) == 'native_')
    local offset, size, mode
    if kind == 'buffer' then
        offset = 0
        size = param:getArgument(1)
        mode = (hook:getParameterTypes()['length'] == 3 and param:getArgument(2) or 0)
        if data == nil or not data:isDirect() or size < 0 then
            return false
        end
        -- Android writes from the start of the buffer, at most its capacity
        size = math.min(size, data:capacity())
    else
        offset = param:getArgument(1)
        size = param:getArgument(2)
        mode = (hook:getParameterTypes()['length'] == 4 and param:getArgument(3) or 0)
        if data == nil or offset < 0 or size < 0 or offset + size > data['length'] then
            return false
        end
    end
    if native then
        local blocking = param:getArgument(hook:getParameterTypes()['length'] - 1)
        mode = (blocking and 0 or READ_NON_BLOCKING)
    end
    local float = (record:getAudioFormat() == ENCODING_PCM_FLOAT)
    if (mode ~= 0 and mode ~= READ_NON_BLOCKING) or (kind == 'float') ~= float and kind ~= 'buffer' then
        return false
    end

    local frameBytes = (SAMPLE_BYTES[record:getAudioFormat()] or 2) * record:getChannelCount()
    local rate = record:getSampleRate()
    local wanted = math.floor(size * ELEMENT_BYTES[kind] / frameBytes)
    local frames = param:getValue('audio.frames', record)
    -- The frames the microphone gave since the start, of which the app read frames
    local available = math.floor((clock() - start) * rate / 1000) - frames
    local count = wanted
    if mode == READ_NON_BLOCKING then
        count = math.max(0, math.min(wanted, available))
    elseif available < wanted then
        local wait = math.ceil((wanted - available) * 1000 / rate)
        pcall(function()
            luajava.bindClass('java.lang.Thread'):sleep(wait)
        end)
    end
    param:putValue('audio.frames', frames + count, record)

    -- Whole frames only, like Android reads them
    local elements = math.floor(count * frameBytes / ELEMENT_BYTES[kind])
    if elements > 0 then
        if kind == 'buffer' then
            local zeros = luajava.bindClass('java.lang.reflect.Array'):newInstance(
                    luajava.bindClass('java.lang.Byte').TYPE, elements)
            local copy = data:duplicate()
            copy:clear()
            copy:put(zeros, 0, elements)
        else
            luajava.bindClass('java.util.Arrays'):fill(data, offset, offset + elements, 0)
        end
    end
    param:setResult(elements)
    return true
end

-- Ends the pace of the last start of the record
function finish(param, record)
    local token = param:getValue('audio.pace', record)
    if token ~= nil then
        token.finished = true
    end
end

-- Android's native record posts the events of the position to the handler of the listener, which tells it on its
-- looper: the marker once each start when the frames since the start reach it, and each period of frames (checked on
-- Android 15: 9 periods and a marker in 1 s, again after a new start). This posts them, on that handler, at the pace of
-- the silence the reads give, until the record stops, starts again or is released.
-- shortcut: a listener set after the start is not told, upgrade when apps are seen to set it late
function pace(param, record, start, token)
    local field = eventfield()
    if field == nil or field:get(record) == nil then
        return
    end
    -- Weakly, so a record the app drops without stopping it is collected, like Android's; step does not use param either,
    -- which holds the record of the call
    local ref = luajava.newInstance('java.lang.ref.WeakReference', record)
    local rate = record:getSampleRate()
    -- The first period counts from the start, like AudioRecord::start sets it, also when the looper runs the tick late
    local state = {}
    due(state, 0, record:getPositionNotificationPeriod(), record:getNotificationMarkerPosition(), rate)
    local tick
    local function step()
        local current = ref:get()
        if current == nil or current:getState() ~= STATE_INITIALIZED or token.finished then
            return
        end
        local handler = field:get(current)
        if handler == nil then
            return
        end
        local position = math.floor((clock() - start) * rate / 1000)
        local events, wait = due(state, position, current:getPositionNotificationPeriod(),
                current:getNotificationMarkerPosition(), rate)
        for _, what in ipairs(events) do
            handler:sendMessage(handler:obtainMessage(what))
        end
        ticker(handler):postDelayed(tick, wait)
    end
    -- An error ends the pace instead of reaching the looper of the app, which it would crash
    -- shortcut: a stop on another thread while a tick runs may tell one period twice, upgrade if apps are seen to count
    tick = luajava.createProxy('java.lang.Runnable', { run = function()
        pcall(step)
    end })
    param:putValue('audio.tick', tick, record)
    ticker(field:get(record)):post(tick)
end

-- A handler for the ticks on the looper of the listener: the handler of the listener holds its record, which a waiting
-- tick would keep in memory for good
function ticker(handler)
    return luajava.newInstance('android.os.Handler', handler:getLooper())
end

-- The events due at the position, in frames since the start, like AudioRecord::processAudioBuffer: the marker once,
-- again when the app sets one anew, then one for each period passed, the first a period after the position at which
-- the period was seen; and the milliseconds to the next one
function due(state, position, period, marker, rate)
    local events = {}
    if marker ~= state.marker then
        state.marker = marker
        state.reached = false
    end
    if not state.reached and marker > 0 and position >= marker then
        state.reached = true
        table.insert(events, EVENT_MARKER)
    end
    if period ~= state.period then
        state.period = period
        state.next = position + period
    end
    if period > 0 and position >= state.next then
        local count = math.floor((position - state.next) / period) + 1
        for _ = 1, count do
            table.insert(events, EVENT_NEW_POS)
        end
        state.next = state.next + period * count
    end
    local frames = (period > 0 and state.next - position or nil)
    if not state.reached and marker > 0 then
        frames = math.min(frames or marker - position, marker - position)
    end
    local wait = PACE_MAX
    if frames ~= nil then
        wait = math.max(1, math.min(PACE_MAX, math.ceil(frames * 1000 / rate)))
    end
    return events, wait
end

-- The field of the handler of the listener of AudioRecord, or nil. The fields are listed like LuaJ lists them, which
-- Android does not report as a use of a hidden API (see location), and which leaves out the fields the rules refuse.
function eventfield()
    local ok, found = pcall(function()
        -- Lua sees a Class as its static members, so the methods of Class get the class as the object
        local fields = luajava.bindClass('java.lang.Class').getDeclaredFields(luajava.bindClass('android.media.AudioRecord'))
        for index = 1, fields['length'] do
            local field = fields[index]
            if field:getName() == 'mEventHandler' then
                field:setAccessible(true)
                return field
            end
        end
        return nil
    end)
    if ok then
        return found
    end
    return nil
end

-- Milliseconds since the boot, which do not jump with the clock
function clock()
    return luajava.bindClass('android.os.SystemClock'):elapsedRealtime()
end
