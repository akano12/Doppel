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

import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

// Scripts which fake the same value each have it, since scripts cannot share code: the fake time zone,
// the operator of the test network and the Wi-Fi network, in the getters, the system properties and the texts;
// the serial number, the security patch level, the MAC address, the user agent of WebView, the authority
// of a content URI and the files of /sys which do not exist
public class FakeValuesAgreeTest {
    // A hook with a name and a method, a param with a result, arguments and settings; fakeof runs after()
    // and returns the result then
    private static final String STUBS = String.join("\n",
            "function hookof(name, method, class)",
            "  return { getName = function(self) return name end,",
            "    getMethodName = function(self) return method end,",
            "    getClassName = function(self) return class end }",
            "end",
            "function paramof(result, args, settings)",
            "  return { result = result,",
            "    getResult = function(self) return self.result end,",
            "    setResult = function(self, value) self.result = value end,",
            // The cursors of the stand-ins are no CursorWrapper
            "    isInstance = function(self, object, name) return false end,",
            "    getArgument = function(self, index) return args[index + 1] end,",
            // A TelephonyManager with a SIM, see test_network.present
            "    getThis = function(self) return { getSimOperator = function(self) return '310260' end } end,",
            "    unhooked = function(self, fn) return fn() end,",
            "    getSetting = function(self, name) return settings[name] end }",
            "end",
            "function fakeof(name, method, result, args, settings, class)",
            "  local param = paramof(result, args or {}, settings or {})",
            "  after(hookof(name, method, class), param)",
            "  return param.result",
            "end");

    private static Globals load(String script) throws Exception {
        return Scripts.load(script, STUBS);
    }

    private static String run(Globals globals, String lua) {
        return Scripts.run(globals, "return " + lua).arg1().tojstring();
    }

    // What a hook of opening files writes into a property area with these names and values, which the app reads as a
    // file (see XParam.getProperties and setPropertyValues), as name=value, like the area lists them
    private static String area(Globals globals, String hook, String settings, String... properties) {
        StringBuilder listed = new StringBuilder();
        for (String property : properties)
            listed.append("'").append(property).append("', ");
        return run(globals, "(function()\n" +
                "  local param, set = paramof(nil, {}, " + settings + "), {}\n" +
                "  param.getProperties = function(self)\n" +
                "    local listed = { " + listed + "}\n" +
                "    listed['length'] = #listed\n" +
                "    return listed\n" +
                "  end\n" +
                "  param.setPropertyValues = function(self, names, values)\n" +
                "    for index = 1, #names do set[#set + 1] = names[index] .. '=' .. values[index] end\n" +
                "    return names\n" +
                "  end\n" +
                "  after(hookof('" + hook + "', 'open'), param)\n" +
                "  return table.concat(set, ' ')\n" +
                "end)()");
    }

    // The kernel release of the unstamped build of the newest AOSP kernel of the same version, without the sublevel of
    // the device and with the page size of arm64 kernels, for Os.uname, the property os.version and /proc, and the
    // version of Os.uname, dated like every kernel version, in /proc/sys/kernel/version and /proc/version too
    @Test
    public void kernel() throws Exception {
        Globals uname = load("uname");
        Scripts.run(uname, "luajava = { newInstance = function(name, sysname, nodename, release, version, machine)\n" +
                "  return { release = release, nodename = nodename, version = version } end }");
        Globals proc = load("kernel_version");
        Scripts.run(proc, "function readof(path, text)\n" +
                "  after(nil, { getException = function(self) return nil end, getResult = function(self) return 'fd' end,\n" +
                "    opens = function(self, file) return file == path end, getFileText = function(self) return text end,\n" +
                "    setFileText = function(self, fake) text = fake end })\n" +
                "  return text\n" +
                "end");
        Globals properties = load("system_properties");
        String[][] releases = {
                { "3.18.91+", "3.18.140" },
                { "4.14.175-gdbec1739", "4.14.336" },
                { "4.14.336", "4.14.336" },
                { "5.10.185-android12-9-00043-g383607d234da-ab10550364", "5.10.270-android12-9-maybe-dirty" },
                { "5.15.119-android13-8-00034-gd34029c8258b", "5.15.220-android13-8-maybe-dirty" },
                { "6.1.23-android14-4-00257-g7e35917775b8-ab9964412", "6.1.177-android14-11-maybe-dirty" },
                { "6.1.75-android14-11-g8b1f2a9-ab11000000", "6.1.177-android14-11-maybe-dirty" },
                // The page size of arm64 kernels from 6.6 on stays, x86 kernels have none
                { "6.6.50-android15-8-g8adecb593e9b", "6.6.144-android15-8-maybe-dirty" },
                { "6.6.50-android15-8-g8adecb593e9b-ab12345678-4k", "6.6.144-android15-8-maybe-dirty-4k" },
                { "6.12.81-android16-6-g4f69fc7b210c-ab16167562", "6.12.96-android16-7-maybe-dirty" },
                { "6.12.38-android16-5-g1a2b3c4d5e6f-ab13800000-16k", "6.12.96-android16-7-maybe-dirty-16k" },
                { "6.18.2-android17-1-gabcdef-4k", "6.18.33-android17-6-maybe-dirty-4k" },
                { "6.18.33-android17-6-maybe-dirty-4k", "6.18.33-android17-6-maybe-dirty-4k" },
                { "7.1.3-android18-1-gabcdef", "7.1.0" }
        };
        for (String[] release : releases) {
            String real = release[0];
            String fake = "fakeof('Os.uname', 'uname', { sysname = 'Linux', release = '" + real + "', machine = 'aarch64', " +
                    "version = '#1 SMP PREEMPT Tue Oct 1 12:00:00 UTC 2024' })";
            assertEquals(release[1], run(uname, fake + ".release"));
            String version = run(uname, fake + ".version");
            // The same of VintfRuntimeInfo, whose kernel version is the numbers of the release
            String vintf = "fakeof('VintfRuntimeInfo.%s', '%s', '%s', nil, nil, 'android.os.VintfRuntimeInfo')";
            assertEquals(release[1], run(uname, String.format(vintf, "getOsRelease", "getOsRelease", real)));
            assertEquals(release[1].replaceAll("^(\\d+\\.\\d+\\.\\d+).*$", "$1"),
                    run(uname, String.format(vintf, "getKernelVersion", "getKernelVersion", real.replaceAll("^(\\d+\\.\\d+\\.\\d+).*$", "$1"))));
            assertEquals(version, run(uname, String.format(vintf, "getOsVersion", "getOsVersion", "#1 SMP PREEMPT Tue Oct 1 12:00:00 UTC 2024")));
            assertEquals("localhost", run(uname, String.format(vintf, "getNodeName", "getNodeName", "phone")));
            assertEquals("aarch64", run(uname, String.format(vintf, "getHardwareId", "getHardwareId", "aarch64")));
            assertTrue(version, version.matches("#\\d+ SMP PREEMPT [A-Z][a-z]{2} [A-Z][a-z]{2} +\\d+ \\d{2}:\\d{2}:\\d{2} [A-Z]+ \\d{4}"));
            assertEquals(release[1] + "\n", run(proc, "readof('/proc/sys/kernel/osrelease', '" + real + "\\n')"));
            assertEquals(version + "\n", run(proc, "readof('/proc/sys/kernel/version', '#1 SMP PREEMPT Tue Oct 1 12:00:00 UTC 2024\\n')"));
            String banner = run(proc, "readof('/proc/version', 'Linux version " + real +
                    " (builder@host) (clang version 17.0.0) #1 SMP PREEMPT\\n')");
            assertTrue(banner, banner.startsWith("Linux version " + release[1] + " ("));
            assertTrue(banner, banner.endsWith(") " + version + "\n"));
            assertEquals(release[1], run(properties, "(function()\n" +
                    "  local values = { ['os.version'] = '" + real + "' }\n" +
                    "  fakeof('System.unchangeableProps', '#unchangeableProps', {\n" +
                    "    get = function(self, key) return values[key] end,\n" +
                    "    put = function(self, key, value) values[key] = value end })\n" +
                    "  return values['os.version']\n" +
                    "end)()"));
        }
    }

