package dev.couchcraft.dev;

import static dev.couchcraft.dev.Checks.check;

import dev.couchcraft.context.Couch;
import dev.couchcraft.context.Guests;
import dev.couchcraft.context.ScreenLayout;
import dev.couchcraft.context.TwoPlayerLayout;
import dev.couchcraft.input.ButtonHints;
import dev.couchcraft.input.PadButton;
import dev.halo3mc.HaloComponents;
import dev.halo3mc.HaloSpartanMode;
import dev.halo3mc.client.HaloClientState;
import dev.halo3mc.client.HaloInputHandler;
import dev.halo3mc.client.couch.Seats;
import dev.halo3mc.client.grapple.Tether;
import dev.halo3mc.client.hud.HudFrontier;
import dev.halo3mc.client.story.CutsceneScreen;
import dev.halo3mc.client.story.Talks;
import dev.halo3mc.combat.HaloWeapons;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.story.CutsceneSpec;
import dev.halo3mc.story.Script;
import java.io.IOException;
import java.io.UncheckedIOException;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.sdl.SDLGamepad;

/**
 * Two Spartans on the couch, with virtual controllers, in the real game: whatever one does must never happen to the other.
 * {@code play.sh} puts this next to Couchcraft's own scripts, which it is one more of. Without Halo's files there is nothing of Halo to
 * see, but everything here works without them.
 */
final class HaloSuite extends Suite {
    private static final int LEFT_X = SDLGamepad.SDL_GAMEPAD_AXIS_LEFTX, LEFT_Y = SDLGamepad.SDL_GAMEPAD_AXIS_LEFTY;
    private static final int RIGHT_X = SDLGamepad.SDL_GAMEPAD_AXIS_RIGHTX, RIGHT_TRIGGER = SDLGamepad.SDL_GAMEPAD_AXIS_RIGHT_TRIGGER;

    private final VirtualPad host = new VirtualPad("Virtual Pad A"), guest = new VirtualPad("Virtual Pad B");
    private final Walk first = new Walk(0), second = new Walk(1);
    private final int[] shots = new int[2];
    private static final String SCENE = "spire_meeting";
    private BlockPos home = BlockPos.ZERO;
    private int lines;
    private Runs runs;

    @Override
    boolean usesArena() {
        return true;
    }

