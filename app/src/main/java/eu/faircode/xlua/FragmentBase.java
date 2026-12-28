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

import android.app.Activity;
import android.app.Dialog;

import androidx.fragment.app.Fragment;

import java.util.function.Consumer;

// A tab of the main screen, or the log in ActivityLog, which reloads its data each time it becomes visible
public abstract class FragmentBase extends Fragment {
    private volatile boolean destroyed = false;

    // The dialogs of the tab which wait for an answer, see track
    private final Ui.Dialogs dialogs = new Ui.Dialogs();

    protected abstract void load();

    @Override
    public void onResume() {
        super.onResume();
        if (!isHidden())
            load();
    }

    @Override
    public void onHiddenChanged(boolean hidden) {
        super.onHiddenChanged(hidden);
        if (!hidden && isResumed())
            load();
    }

    @Override
    public void onDestroy() {
        destroyed = true;
        super.onDestroy();
    }

    // Dialogs which ask or tell something are closed with the view, else a recreation, like for dark mode or the
    // language, leaks their windows; the tab shows one again from what it keeps, which closed tells to forget.
    // Any number can be tracked, like a list whose item opens a question; closed does not run for the closing with the view
    protected void track(Dialog dialog, Runnable closed) {
        dialogs.track(dialog, closed);
    }

    protected void track(Dialog dialog) {
        dialogs.track(dialog, () -> { });
    }

    protected boolean hasDialog() {
        return dialogs.any();
    }

    @Override
    public void onDestroyView() {
        dialogs.close();
        super.onDestroyView();
    }

    // Run on the main thread, when the view still exists
    protected void post(Runnable runnable) {
        Activity activity = getActivity();
        if (activity != null)
            activity.runOnUiThread(() -> {
                if (getView() != null)
                    runnable.run();
            });
    }

    // Also from a background thread, after the tab is gone
    protected void error(String tag, Throwable ex) {
        Ui.error(getActivity(), tag, ex);
    }

    // A failed load: a tab which shows something keeps it, with a message with a retry; else show gets what the tab says in
    // the place of its content, see LoadFailed
    protected void loadError(String tag, Throwable ex, boolean loaded, Consumer<String> show) {
        Activity activity = getActivity();
        if (loaded || activity == null)
            Ui.error(activity, tag, ex, () -> {
                if (isAdded())
                    load();
            });
        else {
            String failure = Ui.failure(activity, tag, ex);
            post(() -> show.accept(failure));
        }
    }

    // Run on the background thread, errors are shown; not anymore when the tab is gone, like for a late Undo
    protected void run(String tag, Ui.Task task) {
        if (!destroyed)
            Ui.submit(task, ex -> error(tag, ex));
    }

    // Run on the background thread a task which handles its errors itself, like a load; not anymore when the tab is gone
    protected void submit(Runnable task) {
        if (!destroyed)
            Ui.submit(task);
    }

    // The same for a load of all apps, see Ui.submitList
    protected void submitList(Runnable task) {
        if (!destroyed)
            Ui.submitList(task);
    }
}
