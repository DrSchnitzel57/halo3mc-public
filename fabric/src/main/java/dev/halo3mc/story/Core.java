package dev.halo3mc.story;

import dev.halo3mc.arena.Arenas;
import dev.halo3mc.arms.Shots;
import dev.halo3mc.combat.HaloWeapons;
import dev.halo3mc.entity.HaloMobEntity;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.phys.Vec3;

/** Mission 10, The Control Room: Gorvane beside the core, what he asks at last, and forty-one doors that somebody has to close while it is held. */
final class Core extends Chapter {
    static final String ID = "control_room_finale";
    private static final int IN = 0, QUESTION = 1, BRIDGE = 2, INDEX = 3, HOLD = 4, OUT = 5;
    private static final int SECOND = 20, DOORS = 41, PAUSE = 29;
    private static final String FLOOD = "flood";
    /** Halo's own room: where one comes in, the platform with the core, and the way between them, which goes along -z. */
    private static final double MID = -28.6, WAY_OUT = 38.5;
    private static final Vec3 PLACE = new Vec3(MID, 66.9, -5.0), CORE = new Vec3(MID, 68.0, -15.1), FIRST = new Vec3(MID - 3.6, 64.3, 24.0);
    private int beat;
    private long rumble;

    Core(ServerLevel room, Saga saga, CompoundTag kept) {
        super(room, saga, kept);
    }

    static Core of(ServerLevel over, Saga saga, CompoundTag kept) {
        ServerLevel room = Arenas.level(over.getServer(), Road.ROOM);
        return room == null ? null : new Core(room, saga, kept);
    }

    @Override
    String id() {
        return ID;
    }

    @Override
    String title() {
        return "The Control Room";
    }

    @Override
    Vec3 wakes() {
        return step() >= HOLD ? PLACE.add(0.0, 0.1, -3.0) : new Vec3(MID, 64.4, 28.0);
    }

    @Override
    boolean fights() {
        return step() == HOLD;
    }

    @Override
    boolean chats() {
        return false;
    }

    @Override
    void elsewhere(List<ServerPlayer> others) {
        ServerLevel over = level.getServer().overworld();
        Vec3 gate = Road.gate(over, this);
        for (ServerPlayer p : others) {
            if (p.level() == over && gate == null) {
                Saga.aim(p, "Get ready");
            }
            if (p.level() != over || gate == null) {
                continue;
            }
            guides(p, "Go into the citadel", p.position().distanceTo(gate) < 24.0 ? Road.inside(over, this).add(0.0, 2.0, 0.0) : gate.add(0.0, 5.0, 0.0), "Control room");
            if (p.position().distanceTo(gate) < 90.0) {
                Road.opens(over, this, true);
            }
            if (Road.through(over, this, p.position())) {
                p.stopRiding();
                Arenas.visit(p, Road.ROOM);
            }
        }
    }

    // ------------------------------------------------------------------ goal by goal

    @Override
    boolean goesOn() {
        if (all.isEmpty()) {
            return true;
        }
        for (ServerPlayer p : all) {
            if (p.getY() < 20.0) {
                Vec3 at = wakes();
                p.teleportTo(level, at.x, at.y, at.z, java.util.Set.of(), 180.0f, 0.0f, true);
            }
        }
        Scout.Stand stand = new Scout.Stand(PLACE, 180.0f);
        switch (step()) {
            case IN -> comesIn();
            case QUESTION -> {
                goal("Talk to Gorvane");
                host();
                if (plays("question", stand, "m10_question")) {
                    step(BRIDGE);
                }
            }
            case BRIDGE -> {
                goal("Something is at the door");
                if (plays("bridge", stand, "m10_bridge")) {
                    step(INDEX);
                }
            }
            case INDEX -> {
                goal("Put the Index into the core");
                if (plays("core", stand, "m10_core")) {
                    for (ServerPlayer p : all) {
                        p.teleportTo(level, PLACE.x + level.getRandom().nextInt(5) - 2.0, PLACE.y + 0.1, PLACE.z - 1.0, java.util.Set.of(), 0.0f, 0.0f, true);
                    }
                    step(HOLD);
                }
            }
            case HOLD -> holds();
            default -> {
                return leaves();
            }
        }
        return true;
    }

    private HaloMobEntity arbiter(Vec3 post) {
        HaloMobEntity he = person("arbiter", "arbiter", "energy_sword", Script.name("arbiter"), () -> post);
        if (he != null) {
            he.setPermanentlyInvulnerable(true);
        }
        return he;
    }

    /** Humble Corner floats where the picture of his ring is. */
    private HaloMobEntity host() {
        HaloMobEntity c = corner(CORE.add(0.0, 0.4, 2.0));
        if (c != null) {
            glides(c, CORE.add(0.0, 0.4, 2.0));
        }
        return c;
    }