    // UTC without a time zone set, else the one set, for the default time zone, its property and the
    // broadcast of a time zone change
    @Test
    public void timeZone() throws Exception {
        Globals timezone = load("timezone");
        Globals properties = load("systemproperties_get");
        Globals intent = load("intent_createfromparcel");
        Scripts.run(intent, "function intentof(zone)\n" +
                "  local values = { ['time-zone'] = zone }\n" +
                "  local bundle = { containsKey = function(self, key) return values[key] ~= nil end,\n" +
                "    getString = function(self, key) return values[key] end,\n" +
                "    putString = function(self, key, value) values[key] = value end }\n" +
                "  return { getAction = function(self) return 'android.intent.action.TIMEZONE_CHANGED' end,\n" +
                "    getExtras = function(self) return bundle end, replaceExtras = function(self, extras) end,\n" +
                "    zone = function(self) return values['time-zone'] end }\n" +
                "end");
        for (String setting : new String[]{"nil", "''", "'Asia/Tokyo'"}) {
            String settings = "{ ['value.timezone'] = " + setting + " }";
            String expected = (setting.equals("'Asia/Tokyo'") ? "Asia/Tokyo" : "UTC");
            assertEquals(setting, expected, run(timezone, "fakeid(paramof(nil, {}, " + settings + "))"));
            assertEquals(setting, expected, run(properties, "fakeof('SystemProperties.native_get/timezone', 'native_get', " +
                    "'Europe/Berlin', { 'persist.sys.timezone' }, " + settings + ")"));
            assertEquals(setting, expected, run(intent, "fakeof('Intent.createFromParcel/timezone', nil, " +
                    "intentof('Europe/Berlin'), {}, " + settings + "):zone()"));
            // The property in the property area the app reads as a file (see XParam.setPropertyValues)
            assertEquals(setting, "6 persist.sys.timezone=" + expected + " true Europe/Berlin " + expected, run(timezone,
                    "(function()\n" +
                    "  local param, set = paramof(nil, {}, " + settings + ")\n" +
                    "  param.setPropertyValues = function(self, names, values)\n" +
                    "    set = #names .. ' ' .. names[1] .. '=' .. values[1] return { 'Europe/Berlin' } end\n" +
                    "  local restricted, old, new = after(hookof('BlockGuardOs.open/timezone', 'open'), param)\n" +
                    "  return set .. ' ' .. tostring(restricted) .. ' ' .. old .. ' ' .. new\n" +
                    "end)()"));
        }
        // Only the property areas run the script for the hooks of opening files, the other hooks all calls
        assertEquals("/dev/__properties__/*", run(timezone, "filter(hookof('BlockGuardOs.open/timezone', 'open'))[1]"));
        assertEquals("nil", run(timezone, "filter(hookof('TimeZone.getDefault', 'getDefault'))"));
        assertEquals("false", run(timezone, "(function()\n" +
                "  local param = paramof(nil, {}, {})\n" +
                "  param.setPropertyValues = function(self, names, values) return {} end\n" +
                "  return after(hookof('BlockGuardOs.open/timezone', 'open'), param)\n" +
                "end)()"));
    }

