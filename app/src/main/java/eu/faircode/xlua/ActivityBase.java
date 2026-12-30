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

    Copyright 2017-2019 Marcel Bokhorst (M66B)
    Copyright 2026 akano12
 */

package eu.faircode.xlua;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.LocaleList;
import android.os.Looper;
import android.util.Log;
import android.view.PixelCopy;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;

import androidx.activity.EdgeToEdge;
import androidx.activity.OnBackPressedCallback;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.lifecycle.Lifecycle;

import com.google.android.material.color.MaterialColors;
import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.lang.ref.WeakReference;
import java.util.function.Consumer;
import java.util.function.Supplier;

// Screens are drawn edge-to-edge and share a background thread for service calls, see Ui.submit
public abstract class ActivityBase extends AppCompatActivity {
    private static final String TAG = "XLua.Base";

    // The screen before it was recreated for other colors, see recreateSmoothly
    private static Bitmap snapshot = null;

    private static WeakReference<Activity> resumed = new WeakReference<>(null);

    // The screen in front, unless it is closing or gone, like for a message of work which a screen started
    // before it was recreated, like for dark mode; null without one
    static Activity front() {
        Activity activity = resumed.get();
        return (activity == null || activity.isFinishing() || activity.isDestroyed() ? null : activity);
    }

    @Override
    protected void onResume() {
        super.onResume();
        resumed = new WeakReference<>(this);
    }

