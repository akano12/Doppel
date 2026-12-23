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

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.nio.file.Files;
import java.util.HashSet;
import java.util.Set;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

// The mobile operator chosen in Fake values (setting sim.operator), which the getters, the system properties, the texts
// and the broadcasts of the operator get instead of the test network
public class OperatorChoiceTest {
    // As Android resolves a SIM of Telekom.de: carrier 3 (Telekom) by its name, 2395 by its codes alone
    private static final String TELEKOM = "262\t01\tde\t3\t2395\tTelekom\tTelekom.de";

    private static final String STUBS = String.join("\n",
            "SETTING = nil",
            "SIM = '310260'",
            "function hookof(method, class, name)",
            "  return { getMethodName = function(self) return method end,",
            "    getClassName = function(self) return class or 'android.telephony.TelephonyManager' end,",
            "    getName = function(self) return name or 'TelephonyManager.' .. method end }",
            "end",
            "function paramof(result)",
            "  return { result = result,",
            "    getResult = function(self) return self.result end,",
            "    setResult = function(self, value) self.result = value end,",
            "    getSetting = function(self, name) assert(name == 'sim.operator', name) return SETTING end,",
            "    getThis = function(self) return { getSimOperator = function() return SIM end,",
            "      getMccString = function() return string.sub(SIM, 1, 3) end } end,",
            "    unhooked = function(self, fn) return fn() end }",
            "end",
            "function fake(method, result, class, name)",
            "  local param = paramof(result)",
            "  after(hookof(method, class, name), param)",
            "  return param.result",
            "end");

    private static Globals load(String script, String setting) throws Exception {
        Globals globals = Scripts.load(script, STUBS);
        Scripts.run(globals, "SETTING = " + (setting == null ? "nil" : "'" + setting + "'"));
        return globals;
    }

    private static String fake(Globals globals, String method, String result) {
        return Scripts.run(globals, "return tostring(fake('" + method + "', " + result + "))").arg1().tojstring();
    }

    private static String fake(Globals globals, String method, String result, String className) {
        return Scripts.run(globals, "return tostring(fake('" + method + "', " + result + ", '" + className + "'))")
                .arg1().tojstring();
    }

    @Test
    public void gettersAreOfTheOperator() throws Exception {
        Globals globals = load("test_network", TELEKOM);
        for (String method : new String[]{"getSimOperator", "getNetworkOperator", "getRegisteredPlmn"})
            assertEquals(method, "26201", fake(globals, method, "'310260'"));
        assertEquals("262", fake(globals, "getMccString", "'310'"));
        assertEquals("01", fake(globals, "getMncString", "'260'"));
        assertEquals("262", fake(globals, "getMcc", "310"));
        assertEquals("1", fake(globals, "getMnc", "260"));
        for (String method : new String[]{"getSimCountryIso", "getNetworkCountryIso"})
            assertEquals(method, "de", fake(globals, method, "'us'"));
        for (String method : new String[]{"getSimOperatorName", "getNetworkOperatorName"})
            assertEquals(method, "Telekom.de", fake(globals, method, "'T-Mobile'"));
        // The carrier ids and name Android resolves, also for a real carrier which Android does not know
        for (String id : new String[]{"1", "-1"}) {
            assertEquals("3", fake(globals, "getSimCarrierId", id));
            assertEquals("3", fake(globals, "getSimSpecificCarrierId", id));
            assertEquals("2395", fake(globals, "getCarrierIdFromSimMccMnc", id));
        }
        for (String name : new String[]{"'T-Mobile - US'", "nil"}) {
            assertEquals("Telekom", fake(globals, "getSimCarrierIdName", name));
            assertEquals("Telekom", fake(globals, "getSimSpecificCarrierIdName", name));
        }
        // Without a SIM the values stay empty
        Scripts.run(globals, "SIM = ''");
        assertEquals("", fake(globals, "getSimOperator", "''"));
        assertEquals("-1", fake(globals, "getSimCarrierId", "-1"));
        assertEquals("nil", fake(globals, "getSimCarrierIdName", "nil"));
    }

    // An operator of which Android has no carrier gets the unknown carrier, without a name, like Android gives it
    @Test
    public void unknownCarrier() throws Exception {
        Globals globals = load("test_network", "262\t43\tde\t-1\t-1\t\tLycamobile");
        assertEquals("-1", fake(globals, "getSimCarrierId", "1"));
        assertEquals("-1", fake(globals, "getCarrierIdFromSimMccMnc", "1"));
        assertEquals("nil", fake(globals, "getSimCarrierIdName", "'T-Mobile - US'"));
        assertEquals("nil", fake(globals, "getSimSpecificCarrierIdName", "'T-Mobile - US'"));
        assertEquals("26243", fake(globals, "getSimOperator", "'310260'"));
        assertEquals("Lycamobile", fake(globals, "getSimOperatorName", "'T-Mobile'"));
        // The subscription has the unknown carrier too
        assertEquals("-1", fake(globals, "getCarrierId", "1", "android.telephony.SubscriptionInfo"));
    }

