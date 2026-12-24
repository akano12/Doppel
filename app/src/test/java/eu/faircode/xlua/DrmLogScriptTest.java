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

// The log of the DRM plugin in the errors of MediaDrm and in getLogMessages (assets/mediadrm_log.lua)
public class DrmLogScriptTest {
    private static final String RULER = "==============================";
    private static final String EMPTY = "{}: ERROR_DRM_CANNOT_HANDLE\ncdm err: 0, oem err: 0, ctx: 0\n" +
            RULER + " Beginning of DRM Plugin Log " + RULER + "\n" + RULER + " End of DRM Plugin Log " + RULER;
    // Like Widevine writes it
    private static final String FULL = EMPTY.replace("Log " + RULER + "\n", "Log " + RULER + "\n" +
            "  12-24 11:41:21.520 I [oemcrypto_adapter_dynamic.cpp(836):Initialize] Level 1 Build Info (v18): {\n" +
            "\"soc_vendor\": \"Qualcomm\",\n\"soc_model\": \"SM8750\"}\n");

    private static final String STUBS = String.join("\n",
            "hooked, count = {}, 0",
            "function hook(object, method, fn) assert(object == 'drm') hooked[method] = fn count = count + 1 end",
            "function hookof(class) return { getClassName = function(self) return class end } end",
            "function paramof(message, result, ...)",
            "  local args = { ... }",
            "  local ex = message and { getMessage = function(self) return message end } or nil",
            "  return { args = args, getThis = function(self) return 'drm' end, getResult = function(self) return result end,",
            "    getArgument = function(self, index) return args[index + 1] end,",
            "    setArgument = function(self, index, value) args[index + 1] = value end,",
            "    getException = function(self) return ex end,",
            "    setMessage = function(self, thrown, text) assert(thrown == ex) self.message = text end }",
            "end",
            "function made() return after(hookof('android.media.MediaDrm'), paramof(nil, nil)) end");

    private static Globals load() throws Exception {
        Globals globals = Scripts.load("mediadrm_log", STUBS);
        globals.set("FULL", FULL);
        globals.set("EMPTY", EMPTY);
        return globals;
    }

    // The errors of all methods get an empty log once a MediaDrm is made; an empty one and other messages stay
    @Test
    public void errorsHaveAnEmptyLog() throws Exception {
        Varargs result = Scripts.run(load(), "local restricted = made()\n" +
                "local function thrown(message)\n" +
                "  local param = paramof(message)\n" +
                "  return hooked.getPropertyByteArray('after', param), param.message\n" +
                "end\n" +
                "local changed, message = thrown(FULL)\n" +
                "return restricted, count, changed, message, thrown(EMPTY), thrown('Invalid session'), thrown(nil),\n" +
                "  hooked.openSessionNative('before', paramof(FULL))");
        assertFalse(result.arg(1).toboolean());
        assertEquals(37, result.arg(2).toint());
        assertTrue(result.arg(3).toboolean());
        assertEquals(EMPTY, result.arg(4).tojstring());
        for (int index = 5; index <= 8; index++)
            assertFalse("result " + index, result.arg(index).toboolean());
    }

    // Making a MediaDrm can fail with the log too, then there is nothing to hook
    @Test
    public void failedConstructorHasAnEmptyLog() throws Exception {
        Varargs result = Scripts.run(load(), "local param = paramof(FULL)\n" +
                "return after(hookof('android.media.MediaDrm'), param), param.message, count");
        assertTrue(result.arg(1).toboolean());
        assertEquals(EMPTY, result.arg(2).tojstring());
        assertEquals(0, result.arg(3).toint());
    }

    @Test
    public void logMessagesAreEmpty() throws Exception {
        Varargs result = Scripts.run(load(), "made()\n" +
                "local function messages(size)\n" +
                "  local list = { isEmpty = function(self) return size == 0 end, clear = function(self) size = 0 end }\n" +
                "  return hooked.getLogMessages('after', paramof(nil, list)), size\n" +
                "end\n" +
                "local full, left = messages(3)\n" +
                // The lists of other methods stay
                "local ids = { isEmpty = function(self) return false end, clear = function(self) error('cleared') end }\n" +
                "return full, left, (messages(0)), hooked.getOfflineLicenseKeySetIds('after', paramof(nil, ids))");
        assertTrue(result.arg(1).toboolean());
        assertEquals(0, result.arg(2).toint());
        assertFalse(result.arg(3).toboolean());
        assertFalse(result.arg(4).toboolean());
    }

    // The message comes first from Android 14, after the error code before; an app can make one without a message
    @Test
    public void cryptoErrorsHaveAnEmptyLog() throws Exception {
        Varargs result = Scripts.run(load(), "local crypto = hookof('android.media.MediaCodec$CryptoException')\n" +
                "local new, old, own = paramof(nil, nil, FULL, 1), paramof(nil, nil, 1, FULL), paramof(nil, nil, 1, nil)\n" +
                "return before(crypto, new), new.args[1], before(crypto, old), old.args[2], before(crypto, own),\n" +
                "  after(crypto, new)");
        assertTrue(result.arg(1).toboolean());
        assertEquals(EMPTY, result.arg(2).tojstring());
        assertTrue(result.arg(3).toboolean());
        assertEquals(EMPTY, result.arg(4).tojstring());
        assertFalse(result.arg(5).toboolean());
        assertFalse(result.arg(6).toboolean());
    }
}
