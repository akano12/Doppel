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

-- TelephonyManager.sendVisualVoicemailSms(ForSubscriber): only the active visual voicemail app may send, which the phone
-- process checks before it sends (PhoneInterfaceManager.enforceVisualVoicemailPackage): the default dialer, or an app
-- with a VisualVoicemailService which requires BIND_VISUAL_VOICEMAIL_SERVICE (RemoteVvmTaskManager.getRemotePackage).
-- The call of any other app goes on, to get the SecurityException of Android, which a skipped call would not; the call
-- of an app which could be the active one is skipped. When the check fails, the call is skipped.
local SERVICE = 'android.telephony.VisualVoicemailService'
local PERMISSION = 'android.permission.BIND_VISUAL_VOICEMAIL_SERVICE'

function voicemailapp(param)
    local context = param:getApplicationContext()
    local own = context:getPackageName()
    return param:unhooked(function()
        if context:getSystemService('telecom'):getDefaultDialerPackage() == own then
            return true
        end
        local intent = luajava.newInstance('android.content.Intent', SERVICE)
        intent:setPackage(own)
        local services = context:getPackageManager():queryIntentServices(intent, 0)
        for index = 0, services:size() - 1 do
            local info = services:get(index).serviceInfo
            if info ~= nil and info.permission == PERMISSION then
                return true
            end
        end
        return false
    end)
end

function before(hook, param)
    local ok, candidate = pcall(voicemailapp, param)
    if ok and not candidate then
        return false
    end
    param:setResult(nil)
    return true
end
