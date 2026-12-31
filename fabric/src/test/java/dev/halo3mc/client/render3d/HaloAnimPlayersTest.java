package dev.halo3mc.client.render3d;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNotSame;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The bounded lifecycle the renderers used to lack: graphs of entities that stopped being
 * rendered must be evicted, and a level change must drop every graph at once (entity ids
 * restart, banks may reload).
 */
class HaloAnimPlayersTest {

    @Test
    void acquireReturnsTheSameGraphForTheSameEntity() {
        HaloAnimPlayers<Object> players = new HaloAnimPlayers<>(10);
        Object first = players.acquire(7, 0, Object::new);
        Object second = players.acquire(7, 1, Object::new);
        assertSame(first, second);
        assertEquals(1, players.size());
    }

    @Test
    void staleEntriesAreEvictedAndFreshOnesSurvive() {
        HaloAnimPlayers<Object> players = new HaloAnimPlayers<>(10);
        players.acquire(1, 0, Object::new);
        players.acquire(2, 9, Object::new);
        // Frame 20: entity 1 is 20 frames stale (> 10), entity 2 is 11 stale (also > 10).
        assertEquals(2, players.sweep(20));
        assertEquals(0, players.size());
        players.acquire(3, 30, Object::new);
        players.acquire(3, 35, Object::new); // refresh
        assertEquals(0, players.sweep(39)); // 39 - 35 = 4 <= 10
        assertEquals(1, players.size());
    }

    @Test
    void levelChangeDropsEverythingAndIsIdempotent() {
        HaloAnimPlayers<Object> players = new HaloAnimPlayers<>(1000);
        Object levelA = new Object();
        assertTrue(players.bindLevel(levelA)); // null -> a level is a change (drops nothing yet)
        players.acquire(1, 0, Object::new);
        players.acquire(2, 0, Object::new);
        assertEquals(2, players.size());
        assertFalse(players.bindLevel(levelA)); // same level: nothing dropped
        assertEquals(2, players.size());
        assertTrue(players.bindLevel(new Object())); // new level: everything goes
        assertEquals(0, players.size());
        assertTrue(players.bindLevel(null)); // leaving the world
        players.acquire(1, 5, Object::new);
        assertFalse(players.bindLevel(null)); // null -> null is not a change
        assertEquals(1, players.size());
    }

    @Test
    void releaseDropsOneEntityImmediately() {
        HaloAnimPlayers<Object> players = new HaloAnimPlayers<>(1000);
        players.acquire(1, 0, Object::new);
        players.acquire(2, 0, Object::new);
        players.release(1);
        assertEquals(1, players.size());
    }

    @Test
    void creationSweepsWhenTheRetentionCeilingIsReached() {
        HaloAnimPlayers<Object> players = new HaloAnimPlayers<>(1);
        // Fill past the ceiling with entries that are already stale at the next frame.
        for (int i = 0; i < HaloAnimPlayers.MAX_RETAINED; i++) {
            players.acquire(i, 0, Object::new);
        }
        assertEquals(HaloAnimPlayers.MAX_RETAINED, players.size());
        players.acquire(1000, HaloAnimPlayers.MAX_RETAINED + 1L, Object::new);
        // The ceiling forces a sweep first: every old entry is stale (window 1), so only the
        // new one remains.
        assertEquals(1, players.size());
    }

    @Test
    void freshCrowdEvictsLeastRecentlyDrawnAndHitsStillSweep() {
        var players = new HaloAnimPlayers<Object>(100);
        Object hot = players.acquire(0, 1, Object::new);
        Object cold = players.acquire(1, 1, Object::new);
        for (int i = 2; i < HaloAnimPlayers.MAX_RETAINED; i++) players.acquire(i, 1, Object::new);
        assertSame(hot, players.acquire(0, 1, Object::new));
        players.acquire(1000, 1, Object::new);
        assertEquals(HaloAnimPlayers.MAX_RETAINED, players.size());
        assertNotSame(cold, players.acquire(1, 1, Object::new));
        assertSame(hot, players.acquire(0, 72, Object::new));
        assertSame(hot, players.acquire(0, 113, Object::new));
        assertEquals(1, players.size(), "no new entity needed to retire the crowd");
    }

    @Test
    void factoryRunsOnlyOnMiss() {
        HaloAnimPlayers<Object> players = new HaloAnimPlayers<>(1000);
        AtomicInteger created = new AtomicInteger();
        Object first = players.acquire(5, 0, () -> {
            created.incrementAndGet();
            return new Object();
        });
        Object again = players.acquire(5, 1, () -> {
            created.incrementAndGet();
            return new Object();
        });
        assertSame(first, again);
        assertEquals(1, created.get());
        assertNotNull(players.acquire(6, 1, () -> {
            created.incrementAndGet();
            return new Object();
        }));
        assertEquals(2, created.get());
        // A released entity gets a fresh graph, not the old one.
        players.release(6);
        Object fresh = players.acquire(6, 2, Object::new);
        assertNotSame(first, fresh);
    }

    /** Two on a couch look in turn, each at a level of his own: neither may make the other's creatures start again. */
    @Test
    void twoPairsOfEyesDoNotDisturbEachOther() {
        HaloAnimPlayers<Object> players = new HaloAnimPlayers<>();
        Object mine = new Object(), yours = new Object();
        players.bindLevel(0, mine);
        Object first = players.acquire(7, 0L, Object::new);
        players.bindLevel(1, yours);
        Object second = players.acquire(7, 0L, Object::new);
        org.junit.jupiter.api.Assertions.assertNotSame(first, second);
        for (long tick = 1; tick < 100; tick++) {
            players.bindLevel(0, mine);
            org.junit.jupiter.api.Assertions.assertSame(first, players.acquire(7, tick, Object::new));
            players.bindLevel(1, yours);
            org.junit.jupiter.api.Assertions.assertSame(second, players.acquire(7, tick, Object::new));
        }
        players.bindLevel(1, new Object());
        org.junit.jupiter.api.Assertions.assertNotSame(second, players.acquire(7, 100L, Object::new));
        players.bindLevel(0, mine);
        org.junit.jupiter.api.Assertions.assertSame(first, players.acquire(7, 100L, Object::new));
    }
}