    // Without an operator, or with a value which is not one, the test network stays
    @Test
    public void testNetworkWithoutAChoice() throws Exception {
        // Also the values of the first version, separated by commas, and an unknown carrier with a name or the other
        // way round, which no SIM has
        for (String setting : new String[]{null, "", "26201", "262,01,de,2395,Telekom.de", "262\t01\tde\t3\tTelekom.de",
                "262\t1\tde\t3\t2395\tTelekom\tTelekom.de", "262\t01\tDE\t3\t2395\tTelekom\tTelekom.de",
                "262\t01\tde\tx\t2395\tTelekom\tTelekom.de", "262\t01\tde\t3\t2395\tTelekom\t ",
                "262\t01\tde\t-1\t2395\tTelekom\tTelekom.de", "262\t01\tde\t3\t2395\t\tTelekom.de"}) {
            Globals globals = load("test_network", setting);
            assertEquals(String.valueOf(setting), "00101", fake(globals, "getSimOperator", "'310260'"));
            assertEquals(String.valueOf(setting), "unknown", fake(globals, "getSimOperatorName", "'T-Mobile'"));
        }
    }

    @Test
    public void propertiesAreOfTheOperator() throws Exception {
        Globals globals = load("systemproperties_get", TELEKOM);
        Varargs values = Scripts.run(globals, "local param = paramof(nil)\n" +
                "return operatorvalue(param, 'gsm.sim.operator.numeric'), operatorvalue(param, 'gsm.operator.alpha'),\n" +
                "  operatorvalue(param, 'gsm.sim.operator.iso-country'), operator(param, 'gsm.operator.numeric', ',310260')");
        assertEquals("26201", values.arg(1).tojstring());
        assertEquals("Telekom.de", values.arg(2).tojstring());
        assertEquals("de", values.arg(3).tojstring());
        assertEquals(",26201", values.arg(4).tojstring());
        Globals test = load("systemproperties_get", null);
        assertEquals("00101", Scripts.run(test, "return operatorvalue(paramof(nil), 'gsm.operator.numeric')").arg1().tojstring());
    }

    // The texts of a service state and a subscription name the operator chosen too
    @Test
    public void textsAreOfTheOperator() throws Exception {
        Globals globals = load("operator_tostring", TELEKOM);
        String state = Scripts.run(globals, "return fake('toString', '{mVoiceRegState=0, mOperatorAlphaLong=T-Mobile, " +
                "mOperatorAlphaShort=T-Mobile, isManualNetworkSelection=false}', 'android.telephony.ServiceState', " +
                "'ServiceState.toString')").arg1().tojstring();
        assertTrue(state, state.contains("mOperatorAlphaLong=Telekom.de, mOperatorAlphaShort=Telekom.de,"));
        String subscription = Scripts.run(globals, "return fake('toString', '{id=1 carrierId=1839 displayName=T-Mobile " +
                "carrierName=T-Mobile nameSource=0 countryIso=us isEmbedded=false}', 'android.telephony.SubscriptionInfo', " +
                "'SubscriptionInfo.toString')").arg1().tojstring();
        assertTrue(subscription, subscription.contains("carrierId=3 displayName=Telekom.de carrierName=Telekom.de"));
        assertTrue(subscription, subscription.contains("countryIso=de "));
        String plmn = Scripts.run(globals, "return fake('toString', '{id=1 mcc=310 mnc=260 countryIso=us ehplmns=[] " +
                "hplmns=[] subscriptionType=0}', 'android.telephony.SubscriptionInfo', 'SubscriptionInfo.toString/plmn')")
                .arg1().tojstring();
        assertTrue(plmn, plmn.contains("mcc=262 mnc=01 countryIso"));
    }

