/*
    This file is part of Doppel.

    Doppel is free software: you can redistribute it and/or modify
    it under the terms of the GNU General Public License as published by
    the Free Software Foundation, either version 3 of the License, or
    (at your option) any later version.

    Doppel is distributed in the hope that it will be useful,
    but WITHOUT ANY WARRANTY; without even the implied warranty of
    MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
    GNU General Public License for more details.

    You should have received a copy of the GNU General Public License
    along with Doppel.  If not, see <http://www.gnu.org/licenses/>.

    Copyright 2026 akano12
 */

package eu.faircode.xlua;

import org.junit.Test;
import org.luaj.vm2.Globals;
import org.luaj.vm2.Varargs;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

// The scripts of what names the maker of the device or its chip: audio effects, the security state and the keys of the
// camera; Android classes are Lua stand-ins
public class VendorScriptsTest {
    private static final String STUBS = Scripts.ARRAYOF + "\n" + String.join("\n",
            "luajava = { bindClass = function(name)",
            "  if name == 'java.lang.reflect.Array' then return { newInstance = function(self, class, size) return { length = size } end " +
                    "} end",
            "  if name == 'java.util.UUID' then return { fromString = function(self, text) return idof(text) end } end",
            "  return { TYPE = name } end }",
            "function idof(text) return { toString = function(self) return text end } end",
            "function hookof(method, class) return { getMethodName = function(self) return method end,",
            "  getClassName = function(self) return class end } end",
            "function paramof(result, argument)",
            "  return { result = result, getResult = function(self) return self.result end, getException = function(self) return nil end,",
            "    setResult = function(self, value) self.result = value end, getArgument = function(self, index) return argument end,",
            "    isInstance = function(self, value, class) return class == '[I' end,",
            "    isPackageVisible = function(self, name) return name ~= 'com.chrome.beta' end }",
            "end",
            "function bundleof(values)",
            "  local get = function(self, key) return values[key] end",
            "  local put = function(self, key, value) values[key] = value end",
            "  return { getString = get, getStringArray = get, putString = put, putStringArray = put,",
            "    keySet = function(self) local keys, at = {}, 0 for key, _ in pairs(values) do keys[#keys + 1] = key end",
            "      return { iterator = function(self) return { hasNext = function(self) return at < #keys end,",
            "        next = function(self) at = at + 1 return keys[at] end } end } end }",
            "end");

    private static final String EFFECTS = String.join("\n",
            "function effectof(implementor, name, type, uuid)",
            "  return { implementor = implementor, name = name, type = idof(type), uuid = idof(uuid) } end",
            "AEC, EQ = '7b491460-8d4d-11e0-bd61-0002a5d5c51b', '0BED4300-ddd6-11db-8f34-0002a5d5c51b'",
            "function texts(effects)",
            "  local names = {}",
            "  for index = 1, effects.length do local effect = effects[index]",
            "    names[index] = effect.name .. '/' .. effect.implementor .. '/' .. string.sub(effect.uuid:toString(), 1, 8) end",
            "  return table.concat(names, ' ')",
            "end");

    // An effect of a maker of a kind Android knows becomes the one of AOSP, once; other kinds are left out
    @Test
    public void effectsOfMakersAreHidden() throws Exception {
        Globals globals = Scripts.load("audio_effects", STUBS + "\n" + EFFECTS);
        Varargs result = Scripts.run(globals, String.join("\n",
                "local param = paramof(arrayof(effectof('NXP Software Ltd.', 'Equalizer', EQ, 'ce772f20-847d-11df-bb17-0002a5d5c51b'),",
                "  effectof('Qualcomm Fluence', 'QC AEC', AEC, '0f8d0d2a'), effectof('Qualcomm', 'QC EQ', EQ, 'a0dac280'),",
                "  effectof('Dolby Laboratories', 'DAX', '46d279d9', '9d4921da')))",
                "return after(hookof('queryEffects'), param), texts(param.result)"));
        assertTrue(result.arg(1).toboolean());
        assertEquals("Equalizer/NXP Software Ltd./ce772f20 Acoustic Echo Canceler/The Android Open Source Project/bb392ec0",
                result.arg(2).tojstring());
        // The effects of AOSP stay, and so does no list
        assertFalse(Scripts.run(globals, "return after(hookof('queryEffects'), paramof(arrayof(" +
                "effectof('The Android Open Source Project', 'Downmix', '381e49cc', '93f04452'))))").arg1().toboolean());
        assertFalse(Scripts.run(globals, "return after(hookof('queryEffects'), paramof(nil))").arg1().toboolean());
    }

