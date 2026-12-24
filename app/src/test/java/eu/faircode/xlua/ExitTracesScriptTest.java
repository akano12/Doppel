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
import org.luaj.vm2.lib.jse.CoerceJavaToLua;
import org.luaj.vm2.lib.jse.CoerceLuaToJava;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

// The script of the traces of how the app ended, with real streams; only the release of Android is a stand-in
public class ExitTracesScriptTest {
    private static final String REAL = "google/panther/panther:15/AP4A.250205.002/12821496:user/release-keys";
    private static final String FAKE = "unknown/unknown/unknown:15/unknown/unknown:unknown/unknown";

    private Globals globals;

    @Before
    public void load() throws Exception {
        globals = Scripts.load("exit_traces", String.join("\n",
                "local bind = luajava.bindClass",
                "luajava.bindClass = function(name)",
                "  if name == 'android.os.Build$VERSION' then return { SDK_INT = 35, RELEASE_OR_CODENAME = '15' } end",
                "  return bind(name) end",
                "function paramof(result)",
                "  return { result = result, getResult = function(self) return self.result end,",
                "    setResult = function(self, value) self.result = value end }",
                "end"));
    }

    // What the app reads, after whether the script tells that it changed something
    private byte[] read(InputStream stream, boolean changed) throws IOException {
        globals.set("stream", CoerceJavaToLua.coerce(stream));
        Varargs result = Scripts.run(globals, "local param = paramof(stream) return after(nil, param), param.result");
        assertEquals(changed, result.arg(1).toboolean());
        try (InputStream answer = (InputStream) CoerceLuaToJava.coerce(result.arg(2), InputStream.class)) {
            return answer.readAllBytes();
        }
    }

    private byte[] read(byte[] real, boolean changed) throws IOException {
        // A stream which gives a few bytes at once, like one of a compressed file
        return read(new ByteArrayInputStream(real) {
            @Override
            public synchronized int read(byte[] bytes, int offset, int length) {
                return super.read(bytes, offset, Math.min(length, 700));
            }
        }, changed);
    }

    private static byte[] field(int number, byte[] value) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        out.write(number << 3 | 2);
        int length = value.length;
        for (; length > 127; length >>= 7)
            out.write(length & 127 | 128);
        out.write(length);
        out.write(value);
        return out.toByteArray();
    }

    private static byte[] join(byte[]... parts) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        for (byte[] part : parts)
            out.write(part);
        return out.toByteArray();
    }

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.UTF_8);
    }

    // The text of the runtime of a process which did not respond, longer than the head the script reads
    @Test
    public void textHasTheFakeFingerprint() throws Exception {
        StringBuilder rest = new StringBuilder("ABI: 'arm64'\nBuild type: optimized\n");
        while (rest.length() < 20000)
            rest.append("  at com.example.Größe.run(Größe.java:7)\n");
        String head = "\n----- pid 4711 at 2026-12-24 01:02:03.000000000+0100 -----\nCmd line: com.example.größe\nBuild fingerprint: '";
        assertEquals(head + FAKE + "'\n" + rest,
                new String(read(bytes(head + REAL + "'\n" + rest), true), StandardCharsets.UTF_8));
    }

    // The tombstone of a native crash: the fingerprint and the revision, with and without the architecture; the lengths
    // and all other bytes stay right
    @Test
    public void tombstoneHasTheFakeFingerprint() throws Exception {
        byte[] maps = new byte[9000];
        for (int i = 0; i < maps.length; i++)
            maps[i] = (byte) i;
        byte[] rest = join(field(4, bytes("2026-12-24 01:02:03")), new byte[]{0x28, (byte) 0xe7, 0x24}, field(17, maps));
        for (byte[] arch : new byte[][]{{0x08, 0x01}, {}}) {
            assertArrayEquals(join(arch, field(2, bytes(FAKE)), field(3, bytes("unknown")), rest),
                    read(join(arch, field(2, bytes(REAL)), field(3, bytes("MP1.0")), rest), true));
            // No revision, and a fingerprint whose length takes two bytes
            assertArrayEquals(join(arch, field(2, bytes(FAKE)), rest),
                    read(join(arch, field(2, new byte[200]), rest), true));
        }
    }

    // What has no fingerprint stays as it is, also cut in the middle of a field; no trace gives none
    @Test
    public void otherTracesStay() throws Exception {
        byte[] large = new byte[10000];
        Arrays.fill(large, (byte) 'x');
        for (byte[] real : new byte[][]{{}, bytes("Build fingerprint"), bytes("no trace"), large, {0x08}, {0x08, 0x01, 0x12},
                {0x08, 0x01, 0x12, 0x70, 0x41}, {0x12, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, 0x01}})
            assertArrayEquals(real, read(real, false));
        assertFalse(Scripts.run(globals, "return after(nil, paramof(nil))").arg1().toboolean());
    }

    // A trace which breaks off throws for the app like without the hook, after what could be read
    @Test
    public void brokenTraceStillThrows() throws Exception {
        InputStream broken = new InputStream() {
            private int count = 0;

            @Override
            public int read() throws IOException {
                if (count++ < 3)
                    return 'x';
                throw new IOException("broken");
            }

            @Override
            public int read(byte[] bytes, int offset, int length) throws IOException {
                bytes[offset] = (byte) read();
                return 1;
            }
        };
        IOException thrown = null;
        try {
            read(broken, false);
        } catch (IOException ex) {
            thrown = ex;
        }
        assertTrue(thrown != null && "broken".equals(thrown.getMessage()));
    }

    // The fake is the one of Build.FINGERPRINT
    @Test
    public void fingerprintIsTheOneOfTheProperties() throws Exception {
        assertEquals(Scripts.function("systemproperties_get", "fingerprint"), Scripts.function("exit_traces", "fingerprint"));
    }
}
