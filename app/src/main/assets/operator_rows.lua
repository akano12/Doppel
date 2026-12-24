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

-- The operator in the rows of content providers of the phone, which apps read without a permission: the state of the
-- service (Telephony.ServiceStateTable, content://service-state), of Android 9 and later, the carrier of a SIM
-- (Telephony.CarrierId.getUriForSubscriptionId, content://carrier_id) and the keys of the carrier which encrypt the IMSI
-- (content://carrier_information/carrier), and of the SIM cards (content://telephony/siminfo), which later versions
-- keep to the phone. The columns get the values the getters give, of the test network or of the operator chosen in Fake
-- values (see test_network); a name or a code which is empty or null stays, like without service.
-- shortcut: a selection on these columns, which only the providers of the keys and the SIM cards take, sees the real
-- values, so an app could confirm a guess; remove such a selection when apps are seen doing so.

-- The columns with the operator by the authority of the provider, with the kind of value each has (see valueof)
local COLUMNS = {
    ['service-state'] = {
        voice_operator_alpha_long = 'name', voice_operator_alpha_short = 'name', voice_operator_numeric = 'numeric',
        data_operator_alpha_long = 'name', data_operator_alpha_short = 'name', data_operator_numeric = 'numeric',
        operator_alpha_long_raw = 'name', operator_alpha_short_raw = 'name',
    },
    carrier_id = { carrier_id = 'id', carrier_name = 'carriername' },
    carrier_information = { mcc = 'mcc', mnc = 'mnc', carrier_id = 'id' },
    telephony = {
        display_name = 'name', carrier_name = 'name', mcc = 'mccnumber', mnc = 'mncnumber', mcc_string = 'mcc',
        mnc_string = 'mnc', iso_country_code = 'country', carrier_id = 'id', ehplmns = 'none', hplmns = 'none',
    },
}

-- The authority of a uri without the user, like 0@com.android.contacts, which apps can add for their own user
function authorityof(uri)
    local authority = uri:getAuthority()
    if authority == nil then
        return nil
    end
    return (string.gsub(authority, '^.*@', ''))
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

-- The fake of a kind of column: of the operator chosen, else of the test network, like the getters (see test_network),
-- nil for the name of a carrier Android does not know
function valueof(operator, kind)
    if kind == 'none' then
        return ''
    elseif operator == nil then
        return ({ name = 'unknown', numeric = '00101', id = 1911, carriername = 'Test Network, Used by GSM test equipment',
                  mcc = '001', mnc = '01', mccnumber = 1, mncnumber = 1, country = '' })[kind]
    elseif kind == 'numeric' then
        return operator.mcc .. operator.mnc
    elseif kind == 'id' then
        return operator.carrier
    elseif kind == 'mccnumber' then
        return tonumber(operator.mcc)
    elseif kind == 'mncnumber' then
        return tonumber(operator.mnc)
    end
    return operator[kind]
end

-- Puts the rows of the fake cursor in the result of a query, and returns the result then: the wrapper of ContentResolver
-- and ContentProviderClient (CursorWrapperInner) stays, with the fake cursor in it, so the result is of the class of
-- Android. It is a copy of replace in settingssecure_getstring, whose comment tells why and the shortcut, since a script
-- cannot call the functions of another.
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

-- The value of a column of the row of a cursor with its own type, for a copy of the row
function cell(cursor, index)
    local type = cursor:getType(index)
    if type == 1 then
        return luajava.newInstance('java.lang.Long', cursor:getLong(index))
    elseif type == 2 then
        return luajava.newInstance('java.lang.Double', cursor:getDouble(index))
    elseif type == 4 then
        return cursor:getBlob(index)
    elseif type == 3 then
        return cursor:getString(index)
    end
    return nil
end

function after(hook, param)
    local uri = param:getArgument(0)
    local cursor = param:getResult()
    if uri == nil or cursor == nil then
        return false
    end
    local columns = COLUMNS[authorityof(uri)]
    if columns == nil then
        return false
    end

    local names = cursor:getColumnNames()
    local operator = chosen(param)
    local fake = luajava.newInstance('android.database.MatrixCursor', names)
    local changed = false
    while cursor:moveToNext() do
        local row = fake:newRow()
        for index = 0, cursor:getColumnCount() - 1 do
            local kind = columns[names[index + 1]]
            local real = (kind ~= nil and cursor:getString(index) or nil)
            -- The carrier of a SIM is faked also when Android does not know it, like the getters do
            if kind == 'carriername' or (real ~= nil and real ~= '') then
                local value = valueof(operator, kind)
                changed = changed or tostring(real) ~= tostring(value)
                if type(value) == 'number' then
                    value = luajava.newInstance('java.lang.Long', value)
                end
                row:add(value)
            else
                row:add(cell(cursor, index))
            end
        end
    end
    if not changed then
        fake:close()
        cursor:moveToPosition(-1)
        return false
    end
    replace(param, cursor, fake)
    return true
end
