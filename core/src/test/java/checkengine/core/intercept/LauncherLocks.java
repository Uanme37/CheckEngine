package checkengine.core.intercept;

/** For tests in other packages: the window's message as a launcher allows it. */
public final class LauncherLocks {
    private LauncherLocks() {}

    public static LaunchIntercept.Message forLauncher(LaunchIntercept.Message m) {
        return LaunchIntercept.forLauncher(m);
    }
}
