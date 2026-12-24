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

-- Settings people change, which together recognize a device (the device state of FingerprintJS),
-- with their values on a new device; NONE for settings which appear not set. The ringtone, notification and alarm
-- sounds appear set to None, like a user who chose silence, which leaves ringtone_set and the others at 1: the sound
-- the user chose tells about the user, the one of a new device the maker, and the copies Android plays them from are
-- missing too (see contentresolver_open).
-- The 12/24 hour clock is not included, because apps show times with it. Neither are the font scale,
-- the animator duration scale and whether accessibility or touch exploration is on: the framework
-- gives the real values too (Configuration.fontScale, ValueAnimator.getDurationScale, AccessibilityManager),
-- which cannot be faked without changing how the app works, and fake settings next to them would stand out.
-- The animations of the app itself run at the animator duration scale (ValueAnimator, RenderNodeAnimator and
-- AnimatedVectorDrawable read it in the app), which Remove animations of accessibility sets to 0, so faking it would
-- turn animations on; developer options set it apart from the window and transition scales, which the system applies
-- to the windows, so those two can have the value of a new device next to it.
-- Get.Applications turns accessibility and touch exploration off only when hidden services alone turn them on,
-- and AccessibilityManager agrees then (see SWITCHES).
-- Nor is the proxy (http_proxy), its host and port: the app process puts them in the System properties http.proxyHost
-- and http.proxyPort for its connections from ConnectivityManager.getDefaultProxy (ActivityThread), so a fake setting
-- would disagree with them, and hiding them there would break proxied networking.
local NONE = {}
local PERSONAL = {
    -- Global
    transition_animation_scale = '1.0',
    window_animation_scale = '1.0',
    data_roaming = '0',
    auto_time = '1',
    auto_time_zone = '1',
    -- Secure
    rtt_calling_mode = '0',
    -- System
    alarm_alert = NONE,
    ringtone = NONE,
    notification_sound = NONE,
    date_format = NONE,
    end_button_behavior = '2',
    screen_off_timeout = '60000',
    text_auto_replace = '1',
    text_auto_caps = '1',
    text_auto_punctuate = '1',
}

-- Secure settings which name apps, and what tells which of them stay visible: the keyboards ('input_method')
-- or the accessibility services ('accessibility'), see systemservices, else the package manager ('packages').
-- Lists are like com.example/.Keyboard;subtype:com.other/.Keyboard or com.example:com.other.
local COMPONENTS = {
    default_input_method = 'input_method',
    enabled_input_methods = 'input_method',
    input_methods_subtype_history = 'input_method',
    selected_spell_checker = 'input_method',
    -- The subtype of the spell checker, a hash code, which goes with it (see components)
    selected_spell_checker_subtype = 'input_method',
    enabled_accessibility_services = 'accessibility',
    touch_exploration_granted_accessibility_services = 'accessibility',
    accessibility_shortcut_target_service = 'accessibility',
    accessibility_button_target_component = 'accessibility',
    accessibility_button_targets = 'accessibility',
    accessibility_gesture_targets = 'accessibility',
    enabled_notification_listeners = 'packages',
    enabled_notification_assistant = 'packages',
    enabled_notification_policy_access_packages = 'packages',
    autofill_service = 'packages',
    voice_interaction_service = 'packages',
    assistant = 'packages',
    sms_default_application = 'packages',
    dialer_default_application = 'packages',
    enabled_print_services = 'packages',
    disabled_print_services = 'packages',
    enabled_vr_listeners = 'packages',
    screensaver_components = 'packages',
    screensaver_default_component = 'packages',
    screensaver_active_component = 'packages',
    nfc_payment_default_component = 'packages',
    credential_service = 'packages',
    credential_service_primary = 'packages',
    call_screening_default_component = 'packages',
    search_global_search_activity = 'packages',
    -- Read by Android in the app itself, which takes the engine of the system for one which is not installed
    -- (TtsEngines.getDefaultEngine); the languages are like com.example.engine:en_US,com.other.engine:de_DE
    tts_default_synth = 'packages',
    tts_default_locale = 'packages',
    voice_recognition_service = 'packages',
    -- Tiles of apps are like custom(com.example/.Tile), the others, of the system, like wifi
    sysui_qs_tiles = 'packages',
    qs_auto_tiles = 'packages',
    connected_apps_allowed_packages = 'packages',
    connected_apps_disallowed_packages = 'packages',
    -- The media button receiver of the last media app, like com.example/.Receiver,0,1
    media_button_receiver = 'packages',
}

-- Whether accessibility and touch exploration are on (true for touch exploration), which Android sets for the services
-- it binds; off when only hidden services turn them on, like AccessibilityManager tells the app (see service_filter)
local SWITCHES = { accessibility_enabled = false, touch_exploration_enabled = true }

-- The settings of COMPONENTS which keep a system app, like the other calls which name the app do: the default SMS and
-- phone apps (see default_app_filter) and the autofill service (see package_result), and those speech needs, see
-- components
local SYSTEM_KEPT = { sms_default_application = true, dialer_default_application = true, autofill_service = true,
    tts_default_synth = true, tts_default_locale = true, voice_recognition_service = true }

-- Lists of COMPONENTS which Android separates by a comma (DreamManagerService.componentsFromString) instead of a colon
local COMMAS = {
    screensaver_components = true,
    tts_default_locale = true,
    sysui_qs_tiles = true,
    qs_auto_tiles = true,
    connected_apps_allowed_packages = true,
    connected_apps_disallowed_packages = true,
}

