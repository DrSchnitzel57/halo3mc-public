package dev.halo3mc.story;

import dev.halo3mc.combat.HaloWeapons;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.story.Story.Rank;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.phys.Vec3;

/** The short beginning of a world without the campaign: who is on the radio, and whose ring it is. None of it has to be sought. */
final class Plot {
    private static final long MINUTE = 20 * 60, DAY = 24000;

    /** A visit of the ring's Monitor: who it is and until when it stays. */
    private record Visit(HaloMobEntity who, long until) {
    }

    private static final Map<UUID, Visit> VISITS = new HashMap<>();

    private Plot() {
    }

    /** A base has been taken. */
    static void taken(Story story, ServerPlayer p) {
        for (int i = 1; i <= 3; i++) {
            if (story.since("base" + i) < 0) {
                story.happened(p, "base" + i);
                return;
            }
        }
    }

    /**
     * Whatever may come next, in a quiet moment.
     *
     * @param fought when he was last in a fight
     * @param joined when he came into the world
     */
    static void next(Story story, ServerPlayer p, long fought, long joined, long now) {
        ServerLevel level = p.level();
        Visit visit = VISITS.get(p.getUUID());
        if (visit != null) {
            if (now > visit.until || !visit.who.isAlive()) {
                visit.who.discard();
                VISITS.remove(p.getUUID());
            } else {
                hover(visit.who, p);
            }
            return;
        }
        if (level.dimension() != Level.OVERWORLD || !Story.isChief(p) || !story.quiet(p, 5 * 20)) {
            return;
        }
        if (story.since("radio") < 0 && (fought > joined && now - fought < 2 * MINUTE || now - joined > 12 * MINUTE)) {
            story.happened(p, "radio");
            story.once(p, "s_radio", Rank.STORY);
        } else if (story.since("monitor") < 0 && passed(story, "base1", now, DAY / 4) && morning(level)) {
            HaloMobEntity who = appears(p);
            if (who != null) {
                story.happened(p, "monitor");
                story.once(p, "s_corner", Rank.STORY, l -> l.who().equals("corner") ? who.getId() : Talk.NOBODY);
                VISITS.put(p.getUUID(), new Visit(who, now + Script.scene("s_corner").ticks(0) + 6 * 20));
            }
        }
    }

    private static boolean passed(Story story, String what, long now, long ticks) {
        return story.since(what) >= 0 && now - story.since(what) > ticks;
    }

    private static boolean morning(ServerLevel level) {
        long hour = level.getOverworldClockTime() % DAY;
        return hour < 6000;
    }

    /** The Monitor comes round a corner, a few steps before him and over his head. */
    private static HaloMobEntity appears(ServerPlayer p) {
        ServerLevel level = p.level();
        if (level.getBrightness(LightLayer.SKY, p.blockPosition()) < 10 || p.isPassenger()) {
            return null;
        }
        Vec3 look = Vec3.directionFromRotation(0.0f, p.getYRot());
        Vec3 at = p.position().add(look.scale(6.0)).add(0.0, 2.6, 0.0);
        if (!level.noCollision(net.minecraft.world.phys.AABB.ofSize(at, 1.4, 1.4, 1.4))) {
            return null;
        }
        HaloMobEntity who = HaloWeapons.spawnFaction(level, "monitor", at);
        if (who != null) {
            who.removeFreeWill();
            who.setPermanentlyInvulnerable(true);
            who.setCustomName(net.minecraft.network.chat.Component.literal(Script.name("corner")));
        }
        return who;
    }

    /** It stays before him while it talks, and bobs. */
    private static void hover(HaloMobEntity who, ServerPlayer p) {
        Vec3 off = who.position().subtract(p.position());
        Vec3 flat = new Vec3(off.x, 0.0, off.z);
        double far = Math.max(0.1, flat.length());
        Vec3 want = p.position().add(flat.scale(Math.clamp(far, 3.5, 6.0) / far)).add(0.0, 2.2 + Math.sin(who.tickCount * 0.05) * 0.25, 0.0);
        who.fly(want, 0.6f);
        who.gaze(p.getEyePosition(), 1.0f);
    }
}
