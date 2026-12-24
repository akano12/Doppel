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

-- Apps check whether specific apps are installed, like banking apps, messengers or apps for rooted devices.
-- The package is reported as not installed, like the package lists of the group Get.Applications are filtered.
-- Own packages and system packages stay visible, because the Android framework looks them up in the app process.
-- Other packages, also packages which are not installed, are looked up under a name which is not installed,
-- so the app gets the answer of Android itself, like an exception with the same message and stack trace,
-- in which the name is replaced by the name the app asked for.
-- An intent Android hands back, like to the callback of a sent PendingIntent, gets the names the app asked for too.
-- Usage access (the app op android:get_usage_stats, code 43) of the app itself reads as not granted, like the usage
-- statistics and events which need it (see usageevents_query): a check for the app's own uid which Android answers
-- with allowed gets MODE_DEFAULT, the mode of an app which never got access, and a note or start for the app itself
-- (also as the proxied package) which Android would allow is not made, so no access is recorded, and answers
-- MODE_DEFAULT too. An app of which the user switched access off (MODE_IGNORED) and a package which is not of the uid
-- keep the answer of Android. From Android 11 the idle state of another app needs usage access too, so another app is
-- not idle, and from Android 9 the standby bucket of a package of another uid does, which throws the SecurityException
-- of UsageStatsService, and how a package or a user id runs, which throws the one of ActivityManagerService.
-- A note or proxy note the app makes by itself for a hidden package is noted under a name which is not installed (see
-- before), like a check: Android 17 answers MODE_IGNORED for a package it does not find, where earlier versions
-- answered the default mode, so a hidden package answered allowed there.
-- A uri granted to a hidden app is granted to a name which is not installed, so Android neither refuses a provider which
-- gives no grants, which it does for an installed app only, nor makes a grant whose user id checkUriPermission finds.
-- shortcut: a hidden app which opened the app gets no uri by grantUriPermission either, only by the flags of an intent or
-- a result, which Android grants itself; let it through when apps are seen doing so, or the user makes the app visible.
-- shortcut: a proxy start, and a proxy note of usage access for another visible package, are still made and answer
-- like with access (the mode of that package, and a note), where Android without access answers MODE_DEFAULT, from
-- Android 14 MODE_ERRORED for a package it does not find; and an app which holds PACKAGE_USAGE_STATS as a permission
-- (privileged, or granted by adb) has usage access by MODE_DEFAULT, which checkSelfPermission tells; upgrade when apps
-- are seen doing either.

-- The arguments with a package, else it is the first argument
local arguments = {
    checkPermission = { 1 }, -- permission, package
    checkPackageNamePermission = { 1 }, -- permission, package
    checkSignatures = { 0, 1 },
    createSpeechRecognizer = { 1 }, -- context, component
    isAppFunctionEnabled = { 1 }, -- function, package
    getIntentSender = { 1, 5 }, -- type, package, token, name, request code, intents
    canPackageQuery = { 0, 1 }, -- source, target or targets
    getProperty = { 1 }, -- property, package or component
    getPropertyAsUser = { 1 }, -- property, package, class, user
    bindAppWidgetIdIfAllowed = { 2 }, -- widget, user, provider, options
    isCurrentSystemGallery = { 2 }, -- resolver, uid, package: true for uid 0 and a package which is installed
    getAccountVisibility = { 1 }, -- account, package
    setAccountVisibility = { 1 }, -- account, package, visibility
    isPermissionRevokedByPolicy = { 1 }, -- permission, package
    queryStatsForPackage = { 1 }, -- volume, package, user
    checkPackage = { 1 }, -- uid, package
    checkOpNoThrow = { 2 }, -- operation, uid, package
    unsafeCheckOpNoThrow = { 2 },
    checkOp = { 2 },
    unsafeCheckOp = { 2 },
    unsafeCheckOpRaw = { 2 },
    unsafeCheckOpRawNoThrow = { 2 },
    checkOpRawNoThrow = { 2 },
    updateAutomaticZenRule = { 1 }, -- id, rule
    checkAudioOp = { 3 }, -- operation, usage, uid, package
    checkAudioOpNoThrow = { 3 },
    setInstallerPackageName = { 0, 1 },
    -- context, request code, intent or intents: what a PendingIntent starts is sent by the system, past the hooks of
    -- the app, so one for a hidden app starts nothing
    getActivity = { 2 },
    getActivities = { 2 },
    getService = { 2 },
    getForegroundService = { 2 },
    getBroadcast = { 2 }
}

