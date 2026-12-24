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

-- The text of the service state, of its network registrations and of subscriptions names the operator,
-- which the getters fake (see test_network): the same fake values replace the real ones in the text, in
-- Use.Tracking like the getters; the network codes of subscriptions have a variant of their own (plmn), and their
-- card, number and group one in Read.Telephony (telephony), so an app restricted only there cannot read them in
-- the text.
-- Values run up to the next label, because operator names can contain commas and spaces;
-- empty values stay, like the getters keep them.

-- The values of the operator in the rules, by tag: of the test network, like the getters (see test_network), or of the
-- mobile operator chosen in Fake values (setting sim.operator), see values
local NAME, NUMERIC, MCC, MNC, CARRIER, COUNTRY = { 'name' }, { 'numeric' }, { 'mcc' }, { 'mnc' }, { 'carrier' },
    { 'country' }
local MCC_NUMBER, MNC_NUMBER = { 'mccnumber' }, { 'mncnumber' }
local TEST = { name = 'unknown', numeric = '00101', mcc = '001', mnc = '01', carrier = '1911', country = '',
    mccnumber = '1', mncnumber = '1' }

-- Label, fake value and the labels which can follow, of the versions which have the label
local SERVICE_STATE = {
    -- Android 11 and later
    { ', mOperatorAlphaLong=', NAME, { ', mOperatorAlphaShort=' } },
    { ', mOperatorAlphaShort=', NAME, { ', isManualNetworkSelection=' } },
    -- Android 9 to 10 print the names of the voice and the data network
    { ', mVoiceOperatorAlphaLong=', NAME, { ', mVoiceOperatorAlphaShort=' } },
    { ', mVoiceOperatorAlphaShort=', NAME, { ', mDataOperatorAlphaLong=' } },
    { ', mDataOperatorAlphaLong=', NAME, { ', mDataOperatorAlphaShort=' } },
    { ', mDataOperatorAlphaShort=', NAME, { ', isManualNetworkSelection=' } },
    -- Android 10 and later
    { ', mOperatorAlphaLongRaw=', NAME, { ', mOperatorAlphaShortRaw=' } },
    { ', mOperatorAlphaShortRaw=', NAME, { ', mIsDataRoamingFromRegistration=', ', mIsIwlanPreferred=' } },
}
-- Android 11 and later, Android 10 prints no registered network
local REGISTRATION = {
    { ' rRplmn=', NUMERIC, { ' isUsingCarrierAggregation=', '}' } },
}
-- The cells (CellIdentity of GSM, WCDMA, TD-SCDMA and LTE, Android 9 to 17), which CellInfo, the network registrations
-- and the service state print too: the codes and names like the getters (see test_network) and, from Android 11, no
-- other networks (getAdditionalPlmns), like a set of them printed empty ({}), of which the end is the end of the set
local function noplmns(value)
    return string.sub(value, -1) == '}' and '{}' or '{'
