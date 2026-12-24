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

-- The panel of the display tells the model of the screen: its exact density, like 403.411 dpi, and the refresh
-- rates it supports, like 60, 90 and 120 Hz. The density becomes the stable density of the device, the value of
-- displays without calibration, like of emulators, and only the active mode is supported, without a rate which adapts
-- (hasArrSupport) and with no higher one suggested (getSuggestedFrameRate, both from Android 16). The sizes, the
-- densities layouts use and the active refresh rate, which apps use to pace frames, stay.
-- The metrics of Resources (getDisplayMetrics, which is not hooked, it is called very often) get the same density
-- where Android fills them: ResourcesImpl.updateConfiguration(Impl), when made and on configuration changes like
-- rotation, and once when the hooks are installed (the field Resources.mSystem) for the ones made before, of the
-- app and of Resources.getSystem(). Sizes in pt, mm and in (TypedValue) follow xdpi, so they change by the ratio,
-- about 1 to 2%; sizes in dp and sp, the ones layouts use, stay.
-- The luminance of HDR panels, like 1000, 500 and 0.0005 nits, becomes unknown (-1, INVALID_LUMINANCE), like of
-- displays which do not tell it, the HDR types stay, since apps choose the videos to play by them; the maker and
-- product of the panel (DeviceProductInfo, of its EDID) are not known, like for displays without EDID.
-- The rounded corners of the panel, their radius and center, are not there (null), like on panels without them, and the
-- shape of the display (Android 14+) is the rectangle Android makes for panels without a shape of their own: of the
-- display and of the window insets of the system, also in their text, where they enter the insets
-- (InsetsState.calculateInsets, Android 12+), so insets the app builds itself keep the corners and shape it gives them.
-- shortcut: the cutout of the panel, the place, size and path of its notch or punch hole (Display.getCutout,
-- WindowInsets.getDisplayCutout), stays real, since the insets of the cutout (WindowInsets.getInsets of displayCutout,
-- the system window insets, from Android 15 its bounding rects), the status bar height and the bounds of the window
-- have its depth, which layouts need, and Android never gives such insets without a cutout; a cutout made of the
-- depth alone, as wide as the screen, is a shape no panel has, and from Android 12 a made cutout also differs from
-- one of the system in its path (none on Android 12 and 12L) and its text (an empty or test cutoutSpec), until the
-- hooks can make a cutout like the system does. The framework resources the corners and shape are made of
-- (rounded_corner_radius and its variants, config_roundedCornerRadiusArray, config_mainDisplayShape), which an app
-- can read by getIdentifier, stay too, since every read of a resource would need a hook; hook the resource reads by id
-- if apps read them. The shape of a round screen stays, which a watch has.

-- The metrics with the density of the device as the exact one, the one of displays without calibration: the stable
-- one (DENSITY_DEVICE_STABLE), which does not follow the display size the user sets, like the panel does not; the
-- old ones, or nil when they are already
function generic(metrics)
    local dpi = luajava.bindClass('android.util.DisplayMetrics').DENSITY_DEVICE_STABLE
    if metrics.xdpi == dpi and metrics.ydpi == dpi then
        return nil
    end
    local real = metrics.xdpi .. ' ' .. metrics.ydpi
    metrics.xdpi = dpi
    metrics.ydpi = dpi
    return real
end