    // The test network (MCC 001, MNC 01), no country like Android gives for MCC 001, unknown names and the carrier id
    // of the test network (1911),
    // in the getters (test_network), the system properties and the texts of subscriptions,
    // service states and network registrations (operator_tostring)
    @Test
    public void operator() throws Exception {
        Globals getters = load("test_network");
        Globals properties = load("systemproperties_get");
        Globals texts = load("operator_tostring");

        String operator = run(getters, "fakeof(nil, 'getNetworkOperator', '310260')");
        assertEquals("00101", operator);
        assertEquals(operator, run(getters, "fakeof(nil, 'getSimOperator', '310260')"));
        assertEquals(operator, run(getters, "fakeof(nil, 'getOperatorNumeric', '310260')"));
        assertEquals(operator, run(getters, "fakeof(nil, 'getRegisteredPlmn', '310260')"));
        assertEquals(operator, run(getters, "fakeof(nil, 'getMccString', '310')") +
                run(getters, "fakeof(nil, 'getMncString', '260')"));
        assertEquals(Integer.parseInt(run(getters, "fakeof(nil, 'getMccString', '310')")),
                Integer.parseInt(run(getters, "fakeof(nil, 'getMcc', 310)")));
        assertEquals(Integer.parseInt(run(getters, "fakeof(nil, 'getMncString', '260')")),
                Integer.parseInt(run(getters, "fakeof(nil, 'getMnc', 260)")));
        for (String key : new String[]{"gsm.operator.numeric", "gsm.sim.operator.numeric"}) {
            assertEquals(key, operator, run(properties,
                    "fakeof('SystemProperties.native_get/operator', 'native_get', '310260', { '" + key + "' })"));
            // The property areas the app reads as files, also with a list per SIM slot, like get
            assertEquals(key, key + "=" + operator, area(properties, "BlockGuardOs.open/operator", "{}", key, "310260"));
            String slots = run(properties, "fakeof('SystemProperties.native_get/operator', 'native_get', ',310260', { '" + key + "' })");
            assertEquals(key, ",00101", slots);
            assertEquals(key, key + "=" + slots, area(properties, "UnixNativeDispatcher.open/operator", "{}", key, ",310260"));
        }

        String name = run(getters, "fakeof(nil, 'getNetworkOperatorName', 'T-Mobile')");
        for (String method : new String[]{"getSimOperatorName", "getOperatorAlphaLong", "getOperatorAlphaShort",
                "getCarrierName", "getDisplayName"})
            assertEquals(method, name, run(getters, "fakeof(nil, '" + method + "', 'T-Mobile')"));
        for (String key : new String[]{"gsm.operator.alpha", "gsm.sim.operator.alpha"}) {
            assertEquals(key, name, run(properties,
                    "fakeof('SystemProperties.native_get/operator', 'native_get', 'T-Mobile', { '" + key + "' })"));
            assertEquals(key, key + "=" + name, area(properties, "BlockGuardOs.open/operator", "{}", key, "T-Mobile"));
        }
        // The broadcasts of the service state and of the names the status bar shows
        Globals intent = load("intent_createfromparcel");
        Scripts.run(intent, "function intentof(action, key, value)\n" +
                "  local values = { [key] = value }\n" +
                "  local bundle = { getString = function(self, key) return values[key] end,\n" +
                "    putString = function(self, key, value) values[key] = value end }\n" +
                "  return { getAction = function(self) return action end,\n" +
                "    getExtras = function(self) return bundle end, replaceExtras = function(self, extras) end,\n" +
                "    value = function(self) return values[key] end }\n" +
                "end");
        String[][] extras = {{"android.intent.action.SERVICE_STATE", "operator-numeric", "310260", operator},
                {"android.intent.action.SERVICE_STATE", "data-operator-numeric", "310260", operator},
                {"android.intent.action.SERVICE_STATE", "operator-alpha-long", "T-Mobile", name},
                {"android.provider.Telephony.SPN_STRINGS_UPDATED", "spn", "T-Mobile", name},
                {"android.telephony.action.SERVICE_PROVIDERS_UPDATED", "android.telephony.extra.SPN", "T-Mobile", name}};
        for (String[] e : extras)
            assertEquals(e[1], e[3], run(intent, "fakeof('Intent.createFromParcel/operator', nil, intentof('" + e[0] +
                    "', '" + e[1] + "', '" + e[2] + "')):value()"));

        String country = run(getters, "fakeof(nil, 'getCountryIso', 'us')");
        for (String method : new String[]{"getNetworkCountryIso", "getSimCountryIso"})
            assertEquals(method, country, run(getters, "fakeof(nil, '" + method + "', 'us')"));
        for (String key : new String[]{"gsm.operator.iso-country", "gsm.sim.operator.iso-country"}) {
            assertEquals(key, country, run(properties,
                    "fakeof('SystemProperties.native_get/operator', 'native_get', 'us', { '" + key + "' })"));
            assertEquals(key, key + "=" + country, area(properties, "BlockGuardOs.open/operator", "{}", key, "us"));
        }

        String carrier = run(getters, "fakeof(nil, 'getCarrierId', 1)");

        // The text of a subscription of Android 14: its names, country and carrier, and its codes (plmn)
        String subscription = "[SubscriptionInfo: id=1 carrierId=1 displayName=T-Mobile carrierName=T-Mobile" +
                " nameSource=0 iconTint=0 number=+15550100 dataRoaming=0 mcc=310 mnc=260 countryIso=us" +
                " isEmbedded=false ehplmns=[310260] hplmns=[310260] subscriptionType=0]";
        String named = run(texts, "fakeof('SubscriptionInfo.toString/operator', 'toString', '" + subscription + "'," +
                " nil, nil, 'android.telephony.SubscriptionInfo')");
        assertTrue(named, named.contains(" carrierId=" + carrier + " displayName=" + name + " carrierName=" + name +
                " ") && named.contains(" countryIso=" + country + " "));
        String coded = run(texts, "fakeof('SubscriptionInfo.toString/plmn', 'toString', '" + subscription + "'," +
                " nil, nil, 'android.telephony.SubscriptionInfo')");
        assertTrue(coded, coded.contains(" mcc=" + operator.substring(0, 3) + " mnc=" + operator.substring(3) + " "));

        String state = run(texts, "fakeof('ServiceState.toString/operator', 'toString'," +
                " '{mVoiceRegState=0(IN_SERVICE), mOperatorAlphaLong=T-Mobile, mOperatorAlphaShort=TMO," +
                " isManualNetworkSelection=false}', nil, nil, 'android.telephony.ServiceState')");
        assertTrue(state, state.contains("mOperatorAlphaLong=" + name + ", mOperatorAlphaShort=" + name + ","));
        String registration = run(texts, "fakeof('NetworkRegistrationInfo.toString/operator', 'toString'," +
                " 'NetworkRegistrationInfo{ domain=PS rRplmn=310260 isUsingCarrierAggregation=false}', nil, nil," +
                " 'android.telephony.NetworkRegistrationInfo')");
        assertTrue(registration, registration.contains(" rRplmn=" + operator + " "));
    }

    // The ICCID, the card string and the number of the getters (generic_empty_text, value_phone_number_nonnull)
    // are the ones of the text of a subscription (operator_tostring), with and without a number set
    @Test
    public void subscriptionIdentifiers() throws Exception {
        String iccId = run(load("generic_empty_text"), "fakeof(nil, 'getIccId', '89014103211118510720')");
        Globals number = load("value_phone_number_nonnull");
        Globals texts = load("operator_tostring");
        for (String setting : new String[]{"nil", "''", "'+15550100'"}) {
            String settings = "{ ['value.phone_number'] = " + setting + " }";
            String fake = run(number, "fakeof(nil, 'getNumber', '+15555215554', {}, " + settings + ")");
            String text = run(texts, "fakeof('SubscriptionInfo.toString/telephony', 'toString', '[SubscriptionInfo: id=1" +
                    " iccId=89014103211118510720 simSlotIndex=0 iconTint=0 number=+15555215554 dataRoaming=0" +
                    " cardString=89014103211118510720 cardId=0 countryIso=us]', {}, " + settings + "," +
                    " 'android.telephony.SubscriptionInfo')");
            assertTrue(text, text.contains(" iccId=" + iccId + " simSlotIndex=") && text.contains(" number=" + fake +
                    " dataRoaming=") && text.contains(" cardString=" + iccId + " cardId="));
        }
    }

    // The network name, the access point, the MAC address and the IP address of the getters
    // (wifiinfo_ssid_bssid, mac_address, network_address) are the ones of the text of WifiInfo (network_tostring)
    @Test
    public void wifi() throws Exception {
        String mac = run(load("mac_address"), "fakeof(nil, 'getMacAddress', '11:22:33:44:55:66')");
        String ip = run(load("network_address"), "fakeof(nil, 'getIpAddress', 167772674)");
        assertEquals(0, Integer.parseInt(ip));

        // From Android 12 the text has the name of getSSID, of the network Android hides without the location permission
        Globals getters = load("wifiinfo_ssid_bssid");
        Globals tostring = load("network_tostring");
        for (Globals globals : new Globals[]{getters, tostring})
            Scripts.run(globals, "local real = luajava\nsdk = 31\n" +
                    "luajava = setmetatable({ bindClass = function(name)\n" +
                    "  if name == 'android.os.Build$VERSION' then return { SDK_INT = sdk } end\n" +
                    "  return real.bindClass(name) end }, { __index = real })");
        String ssid = run(getters, "fakeof(nil, 'getSSID', '\"Home\"')");
        String bssid = run(getters, "fakeof(nil, 'getBSSID', 'aa:bb:cc:dd:ee:ff')");
        String id = run(getters, "fakeof(nil, 'getNetworkId', 3)");
        String text = run(tostring, "wifiinfo('SSID: \"Home\", BSSID: aa:bb:cc:dd:ee:ff," +
                " MAC: 11:22:33:44:55:66, IP: /10.0.2.16, Security type: 0, Net ID: 3, Metered hint: false')");
        // The address 0 of the getter is no address, which Android prints as null
        assertTrue(text, text.startsWith("SSID: " + ssid + ", BSSID: " + bssid + ", MAC: " + mac + "," +
                " IP: null,"));
        assertTrue(text, text.contains(", Net ID: " + id + ", "));
        // Before it the fake network, of the name of WifiSsid, which getSSID quotes
        for (Globals globals : new Globals[]{getters, tostring})
            Scripts.run(globals, "sdk = 30");
        ssid = run(getters, "fakeof(nil, 'getSSID', '\"Home\"')");
        bssid = run(getters, "fakeof(nil, 'getBSSID', 'aa:bb:cc:dd:ee:ff')");
        String old = run(tostring, "wifiinfo('SSID: Home, BSSID: aa:bb:cc:dd:ee:ff, MAC: 11:22:33:44:55:66')");
        assertEquals("SSID: " + ssid.substring(1, ssid.length() - 1) + ", BSSID: " + bssid + ", MAC: " + mac, old);

        // The Bluetooth address of the settings is a MAC address too, like BluetoothAdapter.getAddress
        assertEquals(mac, run(load("settingssecure_getstring"), "fakeof('Settings.Secure.getStringForUser/mac'," +
                " 'getStringForUser', '11:22:33:44:55:66', { nil, 'bluetooth_address' }, nil," +
                " 'android.provider.Settings$Secure')"));
    }

