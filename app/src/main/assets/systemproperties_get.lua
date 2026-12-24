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

-- The fingerprint Android makes of the faked build properties (see fingerprint); also Build.FINGERPRINT
local FINGERPRINT = {}

-- Properties behind the fields of android.os.Build with their fake values; a * matches the partition,
-- like ro.vendor.build.id
local DEVICE = {
    -- The other value a maker gives apps in a compatibility mode, like ro.appcompat_override.ro.product.model of the
    -- later releases of Android 14 and newer versions, by its own name: not set, like on most devices; first, as the
    -- names below match some of them too
    { '', { 'ro.appcompat_override.*' } },
    { 'unknown', { 'ro.product.model', 'ro.product.*.model', 'ro.product.brand', 'ro.product.*.brand',
                   'ro.product.manufacturer', 'ro.product.*.manufacturer', 'ro.product.device',
                   'ro.product.*.device', 'ro.product.name', 'ro.product.*.name', 'ro.product.board',
                   'ro.product.*.board', 'ro.soc.model', 'ro.soc.manufacturer', 'ro.hardware',
                   'ro.boot.hardware', 'ro.boot.hardware.platform', 'ro.board.platform',
                   'ro.boot.hardware.sku', 'ro.boot.product.hardware.sku', 'ro.boot.vbmeta.digest',
                   'ro.boot.vbmeta.public_key_digest',
                   'ro.bootloader', 'ro.boot.bootloader', 'ro.build.expect.bootloader',
                   'gsm.version.baseband', 'ro.build.expect.baseband', 'ro.product.marketname',
                   'ro.product.*.marketname', 'ro.config.marketing_name', 'ro.vendor.oplus.market.name',
                   'ro.oppo.market.name',
                   -- The same of partitions in front, like ro.vendor.product.model, and the camera (EXIF) of Samsung
                   'ro.*.product.model', 'ro.*.product.manufacturer', 'ro.*.product.brand', 'ro.*.product.device',
                   'ro.*.product.name', 'persist.sys.exif.model',
                   -- The chip (SoC) by vendors: like ro.vendor.soc.model, Exynos, Qualcomm and MediaTek
                   'ro.*.soc.*', 'ro.chipname', 'ro.hardware.chipname', 'ro.vendor.qti.soc_model',
                   'ro.vendor.qti.soc_name', 'ro.mediatek.platform', 'ro.vendor.mediatek.platform',
                   -- The family of the GPU (adreno, mali), which the EGL and Vulkan loaders read natively
                   'ro.hardware.egl', 'ro.hardware.vulkan',
                   -- The model of key attestation, the vendor of the radio interface layer
                   'ro.product.model_for_attestation', 'ro.product.brand_for_attestation',
                   'ro.product.name_for_attestation', 'ro.product.device_for_attestation',
                   'ro.product.manufacturer_for_attestation', 'gsm.version.ril-impl',
                   -- The revision of the board, the devices it boots from and the controller of its USB port, like
                   -- 1d84000.ufshc and a600000.dwc3, which name the board
                   'ro.revision', 'ro.boot.revision', 'ro.boot.bootdevice', 'ro.boot.boot_devices',
                   'sys.usb.controller',
                   -- The versions of ROMs of makers, which name the maker: Xiaomi, Huawei and Honor, Samsung, Oppo,
                   -- Realme and OnePlus, Vivo, Meizu, Nothing, Transsion, Smartisan, and LineageOS
                   'ro.miui.ui.version.name', 'ro.miui.ui.version.code', 'ro.miui.version.code_time',
                   'ro.mi.os.version.*', 'ro.build.version.emui', 'ro.build.version.magic',
                   'hw_sc.build.platform.version', 'ro.build.version.oneui', 'ro.build.version.sem',
                   'ro.build.version.sep', 'ro.build.PDA', 'ro.build.version.opporom', 'ro.build.version.oplusrom',
                   'ro.build.version.oplusrom.*', 'ro.build.version.realmeui', 'ro.oxygen.version', 'ro.rom.version',
                   'ro.vivo.os.version', 'ro.vivo.os.name', 'ro.vivo.os.build.display.id', 'ro.flyme.published',
                   'ro.nothing.version.id', 'ro.tranos.version', 'ro.smartisan.version', 'ro.lineage.version',
                   'ro.lineage.build.version', 'ro.lineage.device', 'ro.modversion',
                   -- The maker and the carrier in the client ids of the apps of Google, like android-samsung-ss, also
                   -- of one app, like ro.com.google.clientidbase.ms, and the carrier the device was sold by
                   'ro.com.google.clientidbase', 'ro.com.google.clientidbase.*', 'ro.carrier' } },
    -- The default sounds, which makers name, like Over_the_Horizon.ogg: those of AOSP
    { 'Ring_Synth_04.ogg', { 'ro.config.ringtone' } },
    { 'pixiedust.ogg', { 'ro.config.notification_sound' } },
    { 'Alarm_Classic.ogg', { 'ro.config.alarm_alert' } },
    -- The cores the runtime compiles for, like cortex-a78; generic is valid for any ARM core, of x86 the default
    -- variants of ART are named like the architecture
    { 'generic', { 'dalvik.vm.isa.arm64.variant', 'dalvik.vm.isa.arm.variant' } },
    { 'x86_64', { 'dalvik.vm.isa.x86_64.variant' } },
    { 'x86', { 'dalvik.vm.isa.x86.variant' } },
    { 'unknown', { 'ro.build.id', 'ro.*.build.id', 'ro.build.legacy.id',
                   'ro.build.display.id', 'ro.build.version.incremental', 'ro.*.build.version.incremental',
                   'ro.build.host', 'ro.build.user', 'ro.build.tags',
                   'ro.*.build.tags', 'ro.build.type', 'ro.*.build.type', 'ro.build.description',
                   'ro.build.flavor', 'ro.build.product', 'ro.build.date', 'ro.*.build.date' } },
    -- Also the partitions, which every device of Android 10 and later has in Build.getFingerprintedPartitions
    { FINGERPRINT, { 'ro.build.fingerprint', 'ro.build.legacy.fingerprint', 'ro.*.build.fingerprint' } },
    -- Not set: the fingerprint of the build an update was made for, which most devices do not set, like
    -- Build.VERSION.BASE_OS, and the thumbprint, which only some makers set
    { '', { 'ro.build.version.base_os', 'ro.build.thumbprint', 'ro.*.build.thumbprint' } },
    -- The security patch, also of the vendor, not set, which is Android's own answer for a property which is not set
    -- (Build.VERSION.SECURITY_PATCH reads it with the default ''): a date, even rounded to a quarter, narrows down
    -- the device and when it was updated. Key attestation, which signs the real one (the keymaster reads these
    -- properties in its own process), is refused like by a device without attestation keys (see key_attestation).
    { '', { 'ro.build.version.security_patch', 'ro.*.build.version.security_patch', 'ro.*.build.security_patch' } },
    { '0', { 'ro.build.date.utc', 'ro.*.build.date.utc' } },
}

