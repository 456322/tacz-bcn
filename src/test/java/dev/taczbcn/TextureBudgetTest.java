package dev.taczbcn;

import org.junit.Test;

import java.util.List;

import static org.junit.Assert.*;

public class TextureBudgetTest {
    private final TextureBudget<String> budget = new TextureBudget<>();

    @Test
    public void tracksReplacementsAndSizesBeyondTwoGiB() {
        budget.record("large", 3_221_225_472L, 10);
        budget.record("small", 128, 10);
        assertEquals(3_221_225_600L, budget.bytes());

        budget.record("large", 2_147_483_648L, 11);
        assertEquals(2_147_483_776L, budget.bytes());
        assertEquals(2, budget.size());
    }

    @Test
    public void evictsLeastRecentlyUsedEntriesAndTouchChangesOrder() {
        budget.record("first", 40, 1);
        budget.record("second", 30, 1);
        budget.record("third", 20, 1);
        budget.touch("first", 3);

        assertEquals(List.of("second"), budget.trim(70, 10, 8));
        assertEquals(60, budget.bytes());
        assertEquals(2, budget.size());
    }

    @Test
    public void protectsEntriesUsedThisFrameOrInThePriorTwoFrames() {
        budget.record("current", 10, 20);
        budget.record("one-frame-old", 10, 19);
        budget.record("two-frames-old", 10, 18);
        budget.record("cold", 10, 17);

        assertEquals(List.of("cold"), budget.trim(25, 20, 8));
        assertEquals(30, budget.bytes());
    }

    @Test
    public void boundsEvictionsAndKeepsAccountingForTheNextTrim() {
        for (int i = 0; i < 12; i++) budget.record("texture-" + i, 10, 0);

        assertEquals(List.of("texture-0", "texture-1", "texture-2"), budget.trim(20, 4, 3));
        assertEquals(90, budget.bytes());
        assertEquals(9, budget.size());
        assertEquals(7, budget.trim(20, 4, 20).size());
        assertEquals(20, budget.bytes());
    }

    @Test
    public void zeroLimitTracksWithoutTrimmingAndDisabledCallsAreNoOps() {
        budget.record("texture", 1024, 0);

        assertEquals(List.of(), budget.trim(0, 100, 10));
        assertEquals(List.of(), budget.trim(1, 100, 0));
        assertEquals(List.of(), budget.trim(2048, 100, 10));
        assertEquals(1024, budget.bytes());
        assertEquals(1, budget.size());
    }

    @Test
    public void missingTouchesAndRemovalsDoNothingAndClearResetsState() {
        budget.record("texture", 777, 4);
        budget.touch("missing", 5);
        budget.remove("missing");
        assertEquals(777, budget.bytes());
        assertEquals(1, budget.size());

        budget.remove("texture");
        budget.remove("texture");
        assertEquals(0, budget.bytes());
        assertEquals(0, budget.size());

        budget.record("again", 12, 7);
        budget.clear();
        assertEquals(0, budget.bytes());
        assertEquals(0, budget.size());
    }

    @Test
    public void rejectsInvalidSizesAndLimitsWithoutChangingState() {
        budget.record("texture", 8, 1);

        assertThrows(IllegalArgumentException.class, () -> budget.record("bad", -1, 2));
        assertThrows(IllegalArgumentException.class, () -> budget.trim(-1, 20, 1));
        assertEquals(8, budget.bytes());
        assertEquals(1, budget.size());
    }

    @Test
    public void evictionListIsImmutable() {
        budget.record("texture", 10, 0);
        List<String> evicted = budget.trim(1, 3, 1);

        assertEquals(List.of("texture"), evicted);
        assertThrows(UnsupportedOperationException.class, () -> evicted.add("other"));
    }
}