    // unknown without a serial number set, else the one set, for Build.getSerial and the properties
    @Test
    public void serial() throws Exception {
        Globals getter = load("value_serial");
        Globals properties = load("systemproperties_get");
        for (String setting : new String[]{"nil", "'ABC123'"}) {
            String settings = "{ ['value.serial'] = " + setting + " }";
            String expected = run(getter, "fakeof(nil, 'getSerial', 'R58M1234', {}, " + settings + ")");
            assertEquals(setting, setting.equals("nil") ? "unknown" : "ABC123", expected);
            assertEquals(setting, expected, run(properties, "fakeof('SystemProperties.native_get/serial', 'native_get'," +
                    " 'R58M1234', { 'ro.serialno' }, " + settings + ")"));
            for (String hook : new String[]{"BlockGuardOs.open/serial", "UnixNativeDispatcher.open/serial"})
                assertEquals(setting, "ril.serialnumber=" + expected + " sys.serialnumber=" + expected,
                        area(properties, hook, settings, "ril.serialnumber", "R58M1234", "persist.sys.locale", "de-DE",
                                "sys.serialnumber", "R58M1234"));
        }
        // Only the property areas run the script for the hooks of opening files
        assertEquals("/dev/__properties__/*", run(properties, "filter(hookof('BlockGuardOs.open/serial', 'open'))[1]"));
        assertEquals("", area(properties, "BlockGuardOs.open/serial", "{}", "persist.sys.locale", "de-DE"));
    }

    // Serial numbers of manufacturers in properties, which some ROMs set, are the serial of Build.getSerial; the serial
    // number of the SIM card (ICC ID) in properties of vendors is empty, like getSimSerialNumber, in each case of its
    // name
    @Test
    public void serialsOfManufacturers() throws Exception {
        Globals properties = load("systemproperties_get");
        String settings = "{ ['value.serial'] = 'ABC123' }";
        for (String key : new String[]{"ro.boot.em.did", "persist.sys.lite.uid", "persist.radio.serialno",
                "persist.sys.oneplus.serialno"}) {
            assertEquals(key, "ABC123", run(properties, "fakeof('SystemProperties.native_get/serial', 'native_get', 'R58M1234', { '" +
                    key + "' }, " + settings + ")"));
        }
        for (String key : new String[]{"ril.iccid.sim1", "ril.iccid.sim2", "gsm.sim.preiccid_0", "persist.sys.tctPowerIccid",
                "persist.vendor.radio.cfu.iccid.1", "vendor.ril.ICCID"}) {
            assertEquals(key, "", run(properties, "fakeof('SystemProperties.native_get/serial', 'native_get', '8949012345678901234', { '" +
                    key + "' }, " + settings + ")"));
        }
        // The IMEI and MEID of vendors are empty like the ICC ID; names which only contain the letters stay
        for (String key : new String[]{"persist.sys.imei1", "gsm.device.imei0", "ro.ril.miui.imei0", "ril.IMEI",
                "persist.vendor.radio.meid", "imei"}) {
            assertEquals(key, "", run(properties, "fakeof('SystemProperties.native_get/serial', 'native_get', '490154203237518', { '" +
                    key + "' }, " + settings + ")"));
        }
        // The same in the property areas, which only tell these names, and the serials of manufacturers
        for (String key : new String[]{"ril.iccid.sim1", "gsm.sim.preiccid_0", "vendor.ril.ICCID", "persist.sys.imei1",
                "ril.IMEI", "persist.vendor.radio.meid"})
            assertEquals(key, key + "=", area(properties, "BlockGuardOs.open/serial", settings, key, "8949012345678901234"));
        assertEquals("persist.radio.serialno=ABC123", area(properties, "UnixNativeDispatcher.open/serial", settings,
                "persist.radio.serialno", "R58M1234", "persist.sys.timeinfo", "1700000000"));
        assertEquals("1700000000", run(properties, "fakeof('SystemProperties.native_get/serial', 'native_get', '1700000000', " +
                "{ 'persist.sys.timeinfo' }, " + settings + ")"));
        // Not of other variants, and other properties stay
        assertEquals("8949012345678901234", run(properties, "fakeof('SystemProperties.native_get/device', 'native_get', " +
                "'8949012345678901234', { 'ril.iccid.sim1' }, " + settings + ")"));
        assertEquals("R58M1234", run(properties, "fakeof('SystemProperties.native_get/serial', 'native_get', 'R58M1234', " +
                "{ 'persist.sys.locale' }, " + settings + ")"));
        // The digest of the key verifying the boot partitions, like the digest of vbmeta, names the manufacturer
        assertEquals("unknown", run(properties, "fakeof('SystemProperties.native_get/device', 'native_get', 'a1b2c3', " +
                "{ 'ro.boot.vbmeta.public_key_digest' })"));
    }

    // Not set, for Build.VERSION.SECURITY_PATCH and its property, also of other texts
    @Test
    public void securityPatch() throws Exception {
        Globals globals = load("systemproperties_get");
        for (String date : new String[]{"2025-01-01", "2025-05-05", "2025-12-31", "2025-5-5", "unknown"}) {
            String expected = run(globals, "fakeof('Build.VERSION.SECURITY_PATCH', '#SECURITY_PATCH', '" + date + "')");
            assertEquals(date, expected, run(globals, "fakeof('SystemProperties.native_get/device', 'native_get', '" + date +
                    "', { 'ro.build.version.security_patch' })"));
        }
        assertEquals("", run(globals, "fakeof('Build.VERSION.SECURITY_PATCH', '#SECURITY_PATCH', '2025-05-05')"));
    }

