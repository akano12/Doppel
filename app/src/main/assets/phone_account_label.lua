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

-- The name of the phone account of a SIM (PhoneAccount.getLabel, of TelecomManager.getPhoneAccount) is the name of its
-- subscription, the operator or the one the user gave the SIM, and on a phone with one SIM its description is too: the
-- name of the operator chosen in Mobile operator of Fake values, else unknown, like SubscriptionInfo.getDisplayName (see
-- test_network). The account for emergency calls, whose label is a text of Android, and the accounts of calling apps
-- stay.
-- shortcut: the parcel and the fields of an account keep the real name, make the account again like
-- telephony_createfromparcel does when apps are seen reading them.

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

function after(hook, param)
    local result = param:getResult()
    if result == nil or tostring(result) == '' then
        return false
    end
    local account = param:getThis()
    local handle = account:getAccountHandle()
    -- The id of the account for emergency calls (EMERGENCY_ACCOUNT_HANDLE_ID of the phone app)
    if handle == nil or handle:getComponentName():getPackageName() ~= 'com.android.phone' or handle:getId() == 'E' then
        return false
    end
    local old = tostring(result)
    if hook:getMethodName() == 'getShortDescription' then
        -- With several SIMs it tells the slot
        local label = param:unhooked(function()
            return tostring(account:getLabel())
        end)
        if old ~= label then
            return false
        end
    end
    local operator = chosen(param)
    local fake = (operator ~= nil and operator.name or 'unknown')
    if old == fake then
        return false
    end
    param:setResult(fake)
    return true, old, fake
end
