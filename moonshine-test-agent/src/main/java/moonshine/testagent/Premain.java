package moonshine.testagent;

/**
 * Started before a test's own code: crash reports for the test process, where moonshine's crash handler is on the
 * class path ({@link Crashes}), windows that never take the focus ({@link NoFocus}), a time limit that stops a
 * hung test process ({@link Watchdog}), and the memory the build reserved for it ({@link MemoryWatch}).
 */
public final class Premain {
    private Premain() {
    }

    public static void premain(String arguments) {
        Watchdog.install();
        MemoryWatch.install();
        Crashes.install();
        NoFocus.premain(arguments);
    }
}
