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

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.text.SimpleDateFormat;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;

public class AutoBackupTest {
    private static final AutoBackup auto = AutoBackup.INSTANCE;
    private static final TimeZone BERLIN = TimeZone.getTimeZone("Europe/Berlin");
    private static final int SUNDAY = 1, WEDNESDAY = 1 << 3, ALL = 0x7f;

    private static long at(String time) throws Exception {
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.ROOT);
        format.setTimeZone(BERLIN);
        return format.parse(time).getTime();
    }

    // The first chosen day at the time after now, never now itself, so a backup at its time is not followed by another
    @Test
    public void nextIsTheTimeOfTheNextChosenDay() throws Exception {
        int three = 3 * 60;
        // Wednesday 2026-12-16
        assertEquals(at("2026-12-20 03:00:00.000"), auto.next(at("2026-12-16 10:00:00.000"), SUNDAY, three, BERLIN));
        assertEquals(at("2026-12-16 03:00:00.000"),
                auto.next(at("2026-12-16 02:59:00.000"), SUNDAY | WEDNESDAY, three, BERLIN));
        assertEquals(at("2026-12-20 03:00:00.000"),
                auto.next(at("2026-12-16 03:00:00.000"), SUNDAY | WEDNESDAY, three, BERLIN));
        assertEquals(at("2026-12-23 03:00:00.000"), auto.next(at("2026-12-16 03:00:00.000"), WEDNESDAY, three, BERLIN));
        assertEquals(at("2026-12-17 03:00:00.000"), auto.next(at("2026-12-16 03:00:00.500"), ALL, three, BERLIN));
        // The clocks go from 02:00 to 03:00 on Sunday 2027-03-28, and back from 03:00 to 02:00 on 2027-10-31
        assertEquals(at("2027-03-28 03:30:00.000"), auto.next(at("2027-03-27 12:00:00.000"), SUNDAY, 150, BERLIN));
        assertEquals(at("2027-10-31 03:00:00.000"), auto.next(at("2027-10-30 12:00:00.000"), SUNDAY, three, BERLIN));
    }

    // The oldest automatic backups go, backups made by hand stay
    @Test
    public void keepsTheNewestAutomaticBackups() {
        List<String> names = Arrays.asList(
                "doppel-auto-2026-01-02-000000.json",
                "doppel-backup-2025-01-01.json",
                "doppel-auto-2026-12-17-213744.json",
                "doppel-auto-2026-01-01-000000.json",
                "doppel-auto-2026-12-17-213535.json");
        assertEquals(Arrays.asList("doppel-auto-2026-01-02-000000.json", "doppel-auto-2026-01-01-000000.json"),
                auto.outdated(names, 2));
        assertEquals(Collections.emptyList(), auto.outdated(names, 4));
        assertEquals(Collections.emptyList(), auto.outdated(names, 0)); // All
    }

    @Test
    public void tellsBackupsByName() {
        assertTrue(auto.isBackup("doppel-auto-2026-12-17-213744.json"));
        assertTrue(auto.isBackup("doppel-backup-2026-12-17.json"));
        assertFalse(auto.isBackup("doppel-hooks-2026-12-17.json"));
        assertFalse(auto.isBackup("doppel-auto-2026-12-17-213744.json.tmp"));
    }
}