-- Whether packages of keyboards are visible, see XParam.isVisible, and of accessibility services, see ownservice.
-- These come from the services, because the package manager does not tell about apps
-- which are hidden by the package visibility rules, like a system keyboard. See service_filter too.
-- Kept for a few seconds, apps read the settings often, like for each text field, and the lists rarely change
function systemservices(param, source)
    local context = param:getApplicationContext()
    local cached = param:getValue('services.' .. source, context)
    if cached ~= nil and os.time() - cached.at < 10 then
        return cached.packages
    end
    -- The lists of the services are hooked themselves (see service_filter),
    -- which would filter them and report them as calls of the app
    local infos = param:unhooked(function()
        local infos = {}
        if source == 'accessibility' then
            local am = context:getSystemService('accessibility')
            for _, list in ipairs({ am:getInstalledAccessibilityServiceList(), am:getEnabledAccessibilityServiceList(-1) }) do
                local items = list:toArray()
                for index = 1, items['length'] do
                    infos[#infos + 1] = items[index]:getResolveInfo().serviceInfo.applicationInfo
                end
            end
        elseif source == 'input_method' then
            local items = context:getSystemService('input_method'):getInputMethodList():toArray()
            for index = 1, items['length'] do
                infos[#infos + 1] = items[index]:getServiceInfo().applicationInfo
            end
        end
        return infos
    end)
    local packages = {}
    for _, ai in ipairs(infos) do
        local visible
        if source == 'accessibility' then
            visible = ownservice(param, ai)
        else
            visible = param:isVisible(ai)
        end
        packages[ai.packageName] = (packages[ai.packageName] or visible)
    end
    param:putValue('services.' .. source, { at = os.time(), packages = packages }, context)
    return packages
end

-- Whether an accessibility service is of the app itself, the only ones the app sees: those of system apps tell how the
-- user uses the device too, like a preinstalled screen reader.
-- The same function as in service_filter; a test compares them.
function ownservice(param, ai)
    return (ai == nil or ai.uid == param:getUid())
end

-- Whether accessibility, or touch exploration for touch, is on only for services of hidden apps, so it would be off on a
-- device without them. Android turns accessibility on while it binds services or runs a UiAutomation, and touch
-- exploration for bound services which ask for it (AccessibilityManagerService.updateAccessibilityEnabledSettingLocked
-- and updateTouchExplorationLocked); the enabled services are the bound ones, so without any, like for a UiAutomation,
-- it stays. Kept for a second, so a change shows within a second; with kept, only what is kept, nil when the services
-- are to be read again. The same function as in service_filter, which tells it for AccessibilityManager; a test
-- compares them.
function onlyhidden(param, touch, kept)
    local context = param:getApplicationContext()
    local cached = param:getValue('accessibility.onlyhidden', context)
    if cached == nil or os.time() - cached.at >= 1 then
        if kept then
            return nil
        end
        -- The list is hooked itself, which would filter it and report it as a call of the app
        local items = param:unhooked(function()
            return context:getSystemService('accessibility'):getEnabledAccessibilityServiceList(-1):toArray()
        end)
        cached = { at = os.time(), visible = {}, hidden = {} }
        for index = 1, items['length'] do
            local service = items[index]
            local hidden = not ownservice(param, service:getResolveInfo().serviceInfo.applicationInfo)
            local of = (hidden and cached.hidden or cached.visible)
            of.enabled = true
            -- FLAG_REQUEST_TOUCH_EXPLORATION_MODE turns it on with CAPABILITY_CAN_REQUEST_TOUCH_EXPLORATION, or for a service
            -- of an app for Android 4.2 or older with a grant of the user (canRequestAndRequestsTouchExplorationLocked); a
            -- hidden service counts by the flag alone and a visible one only with the capability, so neither keeps it on
            of.touch = (of.touch or bit32.band(service.flags, 4) ~= 0 and (hidden or bit32.band(service:getCapabilities(), 2) ~= 0))
        end
        param:putValue('accessibility.onlyhidden', cached, context)
    end
    local kind = (touch and 'touch' or 'enabled')
    return (cached.hidden[kind] == true and cached.visible[kind] ~= true)
end

-- The default app of a device on which the user did not choose one: the dialer of the system, or the SMS app
-- the configuration of the system names, else a system app which can be the default; nil when there is none.
-- The same function as in default_app_filter, which tells it for the hidden default app too; a test compares them.
function systemdefault(param, dialer)
    -- Its lookups are hooked themselves (see package_probe and generic_filter_by_uid),
    -- which would restrict them and report them as calls of the app
    return param:unhooked(function()
        local context = param:getApplicationContext()
        local names = {}
        if dialer then
            -- Public as of Android 10, hidden before
            local telecom = context:getSystemService('telecom')
            if telecom ~= nil then
                local ok, name = pcall(telecom.getSystemDialerPackage, telecom)
                names[#names + 1] = (ok and name or nil)
            end
        else
            -- The role default of Android 10 and later, the default of SmsApplication before
            local resources = luajava.bindClass('android.content.res.Resources'):getSystem()
            for _, config in ipairs({ 'config_defaultSms', 'default_sms_application' }) do
                local id = resources:getIdentifier(config, 'string', 'android')
                if id ~= 0 then
                    names[#names + 1] = resources:getString(id)
                end
            end
        end

        -- The configured app need not be installed or enabled
        local pm = context:getPackageManager()
        local infos = {}
        for _, name in ipairs(names) do
            local ok, ai = pcall(pm.getApplicationInfo, pm, name, 0)
            if ok then
                infos[#infos + 1] = ai
            end
        end
        local intent = luajava.newInstance('android.content.Intent',
                dialer and 'android.intent.action.DIAL' or 'android.provider.Telephony.SMS_DELIVER')
        local ok, list = pcall(dialer and pm.queryIntentActivities or pm.queryBroadcastReceivers, pm, intent, 0)
        if ok and list ~= nil then
            local items = list:toArray()
            for index = 1, items['length'] do
                infos[#infos + 1] = items[index].activityInfo.applicationInfo
            end
        end
        for _, ai in ipairs(infos) do
            if ai ~= nil and ai.enabled ~= false and ai.packageName ~= param:getPackageName() and param:isVisible(ai) then
                return ai.packageName
            end
        end
        return nil
    end)
end

local FLAG_SYSTEM = 1

-- Whether a keyboard or spell checker is of a system app, like InputMethodInfo.isSystem
function system(info)
    return bit32.band(info:getServiceInfo().applicationInfo.flags, FLAG_SYSTEM) ~= 0
end

-- Whether a keyboard only adds to the others, like InputMethodInfo.isAuxiliaryIme, which apps may not call (hidden):
-- it has subtypes and all are auxiliary. shortcut: also the subtypes the keyboard added later, which isAuxiliaryIme
-- leaves out, upgrade when a keyboard is seen adding others than those of its kind.
function auxiliary(info)
    local count = info:getSubtypeCount()
    for index = 0, count - 1 do
        if not info:getSubtypeAt(index):isAuxiliary() then
            return false
        end
    end
    return count > 0
end

-- Whether a keyboard has a subtype of the keyboard mode, of English when asked, like containsSubtypeOf of
-- InputMethodUtils without the country
function typing(info, english)
    for index = 0, info:getSubtypeCount() - 1 do
        local subtype = info:getSubtypeAt(index)
        if string.lower(subtype:getMode()) == 'keyboard' and
                (not english or string.lower(string.match(subtype:getLocale(), '^[^_]*')) == 'en') then
            return true
        end
    end
    return false
end

-- The enabled keyboards of a device without the hidden apps, in their order: the ones which stay visible, and when one
-- is hidden and no keyboard is left which is not auxiliary (like voice typing), after them the installed system
-- keyboards, which InputMethodManagerService enables then (buildInputMethodListLocked).
-- shortcut: all visible system keyboards with a keyboard subtype, where Android enables those which are default for
-- the system language (getDefaultEnabledImes) and with none left voice typing too, upgrade when devices with more than
-- one system keyboard are seen. The same function as in service_filter, which gives them as the enabled ones.
function keyboards(param, items)
    -- The lists are hooked themselves (see service_filter), which would report them as calls of the app
    return param:unhooked(function()
        local manager = param:getApplicationContext():getSystemService('input_method')
        items = items or manager:getEnabledInputMethodList():toArray()
        local kept = {}
        local typed = false
        for index = 1, items['length'] do
            local info = items[index]
            if param:isVisible(info:getServiceInfo().applicationInfo) then
                kept[#kept + 1] = info
                typed = typed or not auxiliary(info)
            end
        end
        if #kept < items['length'] and not typed then
            local installed = manager:getInputMethodList():toArray()
            for index = 1, installed['length'] do
                local info = installed[index]
                if system(info) and param:isVisible(info:getServiceInfo().applicationInfo) and not auxiliary(info) and
                        typing(info, false) then
                    kept[#kept + 1] = info
                end
            end
        end
        return kept
    end)
end

-- The keyboard a device without the hidden apps would use, of its enabled ones (see keyboards), like
-- InputMethodManagerService chooses one (getMostApplicableDefaultIME): searching from the last one, the first system
-- keyboard which is not auxiliary and has an English keyboard subtype, else the first system keyboard which is not
-- auxiliary the search met, else the first enabled one; nil when none is left. The same function as in service_filter,
-- which gives it as the current keyboard; a test compares them.
function keyboard(param)
    local items = keyboards(param)
    local found
    for index = #items, 1, -1 do
        local info = items[index]
        if system(info) and not auxiliary(info) then
            if typing(info, true) then
                return info
            end
            found = found or info
        end
    end
    return found or items[1]
end

-- The spell checker a device without the hidden apps would use: the first one of a system app which stays visible;
-- nil when none is left. shortcut: TextServicesManagerService takes the first one with a subtype of the system language
-- (findAvailSystemSpellCheckerLocked), upgrade when devices with more than one system spell checker are seen. The same
-- function as in service_filter; a test compares them.
function spellchecker(param)
    return param:unhooked(function()
        local manager = param:getApplicationContext():getSystemService('textservices')
        -- Public as of Android 12, hidden before, as an array which is null when there are none
        local ok, list = pcall(manager.getEnabledSpellCheckerInfos, manager)
        local items = (ok and list:toArray() or manager:getEnabledSpellCheckers())
        for index = 1, (items ~= nil and items['length'] or 0) do
            if system(items[index]) and param:isVisible(items[index]:getServiceInfo().applicationInfo) then
                return items[index]
            end
        end
        return nil
    end)
end

-- The speech recognizer a device without the hidden apps would use: the first one of a system app which stays visible,
-- like VoiceInteractionManagerService takes it (findAvailRecognizer), nil when there is none.
-- shortcut: a default recognizer of the configuration of the system comes before it from Android 12, upgrade when
-- devices with more than one system recognizer are seen
function recognizer(param)
    return param:unhooked(function()
        local intent = luajava.newInstance('android.content.Intent', 'android.speech.RecognitionService')
        local items = param:getApplicationContext():getPackageManager():queryIntentServices(intent, 0):toArray()
        for index = 1, items['length'] do
            local info = items[index].serviceInfo
            if bit32.band(info.applicationInfo.flags, FLAG_SYSTEM) ~= 0 and param:isVisible(info.applicationInfo) then
                return luajava.newInstance('android.content.ComponentName', info.packageName, info.name):flattenToShortString()
            end
        end
        return nil
    end)
end

-- Whether the app can change secure settings: Android's own, like Settings, and apps given the permission, like with adb
function writer(param)
    local context = param:getApplicationContext()
    return (context:checkSelfPermission('android.permission.WRITE_SECURE_SETTINGS') == 0)
end

-- The entries of a list which name visible apps, nil when none are left; the one default SMS or phone app becomes
-- the one of the system, apps expect there is one, the current keyboard, spell checker and speech recognizer the ones
-- Android would choose instead, see keyboard, spellchecker and recognizer, and the enabled keyboards get the ones
-- Android enables when none is left, see keyboards
function components(param, key, value)
    -- The subtype of the spell checker, which Android resets when it chooses another spell checker
    -- (TextServicesData.setCurrentSpellChecker); reset too when the spell checker cannot be read
    if key == 'selected_spell_checker_subtype' then
        local ok, current = pcall(param.unhooked, param, function()
            return luajava.bindClass('android.provider.Settings$Secure'):getString(
                    param:getApplicationContext():getContentResolver(), 'selected_spell_checker')
        end)
        if ok and (current == nil or components(param, 'selected_spell_checker', current) == current) then
            return value
        end
        return '0'
    end

    local source = COMPONENTS[key]
    local services
    local kept = {}
    local dropped = false
    -- A setting without entries stays as it is, like an empty accessibility_shortcut_target_service of Android 14
    if value == '' then
        return value
    end
    local separator = (COMMAS[key] and ',' or ':')
    for entry in string.gmatch(value, '[^' .. separator .. ']+') do
        local packageName = string.match(entry, '^[^/;:]+')
        local visible
        if key == 'sysui_qs_tiles' or key == 'qs_auto_tiles' then
            packageName = string.match(entry, '^custom%(([^/%)]+)')
            visible = (packageName == nil or nil)
        end
        if services == nil then
            services = systemservices(param, source)
        end
        if visible == nil then
            visible = services[packageName]
        end
        if visible == nil then
            if source == 'accessibility' then
                -- Of the app itself only, also a service it no longer has; the features of the framework, like
                -- com.android.server.accessibility/ColorInversion and magnification, which has no package, like
                -- com.android.server.accessibility.MagnificationController, tell how the user uses the device too
                visible = (packageName == param:getPackageName())
            elseif SYSTEM_KEPT[key] then
                -- Whether the package manager tells about the app, and it is a system app or the app itself, like the
                -- app's other calls which name it; an app hidden by the package visibility rules is not visible
                visible = param:isInstalledVisible(packageName)
            else
                -- Only the app itself: no other app, also of the system, like the screensaver of the clock, which the
                -- Android code in the app does not read from these settings
                visible = (packageName == param:getPackageName())
            end
        end
        if visible then
            kept[#kept + 1] = entry
        else
            dropped = true
        end
    end
    if key == 'enabled_input_methods' and dropped then
        -- After them the keyboards Android enables when none is left, without subtypes, like it adds them
        -- (appendAndPutEnabledInputMethodLocked)
        local ids = {}
        for _, entry in ipairs(kept) do
            ids[string.match(entry, '^[^;]+')] = true
        end
        local ok, infos = pcall(keyboards, param)
        for _, info in ipairs(ok and infos or {}) do
            if not ids[info:getId()] then
                kept[#kept + 1] = info:getId()
            end
        end
    end
    local fake = table.concat(kept, separator)
    if fake == '' then
        fake = nil
        if key == 'default_input_method' or key == 'selected_spell_checker' then
            -- The keyboard or spell checker a device without the hidden apps would use, else none, which Android keeps
            -- as an empty setting (InputMethodManagerService, TextServicesManagerService)
            local ok, info = pcall(key == 'default_input_method' and keyboard or spellchecker, param)
            fake = (ok and info ~= nil and info:getId() or '')
        elseif key == 'voice_recognition_service' then
            local ok, component = pcall(recognizer, param)
            fake = (ok and component or '') -- Empty without one, like VoiceInteractionManagerService sets it
        elseif key == 'sms_default_application' or key == 'dialer_default_application' then
            fake = systemdefault(param, key == 'dialer_default_application')
        end
    end
    return fake
end

-- Identifiers which manufacturers and SDKs keep in settings, which all apps can read: they appear missing, like on
-- a device without them (variant oaid), in any table, since ROMs move them between Global, Secure and System
local IDENTIFIERS = {
    logging_id = true, -- A random id of the device for logs (Settings.Secure.LOGGING_ID), which old versions set
    -- The advertising identifier (OAID) of Huawei, its encrypted copy and its opt-out (HMS ads-identifier SDK);
    -- the other ids of the family match by their name (see identifier)
    pps_oaid = true, pps_oaid_c = true, pps_track_limit = true,
    oaid = true, oaid_limit_state = true, -- The OAID of Honor and its opt-out (Honor ads-identifier SDK)
    -- Other names of the OAID, VAID and AAID of the MSA SDKs and ROMs, like XPrivacyLua-EX lists them
    aaid = true, vaid = true, a_aid = true, old_aaid = true, new_aaid = true, ad_oaid = true, ad_vaid = true,
    ad_id = true, adid = true, ad_adid = true, mdm_uuid = true,
    advertising_id = true, limit_ad_tracking = true, -- The advertising identifier of Amazon Fire OS, with its opt-out
    mi_health_id = true, gcbooster_uuid = true, key_mqs_uuid = true, extm_uuid = true, -- Xiaomi
    ad_aaid = true, -- The identifier of the app of Xiaomi for advertising (AAID)
    op_security_uuid = true, -- OnePlus
    ['com.baidu.deviceid'] = true, ['com.baidu.deviceid.v2'] = true, ['com.baidu.uuid'] = true, -- Shared by SDKs of Baidu
    bd_setting_i = true, -- The device id of the SDKs of Baidu (mtj-sdk, lbsyun)
    dxCRMxhQkdGePGnp = true, mqBRboGZkQPcAkyk = true, -- Of older SDKs of Baidu, like XPrivacyLua-EX lists them
}

-- Whether a setting is an identifier: of IDENTIFIERS, or of the ids of Huawei (pps_ and a name ending with id, also
-- encrypted with _c, like pps_oaid_c and pps_vaid); not other settings of Huawei, like pps_version
function identifier(key)
    return IDENTIFIERS[key] ~= nil or string.match(key, '^pps_%l+id$') ~= nil or string.match(key, '^pps_%l+id_c$') ~= nil
end

-- The settings of the always-on VPN
local ALWAYSON = { always_on_vpn_app = true, always_on_vpn_lockdown = true, always_on_vpn_lockdown_whitelist = true }

-- The settings of fingerprint and face unlock, which the face service and the pages of Settings for the hardware write
-- and the settings provider does not set by default (fingerptint is the name of Android 16), so a device without the
-- hardware has none (see biometrics)
local BIOMETRIC = {
    face_unlock_keyguard_enabled = true, face_unlock_dismisses_keyguard = true, face_unlock_attention_required = true,
    face_unlock_app_enabled = true, face_unlock_always_require_confirmation = true, face_unlock_re_enroll = true,
    biometric_keyguard_enabled = true, biometric_app_enabled = true, sfps_performant_auth_enabled_v2 = true,
    screen_off_udfps_enabled = true, fingerprint_keyguard_enabled = true, fingerptint_app_enabled = true,
    face_keyguard_enabled = true, face_app_enabled = true,
}

-- Developer options, USB and wireless debugging and Stay awake (the power sources, 0 by default) appear off, and so do
-- the options which Settings turns off with developer options (DevelopmentSettingsDashboardFragment), like Show taps
-- and the app to debug. The options most devices have no value for, and those only adb sets, like the policy for hidden
-- APIs, appear never set, and the two which every device has a value for have that of a new device. The options Android
-- reads in the app itself, like the graphics driver, come with the start of the app and not by these settings. The
-- animation scales are of Read.Settings (see PERSONAL).
local DEVELOPER = {
    adb_enabled = '0', adb_wifi_enabled = '0', development_settings_enabled = '0', stay_on_while_plugged_in = '0',
    show_touches = '0', pointer_location = '0', debug_view_attributes = '0', wait_for_debugger = '0',
    always_finish_activities = '0', debug_app = NONE,
    mobile_data_always_on = '1', enable_non_resizable_multi_window = '0',
    verifier_verify_adb_installs = NONE, adb_allowed_connection_time = NONE,
    debug_view_attributes_application_package = NONE, hidden_api_policy = NONE, hidden_api_policy_p_apps = NONE,
    hidden_api_policy_pre_p_apps = NONE, hidden_api_blacklist_exemptions = NONE, art_verifier_verify_debuggable = NONE,
    enable_gpu_debug_layers = NONE, gpu_debug_app = NONE, gpu_debug_layers = NONE, gpu_debug_layers_gles = NONE,
    gpu_debug_layer_app = NONE, angle_debug_package = NONE, angle_gl_driver_all_angle = NONE,
    angle_gl_driver_selection_pkgs = NONE, angle_gl_driver_selection_values = NONE, show_angle_in_use_dialog_box = NONE,
    updatable_driver_all_apps = NONE, updatable_driver_prerelease_opt_in_apps = NONE,
    updatable_driver_production_opt_in_apps = NONE, updatable_driver_production_opt_out_apps = NONE,
    game_driver_all_apps = NONE, game_driver_opt_in_apps = NONE, game_driver_prerelease_opt_in_apps = NONE,
    game_driver_opt_out_apps = NONE, force_allow_on_external = NONE, force_resizable_activities = NONE,
    enable_freeform_support = NONE, force_desktop_mode_on_external_displays = NONE, override_desktop_mode_features = NONE,
    override_desktop_experience_features = NONE, overlay_display_devices = NONE, disable_window_blurs = NONE,
    secure_overlay_settings = NONE, enable_back_animation = NONE, enable_16k_pages = NONE, enable_webapp_minter = NONE,
    show_notification_channel_warnings = NONE, anr_show_background = NONE, show_first_crash_dialog_dev_option = NONE,
    bugreport_in_power_menu = NONE, enable_automatic_system_server_heap_dumps = NONE, cached_apps_freezer = NONE,
    autofill_logging_level = NONE, autofill_max_partitions_size = NONE, autofill_max_visible_datasets = NONE,
    ota_disable_automatic_update = NONE, tether_offload_disabled = NONE, enable_gnss_raw_meas_full_tracking = NONE,
    wifi_display_certification_on = NONE, wifi_verbose_logging_enabled = NONE, wifi_scan_throttle_enabled = NONE,
    wifi_connected_mac_randomization_enabled = NONE, enhanced_mac_randomization_force_enabled = NONE,
    non_persistent_mac_randomization_force_enabled = NONE, bluetooth_le_audio_sharing_ui_preview_enabled = NONE,
    usb_audio_automatic_routing_disabled = NONE, ['debug.force_rtl'] = NONE,
}

-- What Android writes down about the device itself, for all apps the same: the build which made the settings, like
-- Build.ID, and what comes from the use of the device and so differs on each one: the time the theme changed last (in
-- the JSON of theme_customization_overlay_packages, in milliseconds), a hash of the rules of Do Not Disturb with their
-- random ids, times of other events, like the last midnight of the time zone (network_watchlist_last_report_time), and
-- counts of starts and gestures. Those appear not set, like on a new device.
local DEVICE = {
    database_creation_buildid = 'unknown', coversheet_id = 'unknown',
    theme_customization_overlay_packages = NONE, zen_mode_config_etag = NONE, Phenotype_boot_count = NONE,
    night_display_last_activated_time = NONE, automatic_storage_manager_last_run = NONE,
    parental_control_last_update = NONE, ui_night_mode_last_computed = NONE, low_power_manual_activation_count = NONE,
    manual_ringer_toggle_count = NONE, skip_gesture_count = NONE, skip_touch_count = NONE,
    silence_alarms_gesture_count = NONE, silence_alarms_touch_count = NONE, silence_timer_gesture_count = NONE,
    silence_timer_touch_count = NONE, silence_call_gesture_count = NONE, silence_call_touch_count = NONE,
    silence_notification_gesture_count = NONE, aware_tap_pause_gesture_count = NONE, aware_tap_pause_touch_count = NONE,
    assist_handles_learning_time_elapsed_millis = NONE, assist_handles_learning_event_count = NONE,
    network_watchlist_last_report_time = NONE,
}

-- The estimates of the time left on battery which the system UI writes down on Android 9 to 12, from how the device is
-- used: not set, like before the first one (see computeBatteryTimeRemaining in battery)
local ESTIMATES = {
    battery_estimates_last_update_time = true, time_remaining_estimate_millis = true,
    time_remaining_estimate_based_on_usage = true, average_time_to_discharge = true,
}

-- Local times Android writes down, which tell the offset of the time zone: the last midnight, when the network was
-- reported, and the date and time Night Light went on, which an app that sees it change compares with the clock
local LOCALTIMES = { network_watchlist_last_report_time = true, night_display_last_activated_time = true }

-- The other settings which hooks change
local HOOKED = {
    android_id = true, bluetooth_name = true, device_name = true, wifi_p2p_device_name = true, boot_count = true,
    low_power = true, low_power_sticky = true, system_locales = true, private_dns_specifier = true, private_dns_mode = true,
    bluetooth_address = true, selected_input_method_subtype = true, accessibility_captioning_locale = true,
    next_alarm_formatted = true,
}

-- The value of a setting of PERSONAL on a new device, nil for other settings. Devices with more than one SIM keep data
-- roaming for each, as data_roaming with the id of the subscription (DcTracker, GlobalSettingsHelper), like data_roaming1,
-- and the id is taken as it is, so a minus sign is allowed; TelephonyManager.isDataRoamingEnabled reads that one.
function personal(key)
    if string.match(key, '^data_roaming%-?%d+$') then
        return PERSONAL.data_roaming
    end
    return PERSONAL[key]
end

-- Whether a setting is of one paired Bluetooth device, whose address ends its name, like
-- bluetooth_headset_priority_00:11:22:33:44:55, which Android 9 lists to every app (later in Bluetooth itself)
function paired(key)
    return string.match(key, '^bluetooth_.*%x%x:%x%x:%x%x:%x%x:%x%x:%x%x$') ~= nil
end

-- Whether hooks change the setting; the hooked methods are called for all settings, so check the name first
function hooked(key)
    return key ~= nil and (HOOKED[key] ~= nil or paired(key) or DEVELOPER[key] ~= nil or ALWAYSON[key] ~= nil or COMPONENTS[key] ~= nil or personal(key) ~= nil or
            BIOMETRIC[key] ~= nil or SWITCHES[key] ~= nil or DEVICE[key] ~= nil or ESTIMATES[key] or identifier(key))
end

-- The fake languages, normalized, without tags which are no language (und) and without repeats,
-- which LocaleList does not allow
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

-- The language of a subtype of a keyboard: its language tag (Android 7), else its locale like en_US; '' for none.
-- The same function as in locale, which a test compares.
function subtypetag(subtype)
    local tag = subtype:getLanguageTag()
    if tag == nil or tag == '' then
        tag = string.gsub(subtype:getLocale() or '', '_', '-')
    end
    return tag
end

-- Whether a subtype of a keyboard has a fake language, or none, like one for handwriting; a tag of a language alone,
-- like uk, is one of the fake ones with that language. The same function as in locale, which a test compares.
function typed(subtype, fake)
    local tag = subtypetag(subtype)
    if tag == '' then
        return true
    end
    local locale = luajava.bindClass('java.util.Locale')
    tag = locale:forLanguageTag(tag):toLanguageTag()
    for _, item in ipairs(fake) do
        if tag == item or tag == locale:forLanguageTag(item):getLanguage() then
            return true
        end
    end
    return false
end

-- Secure settings which name subtypes of keyboards by their hashCode (InputMethodInfo.getSubtypeAt): the enabled ones of
-- each keyboard, like com.example/.Keyboard;-921088104;529847764:com.other/.Keyboard, the ones used last, like
-- com.example/.Keyboard;-921088104, and the selected one of the keyboard in use, -1 for none
local SUBTYPES = { enabled_input_methods = true, input_methods_subtype_history = true, selected_input_method_subtype = true }

-- The other settings which name a language the user chose: of captions (CaptioningManager.getLocale), like en_US, and of the
-- spell checker, by the hashCode of its subtype
local TEXT_LANGUAGES = { accessibility_captioning_locale = NONE, selected_spell_checker_subtype = '0' }

-- Whether the subtypes of all keyboards have a fake language (see typed), by the id of the keyboard and the hashCode of
-- the subtype, also of keyboards the hooks of other groups hide from the app; nil when the keyboards cannot be read.
-- Kept for a few seconds, like systemservices.
function typedids(param, fake)
    local context = param:getApplicationContext()
    local cached = param:getValue('subtypes.typed', context)
    if cached ~= nil and os.time() - cached.at < 10 then
        return cached.keyboards
    end
    local ok, keyboards = pcall(param.unhooked, param, function()
        local all = {}
        local infos = context:getSystemService('input_method'):getInputMethodList():toArray()
        for index = 1, infos['length'] do
            local ids = {}
            for at = 0, infos[index]:getSubtypeCount() - 1 do
                local subtype = infos[index]:getSubtypeAt(at)
                ids[tostring(subtype:hashCode())] = typed(subtype, fake)
            end
            all[infos[index]:getId()] = ids
        end
        return all
    end)
    if not ok then
        return nil
    end
    param:putValue('subtypes.typed', { at = os.time(), keyboards = keyboards }, context)
    return keyboards
end

-- A setting of SUBTYPES with only the subtypes of the fake languages or of none, which the getters of InputMethodManager
-- keep too (see locale): an entry of the history with another one goes, and the selected one becomes the one in use the
-- app gets, the first enabled subtype of the keyboard with a fake language, else none. An id which is no subtype of the
-- keyboard goes too, the getters leave it out; when the keyboards cannot be read every id goes.
function subtyped(param, key, value)
    local fake = fakes(param)
    local keyboards = typedids(param, fake)
    -- Whether an id of a subtype of a keyboard goes; for the selected one, which does not name its keyboard, by all of them
    local function hidden(keyboard, id)
        if id == '-1' then
            return false
        elseif keyboards == nil then
            return true
        elseif keyboard ~= nil then
            return (keyboards[keyboard] or {})[id] ~= true
        end
        local known = false
        for _, ids in pairs(keyboards) do
            if ids[id] == false then
                return true
            end
            known = (known or ids[id] == true)
        end
        return not known
    end

    if key == 'selected_input_method_subtype' then
        if not hidden(nil, value) then
            return value
        end
        local found, id = pcall(param.unhooked, param, function()
            local manager = param:getApplicationContext():getSystemService('input_method')
            local items = manager:getEnabledInputMethodSubtypeList(nil, true):toArray()
            for index = 1, items['length'] do
                if typed(items[index], fake) then
                    return tostring(items[index]:hashCode())
                end
            end
            return '-1'
        end)
        return (found and id or '-1')
    end

    local entries = {}
    for entry in string.gmatch(value, '[^:]+') do
        local ids = {}
        for id in string.gmatch(entry, '[^;]+') do
            ids[#ids + 1] = id
        end
        local kept = { ids[1] }
        for index = 2, #ids do
            if not hidden(ids[1], ids[index]) then
                kept[#kept + 1] = ids[index]
            end
        end
        if key == 'enabled_input_methods' or #kept == #ids then
            entries[#entries + 1] = table.concat(kept, ';')
        end
    end
    return table.concat(entries, ':')
end

-- The fake value of a setting for a variant: true and the fake value, or false when it stays
-- The text of the next alarm, like "Thu 7:00 AM", which Android makes in the time zone and the language of the device,
-- while AlarmManager.getNextAlarmClock gives its time in UTC: made again from that time, like Android does
-- (AlarmManagerService.formatNextAlarm), in the fake zone (timezone) or language, and the other one as the app has it,
-- which is the fake one too when its group is restricted; not set when it cannot be made.
-- shortcut: an app which set another default zone or language for itself gets the text in that one, use the ones of the
-- device when apps check it
function alarmtext(param, name)
    local ok, text = pcall(function()
        local context = param:getApplicationContext()
        local info = context:getSystemService('alarm'):getNextAlarmClock()
        if info == nil then
            return ''
        end
        local locales = luajava.bindClass('java.util.Locale')
        local zones = luajava.bindClass('java.util.TimeZone')
        local locale = (name == 'timezone' and locales:getDefault() or locales:forLanguageTag(fakes(param)[1]))
        local zone = zones:getDefault()
        if name == 'timezone' then
            local id = param:getSetting('value.timezone')
            zone = zones:getTimeZone((id == nil or id == '') and 'UTC' or id)
        end
        local formats = luajava.bindClass('android.text.format.DateFormat')
        local pattern = formats:getBestDateTimePattern(locale, formats:is24HourFormat(context) and 'EHm' or 'Ehma')
        local format = luajava.newInstance('java.text.SimpleDateFormat', pattern, locale)
        format:setTimeZone(zone)
        return format:format(luajava.newInstance('java.util.Date', info:getTriggerTime()))
    end)
    return (ok and text or nil)
end

function fakesetting(param, name, key, result)
    if name == 'android_id' and key == 'android_id' then
        local fake = param:getSetting('value.android_id')
        if fake == nil then
            -- Only if the boot values could not be read: value.android_id is the one of Fake values or of the service
            fake = '0000000000000000'
        end
        -- Settings.Secure.getString calls the hooked getStringForUser
        if fake == result then
            return false
        end
        return true, fake
    elseif name == 'device_name' and key == 'device_name' then
        -- The name of the device, which users set, often with their own name: the model, which Android gives when
        -- the user did not set one, the fake Build.MODEL (see generic_unknown_value)
        if result == 'unknown' then
            return false
        end
        return true, 'unknown'
    elseif name == 'device_name' and DEVICE[key] ~= nil then
        local fake = DEVICE[key]
        if fake == NONE then
            fake = nil
        end
        if fake == result then
            return false
        end
        return true, fake
    elseif name == 'boot_count' and key == 'boot_count' then
        -- How often the device started, which Android counts from the first start: of a device started once
        if result == nil or result == '1' then
            return false
        end
        return true, '1'
    elseif (name == 'bluetooth_name' and key == 'bluetooth_name') or
            -- The name of the device for Wi-Fi Direct, which AOSP does not set
            (name == 'device_name' and key == 'wifi_p2p_device_name') or
            (name == 'oaid' and identifier(key)) then
        return true
    elseif (name == 'accessibility' and COMPONENTS[key] == 'accessibility') or
            (name == 'input_method' and COMPONENTS[key] ~= nil and COMPONENTS[key] ~= 'accessibility') then
        -- Keyboards and accessibility services, and the other apps named by settings, like notification listeners.
        -- Apps which can change the settings get them as they are: they write back what they read, like
        -- the keyboards and spell checkers the system server chooses when there are none, or an app enabling
        -- its accessibility service, which would remove the hidden apps for good
        if writer(param) then
            return false
        end
        local fake = components(param, key, result)
        if fake == result then
            return false
        end
        return true, fake
    elseif name == 'accessibility' and SWITCHES[key] ~= nil then
        -- Also for apps which can change the settings, like AccessibilityManager tells them: Android sets them from the
        -- services it binds, never reads accessibility_enabled and sets touch_exploration_enabled again when an app writes
        -- it (updateTouchExplorationLocked), so writing back what they read turns no service off.
        -- shortcut: a 0 written back to accessibility_enabled stays stored, for other apps to read, until the services or
        -- the state of accessibility change next (updateServicesLocked); upgrade if apps restoring settings do that.
        if result ~= '1' or not onlyhidden(param, SWITCHES[key]) then
            return false
        end
        return true, '0'
    elseif name == 'settings' and personal(key) ~= nil then
        local fake = personal(key)
        if fake == NONE then
            fake = nil
        end
        if fake == result then
            return false
        end
        return true, fake
    elseif name == 'adb' and DEVELOPER[key] ~= nil then
        local fake = DEVELOPER[key]
        if fake == NONE then
            fake = nil
        end
        -- An option which was never set stays unset, like on a device where it was never changed
        if result == nil or fake == result then
            return false
        end
        return true, fake
    elseif name == 'locale' and key == 'system_locales' then
        -- The languages the user chose, the fake ones, like Settings.System.getStringForUser of locale
        local fake = table.concat(fakes(param), ',')
        if result == '' or fake == result then
            return false
        end
        return true, fake
    elseif name == 'locale' and TEXT_LANGUAGES[key] ~= nil then
        -- The languages of captions and of the spell checker, if the user chose one, are the ones of a new device, which
        -- follow the device and the keyboard; apps which can change the settings get them as they are, like the subtypes
        local fake = TEXT_LANGUAGES[key]
        if result == nil or result == '' or result == fake or writer(param) then
            return false
        end
        return true, (fake ~= NONE and fake or nil)
    elseif name == 'locale' and SUBTYPES[key] then
        -- The subtypes of the keyboards; apps which can change the settings get them as they are, like the keyboards
        -- above, else they would disable the subtypes for good when they write back what they read
        if result == nil or writer(param) then
            return false
        end
        local fake = subtyped(param, key, result)
        if fake == result then
            return false
        end
        return true, fake
    elseif name == 'next_alarm' and key == 'next_alarm_formatted' then
        -- Empty without an alarm (AlarmManagerService), like AlarmManager.getNextAlarmClock tells (see next_alarm)
        if result == nil or result == '' then
            return false
        end
        return true, ''
    elseif (name == 'timezone' or name == 'locale' or name == 'alarm') and key == 'next_alarm_formatted' then
        if result == nil or result == '' then
            return false
        end
        local fake = alarmtext(param, name)
        if fake == result then
            return false
        end
        return true, fake
    elseif name == 'timezone' and LOCALTIMES[key] then
        if result == nil then
            return false
        end
        return true, nil
    elseif name == 'battery' and ESTIMATES[key] then
        if result == nil then
            return false
        end
        return true, nil
    elseif name == 'battery' and (key == 'low_power' or key == 'low_power_sticky') then
        -- Battery saver appears off, like PowerManager.isPowerSaveMode, also the one kept on after charging (sticky)
        if result == '0' then
            return false
        end
        return true, '0'
    elseif name == 'network' and (key == 'private_dns_specifier' or key == 'private_dns_mode') then
        -- The private DNS server, like abc123.dns.nextdns.io, which names the account of the user: none, like
        -- LinkProperties.getPrivateDnsServerName gives, the mode of a server by the hostname the automatic one
        if key == 'private_dns_specifier' then
            if result == nil then
                return false
            end
            return true, nil
        end
        if result ~= 'hostname' then
            return false
        end
        return true, 'opportunistic'
    elseif name == 'network' and paired(key) then
        if result == nil then
            return false
        end
        return true, nil
    elseif name == 'vpn' and ALWAYSON[key] ~= nil then
        -- The always-on VPN, which names its app before Android 12 and tells there is one later; not set on a device
        if result == nil then
            return false
        end
        return true, nil
    elseif name == 'biometrics' and BIOMETRIC[key] ~= nil then
        if result == nil then
            return false
        end
        return true, nil
    elseif name == 'mac' and key == 'bluetooth_address' then
        -- The Bluetooth MAC address, like BluetoothAdapter.getAddress
        local fake = '02:00:00:00:00:00'
        if result == fake then
            return false
        end
        return true, fake
    else
        return false
    end
end

-- The variants of the settings in each group, for the hooks of the settings provider
local PROVIDER = {
    identifiers = { 'android_id', 'oaid', 'mac' },
    tracking = { 'bluetooth_name', 'device_name', 'boot_count', 'next_alarm' },
    applications = { 'input_method', 'accessibility' },
    debugging = { 'adb' },
    settings = { 'settings' },
    battery = { 'battery' },
    locale = { 'locale' },
    timezone = { 'timezone' },
    vpn = { 'vpn' },
    biometrics = { 'biometrics' },
    network = { 'network' },
}

-- The fake value of a setting for the variants of a provider hook, like fakesetting
function fakeany(param, group, key, result)
    for _, name in ipairs(PROVIDER[group]) do
        local changed, value = fakesetting(param, name, key, result)
        if changed then
            return true, value
        end
    end
    return false
end

-- The setting a query selects, for rows without the name column, and the selection; the name is nil
-- when none. Like SettingsProvider: name=? or (name=?) with one argument, or name='android_id' or
-- (name="android_id"), where the name is between the first and the last quote
function selected(param)
    -- The query of API 26, which the other queries call, has the selection in its Bundle of query arguments
    local bundle = param:getArgument(2)
    if bundle == nil then
        return nil, nil
    end
    local selection = bundle:getString('android:query-arg-sql-selection')
    local args = bundle:getStringArray('android:query-arg-sql-selection-args')
    if selection == nil then
        return nil, nil
    end

    -- Without spaces around and without brackets
    local where = string.match(selection, '^%s*(.-)%s*$')
    local inner = string.match(where, '^%((.*)%)$')
    if inner ~= nil then
        where = string.match(inner, '^%s*(.-)%s*$')
    end
    if string.match(where, '^name%s*=%s*%?$') then
        if args ~= nil and args['length'] == 1 then
            return args[1], selection
        end
    elseif string.match(where, '^name%s*=%s*[\'"].*[\'"]$') then
        local first = math.max(string.find(selection, "'", 1, true) or 0, string.find(selection, '"', 1, true) or 0)
        local last = math.max(string.match(selection, ".*()'") or 0, string.match(selection, '.*()"') or 0)
        return string.sub(selection, first + 1, last - 1), selection
    end
    return nil, selection
end

-- call(LIST_secure) returns all settings, as lines like android_id=1234 (null when not set);
-- settings without a value are left out, like they are not set
function listed(param, group, result)
    local list = result:getStringArrayList('result_settings_list')
    if list == nil then
        return false
    end
    local lines = list:toArray()
    local kept = luajava.newInstance('java.util.ArrayList')
    local names = {}
    for index = 1, lines['length'] do
        local line = lines[index]
        local key, value = string.match(line, '^([^=]*)=(.*)$')
        local changed, fake = false
        if key ~= nil and value ~= 'null' and hooked(key) then
            changed, fake = fakeany(param, group, key, value)
        end
        if changed then
            names[#names + 1] = key
            if fake ~= nil then
                kept:add(key .. '=' .. fake)
            end
        else
            kept:add(line)
        end
    end
    if #names == 0 then
        return false
    end
    result:putStringArrayList('result_settings_list', kept)
    return true, table.concat(names, ',')
end

-- Puts the rows of the fake cursor in the result of a query, and returns the result then. ContentResolver and
-- ContentProviderClient return the cursor of the provider in a wrapper of their own (CursorWrapperInner), which releases
-- the provider when the app closes it: the wrapper stays, with the fake cursor in it (CursorWrapper.mCursor), so the result
-- is of the class of Android. The fields are listed like LuaJ lists them, which Android does not report to StrictMode
-- as a use of a hidden API, unlike getDeclaredField. shortcut: getWrappedCursor gives a MatrixCursor instead of the cursor
-- of the binder and getWindow none, upgrade to a cursor of a CursorWindow when apps check those.
function replace(param, result, fake)
    if param:isInstance(result, 'android.database.CursorWrapper') then
        local ok, done = pcall(function()
            -- Lua sees a Class as its static members, so the methods of Class get the class as the object
            local fields = luajava.bindClass('java.lang.Class').getDeclaredFields(luajava.bindClass('android.database.CursorWrapper'))
            for index = 1, fields['length'] do
                local field = fields[index]
                if field:getName() == 'mCursor' then
                    local inner = result:getWrappedCursor()
                    field:setAccessible(true)
                    field:set(result, fake)
                    inner:close()
                    return true
                end
            end
            return false
        end)
        if ok and done then
            return result
        end
    end
    -- A cursor of another class, or a wrapper which Android does not let change, is replaced by the fake one itself
    result:close()
    param:setResult(fake)
    return fake
end

-- The cursor of the same query with the name column last, for a query of all settings without it, which tells which value
-- is which; nil when it fails, like when the app cancelled the query
function named(param, columns)
    local projection = {}
    for index = 1, columns['length'] do
        projection[index] = columns[index]
    end
    projection[#projection + 1] = 'name'
    local ok, cursor = pcall(param.unhooked, param, function()
        return param:getThis():query(param:getArgument(0), projection, param:getArgument(2), param:getArgument(3))
    end)
    return (ok and cursor or nil)
end

-- The methods of the settings provider which read settings
local GETTERS = {
    GET_secure = true, GET_system = true, GET_global = true,
    LIST_secure = true, LIST_system = true, LIST_global = true,
}

-- Apps can read settings from the settings provider too, which Settings.*.getString use:
-- call(GET_secure, name) returns a bundle with the value, call(LIST_secure) all settings
-- and a query rows of names and values
function provider(hook, param, group)
    local target = param:getArgument(0)
    local authority = target
    -- ContentProviderClient.call(method, arg, extras) does not tell the provider, the getters are of settings;
    -- hooked up to Android 9 only, later it calls the hooked call(authority, method, arg, extras)
    local client = (string.find(hook:getName(), 'ContentProviderClient.call/', 1, true) == 1)
    if client then
        authority = (GETTERS[target] and 'settings' or nil)
    elseif type(target) ~= 'string' then
        authority = target:getAuthority()
    end
    -- Without the user, like 0@settings, which apps can add for their own user
    if authority ~= nil then
        authority = (string.gsub(authority, '^.*@', ''))
    end
    if authority ~= 'settings' then
        return false
    end

    local result = param:getResult()
    if result == nil then
        return false
    end

    if hook:getMethodName() == 'call' then
        local offset = (client and 0 or 1)
        local method = param:getArgument(offset)
        if method ~= nil and string.sub(method, 1, 5) == 'LIST_' then
            return listed(param, group, result)
        end
        local key = param:getArgument(offset + 1)
        if method == nil or string.sub(method, 1, 4) ~= 'GET_' or not hooked(key) then
            return false
        end
        local value = result:getString('value')
        if value == nil then
            return false
        end
        local changed, fakevalue = fakeany(param, group, key, value)
        if not changed then
            return false
        end
        result:putString('value', fakevalue)
        return true, value, fakevalue
    end

    -- A query of content://settings/secure or content://settings/secure/android_id
    local columns = result:getColumnNames()
    local nameIndex = result:getColumnIndex('name')
    local valueIndex = result:getColumnIndex('value')
    if valueIndex < 0 then
        return false
    end
    local segments = target:getPathSegments()
    local pathKey
    -- The rows come from the cursor of the provider, or from the same query with the name column for all settings
    -- without it; names are the settings of the rows a hook of another group already changed
    local source = result
    local names
    if segments:size() == 2 then
        pathKey = segments:get(1)
    elseif nameIndex < 0 then
        local selection
        pathKey, selection = selected(param)
        if selection == nil then
            if result:getCount() == 0 then
                return false
            end
            names = param:getValue('settings.names', result)
            if names == nil then
                source = named(param, columns)
                -- shortcut: which value is which cannot be told without the names, so there are none,
                -- upgrade when apps query all values with a cancelled or failing signal
                if source == nil then
                    replace(param, result, luajava.newInstance('android.database.MatrixCursor', columns))
                    return true
                end
                nameIndex = columns['length']
            end
        end
    end

    local fakecursor = luajava.newInstance('android.database.MatrixCursor', columns)
    local changed = false
    local kept = {}
    local position = source:getPosition()
    source:moveToPosition(-1)
    local row = 0
    while source:moveToNext() do
        row = row + 1
        local key = pathKey
        if names ~= nil then
            key = names[row]
        elseif nameIndex >= 0 then
            key = source:getString(nameIndex)
        end
        -- A setting which is not set has no row
        local values = {}
        local missing = false
        for index = 0, columns['length'] - 1 do
            local value
            local kind = source:getType(index)
            if kind == 1 then
                value = source:getLong(index)
            elseif kind == 2 then
                value = source:getDouble(index)
            elseif kind == 3 then
                value = source:getString(index)
            elseif kind == 4 then
                value = source:getBlob(index)
            end
            -- The provider fills each column named value, also one asked for twice, which getColumnIndex does not tell
            if columns[index + 1] == 'value' and value ~= nil and hooked(key) then
                local hit, fakevalue = fakeany(param, group, key, value)
                if hit then
                    changed = true
                    value = fakevalue
                    missing = (value == nil)
                end
            end
            values[index] = value
        end
        if not missing then
            kept[#kept + 1] = key
            local fakerow = fakecursor:newRow()
            for index = 0, columns['length'] - 1 do
                fakerow:add(values[index])
            end
        end
    end

    if source ~= result then
        param:unhooked(function() source:close() end)
    elseif not changed then
        result:moveToPosition(position)
    end
    if not changed then
        fakecursor:close()
        return false
    end
    local faked = replace(param, result, fakecursor)
    -- The hooks of the other groups get these rows, which have no names, and find their names here
    if source ~= result or names ~= nil then
        param:putValue('settings.names', kept, faked)
    end
    return true
end

-- The settings of the scales of IWindowManager.getAnimationScale and getAnimationScales by their index; the animator
-- duration scale (2) stays, like its setting
local SCALES = { [0] = 'window_animation_scale', [1] = 'transition_animation_scale' }

-- The window and transition animation scales of the window manager, like their settings: one by its index, or all
-- of them in an array, which the binder made for the app
function scales(param)
    local result = param:getResult()
    if param:getException() ~= nil or result == nil then
        return false
    end
    if type(result) == 'number' then
        local key = SCALES[param:getArgument(0)]
        local fake = key and tonumber(PERSONAL[key])
        if fake == nil or fake == result then
            return false
        end
        param:setResult(fake)
        return true, tostring(result), tostring(fake)
    end
    local old, new = {}, {}
    for index, key in pairs(SCALES) do
        local fake = tonumber(PERSONAL[key])
        if index < result['length'] and result[index + 1] ~= fake then
            old[#old + 1], new[#new + 1] = tostring(result[index + 1]), tostring(fake)
            result[index + 1] = fake
        end
    end
    if #old == 0 then
        return false
    end
    return true, table.concat(old, ' '), table.concat(new, ' ')
end

-- The names of the settings each variant fakes (see fakesetting), for the getters of a name, which apps call for all
-- settings, often: the script runs for these names only, once per read instead of once per restricted group. A value
-- ending in * is a prefix, which the script checks itself (see personal and identifier).
local function names(variant)
    local list = {}
    local function add(items, kind)
        for key, value in pairs(items) do
            if kind == nil or (kind == 'accessibility') == (value == 'accessibility') then
                list[#list + 1] = key
            end
        end
    end
    if variant == 'android_id' then
        add({ android_id = true })
    elseif variant == 'device_name' then
        add({ device_name = true, wifi_p2p_device_name = true })
        add(DEVICE)
    elseif variant == 'boot_count' or variant == 'bluetooth_name' then
        add({ [variant] = true })
    elseif variant == 'mac' then
        add({ bluetooth_address = true })
    elseif variant == 'oaid' then
        add(IDENTIFIERS)
        list[#list + 1] = 'pps_*'
    elseif variant == 'accessibility' then
        add(COMPONENTS, 'accessibility')
        add(SWITCHES)
    elseif variant == 'input_method' then
        add(COMPONENTS, 'other')
    elseif variant == 'settings' then
        add(PERSONAL)
        list[#list + 1] = 'data_roaming*'
    elseif variant == 'adb' then
        add(DEVELOPER)
    elseif variant == 'locale' then
        add({ system_locales = true })
        add(SUBTYPES)
        add(TEXT_LANGUAGES)
    elseif variant == 'alarm' or variant == 'next_alarm' then
        add({ next_alarm_formatted = true })
    elseif variant == 'timezone' then
        add({ next_alarm_formatted = true })
        add(LOCALTIMES)
    elseif variant == 'battery' then
        add({ low_power = true, low_power_sticky = true })
        add(ESTIMATES)
    elseif variant == 'network' then
        add({ private_dns_specifier = true, private_dns_mode = true })
    elseif variant == 'vpn' then
        add(ALWAYSON)
    elseif variant == 'biometrics' then
        add(BIOMETRIC)
    else
        return nil
    end
    return list
end

-- getStringForUser(resolver, name, user) of Secure, Global, System and NameValueCache, by the name; the other hooks run
-- for all calls
function filter(hook)
    if hook:getMethodName() ~= 'getStringForUser' then
        return nil
    end
    local list = names(string.match(hook:getName(), '/(.*)$'))
    if list == nil then
        return nil
    end
    return list, 1
end

function after(hook, param)
    -- Data roaming as the phone process reads it from the setting: off, like data_roaming, and like SubscriptionInfo
    -- (see telephony_createfromparcel). It has no arguments, so this comes before the name. The exception of Android
    -- stays, like the SecurityException without ACCESS_NETWORK_STATE.
    if hook:getMethodName() == 'isDataRoamingEnabled' then
        if param:getException() ~= nil or not param:getResult() then
            return false
        end
        param:setResult(false)
        return true, 'true', 'false'
    end

    if hook:getMethodName() == 'getAnimationScale' or hook:getMethodName() == 'getAnimationScales' then
        return scales(param)
    end

    -- The getters are called for all settings, so check the name first; the second argument of
    -- the provider hooks is the method of call (GET_secure, LIST_secure), the name of the setting for
    -- ContentProviderClient.call(method, arg, extras) or the projection of a query
    local key = param:getArgument(1)
    -- ContentProviderClient.call(LIST_secure, arg, extras) lists all settings, whatever the argument
    local method = param:getArgument(0)
    local listing = (type(method) == 'string' and string.sub(method, 1, 5) == 'LIST_')
    local getter = (not listing and type(key) == 'string' and string.sub(key, 1, 4) ~= 'GET_' and
            string.sub(key, 1, 5) ~= 'LIST_')
    if getter and not hooked(key) then
        return false
    end

    -- Hook names are like Function/variant
    local name = string.match(hook:getName(), '/(.*)$')
    local class = hook:getClassName()
    if class == 'android.content.ContentResolver' or class == 'android.content.ContentProviderClient' then
        return provider(hook, param, name)
    end
    -- A getter without a name, like Settings.Secure.getString(cr, null), is no call of the provider
    if not getter then
        return false
    end

    local result = param:getResult()
    if result == nil then
        return false
    end

    local changed, value = fakesetting(param, name, key, result)
    if not changed then
        return false
    end
    param:setResult(value)
    return true, result, value
end
