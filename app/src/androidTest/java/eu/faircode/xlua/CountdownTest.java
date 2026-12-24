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

import android.app.Activity;
import android.app.Instrumentation;
import android.content.DialogInterface;
import android.content.Intent;
import android.os.SystemClock;
import android.widget.Button;

import androidx.appcompat.app.AlertDialog;
import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

import java.util.concurrent.atomic.AtomicInteger;

// The question before clearing everything: its button counts down before it can be tapped
@RunWith(AndroidJUnit4.class)
public class CountdownTest {
    private static final int SECONDS = 5;

    private final Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
    private final AtomicInteger confirmed = new AtomicInteger();
    private Activity activity;
    private AlertDialog dialog;
    private Button button;

    @Before
    public void ask() {
        // Any screen with the theme of the app
        activity = instrumentation.startActivitySync(
                new Intent(instrumentation.getTargetContext(), ActivityValues.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        instrumentation.runOnMainSync(() -> {
            dialog = Ui.areYouSureAfter(
                    activity, activity.getString(R.string.msg_clear_sure), R.string.title_reset, SECONDS, confirmed::incrementAndGet);
            button = dialog.getButton(DialogInterface.BUTTON_POSITIVE);
        });
    }

    @After
    public void close() {
        instrumentation.runOnMainSync(() -> {
            dialog.dismiss();
            activity.finish();
        });
    }

    @Test
    public void buttonCountsDown() {
        String label = activity.getString(R.string.title_reset);
        long start = SystemClock.uptimeMillis();
        int[] width = new int[1];
        instrumentation.runOnMainSync(() -> {
            assertFalse(button.isEnabled());
            assertCounting(label, 5);
        });
        SystemClock.sleep(1500);
        instrumentation.runOnMainSync(() -> {
            assertFalse(button.isEnabled());
            assertCounting(label, 4);
            width[0] = button.getWidth();
        });
        while (!button.isEnabled() && SystemClock.uptimeMillis() - start < 15000)
            SystemClock.sleep(50);
        assertTrue(SystemClock.uptimeMillis() - start >= SECONDS * 1000 - 100);
        SystemClock.sleep(300);
        instrumentation.runOnMainSync(() -> {
            assertTrue(button.isEnabled());
            assertEquals(label, button.getText().toString());
            assertEquals(width[0], button.getWidth());
            assertEquals(0, confirmed.get());
            button.performClick();
        });
        instrumentation.waitForIdleSync();
        assertEquals(1, confirmed.get());
        assertFalse(dialog.isShowing());
    }

    // Like Clear (5s): the label stays next to the seconds
    private void assertCounting(String label, int left) {
        String text = button.getText().toString();
        assertTrue(text, text.startsWith(label) && text.contains(String.valueOf(left)));
    }

    @Test
    public void closedWhileCounting() {
        instrumentation.runOnMainSync(() -> dialog.getButton(DialogInterface.BUTTON_NEGATIVE).performClick());
        SystemClock.sleep(1500);
        assertFalse(dialog.isShowing());
        assertFalse(button.isEnabled());
        assertEquals(0, confirmed.get());
    }
}
