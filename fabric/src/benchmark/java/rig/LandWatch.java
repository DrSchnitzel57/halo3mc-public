package rig;

import dev.halo3mc.HaloShields;
import dev.halo3mc.client.Compat;
import dev.halo3mc.client.Looks;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;

/**
 * Ordinary Minecraft land through a day, with Halo's sun and without it: how fast both are, and pictures of each. Then somebody hidden and
 * somebody with too much shield walk about, which has to stay on their bodies, with a shader pack too. {@code -Drig.land=true}.
 */
final class LandWatch {
    /** Something that is done, so many ticks after what came before it; what it returns is measured from then on. */
    private record Step(int after, Supplier<Benchmark> what) { }

    private final Deque<Step> steps = new ArrayDeque<>();
    private int ticks;
    private boolean walks, turns;

    static boolean wanted() {
        return Boolean.getBoolean("rig.land");
    }

    private void then(int wait, Runnable what) {
        steps.add(new Step(wait, () -> {
            what.run();
            return null;
        }));
    }

    private static void command(String what) {
        var server = Minecraft.getInstance().getSingleplayerServer();
        server.execute(() -> server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), what));
    }

    private void picture(int wait, String name) {
        then(wait, () -> BotWatch.picture(Minecraft.getInstance(), name));
    }

    LandWatch() {
        then(1, () -> {
            for (String rule : new String[] {"advance_time", "advance_weather", "spawn_mobs"}) {
                command("gamerule " + rule + " false");
            }
            command("time set 2500");
            command("weather clear");
            command("gamemode survival @a");
            command("effect give @a resistance infinite 4 true");
        });
        then(400, () -> System.out.println("[rig] land, shader pack: " + Compat.irisShaderPackActive()));
        for (boolean on : new boolean[] {true, false, true, false}) { // twice each, so that whatever warms up does not count for one of them
            then(20, () -> {
                Looks.daylight(on);
                turns = true;
            });
            steps.add(new Step(60, () -> {
                System.out.println("[rig] measuring land with " + (on ? "Halo's sun" : "Minecraft's light"));
                return new Benchmark(10.0);
            }));
            then(230, () -> turns = false);
            picture(5, "land-morning-" + (on ? "halo" : "minecraft"));
        }
        then(10, () -> Looks.daylight(true));
        for (String[] hour : new String[][] {{"7000", "noon"}, {"11700", "evening"}, {"18000", "night"}}) {
            then(10, () -> command("time set " + hour[0]));
            picture(60, "land-" + hour[1]);
        }
        then(10, () -> {
            command("time set 4000");
            command("execute as @p at @s positioned ^ ^ ^7 run spawn elite 2");
            command("effect give @e[type=!minecraft:player,distance=..80] resistance infinite 4 true");
        });
        then(60, () -> {
            command("effect give @e[type=!minecraft:player] invisibility infinite 0 true");
            var mc = Minecraft.getInstance();
            var id = mc.player.getUUID();
            mc.getSingleplayerServer().execute(() -> HaloShields.over(id, HaloShields.full(id) * 3.0f));
        });
        for (int i = 0; i < 4; i++) {
            then(20, () -> walks = turns = true);
            picture(25, "land-shield-" + i);
            then(5, () -> walks = turns = false);
        }
        then(10, () -> {
            command("effect clear @e[type=!minecraft:player] invisibility");
            command("effect give @a invisibility infinite 0 true");
        });
        for (int i = 0; i < 4; i++) {
            then(20, () -> walks = turns = true);
            picture(25, "land-hidden-" + i);
            then(5, () -> walks = turns = false);
        }
        then(40, () -> Minecraft.getInstance().stop());
    }

    Benchmark tick(Minecraft mc) {
        if (mc.player == null || mc.gui.overlay() != null || steps.isEmpty()) {
            return null;
        }
        mc.getFramerateLimitTracker().onInputReceived();
        mc.options.keyUp.setDown(walks);
        if (turns) {
            mc.player.setYRot(mc.player.getYRot() + 1.5f);
        }
        if (++ticks < steps.peek().after()) {
            return null;
        }
        ticks = 0;
        return steps.poll().what().get();
    }
}