end
local CELL = {
    { ' mMcc=', MCC, { ' mMnc=' } },
    { ' mMnc=', MNC, { ' mAlphaLong=', ' mLac=' } },
    { ' mAlphaLong=', NAME, { ' mAlphaShort=' } },
    { ' mAlphaShort=', NAME, { ' mAdditionalPlmns=', ' mLac=', '}' } },
    { ' mAdditionalPlmns=', noplmns, { ' mCsgInfo=', '}}' } },
}
-- NR (Android 10 and later) prints its labels with spaces
local CELL_NR = {
    { ' mMcc = ', MCC, { ' mMnc = ' } },
    { ' mMnc = ', MNC, { ' mNci = ' } },
    { ' mAlphaLong = ', NAME, { ' mAlphaShort = ' } },
    { ' mAlphaShort = ', NAME, { ' mAdditionalPlmns = ', ' }' } },
    { ' mAdditionalPlmns = ', '{}', { ' }' } },
}
-- The emergency numbers of the carrier (Android 10 and later), with the country and the network like the getters; the
-- labels of Android 10 to 12, and of the later ones
local EMERGENCY = {
    { '|CountryIso-', COUNTRY, { '|Mnc-' } },
    { '|Mnc-', MNC, { '|ServiceCategories-' } },
    { ', countryIso=', COUNTRY, { ', mnc=' } },
    { ', mnc=', MNC, { ', src=' } },
}
-- The carrier, its names and the country, like the getters in Use.Tracking. The ICCID stays, although its first digits
-- name the country and the operator, because getIccId, the parcel and the fields keep it in this group: an empty one
-- next to a real getIccId cannot happen on Android. Read.Telephony hides it in all of them (see telephony).
local SUBSCRIPTION = {
    { ' carrierId=', CARRIER, { ' displayName=' } },
    { ' displayName=', NAME, { ' carrierName=' } },
    { ' carrierName=', NAME, { ' nameSource=', ' isOpportunistic=' } },
    -- Android 11 to 13, and 14 and later
    { ' countryIso=', COUNTRY, { ' isEmbedded=', ' profileClass=' } },
    -- Android 10, right after the MNC
    { 'mCountryIso=', COUNTRY, { ' isEmbedded ' } },
    -- The rules of the certificates of the carrier and its app, which name the carrier: none, like a SIM without
    -- them, of the test network; Android 11 and later, Android 9 to 10 print one list (accessRules)
    { ' nativeAccessRules=', 'null', { ' carrierConfigAccessRules=', ' cardString=' } },
    { ' carrierConfigAccessRules=', 'null', { ' countryIso=', ' areUiccApplicationsEnabled=' } },
    { ' accessRules ', 'null', { ' cardString=', ' cardId=' } },
    { ' groupOwner=', '', { ' isGroupDisabled=', ' carrierConfigAccessRules=' } },
    { ' mGroupOwner=', '', { '}' } },
}
-- The network codes, like getMcc and getMnc, and the home networks, which are made of them
-- and have no getter for apps: Android 11 to 13, and 14 and later
local SUBSCRIPTION_PLMN = {
    { ' mcc=', MCC, { ' mnc=' } },
    { ' mnc=', MNC, { ' countryIso=', ' ehplmns=' } },
    { ' ehplmns=', '[]', { ' hplmns=' } },
    { ' hplmns=', '[]', { ' subscriptionType=', ' cardString=' } },
}
-- Android 10 prints them without equals signs
local SUBSCRIPTION_PLMN_10 = {
    { ' mcc ', MCC, { ' mnc ' } },
    { ' mnc ', MNC, { 'mCountryIso=' } },
    { ' ehplmns = ', '[]', { ' hplmns = ' } },
    { ' hplmns = ', '[]', { ' subscriptionType=' } },
}
-- Android 9 and before print the codes as numbers, like getMcc and getMnc return them
local SUBSCRIPTION_PLMN_NUMBERS = {
    { ' mcc ', MCC_NUMBER, { ' mnc ' } },
    { ' mnc ', MNC_NUMBER, { ' isEmbedded ' } },
}

-- The ICCID, the card string (the ICCID or EID of the card), the phone number and the group, like the getters in
-- Read.Telephony: empty, the number set else empty, and no group
function telephony(text, number)
    local printed = function(value) return pii(number, value) end
    local rules = {
        { ' iccId=', '', { ' simSlotIndex=' } },
        -- Android 10 and later
        { ' cardString=', '', { ' cardId=' } },
        -- Android 11 and later, and 10
        { ' number=', printed, { ' dataRoaming=' } },
        { ' mNumber=', printed, { ' dataRoaming=' } },
        -- Android 14 and later, 11 to 13, and 10
        { ' groupUuid=', 'null', { ' groupOwner=' } },
        { ' groupUUID=', 'null', { ' isGroupDisabled=' } },
        { ' mGroupUUID=', 'null', { ' mIsGroupDisabled=' } },
    }
    -- Android 9 ends with the ICCID or EID as the id of the card; the versions which print the card string print the
    -- index of the card there, which is no identifier
    if not string.find(text, ' cardString=', 1, true) then
        table.insert(rules, { ' cardId=', '', { '}' } })
    end
    return rules