-- HdrCapabilities without the luminance; it has no public constructor, so it is read from a parcel, written like
-- HdrCapabilities writes itself; nil when it has no luminance, or should the parcel differ, which the luminance read
-- back shows
function hdr(result)
    local invalid = -1
    if result == nil or (result:getDesiredMaxLuminance() == invalid and
            result:getDesiredMaxAverageLuminance() == invalid and result:getDesiredMinLuminance() == invalid) then
        return nil
    end
    local ok, fake = pcall(function()
        local types = result:getSupportedHdrTypes()
        local parcel = luajava.bindClass('android.os.Parcel'):obtain()
        parcel:writeInt(types['length'])
        for index = 1, types['length'] do
            parcel:writeInt(types[index])
        end
        for _ = 1, 3 do
            parcel:writeFloat(invalid)
        end
        parcel:setDataPosition(0)
        local made = luajava.bindClass('android.view.Display$HdrCapabilities').CREATOR:createFromParcel(parcel)
        parcel:recycle()
        return made
    end)
    if not ok or fake == nil or fake:getDesiredMaxLuminance() ~= invalid or fake:getDesiredMinLuminance() ~= invalid then
        return nil
    end
    return fake
end

-- A Java array of the class with the values
function array(class, values)
    local fake = luajava.bindClass('java.lang.reflect.Array'):newInstance(class, #values)
    for index = 1, #values do
        fake[index] = values[index]
    end
    return fake
end

-- The text with the part which ends at stop as another
function spliced(text, stop, old, new)
    return string.sub(text, 1, stop - #old) .. new .. string.sub(text, stop + 1)
end

-- The text with the list after the label, like ", modes [{id=1, ...}, {id=2, ...}]", as only the active mode, which
-- starts with its id, like getSupportedModes gives it; the text of the active mode too, also when the list stays
function onlymode(text, label, id, active)
    local _, stop, list = string.find(text, ', ' .. label .. ' (%b[])')
    if stop == nil then
        return text, active
    end
    local count = 0
    for mode in string.gmatch(list, '%b{}') do
        count = count + 1
        if string.find(mode, '{id=' .. id .. ',', 1, true) == 1 then
            active = mode
        end
    end
    if count < 2 or active == nil then
        return text, active
    end
    return spliced(text, stop, list, '[' .. active .. ']'), active
end

-- A frame rate Android suggests (Display.getSuggestedFrameRate, from Android 16), of which the one of the category high
-- is the highest rate of the panel: at most the rate of the active mode, the only one supported; both as they are given,
-- numbers or texts
function suggested(rate, active)
    local number = tonumber(rate)
    return (number ~= nil and number > tonumber(active) and active or rate)
end

-- The text of a display (Display.toString), which DisplayInfo and DisplayMetrics make from their fields, not by the
-- hooked getters, with the same values as the getters: the stable density, only the active mode, its refresh rate and
-- the ids of the default and preferred mode, and the luminance unknown. Up to Android 10 DisplayInfo has the exact
-- density, the HdrCapabilities as the text of Object, with the hash of its values, and on Android 10 the id and address
-- of the panel, which tell the model of its EDID; from Android 11 these are only in the text for the system.
function displaytext(param)
    local result = param:getResult()
    if result == nil then
        return false
    end
    local display = param:getThis()
    local found = param:unhooked(function()
        local real = display:getHdrCapabilities()
        return { display:getMode():getModeId(), real, hdr(real) }
    end)
    local id = found[1]
    local dpi = luajava.bindClass('android.util.DisplayMetrics').DENSITY_DEVICE_STABLE .. '.0'
    local text = string.gsub(result, 'xdpi=[^,]*, ydpi=[^}]*', function()
        return 'xdpi=' .. dpi .. ', ydpi=' .. dpi
    end)
    text = string.gsub(text, '(, density %d+ )%([^)]*%)( dpi)', function(before, after)
        return before .. '(' .. dpi .. ' x ' .. dpi .. ')' .. after
    end)

    -- The modes, from Android 15 those of the system and of apps, which getSupportedModes gives
    local active
    text, active = onlymode(text, 'modes', id, nil)
    text, active = onlymode(text, 'supportedModes', id, active)
    text, active = onlymode(text, 'appsSupportedModes', id, active)
    if active ~= nil then
        text = string.gsub(text, '(, defaultMode )%d+', function(label) return label .. id end)
        text = string.gsub(text, '(, userPreferredModeId )%d+', function(label) return label .. id end)
        -- Android 16: the refresh rates of the active mode, like getSupportedRefreshRates gives them, and the rates
        -- Android suggests, like getSuggestedFrameRate gives them
        local _, stop, rates = string.find(text, ', supportedRefreshRates (%b[])')
        local fps = string.match(active, ', fps=([^,}]*)')
        if stop ~= nil and fps ~= nil and string.find(rates, ',', 1, true) ~= nil then
            text = spliced(text, stop, rates, '[' .. fps .. ']')
        end
        if tonumber(fps) ~= nil then
            text = string.gsub(text, '(FrameRateCategoryRate {normal=)([^,]*)(, high=)([^}]*)', function(first, normal, second, high)
                return first .. suggested(normal, fps) .. second .. suggested(high, fps)
            end)
        end
        text = string.gsub(text, '(, hasArrSupport )true', '%1false')
    end
    text = string.gsub(text, ', alternativeRefreshRates=%[[^%]]*%]', ', alternativeRefreshRates=[]')

    local real, fake = found[2], found[3]
    if fake ~= nil then
        local start, stop = string.find(text, tostring(real), 1, true)
        if start ~= nil then
            text = spliced(text, stop, tostring(real), tostring(fake))
        end
    end
    -- From Android 16 the text has the luminance also when the getter gives none, for a display forced to SDR
    if fake ~= nil or real == nil then
        text = string.gsub(text, '(m[%a]*Luminance=)[^,}]*', '%1-1.0')
    end

    -- Android 10: a panel without EDID has only its port, like local:129 and {port=129}, like getAddress gives it
    local port = string.match(text, ', address {port=(%d+), model=0x%x+}')
    if port ~= nil then
        text = string.gsub(text, '(, address {port=%d+), model=0x%x+}', '%1}')
        text = string.gsub(text, 'uniqueId "local:%d+"', 'uniqueId "local:' .. port .. '"')
    end

    if text == result then
        return false
    end
    param:setResult(text)
    return true, result, text
end

local DEFAULT = 3 -- DisplayShape.TYPE_DEFAULT

-- Reads over a text of writeString8, or none, which has the length -1, and gives the number of its ints
function skipped(parcel)
    local length = parcel:readInt()
    local words = (length < 0 and 0 or math.floor(length / 4) + 1)
    if 4 * words > parcel:dataSize() then
        error('no text', 0)
    end
    for _ = 1, words do
        parcel:readInt()
    end
    return words + 1
end

-- The shape of the display as the one Android makes for a panel without a shape of its own
-- (DisplayShape.createDefaultDisplayShape): a rectangle of the size of the display with a ratio of 1 to the physical
-- size, with the rotation, offset and scale of the real one. It has no public constructor, so it is read from a parcel,
-- written like DisplayShape writes itself; its spec is written by writeString8, which is hidden, so here as the ints it
-- writes: the length, then the bytes with a zero, padded to 4 bytes. Android 17 writes a type from 1 to 4 first, which no
-- length of a spec is, and has a type for the rectangle, which needs no spec; the shape of the panel has its unique ID
-- there, of which the number names the panel. nil when it is that already, empty (the shape of insets without a frame),
-- of a round screen, or should the parcel differ, which its size shows
function rectangle(param, real)
    if real == nil then
        return nil
    end
    local ok, fake = pcall(function()
        if param:getApplicationContext():getResources():getConfiguration():isScreenRound() then
            return nil
        end
        local parcels = luajava.bindClass('android.os.Parcel')
        local parcel = parcels:obtain()
        real:writeToParcel(parcel, 0)
        parcel:setDataPosition(0)
        local kind = parcel:readInt()
        local typed = (kind >= 1 and kind <= 4)
        local words
        if typed then
            -- The unique ID, the physical size, whether it is round, the spec and its ratio
            words = 4 + skipped(parcel)
            for _ = 1, 3 do
                parcel:readInt()
            end
            words = words + skipped(parcel)
            parcel:readFloat()
        else
            parcel:setDataPosition(0)
            words = skipped(parcel)
        end
        local width, height = parcel:readInt(), parcel:readInt()
        if not typed then
            parcel:readFloat() -- the ratio follows the size
        end
        local rotation, x, y, scale = parcel:readInt(), parcel:readInt(), parcel:readInt(), parcel:readFloat()
        local size = parcel:dataSize()
        parcel:recycle()
        if size ~= 4 * (words + 7) or width <= 0 or height <= 0 then
            return nil
        end

        local made = parcels:obtain()
        if typed then
            for _, value in ipairs({ DEFAULT, -1, 0, 0, 0, -1 }) do
                made:writeInt(value)
            end
            made:writeFloat(0)
        else
            local spec = 'M0,0 L' .. width .. ',0 L' .. width .. ',' .. height .. ' L0,' .. height .. ' Z'
            local bytes = spec .. '\0\0\0\0'
            made:writeInt(#spec)
            for index = 1, #spec + 1, 4 do
                local a, b, c, d = string.byte(bytes, index, index + 3)
                made:writeInt(a + b * 256 + c * 65536 + d * 16777216)
            end
        end
        made:writeInt(width)
        made:writeInt(height)
        if not typed then
            made:writeFloat(1)
        end
        made:writeInt(rotation)
        made:writeInt(x)
        made:writeInt(y)
        made:writeFloat(scale)
        made:setDataPosition(0)
        local shape = luajava.bindClass('android.view.DisplayShape').CREATOR:createFromParcel(made)
        made:recycle()
        if tostring(shape) == tostring(real) then
            return nil
        end
        return shape
    end)
    if not ok then
        return nil
    end
    return fake
end

-- A display address of the port alone, like of a panel without EDID, which has no model, read from a parcel, written like
-- Physical writes itself, of which Parcel finds the CREATOR, as DisplayAddress, its getModel and its CREATOR are hidden
-- from apps (and scripts); nil for another address or should the parcel differ, which the text read back shows
function portonly(address)
    local port = address ~= nil and string.match(tostring(address), '^{port=(%d+), model=0x%x+}$')
    if not port then
        return nil
    end
    local parcel = luajava.bindClass('android.os.Parcel'):obtain()
    parcel:writeString('android.view.DisplayAddress$Physical')
    parcel:writeLong(tonumber(port))
    parcel:setDataPosition(0)
    local fake = parcel:readParcelable(nil)
    parcel:recycle()
    if fake == nil or tostring(fake) ~= '{port=' .. port .. '}' then
        return nil
    end
    return fake
end

-- The modes of a list with the id, as a Java array, nil when the list has only that one or not it
function keepmode(modes, id)
    if modes == nil or modes['length'] < 2 then
        return nil
    end
    for index = 1, modes['length'] do
        if modes[index]:getModeId() == id then
            return array(luajava.bindClass('android.view.Display$Mode'), { modes[index] })
        end
    end
    return nil
end

-- The DisplayInfo of the app, which the display service sends in a parcel and which Display reads its getters from, has
-- the same panel as the getters: the stable density, only the active mode, the luminance unknown, no product of the
-- EDID, no rounded corners and the default shape, and, like a panel without EDID, an id (uniqueId, local: and the
-- physical id, which has the maker and a hash of the model of the EDID above its port, see PhysicalDisplayId of
-- SurfaceFlinger) and an address of its port alone. Apps reach it, and all of its fields by its parcel, through
-- DisplayManagerGlobal.getDisplayInfo and the field Display.mDisplayInfo, which the hidden API rules let every app use,
-- and its public writeToParcel and toString.
-- It is faked where it is read from the parcel and, as from Android 11 DisplayManagerGlobal keeps the ones it read
-- before the hooks were there (PropertyInvalidatedCache) and gives those objects to each Display, these once when the
-- hooks are installed (the field DisplayManagerGlobal.sInstance), not on each getter of Display, which reads them
function displayinfo(param, info)
    if info == nil then
        return false
    end
    local changed = {}
    local dpi = luajava.bindClass('android.util.DisplayMetrics').DENSITY_DEVICE_STABLE
    if info.physicalXDpi ~= dpi or info.physicalYDpi ~= dpi then
        info.physicalXDpi = dpi
        info.physicalYDpi = dpi
        changed[#changed + 1] = 'dpi'
    end
    local id = info.modeId
    local modes = keepmode(info.supportedModes, id)
    if modes ~= nil then
        info.supportedModes = modes
        changed[#changed + 1] = 'modes'
    end
    if info.defaultModeId ~= id and modes ~= nil then
        info.defaultModeId = id
    end
    -- Android 15 and later: the modes of apps, and the mode the user chose
    local ok, apps = pcall(function() return info.appsSupportedModes end)
    if ok and apps ~= nil then
        local kept = keepmode(apps, id)
        if kept ~= nil then
            info.appsSupportedModes = kept
            changed[#changed + 1] = 'appsModes'
        end
        local preferred = info.userPreferredModeId
        if modes ~= nil and preferred ~= nil and preferred > 0 and preferred ~= id then
            info.userPreferredModeId = id
        end
    end
    local fake = hdr(info.hdrCapabilities)
    if fake ~= nil then
        info.hdrCapabilities = fake
        changed[#changed + 1] = 'hdr'
    end
    local address = portonly(info.address)
    if address ~= nil then
        info.address = address
        changed[#changed + 1] = 'address'
    end
    local unique = info.uniqueId and string.match(info.uniqueId, '^local:(%d+)$')
    if unique ~= nil and #unique > 3 then
        local big = luajava.bindClass('java.math.BigInteger')
        local port = luajava.newInstance('java.math.BigInteger', unique):mod(big:valueOf(256)):intValue()
        info.uniqueId = 'local:' .. port
        changed[#changed + 1] = 'uniqueId'
    end
    -- Android 11 and later: the product of the EDID; 12 and later the corners; 14 and later the shape
    for _, name in ipairs({ 'deviceProductInfo', 'roundedCorners' }) do
        local has, value = pcall(function() return info[name] end)
        if has and value ~= nil then
            info[name] = nil
            changed[#changed + 1] = name
        end
    end
    local has, shape = pcall(function() return info.displayShape end)
    if has and shape ~= nil then
        local rect = rectangle(param, shape)
        if rect ~= nil then
            info.displayShape = rect
            changed[#changed + 1] = 'shape'
        end
    end
    if #changed == 0 then
        return false
    end
    return true, table.concat(changed, ',')
end

-- The rounded corners of the window insets of the system: without a frame InsetsState makes insets without corners
-- (RoundedCorners.NO_ROUNDED_CORNERS, which is hidden), on every version, while the frame is used for the corners only
function before(hook, param)
    if hook:getMethodName() ~= 'calculateRelativeRoundedCorners' or param:getArgument(0) == nil then
        return false
    end
    param:setArgument(0, nil)
    return true
end

function after(hook, param)
    if param:getException() ~= nil then
        return false
    end
    local method = hook:getMethodName()
    -- The rounded corners of the insets are removed before the call, its result is not an array of the tail below
    if method == 'calculateRelativeRoundedCorners' then
        return false
    end

    -- Display.getMetrics and getRealMetrics fill the metrics of the caller, ResourcesImpl its own
    local metrics
    if method == 'getMetrics' or method == 'getRealMetrics' then
        metrics = param:getArgument(0)
    elseif method == 'updateConfiguration' or method == 'updateConfigurationImpl' then
        metrics = param:getThis():getDisplayMetrics()
    elseif method == '#mSystem' then
        -- When the hooks are installed: the resources of the system and of the app are made already
        local system = param:getResult()
        metrics = param:getApplicationContext():getResources():getDisplayMetrics()
        local real = generic(metrics)
        if system ~= nil then
            real = generic(system:getDisplayMetrics()) or real
        end
        if real == nil then
            return false
        end
        return true, real, tostring(metrics.xdpi)
    end
    if metrics ~= nil then
        local real = generic(metrics)
        if real == nil then
            return false
        end
        return true, real, tostring(metrics.xdpi)
    end

    if method == 'readFromParcel' then
        return displayinfo(param, param:getThis())
    elseif method == '#sInstance' then
        local global = param:getResult()
        if global == nil then
            return false
        end
        local ids = global:getDisplayIds()
        local faked = {}
        for index = 1, ids['length'] do
            local restricted, changed = displayinfo(param, global:getDisplayInfo(ids[index]))
            if restricted then
                faked[#faked + 1] = changed
            end
        end
        if #faked == 0 then
            return false
        end
        return true, table.concat(faked, ';')
    elseif method == 'toString' and hook:getClassName() == 'android.view.Display' then
        return displaytext(param)
    elseif method == 'toString' then
        -- The text of Display.Mode, with the other rates of the same size like getAlternativeRefreshRates gives them
        local result = param:getResult()
        if result == nil then
            return false
        end
        local fake = string.gsub(result, ', alternativeRefreshRates=%[[^%]]*%]', ', alternativeRefreshRates=[]')
        if fake == result then
            return false
        end
        param:setResult(fake)
        return true, result, fake
    elseif method == 'getDeviceProductInfo' or method == 'getRoundedCorner' then
        if param:getResult() == nil then
            return false
        end
        param:setResult(nil)
        return true
    elseif method == 'getShape' or method == 'calculateRelativeDisplayShape' then
        local result = param:getResult()
        local fake = rectangle(param, result)
        if fake == nil then
            return false
        end
        param:setResult(fake)
        return true, tostring(result), tostring(fake)
    elseif method == 'getSuggestedFrameRate' then
        local result = param:getResult()
        local fake = suggested(result, param:getThis():getMode():getRefreshRate())
        if fake == result then
            return false
        end
        param:setResult(fake)
        return true, tostring(result), tostring(fake)
    elseif method == 'hasArrSupport' then
        -- A display which adapts its rate has more than the one of the active mode
        if param:getResult() ~= true then
            return false
        end
        param:setResult(false)
        return true, 'true', 'false'
    elseif method == 'getHdrCapabilities' then
        local result = param:getResult()
        local fake = hdr(result)
        if fake == nil then
            return false
        end
        param:setResult(fake)
        return true, tostring(result:getDesiredMaxLuminance()), tostring(fake:getDesiredMaxLuminance())
    elseif method == 'getAddress' then
        -- Android 10: apps reach the address by reflection; like the text of the display it has only the port, not the
        -- model of the EDID (see portonly)
        local result = param:getResult()
        local fake = portonly(result)
        if fake == nil then
            return false
        end
        param:setResult(fake)
        return true, tostring(result), tostring(fake)
    end

    local result = param:getResult()
    if result == nil or result['length'] == 0 then
        return false
    end
    local float = luajava.bindClass('java.lang.Float').TYPE
    local fake
    if method == 'getAlternativeRefreshRates' then
        -- Display.Mode: the other rates of the same size
        fake = array(float, {})
    elseif result['length'] == 1 then
        return false
    elseif method == 'getSupportedModes' then
        fake = array(luajava.bindClass('android.view.Display$Mode'), { param:getThis():getMode() })
    else
        -- getSupportedRefreshRates: the rate of the mode, like getSupportedModes gives it, not getRefreshRate, which
        -- follows the frame rate of the app
        fake = array(float, { param:getThis():getMode():getRefreshRate() })
    end
    param:setResult(fake)
    return true, tostring(result['length']), tostring(fake['length'])
end
