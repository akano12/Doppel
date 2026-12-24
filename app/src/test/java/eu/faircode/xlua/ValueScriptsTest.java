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
import org.luaj.vm2.LuaValue;
import org.luaj.vm2.Varargs;
import org.luaj.vm2.lib.jse.CoerceJavaToLua;
import org.luaj.vm2.lib.jse.CoerceLuaToJava;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

// The small scripts of ids, values, arguments and the SDKs of apps, which before had no test, with Lua stand-ins
// for the hook, the parameter and the Android objects, like LocationScriptTest; luajava is a stand-in where
// the script makes Android objects, which are stubs in unit tests
public class ValueScriptsTest {
    private static final String STUBS = String.join("\n",
            "function hookof(method, class, count, name)",
            "  return { getMethodName = function(self) return method end, getName = function(self) return name or method end,",
            "    getClassName = function(self) return class end,",
            "    getParameterTypes = function(self) return { length = count or 0, (count or 0) > 0 and 'int' or nil } end }",
            "end",
            "settings = {}",
            "values = setmetatable({}, { __mode = 'k' })",
            "function paramof(result, args, this, exception)",
            "  return { result = result, args = args or {}, set = false,",
            "    getResult = function(self) return self.result end,",
            "    setResult = function(self, value) self.result = value self.set = true end,",
            "    getArgument = function(self, index) return self.args[index] end,",
            "    setArgument = function(self, index, value) self.args[index] = value self.set = true end,",
            "    getThis = function(self) return this end,",
            "    getException = function(self) return exception end,",
            "    getSetting = function(self, name) return settings[name] end,",
            "    getPackageName = function(self) return 'com.example' end,",
            "    getApplicationContext = function(self) return 'context' end,",
            "    findClass = function(self, name) return name end,",
            "    putValue = function(self, name, value, scope)",
            "      values[scope] = values[scope] or {} values[scope][name] = value end,",
            "    getValue = function(self, name, scope) return values[scope] and values[scope][name] end,",
            "    unhooked = function(self, fn) unhooked = true local value = fn() unhooked = false return value end }",
            "end",
            // Runs after() or before() and returns whether restricted, whether set and the result
            "function after_(hook, param) return after(hook, param), param.set, param.result end",
            "function before_(hook, param) return before(hook, param), param.set, param.result end");

    private static Globals load(String script) throws Exception {
        return Scripts.load(script, Scripts.ARRAYOF + "\n" + STUBS);
    }

    private static void check(Globals globals, String lua, boolean restricted, boolean set, String result) {
        Varargs varargs = Scripts.run(globals, lua);
        assertEquals(lua, restricted, varargs.arg(1).toboolean());
        assertEquals(lua, set, varargs.arg(2).toboolean());
        assertEquals(lua, result, varargs.arg(3).isnil() ? null : varargs.arg(3).tojstring());
    }

    // The exception of PhoneInterfaceManager.getPrimaryImei of Android 14 to 17 when no phone has a primary IMEI
    private static final String UNSUPPORTED = "java.lang.UnsupportedOperationException: Operation not supported";

    // getImei and getMeid give their own id whatever the phone type, like Android when the modem reports both, also on a
    // tablet without voice (phone type 0); getDeviceId the kind of id Android gives, an IMEI of 15 digits or an MEID of
    // 14, also of a CDMA phone which gives the IMEI, and none for an ESN; nothing without a setting
    @Test
    public void deviceIdOfItsKind() throws Exception {
        Globals globals = load("value_device_id");
        Scripts.run(globals, "gsm = { getPhoneType = function(self) return 1 end }\n" +
                "cdma = { getPhoneType = function(self) return 2 end }\n" +
                "tablet = { getPhoneType = function(self) return 0 end }\n" +
                "settings['value.imei'] = 'fake-imei' settings['value.meid'] = 'fake-meid'");
        String imei = "'490154203237518'";
        String meid = "'A0000049FBC2A1'";
        String esn = "'8099A1B2'";
        for (String[] c : new String[][]{
                {"gsm", "getImei", imei, "fake-imei"}, {"gsm", "getPrimaryImei", imei, "fake-imei"},
                {"gsm", "getMeid", meid, "fake-meid"}, {"cdma", "getImei", imei, "fake-imei"},
                {"cdma", "getPrimaryImei", imei, "fake-imei"}, {"cdma", "getMeid", meid, "fake-meid"},
                {"tablet", "getImei", imei, "fake-imei"}, {"tablet", "getMeid", meid, "fake-meid"},
                {"tablet", "getPrimaryImei", imei, "fake-imei"}, {"tablet", "getDeviceIdDs", imei, "fake-imei"},
                {"gsm", "getDeviceId", imei, "fake-imei"}, {"gsm", "getDeviceIdGemini", imei, "fake-imei"},
                {"gsm", "getDeviceIdDs", imei, "fake-imei"}, {"cdma", "getDeviceId", meid, "fake-meid"},
                {"cdma", "getDeviceIdGemini", meid, "fake-meid"}, {"cdma", "getDeviceId", imei, "fake-imei"},
                {"gsm", "getDeviceId", meid, "fake-meid"}, {"tablet", "getDeviceId", imei, "fake-imei"},
                {"cdma", "getDeviceId", esn, null}})
            check(globals, "return after_(hookof('" + c[1] + "'), paramof(" + c[2] + ", {}, " + c[0] + "))", true, true, c[3]);

        // A MEID alone is no IMEI on any phone type: the primary IMEI throws like on a device without one
        Scripts.run(globals, "settings['value.imei'] = nil");
        for (String[] c : new String[][]{
                {"gsm", "getDeviceId", imei, null}, {"tablet", "getDeviceId", imei, null},
                {"cdma", "getDeviceId", meid, "fake-meid"}, {"cdma", "getImei", imei, null},
                {"tablet", "getPrimaryImei", imei, UNSUPPORTED}, {"gsm", "getMeid", meid, "fake-meid"}})
            check(globals, "return after_(hookof('" + c[1] + "'), paramof(" + c[2] + ", {}, " + c[0] + "))", true, true, c[3]);
        Scripts.run(globals, "settings['value.imei'] = 'fake-imei'");

        // The fake already, like getImei() calling the hooked getImei(slot): not reported twice, also a value set
        // which is not of the kind of the id
        check(globals, "return after_(hookof('getImei'), paramof('fake-imei', {}, gsm))", false, false, "fake-imei");
        check(globals, "return after_(hookof('getDeviceId'), paramof('fake-meid', {}, cdma))", false, false, "fake-meid");

        // An empty or all-zero id, which Android gives when the modem has no such id (an IMEI on every version, an
        // all-zero MEID up to 11 and an empty one up to 10), stays as it is when a fake of its kind is set; an empty
        // one of getDeviceId is of the IMEI, like getDeviceId of a GSM phone, else it would disagree with getImei
        String zeroImei = "000000000000000";
        String zeroMeid = "00000000000000";
        for (String[] c : new String[][]{{"gsm", "getMeid", ""}, {"gsm", "getMeid", zeroMeid},
                {"cdma", "getImei", ""}, {"gsm", "getImei", zeroImei}, {"cdma", "getPrimaryImei", zeroImei},
                {"gsm", "getDeviceId", ""}, {"gsm", "getDeviceId", zeroImei}})
            check(globals, "return after_(hookof('" + c[1] + "'), paramof('" + c[2] + "', {}, " + c[0] + "))", false, false, c[2]);
        // With a fake of the other kind only, it is gone like any other id
        Scripts.run(globals, "settings['value.meid'] = nil");
        check(globals, "return after_(hookof('getMeid'), paramof('" + zeroMeid + "', {}, gsm))", true, true, null);
        check(globals, "return after_(hookof('getDeviceId'), paramof('', {}, gsm))", false, false, "");
        Scripts.run(globals, "settings['value.meid'] = 'fake-meid' settings['value.imei'] = nil");
        check(globals, "return after_(hookof('getImei'), paramof('" + zeroImei + "', {}, gsm))", true, true, null);
        check(globals, "return after_(hookof('getDeviceId'), paramof('', {}, gsm))", true, true, null);
        check(globals, "return after_(hookof('getMeid'), paramof('" + zeroMeid + "', {}, gsm))", false, false, zeroMeid);

        // Without a setting the real id is gone, also an empty or all-zero one, like on a device without a modem;
        // no id and no setting stays
        Scripts.run(globals, "settings = {}");
        for (String[] c : new String[][]{{"getImei", imei}, {"getMeid", meid}, {"getDeviceId", imei}, {"getDeviceId", meid},
                {"getImei", "'" + zeroImei + "'"}, {"getImei", "''"}, {"getMeid", "'" + zeroMeid + "'"}, {"getMeid", "''"},
                {"getDeviceId", "'" + zeroImei + "'"}, {"getDeviceId", "''"}})
            check(globals, "return after_(hookof('" + c[0] + "'), paramof(" + c[1] + ", {}, gsm))", true, true, null);
        check(globals, "return after_(hookof('getImei'), paramof(nil, {}, gsm))", false, false, null);
        // The primary IMEI is never null: without one Android throws
        check(globals, "return after_(hookof('getPrimaryImei'), paramof('real', {}, gsm))", true, true, UNSUPPORTED);
        check(globals, "return after_(hookof('getPrimaryImei'), paramof('" + zeroImei + "', {}, gsm))", true, true, UNSUPPORTED);
        // Apps without permission keep the exception, static calls stay
        check(globals, "return after_(hookof('getImei'), paramof(" + imei + ", {}, gsm, 'security'))", false, false,
                "490154203237518");
        check(globals, "return after_(hookof('getImei'), paramof(" + imei + ", {}, nil))", false, false, "490154203237518");
    }

    // Each SIM slot has an id of its own, of the same model: the next serial numbers after the one of Fake values,
    // which the first slot gets, with an IMEI check digit of its own and the decimal or hexadecimal digits of a MEID;
    // the overloads without a slot keep the fake of a slot which the overload with the slot made already
    @Test
    public void deviceIdOfEachSlot() throws Exception {
        Globals globals = load("value_device_id");
        String imei = "490154203237518";
        String second = "49015420323752" + FakeIds.luhn("49015420323752");
        // Real ids of the shape Android gives, an IMEI of 15 digits and an MEID of 14 hexadecimal digits
        String real = "'356938035643809'";
        String realMeid = "'A1000012345678'";
        Scripts.run(globals, "gsm = { getPhoneType = function(self) return 1 end, getPhoneCount = function(self) return 3 end }\n" +
                "cdma = { getPhoneType = function(self) return 2 end, getPhoneCount = function(self) return 3 end }\n" +
                "settings['value.imei'] = '" + imei + "' settings['value.meid'] = '49015420323751'");
        check(globals, "return after_(hookof('getImei', nil, 1), paramof(" + real + ", {[0] = 0}, gsm))", true, true, imei);
        check(globals, "return after_(hookof('getImei', nil, 1), paramof(" + real + ", {[0] = 1}, gsm))", true, true, second);
        check(globals, "return after_(hookof('getDeviceId', nil, 1), paramof(" + real + ", {[0] = 1}, gsm))", true, true, second);
        check(globals, "return after_(hookof('getImei'), paramof('" + second + "', {}, gsm))", false, false, second);
        check(globals, "return after_(hookof('getImei'), paramof(" + real + ", {}, gsm))", true, true, imei);
        // The fake of a slot which another overload made, like a vendor getDeviceId() calling getMeid(slot), stays too
        check(globals, "return after_(hookof('getDeviceId'), paramof('49015420323752', {}, cdma))", false, false,
                "49015420323752");
        // Also when it is of the other kind than the one of this method, like a vendor getImei() giving the MEID of a slot
        check(globals, "return after_(hookof('getImei'), paramof('49015420323752', {}, gsm))", false, false, "49015420323752");
        // An index which is no phone is the first one, like the default slot getImei() passes without a SIM and
        // getDeviceId(slot) of any index which is no phone
        check(globals, "return after_(hookof('getImei', nil, 1), paramof(" + real + ", {[0] = 2147483647}, gsm))", true, true,
                imei);
        check(globals, "return after_(hookof('getDeviceId', nil, 1), paramof(" + real + ", {[0] = 5}, gsm))", true, true, imei);
        check(globals, "return after_(hookof('getDeviceId', nil, 1), paramof(" + real + ", {[0] = -1}, gsm))", true, true, imei);
        check(globals, "return after_(hookof('getImei', nil, 1), paramof(nil, {[0] = 5}, gsm))", false, false, null);
        check(globals, "return after_(hookof('getMeid', nil, 1), paramof(" + realMeid + ", {[0] = 1}, cdma))", true, true,
                second.substring(0, 14));
        check(globals, "return after_(hookof('getDeviceId', nil, 1), paramof(" + realMeid + ", {[0] = 1}, cdma))", true, true,
                second.substring(0, 14));
        // An empty or all-zero id of a slot stays as it is when a fake of its kind is set
        check(globals, "return after_(hookof('getMeid', nil, 1), paramof('00000000000000', {[0] = 1}, gsm))", false, false,
                "00000000000000");
        // A hexadecimal MEID counts in hexadecimal, an id of another form is the same for all slots
        Scripts.run(globals, "settings['value.meid'] = 'A0000049FFFFFF' settings['value.imei'] = 'fake-imei'");
        check(globals, "return after_(hookof('getMeid', nil, 1), paramof(" + realMeid + ", {[0] = 2}, cdma))", true, true,
                "A0000049000001");
        check(globals, "return after_(hookof('getImei', nil, 1), paramof(" + real + ", {[0] = 1}, gsm))", true, true, "fake-imei");
        // A slot without a phone stays without an id
        check(globals, "return after_(hookof('getImei', nil, 1), paramof(nil, {[0] = 1}, gsm))", false, false, null);
    }

    // The hidden services give the same ids: by the slot, of which the manager of the app has the count, by the
    // subscription, and without either, where the only argument is the package of the app
    @Test
    public void deviceIdOfTheServices() throws Exception {
        Globals globals = load("value_device_id");
        String second = "49015420323752" + FakeIds.luhn("49015420323752");
        Scripts.run(globals, "settings['value.imei'] = '490154203237518' settings['value.meid'] = '49015420323751'\n" +
                "function ask(method, id, first, argument)\n" +
                "  local hook = hookof(method)\n" +
                "  hook.getParameterTypes = function(self) return { length = 2, first, 'java.lang.String' } end\n" +
                "  local param = paramof(id, { [0] = argument }, {})\n" +
                "  param.getApplicationContext = function(self) return { getSystemService = function(self, name)\n" +
                "    return { getPhoneCount = function(self) return 2 end } end } end\n" +
                "  after(hook, param)\n" +
                "  return param.result end");
        String imei = "'356938035643809'", meid = "'A1000012345678'";
        String[][] cases = {{"getImeiForSlot", imei, "'int', 0", "490154203237518"}, {"getImeiForSlot", imei, "'int', 1", second},
                {"getImeiForSlot", imei, "'int', 7", "490154203237518"}, {"getImeiForSubscriber", imei, "'int', 1", "490154203237518"},
                {"getMeidForSlot", meid, "'int', 0", "49015420323751"}, {"getDeviceIdForPhone", imei, "'int', 1", second},
                {"getDeviceIdForPhone", meid, "'int', 0", "49015420323751"},
                {"getDeviceId", imei, "'java.lang.String', 'org.app'", "490154203237518"},
                {"getDeviceIdWithFeature", imei, "'java.lang.String', 'org.app'", "490154203237518"},
                {"getPrimaryImei", imei, "'java.lang.String', 'org.app'", "490154203237518"}};
        for (String[] c : cases)
            assertEquals(c[0] + c[2], c[3], Scripts.run(globals, "return ask('" + c[0] + "', " + c[1] + ", " + c[2] + ")").arg1().tojstring());
    }

    // The software version of the IMEI is a common 2-digit one with a fake IMEI, else none, like the type allocation
    // code of a phone without an IMEI; no version, the "0" of CDMA phones, the fake of the overload with a slot and the
    // exception stay
    @Test
    public void deviceSoftwareVersionFollowsTheImei() throws Exception {
        Globals globals = load("value_device_svn");
        check(globals, "return after_(nil, paramof('23'))", true, true, null);
        check(globals, "return after_(nil, paramof(nil))", false, false, null);
        check(globals, "return after_(nil, paramof('0'))", false, false, "0");
        Scripts.run(globals, "settings['value.imei'] = '490154203237518'");
        check(globals, "return after_(nil, paramof('23'))", true, true, "01");
        check(globals, "return after_(nil, paramof(nil))", false, false, null);
        check(globals, "return after_(nil, paramof('0'))", false, false, "0");
        check(globals, "return after_(nil, paramof('01'))", false, false, "01");
        check(globals, "return after_(nil, paramof('23', {}, nil, 'security'))", false, false, "23");
    }

    // The ESN of a CDMA phone is none, like getDeviceId gives for it; the "0" of GSM phones, no ESN and the exception
    // stay
    @Test
    public void esnIsNone() throws Exception {
        Globals globals = load("value_device_esn");
        Scripts.run(globals, "settings['value.imei'] = '490154203237518' settings['value.meid'] = 'A0000049FBC2A1'");
        check(globals, "return after_(nil, paramof('8099A1B2'))", true, true, null);
        check(globals, "return after_(nil, paramof('0'))", false, false, "0");
        check(globals, "return after_(nil, paramof(nil))", false, false, null);
        check(globals, "return after_(nil, paramof('8099A1B2', {}, nil, 'security'))", false, false, "8099A1B2");
    }

    // The network type is unknown for an app for Android 10 or later, like the phone service of Android 10 to 12 gives
    // it after a failed check of the phone state app op; an app for Android 9 or earlier, an unknown type and the
    // exception of a refused call stay
    @Test
    public void networkTypeIsUnknownForNewApps() throws Exception {
        Globals globals = load("telephony_network_type");
        Scripts.run(globals, "function typeof(type, target, exception)\n" +
                "  local param = paramof(type, {}, nil, exception)\n" +
                "  param.getApplicationContext = function(self)\n" +
                "    return { getApplicationInfo = function(self) return { targetSdkVersion = target } end } end\n" +
                "  return param\n" +
                "end");
        check(globals, "return after_(nil, typeof(13, 29))", true, true, "0");
        check(globals, "return after_(nil, typeof(13, 35))", true, true, "0");
        check(globals, "return after_(nil, typeof(13, 28))", false, false, "13");
        check(globals, "return after_(nil, typeof(0, 35))", false, false, "0");
        check(globals, "return after_(nil, typeof(nil, 35, 'security'))", false, false, null);
    }

    // The address of the phone account of a SIM is its number (tel:): the fake number, else none; the accounts of the app
    // itself and other addresses, like sip: of calling apps, stay
    @Test
    public void phoneAccountAddressIsReplaced() throws Exception {
        Globals globals = load("phone_account_address");
        Scripts.run(globals, "luajava = { bindClass = function(name)\n" +
                "  assert(name == 'android.net.Uri', name)\n" +
                "  return { fromParts = function(self, scheme, part, fragment) return uriof(scheme, part) end }\n" +
                "end }\n" +
                "function uriof(scheme, part) return { scheme = scheme, part = part,\n" +
                "  getScheme = function(self) return self.scheme end, getSchemeSpecificPart = function(self) return self.part end,\n" +
                "  toString = function(self) return self.scheme .. ':' .. self.part end } end\n" +
                "function accountof(pkg) return { getAccountHandle = function(self)\n" +
                "  return { getComponentName = function(self) return { getPackageName = function(self) return pkg end } end } end } end");
        // Without a fake number an empty one (tel:), never null, which Android does not give for a SIM
        Varargs sim = Scripts.run(globals, "local param = paramof(uriof('tel', '+3161234'), {}, accountof('com.android.phone'))\n" +
                "return after(nil, param), param.result.scheme, param.result.part");
        assertTrue(sim.arg(1).toboolean());
        assertEquals("tel", sim.arg(2).tojstring());
        assertEquals("", sim.arg(3).tojstring());
        assertFalse(Scripts.run(globals, "return after(nil, paramof(uriof('tel', ''), {}, accountof('com.android.phone')))")
                .arg1().toboolean());
        Varargs fake = Scripts.run(globals, "settings['value.phone_number'] = '+3100000'\n" +
                "local param = paramof(uriof('tel', '+3161234'), {}, accountof('com.android.phone'))\n" +
                "return after(nil, param), param.result.part\n");
        assertTrue(fake.arg(1).toboolean());
        assertEquals("+3100000", fake.arg(2).tojstring());
        assertFalse(Scripts.run(globals, "return after(nil, paramof(uriof('tel', '+3161234'), {}, accountof('com.example')))")
                .arg1().toboolean());
        assertFalse(Scripts.run(globals, "return after(nil, paramof(uriof('sip', 'alice@example.com'), {}, accountof('org.voip')))")
                .arg1().toboolean());
    }

    // The phone accounts of another package, like the SIM accounts of com.android.phone, whose ids are the ICC IDs, are
    // none; those of the app itself, an empty list and no list (the exception or ParceledListSlice of a patched Android) stay
    @Test
    public void phoneAccountsOfOtherPackagesAreNone() throws Exception {
        Globals globals = load("phone_accounts_package");
        Scripts.run(globals, "function listof(empty) return { isEmpty = function(self) return empty end } end\n" +
                "function accountsof(result, pkg) local param = paramof(result, { [0] = pkg })\n" +
                "  param.isInstance = function(self, object, name)\n" +
                "    return name == 'java.util.List' and type(object) == 'table' and object.isEmpty ~= nil end\n" +
                "  return param end");
        for (String pkg : new String[]{"'com.android.phone'", "nil"}) {
            Varargs other = Scripts.run(globals, "local param = accountsof(listof(false), " + pkg + ")\n" +
                    "return after(nil, param), param.result");
            assertTrue(pkg, other.arg(1).toboolean());
            assertEquals(pkg, java.util.ArrayList.class, other.arg(2).checkuserdata().getClass());
            assertTrue(pkg, ((java.util.List<?>) other.arg(2).checkuserdata()).isEmpty());
        }
        for (String stays : new String[]{"listof(false), 'com.example'", "listof(true), 'com.android.phone'",
                "nil, 'com.android.phone'", "{ getList = function(self) end }, 'com.android.phone'"})
            assertTrue(stays, Scripts.run(globals, "local param = accountsof(" + stays + ")\n" +
                    "return after(nil, param) == false and param.set == false").arg1().toboolean());
    }

