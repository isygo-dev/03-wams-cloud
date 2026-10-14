package eu.isygoit.ratelimit;

import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.LongSupplier;

/**
 * In-memory fixed-window counter, keyed by an arbitrary string. Interim edge protection: state is per gateway
 * instance (no shared store), which is acceptable until application-level lockout exists.
 */
public class FixedWindowRateLimiter {

    private static final int PURGE_EVERY = 1024;

    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();
    private final AtomicInteger calls = new AtomicInteger();
    private final LongSupplier clockMillis;

    public FixedWindowRateLimiter(LongSupplier clockMillis) {
        this.clockMillis = clockMillis;
    }

    public Decision tryAcquire(String key, int limit, long windowMillis) {
        long now = clockMillis.getAsLong();
        Decision[] result = new Decision[1];
        windows.compute(key, (k, existing) -> {
            Window window = (existing == null || now >= existing.expiresAt) ? new Window(now + windowMillis) : existing;
            if (window.count < limit) {
                window.count++;
                result[0] = new Decision(true, 0, false);
            } else {
                long retryAfter = Math.max(1, (window.expiresAt - now + 999) / 1000);
                boolean firstBlock = !window.blockedReported;
                window.blockedReported = true;
                result[0] = new Decision(false, retryAfter, firstBlock);
            }
            return window;
        });
        if (calls.incrementAndGet() % PURGE_EVERY == 0) {
            windows.values().removeIf(w -> now >= w.expiresAt);
        }
        return result[0];
    }

    public int trackedKeys() {
        return windows.size();
    }

    /**
     * @param allowed           request may proceed
     * @param retryAfterSeconds seconds until the window resets (only meaningful when blocked)
     * @param firstBlock        true for the first blocked request in a window (use it to log once)
     */
    public record Decision(boolean allowed, long retryAfterSeconds, boolean firstBlock) {
    }

    private static final class Window {
        private final long expiresAt;
        private int count;
        private boolean blockedReported;

        private Window(long expiresAt) {
            this.expiresAt = expiresAt;
        }
    }
}
