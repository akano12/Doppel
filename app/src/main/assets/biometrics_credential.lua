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

-- BiometricManager.getStrings and getLastAuthenticationTime answer like on a device without biometric hardware:
-- with the screen lock (device credential) they answer for the screen lock only, else there are no texts
-- (BiometricManager.Strings) and there was no authentication. See biometrics.

local DEVICE_CREDENTIAL = 32768
local BIOMETRIC_NO_AUTHENTICATION = -1
-- The authenticators the methods accept, others are an error which stays. The service takes the texts only for
-- exactly BIOMETRIC_STRONG or BIOMETRIC_WEAK (Utils.isValidAuthenticatorConfig, else a SecurityException), but the
-- time for any bits of BIOMETRIC_STRONG, which it reads as a fingerprint.
local VALID = { getStrings = 33023, getLastAuthenticationTime = 32783, getButtonLabel = 33023, getPromptMessage = 33023,
                getSettingName = 33023 }
-- The auth service BiometricManager and its Strings ask, which apps can ask too (see biometrics), with the user (and
-- the package for the texts) before the authenticators
local AUTH = 'android.hardware.biometrics.IAuthService$Stub$Proxy'
local TEXTS = { getButtonLabel = true, getPromptMessage = true, getSettingName = true }

-- The index of the authenticators among the arguments
local function authenticatorsof(hook)
    if hook:getClassName() ~= AUTH then
        return 0
    elseif TEXTS[hook:getMethodName()] then
        return 2
    end
    return 1
end
local BIOMETRIC_MIN_STRENGTH = 32767
local BIOMETRIC_STRONG = 15
local BIOMETRIC_WEAK = 255

function before(hook, param)
    local valid = VALID[hook:getMethodName()]
    -- The getters of Strings have no arguments: the auth service below them gets their authenticators
    if valid == nil or hook:getClassName() == 'android.hardware.biometrics.BiometricManager$Strings' then
        return false
    end
    local index = authenticatorsof(hook)
    local authenticators = param:getArgument(index)
    if authenticators == DEVICE_CREDENTIAL or bit32.band(authenticators, DEVICE_CREDENTIAL) == 0 or
            bit32.band(authenticators, bit32.bnot(valid)) ~= 0 then
        return false
    end
    local strength = bit32.band(authenticators, BIOMETRIC_MIN_STRENGTH)
    if hook:getMethodName() ~= 'getLastAuthenticationTime' and strength ~= BIOMETRIC_STRONG and strength ~= BIOMETRIC_WEAK then
        return false
    end
    param:setArgument(index, DEVICE_CREDENTIAL)
    return true, tostring(authenticators), tostring(DEVICE_CREDENTIAL)
end

function after(hook, param)
    if param:getException() ~= nil then
        return false
    end
    local method = hook:getMethodName()
    local result = param:getResult()

    if method == 'getStrings' then
        -- The texts of biometrics only are none, see below
        if result ~= nil and bit32.band(param:getArgument(0), DEVICE_CREDENTIAL) == 0 then
            param:putValue('biometric', true, result)
        end
        return false

    elseif method == 'getLastAuthenticationTime' then
        if bit32.band(param:getArgument(authenticatorsof(hook)), DEVICE_CREDENTIAL) ~= 0 or result == BIOMETRIC_NO_AUTHENTICATION then
            return false
        end
        param:setResult(BIOMETRIC_NO_AUTHENTICATION)
        return true, tostring(result), tostring(BIOMETRIC_NO_AUTHENTICATION)

    elseif hook:getClassName() == AUTH then
        -- The texts of the auth service of biometrics only are none, like the ones of Strings
        if result == nil or bit32.band(param:getArgument(2), DEVICE_CREDENTIAL) ~= 0 then
            return false
        end
        param:setResult(nil)
        return true, tostring(result), nil

    else
        -- BiometricManager.Strings.getButtonLabel, getPromptMessage, getSettingName
        if result == nil or not param:getValue('biometric', param:getThis()) then
            return false
        end
        param:setResult(nil)
        return true, tostring(result), nil
    end
end
