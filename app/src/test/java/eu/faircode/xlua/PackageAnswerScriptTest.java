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

import org.junit.Before;
import org.junit.Test;
import org.luaj.vm2.Globals;

import static org.junit.Assert.assertEquals;

// The script of calls which tell something about an app without naming it: whether the controller of a media session is
// trusted, the languages of a keyboard and the payment app; Android classes are Lua stand-ins
public class PackageAnswerScriptTest {
    private Globals globals;

    @Before
    public void load() throws Exception {
        globals = Scripts.load("package_answer", String.join("\n",
                "visible = { ['com.example.app'] = true, ['com.android.latin'] = true }",
                "uids = { ['com.third.car'] = 10300 }",
                "setting = nil",
                "local context = {",
                "  getContentResolver = function(self) return 'resolver' end,",
                "  getPackageManager = function(self) return { getPackageUid = function(self, name, flags)",
                "    assert(unhooked)",
                "    if uids[name] == nil then error('NameNotFoundException') end",
                "    return uids[name] end } end }",
                "luajava = {",
                "  newInstance = function(name) assert(name == 'java.util.ArrayList', name) return listof() end,",
                "  bindClass = function(name)",
                "    assert(name == 'android.provider.Settings$Secure', name)",
                "    return { getString = function(self, resolver, key)",
                "      assert(unhooked and resolver == 'resolver' and key == 'nfc_payment_default_component')",
                "      return setting end } end }",
                "function listof(...)",
                "  local items = { ... }",
                "  return { size = function(self) return #items end }",
                "end",
                "function named(name, uid)",
                "  return { getPackageName = function(self) return name end, getUid = function(self) return uid end }",
                "end",
                // The answer the app gets, 'same' when it stays
                "function run(method, result, argument)",
                "  local param = {",
                "    getResult = function(self) return result end,",
                "    setResult = function(self, value) result = value set = true end,",
                "    getException = function(self) return exception end,",
                "    getArgument = function(self, index) assert(index == 0) return argument end,",
                "    getApplicationContext = function(self) return context end,",
                "    unhooked = function(self, fn)",
                "      unhooked = true",
                "      local ok, value = pcall(fn)",
                "      unhooked = false",
                "      if not ok then error(value) end",
                "      return value end,",
                "    isPackageVisible = function(self, name) return visible[name] == true end }",
                "  set = false",
                "  local changed = after({ getMethodName = function(self) return method end }, param)",
                "  assert(changed == set)",
                "  if not changed then return 'same' end",
                "  if type(result) == 'table' then return 'size ' .. result:size() end",
                "  return tostring(result)",
                "end"));
    }

    private String run(String code) {
        return globals.load("return run(" + code + ")").call().tojstring();
    }

    @Test
    public void hiddenAppsAreNotTrustedForMedia() {
        assertEquals("false", run("'isTrustedForMediaControl', true, named('com.third.hidden', 10300)"));
        // Not of the app it names, which may read notifications
        assertEquals("false", run("'isTrustedForMediaControl', true, named('com.third.car', 10200)"));
        // A controller Android told the app about
        assertEquals("same", run("'isTrustedForMediaControl', true, named('com.third.car', 10300)"));
        assertEquals("same", run("'isTrustedForMediaControl', true, named('com.example.app', 10200)"));
        assertEquals("same", run("'isTrustedForMediaControl', false, named('com.third.hidden', 10300)"));
    }

    @Test
    public void languagesOfHiddenKeyboardsAreEmpty() {
        for (String method : new String[]{"getEnabledInputMethodSubtypeList", "getEnabledInputMethodSubtypeListAsUser"}) {
            assertEquals("size 0", run("'" + method + "', listof('en'), 'com.third.hidden/.Keyboard'"));
            assertEquals("size 0", run("'" + method + "', listof('en'), named('com.third.hidden')"));
            assertEquals("same", run("'" + method + "', listof('en'), 'com.android.latin/.Keyboard'"));
            assertEquals("same", run("'" + method + "', listof('en'), named('com.android.latin')"));
            assertEquals("same", run("'" + method + "', listof(), named('com.third.hidden')"));
            assertEquals("Of the current keyboard", "same", run("'" + method + "', listof('en'), nil"));
        }
    }

    @Test
    public void paymentAppIsHidden() {
        for (String method : new String[]{"getDescriptionForPreferredPaymentService", "getRouteDestinationForPreferredPaymentService"}) {
            globals.load("setting = 'com.third.hidden/.Pay'").call();
            assertEquals("nil", run("'" + method + "', 'Pay'"));
            globals.load("setting = nil").call();
            assertEquals("nil", run("'" + method + "', 'Pay'"));
            globals.load("setting = 'com.example.app/.Pay'").call();
            assertEquals("same", run("'" + method + "', 'Pay'"));
            assertEquals("same", run("'" + method + "', nil"));
        }
        globals.load("setting = 'com.third.hidden/.Pay' exception = 'SecurityException'").call();
        assertEquals("same", run("'getAidsForPreferredPaymentService', listof('A0')"));
    }
}
