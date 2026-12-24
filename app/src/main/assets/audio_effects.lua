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

-- The audio effects of the device, which every app can list (AudioEffect.queryEffects): the ones of makers, like of
-- Qualcomm, Dolby or Samsung, name the maker of the device or its chip. Those of a kind Android has a class for, like
-- the echo canceler, become the one of AOSP, since apps look for the kind; the others, which only the apps of the
-- maker know, are left out. The effects of AOSP stay, NXP made some of them.
-- The id of the effect itself becomes the one of AOSP too, which a device can lack; Android creates effects by their
-- kind, the ids are for a hidden constructor.
local MAKER = 'The Android Open Source Project'
local OWN = { [MAKER] = true, ['NXP Software Ltd.'] = true }
local KINDS = {
    ['7b491460-8d4d-11e0-bd61-0002a5d5c51b'] = { 'Acoustic Echo Canceler', 'bb392ec0-8d4d-11e0-a896-0002a5d5c51b' },
    ['0a8abfe0-654c-11e0-ba26-0002a5d5c51b'] = { 'Automatic Gain Control', 'aa8130e0-66fc-11e0-bad0-0002a5d5c51b' },
    ['58b4b260-8e06-11e0-aa8e-0002a5d5c51b'] = { 'Noise Suppression', 'c06c8400-8e06-11e0-9cb6-0002a5d5c51b' },
    ['0634f220-ddd4-11db-a0fc-0002a5d5c51b'] = { 'Dynamic Bass Boost', '8631f300-72e2-11df-b57e-0002a5d5c51b' },
    ['37cc2c00-dddd-11db-8577-0002a5d5c51b'] = { 'Virtualizer', '1d4033c0-8557-11df-9f2d-0002a5d5c51b' },
    ['0bed4300-ddd6-11db-8f34-0002a5d5c51b'] = { 'Equalizer', 'ce772f20-847d-11df-bb17-0002a5d5c51b' },
    ['c2e5d5f0-94bd-4763-9cac-4e234d06839e'] = { 'Insert Environmental Reverb', 'c7a511a0-a3bb-11df-860e-0002a5d5c51b' },
    ['47382d60-ddd8-11db-bf3a-0002a5d5c51b'] = { 'Insert Preset Reverb', '172cdf00-a3bc-11df-a72f-0002a5d5c51b' },
    ['e46b26a0-dddd-11db-8afd-0002a5d5c51b'] = { 'Visualizer', 'd069d9e0-8329-11df-9168-0002a5d5c51b' },
    ['fe3199be-aed0-413f-87bb-11260eb63cf1'] = { 'Loudness Enhancer', 'fa415329-2034-4bea-b5dc-5b381c8d1e2c' },
    ['7261676f-6d75-7369-6364-28e2fd3ac39e'] = { 'Dynamics Processing', 'e0e6539b-1781-7261-676f-6d7573696340' },
    ['1411e6d6-aecd-4021-a1cf-a6aceb0d71e5'] = { 'Haptic Generator', '97c4acd1-8b82-4f2f-832e-c2fe5d7a9931' },
}

-- Gives the descriptor of a maker the values of AOSP in place, a copy for the app; whether it changed, and whether
-- it stays in a list
function generic(effect)
    if effect.implementor == nil or OWN[effect.implementor] then
        return false, true
    end
    local kind = KINDS[string.lower(effect.type:toString())]
    effect.implementor = MAKER
    if kind == nil then
        effect.name = 'unknown'
        return true, false
    end
    effect.name = kind[1]
    effect.uuid = luajava.bindClass('java.util.UUID'):fromString(kind[2])
    return true, true
end

function after(hook, param)
    local result = param:getResult()
    if result == nil then
        return false
    end
    if hook:getMethodName() == 'getDescriptor' then
        return (generic(result))
    end

    local kept, seen = {}, {}
    local changed = false
    -- First the ones of AOSP, so a maker's one of the same kind does not repeat them
    for index = 1, result.length do
        if OWN[result[index].implementor] then
            seen[string.lower(result[index].uuid:toString())] = true
        end
    end
    for index = 1, result.length do
        local effect = result[index]
        local faked, stays = generic(effect)
        local id = string.lower(effect.uuid:toString())
        if faked and (not stays or seen[id]) then
            changed = true
        else
            if faked then
                changed = true
                seen[id] = true
            end
            kept[#kept + 1] = effect
        end
    end
    if not changed then
        return false
    end
    local fake = luajava.bindClass('java.lang.reflect.Array'):newInstance(
            luajava.bindClass('android.media.audiofx.AudioEffect$Descriptor'), #kept)
    for index = 1, #kept do
        fake[index] = kept[index]
    end
    param:setResult(fake)
    return true
end
