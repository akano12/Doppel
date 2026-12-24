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

-- The network and the SIM operator are those of the test network, MCC 001 and MNC 01,
-- in the formats of the methods; the country is empty, which Android gives for MCC 001 (MccTable has no country for
-- it), the names are unknown and the carrier is the test network of the carrier database of Android
-- (carrier_list.textpb, 1911 for 00101). Emergency numbers of the carrier have the country and MNC of the test
-- network too, and so do the cells, of which the operator of the network is the faked one; the service states and
-- subscriptions the app gets have the fakes in their fields too (see created).
-- Without a SIM or service the values are empty, which stay, a fake value would tell they are faked.
-- With a mobile operator chosen in Fake values (setting sim.operator) the SIM and the network are of that operator
-- instead, as at home, not roaming: its codes, its country, its name for the names of the SIM and the network, and the
-- carrier ids and name Android resolves for such a SIM (see Operators), also -1 and none for a carrier Android does not
-- know; so are the operator properties (see systemproperties_get) and the MCC and MNC of the configurations (see
-- configuration_createfromparcel).
-- The carrier ids and names are -1 and none without a SIM but also with a SIM of a carrier Android does not know, so
-- with a SIM they are faked whatever they are (see present), else an unknown real carrier would stay next to a fake
-- known one, or the other way round.

-- The values of the test network
local TEST = {
    getMcc = 1,
    getMnc = 1,
    getMccString = '001',
    getMncString = '01',
    getNetworkOperator = '00101',
    getSimOperator = '00101',
    getOperatorNumeric = '00101', -- ServiceState
    getMobileNetworkOperator = '00101', -- CellIdentity
    getRegisteredPlmn = '00101', -- NetworkRegistrationInfo
    getCountryIso = '',
    getNetworkCountryIso = '',
    getSimCountryIso = '',
    getNetworkOperatorName = 'unknown',
    getSimOperatorName = 'unknown',
    getOperatorAlphaLong = 'unknown', -- ServiceState
    getOperatorAlphaShort = 'unknown',
    getCarrierName = 'unknown', -- SubscriptionInfo
    getDisplayName = 'unknown',
    getCarrierId = 1911,
    getSimCarrierId = 1911, -- TelephonyManager
    getSimSpecificCarrierId = 1911,
    getCarrierIdFromSimMccMnc = 1911,
    getSimCarrierIdName = 'Test Network, Used by GSM test equipment',
    getSimSpecificCarrierIdName = 'Test Network, Used by GSM test equipment',
}

-- The fake of a carrier name of an unknown carrier, which is null
local NONE = {}

-- The getters of the carrier ids and names, see present
local CARRIER = { getCarrierId = true, getSimCarrierId = true, getSimSpecificCarrierId = true,
                  getCarrierIdFromSimMccMnc = true, getSimCarrierIdName = true, getSimSpecificCarrierIdName = true }

-- The fakes of the process, and the value of the setting they were made for, see fakesof
local FAKES = TEST
local SOURCE = nil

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

-- The fakes for the operator chosen, else those of the test network; made once for each value of the setting, which
-- stays the same while the app runs
function fakesof(param)
    local value = param:getSetting('sim.operator')
    if value == SOURCE then
        return FAKES
    end
    local fakes = TEST
    local operator = chosen(param)
    if operator ~= nil then
        local numeric = operator.mcc .. operator.mnc
        local id = operator.carrier
        local name = operator.name
        local carriername = operator.carriername or NONE
        fakes = {
            getMcc = tonumber(operator.mcc),
            getMnc = tonumber(operator.mnc),
            getMccString = operator.mcc,
            getMncString = operator.mnc,
            getNetworkOperator = numeric,
            getSimOperator = numeric,
            getOperatorNumeric = numeric,
            getMobileNetworkOperator = numeric,
            getRegisteredPlmn = numeric,
            getCountryIso = operator.country,
            getNetworkCountryIso = operator.country,
            getSimCountryIso = operator.country,
            getNetworkOperatorName = name,
            getSimOperatorName = name,
            getOperatorAlphaLong = name,
            getOperatorAlphaShort = name,
            getCarrierName = name,
            getDisplayName = name,
            getCarrierId = id,
            getSimCarrierId = id,
            getSimSpecificCarrierId = id,
            getCarrierIdFromSimMccMnc = operator.codes,
            getSimCarrierIdName = carriername,
            getSimSpecificCarrierIdName = carriername,
        }
    end
    FAKES, SOURCE = fakes, value
    return fakes
end

-- Whether a code of 0 is empty: getMcc and getMnc of a subscription give 0 without its codes. No MCC is 0,
-- but an MNC can be (00), which is empty when the MCC is; the MCC is read without its hook, which would fake it
function nocode(method, param, this)
    if method == 'getMcc' then
        return true
    elseif method == 'getMnc' then
        this = this or param:getThis()
        return (param:unhooked(function()
            return this:getMcc()
        end) == 0)
    end
    return false
