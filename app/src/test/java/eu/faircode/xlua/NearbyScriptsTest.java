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
import org.luaj.vm2.lib.jse.CoerceJavaToLua;

import java.nio.charset.StandardCharsets;
import java.util.UUID;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

// The scripts of what tells of other devices nearby and of the media database: Bluetooth by the classes of audio and
// calls and of the audio service, hidden Bluetooth profiles, groups of Wi-Fi Direct and MediaStore.getVersion; Android
// classes are Lua stand-ins
public class NearbyScriptsTest {
    private static final String STUBS = Scripts.ARRAYOF + "\n" + String.join("\n",
            "TEXT = { toString = function(self) return 'none' end }",
            "luajava = { bindClass = function(name)",
            "  if name == 'android.os.Build' then return { MODEL = 'Pixel 9' } end",
            "  if name == 'android.content.res.Resources' then return { getSystem = function(self) return {",
            "    getIdentifier = function(self, key) return key == 'bluetooth_a2dp_audio_route_name' and 7 or 0 end,",
            "    getString = function(self, id) return 'Bluetooth audio' end } end } end",
            "  if name == 'java.util.UUID' then return UUID end",
            "  if name == 'android.os.SystemProperties' then return { get = function(self, key)",
            "    return key == 'ro.product.model' and 'Pixel 9a' or '' end } end",
            "  return { CREATOR = CREATOR } end,",
            "  newInstance = function(name, ...) local values = { ... }",
            "    return { name = name, values = values } end }",
            "function hookof(class, method, types) return { getMethodName = function(self) return method end,",
            "  getClassName = function(self) return class end,",
            "  getParameterTypes = function(self) return { length = types or 0 } end } end",
            "function paramof(this, result, arguments)",
            "  return { result = result, getResult = function(self) return self.result end, getThis = function(self) return this end,",
            "    setResult = function(self, value) self.result = value end, unhooked = function(self, code) return code() end,",
            "    getArgument = function(self, index) return arguments[index + 1] end,",
            "    getPackageName = function(self) return 'test.app' end }",
            "end",
            "function routeof(kind) return { getType = function(self) return kind end,",
            "  getEndpointType = function(self) return kind end,",
            "  getName = function(self) return \"Max's AirPods\" end,",
            "  getEndpointName = function(self) return \"Max's AirPods\" end } end");

    private static Varargs run(String script, String lua) throws Exception {
        return Scripts.run(Scripts.load(script, STUBS), lua);
    }

    private static String audio(String className, String method, int type, String result) throws Exception {
        Varargs values = run("bluetooth_audio", "local p = paramof(routeof(" + type + "), " + result + ")\n" +
                "local changed = after(hookof('" + className + "', '" + method + "'), p) return changed, p.result");
        assertEquals(className + "." + method, !values.arg(2).tojstring().equals(result.replaceAll("^\"|\"$", "")),
                values.arg1().toboolean());
        return values.arg(2).tojstring();
    }

    @Test
    public void bluetoothDevicesOfAudioHaveNoName() throws Exception {
        String device = "android.media.AudioDeviceInfo";
        String name = "\"Max's AirPods\"";
        for (int type : new int[]{7, 8, 23, 26, 27, 30}) {
            assertEquals("Pixel 9", audio(device, "getProductName", type, name));
            assertEquals("", audio(device, "getAddress", type, "\"00:11:22:33:44:55\""));
        }
        // The speaker, a wired headset and one of USB
        for (int type : new int[]{2, 3, 22})
            assertEquals("Max's AirPods", audio(device, "getProductName", type, name));
        assertEquals("", audio(device, "getAddress", 8, "\"\""));
    }

    @Test
    public void bluetoothRoutesHaveTheNameOfAndroid() throws Exception {
        String route = "android.media.MediaRoute2Info";
        assertEquals("Bluetooth audio", audio(route, "getName", 8, "\"Max's AirPods\""));
        assertEquals("02:00:00:00:00:00", audio(route, "getAddress", 8, "\"00:11:22:33:44:55\""));
        assertEquals("MediaRoute2Info{ id=02:00:00:00:00:00, name=Bluetooth audio, features=[] }", audio(route, "toString", 8,
                "\"MediaRoute2Info{ id=00:11:22:33:44:55, name=Max's AirPods, features=[] }\""));
        assertEquals("Max's AirPods", audio(route, "getName", 2, "\"Max's AirPods\""));
        // The type of an endpoint of a call is another one: 2 is Bluetooth, 4 the speaker
        String endpoint = "android.telecom.CallEndpoint";
        assertEquals("Bluetooth audio", audio(endpoint, "getEndpointName", 2, "\"Max's AirPods\""));
        assertEquals("[CallEndpoint Name: Bluetooth audio, Type: BLUETOOTH, Identifier: 1]", audio(endpoint, "toString", 2,
                "\"[CallEndpoint Name: Max's AirPods, Type: BLUETOOTH, Identifier: 1]\""));
        assertEquals("Max's AirPods", audio(endpoint, "getEndpointName", 4, "\"Max's AirPods\""));
    }

