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

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;

// The property areas scripts fake, see PropertyArea
public class PropertyAreaTest {
    // A property area like bionic builds it (prop_area::add and find_property): the header, the root, from Android 11
    // the backup of a value, then for each property the nodes of the parts of its name, each in the binary tree of its
    // siblings, shorter parts first, and the property with its serial, its value and its name, all aligned to 4 bytes;
    // a value of 92 bytes or more after it, with the error message and its offset in place of the value
    // (prop_area::new_prop_info)
    private static ByteBuffer areaOf(boolean backup, String... properties) {
        ByteBuffer area = ByteBuffer.allocate(128 * 1024).order(ByteOrder.nativeOrder());
        area.putInt(8, 0x504f5250).putInt(12, 0xfc6ed0ab);
        int used = 20 + (backup ? 92 : 0);
        for (String property : properties) {
            String name = property.substring(0, property.indexOf('='));
            byte[] value = property.substring(name.length() + 1).getBytes(StandardCharsets.UTF_8);
            int node = 0;
            for (String part : name.split("\\.")) {
                byte[] bytes = part.getBytes(StandardCharsets.UTF_8);
                int link = 128 + node + 16;
                while (true) {
                    int child = area.getInt(link);
                    if (child == 0) {
                        area.putInt(link, used);
                        area.putInt(128 + used, bytes.length);
                        for (int i = 0; i < bytes.length; i++)
                            area.put(128 + used + 20 + i, bytes[i]);
                        node = used;
                        used += (20 + bytes.length + 1 + 3) & ~3;
                        break;
                    }
                    byte[] other = new byte[area.getInt(128 + child)];
                    for (int i = 0; i < other.length; i++)
                        other[i] = area.get(128 + child + 20 + i);
                    int order = (bytes.length != other.length ? Integer.compare(bytes.length, other.length) :
                            new String(bytes, StandardCharsets.UTF_8).compareTo(new String(other, StandardCharsets.UTF_8)));
                    if (order == 0) {
                        node = child;
                        break;
                    }
                    link = 128 + child + (order < 0 ? 8 : 12);
                }
            }
            area.putInt(128 + node + 4, used);
            int info = used;
            byte[] full = name.getBytes(StandardCharsets.UTF_8);
            for (int i = 0; i < full.length; i++)
                area.put(128 + used + 96 + i, full[i]);
            used += (96 + full.length + 1 + 3) & ~3;
            if (value.length >= 92) {
                byte[] error = "Must use __system_property_read_callback() to read".getBytes(StandardCharsets.UTF_8);
                area.putInt(128 + info, error.length << 24 | (1 << 16));
                for (int i = 0; i < error.length; i++)
                    area.put(128 + info + 4 + i, error[i]);
                area.putInt(128 + info + 4 + 56, used - info);
                for (int i = 0; i < value.length; i++)
                    area.put(128 + used + i, value[i]);
                used += (value.length + 1 + 3) & ~3;
            } else {
                area.putInt(128 + info, value.length << 24);
                for (int i = 0; i < value.length; i++)
                    area.put(128 + info + 4 + i, value[i]);
            }
        }
        area.putInt(0, used);
        return area;
    }

    private static boolean holds(ByteBuffer area, String text) {
        return new String(area.array(), StandardCharsets.ISO_8859_1).contains(text);
    }

    private static String fakeOf(ByteBuffer area, String property) {
        String[] properties = PropertyArea.list(area.array());
        for (int i = 0; i < properties.length; i += 2)
            if (properties[i].equals(property))
                return properties[i + 1];
        return null;
    }

    // A long fake, like the fingerprint of a build whose type has a longer name, is written over a long value, or at the
    // end of the data like Android adds one, when it is longer or the value is not; without room for it nothing changes
    @Test
    public void longFakesInPropertyAreas() {
        char[] chars = new char[110];
        Arrays.fill(chars, 'r');
        String real = "real/" + new String(chars);
        String shorter = "fake/" + new String(chars, 0, 100);
        String longer = "fake/" + new String(chars) + ":user/release-keys";
        String[] others = {"ro.build.id=AP1A", "ro.build.zzz=last"};
        for (String fake : new String[]{shorter, longer}) {
            ByteBuffer area = areaOf(false, "ro.build.fingerprint=" + real, others[0], others[1]);
            int used = area.getInt(0);
            assertEquals(real, PropertyArea.replace(area.array(), "ro.build.fingerprint", fake, false));
            assertEquals(fake, fakeOf(area, "ro.build.fingerprint"));
            assertFalse(holds(area, "real/"));
            assertEquals(fake.length() > real.length() ? used + ((fake.length() + 4) & ~3) : used, area.getInt(0));
            assertEquals("AP1A", fakeOf(area, "ro.build.id"));
            assertEquals("last", fakeOf(area, "ro.build.zzz"));
        }

        // The same bytes as Android makes for the value, when it is the last one
        ByteBuffer area = areaOf(false, "ro.build.id=AP1A", "ro.build.fingerprint=short");
        assertEquals("short", PropertyArea.replace(area.array(), "ro.build.fingerprint", longer, false));
        assertArrayEquals(areaOf(false, "ro.build.id=AP1A", "ro.build.fingerprint=" + longer).array(), area.array());

        area.putInt(0, area.capacity() - 128 - 8);
        byte[] before = area.array().clone();
        assertNull(PropertyArea.replace(area.array(), "ro.build.id", longer, false));
        assertArrayEquals(before, area.array());
    }

