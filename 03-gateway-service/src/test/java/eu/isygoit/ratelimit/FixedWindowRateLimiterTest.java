package eu.isygoit.ratelimit;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class FixedWindowRateLimiterTest {

    private final AtomicLong clock = new AtomicLong(0);
    private final FixedWindowRateLimiter limiter = new FixedWindowRateLimiter(clock::get);

    @Test
    void allowsUpToTheLimitThenBlocks() {
        for (int i = 0; i < 3; i++) {
            assertTrue(limiter.tryAcquire("k", 3, 60_000).allowed());
        }

        assertFalse(limiter.tryAcquire("k", 3, 60_000).allowed());
    }

    @Test
    void retryAfterIsTheRemainingWindowRoundedUp() {
        limiter.tryAcquire("k", 1, 60_000);
        clock.set(10_500);

        FixedWindowRateLimiter.Decision blocked = limiter.tryAcquire("k", 1, 60_000);

        assertFalse(blocked.allowed());
        assertEquals(50, blocked.retryAfterSeconds());
    }

    @Test
    void retryAfterIsAtLeastOneSecond() {
        limiter.tryAcquire("k", 1, 60_000);
        clock.set(59_999);

        assertEquals(1, limiter.tryAcquire("k", 1, 60_000).retryAfterSeconds());
    }

    @Test
    void firstBlockIsReportedOncePerWindow() {
        limiter.tryAcquire("k", 1, 60_000);

        assertTrue(limiter.tryAcquire("k", 1, 60_000).firstBlock());
        assertFalse(limiter.tryAcquire("k", 1, 60_000).firstBlock());
    }

    @Test
    void windowResetsAndKeysAreIndependent() {
        limiter.tryAcquire("a", 1, 1_000);
        assertFalse(limiter.tryAcquire("a", 1, 1_000).allowed());
        assertTrue(limiter.tryAcquire("b", 1, 1_000).allowed());

        clock.set(1_000);

        assertTrue(limiter.tryAcquire("a", 1, 1_000).allowed());
    }

    @Test
    void expiredEntriesArePurged() {
        for (int i = 0; i < 1023; i++) {
            limiter.tryAcquire("k" + i, 1, 1_000);
        }
        clock.set(5_000);

        limiter.tryAcquire("fresh", 1, 1_000); // 1024th call triggers the purge

        assertEquals(1, limiter.trackedKeys());
    }
}
