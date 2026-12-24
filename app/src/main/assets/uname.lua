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

-- The kernel release and version identify the exact firmware build, like 6.6.50-android15-8-g8adecb593e9b,
-- the host name can be set by users. The architecture stays, because apps select native code with it.
-- The release becomes the one of the unstamped build of the newest AOSP kernel of the same version (see kernelrelease).
-- The version becomes the one the kernel build of AOSP gives without a build stamp, build 1 at time 0
-- (KBUILD_BUILD_VERSION and SOURCE_DATE_EPOCH), in the form every kernel has, with the time of its build at the end.
-- Also beneath Os.uname, by Libcore.os, which apps reach by reflection, and by VintfRuntimeInfo, a hidden test API,
-- which apps reach by reflection where the hidden API rules let them,
-- which reads uname natively: its release, version, node name and kernel version, the numbers of the release, like
-- 6.6.50, agree with Os.uname; its name of the system and machine stay, like here, and its getCpuInfo is /proc/cpuinfo
-- (see cpuinfo).
-- The security state of the device (SecurityStateManager, Android 15 and later) has the kernel version too, next to the
-- security patches of the system and the vendor (see security).
-- shortcut: native uname keeps the real values, upgrade when native code is hooked.
local VERSION = '#1 SMP PREEMPT Thu Jan  1 00:00:00 UTC 1970'

-- The fake of a getter of VintfRuntimeInfo, nil when it stays
function vintf(method, real)
    if method == 'getOsRelease' then
        return kernelrelease(real)
    elseif method == 'getKernelVersion' then
        return string.match(kernelrelease(real), '^%d+%.%d+%.%d+')
    elseif method == 'getOsVersion' then
        return VERSION
    elseif method == 'getNodeName' then
        return 'localhost'
    end
    return nil
end

-- The security state, a copy for the app: the patches not set, which Android gives as an empty text, like
-- Build.VERSION.SECURITY_PATCH, no further fixes of the maker (Android 17), and the numbers of the fake release; the
-- versions of the other parts, like the WebView, stay
function security(state)
    local changed = false
    for _, key in ipairs({ 'system_spl', 'vendor_spl', 'kernel_version' }) do
        local real = state:getString(key)
        local fake = (key == 'kernel_version' and real ~= nil and vintf('getKernelVersion', real) or '')
        if real ~= nil and real ~= '' and real ~= fake then
            state:putString(key, fake)
            changed = true
        end
    end
    for _, key in ipairs({ 'system_supplemental_security_patches', 'vendor_supplemental_security_patches' }) do
        local real = state:getStringArray(key)
        if real ~= nil and real.length > 0 then
            state:putStringArray(key, luajava.bindClass('java.lang.reflect.Array'):newInstance(
                    luajava.bindClass('java.lang.String'), 0))
            changed = true
        end
    end
    return changed
end

function after(hook, param)
    local result = param:getResult()
    if result == nil then
        return false
    end

    if hook:getClassName() == 'android.os.SecurityStateManager' then
        return security(result)
    end

    if hook:getClassName() == 'android.os.VintfRuntimeInfo' then
        local fake = vintf(hook:getMethodName(), result)
        if fake == nil or fake == result then
            return false
        end
        param:setResult(fake)
        return true, result, fake
    end

    local release = result.release
    local fake = kernelrelease(release)
    param:setResult(luajava.newInstance('android.system.StructUtsname',
            result.sysname, 'localhost', fake, VERSION, result.machine))
    return true, release, fake
end

-- The release like the unstamped build of the newest AOSP kernel of the same kernel version gives it, so neither the
-- build nor the sublevel of the device's kernel shows: the head of the GKI branch of its first Android release with its
-- KMI generation, like 6.6.144-android15-8-maybe-dirty, the last release of the AOSP branch of older kernels, which
-- keep only their digits like a build without git, else the first release of the version, like 7.1.0.
-- The arm64 GKI kernels from 6.6 on end in their page size, -4k or -16k, which stays, as Os.sysconf shows it anyway.
-- Used by uname, /proc (see kernel_version) and os.version (see system_properties).
-- shortcut: the heads of the branches as of November 2026, upgrade when a branch gets a new KMI generation.
-- shortcut: a page size followed by more text, like by a vendor build, is lost, upgrade when such a build is known.
-- shortcut: kernels newer than 6.18 become their first release without a GKI part, upgrade when the GKI branch of
-- Android 18 is known.
function kernelrelease(release)
    local version = string.match(release, '^%d+%.%d+')
    if version == nil then
        return 'unknown'
    end
    local heads = { ['3.18'] = '3.18.140', ['4.4'] = '4.4.302', ['4.9'] = '4.9.337', ['4.14'] = '4.14.336',
                    ['4.19'] = '4.19.325', ['5.4'] = '5.4.302', ['5.10'] = '5.10.270-android12-9-maybe-dirty',
                    ['5.15'] = '5.15.220-android13-8-maybe-dirty', ['6.1'] = '6.1.177-android14-11-maybe-dirty',
                    ['6.6'] = '6.6.144-android15-8-maybe-dirty', ['6.12'] = '6.12.96-android16-7-maybe-dirty',
                    ['6.18'] = '6.18.33-android17-6-maybe-dirty' }
    local head = heads[version]
    if head == nil then
        return version .. '.0'
    end
    if version == '6.6' or version == '6.12' or version == '6.18' then
        head = head .. (string.match(release, '%-16k$') or string.match(release, '%-4k$') or '')
    end
    return head
end