    // Android leaves the bytes of an older, longer value after a shorter one, also after an empty one, and in the backup
    @Test
    public void olderValuesInPropertyAreas() {
        ByteBuffer area = areaOf(true, "ril.iccid.sim1=", "persist.sys.timezone=UTC");
        int info = 128 + area.getInt(128 + area.getInt(128 + area.getInt(128 + area.getInt(128 + 16) + 16) + 16) + 4);
        assertEquals(0, area.getInt(info));
        byte[] old = "8949012".getBytes(StandardCharsets.UTF_8);
        for (int i = 0; i < old.length; i++) {
            area.put(info + 5 + i, old[i]);
            area.put(128 + 20 + 1 + i, old[i]);
        }
        assertNull("Still empty", PropertyArea.replace(area.array(), "ril.iccid.sim1", "1", true));
        assertFalse(holds(area, "8949012"));
        assertEquals("", fakeOf(area, "ril.iccid.sim1"));
        assertEquals(0, area.get(128 + 20));
    }

    // The value of a property in a property area, which apps can read as a file (/dev/__properties__), becomes the
    // fake one, without older values after it or in the backup; other properties, parts of names and files which are
    // no property area stay
    @Test
    public void propertyAreaValues() {
        ByteBuffer area = areaOf(false, "persist.sys.usb.config=adb", "persist.sys.timezone=America/Argentina/Buenos_Aires",
                "persist.sys.locale=de-DE", "sys.boot_completed=1", "persist.sys.a=b", "persist.sys.timezone_confidence=100",
                "ro.build.id=AP1A", "persist.sys.language=", "persist.sys.zzzzzzzz=z");
        byte[] other = areaOf(false, "persist.sys.usb.config=adb", "persist.sys.timezone=Europe/Kyiv",
                "persist.sys.locale=de-DE", "sys.boot_completed=1", "persist.sys.a=b", "persist.sys.timezone_confidence=100",
                "ro.build.id=AP1A", "persist.sys.language=", "persist.sys.zzzzzzzz=z").array();
        assertEquals("America/Argentina/Buenos_Aires",
                PropertyArea.replace(area.array(), "persist.sys.timezone", "Europe/Kyiv", false));
        // The same bytes as an area made with the fake value, its length in the serial too
        assertArrayEquals(other, area.array());
        assertFalse(holds(area, "Buenos"));
        assertEquals("Europe/Kyiv", PropertyArea.replace(area.array(), "persist.sys.timezone", "UTC", false));
        assertNull("Nothing changed", PropertyArea.replace(area.array(), "persist.sys.timezone", "UTC", false));
        assertEquals("de-DE", PropertyArea.replace(area.array(), "persist.sys.locale", "en-US", false));
        assertEquals("100", PropertyArea.replace(area.array(), "persist.sys.timezone_confidence", "100x", false));
        assertEquals("z", PropertyArea.replace(area.array(), "persist.sys.zzzzzzzz", "", false));
        assertNull("Empty", PropertyArea.replace(area.array(), "persist.sys.zzzzzzzz", "y", false));
        assertNull("Empty", PropertyArea.replace(area.array(), "persist.sys.language", "en", false));
        for (String missing : new String[]{"persist.sys", "persist.sys.timezon", "persist.sys.timezone.x", "persist.sys.b",
                "persist..timezone", "", "vendor.sys.timezone"})
            assertNull(missing, PropertyArea.replace(area.array(), missing, "UTC", false));
        assertEquals("1", PropertyArea.replace(area.array(), "sys.boot_completed", "0", false));
        assertEquals("adb", PropertyArea.replace(area.array(), "persist.sys.usb.config", "mtp", false));
        assertEquals("AP1A", PropertyArea.replace(area.array(), "ro.build.id", "UNKNOWN", false));
        assertNull(PropertyArea.replace(new byte[]{1, 2, 3}, "persist.sys.timezone", "UTC", false));
        assertNull(PropertyArea.replace(new byte[128 * 1024], "persist.sys.timezone", "UTC", false));
        // A long value, of ro. properties only, which is elsewhere, becomes a value in place without the flag of a long
        // one, like Android keeps a value of its length, without the bytes of the real one
        String fingerprint = "google/sdk_gphone64_x86_64/emulator64_x86_64_arm64:12/SE1A.220826.008/10564458:userdebug/dev-keys";
        ByteBuffer flagged = areaOf(false, "ro.build.fingerprint=" + fingerprint, "ro.build.id=SE1A");
        int info = 128 + flagged.getInt(128 + flagged.getInt(128 + flagged.getInt(128 + flagged.getInt(128 + 16) + 16) + 16) + 4);
        assertEquals(1 << 16, flagged.getInt(info) & (1 << 16));
        String fake = "unknown/unknown/unknown:12/unknown/unknown:unknown/unknown";
        assertEquals(fingerprint, PropertyArea.replace(flagged.array(), "ro.build.fingerprint", fake, false));
        assertFalse(holds(flagged, "sdk_gphone"));
        assertFalse(holds(flagged, "__system_property_read_callback"));
        assertEquals(fake.length() << 24, flagged.getInt(info));
        assertEquals(fake, new String(flagged.array(), info + 4, fake.length(), StandardCharsets.UTF_8));
        assertEquals(0, flagged.get(info + 4 + fake.length()));
        assertNull("Nothing changed", PropertyArea.replace(flagged.array(), "ro.build.fingerprint", fake, false));
        assertEquals("SE1A", PropertyArea.replace(flagged.array(), "ro.build.id", "unknown", false));
        ByteBuffer same = areaOf(false, "ro.build.fingerprint=" + fingerprint);
        assertNull("Same", PropertyArea.replace(same.array(), "ro.build.fingerprint", fingerprint, false));

        // Android 11: the backup holds the value before the last change, which becomes the fake one, unless it is empty
        ByteBuffer backup = areaOf(true, "persist.sys.timezone=Europe/London");
        byte[] berlin = "Europe/Berlin".getBytes(StandardCharsets.UTF_8);
        for (int i = 0; i < berlin.length; i++)
            backup.put(128 + 20 + i, berlin[i]);
        assertEquals("Europe/London", PropertyArea.replace(backup.array(), "persist.sys.timezone", "UTC", true));
        assertFalse(holds(backup, "Berlin"));
        assertFalse(holds(backup, "London"));
        assertEquals("UTC", new String(backup.array(), 128 + 20, 3, StandardCharsets.UTF_8));
        assertEquals(0, backup.get(128 + 20 + 3));
        ByteBuffer clean = areaOf(true, "persist.sys.timezone=Europe/London");
        assertEquals("Europe/London", PropertyArea.replace(clean.array(), "persist.sys.timezone", "UTC", true));
        assertEquals(0, clean.get(128 + 20));
    }