    // The fingerprint Android makes of the fake fields Build.BRAND to Build.TAGS and the real release, the same for
    // Build.FINGERPRINT, its properties and the property areas; init takes release_or_codename from Android 12. The
    // fingerprint of the build an update was made for is not there, like on most devices; the partitions have the fake
    // fingerprint, so Build.getFingerprintedPartitions lists them like on every device of Android 10 and later.
    @Test
    public void fingerprint() throws Exception {
        String real = "google/shiba/shiba:14/UQ1A.240205.004/11269751:user/release-keys";
        Globals unknown = load("generic_unknown_value");
        Function<String, String> field = name -> run(unknown, "fakeof('Build." + name + "', '#" + name + "', 'x')");
        String expected = field.apply("BRAND") + "/" + field.apply("PRODUCT") + "/" + field.apply("DEVICE") + ":14/" +
                field.apply("ID") + "/" + field.apply("INCREMENTAL") + ":" + field.apply("TYPE") + "/" + field.apply("TAGS");
        assertEquals("unknown/unknown/unknown:14/unknown/unknown:unknown/unknown", expected);

        Globals properties = load("systemproperties_get");
        Scripts.run(properties, "SDK, CODENAME = 34, '14'\n" +
                "luajava = { bindClass = function(name)\n" +
                "  assert(name == 'android.os.Build$VERSION')\n" +
                "  return { SDK_INT = SDK, RELEASE = '14', RELEASE_OR_CODENAME = CODENAME }\n" +
                "end }");
        assertEquals(expected, run(properties, "fakeof('Build.FINGERPRINT', '#FINGERPRINT', '" + real + "')"));
        for (String key : new String[]{"ro.build.fingerprint", "ro.build.legacy.fingerprint", "ro.system.build.fingerprint",
                "ro.vendor.build.fingerprint", "ro.bootimage.build.fingerprint"}) {
            assertEquals(key, expected, run(properties, "fakeof('SystemProperties.native_get/device', 'native_get', '" + real + "', { '" +
                    key + "' })"));
            assertEquals(key, key + "=" + expected, area(properties, "BlockGuardOs.open/device", "{}", key, real));
        }
        // The release of Build also when the real fingerprint has another one, like of a ROM
        Scripts.run(properties, "CODENAME = 'VanillaIceCream'");
        assertEquals("unknown/unknown/unknown:VanillaIceCream/unknown/unknown:unknown/unknown",
                run(properties, "fakeof('Build.FINGERPRINT', '#FINGERPRINT', 'google/husky/husky:10/x/y:user/release-keys')"));
        Scripts.run(properties, "SDK = 30");
        assertEquals(expected, run(properties, "fakeof('Build.FINGERPRINT', '#FINGERPRINT', '" + real + "')"));

        assertEquals("", run(load("generic_empty_text"), "fakeof('Build.VERSION.BASE_OS', '#BASE_OS', '" + real + "')"));
        for (String key : new String[]{"ro.build.version.base_os", "ro.build.thumbprint", "ro.vendor.build.thumbprint"}) {
            assertEquals(key, "", run(properties, "fakeof('SystemProperties.native_get/device', 'native_get', '" + real +
                    "', { '" + key + "' })"));
            assertEquals(key, "def", run(properties, "fakeof('SystemProperties.native_get.default/device', 'native_get', '" + real +
                    "', { '" + key + "', 'def' })"));
            assertEquals(key, "", run(properties, "fakeof('SystemProperties.native_get.default/device', 'native_get', '" + real +
                    "', { '" + key + "' })"));
            assertEquals(key, key + "=", area(properties, "BlockGuardOs.open/device", "{}", key, real));
        }
    }

    // The model, the build and the security patch in the property areas the app reads as files, like
    // u:object_r:build_prop:s0 and build_vendor_prop, are those of get, for both ways of opening files; ANGLE as the
    // driver of the system and properties which name no device stay
    @Test
    public void deviceInPropertyAreas() throws Exception {
        Globals properties = load("systemproperties_get");
        Scripts.run(properties, "luajava = { bindClass = function(name)\n" +
                "  return { SDK_INT = 34, RELEASE = '14', RELEASE_OR_CODENAME = '14' }\n" +
                "end }");
        String[][] cases = {{"ro.product.model", "sdk_gphone64_x86_64"}, {"ro.product.vendor.model", "sdk_gphone64_x86_64"},
                {"ro.build.id", "UE1A.230829.050"},
                {"ro.vendor.build.fingerprint", "google/sdk_gphone64_x86_64/emu64xa:14/UE1A.230829.050/10930475:userdebug/dev-keys"},
                {"ro.build.version.security_patch", "2023-09-05"}};
        for (String[] property : cases) {
            String expected = run(properties, "fakeof('SystemProperties.native_get/device', 'native_get', '" + property[1] + "', { '" +
                    property[0] + "' })");
            assertTrue(property[0], !expected.equals(property[1]));
            for (String hook : new String[]{"BlockGuardOs.open/device", "UnixNativeDispatcher.open/device"})
                assertEquals(property[0], property[0] + "=" + expected, area(properties, hook, "{}", property[0], property[1]));
        }
        assertEquals("", area(properties, "BlockGuardOs.open/device", "{}", "ro.hardware.egl", "angle",
                "persist.sys.locale", "de-DE", "ro.product.first_api_level", "34"));
        assertEquals("/dev/__properties__/*", run(properties, "filter(hookof('BlockGuardOs.open/device', 'open'))[1]"));
    }

    // Build.getFingerprintedPartitions has no hook: Android makes each partition of its properties, by get, which calls
    // native_get(key) natively up to Android 10 and native_get(key, '') from Android 11 (AOSP android10-release to
    // main), so a partition has the fingerprint of Build.FINGERPRINT and the time (date.utc * 1000) of Build.TIME, and
    // a partition without the property is left out, like on the device
    @Test
    public void partitionsHaveTheFakeBuild() throws Exception {
        Globals properties = load("systemproperties_get");
        Scripts.run(properties, "luajava = { bindClass = function(name)\n" +
                "  return { SDK_INT = 34, RELEASE = '14', RELEASE_OR_CODENAME = '14' }\n" +
                "end }");
        String fingerprint = run(properties, "fakeof('Build.FINGERPRINT', '#FINGERPRINT', " +
                "'google/sdk_gphone64_x86_64/emu64xa:14/UE1A.230829.050/12077443:userdebug/dev-keys')");
        Globals zero = load("generic_zero_value");
        long time = Scripts.run(zero, "local param = paramof(1693526400000, {}, {})\n" +
                "param.getException = function(self) return nil end\n" +
                "after(hookof('Build.TIME', '#TIME'), param)\n" +
                "return param.result").arg1().tolong();
        String[][] hooks = {{"SystemProperties.native_get/device", "native_get", "{ '%s' }"},
                {"SystemProperties.native_get.default/device", "native_get", "{ '%s', '' }"}};
        for (String name : new String[]{"bootimage", "odm", "product", "product_services", "system_ext", "system", "vendor"})
            for (String[] hook : hooks) {
                String key = "ro." + name + ".build.";
                String head = "fakeof('" + hook[0] + "', '" + hook[1] + "', ";
                assertEquals(key, fingerprint, run(properties, head + "'google/sdk_gphone64_x86_64/emu64xa:14/" +
                        "UE1A.230829.050/12077443:userdebug/dev-keys', " + String.format(hook[2], key + "fingerprint") + ")"));
                assertEquals(key, time, Long.parseLong(run(properties, head + "'1693526400', " +
                        String.format(hook[2], key + "date.utc") + ")")) * 1000);
                assertEquals(key, "", run(properties, head + "'', " + String.format(hook[2], key + "fingerprint") + ")"));
            }
    }