    private void comesIn() {
        goal("Go up to the core");
        ServerPlayer lead = near(PLACE, 300.0);
        HaloMobEntity he = arbiter(new Vec3(MID + 1.5, 64.4, 29.0));
        if (he != null && lead != null && !he.joined()) {
            he.join(lead);
        }
        if (!flag("made_first")) {
            flag("made_first", true);
            // The one he began with, and it is not straight.
            var server = level.getServer();
            var by = server.createCommandSourceStack().withLevel(level).withSuppressedOutput();
            server.getCommands().performPrefixedCommand(by, String.format(java.util.Locale.ROOT, "summon minecraft:block_display %.2f %.2f %.2f {block_state:{Name:\"minecraft:polished_blackstone\"},"
                    + "transformation:{left_rotation:[0f,0f,0f,1f],right_rotation:[0f,0f,0f,1f],translation:[-0.35f,0f,-0.35f],scale:[0.7f,1.0f,0.7f]}}", FIRST.x, FIRST.y, FIRST.z));
            server.getCommands().performPrefixedCommand(by, String.format(java.util.Locale.ROOT, "summon minecraft:block_display %.2f %.2f %.2f {block_state:{Name:\"minecraft:grass_block\"},"
                    + "transformation:{left_rotation:[0.06f,0.28f,0.05f,0.956f],right_rotation:[0f,0f,0f,1f],translation:[-0.34f,1.02f,-0.2f],scale:[0.55f,0.5f,0.58f]}}", FIRST.x, FIRST.y, FIRST.z));
            guards();
        }
        host();
        HaloMobEntity boss = person("gorvane", "brute_chieftain", "gravity_hammer", Script.name("gorvane"), () -> new Vec3(MID + 2.4, 67.0, -10.5));
        if (boss != null) {
            boss.befriend();
            boss.removeFreeWill();
            boss.setPermanentlyInvulnerable(true);
            boss.turnTo(0.0f);
        }
        mark(CORE.add(0.0, 2.0, 0.0), "Core");
        if (near(FIRST, 7.5) != null) {
            says("m10_first");
        }
        ServerPlayer at = near(PLACE, 26.0);
        if (at != null && at.getZ() < 16.0) {
            says("m10_pass");
        }
        if (at != null && near(PLACE, 8.0) != null && quiet()) {
            if (boss != null) {
                boss.discard();
            }
            step(QUESTION);
        }
    }

    /** His guards, who do not lift a hand any more. */
    private void guards() {
        double[][] spots = {{-3.4, 12.0}, {3.4, 12.0}, {-3.4, 5.0}, {3.4, 5.0}};
        for (double[] s : spots) {
            HaloMobEntity m = joins("guards", HaloWeapons.spawnFaction(level, "brute_bodyguard", new Vec3(MID + s[0], 66.5, s[1])));
            if (m != null) {
                m.befriend();
                m.removeFreeWill();
                m.setPermanentlyInvulnerable(true);
                m.turnTo(s[0] < 0.0 ? -90.0f : 90.0f);
            }
        }
    }

    // ------------------------------------------------------------------ while he counts

    private void holds() {
        int doors = count("doors");
        HaloMobEntity c = host(), he = arbiter(PLACE.add(-2.5, 0.1, 1.0));
        if (he != null && !he.holdsPost()) {
            he.hold(PLACE.add(-2.5, 0.1, 2.0));
        }
        if (!flag("made_ready")) {
            flag("made_ready", true);
            for (HaloMobEntity m : left("guards")) {
                m.freeWill(true);
                m.setPermanentlyInvulnerable(false);
                m.hold(m.position()); // they have chosen whom to stand with
            }
        }
        HaloMobEntity boss = doors >= PAUSE && flag("brother") ? person("gorvane") : person("gorvane", "brute_chieftain", "gravity_hammer", Script.name("gorvane"), () -> new Vec3(MID, 64.4, 22.0));
        if (boss != null && !flag("stands")) {
            flag("stands", true);
            boss.befriend();
            boss.setPermanentlyInvulnerable(true);
            boss.hold(new Vec3(MID, 64.4, 22.0));
        }
        goal("Hold the platform: " + doors + " of " + DOORS + " doors");
        mark(CORE.add(0.0, 2.0, 0.0), doors + " / " + DOORS);
        if (!says("m10_hold")) {
            return;
        }
        if (doors == PAUSE && !flag("brother")) {
            brother(boss);
            return;
        }
        // They come through the far door, and there are more of them the farther he gets.
        int most = Math.min(26, 8 + doors / 3 + all.size() * 2);
        if (since % 40 == 0 && left(FLOOD).size() < most && doors < DOORS) {
            sends(2 + doors / 14);
        }
        for (HaloMobEntity m : left(FLOOD)) {
            if (since % 50 == 0) {
                m.order(PLACE);
            }
        }
        long close = left(FLOOD).stream().filter(m -> c != null && m.distanceTo(c) < 7.0).count();
        if (close >= 2) {
            goal("Keep them away from him: " + doors + " of " + DOORS + " doors");
            return; // he has lost count
        }
        if (++beat >= (doors < 20 ? 95 : 85)) {
            beat = 0;
            counts(doors);
            count("doors", doors + 1);
            if (doors + 1 >= DOORS) {
                for (HaloMobEntity m : left(FLOOD)) {
                    m.kill(level);
                }
                step(OUT);
            }
        }
    }

