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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.luaj.vm2.Globals;
import org.luaj.vm2.Varargs;

// The texts the system translates (locale_text), with the ones of AOSP in German and English as stand-ins
public class LocaleTextScriptTest {
    private static final String STUBS = String.join("\n",
            "TEXTSOF = { ['de-DE'] = { display_manager_built_in_display_name = 'Integrierter Bildschirm',",
            "    display_manager_hdmi_display_name = 'HDMI-Bildschirm', storage_internal = 'Interner gemeinsamer Speicher',",
            "    storage_sd_card = 'SD-Karte', storage_sd_card_label = 'SD-Karte von %s',",
            "    default_audio_route_name = 'Smartphone', default_audio_route_name_usb = 'USB',",
            "    emergency_calls_only = 'Nur Notrufe', defaultVoiceMailAlphaTag = 'Mailbox',",
            "    screen_lock_app_setting_name = 'Displaysperre verwenden' },",
            "  ['en-US'] = { display_manager_built_in_display_name = 'Built-in Screen',",
            "    display_manager_hdmi_display_name = 'HDMI Screen', storage_internal = 'Internal shared storage',",
            "    storage_sd_card = 'SD card', storage_sd_card_label = '%s SD card',",
            "    default_audio_route_name = 'Phone', default_audio_route_name_usb = 'USB',",
            "    emergency_calls_only = 'Emergency calls only', defaultVoiceMailAlphaTag = 'Voicemail',",
            "    screen_lock_app_setting_name = 'Use screen lock' },",
            "  ['fr-FR'] = { display_manager_built_in_display_name = 'Écran intégré', default_audio_route_name = 'Téléphone' } }",
            // The version of Android, and the languages of the device
            "SDK, real = 34, luajava",
            "luajava = setmetatable({ bindClass = function(name)",
            "  return name == 'android.os.Build$VERSION' and { SDK_INT = SDK } or real.bindClass(name) end }, { __index = real })",
            "device, asked, values = 'de-DE', 0, {}",
            "function devicetags(param) asked = asked + 1 return device end",
            "function textsof(param, tags) return function(name) return TEXTSOF[tags][name] end end",
            "function hookof(class, method)",
            "  return { getClassName = function() return class end, getMethodName = function() return method end }",
            "end",
            "function paramof(result, this)",
            "  return { result = result, getResult = function(self) return self.result end,",
            "    setResult = function(self, value) self.result = value end, getThis = function() return this end,",
            "    getException = function() return nil end, getSetting = function() return nil end,",
            "    getValue = function(self, name) return values[name] end,",
            "    putValue = function(self, name, value) values[name] = value end,",
            "    unhooked = function(self, fn, ...) return fn(...) end }",
            "end",
            // The names of the screens, which are read when the hooks are installed
            "function installed(global)",
            "  return after(hookof('android.hardware.display.DisplayManagerGlobal', '#sInstance'), paramof(global))",
            "end",
            // What a getter which gives the text gives
            "function given(class, method, text, this)",
            "  local param = paramof(text, this)",
            "  return after(hookof(class, method), param) and param.result or 'same'",
            "end");

    private static String run(Globals globals, String lua) {
        return Scripts.run(globals, lua).arg1().tojstring();
    }

    private static Globals load() throws Exception {
        return Scripts.load("locale_text", STUBS);
    }

    @Test
    public void textsAreInTheFakeLanguage() throws Exception {
        Globals globals = load();
        String route = "given('android.media.MediaRoute2Info', 'getName', ";
        assertEquals("Phone", run(globals, "return " + route + "'Smartphone')"));
        assertEquals("Emergency calls only", run(globals,
                "return given('android.telephony.SubscriptionInfo', 'getCarrierName', 'Nur Notrufe')"));
        assertEquals("Voicemail", run(globals, "return given('IPhoneSubInfo', 'getVoiceMailAlphaTag', 'Mailbox')"));
        assertEquals("Use screen lock", run(globals, "return given('IAuthService', 'getSettingName', 'Displaysperre verwenden')"));
        // The languages of the device are asked for once, while the texts are known
        assertEquals("1", run(globals, "return asked"));
        // A text which is the same in both, the fake one and a name the user gave stay
        for (String text : new String[]{"USB", "Phone", "Annas Kopfhörer", ""})
            assertEquals(text, "same", run(globals, "return " + route + "'" + text + "')"));
        // After a change of the languages the texts of the new one are known too
        assertEquals("Phone", run(globals, "device = 'fr-FR' return " + route + "'Téléphone')"));
        // Without the languages of the device the texts stay
        assertEquals("same", run(globals, "device, values = nil, {} return " + route + "'Smartphone')"));
    }