end

-- The fake of the value of a getter, nil when the value stays: an empty value, an unknown carrier (-1) and an unknown
-- code of a cell (Integer.MAX_VALUE) stay, and so does the fake itself; with a SIM (present) the carrier ids and names
-- get the fake whatever they are, NONE for a name which is null
function faked(method, value, present)
    local fake = FAKES[method]
    if present and CARRIER[method] then
        if value == fake or (value == nil and fake == NONE) then
            return nil
        end
        return fake
    end
    if value == nil or value == '' or value == -1 or value == 2147483647 or value == fake or fake == NONE then
        return nil
    end
    return fake
end

-- Whether the SIM of a getter of the carrier, of a TelephonyManager or a subscription (this, of the class), is there:
-- when it gives its codes, read without their hook, like it gives none without one; the carrier of a subscription is
-- of Android 10 and later, which have the codes as text
function present(method, param, this, class)
    if not CARRIER[method] then
        return false
    end
    local codes = param:unhooked(function()
        if class == 'android.telephony.SubscriptionInfo' then
            return this:getMccString()
        end
        return this:getSimOperator()
    end)
    return codes ~= nil and codes ~= ''
end

-- The getters of the carrier of the hidden service (ITelephony), which TelephonyManager calls, by the ones of the
-- manager which give the same value
local SERVICE = { getSubscriptionCarrierId = 'getSimCarrierId', getSubscriptionCarrierName = 'getSimCarrierIdName',
                  getSubscriptionSpecificCarrierId = 'getSimSpecificCarrierId',
                  getSubscriptionSpecificCarrierName = 'getSimSpecificCarrierIdName' }

-- The manager of the subscription the service is asked for, to tell whether its SIM is there
function manager(param)
    return param:getApplicationContext():getSystemService('phone'):createForSubscriptionId(param:getArgument(0))
end

function after(hook, param)
    fakesof(param)
    -- The hidden getters of a phone (slot), like getNetworkCountryIsoForPhone, give the same value as the public ones
    local method = (string.gsub(hook:getMethodName(), 'ForPhone$', ''))
    local service = SERVICE[method]
    method = service or method
    if method == 'CREATOR:createFromParcel' then
        return created(hook, param)
    end
    local result = param:getResult()
    if type(result) == 'userdata' then
        result = result:toString() -- CharSequence
    end
    if result == 0 and nocode(method, param) then
        return false
    end
    -- The MNC of an emergency number of the carrier is text, like getMncString
    if method == 'getMnc' and hook:getClassName() == 'android.telephony.emergency.EmergencyNumber' then
        method = 'getMncString'
    end
    local this = param:getThis()
    if service ~= nil then
        -- Without the application yet, a carrier which is known tells there is a SIM
        local ok, phones = pcall(manager, param)
        this = (ok and phones or nil)
    end
    local fake = faked(method, result, this ~= nil and present(method, param, this, hook:getClassName()))
    if fake == nil then
        return false
    end
    if fake == NONE then
        param:setResult(nil)
        return true, tostring(result), 'null'
    end
    param:setResult(fake)
    return true, tostring(result), tostring(fake)
end

-- A service state or a subscription the app gets from Android keeps the real operator in its fields, which its parcel
-- (writeToParcel), equals and hashCode give, also of a copy, while the getters give the fakes. Android makes each one
-- the app gets by its creator (createFromParcel), of which the hook gives it the fakes of the getters, so they agree.
function created(hook, param)
    local result = param:getResult()
    if result == nil then
        return false
    end
    local sdk = luajava.bindClass('android.os.Build$VERSION').SDK_INT
    if hook:getClassName() == 'android.telephony.ServiceState' then
        return servicestate(param, result, sdk)
    end
    -- The fields after the country differ more by version: where they do not read so, the first ones are faked still
    local class = 'android.telephony.SubscriptionInfo'
    local ok, made, old, new = pcall(remade, param, result, class, layout(sdk, true))
    if not ok or made == nil then
        made, old, new = remade(param, result, class, layout(sdk, false))
    end
    if made == nil then
        return false
    end
    param:setResult(made)
    return true, old, new
end

