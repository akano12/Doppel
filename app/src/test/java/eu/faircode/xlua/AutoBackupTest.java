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
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TimeZone;
import java.util.TreeMap;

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
                auto.outdated(names, 2, "doppel-auto-2026-12-17-213744.json"));
        assertEquals(Collections.emptyList(), auto.outdated(names, 4, "doppel-auto-2026-12-17-213744.json"));
        assertEquals(Collections.emptyList(), auto.outdated(names, 0, "doppel-auto-2026-12-17-213744.json")); // All
    }

    // What the user keeps under a name of their own, and what was written while the clock was wrong, neither goes nor
    // makes others go
    @Test
    public void countsOnlyAutomaticBackupsOfThePast() {
        List<String> names = Arrays.asList(
                "doppel-auto-before-update.json",
                "doppel-auto-2026-01-01-000000 (1).json",
                "doppel-auto-2031-05-01-030000.json",
                "doppel-auto-2026-01-01-000000.json",
                "doppel-auto-2026-01-02-000000.json");
        for (String written : new String[]{"doppel-auto-2026-01-03-000000.json", "doppel-backup-2026-01-03-000000.json"}) {
            assertEquals(Collections.emptyList(), auto.outdated(names, 2, written));
            assertEquals(Collections.singletonList("doppel-auto-2026-01-01-000000.json"), auto.outdated(names, 1, written));
        }
    }

    // The kept time of the alarm, also one which passed while the device was off, but not one far away, of a wrong clock
    @Test
    public void keptTimeIsNeverAfterTheNextOne() throws Exception {
        long now = at("2026-12-16 10:00:00.000"), next = at("2026-12-20 03:00:00.000");
        assertEquals(next, auto.at(0, now, SUNDAY, 3 * 60, BERLIN));
        assertEquals(next, auto.at(next, now, SUNDAY, 3 * 60, BERLIN));
        assertEquals(now - 1000, auto.at(now - 1000, now, SUNDAY, 3 * 60, BERLIN));
        assertEquals(next, auto.at(at("2031-05-04 03:00:00.000"), now, SUNDAY, 3 * 60, BERLIN));
    }

    // A folder in memory, which can fail like one on a full disk or in a cloud
    private static class Folder implements AutoBackup.Files {
        final Map<String, String> files = new TreeMap<>();
        int room = Integer.MAX_VALUE; // The characters a file can have
        boolean silent = false; // Whether a failed write is not told
        boolean gone = false; // Nothing can be deleted

        @Override
        public List<String> names() {
            return new ArrayList<>(files.keySet());
        }

        @Override
        public void write(String name, String text) {
            files.put(name, text.substring(0, Math.min(room, text.length())));
            if (text.length() > room && !silent)
                AutoBackupTest.<RuntimeException>fail(new IOException("No space left on device"));
        }

        @Override
        public String read(String name) {
            return files.get(name);
        }

        @Override
        public void delete(String name) {
            if (gone)
                AutoBackupTest.<RuntimeException>fail(new IOException("Offline"));
            files.remove(name);
        }
    }

    // Kotlin methods declare no exceptions
    @SuppressWarnings("unchecked")
    private static <T extends Throwable> void fail(Throwable ex) throws T {
        throw (T) ex;
    }

    // A backup which cannot be written in full leaves no file, which would be listed like a backup, and deletes no good one
    @Test
    public void failedBackupLeavesTheGoodOnes() {
        for (boolean silent : new boolean[]{false, true}) {
            Folder folder = new Folder();
            for (int i = 1; i <= 3; i++)
                folder.files.put("doppel-auto-2026-01-0" + i + "-000000.json", "good");
            Map<String, String> before = new TreeMap<>(folder.files);
            folder.silent = silent;
            folder.room = 2;
            int[] gone = {0};
            for (int i = 4; i <= 6; i++) {
                String name = "doppel-auto-2026-01-0" + i + "-000000.json";
                assertThrows(IOException.class, () -> auto.store(folder, name, "backup", 3, () -> {
                    gone[0]++;
                    return null;
                }));
            }
            assertEquals(before, folder.files);
            assertEquals(3, gone[0]);

            // Once there is room, the oldest goes
            folder.room = 6;
            auto.store(folder, "doppel-auto-2026-01-07-000000.json", "backup", 3, () -> null);
            assertEquals(Arrays.asList("doppel-auto-2026-01-02-000000.json", "doppel-auto-2026-01-03-000000.json",
                    "doppel-auto-2026-01-07-000000.json"), folder.names());

            // One which cannot be deleted now is not forgotten, so the next backup deletes it
            folder.room = 2;
            folder.gone = true;
            assertThrows(IOException.class, () -> auto.store(folder, "doppel-auto-2026-01-08-000000.json", "backup", 3, () -> {
                throw new AssertionError("Still there");
            }));
        }
    }

    @Test
    public void tellsBackupsByName() {
        assertTrue(auto.isBackup("doppel-auto-2026-12-17-213744.json"));
        assertTrue(auto.isBackup("doppel-backup-2026-12-17.json"));
        assertFalse(auto.isBackup("doppel-hooks-2026-12-17.json"));
        assertFalse(auto.isBackup("doppel-auto-2026-12-17-213744.json.tmp"));
    }

    @Test
    public void timeOfBackupIsInItsName() throws Throwable {
        long made = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.ROOT).parse("2026-12-17 21:37:44").getTime();
        long copied = made + 86400000L;
        assertEquals(made, auto.timeOf("doppel-auto-2026-12-17-213744.json", copied));
        assertEquals(made, auto.timeOf("doppel-backup-2026-12-17-213744 (1).json", copied));
        // Names without a time, or with one which is none, have the time of the file
        assertEquals(copied, auto.timeOf("doppel-backup-old phone.json", copied));
        assertEquals(copied, auto.timeOf("doppel-backup-2026-13-41-256199.json", copied));
        assertEquals(0, auto.timeOf("doppel-backup-2026-12-17.json", 0));
    }
}
