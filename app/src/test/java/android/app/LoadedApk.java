package android.app;

// Stand-in of LoadedApk of Android 9 to 13: a ReceiverDispatcher and the Args it makes per broadcast, whose one
// constructor takes the dispatcher and the arguments of performReceive; finish counts on the dispatcher. The intent and
// extras are objects here, since the tests give Lua tables for them.
public final class LoadedApk {
    public static final class ReceiverDispatcher {
        public int finished;

        final class Args {
            Args(Object intent, int resultCode, String data, Object extras, boolean ordered, boolean sticky,
                 int sendingUser) {
            }

            public void finish() {
                finished++;
            }
        }
    }
}