-- The properties of the serial, like Build.SERIAL, and of the operator, like TelephonyManager.getNetworkOperator
-- (see test_network), with their fake values
local SERIAL = { 'ro.serialno', 'ro.boot.serialno', 'ril.serialnumber', 'ro.boot.ap_serial', 'sys.serialnumber',
                 'ro.ril.oem.sno', 'ro.ril.oem.psno', 'gsm.serial',
                 -- Serial numbers of manufacturers, which some ROMs set, like Samsung (em.did) and OnePlus
                 'ro.boot.em.did', 'persist.sys.lite.uid', 'persist.radio.serialno', 'persist.sys.oneplus.serialno' }
local SERIALS = {}
for _, key in ipairs(SERIAL) do
    SERIALS[key] = true
end

-- The serial number of the SIM card (ICC ID), which properties of vendors hold, like ril.iccid.sim1 of Samsung,
-- gsm.sim.preiccid_0 of MediaTek and persist.sys.tctPowerIccid of TCL: empty, like getSimSerialNumber of Android 10
-- and later, for each name containing iccid (variant serial)
local ICCID = { '*iccid*', '*Iccid*', '*ICCID*' }

function iccid(key)
    return string.find(string.lower(key), 'iccid', 1, true) ~= nil
end

-- The IMEI and MEID of the phone, which properties of vendors hold too, like persist.sys.imei1 of Nokia,
-- gsm.device.imei0 of TCL and ro.ril.miui.imei0 of Xiaomi: empty, like getImei gives apps from Android 10, for each name
-- with imei or meid at the start of a part of it, so a name like persist.sys.timeinfo is not one
local DEVICEID = { '*imei*', '*IMEI*', '*meid*', '*MEID*' }

function deviceid(key)
    local lower = string.lower(key)
    return string.find(lower, '^imei') ~= nil or string.find(lower, '[%._]imei') ~= nil or
            string.find(lower, '^meid') ~= nil or string.find(lower, '[%._]meid') ~= nil
end

-- The operator properties of the network and the SIM: of the test network, like the getters (see test_network), or of
-- the mobile operator chosen in Fake values (setting sim.operator), by what they hold
local OPERATOR = {
    ['gsm.operator.alpha'] = 'unknown', ['gsm.sim.operator.alpha'] = 'unknown',
    ['gsm.operator.numeric'] = '00101', ['gsm.sim.operator.numeric'] = '00101',
    ['gsm.operator.iso-country'] = '', ['gsm.sim.operator.iso-country'] = '',
    -- The codes of the configuration as numbers, which Android 14 and later set for traces and any app reads: like
    -- Configuration.mcc and mnc (see configuration_createfromparcel), 0 without a SIM, which stays
    ['debug.tracing.mcc'] = '1', ['debug.tracing.mnc'] = '1',
}