    /** One of them, out loud. */
    private void counts(int which) {
        Script.Scene s = Script.scene("m10_count");
        if (s == null || which >= s.talks().getFirst().size()) {
            return;
        }
        Script.Line line = s.talks().getFirst().get(which);
        HaloMobEntity c = person("corner");
        for (ServerPlayer p : all) {
            Story.show(p, "m10_count", 0, l -> l == line ? c == null ? Talk.NOBODY : c.getId() : Talk.LEFT_OUT);
            if (which % 5 == 4) {
                Shots.of(level).heard("sound/device_machines/terminals/activation", CORE);
            }
        }
    }

    private void sends(int many) {
        int doors = count("doors");
        String[] kinds = doors < 10 ? new String[] {"flood_combat_human", "flood_infection", "flood_infection"}
                : doors < 20 ? new String[] {"flood_combat_human", "flood_combat_elite", "flood_infection", "flood_infection", "flood_carrier"}
                : new String[] {"flood_combat_human", "flood_combat_elite", "flood_combat_brute", "flood_infection", "flood_pure_stalker", "flood_pure_ranged"};
        for (int i = 0; i < many; i++) {
            String kind = doors > PAUSE && level.getRandom().nextInt(14) == 0 ? "flood_pure_tank" : kinds[level.getRandom().nextInt(kinds.length)];
            HaloMobEntity m = joins(FLOOD, HaloWeapons.spawnFaction(level, kind, new Vec3(MID + level.getRandom().nextInt(7) - 3.0, 64.5, 35.0 + level.getRandom().nextInt(3))));
            if (m != null) {
                m.order(PLACE);
            }
        }
    }

    /** Everything stops, and behind the door somebody speaks whom Gorvane knows. Then he goes to him. */
    private void brother(HaloMobEntity boss) {
        goal("Listen");
        for (HaloMobEntity m : left(FLOOD)) {
            m.removeFreeWill();
        }
        if (!says("m10_brother")) {
            if (boss != null) {
                boss.turnTo(0.0f);
            }
            return;
        }
        Vec3 door = new Vec3(MID, 64.4, 37.0);
        if (boss != null && boss.position().distanceTo(door) > 3.0 && count("walks") < 14 * SECOND) {
            count("walks", count("walks") + 1);
            goal("Gorvane");
            if (count("walks") % 20 == 1) {
                boss.march(door);
            }
            for (HaloMobEntity m : left(FLOOD)) {
                if (m.distanceTo(boss) < 4.5) {
                    m.kill(level);
                }
            }
            return;
        }
        if (boss != null) {
            boss.discard();
        }
        Shots.of(level).show("objects/gear/covenant/military/battery/fx/trans_battery_destroyed", null, door.add(0.0, 1.5, 0.0), new Vec3(0, 0, 1), new Vec3(0, 0, 1));
        for (HaloMobEntity m : left(FLOOD)) {
            m.freeWill(true);
        }
        flag("brother", true);
        since = 1;
    }

    // ------------------------------------------------------------------ out of it again

    private boolean leaves() {
        goal("Run");
        shouts("m10_run");
        ServerLevel over = level.getServer().overworld();
        boolean there = Flight.builds(over, this);
        mark(new Vec3(MID, 67.0, WAY_OUT), "Out");
        if (level.getGameTime() > rumble) {
            rumble = level.getGameTime() + 50 + level.getRandom().nextInt(40);
            for (ServerPlayer p : all) {
                level.playSound(null, p.blockPosition(), net.minecraft.sounds.SoundEvents.GENERIC_EXPLODE.value(), net.minecraft.sounds.SoundSource.AMBIENT, 1.2f, 0.45f);
                Vec3 at = p.position().add(level.getRandom().nextInt(13) - 6.0, 0.2, level.getRandom().nextInt(13) - 6.0);
                level.sendParticles(net.minecraft.core.particles.ParticleTypes.LARGE_SMOKE, at.x, at.y, at.z, 24, 1.2, 0.4, 1.2, 0.02);
            }
        }
        HaloMobEntity c = person("corner");
        if (c != null && since > 5 * SECOND) {
            c.discard();
        }
        boolean out = false;
        for (ServerPlayer p : all) {
            out |= p.getZ() > WAY_OUT - 1.5;
        }
        if (!out && since < 60 * SECOND || !there) {
            return true;
        }
        for (ServerPlayer p : List.copyOf(all)) {
            Arenas.leave(p);
            Flight.brings(p, over, this);
        }
        return false;
    }

    @Override
    void ends() {
        left(FLOOD).forEach(net.minecraft.world.entity.Entity::discard);
    }
}