    // Parcels as lists of typed values, a position for each value, which a SubscriptionInfo and a PhoneAccount write and
    // read like Android; a tail value stands for the fields after the faked ones, which are copied as they are
    private static final String PARCELS = String.join("\n",
            "parcels = {}",
            "function parcelof() local p = { items = {}, pos = 0 } parcels[#parcels + 1] = p",
            "  function p:put(kind, value) self.pos = self.pos + 1 self.items[self.pos] = { kind, value } end",
            "  function p:get(kind) self.pos = self.pos + 1 local item = self.items[self.pos]",
            "    assert(item ~= nil and item[1] == kind, kind) return item[2] end",
            "  function p:writeInt(v) self:put('int', v) end function p:readInt() return self:get('int') end",
            "  function p:writeString(v) self:put('string', v) end function p:readString() return self:get('string') end",
            "  function p:dataPosition() return self.pos end function p:setDataPosition(pos) self.pos = pos end",
            "  function p:dataSize() return #self.items end function p:recycle() self.recycled = true end",
            "  function p:dataAvail() return #self.items - self.pos end function p:readParcelable(loader) return self:get('bitmap') end",
            "  function p:createByteArray() return self:get('bytes') end function p:readLong() return self:get('long') end",
            "  function p:appendFrom(other, offset, length)",
            "    for i = offset + 1, offset + length do self.pos = self.pos + 1 self.items[self.pos] = other.items[i] end end",
            "  return p end",
            "function creatorof(kind) return { createFromParcel = function(self, p) return p:get(kind) end } end",
            "function uriof(scheme, part) return { scheme = scheme, part = part,",
            "  getScheme = function(self) return self.scheme end, getSchemeSpecificPart = function(self) return self.part end,",
            "  toString = function(self) return self.scheme .. ':' .. self.part end,",
            "  equals = function(self, other) return other ~= nil and self:toString() == other:toString() end,",
            "  writeToParcel = function(self, p, flags) p:put('uri', self) end } end",
            "function handleof(pkg) return { getComponentName = function(self)",
            "  return { getPackageName = function(self) return pkg end } end } end",
            // Writes and reads the fields like Android, a ROM writes a field of its own before the number; Android 9 writes
            // the card id last, after the roaming, MCC, MNC, country, icon, embedded and access rules, Android 10 and
            // later the card string there, with the MCC and MNC as text and more fields after it
            "sdk = 28",
            "function infoof(iccid, number, rom, card)",
            "  local info = { iccid = iccid, number = number, rom = rom, card = card, icon = 'bitmap' }",
            "  function info:getIccId() return self.iccid end function info:getNumber() return self.number end",
            "  function info:getDataRoaming() return self.roaming or 0 end",
            "  function info:writeToParcel(p, flags) p:writeInt(7) p:writeString(self.iccid) p:writeInt(0) p:put('text', 'SIM')",
            "    p:put('text', 'Carrier') p:writeInt(1) p:writeInt(2) if self.rom then p:writeString('rom') end",
            "    p:writeString(self.number)",
            "    if sdk >= 28 then p:writeInt(self.roaming or 0)",
            "      if sdk == 28 then p:writeInt(204) p:writeInt(8) else p:writeString('204') p:writeString('08') end",
            "      p:writeString('nl') if sdk < 33 then p:put(self.icon, 'icon') end p:writeInt(0) p:writeInt(self.rules and #self.rules or -1)",
            "      for _, rule in ipairs(self.rules or {}) do p:writeInt(1) p:put('bytes', rule) p:writeString('pkg') p:put('long', 0) end",
            "      p:writeString(self.card) end",
            "    if sdk ~= 28 then p:writeString('tail') end end",
            "  return info end",
            "infos = { createFromParcel = function(self, p) assert(p:readInt() == 7) local iccid = p:readString()",
            "  p:readInt() p:get('text') p:get('text') p:readInt() p:readInt() local info = infoof(iccid, p:readString())",
            "  if sdk >= 28 then info.roaming = p:readInt() if sdk == 28 then p:readInt() p:readInt() else p:readString() p:readString() end",
            "    p:readString() if sdk < 33 then p:setDataPosition(p:dataPosition() + 1) end p:readInt() local rules = p:readInt()",
            "    if rules >= 0 then info.rules = {} end",
            "    for i = 1, rules do assert(p:readInt() == 1) info.rules[i] = p:get('bytes') p:readString() p:get('long') end",
            "    info.card = p:readString() end",
            "  if sdk ~= 28 then assert(p:readString() == 'tail') end return info end }",
            "function accountof(pkg, address, subscription)",
            "  local phone = { handle = handleof(pkg), address = address, subscription = subscription }",
            "  function phone:getAccountHandle() return self.handle end function phone:getAddress() return self.address end",
            "  function phone:getSubscriptionAddress() return self.subscription end",
            "  function phone:writeToParcel(p, flags) p:writeInt(1) p:put('handle', self.handle)",
            "    for _, uri in ipairs({ self.address or false, self.subscription or false }) do",
            "      if uri then p:writeInt(1) uri:writeToParcel(p, 0) else p:writeInt(0) end end",
            "    p:writeString('tail') end",
            "  return phone end",
            "accounts = { createFromParcel = function(self, p) local handle = (p:readInt() ~= 0 and p:get('handle') or nil)",
            "  local uris = {} for i = 1, 2 do if p:readInt() ~= 0 then uris[i] = p:get('uri') end end",
            "  assert(p:readString() == 'tail') local phone = accountof(nil, uris[1], uris[2]) phone.handle = handle",
            "  return phone end }",
            "sdk = 29",
            "luajava = { bindClass = function(name)",
            "  if name == 'android.os.Parcel' then return { obtain = function(self) return parcelof() end } end",
            "  if name == 'android.os.Build$VERSION' then return { SDK_INT = sdk } end",
            "  if name == 'android.text.TextUtils' then return { CHAR_SEQUENCE_CREATOR = creatorof('text') } end",
            "  if name == 'android.telecom.PhoneAccountHandle' then return { CREATOR = creatorof('handle') } end",
            "  if name == 'android.telephony.SubscriptionInfo' then return { CREATOR = infos } end",
            "  if name == 'android.telecom.PhoneAccount' then return { CREATOR = accounts } end",
            "  if name == 'android.os.Build$VERSION' then return { SDK_INT = sdk } end",
            "  if name == 'android.graphics.Bitmap' then return { CREATOR = creatorof('bitmap') } end",
            "  assert(name == 'android.net.Uri', name)",
            "  return { CREATOR = creatorof('uri'), fromParts = function(self, scheme, part, fragment) return uriof(scheme, part) end }",
            "end }",
            "function recycled() for _, p in ipairs(parcels) do if not p.recycled then return false end end return #parcels > 0 end");

    // A SubscriptionInfo is made again from its parcel with the ICCID and the number of the getters, the rest copied
    @Test
    public void subscriptionInfoFieldsAreFaked() throws Exception {
        Globals globals = load("telephony_createfromparcel");
        Scripts.run(globals, PARCELS);
        String hook = "hookof('CREATOR:createFromParcel', 'android.telephony.SubscriptionInfo')";
        Varargs made = Scripts.run(globals, "settings['value.phone_number'] = '+3100000'\n" +
                "local param = paramof(infoof('8931440000000000001', '+31612345678'))\n" +
                "return after(" + hook + ", param), param.result.iccid, param.result.number, recycled()");
        assertTrue(made.arg(1).toboolean());
        assertEquals("", made.arg(2).tojstring());
        assertEquals("+3100000", made.arg(3).tojstring());
        assertTrue(made.arg(4).toboolean());
        // Without a fake number none, like the getter; no ICCID and no number stay, like an unknown layout
        made = Scripts.run(globals, "settings = {}\n" +
                "local param = paramof(infoof('8931440000000000001', '+31612345678'))\n" +
                "return after(" + hook + ", param), param.result.number");
        assertEquals("", made.arg(2).tojstring());
        assertTrue(Scripts.run(globals, "local param = paramof(infoof('', nil))\n" +
                "return after(" + hook + ", param) == false and param.set == false").arg1().toboolean());
        assertTrue(Scripts.run(globals, "parcels = {} local param = paramof(infoof('8931440000000000001', '+31612345678', true))\n" +
                "return after(" + hook + ", param) == false and param.set == false and recycled()").arg1().toboolean());
    }

    // With the variant settings the data roaming of a SubscriptionInfo is off, like the setting, the rest copied; off
    // stays, and the ICCID and number stay for Read.Telephony
    @Test
    public void subscriptionInfoRoamingIsOff() throws Exception {
        Globals globals = load("telephony_createfromparcel");
        Scripts.run(globals, PARCELS);
        String hook = "hookof('CREATOR:createFromParcel', 'android.telephony.SubscriptionInfo', 1, " +
                "'SubscriptionInfo.createFromParcel/settings')";
        for (String sdk : new String[]{"28", "29", "33"}) {
            Varargs made = Scripts.run(globals, "sdk = " + sdk + " parcels = {}\n" +
                    "local info = infoof('8931440000000000001', '+31612345678', nil, 'card') info.roaming = 1\n" +
                    "local param = paramof(info)\n" +
                    "return after(" + hook + ", param), param.result.roaming, param.result.iccid, param.result.number,\n" +
                    "  param.result.card, recycled()");
            assertTrue(sdk, made.arg(1).toboolean());
            assertEquals(sdk, 0, made.arg(2).toint());
            assertEquals(sdk, "8931440000000000001", made.arg(3).tojstring());
            assertEquals(sdk, "+31612345678", made.arg(4).tojstring());
            assertEquals(sdk, "card", made.arg(5).tojstring());
            assertTrue(sdk, made.arg(6).toboolean());
        }
        assertTrue(Scripts.run(globals, "local param = paramof(infoof('8931440000000000001', '+31612345678'))\n" +
                "return after(" + hook + ", param) == false and param.set == false").arg1().toboolean());
    }

    // The card id or card string of a SubscriptionInfo, which is the ICCID of a SIM card, is none like the ICCID, also with F
    // of padding, with access rules and without the icon of Android 13 and later; an EID and a parcel which does not read
    // like Android keep it, and its ICCID and number are faked all the same
    @Test
    public void subscriptionInfoCardOfSimIsFaked() throws Exception {
        Globals globals = load("telephony_createfromparcel");
        Scripts.run(globals, PARCELS);
        String hook = "hookof('CREATOR:createFromParcel', 'android.telephony.SubscriptionInfo')";
        String iccid = "8931440000000000001";
        String eid = "89049032000000000000000000000001";
        for (String[] c : new String[][]{
                // The version, the card value, the access rules, the kind of the icon and the card value made
                {"28", iccid, "nil", "bitmap", ""}, {"28", iccid + "ff", "{ 'hash' }", "bitmap", ""},
                {"29", iccid, "nil", "bitmap", ""}, {"29", iccid, "{ 'hash', 'other' }", "bitmap", ""},
                {"28", eid, "nil", "bitmap", eid}, {"29", eid, "nil", "bitmap", eid},
                {"30", iccid, "nil", "bitmap", ""}, {"33", iccid, "{ 'hash' }", "bitmap", ""}, {"37", iccid, "nil", "bitmap", ""},
                {"28", iccid, "nil", "odd", iccid}}) {
            String lua = "sdk = " + c[0] + " parcels = {} settings['value.phone_number'] = '+3100000'\n" +
                    "local info = infoof('" + iccid + "', '+31612345678', nil, '" + c[1] + "')\n" +
                    "info.rules = " + c[2] + " info.icon = '" + c[3] + "'\n" +
                    "local param = paramof(info)\n" +
                    "return after(" + hook + ", param), param.result.iccid, param.result.number, param.result.card,\n" +
                    "  #(param.result.rules or {}) == #(info.rules or {}), recycled()";
            Varargs made = Scripts.run(globals, lua);
            assertTrue(lua, made.arg(1).toboolean());
            assertEquals(lua, "", made.arg(2).tojstring());
            assertEquals(lua, "+3100000", made.arg(3).tojstring());
            assertEquals(lua, c[4], made.arg(4).tojstring());
            assertTrue(lua, made.arg(5).toboolean());
            assertTrue(lua, made.arg(6).toboolean());
        }
    }

    // A phone account of a SIM is made again from its parcel with the addresses of the getters; the own ones stay
    @Test
    public void phoneAccountFieldsAreFaked() throws Exception {
        Globals globals = load("telephony_createfromparcel");
        Scripts.run(globals, PARCELS);
        String hook = "hookof('CREATOR:createFromParcel', 'android.telecom.PhoneAccount')";
        Varargs made = Scripts.run(globals, "settings['value.phone_number'] = '+3100000'\n" +
                "local param = paramof(accountof('com.android.phone', uriof('tel', '+3161234'), uriof('tel', '+3161234')))\n" +
                "local restricted = after(" + hook + ", param)\n" +
                "return restricted, param.result:getAddress():toString(), param.result:getSubscriptionAddress():toString(),\n" +
                "  param.result:getAccountHandle():getComponentName():getPackageName(), recycled()");
        assertTrue(made.arg(1).toboolean());
        assertEquals("tel:+3100000", made.arg(2).tojstring());
        assertEquals("tel:+3100000", made.arg(3).tojstring());
        assertEquals("com.android.phone", made.arg(4).tojstring());
        assertTrue(made.arg(5).toboolean());
        // No subscription address stays none
        made = Scripts.run(globals, "local param = paramof(accountof('com.android.phone', uriof('tel', '+3161234'), nil))\n" +
                "return after(" + hook + ", param), param.result:getAddress():toString(), param.result:getSubscriptionAddress()");
        assertTrue(made.arg(1).toboolean());
        assertEquals("tel:+3100000", made.arg(2).tojstring());
        assertTrue(made.arg(3).isnil());
        // The accounts of the app itself and other addresses stay
        for (String phone : new String[]{"'com.example', uriof('tel', '+3161234')", "'org.voip', uriof('sip', 'alice@example.com')"})
            assertTrue(phone, Scripts.run(globals, "local param = paramof(accountof(" + phone + ", nil))\n" +
                    "return after(" + hook + ", param) == false and param.set == false").arg1().toboolean());
        // One rule for the getters and the fields
        assertEquals(Scripts.function("phone_account_address", "fakeaddress"),
                Scripts.function("telephony_createfromparcel", "fakeaddress"));
    }

    // The ICCID of a port of a SIM card is redacted like for an app without carrier privileges, also of a port which
    // is not active, which has none
    @Test
    public void iccIdOfPortIsRedacted() throws Exception {
        Globals globals = load("uiccportinfo_iccid");
        String redacted = "FFFFFFFFFFFFFFFFFFFF";
        check(globals, "return after_(nil, paramof('8931440000000000001'))", true, true, redacted);
        check(globals, "return after_(nil, paramof(nil))", true, true, redacted);
        check(globals, "return after_(nil, paramof('" + redacted + "'))", false, false, redacted);
        // An app with READ_PRIVILEGED_PHONE_STATE, which also gets the ports of the slots, never gets it redacted: none,
        // like the card id of a slot; without it, or when the check fails, redacted
        Scripts.run(globals, "function portof(iccid, granted) local param = paramof(iccid)\n" +
                "  param.getApplicationContext = function(self) return { checkSelfPermission = function(self, name)\n" +
                "    assert(unhooked) if granted == nil then error('dead') end\n" +
                "    return (granted and name == 'android.permission.READ_PRIVILEGED_PHONE_STATE') and 0 or -1 end } end\n" +
                "  return param end");
        check(globals, "return after_(nil, portof('8931440000000000001', true))", true, true, null);
        check(globals, "return after_(nil, portof('" + redacted + "', true))", true, true, null);
        check(globals, "return after_(nil, portof(nil, true))", false, false, null);
        check(globals, "return after_(nil, portof('8931440000000000001', false))", true, true, redacted);
        check(globals, "return after_(nil, portof('8931440000000000001', nil))", true, true, redacted);
    }

    // A stand-in for the fake id the hash of the fake Android ID gives, and the parcel of a group of Wi-Fi Direct with its
    // network name first, like Android writes it, and a tail value for the fields after its owner and whether it owns;
    // the version of Android is 10 unless a test sets sdk
    private static final String P2P = String.join("\n",
            "settings['value.android_id'] = '0123456789abcdef'",
            "local base = paramof",
            "function paramof(...) local param = base(...)",
            "  param.uuidOf = function(self, seed) assert(seed == 'wifip2p/0123456789abcdef', seed)",
            "    return 'c0ffee12-3456-4789-8abc-def012345678' end",
            "  return param end",
            "device = hookof('CREATOR:createFromParcel', 'android.net.wifi.p2p.WifiP2pDevice')",
            "group = hookof('CREATOR:createFromParcel', 'android.net.wifi.p2p.WifiP2pGroup')",
            "builder = hookof('setNetworkName', 'android.net.wifi.p2p.WifiP2pConfig$Builder')",
            "function groupof(network, owner, go, rom) local g = { network = network, owner = owner, go = go, rom = rom }",
            "  function g:getOwner() return self.owner end function g:getNetworkName() return self.network end",
            "  function g:isGroupOwner() return self.go end",
            "  function g:writeToParcel(p, flags) if self.rom then p:writeString('rom') end",
            "    p:writeString(self.network) p:put('owner', self.owner) p:put('go', self.go) p:writeString('tail') end",
            "  return g end",
            "groups = { createFromParcel = function(self, p) local g = groupof(p:readString(), p:get('owner'), p:get('go'))",
            "  assert(p:readString() == 'tail') return g end }",
            "sdk = 29",
            "luajava = { bindClass = function(name)",
            "  if name == 'android.os.Parcel' then return { obtain = function(self) return parcelof() end } end",
            "  if name == 'android.os.Build$VERSION' then return { SDK_INT = sdk } end",
            "  assert(name == 'android.net.wifi.p2p.WifiP2pGroup', name) return { CREATOR = groups } end }",
            // Unparcels a group like Android: its owner first, through the hook of the device
            "function unparcel(result) local param = paramof(result.owner) after(device, param)",
            "  param = paramof(result) local restricted = after(group, param) return restricted, param end");

    // The own device of Wi-Fi Direct, of which apps get the anonymous address, has the name users give the device,
    // often with their own name, like device_name (see settingssecure_getstring): the name Android gives a device which
    // was never named, Android_ and 4 characters; devices around and an own device without a name keep theirs
    @Test
    public void ownWifiDirectNameIsDefault() throws Exception {
        Globals globals = load("wifip2pdevice_name");
        Scripts.run(globals, P2P);
        Varargs own = Scripts.run(globals, "local device_ = { deviceAddress = '02:00:00:00:00:00', deviceName = 'Pixel of Alice' }\n" +
                "local restricted, old, new = after(device, paramof(device_, {}))\n" +
                "return restricted, old, new, device_.deviceName");
        assertTrue(own.arg(1).toboolean());
        assertEquals("Pixel of Alice", own.arg(2).tojstring());
        assertEquals("Android_c0ff", own.arg(3).tojstring());
        assertEquals("Android_c0ff", own.arg(4).tojstring());
        Varargs other = Scripts.run(globals, "local device_ = { deviceAddress = '6a:11:22:33:44:55', deviceName = 'TV' }\n" +
                "return after(device, paramof(device_, {})), device_.deviceName");
        assertFalse(other.arg(1).toboolean());
        assertEquals("TV", other.arg(2).tojstring());
        for (String name : new String[]{"''", "nil", "'Android_c0ff'"})
            assertFalse(name, Scripts.run(globals, "return after(device, paramof({ deviceAddress = '02:00:00:00:00:00', " +
                    "deviceName = " + name + " }, {}))").arg1().toboolean());
    }

    // A group the device owns, of which Android gives the owner with the anonymous address and no name, has a network
    // name of DIRECT-, two characters and a dash with the name of the device, in full, cut to 22 bytes, left out when
    // the name is too long or of the time a persistent group was made, so it is made again from its parcel with a dash
    // and the fake name there, and the owner keeps no name; a name the app chose, a group of another device or which the
    // device does not own and a parcel which does not read like Android stay
    @Test
    public void ownWifiDirectGroupNameIsDefault() throws Exception {
        Globals globals = load("wifip2pdevice_name");
        Scripts.run(globals, PARCELS);
        Scripts.run(globals, P2P);
        String own = "{ deviceAddress = '02:00:00:00:00:00', deviceName = '' }";
        // A name the app chose, and one the Builder refused, like with an exception
        Scripts.run(globals, "assert(after(builder, paramof({}, { [0] = 'DIRECT-ab-MyGame' })) == false)\n" +
                "assert(after(builder, paramof(nil, { [0] = 'DIRECT-ab-Refused' })) == false)");
        // The third is of a name of 19 bytes and a character of 4 after it, of which Android 14 leaves out the 3 bytes it keeps
        for (String network : new String[]{"'DIRECT-ab-Pixel of Alice'", "'DIRECT-ab-Galaxy S21 Ultra of Al'",
                "'DIRECT-ab-' .. string.rep('a', 19)", "'DIRECT-ab'", "'DIRECT-ab-Pixel'", "'DIRECT-ab-Refused'"}) {
            String lua = "parcels = {} local result = groupof(" + network + ", " + own + ", true)\n" +
                    "local restricted, param = unparcel(result)\n" +
                    "return restricted, param.set, param.result.network, param.result.owner.deviceName, recycled()";
            Varargs made = Scripts.run(globals, lua);
            assertTrue(lua, made.arg(1).toboolean());
            assertTrue(lua, made.arg(2).toboolean());
            assertEquals(lua, "DIRECT-ab-Android_c0ff", made.arg(3).tojstring());
            assertEquals(lua, "", made.arg(4).tojstring());
            assertTrue(lua, made.arg(5).toboolean());
        }
        // An owner with a name, like in the persistent groups of Settings, gets the fake one from the hook of the device
        Varargs named = Scripts.run(globals, "parcels = {} local result = groupof('DIRECT-ab-Pixel of Alice', " +
                "{ deviceAddress = '02:00:00:00:00:00', deviceName = 'Pixel of Alice' }, true)\n" +
                "local restricted, param = unparcel(result)\n" +
                "return restricted, param.result.network, param.result.owner.deviceName");
        assertTrue(named.arg(1).toboolean());
        assertEquals("DIRECT-ab-Android_c0ff", named.arg(2).tojstring());
        assertEquals("Android_c0ff", named.arg(3).tojstring());
        for (String stays : new String[]{"groupof('DIRECT-ab-MyGame', " + own + ", true)",
                "groupof('DIRECT-ab-Android_c0ff', " + own + ", true)", "groupof('Pixel of Alice', " + own + ", true)",
                "groupof('DIRECT-a-Pixel', " + own + ", true)",
                "groupof('DIRECT-ab-TV', { deviceAddress = '6a:11:22:33:44:55', deviceName = 'TV' }, false)",
                "groupof('DIRECT-ab-Pixel', " + own + ", false)",
                "groupof('DIRECT-ab-Pixel of Alice', " + own + ", true, true)", "groupof('DIRECT-ab', nil, false)"}) {
            String lua = "parcels = {} local result = " + stays + "\n" +
                    "local restricted, param = unparcel(result)\n" +
                    "return restricted == false and param.set == false and (#parcels == 0 or recycled())";
            assertTrue(lua, Scripts.run(globals, lua).arg1().toboolean());
        }
        // One copy of the way an object is made again from its parcel
        assertEquals(Scripts.function("telephony_createfromparcel", "remade"), Scripts.function("wifip2pdevice_name", "remade"));
    }