    // The state of adb and the user build in the property areas the app reads as files, like sys.usb.config,
    // init.svc.adbd and ro.build.type, is that of get, for both ways of opening files; properties which are not of adb
    // or the build stay
    @Test
    public void debuggingInPropertyAreas() throws Exception {
        Globals properties = load("systemproperties_get");
        String[][] cases = {{"sys.usb.config", "mtp,adb"}, {"sys.usb.state", "adb"}, {"persist.sys.usb.config", "adb"},
                {"init.svc.adbd", "running"}, {"ro.debuggable", "1"}, {"service.adb.tcp.port", "5555"},
                {"persist.log.tag", "Settings,I"}, {"ro.build.type", "userdebug"}, {"ro.adb.secure", "0"},
                {"dalvik.vm.lockprof.threshold", "500"},
                {"ro.vendor.build.fingerprint", "google/sdk_gphone64_x86_64/emu64xa:14/UE1A.230829.050/10930475:userdebug/dev-keys"}};
        for (String[] property : cases) {
            String expected = run(properties, "fakeof('SystemProperties.native_get/debugging', 'native_get', '" + property[1] + "', { '" +
                    property[0] + "' })");
            assertTrue(property[0], !expected.equals(property[1]));
            for (String hook : new String[]{"BlockGuardOs.open/debugging", "UnixNativeDispatcher.open/debugging"})
                assertEquals(property[0], property[0] + "=" + expected, area(properties, hook, "{}", property[0], property[1]));
        }
        assertEquals("", area(properties, "BlockGuardOs.open/debugging", "{}", "persist.sys.locale", "de-DE",
                "ro.product.model", "Pixel 8", "ro.build.type", "user"));
        assertEquals("/dev/__properties__/*", run(properties, "filter(hookof('BlockGuardOs.open/debugging', 'open'))[1]"));
    }

    // The heap sizes and ro.boot.ddr_size in the property areas the app reads as files are those of get, for both ways
    // of opening files; the other settings of the heap and other properties stay
    @Test
    public void resourcesInPropertyAreas() throws Exception {
        Globals properties = load("systemproperties_get");
        String[][] cases = {{"dalvik.vm.heapsize", "576m"}, {"dalvik.vm.heapgrowthlimit", "200m"}, {"ro.boot.ddr_size", "8GB"}};
        for (String[] property : cases) {
            String expected = run(properties, "fakeof('SystemProperties.native_get/resources', 'native_get', '" + property[1] + "', { '" +
                    property[0] + "' })");
            assertTrue(property[0], !expected.equals(property[1]));
            for (String hook : new String[]{"BlockGuardOs.open/resources", "UnixNativeDispatcher.open/resources"})
                assertEquals(property[0], property[0] + "=" + expected, area(properties, hook, "{}", property[0], property[1]));
        }
        assertEquals("", area(properties, "BlockGuardOs.open/resources", "{}", "dalvik.vm.heapsize", "512m",
                "dalvik.vm.heapstartsize", "8m", "ro.product.model", "Pixel 8"));
    }

    // The model and build in the user agent of WebView become the fake Build.MODEL and Build.ID, like http.agent
    // (system_properties), for the default user agent and for the ones the app sets; without a model none is added,
    // and the reduced one of Android 17 and the fake one stay
    @Test
    public void userAgent() throws Exception {
        Globals globals = load("webview_constructor");
        String[][] agents = {
                {"Mozilla/5.0 (Linux; Android 15; Pixel 9 Build/AP4A.250105.002; wv) AppleWebKit/537.36",
                        "Mozilla/5.0 (Linux; Android 15; unknown Build/unknown; wv) AppleWebKit/537.36"},
                {"Mozilla/5.0 (Linux; Android 10; SM-G973F Build/QP1A.190711.020) AppleWebKit/537.36",
                        "Mozilla/5.0 (Linux; Android 10; unknown Build/unknown) AppleWebKit/537.36"},
                {"Mozilla/5.0 (Linux; Android Baklava; Build/BP21.250103.003; wv) AppleWebKit/537.36",
                        "Mozilla/5.0 (Linux; Android Baklava; Build/unknown; wv) AppleWebKit/537.36"},
                {"Mozilla/5.0 (Linux; Android 15; unknown Build/unknown; wv) AppleWebKit/537.36",
                        "Mozilla/5.0 (Linux; Android 15; unknown Build/unknown; wv) AppleWebKit/537.36"},
                {"Mozilla/5.0 (Linux; Android 9; Android SDK built for x86 Build/PSR1.180720.075; wv) AppleWebKit/537.36",
                        "Mozilla/5.0 (Linux; Android 9; unknown Build/unknown; wv) AppleWebKit/537.36"},
                {"Dalvik/2.1.0 (Linux; U; Android 9; Android SDK built for x86 Build/PSR1.180720.075)",
                        "Dalvik/2.1.0 (Linux; U; Android 9; unknown Build/unknown)"},
                {"Mozilla/5.0 (Linux; Android 10; K; wv) AppleWebKit/537.36",
                        "Mozilla/5.0 (Linux; Android 10; K; wv) AppleWebKit/537.36"},
                {"Dalvik/2.1.0 (Linux; U; Android 15; Pixel 9 Build/AP4A.250105.002)",
                        "Dalvik/2.1.0 (Linux; U; Android 15; unknown Build/unknown)"},
                {"Dalvik/2.1.0 (Linux; U; Android Baklava Build/BP21.250103.003)",
                        "Dalvik/2.1.0 (Linux; U; Android Baklava Build/unknown)"}};
        for (String[] ua : agents) {
            String expected = run(globals, "fakeof(nil, 'getDefaultUserAgent', '" + ua[0] + "')");
            assertEquals(ua[0], ua[1], expected);
            assertEquals(ua[0], expected, run(globals, "reduce('" + ua[0] + "')"));
        }
    }

    // The authority of a content URI without the user in front, like 10@com.android.contacts,
    // for opening and querying providers and for the hidden providers
    @Test
    public void authority() throws Exception {
        String uri = "function uriof(authority)\n" +
                "  return { getScheme = function(self) return 'content' end,\n" +
                "    getAuthority = function(self) return authority end }\n" +
                "end";
        Globals open = Scripts.load("contentresolver_open", STUBS + "\n" + uri);
        Globals query = Scripts.load("contentresolver_query", STUBS + "\n" + uri);
        Globals hidden = Scripts.load("provider_hidden", STUBS + "\n" + uri);
        Globals identifiers = Scripts.load("identifier_services", STUBS + "\n" + uri);
        for (String authority : new String[]{"'com.android.contacts'", "'10@com.android.contacts'",
                "'+0@com.android.contacts'", "nil"}) {
            String expected = run(open, "tostring(authorityof(uriof(" + authority + ")))");
            assertEquals(authority, expected, run(query, "tostring(authorityof(uriof(" + authority + ")))"));
            assertEquals(authority, expected, run(hidden, "tostring(authorityof(uriof(" + authority + ")))"));
            assertEquals(authority, expected, run(identifiers, "tostring(authorityof(uriof(" + authority + ")))"));
        }
        // Names too, like ContentResolver.call(authority, ...), also of another user, like 0@cn.nubia.identity
        assertEquals("cn.nubia.identity", run(identifiers, "authorityof('0@cn.nubia.identity')"));
        assertEquals("com.android.contacts", run(open, "authorityof(uriof('10@com.android.contacts'))"));
        // Android parses everything before the last @ as a number, like Integer.parseInt, which takes a sign
        assertEquals("com.android.contacts", run(open, "authorityof(uriof('+0@com.android.contacts'))"));
    }

