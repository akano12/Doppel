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

public class ActivityValuesTest {
    // Numbers typed with a decimal comma, like on German and French keyboards, are saved with a decimal point, which
    // Double.parseDouble of the check and tonumber of the scripts read
    @Test
    public void decimalComma() {
        assertEquals("48.137", ActivityValues.decimal("48,137"));
        assertEquals(-11.5, Double.parseDouble(ActivityValues.decimal("-11,5")), 0);
        assertEquals("10000", ActivityValues.decimal("10000"));
        assertEquals("1.5", ActivityValues.decimal("1.5"));
    }

    // A location is of finite numbers in range; Infinity and NaN, which parsing takes as text, are none
    @Test
    public void locationNumbers() {
        assertTrue(ActivityValues.isValid("location.latitude", "-90"));
        assertTrue(ActivityValues.isValid("location.longitude", "179.5"));
        assertTrue(ActivityValues.isValid("location.accuracy", "10000"));
        assertFalse(ActivityValues.isValid("location.latitude", "90.1"));
        assertFalse(ActivityValues.isValid("location.accuracy", "0"));
        assertFalse(ActivityValues.isValid("location.accuracy", "Infinity"));
        assertFalse(ActivityValues.isValid("location.accuracy", "NaN"));
        assertFalse(ActivityValues.isValid("location.latitude", "NaN"));
        assertFalse(ActivityValues.isValid("location.longitude", "-Infinity"));
    }

    // Identifiers have the form of real ones: the serial number of the compatibility test of Android, an IMEI of 15
    // digits with its Luhn check digit, a MEID of 14 hexadecimal digits, a phone number of E.164
    @Test
    public void identifierForms() {
        assertTrue(ActivityValues.isValid(FakeIds.SERIAL, "R58M41XKQ2W"));
        assertTrue(ActivityValues.isValid(FakeIds.SERIAL, "abc123"));
        assertFalse(ActivityValues.isValid(FakeIds.SERIAL, "ABC12"));
        assertFalse(ActivityValues.isValid(FakeIds.SERIAL, "ABCDEFGHIJ0123456789X"));
        assertFalse(ActivityValues.isValid(FakeIds.SERIAL, "R58M-41XKQ2W"));

        assertTrue(ActivityValues.isValid(FakeIds.IMEI, "490154203237518"));
        assertFalse(ActivityValues.isValid(FakeIds.IMEI, "490154203237519"));
        assertFalse(ActivityValues.isValid(FakeIds.IMEI, "49015420323751"));
        assertFalse(ActivityValues.isValid(FakeIds.IMEI, "4901542032375180"));

        assertTrue(ActivityValues.isValid(FakeIds.MEID, "A0123456789ABC"));
        assertTrue(ActivityValues.isValid(FakeIds.MEID, "a0123456789abc"));
        assertFalse(ActivityValues.isValid(FakeIds.MEID, "A0123456789AB"));
        assertFalse(ActivityValues.isValid(FakeIds.MEID, "A0123456789ABG"));

        assertTrue(ActivityValues.isValid(FakeIds.ANDROID_ID, "078e0d3ba5c4ee62"));
        assertFalse(ActivityValues.isValid(FakeIds.ANDROID_ID, "078e0d3ba5c4ee621"));
        // Without leading zeros, like older Android versions made the id, which a device updated from them keeps
        assertTrue(ActivityValues.isValid(FakeIds.ANDROID_ID, "8e0d3ba5c4ee62"));
        assertFalse(ActivityValues.isValid(FakeIds.ANDROID_ID, "078E0D3BA5C4EE62"));

        assertTrue(ActivityValues.isValid("value.phone_number", "+31612345678"));
        assertTrue(ActivityValues.isValid("value.phone_number", "0612345678"));
        assertFalse(ActivityValues.isValid("value.phone_number", "+3161234567890123"));
        assertFalse(ActivityValues.isValid("value.phone_number", "06-12345678"));

        assertTrue(ActivityValues.isValid("value.email", "private@example.com"));
        assertFalse(ActivityValues.isValid("value.email", "private"));
    }

    // Time zones are those which Java has, by their exact name
    @Test
    public void timeZones() {
        assertTrue(ActivityValues.isValid("value.timezone", "Europe/Amsterdam"));
        assertFalse(ActivityValues.isValid("value.timezone", "europe/amsterdam"));
        assertFalse(ActivityValues.isValid("value.timezone", "Mars/Olympus"));
    }

    // The random button makes values which the checks take
    @Test
    public void generatedPass() {
        Random random = new Random(1);
        for (int i = 0; i < 1000; i++)
            for (String key : FakeIds.KEYS)
                assertTrue(key, ActivityValues.isValid(key, FakeIds.generate(key, random)));
    }

    // The list of the time zones finds a city, also as it is written, and offers the others while a zone is chosen
    @Test
    public void timeZonesFound() {
        assertTrue(ActivityValues.timezones("paris").contains("Europe/Paris"));
        assertTrue(ActivityValues.timezones(" new york").contains("America/New_York"));
        assertFalse(ActivityValues.timezones("paris").contains("Europe/Berlin"));
        assertTrue(ActivityValues.timezones("Europe/Paris").contains("Europe/Berlin"));
        assertTrue(ActivityValues.timezones("").contains("Europe/Berlin"));
        assertTrue(ActivityValues.timezones("Europe/Foo").isEmpty());
    }

    // The fields take only the characters of their form, also of a paste, in the case of the form
    @Test
    public void fieldCharacters() {
        assertEquals("A0FF", ActivityValues.filtered(FakeIds.MEID, "a0-ff"));
        assertEquals("a0ff", ActivityValues.filtered(FakeIds.ANDROID_ID, "A0-FF"));
        assertEquals("49015", ActivityValues.filtered(FakeIds.IMEI, "49 01 5x"));
        assertEquals("R58M41", ActivityValues.filtered(FakeIds.SERIAL, "r58-m41"));
        assertEquals("+4312", ActivityValues.filtered("value.phone_number", "+43 (1) 2"));
        // A pasted number can start with a space, a bracket or the mark of its direction which some apps copy with it
        assertEquals("+4312", ActivityValues.filtered("value.phone_number", " +43 12"));
        assertEquals("+4312", ActivityValues.filtered("value.phone_number", "(+43) 12"));
        assertEquals("+4312", ActivityValues.filtered("value.phone_number", "\u202A+43 12\u202C"));
        // A plus sign only in front, and no more digits than E.164 has, so what a field takes is valid
        assertEquals("4312", ActivityValues.filtered("value.phone_number", "43+12"));
        assertEquals("123456789012345", ActivityValues.filtered("value.phone_number", "1234567890123456"));
        assertEquals("+123456789012345", ActivityValues.filtered("value.phone_number", "+1234567890123456"));
        assertTrue(ActivityValues.isValid("value.phone_number", ActivityValues.filtered("value.phone_number", "+1234567890123456")));
    }
}
