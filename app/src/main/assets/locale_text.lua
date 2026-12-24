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

-- The texts Android translates itself before it gives them to the app, in the languages of the device, which any app can
-- read without a permission: the name of the screen (Display.getName, like Built-in Screen), of the storage
-- (StorageVolume.getDescription, like Internal shared storage) and of the audio outputs (MediaRoute2Info.getName, like
-- Phone), the names of the ways to unlock the device (BiometricManager.getStrings), the network name without service
-- (like Emergency calls only) and the name of the voicemail. They become what Android gives on a device with the fake
-- languages (see locale), read from the texts of the framework in both languages; a text which is none of them, like
-- the name of a headset or of a card the user gave, stays.
-- They are faked where the app reads them from the parcel, so all of their getters and texts agree, and again in the
-- public getters, for a framework which does not let the module use hidden fields.
-- shortcut: the system makes the name of the screen when the device starts, so after a change of the languages it keeps
-- the one of the old language, which is no text of the device anymore; up to Android 13 the kind of screen tells the
-- text, later a maker can give screens names of their own, so it stays; compare with all languages of the framework if
-- devices are seen where that matters. The names of the physical keyboard layouts (InputManager.getKeyboardLayouts, a
-- hidden method) are of another app and stay.

-- The texts of the framework which the system gives to apps, by the names of their resources
local TEXTS = {
    'storage_internal', 'storage_sd_card', 'storage_usb_drive', 'storage_usb', 'unknownName',
    'default_audio_route_name', 'default_audio_route_name_headphones', 'default_audio_route_name_dock_speakers',
    'default_audio_route_name_hdmi', 'default_audio_route_name_external_device', 'default_audio_route_name_usb',
    'default_audio_route_name_hdmi_tv', 'default_audio_route_name_arc', 'default_audio_route_name_earc',
    'default_audio_route_name_digital', 'default_audio_route_name_analog', 'default_audio_route_name_aux',
    'bluetooth_a2dp_audio_route_name',
    'biometric_app_setting_name', 'biometric_or_screen_lock_app_setting_name', 'biometric_dialog_default_subtitle',
    'biometric_or_screen_lock_dialog_default_subtitle', 'fingerprint_app_setting_name',
    'fingerprint_or_screen_lock_app_setting_name', 'fingerprint_dialog_default_subtitle',
    'fingerprint_or_screen_lock_dialog_default_subtitle', 'face_app_setting_name',
    'face_or_screen_lock_app_setting_name', 'face_dialog_default_subtitle',
    'face_or_screen_lock_dialog_default_subtitle', 'screen_lock_app_setting_name', 'screen_lock_dialog_default_subtitle',
    'lockscreen_carrier_default', 'emergency_calls_only', 'defaultVoiceMailAlphaTag',
}
-- The ones with the maker of a card or drive in them, like SanDisk SD card
local LABELED = { 'storage_sd_card_label', 'storage_usb_drive_label' }

-- The names of the screens by their types, TYPE_INTERNAL and TYPE_EXTERNAL of Display. Android reads the info of a screen
-- under the lock of DisplayManagerGlobal, which other threads take while they hold the one of the resources, so reading
-- a text there could stop both threads for good: these texts are read once when the hooks are installed, on their own,
-- since that is part of the start of each app.
local SCREENS = { 'display_manager_built_in_display_name', 'display_manager_hdmi_display_name' }

-- The extras with the name of the network, which is the text without service (ServiceStateTracker.updateSpnDisplay)
local NETWORK = {
    ['android.provider.Telephony.SPN_STRINGS_UPDATED'] = 'plmn',
    ['android.telephony.action.SERVICE_PROVIDERS_UPDATED'] = 'android.telephony.extra.PLMN',
}