-- The provider which keeps the keys of contacts for messengers (E2eeContactKeysManager), from Android 15
local CONTACT_KEYS = 'com.android.contactkeys.contactkeysprovider'

-- The calls which name an app by its user id, the argument with it: Android looks up the packages of the user id for the
-- permission of a slice and fails with a NullPointerException for one which is not in use (SliceManagerService)
local uids = {
    getFlagsForUid = 0,
    isAppForeground = 0, -- Android 9, which later has no such call
    checkSlicePermission = 2, -- uri, process id, user id
    enforceSlicePermission = 2 -- uri, process id, user id, permissions, until Android 13 with a package after the uri
}

-- How packages and user ids run, also of the app itself, which needs usage access, with their names in the exception of
-- ActivityManagerService for an app without it (enforceCallingPermission, see after)
local running = {
    getPackageImportance = 'getPackageProcessState',
    getPackageProcessState = 'getPackageProcessState', -- the binder proxy beneath
    getUidImportance = 'getUidProcessState',
    getUidProcessState = 'getUidProcessState', -- from Android 12, like getUidProcessCapabilities
    getUidProcessCapabilities = 'getUidProcessState',
    addOnUidImportanceListener = 'registerUidObserver', -- until the first release of Android 14
    addOnUidImportanceListenerInternal = 'registerUidObserver' -- from Android 14
}

-- The standby buckets of a package, with their names in the exception of UsageStatsService (see after)
local buckets = {
    getAppStandbyBucket = 'app standby bucket',
    getAppMinStandbyBucket = 'min app standby bucket' -- from Android 13
}

-- The calls which name apps by an attribution source, with the argument of it, after the operation or the permission; by
-- the name of the hook, since the others of the same method name them by arguments
local sources = {
    ['PermissionCheckerManager.checkPermission'] = 1,
    ['PermissionCheckerManager.checkOp'] = 1,
    ['AppOpsManager.checkOpNoThrow/source'] = 1,
    ['AppOpsManager.unsafeCheckOpRawNoThrow/source'] = 1,
    ['AppOpsManager.noteOpNoThrow/source'] = 1,
    ['AppOpsManager.startOpNoThrow/source'] = 2, -- token, operation, source
    ['AppOpsManager.noteProxyOpNoThrow/source'] = 1,
    ['AppOpsManager.startProxyOpNoThrow/source'] = 1,
    ['AppOpsManager.startProxyOpNoThrow/source.33'] = 2 -- token, operation, source
}

-- The last user id Android gives an app, after all others, so it is not in use (Process.LAST_APPLICATION_UID)
local UNUSED_UID = 19999

-- The substitutes of the calls in progress on this thread, for after, which comes in reverse order
local calls = {}

-- The calls of the app ops with the argument of the uid, and for notes and starts, which record the access, of the
-- package (the proxied one of proxy calls). The packages of starts, and of notes for an app calling the app, are not
-- looked up under another name: the framework in the app notes with them for the apps calling it, like for a provider
-- of the app, which would deny them (notes the app makes by itself are, see before)
local ops = {
    checkOp = { uid = 1 },
    checkOpNoThrow = { uid = 1 },
    unsafeCheckOp = { uid = 1 },
    unsafeCheckOpNoThrow = { uid = 1 },
    unsafeCheckOpRaw = { uid = 1 },
    unsafeCheckOpRawNoThrow = { uid = 1 },
    checkOpRawNoThrow = { uid = 1 },
    noteOp = { uid = 1, package = 2, records = true },
    noteOpNoThrow = { uid = 1, package = 2, records = true },
    startOp = { uid = 1, package = 2, records = true },
    startOpNoThrow = { uid = 1, package = 2, records = true },
    noteProxyOp = { uid = 2, package = 1, records = true },
    noteProxyOpNoThrow = { uid = 2, package = 1, records = true },
    startProxyOp = { uid = 1, package = 2, records = true },
    startProxyOpNoThrow = { uid = 1, package = 2, records = true }
}

-- Whether a call of the app ops is about usage access of the app itself; a proxy note without a uid is for the uid
-- calling, like Android takes it
function ownusage(param, op)
    local code = param:getArgument(0)
    if code ~= 43 and code ~= 'android:get_usage_stats' then
        return false
    end
    local ok, uid = pcall(param.getArgument, param, op.uid)
    if not ok or type(uid) ~= 'number' then
        uid = luajava.bindClass('android.os.Binder'):getCallingUid()
    end
    return uid == param:getUid()
end

