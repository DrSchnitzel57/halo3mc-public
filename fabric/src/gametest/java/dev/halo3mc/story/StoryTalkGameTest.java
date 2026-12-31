package dev.halo3mc.story;

import dev.halo3mc.HaloSpartanMode;
import dev.halo3mc.HaloSpartanMode.Appearance;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

/** What Chief and Cortana have to say, and when. */
public final class StoryTalkGameTest {
    private static final String EMPTY = "fabric-gametest-api-v1:empty";

    private static ServerPlayer somebody(GameTestHelper h, Vec3 at) {
        // The mock player of Minecraft's own always reports Creative, and nobody ever goes for one like that.
        var server = h.getLevel().getServer();
        var profile = new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "Talker");
        var cookie = net.minecraft.server.network.CommonListenerCookie.createInitial(profile, false);
        ServerPlayer p = new ServerPlayer(server, h.getLevel(), profile, cookie.clientInformation());
        var connection = new net.minecraft.network.Connection(net.minecraft.network.protocol.PacketFlow.SERVERBOUND);
        new io.netty.channel.embedded.EmbeddedChannel(connection);
        server.getPlayerList().placeNewPlayer(connection, p, cookie);
        p.setGameMode(GameType.SURVIVAL);
        p.setNoGravity(true); // there is nothing under the test's places, and a fall would end them
        Vec3 to = h.absoluteVec(at);
        p.snapTo(to.x, to.y, to.z, 0.0f, 0.0f);
        return p;
    }

    /** What matters more waits for its turn, what matters less is not said at all while somebody is talking. */
    @GameTest(structure = EMPTY, maxTicks = 600)
    public void everybodyIsHeardOut(GameTestHelper h) {
        ServerPlayer p = somebody(h, new Vec3(4.0, 40.0, 4.0));
        Story story = Story.of(h.getLevel().getServer());
        int begins = 130; // nobody says a word in the first seconds of a server
        h.runAtTickTime(begins, () -> {
            story.forget(p);
            story.note(p, "*");
            story.chief = p.getUUID();
            h.assertTrue(story.once(p, "table", Story.Rank.FIRST), Component.literal("said the first time"));
            h.assertTrue(story.said(p, "table"), Component.literal("and at once"));
            h.assertTrue(!story.once(p, "table", Story.Rank.FIRST), Component.literal("and never again"));
            h.assertTrue(!story.quiet(p, 0), Component.literal("she is talking now"));
            h.assertTrue(!story.some(p, "grunts", Story.Rank.FIGHT, 0), Component.literal("nobody talks into it"));
            h.assertTrue(story.soon(p, "hunters_dead", 0) && !story.said(p, "hunters_dead"), Component.literal("the end of somebody great waits a little"));
            h.assertTrue(story.once(p, "first_base", Story.Rank.STORY), Component.literal("what matters waits, and nothing small goes before it"));
        });
        int long_ = Script.scene("table").ticks(0);
        h.runAtTickTime(begins + long_ + 100, () -> h.assertTrue(story.said(p, "first_base") && !story.said(p, "hunters_dead"), Component.literal("its turn has come")));
        h.runAtTickTime(590, () -> {
            story.forget(p);
            p.discard();
            h.succeed();
        });
    }

    /** Everybody is the Chief, and Cortana talks to each of them. In the campaign nobody else can be the Arbiter. */
    @GameTest(structure = EMPTY, maxTicks = 40)
    public void everybodyIsTheChief(GameTestHelper h) {
        ServerPlayer host = somebody(h, new Vec3(4.0, 90.0, 4.0)), friend = somebody(h, new Vec3(4.0, 90.0, 90.0));
        Story story = Story.of(h.getLevel().getServer());
        story.chief = host.getUUID();
        story.forget(friend);
        h.assertTrue(HaloSpartanMode.who(host) == Appearance.SPARTAN && HaloSpartanMode.who(friend) == Appearance.SPARTAN, Component.literal("both are the Chief"));
        h.assertTrue(story.once(friend, "pig", Story.Rank.FIRST) && story.knows(friend, "pig"), Component.literal("Cortana talks to him too"));
        HaloSpartanMode.choose(host, Appearance.ELITE);
        h.assertTrue(HaloSpartanMode.who(host) == Appearance.ELITE, Component.literal("whoever chooses is what he chose"));
        HaloSpartanMode.choose(friend, Appearance.ARBITER);
        h.assertTrue(HaloSpartanMode.who(friend) == (Campaign.active(h.getLevel().getServer()) ? Appearance.SPARTAN : Appearance.ARBITER), Component.literal("the story needs the Arbiter itself"));
        story.forget(host);
        story.forget(friend);
        host.discard();
        friend.discard();
        h.succeed();
    }

    /** All that is asked for by name is there, and whoever is to say it has a voice. */
    @GameTest(structure = EMPTY)
    public void everySceneIsWritten(GameTestHelper h) {
        for (String s : new String[] {"wake", "control", "end", "monitor", "s_wake", "s_radio", "s_corner", "first_base", "death", "house", "hook", "shields", "calm", "m_chief", "g_talk", "b_talk",
                "h_tree", "idle", "new_lookout", "new_drop", "e_talk", "m_follow", "e_stay", "scarab_core", "hunters_dead", "call_vehicle", "village"}) {
            h.assertTrue(Script.scene(s) != null && !Script.scene(s).talks().isEmpty(), Component.literal(s));
        }
        h.succeed();
    }

    /** A pig before his eyes is worth a word; one behind his back is not. */
    @GameTest(structure = EMPTY, maxTicks = 120, padding = 30)
    public void whatHeSeesFirstIsWorthAWord(GameTestHelper h) {
        ServerPlayer p = somebody(h, new Vec3(4.0, 60.0, 4.0));
        p.setNoGravity(true);
        Story story = Story.of(h.getLevel().getServer());
        var behind = h.spawnWithNoFreeWill(EntityTypes.PIG, new Vec3(4.0, 60.0, -1.0));
        behind.setNoGravity(true);
        h.assertTrue(!Moments.sees(p, behind), Component.literal("he does not see what is behind him"));
        var before = h.spawnWithNoFreeWill(EntityTypes.PIG, new Vec3(4.0, 60.5, 9.0));
        before.setNoGravity(true);
        h.assertTrue(Moments.sees(p, before), Component.literal("he sees what is before him"));
        story.forget(p);
        behind.discard();
        before.discard();
        p.discard();
        h.succeed();
    }

    private static boolean said(Story story, ServerPlayer p, String scene) {
        return story.knows(p, scene) || story.said(p, scene);
    }

    private static dev.halo3mc.entity.HaloMobEntity foe(GameTestHelper h, ServerPlayer p, String id, Vec3 at) {
        var who = dev.halo3mc.combat.HaloWeapons.spawnFaction(h.getLevel(), id, h.absoluteVec(at));
        who.removeFreeWill();
        who.setNoGravity(true);
        who.setTarget(p);
        return who;
    }

    /** A wolf in the wild has followed nobody home. */
    @GameTest(structure = EMPTY, maxTicks = 200, padding = 40)
    public void aWildWolfIsNobodysYet(GameTestHelper h) {
        ServerPlayer p = somebody(h, new Vec3(4.0, 60.0, 4.0));
        p.setNoGravity(true);
        Story story = Story.of(h.getLevel().getServer());
        story.forget(p);
        story.note(p, "*");
        var wolf = h.spawnWithNoFreeWill(EntityTypes.WOLF, new Vec3(4.0, 60.5, 9.0));
        wolf.setNoGravity(true);
        h.runAtTickTime(60, () -> {
            h.assertTrue(!said(story, p, "wolf"), Component.literal("it is a wild one"));
            wolf.tame(p);
        });
        h.runAtTickTime(180, () -> {
            h.assertTrue(said(story, p, "wolf"), Component.literal("it is his now"));
            wolf.discard();
            p.discard();
            h.succeed();
        });
    }

    /** Whoever rides a chicken is told of as somebody who rides a chicken. */
    @GameTest(structure = EMPTY, maxTicks = 100, padding = 40)
    public void theOneOnTheChicken(GameTestHelper h) {
        ServerPlayer p = somebody(h, new Vec3(4.0, 60.0, 4.0));
        p.setNoGravity(true);
        Story story = Story.of(h.getLevel().getServer());
        story.forget(p);
        story.note(p, "*");
        var chicken = h.spawnWithNoFreeWill(EntityTypes.CHICKEN, new Vec3(4.0, 60.5, 9.0));
        var small = h.spawnWithNoFreeWill(EntityTypes.ZOMBIE, new Vec3(4.0, 60.5, 9.0));
        chicken.setNoGravity(true);
        small.setNoGravity(true);
        small.setBaby(true);
        small.startRiding(chicken, true, true);
        h.runAtTickTime(60, () -> {
            h.assertTrue(said(story, p, "chickenjockey") && !said(story, p, "babyzombie") && !said(story, p, "chicken"), Component.literal("it rides a chicken"));
            small.discard();
            chicken.discard();
            p.discard();
            h.succeed();
        });
    }

    /** Hunters are down when they are down, and not when the first of them comes. */
    @GameTest(structure = EMPTY, maxTicks = 1200, padding = 80)
    public void hunters(GameTestHelper h) {
        ServerPlayer p = somebody(h, new Vec3(4.0, 60.0, 4.0));
        p.setNoGravity(true);
        p.setPermanentlyInvulnerable(true);
        Story story = Story.of(h.getLevel().getServer());
        story.forget(p);
        story.note(p, "*");
        var one = foe(h, p, "hunter", new Vec3(2.0, 60.0, 16.0));
        var other = foe(h, p, "hunter", new Vec3(8.0, 60.0, 16.0));
        h.startSequence()
                .thenWaitUntil(() -> h.assertTrue(said(story, p, "hunters"), Component.literal("nobody has a word for two Hunters")))
                .thenExecute(() -> h.assertTrue(!said(story, p, "hunters_dead"), Component.literal("they are alive")))
                .thenIdle(80)
                .thenExecute(() -> one.hurtServer(h.getLevel(), h.getLevel().damageSources().playerAttack(p), 1.0e6f))
                .thenIdle(80)
                .thenExecute(() -> h.assertTrue(!said(story, p, "hunters_dead"), Component.literal("one is still there")))
                .thenExecute(() -> other.hurtServer(h.getLevel(), h.getLevel().damageSources().playerAttack(p), 1.0e6f))
                .thenWaitUntil(() -> h.assertTrue(said(story, p, "hunters_dead"), Component.literal("now both are down")))
                .thenExecute(p::discard)
                .thenSucceed();
    }

    /** The way into the control room comes up, its gate opens, and the Monitor can be talked out of it. */
    @GameTest(structure = EMPTY, maxTicks = 9000)
    public void theRingStaysRound(GameTestHelper h) {
        var server = h.getLevel().getServer();
        if (dev.halo3mc.match.MapLevels.get(server, "control_room") == null) {
            h.succeed();
            return;
        }
        ServerPlayer p = somebody(h, new Vec3(3000.0, 4.0, 6000.0));
        Story story = Story.of(server);
        h.assertTrue(Finale.here(p), Component.literal("there is no place for it"));
        h.onEachTick(() -> {
            story.chief = p.getUUID();
            // Ticks go by faster here than land is made.
            for (int i = 0; story.hall != null && story.since("citadel") < 0 && i < 121; i++) {
                server.overworld().getChunk((story.hall.getX() >> 4) + i % 11 - 5, (story.hall.getZ() >> 4) + i / 11 - 4);
            }
        });
        h.startSequence()
                .thenWaitUntil(() -> h.assertTrue(story.since("citadel") >= 0, Component.literal("it does not stand yet")))
                .thenExecute(() -> {
                    var hall = story.hall;
                    for (int z = 26; z < 41; z++) {
                        for (int y = 0; y < 9; y++) {
                            h.assertTrue(server.overworld().getBlockState(hall.offset(0, y, z)).isAir(), Component.literal("the gate is blocked at " + y + " " + z));
                        }
                    }
                    p.teleportTo(server.overworld(), hall.getX() + 0.5, hall.getY() + 0.1, hall.getZ() + 30.0, java.util.Set.of(), 180.0f, 0.0f, true);
                })
                .thenIdle(12)
                .thenExecute(() -> {
                    h.assertTrue(p.level() == server.overworld(), Component.literal("it is not open yet"));
                    story.happened(p, "open");
                })
                .thenWaitUntil(() -> h.assertTrue("control_room".equals(dev.halo3mc.arena.Arenas.mapOf(p.level())), Component.literal("he does not get in")))
                .thenExecute(() -> {
                    p.teleportTo(p.level(), -28.6, 64.5, -4.0, java.util.Set.of(), 180.0f, 0.0f, true);
                    for (int i = 0; i < 9; i++) {
                        p.level().setChunkForced(-2 + i % 3 - 1, -1 + i / 3 - 1, true);
                    }
                })
                .thenWaitUntil(() -> h.assertTrue(story.since("end") >= 0, Component.literal("the Monitor is not done: " + p.level().getEntitiesOfClass(dev.halo3mc.entity.HaloMobEntity.class, p.getBoundingBox().inflate(60.0)).size() + " there, he is at " + p.position() + " " + p.isAlive())))
                .thenExecute(() -> p.teleportTo(p.level(), -28.6, 64.5, 39.5, java.util.Set.of(), 0.0f, 0.0f, true))
                .thenWaitUntil(() -> h.assertTrue(p.level() == server.overworld() && p.distanceToSqr(Vec3.atCenterOf(story.hall)) < 60.0 * 60.0, Component.literal("he does not get out")))
                .thenExecute(() -> {
                    story.forgetHall();
                    p.discard();
                })
                .thenSucceed();
    }
}
