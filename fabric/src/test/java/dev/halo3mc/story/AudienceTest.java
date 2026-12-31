package dev.halo3mc.story;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class AudienceTest {
    private final UUID chief = new UUID(0, 1), friend = new UUID(0, 2);

    private Audience two() {
        Audience a = new Audience();
        a.joins(chief);
        a.joins(friend);
        return a;
    }

    @Test
    void itBeginsForBothAtOnce() {
        Audience a = two();
        a.sees(chief);
        assertFalse(a.going());
        a.sees(friend);
        assertTrue(a.going());
    }

    @Test
    void whoeverLeavesIsNotWaitedFor() {
        Audience a = two();
        a.sees(chief);
        a.wantsOn(chief);
        assertFalse(a.skipped());
        a.leaves(friend);
        assertTrue(a.going());
        assertTrue(a.skipped());
        a.leaves(chief);
        assertTrue(a.over());
        assertFalse(a.skipped());
        assertTrue(a.going(), "what has begun goes on");
    }

    @Test
    void oneAloneCannotEndItForTheOther() {
        Audience a = two();
        a.wantsOn(friend);
        a.wantsOn(friend);
        assertEquals(1, a.votes());
        assertFalse(a.skipped());
        a.wantsOn(new UUID(0, 9));
        assertFalse(a.skipped(), "nobody else has a say");
        a.wantsOn(chief);
        assertTrue(a.skipped());
    }

    @Test
    void nobodyWaitsForEver() {
        Audience a = two();
        a.beginAnyway();
        assertTrue(a.going());
    }
}