-- The exception of ActivityManagerService for a call of running without usage access
function notrunning(param, name)
    return luajava.newInstance('java.lang.SecurityException', 'Permission Denial: ' .. name .. ' from pid=' ..
        luajava.bindClass('android.os.Process'):myPid() .. ', uid=' .. param:getUid() ..
        ' requires android.permission.PACKAGE_USAGE_STATS')
end

-- Whether a package is of the app's own uid, looked up without the hooks of the app; one which is not installed is not
function ownuid(param, name)
    local ok, uid = pcall(param.unhooked, param, function()
        return param:getApplicationContext():getPackageManager():getPackageUid(name, 0)
    end)
    return ok and uid == param:getUid()
end

-- Whether Android allows usage access to the package of a call, asked without the hooks of the app
function granted(param, op)
    local ok, mode = pcall(param.unhooked, param, function()
        return param:getThis():checkOpNoThrow('android:get_usage_stats', param:getUid(), param:getArgument(op.package))
    end)
    return ok and mode == 0
end

-- The suffix of the names which are not installed, random, so an app cannot ask for a name which looks like a substitute
-- (see hide): of the app and new each boot (see FakeIds), so every process of the app uses the same names, like for a
-- PendingIntent which another process or a later start of the app looks up again; of the process without the service
function suffixof(param)
    local suffix = param:getSetting('package_probe.suffix')
    if suffix ~= nil then
        return suffix
    end
    local context = param:getApplicationContext()
    suffix = param:getValue('package_probe.suffix', context)
    if suffix == nil then
        suffix = '.x' .. math.random(100000000, 999999999)
        param:putValue('package_probe.suffix', suffix, context)
    end
    return suffix
end

-- The name to look up instead of a package, or nil when the package stays visible;
-- substitutes of hooks further out, like of getPackageInfo calling getPackageInfoAsUser, stay as they are
function hide(param, packageName, suffix, substitutes)
    -- The keys setAccountVisibility takes in place of a package, like android:accounts:key_legacy_visible, stay
    if packageName == nil or string.sub(packageName, -string.len(suffix)) == suffix or
            string.sub(packageName, 1, 17) == 'android:accounts:' or param:isPackageVisible(packageName) then
        return nil
    end
    local name = packageName .. suffix
    table.insert(substitutes, { name, packageName })
    return name
end

-- The name a substitute stands for, nil for other names
function unhide(name, suffix)
    if name == nil or string.len(name) <= string.len(suffix) or string.sub(name, -string.len(suffix)) ~= suffix then
        return nil
    end
    return string.sub(name, 1, -string.len(suffix) - 1)
end

