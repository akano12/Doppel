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

-- From Android 12 the messages of the errors of MediaDrm and MediaCodec.CryptoException have the log of the DRM plugin,
-- which MediaDrm.getLogMessages gives too. Widevine writes the build information of OEMCrypto to it, of which soc_vendor
-- and soc_model name the maker and the model (see mediadrm_version). Both become those of an empty log: no messages, and
-- a text with nothing between its first and its last line (DrmUtils::GetExceptionMessage), the error itself stays.
-- The methods are hooked when the app makes its first MediaDrm, so the start of the many apps without one takes no longer.

-- The methods which throw such errors: the native ones of all versions, of which the ones named Native are behind the
-- public ones, and those of secure stops, which are native up to Android 16. setPlaybackId is called by
-- PlaybackComponent.setLogSessionId, the ones from setCipherAlgorithmNative on by the CryptoSession.
local METHODS = { 'openSessionNative', 'closeSessionNative', 'getKeyRequestNative', 'provideKeyResponse', 'removeKeys',
                  'restoreKeys', 'queryKeyStatus', 'getProvisionRequestNative', 'provideProvisionResponseNative',
                  'getSecureStops', 'getSecureStopIds', 'getSecureStop', 'releaseSecureStops', 'removeSecureStop',
                  'removeAllSecureStops', 'getConnectedHdcpLevel', 'getMaxHdcpLevel', 'getOpenSessionCount',
                  'getMaxSessionCount', 'getSecurityLevel', 'getOfflineLicenseKeySetIds', 'removeOfflineLicense',
                  'getOfflineLicenseState', 'getPropertyString', 'getPropertyByteArray', 'setPropertyString',
                  'setPropertyByteArray', 'requiresSecureDecoder', 'setPlaybackId', 'getLogMessages',
                  'setCipherAlgorithmNative', 'setMacAlgorithmNative', 'encryptNative', 'decryptNative', 'signNative',
                  'verifyNative', 'signRSANative' }

local RULER = '=============================='
local FIRST, LAST = 'Beginning of DRM Plugin Log ' .. RULER, '\n' .. RULER .. ' End of DRM Plugin Log'

-- The message with an empty log, nil for one without a log or with an empty one
function unlogged(message)
    if message == nil then
        return nil
    end
    local _, first = string.find(message, FIRST, 1, true)
    if first == nil then
        return nil
    end
    local last = string.find(message, LAST, first + 1, true) or #message + 1
    if last == first + 1 then
        return nil
    end
    return string.sub(message, 1, first) .. string.sub(message, last)
end

-- The error a method of MediaDrm throws, which stays the same object, and the messages of getLogMessages
function quiet(param, name)
    local ex = param:getException()
    if ex ~= nil then
        local fake = unlogged(ex:getMessage())
        if fake == nil then
            return false
        end
        param:setMessage(ex, fake)
        return true
    end
    local messages = (name == 'getLogMessages' and param:getResult() or nil)
    if messages == nil or messages:isEmpty() then
        return false
    end
    messages:clear()
    return true
end

-- CryptoException gets its message first from Android 14, after the error code up to Android 13
function before(h, param)
    if h:getClassName() ~= 'android.media.MediaCodec$CryptoException' then
        return false
    end
    local index = (type(param:getArgument(0)) == 'string' and 0 or 1)
    local fake = unlogged(param:getArgument(index))
    if fake == nil then
        return false
    end
    param:setArgument(index, fake)
    return true
end

-- The parameter is not named hook, the function to hook a method is
function after(h, param)
    if h:getClassName() ~= 'android.media.MediaDrm' then
        return false
    end
    -- Making it can fail with the log too
    if param:getException() ~= nil then
        return quiet(param)
    end
    for _, name in ipairs(METHODS) do
        hook(param:getThis(), name, function(when, call)
            return when == 'after' and quiet(call, name)
        end)
    end
    return false
end
