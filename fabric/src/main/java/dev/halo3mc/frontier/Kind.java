package dev.halo3mc.frontier;

import dev.halo3mc.entity.HaloFactions.Team;
import java.util.List;
import java.util.Locale;
import net.minecraft.util.RandomSource;

/** What there is to find out in the world. */
public enum Kind {
    /** A Covenant watchtower with whatever they carried there. */
    LOOKOUT("Lookout", Team.COVENANT, true, 9, "tower_1", "tower_2", "tower_3", "tower_4", "tower_7", "tower_8", "tower_9", "tower_10", "tower_11"),
    CAMP("Camp", Team.COVENANT, true, 9, "camp_1", "camp_2", "camp_3", "camp_4", "camp_6"),
    /** One of their guns against ships: nothing of ours flies near it. */
    BATTERY("Battery", Team.COVENANT, true, 8, "gun_1"),
    /** A position of ours that somebody else holds now. */
    FIREBASE("Firebase", Team.COVENANT, true, 9, "nest_1", "nest_2"),
    /** A Pelican that came down, with those who lived through it, and those who look for them. */
    WRECK("Crash Site", Team.COVENANT, false, 14, "wreck_1", "wreck_2", "wreck_3", "wreck_4", "wreck_5"),
    /** One of theirs that came down. */
    HULK("Phantom Wreck", Team.COVENANT, false, 14, "phantom_1", "phantom_2"),
    /** Weapons dropped from orbit that nobody picked up. */
    DROP("Supply Drop", null, false, 9, "store_1"),
    /** Where the Flood has settled. It is burnt out, not taken. */
    NEST("Flood Nest", Team.FLOOD, false, 9, "flood_1", "flood_2", "flood_3");

    public final String title;
    /** Who is there first; null for nobody. */
    public final Team first;
    /** Whether it can be taken and kept. */
    public final boolean base;
    /** How uneven the ground may be before it is levelled for it, in blocks. */
    final int slope;
    final List<String> camps;

    Kind(String title, Team first, boolean base, int slope, String... camps) {
        this.title = title;
        this.first = first;
        this.base = base;
        this.slope = slope;
        this.camps = List.of(camps);
    }

    public String id() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static Kind of(String id) {
        for (Kind k : values()) {
            if (k.id().equals(id)) {
                return k;
            }
        }
        return null;
    }

    String camp(RandomSource random) {
        return camps.get(random.nextInt(camps.size()));
    }

    /** Whether something fell out of the sky here. */
    public boolean fell() {
        return this == WRECK || this == HULK || this == DROP;
    }
}