-- The names and the code of the operator of a service state, by its public setter. Android 9 to 10 have them for
-- the voice and for the data network, which the setter sets alike, like Android itself sets them (ServiceStateTracker),
-- and the getters give those of voice. Android 10 and later also have the names as the network gave them (the raw
-- names), which only hidden methods set, so the state is made again from its parcel with those faked like the names;
-- Android gives them also where it removes the names from the state of an app without location.
-- shortcut: the network registrations with their cells stay real in the parcel and the fields, and so do names of
-- data on Android 9 to 10 where voice has none, which Android does not set apart; upgrade when apps are seen reading
-- them so.
function servicestate(param, state, sdk)
    local methods = { 'getOperatorAlphaLong', 'getOperatorAlphaShort', 'getOperatorNumeric' }
    local real = param:unhooked(function()
        return { state:getOperatorAlphaLong(), state:getOperatorAlphaShort(), state:getOperatorNumeric() }
    end)
    local fakes, old, new = {}, {}, {}
    local changed = false
    for index, method in ipairs(methods) do
        fakes[index] = faked(method, real[index]) or real[index]
        changed = changed or fakes[index] ~= real[index]
        old[index] = tostring(real[index])
        new[index] = tostring(fakes[index])
    end
    if changed then
        state:setOperatorName(fakes[1], fakes[2], fakes[3])
    end
    -- A state of which the fields do not read so, like of a ROM which writes other fields, keeps the setter's names
    local ok, made, raw, fakeraw = false, nil, nil, nil
    for _, numbers in ipairs(sdk >= 37 and { 4 } or sdk == 36 and { 10, 4 } or sdk >= 29 and { 10 } or {}) do
        if not ok or made == nil then
            ok, made, raw, fakeraw = pcall(remade, param, state, 'android.telephony.ServiceState', statelayout(sdk, numbers))
        end
    end
    if ok and made ~= nil then
        param:setResult(made)
        old[4], new[4] = raw, fakeraw
    elseif not changed then
        return false
    end
    return true, table.concat(old, ' '), table.concat(new, ' ')
end