    @Test
    public void namesOfScreens() throws Exception {
        Globals globals = load();
        // Reading the info of a screen reads no texts
        assertEquals("same Integrierter Bildschirm 0", run(globals, "local info = { name = 'Integrierter Bildschirm', type = 1 }\n" +
                "local changed = after(hookof('android.view.DisplayInfo', 'readFromParcel'), paramof(nil, info))\n" +
                "return (changed and 'changed ' or 'same ') .. info.name .. ' ' .. asked"));
        assertEquals("false", run(globals, "return tostring(installed(nil))"));
        String screen = "local info = { name = '%s', type = %d }\n" +
                "local changed = after(hookof('android.view.DisplayInfo', 'readFromParcel'), paramof(nil, info))\n" +
                "return (changed and 'changed ' or 'same ') .. info.name";
        run(globals, "SDK = 33 return ''");
        assertEquals("changed Built-in Screen", run(globals, String.format(screen, "Integrierter Bildschirm", 1)));
        assertEquals("changed HDMI Screen", run(globals, String.format(screen, "HDMI-Bildschirm", 2)));
        // The name of before a change of the languages, by the kind of screen; a display of an app keeps its name
        assertEquals("changed Built-in Screen", run(globals, String.format(screen, "Schermo integrato", 1)));
        assertEquals("same My display", run(globals, String.format(screen, "My display", 5)));
        assertEquals("same Built-in Screen", run(globals, String.format(screen, "Built-in Screen", 1)));
        // From Android 14 a maker can give the screens names
        run(globals, "SDK = 34 return ''");
        assertEquals("changed Built-in Screen", run(globals, String.format(screen, "Integrierter Bildschirm", 1)));
        assertEquals("same Cover", run(globals, String.format(screen, "Cover", 1)));
        // The getter too, and the screens Android read before the hooks were there
        assertEquals("Built-in Screen", run(globals, "return given('android.view.Display', 'getName', 'Integrierter Bildschirm', {})"));
        Varargs cached = Scripts.run(globals,
                "local infos = { [0] = { name = 'Integrierter Bildschirm', type = 1 }, [7] = { name = 'My display', type = 5 } }\n" +
                        "local global = { getDisplayIds = function() return { length = 2, [1] = 0, [2] = 7 } end,\n" +
                        "  getDisplayInfo = function(self, id) return infos[id] end }\n" +
                        "return installed(global), infos[0].name, infos[7].name");
        assertTrue(cached.arg(1).toboolean());
        assertEquals("Built-in Screen", cached.arg(2).tojstring());
        assertEquals("My display", cached.arg(3).tojstring());
    }

    @Test
    public void namesOfStorage() throws Exception {
        Globals globals = load();
        String volume = "local volume = { isEmulated = function() return %b end, getUuid = function() return %s end }\n" +
                "return given('android.os.storage.StorageVolume', 'getDescription', '%s', volume)";
        assertEquals("Internal shared storage", run(globals, String.format(volume, true, "nil", "Interner gemeinsamer Speicher")));
        assertEquals("Internal shared storage", run(globals, String.format(volume, true, "nil", "Memoria condivisa interna")));
        assertEquals("SD card", run(globals, String.format(volume, false, "'1234-ABCD'", "SD-Karte")));
        // The maker of the card stays in the text
        assertEquals("SanDisk SD card", run(globals, String.format(volume, false, "'1234-ABCD'", "SD-Karte von SanDisk")));
        assertEquals("same", run(globals, String.format(volume, false, "'1234-ABCD'", "Urlaub")));
        // The field, which the texts and the parcel of the volume have
        assertEquals("Internal shared storage", run(globals,
                "local kept, field = luajava, { getName = function() return 'mDescription' end, setAccessible = function() end,\n" +
                        "  get = function(self, object) return object.text end, set = function(self, object, value) object.text = value end }\n" +
                        "luajava = { bindClass = function(name) return { SDK_INT = 34, getClass = function() return {} end,\n" +
                        "  getDeclaredFields = function() return { length = 1, [1] = field } end } end }\n" +
                        "local volume = { text = 'Interner gemeinsamer Speicher', isEmulated = function() return true end,\n" +
                        "  getUuid = function() return nil end }\n" +
                        "fakes = function() return { 'en-US' } end\n" +
                        "local changed = after(hookof('android.os.storage.StorageVolume', 'CREATOR:createFromParcel'), paramof(volume))\n" +
                        "luajava = kept\n" +
                        "return changed and volume.text"));
    }

    @Test
    public void networkNameWithoutService() throws Exception {
        Globals globals = load();
        String intent = "local texts = { ['%s'] = '%s' }\n" +
                "local extras = { getString = function(self, key) return texts[key] end,\n" +
                "  putString = function(self, key, value) texts[key] = value end }\n" +
                "local intent = { getAction = function() return '%s' end, getExtras = function() return extras end,\n" +
                "  replaceExtras = function() end }\n" +
                "local changed = after(hookof('android.content.Intent', 'CREATOR:createFromParcel'), paramof(intent))\n" +
                "return (changed and 'changed ' or 'same ') .. texts['%s']";
        String old = "android.provider.Telephony.SPN_STRINGS_UPDATED";
        String now = "android.telephony.action.SERVICE_PROVIDERS_UPDATED", key = "android.telephony.extra.PLMN";
        assertEquals("changed Emergency calls only", run(globals, String.format(intent, "plmn", "Nur Notrufe", old, "plmn")));
        assertEquals("changed Emergency calls only", run(globals, String.format(intent, key, "Nur Notrufe", now, key)));
        assertEquals("same Telekom.de", run(globals, String.format(intent, key, "Telekom.de", now, key)));
        assertEquals("same Nur Notrufe", run(globals, String.format(intent, "plmn", "Nur Notrufe", "com.example.ACTION", "plmn")));
        assertFalse(Scripts.run(globals, "return after(hookof('android.content.Intent', 'CREATOR:createFromParcel'), " +
                "paramof({ getAction = function() return nil end }))").arg1().toboolean());
    }

    // A text with a place for the maker, of both ways Android writes it
    @Test
    public void textsWithALabel() throws Exception {
        Globals globals = load();
        assertEquals("| SD card", run(globals, "local a, b = around('%s SD card') return a .. '|' .. b"));
        assertEquals("SD-Karte von |", run(globals, "local a, b = around('SD-Karte von %1$s') return a .. '|' .. b"));
        assertEquals("nil", run(globals, "return tostring(around(nil))"));
    }
}
