package dev.halo3mc.story;

import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.story.Story.Rank;
import java.util.List;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/** Who is still there when it is all over, and what they have to say: Dunn at his base, the Arbiter at the village's gate, and Humble Corner on the radio. */
final class After extends Chapter {
    private static final int SECOND = 20, MINUTE = 60 * SECOND;
    private static After is;

    private After(ServerLevel level, Saga saga, CompoundTag kept) {
        super(level, saga, kept);
    }

    /** Once a tick, in a world whose story has ended. */
    static void tick(ServerLevel over, Saga saga, List<ServerPlayer> awake) {
        if (is == null || is.level != over || is.saga != saga) {
            is = new After(over, saga, saga.own("after"));
        }
        is.tick(awake.stream().filter(p -> p.level() == over).toList());
    }

    @Override
    String id() {
        return "after";
    }

    @Override
    String title() {
        return "";
    }

    @Override
    boolean goesOn() {
        if (all.isEmpty() || since % 10 != 0) {
            return true;
        }
        if (kept.getLongOr("ended", -1L) < 0L) {
            kept.putLong("ended", level.getGameTime());
            saga.setDirty();
        }
        Story story = Story.of(level.getServer());
        ServerPlayer first = all.getFirst();
        long past = level.getGameTime() - kept.getLongOr("ended", 0L), hour = level.getOverworldClockTime() % 24000L;
        Vec3 base = place(Foothold.ID, "base"), gate = place(Gate.ID, "gate");
        if (base != null && near(base, 70.0) != null) {
            HaloMobEntity her = Commander.stands(this, base);
            HaloMobEntity dunn = person("dunn", "marine", "assault_rifle", "Cpl. Dunn", () -> ground(base.x + 5.0, base.z + 3.0));
            if (dunn != null) {
                dunn.setPermanentlyInvulnerable(true);
                if (!dunn.holdsPost()) {
                    dunn.hold(dunn.position());
                }
                ServerPlayer by = near(dunn.position(), 7.0);
                if (by != null) {
                    story.some(by, "a_dunn", Rank.FIRST, 9 * MINUTE, l -> dunn.getId());
                }
            }
            if (past > 3 * 24000L && hour > 11800L && hour < 13500L) {
                story.once(first, "a_home", Rank.STORY);
            }
        }
        if (gate != null && near(gate, 70.0) != null) {
            double turn = saga.kept(Gate.ID).getIntOr("faces", 0) * Math.PI * 0.5;
            Vec3 out = new Vec3(Math.round(Math.cos(turn)), 0.0, Math.round(Math.sin(turn)));
            HaloMobEntity he = person("arbiter", "arbiter", "energy_sword", Script.name("arbiter"), () -> ground(gate.x + out.x * 2.0, gate.z + out.z * 2.0));
            if (he != null) {
                he.setPermanentlyInvulnerable(true);
                if (!he.holdsPost()) {
                    he.hold(he.position());
                }
                ServerPlayer by = near(he.position(), 8.0);
                if (by != null && !story.once(by, "a_stayed", Rank.FIRST, l -> l.who().equals("arbiter") ? he.getId() : Talk.NOBODY)) {
                    story.some(by, "a_arbiter", Rank.FIRST, 9 * MINUTE, l -> he.getId());
                }
            }
        }
        if (past > 10 * MINUTE) {
            story.some(first, "a_corner", Rank.FIRST, 35 * MINUTE);
        }
        return true;
    }
}
