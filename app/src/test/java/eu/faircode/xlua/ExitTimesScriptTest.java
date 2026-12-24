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

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

// The script of the local times in the traces of how the app ended, with real streams, dates and time zones
public class ExitTimesScriptTest {
    private Globals globals;

    @Before
    public void load() throws Exception {
        globals = Scripts.load("exit_times", String.join("\n",
                "function paramof(result, zone)",
                "  return { result = result, getResult = function(self) return self.result end,",
                "    setResult = function(self, value) self.result = value end,",
                "    getSetting = function(self, name) assert(name == 'value.timezone') return zone end }",
                "end"));
    }

    // What the app reads in a fake zone, after whether the script tells that it changed something
    private byte[] read(byte[] real, String zone, boolean changed) throws IOException {
        // A stream which gives a few bytes at once, like one of a compressed file
        globals.set("stream", CoerceJavaToLua.coerce(new ByteArrayInputStream(real) {
            @Override
            public synchronized int read(byte[] bytes, int offset, int length) {
                return super.read(bytes, offset, Math.min(length, 700));
            }
        }));
        Varargs result = Scripts.run(globals, "local param = paramof(stream, " + zone + ") return after(nil, param), param.result");
        assertEquals(changed, result.arg(1).toboolean());
        try (InputStream answer = (InputStream) CoerceLuaToJava.coerce(result.arg(2), InputStream.class)) {
            return answer.readAllBytes();
        }
    }

    private static void number(ByteArrayOutputStream out, int value) {
        for (; value > 127; value >>= 7)
            out.write(value & 127 | 128);
        out.write(value);
    }

    private static byte[] field(int number, byte[] value) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        number(out, number << 3 | 2);
        number(out, value.length);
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

    // A tombstone with its time, the memory of the process and the lines of the log at the end
    private static byte[] tombstone(String time, String... lines) throws IOException {
        byte[] maps = new byte[9000];
        for (int i = 0; i < maps.length; i++)
            maps[i] = (byte) i;
        byte[] log = field(1, bytes("main"));
        for (String line : lines)
            log = join(log, field(2, join(field(1, bytes(line)), new byte[]{0x10, 0x05}, field(6, bytes("12-24 09:09:09.000")))));
        return join(new byte[]{0x08, 0x01}, field(2, bytes("google/panther")), field(3, bytes("MP1.0")), field(4, bytes(time)),
                // A process id, an address of 64 bits and a number of 32 bits
                new byte[]{0x28, (byte) 0xe7, 0x24, 0x51, 1, 2, 3, 4, 5, 6, 7, 8, 0x5d, 1, 2, 3, 4}, field(17, maps), field(18, log));
    }

    // The time of the crash and the ones of the log have the fake zone, across a day, a year and half an hour; all other
    // bytes stay, like a time in a message of the log
    @Test
    public void tombstoneHasTheFakeZone() throws Exception {
        byte[] real = tombstone("2026-12-24 01:02:03.123456789+0100", "12-24 01:02:02.001", "12-23 23:59:59.999");
        for (String zone : new String[]{"nil", "''", "'UTC'"})
            assertArrayEquals(zone, tombstone("2026-12-24 00:02:03.123456789+0000", "12-24 00:02:02.001", "12-23 22:59:59.999"),
                    read(real, zone, true));
        assertArrayEquals(tombstone("2026-12-24 05:32:03.123456789+0530", "12-24 05:32:02.001", "12-24 04:29:59.999"),
                read(real, "'Asia/Kolkata'", true));
        assertArrayEquals(tombstone("2026-12-31 19:00:00.000000000-0500", "12-31 18:59:59.000"),
                read(tombstone("2027-01-01 03:00:00.000000000+0300", "01-01 02:59:59.000"), "'America/New_York'", true));
        // The line Android adds when it could not read the log is of no time
        assertArrayEquals(tombstone("2026-12-24 00:02:03.1+0000", "00-00 00:00:00.000x"),
                read(tombstone("2026-12-24 01:02:03.1+0100", "00-00 00:00:00.000x"), "nil", true).length > 0 ?
                        tombstone("2026-12-24 00:02:03.1+0000", "00-00 00:00:00.000x") : null);
    }

    // The head of the text of the runtime, of which the rest is longer than what the script reads
    @Test
    public void textHasTheFakeZone() throws Exception {
        StringBuilder rest = new StringBuilder("Cmd line: com.example.größe\n");
        while (rest.length() < 20000)
            rest.append("  at com.example.Größe.run(Größe.java:7) 2026-12-24 01:02:03+0100\n");
        for (String start : new String[]{"\n----- pid 4711 at ", "----- pid 4711 at "})
            assertEquals(start + "2026-12-24 09:02:03.000000000+0900 -----\n" + rest,
                    new String(read(bytes(start + "2026-12-24 01:02:03.000000000+0100 -----\n" + rest), "'Asia/Tokyo'", true),
                            StandardCharsets.UTF_8));
    }

    // The fake zone, no zone and what is no trace stay as they are, also cut in the middle of a field
    @Test
    public void otherTracesStay() throws Exception {
        for (byte[] real : new byte[][]{{}, bytes("no trace"), new byte[10000], {0x08}, {0x08, 0x01, 0x22}, {0x22, 0x70, 0x41},
                {0x08, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff, (byte) 0xff,
                        (byte) 0xff, (byte) 0xff, 0x01}, field(4, bytes("2026-12-24 01:02:03")),
                bytes("----- pid 4711 at 2026-12-24 01:02:03 -----\n"), bytes("----- pid 4711 at"),
                tombstone("2026-12-24 01:02:03.123456789+0000", "12-24 01:02:02.001")})
            assertArrayEquals(real, read(real, "nil", false));
        assertFalse(Scripts.run(globals, "return after(nil, paramof(nil))").arg1().toboolean());
    }

    // A trace which breaks off throws for the app like without the hook, after what could be read
    @Test
    public void brokenTraceStillThrows() {
        globals.set("stream", CoerceJavaToLua.coerce(new InputStream() {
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
        }));
        Varargs result = Scripts.run(globals, "local param = paramof(stream) return after(nil, param), param.result");
        InputStream answer = (InputStream) CoerceLuaToJava.coerce(result.arg(2), InputStream.class);
        IOException thrown = org.junit.Assert.assertThrows(IOException.class, answer::readAllBytes);
        assertEquals("broken", thrown.getMessage());
    }
}
