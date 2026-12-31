package dev.halo3mc.scarab;

import dev.halo3mc.HaloSettings;
import dev.halo3mc.combat.HaloWeapons;
import dev.halo3mc.entity.HaloEntities;
import dev.halo3mc.HaloDifficulty;
import dev.halo3mc.dropship.Dropships;
import dev.halo3mc.entity.HaloArsenal;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import dev.halo3mc.physics.hull.HullWorld;
import dev.halo3mc.physics.hull.Hulls;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.phys.Vec3;

/** Calling Scarabs down and keeping track of the ones there are. */
public final class Scarabs {
    /** Ticks from being called until it hits the ground, and until it has got to its feet. */
    public static final int FALL_TICKS = 54, ARRIVAL_TICKS = 252;
    private static final Map<ServerLevel, List<HaloScarab>> LIVE = new WeakHashMap<>();

    private Scarabs() {
    }

    /** Every Scarab in a level, wrecks included. */
    public static List<HaloScarab> in(ServerLevel level) {
        List<HaloScarab> list = LIVE.get(level);
        return list == null ? List.of() : List.copyOf(list);
    }

    static void keep(HaloScarab scarab) {
        List<HaloScarab> list = LIVE.computeIfAbsent((ServerLevel) scarab.level(), l -> new ArrayList<>());
        if (!list.contains(scarab)) {
            list.add(scarab);
        }
    }

    static void forget(HaloScarab scarab) {
        if (scarab.level() instanceof ServerLevel level && LIVE.containsKey(level)) {
            LIVE.get(level).remove(scarab);
        }
    }

    /** One that still fights. */
    public static HaloScarab standing(ServerLevel level) {
        for (HaloScarab scarab : in(level)) {
            if (scarab.stage() != HaloScarab.Stage.WRECK) {
                return scarab;
            }
        }
        return null;
    }

    /** Whether the player's own files have what a Scarab needs. */
    public static String missing() {
        return ScarabRig.get() == null || !Hulls.hasHull("scarab") ? "The converted Halo files do not include the Scarab." : "";
    }

    /** Calls one down from orbit, with a crew. @return why not, or an empty text */
    public static String drop(ServerLevel level, Vec3 at, float yaw) {
        return drop(level, at, yaw, false);
    }

    /**
     * Calls one down from orbit.
     *
     * @param own whether nobody is aboard, so that whoever wants it can drive it
     * @return why not, or an empty text
     */
    public static String drop(ServerLevel level, Vec3 at, float yaw, boolean own) {
        var match = dev.halo3mc.match.Matches.of(level);
        return match != null && !match.setup.along() ? "Scarabs do not come to matches." : call(level, at, yaw, own);
    }

    /** One with its crew, for whoever asks for it by command: that is never refused, not in a match either. */
    public static String call(ServerLevel level, Vec3 at, float yaw) {
        return call(level, at, yaw, false);
    }

    private static String call(ServerLevel level, Vec3 at, float yaw, boolean own) {
        String missing = missing();
        if (!missing.isEmpty()) {
            return missing;
        }
        double ground = ScarabGround.height(level, at.x, at.z);
        if (Double.isNaN(ground)) {
            return "That place is not loaded.";
        }
        if (!level.getWorldBorder().isWithinBounds(at.x, at.z)) {
            return "That is outside the world border.";
        }
        HaloScarab scarab = HaloEntities.SCARAB.create(level, EntitySpawnReason.COMMAND);
        if (scarab == null) {
            return "The Scarab could not be made.";
        }
        if (own) {
            scarab.take(null);
        }
        scarab.arrive(new Vec3(at.x, level(level, at.x, at.z, ground), at.z), yaw);
        level.addFreshEntity(scarab);
        keep(scarab);
        return "";
    }

    /** The height it settles at: most of the ground under it, not the one block it was called to. */
    private static double level(ServerLevel level, double x, double z, double otherwise) {
        List<Double> heights = new ArrayList<>();
        for (int dx = -16; dx <= 16; dx += 8) {
            for (int dz = -16; dz <= 16; dz += 8) {
                double h = ScarabGround.height(level, x + dx, z + dz);
                if (!Double.isNaN(h)) {
                    heights.add(h);
                }
            }
        }
        heights.sort(null);
        return heights.isEmpty() ? otherwise : heights.get(heights.size() / 2);
    }

    /** Puts one on its feet here, without the fall. */
    public static HaloScarab stand(ServerLevel level, double x, double z, float yaw) {
        if (!missing().isEmpty()) {
            return null;
        }
        HaloScarab scarab = HaloEntities.SCARAB.create(level, EntitySpawnReason.COMMAND);
        if (scarab != null) {
            scarab.setPos(x, ScarabGround.height(level, x, z), z);
            scarab.stand(x, z, yaw);
            level.addFreshEntity(scarab);
            keep(scarab);
        }
        return scarab;
    }

    /** In front of a player, far enough away to watch it come down, facing them. */
    public static String start(ServerLevel level, ServerPlayer player) {
        float yaw = player.getYRot();
        double a = Math.toRadians(yaw);
        Vec3 at = player.position().add(-Math.sin(a) * 62.0, 0, Math.cos(a) * 62.0);
        level.getChunk(BlockPos.containing(at));
        return drop(level, at, Mth.wrapDegrees(yaw + 180.0f));
    }

