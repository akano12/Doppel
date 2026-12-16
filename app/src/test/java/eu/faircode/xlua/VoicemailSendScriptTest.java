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
import org.luaj.vm2.Varargs;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

// Visual voicemail messages (assets/voicemail_send.lua): an app which cannot be the active visual voicemail app gets the
// refusal of Android, the call of one which could be is skipped
public class VoicemailSendScriptTest {
    private static final String STUBS = String.join("\n",
            // The default dialer, the services of the app for VisualVoicemailService and their permissions; 'error' fails
            "dialer = 'com.android.dialer'",
            "services = {}",
            "unhooked = false",
            "luajava = { newInstance = function(name, action)",
            "  assert(name == 'android.content.Intent' and action == 'android.telephony.VisualVoicemailService')",
            "  return { setPackage = function(self, p) self.package = p end } end }",
            "context = {",
            "  getPackageName = function(self) return 'com.example.app' end,",
            "  getSystemService = function(self, name) assert(name == 'telecom' and unhooked)",
            "    return { getDefaultDialerPackage = function(self) if dialer == 'error' then error('DeadSystemException') end",
            "      return dialer end } end,",
            "  getPackageManager = function(self) return { queryIntentServices = function(self, intent, flags)",
            "    assert(unhooked and intent.package == 'com.example.app' and flags == 0)",
            "    return { size = function(self) return #services end,",
            "      get = function(self, index) return { serviceInfo = { permission = services[index + 1] } } end } end } end }",
            "function call()",
            "  local param = { set = false, getApplicationContext = function(self) return context end,",
            "    unhooked = function(self, fn) unhooked = true local ok, value = pcall(fn) unhooked = false",
            "      if not ok then error(value) end return value end,",
            "    setResult = function(self, value) self.result = value self.set = true end }",
            "  return before({}, param), param.set",
            "end");

    private Globals globals;

    @Before
    public void load() throws Exception {
        globals = Scripts.load("voicemail_send", STUBS);
    }

    private void android(String setup) {
        Varargs result = Scripts.run(globals, setup + "\nreturn call()");
        assertFalse(setup, result.arg(1).toboolean());
        assertFalse(setup, result.arg(2).toboolean());
    }

    private void skipped(String setup) {
        Varargs result = Scripts.run(globals, setup + "\nreturn call()");
        assertTrue(setup, result.arg(1).toboolean());
        assertTrue(setup, result.arg(2).toboolean());
    }

    @Test
    public void otherAppsGetTheRefusalOfAndroid() {
        android("services = {}");
        // A service without the permission is never the active one
        android("services = { 'android.permission.BIND_JOB_SERVICE', nil }");
    }

    @Test
    public void possibleVoicemailAppsAreSkipped() {
        skipped("services = { 'android.permission.BIND_VISUAL_VOICEMAIL_SERVICE' }");
        skipped("services = {} dialer = 'com.example.app'");
    }

    // Without an answer the call is skipped, since Android could send it
    @Test
    public void failedChecksSkip() {
        skipped("services = {} dialer = 'error'");
    }
}