    // Android 9 gives the own device with its real address, in the sticky broadcast THIS_DEVICE_CHANGED, which
    // only has the own device and gets the fake name, and as the owner of a group it owns, which is told by its group
    // owner flag alone and gets the fake name in its network name and, in a persistent group, for its owner too; the
    // address stays, which wifip2p_own_address makes anonymous, in either order; from Android 10 a group owner with a
    // real address, other broadcasts and a device without a name stay
    @Test
    public void ownWifiDirectNameIsDefaultOnAndroid9() throws Exception {
        Globals globals = load("wifip2pdevice_name");
        Scripts.run(globals, PARCELS);
        Scripts.run(globals, P2P);
        Scripts.run(globals, "sdk = 28");
        String real = "deviceAddress = '6a:11:22:33:44:55'";
        for (String[] c : new String[][]{{"'DIRECT-ab-Pixel of Alice'", "6a:11:22:33:44:55", "", ""},
                {"'DIRECT-ab-Pixel of Alice'", "02:00:00:00:00:00", "", ""}, {"'DIRECT-ab'", "6a:11:22:33:44:55", "", ""},
                {"'DIRECT-ab-Pixel of Alice'", "6a:11:22:33:44:55", "Pixel of Alice", "Android_c0ff"}}) {
            String lua = "parcels = {} local result = groupof(" + c[0] + ", { deviceAddress = '" + c[1] + "', " +
                    "deviceName = '" + c[2] + "' }, true)\nlocal restricted, param = unparcel(result)\n" +
                    "return restricted, param.set, param.result.network, param.result.owner.deviceName, recycled(),\n" +
                    "  param.result.owner.deviceAddress";
            Varargs made = Scripts.run(globals, lua);
            assertTrue(lua, made.arg(1).toboolean());
            assertTrue(lua, made.arg(2).toboolean());
            assertEquals(lua, "DIRECT-ab-Android_c0ff", made.arg(3).tojstring());
            assertEquals(lua, c[3], made.arg(4).tojstring());
            assertTrue(lua, made.arg(5).toboolean());
            assertEquals(lua, c[1], made.arg(6).tojstring());
        }
        // A persistent group of which the network name has the fake name already: only its owner is renamed
        Varargs owner = Scripts.run(globals, "parcels = {} local result = groupof('DIRECT-ab-Android_c0ff', " +
                "{ " + real + ", deviceName = 'Pixel of Alice' }, true)\n" +
                "local restricted, param = unparcel(result)\n" +
                "return restricted, param.set, result.owner.deviceName");
        assertTrue(owner.arg(1).toboolean());
        assertFalse(owner.arg(2).toboolean());
        assertEquals("Android_c0ff", owner.arg(3).tojstring());
        String joined = "parcels = {} local result = groupof('DIRECT-ab-TV', { deviceAddress = '6a:99:22:33:44:55', " +
                "deviceName = 'TV' }, false)\nlocal restricted, param = unparcel(result)\n" +
                "return restricted == false and param.set == false and #parcels == 0 and result.owner.deviceName == 'TV'";
        assertTrue(joined, Scripts.run(globals, joined).arg1().toboolean());
        String android10 = "sdk = 29 parcels = {} local result = groupof('DIRECT-ab-Pixel of Alice', { " + real +
                ", deviceName = '' }, true)\nlocal restricted, param = unparcel(result) sdk = 28\n" +
                "return restricted == false and param.set == false and #parcels == 0";
        assertTrue(android10, Scripts.run(globals, android10).arg1().toboolean());

        // An intent with only a copy of its extras, like Intent.getExtras, whose device is a new object, like one
        // unparcelled from the copied parcel, so the change reaches the intent only with replaceExtras
        Scripts.run(globals, String.join("\n",
                "function intentof(action, device)",
                "  local intent = { extras = { wifiP2pDevice = device } }",
                "  function intent:getAction() return action end",
                "  function intent:replaceExtras(bundle) self.extras = bundle.values end",
                "  function intent:getExtras()",
                "    if self.extras == nil then return nil end",
                "    local bundle = { values = {} }",
                "    for key, value in pairs(self.extras) do",
                "      bundle.values[key] = { deviceAddress = value.deviceAddress, deviceName = value.deviceName } end",
                "    function bundle:getParcelable(key) return self.values[key] end",
                "    return bundle",
                "  end",
                "  return intent",
                "end",
                "intent = hookof('CREATOR:createFromParcel', 'android.content.Intent')"));
        Varargs own = Scripts.run(globals, "local device_ = { " + real + ", deviceName = 'Pixel of Alice' }\n" +
                "local result = intentof('android.net.wifi.p2p.THIS_DEVICE_CHANGED', device_)\n" +
                "local restricted, old, new = after(intent, paramof(result))\n" +
                "return restricted, old, new, result.extras.wifiP2pDevice.deviceName, device_.deviceName,\n" +
                "  result.extras.wifiP2pDevice.deviceAddress");
        assertTrue(own.arg(1).toboolean());
        assertEquals("Pixel of Alice", own.arg(2).tojstring());
        assertEquals("Android_c0ff", own.arg(3).tojstring());
        assertEquals("Android_c0ff", own.arg(4).tojstring());
        assertEquals("Pixel of Alice", own.arg(5).tojstring());
        assertEquals("6a:11:22:33:44:55", own.arg(6).tojstring());
        for (String name : new String[]{"''", "nil", "'Android_c0ff'"}) {
            String lua = "local result = intentof('android.net.wifi.p2p.THIS_DEVICE_CHANGED', { " + real + ", " +
                    "deviceName = " + name + " })\nreturn after(intent, paramof(result)) == false and\n" +
                    "  result.extras.wifiP2pDevice.deviceName == " + name;
            assertTrue(lua, Scripts.run(globals, lua).arg1().toboolean());
        }
        assertFalse(Scripts.run(globals, "return after(intent, paramof(intentof('android.net.wifi.p2p.PEERS_CHANGED', " +
                "{ " + real + ", deviceName = 'TV' })))").arg1().toboolean());
        assertFalse(Scripts.run(globals, "return after(intent, paramof(intentof('android.net.wifi.p2p.THIS_DEVICE_CHANGED', nil)))")
                .arg1().toboolean());
        assertFalse(Scripts.run(globals, "local result = intentof('android.net.wifi.p2p.THIS_DEVICE_CHANGED', nil)\n" +
                "result.extras = nil\nreturn after(intent, paramof(result))").arg1().toboolean());

        // With the hook of the address on the same broadcast, in either order, the app gets both fakes
        Globals address = load("wifip2p_own_address");
        globals.set("anonymous", address.get("after"));
        for (String order : new String[]{"after(intent, paramof(result)) anonymous(intent, paramof(result))",
                "anonymous(intent, paramof(result)) after(intent, paramof(result))"}) {
            String lua = "local result = intentof('android.net.wifi.p2p.THIS_DEVICE_CHANGED', { " + real + ", " +
                    "deviceName = 'Pixel of Alice' })\n" + order + "\n" +
                    "local device_ = result:getExtras():getParcelable('wifiP2pDevice')\n" +
                    "return device_.deviceAddress, device_.deviceName";
            Varargs both = Scripts.run(globals, lua);
            assertEquals(lua, "02:00:00:00:00:00", both.arg(1).tojstring());
            assertEquals(lua, "Android_c0ff", both.arg(2).tojstring());
        }
    }

    // Its address, which Android 9 gives in the broadcast THIS_DEVICE_CHANGED and as the owner of a group of
    // which the device is the owner, is anonymous, like Android 10 makes it; the owner of a group the device joined,
    // other broadcasts and an empty address stay
    @Test
    public void ownWifiDirectAddressIsAnonymous() throws Exception {
        Globals globals = load("wifip2p_own_address");
        // An intent with only a copy of its extras, like Intent.getExtras, whose device is a new object, like one unparcelled
        // from the copied parcel, so the change reaches the intent only with replaceExtras
        Scripts.run(globals, String.join("\n",
                "function intentof(action, device)",
                "  local intent = { extras = { wifiP2pDevice = device } }",
                "  function intent:getAction() return action end",
                "  function intent:replaceExtras(bundle) self.extras = bundle.values end",
                "  function intent:getExtras()",
                "    if self.extras == nil then return nil end",
                "    local bundle = { values = {} }",
                "    for key, value in pairs(self.extras) do bundle.values[key] = { deviceAddress = value.deviceAddress } end",
                "    function bundle:getParcelable(key) return self.values[key] end",
                "    return bundle",
                "  end",
                "  return intent",
                "end",
                "function groupof(owner, device)",
                "  return { isGroupOwner = function(self) return owner end, getOwner = function(self) return device end }",
                "end",
                "intent = hookof('createFromParcel', 'android.content.Intent')",
                "group = hookof('createFromParcel', 'android.net.wifi.p2p.WifiP2pGroup')"));
        Varargs own = Scripts.run(globals, "local device = { deviceAddress = '6a:11:22:33:44:55' }\n" +
                "local result = intentof('android.net.wifi.p2p.THIS_DEVICE_CHANGED', device)\n" +
                "local restricted, old, new = after(intent, paramof(result))\n" +
                "return restricted, old, new, result.extras.wifiP2pDevice.deviceAddress, device.deviceAddress");
        assertTrue(own.arg(1).toboolean());
        assertEquals("6a:11:22:33:44:55", own.arg(2).tojstring());
        assertEquals("02:00:00:00:00:00", own.arg(3).tojstring());
        assertEquals("02:00:00:00:00:00", own.arg(4).tojstring());
        // The extras of the intent itself are replaced, not unparcelled in place
        assertEquals("6a:11:22:33:44:55", own.arg(5).tojstring());
        Varargs owner = Scripts.run(globals, "local device = { deviceAddress = '6a:11:22:33:44:55' }\n" +
                "return after(group, paramof(groupof(true, device))), device.deviceAddress");
        assertTrue(owner.arg(1).toboolean());
        assertEquals("02:00:00:00:00:00", owner.arg(2).tojstring());
        Varargs joined = Scripts.run(globals, "local device = { deviceAddress = '6a:11:22:33:44:55' }\n" +
                "return after(group, paramof(groupof(false, device))), device.deviceAddress");
        assertFalse(joined.arg(1).toboolean());
        assertEquals("6a:11:22:33:44:55", joined.arg(2).tojstring());
        Varargs other = Scripts.run(globals, "local device = { deviceAddress = '6a:11:22:33:44:55' }\n" +
                "return after(intent, paramof(intentof('android.net.wifi.p2p.PEERS_CHANGED', device))), device.deviceAddress");
        assertFalse(other.arg(1).toboolean());
        assertEquals("6a:11:22:33:44:55", other.arg(2).tojstring());
        for (String address : new String[]{"''", "'02:00:00:00:00:00'", "nil"})
            assertFalse(address, Scripts.run(globals, "return after(intent, paramof(intentof(" +
                    "'android.net.wifi.p2p.THIS_DEVICE_CHANGED', { deviceAddress = " + address + " })))").arg1().toboolean());
        assertFalse(Scripts.run(globals, "return after(intent, paramof(intentof('android.net.wifi.p2p.THIS_DEVICE_CHANGED', nil)))")
                .arg1().toboolean());
        assertFalse(Scripts.run(globals, "local result = intentof('android.net.wifi.p2p.THIS_DEVICE_CHANGED', nil)\n" +
                "result.extras = nil\nreturn after(intent, paramof(result))").arg1().toboolean());
        assertFalse(Scripts.run(globals, "return after(group, paramof(groupof(true, nil)))").arg1().toboolean());
        assertFalse(Scripts.run(globals, "return after(intent, paramof(nil))").arg1().toboolean());
    }

    @Test
    public void phoneNumberIsReplaced() throws Exception {
        Globals globals = load("value_phone_number");
        check(globals, "return after_(nil, paramof('+3161234'))", true, true, null);
        check(globals, "return after_(nil, paramof(nil))", false, false, null);
        // A SIM without a number stays empty, like the other reads give it
        check(globals, "return after_(nil, paramof(''))", false, false, "");
        Scripts.run(globals, "settings['value.phone_number'] = '+3100000'");
        check(globals, "return after_(nil, paramof('+3161234'))", true, true, "+3100000");
        // The fake already, like getLine1Number() calling the hooked getLine1Number(subId): not reported twice
        check(globals, "return after_(nil, paramof('+3100000'))", false, false, "+3100000");

        globals = load("value_phone_number_nonnull");
        check(globals, "return after_(nil, paramof('+3161234'))", true, true, "");
        check(globals, "return after_(nil, paramof(''))", false, false, "");
        check(globals, "return after_(nil, paramof(nil))", false, false, null);
        Scripts.run(globals, "settings['value.phone_number'] = '+3100000'");
        check(globals, "return after_(nil, paramof('+3161234'))", true, true, "+3100000");
        // The fake already, of a SubscriptionInfo made again with it: not reported twice
        check(globals, "return after_(nil, paramof('+3100000'))", false, false, "+3100000");
    }

    // The Widevine ids come from the seed of the service, of the same length, never from the Android ID the app reads,
    // even a fixed one; zeros only when the service gave no seed; other properties stay
    @Test
    public void drmIdsComeFromTheService() throws Exception {
        Globals globals = load("mediadrm_unique_id");
        for (String property : new String[]{"deviceUniqueId", "provisioningUniqueId"}) {
            globals.set("id", CoerceJavaToLua.coerce(new byte[32]));
            Varargs result = Scripts.run(globals, "return after_(nil, paramof(id, { [0] = '" + property + "' }))");
            assertTrue(property, result.arg1().toboolean());
            assertArrayEquals(property, new byte[32], (byte[]) result.arg(3).checkuserdata());

            // A fixed Android ID alone, of which an app could compute the id, is not used
            Scripts.run(globals, "settings['value.android_id'] = '44aa15730b248663'");
            result = Scripts.run(globals, "return after_(nil, paramof(id, { [0] = '" + property + "' }))");
            assertTrue(property, result.arg1().toboolean());
            assertArrayEquals(property, new byte[32], (byte[]) result.arg(3).checkuserdata());

            for (String seed : new String[]{"secret", "0123456789abcdef0123456789abcdef"}) {
                Scripts.run(globals, "settings['value.drm_id'] = '" + seed + "'");
                result = Scripts.run(globals, "return after_(nil, paramof(id, { [0] = '" + property + "' }))");
                assertTrue(property, result.arg1().toboolean());
                assertArrayEquals(property, MessageDigest.getInstance("SHA-256").digest((seed + property).getBytes(StandardCharsets.UTF_8)),
                        (byte[]) result.arg(3).checkuserdata());
            }
            Scripts.run(globals, "settings['value.android_id'] = nil; settings['value.drm_id'] = nil");
        }
        Scripts.run(globals, "settings['value.drm_id'] = 'abc'");
        globals.set("id", CoerceJavaToLua.coerce(new byte[]{1, 2, 3}));
        assertEquals(3, ((byte[]) Scripts.run(globals, "return after_(nil, paramof(id, { [0] = 'deviceUniqueId' }))")
                .arg(3).checkuserdata()).length);
        globals.set("id", CoerceJavaToLua.coerce(new byte[]{1, 2, 3}));
        assertFalse(Scripts.run(globals, "return after_(nil, paramof(id, { [0] = 'vendor' }))").arg1().toboolean());
        globals.set("id", CoerceJavaToLua.coerce(new byte[0]));
        assertFalse(Scripts.run(globals, "return after_(nil, paramof(id, { [0] = 'deviceUniqueId' }))").arg1().toboolean());

        // Where Widevine gives the provisioning id as the inverted bits of the device id, the fakes are inverted too
        byte[] device = MessageDigest.getInstance("SHA-256").digest("real".getBytes(StandardCharsets.UTF_8));
        byte[] provisioning = new byte[device.length];
        for (int i = 0; i < device.length; i++)
            provisioning[i] = (byte) ~device[i];
        globals.set("realdevice", CoerceJavaToLua.coerce(device));
        globals.set("id", CoerceJavaToLua.coerce(provisioning));
        byte[] fakeDevice = MessageDigest.getInstance("SHA-256").digest("abcdeviceUniqueId".getBytes(StandardCharsets.UTF_8));
        byte[] fakeProvisioning = (byte[]) Scripts.run(globals,
                "local drm = { getPropertyByteArray = function(self, name) assert(name == 'deviceUniqueId') return realdevice end }\n" +
                        "return after_(nil, paramof(id, { [0] = 'provisioningUniqueId' }, drm))").arg(3).checkuserdata();
        for (int i = 0; i < fakeDevice.length; i++)
            assertEquals("byte " + i, (byte) ~fakeDevice[i], fakeProvisioning[i]);
    }

    // The events of the cells stay, so Android calls the listener at the registration too, and the methods which get
    // the cells are hooked (nocells); the other events stay as they are
    @Test
    public void listenKeepsTheCellEvents() throws Exception {
        Globals globals = load("telephonymanager_listen");
        Scripts.run(globals, "function listenof(variant)\n" +
                "  return { getName = function(self) return 'TelephonyManager.listen' .. (variant and '/' .. variant or '') end }\n" +
                "end\n" +
                "function located(param, granted) param.getApplicationContext = function(self) return {\n" +
                "  checkSelfPermission = function(self, name) return granted and 0 or -1 end } end return param end\n" +
                "function hooking() hooked = {}\n" +
                "  hook = function(object, method, fn) assert(object == 'listener' and fn == nocells) hooked[#hooked + 1] = method end\n" +
                "end\n" +
                "function listen(events, granted)\n" +
                "  local param = located(paramof(nil, { [0] = 'listener', [1] = events }), granted)\n" +
                "  return before(listenof(), param), param.args[1], param.set, table.concat(hooked, ',')\n" +
                "end\n" +
                "hooking()");
        Varargs result = Scripts.run(globals, "return listen(16 + 1024 + 1, true)");
        assertTrue(result.arg1().toboolean());
        assertEquals(1041, result.arg(2).toint());
        assertFalse(result.arg(3).toboolean());
        assertEquals("onCellLocationChanged,onCellInfoChanged", result.arg(4).tojstring());
        check(globals, "hooking() return before_(listenof(), located(paramof(nil, { [0] = 'listener', [1] = 1 }), true))",
                false, false, null);
        // Without a location permission the methods are hooked too, which the app can be granted while registered;
        // Android refuses the cell location and the cell info with a SecurityException then
        result = Scripts.run(globals, "hooking() return listen(16 + 1, false)");
        assertTrue(result.arg1().toboolean());
        assertEquals(17, result.arg(2).toint());
        assertFalse(result.arg(3).toboolean());
        assertEquals("onCellLocationChanged", result.arg(4).tojstring());
        // Each registration gets its first location again (nocells)
        assertFalse(Scripts.run(globals, "values['listener'] = { nocells = true } listen(16, true)\n" +
                "return values['listener'].nocells").arg1().toboolean());
        // The reset runs code of the app, the hashCode of the listener, which can throw: the methods are hooked first
        result = Scripts.run(globals, "hooking() local param = located(paramof(nil, { [0] = 'listener', [1] = 16 }), true)\n" +
                "param.putValue = function() error('hashCode') end\n" +
                "return before(listenof(), param), param.args[1], param.set, table.concat(hooked, ',')");
        assertTrue(result.arg1().toboolean());
        assertEquals(16, result.arg(2).toint());
        assertFalse(result.arg(3).toboolean());
        assertEquals("onCellLocationChanged", result.arg(4).tojstring());

        // The events of privileged apps with the cell, the registration failure and the barring info, the highest bit,
        // which makes the events a negative int; from Android 14 they need no location permission to register
        globals.set("events", LuaValue.valueOf(0xC0000001));
        for (boolean granted : new boolean[]{true, false}) {
            result = Scripts.run(globals, "hooking() return listen(events, " + granted + ")");
            assertTrue(result.arg1().toboolean());
            assertEquals(0xC0000001, result.arg(2).toint());
            assertFalse(result.arg(3).toboolean());
            assertEquals("onRegistrationFailed,onBarringInfoChanged", result.arg(4).tojstring());
        }

        // If a method cannot be hooked its event is left out, also the highest bit, and the events stay an int; without
        // a location permission the cell location and the cell info stay, for the SecurityException
        Scripts.run(globals, "hook = function() error('not hooked') end");
        for (int[] events : new int[][]{{0x80000010, 0, 0x10}, {0x80000401, 1, 0x401}, {0xC0000400, 0, 0x400},
                {0x40000011, 1, 0x11}, {0xC0000001, 1, 1}}) {
            for (int denied = 0; denied < 2; denied++) {
                globals.set("events", LuaValue.valueOf(events[0]));
                result = Scripts.run(globals, "local param = located(paramof(nil, { [0] = 'listener', [1] = events }), " +
                        (denied == 0) + ")\n" +
                        "return before(listenof(), param), param.args[1]");
                assertTrue(result.arg1().toboolean());
                Object value = XParam.coerceValue(int.class, CoerceLuaToJava.coerce(result.arg(2), Object.class));
                assertEquals(Integer.toHexString(events[0]) + " denied " + denied, events[1 + denied], value);
            }
        }
    }

    // Android sends the cell location again when an app asks for it (CellLocation.requestLocationUpdate; from Android 12
    // an app which targets Android 11 or older), also when it stays the same, once to each listener: after a request the
    // next location of each listener runs, made empty, the one after it does not, a delivery which runs twice runs twice, and a request older than 10 s lets none
    // through; also by the system API TelephonyManager.updateServiceLocation; the hook of the request reads no argument,
    // of which the methods have none
    @Test
    public void listenGetsTheLocationAgainWhenAsked() throws Exception {
        Globals globals = load("telephonymanager_listen");
        Scripts.run(globals, String.join("\n",
                "now = 1000000",
                // The identity of an object, which a Lua table has in its text
                "luajava = { bindClass = function(name)",
                "  if name == 'android.os.SystemClock' then return { elapsedRealtime = function(self) return now end } end",
                "  assert(name == 'java.lang.System')",
                "  return { identityHashCode = function(self, object) return tostring(object) end } end }",
                "function request(name)",
                "  local param = paramof(nil, {})",
                "  param.getArgument = function(self, i) error('no argument ' .. i) end",
                "  return before({ getName = function(self) return name or 'CellLocation.requestLocationUpdate' end }, param)",
                "end",
                "function register(listener)",
                "  hook = function() end",
                "  before({ getName = function(self) return 'TelephonyManager.listen' end },",
                "    paramof(nil, { [0] = listener, [1] = 16 }))",
                "end",
                "function locationof() return { cid = 1234, setStateInvalid = function(self) self.cid = -1 end } end",
                // The cell id the listener got, or nil when the method did not run
                "function deliver(listener, location)",
                "  location = location or locationof()",
                "  local param = paramof('none', { [0] = location }, listener)",
                "  param.isInstance = function(self, object, name) return name == 'android.telephony.CellLocation' end",
                "  nocells('before', param)",
                "  if param.result == nil then return nil end",
                "  return param.args[0].cid",
                "end"));
        Varargs result = Scripts.run(globals, "register('a') register('b')\n" +
                "local first, other, handover = deliver('a'), deliver('b'), deliver('a')\n" +
                "local requested = request()\n" +
                "local again = locationof()\n" +
                "local resent, twice, next = deliver('a', again), deliver('a', again), deliver('a')\n" +
                "local both, once = deliver('b'), deliver('b')\n" +
                "now = now + 1 request('TelephonyManager.updateServiceLocation')\n" +
                "local system = deliver('a')\n" +
                "now = now + 1 request() now = now + 10001\n" +
                "local late = deliver('a')\n" +
                // A listener the app never registered gets its own location, one which listens for nothing again not
                "local stranger = deliver('c')\n" +
                "before({ getName = function(self) return 'TelephonyManager.listen' end },\n" +
                "  paramof(nil, { [0] = 'b', [1] = 0 }))\n" +
                "return first, other, handover, requested, resent, twice, next, both, once, late, system, stranger,\n" +
                "  deliver('b')");
        assertEquals(-1, result.arg(1).toint());
        assertEquals(-1, result.arg(2).toint());
        assertTrue(result.arg(3).isnil());
        assertFalse(result.arg(4).toboolean());
        assertEquals(-1, result.arg(5).toint());
        assertEquals(-1, result.arg(6).toint());
        assertTrue(result.arg(7).isnil());
        assertEquals(-1, result.arg(8).toint());
        assertTrue(result.arg(9).isnil());
        assertTrue(result.arg(10).isnil());
        assertEquals(-1, result.arg(11).toint());
        assertEquals(1234, result.arg(12).toint());
        assertTrue(result.arg(13).isnil());
    }

    // The call state (LISTEN_CALL_STATE, 32) comes with the number of an incoming call, like the call log: the listener
    // gets it empty, like apps without the permission of the call log; its events stay. A call of the app itself on a
    // listener it never registered for the call state keeps the number; one registered once stays without it, since the
    // executor of the app can still run what Android sent before, and so does one whose mark cannot be read
    @Test
    public void callStateWithoutNumber() throws Exception {
        Globals globals = load("telephonymanager_listen");
        Varargs result = Scripts.run(globals, "local hooked = {}\n" +
                "function hook(object, method, fn) hooked = { object = object, method = method, fn = fn } end\n" +
                "local hook_ = { getName = function(self) return 'TelephonyManager.listen/call_log' end }\n" +
                "local param = paramof(nil, { [0] = 'listener', [1] = 32 + 16 })\n" +
                "local restricted = before(hook_, param)\n" +
                "local call = paramof(nil, { [0] = 1, [1] = '+3161234' }, 'listener')\n" +
                "hooked.fn('before', call)\n" +
                "local other = paramof(nil, { [0] = 1, [1] = '+3161234' }, 'other')\n" +
                "hooked.fn('before', other)\n" +
                "local quiet = before(hook_, paramof(nil, { [0] = 'listener', [1] = 16 }))\n" +
                "local again = paramof(nil, { [0] = 1, [1] = '+3161234' }, 'listener')\n" +
                "hooked.fn('before', again)\n" +
                "local unread = paramof(nil, { [0] = 1, [1] = '+3161234' }, 'unread')\n" +
                "unread.getValue = function() error('toString') end\n" +
                "hooked.fn('before', unread)\n" +
                "return restricted, param.args[1], hooked.object, hooked.method, call.args[1], call.args[0],\n" +
                "  other.args[1], quiet, again.args[1], unread.args[1]");
        assertTrue(result.arg(1).toboolean());
        assertEquals(48, result.arg(2).toint());
        assertEquals("listener", result.arg(3).tojstring());
        assertEquals("onCallStateChanged", result.arg(4).tojstring());
        assertEquals("", result.arg(5).tojstring());
        assertEquals(1, result.arg(6).toint());
        assertEquals("+3161234", result.arg(7).tojstring());
        assertFalse(result.arg(8).toboolean());
        assertEquals("", result.arg(9).tojstring());
        assertEquals("", result.arg(10).tojstring());
        // Without the call state nothing is hooked
        assertFalse(Scripts.run(globals, "hook = function() error('hooked') end\n" +
                "return before({ getName = function(self) return 'TelephonyManager.listen/call_log' end },\n" +
                "  paramof(nil, { [0] = 'listener', [1] = 16 }))").arg1().toboolean());
    }

