package moonshine.testagent;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.MemoryType;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * Holds a test process to the memory the build reserved for it (the repository's test-memory.txt): the most it may hold
 * resident in all, its heap, classes, compiled code, threads and native libraries together
 * ({@code moonshine.test.residentLimitMB}). A process past it is stopped as the {@link Watchdog} stops one, saying what it
 * held, so an entry too small fails the build where it was measured rather than letting the machine's tests together
 * take more than the build counted and the kernel end one of them.
 *
 * As it ends, the process writes what it held at most ({@code moonshine.test.memoryReport}, a directory): resident, and its
 * heap in use and committed, which {@code scripts/test-memory.py} gathers for the table.
 *
 * The most a process held resident is, on Linux, /proc/self/status's VmHWM, read every second; on Windows its peak
 * working set, and on macOS its peak physical footprint, each read as it ends (the system keeps the peak), as those
 * systems tell them to another program alone (PowerShell's Get-Process, vmmap).
 */
final class MemoryWatch {
    private static final long MB = 1024 * 1024;
    private static final boolean LINUX = System.getProperty("os.name").equals("Linux");
    private static final boolean WINDOWS = System.getProperty("os.name").startsWith("Windows");

    private MemoryWatch() {
    }

    static void install() {
        String limit = System.getProperty("moonshine.test.residentLimitMB");
        String report = System.getProperty("moonshine.test.memoryReport");
        if (limit == null && report == null) return;
        long most = limit == null ? Long.MAX_VALUE : Long.parseLong(limit) * MB;
        if (LINUX) {
            Thread watch = new Thread(() -> {
                try {
                    while (true) {
                        long held = linuxPeak();
                        if (held > most) stop(held, limit);
                        Thread.sleep(1000);
                    }
                } catch (InterruptedException ending) {
                    // The process is ending.
                }
            }, "moonshine memory watch");
            watch.setDaemon(true);
            watch.start();
        }
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            long held = LINUX ? linuxPeak() : otherPeak();
            if (report != null) write(Path.of(report), held);
            if (held > most) stop(held, limit);
        }));
    }

    private static void write(Path directory, long held) {
        long used = 0;
        long committed = 0;
        for (var pool : ManagementFactory.getMemoryPoolMXBeans()) {
            if (pool.getType() != MemoryType.HEAP || pool.getPeakUsage() == null) continue;
            used += pool.getPeakUsage().getUsed();
            committed += pool.getPeakUsage().getCommitted();
        }
        String line = String.format(Locale.ROOT, "resident %d heapUsed %d heapCommitted %d%n", held / MB, used / MB, committed / MB);
        try {
            Files.createDirectories(directory);
            Files.writeString(directory.resolve("memory-" + ProcessHandle.current().pid() + ".txt"), line);
        } catch (IOException | RuntimeException unwritten) {
            System.err.println("moonshine: the memory watch could not write its report to " + directory + ": " + unwritten);
        }
    }

    /** Bytes the process held resident at most, from /proc/self/status (Linux), 0 where unread. */
    private static long linuxPeak() {
        try {
            for (String line : Files.readAllLines(Path.of("/proc/self/status"))) {
                if (line.startsWith("VmHWM:")) return Long.parseLong(line.substring(6).trim().split("\\s+")[0]) * 1024;
            }
        } catch (IOException | RuntimeException unread) {
            // Told nothing: held to nothing.
        }
        return 0;
    }

    /**
     * Bytes the process held at most, 0 where unread: on Windows its peak working set (PeakWorkingSetSize, as
     * PowerShell's Get-Process tells it), on macOS its peak physical footprint (as vmmap's summary tells it).
     */
    private static long otherPeak() {
        String pid = Long.toString(ProcessHandle.current().pid());
        String[] command = WINDOWS
                ? new String[]{"powershell.exe", "-NoProfile", "-NonInteractive", "-Command", "(Get-Process -Id " + pid + ").PeakWorkingSet64"}
                : new String[]{"vmmap", "-summary", pid};
        try {
            Process process = new ProcessBuilder(command).redirectErrorStream(true).start();
            String text = new String(process.getInputStream().readAllBytes());
            if (!process.waitFor(30, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return 0;
            }
            return WINDOWS ? Long.parseLong(text.trim()) : peakFootprint(text);
        } catch (IOException | RuntimeException unread) {
            return 0;
        } catch (InterruptedException ending) {
            Thread.currentThread().interrupt();
            return 0;
        }
    }

    /** Bytes in vmmap's summary's "Physical footprint (peak):" line, as "1.2G", "350.5M" or "900K"; 0 where none. */
    static long peakFootprint(String summary) {
        for (String line : summary.split("\\R")) {
            String trimmed = line.trim();
            if (!trimmed.startsWith("Physical footprint (peak):")) continue;
            String size = trimmed.substring("Physical footprint (peak):".length()).trim();
            if (size.isEmpty()) return 0;
            char unit = Character.toUpperCase(size.charAt(size.length() - 1));
            double number = Double.parseDouble(Character.isDigit(unit) ? size : size.substring(0, size.length() - 1));
            long scale = switch (unit) {
                case 'K' -> 1024L;
                case 'M' -> MB;
                case 'G' -> 1024 * MB;
                default -> 1L;
            };
            return (long) (number * scale);
        }
        return 0;
    }

    private static void stop(long held, String limit) {
        Watchdog.stop("held " + held / MB + " MB resident, past its entry of " + limit
                + " MB in test-memory.txt (measure it again: scripts/test-memory.py)");
    }
}
