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

import java.util.Random;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

// The rules of the values of Fake values
public class ValueFieldsTest {
    private static boolean isValid(String key, String value) {
        return ValueFields.of(key).isValid(value);
    }

    private static String filtered(String key, String text) {
        return ValueFields.of(key).filtered(text);
    }

    // Numbers typed with a decimal comma, like on German and French keyboards, are saved with a decimal point, which
    // Double.parseDouble of the check and tonumber of the scripts read
    @Test
    public void decimalComma() {
        assertEquals("48.137", ValueFields.decimal("48,137"));
        assertEquals(-11.5, Double.parseDouble(ValueFields.decimal("-11,5")), 0);
        assertEquals("10000", ValueFields.decimal("10000"));
        assertEquals("1.5", ValueFields.decimal("1.5"));
    }

    // A location is of finite numbers in range; Infinity and NaN, which parsing takes as text, are none
    @Test
    public void locationNumbers() {
        assertTrue(isValid("location.latitude", "-90"));
        assertTrue(isValid("location.longitude", "179.5"));
        assertTrue(isValid("location.accuracy", "10000"));
        assertFalse(isValid("location.latitude", "90.1"));
        assertFalse(isValid("location.accuracy", "0"));
        assertFalse(isValid("location.accuracy", "Infinity"));
        assertFalse(isValid("location.accuracy", "NaN"));
        assertFalse(isValid("location.latitude", "NaN"));
        assertFalse(isValid("location.longitude", "-Infinity"));
    }

    // Identifiers have the form of real ones: the serial number of the compatibility test of Android, an IMEI of 15
    // digits with its Luhn check digit, a MEID of 14 hexadecimal digits, a phone number of E.164
    @Test
    public void identifierForms() {
        assertTrue(isValid(FakeIds.SERIAL, "R58M41XKQ2W"));
        assertTrue(isValid(FakeIds.SERIAL, "abc123"));
        assertFalse(isValid(FakeIds.SERIAL, "ABC12"));
        assertFalse(isValid(FakeIds.SERIAL, "ABCDEFGHIJ0123456789X"));
        assertFalse(isValid(FakeIds.SERIAL, "R58M-41XKQ2W"));

        assertTrue(isValid(FakeIds.IMEI, "490154203237518"));
        assertFalse(isValid(FakeIds.IMEI, "490154203237519"));
        assertFalse(isValid(FakeIds.IMEI, "49015420323751"));
        assertFalse(isValid(FakeIds.IMEI, "4901542032375180"));

        assertTrue(isValid(FakeIds.MEID, "A0123456789ABC"));
        assertTrue(isValid(FakeIds.MEID, "a0123456789abc"));
        assertFalse(isValid(FakeIds.MEID, "A0123456789AB"));
        assertFalse(isValid(FakeIds.MEID, "A0123456789ABG"));

        assertTrue(isValid(FakeIds.ANDROID_ID, "078e0d3ba5c4ee62"));
        assertFalse(isValid(FakeIds.ANDROID_ID, "078e0d3ba5c4ee621"));
        // Without leading zeros, like older Android versions made the id, which a device updated from them keeps
        assertTrue(isValid(FakeIds.ANDROID_ID, "8e0d3ba5c4ee62"));
        assertFalse(isValid(FakeIds.ANDROID_ID, "078E0D3BA5C4EE62"));

        assertTrue(isValid("value.phone_number", "+31612345678"));
        assertTrue(isValid("value.phone_number", "0612345678"));
        assertFalse(isValid("value.phone_number", "+3161234567890123"));
        assertFalse(isValid("value.phone_number", "06-12345678"));

        assertTrue(isValid("value.email", "private@example.com"));
        assertFalse(isValid("value.email", "private"));
    }

    // Time zones are those which Java has, by their exact name
    @Test
    public void timeZones() {
        assertTrue(isValid("value.timezone", "Europe/Amsterdam"));
        assertFalse(isValid("value.timezone", "europe/amsterdam"));
        assertFalse(isValid("value.timezone", "Mars/Olympus"));
    }

    // The random button makes values which the checks take
    @Test
    public void generatedPass() {
        Random random = new Random(1);
        for (int i = 0; i < 1000; i++)
            for (String key : FakeIds.KEYS)
                assertTrue(key, isValid(key, FakeIds.generate(key, random)));
    }

    // The fields take only the characters of their form, also of a paste, in the case of the form
    @Test
    public void fieldCharacters() {
        assertEquals("A0FF", filtered(FakeIds.MEID, "a0-ff"));
        assertEquals("a0ff", filtered(FakeIds.ANDROID_ID, "A0-FF"));
        assertEquals("49015", filtered(FakeIds.IMEI, "49 01 5x"));
        assertEquals("R58M41", filtered(FakeIds.SERIAL, "r58-m41"));
        assertEquals("+4312", filtered("value.phone_number", "+43 (1) 2"));
        // A pasted number can start with a space, a bracket or the mark of its direction which some apps copy with it
        assertEquals("+4312", filtered("value.phone_number", " +43 12"));
        assertEquals("+4312", filtered("value.phone_number", "(+43) 12"));
        assertEquals("+4312", filtered("value.phone_number", "\u202A+43 12\u202C"));
        // A plus sign only in front, and no more digits than E.164 has, so what a field takes is valid
        assertEquals("4312", filtered("value.phone_number", "43+12"));
        assertEquals("123456789012345", filtered("value.phone_number", "1234567890123456"));
        assertEquals("+123456789012345", filtered("value.phone_number", "+1234567890123456"));
        assertTrue(isValid("value.phone_number", filtered("value.phone_number", "+1234567890123456")));
    }
}