    public static int stop(ServerLevel level) {
        dev.halo3mc.war.Wars.stop(level);
        return clear(level, Vec3.ZERO, Double.MAX_VALUE);
    }

    /** Takes away those that near, with everybody aboard. @return how many there were */
    public static int clear(ServerLevel level, Vec3 at, double within) {
        List<HaloScarab> all = in(level).stream().filter(s -> s.position().subtract(at).horizontalDistance() < within).toList();
        for (HaloScarab scarab : all) {
            for (var id : scarab.crew) {
                if (level.getEntity(id) instanceof HaloMobEntity mob) {
                    mob.discard();
                }
            }
            scarab.guns.forEach(HaloVehicleEntity::discard);
            scarab.discard();
        }
        return all.size();
    }

    public static String info(ServerLevel level) {
        List<HaloScarab> all = in(level);
        if (all.isEmpty()) {
            return "[Scarab] None here. Call one down with /halo3 scarab start";
        }
        StringBuilder out = new StringBuilder("[Scarab]");
        for (HaloScarab s : all) {
            out.append(' ').append(s.stage()).append(" at ").append(s.blockPosition().toShortString()).append(", crew ")
                    .append(s.crew.size()).append(", sections");
            for (HaloScarab.Section part : HaloScarab.Section.values()) {
                out.append(' ').append(part.name().toLowerCase(java.util.Locale.ROOT)).append(' ')
                        .append(Math.round(s.left(part) * 100)).append('%');
            }
        }
        return out.toString();
    }

    /** Puts a crew aboard, as one of Halo's own missions has it: more than one mission's when there is more than one to fight. */
    static void man(ServerLevel level, HaloScarab scarab) {
        if (scarab.quiet()) {
            return;
        }
        HaloArsenal arsenal = HaloArsenal.get();
        List<String> missions = new ArrayList<>(arsenal.missions());
        java.util.Collections.shuffle(missions, new java.util.Random(level.getRandom().nextLong()));
        int crews = level.players().stream().filter(p -> !p.isSpectator() && p.distanceToSqr(scarab) < 200.0 * 200.0).count() > 2
                || HaloDifficulty.current(level.getDifficulty()).ordinal() >= HaloDifficulty.LEGENDARY.ordinal() ? 2 : 1;
        for (String mission : missions.subList(0, Math.min(crews, missions.size()))) {
            for (HaloArsenal.Post post : arsenal.crew(mission)) {
                station(level, scarab, post);
            }
        }
        for (HaloVehicleEntity gun : scarab.guns) {
            if (gun.getPassengers().isEmpty()) {
                Dropships.man(level, gun, List.of("grunt"));
                gun.getPassengers().forEach(e -> scarab.crew.add(e.getUUID()));
            }
        }
    }

    /** Stands somebody on the floor at a post. */
    static HaloMobEntity station(ServerLevel level, HaloScarab scarab, HaloArsenal.Post post) {
        Hulls hulls = Hulls.of(level);
        Vec3 from = scarab.place((float) post.at().x, (float) post.at().y + 1.4f, (float) post.at().z);
        HullWorld.Hit floor = hulls == null ? null : hulls.world().hit(from.x, from.y, from.z, 0, -4, 0, b -> b.owner() == scarab);
        if (floor == null || floor.at() <= 0.0 || floor.ny() < 0.6f) {
            return null;
        }
        HaloMobEntity mob = HaloWeapons.spawnFaction(level, post.who(), from.x, from.y - 4 * floor.at() + 0.05, from.z);
        if (mob != null) {
            if (!post.weapon().isEmpty()) {
                mob.wield(post.weapon());
            }
            mob.setPersistenceRequired();
            mob.setYRot(scarab.getYRot() + post.face());
            mob.setYHeadRot(mob.getYRot());
            scarab.crew.add(mob.getUUID());
        }
        return mob;
    }

    /** Fairly level, and nothing anyone has built or grown there. */
    public static boolean open(ServerLevel level, Vec3 at) {
        double low = Double.MAX_VALUE, high = -Double.MAX_VALUE;
        for (int dx = -24; dx <= 24; dx += 6) {
            for (int dz = -24; dz <= 24; dz += 6) {
                double h = ScarabGround.height(level, at.x + dx, at.z + dz);
                BlockPos on = BlockPos.containing(at.x + dx, h - 0.5, at.z + dz);
                if (Double.isNaN(h) || !level.getBlockState(on).is(net.minecraft.tags.BlockTags.SUBSTRATE_OVERWORLD)
                        && !level.getBlockState(on).is(net.minecraft.tags.BlockTags.SAND)
                        && !level.getBlockState(on).is(net.minecraft.tags.BlockTags.BASE_STONE_OVERWORLD)
                        && !level.getBlockState(on).is(net.minecraft.tags.BlockTags.SNOW)) {
                    return false;
                }
                low = Math.min(low, h);
                high = Math.max(high, h);
            }
        }
        return high - low <= 7.0;
    }
}
