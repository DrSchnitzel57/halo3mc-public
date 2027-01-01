package dev.halo3mc.story;

import dev.halo3mc.combat.HaloWeapons;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.mark.Marks;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/**
 * One mission of the campaign: goals in the ordinary world, one after the other. What counts is kept with the world, so that somebody can leave at any
 * moment, die, or close the game, and finds the goal he was at; everything else is made again from that.
 */
abstract class Chapter {
    /** What everybody wears whom the story knows by name. */
    static final String NAMED = "halo3mc.saga.";
    private static final int SECOND = 20;

    final ServerLevel level;
    final Saga saga;
    final CompoundTag kept;
    /** Ticks since it has been at this goal, or since the world was opened. */
    int since;
    /** Who is awake in the world, and nearest to the place it is about first. */
    List<ServerPlayer> all = List.of();

    private final List<String> waiting = new ArrayList<>();
    private long until;
    private final List<Marks.Mark> marks = new ArrayList<>();
    private String goal = "";

    Chapter(ServerLevel level, Saga saga, CompoundTag kept) {
        this.level = level;
        this.saga = saga;
        this.kept = kept;
    }

    /** The step of the old campaign this is instead of. */
    abstract String id();

    abstract String title();

    /** Once a tick. @return false when it is over */
    abstract boolean goesOn();

    /** Where whoever dies wakes up, if that is nearer than his bed and his base; or null. */
    Vec3 wakes() {
        return null;
    }

    /** Somebody puts a hand on something that belongs to it. */
    void uses(ServerPlayer p, dev.halo3mc.arena.HaloProp what) {
    }

    /** Whether there is a fight on, which nobody sleeps through. */
    boolean fights() {
        return false;
    }

    /** The world is closed, or it is over. */
    void ends() {
    }

    // ------------------------------------------------------------------ what is kept

    int step() {
        return kept.getIntOr("step", 0);
    }

    void step(int next) {
        kept.putInt("step", next);
        since = 0;
        saga.setDirty();
    }

    /** Forgets what was said and done, but not where it is or who is in it. */
    void again() {
        for (String key : List.copyOf(kept.keySet())) {
            if (!key.matches("(is|lost)_.*|.*_[xyz]")) {
                kept.remove(key);
            }
        }
        waiting.clear();
        until = 0L;
        saga.setDirty();
    }

    Vec3 place(String name) {
        return kept.contains(name + "_x") ? new Vec3(kept.getDoubleOr(name + "_x", 0.0), kept.getDoubleOr(name + "_y", 0.0), kept.getDoubleOr(name + "_z", 0.0)) : null;
    }

    void place(String name, Vec3 at) {
        kept.putDouble(name + "_x", at.x);
        kept.putDouble(name + "_y", at.y);
        kept.putDouble(name + "_z", at.z);
        saga.setDirty();
    }

    boolean said(String scene) {
        return kept.getBooleanOr("said_" + scene, false);
    }

    // ------------------------------------------------------------------ what one sees and hears

    final boolean tick(List<ServerPlayer> awake) {
        all = awake;
        since++;
        marks.clear();
        talk();
        boolean on = goesOn();
        for (ServerPlayer p : level.getServer().getPlayerList().getPlayers()) {
            if (Cutscene.watching(p) || p.level() != level) {
                continue;
            }
            marks.forEach(m -> Marks.show(p, m));
            Saga.aim(p, goal);
        }
        return on;
    }

    /** What is to be done now. */
    void goal(String text) {
        goal = text;
    }

    String goal() {
        return goal;
    }

    /** Where the story goes on. */
    void mark(Vec3 at, String word) {
        marks.add(Marks.Mark.at("campaign", at, Marks.Icon.GEM, Marks.Tone.STORY, word));
    }

    void mark(Entity on, float up, String word) {
        marks.add(Marks.Mark.on("campaign", on, "", up, Marks.Icon.GEM, Marks.Tone.STORY, word));
    }

    void also(Marks.Mark mark) {
        marks.add(mark);
    }

    private void talk() {
        long now = level.getServer().getTickCount();
        if (waiting.isEmpty() || now < until || all.isEmpty()) {
            return;
        }
        String scene = waiting.removeFirst();
        Script.Scene s = Script.scene(scene);
        if (s == null) {
            return;
        }
        kept.putBoolean("said_" + scene, true);
        saga.setDirty();
        int talk = s.talks().size() > 1 ? level.getRandom().nextInt(s.talks().size()) : 0;
        until = now + s.ticks(talk) + 14;
        for (ServerPlayer p : all) {
            Story.show(p, scene, talk, this::who);
        }
    }

