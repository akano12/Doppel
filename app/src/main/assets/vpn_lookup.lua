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

-- Hide that a VPN is in use from the methods which look a network up by its interface or its type, which answer for a
-- VPN only while there is one: the traffic of an interface like tun0 (TrafficStats), an address with an interface as
-- its scope like fe80::1%tun0, which only resolves with such an interface (InetAddress.getByName), the option which
-- binds a socket to an interface, and the network and link properties of the type VPN, which ConnectivityManager gets
-- from its hidden service.

local TYPE_VPN = 17

-- The argument with the interface or the address, zero based like in the engine
local INTERFACE = { android_getaddrinfo = 0, getRxBytes = 0, getTxBytes = 0, getRxPackets = 0, getTxPackets = 0,
                    getIfaceStats = 0, setsockoptIfreq = 3 }

-- Addresses with a scope only, so the script does not run for the names the app resolves; the names of the interfaces
-- are few enough for the script to tell apart
function filter(hook)
    if hook:getMethodName() == 'android_getaddrinfo' then
        return { '*%*' }
    end
    return nil
end

-- Whether a network interface is of a VPN, like vpn, which a test compares
function isvpninterface(name)
    -- tunl0 is the tunnel of the kernel for IP in IP, which every device has, VPN or not
    if type(name) ~= 'string' or string.sub(name, 1, 4) == 'tunl' then
        return false
    end
    for _, prefix in ipairs({ 'tun', 'ppp', 'tap', 'ipsec', 'wg', 'utun', 'l2tp', 'pptp', 'vpn' }) do
        if string.sub(name, 1, string.len(prefix)) == prefix then
            return true
        end
    end
    return false
end

function before(hook, param)
    local method = hook:getMethodName()
    local index = INTERFACE[method]
    if index == nil then
        -- getNetworkForType and getLinkPropertiesForType: nothing, like for a type without a network
        if param:getArgument(0) ~= TYPE_VPN then
            return false
        end
        param:setResult(nil)
        return true
    end
    local value = param:getArgument(index)
    if type(value) ~= 'string' then
        return false
    end
    -- Android answers itself, for an interface no device has: what it answers for a missing one differs by version and
    -- kernel, no traffic or -1
    local name = value
    if method == 'android_getaddrinfo' then
        name = string.match(value, '%%(.*)$')
    end
    if not isvpninterface(name) then
        return false
    end
    param:setArgument(index, value .. '-none')
    return true
end
