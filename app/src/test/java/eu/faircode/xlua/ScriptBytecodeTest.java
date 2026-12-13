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
import org.luaj.vm2.LuaClosure;
import org.luaj.vm2.LuaError;
import org.luaj.vm2.Prototype;
import org.luaj.vm2.Varargs;
import org.luaj.vm2.compiler.DumpState;
import org.luaj.vm2.compiler.LuaC;
import org.luaj.vm2.lib.jse.JsePlatform;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

// The bytecode the service makes of the built-in scripts, which apps load instead of compiling the text, see
// XCore.Script.compiled: it must be the very function the text compiles to, with the same flags
public class ScriptBytecodeTest {
    private static final File ASSETS = new File("src/main/assets");

    private static byte[] dump(Prototype prototype) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        DumpState.dump(prototype, out, false);
        return out.toByteArray();
    }

    @Test
    public void builtinScriptsLoadAsTheyCompile() throws Exception {
        File[] files = ASSETS.listFiles((dir, name) -> name.endsWith(".lua"));
        assertNotNull(files);
        assertTrue(files.length > 100);
        for (File file : files) {
            String text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
            XCore.Script compiled = XCore.Script.compiled(text);
            assertNotNull(file.getName() + " does not compile", compiled);

            Prototype source = new XCore.Script(text).get();
            Prototype loaded = new XCore.Script(compiled.code, (compiled.flags() & XProvider.SCRIPT_DEFINES) != 0,
                    (compiled.flags() & XProvider.SCRIPT_HOOKS) != 0).get();
            assertArrayEquals(file.getName(), dump(source), dump(loaded));

            XCore.Script fromText = new XCore.Script(text);
            assertEquals(file.getName(), fromText.definesFilterOrShared(), (compiled.flags() & XProvider.SCRIPT_DEFINES) != 0);
            assertEquals(file.getName(), fromText.hooks(), (compiled.flags() & XProvider.SCRIPT_HOOKS) != 0);
        }
    }

    // A runtime error names the line of the text, like when the app compiled it
    @Test
    public void errorsKeepTheirLines() throws Exception {
        String text = "-- one\n-- two\nfunction before(hook, param)\n  error('failed')\nend\n";
        XCore.Script compiled = XCore.Script.compiled(text);
        assertNotNull(compiled);
        String[] messages = new String[2];
        XCore.Script[] scripts = {new XCore.Script(text), new XCore.Script(compiled.code, false, false)};
        for (int i = 0; i < 2; i++) {
            Globals globals = JsePlatform.standardGlobals();
            new LuaClosure(scripts[i].get(), globals).call();
            try {
                globals.get("before").call();
                fail();
            } catch (LuaError ex) {
                messages[i] = ex.getMessage();
            }
        }
        assertTrue(messages[0], messages[0].contains("script:4"));
        assertEquals(messages[0], messages[1]);
    }

    // Text which does not compile goes as text, so the app reports the error like before
    @Test
    public void brokenTextIsNotCompiled() throws Exception {
        assertNull(XCore.Script.compiled("function before("));
    }

    // Bytecode cut short fails like a script which does not compile, it does not hang or kill the thread
    @Test
    public void brokenCodeFails() throws Exception {
        XCore.Script compiled = XCore.Script.compiled("function before(hook, param) return true end");
        assertNotNull(compiled);
        for (int length : new int[]{0, 4, 12, compiled.code.length / 2, compiled.code.length - 1}) {
            XCore.Script cut = new XCore.Script(Arrays.copyOf(compiled.code, length), false, false);
            try {
                Prototype prototype = cut.get();
                assertNull("length " + length, prototype);
            } catch (Exception expected) {
            }
        }
    }

    // The load function of scripts still takes source only, so a script cannot load bytecode
    @Test
    public void scriptsCannotLoadBytecode() throws Exception {
        XCore.Script compiled = XCore.Script.compiled("return 1");
        assertNotNull(compiled);
        Globals globals = JsePlatform.standardGlobals();
        globals.set("code", org.luaj.vm2.LuaString.valueOf(compiled.code));
        Varargs result = globals.load("return load(code)").invoke();
        assertTrue(result.arg1().isnil());
        assertFalse(result.arg(2).isnil());
        // And string.dump is not there to make it
        assertTrue(globals.get("string").get("dump").isnil());
        assertNotNull(LuaC.instance);
    }
}
