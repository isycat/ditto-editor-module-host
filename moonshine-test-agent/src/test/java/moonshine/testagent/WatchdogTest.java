package moonshine.testagent;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** A stopped test process's report outlives the build's log and its crash directory. */
class WatchdogTest {
    @Test
    void theReportIsKeptInAFileOfItsOwnBesideTheCrashDirectories(@TempDir Path crashes, @TempDir Path stopped) throws IOException {
        System.setProperty("toolkit.crash.directory", crashes.toString());
        System.setProperty("moonshine.stopped.directory", stopped.resolve("stopped-tests").toString());
        try {
            String report = Watchdog.report("ran past its limit of 10 minutes");
            List<Path> kept;
            try (Stream<Path> files = Files.list(stopped.resolve("stopped-tests"))) { kept = files.toList(); }
            assertEquals(1, kept.size());
            String name = kept.get(0).getFileName().toString();
            assertTrue(name.startsWith(Path.of(System.getProperty("user.dir")).getFileName() + "-"), name);
            assertTrue(name.endsWith("-" + ProcessHandle.current().pid() + ".txt"), name);
            assertEquals(report, Files.readString(kept.get(0)));
            assertTrue(report.contains("This report is kept in " + kept.get(0)), report);
            assertTrue(report.contains("moonshine.testagent.WatchdogTest.theReportIsKeptInAFileOfItsOwnBesideTheCrashDirectories"), report);
            assertEquals(report, Files.readString(crashes.resolve("stopped-" + ProcessHandle.current().pid() + ".txt")));
        } finally {
            System.clearProperty("toolkit.crash.directory");
            System.clearProperty("moonshine.stopped.directory");
        }
    }
}