    // The app asks for a time in the future, for which Android gives its own empty result, like without usage access
    @Test
    public void usageEventsAreEmpty() throws Exception {
        Globals globals = load("usageevents_query");
        Scripts.run(globals, "EMPTY = { class = 'java.util.Collections$EmptyList' }\n" +
                "luajava = { newInstance = function(name, ...)\n" +
                "  local args = { ... }\n" +
                "  return { class = name, args = args,\n" +
                "    build = function(self) return { class = name, begin = args[1], finish = args[2] } end } end,\n" +
                "  bindClass = function(name)\n" +
                "    assert(name == 'java.util.Collections', name)\n" +
                "    return { emptyList = function(self) return EMPTY end } end }\n" +
                "function query(...)\n" +
                "  local param = paramof(nil, { [0] = select(1, ...), [1] = select(2, ...) })\n" +
                "  return before(hookof('queryEvents'), param), param.set, param.args[0], param.args[1]\n" +
                "end\n" +
                "function stats(method)\n" +
                "  local param = paramof(nil, { [0] = 4, [1] = 1000, [2] = 2000 })\n" +
                "  return before(hookof(method), param), param.result == EMPTY, param.args[1], param.args[2]\n" +
                "end");
        Varargs times = Scripts.run(globals, "return query(1000, 2000)");
        assertTrue(times.arg(1).toboolean());
        assertTrue(times.arg(2).toboolean());
        assertEquals(1e18, times.arg(3).todouble(), 0);
        assertEquals(2e18, times.arg(4).todouble(), 0);
        Varargs query = Scripts.run(globals, "local restricted, set, query = query({ class = 'app' })\n" +
                "return restricted, set, query.class, query.begin, query.finish");
        assertTrue(query.arg(1).toboolean());
        assertTrue(query.arg(2).toboolean());
        assertEquals("android.app.usage.UsageEventsQuery$Builder", query.arg(3).tojstring());
        assertEquals(1e18, query.arg(4).todouble(), 0);
        assertEquals(2e18, query.arg(5).todouble(), 0);
        // A null query is left to the service, which throws for it
        Varargs none = Scripts.run(globals, "return query(nil)");
        assertFalse(none.arg(1).toboolean());
        assertFalse(none.arg(2).toboolean());
        // The statistics, event counts and configurations get the empty list of Collections, which UsageStatsManager
        // returns when the service refuses, without the call, so the service notes no access; no result is touched after
        for (String method : new String[]{"queryUsageStats", "queryEventStats", "queryConfigurations"}) {
            Varargs stats = Scripts.run(globals, "return stats('" + method + "')");
            assertTrue(method, stats.arg(1).toboolean());
            assertTrue(method, stats.arg(2).toboolean());
            assertEquals(method, 1000, stats.arg(3).toint());
            assertEquals(method, 2000, stats.arg(4).toint());
        }
        // The binder proxy gets what the service answers without usage access, nothing
        Varargs proxy = Scripts.run(globals, "local param = paramof('statistics', { [0] = 4, [1] = 1000, [2] = 2000 })\n" +
                "return before(hookof('queryUsageStats', 'android.app.usage.IUsageStatsManager$Stub$Proxy'), param), param.set, " +
                        "param.result");
        assertTrue(proxy.arg(1).toboolean());
        assertTrue(proxy.arg(2).toboolean());
        assertTrue(proxy.arg(3).isnil());
        assertTrue(Scripts.run(globals, "return after == nil").arg1().toboolean());
    }

    // With usage access, by the app op or by the permission, the app's own events name the apps in whose tasks it ran,
    // so they ask for the time in the future too; without usage access they have no task roots and stay
    @Test
    public void ownEventsWithUsageAccessAreEmpty() throws Exception {
        Globals globals = load("usageevents_query");
        Scripts.run(globals, "luajava = { bindClass = function(name)\n" +
                "  assert(name == 'android.os.Process', name)\n" +
                "  return { myUid = function(self) return 10001 end } end }\n" +
                "mode = 0\n" +
                "local appops = { checkOpNoThrow = function(self, op, uid, package)\n" +
                "  asked = op .. ' ' .. uid .. ' ' .. package .. ' ' .. tostring(unhooked)\n" +
                "  return mode end }\n" +
                "permission = -1\n" +
                "local context = { getSystemService = function(self, name) assert(name == 'appops', name) return appops end,\n" +
                "  getOpPackageName = function(self) return 'com.example' end,\n" +
                "  checkSelfPermission = function(self, name)\n" +
                "    assert(name == 'android.permission.PACKAGE_USAGE_STATS', name) return permission end }\n" +
                "function forself()\n" +
                "  local param = paramof(nil, { [0] = 1000, [1] = 2000 })\n" +
                "  param.getApplicationContext = function() return context end\n" +
                "  return before(hookof('queryEventsForSelf'), param), param.args[0], param.args[1]\n" +
                "end");
        Varargs granted = Scripts.run(globals, "return forself()");
        assertTrue(granted.arg(1).toboolean());
        assertEquals(1e18, granted.arg(2).todouble(), 0);
        assertEquals(2e18, granted.arg(3).todouble(), 0);
        assertEquals("android:get_usage_stats 10001 com.example true", Scripts.run(globals, "return asked").arg1().tojstring());
        for (String lua : new String[]{"mode = 3\nreturn forself()", "mode = 1\npermission = 0\nreturn forself()"}) {
            Varargs kept = Scripts.run(globals, lua);
            assertFalse(lua, kept.arg(1).toboolean());
            assertEquals(lua, 1000, kept.arg(2).toint());
        }
        // The permission gives usage access while the app op has its default mode
        assertTrue(Scripts.run(globals, "mode = 3\npermission = 0\nreturn forself()").arg1().toboolean());
    }

    // The script of accounts with a stand-in of AccountManager, which has an account type of the app and one of Google,
    // and the names of the accounts of each type the app can see in live (none by default, 'error' when the lookup
    // fails), the hooks of Account and Intent, and a context of the app with its class loader
    private static Globals accounts() throws Exception {
        Globals globals = load("account_createfromparcel");
        Scripts.run(globals, "reads, lookups, live = 0, 0, {}\n" +
                "manager = { getAuthenticatorTypes = function(self) assert(unhooked, 'hooked lookup') reads = reads + 1\n" +
                "  return arrayof({ packageName = 'com.example', type = 'com.example.account' },\n" +
                "    { packageName = 'com.google.android.gms', type = 'com.google' }) end,\n" +
                "  getAccountsByType = function(self, type) assert(unhooked, 'hooked lookup') lookups = lookups + 1\n" +
                "    if live == 'error' then error('SecurityException') end\n" +
                "    local accounts = {}\n" +
                "    for index, name in ipairs(live[type] or {}) do accounts[index] = { name = name, type = type } end\n" +
                "    return arrayof(table.unpack(accounts)) end }\n" +
                "app = { getClassLoader = function(self) return 'loader' end }\n" +
                "luajava = { createProxy = function(interface, methods) return methods end,\n" +
                "  bindClass = function(name) assert(name == 'android.accounts.AccountManager', name)\n" +
                "  return { get = function(self, context) assert(context == app) return manager end } end }\n" +
                "local paramof_ = paramof\n" +
                "function paramof(...) local param = paramof_(...)\n" +
                "  param.getApplicationContext = function(self) return app end return param end\n" +
                "account_ = hookof('CREATOR:createFromParcel', 'android.accounts.Account')\n" +
                "intent_ = hookof('CREATOR:createFromParcel', 'android.content.Intent')");
        return globals;
    }

    // Accounts of other apps get the fake name, the accounts of the app itself keep theirs; the types are read once
    @Test
    public void accountNamesOfOtherApps() throws Exception {
        Globals globals = accounts();
        Varargs result = Scripts.run(globals, "local google = { type = 'com.google', name = 'me@gmail.com' }\n" +
                "local own = { type = 'com.example.account', name = 'me' }\n" +
                "local faked = after(account_, paramof(google))\n" +
                "local kept = after(account_, paramof(own))\n" +
                "settings['value.email'] = 'set@example.com'\n" +
                "local other = { type = 'com.google', name = 'other@gmail.com' }\n" +
                "after(account_, paramof(other))\n" +
                "return faked, google.name, kept, own.name, other.name, reads");
        assertTrue(result.arg(1).toboolean());
        assertEquals("private@example.com", result.arg(2).tojstring());
        assertFalse(result.arg(3).toboolean());
        assertEquals("me", result.arg(4).tojstring());
        assertEquals("set2@example.com", result.arg(5).tojstring());
        assertEquals(1, result.arg(6).toint());
    }

    // Android never gives two equal accounts, so each account of other apps gets its own name: the fake email for the
    // first one the app sees, then a number in front of the @, the same again for the same account; a fake stays, like
    // the name of an Account the app parcelled itself, also into a later process, and is not reported
    @Test
    public void accountsOfATypeGetTheirOwnNames() throws Exception {
        String names = "local names = {}\n" +
                "for _, name in ipairs({ ... }) do\n" +
                "  local account = { type = 'com.google', name = name }\n" +
                "  names[#names + 1] = tostring(after(account_, paramof(account))) .. ' ' .. account.name\n" +
                "end\n" +
                "return table.concat(names, ', ')";
        Globals globals = accounts();
        assertEquals("true private@example.com, true private2@example.com, true private@example.com, " +
                        "false private2@example.com, false private7@example.com, true private3@example.com, " +
                        "true private4@example.com",
                Scripts.run(globals, "return (function(...)\n" + names + "\nend)('a@gmail.com', 'b@gmail.com', " +
                        "'a@gmail.com', 'private2@example.com', 'private7@example.com', 'privatex@example.com', " +
                        "'private@example.com.org')").tojstring());
        // Without an @ the number goes at the end
        globals = accounts();
        Scripts.run(globals, "settings['value.email'] = 'nobody'");
        assertEquals("true nobody, true nobody2, false nobody2",
                Scripts.run(globals, "return (function(...)\n" + names + "\nend)('a@gmail.com', 'b@gmail.com', " +
                        "'nobody2')").tojstring());
    }

    // The numbers follow the order of the accounts the app can see, also in a process which first sees a later account
    // alone, like the result of the chooser; a name Android does not list gets a number after them; the accounts of
    // each type are numbered apart; a lookup which fails numbers in the order the process sees the names
    @Test
    public void accountsAreNumberedInTheOrderOfAndroid() throws Exception {
        String names = "local names = {}\n" +
                "for _, name in ipairs({ ... }) do\n" +
                "  local type, real = string.match(name, '^(.-) (.*)$')\n" +
                "  local account = { type = type, name = real }\n" +
                "  after(account_, paramof(account))\n" +
                "  names[#names + 1] = account.name\n" +
                "end\n" +
                "return table.concat(names, ', ') .. ' ' .. lookups";
        String run = "return (function(...)\n" + names + "\nend)";
        Globals globals = accounts();
        Scripts.run(globals, "live = { ['com.google'] = { 'a@gmail.com', 'b@gmail.com' }, " +
                "['org.other'] = { 'c@other.org' } }");
        assertEquals("private2@example.com, private@example.com, private@example.com, private3@example.com 3",
                Scripts.run(globals, run + "('com.google b@gmail.com', 'com.google a@gmail.com', " +
                        "'org.other c@other.org', 'com.google gone@gmail.com')").tojstring());
        globals = accounts();
        Scripts.run(globals, "live = 'error'");
        assertEquals("private@example.com, private2@example.com 2",
                Scripts.run(globals, run + "('com.google b@gmail.com', 'com.google a@gmail.com')").tojstring());
    }

    // The name of an account in the Bundle of a result of AccountManager gets the fake of its Account when the app reads
    // it, the same as the Account, also of a second account; the result getAuthTokenByFeatures reads itself to ask the
    // token, the accounts of the app itself, a fake, a Bundle without a name or type, one which cannot be read and none
    // stay
    @Test
    public void accountNamesInResults() throws Exception {
        Globals globals = accounts();
        Globals results = load("account_result");
        results.set("paramof", globals.get("paramof"));
        Scripts.run(globals, "after(account_, paramof({ type = 'com.google', name = 'a@gmail.com' }))");
        results.set("accounts", globals.get("luajava"));
        Scripts.run(results, "caller = 'com.example.App'\n" +
                "local function frameof(class, method) return { getClassName = function(self) return class end,\n" +
                "  getMethodName = function(self) return method end } end\n" +
                "luajava = { bindClass = function(name)\n" +
                "  if name ~= 'java.lang.Thread' then return accounts.bindClass(name) end\n" +
                "  return { currentThread = function(self) return { getStackTrace = function(self)\n" +
                "    return arrayof(frameof('dalvik.system.VMStack', 'getThreadStackTrace'), frameof('LSPHooker_', 'internalGetResult'),\n" +
                "      frameof('android.accounts.AccountManager$AmsTask', 'getResult'), frameof(caller, 'run')) end } end } end }\n" +
                "function check(name, type, broken)\n" +
                "  local values = { authAccount = name, accountType = type }\n" +
                "  local bundle = { getString = function(self, key) if broken then error('BadParcelableException') end\n" +
                "      return values[key] end,\n" +
                "    putString = function(self, key, value) values[key] = value end }\n" +
                "  local restricted, old, new = after(nil, paramof(bundle))\n" +
                "  return tostring(restricted) .. ' ' .. tostring(values.authAccount) .. ' ' .. tostring(new)\n" +
                "end");
        Varargs result = Scripts.run(results, "return check('b@gmail.com', 'com.google'), check('a@gmail.com', 'com.google'),\n" +
                "  check('me', 'com.example.account'), check('private2@example.com', 'com.google'),\n" +
                "  check(nil, 'com.google'), check('c@gmail.com', nil), check('c@gmail.com', 'com.google', true),\n" +
                "  tostring(after(nil, paramof(nil)))");
        assertEquals("true private2@example.com private2@example.com", result.arg(1).tojstring());
        assertEquals("true private@example.com private@example.com", result.arg(2).tojstring());
        assertEquals("false me nil", result.arg(3).tojstring());
        assertEquals("false private2@example.com nil", result.arg(4).tojstring());
        assertEquals("false nil nil", result.arg(5).tojstring());
        assertEquals("false c@gmail.com nil", result.arg(6).tojstring());
        assertEquals("false c@gmail.com nil", result.arg(7).tojstring());
        assertEquals("false", result.arg(8).tojstring());
        // The lookup of getAuthTokenByFeatures and the account it added keep their names; its own result does not
        assertEquals("false b@gmail.com nil", Scripts.run(results,
                "caller = 'android.accounts.AccountManager$GetAuthTokenByTypeAndFeaturesTask$1'\n" +
                "return check('b@gmail.com', 'com.google')").tojstring());
        assertEquals("false b@gmail.com nil", Scripts.run(results,
                "caller = 'android.accounts.AccountManager$GetAuthTokenByTypeAndFeaturesTask'\n" +
                "return check('b@gmail.com', 'com.google')").tojstring());
        assertEquals("true private2@example.com private2@example.com", Scripts.run(results,
                "caller = 'com.example.App'\nreturn check('b@gmail.com', 'com.google')").tojstring());
    }

    // The raw contacts and calendars of an account and the default account of contacts have the fake name of the Account
    // of the account, also of a second account, in a copy of the function of the fakes
    @Test
    public void accountNamesAreTheSameInEachScript() throws Exception {
        String fakeof = Scripts.function("account_createfromparcel", "fakeof");
        assertEquals(fakeof, Scripts.function("account_columns", "fakeof"));
        assertEquals(fakeof, Scripts.function("contacts_default_account", "fakeof"));
        assertEquals(fakeof, Scripts.function("account_result", "fakeof"));
        assertEquals(Scripts.function("account_createfromparcel", "owntypes"), Scripts.function("account_result", "owntypes"));
        Globals globals = accounts();
        Scripts.run(globals, "after(account_, paramof({ type = 'com.google', name = 'a@gmail.com' }))\n" +
                "after(account_, paramof({ type = 'com.google', name = 'b@gmail.com' }))");
        Globals columns = load("account_columns");
        Globals contacts = load("contacts_default_account");
        // The values of the process, in the stand-ins of the parameter, are shared by the scripts
        for (Globals other : new Globals[]{columns, contacts}) {
            other.set("paramof", globals.get("paramof"));
            other.set("luajava", globals.get("luajava"));
        }
        // A device without the local account and the SIM accounts of contacts, which are tested apart (AudioAndAccountScriptsTest)
        Scripts.run(columns, "function localaccount() return nil, nil end\nfunction simaccounts() return {}, {} end");
        Varargs result = Scripts.run(columns, "local function rowof(name, type) return {\n" +
                "  getColumnIndex = function(self, column) return ({ account_name = 0, account_type = 1 })[column] or -1 end,\n" +
                "  getString = function(self, index) return index == 0 and name or type end,\n" +
                "  getBlob = function(self, index) return name end } end\n" +
                "local uri = { getAuthority = function(self) return 'com.android.contacts' end }\n" +
                "local b = paramof(rowof('b@gmail.com', 'com.google'), { [0] = uri })\n" +
                "local a = paramof(rowof('a@gmail.com', 'com.google'), { [0] = uri })\n" +
                "local own = paramof(rowof('me', 'com.example.account'), { [0] = uri })\n" +
                "after(nil, b) after(nil, a) after(nil, own)\n" +
                "return b.result.getString(0), b.result.getBlob(0), a.result.getString(0), own.result.getString(0)");
        assertEquals("private2@example.com", result.arg(1).tojstring());
        // The bytes end with the 0 of a text in a CursorWindow
        assertEquals("private2@example.com\0", result.arg(2).tojstring());
        assertEquals("private@example.com", result.arg(3).tojstring());
        assertEquals("me", result.arg(4).tojstring());
        assertEquals("private2@example.com", Scripts.run(contacts, "local values = { account_name = 'b@gmail.com', " +
                "account_type = 'com.google' }\n" +
                "local bundle = { getString = function(self, key) return values[key] end,\n" +
                "  putString = function(self, key, value) values[key] = value end }\n" +
                "after(nil, paramof(bundle, { [0] = 'com.android.contacts', [1] = 'queryDefaultAccountForNewContacts' }))\n" +
                "return values.account_name").tojstring());
    }

    // The owner of a calendar is not always an account: the id of a holiday calendar stays and takes no number, so the
    // next account still gets the second fake, like its Account; an owner, organizer or attendee which is the name of
    // an account gets the fake of that account, also in a row without its type
    @Test
    public void calendarOwnersWhichAreNoAccounts() throws Exception {
        Globals globals = accounts();
        Globals columns = load("account_columns");
        columns.set("paramof", globals.get("paramof"));
        columns.set("accounts_", globals.get("luajava"));
        // The hook of Account, in the script of accounts
        columns.set("account_", globals.get("account_"));
        columns.set("accountafter", globals.get("after"));
        String holiday = "en.usa#holiday@group.v.calendar.google.com";
        Varargs result = Scripts.run(columns, "luajava = { createProxy = accounts_.createProxy, bindClass = function(name)\n" +
                "  if name == 'android.net.Uri' then return { parse = function(self, text) return text end } end\n" +
                "  return accounts_.bindClass(name) end }\n" +
                "local function cursorof(columns, rows) local position = rows.at or 0 return {\n" +
                "  getColumnIndex = function(self, column) return columns[column] or -1 end,\n" +
                "  moveToNext = function(self) position = position + 1 return rows[position] ~= nil end,\n" +
                "  getString = function(self, index) return rows[position][index + 1] end,\n" +
                "  close = function(self) end } end\n" +
                // The calendars of the provider: one of a, a holiday calendar a subscribed to, and one of b
                "local calendars = { { 'a@gmail.com', 'com.google', 'a@gmail.com' },\n" +
                "  { 'a@gmail.com', 'com.google', '" + holiday + "' }, { 'b@gmail.com', 'com.google', 'b@gmail.com' } }\n" +
                "local provider = { query = function(self, uri) assert(uri == 'content://com.android.calendar/calendars', uri)\n" +
                "  return cursorof({ account_name = 0, account_type = 1, ownerAccount = 2 }, calendars) end }\n" +
                "local uri = { getAuthority = function(self) return 'com.android.calendar' end }\n" +
                "local function queried(columns, ...)\n" +
                "  local param = paramof(cursorof(columns, { at = 1, { ... } }), { [0] = uri }, provider)\n" +
                "  after(nil, param) return param.result end\n" +
                "local row = queried({ account_name = 0, account_type = 1, ownerAccount = 2 }, 'a@gmail.com', 'com.google',\n" +
                "  '" + holiday + "')\n" +
                "local name, owner = row.getString(0), row.getString(2)\n" +
                "local b = { type = 'com.google', name = 'b@gmail.com' }\n" +
                "accountafter(account_, paramof(b))\n" +
                "local event = queried({ ownerAccount = 0, organizer = 1 }, 'b@gmail.com', 'b@gmail.com')\n" +
                "local attendee = queried({ attendeeEmail = 0 }, 'a@gmail.com')\n" +
                "return name, owner, b.name, event.getString(0), event.getString(1), attendee.getString(0)");
        assertEquals("private@example.com", result.arg(1).tojstring());
        assertEquals(holiday, result.arg(2).tojstring());
        assertEquals("private2@example.com", result.arg(3).tojstring());
        assertEquals("private2@example.com", result.arg(4).tojstring());
        assertEquals("private2@example.com", result.arg(5).tojstring());
        assertEquals("private@example.com", result.arg(6).tojstring());
    }

    // The name of an account as text in the result of the chooser of accounts and in the broadcast of a removed account
    // gets the fake of its Account; the accounts of the app itself and other intents stay, and the extras of other
    // intents are not read; a copy of the extras is read with the class loader of the app, and stays when it cannot be
    // read
    @Test
    public void accountNamesInIntents() throws Exception {
        String intents = "function intentof(action, name, type, component, broken)\n" +
                "  local values = { authAccount = name, accountType = type }\n" +
                "  return { values = values, reads = 0,\n" +
                "    getAction = function(self) return action end,\n" +
                "    getComponent = function(self) return component end,\n" +
                "    getData = function(self) return nil end,\n" +
                "    getExtras = function(self)\n" +
                "      self.reads = self.reads + 1\n" +
                "      local copy = { authAccount = values.authAccount, accountType = values.accountType }\n" +
                "      return { copy = copy,\n" +
                "        setClassLoader = function(_, loader) copy.loader = loader end,\n" +
                "        getString = function(_, key) assert(copy.loader == 'loader', 'read without the class loader')\n" +
                "          if broken then error('BadParcelableException') end return copy[key] end,\n" +
                "        putString = function(_, key, value) copy[key] = value end }\n" +
                "    end,\n" +
                "    replaceExtras = function(self, extras) values.authAccount = extras.copy.authAccount end }\n" +
                "end\n" +
                "function check(intent)\n" +
                "  local restricted = after(intent_, paramof(intent))\n" +
                "  return tostring(restricted) .. ' ' .. tostring(intent.values.authAccount) .. ' ' .. intent.reads\n" +
                "end";
        Globals globals = accounts();
        Scripts.run(globals, intents);
        String removed = "'android.accounts.action.ACCOUNT_REMOVED'";
        Varargs result = Scripts.run(globals, "local first = { type = 'com.google', name = 'a@gmail.com' }\n" +
                "after(account_, paramof(first))\n" +
                "local chosen = check(intentof(nil, 'b@gmail.com', 'com.google'))\n" +
                "local account = { type = 'com.google', name = 'b@gmail.com' }\n" +
                "after(account_, paramof(account))\n" +
                "return chosen, account.name, check(intentof(" + removed + ", 'a@gmail.com', 'com.google')),\n" +
                "  check(intentof(nil, 'me', 'com.example.account')),\n" +
                "  check(intentof('android.intent.action.VIEW', 'c@gmail.com', 'com.google')),\n" +
                "  check(intentof(nil, 'c@gmail.com', 'com.google', 'component')),\n" +
                "  check(intentof(nil, 'c@gmail.com', 'com.google', nil, true)),\n" +
                "  check(intentof(nil, 'c@gmail.com', nil)), check(intentof(nil, nil, nil)),\n" +
                "  tostring(after(intent_, paramof(nil)))");
        assertEquals("true private2@example.com 1", result.arg(1).tojstring());
        assertEquals("private2@example.com", result.arg(2).tojstring());
        assertEquals("true private@example.com 1", result.arg(3).tojstring());
        assertEquals("false me 1", result.arg(4).tojstring());
        assertEquals("false c@gmail.com 0", result.arg(5).tojstring());
        assertEquals("false c@gmail.com 0", result.arg(6).tojstring());
        assertEquals("false c@gmail.com 1", result.arg(7).tojstring());
        assertEquals("false c@gmail.com 1", result.arg(8).tojstring());
        assertEquals("false nil 1", result.arg(9).tojstring());
        assertEquals("false", result.arg(10).tojstring());
        // The broadcast of the removal of the second of two accounts starts a process which saw no account yet:
        // Android lists only the first one, which keeps its fake, and the removed one gets the next
        globals = accounts();
        Scripts.run(globals, intents + "\nlive = { ['com.google'] = { 'a@gmail.com' } }");
        assertEquals("true private2@example.com 1",
                Scripts.run(globals, "return check(intentof(" + removed + ", 'b@gmail.com', 'com.google'))").tojstring());
    }

