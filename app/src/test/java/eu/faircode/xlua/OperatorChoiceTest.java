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
    private static final String TELEKOM = "262,01,de,2395,Telekom.de";

    private static final String STUBS = String.join("\n",
            "SETTING = nil",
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
        for (String method : new String[]{"getSimOperatorName", "getNetworkOperatorName", "getSimCarrierIdName"})
            assertEquals(method, "Telekom.de", fake(globals, method, "'T-Mobile'"));
        // The carrier id of the carrier database of Android
        assertEquals("2395", fake(globals, "getSimCarrierId", "1"));
        // Without a SIM the values stay empty
        assertEquals("", fake(globals, "getSimOperator", "''"));
        assertEquals("-1", fake(globals, "getSimCarrierId", "-1"));
    }

    // An operator of which Android has no carrier gets the unknown carrier
    @Test
    public void unknownCarrier() throws Exception {
        Globals globals = load("test_network", "999,99,xx,-1,Nobody");
        assertEquals("-1", fake(globals, "getSimCarrierId", "1"));
        assertEquals("99999", fake(globals, "getSimOperator", "'310260'"));
    }

    // Without an operator, or with a value which is not one, the test network stays
    @Test
    public void testNetworkWithoutAChoice() throws Exception {
        for (String setting : new String[]{null, "", "26201", "262,01,de,Telekom.de", "262,1,de,2395,Telekom.de",
                "262,01,DE,2395,Telekom.de", "262,01,de,x,Telekom.de", "262,01,de,2395, "}) {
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
        assertTrue(subscription, subscription.contains("carrierId=2395 displayName=Telekom.de carrierName=Telekom.de"));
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

        Varargs zero = Scripts.run(load("configuration_createfromparcel", "460,00,cn,1435,CHINA MOBILE"), run);
        assertEquals(460, zero.arg(2).toint());
        assertEquals(0xffff, zero.arg(3).toint());

        // Codes which are the fake already, and no SIM, stay
        Varargs same = Scripts.run(load("configuration_createfromparcel", TELEKOM),
                "local c = { mcc = 262, mnc = 1 }\nreturn after(nil, paramof(c))");
        assertFalse(same.arg1().toboolean());
        Varargs none = Scripts.run(load("configuration_createfromparcel", TELEKOM),
                "local c = { mcc = 0, mnc = 0 }\nreturn after(nil, paramof(c)), c.mcc, c.mnc");
        assertFalse(none.arg1().toboolean());
        assertEquals(0, none.arg(2).toint());
        assertEquals(0, none.arg(3).toint());
    }

    // An installed copy of Downloads of the definition of the configuration, which is built in now, is no definition of
    // its own anymore; one its user made of a higher version is, and so are others
    @Test
    public void copyOfDownloadsIsAdopted() throws Exception {
        org.json.JSONObject copy = new org.json.JSONObject()
                .put("collection", "Privacy").put("name", "Configuration.createFromParcel").put("version", 5);
        assertTrue(XDatabase.isAdopted(copy));
        assertTrue(XDatabase.isAdopted(new org.json.JSONObject(copy.toString()).put("version", 1)));
        assertFalse(XDatabase.isAdopted(new org.json.JSONObject(copy.toString()).put("version", 6)));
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
        }
        // The scripts take them, of a sample, as loading the script for each takes long
        for (int i = 0; i < table.getOperators().size(); i += 37) {
            Operators.Operator operator = table.getOperators().get(i);
            String value = operator.getValue();
            Globals globals = load("test_network", value);
            assertEquals(value, operator.getMcc() + operator.getMnc(), fake(globals, "getSimOperator", "'00000'"));
            assertEquals(value, String.valueOf(operator.getCarrierId()), fake(globals, "getSimCarrierId", "1"));
        }
    }
}
