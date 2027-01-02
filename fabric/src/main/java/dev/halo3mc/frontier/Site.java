package dev.halo3mc.frontier;

import dev.halo3mc.entity.HaloFactions.Team;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.UUIDUtil;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.IntArrayTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.phys.Vec3;

/** One place out in the world, and how it stands with it. */
public final class Site {
    private static final String[] NAMES = {"Kestrel", "Osprey", "Raven", "Heron", "Talon", "Viper", "Cobra", "Mako", "Orca", "Tango", "Sierra", "Zulu", "Foxtrot",
            "Delta", "Echo", "Kilo", "Lima", "Romeo", "Whiskey", "Bravo", "Alpha", "Condor", "Badger", "Jackrabbit", "Falcon", "Sparrow", "Crow", "Ibis", "Lynx",
            "Hawk", "Bishop", "Castle", "Anvil", "Hammer", "Lantern", "Compass", "Juniper", "Willow", "Cedar", "Boulder", "Mesa", "Ridge", "Hollow", "Harbor"};

    public final long key;
    public final Kind kind;
    public final String camp;
    public final int turn;
    public final BlockPos middle;
    private final int name;
    /** Whose it is; null for nobody's. */
    public Team holder;
    /** Whether what stands there has been set up, and those who hold it have come. */
    boolean built;
    boolean manned;
    /** Whether the story says what happens there just now, and not the war. */
    private boolean tells;
    /** Whether it is the first he ever comes to. */
    private boolean early;
    /** Whether it has been seen to that a skull lies about, if one belongs here. */
    boolean looked;
    /** Whether nobody has anything left to do there. */
    boolean done;
    /** How well a base of ours is kept, 0 to 3, and how often one may still call for something. */
    public int level;
    public int orders;
    /** Who of those with a name holds it, or -1, and which of its people he is. */
    int boss = -1;
    UUID bossId;
    /** What has been brought here in all, and what of it is not yet worth an order. */
    public int given;
    int bank;
    /** The day orders were last given out. */
    long day;
    /** When it can be attacked again, in ticks of the world. */
    long calm;
    final Set<UUID> foes = new HashSet<>();
    final Set<UUID> friends = new HashSet<>();
    /** Who has been there and has it on the map. */
    final Set<UUID> known = new HashSet<>();

    // Not kept.
    /** Whether the world grew with it, so that nobody has built there yet. */
    boolean grown;
    float taking;
    /** Whether what belongs into a base has been looked after since the world was opened. */
    boolean dressed;
    int near;
    Assault assault;
    /** How long somebody has not been where he should be, in looks. */
    final Map<UUID, Integer> missed = new HashMap<>();
    int relief;
    int tried;

    Site(Kind kind, String camp, int turn, BlockPos middle, int name) {
        this.kind = kind;
        this.camp = camp;
        this.turn = turn;
        this.middle = middle;
        this.name = name;
        key = ChunkPos.pack(middle.getX() >> 4, middle.getZ() >> 4);
        holder = kind.first;
    }

    public void tells(boolean now) {
        tells = now;
        boss = now ? -1 : boss;
    }

    public boolean tells() {
        return tells;
    }

    public void early(boolean now) {
        early = now;
    }

    public boolean early() {
        return early;
    }

    public boolean done() {
        return done;
    }

    /** Whether the Covenant is there and has not lost it yet. */
    public boolean held() {
        return holder == Team.COVENANT && manned && !done;
    }

    public String name() {
        String own = NAMES[Math.floorMod(name, NAMES.length)];
        return switch (kind) {
            case WRECK, HULK, DROP, NEST -> kind.title + " " + own;
            default -> (ours() ? "Outpost" : kind.title) + " " + own;
        };
    }

    public boolean ours() {
        return holder == Team.UNSC;
    }

    public Vec3 at() {
        return Vec3.atBottomCenterOf(middle);
    }

    public double far(Vec3 p) {
        return Math.hypot(p.x - middle.getX() - 0.5, p.z - middle.getZ() - 0.5);
    }

    public boolean fighting() {
        return assault != null;
    }

    CompoundTag write() {
        CompoundTag t = new CompoundTag();
        t.putString("kind", kind.id());
        t.putString("camp", camp);
        t.putInt("turn", turn);
        t.putInt("x", middle.getX());
        t.putInt("y", middle.getY());
        t.putInt("z", middle.getZ());
        t.putInt("name", name);
        t.putString("holder", holder == null ? "" : holder.name());
        t.putBoolean("built", built);
        t.putBoolean("manned", manned);
        t.putBoolean("done", done);
        t.putBoolean("tells", tells);
        t.putBoolean("early", early);
        t.putInt("level", level);
        t.putInt("orders", orders);
        t.putInt("boss", boss);
        t.putString("boss_id", bossId == null ? "" : bossId.toString());
        t.putInt("given", given);
        t.putInt("bank", bank);
        t.putLong("day", day);
        t.putLong("calm", calm);
        t.put("foes", ids(foes));
        t.put("friends", ids(friends));
        t.put("known", ids(known));
        return t;
    }

    static Site read(CompoundTag t) {
        Kind kind = Kind.of(t.getStringOr("kind", ""));
        if (kind == null) {
            return null;
        }
        Site s = new Site(kind, t.getStringOr("camp", kind.camps.getFirst()), t.getIntOr("turn", 0),
                new BlockPos(t.getIntOr("x", 0), t.getIntOr("y", 64), t.getIntOr("z", 0)), t.getIntOr("name", 0));
        String holder = t.getStringOr("holder", "");
        s.holder = null;
        for (Team team : Team.values()) {
            s.holder = team.name().equals(holder) ? team : s.holder;
        }
        s.built = t.getBooleanOr("built", false);
        s.manned = t.getBooleanOr("manned", false);
        s.done = t.getBooleanOr("done", false);
        s.tells = t.getBooleanOr("tells", false);
        s.early = t.getBooleanOr("early", false);
        s.level = t.getIntOr("level", 0);
        s.orders = t.getIntOr("orders", 0);
        s.boss = t.getIntOr("boss", -1);
        String id = t.getStringOr("boss_id", "");
        s.bossId = id.isEmpty() ? null : UUID.fromString(id);
        s.given = t.getIntOr("given", 0);
        s.bank = t.getIntOr("bank", 0);
        s.day = t.getLongOr("day", 0L);
        s.calm = t.getLongOr("calm", 0L);
        ids(t, "foes", s.foes);
        ids(t, "friends", s.friends);
        ids(t, "known", s.known);
        return s;
    }

    private static ListTag ids(Set<UUID> all) {
        ListTag out = new ListTag();
        all.forEach(id -> out.add(new IntArrayTag(UUIDUtil.uuidToIntArray(id))));
        return out;
    }

    private static void ids(CompoundTag from, String name, Set<UUID> to) {
        ListTag all = from.getListOrEmpty(name);
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i) instanceof IntArrayTag a && a.getAsIntArray().length == 4) {
                to.add(UUIDUtil.uuidFromIntArray(a.getAsIntArray()));
            }
        }
    }
}