    @Override
    void write() {
        // Drawn without a graphics card, Halo's sun makes everything too slow to judge anything else by; it has a part of its own.
        this.at(0L, "Minecraft's own light", () -> dev.halo3mc.client.Looks.daylight(false));
        this.at(0L, "a floor to stand on", () -> {
            Arena.prepareWorld();
            Arena.clear();
            try {
                this.home = TestWorld.arenaOrigin();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
        });
        this.at(500L, "P1 goes there", () -> this.stand(0, -3, 0, 180));
        this.padForHost(this.host);
        this.join(this.guest);
        this.at(0L, "whoever is new comes to the other one", () -> Harness.holdUntil("P2 stands with P1", 15_000L,
            () -> Players.get(1).player().distanceTo(Players.get(0).player()) < 4.0F));
        this.at(500L, "side by side on the floor", () -> {
            Players.layOut(TwoPlayerLayout.SIDE_BY_SIDE);
            this.stand(0, -3, 0, 180);
            this.stand(1, 3, 0, 180);
            for (int slot = 0; slot < 2; slot++) {
                Harness.command("gamemode survival " + Players.name(slot));
                Harness.command("clear " + Players.name(slot));
                Harness.command("item replace entity " + Players.name(slot) + " hotbar.0 with halo3mc:battle_rifle");
                Harness.command("item replace entity " + Players.name(slot) + " hotbar.1 with halo3mc:assault_rifle");
            }
        });
        this.at(1_500L, "wait until it is calm", () -> Harness.holdUntilStable("two Spartans on the floor", 60_000L));
        this.at(500L, "both are Spartans, each with a gun of his own", () -> {
            check("couch", Seats.couch(), "our mod knows it is on a couch");
            for (int slot = 0; slot < 2; slot++) {
                check("spartan-" + Players.tag(slot), Players.is(slot, mc -> HaloSpartanMode.isOn(mc.player)), "his client says so");
                var gun = Players.get(slot).player().getMainHandItem();
                int who = slot;
                Players.as(slot, mc -> check("no-wrong-buttons-" + Players.tag(who), ButtonHints.of(mc, Players.get(who)).isEmpty(), "Couchcraft says nothing about buttons he does not have"));
                check("gun-" + Players.tag(slot), HaloInputHandler.isHaloHand(gun), String.valueOf(gun));
            }
        });
        this.capture(300L, "halo-1-two-spartans");
        this.at(0L, "every shader of ours is built on this machine", Pipelines::build);
        this.walking();
        this.shooting();
        this.scopes();
        this.hooks();
        this.riding();
        this.menus();
        this.dying();
        this.scenes();
        this.bots();
        this.daylight();
        this.measure(500L, "two-spartans", 5_000L);
        this.leaving();
    }

    private void walking() {
        this.at(300L, "remember where they are", this::remember);
        this.push(0L, this.guest, LEFT_Y, 1.0F, 1_000L, "P2 walks back");
        this.at(100L, "only P2 moved", () -> {
            this.second.checkMoved("p2-walks");
            check("p1-stays", this.first.blocks() < 0.1, "P1 moved " + this.first.blocks());
        });
        this.at(200L, "both at once", this::remember);
        this.at(0L, "P1 walks left", () -> this.host.axis(LEFT_X, -1.0F));
        this.push(0L, this.guest, LEFT_X, 1.0F, 900L, "P2 walks right");
        this.at(0L, "P1 stops", () -> this.host.axis(LEFT_X, 0.0F));
        this.at(200L, "both moved", () -> {
            this.first.checkMoved("both-walk-p1");
            this.second.checkMoved("both-walk-p2");
        });
        this.at(200L, "remember where they look", this::remember);
        this.push(0L, this.host, RIGHT_X, 0.8F, 500L, "P1 looks right");
        this.at(100L, "only P1 turned", () -> {
            check("p1-looks", this.first.degrees() > 10.0F, "P1 turned " + this.first.degrees());
            check("p2-looks-on", this.second.degrees() < 0.5F, "P2 turned " + this.second.degrees());
        });
        this.at(300L, "back in their places", () -> {
            this.stand(0, -3, 0, 180);
            this.stand(1, 3, 0, 180);
        });
    }

    private void shooting() {
        this.fires(1, this.guest);
        this.fires(0, this.host);
        this.tap(500L, this.guest, PadButton.Y, "P2 takes his other gun");
        this.at(400L, "only P2 changed guns", () ->
            check("own-hands", Players.hotbarSlot(1) == 1 && Players.hotbarSlot(0) == 0, "P1 has slot " + Players.hotbarSlot(0) + ", P2 has " + Players.hotbarSlot(1)));
        this.fires(1, this.guest);
        this.capture(100L, "halo-2-after-shooting");
        this.tap(200L, this.guest, PadButton.Y, "and back");
    }

    private void fires(int who, VirtualPad pad) {
        this.at(700L, "count shots", () -> {
            for (int slot = 0; slot < 2; slot++) {
                this.shots[slot] = fired(slot);
            }
            pad.trigger(RIGHT_TRIGGER, true);
        });
        this.at(500L, Players.tag(who) + " lets go", () -> pad.trigger(RIGHT_TRIGGER, false));
        this.at(400L, "whose gun went off", () -> {
            check("fires-" + Players.tag(who), fired(who) > this.shots[who], this.shots[who] + " -> " + fired(who));
            check("quiet-" + Players.tag(1 - who), fired(1 - who) == this.shots[1 - who], this.shots[1 - who] + " -> " + fired(1 - who));
        });
    }

    private void scopes() {
        this.tap(500L, this.guest, PadButton.R3, "P2 looks through his scope");
        this.at(700L, "only P2 sees closer", () -> {
            check("p2-zooms", zoom(1) > 1.5F, "P2 sees " + zoom(1) + " times as close");
            check("p1-does-not", zoom(0) < 1.01F, "P1 sees " + zoom(0) + " times as close");
        });
        this.capture(100L, "halo-3-scope");
        for (int press = 0; press < 3; press++) {
            this.tap(300L, this.guest, PadButton.R3, "P2 goes on through the steps of the scope");
        }
        this.at(300L, "the gun is changed, which ends every scope", () -> Harness.command("item replace entity " + Players.name(1) + " hotbar.0 with halo3mc:battle_rifle"));
    }

    private void hooks() {
        this.at(300L, "a wall in front of them", () -> {
            this.build(-12, 0, -16, 12, 10, -16);
            this.stand(0, -3, 0, 180);
            this.stand(1, 3, 0, 180);
        });
        this.at(1_200L, "remember where they are", this::remember);
        this.tap(0L, this.host, PadButton.DPAD_UP, "P1 throws his hook");
        this.at(150L, "only P1's is out", () -> {
            check("p1-hook", Players.is(0, mc -> Tether.out()), "P1's hook is out");
            check("p2-no-hook", !Players.is(1, mc -> Tether.out()), "P2 has his on his arm");
        });
        this.capture(50L, "halo-4-hook");
        this.at(900L, "only P1 was pulled", () -> {
            check("p1-pulled", this.first.blocks() > 5.0, "P1 came " + this.first.blocks() + " blocks");
            check("p2-not", this.second.blocks() < 0.5, "P2 came " + this.second.blocks() + " blocks");
        });
    }

    private void riding() {
        this.at(500L, "a Warthog between them", () -> {
            this.build(-12, 0, -16, 12, 10, -16, "air");
            this.stand(0, -3, 2, 180);
            this.stand(1, 3, 2, 180);
            Harness.command("execute positioned " + this.at(0, 1, 2) + " rotated 180 0 run summon halo3mc:warthog ~ ~ ~");
        });
        this.tap(2_000L, this.host, PadButton.X, "P1 gets in");
        this.tap(1_200L, this.guest, PadButton.X, "P2 gets in");
        this.at(1_500L, "each has his own seat", () -> {
            int one = seat(0), two = seat(1);
            check("both-ride", one >= 0 && two >= 0 && one != two, "P1 sits on " + one + ", P2 on " + two);
            this.remember();
        });
        this.capture(100L, "halo-5-warthog");
        this.push(100L, this.host, LEFT_Y, -1.0F, 1_500L, "P1 drives");
        this.at(100L, "both went along", () -> {
            this.first.checkMoved("drives-p1");
            this.second.checkMoved("rides-p2");
        });
        this.capture(100L, "halo-6-driving");
        this.tap(1_500L, this.guest, PadButton.X, "P2 gets out");
        this.at(1_000L, "only P2 is on foot", () -> check("only-p2-out", seat(0) >= 0 && seat(1) < 0, "P1 sits on " + seat(0) + ", P2 on " + seat(1)));
        this.tap(200L, this.host, PadButton.X, "P1 gets out");
        this.at(1_000L, "the Warthog goes", () -> {
            Harness.command("kill @e[type=halo3mc:warthog]");
            this.stand(0, -3, 0, 180);
            this.stand(1, 3, 0, 180);
        });
    }

    private void menus() {
        this.tap(1_000L, this.guest, PadButton.BACK, "P2 opens his bag");
        this.at(500L, "only P2 has a screen", () -> {
            check("p2-bag", Players.get(1).gui.screen() != null, "P2 has " + Players.get(1).gui.screen());
            Players.checkNoScreen("p1-no-bag", 0);
        });
        this.fires(0, this.host);
        this.capture(100L, "halo-7-one-in-his-bag");
        this.tap(200L, this.guest, PadButton.B, "P2 closes it");
        this.at(500L, "it is closed", () -> Players.checkNoScreen("p2-bag-closed", 1));
        this.fires(1, this.guest);
    }

    private void dying() {
        this.at(500L, "P2 dies", () -> Harness.command("kill " + Players.name(1)));
        this.at(1_500L, "P1 is well", () -> {
            check("p2-dead", Players.get(1).player().isDeadOrDying(), "P2 is dead");
            check("p1-lives", Players.get(0).player().isAlive(), "P1 lives");
        });
        this.capture(100L, "halo-8-p2-dead");
        this.fires(0, this.host);
        this.at(500L, "P2 comes back", () -> Players.as(1, mc -> {
            if (mc.player.isDeadOrDying()) {
                mc.player.respawn();
            }
        }));
        this.waitForPlayers(2);
        this.at(1_000L, "he is a Spartan again", () -> check("p2-back", Players.is(1, mc -> HaloSpartanMode.isOn(mc.player)), "his client says so"));
    }

    /** Both watch one scene, on one big picture, and hear it once. */
    private void scenes() {
        this.at(500L, "back in their places", () -> {
            this.stand(0, -3, 0, 180);
            this.stand(1, 3, 0, 180);
        });
        this.scene("a scene");
        this.at(3_000L, "both watch the same", () -> {
            check("both-watch", watches(0) != null && watches(1) != null, "P1 " + watches(0) + ", P2 " + watches(1));
            check("same-moment", Math.abs(progress(0) - progress(1)) < 0.02, progress(0) + " and " + progress(1));
            check("whole-window", whole(), "P1 has " + Players.get(0).viewport() + ", P2 is out of sight: " + ScreenLayout.isHidden(Players.get(1)));
            check("same-words", !words(0).isEmpty() && words(0).equals(words(1)), "'" + words(0) + "' and '" + words(1) + "'");
        });
        this.capture(100L, "halo-9-scene");
        this.at(200L, "P2 has seen enough", () -> this.guest.button(PadButton.A, true));
        this.at(1_000L, "but P1 has not", () -> {
            this.guest.button(PadButton.A, false);
            check("p2-voted", watches(1) != null && watches(1).voted(), "P2 wants to get on");
            check("still-whole-window", whole(), "a button of P2 does not bring his part back");
            check("p1-watches-on", watches(0) != null && !watches(0).voted(), "P1 still watches");
        });
        this.capture(100L, "halo-10-one-wants-to-skip");
        this.at(200L, "now P1 has as well", () -> this.host.button(PadButton.A, true));
        this.at(1_300L, "it is over for both", () -> {
            this.host.button(PadButton.A, false);
            check("skipped-by-both", watches(0) == null && watches(1) == null, "nobody watches any more");
            check("window-shared-again", !ScreenLayout.isHidden(Players.get(1)) && area() < Minecraft.getInstance().getWindow().getWidth() * Minecraft.getInstance().getWindow().getHeight(), "P1 has " + Players.get(0).viewport());
        });
        this.capture(100L, "halo-11-after-the-scene");
        this.at(1_000L, "count lines", () -> this.lines = Talks.count());
        this.scene("the same one to its end");
        this.at(500L, "until it is over", () -> Harness.holdUntil("the scene has ended for both", 90_000L, () -> watches(0) == null && watches(1) == null));
        this.at(2_000L, "every line was said once", () -> {
            var scene = Script.scene(CutsceneSpec.get(SCENE).scene());
            int all = CutsceneSpec.get(SCENE).said().stream().mapToInt(talk -> scene.talks().get(talk).size()).sum();
            check("said-once", Talks.count() - this.lines == all, "said " + (Talks.count() - this.lines) + " lines of " + all);
        });
    }

    /** P2 goes home. Nothing that is thrown away with him may be P1's. */
    private void leaving() {
        this.at(500L, "P2 leaves", () -> {
            this.shots[0] = fired(0);
            Guests.requestRemove(Players.get(1));
        });
        this.at(2_000L, "P1 is by himself", () -> {
            check("p2-left", Couch.contexts().size() == 1 && !Seats.several(), Couch.contexts().size() + " on the couch");
            check("p1-plays-on", Players.is(0, mc -> HaloSpartanMode.isOn(mc.player)) && HaloInputHandler.isHaloHand(Players.get(0).player().getMainHandItem()), "a Spartan with his gun");
            this.host.trigger(RIGHT_TRIGGER, true);
        });
        this.at(500L, "P1 lets go", () -> this.host.trigger(RIGHT_TRIGGER, false));
        this.at(400L, "and fires", () -> check("p1-fires-on", fired(0) > this.shots[0], this.shots[0] + " -> " + fired(0)));
        this.capture(100L, "halo-13-p1-alone");
    }

    /** Somebody runs in a circle on the server, always as fast; nobody may see him halt or jump on the way. */
    private void bots() {
        this.at(300L, "somebody runs", () -> {
            this.stand(0, 0, 0, 180);
            this.runs = new Runs(this.home);
        });
        this.at(3_000L, "he has set out", () -> this.runs.counts = true);
        this.capture(100L, "halo-12-somebody-runs");
        this.at(9_000L, "how it looked", () -> {
            this.runs.counts = false;
            check("somebody-runs", this.runs.ticks > 60, "seen for " + this.runs.ticks + " ticks at " + this.runs.pace() + " blocks a tick of " + Runs.PACE);
            // Where not even one picture is drawn in a tick, two ticks go by at once and nobody can tell how anybody runs.
            int pictures = Minecraft.getInstance().getFps();
            check("runs-evenly", pictures < 22 || this.runs.halts * 100 <= this.runs.ticks * 3 && this.runs.leaps * 100 <= this.runs.ticks * 3,
                "halted " + this.runs.halts + " times and leapt " + this.runs.leaps + " times in " + this.runs.ticks + " ticks, at " + pictures + " pictures a second");
            this.runs.over = true;
        });
    }

    /** A house, a tree and some water under Halo's sun, through the day, and once as Minecraft has it. */
    private void daylight() {
        this.at(300L, "a place in the sun", () -> {
            Harness.command("time set 2200");
            this.build(-20, 0, -20, 20, 14, -4, "air");
            this.build(-20, -1, -20, 20, -1, 6, "grass_block");
            this.build(-9, 0, -14, -2, 3, -8, "oak_planks");
            this.build(-8, 0, -13, -3, 3, -9, "air");
            this.build(-10, 4, -15, -1, 4, -7, "spruce_slab");
            this.build(-6, 0, -8, -5, 2, -8, "air");
            this.build(-8, 1, -8, -8, 2, -8, "glass");
            this.build(4, 3, -13, 8, 5, -9, "oak_leaves[persistent=true]");
            this.build(5, 6, -12, 7, 6, -10, "oak_leaves[persistent=true]");
            this.build(6, 0, -11, 6, 5, -11, "oak_log");
            this.build(2, -1, -7, 9, -1, -5, "water");
            this.build(11, 0, -9, 11, 1, -4, "stone_bricks");
            this.build(0, 0, -16, 3, 5, -16, "white_concrete");
            this.stand(0, -4, 0, 170);
            this.stand(1, 4, 0, 190);
        });
        this.at(1_500L, "the sun comes out", () -> dev.halo3mc.client.Looks.daylight(true));
        this.measure(2_000L, "halo-sun", 4_000L);
        this.capture(100L, "halo-14-morning");
        this.at(100L, "as Minecraft has it", () -> dev.halo3mc.client.Looks.daylight(false));
        this.measure(500L, "minecraft-sun", 4_000L);
        this.capture(100L, "halo-15-morning-without");
        this.at(100L, "Halo's again, at noon", () -> {
            dev.halo3mc.client.Looks.daylight(true);
            Harness.command("time set 7500");
        });
        this.capture(1_500L, "halo-16-noon");
        this.at(100L, "in the evening", () -> Harness.command("time set 11800"));
        this.capture(1_500L, "halo-17-evening");
        this.at(100L, "at night", () -> Harness.command("time set 17000"));
        this.capture(1_500L, "halo-18-night");
        this.at(100L, "day again", () -> {
            Harness.command("time set 6000");
            dev.halo3mc.client.Looks.daylight(false);
        });
    }

    /**
     * Without Halo's files hardly any of our shaders is ever drawn with. The graphics driver can be asked to build them all the same, which
     * tells whether it can: a Mac has its own language for them, and fewer places for pictures.
     */
    private static final class Pipelines {
        private static final String[] WHOSE = {"model.BlockMaterials", "sky.HaloSky", "fx.FxRenderer", "map.MapMist", "map.MapSky", "map.MapEye", "hud.HudCanvas", "model.MapLook",
            "model.Shadows", "model.HaloModelFeature", "model.MapPlants"};

        static void build() {
            var all = new java.util.LinkedHashMap<com.mojang.blaze3d.pipeline.RenderPipeline, String>();
            var device = com.mojang.blaze3d.systems.RenderSystem.getDevice();
            java.util.List<String> not = new java.util.ArrayList<>();
            try {
                for (String name : WHOSE) {
                    for (var field : Class.forName("dev.halo3mc.client." + name).getDeclaredFields()) {
                        if (java.lang.reflect.Modifier.isStatic(field.getModifiers()) && field.trySetAccessible()) {
                            add(all, name + "." + field.getName(), field.get(null));
                        }
                    }
                }
                all.forEach((pipeline, whose) -> {
                    String wrong = compile(pipeline);
                    if (wrong != null) {
                        not.add(whose + " " + pipeline.getLocation() + ": " + wrong);
                    }
                });
            } catch (ReflectiveOperationException e) {
                not.add(String.valueOf(e));
            }
            var parts = com.mojang.renderpearl.api.pipeline.RenderPassLayout.class;
            System.out.println("CHECK a layout has " + java.util.Arrays.stream(parts.getMethods()).filter(m -> m.getDeclaringClass() == parts).map(java.lang.reflect.Method::toString).toList());
            check("shaders", all.size() > 20 && not.isEmpty(), all.size() + " pipelines on " + device.getDeviceInfo().backendName() + ", not built: " + not);
        }

        /** Builds it for as many pictures as it draws onto; which kind they are does not matter to the shader. Null when it can be built. */
        private static String compile(com.mojang.blaze3d.pipeline.RenderPipeline pipeline) {
            String wrong = "";
            for (int colours = 1; colours <= 4; colours++) {
                for (int depth = 1; depth >= 0; depth--) {
                    var rest = new java.util.ArrayList<>(java.util.Collections.nCopies(colours - 1, com.mojang.renderpearl.api.GpuFormat.RGBA8_UNORM));
                    if (depth == 1) {
                        rest.add(com.mojang.renderpearl.api.GpuFormat.D32_FLOAT);
                    }
                    try {
                        var layout = com.mojang.renderpearl.api.pipeline.RenderPassLayout.simple("test " + colours + depth, com.mojang.renderpearl.api.GpuFormat.RGBA8_UNORM,
                            rest.toArray(com.mojang.renderpearl.api.GpuFormat[]::new));
                        var made = com.mojang.blaze3d.systems.RenderSystem.getCompiledPipeline(pipeline, first(layout));
                        if (made != null && !made.isClosed()) {
                            return null;
                        }
                        wrong = "nothing came of it";
                    } catch (RuntimeException e) {
                        wrong = String.valueOf(e.getMessage());
                    }
                }
            }
            return wrong;
        }

        private static com.mojang.renderpearl.api.pipeline.RenderPassLayout.Subpass first(com.mojang.renderpearl.api.pipeline.RenderPassLayout layout) {
            for (var m : layout.getClass().getMethods()) {
                try {
                    if (m.getParameterCount() == 0 && m.getReturnType() == com.mojang.renderpearl.api.pipeline.RenderPassLayout.Subpass.class) {
                        return (com.mojang.renderpearl.api.pipeline.RenderPassLayout.Subpass) m.invoke(layout);
                    }
                    if (m.getParameterCount() == 0 && m.invoke(layout) instanceof java.util.List<?> l && !l.isEmpty()
                        && l.getFirst() instanceof com.mojang.renderpearl.api.pipeline.RenderPassLayout.Subpass s) {
                        return s;
                    }
                } catch (ReflectiveOperationException e) {
                    throw new IllegalStateException(e);
                }
            }
            throw new IllegalStateException("a layout has " + java.util.Arrays.toString(layout.getClass().getMethods()));
        }

        private static void add(java.util.Map<com.mojang.blaze3d.pipeline.RenderPipeline, String> all, String where, Object what) {
            if (what instanceof com.mojang.blaze3d.pipeline.RenderPipeline p) {
                all.putIfAbsent(p, where);
            } else if (what instanceof java.util.Map<?, ?> m) {
                m.values().forEach(v -> add(all, where, v));
            }
        }
    }

    /** Whoever runs, and how his way looks to P1. */
    private static final class Runs {
        private static final double PACE = 0.3, WIDE = 4.0;
        private final BlockPos home;
        private HaloMobEntity who;
        private int gone;
        private volatile int id = -1;
        private volatile boolean counts, over;
        private double sum, before = -1.0, last = -1.0;
        private int ticks, halts, leaps;

        private Runs(BlockPos home) {
            this.home = home;
            ServerTickEvents.END_SERVER_TICK.register(this::run);
            ClientTickEvents.END_CLIENT_TICK.register(this::see);
        }

        private void run(MinecraftServer server) {
            if (this.over) {
                if (this.who != null) {
                    this.who.discard();
                    this.who = null;
                }
                return;
            }
            double way = this.gone++ * PACE / WIDE;
            Vec3 at = new Vec3(this.home.getX() + 0.5 + Math.cos(way) * WIDE, this.home.getY(), this.home.getZ() - 8.0 + Math.sin(way) * WIDE);
            if (this.who == null) {
                this.who = HaloWeapons.spawnFaction(server.overworld(), "marine", at);
                this.who.setNoAi(true);
                this.id = this.who.getId();
            }
            this.who.setPos(at);
        }

        private void see(Minecraft mc) {
            if (!this.counts || !Seats.first() || mc.level == null) {
                return;
            }
            Entity seen = mc.level.getEntity(this.id);
            if (seen == null) {
                return;
            }
            double now = Math.hypot(seen.getX() - seen.xo, seen.getZ() - seen.zo);
            this.ticks++;
            this.sum += now;
            if (this.before >= 0.0) {
                this.halts += this.last < 0.55 * Math.min(this.before, now) ? 1 : 0;
                this.leaps += this.last > 1.5 * Math.max(this.before, now) ? 1 : 0;
            }
            this.before = this.last;
            this.last = now;
        }

        private double pace() {
            return this.sum / Math.max(1, this.ticks);
        }
    }

    private void scene(String what) {
        this.at(500L, what, () -> Harness.command("execute as " + Players.name(0) + " at @s run halo3 campaign cutscene " + SCENE));
        this.at(200L, "until both see it", () -> Harness.holdUntil("it has begun for both", 30_000L,
            () -> watches(0) != null && watches(1) != null && watches(0).begun() && watches(1).begun()));
    }

    private static CutsceneScreen watches(int slot) {
        return Players.get(slot).gui.screen() instanceof CutsceneScreen screen ? screen : null;
    }

    private static double progress(int slot) {
        return watches(slot) == null ? -1.0 - slot : watches(slot).progress();
    }

    private static int area() {
        return Players.get(0).viewport().width() * Players.get(0).viewport().height();
    }

    private static boolean whole() {
        return ScreenLayout.isHidden(Players.get(1)) && area() == Minecraft.getInstance().getWindow().getWidth() * Minecraft.getInstance().getWindow().getHeight();
    }

    private static String words(int slot) {
        String[] out = new String[1];
        Players.as(slot, mc -> out[0] = HudFrontier.activeSubtitle());
        return out[0] == null ? "" : out[0];
    }

    // ------------------------------------------------------------------ what there is to know

    private void remember() {
        this.first.start();
        this.second.start();
    }

    private String at(int x, int y, int z) {
        return this.home.getX() + x + " " + (this.home.getY() + y) + " " + (this.home.getZ() + z);
    }

    private void stand(int slot, int x, int z, int yaw) {
        Harness.command("tp " + Players.name(slot) + " " + (this.home.getX() + x + 0.5) + " " + this.home.getY() + " " + (this.home.getZ() + z + 0.5) + " " + yaw + " 0");
    }

    private void build(int x, int y, int z, int x2, int y2, int z2) {
        this.build(x, y, z, x2, y2, z2, "stone");
    }

    private void build(int x, int y, int z, int x2, int y2, int z2, String of) {
        Harness.command("fill " + this.at(x, y, z) + " " + this.at(x2, y2, z2) + " " + of);
    }

    private static HaloComponents.WeaponState state(int slot) {
        LocalPlayer player = Players.get(slot).player();
        return player.getMainHandItem().get(HaloComponents.WEAPON_STATE);
    }

    private static int fired(int slot) {
        HaloComponents.WeaponState state = state(slot);
        return state == null ? 0 : state.shots();
    }

    private static float zoom(int slot) {
        float[] out = new float[1];
        Players.as(slot, mc -> out[0] = HaloClientState.zoomFactor);
        return out[0];
    }

    private static int seat(int slot) {
        int[] out = new int[1];
        Players.as(slot, mc -> out[0] = HaloInputHandler.seatIndex(mc));
        return out[0];
    }
}