    // The languages are the same for the hooks (locale), the texts of the system (locale_text) and the settings
    // provider (settingssecure_getstring), for each setting, also of tags without a region
    @Test
    public void localeIsTheSame() throws Exception {
        for (String script : new String[]{"settingssecure_getstring", "locale_text"})
            for (String function : new String[]{"fakes", "split"})
                assertEquals(script + " " + function, Scripts.function("locale", function), Scripts.function(script, function));
        Globals locale = load("locale");
        Globals settings = load("settingssecure_getstring");
        for (String setting : new String[]{"{}", "{ ['value.locale'] = 'de-DE,fr' }", "{ ['value.locale'] = 'ja' }",
                "{ ['value.locale'] = 'zh-Hant-TW' }"}) {
            assertEquals(setting, run(locale, "fakeof('Settings.System.getStringForUser/locale', 'getStringForUser', " +
                            "'real', { nil, 'system_locales' }, " + setting + ")"),
                    run(settings, "select(2, fakesetting(paramof(nil, {}, " + setting + "), 'locale', 'system_locales', 'real'))"));
        }
    }

    // The feature files which stay for Read.Features (hardware_files) are of the features it shows (features)
    @Test
    public void shownFeaturesAreTheSame() throws Exception {
        Pattern shown = Pattern.compile("\nlocal SHOWN = (\\{[^}]*\\})\n");
        Matcher features = shown.matcher(Scripts.read("features").replace("\r\n", "\n"));
        Matcher files = shown.matcher(Scripts.read("hardware_files").replace("\r\n", "\n"));
        assertTrue(features.find());
        assertTrue(files.find());
        assertEquals(features.group(1), files.group(1));
    }

    // The folders of VPN interfaces which do not exist (hardware_files) are of the interfaces vpn leaves out
    @Test
    public void vpnInterfacesAreTheSame() throws Exception {
        assertEquals(Scripts.function("vpn", "isvpninterface"), Scripts.function("hardware_files", "isvpninterface"));
        assertEquals(Scripts.function("generic_empty", "emptylike"), Scripts.function("network_address", "emptylike"));
        assertEquals(Scripts.function("vpn", "isvpninterface"), Scripts.function("vpn_addresses", "isvpninterface"));
        assertEquals(Scripts.function("vpn", "isvpninterface"), Scripts.function("vpn_parcel", "isvpninterface"));
        assertEquals(Scripts.function("vpn", "isvpninterface"), Scripts.function("vpn_lookup", "isvpninterface"));
        assertEquals(Scripts.function("vpn", "linkproperties"), Scripts.function("vpn_addresses", "linkproperties"));
        assertEquals(Scripts.function("vpn", "linkproperties"), Scripts.function("network_address", "linkproperties"));
        assertEquals(Scripts.function("vpn", "devicevpn"), Scripts.function("vpn_addresses", "devicevpn"));
        assertEquals(Scripts.function("vpn", "devicevpn"), Scripts.function("vpn_parcel", "devicevpn"));
    }

    // 8 processors in /proc/cpuinfo (cpuinfo) and for Runtime.availableProcessors and the ranges of /sys (cpu_count)
    @Test
    public void processorsAreTheSame() throws Exception {
        String count = constantOf("cpu_count", "COUNT");
        assertEquals(count, constantOf("cpuinfo", "COUNT"));
        assertEquals("'0-" + (Integer.parseInt(count) - 1) + "\\n'", constantOf("cpu_count", "RANGE"));
    }

    // The partitions of the system whose fonts (hardware_files) and font configuration (font_config) are filtered
    @Test
    public void fontPartitionsAreTheSame() throws Exception {
        Globals files = load("hardware_files");
        Globals config = load("font_config");
        for (String partition : new String[]{"system", "product", "system_ext", "vendor", "odm", "oem", "my_bigball",
                "data", "apex", "mnt", "sdcard", "my"})
            assertEquals(partition, run(files, "tostring(brandfont('/" + partition + "/fonts/SamsungOne.ttf'))"),
                    run(config, "tostring(configpath('/" + partition + "/etc/fonts.xml'))"));
    }