    // The account types of hidden apps are left out, those of visible apps stay
    @Test
    public void accountTypesOfHiddenApps() throws Exception {
        Globals globals = load("account_authenticators");
        Scripts.run(globals, "luajava = { bindClass = function(name) assert(name == 'java.lang.reflect.Array', name)\n" +
                "  return { newInstance = function(self, class, size)\n" +
                "    assert(class == 'android.accounts.AuthenticatorDescription', class) return { length = size } end } end }\n" +
                "function typesparamof(result)\n" +
                "  local param = paramof(result)\n" +
                "  param.isPackageVisible = function(self, name) return name ~= 'com.bank' end\n" +
                "  return param\n" +
                "end");
        Varargs result = Scripts.run(globals, "local param = typesparamof(arrayof({ packageName = 'com.google.android.gms' },\n" +
                "  { packageName = 'com.bank' }, { packageName = 'com.example' }))\n" +
                "return after(hookof('getAuthenticatorTypes'), param), param.result.length, param.result[1].packageName,\n" +
                "  param.result[2].packageName");
        assertTrue(result.arg(1).toboolean());
        assertEquals(2, result.arg(2).toint());
        assertEquals("com.google.android.gms", result.arg(3).tojstring());
        assertEquals("com.example", result.arg(4).tojstring());
        assertFalse(Scripts.run(globals, "return after_(hookof('getAuthenticatorTypes'), " +
                "typesparamof(arrayof({ packageName = 'com.example' })))").arg(2).toboolean());
        assertFalse(Scripts.run(globals, "return after_(hookof('getAuthenticatorTypes'), typesparamof(nil))").arg1().toboolean());
    }

    // The script of account types with the authenticators of the app, of Google and of the hidden app com.bank, read
    // unhooked (reads, 'error' when the lookup fails), and arrays and maps made by the script with their class
    private static Globals authenticators() throws Exception {
        Globals globals = load("account_authenticators");
        Scripts.run(globals, "reads, auths = 0, arrayof({ packageName = 'com.example', type = 'com.example.account' },\n" +
                "  { packageName = 'com.google.android.gms', type = 'com.google' }, { packageName = 'com.bank', type = 'com.bank' })\n" +
                "manager = { getAuthenticatorTypes = function(self) assert(unhooked, 'hooked lookup') reads = reads + 1\n" +
                "  if auths == 'error' then error('DeadObjectException') end return auths end }\n" +
                "luajava = { bindClass = function(name)\n" +
                "  if name == 'android.accounts.AccountManager' then\n" +
                "    return { get = function(self, context) assert(context == 'context') return manager end } end\n" +
                "  assert(name == 'java.lang.reflect.Array', name)\n" +
                "  return { newInstance = function(self, class, size) return { class = class, length = size } end } end,\n" +
                "  newInstance = function(name) return { class = name } end }\n" +
                "function mapof(size) return { isEmpty = function(self) return size == 0 end } end\n" +
                "local paramof_ = paramof\n" +
                "function paramof(...) local param = paramof_(...)\n" +
                "  param.isPackageVisible = function(self, name) return name ~= 'com.bank' end return param end\n" +
                "function accountsof(...) local accounts = {}\n" +
                "  for index, type in ipairs({ ... }) do accounts[index] = { name = 'me', type = type } end\n" +
                "  return arrayof(table.unpack(accounts)) end\n" +
                "function typesof(array) local types = {}\n" +
                "  for index = 1, array.length do types[index] = array[index].type end return table.concat(types, ' ') end");
        return globals;
    }

    // An account added for the type of a hidden app fails like for a type without an authenticator
    @Test
    public void accountsAddedForHiddenApps() throws Exception {
        Globals globals = authenticators();
        for (String method : new String[]{"addAccount", "addAccountAsUser", "startAddAccountSession", "getAccountByTypeAndFeatures"}) {
            String ask = "local function ask(type) local param = paramof(nil, { [0] = type })\n" +
                    "  local restricted = before(hookof('" + method + "'), param)\n" +
                    "  return tostring(restricted) .. ' ' .. param:getArgument(0) end\n";
            assertEquals(method, "true ", Scripts.run(globals, ask + "return ask('com.bank')").tojstring());
            assertEquals(method, "true ", Scripts.run(globals, ask + "return ask('com.unknown')").tojstring());
            assertEquals(method, "false com.google", Scripts.run(globals, ask + "return ask('com.google')").tojstring());
        }
        // The types for a user, which getAuthenticatorTypes calls from Android 11 only
        assertEquals("com.example.account com.google", Scripts.run(globals, "local param = paramof(auths)\n" +
                "after(hookof('getAuthenticatorTypesAsUser'), param) return typesof(param.result)").tojstring());
    }

    // An account of the type of a hidden app, also one the app made up, is asked for like one of a type without an
    // authenticator, and the exception of Android names the type the app asked for
    @Test
    public void callsForAccountsOfHiddenApps() throws Exception {
        Globals globals = authenticators();
        Scripts.run(globals, "local java = luajava.newInstance\n" +
                "luajava.newInstance = function(name, ...)\n" +
                "  if name ~= 'android.accounts.Account' then return java(name, ...) end\n" +
                "  local user, type = ... return { name = user, type = type } end\n" +
                "function ask(method, type)\n" +
                "  local account = { name = 'me', type = type }\n" +
                "  local param, message = paramof(nil, { [0] = account }), nil\n" +
                "  local restricted = before(hookof(method), param)\n" +
                "  local asked = param:getArgument(0)\n" +
                "  param.getException = function(self) return { getMessage = function(self)\n" +
                "    return 'caller uid 10123 cannot access ' .. asked.type .. ' accounts' end } end\n" +
                "  param.setMessage = function(self, ex, text) message = text end\n" +
                "  assert(after(hookof(method), param) == false)\n" +
                "  assert(account.type == type and asked.name == 'me')\n" +
                "  return tostring(restricted) .. ' ' .. asked.type .. ' ' .. tostring(message) end");
        for (String method : new String[]{"getAuthToken", "hasFeatures", "hasFeaturesAsUser", "confirmCredentialsAsUser",
                "updateCredentials",
                "startUpdateCredentialsSession", "isCredentialsUpdateSuggested"}) {
            for (String type : new String[]{"com.bank", "com.unknown"})
                assertEquals(method, "true " + type + ": caller uid 10123 cannot access " + type + " accounts",
                        Scripts.run(globals, "return ask('" + method + "', '" + type + "')").tojstring());
            assertEquals(method, "false com.google nil", Scripts.run(globals, "return ask('" + method + "', 'com.google')").tojstring());
            assertFalse(method, Scripts.run(globals, "return before(hookof('" + method + "'), paramof(nil, {}))").arg1().toboolean());
        }
    }

    // Android keeps no account whose authenticator is gone, so the accounts of the types the app does not see are left
    // out of every list: of hidden apps and of types without a visible authenticator, like from Android 11 without the
    // visibility of its package; the types are read once, only for a list with accounts
    @Test
    public void accountsOfHiddenApps() throws Exception {
        Globals globals = authenticators();
        for (String method : new String[]{"getAccounts", "getAccountsAsUser", "getAccountsByType", "getAccountsByTypeAsUser",
                "getAccountsByTypeForPackage"}) {
            Varargs result = Scripts.run(globals, "local param = paramof(accountsof('com.bank', 'com.example.account', " +
                    "'com.google', 'org.unknown', 'com.bank'))\n" +
                    "local restricted, old, new = after(hookof('" + method + "'), param)\n" +
                    "return restricted, old, new, param.result.class, typesof(param.result)");
            assertTrue(method, result.arg(1).toboolean());
            assertEquals(method, "5", result.arg(2).tojstring());
            assertEquals(method, "2", result.arg(3).tojstring());
            assertEquals(method, "android.accounts.Account", result.arg(4).tojstring());
            assertEquals(method, "com.example.account com.google", result.arg(5).tojstring());

            // All left out is an empty array, as Android gives for no accounts
            result = Scripts.run(globals, "local param = paramof(accountsof('com.bank'))\n" +
                    "return after(hookof('" + method + "'), param), param.result.length, param.result.class");
            assertTrue(method, result.arg(1).toboolean());
            assertEquals(method, 0, result.arg(2).toint());
            assertEquals(method, "android.accounts.Account", result.arg(3).tojstring());
        }
        assertEquals(1, Scripts.run(globals, "return reads").toint(1));
        assertFalse(Scripts.run(globals, "return after_(hookof('getAccounts'), paramof(accountsof('com.google')))").arg(2).toboolean());

        // The accounts for a hidden app are none, like for an app which is not installed, also of the types it sees
        Varargs hidden = Scripts.run(globals, "local param = paramof(accountsof('com.example.account', 'com.google'),\n" +
                "  { [0] = 'com.example.account', [1] = 'com.bank' })\n" +
                "return after(hookof('getAccountsByTypeForPackage'), param), param.result.length, param.result.class");
        assertTrue(hidden.arg(1).toboolean());
        assertEquals(0, hidden.arg(2).toint());
        assertEquals("android.accounts.Account", hidden.arg(3).tojstring());
        assertFalse(Scripts.run(globals, "return after_(hookof('getAccountsByTypeForPackage'), " +
                "paramof(accountsof('com.google'), { [1] = 'com.other' }))").arg(2).toboolean());
        assertFalse(Scripts.run(globals, "return after_(hookof('getAccountsByTypeForPackage'), " +
                "paramof(accountsof(), { [1] = 'com.bank' }))").arg(2).toboolean());
        assertFalse(Scripts.run(globals, "return after_(hookof('getAccounts'), paramof(nil))").arg1().toboolean());

        // An empty list needs no lookup
        globals = authenticators();
        assertFalse(Scripts.run(globals, "return after_(hookof('getAccounts'), paramof(accountsof()))").arg(2).toboolean());
        assertEquals(0, Scripts.run(globals, "return reads").toint(1));

        // A failed lookup hides all accounts, also of the app itself, and is not kept
        Varargs failed = Scripts.run(globals, "auths = 'error'\n" +
                "local param = paramof(accountsof('com.example.account', 'com.google'))\n" +
                "return after(hookof('getAccounts'), param), param.result.length");
        assertTrue(failed.arg(1).toboolean());
        assertEquals(0, failed.arg(2).toint());
        Varargs again = Scripts.run(globals, "auths = arrayof({ packageName = 'com.example', type = 'com.example.account' })\n" +
                "local param = paramof(accountsof('com.example.account'))\n" +
                "return after(hookof('getAccounts'), param), param.set, reads");
        assertFalse(again.arg(1).toboolean());
        assertFalse(again.arg(2).toboolean());
        assertEquals(3, again.arg(3).toint());
    }

    // The calls which name a type of a hidden app, or one without a visible authenticator, ask for the empty type,
    // which Android answers with no accounts through the future, or as not the authenticator of it; visible types and
    // no type stay
    @Test
    public void typesOfHiddenAppsNamedByCalls() throws Exception {
        Globals globals = authenticators();
        String hook = "hookof('getAccountsByTypeAndFeatures')";
        for (String type : new String[]{"com.bank", "org.unknown"}) {
            Varargs result = Scripts.run(globals, "local param = paramof(nil, { [0] = '" + type + "' })\n" +
                    "local restricted, old, new = before(" + hook + ", param)\n" +
                    "return restricted, old, new, param.args[0]");
            assertTrue(type, result.arg(1).toboolean());
            assertEquals(type, type, result.arg(2).tojstring());
            assertEquals(type, "", result.arg(3).tojstring());
            assertEquals(type, "", result.arg(4).tojstring());
        }
        for (String args : new String[]{"{ [0] = 'com.google' }", "{ [0] = 'com.example.account' }", "{}"}) {
            Varargs result = Scripts.run(globals, "return before_(" + hook + ", paramof(nil, " + args + "))");
            assertFalse(args, result.arg(1).toboolean());
            assertFalse(args, result.arg(2).toboolean());
        }
        // An authenticator lists the accounts of its own types only, Android throws for others
        String visibility = "hookof('getAccountsAndVisibilityForPackage')";
        Varargs result = Scripts.run(globals, "local param = paramof(nil, { [0] = 'com.other', [1] = 'com.bank' })\n" +
                "local restricted, old, new = before(" + visibility + ", param)\n" +
                "return restricted, old, new, param.args[0], param.args[1]");
        assertTrue(result.arg(1).toboolean());
        assertEquals("com.bank", result.arg(2).tojstring());
        assertEquals("", result.arg(3).tojstring());
        assertEquals("com.other", result.arg(4).tojstring());
        assertEquals("", result.arg(5).tojstring());
        for (String args : new String[]{"{ [0] = 'com.other', [1] = 'com.example.account' }", "{ [0] = 'com.other' }"})
            assertFalse(args, Scripts.run(globals, "return before_(" + visibility + ", paramof(nil, " + args + "))").arg(2)
                    .toboolean());

        // The visibility for a hidden app is an empty map, which the binder reads as a HashMap, like for an app which is
        // not installed; Android checks the type first, which throws, so no map comes then
        result = Scripts.run(globals, "local param = paramof(mapof(1), { [0] = 'com.bank', [1] = 'com.example.account' })\n" +
                "return after(" + visibility + ", param), param.result.class");
        assertTrue(result.arg(1).toboolean());
        assertEquals("java.util.HashMap", result.arg(2).tojstring());
        result = Scripts.run(globals, "local param = paramof(nil, { [0] = 'com.bank', [1] = 'com.bank' })\n" +
                "return before(" + visibility + ", param), param.args[1], after_(" + visibility + ", param)");
        assertTrue(result.arg(1).toboolean());
        assertEquals("", result.arg(2).tojstring());
        assertFalse(result.arg(3).toboolean());
        for (String args : new String[]{"{ [0] = 'com.other' }", "{ [0] = 'com.example' }"})
            assertFalse(args, Scripts.run(globals, "return after_(" + visibility + ", paramof(mapof(1), " + args + "))").arg(2)
                    .toboolean());
        assertFalse(Scripts.run(globals, "return after_(" + visibility + ", paramof(mapof(0), { [0] = 'com.bank' }))").arg(2)
                .toboolean());

        // The future is left as it is, and the other hooks have nothing to do before the call
        assertFalse(Scripts.run(globals, "return after_(" + hook + ", paramof({ getResult = true }))").arg1().toboolean());
        assertFalse(Scripts.run(globals, "return before_(hookof('getAccounts'), paramof(nil, { [0] = 'com.bank' }))").arg1()
                .toboolean());
    }

    // The clip and the description of a clip which is not the app's own are none, like Android answers without a clip
    @Test
    public void foreignClipIsNoClip() throws Exception {
        Globals globals = load("clipboard_getprimaryclip");
        Scripts.run(globals, "function clipof(count)\n" +
                "  return { getItemCount = function(self) return count end,\n" +
                "    getDescription = function(self) return { getTimestamp = function(self) return 0 end } end }\n" +
                "end");
        check(globals, "return after_(hookof('getPrimaryClip'), paramof(clipof(1)))", true, true, null);
        check(globals, "return after_(hookof('getPrimaryClip'), paramof(nil))", false, false, null);
        check(globals, "return after_(hookof('getPrimaryClipDescription'), paramof('real'))", true, true, null);
        check(globals, "return after_(hookof('getPrimaryClipDescription'), paramof(nil))", false, false, null);
    }

    // A camera the app cannot see is one the device does not have: the error of Android for the asked id, with the
    // message of Android, which the same method, or getCameraCharacteristics, gives once per process for an id no
    // device has, and the error of the camera service as the cause when the message is of the service
    private static Globals camera(String characteristics) throws Exception {
        Globals globals = load("camera2_open");
        // An exception reads as its class, the values it was made with and its cause
        Scripts.run(globals, "luajava = { newInstance = function(class, ...)\n" +
                "  local args = { ... }\n" +
                "  for index = 1, select('#', ...) do args[index] = tostring(args[index]) end\n" +
                "  return setmetatable({ initCause = function(self, cause) self.cause = cause end },\n" +
                "    { __tostring = function(self) return class .. '(' .. table.concat(args, ', ') .. ')' ..\n" +
                "      (self.cause and (' caused by ' .. tostring(self.cause)) or '') end })\n" +
                "end,\n" +
                // The looper of the thread of the call, which openCamera takes for a null handler
                "  bindClass = function(class) assert(class == 'android.os.Looper')\n" +
                "    return { myLooper = function(self) return looper end } end }\n" +
                "looper = 'looper'\n" +
                // The hooks of the script, openCamera with two of them
                "function hookof(name) return { getMethodName = function(self) return (string.gsub(name, '/.*', '')) end,\n" +
                "  getName = function(self) return 'CameraManager2.' .. name end } end\n" +
                "probes, values = 0, {}\n" +
                "manager = { getCameraCharacteristics = function(self, id)\n" +
                "  probes = probes + 1\n" +
                characteristics + "\n" +
                "end,\n" +
                "  setTorchMode = function(self, id, on)\n" +
                "    torch = on\n" +
                "    error('vm error: java.lang.IllegalArgumentException: Camera ID \"' .. id .. '\" is a not valid camera ID', 0)\n" +
                "  end,\n" +
                "  getTorchStrengthLevel = function(self, id)\n" +
                "    error('@camera2_open:43 vm error: android.hardware.camera2.CameraAccessException: CAMERA_ERROR (3): ' ..\n" +
                "      'getTorchStrengthLevel:924: Unable to retrieve torch strength level for device ' .. id ..\n" +
                "      ': No such file or directory (-2)', 0)\n" +
                "  end }\n" +
                "function cameraof(id, ...)\n" +
                "  return { args = { [0] = id, ... },\n" +
                "    getArgument = function(self, index) return self.args[index] end,\n" +
                "    setResult = function(self, value) self.result = value end,\n" +
                "    getApplicationContext = function(self) return values end,\n" +
                "    getValue = function(self, name, scope) return scope[name] end,\n" +
                "    putValue = function(self, name, value, scope) scope[name] = value end,\n" +
                "    getThis = function(self) return manager end,\n" +
                "    unhooked = function(self, f) return f() end }\n" +
                "end");
        return globals;
    }

    // The exception of an unknown camera with the error of the camera service as its cause, which has the same text
    private static String unknown(String text) {
        return "java.lang.IllegalArgumentException(" + text + ") caused by android.os.ServiceSpecificException(3, " + text + ")";
    }

    @Test
    public void cameraIsUnknown() throws Exception {
        Globals globals = camera("  error('vm error: java.lang.IllegalArgumentException: getCameraCharacteristics:851: " +
                "Unable to retrieve camera characteristics for unknown device ' .. id .. ': No such file or directory (-2)', 0)");
        Varargs result = Scripts.run(globals,
                "local first, second = cameraof('0', 'callback', 'handler'), cameraof('2')\n" +
                        "return before(hookof('openCamera'), first), tostring(first.result),\n" +
                        "  before(hookof('getCameraCharacteristics'), second), tostring(second.result), probes");
        assertTrue(result.arg(1).toboolean());
        assertEquals(unknown("getCameraCharacteristics:851: Unable to retrieve camera characteristics for unknown device 0: " +
                "No such file or directory (-2)"), result.arg(2).tojstring());
        assertTrue(result.arg(3).toboolean());
        assertEquals(unknown("getCameraCharacteristics:851: Unable to retrieve camera characteristics for unknown device 2: " +
                "No such file or directory (-2)"), result.arg(4).tojstring());
        // The message is kept for the process, so the probe runs once
        assertEquals(1, result.arg(5).toint());
    }

    // The hidden open and characteristics call getCameraCharacteristics first, so they answer like it: the checks of
    // openCamera for a null handler on a thread without a looper are not theirs
    @Test
    public void hiddenCameraOpenIsUnknown() throws Exception {
        Globals globals = camera("  error('vm error: java.lang.IllegalArgumentException: Camera ' .. id .. ' is unknown', 0)");
        Varargs result = Scripts.run(globals,
                "looper = nil\n" +
                        "local open, portrait = cameraof('3', 'callback', nil, 0), cameraof('4', false)\n" +
                        "return before(hookof('openCameraDeviceUserAsync/handler'), open), tostring(open.result),\n" +
                        "  before(hookof('getCameraCharacteristics/portrait'), portrait), tostring(portrait.result)");
        assertTrue(result.arg(1).toboolean());
        assertEquals(unknown("Camera 3 is unknown"), result.arg(2).tojstring());
        assertTrue(result.arg(3).toboolean());
        assertEquals(unknown("Camera 4 is unknown"), result.arg(4).tojstring());
    }

    // Without an error from the probe, the message is the one of Android's text for an unknown id
    @Test
    public void cameraIsUnknownWithoutProbeError() throws Exception {
        Varargs result = Scripts.run(camera("  return nil"),
                "local param = cameraof('7', 'executor', 'callback')\n" +
                        "return before(hookof('openCamera/executor'), param), tostring(param.result)");
        assertTrue(result.arg(1).toboolean());
        assertEquals(unknown("Camera id 7 does not match any currently connected camera device"), result.arg(2).tojstring());
    }

    // A device without the camera service throws in CameraManager, with a message which names no id and no cause
    @Test
    public void cameraServiceIsMissing() throws Exception {
        Varargs result = Scripts.run(camera("  error('vm error: java.lang.IllegalArgumentException: No cameras available on device', 0)"),
                "local param = cameraof('0')\n" +
                        "return before(hookof('getCameraCharacteristics'), param), tostring(param.result)");
        assertTrue(result.arg(1).toboolean());
        assertEquals("java.lang.IllegalArgumentException(No cameras available on device)", result.arg(2).tojstring());
    }

    // When the cause cannot be made, the call still gets the exception, which keeps the real camera closed
    @Test
    public void cameraCauseCannotBeMade() throws Exception {
        Globals globals = camera("  error('vm error: java.lang.IllegalArgumentException: Unknown camera ID ' .. id, 0)");
        Varargs result = Scripts.run(globals, "local made = luajava.newInstance\n" +
                "luajava.newInstance = function(class, ...)\n" +
                "  if class == 'android.os.ServiceSpecificException' then error('refused') end\n" +
                "  return made(class, ...)\n" +
                "end\n" +
                "local param = cameraof('0')\n" +
                "return before(hookof('getCameraCharacteristics'), param), tostring(param.result)");
        assertTrue(result.arg(1).toboolean());
        assertEquals("java.lang.IllegalArgumentException(Unknown camera ID 0)", result.arg(2).tojstring());
    }

    // Android checks the id, the callback and the executor before it looks for the camera, so a null one gets the
    // error of the method itself, like a null handler on a thread without a looper; with a looper Android opens the
    // camera, so the hook answers
    @Test
    public void cameraArgumentsAreChecked() throws Exception {
        Globals globals = camera("  error('vm error: java.lang.IllegalArgumentException: Unknown camera ID ' .. id, 0)");
        Varargs result = Scripts.run(globals,
                "looper = nil\n" +
                        "local calls = { { 'openCamera', cameraof(nil, 'callback', 'handler') },\n" +
                        "  { 'openCamera', cameraof('0', nil, 'handler') }, { 'openCamera', cameraof('0', 'callback') },\n" +
                        "  { 'openCamera/executor', cameraof(nil, 'executor', 'callback') },\n" +
                        "  { 'openCamera/executor', cameraof('0', nil, 'callback') },\n" +
                        "  { 'openCamera/executor', cameraof('0', 'executor') },\n" +
                        "  { 'getCameraCharacteristics', cameraof(nil) }, { 'getTorchStrengthLevel', cameraof(nil) },\n" +
                        "  { 'setTorchMode', cameraof(nil, true) } }\n" +
                        "for _, call in ipairs(calls) do\n" +
                        "  if before(hookof(call[1]), call[2]) or call[2].result ~= nil then return call[1] end\n" +
                        "end\n" +
                        "local given = cameraof('0', 'callback', 'handler')\n" +
                        "local answered = before(hookof('openCamera'), given)\n" +
                        "looper = 'looper'\n" +
                        "local param = cameraof('0', 'callback')\n" +
                        "return answered, tostring(given.result), before(hookof('openCamera'), param), tostring(param.result), probes");
        // A call the hook answered is named instead
        assertEquals("true", result.arg(1).tojstring());
        assertEquals(unknown("Unknown camera ID 0"), result.arg(2).tojstring());
        assertTrue(result.arg(3).toboolean());
        assertEquals(unknown("Unknown camera ID 0"), result.arg(4).tojstring());
        assertEquals(1, result.arg(5).toint());
    }