end

-- The number as Rlog.pii prints it, after what it printed for the real one: the number itself on debuggable builds,
-- else a hash in brackets, which user builds hide, and nothing for no number
function pii(number, shown)
    if number == '' or string.sub(shown, 1, 1) ~= '[' then
        return number
    elseif shown == '[****]' then
        return shown
    end
    local digest = luajava.bindClass('java.security.MessageDigest'):getInstance('SHA-1'):digest(number)
    return '[' .. luajava.bindClass('java.util.Base64'):getUrlEncoder():withoutPadding():encodeToString(digest) .. ']'
end

-- Replaces the value after a label up to the nearest of the following labels; a fake can be made of the value
function replace(text, label, fake, nexts)
    local _, last = string.find(text, label, 1, true)
    if last == nil then
        return text, false
    end
    local following
    for _, nextLabel in ipairs(nexts) do
        local at = string.find(text, nextLabel, last + 1, true)
        if at ~= nil and (following == nil or at < following) then
            following = at
        end
    end
    if following == nil then
        return text, false
    end
    local value = string.sub(text, last + 1, following - 1)
    if type(fake) == 'function' then
        fake = fake(value)
    end
    -- An unknown carrier stays unknown, like getCarrierId keeps it
    if value == fake or value == '' or value == 'null' or (label == ' carrierId=' and value == '-1') then
        return text, false
    end
    return string.sub(text, 1, last) .. fake .. string.sub(text, following), true
end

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

-- The values of the tags, for the operator chosen or the test network; made once for each value of the setting, which
-- stays the same while the app runs
local VALUES, SOURCE = TEST, nil
function values(param)
    local value = param:getSetting('sim.operator')
    if value == SOURCE then
        return VALUES
    end
    local result = TEST
    local operator = chosen(param)
    if operator ~= nil then
        result = { name = operator.name, numeric = operator.mcc .. operator.mnc, mcc = operator.mcc, mnc = operator.mnc,
            carrier = tostring(operator.carrier), country = operator.country,
            mccnumber = tostring(tonumber(operator.mcc)), mncnumber = tostring(tonumber(operator.mnc)) }
    end
    VALUES, SOURCE = result, value
    return result
end

function after(hook, param)
    local result = param:getResult()
    if result == nil then
        return false
    end

    local class = hook:getClassName()
    local variant = string.match(hook:getName(), '/(.*)$')
    local rules = SUBSCRIPTION
    if class == 'android.telephony.ServiceState' then
        rules = SERVICE_STATE
    elseif class == 'android.telephony.NetworkRegistrationInfo' then
        rules = REGISTRATION
    elseif class == 'android.telephony.CellIdentityNr' then
        rules = CELL_NR
    elseif string.find(class, '^android%.telephony%.CellIdentity') then
        rules = CELL
    elseif class == 'android.telephony.emergency.EmergencyNumber' then
        rules = EMERGENCY
    elseif variant == 'telephony' then
        rules = telephony(result, param:getSetting('value.phone_number') or '')
    elseif variant == 'plmn' then
        if string.find(result, ' mcc=', 1, true) then
            rules = SUBSCRIPTION_PLMN
        elseif string.find(result, 'mCountryIso=', 1, true) then
            -- Of the versions which print the codes without equals signs only Android 10 prints the country
            rules = SUBSCRIPTION_PLMN_10
        else
            rules = SUBSCRIPTION_PLMN_NUMBERS
        end
    end

    local fake = result
    local restricted = false
    for _, rule in ipairs(rules) do
        local changed
        local value = rule[2]
        if type(value) == 'table' then
            value = values(param)[value[1]]
        end
        fake, changed = replace(fake, rule[1], value, rule[3])
        restricted = restricted or changed
    end
    if not restricted then
        return false
    end
    param:setResult(fake)
    return true, result, fake
end
