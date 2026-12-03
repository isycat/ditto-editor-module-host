package moonshine.testagent;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** macOS's peak physical footprint, as vmmap's summary writes it. */
class MemoryWatchTest {
    private static final long MB = 1024 * 1024;

    @Test
    void readsThePeakFootprintInEachUnit() {
        String summary = """
                Process:         java [4242]
                Physical footprint:         312.4M
                Physical footprint (peak):  1.5G
                Idle exit:                  untracked
                """;
        assertEquals((long) (1.5 * 1024 * MB), MemoryWatch.peakFootprint(summary));
        assertEquals((long) (350.5 * MB), MemoryWatch.peakFootprint("Physical footprint (peak):  350.5M\n"));
        assertEquals(900 * 1024, MemoryWatch.peakFootprint("Physical footprint (peak):  900K"));
    }

    @Test
    void readsNothingWhereTheSummaryHasNoPeak() {
        assertEquals(0, MemoryWatch.peakFootprint("Physical footprint:         312.4M\n"));
        assertEquals(0, MemoryWatch.peakFootprint(""));
    }
}