    // The codes of the configuration of the app, as Configuration.mcc and mnc: of the operator, else of the test network;
    // without a SIM they stay 0, an MNC of 00 is MNC_ZERO
    @Test
    public void configurationIsOfTheOperator() throws Exception {
        String run = "local c = { mcc = 310, mnc = 260 }\n" +
                "local param = paramof(c)\n" +
                "local changed, old, new = after(hookof(nil, 'android.content.res.Configuration'), param)\n" +
                "return changed, c.mcc, c.mnc, old, new";
        Varargs test = Scripts.run(load("configuration_createfromparcel", null), run);
        assertTrue(test.arg1().toboolean());
        assertEquals(1, test.arg(2).toint());
        assertEquals(1, test.arg(3).toint());
        assertEquals("310 260", test.arg(4).tojstring());
        assertEquals("1 1", test.arg(5).tojstring());

        Varargs telekom = Scripts.run(load("configuration_createfromparcel", TELEKOM), run);
        assertEquals(262, telekom.arg(2).toint());
        assertEquals(1, telekom.arg(3).toint());

        Varargs zero = Scripts.run(load("configuration_createfromparcel",
                "460\t00\tcn\t1435\t1435\tChina Mobile\tCHINA MOBILE"), run);
        assertEquals(460, zero.arg(2).toint());
        assertEquals(0xffff, zero.arg(3).toint());

        // Codes which are the fake already, and no SIM, stay
        Varargs same = Scripts.run(load("configuration_createfromparcel", TELEKOM),
                "local c = { mcc = 262, mnc = 1 }\nreturn after(hookof('CREATOR:createFromParcel', 'android.content.res.Configuration'), paramof(c))");
        assertFalse(same.arg1().toboolean());
        Varargs none = Scripts.run(load("configuration_createfromparcel", TELEKOM),
                "local c = { mcc = 0, mnc = 0 }\nreturn after(hookof('CREATOR:createFromParcel', 'android.content.res.Configuration'), paramof(c)), c.mcc, c.mnc");
        assertFalse(none.arg1().toboolean());
        assertEquals(0, none.arg(2).toint());
        assertEquals(0, none.arg(3).toint());
    }

    // The configuration the resources get, like the one of the launch, which is made before the hooks are there: a copy
    // with the codes of the operator, the caller keeps its own; not of a parcel, and without a SIM it stays
    @Test
    public void resourcesGetTheCodesOfTheOperator() throws Exception {
        String run = "local real = luajava\n" +
                "luajava = { newInstance = function(class, from)\n" +
                "  assert(class == 'android.content.res.Configuration')\n" +
                "  return { mcc = from.mcc, mnc = from.mnc } end }\n" +
                "local function update(method, c)\n" +
                "  local param = paramof(nil)\n" +
                "  param.args = { [0] = c }\n" +
                "  param.getArgument = function(self, i) return self.args[i] end\n" +
                "  param.setArgument = function(self, i, v) self.args[i] = v end\n" +
                "  local changed, old, new = before(hookof(method, 'android.content.res.ResourcesImpl'), param)\n" +
                "  return changed, param.args[0].mcc, param.args[0].mnc, c.mcc, c.mnc, param.args[0] ~= c\n" +
                "end\n" +
                "local a = { update('updateConfiguration', { mcc = 310, mnc = 260 }) }\n" +
                "local b = { update('updateConfigurationImpl', { mcc = 310, mnc = 260 }) }\n" +
                "local c = { update('updateConfiguration', { mcc = 0, mnc = 0 }) }\n" +
                "local d = before(hookof('CREATOR:createFromParcel', 'android.content.res.Configuration'), paramof(nil))\n" +
                "luajava = real\n" +
                "return a[1], a[2], a[3], a[4], a[5], a[6], b[1], b[2], c[1], d";
        Varargs result = Scripts.run(load("configuration_createfromparcel", TELEKOM), run);
        assertTrue(result.arg(1).toboolean());
        assertEquals(262, result.arg(2).toint());
        assertEquals(1, result.arg(3).toint());
        assertEquals(310, result.arg(4).toint());
        assertEquals(260, result.arg(5).toint());
        assertTrue(result.arg(6).toboolean());
        assertTrue(result.arg(7).toboolean());
        assertEquals(262, result.arg(8).toint());
        assertFalse(result.arg(9).toboolean());
        assertFalse(result.arg(10).toboolean());
    }

