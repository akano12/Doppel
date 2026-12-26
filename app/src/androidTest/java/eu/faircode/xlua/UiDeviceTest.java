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

import android.content.Context;
import android.content.Intent;
import android.net.Uri;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.junit.runner.RunWith;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

// What the screens hand to other apps. Run with a device (the package manager).
@RunWith(AndroidJUnit4.class)
public class UiDeviceTest {
    // An app started from Doppel is told that the home screen started it, not Doppel, which Android names else
    @Test
    public void startedAppIsNotToldAboutDoppel() {
        Context context = InstrumentationRegistry.getInstrumentation().getTargetContext();
        String home = new Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .resolveActivity(context.getPackageManager()).getPackageName();
        Intent launch = Ui.getLaunchIntent(context, "com.android.settings");
        assertNotNull(launch);
        assertEquals("com.android.settings", launch.getComponent().getPackageName());
        Uri referrer = launch.getParcelableExtra(Intent.EXTRA_REFERRER);
        assertEquals("android-app://" + home, String.valueOf(referrer));

        assertNull(Ui.getLaunchIntent(context, "none.none"));
    }
}