-- The fields of a service state which Android 10 to 17 write up to its raw names, in this order: the getter of each
-- field which has one, how it is written, and the fake of a field without a getter; Android 10 writes the names of
-- voice, which the getters give, and those of data, which the setter set alike. The numbers before the network
-- registrations are 10, and 4 without the ones of CDMA, which Android 17 does not have anymore: a release of Android 16
-- removed them, so a state of Android 16 is read both ways
function statelayout(sdk, numbers)
    local fields = {
        { nil, 'int' }, -- the state of voice
        { nil, 'int' }, -- the state of data
        { 'getOperatorAlphaLong', 'string' },
        { 'getOperatorAlphaShort', 'string' },
        { 'getOperatorNumeric', 'string' },
    }
    if sdk == 29 then
        for _ = 1, 3 do
            fields[#fields + 1] = { nil, 'string' } -- the names of data
        end
    end
    for _ = 1, numbers do
        fields[#fields + 1] = { nil, 'int' } -- the selection, the CDMA fields, emergency only and the boost
    end
    local raw = function(name)
        return faked('getOperatorAlphaLong', name)
    end
    for _, field in ipairs({
        { nil, 'list' }, -- the network registrations
        { nil, 'int' }, -- the channel
        { nil, 'ints' }, -- the bandwidths of the cells
        { nil, 'int' }, -- the frequency range of 5G
        { nil, 'string', raw },
        { nil, 'string', raw },
    }) do
        fields[#fields + 1] = field
    end
    return fields
end

-- The fields of a subscription which Android 9 to 17 write first, in this order: the getter of each field which has
-- one, how it is written, and the fake of a field without a getter; the codes are numbers up to Android 9. With tail
-- also those up to the access rules, which Android 10 and later write: the carrier, and the home networks, the access
-- rules of the SIM and, from Android 11, of the carrier, and the group owner, which name the carrier too and are none
-- like operator_tostring prints them (an empty array, of which the count is written)
function layout(sdk, tail)
    local code = (sdk < 29 and 'int' or 'string')
    local fields = {
        { nil, 'int' }, -- the id
        { nil, 'string' }, -- the ICCID
        { nil, 'int' }, -- the slot
        { 'getDisplayName', 'text' },
        { 'getCarrierName', 'text' },
        { nil, 'int' }, -- the name source
        { nil, 'int' }, -- the icon tint
        { nil, 'string' }, -- the number
        { nil, 'int' }, -- the data roaming
        { sdk < 29 and 'getMcc' or 'getMccString', code },
        { sdk < 29 and 'getMnc' or 'getMncString', code },
        { 'getCountryIso', 'string' },
    }
    if not tail or sdk < 29 then
        return fields
    end
    local none = function(count)
        if count > 0 then
            return 0
        end
    end
    local empty = function(text)
        if text ~= nil and text ~= '' then
            return ''
        end
    end
    -- False for a field which the version does not write
    local after = {
        sdk < 33 and { nil, 'icon' }, -- Android 13 and later load the icon when it is used
        { nil, 'int' }, -- whether it is embedded
        { nil, 'rules', none }, -- the access rules of the SIM
        { nil, 'string' }, -- the card string
        { nil, 'int' }, -- the card id
        sdk >= 33 and { nil, 'int' }, -- the port
        { nil, 'int' }, -- whether it is opportunistic
        { nil, sdk < 34 and 'string' or 'utf8' }, -- the group UUID
        { nil, 'int' }, -- whether the group is disabled
        { 'getCarrierId', 'int' },
        { nil, 'int' }, -- the profile class
        { nil, 'int' }, -- the type
        { nil, 'strings', none }, -- the equivalent home networks
        { nil, 'strings', none }, -- the home networks
        { nil, 'string', empty }, -- the group owner
        sdk >= 30 and { nil, 'rules', none }, -- the access rules of the carrier
    }
    for _, field in ipairs(after) do
        if field then
            fields[#fields + 1] = field
        end
    end
    return fields
end

-- An object made again by its creator from its own parcel, of which the fields of the layout have the fakes of the
-- getters, like telephony_createfromparcel makes a subscription with its ICCID and number, and the old and the new
-- values; nil when they stay, when the fields read back other values than the getters give, like of a ROM which writes
-- other fields first, or when it does not read back whole
function remade(param, object, class, fields)
    local parcel = luajava.bindClass('android.os.Parcel')
    local real = parcel:obtain()
    local fake = parcel:obtain()
    local ok, made, old, new = pcall(function()
        param:unhooked(function()
            object:writeToParcel(real, 0)
        end)
        real:setDataPosition(0)
        local old, new = {}, {}
        for _, field in ipairs(fields) do
            field.start = real:dataPosition()
            field.value = param:unhooked(function()
                return read(real, field[2])
            end)
            if field.value == false then
                return nil
            end
            field.size = real:dataPosition() - field.start
            local method = field[1]
            if method ~= nil then
                local value = param:unhooked(function()
                    return object[method](object)
                end)
                if type(value) == 'userdata' then
                    value = value:toString()
                end
                if value ~= field.value then
                    return nil
                end
                if not (value == 0 and nocode(method, param, object)) then
                    field.fake = faked(method, value, present(method, param, object, class))
                end
            elseif field[3] ~= nil then
                field.fake = field[3](field.value)
            end
            if field.fake ~= nil then
                old[#old + 1] = tostring(field.value)
                new[#new + 1] = tostring(field.fake)
            end
        end
        local rest = real:dataPosition()
        if #new == 0 then
            return nil
        end

        local text = luajava.bindClass('android.text.TextUtils')
        for _, field in ipairs(fields) do
            if field.fake == nil then
                fake:appendFrom(real, field.start, field.size)
            elseif field[2] == 'string' then
                fake:writeString(field.fake)
            elseif field[2] == 'text' then
                text:writeToParcel(field.fake, fake, 0)
            else
                fake:writeInt(field.fake) -- a number, or the count of an empty array
            end
        end
        fake:appendFrom(real, rest, real:dataSize() - rest)
        fake:setDataPosition(0)
        local made = param:unhooked(function()
            return luajava.bindClass(class).CREATOR:createFromParcel(fake)
        end)
        if fake:dataPosition() ~= fake:dataSize() then
            return nil
        end
        return made, table.concat(old, ' '), table.concat(new, ' ')
    end)
    real:recycle()
    fake:recycle()
    -- The app gets the object of Android, the error goes to the log of the hook
    if not ok then
        error(made, 0)
    end
    return made, old, new
end

-- A field read from a parcel as it is written: its value, of an array or a list its count, nil for a field which has
-- no value to compare or fake, and false for a count which does not fit in the parcel, like of a ROM which writes other
-- fields, of which reading on would loop for long
function read(parcel, kind)
    if kind == 'int' then
        return parcel:readInt()
    elseif kind == 'string' then
        return parcel:readString()
    elseif kind == 'text' then
        local text = luajava.bindClass('android.text.TextUtils').CHAR_SEQUENCE_CREATOR:createFromParcel(parcel)
        if type(text) == 'userdata' then
            text = text:toString() -- CharSequence
        end
        return text
    elseif kind == 'icon' then
        parcel:readParcelable(nil) -- the bitmap with the name of its class, or none
        return nil
    elseif kind == 'ints' then
        parcel:createIntArray()
        return nil
    end
    local count = parcel:readInt()
    if count > parcel:dataAvail() then
        return false
    end
    if kind == 'utf8' then
        -- Of which the reader (readString8) is hidden: the bytes and a zero after its length, padded to 4 bytes
        if count >= 0 then
            parcel:setDataPosition(parcel:dataPosition() + math.floor((count + 4) / 4) * 4)
        end
        return nil
    end
    for _ = 1, count do
        if kind == 'strings' then
            parcel:readString()
        elseif kind == 'list' then
            parcel:readValue(nil)
        elseif parcel:readInt() ~= 0 then -- an UiccAccessRule: the hash of a certificate, a package and an access type
            parcel:createByteArray()
            parcel:readString()
            parcel:readLong()
        end
    end
    return count
end