-- The operator of the setting sim.operator (Fake values, Mobile operator), its MCC, MNC, country, carrier id, carrier
-- id of the codes alone, carrier name and name separated by tabs (see Operators): a table of those, the ids numbers and
-- the carrier name nil for an unknown carrier (-1), nil without one, or for a value which is not so
function chosen(param)
    local value = param:getSetting('sim.operator')
    if value == nil then
        return nil
    end
    local mcc, mnc, country, carrier, codes, carriername, name = string.match(value,
        '^(%d%d%d)\t(%d%d%d?)\t(%l%l)\t(%-?%d+)\t(%-?%d+)\t([^\t]*)\t([^\t]+)$')
    if mcc == nil or string.match(name, '^%s*$') ~= nil or (carrier == '-1') ~= (carriername == '') then
        return nil
    end
    return { mcc = mcc, mnc = mnc, country = country, carrier = tonumber(carrier), codes = tonumber(codes),
             carriername = (carriername ~= '' and carriername or nil), name = name }
end

-- The fake of an operator property, for the operator chosen or the test network
function operatorvalue(param, key)
    local operator = chosen(param)
    if operator == nil then
        return OPERATOR[key]
    end
    local kind = string.match(key, '[^%.]+$')
    if kind == 'alpha' then
        return operator.name
    elseif kind == 'numeric' then
        return operator.mcc .. operator.mnc
    elseif kind == 'mcc' then
        return tostring(tonumber(operator.mcc))
    elseif kind == 'mnc' then
        -- An MNC of 00 is Configuration.MNC_ZERO, since 0 is none
        return (tonumber(operator.mnc) == 0 and '65535' or tostring(tonumber(operator.mnc)))
    end
    return operator.country
end

-- The properties of USB debugging, which agree with adb_enabled 0 of Read.Debugging (see settingssecure_getstring):
-- adbd stopped, adb left out of the USB functions; a build which is not debuggable, like a user build;
-- the log buffer sizes of the developer options, which LSPosed sets too, not set, and the logger buffer Off of the
-- developer options (persist.log.tag Settings, with the tag it keeps on), not chosen
local NOADB = {}
local LOGTAG = {}
local DEBUGGING = {
    ['init.svc.adbd'] = 'stopped',
    ['sys.usb.config'] = NOADB, ['sys.usb.state'] = NOADB, ['persist.sys.usb.config'] = NOADB,
    ['ro.debuggable'] = '0', ['ro.secure'] = '1',
    -- The other properties AOSP sets by the type of the build (build/make core/main.mk up to Android 14, then
    -- gen_build_prop.py of Soong) as of a user build: adb asks to allow each computer and mock locations are off;
    -- lock contention logging of debuggable builds and checkjni of eng builds not set, and neither the debuggable
    -- build forced, which only the prop file of the debug ramdisk sets (init reads it, property_service.cpp)
    ['ro.force.debuggable'] = '',
    -- shortcut: a property a user build sets but this build does not, like ro.adb.secure of AOSP userdebug builds, stays
    -- not set like all faked properties, set it in get and the property areas if apps check that it is there.
    ['ro.adb.secure'] = '1', ['ro.allow.mock.location'] = '0',
    ['dalvik.vm.lockprof.threshold'] = '', ['ro.kernel.android.checkjni'] = '',
    -- The port of adb over the network (adb tcpip), which apps can read
    ['service.adb.tcp.port'] = '',
    ['persist.logd.size'] = '', ['persist.logd.size.main'] = '', ['persist.logd.size.crash'] = '',
    ['persist.log.tag'] = LOGTAG, ['persist.log.tag.snet_event_log'] = '',
}

-- What the battery statistics record, like the signal strength, the type of the mobile network, a call and the use of GPS,
-- which only a userdebug build, like many ROMs, also sets as properties, for traces, from Android 13 (BatteryStatsHistory
-- .TraceDelegate)
local TRACED = 'debug.tracing.battery_stats.'