    // The effect the app made, also of a kind Android does not know
    @Test
    public void ownEffectNamesNoMaker() throws Exception {
        Globals globals = Scripts.load("audio_effects", STUBS + "\n" + EFFECTS);
        Varargs result = Scripts.run(globals, String.join("\n",
                "local known, other = effectof('Samsung', 'SEC EQ', EQ, 'a0dac280'), effectof('Samsung', 'SoundAlive', 'cf65eb39', " +
                        "'9b2e2e1e')",
                "local a = after(hookof('getDescriptor'), paramof(known))",
                "local b = after(hookof('getDescriptor'), paramof(other))",
                "return a, texts(arrayof(known)), b, other.implementor .. '/' .. other.name"));
        assertTrue(result.arg(1).toboolean());
        assertEquals("Equalizer/The Android Open Source Project/ce772f20", result.arg(2).tojstring());
        assertTrue(result.arg(3).toboolean());
        assertEquals("The Android Open Source Project/unknown", result.arg(4).tojstring());
    }

    // The security state has no patches and the fake kernel, other parts keep their versions
    @Test
    public void securityStateIsNotSet() throws Exception {
        Globals globals = Scripts.load("uname", STUBS);
        Varargs result = Scripts.run(globals, String.join("\n",
                "local values = { system_spl = '2026-11-05', vendor_spl = '2026-10-05', kernel_version = '6.6.50',",
                "  system_supplemental_security_patches = arrayof('CVE-2026-1'), vendor_supplemental_security_patches = arrayof(),",
                "  ['com.android.webview'] = '143.0' }",
                "local hook, param = hookof('getGlobalSecurityState', 'android.os.SecurityStateManager'), paramof(bundleof(values))",
                "local changed, again = after(hook, param), after(hook, param)",
                "return changed, again, values.system_spl, values.vendor_spl, values.kernel_version,",
                "  values.system_supplemental_security_patches.length, values['com.android.webview'],",
                "  string.match(kernelrelease('6.6.50-android15-8-g8adecb593e9b'), '^[%d.]+')"));
        assertTrue(result.arg(1).toboolean());
        assertFalse(result.arg(2).toboolean());
        assertEquals("", result.arg(3).tojstring());
        assertEquals("", result.arg(4).tojstring());
        assertEquals(result.arg(8).tojstring(), result.arg(5).tojstring());
        assertEquals(0, result.arg(6).toint());
        assertEquals("143.0", result.arg(7).tojstring());
    }

    // The version of a hidden app which can be the WebView is empty, like of one which is not installed
    @Test
    public void securityStateHidesApps() throws Exception {
        Globals globals = Scripts.load("security_state", STUBS);
        Varargs result = Scripts.run(globals, String.join("\n",
                "local values = { system_spl = '2026-11-05', ['com.chrome.beta'] = '144.0', ['com.chrome.dev'] = '',",
                "  ['com.android.webview'] = '143.0' }",
                "local param = paramof(bundleof(values))",
                "return after(nil, param), after(nil, param), values['com.chrome.beta'], values['com.android.webview'], " +
                        "values.system_spl"));
        assertTrue(result.arg(1).toboolean());
        assertFalse(result.arg(2).toboolean());
        assertEquals("", result.arg(3).tojstring());
        assertEquals("143.0", result.arg(4).tojstring());
        assertEquals("2026-11-05", result.arg(5).tojstring());
    }

    // A key of a maker has no value, and the hidden lists of keys lack the tags of makers
    @Test
    public void cameraKeysOfMakersAreHidden() throws Exception {
        Globals globals = Scripts.load("camera_characteristics", STUBS + "\n" +
                "function get(name, result) local param = paramof(result, { getName = function(self) return name end })\n" +
                "  return after(hookof('get'), param), param.result end");
        Varargs result = Scripts.run(globals, "return get('org.codeaurora.qcamera3.sensor_meta_data.sensor_mode_fps', 30)");
        assertTrue(result.arg(1).toboolean());
        assertTrue(result.arg(2).isnil());
        result = Scripts.run(globals, "return get('android.sensor.orientation', 90)");
        assertFalse(result.arg(1).toboolean());
        assertEquals(90, result.arg(2).toint());
        for (String list : new String[]{"Characteristics", "Request", "Result", "Session", "PhysicalCameraRequest"}) {
            result = Scripts.run(globals, "local changed, tags = get('android.request.available" + list + "Keys', " +
                    "arrayof(65536, -2147483648, 1376257, -2146500607)) return changed, tags.length, tags[1]");
            assertTrue(list, result.arg(1).toboolean());
            assertEquals(list, 1, result.arg(2).toint());
            assertEquals(list, 65536, result.arg(3).toint());
        }
    }
}