-- The fake languages and the items of a list, the same functions as in locale, which a test compares
function fakes(param)
    local locale = luajava.bindClass('java.util.Locale')
    local fake = {}
    local seen = { und = true }
    for _, item in ipairs(split(param:getSetting('value.locale') or '')) do
        local tag = locale:forLanguageTag(item):toLanguageTag()
        if not seen[tag] then
            seen[tag] = true
            fake[#fake + 1] = tag
        end
    end
    if #fake == 0 then
        fake = { 'en-US' }
    end
    return fake
end

-- The items of a comma separated list
function split(text)
    local items = {}
    for item in string.gmatch(text, '[^,%s]+') do
        items[#items + 1] = item
    end
    return items
end

-- The languages of the device, in which the system translates, also those the user chose for the app; nil when not known
function devicetags(param)
    local ok, tags = pcall(function()
        return param:unhooked(function()
            if luajava.bindClass('android.os.Build$VERSION').SDK_INT >= 33 then
                return param:getApplicationContext():getSystemService('locale'):getSystemLocales():toLanguageTags()
            end
            -- Before Android 13 those the configuration of the process had until locale faked it
            local known = param:getValue('locale.device', nil)
            if known ~= nil and known ~= '' then
                return known
            end
            local resources = luajava.bindClass('android.content.res.Resources'):getSystem()
            return resources:getConfiguration():getLocales():toLanguageTags()
        end)
    end)
    return (ok and tags or nil)
end

-- A function which gives a text of the framework by the name of its resource in a list of languages, nil for a text this
-- version of Android does not have. The resources are of a context of their own, so those of the app stay as they are.
function textsof(param, tags)
    local config = luajava.newInstance('android.content.res.Configuration')
    config:setLocales(luajava.bindClass('android.os.LocaleList'):forLanguageTags(tags))
    local resources = param:getApplicationContext():createConfigurationContext(config):getResources()
    return function(name)
        local id = resources:getIdentifier(name, 'string', 'android')
        return (id ~= 0 and resources:getString(id) or nil)
    end
end

-- The texts before and after the one place of a text for a name, like %s SD card
function around(text)
    return string.match(text or '', '^(.-)%%%d*%$?s(.*)$')
end

-- The texts of the framework of some names, and those with a label: the fake one for each one of the device, all fake
-- ones, the fake ones by their names, and the texts around the labels (see around); nil when they are not known
function made(param, device, names, labeled)
    local ok, all = pcall(param.unhooked, param, function()
        local real, fake = textsof(param, device), textsof(param, table.concat(fakes(param), ','))
        local result = { device = device, fake = {}, done = {}, named = {}, labels = {} }
        for _, name in ipairs(names) do
            local from, to = real(name), fake(name)
            if from ~= nil and to ~= nil then
                result.fake[from] = result.fake[from] or to
                result.done[to] = true
                result.named[name] = to
            end
        end
        for _, name in ipairs(labeled) do
            local before, behind = around(real(name))
            local first, last = around(fake(name))
            if before ~= nil and first ~= nil then
                result.labels[#result.labels + 1] = { before, behind, first, last }
            end
        end
        return result
    end)
    return (ok and all or nil)
end

-- The texts but the names of the screens, kept for the process, and made again for a text which is not among them once
-- the device has other languages
function texts(param, text)
    local kept = param:getValue('locale.texts', nil)
    if kept ~= nil and (kept.fake[text] ~= nil or kept.done[text]) then
        return kept
    end
    local device = devicetags(param)
    if device == nil or (kept ~= nil and kept.device == device) then
        return kept
    end
    local all = made(param, device, TEXTS, LABELED)
    if all == nil then
        return kept
    end
    param:putValue('locale.texts', all, nil)
    return all
end

-- What Android gives for a text on a device with the fake languages, nil when it stays; name is the resource of the
-- text where that is known whatever language it is in
function translated(param, text, name)
    if text == nil or tostring(text) == '' then
        return nil
    end
    text = tostring(text)
    return fakeof(texts(param, text), text, name)
end

function fakeof(all, text, name)
    if all == nil or text == nil then
        return nil
    end
    local fake = all.fake[text]
    if fake == nil and name ~= nil then
        fake = all.named[name]
    end
    if fake == nil and not all.done[text] then
        for _, label in ipairs(all.labels) do
            local before, behind = label[1], label[2]
            if #text > #before + #behind and string.sub(text, 1, #before) == before and
                    string.sub(text, #text - #behind + 1) == behind then
                fake = label[3] .. string.sub(text, #before + 1, #text - #behind) .. label[4]
                break
            end
        end
    end
    return (fake ~= text and fake or nil)
end

-- The fake name of a screen by its type, which only up to Android 13 tells the text whatever language it is in
function screen(param, name, kind)
    local resource = luajava.bindClass('android.os.Build$VERSION').SDK_INT < 34 and SCREENS[kind] or nil
    return fakeof(param:getValue('locale.screens', nil), name, resource)
end

-- The resource of the name of the internal storage, which only the one emulated volume without an id has
function internal(volume)
    return (volume:isEmulated() and volume:getUuid() == nil and 'storage_internal' or nil)
end

function displayinfo(param, info)
    if info == nil then
        return false
    end
    local old = info.name
    local fake = screen(param, old, info.type)
    if fake == nil then
        return false
    end
    info.name = fake
    return true, old, fake
end

-- Sets a field with a text to the fake one, where the class declares it and the hidden API rules show it. The fields are
-- listed like LuaJ lists them, which Android does not report as a use of a hidden API (see features.lua).
function setfield(param, object, name, resource)
    -- Lua sees a Class as its static members, so the methods of Class get the class as the object
    local class = luajava.bindClass('java.lang.Object').getClass(object)
    local fields = luajava.bindClass('java.lang.Class').getDeclaredFields(class)
    for index = 1, fields['length'] do
        if fields[index]:getName() == name then
            fields[index]:setAccessible(true)
            local old = fields[index]:get(object)
            local fake = translated(param, old, resource)
            if fake == nil then
                return false
            end
            fields[index]:set(object, fake)
            return true, tostring(old), fake
        end
    end
    return false
end

function after(hook, param)
    local method = hook:getMethodName()
    if param:getException() ~= nil then
        return false
    elseif method == 'readFromParcel' then
        return displayinfo(param, param:getThis())
    end
    local result = param:getResult()
    if method == '#sInstance' then
        -- When the hooks are installed: the names of the screens, and the screens DisplayManagerGlobal read before (see
        -- display_panel)
        local device = devicetags(param)
        param:putValue('locale.screens', device and made(param, device, SCREENS, {}), nil)
        if result == nil then
            return false
        end
        local ids = result:getDisplayIds()
        local changed, old, new = false, nil, nil
        for index = 1, ids['length'] do
            local restricted, from, to = displayinfo(param, result:getDisplayInfo(ids[index]))
            if restricted then
                changed, old, new = true, from, to
            end
        end
        return changed, old, new
    elseif result == nil then
        return false
    elseif method == 'CREATOR:createFromParcel' then
        local class = hook:getClassName()
        if class == 'android.os.storage.StorageVolume' then
            return setfield(param, result, 'mDescription', internal(result))
        elseif class == 'android.media.MediaRoute2Info' then
            return setfield(param, result, 'mName')
        end
        -- An intent, of which only the broadcasts of the network name have one of the texts
        local key = NETWORK[result:getAction()]
        local extras = key and result:getExtras()
        local old = extras and extras:getString(key)
        local fake = translated(param, old)
        if fake == nil then
            return false
        end
        extras:putString(key, fake)
        result:replaceExtras(extras)
        return true, old, fake
    end

    -- The getters and the services which give a text
    local fake
    if hook:getClassName() == 'android.view.Display' then
        local ok, kind = pcall(function() return param:getThis():getType() end)
        fake = screen(param, result, ok and kind)
    else
        fake = translated(param, result, method == 'getDescription' and internal(param:getThis()) or nil)
    end
    if fake == nil then
        return false
    end
    param:setResult(fake)
    return true, tostring(result), fake
end