    // The colors the screen was created with, see onRestart
    private ApplicationEx.Palette palette;
    private boolean black;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        palette = ApplicationEx.getPalette(this);
        black = ApplicationEx.isBlack(this);
        ApplicationEx.applyPalette(this);
        // Behind the status bar of the main screen only the window is seen. Android 9 takes its background from the theme
        // only when it is a resource, which the black one is not, and on Android 12 the splash screen creates the window
        // before the black background is applied
        getWindow().setBackgroundDrawable(new ColorDrawable(
                MaterialColors.getColor(this, android.R.attr.colorBackground, Color.BLACK)));
        // Dates and numbers use the default locale, which can still be the one of the device when the process was
        // started without a screen, like at boot, before the language of the app was chosen
        LocaleList.setDefault(getResources().getConfiguration().getLocales());
        EdgeToEdge.enable(this);
        super.onCreate(savedInstanceState);
    }

    // A screen above this one can have changed the colors, like the restore of a backup
    @Override
    protected void onRestart() {
        super.onRestart();
        if (palette != ApplicationEx.getPalette(this) || black != ApplicationEx.isBlack(this))
            recreate();
    }

    // The icon of the launcher is not switched while another app returns a result, see LauncherIcons
    @SuppressWarnings("deprecation")
    @Override
    public void startActivityForResult(Intent intent, int requestCode, @Nullable Bundle options) {
        if (requestCode >= 0)
            LauncherIcons.setAwaitingResult(true);
        try {
            super.startActivityForResult(intent, requestCode, options);
        } catch (RuntimeException ex) {
            LauncherIcons.setAwaitingResult(false);
            throw ex;
        }
    }

    // Deprecated for apps, but every result passes here, also of the result launchers
    @SuppressWarnings("deprecation")
    @Override
    protected void onActivityResult(int requestCode, int resultCode, @Nullable Intent data) {
        LauncherIcons.setAwaitingResult(false);
        super.onActivityResult(requestCode, resultCode, data);
    }

    // A screen which builds its views itself, like the tabs of the main screen, keeps clear of the system bars,
    // display cutouts and the keyboard
    protected void applyInsets(View root) {
        ViewCompat.setOnApplyWindowInsetsListener(root, (view, insets) -> {
            Insets bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() |
                    WindowInsetsCompat.Type.displayCutout() |
                    WindowInsetsCompat.Type.ime());
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom);
            onKeyboard(insets.getInsets(WindowInsetsCompat.Type.ime()).bottom > 0);
            return WindowInsetsCompat.CONSUMED;
        });
    }

    // Whether the keyboard takes a part of a screen which builds its views itself, see applyInsets
    protected void onKeyboard(boolean open) {
    }

    // Going back from a screen with changes which are not saved asks first
    protected void confirmLeaving(Supplier<Boolean> changed) {
        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (changed.get())
                    confirmDiscard(ActivityBase.this::finish, null);
                else
                    finish();
            }
        });
    }

    // The dialogs which wait for an answer are closed with the screen, else a recreation, like for dark mode or the
    // language, leaks their windows; the question is lost then, unless the screen asks again by itself
    private final Ui.Dialogs dialogs = new Ui.Dialogs();

    protected void track(Dialog dialog) {
        dialogs.track(dialog, () -> { });
    }

    // closed does not run for the closing with the screen, so what is asked or told then can be shown again
    protected void track(Dialog dialog, Runnable closed) {
        dialogs.track(dialog, closed);
    }

    protected boolean hasDialog() {
        return dialogs.any();
    }

    // Discard changes which are not saved, or keep them
    protected void confirmDiscard(Runnable onDiscard, @Nullable Runnable onKeep) {
        track(new MaterialAlertDialogBuilder(this)
                .setMessage(R.string.msg_discard_changes)
                .setPositiveButton(R.string.title_discard, (dialog, which) -> onDiscard.run())
                .setNegativeButton(android.R.string.cancel, (dialog, which) -> {
                    if (onKeep != null)
                        onKeep.run();
                })
                .setCancelable(false)
                .show());
    }

    // Log an error and show it, from any thread
    protected void error(String tag, Throwable ex) {
        Ui.error(this, tag, ex);
    }

    // A load failed before the screen had something to show: show gets what it says in the place of its content, see LoadFailed
    protected void loadFailed(String tag, Throwable ex, Consumer<String> show) {
        String failure = Ui.failure(this, tag, ex);
        postUnlessGone(() -> show.accept(failure));
    }

    // Run on the background thread, errors are shown; not anymore when the screen is gone
    protected void run(String tag, Ui.Task task) {
        if (!isDestroyed())
            Ui.submit(task, ex -> error(tag, ex));
    }

    // Run on the background thread a task which handles its errors itself, like a load; not anymore when the screen is gone
    protected void submit(Runnable task) {
        if (!isDestroyed())
            Ui.submit(task);
    }

    // Run on the main thread, from a background thread, unless the screen is closing or gone meanwhile, when what it
    // would show is of no use anymore
    protected void postUnlessGone(Runnable runnable) {
        runOnUiThread(() -> {
            if (!isFinishing() && !isDestroyed())
                runnable.run();
        });
    }

    // Recreate the screen for other colors, which fades from the old screen into the new one, like a theme change;
    // without the fade the new screen shows for a moment without the data, which is loaded in the background.
    // A screen which is not in the foreground has no surface to copy, like after a restore which ended in the background.
    void recreateSmoothly() {
        recreateSmoothly(this::recreate);
    }

    // Like a change of light and dark (AppCompatDelegate.setDefaultNightMode), which recreates the screens itself
    void recreateSmoothly(Runnable recreate) {
        View decor = getWindow().getDecorView();
        if (decor.getWidth() == 0 || decor.getHeight() == 0 ||
                !getLifecycle().getCurrentState().isAtLeast(Lifecycle.State.RESUMED)) {
            recreate.run();
            return;
        }
        Bitmap bitmap = Bitmap.createBitmap(decor.getWidth(), decor.getHeight(), Bitmap.Config.ARGB_8888);
        try {
            PixelCopy.request(getWindow(), bitmap, result -> {
                // A snapshot without the recreated screen would be shown over the next screen
                if (isFinishing() || isDestroyed())
                    return;
                if (result == PixelCopy.SUCCESS)
                    snapshot = bitmap;
                recreate.run();
            }, new Handler(Looper.getMainLooper()));
        } catch (IllegalArgumentException ex) {
            // The surface can also be gone just before or after resuming
            Log.w(TAG, "No snapshot: " + ex);
            bitmap.recycle();
            recreate.run();
        }
    }

    @Override
    protected void onPostCreate(@Nullable Bundle savedInstanceState) {
        super.onPostCreate(savedInstanceState);
        if (snapshot == null)
            return;

        // The old screen over the new one, faded out after a fixed delay, which gives the data time to load
        ImageView overlay = new ImageView(this);
        overlay.setScaleType(ImageView.ScaleType.FIT_XY);
        overlay.setImageBitmap(snapshot);
        snapshot = null;
        ViewGroup decor = (ViewGroup) getWindow().getDecorView();
        decor.addView(overlay, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        overlay.animate().alpha(0).setStartDelay(300).setDuration(250)
                .withEndAction(() -> decor.removeView(overlay))
                .start();
    }

    @Override
    protected void onDestroy() {
        Ui.closeVersionSkew(this);
        dialogs.close();
        super.onDestroy();
    }
}
