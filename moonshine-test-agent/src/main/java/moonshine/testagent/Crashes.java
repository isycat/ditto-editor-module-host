package moonshine.testagent;

import java.nio.file.Path;

/**
 * Installs moonshine's crash handler (toolkit.crash.Crashes) in a test process whose class path has it, reporting
 * into the directory the build names (toolkit.crash.directory, the module's build/crashes), so a test process that crashes
 * leaves a report the build prints once the tests end.
 */
final class Crashes {
    private Crashes() {
    }

    static void install() {
        String directory = System.getProperty("toolkit.crash.directory");
        if (directory == null) return;
        try {
            Class<?> crashes = Class.forName("toolkit.crash.Crashes");
            Object instance = crashes.getField("INSTANCE").get(null);
            crashes.getMethod("install", String.class, Path.class).invoke(instance, "tests", Path.of(directory));
        } catch (ClassNotFoundException absent) {
            // A module that has no native code below it: the JVM's own hs_err file is its report.
        } catch (ReflectiveOperationException failure) {
            System.err.println("moonshine: crash reports did not install: " + failure);
        }
    }
}
