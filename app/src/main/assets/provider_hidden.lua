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

-- Apps talk to each other through content providers, like Instagram asking WhatsApp for the account signed in.
-- The providers of the apps which Get.Applications hides (see package_probe) are not found: the call asks Android for
-- the authority under a name which is not installed, so Android itself answers like when the app of a provider is not
-- installed, with its own exception, stack trace and timing, and after gives an exception the name the app asked for.
-- An authority without a provider is asked under such a name too, so it takes as long as a hidden one; the same name
-- for each, so a provider installed later is hidden too, like a package (see XParam.isPackageVisible).
-- System providers and the providers of the app itself stay, like the apps. An app which was given a uri of such a
-- provider by its sender, like a photo shared with it, keeps it: the grant of the sender
-- (FLAG_GRANT_READ_URI_PERMISSION) tells the app is meant to read it.
-- shortcut: ActivityThread logs "Failed to find provider info for" the authority asked for in the app's own log, so
-- with the name which is not installed; the app reads its log only natively, since a restricted app runs no program
-- (see commands_blocked), upgrade when apps are seen reading it

local FLAG_GRANT_READ_URI_PERMISSION = 1
local FLAG_GRANT_WRITE_URI_PERMISSION = 2
local PERMISSION_GRANTED = 0

-- MATCH_DISABLED_COMPONENTS, MATCH_DIRECT_BOOT_UNAWARE and MATCH_DIRECT_BOOT_AWARE: ContentService finds disabled
-- providers too, like the change observers of a disabled provider of a hidden app
local MATCH_PROVIDERS = 0x200 + 0x40000 + 0x80000

-- The substitutes of the calls in progress on this thread, for after, which comes in reverse order
local calls = {}

-- The authority of a content uri or of an authority, without the user in front, like 0@com.example.provider
-- (see contentresolver_query); nil for uris of other schemes, which the resolver serves itself
function authorityof(target)
    local authority = target
    if type(target) ~= 'string' then
        if target:getScheme() ~= 'content' then
            return nil
        end
        authority = target:getAuthority()
    end
    if authority == nil then
        return nil
    end
    return (string.gsub(authority, '^.*@', ''))
end

-- The package of the provider of an authority, '' when Android finds none, found with flags which find disabled
-- providers too; kept per process, the lookup is hooked itself (see package_resolve)
function packageof(param, authority)
    local context = param:getApplicationContext()
    local key = 'provider.' .. authority
    local packageName = param:getValue(key, context)
    if packageName == nil then
        packageName = param:unhooked(function()
            local info = context:getPackageManager():resolveContentProvider(authority, MATCH_PROVIDERS)
            return info ~= nil and info.packageName or ''
        end)
        param:putValue(key, packageName, context)
    end
    return packageName
end

-- The suffix of the names which are not installed, the same function as in package_probe, see there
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

-- Whether the sender of a uri granted the app access to it. An authority alone has no grant, but DocumentsContract
-- goes by the authority of a document the user picked: from Android 10 with call and the uri in the extras, on
-- Android 9 with a client of the authority, without the uri.
-- shortcut: a client needs a persisted grant, Android lists no others, upgrade when apps lose a document on Android 9
function granted(param, method, target, authority)
    local context = param:getApplicationContext()
    if type(target) == 'string' then
        if method == 'acquireUnstableContentProviderClient' then
            local permissions = context:getContentResolver():getPersistedUriPermissions()
            for index = 0, permissions:size() - 1 do
                if authorityof(permissions:get(index):getUri()) == authority then
                    return true
                end
            end
            return false
        end
        local extras = (method == 'call' and param:getArgument(3) or nil)
        target = (extras ~= nil and extras:getParcelable('uri') or nil) -- DocumentsContract.EXTRA_URI
        if not param:isInstance(target, 'android.net.Uri') or authorityof(target) ~= authority then
            return false
        end
    end
    local process = luajava.bindClass('android.os.Process')
    local pid, uid = process:myPid(), process:myUid()
    return context:checkUriPermission(target, pid, uid, FLAG_GRANT_READ_URI_PERMISSION) == PERMISSION_GRANTED or
            context:checkUriPermission(target, pid, uid, FLAG_GRANT_WRITE_URI_PERMISSION) == PERMISSION_GRANTED
end

-- A uri or authority of a provider asked under the name which is not installed, nil when it stays: of a visible or
-- no provider, a granted uri, another scheme, one asked under that name already (by a hook further out, like of
-- query calling acquireUnstableProvider). The user in front of the authority stays. The second value is the package
-- of a hidden provider.
function substitute(param, method, target, suffix, substitutes)
    if target == nil then
        return nil
    end
    local authority = authorityof(target)
    if authority == nil or string.sub(authority, -string.len(suffix)) == suffix then
        return nil
    end
    local packageName = packageof(param, authority)
    if packageName ~= '' and param:isPackageVisible(packageName) then
        return nil
    end
    -- Also for an authority without a provider, which has no grant, so it takes as long as a hidden one
    if granted(param, method, target, authority) then
        return nil
    end
    local name = authority .. suffix
    table.insert(substitutes, { name, authority })
    if type(target) == 'string' then
        return string.sub(target, 1, -string.len(authority) - 1) .. name, packageName
    end
    local full = target:getEncodedAuthority()
    return target:buildUpon():encodedAuthority(string.sub(full, 1, -string.len(authority) - 1) .. name):build(),
            packageName
end

function before(hook, param)
    local substitutes = {}
    local suffix = suffixof(param)
    local target = param:getArgument(0)
    local value, packageName
    if target ~= nil and type(target) ~= 'string' and param:isInstance(target, 'java.util.Collection') then
        -- ContentResolver.notifyChange of several uris: a copy, because the collection is of the app
        local uris = target:toArray()
        for index = 1, uris['length'] do
            local uri, found = substitute(param, hook:getMethodName(), uris[index], suffix, substitutes)
            if uri ~= nil then
                if value == nil then
                    value = luajava.newInstance('java.util.ArrayList', target)
                end
                value:set(index - 1, uri)
                packageName = packageName or (found ~= '' and found or nil)
            end
        end
    else
        value, packageName = substitute(param, hook:getMethodName(), target, suffix, substitutes)
    end
    if value == nil then
        table.insert(calls, false)
        return false
    end
    param:setArgument(0, value)
    table.insert(calls, substitutes)
    if packageName == nil or packageName == '' then
        return false
    end
    return true, packageName
end

-- All occurrences of a text, without patterns: the characters which are magic in patterns are escaped
function replace(text, old, new)
    return (string.gsub(text, (string.gsub(old, '%W', '%%%0')), (string.gsub(new, '%%', '%%%%'))))
end

-- Android answered for a provider which is not installed: an exception names the authority the app asked for. The
-- same class, stack trace and cause; an exception without a constructor with a message gets the message itself, which
-- only Java can set (see XParam), like in package_probe.
function after(hook, param)
    local substitutes = table.remove(calls)
    local ex = param:getException()
    if not substitutes or ex == nil or ex:getMessage() == nil then
        return false
    end
    local message = ex:getMessage()
    for _, names in ipairs(substitutes) do
        message = replace(message, names[1], names[2])
    end
    if message == ex:getMessage() then
        return false
    end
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