-- The rule of a property in DEBUGGING, not set for those a user build does not set, nil for other properties
function debugged(key)
    if string.sub(key, 1, #TRACED) == TRACED then
        return ''
    end
    return DEBUGGING[key]
end

-- The properties which hold the type and the tags of the build, also of the partitions, like ro.vendor.build.type, for
-- the filter, which checks the names by their parts (see userbuild); the property files of the partitions, like
-- /system/build.prop, which hold them too, do not exist where apps can read them (see hardware_files)
local BUILD = { '*.build.type*', '*.build.tags*', '*.build.fingerprint*', '*.build.thumbprint*', '*.build.flavor*',
                'ro.build.description', 'ro.build.display.id' }

-- A debuggable type of build as user, other types stay
function usertype(variant)
    return ((variant == 'userdebug' or variant == 'eng') and 'user' or variant)
end

-- Tags with test or dev keys with release keys instead, sorted, like signing the build for release makes them
-- (EditTags of sign_target_files_apks); other tags stay
-- shortcut: a build signed with the public test keys of AOSP still shows them in the signing certificate of the
-- package android (getPackageInfo with GET_SIGNING_CERTIFICATES, hidden only by Get.Applications) and in
-- /system/etc/security/otacerts.zip, which every device has, so hiding it alone would tell; fake both if apps compare
-- them with the test keys.
function usertags(tags)
    local kept, signed = {}, false
    for item in string.gmatch(tags, '[^,]+') do
        if item == 'test-keys' or item == 'dev-keys' then
            signed = true
        elseif item ~= 'release-keys' then
            kept[#kept + 1] = item
        end
    end
    if not signed then
        return tags
    end
    kept[#kept + 1] = 'release-keys'
    table.sort(kept)
    return table.concat(kept, ',')
end

-- A property of the build as on a user build signed with release keys (sysprop.mk and RewriteProps of
-- sign_target_files_apks): the type and the tags, also inside the fingerprint, the description and the flavor, and the
-- display id, which is the description on other builds and the build id on these; nil when it stays, like 'unknown' of
-- Use.Tracking, so the two groups give the same whichever hook runs last
function userbuild(key, value)
    if value == nil then
        return nil
    end
    local part = string.match(key, '^ro%.build%.(.+)$') or string.match(key, '^ro%.[^%.]+%.build%.(.+)$')
    local fake
    if part == 'type' then
        fake = usertype(value)
    elseif part == 'tags' then
        fake = usertags(value)
    elseif part == 'fingerprint' or part == 'thumbprint' then
        -- Like google/sdk_gphone64_x86_64/emu64xa:14/UE1A.230829.036.A1/11228894:userdebug/dev-keys
        local front, variant, tags = string.match(value, '^(.*):([^:/]+)/([^:/]+)$')
        if front ~= nil then
            fake = front .. ':' .. usertype(variant) .. '/' .. usertags(tags)
        end
    elseif key == 'ro.build.description' then
        -- Like sdk_gphone64_x86_64-userdebug 14 UE1A.230829.036.A1 11228894 dev-keys
        local product, variant, middle, tags = string.match(value, '^(%S+)%-(%a+)( .+ )(%S+)$')
        if product ~= nil then
            fake = product .. '-' .. usertype(variant) .. middle .. usertags(tags)
        end
    elseif part == 'flavor' then
        local product, variant = string.match(value, '^(.+)%-(%a+)$')
        if product ~= nil then
            fake = product .. '-' .. usertype(variant)
        end
    elseif key == 'ro.build.display.id' then
        local variant, id = string.match(value, '^%S+%-(%a+) %S+ (%S+) ')
        local build, keys = string.match(value, '^(.+) (%S+)$')
        if variant ~= nil and usertype(variant) ~= variant then
            fake = id
        elseif keys == 'test-keys' or keys == 'dev-keys' then
            -- A user build with test or dev keys, like UE1A.230829.036.A1 dev-keys
            fake = build
        end
    end
    return (fake ~= value and fake or nil)
end

-- The heap of apps, which Android sets per model, like 256m and 512m: rounded down to a step like memory_class
-- (STEPS, which a test compares), in megabytes. The other settings of the heap (heapstartsize, heapminfree,
-- heapmaxfree, heaptargetutilization) stay real: the runtime keeps using them, VMRuntime.getTargetHeapUtilization
-- answers the real target and the free memory after a garbage collection follows them, so a fixed value would
-- disagree with the runtime.
local HEAP = { ['dalvik.vm.heapgrowthlimit'] = true, ['dalvik.vm.heapsize'] = true }
-- The offset of the time zone, when its summer time changes next and by how much, which Android 14 and 15 write down for
-- the clock of the kernel (AlarmManagerService), and the zone of the computer an emulator runs on: not set, like on the
-- other versions. The same names as in timezone, which a test compares.
local OFFSETS = {
    ['persist.sys.time.offset'] = true, ['persist.sys.time.dst_offset'] = true, ['persist.sys.time.dst_transition'] = true,
    ['qemu.timezone'] = true, ['vendor.qemu.timezone'] = true,
}
-- The memory a device is sold with, like 8GB, which the bootloader of some devices sets: not set, like the advertised
-- memory of ActivityManager.MemoryInfo, which resources.lua fakes as Android gives it without the property
local DDRSIZE = 'ro.boot.ddr_size'
local STEPS = { 128, 192, 256, 384, 512 }

-- A heap size like 384m rounded down to a step, nil for other values
function heap(value)
    local number, unit = string.match(value, '^(%d+)([kKmMgG]?)$')
    if number == nil then
        return nil
    end
    local mb = tonumber(number)
    unit = string.lower(unit)
    if unit == 'k' or unit == '' then
        mb = math.floor(mb / 1024 / (unit == '' and 1024 or 1))
    elseif unit == 'g' then
        mb = mb * 1024
    end
    local result = mb
    for _, step in ipairs(STEPS) do
        if mb >= step then
            result = step
        end
    end
    return result .. 'm'
end

-- The USB functions without adb, like mtp for mtp,adb; adb alone becomes what Android gives with adb off: for the state
-- and the config the one while charging (mtp, like the broadcast of the USB state), for the persistent config not set,
-- which Android writes when adb goes off
function noadb(value, key)
    local kept = {}
    for item in string.gmatch(value, '[^,]+') do
        if item ~= 'adb' then
            kept[#kept + 1] = item
        end
    end
    if #kept == 0 then
        return (key == 'persist.sys.usb.config' and '' or 'mtp')
    end
    return table.concat(kept, ',')
end

-- The fake value of a property of DEBUGGING, of which empty is what get gives for a property which is not set
function fakedebugging(key, result, empty)
    local fake = debugged(key)
    if fake == NOADB then
        return noadb(result, key)
    elseif fake == LOGTAG then
        -- The logger buffer Off writes Settings in front of the tag of the log, which stays
        return (result == 'Settings' and empty or (string.gsub(result, '^Settings,?', '')))
    elseif fake == '' then
        return empty
    end
    return fake
end

-- The fake values by property name and the Lua patterns of the names with a *,
-- made once because properties are read often
local NAMES = {}
local PATTERNS = {}
for _, rule in ipairs(DEVICE) do
    for _, name in ipairs(rule[2]) do
        if string.find(name, '*', 1, true) then
            local pattern = '^' .. string.gsub(name, '[%.%*]', { ['.'] = '%.', ['*'] = '.+' }) .. '$'
            PATTERNS[#PATTERNS + 1] = { pattern, rule[1] }
        else
            NAMES[name] = rule[1]
        end
    end
end

-- The fake value of an operator property: of each SIM slot of a list, like ',310260' of a phone with its SIM in the
-- second slot, which TelephonyManager splits by phone; empty items stay
function operator(param, key, result)
    if result == '0' and string.find(key, 'debug.', 1, true) == 1 then
        return result
    end
    local fake = operatorvalue(param, key)
    if result == nil or not string.find(result, ',', 1, true) then
        return fake
    end
    local items = {}
    for item in string.gmatch(result .. ',', '([^,]*),') do
        items[#items + 1] = (item == '' and '' or fake)
    end
    return table.concat(items, ',')
end

-- The fake value of a device property, nil when it is not faked
function fakedevice(key, result)
    -- ANGLE as the driver of the system names no GPU, and GraphicsEnvironment sets ANGLE up by it in Java
    if key == 'ro.hardware.egl' and result == 'angle' then
        return nil
    end
    local fake = NAMES[key]
    -- The variants of the modules of the hardware, like ro.hardware.gralloc=qcom and ro.boot.hardware.vulkan=adreno,
    -- name the board; flags of the same form, like ro.hardware.keystore_desede=true, which Android reads, stay
    if fake == nil and (string.find(key, '^ro%.hardware%.') or string.find(key, '^ro%.boot%.hardware%.')) then
        -- The color of the device stays, WallpaperManager reads it for the default wallpaper
        if result == nil or result == 'true' or result == 'false' or string.find(result, '^%d*$') or
                key == 'ro.boot.hardware.color' then
            return nil
        end
        return 'unknown'
    end
    if fake == nil then
        for _, entry in ipairs(PATTERNS) do
            if string.match(key, entry[1]) then
                fake = entry[2]
                break
            end
        end
    end
    if fake == FINGERPRINT then
        -- A partition without the property stays without it, like on the device
        if result == nil or result == '' then
            return nil
        end
        fake = fingerprint()
    end
    return fake
end

-- The fingerprint Android makes of the build properties when they are not set (Build.deriveFingerprint, and init sets
-- the property so from Android 10): of the unknown fields and the release, which stays real, like
-- unknown/unknown/unknown:14/unknown/unknown:unknown/unknown; init takes release_or_codename from Android 12, which is
-- the release on a release build.
function fingerprint()
    local version = luajava.bindClass('android.os.Build$VERSION')
    local release = (version.SDK_INT >= 31 and version.RELEASE_OR_CODENAME or version.RELEASE)
    return 'unknown/unknown/unknown:' .. release .. '/unknown/unknown:unknown/unknown'
end

-- The number of a property value, like SystemProperties.getInt and getLong parse it (android::base::ParseInt):
-- decimal, or hexadecimal with 0x, and nothing else; nil when it is no number or out of range
function number(value, method)
    local text = string.match(value, '^%s*(.*)$')
    local result
    if string.match(text, '^0[xX]%x+$') then
        result = tonumber(string.sub(text, 3), 16)
    elseif string.match(text, '^%-?%d+$') then
        result = tonumber(text)
    end
    local limit = (method == 'getInt' and 2 ^ 31 or 2 ^ 63)
    if result == nil or result < -limit or result >= limit then
        return nil
    end
    return result
end

-- SystemProperties.getInt and getLong read properties natively, not with get: the number of the fake value,
-- else the default, like for 'unknown'. Properties which are not set or not a number give the default, which stays.
function typed(hook, param, key, result, method)
    local default = param:getArgument(1)
    local fake
    local name = string.match(hook:getName(), '/(.*)$')
    if name == 'device' then
        fake = fakedevice(key, '')
    elseif name == 'debugging' and type(debugged(key)) == 'string' then
        fake = debugged(key)
    elseif name == 'serial' and (iccid(key) or deviceid(key)) then
        -- The ICC ID and the IMEI are empty as in the string getters, else a real one of 15 to 19 digits would fit in a long
        fake = ''
    elseif name == 'serial' and SERIALS[key] ~= nil then
        fake = param:getSetting('value.serial') or 'unknown'
    elseif name == 'timezone' and OFFSETS[key] ~= nil then
        fake = ''
    elseif name == 'operator' then
        fake = operator(param, key, tostring(result))
    end
    -- Checked for the faked properties only, the variant device runs for all of ro.
    if fake == nil or (result == default and not isset(param, key)) then
        return false
    end
    if method == 'getBoolean' then
        -- Of the fake values of DEBUGGING, 1 and 0 (like y, yes, true and on, and their opposites), else the default
        if fake == '1' then
            fake = true
        elseif fake == '0' then
            fake = false
        else
            fake = default
        end
    else
        fake = number(fake, method)
    end
    if fake == nil then
        fake = default
    end
    if fake == result then
        return false
    end
    param:setResult(fake)
    return true, tostring(result), tostring(fake)
end

-- The properties of a variant, so its script runs for these only (see XCore.getFilter); the properties of the device
-- have patterns, its script checks the names itself; nearly all of them start with ro. The hooks of
-- opening files run it for the property areas only.
function filter(hook)
    if hook:getMethodName() == 'open' then
        return { '/dev/__properties__/*' }
    elseif string.sub(hook:getMethodName(), 1, 1) == '#' then
        -- The fields of Build are set once, without an argument to filter by
        return nil
    end
    local name = string.match(hook:getName(), '/(.*)$')
    if name == 'serial' then
        local keys = {}
        for _, key in ipairs(SERIAL) do
            table.insert(keys, key)
        end
        for _, key in ipairs(ICCID) do
            table.insert(keys, key)
        end
        for _, key in ipairs(DEVICEID) do
            table.insert(keys, key)
        end
        return keys
    elseif name == 'operator' then
        local keys = {}
        for key, _ in pairs(OPERATOR) do
            table.insert(keys, key)
        end
        return keys
    elseif name == 'timezone' then
        local keys = { 'persist.sys.timezone' }
        for key, _ in pairs(OFFSETS) do
            table.insert(keys, key)
        end
        return keys
    elseif name == 'device' then
        -- The properties fakedevice fakes: its names, the modules of the hardware, and for a name with a * its text after
        -- the last *, which every property of the name has, so the script does not run for the other ro. properties
        -- apps read, like ro.build.version.sdk and ro.product.cpu.abi
        local keys = { 'ro.hardware.*', 'ro.boot.hardware.*', 'gsm.version.baseband' }
        for key, _ in pairs(NAMES) do
            table.insert(keys, key)
        end
        for _, rule in ipairs(DEVICE) do
            for _, key in ipairs(rule[2]) do
                if string.find(key, '*', 1, true) then
                    local last = nil
                    for part in string.gmatch(key, '[^*]+') do
                        last = part
                    end
                    table.insert(keys, '*' .. last .. '*')
                end
            end
        end
        return keys
    elseif name == 'debugging' then
        local keys = {}
        for key, _ in pairs(DEBUGGING) do
            table.insert(keys, key)
        end
        for _, key in ipairs(BUILD) do
            table.insert(keys, key)
        end
        table.insert(keys, TRACED .. '*')
        return keys
    elseif name == 'resources' then
        local keys = { DDRSIZE }
        for key, _ in pairs(HEAP) do
            table.insert(keys, key)
        end
        return keys
    end
    return nil
end

-- What get gives for a property which is not set or empty: the default of get(key, default) (the variants with
-- .default/), else ''. Like locale, which a test compares.
function unset(hook, param)
    if string.find(hook:getName(), '.default/', 1, true) then
        return param:getArgument(1)
    end
    return ''
end

-- Whether a property is set: the getters with a default give it for a property which is not set, but also when the
-- property has that value, so an app could confirm a guess, like of the model or ro.debuggable, by passing it as the
-- default. get(key) without the hooks gives '' when it is not set. An error counts as set, which fakes the value.
function isset(param, key)
    local ok, value = pcall(param.unhooked, param, function()
        return luajava.bindClass('android.os.SystemProperties'):get(key)
    end)
    return not ok or value ~= ''
end

-- The property areas of /dev/__properties__, which apps can read as files where they can read the properties (see
-- XParam.getProperties and setPropertyValues): the properties the variant fakes get the values get gives, of the serial
-- also the ICC IDs and IMEIs of vendors by their names in the area, of the device the model and the build, like
-- ro.product.model in u:object_r:build_prop:s0, of debugging the ones of DEBUGGING, like sys.usb.config and
-- init.svc.adbd, of resources the heap sizes, like dalvik.vm.heapsize, and ro.boot.ddr_size. A property with an empty
-- value stays, like for get.
-- FileInputStream of Android 9, which opens natively, opens by the hooks of open too (stream_open).
function area(hook, param)
    local name = string.match(hook:getName(), '/(.*)$')
    local properties = param:getProperties()
    local keys, values = {}, {}
    for index = 1, properties['length'], 2 do
        local key = properties[index]
        local fake
        if name == 'serial' and (iccid(key) or deviceid(key)) then
            fake = ''
        elseif name == 'serial' and SERIALS[key] ~= nil then
            fake = param:getSetting('value.serial') or 'unknown'
        elseif name == 'operator' and OPERATOR[key] ~= nil then
            fake = operator(param, key, properties[index + 1])
        elseif name == 'device' then
            fake = fakedevice(key, properties[index + 1])
        elseif name == 'debugging' and debugged(key) ~= nil then
            fake = fakedebugging(key, properties[index + 1], '')
        elseif name == 'debugging' then
            fake = userbuild(key, properties[index + 1])
        elseif name == 'resources' and key == DDRSIZE then
            fake = ''
        elseif name == 'resources' and HEAP[key] ~= nil and heap(properties[index + 1]) ~= properties[index + 1] then
            fake = heap(properties[index + 1])
        end
        if fake ~= nil then
            keys[#keys + 1] = key
            values[#values + 1] = fake
        end
    end
    if #keys == 0 then
        return false
    end
    local olds = param:setPropertyValues(keys, values)
    local old, new = {}, {}
    for index = 1, #keys do
        if olds[index] ~= nil then
            old[#old + 1] = olds[index]
            new[#new + 1] = values[index]
        end
    end
    if #old == 0 then
        return false
    end
    return true, table.concat(old, ','), table.concat(new, ',')
end

-- Whether the variant fakes a property which is set, for its handle: SystemProperties.find of Android 11 and later gives
-- an object which reads the property natively by its place in memory, without its name, so the getters of the object
-- cannot tell which one they read. The native find gives 0 for it instead, like for a property which is not set.
-- shortcut: an app which gets no handle for a property which get gives can tell that it is faked; remember the names of
-- the handles and hook the getters of Handle when apps are seen reading properties so.
function handled(param, name, key)
    if name == 'serial' then
        return SERIALS[key] ~= nil or iccid(key) or deviceid(key)
    elseif name == 'operator' then
        return OPERATOR[key] ~= nil
    elseif name == 'timezone' then
        return key == 'persist.sys.timezone' or OFFSETS[key] ~= nil
    elseif name == 'resources' then
        return HEAP[key] ~= nil or key == DDRSIZE
    end
    -- The others depend on the value, like the modules of the hardware
    local ok, value = pcall(param.unhooked, param, function()
        return luajava.bindClass('android.os.SystemProperties'):get(key)
    end)
    if not ok then
        return true
    elseif name == 'debugging' then
        return debugged(key) ~= nil or userbuild(key, value) ~= nil
    end
    return name == 'device' and fakedevice(key, value) ~= nil
end

-- The getters of numbers by the natives they call (AOSP oreo-mr1 to main)
local NATIVES = { native_get_int = 'getInt', native_get_long = 'getLong', native_get_boolean = 'getBoolean' }

-- The fields of android.os.Build of the build type with their properties (see userbuild), and the flags of the type and
-- IS_DEBUGGABLE, of ro.debuggable (Build.java oreo-mr1-release to main), see flag
local FIELDS = { ['#TYPE'] = 'ro.build.type', ['#TAGS'] = 'ro.build.tags', ['#FINGERPRINT'] = 'ro.build.fingerprint',
                 ['#DISPLAY'] = 'ro.build.display.id' }
local FLAGS = { ['#IS_DEBUGGABLE'] = true, ['#IS_ENG'] = true, ['#IS_USERDEBUG'] = true, ['#IS_USER'] = true }

-- The flags of the type are of Build.TYPE ("user".equals(TYPE) for IS_USER), which Use.Tracking gives as 'unknown'
-- (generic_unknown_value), so none is set, and Read.Debugging as user (see usertype), so IS_USER is set unless the type
-- is 'unknown' by Use.Tracking; a build which is not debuggable for Read.Debugging. The hooks of the fields run once,
-- by the order of their names (getAssignedHooks of XProvider), so the flags before TYPE: the hooks of Use.Tracking
-- leave a mark of their type for the one of Read.Debugging, which else looks at the type as it is, and set IS_USER
-- false in case they run after it.
function flag(hook, param, method)
    if string.match(hook:getName(), '/(.*)$') ~= 'debugging' then
        param:putValue('Build.TYPE', 'unknown', nil)
        return false
    elseif method ~= '#IS_USER' then
        return false
    end
    local variant = param:getValue('Build.TYPE', nil) or luajava.bindClass('android.os.Build').TYPE
    return (variant ~= nil and usertype(variant) == 'user')
end

function after(hook, param)
    -- The fields, set once, without an argument: Build.VERSION.SECURITY_PATCH not set, like its property, of which
    -- Android gives the default ''
    local method = hook:getMethodName()
    if method == '#SECURITY_PATCH' or FIELDS[method] ~= nil or FLAGS[method] ~= nil then
        local result = param:getResult()
        local fake
        if method == '#SECURITY_PATCH' then
            fake = (result ~= nil and '' or nil)
        elseif method == '#FINGERPRINT' and string.match(hook:getName(), '/(.*)$') ~= 'debugging' then
            -- The field Build.FINGERPRINT of Use.Tracking, the same as its property
            fake = ((result ~= nil and result ~= '') and fingerprint() or nil)
        elseif FIELDS[method] ~= nil then
            fake = userbuild(FIELDS[method], result)
        else
            fake = flag(hook, param, method)
        end
        if fake == nil or fake == result then
            return false
        end
        param:setResult(fake)
        return true, tostring(result), tostring(fake)
    elseif method == 'open' then
        return area(hook, param)
    end

    -- The hooked methods are called for all properties, so check the name first
    local key = param:getArgument(0)
    if key == nil or not (string.sub(key, 1, 3) == 'ro.' or
            string.sub(key, 1, 4) == 'gsm.' or OPERATOR[key] ~= nil or SERIALS[key] ~= nil or iccid(key) or
            deviceid(key) or key == 'persist.sys.timezone' or OFFSETS[key] ~= nil or
            debugged(key) ~= nil or NAMES[key] ~= nil or HEAP[key] ~= nil) then
        return false
    end

    local result = param:getResult()
    if method == 'native_find' then
        if result == 0 or not handled(param, string.match(hook:getName(), '/(.*)$'), key) then
            return false
        end
        param:setResult(0)
        return true, key
    end
    -- The natives of getInt, getLong and getBoolean, which apps reach by reflection, read the property like them
    method = NATIVES[method] or method
    if method == 'getInt' or method == 'getLong' or method == 'getBoolean' then
        return typed(hook, param, key, result, method)
    end

    -- Properties which are not set stay empty, or the default of get(key, default), a fake value would tell they
    -- are faked; an empty fake is what get gives for a property which is not set
    -- Hook names are like Function/variant
    local name = string.match(hook:getName(), '/(.*)$')
    local empty = unset(hook, param)
    if result == nil or result == '' then
        return false
    end
    -- The default, of a property which is not set or set to it (see isset); the variant device runs for all of ro.,
    -- so only its faked properties are checked
    if result == empty and ((name == 'device' and fakedevice(key, result) == nil) or not isset(param, key)) then
        return false
    end

    if name == 'serial' and (iccid(key) or deviceid(key)) then
        param:setResult(empty)
        return true, result, empty
    elseif name == 'serial' and SERIALS[key] ~= nil then
        local fake = param:getSetting('value.serial')
        if fake == nil then
            fake = 'unknown'
        elseif fake == '' then
            fake = empty
        end
        -- Already fake: get(key) calls the hooked native_get(key)
        if fake == result then
            return false
        end
        param:setResult(fake)
        return true, result, fake
    elseif name == 'operator' and OPERATOR[key] ~= nil then
        local fake = operator(param, key, result)
        if fake == result then
            return false
        end
        param:setResult(fake)
        return true, result, fake
    elseif name == 'debugging' and debugged(key) ~= nil then
        local fake = fakedebugging(key, result, empty)
        if fake == result then
            return false
        end
        param:setResult(fake)
        return true, result, fake
    elseif name == 'resources' and key == DDRSIZE then
        param:setResult(empty)
        return true, result, empty
    elseif name == 'debugging' then
        local fake = userbuild(key, result)
        if fake == nil then
            return false
        end
        param:setResult(fake)
        return true, result, fake
    elseif name == 'resources' and HEAP[key] ~= nil then
        local fake = heap(result)
        if fake == nil or fake == result then
            return false
        end
        param:setResult(fake)
        return true, result, fake
    elseif name == 'device' then
        -- Like the fields of android.os.Build; an empty fake is what get gives for a property which is not set, which
        -- is '' also for a null default (SystemProperties_getSS)
        local fake = fakedevice(key, result)
        if fake == '' then
            fake = empty or ''
        end
        if fake == nil or fake == result then
            return false
        end
        param:setResult(fake)
        return true, result, fake
    elseif name == 'timezone' and OFFSETS[key] ~= nil then
        param:setResult(empty)
        return true, result, empty
    elseif name == 'timezone' and key == 'persist.sys.timezone' then
        -- Like TimeZone.getDefault
        local fake = param:getSetting('value.timezone')
        if fake == nil or fake == '' then
            fake = 'UTC'
        end
        if fake == result then
            return false
        end
        param:setResult(fake)
        return true, result, fake
    else
        return false
    end
end
