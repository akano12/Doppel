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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

// Reads of the settings provider by its binder are asked again through ContentResolver, see settings_direct
public class SettingsDirectTest {
    // ask(method, args, frames, fails) gives whether it was asked again and what ContentResolver got
    private static final String STUBS = String.join("\n",
            "function ask(method, args, frames, fails)",
            "  local asked = 'none'",
            "  luajava.bindClass = function(name)",
            "    if name == 'android.net.Uri' then return { parse = function(self, text) return text end } end",
            "    return { currentThread = function(self) return { getStackTrace = function(self)",
            "      local list = { length = #frames }",
            "      for i, class in ipairs(frames) do list[i] = { getClassName = function() return class end } end",
            "      return list end } end } end",
            "  local resolver = {",
            "    call = function(self, uri, m, arg, extras) if fails then error('failed') end",
            "      asked = 'call ' .. uri .. ' ' .. m .. ' ' .. tostring(arg) return 'bundle' end,",
            "    query = function(self, uri, projection, queryArgs, signal) if fails then error('failed') end",
            "      asked = 'query ' .. uri:getAuthority() .. ' ' .. tostring(projection) return 'cursor' end }",
            "  local types = { length = #args }",
            "  for i = 1, #args do types[i] = 'type' end",
            "  local hook = { getMethodName = function() return method end, getParameterTypes = function() return types end }",
            "  local param = { result = 'unset' }",
            "  param.getApplicationContext = function() return { getContentResolver = function() return resolver end } end",
            "  param.getArgument = function(self, index) return args[index + 1] end",
            "  param.setResult = function(self, value) self.result = value end",
            "  return tostring(before(hook, param)) .. ':' .. tostring(param.result) .. ':' .. asked",
            "end",
            "function uri(authority) return { getAuthority = function() return authority end } end");

    private static final String APP = "{ 'dalvik.system.VMStack', 'android.content.ContentProviderProxy', 'app.Spy' }";

    @Test
    public void directReadsAskContentResolver() throws Exception {
        Globals globals = Scripts.load("settings_direct", STUBS);
        // call of Android 9 (no authority), 10, 11 and 12 and later
        assertEquals("true:bundle:call content://settings GET_secure android_id",
                run(globals, "'call', { 'pkg', 'GET_secure', 'android_id', 'extras' }, " + APP));
        assertEquals("true:bundle:call content://settings GET_secure android_id",
                run(globals, "'call', { 'pkg', 'settings', 'GET_secure', 'android_id', 'extras' }, " + APP));
        assertEquals("true:bundle:call content://0@settings LIST_global nil",
                run(globals, "'call', { 'pkg', 'tag', '0@settings', 'LIST_global', nil, 'extras' }, " + APP));
        assertEquals("true:bundle:call content://settings GET_system font_scale",
                run(globals, "'call', { 'source', 'settings', 'GET_system', 'font_scale', 'extras' }, " + APP));
        // query of Android 9-10, 11, 12 and later
        assertEquals("true:cursor:query settings columns",
                run(globals, "'query', { 'source', uri('settings'), 'columns', 'args', 'signal' }, " + APP));
        assertEquals("true:cursor:query 0@settings columns",
                run(globals, "'query', { 'pkg', 'tag', uri('0@settings'), 'columns', 'args', 'signal' }, " + APP));
    }

    @Test
    public void otherCallsPass() throws Exception {
        Globals globals = Scripts.load("settings_direct", STUBS);
        // Writes, other providers, Android itself, and a read which fails through ContentResolver
        assertEquals("false:unset:none", run(globals, "'call', { 'source', 'settings', 'PUT_secure', 'x', 'extras' }, " + APP));
        assertEquals("false:unset:none", run(globals, "'call', { 'source', 'media', 'GET_secure', 'x', 'extras' }, " + APP));
        assertEquals("false:unset:none", run(globals, "'query', { 'source', uri('contacts'), 'c', 'a', 's' }, " + APP));
        for (String frame : new String[]{"android.content.ContentResolver", "android.content.ContentProviderClient",
                "android.provider.Settings$NameValueCache", "android.provider.Settings"})
            assertEquals(frame, "false:unset:none", run(globals,
                    "'call', { 'source', 'settings', 'GET_secure', 'android_id', 'extras' }, { '" + frame + "', 'app.Main' }"));
        assertEquals("false:unset:none", run(globals,
                "'call', { 'source', 'settings', 'GET_secure', 'android_id', 'extras' }, " + APP + ", true"));
        // A class of the app named like Settings is not Settings
        assertEquals("true:bundle:call content://settings GET_secure android_id", run(globals,
                "'call', { 'source', 'settings', 'GET_secure', 'android_id', 'extras' }, { 'android.provider.SettingsSpy' }"));
    }

    // Each group has the same hooks, so one of each method is enough: Android reads settings through them all the time
    @Test
    public void oneHookOfAMethodActsForAllGroups() throws Exception {
        Globals globals = Scripts.load("settings_direct", STUBS);
        assertTrue(Scripts.run(globals, "return shared(nil)").arg1().toboolean());
    }

    private static String run(Globals globals, String args) {
        return Scripts.run(globals, "return ask(" + args + ")").arg1().tojstring();
    }
}