    // The files of /sys which do not exist for some group (hardware_files), the others for none
    @Test
    public void hardwareFiles() throws Exception {
        // The folders named after apps depend on the apps installed, see FileScriptsTest.foldersOfHiddenAppsDoNotExist
        Globals files = Scripts.load("hardware_files", STUBS + "\n" +
                "function hiddenapp(param, name) return false end\n" +
                "function grouphook(group)\n" +
                "  return { getGroup = function(self) return group end,\n" +
                "    getClassName = function(self) return 'libcore.io.BlockGuardOs' end,\n" +
                "    getMethodName = function(self) return 'open' end,\n" +
                "    getReturnType = function(self) return nil end }\n" +
                "end");
        String[] groups = {"Read.Identifiers", "Use.Tracking", "Read.Biometrics", "Read.Network", "Read.Debugging",
                "Read.Features", "Get.Applications"};
        String[] hidden = {
                "/sys/devices/system/chip-id/unique_id", "/sys/devices/system/chip-id/lot_id",
                "/sys/devices/system/chip-id/lot_id2", "/sys/devices/system/chip-id",
                "/sys/devices/system/chip-id/other",
                "/sys/bus/mmc/devices/mmc0:0001/cid", "/sys/bus/mmc/devices/mmc0:0001/serial",
                "/sys/bus/mmc/devices/mmc0:0001/date", "/sys/bus/mmc/devices/mmc0:0001/manfid",
                "/sys/bus/mmc/devices/mmc0:0001/oemid", "/sys/bus/mmc/devices/mmc0:0001/name",
                "/sys/class/sec/sdinfo/data",
                "/sys/class/scsi_host/host0/unique_number",
                "/sys/devices/platform/13100000.ufs/host0/scsi_host/host0/unique_number",
                "/sys/class/scsi_host/host0/man_id",
                "/sys/devices/platform/13100000.ufs/string_descriptors/serial_number",
                "/sys/devices/platform/13100000.ufs/string_descriptors/product_name",
                "/sys/devices/platform/13100000.ufs/string_descriptors/manufacturer_name",
                "/sys/devices/platform/13100000.ufs/string_descriptors/oem_id",
                "/sys/class/sensors/light_sensor/light_cal",
                "/sys/class/sec/tsp", "/sys/class/sec/tsp/cmd", "/sys/class/sec/tsp/fod_info",
                "/sys/class/sec/tsp/fod_pos", "/sys/class/fingerprint/fingerprint",
                "/sys/class/fingerprint/fingerprint/name",
                "/proc/self/root/sys/devices/system/chip-id/unique_id",
                "/proc/net/arp", "/proc/net/route", "/proc/self/net/if_inet6", "/proc/1/net/dev",
                "/proc/1/task/1/net/fib_trie",
                "/sys/devices/soc0/serial_number", "/sys/devices/soc0/soc_id", "/sys/devices/soc0",
                "/sys/bus/soc/devices/soc0/family", "/sys/block/sda/device/model", "/sys/class/block/sdb/device/vendor",
                "/sys/block/sda/device/rev", "/sys/devices/platform/soc/1d84000.ufshc/host0/target0:0:0/0:0:0:0/model",
                "/proc/scsi/scsi", "/proc/bus/input/devices", "/sys/class/camera/rear/rear_camfw",
                "/system/bin/su", "/system/xbin/su", "/sbin/su", "/su/bin/su", "/system/app/Superuser.apk",
                "/system/bin/magisk", "/debug_ramdisk/magisk", "/data/adb/magisk.db", "/proc/self/root/system/xbin/su",
                "/dev/socket/adbd",
                "/system/framework/edxp.jar", "/system/lib/libriru_edxp.so",
                "/vendor/etc/permissions/android.hardware.bluetooth.xml",
                "/product/etc/permissions/carrierwifi.xml", "/system/etc/sysconfig/google.xml",
                "/system/etc/permissions/privapp-permissions-meta.xml",
                "/sys/devices/system/cpu/cpu0/cpufreq/scaling_cur_freq", "/sys/devices/system/cpu/cpu3/cache/index0/size",
                "/sys/devices/system/cpu/cpu8", "/sys/devices/system/cpu/cpu9/online",
                "/sys/devices/system/cpu/cpu10", "/sys/devices/system/cpu/cpu127/online"};
        String[] stay = {
                "/sys/devices/system/cpux/online", "/sys/devices/system/cpu", "/sys/devices/system/cpu/cpu0",
                "/sys/devices/system/cpu/cpu7", "/sys/devices/system/cpu/cpu7/online", "/sys/devices/system/cpu/cpu3/topology/core_id",
                "/sys/devices/system/cpu/modalias",
                "/sys/class/sec/tspx",
                "/sys/bus/mmc/devices/mmc0:0001/cidx", "/sys/class/fingerprint/fingerprintx",
                "/sys/devices/system/chip-idx/unique_id", "/sys/class/scsi_host/host0/unique_id",
                "/sys/devices/platform/13100000.ufs/string_descriptors/product_revision",
                "/proc/sys/net/ipv4/ip_forward", "/proc/meminfo", "/proc/netx/arp",
                "/sys/devices/platform/soc/1d84000.ufshc", "/sys/block/sda/size", "/sys/block/sda/device/queue_depth",
                "/proc/bus/input/handlers", "/proc/cpuinfo", "/system/bin/sh", "/system/bin/sudo", "/sdcard/su",
                "/dev/socket/adbdx", "/dev/socket/zygote",
                "/data/user/0/com.termux/files/usr/bin/su", "/system/xbin/sum", "/system/etc/hosts",
                "/system/etc/permissionsx", "/system/etc/permissions", "/system/etc/permissions/platform.xml",
                // The folder of the feature files of the vendor, with the file of Wi-Fi, which features shows
                "/vendor/etc/permissions", "/vendor/etc/permissions/android.hardware.wifi.xml",
                "/system/bin/app_process64", "/system/lib64/libart.so"};
        // Each file of a sample which does not exist is hidden for a group at least, the others for none
        for (String[] paths : new String[][]{hidden, stay})
            for (String path : paths) {
                boolean any = false;
                for (String group : groups) {
                    any |= "true".equals(run(files, "tostring(hidden(grouphook('" + group + "'), '" + path + "'))"));
                }
                assertEquals(path, paths == hidden, any);
            }
    }

    // The files which opening hides (contentresolver_open) are of providers whose queries are hidden for the same
    // variant (contentresolver_query); the voicemails are of the variant mmssms for opening, of voicemail for queries,
    // and the copies of the sounds of the settings provider are of the sounds its settings name no more for the variant
    // (settingssecure_getstring)
    @Test
    public void openedProvidersAreQueried() throws Exception {
        Globals query = Scripts.load("contentresolver_query", STUBS + "\n" +
                "luajava = { newInstance = function(name, columns) return 'fake' end }\n" +
                "function cursorof()\n" +
                "  return { getColumnNames = function(self) return {} end, close = function(self) end }\n" +
                "end\n" +
                "function uriof(authority)\n" +
                "  return { getAuthority = function(self) return authority end,\n" +
                "    getPath = function(self) return '/data/1' end }\n" +
                "end");
        Matcher pair = Pattern.compile("\\(name == '([^']*)' and authority == '([^']*)'\\)")
                .matcher(Scripts.function("contentresolver_open", "restricts"));
        Globals settings = load("settingssecure_getstring");
        int pairs = 0;
        while (pair.find()) {
            String authority = pair.group(2);
            if ("settings".equals(authority)) {
                for (String sound : new String[]{"ringtone", "notification_sound", "alarm_alert"})
                    assertEquals(sound, "true nil", Scripts.run(settings, "local changed, fake = fakesetting(nil, '" + pair.group(1) +
                            "', '" + sound + "', 'content://media/internal/audio/media/36')\n" +
                            "return tostring(changed) .. ' ' .. tostring(fake)").arg1().tojstring());
                pairs++;
                continue;
            }
            String name = ("com.android.voicemail".equals(authority) ? "voicemail" : pair.group(1));
            assertEquals(name + " " + authority, "true", run(query, "tostring(after(hookof('ContentResolver.query/" +
                    name + "'), paramof(cursorof(), { uriof('" + authority + "') }, {})))"));
            pairs++;
        }
        assertEquals(6, pairs);
    }

    // The advertising id of Play services, its app set id and the ids of AdServices are zeros
    @Test
    public void advertisingId() throws Exception {
        assertEquals(constantOf("adid_service", "ZEROS"),
                "'" + run(load("advertisingidclient$info_getid"), "fakeof('AppSetIdInfo.getId', 'getId', 'real')") + "'");
        assertEquals(constantOf("adid_service", "ZEROS"), constantOf("adservices_id", "ZERO"));
    }

    // The install times of other apps (ms) and the times of the folders of the storage (s) are the same time
    @Test
    public void installTimeIsTheTimeOfFolders() throws Exception {
        assertEquals(Long.parseLong(constantOf("storage_times", "FAKE")) * 1000,
                Long.parseLong(constantOf("packageinfo_createfromparcel", "FAKE")));
    }

    // The value of a constant of a script, like local NAME = 1 or local NAME = 'a', as it is written
    private static String constantOf(String script, String name) throws Exception {
        Matcher constant = Pattern.compile("\nlocal " + name + " = ('[^']*'|\\d+)\n").matcher(Scripts.read(script).replace("\r\n", "\n"));
        assertTrue(script + " " + name, constant.find());
        return constant.group(1);
    }
}
