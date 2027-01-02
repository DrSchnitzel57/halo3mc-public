package dev.halo3mc.story;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.arena.HaloProp;
import dev.halo3mc.combat.HaloWeapons;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.frontier.Kind;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/**
 * What somebody left behind: six recorders of a pilot who walked across the ring before he came. They lie at wrecks, lost positions and supply pods, and tell
 * themselves in order, whichever he finds first. Whoever has heard them all meets her.
 */
public final class Recorders extends SavedData {
    public static final String USE = "recorder";
    private static final String HEARD = "halo3mc.heard";
    private static final String[] LOGS = {"log_1", "log_2", "log_3", "log_4", "log_5", "log_6"};
    private static final int ALL = LOGS.length;
    private static final String MODEL = "map:objects/gear/human/military/hu_mil_radio_small/hu_mil_radio_small";
    private static final List<Kind> WHERE = List.of(Kind.WRECK, Kind.FIREBASE, Kind.DROP, Kind.HULK, Kind.LOOKOUT);
    private static final String PILOT = "halo3mc.calloway", GRUNT = "halo3mc.pipyap";
    private static final Codec<Recorders> SAVED = RecordCodecBuilder.create(i -> i.group(Codec.INT.optionalFieldOf("heard", 0).forGetter(r -> r.heard),
            Codec.BOOL.optionalFieldOf("home", false).forGetter(r -> r.home), Codec.BOOL.optionalFieldOf("met", false).forGetter(r -> r.met)).apply(i, Recorders::new));
    private static final SavedDataType<Recorders> KIND = new SavedDataType<>(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "recorders"), () -> new Recorders(0, false, false), SAVED, null);

    private int heard;
    private boolean home, met;

    private Recorders(int heard, boolean home, boolean met) {
        this.heard = heard;
        this.home = home;
        this.met = met;
    }

    static Recorders of(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(KIND);
    }

    /** Lays one down at a place, if it is one of those and has none. @return whether that place needs no more looking at */
    public static boolean lay(ServerLevel level, Kind kind, Vec3 middle) {
        long seed = Mth.getSeed(BlockPos.containing(middle)) >> 11;
        if (!WHERE.contains(kind) || of(level.getServer()).heard >= ALL || kind == Kind.LOOKOUT && Math.floorMod(seed, 3) != 0) {
            return true;
        }
        // Some of these places have such a radio lying about anyway.
        List<HaloProp> there = level.getEntitiesOfClass(HaloProp.class, AABB.ofSize(middle, 50.0, 60.0, 50.0), p -> p.what().equals(MODEL));
        if (!there.isEmpty()) {
            HaloProp one = there.getFirst();
            if (one.use().isEmpty() && there.stream().noneMatch(p -> p.entityTags().contains(HEARD))) {
                one.use(USE);
            }
            return true;
        }
        for (int i = 0; i < 24; i++) {
            double a = (Math.floorMod(seed, 628L) / 100.0) + i * 2.399963, far = 6.0 + i * 0.35;
            int x = Mth.floor(middle.x + Math.cos(a) * far), z = Mth.floor(middle.z + Math.sin(a) * far);
            if (level.getChunkSource().getChunkNow(x >> 4, z >> 4) == null) {
                return false;
            }
            int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            BlockPos on = new BlockPos(x, y, z);
            if (Math.abs(y - middle.y) > 9.0 || !level.getBlockState(on.below()).getFluidState().isEmpty() || !level.getBlockState(on.below()).isFaceSturdy(level, on.below(), net.minecraft.core.Direction.UP)) {
                continue;
            }
            HaloProp prop = HaloProp.set(level, MODEL, Vec3.atBottomCenterOf(on), new Quaternionf().rotateY(i * 1.3f), -1);
            prop.use(USE);
            return true;
        }
        return true;
    }

    /** Somebody listens to one. */
    public static void take(ServerPlayer p, HaloProp prop) {
        Recorders r = of(p.level().getServer());
        prop.use("");
        prop.addTag(HEARD);
        if (r.heard >= ALL) {
            return;
        }
        r.heard++;
        r.setDirty();
        dev.halo3mc.frontier.FrontierNet.sound(p, "search");
        for (ServerPlayer near : p.level().players()) {
            if (near.distanceTo(p) < 24.0f) {
                dev.halo3mc.frontier.FrontierNet.happens(near, "recorder_" + r.heard, null);
                Story.show(near, LOGS[r.heard - 1], 0);
            }
        }
    }

    /** At a base of ours, once all of them have been heard: she made it, and so did he. */
    public static void home(ServerLevel level, Vec3 middle, List<ServerPlayer> all) {
        Recorders r = of(level.getServer());
        if (r.heard < ALL || r.met) {
            return;
        }
        ServerPlayer near = all.stream().filter(p -> p.level() == level).min(java.util.Comparator.comparingDouble(p -> p.position().distanceToSqr(middle))).orElse(null);
        if (near == null || near.position().distanceTo(middle) > 90.0) {
            return;
        }
        HaloMobEntity pilot = one(level, middle, PILOT), grunt = one(level, middle, GRUNT);
        if (pilot == null && grunt == null) {
            if (r.home || near.position().distanceTo(middle) < 34.0) {
                return; // nobody sees them come out of nowhere
            }
            Vec3 at = free(level, middle, 7.0);
            Vec3 by = at == null ? null : free(level, at, 1.8);
            if (by == null) {
                return;
            }
            pilot = HaloWeapons.spawnFaction(level, "marine", at);
            grunt = HaloWeapons.spawnFaction(level, "grunt", by);
            if (pilot == null || grunt == null) {
                return;
            }
            pilot.guise("film:objects/characters/marine/marine_female/marine_female@fem2");
            pilot.wield("magnum");
            pilot.setCustomName(Component.literal("WO Calloway"));
            pilot.addTag(PILOT);
            grunt.befriend();
            grunt.setCustomName(Component.literal("Pipyap"));
            grunt.addTag(GRUNT);
            for (HaloMobEntity m : List.of(pilot, grunt)) {
                m.setCustomNameVisible(false);
                m.setPermanentlyInvulnerable(true);
                m.hold(m.position());
            }
            r.home = true;
            r.setDirty();
        } else if (pilot != null && grunt != null) {
            for (ServerPlayer p : all) {
                if (p.distanceTo(pilot) < 7.0f && pilot.hasLineOfSight(p)) {
                    r.met = true;
                    r.setDirty();
                    Story.show(p, "log_home", 0);
                    return;
                }
            }
        }
    }

    private static HaloMobEntity one(ServerLevel level, Vec3 middle, String tag) {
        return level.getEntitiesOfClass(HaloMobEntity.class, AABB.ofSize(middle, 80.0, 60.0, 80.0), m -> m.isAlive() && m.entityTags().contains(tag)).stream().findFirst().orElse(null);
    }

    private static Vec3 free(ServerLevel level, Vec3 about, double far) {
        for (int i = 0; i < 16; i++) {
            double a = i * 2.399963;
            int x = Mth.floor(about.x + Math.cos(a) * far), z = Mth.floor(about.z + Math.sin(a) * far), y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z);
            if (Math.abs(y - about.y) < 4.0 && level.noCollision(new AABB(x + 0.1, y + 0.05, z + 0.1, x + 0.9, y + 2.2, z + 0.9))) {
                return new Vec3(x + 0.5, y, z + 0.5);
            }
        }
        return null;
    }
}
