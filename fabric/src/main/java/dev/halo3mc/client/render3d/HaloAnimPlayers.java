package dev.halo3mc.client.render3d;

import dev.halo3mc.client.couch.Seats;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Bounded, level-aware lifecycle for the per-entity {@link Halo3AnimPlayer} instances a renderer
 * keeps between frames.
 *
 * <p>A renderer used to hold a plain {@code Map<Integer, Halo3AnimPlayer>} that only ever grew:
 * every combatant that was ever rendered kept its animation graph (bank reference, bind buffers,
 * per-node scratch) until the renderer itself was replaced. A long firefight with respawning
 * units retained hundreds of dead graphs, and a world change kept graphs whose bank belonged to
 * the previous resource state. This class owns the two rules the renderers were missing:</p>
 *
 * <ul>
 *   <li><b>Stale eviction.</b> An entry not rendered for {@code staleTicks} game ticks belongs
 *       to an entity that is dead, out of the tracking range or otherwise gone, and is dropped.
 *       The sweep runs every {@link #SWEEP_INTERVAL_TICKS} ticks, so the steady-state cost is
 *       one pass over a small map, not a per-frame allocation.</li>
 *   <li><b>Level change.</b> When the client leaves one level for another (or to title), every
 *     graph is dropped at once: entity ids restart, banks may reload, and a graph for the old
 *       world can never be correct for the new one.</li>
 * </ul>
 *
 * <p>Pure over the tick clock and the level identity, so both rules are unit-testable without
 * a Minecraft client. Generic over the retained graph type for the same reason.</p>
 */
public final class HaloAnimPlayers<T> {
    /** Game ticks an entry may go unrendered before it is considered gone (~10 s). */
    public static final int DEFAULT_STALE_TICKS = 200;
    /** How often the stale sweep runs (ticks). */
    public static final int SWEEP_INTERVAL_TICKS = 40;
    /** Hard ceiling on retained graphs, so even a pathological tick stream cannot grow forever. */
    public static final int MAX_RETAINED = 512;

    private static final class Entry<T> {
        final T player;
        long lastSeenFrame;

        Entry(T player, long frame) {
            this.player = player;
            this.lastSeenFrame = frame;
        }
    }

    /** What one pair of eyes has seen: everybody on a couch has a level, and with it every creature, for himself. */
    private static final class Eyes<T> {
        private final LinkedHashMap<Integer, Entry<T>> entries = new LinkedHashMap<>(16, 0.75f, true);
        private long lastSweep = Long.MIN_VALUE;
        private Object levelKey;
    }

    private final Map<Integer, Eyes<T>> all = new HashMap<>();
    private Eyes<T> eyes = new Eyes<>();
    private final int staleFrames;

    public HaloAnimPlayers() {
        this(DEFAULT_STALE_TICKS);
    }

    public HaloAnimPlayers(int staleTicks) {
        this.staleFrames = Math.max(1, staleTicks);
        all.put(0, eyes);
    }

    /**
     * The graph for one entity, created through {@code factory} on first use. Touching an entry
     * refreshes its staleness clock; every {@link #SWEEP_INTERVAL_TICKS} ticks the stale ones
     * are evicted first, so a creation cannot push the map past its bound.
     */
    public T acquire(int entityId, long tick, Supplier<T> factory) {
        // A stable visible set may have no misses at all after a crowd leaves.
        if (eyes.lastSweep == Long.MIN_VALUE || tick < eyes.lastSweep || tick - eyes.lastSweep >= SWEEP_INTERVAL_TICKS) {
            sweep(tick);
        }
        Entry<T> entry = eyes.entries.get(entityId);
        if (entry == null || tick - entry.lastSeenFrame > staleFrames) {
            if (entry == null && eyes.entries.size() >= MAX_RETAINED) {
                if (eyes.lastSweep != tick) sweep(tick);
                // A burst of fresh ids has no stale entries. Evict the least
                // recently drawn graph rather than growing past the ceiling.
                if (eyes.entries.size() >= MAX_RETAINED) eyes.entries.pollFirstEntry();
            }
            entry = new Entry<>(factory.get(), tick);
            eyes.entries.put(entityId, entry);
        } else {
            entry.lastSeenFrame = tick;
        }
        return entry.player;
    }

    /** Drop one entity's graph immediately (death, removal). */
    public void release(int entityId) {
        eyes.entries.remove(entityId);
    }

    /** Evict every graph not touched within the staleness window. Returns how many went. */
    public int sweep(long tick) {
        eyes.lastSweep = tick;
        int dropped = 0;
        for (Iterator<Map.Entry<Integer, Entry<T>>> it = eyes.entries.entrySet().iterator();
             it.hasNext(); ) {
            Map.Entry<Integer, Entry<T>> e = it.next();
            if (tick - e.getValue().lastSeenFrame > staleFrames) {
                it.remove();
                dropped++;
            }
        }
        return dropped;
    }

    /**
     * Bind the map to the client's current level. A different (or null) level drops everything:
     * entity ids restart between levels and a graph built against the old resource state is never
     * valid for the new one.
     *
     * @return true when the level changed and the graphs were dropped
     */
    public boolean bindLevel(Object newLevelKey) {
        boolean changed = bindLevel(Seats.turn(), newLevelKey);
        if (all.size() > 1 && !Seats.several()) {
            all.values().removeIf(e -> e != eyes); // whoever has left must not keep his level in memory
        }
        return changed;
    }

    /** The same for one of several on a couch: what follows is about what he sees, until the next one looks. */
    boolean bindLevel(int who, Object newLevelKey) {
        eyes = all.computeIfAbsent(who, k -> new Eyes<>());
        Object previous = eyes.levelKey;
        eyes.levelKey = newLevelKey;
        boolean changed = previous != newLevelKey;
        if (changed) {
            clear();
        }
        return changed;
    }

    public int size() {
        return eyes.entries.size();
    }

    public void clear() {
        eyes.entries.clear();
        eyes.lastSweep = Long.MIN_VALUE;
    }
}