    @Test
    public void routesOfTheAudioServiceHaveNoName() throws Exception {
        Varargs result = run("bluetooth_audio", "local hook = hookof('android.media.AudioRoutesInfo', 'CREATOR:createFromParcel')\n" +
                "local named, plain = { bluetoothName = \"Max's AirPods\" }, {}\n" +
                "local first, second = (after(hook, paramof(nil, named))), (after(hook, paramof(nil, plain)))\n" +
                "return first, named.bluetoothName, second, plain.bluetoothName");
        assertEquals("Bluetooth audio", result.arg(2).tojstring());
        assertFalse(result.arg(3).toboolean());
        assertTrue(result.arg(4).isnil());
    }

    @Test
    public void callsDoNotTellTheirDevices() throws Exception {
        String state = "local function stateof(active, devices) return { isMuted = function(self) return true end,\n" +
                "  getRoute = function(self) return 2 end, getSupportedRouteMask = function(self) return 11 end,\n" +
                "  getActiveBluetoothDevice = function(self) return active end,\n" +
                "  getSupportedBluetoothDevices = function(self) return { isEmpty = function(self) return devices == 0 end } end } end\n" +
                "local hook = hookof('android.telecom.CallAudioState', 'CREATOR:createFromParcel')\n";
        Varargs result = run("bluetooth_audio", state + "local p = paramof(nil, stateof({}, 1))\n" +
                "return (after(hook, p)), p.result.name, #p.result.values, p.result.values[1], p.result.values[2], p.result.values[3]");
        assertTrue(result.arg1().toboolean());
        assertEquals("android.telecom.CallAudioState", result.arg(2).tojstring());
        assertEquals(3, result.arg(3).toint());
        assertTrue(result.arg(4).toboolean());
        assertEquals(2, result.arg(5).toint());
        assertEquals(11, result.arg(6).toint());
        assertFalse(run("bluetooth_audio", state + "return (after(hook, paramof(nil, stateof(nil, 0))))").arg1().toboolean());
    }

    @Test
    public void hiddenBluetoothProfilesAreNotThere() throws Exception {
        for (int profile = 1; profile <= 30; profile++) {
            Varargs result = run("bluetooth_profile", "local p = paramof(nil, true, { nil, nil, " + profile + " })\n" +
                    "return before(hookof('android.bluetooth.BluetoothAdapter', 'getProfileProxy'), p), p.result");
            boolean shown = java.util.Arrays.asList(1, 2, 3, 7, 8, 19, 21, 22, 25).contains(profile);
            assertEquals("profile " + profile, !shown, result.arg1().toboolean());
            assertEquals("profile " + profile, shown, result.arg(2).toboolean());
        }
    }

    private static Varargs version(int count, String authority, String method, String version) throws Exception {
        Globals globals = Scripts.load("mediastore_version", STUBS);
        // The real class, which gets the text of the script as bytes
        globals.set("UUID", CoerceJavaToLua.coerce(UUID.class));
        return Scripts.run(globals, "local values = { " + version + " }\n" +
                "local bundle = { getString = function(self, key) return values[1] end,\n" +
                "  putString = function(self, key, value) values[1] = value end }\n" +
                "local arguments = {}\narguments[" + (count - 3) + "] = '" + authority + "'\n" +
                "arguments[" + (count - 2) + "] = '" + method + "'\n" +
                "return after(hookof('android.content.ContentProviderProxy', 'call', " + count + "), paramof(nil, bundle, arguments)),\n" +
                "  values[1]");
    }

    // By the authority and the method, which have other places on each version
    @Test
    public void mediaDatabaseHasAnotherIdInEachApp() throws Exception {
        String id = "5f0c1a2e-1111-4222-8333-444455556666";
        for (int count : new int[]{5, 6})
            for (String authority : new String[]{"media", "0@media"}) {
                Varargs result = version(count, authority, "get_version", "'1404:" + id + "'");
                assertTrue(result.arg1().toboolean());
                String made = UUID.nameUUIDFromBytes((id + "/test.app").getBytes(StandardCharsets.UTF_8)).toString();
                assertEquals("1404:" + made.substring(0, 14) + "4" + made.substring(15), result.arg(2).tojstring());
            }
        // Other calls, other providers, and the hash Android gives itself
        assertFalse(version(5, "media", "get_generation", "'1404:" + id + "'").arg1().toboolean());
        assertFalse(version(5, "settings", "get_version", "'1404:" + id + "'").arg1().toboolean());
        assertFalse(version(5, "media", "get_version", "'9d8a7c6b5e4f3a21'").arg1().toboolean());
        assertFalse(version(5, "media", "get_version", "nil").arg1().toboolean());
    }