    // Once when the hooks are installed, the resources of the system and of the app, made before with the configuration of
    // the launch, get the codes, as a copy; the field stays
    @Test
    public void resourcesMadeBeforeGetTheCodes() throws Exception {
        String run = "local real = luajava\n" +
                "local function resourcesof(mcc, mnc)\n" +
                "  return { config = { mcc = mcc, mnc = mnc }, getConfiguration = function(self) return self.config end,\n" +
                "    updateConfiguration = function(self, copy, metrics) assert(copy ~= self.config) self.config = copy end }\n" +
                "end\n" +
                "local system, app = resourcesof(310, 260), resourcesof(262, 1)\n" +
                "luajava = { newInstance = function(class, from) return { mcc = from.mcc, mnc = from.mnc } end,\n" +
                "  bindClass = function(name) assert(name == 'android.content.res.Resources')\n" +
                "    return { getSystem = function(self) return system end } end }\n" +
                "local param = paramof(system)\n" +
                "param.getApplicationContext = function(self) return { getResources = function(self) return app end } end\n" +
                "local changed = after(hookof('#mSystem', 'android.content.res.Resources'), param)\n" +
                "luajava = real\n" +
                "return changed, system.config.mcc, system.config.mnc, app.config.mcc, app.config.mnc, param.result == system";
        Varargs result = Scripts.run(load("configuration_createfromparcel", TELEKOM), run);
        assertFalse(result.arg(1).toboolean());
        assertEquals(262, result.arg(2).toint());
        assertEquals(1, result.arg(3).toint());
        assertEquals(262, result.arg(4).toint());
        assertEquals(1, result.arg(5).toint());
        assertTrue(result.arg(6).toboolean());
    }

    // An installed copy of Downloads of the definition of the configuration, which is built in now, is no definition of
    // its own anymore; the built-in one as its user edited it, which has no version, is, and so are others
    @Test
    public void copyOfDownloadsIsAdopted() throws Exception {
        org.json.JSONObject copy = new org.json.JSONObject()
                .put("collection", "Privacy").put("name", "Configuration.createFromParcel").put("version", 5);
        assertTrue(XDatabase.isAdopted(copy));
        assertTrue(XDatabase.isAdopted(new org.json.JSONObject(copy.toString()).put("version", 1)));
        assertFalse(XDatabase.isAdopted(new org.json.JSONObject(copy.toString()).put("version", 6)));
        assertFalse(XDatabase.isAdopted(new org.json.JSONObject(copy.toString()).put("version", 0)));
        assertFalse(XDatabase.isAdopted(new org.json.JSONObject(copy.toString()).put("collection", "Mine")));
        assertFalse(XDatabase.isAdopted(new org.json.JSONObject(copy.toString()).put("name", "Intent.createFromParcel")));
    }

    // The scripts read the setting alike, by a copy of one function
    @Test
    public void scriptsReadTheSettingAlike() throws Exception {
        String chosen = Scripts.function("test_network", "chosen");
        for (String script : new String[]{"systemproperties_get", "operator_tostring", "intent_createfromparcel",
                "configuration_createfromparcel"})
            assertEquals(script, chosen, Scripts.function(script, "chosen"));
    }

    // Each line of the list is an operator, of its codes once and no fixed line, which is a value the scripts take; its
    // country has a name
    @Test
    public void operatorsAreValues() throws Exception {
        File file = new File("src/main/res/raw/operators.tsv");
        Operators.Table table;
        try (InputStream input = new FileInputStream(file)) {
            table = Operators.INSTANCE.read(input);
        }
        long lines = Files.readAllLines(file.toPath()).stream().filter(line -> !line.startsWith("#")).count();
        assertEquals(lines, table.getOperators().size());
        assertTrue(table.getOperators().size() > 1000);
        Set<String> seen = new HashSet<>();
        for (Operators.Operator operator : table.getOperators()) {
            String value = operator.getValue();
            assertTrue(value, seen.add(operator.getMcc() + operator.getMnc()));
            Operators.Operator parsed = Operators.INSTANCE.parse(value);
            assertNotNull(value, parsed);
            assertEquals(value, parsed.getValue());
            assertFalse(value, table.getNames().get(operator.getCountry()).trim().isEmpty());
            // No fixed lines, which have no SIM
            assertFalse(value, operator.getName().startsWith("Fix Line"));
            // A carrier name for a known carrier only, like Android gives it
            assertEquals(value, operator.getCarrierId() == -1, operator.getCarrierName().isEmpty());
        }
        // The scripts take them, of a sample, as loading the script for each takes long
        for (int i = 0; i < table.getOperators().size(); i += 37) {
            Operators.Operator operator = table.getOperators().get(i);
            String value = operator.getValue();
            Globals globals = load("test_network", value);
            assertEquals(value, operator.getMcc() + operator.getMnc(), fake(globals, "getSimOperator", "'00000'"));
            assertEquals(value, String.valueOf(operator.getCarrierId()), fake(globals, "getSimCarrierId", "1"));
            assertEquals(value, String.valueOf(operator.getCodesCarrierId()),
                    fake(globals, "getCarrierIdFromSimMccMnc", "1"));
            assertEquals(value, operator.getCarrierId() == -1 ? "nil" : operator.getCarrierName(),
                    fake(globals, "getSimCarrierIdName", "'T-Mobile - US'"));
        }
    }
}
