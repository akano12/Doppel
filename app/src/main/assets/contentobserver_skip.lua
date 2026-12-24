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

-- A change observer tells an app the moment its uri changes, like when a call ends up in the call log, which tells when
-- the user calls, even when the queries of the app find no rows. A restricted provider answers with none (see
-- contentresolver_query) that never change, so its observers are never registered: Android never calls them, and
-- unregistering them later does nothing, like for an observer that was never registered. The authorities per variant
-- are the ones whose queries the group restricts; an observer of all content (content:// without an authority), which
-- Android allows to apps targeting below Android 8, would see them too and is not registered either.
-- Of the settings only the text of the next alarm is one (next_alarm), which Android writes when an alarm rings.
-- shortcut: an observer of all settings of the system with its descendants still hears of the alarm, among the other
-- settings, which apps watch for good reason; upgrade when apps are seen telling the alarm by it
-- shortcut: a job with a trigger of such a uri (JobInfo.TriggerContentUri) still runs when it changes, upgrade when apps
-- watch restricted providers by jobs

-- The authorities per variant, like restricted of contentresolver_query: of contacts not the status of the provider and
-- the directories, of calendars not the properties (time zones, see Read.Timezone); their root uri is restricted, as an
-- observer of it with its descendants sees all changes
local AUTHORITIES = {
    blockednumber = { ['com.android.blockednumber'] = true },
    calendars = { ['com.android.calendar'] = 'properties' },
    call_log = { call_log = true, call_log_shadow = true, call_composer_locations = true },
    contacts = { ['com.android.contacts'] = 'contacts', icc = true, ['com.android.simphonebook'] = true,
                 contacts = true },
    mmssms = { mms = true, sms = true, ['mms-sms'] = true, cellbroadcasts = true,
               ['com.google.android.apps.messaging.shared.datamodel.BugleContentProvider'] = true },
    voicemail = { ['com.android.voicemail'] = true },
    next_alarm = { settings = 'next_alarm' },
}
local CONTACTS_KEPT = { provider_status = true, directories = true, directories_enterprise = true }

function before(hook, param)
    local uri = param:getArgument(0)
    if uri == nil or param:getArgument(2) == nil then
        return false -- Android throws for the missing uri or observer
    end
    local authority = uri:getAuthority()
    if authority ~= nil then
        -- Without the user in front, like 0@call_log
        authority = string.gsub(authority, '^.*@', '')
        local rule = (AUTHORITIES[string.match(hook:getName(), '/(.*)$')] or {})[authority]
        if rule == nil then
            return false
        end
        local segments = uri:getPathSegments()
        local first = (segments:size() > 0 and segments:get(0) or nil)
        if (rule == 'contacts' and CONTACTS_KEPT[first]) or (rule == 'properties' and first == 'properties') then
            return false
        end
        if rule == 'next_alarm' and not (segments:size() == 2 and first == 'system' and
                segments:get(1) == 'next_alarm_formatted') then
            return false
        end
    elseif uri:getScheme() ~= 'content' or string.match(hook:getName(), '/next_alarm$') then
        return false
    end
    param:setResult(nil)
    return true
end