    /** Has them say something, once, as soon as what is being said is over. @return whether it has been said, to the end */
    boolean says(String scene) {
        if (!said(scene)) {
            if (!waiting.contains(scene) && Script.scene(scene) != null) {
                waiting.add(scene);
            }
            return Script.scene(scene) == null;
        }
        return quiet() || level.getServer().getTickCount() >= until;
    }

    /** The same, before anything else that waits. */
    void shouts(String scene) {
        if (!said(scene) && Script.scene(scene) != null) {
            waiting.remove(scene);
            waiting.addFirst(scene);
            until = Math.min(until, level.getServer().getTickCount() + 10);
        }
    }

    boolean quiet() {
        return waiting.isEmpty() && level.getServer().getTickCount() >= until;
    }

    /** Who of those who are here says a line. */
    private int who(Script.Line line) {
        Entity e = person(line.who());
        return e == null || all.isEmpty() || e.distanceTo(all.getFirst()) > 48.0 ? Talk.NOBODY : e.getId();
    }

    // ------------------------------------------------------------------ people with a name

    /** One of them, if he is here. */
    HaloMobEntity person(String who) {
        String id = kept.getStringOr("is_" + who, "");
        return !id.isEmpty() && level.getEntity(UUID.fromString(id)) instanceof HaloMobEntity m && m.isAlive() ? m : null;
    }

    /**
     * Sees to it that one of them is here.
     *
     * @param where where he comes from when he is not, or null for not now
     */
    HaloMobEntity person(String who, String kind, String gun, String name, Supplier<Vec3> where) {
        HaloMobEntity there = person(who);
        int missed = there != null ? 0 : kept.getIntOr("lost_" + who, 0) + 1;
        kept.putInt("lost_" + who, missed);
        if (there != null || missed < (kept.contains("is_" + who) ? 3 * SECOND : 1) || missed % 10 != 1) {
            return there;
        }
        Vec3 at = where.get();
        HaloMobEntity m = at == null ? null : HaloWeapons.spawnFaction(level, kind, at);
        if (m == null) {
            return null;
        }
        m.wield(gun);
        m.setCustomName(Component.literal(name));
        m.setCustomNameVisible(false);
        m.addTag(NAMED + who);
        m.setPersistenceRequired();
        kept.putString("is_" + who, m.getStringUUID());
        kept.putInt("lost_" + who, 0);
        saga.setDirty();
        return m;
    }

    /** Whether one of them, who has just been loaded, is not the one that counts any more. */
    boolean stray(Entity e) {
        for (String tag : e.entityTags()) {
            if (tag.startsWith(NAMED)) {
                String id = kept.getStringOr("is_" + tag.substring(NAMED.length()), "");
                return !id.isEmpty() && !id.equals(e.getStringUUID());
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ the hour and the ground

    /** Has it be some time of the day for a scene, when it is not about that already; the clock only ever goes on. */
    void hour(long from, long to, long then) {
        var server = level.getServer();
        var clock = server.registryAccess().lookupOrThrow(net.minecraft.core.registries.Registries.WORLD_CLOCK).getOrThrow(net.minecraft.world.clock.WorldClocks.OVERWORLD);
        long now = server.clockManager().getInstance(clock).totalTicks(), hour = Math.floorMod(now, 24000L);
        if (hour < from || hour > to) {
            server.clockManager().setTotalTicks(clock, now - hour + (hour > then ? 24000L : 0L) + then);
        }
    }

    /** On the ground there, or null when nobody can know. */
    Vec3 ground(double x, double z) {
        int bx = (int) Math.floor(x), bz = (int) Math.floor(z);
        return level.getChunkSource().getChunkNow(bx >> 4, bz >> 4) == null ? null : new Vec3(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, bx, bz), z);
    }

    /** Somewhere behind somebody, where he does not see who comes. */
    Vec3 behind(ServerPlayer p, double far) {
        double a = Math.toRadians(p.getYRot() + 180.0 + (level.getRandom().nextDouble() - 0.5) * 70.0);
        return ground(p.getX() - Math.sin(a) * far, p.getZ() + Math.cos(a) * far);
    }

    /** Who is nearest to a place, or null when nobody is that near. */
    ServerPlayer near(Vec3 at, double reach) {
        ServerPlayer best = null;
        double far = reach;
        for (ServerPlayer p : all) {
            double d = Math.hypot(p.getX() - at.x, p.getZ() - at.z);
            if (d < far) {
                far = d;
                best = p;
            }
        }
        return best;
    }

}