    // The torch of a camera the app cannot see gets the error of the torch for an unknown id, which the probe asks
    // with the torch off
    @Test
    public void torchIsUnknown() throws Exception {
        Globals globals = camera("  error('not this probe')");
        Varargs result = Scripts.run(globals,
                "local param = cameraof('0', true)\n" +
                        "return before(hookof('setTorchMode'), param), tostring(param.result), torch, probes");
        assertTrue(result.arg(1).toboolean());
        assertEquals(unknown("Camera ID \"0\" is a not valid camera ID"), result.arg(2).tojstring());
        assertFalse(result.arg(3).toboolean());
        assertEquals(0, result.arg(4).toint());
    }

    // The torch strength of an unknown camera is a CameraAccessException with the reason CAMERA_ERROR, which starts
    // its message, of ERROR_INVALID_OPERATION of the camera service
    @Test
    public void torchStrengthIsUnknown() throws Exception {
        Varargs result = Scripts.run(camera("  error('not this probe')"),
                "local param = cameraof('0')\n" +
                        "return before(hookof('getTorchStrengthLevel'), param), tostring(param.result), probes");
        assertTrue(result.arg(1).toboolean());
        String text = "getTorchStrengthLevel:924: Unable to retrieve torch strength level for device 0: No such file or directory (-2)";
        assertEquals("android.hardware.camera2.CameraAccessException(3, " + text + ") caused by android.os.ServiceSpecificException(10, " +
                text + ")", result.arg(2).tojstring());
        assertEquals(0, result.arg(3).toint());
    }

    // An error of the probe which does not name its id, like of a camera service which is not up yet, is the answer of
    // that call only, so the next call asks again and gets the error for an unknown camera
    @Test
    public void torchStrengthIsAskedAgainWhenTheServiceWasDown() throws Exception {
        Varargs result = Scripts.run(camera("  error('not this probe')"),
                "local real, asked = manager.getTorchStrengthLevel, 0\n" +
                        "manager.getTorchStrengthLevel = function(self, id)\n" +
                        "  asked = asked + 1\n" +
                        "  if asked == 1 then\n" +
                        "    error('vm error: android.hardware.camera2.CameraAccessException: CAMERA_DISCONNECTED (2): ' ..\n" +
                        "      'Camera service is currently unavailable', 0)\n" +
                        "  end\n" +
                        "  return real(self, id)\n" +
                        "end\n" +
                        "local first, second = cameraof('0'), cameraof('0')\n" +
                        "return before(hookof('getTorchStrengthLevel'), first), tostring(first.result),\n" +
                        "  before(hookof('getTorchStrengthLevel'), second), tostring(second.result), asked");
        assertTrue(result.arg(1).toboolean());
        assertEquals("android.hardware.camera2.CameraAccessException(2, Camera service is currently unavailable)",
                result.arg(2).tojstring());
        assertTrue(result.arg(3).toboolean());
        String text = "getTorchStrengthLevel:924: Unable to retrieve torch strength level for device 0: No such file or directory (-2)";
        assertEquals("android.hardware.camera2.CameraAccessException(3, " + text + ") caused by android.os.ServiceSpecificException(10, " +
                text + ")", result.arg(4).tojstring());
        assertEquals(2, result.arg(5).toint());
    }

    // The message of a Java exception in LuaJ has the form the probe reads, like the one of getCameraCharacteristics
    @Test
    public void javaExceptionHasTheProbePattern() throws Exception {
        Varargs result = Scripts.run(Scripts.load("camera2_open", null),
                "local ok, err = pcall(function() return luajava.bindClass('java.lang.Character'):toChars(-1) end)\n" +
                        "return ok, string.match(tostring(err), 'java%.lang%.IllegalArgumentException: (.*)$')");
        assertFalse(result.arg(1).toboolean());
        assertFalse(result.arg(2).isnil());
    }

    // The cause the script sets on an exception made with a message, like the error of the camera service, stays
    @Test
    public void javaExceptionKeepsTheCause() throws Exception {
        Varargs result = Scripts.run(Scripts.load("camera2_open", null),
                "local made = luajava.newInstance('java.lang.IllegalArgumentException', 'message')\n" +
                        "local ok, cause = pcall(luajava.newInstance, 'java.lang.IllegalStateException', 'cause')\n" +
                        "made:initCause(cause)\n" +
                        "return ok, made:getMessage(), made:getCause():getMessage()");
        assertTrue(result.arg(1).toboolean());
        assertEquals("message", result.arg(2).tojstring());
        assertEquals("cause", result.arg(3).tojstring());
    }

    // The setup of a camera the app cannot see gets the error of Android for an id missing from its camera list, for
    // every id; a null id goes to Android, which refuses it first
    @Test
    public void cameraSetupIsUnknown() throws Exception {
        Globals globals = load("camera_setup");
        Scripts.run(globals, "luajava = { newInstance = function(class, message) return class .. ': ' .. message end }");
        check(globals, "return before_(hookof('isCameraDeviceSetupSupported'), paramof(nil, { [0] = '0' }))", true, true,
                "java.lang.IllegalArgumentException: Camera ID '0' not available on device.");
        check(globals, "return before_(hookof('getCameraDeviceSetup'), paramof(nil, { [0] = '99' }))", true, true,
                "java.lang.IllegalArgumentException: Camera ID '99' not available on device.");
        check(globals, "return before_(hookof('isCameraDeviceSetupSupported'), paramof(nil, {}))", false, false, null);
    }

    // Concurrent sessions of cameras the app cannot see are not supported, like on a device without concurrent cameras;
    // a null or empty map goes to Android, which refuses it first
    @Test
    public void concurrentSessionsAreNotSupported() throws Exception {
        Globals globals = load("camera_setup");
        Scripts.run(globals, "function mapof(size) return { size = function(self) return size end } end");
        String hook = "hookof('isConcurrentSessionConfigurationSupported')";
        Varargs result = Scripts.run(globals, "return before_(" + hook + ", paramof(nil, { [0] = mapof(2) }))");
        assertTrue(result.arg(1).toboolean());
        assertTrue(result.arg(2).toboolean());
        assertFalse(result.arg(3).toboolean());
        assertTrue(result.arg(3).isboolean());
        check(globals, "return before_(" + hook + ", paramof(nil, { [0] = mapof(0) }))", false, false, null);
        check(globals, "return before_(" + hook + ", paramof(nil, {}))", false, false, null);
    }

    // A camera id has no camcorder profiles: get throws Android's error for a missing profile, while the errors of
    // Android's checks of the quality and no profile stay
    @Test
    public void camcorderProfilesAreMissing() throws Exception {
        Globals globals = load("camcorder_profile");
        Scripts.run(globals, "luajava = { newInstance = function(class, message) return class .. ': ' .. message end }");
        check(globals, "return after_(hookof('get'), paramof('profile'))", true, true,
                "java.lang.RuntimeException: Error retrieving camcorder profile params");
        check(globals, "return after_(hookof('get'), paramof(nil, {}, nil, 'java.lang.IllegalArgumentException'))", false, false,
                null);
        check(globals, "return after_(hookof('get'), paramof(nil))", false, false, null);
    }

    // The version of the camera hardware is not set, like on devices without it: get gives null for its key, also
    // for one the app makes by name, its tag leaves the hidden list of the available keys, and getKeys lists the other
    // keys, the same list each time for the same camera
    @Test
    public void cameraVersionIsNotSet() throws Exception {
        Globals globals = load("camera_characteristics");
        Scripts.run(globals, "function keyof(name) return { getName = function(self) return name end } end\n" +
                "function listof(...)\n" +
                "  local list = { items = { ... } }\n" +
                "  function list:size() return #self.items end\n" +
                "  function list:get(index) return self.items[index + 1] end\n" +
                "  function list:add(item) self.items[#self.items + 1] = item end\n" +
                "  return list\n" +
                "end\n" +
                // The hidden list is a real int[] or Integer[], made with the real luajava like on the device
                "jvm = luajava\n" +
                "function intsof(boxed, ...)\n" +
                "  local integer = jvm.bindClass('java.lang.Integer')\n" +
                "  local ints = jvm.bindClass('java.lang.reflect.Array')\n" +
                "    :newInstance(boxed and integer or integer.TYPE, select('#', ...))\n" +
                "  for index, tag in ipairs({ ... }) do ints[index] = tag end\n" +
                "  return ints\n" +
                "end\n" +
                "function keysof(result, class)\n" +
                "  local param = paramof(result, { [0] = keyof('android.request.availableCharacteristicsKeys') })\n" +
                "  param.isInstance = function(self, object, name) return name == class end\n" +
                "  return param\n" +
                "end\n" +
                "luajava = { newInstance = function(name) assert(name == 'java.util.ArrayList', name) return listof() end,\n" +
                "  bindClass = function(name)\n" +
                "    if name == 'java.lang.reflect.Array' or name == 'java.lang.Integer' then return jvm.bindClass(name) end\n" +
                "    assert(name == 'java.util.Collections', name)\n" +
                "    return { unmodifiableList = function(self, list) list.unmodifiable = true return list end } end }\n" +
                "version, size, facing = keyof('android.info.version'), keyof('android.sensor.info.physicalSize'),\n" +
                "  keyof('android.lens.facing')\n" +
                "camera, other = {}, {}");
        check(globals, "return after_(hookof('get'), paramof('ISP 2.1 IMX766', { [0] = version }))", true, true, null);
        check(globals, "return after_(hookof('get'), paramof('5.6x4.2', { [0] = size }))", false, false, "5.6x4.2");
        check(globals, "return after_(hookof('get'), paramof(nil, { [0] = version }))", false, false, null);
        // A key of the version's name and a type without a marshaler throws only where the version is set
        check(globals, "return after_(hookof('get'), paramof(nil, { [0] = version }, nil, 'exception'))", true, true, null);
        check(globals, "return after_(hookof('get'), paramof('x', { [0] = size }, nil, 'exception'))", false, false, "x");
        check(globals, "return after_(hookof('get'), paramof(nil, {}, nil, 'exception'))", false, false, null);

        // The hidden list loses the tag of the version (0x150001) and keeps the other tags in their order and its type,
        // the int[] of Android's own key and the Integer[] of a key the app makes
        for (String[] c : new String[][]{{"false", "[I"}, {"true", "[Ljava.lang.Integer;"}}) {
            Varargs keys = Scripts.run(globals, "local real = intsof(" + c[0] + ", 0x80005, 0x150001, 0x150000, 0xF0005)\n" +
                    "local param = keysof(real, '" + c[1] + "')\n" +
                    "return after(hookof('get'), param), param.set, jvm.bindClass('java.util.Arrays'):toString(param.result),\n" +
                    "  real['length'], param.result");
            assertTrue(keys.arg(1).toboolean());
            assertTrue(keys.arg(2).toboolean());
            assertEquals("[524293, 1376256, 983045]", keys.arg(3).tojstring());
            assertEquals(4, keys.arg(4).toint());
            assertEquals(c[1], keys.arg(5).touserdata().getClass().getName());
        }
        // A list without the version, a result of another type and none stay as they are
        Varargs same = Scripts.run(globals, "local real = intsof(false, 0x80005, 0x150000)\n" +
                "local param, other, none = keysof(real, '[I'), keysof(arrayof(0x150001), '[J'), keysof(nil, '[I')\n" +
                "return after(hookof('get'), param), param.set, param.result == real, after(hookof('get'), other), other.set,\n" +
                "  after(hookof('get'), none), none.set");
        for (int index = 1; index <= 7; index++)
            assertEquals("arg " + index, index == 3, same.arg(index).toboolean());

        Varargs result = Scripts.run(globals,
                "local real = listof(size, version, facing)\n" +
                        "local first, second = paramof(real, {}, camera), paramof(real, {}, camera)\n" +
                        "local restricted = after(hookof('getKeys'), first)\n" +
                        "after(hookof('getKeys'), second)\n" +
                        "return restricted, first.result.unmodifiable, first.result:size(), first.result:get(0):getName(),\n" +
                        "  first.result:get(1):getName(), second.result == first.result, real:size()");
        assertTrue(result.arg(1).toboolean());
        assertTrue(result.arg(2).toboolean());
        assertEquals(2, result.arg(3).toint());
        assertEquals("android.sensor.info.physicalSize", result.arg(4).tojstring());
        assertEquals("android.lens.facing", result.arg(5).tojstring());
        assertTrue(result.arg(6).toboolean());
        assertEquals(3, result.arg(7).toint());

        // A camera without the version keeps its list
        Varargs plain = Scripts.run(globals, "local real = listof(size, facing)\n" +
                "local param = paramof(real, {}, other)\n" +
                "return after(hookof('getKeys'), param), param.set, param.result == real");
        assertFalse(plain.arg(1).toboolean());
        assertFalse(plain.arg(2).toboolean());
        assertTrue(plain.arg(3).toboolean());
    }

    @Test
    public void genericValues() throws Exception {
        String[][] cases = {
                // script, result, restricted, fake
                {"generic_null_value", "'x'", "true", null}, {"generic_null_value", "nil", "false", null},
                {"generic_unknown_value", "'x'", "true", "unknown"}, {"generic_unknown_value", "nil", "false", null},
                {"generic_true_value", "false", "true", "true"}, {"generic_true_value", "true", "false", "true"},
                {"generic_zero_value", "5", "true", "0"}, {"generic_zero_value", "0", "false", "0"},
                {"generic_empty_text", "'x'", "true", ""}, {"generic_empty_text", "''", "false", ""},
                {"generic_empty_text", "nil", "false", null},
                {"advertisingidclient$info_getid", "'38400000-8cf0-11bd-b23e-10b96e40000d'", "true",
                        "00000000-0000-0000-0000-000000000000"},
                {"advertisingidclient$info_getid", "nil", "false", null},
                // Deleted by the user already: no restriction
                {"advertisingidclient$info_getid", "'00000000-0000-0000-0000-000000000000'", "false",
                        "00000000-0000-0000-0000-000000000000"}};
        for (String[] c : cases) {
            boolean restricted = Boolean.parseBoolean(c[2]);
            check(load(c[0]), "return after_(hookof('get'), paramof(" + c[1] + "))", restricted, restricted, c[3]);
        }
        // The exception of the method stays, like the SecurityException of getUserCreationTime for another user
        Varargs thrown = Scripts.run(load("generic_zero_value"),
                "local param = paramof(nil, {}, nil, 'java.lang.SecurityException')\nreturn after(nil, param), param.set");
        assertFalse(thrown.arg1().toboolean());
        assertFalse(thrown.arg(2).toboolean());
    }

    // The app set id which the library of Play services made itself, as it does when the service of Play services
    // cannot be bound, stays: it is in the app's preferences app_set_id_storage, read with the hooks off and with the
    // disk reads and writes allowed by StrictMode, whose policy is the app's again after, also when the read fails.
    // Another id, of Play services, is zeros, also when the preferences fail, and the advertising id is never compared
    // with them.
    @Test
    public void appSetIdOfTheLibraryStays() throws Exception {
        Globals globals = load("advertisingidclient$info_getid");
        String appset = String.join("\n",
                "policy = 'app'",
                "luajava = { bindClass = function(name) assert(name == 'android.os.StrictMode', name)",
                "  return { allowThreadDiskWrites = function(self) local old = policy; policy = 'writes'; return old end,",
                "    setThreadPolicy = function(self, value) policy = value end } end }",
                "function appsetof(result, stored, class)",
                "  local param = paramof(result)",
                "  param.getApplicationContext = function(self)",
                "    return { getSharedPreferences = function(self, name, mode)",
                "      assert(unhooked and policy == 'writes' and name == 'app_set_id_storage' and mode == 0, name)",
                "      if stored == 'error' then error('Preferences failed') end",
                "      return { getString = function(self, key, default)",
                "        assert(key == 'app_set_id' and default == nil, key) return stored end } end }",
                "  end",
                "  local hook = hookof('getId', class or 'com.google.android.gms.appset.AppSetIdInfo')",
                "  local restricted, set, value = after_(hook, param)",
                "  assert(policy == 'app', policy)",
                "  return restricted, set, value",
                "end\n");
        String own = "'a1b2c3d4-0000-4000-8000-123456789abc'", zeros = "00000000-0000-0000-0000-000000000000";
        check(globals, appset + "return appsetof(" + own + ", " + own + ")", false, false, own.replace("'", ""));
        for (String other : new String[]{"'b2c3d4e5-0000-4000-8000-123456789abc', " + own, own + ", nil", own + ", 'error'",
                own + ", " + own + ", 'com.google.android.gms.ads.identifier.AdvertisingIdClient$Info'"})
            check(globals, appset + "return appsetof(" + other + ")", true, true, zeros);
    }

    // An empty collection like Android's: unmodifiable of the same kind when Android's is, like the bonded Bluetooth
    // devices (a set) and the devices of Wi-Fi Direct (a collection), else a new one which can be changed, an ArraySet
    // for an ArraySet
    @Test
    public void emptyCollectionsLikeAndroids() throws Exception {
        Globals globals = load("generic_empty");
        Varargs result = Scripts.run(globals,
                "luajava = { newInstance = function(name) return name end,\n" +
                        "  bindClass = function(name) return { unmodifiableSet = function(self, c) return 'set of ' .. c end,\n" +
                        "    unmodifiableList = function(self, c) return 'list of ' .. c end,\n" +
                        "    unmodifiableCollection = function(self, c) return 'collection of ' .. c end } end }\n" +
                        // A collection of Android by the name of its class and the interfaces it has
                        "local function of(class, kinds) return { kinds = kinds, isEmpty = function() return false end,\n" +
                        "  getClass = function() return { getName = function() return class end } end } end\n" +
                        "local function empty(result) local param = paramof(result)\n" +
                        "  param.isInstance = function(self, object, name) return name == 'java.util.Collection' or object.kinds[name] end\n" +
                        "  after(nil, param) return param.result end\n" +
                        "local U = 'java.util.Collections$UnmodifiableCollection'\n" +
                        "return empty(of('java.util.Collections$UnmodifiableSet', { ['java.util.Set'] = true, [U] = true })),\n" +
                        "  empty(of('java.util.Collections$UnmodifiableCollection', { [U] = true })),\n" +
                        "  empty(of('java.util.Collections$UnmodifiableRandomAccessList', { ['java.util.List'] = true, [U] = true })),\n" +
                        "  empty(of('java.util.ArrayList', { ['java.util.List'] = true })),\n" +
                        "  empty(of('android.util.ArraySet', { ['java.util.Set'] = true, ['android.util.ArraySet'] = true }))");
        assertEquals("set of java.util.HashSet", result.arg(1).tojstring());
        assertEquals("collection of java.util.ArrayList", result.arg(2).tojstring());
        assertEquals("list of java.util.ArrayList", result.arg(3).tojstring());
        assertEquals("java.util.ArrayList", result.arg(4).tojstring());
        // The concurrent camera ids, an ArraySet of Android, which prints {} when empty
        assertEquals("android.util.ArraySet", result.arg(5).tojstring());
    }

    // Opt-outs by the last boolean argument: false, also for null of a Boolean, and true; like
    // setAnalyticsCollectionEnabled(enabled), submitPolicyGrantResult(context, granted) and setHasUserConsent(consent,
    // context) of AppLovin, of which the context stays
    @Test
    public void genericArguments() throws Exception {
        String[][] cases = {
                // script, argument, restricted, argument after
                {"generic_false_argument", "true", "true", "false"}, {"generic_false_argument", "nil", "true", "false"},
                {"generic_false_argument", "false", "false", "false"},
                {"generic_true_argument", "false", "true", "true"}, {"generic_true_argument", "true", "false", "true"}};
        for (String[] c : cases) {
            Varargs single = Scripts.run(load(c[0]), "local param = paramof(nil, { [0] = " + c[1] + " })\n" +
                    "local hook = { getParameterTypes = function(self) return arrayof('java.lang.Boolean') end }\n" +
                    "return before(hook, param), param.args[0]");
            assertEquals(c[0] + " " + c[1], Boolean.parseBoolean(c[2]), single.arg1().toboolean());
            assertEquals(c[0] + " " + c[1], c[3], single.arg(2).tojstring());
            Varargs last = Scripts.run(load(c[0]), "local param = paramof(nil, { [0] = 'context', [1] = " + c[1] + " })\n" +
                    "local hook = { getParameterTypes = function(self) return arrayof('android.content.Context', 'boolean') end }\n" +
                    "return before(hook, param), param.args[1], param.args[0]");
            assertEquals(c[0] + " " + c[1], Boolean.parseBoolean(c[2]), last.arg1().toboolean());
            assertEquals(c[0] + " " + c[1], c[3], last.arg(2).tojstring());
            assertEquals("context", last.arg(3).tojstring());
            Varargs first = Scripts.run(load(c[0]), "local param = paramof(nil, { [0] = " + c[1] + ", [1] = 'context' })\n" +
                    "local hook = { getParameterTypes = function(self) return arrayof('boolean', 'android.content.Context') end }\n" +
                    "return before(hook, param), param.args[0], param.args[1]");
            assertEquals(c[0] + " " + c[1], Boolean.parseBoolean(c[2]), first.arg1().toboolean());
            assertEquals(c[0] + " " + c[1], c[3], first.arg(2).tojstring());
            assertEquals("context", first.arg(3).tojstring());
        }
        assertEquals(Scripts.function("generic_false_argument", "switch"), Scripts.function("generic_true_argument", "switch"));
    }

    // A geofence and a request of play-services-location, with the names R8 gives their fields; final in the library,
    // which ART lets reflection set once accessible, unlike newer JDKs
    public static final class Fence {
        private String zza;
        private double zzd;
        private double zze;
        private float zzf;

        Fence(String id, double latitude, double longitude, float radius) {
            zza = id;
            zzd = latitude;
            zze = longitude;
            zzf = radius;
        }
    }

    // The initial trigger is the one int field of the request, besides the constants
    public static final class Request {
        public static final int INITIAL_TRIGGER_EXIT = 2;
        private final java.util.List<Object> zza;
        private int zzb = 7;
        private org.luaj.vm2.LuaTable parcel;
        private Integer flags;

        Request(Object... fences) {
            zza = java.util.Arrays.asList(fences);
        }

        public void writeToParcel(org.luaj.vm2.LuaTable parcel, int flags) {
            this.parcel = parcel;
            this.flags = flags;
        }
    }

    // Play services gets a copy of the request, read back from a parcel of it, with each fence at 0, 0 and 0.1 m and
    // without INITIAL_TRIGGER_EXIT, written without the hooks into the parcel of the call instead of the request of the
    // app, which keeps the region it set and the library checked; a fence of other fields fails before anything is
    // written, a null parcel throws like without the hook
    @Test
    public void geofencesLeaveAtZero() throws Exception {
        Globals globals = load("geofencingrequest_writetoparcel");
        String app = "local bind = luajava.bindClass\n" +
                "luajava.bindClass = function(name)\n" +
                "  if name ~= 'android.os.Parcel' then return bind(name) end\n" +
                "  return { obtain = function(self)\n" +
                "    scratch = { setDataPosition = function(self, position) self.position = position end,\n" +
                "      recycle = function(self) self.recycled = true end }\n" +
                "    return scratch end }\n" +
                "end\n" +
                "app = { writeToParcel = function(self, parcel, flags) parcel.request = self parcel.unhooked = unhooked end,\n" +
                "  CREATOR = { createFromParcel = function(self, parcel)\n" +
                "    return parcel.request == app and parcel.position == 0 and copy end } }\n" +
                "parcel = {}\n";
        Fence a = new Fence("a", 52.37, 4.89, 200f);
        Fence b = new Fence("b", -33.87, 151.21, 50f);
        Request copy = new Request(a, b);
        globals.set("copy", CoerceJavaToLua.coerce(copy));
        Varargs result = Scripts.run(globals, app + "local param = paramof(nil, { [0] = parcel, [1] = 3 }, app)\n" +
                "return before(nil, param), param.set, param.result, scratch.unhooked, scratch.recycled, parcel");
        assertTrue(result.arg1().toboolean());
        assertTrue(result.arg(2).toboolean());
        assertTrue(result.arg(3).isnil());
        assertTrue(result.arg(4).toboolean());
        assertTrue(result.arg(5).toboolean());
        assertTrue(result.arg(6) == copy.parcel);
        assertEquals(Integer.valueOf(3), copy.flags);
        assertEquals(5, copy.zzb);
        for (Fence fence : new Fence[]{a, b}) {
            assertEquals(0, fence.zzd, 0);
            assertEquals(0, fence.zze, 0);
            assertEquals(0.1f, fence.zzf, 0);
        }
        assertEquals("a", a.zza);

        Request odd = new Request(new Object());
        globals.set("copy", CoerceJavaToLua.coerce(odd));
        result = Scripts.run(globals, app + "local param = paramof(nil, { [0] = parcel, [1] = 0 }, app)\n" +
                "local ok, message = pcall(before, nil, param)\n" +
                "return ok, message, param.set");
        assertFalse(result.arg1().toboolean());
        assertTrue(result.arg(2).tojstring(), result.arg(2).tojstring().contains("Geofence region unknown"));
        assertFalse(result.arg(3).toboolean());
        assertTrue(odd.parcel == null);

        // A request without one list of fences fails the same way
        globals.set("copy", CoerceJavaToLua.coerce(new Fence("c", 1, 2, 3f)));
        result = Scripts.run(globals, app + "local param = paramof(nil, { [0] = parcel, [1] = 0 }, app)\n" +
                "local ok, message = pcall(before, nil, param)\n" +
                "return ok, message, param.set");
        assertFalse(result.arg1().toboolean());
        assertTrue(result.arg(2).tojstring(), result.arg(2).tojstring().contains("Geofence list unknown"));
        assertFalse(result.arg(3).toboolean());

        assertFalse(Scripts.run(globals, "local param = paramof(nil, {}, app)\n" +
                "return before(nil, param) or param.set").arg1().toboolean());
    }