    // The properties of a property area by their whole names, which scripts compare with patterns, like of the IMEIs of
    // vendors, with their values, also empty ones and long ones; files which are no property area give none
    @Test
    public void propertyAreaNames() {
        String fingerprint = "google/sdk_gphone64_x86_64/emulator64_x86_64_arm64:12/SE1A.220826.008/10564458:userdebug/dev-keys";
        ByteBuffer area = areaOf(true, "ril.serialnumber=R58M1234", "gsm.sim.preiccid_0=89490", "persist.sys.imei1=4901542",
                "gsm.operator.numeric=310260,", "ril.iccid.sim1=", "gsm.operator.alpha=T-Mobile",
                "ro.odm.build.fingerprint=" + fingerprint);
        String[] properties = PropertyArea.list(area.array());
        Map<String, String> found = new HashMap<>();
        for (int i = 0; i < properties.length; i += 2)
            assertNull(properties[i], found.put(properties[i], properties[i + 1]));
        Map<String, String> expected = new HashMap<>();
        expected.put("ril.serialnumber", "R58M1234");
        expected.put("gsm.sim.preiccid_0", "89490");
        expected.put("persist.sys.imei1", "4901542");
        expected.put("gsm.operator.numeric", "310260,");
        expected.put("ril.iccid.sim1", "");
        expected.put("gsm.operator.alpha", "T-Mobile");
        expected.put("ro.odm.build.fingerprint", fingerprint);
        assertEquals(expected, found);
        assertEquals(0, PropertyArea.list(new byte[]{1, 2, 3}).length);
        assertEquals(0, PropertyArea.list(new byte[128 * 1024]).length);
    }
}
