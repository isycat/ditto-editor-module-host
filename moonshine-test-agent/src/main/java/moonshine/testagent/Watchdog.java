package moonshine.testagent;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Ends a test process that runs longer than the build allows ({@code moonshine.test.timeoutMinutes}), printing every
 * thread's stack first, so a test that hangs fails the build in minutes, saying where it hung, instead of holding the
 * build, and with it every install and the machine's GPU lock, for hours. It counts from the start of the test process,
 * after any wait for the graphics card, so only the tests' own time counts.
 *
 * Where the build gives the tests a budget of processor time ({@code moonshine.test.cpuBudgetSeconds}), it ends the
 * process the same way once its threads have used more: the tests' own work, which a busy machine does not change, as
 * it changes how long that work takes to finish. As the process ends it says how much processor time it used, for
 * {@code scripts/test-times.py}.
 */
final class Watchdog {
    private Watchdog() {
    }

    static void install() {
        String minutes = System.getProperty("moonshine.test.timeoutMinutes");
        if (minutes != null) {
            long limit = TimeUnit.MINUTES.toMillis(Long.parseLong(minutes));
            start(() -> {
                Thread.sleep(limit);
                stop("ran past its limit of " + minutes + " minutes");
            });
        }
        String budget = System.getProperty("moonshine.test.cpuBudgetSeconds");
        if (budget != null) {
            long limit = TimeUnit.SECONDS.toNanos(Long.parseLong(budget));
            start(() -> {
                while (true) {
                    Thread.sleep(1000);
                    long used = processorTime();
                    if (used > limit) stop("used " + seconds(used) + " s of processor time, past its budget of " + budget + " s");
                }
            });
            Runtime.getRuntime().addShutdownHook(new Thread(() ->
                    System.out.println("moonshine: the test process in " + System.getProperty("user.dir") + " used " + seconds(processorTime())
                            + " s of processor time of its budget of " + budget + " s")));
        }
    }

    private interface Watch {
        void run() throws InterruptedException;
    }

    private static void start(Watch watch) {
        Thread watchdog = new Thread(() -> {
            try {
                watch.run();
            } catch (InterruptedException stopped) {
                // The process is ending.
            }
        }, "moonshine test watchdog");
        watchdog.setDaemon(true);
        watchdog.start();
    }

    /** Nanoseconds of processor time every thread of this process has used, the JVM's own included. */
    private static long processorTime() {
        return ((com.sun.management.OperatingSystemMXBean) ManagementFactory.getOperatingSystemMXBean()).getProcessCpuTime();
    }

    private static String seconds(long nanos) {
        return String.format("%.1f", nanos / 1e9);
    }

    static void stop(String why) {
        report(why);
        Runtime.getRuntime().halt(124);
    }

    /**
     * Writes the report of a process stopped as {@code why} says, every thread's stack, to its error stream, to the crash directory
     * the build prints and empties once the tests end, and to a file of its own in the stopped directory, which no later
     * run removes or writes over: a gate's log is written over by the next run, and a hang read from one was lost.
     */
    static String report(String why) {
        String kept = System.getProperty("moonshine.stopped.directory");
        Path keep = kept == null ? null : Path.of(kept, Path.of(System.getProperty("user.dir")).getFileName() + "-"
            + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")) + "-" + ProcessHandle.current().pid() + ".txt");
        StringBuilder dump = new StringBuilder("moonshine: the test process " + why + " and is stopped."
            + (keep == null ? "" : " This report is kept in " + keep + ".") + " Its threads:\n");
        for (Map.Entry<Thread, StackTraceElement[]> thread : Thread.getAllStackTraces().entrySet()) {
            Thread t = thread.getKey();
            dump.append("\n\"").append(t.getName()).append("\" ").append(t.getState()).append(t.isDaemon() ? " daemon" : "").append('\n');
            for (StackTraceElement frame : thread.getValue()) dump.append("\tat ").append(frame).append('\n');
        }
        System.err.println(dump);
        System.err.flush();
        // The build shows a test process's own output only with -i: the crash directory's gathering prints this always.
        String directory = System.getProperty("toolkit.crash.directory");
        if (directory != null) write(Path.of(directory, "stopped-" + ProcessHandle.current().pid() + ".txt"), dump);
        if (keep != null) write(keep, dump);
        return dump.toString();
    }

    private static void write(Path file, CharSequence report) {
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, report);
        } catch (IOException | RuntimeException unwritten) {
            System.err.println("moonshine: the watchdog could not write its report to " + file + ": " + unwritten);
        }
    }
}