-- The copy of an intent of the app, which the substitute made last keeps with the intent, see after
function copyof(substitutes, intent, copy)
    substitutes[#substitutes].intent = intent
    substitutes[#substitutes].copy = copy
    return copy
end

-- The argument with the name to look up instead, or nil when it stays
function substitute(param, value, suffix, substitutes)
    if type(value) == 'string' then
        return hide(param, value, suffix, substitutes)
    elseif value == nil then
        return nil
    elseif param:isInstance(value, 'android.content.ComponentName') then
        local name = hide(param, value:getPackageName(), suffix, substitutes)
        if name ~= nil then
            return luajava.newInstance('android.content.ComponentName', name, value:getClassName())
        end
    elseif param:isInstance(value, 'android.content.Intent') then
        -- LauncherApps.resolveActivity and PendingIntent, a copy, because the intent is of the app
        local component = value:getComponent()
        if component ~= nil then
            local name = hide(param, component:getPackageName(), suffix, substitutes)
            if name ~= nil then
                local intent = luajava.newInstance('android.content.Intent', value)
                intent:setComponent(luajava.newInstance('android.content.ComponentName', name, component:getClassName()))
                return copyof(substitutes, value, intent)
            end
        elseif value:getSelector() ~= nil then
            -- Android sends an intent with a selector by the selector, so its package does not count
            local selector = substitute(param, value:getSelector(), suffix, substitutes)
            if selector ~= nil then
                local intent = luajava.newInstance('android.content.Intent', value)
                intent:setSelector(selector)
                return copyof(substitutes, value, intent)
            end
        elseif value:getPackage() ~= nil then
            local name = hide(param, value:getPackage(), suffix, substitutes)
            if name ~= nil then
                return copyof(substitutes, value, luajava.newInstance('android.content.Intent', value):setPackage(name))
            end
        end
    elseif param:isInstance(value, '[Landroid.content.Intent;') then
        -- PendingIntent.getActivities, a copy, because the array is of the app
        local intents = nil
        for index = 1, value['length'] do
            local intent = substitute(param, value[index], suffix, substitutes)
            if intent ~= nil then
                if intents == nil then
                    local arrayClass = luajava.bindClass('java.lang.reflect.Array')
                    intents = arrayClass:newInstance(luajava.bindClass('android.content.Intent'), value['length'])
                    for copy = 1, value['length'] do
                        intents[copy] = value[copy]
                    end
                end
                intents[index] = intent
            end
        end
        return intents
    elseif param:isInstance(value, '[Ljava.lang.String;') then
        -- canPackageQuery, a copy, because the array is of the app
        local names = nil
        for index = 1, value['length'] do
            local name = hide(param, value[index], suffix, substitutes)
            if name ~= nil then
                if names == nil then
                    local arrayClass = luajava.bindClass('java.lang.reflect.Array')
                    names = arrayClass:newInstance(luajava.bindClass('java.lang.String'), value['length'])
                    for copy = 1, value['length'] do
                        names[copy] = value[copy]
                    end
                end
                names[index] = name
            end
        end
        return names
    elseif param:isInstance(value, 'android.content.pm.VersionedPackage') then
        local name = hide(param, value:getPackageName(), suffix, substitutes)
        if name ~= nil then
            -- The version is part of the message of the exception
            return luajava.newInstance('android.content.pm.VersionedPackage', name, value:getLongVersionCode())
        end
    elseif param:isInstance(value, 'android.os.Bundle') then
        -- The keys of contacts of an app (see named), a copy, because the extras are of the app
        local name = hide(param, value:getString('owner_package_name'), suffix, substitutes)
        if name ~= nil then
            local extras = luajava.newInstance('android.os.Bundle', value)
            extras:putString('owner_package_name', name)
            return extras
        end
    elseif param:isInstance(value, 'android.app.job.JobInfo') then
        -- JobScheduler, which refuses a job for a service of an installed app in another way than for a missing one
        return copywith(value, { service = substitute(param, value:getService(), suffix, substitutes) })
    elseif param:isInstance(value, 'android.app.AutomaticZenRule') then
        -- A rule of Do not disturb is refused when nothing is installed under its owner and its screen (from Android 10)
        local components = { owner = substitute(param, value:getOwner(), suffix, substitutes) }
        if luajava.bindClass('android.os.Build$VERSION').SDK_INT >= 29 then
            components.configurationActivity = substitute(param, value:getConfigurationActivity(), suffix, substitutes)
        end
        return copywith(value, components)
    elseif param:isInstance(value, 'java.util.List') then
        -- setComponentEnabledSettings, a copy, because the list is of the app
        local settings = nil
        for index = 0, value:size() - 1 do
            local setting = enabledsetting(param, value:get(index), suffix, substitutes)
            if setting ~= nil then
                if settings == nil then
                    settings = luajava.newInstance('java.util.ArrayList', value)
                end
                settings:set(index, setting)
            end
        end
        return settings
    end
    return nil
end

-- Whether a hook is of the call method of a provider, not of the one of TelephonyManager, which calls a number
function ofprovider(hook)
    return hook:getMethodName() == 'call' and hook:getClassName() ~= 'android.telephony.TelephonyManager'
end

-- The provider of a call (authority, method, argument, extras), without the user in front, like in 0@media
function providerof(param)
    return (string.gsub(param:getArgument(0) or '', '^.*@', ''))
end

-- The arguments of a call to a provider of Android which name an app: the media provider tells whether an app is the
-- gallery by the argument, and the provider of the keys of contacts sets the keys of the app in the extras, which it
-- refuses in another way for one which is not installed. The classes for these only make the call, so an app can too.
function named(param)
    local authority = providerof(param)
    if authority == CONTACT_KEYS then
        return { 3 }
    end
    return (authority == 'media' and param:getArgument(1) == 'is_system_gallery') and { 2 } or {}
end

-- Takes the keys of contacts which hidden apps keep, with their names, out of the answer of the provider, which is a
-- copy for the app
function withoutkeys(param, answer)
    local keys = answer:getParcelableArrayList('key_contact_keys')
    local visible, packageName = luajava.newInstance('java.util.ArrayList'), nil
    for index = 0, (keys ~= nil and keys:size() or 0) - 1 do
        local key = keys:get(index)
        if param:isPackageVisible(key:getOwnerPackageName()) then
            visible:add(key)
        else
            packageName = key:getOwnerPackageName()
        end
    end
    if packageName == nil then
        return false
    end
    answer:putParcelableArrayList('key_contact_keys', visible)
    return true, packageName
end

-- An object of the app with other components in its fields, by the names of these, nil without any: a copy, because the
-- object is of the app, made from its parcel, since not every version has a builder which takes one. The fields are
-- listed like LuaJ lists them, which Android does not report as a use of a hidden API (see features.lua).
function copywith(object, components)
    if next(components) == nil then
        return nil
    end
    local parcel = luajava.bindClass('android.os.Parcel'):obtain()
    object:writeToParcel(parcel, 0)
    parcel:setDataPosition(0)
    local copy = object.CREATOR:createFromParcel(parcel)
    parcel:recycle()
    local fields = luajava.bindClass('java.lang.Class').getDeclaredFields(luajava.bindClass('java.lang.Object').getClass(object))
    for index = 1, fields['length'] do
        local name = fields[index]:getName()
        if components[name] ~= nil then
            fields[index]:setAccessible(true)
            fields[index]:set(copy, components[name])
            components[name] = nil
        end
    end
    assert(next(components) == nil, 'No field for a component')
    return copy
end

-- The state to set of a component, or of a whole app, under the name to look up instead, nil when it stays
function enabledsetting(param, setting, suffix, substitutes)
    local class = 'android.content.pm.PackageManager$ComponentEnabledSetting'
    if not param:isInstance(setting, class) then
        return nil
    end
    local target = setting:getComponentName()
    if target == nil then
        target = setting:getPackageName()
    end
    local fake = substitute(param, target, suffix, substitutes)
    if fake == nil then
        return nil
    end
    return luajava.newInstance(class, fake, setting:getEnabledState(), setting:getEnabledFlags())
end

-- Puts substitutes in an attribution source and the ones it acts for, for hidden user ids and packages; in the object of
-- the app itself, since Android has no copy of it with another user id, so after gives back what was there. The app
-- calling the app stays, with those it acts for, which Android checks inside the app, like for a provider of it
-- (ContentProvider.checkPermission); a speech recognizer of the app checks it on its main thread, where the user id
-- calling is the one of the app itself
-- shortcut: so the app can learn about any user id which it sets as the calling one (Binder.restoreCallingIdentity),
-- like in package_resolve (see caller there)
function hidesource(param, source, suffix, substitutes)
    local state = source
    if source ~= nil and param:isInstance(source, 'android.content.AttributionSource') then
        state = source:asState()
    end
    local calling = luajava.bindClass('android.os.Binder'):getCallingUid()
    local checks = { checkPermissionForPreflight = true, checkPermissionForPreflightNotHardDenied = true,
        checkPermissionAndStartDataDelivery = true }
    substitutes.states = {}
    while state ~= nil do
        local uid, name = state.uid, state.packageName
        local isHidden = not param:isUidVisible(uid)
        if uid ~= param:getUid() and
                (uid == calling or (isHidden and onstack('android.speech.RecognitionService', checks))) then
            return
        end
        table.insert(substitutes.states, { state = state, uid = uid, name = name })
        if isHidden then
            state.uid = uid - uid % 100000 + UNUSED_UID -- of the same user
            table.insert(substitutes, { tostring(state.uid), tostring(uid) })
        end
        state.packageName = (name ~= nil and hide(param, name, suffix, substitutes) or name)
        local nexts = state.next
        state = (nexts ~= nil and nexts['length'] > 0 and nexts[1] or nil)
    end
end

-- An intent Android hands back gets the names the app asked for instead of their substitutes: Android keeps the
-- intent of a PendingIntent as it was made, with the substitute, and gives the callback of a send a copy of its own
function restore(intent, suffix)
    if intent == nil then
        return
    end
    local component = intent:getComponent()
    local name = (component ~= nil and unhide(component:getPackageName(), suffix) or nil)
    if name ~= nil then
        intent:setComponent(luajava.newInstance('android.content.ComponentName', name, component:getClassName()))
    end
    name = unhide(intent:getPackage(), suffix)
    if name ~= nil then
        intent:setPackage(name)
    end
    restore(intent:getSelector(), suffix)
end

-- All occurrences of a text, without patterns: the characters which are magic in patterns are escaped
function replace(text, old, new)
    return (string.gsub(text, (string.gsub(old, '%W', '%%%0')), (string.gsub(new, '%%', '%%%%'))))
end

function before(hook, param)
    -- The callback of a PendingIntent or IntentSender the app sent, with the intent Android sent
    if hook:getMethodName() == 'performReceive' then
        restore(param:getArgument(0), suffixof(param))
        table.insert(calls, false)
        return false
    end

    local substitutes = {}
    if sources[hook:getName()] ~= nil then
        hidesource(param, param:getArgument(sources[hook:getName()]), suffixof(param), substitutes)
        table.insert(calls, substitutes)
        return #substitutes > 0, #substitutes > 0 and substitutes[1][2] or nil
    end
    local indexes = arguments[hook:getMethodName()]
    if ofprovider(hook) then
        indexes = named(param)
    elseif indexes == nil then
        indexes = { 0 }
    end

    if checked(param, hook:getMethodName()) then
        table.insert(calls, false)
        return false
    end

    -- A note or proxy note the app makes by itself, not for an app calling it, like a provider of the app checks the
    -- app calling it (the calling uid is then of that app), names a package the app chose: a hidden one is noted under
    -- a name which is not installed, like a missing one, which Android 9 to 16 refuse (SecurityException, MODE_ERRORED)
    -- and Android 17 ignores (MODE_IGNORED)
    local op = ops[hook:getMethodName()]
    local method = hook:getMethodName()
    if op ~= nil and (method == 'noteProxyOp' or method == 'noteProxyOpNoThrow' or method == 'noteOp' or
            method == 'noteOpNoThrow') and
            luajava.bindClass('android.os.Binder'):getCallingUid() == param:getUid() then
        local value = substitute(param, param:getArgument(op.package), suffixof(param), substitutes)
        if value ~= nil then
            param:setArgument(op.package, value)
            table.insert(calls, substitutes)
            return true, substitutes[1][2]
        end
    end

    -- A note or start of usage access of the app itself which Android would allow is not made
    if op ~= nil and op.records then
        table.insert(calls, false)
        if ownusage(param, op) and granted(param, op) then
            param:setResult(3) -- AppOpsManager.MODE_DEFAULT
            return true
        end
        return false
    end

    -- A listener of how all apps run is not added; the other calls are made, which takes as long as without usage access
    if running[method] ~= nil then
        table.insert(calls, false)
        if running[method] == 'registerUidObserver' then
            param:setResult(notrunning(param, running[method]))
            return true
        end
        return false
    end

    local suffix = suffixof(param)
    local uid = uids[method]
    if uid ~= nil then
        local package = (uid == 2 and param:getArgument(1) or nil)
        if type(package) == 'string' then
            uid = 3
        end
        local value = param:getArgument(uid)
        -- A slice of the app checks the app which asks for it inside the app, which is not a probe
        if luajava.bindClass('android.os.Binder'):getCallingUid() == value and
                onstack('android.app.slice.SliceProvider', { handleBindSlice = true }) then
            table.insert(calls, false)
            return false
        end
        if not param:isUidVisible(value) then
            local unused = value - value % 100000 + UNUSED_UID -- of the same user
            param:setArgument(uid, unused)
            table.insert(substitutes, { tostring(unused), tostring(value) })
        end
        -- Android 9 grants the app which owns the slice access to it, also when the user id is of another app
        local name = (type(package) == 'string' and hide(param, package, suffix, substitutes) or nil)
        if name ~= nil then
            param:setArgument(1, name)
        end
        table.insert(calls, #substitutes > 0 and substitutes)
        return #substitutes > 0, #substitutes > 0 and substitutes[1][2] or nil
    end

    for _, index in ipairs(indexes) do
        local value = substitute(param, param:getArgument(index), suffix, substitutes)
        if value ~= nil then
            param:setArgument(index, value)
        end
    end
    if #substitutes == 0 and hook:getMethodName() == 'getServiceInfo' then
        local component = inaccessible(param, suffix, substitutes)
        if component ~= nil then
            param:setArgument(0, component)
        end
    end

    -- Each call has an entry, so the entries of nested calls on this thread match
    if #substitutes == 0 then
        table.insert(calls, false)
        return false
    end
    table.insert(calls, substitutes)
    return true, substitutes[1][2]
end

-- The component of an accessibility service of another app, also of a system app, whose package stays visible, under
-- a class its package does not have, so Android itself throws NameNotFoundException, like for a component which is not
-- there (see identifier_services), and after gives it the name the app asked for; nil for other components. The
-- service is looked up with the flags of the app without the hooks; the app's own package, and a class which is a
-- substitute already, like of getServiceInfo calling its overload of Android 13, are not.
function inaccessible(param, suffix, substitutes)
    local component = param:getArgument(0)
    if component == nil or component:getPackageName() == param:getPackageName() or
            string.sub(component:getClassName(), -string.len(suffix)) == suffix then
        return nil
    end
    local ok, info = pcall(param.unhooked, param, function()
        return param:getThis():getServiceInfo(component, param:getArgument(1))
    end)
    if not ok or info == nil or not otheraccessibility(param, info) then
        return nil
    end
    local name = component:getClassName() .. suffix
    table.insert(substitutes, { name, component:getClassName() })
    return luajava.newInstance('android.content.ComponentName', component:getPackageName(), name)
end

-- Whether a service is an accessibility service of another app, which AccessibilityManager does not list to the app;
-- the same function as in generic_filter_by_uid, see there
function otheraccessibility(param, info)
    local ai = info.applicationInfo
    return info.permission == 'android.permission.BIND_ACCESSIBILITY_SERVICE' and
            not (ai == nil or ai.uid == param:getUid())
end

-- Whether Android checks the app calling the app inside the app, which is not a probe: a provider of the app checks the
-- package of that app (ContentProvider.getCallingPackage, getCallingAttributionSource from Android 12), a speech
-- recognizer of the app its app op to record audio on Android 11 (RecognitionService.checkPermissions, see
-- package_resolve), and a slice of the app gets its label for the slice which asks for the permission
-- (SliceProvider.getPermissionString, from Android 9), which throws without it. Found by that method on the stack too,
-- because the app can set any user id as the calling one (Binder.restoreCallingIdentity) and ask for any package of it
-- itself (see caller of package_resolve).
function checked(param, method)
    if method ~= 'checkPackage' and method ~= 'unsafeCheckOpRawNoThrow' and method ~= 'getApplicationInfo' and
            method ~= 'getApplicationInfoAsUser' then
        return false
    end
    local calling = luajava.bindClass('android.os.Binder'):getCallingUid()
    if method == 'checkPackage' then
        return param:getArgument(0) == calling and
                onstack('android.content.ContentProvider', { getCallingPackage = true, getCallingAttributionSource = true })
    elseif method == 'unsafeCheckOpRawNoThrow' then
        return param:getArgument(1) == calling and
                onstack('android.speech.RecognitionService', { checkPermissions = true })
    end
    return calling ~= param:getUid() and onstack('android.app.slice.SliceProvider', { getPermissionString = true }) and
            uidof(param, param:getArgument(0)) == calling
end

-- Whether one of the methods of a class of Android is on the stack, whose name the classes of the app cannot have,
-- since Android loads its own class of that name first; an own class loader of the app which does not ask the boot
-- class loader first can have it (see onstack and caller of package_resolve)
function onstack(class, methods)
    local frames = luajava.bindClass('java.lang.Thread'):currentThread():getStackTrace()
    for index = 1, frames['length'] do
        local frame = frames[index]
        if methods[frame:getMethodName()] and frame:getClassName() == class then
            return true
        end
    end
    return false
end

-- The user id of a package for the user of the app, nil when it is not installed; asked without the hooks of the app
function uidof(param, name)
    local ok, uid = pcall(function()
        return param:unhooked(function()
            return param:getApplicationContext():getPackageManager():getPackageUid(name, 0)
        end)
    end)
    return (ok and uid or nil)
end

-- The app which defines a permission, nil when none does; asked without the hooks of the app, once per process,
-- since Context.checkPermission runs for most permission checks of the app; the same function as in package_resolve
function permissionowner(param, permission)
    local context = param:getApplicationContext()
    local key = 'permission.owner.' .. permission
    local owner = param:getValue(key, context)
    if owner == nil then
        local ok, name = pcall(function()
            return param:unhooked(function()
                return context:getPackageManager():getPermissionInfo(permission, 0).packageName
            end)
        end)
        owner = (ok and name or '')
        param:putValue(key, owner, context)
    end
    return (owner ~= '' and owner or nil)
end

-- Android answered for a package which is not installed, an exception has the name the app asked for
function after(hook, param)
    local substitutes = table.remove(calls)
    local source = sources[hook:getName()]
    if source ~= nil and substitutes then
        for _, entry in ipairs(substitutes.states) do
            entry.state.uid = entry.uid
            entry.state.packageName = entry.name
        end
        -- Usage access of the app itself reads as not granted: PermissionChecker.PERMISSION_HARD_DENIED for the
        -- permission, AppOpsManager.MODE_DEFAULT for the app op; shortcut: a note of it is still made
        local asked = param:getArgument(source - 1)
        local last = substitutes.states[#substitutes.states]
        if (asked == 43 or asked == 'android.permission.PACKAGE_USAGE_STATS') and last ~= nil and last.uid == param:getUid() and
                param:getException() == nil and (param:getResult() == 0 or param:getResult() == 4) and
                hook:getName() ~= 'PermissionCheckerManager.checkOp' then
            param:setResult(asked == 43 and 3 or 2)
            return true
        end
    end
    -- A check of usage access of the app itself which Android allows reads as not granted; MODE_FOREGROUND comes from
    -- the raw checks
    local op = (source == nil and ops[hook:getMethodName()] or nil)
    if op ~= nil and not op.records and param:getException() == nil and ownusage(param, op) and
            (param:getResult() == 0 or param:getResult() == 4) then
        param:setResult(3) -- AppOpsManager.MODE_DEFAULT
        return true
    end
    -- From Android 11 the idle state of another app needs usage access, without which Android answers not idle
    if hook:getMethodName() == 'isAppInactive' and param:getException() == nil and param:getResult() == true and
            luajava.bindClass('android.os.Build$VERSION').SDK_INT >= 30 and
            param:getArgument(0) ~= param:getApplicationContext():getOpPackageName() then
        param:setResult(false)
        return true
    end
    -- The standby bucket of a package of another uid needs usage access, without which Android throws before it looks
    -- the package up, so also for one which is not installed, like a hidden one
    local bucket = buckets[hook:getMethodName()]
    if bucket ~= nil and (param:getException() == nil or
            param:isInstance(param:getException(), 'java.lang.IllegalArgumentException')) and
            not ownuid(param, param:getArgument(0)) then
        param:setResult(luajava.newInstance('java.lang.SecurityException', "Don't have permission to query " .. bucket))
        return true
    end
    -- How a package or a user id runs needs usage access
    if running[hook:getMethodName()] ~= nil and param:getException() == nil then
        param:setResult(notrunning(param, running[hook:getMethodName()]))
        return true
    end
    -- A permission of a hidden app which a visible package holds: a permission no app defines, which is denied
    if not substitutes and hook:getMethodName() == 'checkPermission' and param:getException() == nil and
            param:getResult() == 0 then
        local permission = param:getArgument(0)
        local owner = (permission ~= nil and permissionowner(param, permission) or nil)
        if owner ~= nil and not param:isPackageVisible(owner) then
            param:setResult(-1) -- PackageManager.PERMISSION_DENIED
            return true, owner
        end
    end
    if ofprovider(hook) and providerof(param) == CONTACT_KEYS and param:getException() == nil and param:getResult() ~= nil then
        return withoutkeys(param, param:getResult())
    end
    if not substitutes then
        return false
    end

    -- Android moves the stream of a share to the clip data of the intent of an activity, with the permission to read it,
    -- which a device without Doppel does on the intent of the app and Android did on the copy here; also when the call
    -- failed after the move, since a check which fails before it, like of the flags on Android 12 and later, leaves the
    -- copy as it was
    -- shortcut: the other changes stay on the copy, the paths of a media scan (Android 10 and later) and of the output
    -- of a capture of an app targeting Android 10 or earlier (Android 11 and later), upgrade when an app reads them back
    local method = hook:getMethodName()
    if method == 'getActivity' or method == 'getActivities' then
        for _, names in ipairs(substitutes) do
            if names.copy ~= nil then
                if names.intent:getClipData() == nil and names.copy:getClipData() ~= nil then
                    names.intent:setClipData(names.copy:getClipData())
                end
                names.intent:setFlags(names.copy:getFlags())
            end
        end
    end

    local ex = param:getException()
    if ex == nil or ex:getMessage() == nil then
        return false
    end

    local message = ex:getMessage()
    for _, names in ipairs(substitutes) do
        message = replace(message, names[1], names[2])
    end
    if message == ex:getMessage() then
        return false
    end

    -- The same class, stack trace and cause, like a remote stack trace; an exception without a constructor with
    -- a message, or with its cause set already, gets the message itself, which only Java can set (see XParam).
    -- LuaJ takes another constructor when there is none with only a message, like (code, message), with other values
    local ok, fake = pcall(function()
        local made = luajava.new(ex:getClass(), message)
        if made:getMessage() ~= message then
            error('No constructor with a message')
        end
        made:setStackTrace(ex:getStackTrace())
        if ex:getCause() ~= nil then
            made:initCause(ex:getCause())
        end
        return made
    end)
    if ok then
        param:setResult(fake)
    else
        pcall(function()
            param:setMessage(ex, message)
        end)
    end
    return false
end
