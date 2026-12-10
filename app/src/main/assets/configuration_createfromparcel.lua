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

-- The mobile country and network code of the configuration of the app (Configuration.mcc and mnc), which apps read
-- and select resources by, like of a country or operator: those of the operator chosen in Mobile operator of Fake
-- values, else of the test network, MCC 001 and MNC 01, like the getters of test_network give them. Without a SIM they
-- are 0, which stays, like test_network leaves the codes empty then. Android writes an MNC of 00 as MNC_ZERO, since 0
-- is no MNC.

local MNC_ZERO = 0xffff

-- The operator of the setting sim.operator (Fake values, Mobile operator), MCC,MNC,country,id,name (see Operators): a
-- table of those, the carrier id a number, nil without one, or for a value which is not so
function chosen(param)
    local value = param:getSetting('sim.operator')
    if value == nil then
        return nil
    end
    local mcc, mnc, country, carrier, name = string.match(value, '^(%d%d%d),(%d%d%d?),(%l%l),(%-?%d+),(.+)$')
    if mcc == nil or string.match(name, '^%s*$') ~= nil then
        return nil
    end
    return { mcc = mcc, mnc = mnc, country = country, carrier = tonumber(carrier), name = name }
end

function after(hook, param)
    local configuration = param:getResult()
    if configuration == nil or (configuration.mcc == 0 and configuration.mnc == 0) then
        return false
    end
    local operator = chosen(param)
    local mcc = operator == nil and 1 or tonumber(operator.mcc)
    local mnc = operator == nil and 1 or tonumber(operator.mnc)
    if mnc == 0 then
        mnc = MNC_ZERO
    end
    if configuration.mcc == mcc and configuration.mnc == mnc then
        return false
    end
    local old = configuration.mcc .. ' ' .. configuration.mnc
    configuration.mcc = mcc
    configuration.mnc = mnc
    return true, old, mcc .. ' ' .. mnc
end
