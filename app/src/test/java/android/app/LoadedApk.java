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

package android.app;

// Stand-in of LoadedApk of Android 9 to 13: a ReceiverDispatcher and the Args it makes per broadcast, whose one
// constructor takes the dispatcher and the arguments of performReceive; finish counts on the dispatcher. The intent and
// extras are objects here, since the tests give Lua tables for them. Of the package itself makeApplication, which
// XCore.hookApplication deoptimizes on Android 9 and 10.
public final class LoadedApk {
    @SuppressWarnings("unused")
    public Application makeApplication(boolean forceDefaultAppClass, Instrumentation instrumentation) {
        return null;
    }

    public static final class ReceiverDispatcher {
        public int finished;
        public String controller;

        final class Args {
            Args(Object intent, int resultCode, String data, Object extras, boolean ordered, boolean sticky,
                 int sendingUser) {
            }

            public void finish() {
                finished++;
            }
        }

        public final class SenderArgs {
            private String finishController;

            SenderArgs(Object intent, int resultCode, String data, Object extras, boolean ordered, boolean sticky,
                       boolean assumeDelivered, int sendingUser, int sendingUid, String sendingPackage) {
            }

            public void setFinishController(String controller) {
                finishController = controller;
            }

            public void finish() {
                controller = finishController;
                finished++;
            }
        }
    }
}