    // What becomes of a device of the audio service: its address and its name, or unchanged
    private static String attributes(String group, int type, String address, String name) throws Exception {
        return run("audio_attributes", "local parcel = { ints = { 2, " + type + " }, texts = { '" + address + "', \"" + name + "\" },\n" +
                "  readInt = function(self) return table.remove(self.ints, 1) end,\n" +
                "  readString = function(self) return table.remove(self.texts, 1) end }\n" +
                "local written = {}\n" +
                "local fake = { writeInt = function(self, value) written[#written + 1] = value end,\n" +
                "  writeString = function(self, value) written[#written + 1] = value end }\n" +
                // Without the parcels, which are of Android
                "function remade(param, object, creator, write)\n" +
                "  local old, new = write(param, object, parcel, fake)\n" +
                "  return old and creator or nil, old, new end\n" +
                "local hook = hookof('android.media.AudioDeviceAttributes', 'CREATOR:createFromParcel', 1)\n" +
                "hook.getGroup = function(self) return '" + group + "' end\n" +
                "local p = paramof('made', 'device')\n" +
                "local changed = after(hook, p)\n" +
                "assert(changed == (p.result == 'made') and (not changed or written[1] == 2 and written[2] == " + type + "))\n" +
                "return changed and written[3] .. '|' .. written[4] or 'unchanged'").tojstring();
    }

    // The audio service names Bluetooth devices, and the speaker by the model; each group hides its own
    @Test
    public void devicesOfTheAudioServiceHaveNoName() throws Exception {
        String address = "aa:bb:cc:dd:ee:ff";
        for (int type : new int[]{7, 8, 23, 26, 27, 30}) {
            assertEquals("|Pixel 9", attributes("Read.Network", type, address, "Max's AirPods"));
            assertEquals("Without a name before Android 17", "|", attributes("Read.Network", type, "XX:XX:XX:XX:ee:ff", ""));
            assertEquals("unchanged", attributes("Read.Network", type, "", "Pixel 9"));
            assertEquals("unchanged", attributes("Use.Tracking", type, address, "Max's AirPods"));
        }
        for (int type : new int[]{1, 2, 15}) {
            assertEquals("bottom|Pixel 9", attributes("Use.Tracking", type, "bottom", "Pixel 9a"));
            assertEquals("unchanged", attributes("Use.Tracking", type, "bottom", "Pixel 9"));
            assertEquals("unchanged", attributes("Use.Tracking", type, "", ""));
            assertEquals("unchanged", attributes("Use.Tracking", type, "", "USB headset"));
            assertEquals("unchanged", attributes("Read.Network", type, "bottom", "Pixel 9a"));
        }
    }

    @Test
    public void bluetoothTypesAreTheSame() throws Exception {
        String types = "local TYPES = { [7] = true, [8] = true, [23] = true, [26] = true, [27] = true, [30] = true }\n";
        for (String script : new String[]{"bluetooth_audio", "audio_attributes"})
            assertTrue(script, Scripts.read(script).replace("\r\n", "\n").contains(types));
    }

    private static Varargs group(boolean own, String name, String address, String network) throws Exception {
        return run("wifip2p_group", "local owner = { deviceName = '" + name + "', deviceAddress = '" + address + "' }\n" +
                "local group = { isGroupOwner = function(self) return " + own + " end, getOwner = function(self) return owner end,\n" +
                "  getNetworkName = function(self) return '" + network + "' end }\n" +
                "local p = paramof(nil, group)\n" +
                // Without the parcels, which are of Android
                "function remade(param, object, creator, write)\n" +
                "  local old, new = write(param, object, { readString = function(self) return object:getNetworkName() end },\n" +
                "    { writeString = function(self, value) WRITTEN = value end })\n" +
                "  return old and 'made' or nil end\n" +
                "local changed = after(hookof('android.net.wifi.p2p.WifiP2pGroup', 'CREATOR:createFromParcel'), p)\n" +
                "return changed, owner.deviceName, owner.deviceAddress, WRITTEN, p.result == 'made'");
    }

    @Test
    public void ownerOfAGroupHasNoName() throws Exception {
        Varargs result = group(false, "Living room", "aa:bb:cc:dd:ee:ff", "DIRECT-xy-Living room");
        assertTrue(result.arg1().toboolean());
        assertEquals("", result.arg(2).tojstring());
        assertEquals("02:00:00:00:00:00", result.arg(3).tojstring());
        assertEquals("DIRECT-xy", result.arg(4).tojstring());
        assertTrue(result.arg(5).toboolean());

        // Nothing to hide, and a group of this device, which wifip2pdevice_name names
        assertFalse(group(false, "", "02:00:00:00:00:00", "DIRECT-xy").arg1().toboolean());
        assertFalse(group(true, "Android_1", "aa:bb:cc:dd:ee:ff", "DIRECT-xy-Android_1").arg1().toboolean());
    }

    @Test
    public void parcelsAreMadeAgainAlike() throws Exception {
        for (String script : new String[]{"wifip2p_group", "audio_attributes"})
            assertEquals(script, Scripts.function("wifip2pdevice_name", "remade"), Scripts.function(script, "remade"));
    }
}