    // The region the app gives a location fence of Awareness or the geofence builder of HMS is at 0, 0 with a radius of
    // 0.1 m
    @Test
    public void geofenceAtZero() throws Exception {
        Varargs result = Scripts.run(load("geofence$builder_setcircularregion"),
                "local param = paramof(nil, { [0] = 52.37, [1] = 4.89, [2] = 100 })\n" +
                        "return before(nil, param), param.args[0], param.args[1], param.args[2]");
        assertTrue(result.arg1().toboolean());
        assertEquals(0, result.arg(2).todouble(), 0);
        assertEquals(0, result.arg(3).todouble(), 0);
        assertEquals(0.1, result.arg(4).todouble(), 0);
        // Values out of range stay, so the checks of the library throw with the value of the app; a radius of 0, which
        // LocationFence takes, stays too, at 0, 0
        Varargs invalid = Scripts.run(load("geofence$builder_setcircularregion"),
                "local latitude = paramof(nil, { [0] = 91, [1] = 4.89, [2] = 100 })\n" +
                        "local longitude = paramof(nil, { [0] = 52.37, [1] = 184.89, [2] = -1 })\n" +
                        "local nan = paramof(nil, { [0] = 0 / 0, [1] = -180, [2] = 0 })\n" +
                        "before(nil, latitude) before(nil, longitude) before(nil, nan)\n" +
                        "return latitude.args[0], latitude.args[1], latitude.args[2], longitude.args[0], longitude.args[1],\n" +
                        "  longitude.args[2], nan.args[0] ~= nan.args[0], nan.args[1], nan.args[2]");
        assertEquals(91, invalid.arg(1).todouble(), 0);
        assertEquals(0, invalid.arg(2).todouble(), 0);
        assertEquals(0.1, invalid.arg(3).todouble(), 0);
        assertEquals(0, invalid.arg(4).todouble(), 0);
        assertEquals(184.89, invalid.arg(5).todouble(), 0);
        assertEquals(-1, invalid.arg(6).todouble(), 0);
        assertTrue(invalid.arg(7).toboolean());
        assertEquals(0, invalid.arg(8).todouble(), 0);
        assertEquals(0, invalid.arg(9).todouble(), 0);
    }

    // The activity is unknown, in a mutable list like the one of Play services, detected now and not at the time of the
    // real result, by the constructor the creator uses, and with the int fields of it, the detector id and in 10.0.1 and
    // older the version code, whatever their order, each else the one of a new result, under extractResult and the
    // creator alike; the extras and static fields are left out. When the members are missing, which R8 can remove,
    // extractResult gives no result rather than the real one, and the creator, whose readers fail on none, leaves it;
    // objects of other classes, of a creator R8 merged, stay
    @Test
    public void activityIsUnknown() throws Exception {
        Globals globals = load("activityrecognitionresult_extractresult");
        String result = "com.google.android.gms.location.ActivityRecognitionResult";
        Scripts.run(globals, "luajava = { new = function(class, ...)\n" +
                "    return { class = class, args = { ... }, n = select('#', ...) } end,\n" +
                "  newInstance = function(name) local list = { class = name } list.add = function(self, v) self[#self + 1] = v end\n" +
                "    return list end }\n" +
                "local base = paramof\n" +
                "function paramof(...) local param = base(...)\n" +
                "  param.findClass = function(self, name) return name end\n" +
                "  param.isInstance = function(self, object, name) return object ~= nil and object.class == name end\n" +
                "  return param end\n" +
                // The clocks are later than the times of the real results, which must not be copied
                "clocks = { ['java.lang.System'] = { currentTimeMillis = function(self) return 3000 end },\n" +
                "  ['android.os.SystemClock'] = { elapsedRealtime = function(self) return 2000 end } }");
        // The fields of 9.8.0 in the order of ART, by name, with the final version code after the detector id and a
        // static int, then those of 10.0.1, where a version code which cannot be set comes before the detector id; each
        // field sets a slot of its own in the fake, so the slots tell which ones were copied
        Scripts.run(globals, "function field(name, type, modifiers, value, broken) return { getType = function(self) return type end,\n" +
                "  getModifiers = function(self) return modifiers end, setAccessible = function(self, on) self.on = on end,\n" +
                "  getInt = function(self, object) assert(self.on and object.real) return value end,\n" +
                "  setInt = function(self, object, v) assert(self.on and object.n == 5 and not broken) object[name] = v end } end\n" +
                "fields = { length = 7, field('ajD', 'java.util.List', 0, 'list'), field('ajE', 'long', 0, 1000),\n" +
                "  field('ajF', 'long', 0, 500), field('ajG', 'int', 0, 7), field('extras', 'android.os.Bundle', 0, 'extras'),\n" +
                "  field('mVersionCode', 'int', 18, 2), field('SHARED', 'int', 25, 9) }\n" +
                "luajava.bindClass = function(name) if clocks[name] then return clocks[name] end\n" +
                "  assert(name == 'java.lang.Class')\n" +
                "  return { getDeclaredFields = function(class) assert(class == '" + result + "') return fields end,\n" +
                "    getName = function(type) return type end } end");
        Varargs found = Scripts.run(globals, "local real = { class = '" + result + "', real = true,\n" +
                "  getTime = function(self) return 1000 end, getElapsedRealtimeMillis = function(self) return 500 end }\n" +
                "local param = paramof(real)\n" +
                "after(hookof('extractResult'), param)\n" +
                "local fake = param.result\n" +
                "local creator = paramof(real)\n" +
                "after(hookof('CREATOR:createFromParcel'), creator)\n" +
                "local created = creator.result\n" +
                "fields = { length = 3, field('mVersionCode', 'int', 18, 2, true), field('zzbiN', 'java.util.List', 0, 'list'),\n" +
                "  field('zzbiQ', 'int', 0, 7) }\n" +
                "local older = paramof(real)\n" +
                "after(hookof('CREATOR:createFromParcel'), older)\n" +
                "local later = older.result\n" +
                "luajava.bindClass = function(name) return clocks[name] or error('hidden') end\n" +
                "local unread = paramof({ class = '" + result + "', getTime = function(self) return 1000 end,\n" +
                "  getElapsedRealtimeMillis = function(self) return 500 end })\n" +
                "after(hookof('extractResult'), unread)\n" +
                "return fake.n, fake.args[1][1].args[1], fake.args[2], fake.args[3], fake.args[4], fake.args[5],\n" +
                "  fake.ajG, fake.mVersionCode, fake.extras == nil and fake.SHARED == nil and fake.ajE == nil,\n" +
                "  unread.result.n, unread.result.args[4], unread.result.ajG, later.zzbiQ, later.mVersionCode,\n" +
                "  created.n, created.ajG, created.mVersionCode, created.extras == nil and created.SHARED == nil");
        assertEquals(5, found.arg(1).toint());
        assertEquals(4, found.arg(2).toint());
        assertEquals(3000, found.arg(3).toint());
        assertEquals(2000, found.arg(4).toint());
        assertEquals(0, found.arg(5).toint());
        assertTrue(found.arg(6).isnil());
        assertEquals(7, found.arg(7).toint());
        assertEquals(2, found.arg(8).toint());
        assertTrue(found.arg(9).toboolean());
        assertEquals(5, found.arg(10).toint());
        assertEquals(0, found.arg(11).toint());
        assertTrue(found.arg(12).isnil());
        assertEquals(7, found.arg(13).toint());
        assertTrue(found.arg(14).isnil());
        assertEquals(5, found.arg(15).toint());
        assertEquals(7, found.arg(16).toint());
        assertEquals(2, found.arg(17).toint());
        assertTrue(found.arg(18).toboolean());
        Varargs results = Scripts.run(globals, "local real = { class = '" + result + "', getTime = function(self) return 1000 end,\n" +
                "  getElapsedRealtimeMillis = function(self) return 500 end }\n" +
                "local param = paramof(real)\n" +
                "local restricted = after(hookof('extractResult'), param)\n" +
                "local fake = param.result\n" +
                "local activities = fake.args[1]\n" +
                "local detected = activities[1]\n" +
                "local creator = paramof(real)\n" +
                "after(hookof('CREATOR:createFromParcel'), creator)\n" +
                "local stripped = { class = '" + result + "', getElapsedRealtimeMillis = function(self) return 500 end }\n" +
                "local function renamed(self, name) error('renamed') end\n" +
                "local extract = paramof(stripped)\n" +
                "extract.findClass = renamed\n" +
                "local none = after(hookof('extractResult'), extract)\n" +
                "local kept = paramof(stripped)\n" +
                "kept.findClass = renamed\n" +
                "local other = paramof({ class = 'com.google.android.gms.location.DetectedActivity' })\n" +
                "return restricted, fake.class, activities.class, #activities, detected.class, detected.args[1], detected.args[2],\n" +
                "  fake.args[2], fake.args[3], fake.args[4], fake.n, none, extract.result, creator.result.class,\n" +
                "  after(hookof('CREATOR:createFromParcel'), kept), kept.set, after(hookof('CREATOR:createFromParcel'), other), other.set");
        assertTrue(results.arg(1).toboolean());
        assertEquals(result, results.arg(2).tojstring());
        assertEquals("java.util.ArrayList", results.arg(3).tojstring());
        assertEquals(1, results.arg(4).toint());
        assertEquals("com.google.android.gms.location.DetectedActivity", results.arg(5).tojstring());
        assertEquals(4, results.arg(6).toint());
        assertEquals(100, results.arg(7).toint());
        assertEquals(3000, results.arg(8).toint());
        assertEquals(2000, results.arg(9).toint());
        assertEquals(0, results.arg(10).toint());
        assertEquals(5, results.arg(11).toint());
        assertTrue(results.arg(12).toboolean());
        assertTrue(results.arg(13).isnil());
        assertEquals(result, results.arg(14).tojstring());
        assertFalse(results.arg(15).toboolean());
        assertFalse(results.arg(16).toboolean());
        assertFalse(results.arg(17).toboolean());
        assertFalse(results.arg(18).toboolean());
        check(globals, "return after_(hookof('extractResult'), paramof(nil))", false, false, null);
    }

    // Awareness returns ActivityRecognitionResult directly from DetectedActivityResponse; this getter must return the
    // same sanitized activity object as the Intent extractor, with no second extraction path.
    @Test
    public void awarenessActivityIsUnknown() throws Exception {
        Globals globals = load("activityrecognitionresult_extractresult");
        String result = "com.google.android.gms.location.ActivityRecognitionResult";
        String response = "com.google.android.gms.awareness.snapshot.DetectedActivityResponse";
        Scripts.run(globals, "luajava = { new = function(class, ...)\n" +
                "    return { class = class, args = { ... }, n = select('#', ...) } end,\n" +
                "  newInstance = function(name) local list = { class = name } list.add = function(self, v) self[#self + 1] = v end\n" +
                "    return list end }\n" +
                "local base = paramof\n" +
                "function paramof(...) local param = base(...)\n" +
                "  param.findClass = function(self, name) return name end\n" +
                "  param.isInstance = function(self, object, name) return object ~= nil and object.class == name end\n" +
                "  return param end\n" +
                "clocks = { ['java.lang.System'] = { currentTimeMillis = function(self) return 3000 end },\n" +
                "  ['android.os.SystemClock'] = { elapsedRealtime = function(self) return 2000 end } }");
        Scripts.run(globals, "local result = '" + result + "'\n" +
                "function field(name, type, modifiers, value) return { getType = function(self) return type end,\n" +
                "  getModifiers = function(self) return modifiers end, setAccessible = function(self, on) self.on = on end,\n" +
                "  getInt = function(self, object) assert(self.on and object.real) return value end,\n" +
                "  setInt = function(self, object, v) assert(self.on and object.n == 5) object[name] = v end } end\n" +
                "fields = { length = 5, field('activities', 'java.util.List', 0), field('time', 'long', 0),\n" +
                "  field('elapsed', 'long', 0), field('detector', 'int', 0, 7), field('VERSION', 'int', 25, 9) }\n" +
                "local real = luajava\n" +
                "luajava.bindClass = function(name) if clocks[name] then return clocks[name] end\n" +
                "  return { getDeclaredFields = function(class) assert(class == result) return fields end,\n" +
                "    getName = function(type) return type end } end");
        Varargs found = Scripts.run(globals, "local result = { class = '" + result + "', real = true }\n" +
                "local response = { class = '" + response + "', getActivityRecognitionResult = function(self) return result end }\n" +
                "local param = paramof(result)\n" +
                "local restricted = after(hookof('getActivityRecognitionResult'), param)\n" +
                "return restricted, param.set, param.result.class, param.result.args[1][1].args[1],\n" +
                "  param.result.args[1][1].args[2], param.result.args[2], param.result.args[3], param.result.detector,\n" +
                "  param.result.n, after(hookof('getActivityRecognitionResult'), paramof({ class = 'else' }))");
        assertTrue(found.arg(1).toboolean());
        assertTrue(found.arg(2).toboolean());
        assertEquals(result, found.arg(3).tojstring());
        assertEquals(4, found.arg(4).toint());
        assertEquals(100, found.arg(5).toint());
        assertEquals(3000, found.arg(6).toint());
        assertEquals(2000, found.arg(7).toint());
        assertEquals(7, found.arg(8).toint());
        assertEquals(5, found.arg(9).toint());
        assertFalse(found.arg(10).toboolean());
    }

    // The activity fences of Awareness tell the fake unknown activity alone: during(UNKNOWN), which the snapshots always
    // give, is always true, while the fences of the other activities and of a change, which never happens, are false; a
    // fence the script cannot combine is left to Play services, which answers for the fake activity too. The class is a
    // Java one, so the calls go through LuaJ like in an app.
    @Test
    public void activityFencesOfAwarenessFollowTheFakeActivity() throws Exception {
        Globals globals = load("detectedactivityfence");
        Scripts.run(globals, "CLASS = 'com.google.android.gms.awareness.fence.AwarenessFence'\n" +
                "function fenceof(method, types, missing) local param = paramof(\n" +
                "    luajava.bindClass(CLASS):named(method), { [0] = types })\n" +
                "  param.findClass = function(self, name) assert(name == CLASS and not missing) return luajava.bindClass(name) end\n" +
                "  local restricted = after(hookof(method), param)\n" +
                "  return restricted, param.set, tostring(param.result)\n" +
                "end");
        String[][] cases = {
                // during(WALKING, RUNNING): false, since the fake activity is neither
                {"'during', { 7, 8, length = 2 }", "and(during, not(during))"},
                // during(UNKNOWN), also asked with another activity: true, like the snapshot of the fake unknown activity
                {"'during', { 4, 7, length = 2 }", "or(during, not(during))"},
                // starting and stopping never happen, also of the fake activity, which changes never
                {"'starting', { 4, length = 1 }", "and(starting, not(starting))"},
                {"'stopping', { 4, length = 1 }", "and(stopping, not(stopping))"},
                // A call without activities is false too, which Android rejects anyway, rather than the real fence
                {"'during', { length = 0 }", "and(during, not(during))"}};
        for (String[] c : cases) {
            Varargs fenced = Scripts.run(globals, "return fenceof(" + c[0] + ")");
            assertTrue(c[0], fenced.arg(1).toboolean());
            assertTrue(c[0], fenced.arg(2).toboolean());
            assertEquals(c[0], c[1], fenced.arg(3).tojstring());
        }
        // No fence of Play services, an exception of the real call, and other methods of the class stay as they are
        for (String call : new String[]{"paramof(nil, { [0] = { 7, length = 1 } })",
                "paramof({ fence = true }, { [0] = { 7, length = 1 } }, nil, 'boom')"}) {
            Varargs kept = Scripts.run(globals, "local param = " + call + "\n" +
                    "local restricted = after(hookof('during'), param)\n" +
                    "return restricted, param.set");
            assertFalse(call, kept.arg(1).toboolean());
            assertFalse(call, kept.arg(2).toboolean());
        }
        Varargs other = Scripts.run(globals, "local param = paramof({ fence = true }, { [0] = { 7, length = 1 } })\n" +
                "return after(hookof('other'), param), param.set");
        assertFalse(other.arg(1).toboolean());
        assertFalse(other.arg(2).toboolean());
        // When the class cannot be found, like when R8 renamed it, the real fence stays rather than none, like a device
        // whose Play services has activity recognition but no fence for it
        Varargs unbound = Scripts.run(globals, "return fenceof('during', { 7, length = 1 }, true)");
        assertFalse(unbound.arg(1).toboolean());
        assertFalse(unbound.arg(2).toboolean());
        assertEquals("during", unbound.arg(3).tojstring());
    }

    // The activity of HMS is OTHERS at 100, in a mutable list, detected now and not at the time of the real response, and
    // its conversions are none; without the members there is no response rather than the real one, and an intent
    // without one stays so; the creators fake the same, which getDataFromIntent then fakes the same again, and without
    // the members keep the real response, since a creator never gives none
    @Test
    public void activityOfHmsIsOthers() throws Exception {
        Globals globals = load("activityidentificationresponse_getdatafromintent");
        String hms = "com.huawei.hms.location.";
        Scripts.run(globals, "luajava = { new = function(class, ...) local args = { ... }\n" +
                "    return { class = class, args = args, n = select('#', ...), getTime = function(self) return args[2] end,\n" +
                "      getElapsedTimeFromReboot = function(self) return args[3] end } end,\n" +
                "  newInstance = function(name) local list = { class = name } list.add = function(self, v) self[#self + 1] = v end\n" +
                "    return list end,\n" +
                // The clocks are later than the times of the real responses, which must not be copied
                "  bindClass = function(name) return ({ ['java.lang.System'] = { currentTimeMillis = function(self) return 3000 end },\n" +
                "    ['android.os.SystemClock'] = { elapsedRealtime = function(self) return 2000 end } })[name] end }\n" +
                "local base = paramof\n" +
                "function paramof(...) local param = base(...)\n" +
                "  param.isInstance = function(self, object, name) return object ~= nil and object.class == name end\n" +
                "  return param end");
        Varargs results = Scripts.run(globals, "local real = { class = '" + hms + "ActivityIdentificationResponse',\n" +
                "  getTime = function(self) return 1000 end, getElapsedTimeFromReboot = function(self) return 500 end }\n" +
                "local param = paramof(real)\n" +
                "local restricted = after(hookof('getDataFromIntent'), param)\n" +
                "local fake = param.result\n" +
                "local datas = fake.args[1]\n" +
                "local conversion = paramof({ class = '" + hms + "ActivityConversionResponse' })\n" +
                "local converted = after(hookof('getDataFromIntent'), conversion)\n" +
                "local bare = { class = '" + hms + "ActivityIdentificationResponse' }\n" +
                "local function renamed(self, name) error('renamed') end\n" +
                "local stripped = paramof(bare)\n" +
                "stripped.findClass = renamed\n" +
                "local none = after(hookof('getDataFromIntent'), stripped)\n" +
                "local parcel = paramof(real)\n" +
                "local created = after(hookof('CREATOR:createFromParcel'), parcel)\n" +
                "local read = paramof(parcel.result)\n" +
                "after(hookof('getDataFromIntent'), read)\n" +
                "local kept = paramof(bare)\n" +
                "kept.findClass = renamed\n" +
                "return restricted, fake.class, datas.class, #datas, datas[1].class, datas[1].args[1], datas[1].args[2],\n" +
                "  fake.args[2], fake.args[3], fake.n, converted, conversion.result.class, conversion.result.n,\n" +
                "  none, stripped.set, stripped.result, created, parcel.result.args[1][1].args[1], read.result.class,\n" +
                "  read.result.args[1][1].args[1], read.result.args[1][1].args[2], read.result.args[2], read.result.args[3],\n" +
                "  after(hookof('CREATOR:createFromParcel'), kept), kept.set, kept.result == bare");
        assertTrue(results.arg(1).toboolean());
        assertEquals(hms + "ActivityIdentificationResponse", results.arg(2).tojstring());
        assertEquals("java.util.ArrayList", results.arg(3).tojstring());
        assertEquals(1, results.arg(4).toint());
        assertEquals(hms + "ActivityIdentificationData", results.arg(5).tojstring());
        assertEquals(104, results.arg(6).toint());
        assertEquals(100, results.arg(7).toint());
        assertEquals(3000, results.arg(8).toint());
        assertEquals(2000, results.arg(9).toint());
        assertEquals(3, results.arg(10).toint());
        assertTrue(results.arg(11).toboolean());
        assertEquals(hms + "ActivityConversionResponse", results.arg(12).tojstring());
        assertEquals(0, results.arg(13).toint());
        assertTrue(results.arg(14).toboolean());
        assertTrue(results.arg(15).toboolean());
        assertTrue(results.arg(16).isnil());
        assertTrue(results.arg(17).toboolean());
        assertEquals(104, results.arg(18).toint());
        assertEquals(hms + "ActivityIdentificationResponse", results.arg(19).tojstring());
        assertEquals(104, results.arg(20).toint());
        assertEquals(100, results.arg(21).toint());
        assertEquals(3000, results.arg(22).toint());
        assertEquals(2000, results.arg(23).toint());
        assertFalse(results.arg(24).toboolean());
        assertFalse(results.arg(25).toboolean());
        assertTrue(results.arg(26).toboolean());
        check(globals, "return after_(hookof('getDataFromIntent'), paramof(nil))", false, false, null);
    }

    // The stand-ins of adservices_id: the builders of the results, the results and the stack, by frames named like
    // class.method, with the frame of the hook engine, which replaces the hooked method by a class of its own, and the
    // frame of the creator a call through Parcelable.Creator can leave
    private static final String ADSERVICES = String.join("\n",
            "function hook(class) return { getClassName = function(self) return class end } end",
            "frames = { length = 0 }",
            "luajava = { new = function(class)",
            "  local built = { class = class }",
            "  local names = { 'StatusCode', 'ErrorMessage', 'AdId', 'LatEnabled', 'AppSetId', 'AppSetIdScope' }",
            "  for _, name in ipairs(names) do",
            "    built['set' .. name] = function(self, value) self[name] = value end",
            "  end",
            "  built.build = function(self) return self end",
            "  return built",
            "end, bindClass = function(name)",
            "  assert(name == 'java.lang.Thread', name)",
            "  return { currentThread = function(self) return { getStackTrace = function(self) return frames end } end }",
            "end }",
            "function resultof(success, id, default)",
            "  return { isSuccess = function(self) return success end, getStatusCode = function(self) return 0 end,",
            "    getErrorMessage = function(self) return nil end, getAdId = function(self) return id end,",
            "    isLatEnabled = function(self) return default end, getAppSetId = function(self) return id end,",
            "    getAppSetIdScope = function(self) return default end }",
            "end",
            "function stackof(...)",
            "  local names = { 'dalvik.system.VMStack.getThreadStackTrace', 'java.lang.Thread.getStackTrace',",
            "    'eu.faircode.xlua.XCore$6.after', 'eu.faircode.xlua.ModernBackend.lambda$hook$0', 'm.proceed',",
            "    'android.adservices.adid.QuelaiteDrauntoss.createFromParcel', 'android.adservices.adid.GetAdIdResult$1.createFromParcel',",
            "    ... }",
            "  frames = { length = #names }",
            "  for index, name in ipairs(names) do",
            "    local class, method = string.match(name, '^(.*)%.([^.]*)$')",
            "    frames[index] = { getClassName = function(self) return class end,",
            "      getMethodName = function(self) return method end }",
            "  end",
            "end");

