package dev.taczbcn;

import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.junit.Assert.*;

public class ModelIdleQueueTest {
    private static final long TIMEOUT = TimeUnit.SECONDS.toNanos(300);
    private static final long START = TimeUnit.SECONDS.toNanos(1);
    private final ModelIdleQueue<String> queue = new ModelIdleQueue<>();
    private final Map<String, Object> index = new LinkedHashMap<>();
    private static final class Display {
        long last = START;
        boolean busy;
    }
    private final ModelIdleQueue.Access<String> access = new ModelIdleQueue.Access<>() {
        public long lastUsed(Object display) { return ((Display) display).last; }
        public boolean ready(Object display) { return !((Display) display).busy; }
        public Object cold(String key, Object previous) {
            Display fresh = new Display();
            fresh.last = 0;
            if (key.equals("race")) ((Display) previous).last++;
            return fresh;
        }
    };

    @Test public void expiresOnceAfterFiveMinutesAndLeavesOldSnapshotsIntact() throws Exception {
        Display old = new Display();
        index.put("gun", old);
        assertEquals(0, queue.sweep(index, access, TIMEOUT, TIMEOUT, 4));
        assertEquals(1, queue.sweep(index, access, START + TIMEOUT, TIMEOUT, 4));
        assertNotSame(old, index.get("gun"));
        assertEquals(START, old.last);
        assertEquals(0, queue.sweep(index, access, START + 2 * TIMEOUT, TIMEOUT, 4));
    }

    @Test public void pendingWorkAccessAndReloadProtectCandidatesAcrossFrames() throws Exception {
        for (String id : new String[]{"old", "held", "other", "loading", "race", "removed"})
            index.put(id, new Display());
        long now = START + TIMEOUT;
        assertEquals(1, queue.sweep(index, access, now, TIMEOUT, 1));
        ((Display) index.get("held")).last = now;
        Display other = new Display();
        other.last = now;
        index.put("other", other);
        ((Display) index.get("loading")).busy = true;
        index.remove("removed");
        assertEquals(0, queue.sweep(index, access, now + 1, TIMEOUT, 6));
        assertSame(other, index.get("other"));
        assertFalse(index.containsKey("removed"));
        ((Display) index.get("loading")).busy = false;
        assertEquals(1, queue.sweep(index, access, now + START, TIMEOUT, 4));
    }

    @Test public void disablingAndRaisingTheTimeoutCancelPendingEvictions() throws Exception {
        index.put("one", new Display());
        index.put("two", new Display());
        long now = START + TIMEOUT;
        assertEquals(1, queue.sweep(index, access, now, TIMEOUT, 1));
        assertEquals(0, queue.sweep(index, access, now, 0, 1));
        assertEquals(0, queue.sweep(index, access, now, TIMEOUT * 2, 1));
        assertEquals(1, queue.sweep(index, access, now + TIMEOUT, TIMEOUT * 2, 1));
    }
}
