package dev.halo3mc.story;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;

/** Who watches a scene together. It begins when everybody can see it, and is only cut short when everybody wants that. */
final class Audience {
    private final Set<UUID> here = new HashSet<>();
    private final Set<UUID> ready = new HashSet<>();
    private final Set<UUID> tired = new HashSet<>();
    private boolean going;

    void joins(UUID who) {
        here.add(who);
    }

    /** He has seen the end, or is not here any more; nobody waits for him then. */
    void leaves(UUID who) {
        here.remove(who);
        ready.remove(who);
        tired.remove(who);
    }

    void sees(UUID who) {
        if (here.contains(who)) {
            ready.add(who);
        }
    }

    void wantsOn(UUID who) {
        if (here.contains(who)) {
            tired.add(who);
        }
    }

    /** Somebody never got to see it; the others have waited long enough. */
    void beginAnyway() {
        going = true;
    }

    /** Whether it goes on by now. Once it does, it does. */
    boolean going() {
        going |= !here.isEmpty() && ready.containsAll(here);
        return going;
    }

    boolean skipped() {
        return !here.isEmpty() && tired.containsAll(here);
    }

    boolean over() {
        return here.isEmpty();
    }

    int votes() {
        return tired.size();
    }

    int size() {
        return here.size();
    }

    Set<UUID> all() {
        return Set.copyOf(here);
    }
}