    // The ids of AdServices are faked in the results of the service, which the app makes its ids of: a result of the same
    // status with the zero id, ad tracking limited for the AdId like for a caller the provider of AdServices refuses and
    // like the advertising id of Play services after the user deleted it, and the app's scope for the AppSetId, so the
    // getters, toString, hashCode and equals agree; a result of an error or of the zero id with its default stays
    @Test
    public void adServicesIdsAreMadeOfTheZeroId() throws Exception {
        Globals globals = Scripts.load("adservices_id", STUBS + "\n" + ADSERVICES);
        Varargs result = Scripts.run(globals,
                "local ad = hook('android.adservices.adid.GetAdIdResult')\n" +
                        "local set = hook('android.adservices.appsetid.GetAppSetIdResult')\n" +
                        "local zero = '00000000-0000-0000-0000-000000000000'\n" +
                        "local adid = paramof(resultof(true, 'f0e1d2c3-0000-4000-8000-123456789abc', false))\n" +
                        "local appset = paramof(resultof(true, 'a1b2c3d4-0000-4000-8000-123456789abc', 2))\n" +
                        "local tracked = paramof(resultof(true, zero, false))\n" +
                        "return after(ad, adid), adid.result.class, adid.result.AdId, adid.result.LatEnabled, adid.result.StatusCode,\n" +
                        "  after(set, appset), appset.result.class, appset.result.AppSetId, appset.result.AppSetIdScope,\n" +
                        "  after(ad, paramof(resultof(true, zero, true))), after(set, paramof(resultof(true, zero, 1))),\n" +
                        "  after(ad, paramof(resultof(false, nil, false))), after(ad, paramof(nil)),\n" +
                        "  after(ad, tracked), tracked.result.LatEnabled");
        String zero = "00000000-0000-0000-0000-000000000000";
        assertTrue(result.arg(1).toboolean());
        assertEquals("android.adservices.adid.GetAdIdResult$Builder", result.arg(2).tojstring());
        assertEquals(zero, result.arg(3).tojstring());
        assertTrue(result.arg(4).toboolean());
        assertEquals(0, result.arg(5).toint());
        assertTrue(result.arg(6).toboolean());
        assertEquals("android.adservices.appsetid.GetAppSetIdResult$Builder", result.arg(7).tojstring());
        assertEquals(zero, result.arg(8).tojstring());
        assertEquals(1, result.arg(9).toint());
        for (int i = 10; i <= 13; i++)
            assertFalse("result " + i, result.arg(i).toboolean());
        assertTrue(result.arg(14).toboolean());
        assertTrue(result.arg(15).toboolean());
    }

    // Only the results the callbacks of the managers unparcel in onTransact get the zero id, by Parcel.readTypedObject
    // or the creator itself; a result the app wrote and unparcels itself keeps its values like without Doppel, also in
    // the app's own callback of a manager on the binder thread, and a stack of another form gets the zero id
    @Test
    public void adServicesResultsOfTheAppKeepTheirValues() throws Exception {
        Globals globals = Scripts.load("adservices_id", STUBS + "\n" + ADSERVICES);
        String[][] cases = {
                {"true", "'android.os.Parcel.readTypedObject', 'android.adservices.adid.IGetAdIdCallback$Stub.onTransact', " +
                        "'android.os.Binder.execTransactInternal', 'android.os.Binder.execTransact'"},
                {"true", "'android.adservices.appsetid.IGetAppSetIdCallback$Stub.onTransact', 'android.os.Binder.execTransact'"},
                {"false", "'android.os.Parcel.readParcelableInternal', 'android.os.Parcel.readParcelable', " +
                        "'com.example.app.Main.onCreate', 'android.app.Activity.performCreate'"},
                {"false", "'com.example.app.Main.onCreate'"},
                {"false", "'android.os.Parcel.readParcelableInternal', 'android.os.Parcel.readParcelable', " +
                        "'com.example.app.Wrapped$1.createFromParcel', 'android.os.Parcel.readParcelable', " +
                        "'android.adservices.adid.IGetAdIdCallback$Stub.onTransact'"},
                {"false", "'android.os.Parcel.readParcelable', 'com.example.app.Main$1.onResult', " +
                        "'android.adservices.adid.AdIdManager$1.lambda$onResult$0', 'com.example.app.Main.execute', " +
                        "'android.adservices.adid.AdIdManager$1.onResult', " +
                        "'android.adservices.adid.IGetAdIdCallback$Stub.onTransact', 'android.os.Binder.execTransact'"}};
        for (String[] c : cases) {
            Varargs result = Scripts.run(globals, "stackof(" + c[1] + ")\n" +
                    "local param = paramof(resultof(true, 'f0e1d2c3-0000-4000-8000-123456789abc', false))\n" +
                    "return after(hook('android.adservices.adid.GetAdIdResult'), param), param.result.AdId or param.result:getAdId()");
            assertEquals(c[1], Boolean.parseBoolean(c[0]), result.arg1().toboolean());
            assertEquals(c[1], c[0].equals("true") ? "00000000-0000-0000-0000-000000000000" : "f0e1d2c3-0000-4000-8000-123456789abc",
                    result.arg(2).tojstring());
        }
        // A stack without the frame of the hooked method
        Scripts.run(globals, "frames = { length = 1, { getClassName = function(self) return 'com.example.app.Main' end,\n" +
                "  getMethodName = function(self) return 'onCreate' end } }");
        assertTrue(Scripts.run(globals, "return after(hook('android.adservices.adid.GetAdIdResult'), " +
                "paramof(resultof(true, 'f0e1d2c3-0000-4000-8000-123456789abc', false)))").arg1().toboolean());
    }

    // The sleep events are none, in the list Play services gives for a delivered extra, by the real luajava:
    // an unmodifiable ArrayList and not Collections.emptyList, which it gives only without the extra
    @Test
    public void sleepEventsAreNone() throws Exception {
        Globals globals = load("sleepevent_extractevents");
        Varargs result = Scripts.run(globals,
                "local events = paramof({ isEmpty = function() return false end, size = function() return 2 end })\n" +
                        "local none = paramof({ isEmpty = function() return true end })\n" +
                        "return after(nil, events), events.result, after(nil, none)");
        assertTrue(result.arg(1).toboolean());
        java.util.List<?> fake = (java.util.List<?>) result.arg(2).touserdata();
        assertEquals(java.util.Collections.unmodifiableList(new java.util.ArrayList<>()).getClass(), fake.getClass());
        assertTrue(fake.isEmpty());
        assertFalse(result.arg(3).toboolean());
    }

    // The SDKs of apps are stopped once for each instance
    @Test
    public void analyticsSdksAreStoppedOnce() throws Exception {
        Globals globals = load("analytics_getinstance");
        Varargs result = Scripts.run(globals, "local stops = {}\n" +
                "local sdk = { stop = function(self, stop, context) stops[#stops + 1] = tostring(stop) .. ' ' .. context end }\n" +
                "local hook = hookof('getInstance', 'com.appsflyer.AppsFlyerLib')\n" +
                "local first = after(hook, paramof(sdk))\n" +
                "local again = after(hook, paramof(sdk))\n" +
                "return first, again, #stops, stops[1], after(hook, paramof({}))");
        assertTrue(result.arg(1).toboolean());
        assertFalse(result.arg(2).toboolean());
        assertEquals(1, result.arg(3).toint());
        assertEquals("true context", result.arg(4).tojstring());
        assertFalse(result.arg(5).toboolean());

        // AppsFlyer before version 6 stops by stopTracking
        result = Scripts.run(globals, "local stops = {}\n" +
                "local sdk = { stopTracking = function(self, stop, context) stops[#stops + 1] = tostring(stop) .. ' ' .. context end }\n" +
                "return after(hookof('getInstance', 'com.appsflyer.AppsFlyerLib'), paramof(sdk)), #stops, stops[1]");
        assertTrue(result.arg(1).toboolean());
        assertEquals(1, result.arg(2).toint());
        assertEquals("true context", result.arg(3).tojstring());

        for (String[] c : new String[][]{
                {"com.google.firebase.crashlytics.FirebaseCrashlytics", "setCrashlyticsCollectionEnabled", "false"},
                {"com.google.android.gms.analytics.GoogleAnalytics", "setAppOptOut", "true"}}) {
            result = Scripts.run(globals, "local calls = {}\n" +
                    "local sdk = { " + c[1] + " = function(self, enabled) calls[#calls + 1] = enabled end }\n" +
                    "local hook = hookof('getInstance', '" + c[0] + "')\n" +
                    "local first = after(hook, paramof(sdk))\n" +
                    "local again = after(hook, paramof(sdk))\n" +
                    "return first, again, #calls, calls[1]");
            assertTrue(c[0], result.arg(1).toboolean());
            assertFalse(c[0], result.arg(2).toboolean());
            assertEquals(c[0], 1, result.arg(3).toint());
            assertEquals(c[0], Boolean.parseBoolean(c[2]), result.arg(4).toboolean());
        }
    }

    // AppLovin gets no consent and do not sell by its static settings with the context, once for each instance
    @Test
    public void appLovinGetsNoConsent() throws Exception {
        Varargs result = Scripts.run(load("analytics_getinstance"), "local calls = {}\n" +
                "local privacy = {\n" +
                "  setHasUserConsent = function(self, value, context)\n" +
                "    calls[#calls + 1] = 'consent=' .. tostring(value) .. ' ' .. context end,\n" +
                "  setDoNotSell = function(self, value, context) calls[#calls + 1] = 'sell=' .. tostring(value) .. ' ' .. context end }\n" +
                "local function paramof2(sdk)\n" +
                "  local param = paramof(sdk)\n" +
                "  param.findClass = function(self, name) assert(name == 'com.applovin.sdk.AppLovinPrivacySettings') return privacy end\n" +
                "  return param\n" +
                "end\n" +
                "local sdk = {}\n" +
                "local hook = hookof('getInstance', 'com.applovin.sdk.AppLovinSdk')\n" +
                "local first = after(hook, paramof2(sdk))\n" +
                "local again = after(hook, paramof2(sdk))\n" +
                "return first, again, table.concat(calls, ',')");
        assertTrue(result.arg(1).toboolean());
        assertFalse(result.arg(2).toboolean());
        assertEquals("consent=false context,sell=true context", result.arg(3).tojstring());
    }

    // The app's stop(false) of AppsFlyer, which resumes it, stops it: the method of the instance is hooked once, also
    // stopTracking before version 6, and a null context is the app's; the app's own stop(true) stays as it is
    @Test
    public void appsFlyerStaysStopped() throws Exception {
        Globals globals = load("analytics_getinstance");
        Scripts.run(globals, "function hooking(fail) hooked = {}\n" +
                "  hook = function(object, method, fn) if fail then error('not hooked') end\n" +
                "    hooked[#hooked + 1] = method\n" +
                "    local real = object[method]\n" +
                "    object[method] = function(self, stop, context)\n" +
                "      local param = paramof(nil, { [0] = stop, [1] = context })\n" +
                "      fn('before', param) changed = param.set\n" +
                "      return real(self, param.args[0], param.args[1]) end end\n" +
                "end\n" +
                "function sdkof(name) stops = {} return { [name] = function(self, stop, context)\n" +
                "  stops[#stops + 1] = tostring(stop) .. ' ' .. tostring(context) end } end\n" +
                "function started(sdk)\n" +
                "  local h = hookof('getInstance', 'com.appsflyer.AppsFlyerLib')\n" +
                "  return after(h, paramof(sdk)), after(h, paramof(sdk))\n" +
                "end");
        for (String name : new String[]{"stop", "stopTracking"}) {
            Varargs result = Scripts.run(globals, "hooking() local sdk = sdkof('" + name + "')\n" +
                    "local first, again = started(sdk)\n" +
                    "sdk:" + name + "(false, 'activity') local resumed = changed\n" +
                    "sdk:" + name + "(false, nil) sdk:" + name + "(true, 'activity')\n" +
                    "return first, again, table.concat(hooked, ','), table.concat(stops, ','), resumed, changed");
            assertTrue(name, result.arg(1).toboolean());
            assertFalse(name, result.arg(2).toboolean());
            assertEquals(name, name, result.arg(3).tojstring());
            assertEquals(name, "true context,true activity,true context,true activity", result.arg(4).tojstring());
            assertTrue(name, result.arg(5).toboolean());
            assertFalse(name, result.arg(6).toboolean());
        }
        // After the method only before changes the call
        assertFalse(Scripts.run(globals, "local param = paramof(nil, { [0] = false, [1] = 'activity' })\n" +
                "stays('after', param) return param.set").arg1().toboolean());
        // A method which cannot be hooked leaves the SDK stopped by getInstance
        Varargs result = Scripts.run(globals, "hooking(true) local sdk = sdkof('stop')\n" +
                "local first = started(sdk) return first, table.concat(stops, ',')");
        assertTrue(result.arg(1).toboolean());
        assertEquals("true context", result.arg(2).tojstring());
    }

    // Firebase Analytics gets all consent types denied, also when the app gives consent, and is not turned off by the
    // setting it stores; Amazon no consent
    @Test
    public void analyticsConsentIsDenied() throws Exception {
        Globals globals = load("analytics_getinstance");
        Varargs result = Scripts.run(globals, "classes = {\n" +
                "  ['com.google.firebase.analytics.FirebaseAnalytics$ConsentType'] =\n" +
                "    { values = function(self) return arrayof('ANALYTICS_STORAGE', 'AD_STORAGE', 'FUTURE') end },\n" +
                "  ['com.google.firebase.analytics.FirebaseAnalytics$ConsentStatus'] = { DENIED = 'DENIED' },\n" +
                "  ['com.amazon.device.ads.AdRegistration$ConsentStatus'] = { EXPLICIT_NO = 'EXPLICIT_NO' } }\n" +
                "local function paramof2(result, args)\n" +
                "  local param = paramof(result, args)\n" +
                "  param.findClass = function(self, name) return classes[name] end\n" +
                "  return param\n" +
                "end\n" +
                "local consent, enabled\n" +
                "local sdk = { setAnalyticsCollectionEnabled = function(self, value) enabled = value end,\n" +
                "  setConsent = function(self, map) consent = map end }\n" +
                "local stopped = after(hookof('getInstance', 'com.google.firebase.analytics.FirebaseAnalytics'), paramof2(sdk))\n" +
                "local granted = luajava.newInstance('java.util.HashMap')\n" +
                "granted:put('ANALYTICS_STORAGE', 'GRANTED')\n" +
                "local param = paramof2(nil, { [0] = granted })\n" +
                "local replaced = before(hookof('setConsent'), param)\n" +
                "local status\n" +
                "local ads = { setConsentStatus = function(self, value) status = value end }\n" +
                "local amazon = after(hookof('getInstance', 'com.amazon.device.ads.AdRegistration'), paramof2(ads))\n" +
                "local keep = before(hookof('setConsentStatus'), paramof2(nil, { [0] = 'EXPLICIT_NO' }))\n" +
                "local yes = paramof2(nil, { [0] = 'EXPLICIT_YES' })\n" +
                "return stopped, enabled, consent:size(), consent:get('FUTURE'), replaced,\n" +
                "  param.args[0]:get('ANALYTICS_STORAGE'), amazon, status, keep, before(hookof('setConsentStatus'), yes), yes.args[0]");
        assertTrue(result.arg(1).toboolean());
        assertTrue(result.arg(2).isnil()); // Collection is off by the meta-data, which Firebase does not store
        assertEquals(3, result.arg(3).toint());
        assertEquals("DENIED", result.arg(4).tojstring());
        assertTrue(result.arg(5).toboolean());
        assertEquals("DENIED", result.arg(6).tojstring());
        assertTrue(result.arg(7).toboolean());
        assertEquals("EXPLICIT_NO", result.arg(8).tojstring());
        assertFalse(result.arg(9).toboolean());
        assertTrue(result.arg(10).toboolean());
        assertEquals("EXPLICIT_NO", result.arg(11).tojstring());
    }

    // Segment opts out by the method of older versions or by the AtomicBoolean of newer ones
    @Test
    public void segmentOptsOut() throws Exception {
        Globals globals = load("segment_getinstance");
        Varargs result = Scripts.run(globals, "local out\n" +
                "local analytics = { optOut = function(self, value) out = value end }\n" +
                "return before(hookof('setSingletonInstance'), paramof(nil, { [0] = analytics })), out,\n" +
                "  after(hookof('setSingletonInstance'), paramof(analytics)), before(hookof('build'), paramof(nil, {}))");
        assertTrue(result.arg(1).toboolean());
        assertTrue(result.arg(2).toboolean());
        assertFalse(result.arg(3).toboolean());
        assertFalse(result.arg(4).toboolean());

        AtomicBoolean optOut = new AtomicBoolean(false);
        globals.set("flag", CoerceJavaToLua.coerce(optOut));
        assertTrue(Scripts.run(globals, "return after(hookof('build'), paramof({ optOut = flag }))").arg1().toboolean());
        assertTrue(optOut.get());
        assertFalse(Scripts.run(globals, "return after(hookof('build'), paramof({}))").arg1().toboolean());
    }

    // The type allocation code and the manufacturer code are the first 8 digits of the fake IMEI and MEID
    @Test
    public void deviceCodesOfFakeIds() throws Exception {
        Globals globals = Scripts.load("value_device_code", null);
        String param = "local function paramof(result, settings)\n" +
                "  return { result = result, getResult = function(self) return self.result end,\n" +
                "    getException = function(self) return nil end,\n" +
                "    setResult = function(self, value) self.result = value end,\n" +
                "    getSetting = function(self, name) return settings[name] end }\n" +
                "end\n" +
                "local function hookof(method) return { getMethodName = function(self) return method end } end\n" +
                "local settings = { ['value.imei'] = '490154203237518', ['value.meid'] = 'A0000049FBC2A1' }\n";
        Varargs result = Scripts.run(globals, param +
                "local tac, mc, none = paramof('35824005', settings), paramof('A1000001', settings), paramof(nil, settings)\n" +
                "return after(hookof('getTypeAllocationCode'), tac), tac.result, after(hookof('getManufacturerCode'), mc), mc.result,\n" +
                "  after(hookof('getTypeAllocationCode'), none), none.result == nil");
        assertTrue(result.arg(1).toboolean());
        assertEquals("49015420", result.arg(2).tojstring());
        assertTrue(result.arg(3).toboolean());
        // The hidden service by the slot
        Varargs service = Scripts.run(globals, param +
                "local tac, mc = paramof('35824005', settings), paramof('A1000001', settings)\n" +
                "after(hookof('getTypeAllocationCodeForSlot'), tac) after(hookof('getManufacturerCodeForSlot'), mc)\n" +
                "return tac.result, mc.result");
        assertEquals("49015420", service.arg1().tojstring());
        assertEquals("A0000049", service.arg(2).tojstring());
        assertEquals("A0000049", result.arg(4).tojstring());
        assertFalse(result.arg(5).toboolean());
        assertTrue(result.arg(6).toboolean());

        // All zeros, the code of an all-zero MEID which value_device_id.lua keeps with a fake MEID, stays as it is;
        // without a fake MEID, also with a fake IMEI, it is null like the MEID
        result = Scripts.run(globals, param + "local zeros = paramof('00000000', settings)\n" +
                "return after(hookof('getManufacturerCode'), zeros), zeros.result");
        assertFalse(result.arg(1).toboolean());
        assertEquals("00000000", result.arg(2).tojstring());
        result = Scripts.run(globals, param + "local zeros = paramof('00000000', { ['value.imei'] = '490154203237518' })\n" +
                "local tac = paramof('00000000', {})\n" +
                "return after(hookof('getManufacturerCode'), zeros), zeros.result == nil,\n" +
                "  after(hookof('getTypeAllocationCode'), tac), tac.result == nil");
        assertTrue(result.arg(1).toboolean());
        assertTrue(result.arg(2).toboolean());
        assertTrue(result.arg(3).toboolean());
        assertTrue(result.arg(4).toboolean());

        // Without a fake IMEI or MEID, their default, the codes are null like on a device without a modem
        Varargs unset = Scripts.run(globals, param +
                "local tac, mc = paramof('35824005', {}), paramof('A1000001', {})\n" +
                "return after(hookof('getTypeAllocationCode'), tac), tac.result == nil,\n" +
                "  after(hookof('getManufacturerCode'), mc), mc.result == nil");
        assertTrue(unset.arg(1).toboolean());
        assertTrue(unset.arg(2).toboolean());
        assertTrue(unset.arg(3).toboolean());
        assertTrue(unset.arg(4).toboolean());
    }

    // The bytes of the hardware address of an interface are 02:00:00:00:00:00 like Android gives when it is not
    // accessible, not null, which Android does not give an app for an interface with an address
    @Test
    public void hardwareAddressBytes() throws Exception {
        Globals globals = Scripts.load("mac_address", null);
        Varargs result = Scripts.run(globals,
                "local array = luajava.bindClass('java.lang.reflect.Array')\n" +
                        "local real = array:newInstance(luajava.bindClass('java.lang.Byte').TYPE, 6)\n" +
                        "real[1] = 82 real[2] = 84 real[6] = 18\n" +
                        "local param = { result = real, getResult = function(self) return self.result end,\n" +
                        "  setResult = function(self, value) self.result = value end }\n" +
                        "local hook = { getMethodName = function(self) return 'getHardwareAddress' end }\n" +
                        "local restricted = after(hook, param)\n" +
                        "local fake = param.result\n" +
                        "local again = after(hook, param)\n" +
                        "return restricted, fake['length'], fake[1], fake[2], fake[6], again");
        assertTrue(result.arg(1).toboolean());
        assertEquals(6, result.arg(2).toint());
        assertEquals(2, result.arg(3).toint());
        assertEquals(0, result.arg(4).toint());
        assertEquals(0, result.arg(5).toint());
        assertFalse(result.arg(6).toboolean());
    }

    // The label of the voicemail number is the default label of Android, never null
    @Test
    public void voicemailLabelIsTheDefault() throws Exception {
        Globals globals = load("value_voicemail_tag");
        Scripts.run(globals, "luajava = { bindClass = function(name)\n" +
                "  assert(name == 'android.content.res.Resources', name)\n" +
                "  return { getSystem = function(self) return { getIdentifier = function(self, n, t, p)\n" +
                "    return (n == 'defaultVoiceMailAlphaTag' and t == 'string' and p == 'android') and 17 or 0 end,\n" +
                "    getString = function(self, id) return 'Voicemail' end } end }\n" +
                "end }");
        check(globals, "return after_(nil, paramof('Mailbox of Alice'))", true, true, "Voicemail");
        check(globals, "return after_(nil, paramof('Voicemail'))", false, false, "Voicemail");
        check(globals, "return after_(nil, paramof(nil))", false, false, null);
    }

    // No next alarm, like on a device without one
    @Test
    public void nextAlarmIsNone() throws Exception {
        Globals globals = load("next_alarm");
        check(globals, "return after_(hookof('getNextAlarmClock'), paramof('alarm'))", true, true, null);
        check(globals, "return after_(hookof('getNextAlarmClock'), paramof(nil))", false, false, null);
    }

    // The number of the first wallpaper on the home screen, and none of its own on the lock screen
    @Test
    public void wallpaperIsTheFirstOne() throws Exception {
        Globals globals = load("wallpaper_id");
        check(globals, "return after_(hookof('getWallpaperId'), paramof(37, { [0] = 1 }))", true, true, "1");
        check(globals, "return after_(hookof('getWallpaperId'), paramof(38, { [0] = 2 }))", true, true, "-1");
        check(globals, "return after_(hookof('getWallpaperId'), paramof(1, { [0] = 1 }))", false, false, "1");
        check(globals, "return after_(hookof('getWallpaperId'), paramof(-1, { [0] = 2 }))", false, false, "-1");
        check(globals, "return after_(hookof('getWallpaperIdForUser'), paramof(37, { [0] = 1, [1] = 0 }))", true, true, "1");
        // Android throws for both kinds at once
        check(globals, "return after_(hookof('getWallpaperId'), paramof(nil, { [0] = 3 }))", false, false, null);
    }
}
