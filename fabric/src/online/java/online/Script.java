package online;

import dev.halo3mc.HaloSettings;
import dev.halo3mc.HaloSpartanMode;
import dev.halo3mc.combat.HaloWeapons;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.story.Story;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import io.netty.buffer.ByteBuf;
import io.netty.channel.Channel;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import net.fabricmc.api.DedicatedServerModInitializer;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.Connection;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** A server of its own, and two games of two friends on it: everything they do together, as it is here and as each of them sees it. */
public final class Script implements DedicatedServerModInitializer {
    private static final String ONE = "One", TWO = "Two";
    private static final Vec3 HOME = new Vec3(0.5, -60.0, 0.5);
    private final Map<Integer, CompletableFuture<String>> asked = new ConcurrentHashMap<>();
    private final Map<String, AtomicLong> sent = new ConcurrentHashMap<>(), heard = new ConcurrentHashMap<>();
    private MinecraftServer server;
    private int number, failed, passed;
    /** Somebody who runs to and fro, how far along he is, and how often a shot has met him. */
    private volatile HaloMobEntity runner;
    private volatile double pace;
    private int steps;
    private volatile int hits;

    @Override
    public void onInitializeServer() {
        ServerPlayNetworking.registerGlobalReceiver(Words.Answer.TYPE, (answer, context) -> {
            CompletableFuture<String> f = asked.remove(answer.number());
            if (f != null) {
                f.complete(answer.says());
            }
        });
        ServerLivingEntityEvents.AFTER_DAMAGE.register((who, source, dealt, taken, blocked) -> {
            if (who == runner && source.getEntity() instanceof ServerPlayer) {
                hits++;
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(s -> {
            HaloMobEntity r = runner;
            if (r != null && r.isAlive()) {
                r.setHealth(r.getMaxHealth());
                double way = steps++ * pace % 32.0;
                r.setPos(HOME.x + (way < 16.0 ? way - 8.0 : 24.0 - way), HOME.y, HOME.z + 16.0);
            }
        });
        ServerLifecycleEvents.SERVER_STARTED.register(s -> {
            server = s;
            Thread t = new Thread(this::plays, "online script");
            t.setDaemon(true);
            t.start();
        });
    }

    // ------------------------------------------------------------------ the script

    private void plays() {
        try {
            HaloSettings.set(HaloSettings.Rule.NATURAL_SPAWNS, false);
            command("gamerule spawn_mobs false");
            until("one-comes-in", 400, () -> player(ONE) != null);
            pause(6.0);
            command("tp One 0.5 -60 0.5 0 0");
            command("gamemode survival One");
            command("item replace entity One hotbar.0 with halo3mc:battle_rifle");
            pause(2.0);
            check("one-is-the-chief", on(() -> Story.isChief(player(ONE))), "the story waits for him");
            until("two-comes-late", 400, () -> player(TWO) != null);
            pause(6.0);
            command("gamemode survival Two");
            command("tp Two 4.5 -60 0.5 0 0");
            command("item replace entity Two hotbar.0 with halo3mc:battle_rifle");
            pause(2.0);
            if (java.nio.file.Files.exists(java.nio.file.Path.of("shaders"))) {
                shaders();
            } else {
                together();
                shooting();
                riding();
                scene();
                dying();
                leaving();
                crowd();
                otherVersion();
            }
        } catch (Throwable e) {
            check("script", false, String.valueOf(e));
            e.printStackTrace();
        }
        System.out.println("[online] Script complete: " + passed + " checks passed, " + failed + " failed");
        for (String who : new String[] {ONE, TWO}) {
            try {
                ask(who, "over");
            } catch (RuntimeException e) {
                System.out.println("[online] " + who + " is not there any more");
            }
        }
        pause(1.0);
        server.halt(false);
    }

    /** One has a shader pack: he sees Two run, a Warthog and a scene, and nothing of ours falls over it. */
    private void shaders() {
        String with = ask(ONE, "shaders");
        check("one-has-a-shader-pack", with.startsWith("true"), with);
        command("execute positioned 2.5 -60 6.5 rotated 0 0 run summon halo3mc:warthog ~ ~ ~");
        command("tp Two 2.5 -60 3.5 90 0");
        pause(8.0);
        pictures("shaders-1");
        command("effect give Two invisibility 60");
        pause(8.0);
        pictures("shaders-2");
        command("execute as One at @s run halo3 campaign cutscene spire_meeting");
        pause(12.0);
        pictures("shaders-scene");
        check("one-is-still-there", ask(ONE, "me").contains(" true "), ask(ONE, "shaders"));
    }

    private void together() {
        for (String[] pair : new String[][] {{ONE, TWO}, {TWO, ONE}}) {
            int id = on(() -> player(pair[1]).getId());
            check(pair[0] + "-sees-a-chief", ask(pair[0], "who " + id).equals("true SPARTAN"), ask(pair[0], "who " + id));
            near(pair[0] + "-sees-him-in-his-place", ask(pair[0], "where " + id), on(() -> player(pair[1]).position()), 0.2);
        }
        ask(ONE, "watch " + on(() -> player(TWO).getId()));
        command("tp Two 4.5 -60 -14.5 0 0");
        pause(1.0);
        ask(ONE, "watch " + on(() -> player(TWO).getId()));
        ask(TWO, "walk 60");
        pause(3.6);
        smooth("two-walks-evenly-for-one", ask(ONE, "watched"));
        command("tp Two 4.5 -60 0.5 0 0");
        pictures("together");
    }

    /** Until nobody watches anything any more. */
    private void free(int seconds) {
        long until = System.currentTimeMillis() + seconds * 1000L;
        while (System.currentTimeMillis() < until && !(ask(ONE, "scene").equals("none") && ask(TWO, "scene").equals("none"))) {
            pause(1.0);
        }
    }

    private void shooting() {
        free(150);
        command("tp One 0.5 -60 0.5 0 0"); // the scene has put both in one place, where each would only shoot the other
        command("tp Two 4.5 -60 0.5 0 0");
        ServerLevel level = server.overworld();
        for (double fast : new double[] {0.0, 0.14, 0.28}) {
            on(() -> {
                pace = fast;
                steps = 28;
                hits = 0;
                HaloMobEntity r = HaloWeapons.spawnFaction(level, "brute", HOME.add(0.0, 0.0, 16.0));
                r.setNoAi(true);
                runner = r;
                return null;
            });
            pause(1.5);
            for (String who : new String[] {ONE, TWO}) {
                command("item replace entity " + who + " hotbar.0 with halo3mc:battle_rifle");
                ask(who, "aim " + on(() -> runner.getId()));
                pause(0.6);
                on(() -> hits = 0);
                int before = Integer.parseInt(ask(who, "fired")), struck = Integer.parseInt(ask(who, "struck"));
                ask(who, "fire 50");
                pause(1.0);
                String sees = ask(who, "sees " + on(() -> runner.getId()));
                pause(3.0);
                int shots = Integer.parseInt(ask(who, "fired")) - before, met = on(() -> hits);
                struck = Integer.parseInt(ask(who, "struck")) - struck;
                ask(who, "aim -1");
                String what = who + "-hits-" + (fast == 0.0 ? "who-stands" : fast < 0.2 ? "who-walks" : "who-runs");
                // How well this one aims depends on how evenly the runner comes along; what he saw strike has to count in any case.
                check(what, shots >= 6 && struck >= 1 && met * 10 >= struck * 9 && (fast > 0.2 || met * 10 >= shots * 7), "he saw " + struck + " strike, " + met + " of " + shots + " shots met him; " + who + " " + sees + "; here at " + on(() -> runner.position() + " with " + runner.getHealth()));
            }
            on(() -> {
                runner.discard();
                runner = null;
                return null;
            });
        }
    }

    private void riding() {
        command("tp One 0.5 -60 0.5 0 0");
        command("tp Two 4.5 -60 0.5 0 0");
        command("execute positioned 2.5 -60 4.5 rotated 0 0 run summon halo3mc:warthog ~ ~ ~");
        pause(2.0);
        HaloVehicleEntity hog = on(() -> server.overworld().getEntitiesOfClass(HaloVehicleEntity.class, new AABB(-20, -64, -20, 20, -40, 20)).getFirst());
        ask(ONE, "mount " + hog.getId());
        pause(2.0);
        ask(TWO, "mount " + hog.getId());
        pause(2.0);
        int one = on(() -> hog.crew().seat(player(ONE))), two = on(() -> hog.crew().seat(player(TWO)));
        check("both-ride", one == 0 && two > 0, "One sits on " + one + ", Two on " + two);
        ask(TWO, "watch " + hog.getId());
        Vec3 from = on(hog::position);
        ask(ONE, "walk 70");
        pause(3.2);
        String even = ask(TWO, "watched");
        int pictures = Integer.parseInt(ask(TWO, "pictures"));
        pause(2.5);
        double far = on(hog::position).distanceTo(from);
        check("one-drives", far > 8.0, "it went " + far + " blocks");
        if (pictures >= 22) { // below that two ticks go by at once, and news comes in heaps
            smooth("two-is-driven-evenly", even);
        } else {
            System.out.println("[online] two is driven, at " + pictures + " pictures a second: " + even);
        }
        for (int i = 0; i < 40 && on(() -> hog.getDeltaMovement().length()) > 0.01; i++) {
            pause(0.25);
        }
        pause(0.5);
        for (String who : new String[] {ONE, TWO}) {
            near(who + "-sees-it-where-it-is", ask(who, "where " + hog.getId()), on(hog::position), 0.6);
        }
        pictures("warthog");
        ask(TWO, "dismount");
        pause(2.0);
        check("two-gets-out", on(() -> player(TWO).getVehicle() == null && player(ONE).getVehicle() == hog), "only he");
        ask(ONE, "dismount");
        pause(2.0);
        on(() -> {
            hog.discard();
            return null;
        });
        command("tp One 0.5 -60 0.5 0 0");
        command("tp Two 4.5 -60 0.5 0 0");
        pause(1.0);
    }

    private void scene() {
        command("execute as One at @s run halo3 campaign cutscene spire_meeting");
        pause(6.0);
        String[] one = ask(ONE, "scene").split(" "), two = ask(TWO, "scene").split(" ");
        boolean both = one.length == 3 && two.length == 3 && one[0].equals(two[0]) && one[1].equals("true") && two[1].equals("true");
        check("both-watch-it", both, String.join(" ", one) + " and " + String.join(" ", two));
        if (both) {
            check("at-the-same-moment", Math.abs(Double.parseDouble(one[2]) - Double.parseDouble(two[2])) < 0.04, one[2] + " and " + two[2]);
        }
        pictures("scene");
        free(120);
        check("it-ends-for-both", ask(ONE, "scene").equals("none") && ask(TWO, "scene").equals("none"), "and they are back");
    }

    private void dying() {
        command("tp One 0.5 -60 0.5 0 0");
        command("tp Two 60.5 -60 0.5 0 0");
        command("give Two diamond 7");
        pause(1.0);
        command("kill Two");
        pause(1.5);
        check("two-is-dead", ask(TWO, "me").contains(" false "), ask(TWO, "me"));
        check("one-lives", ask(ONE, "me").contains(" true "), ask(ONE, "me"));
        ask(TWO, "respawn");
        until("two-comes-back-beside-one", 25, () -> player(TWO) != null && player(TWO).isAlive() && player(TWO).distanceTo(player(ONE)) < 6.0f);
        pause(1.0);
        check("with-all-he-had", on(() -> diamonds(TWO)) == 7, on(() -> diamonds(TWO)) + " diamonds");
        near("and-knows-where-he-is", ask(TWO, "me"), on(() -> player(TWO).position()), 0.6);
    }

    private void leaving() {
        on(() -> {
            HaloSpartanMode.choose(player(TWO), HaloSpartanMode.Appearance.ELITE);
            return null;
        });
        pause(0.5);
        ask(TWO, "leave 4");
        until("two-leaves", 20, () -> player(TWO) == null);
        check("one-plays-on", ask(ONE, "me").contains(" true "), ask(ONE, "me"));
        until("two-comes-again", 90, () -> player(TWO) != null);
        pause(5.0);
        check("with-his-things", on(() -> diamonds(TWO)) == 7, on(() -> diamonds(TWO)) + " diamonds");
        String who = ask(ONE, "who " + on(() -> player(TWO).getId()));
        check("still-an-elite", who.equals("true ELITE"), who);
        on(() -> {
            HaloSpartanMode.choose(player(TWO), HaloSpartanMode.Appearance.SPARTAN);
            return null;
        });
    }

    /** What a large fight costs on the way to each of them. */
    private void crowd() {
        command("tp One 0.5 -60 0.5 0 0");
        command("tp Two 4.5 -60 0.5 0 0");
        command("effect give @a resistance infinite 4 true");
        pause(1.0);
        traffic("nobody else is there", 8.0);
        command("execute positioned 0.5 -60 14.5 run spawn marine 10");
        command("execute positioned 0.5 -60 40.5 run spawn brute 8");
        command("execute positioned 14.5 -60 40.5 run spawn grunt 10");
        pause(4.0);
        int there = on(() -> server.overworld().getEntitiesOfClass(HaloMobEntity.class, new AABB(-90, -70, -90, 90, 0, 130)).size());
        check("spawn-works-on-a-server", there >= 20, there + " are there");
        pictures("crowd");
        double worst = traffic(there + " in a fight", 15.0);
        check("a-fight-fits-through-a-home-connection", worst < 400.0, String.format(Locale.ROOT, "%.0f kB a second at most", worst));
        double tick = server.getAverageTickTimeNanos() / 1.0e6;
        check("the-server-keeps-up", tick < 45.0, String.format(Locale.ROOT, "%.1f ms a tick", tick));
        on(() -> {
            server.overworld().getEntitiesOfClass(HaloMobEntity.class, new AABB(-200, -80, -200, 200, 60, 200)).forEach(Entity::discard);
            return null;
        });
    }

    private void otherVersion() {
        ask(TWO, "pretend");
        ask(TWO, "leave 1");
        until("two-leaves-for-another-version", 20, () -> player(TWO) == null);
        until("and-comes-with-the-right-one", 90, () -> player(TWO) != null);
        pause(3.0);
    }

    // ------------------------------------------------------------------ what it is made of

    private double traffic(String when, double seconds) {
        for (String who : new String[] {ONE, TWO}) {
            count(who);
        }
        pause(0.5);
        sent.values().forEach(a -> a.set(0));
        heard.values().forEach(a -> a.set(0));
        pause(seconds);
        double worst = 0.0;
        for (String who : new String[] {ONE, TWO}) {
            double down = sent.get(who).get() / 1000.0 / seconds, up = heard.get(who).get() / 1000.0 / seconds;
            System.out.println("[online] TRAFFIC " + when + ": " + who + String.format(Locale.ROOT, " gets %.1f kB a second and sends %.1f", down, up));
            worst = Math.max(worst, down);
        }
        return worst;
    }

    /** Counts whatever goes through somebody's cable, as it is there: packed. */
    private void count(String who) {
        if (sent.containsKey(who) && channel(who).pipeline().get("online-count") != null) {
            return;
        }
        AtomicLong out = sent.computeIfAbsent(who, w -> new AtomicLong()), in = heard.computeIfAbsent(who, w -> new AtomicLong());
        channel(who).pipeline().addFirst("online-count", new ChannelDuplexHandler() {
            @Override
            public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise) throws Exception {
                out.addAndGet(msg instanceof ByteBuf b ? b.readableBytes() : 0);
                super.write(ctx, msg, promise);
            }

            @Override
            public void channelRead(ChannelHandlerContext ctx, Object msg) throws Exception {
                in.addAndGet(msg instanceof ByteBuf b ? b.readableBytes() : 0);
                super.channelRead(ctx, msg);
            }
        });
    }

    private Channel channel(String who) {
        return on(() -> {
            try {
                Connection line = find(player(who).connection, Connection.class);
                return find(line, Channel.class);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException(e);
            }
        });
    }

    private static <T> T find(Object in, Class<T> what) throws ReflectiveOperationException {
        for (Class<?> c = in.getClass(); c != null; c = c.getSuperclass()) {
            for (Field f : c.getDeclaredFields()) {
                if (what.isAssignableFrom(f.getType())) {
                    f.setAccessible(true);
                    return what.cast(f.get(in));
                }
            }
        }
        throw new NoSuchFieldException(what + " in " + in.getClass());
    }

    private int diamonds(String who) {
        return player(who).getInventory().countItem(net.minecraft.world.item.Items.DIAMOND);
    }

    private ServerPlayer player(String name) {
        return server.getPlayerList().getPlayers().stream().filter(p -> p.getGameProfile().name().equals(name)).findFirst().orElse(null);
    }

    private <T> T on(Supplier<T> what) {
        return server.submit(what).join();
    }

    private void command(String what) {
        on(() -> {
            server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), what);
            return null;
        });
    }

    private String ask(String who, String what) {
        int n = ++number;
        CompletableFuture<String> answer = new CompletableFuture<>();
        asked.put(n, answer);
        on(() -> {
            ServerPlayNetworking.send(player(who), new Words.Ask(n, what));
            return null;
        });
        try {
            return answer.get(30, TimeUnit.SECONDS);
        } catch (Exception e) {
            throw new IllegalStateException(who + " does not answer to " + what, e);
        }
    }

    private void pictures(String name) {
        ask(ONE, "picture " + name + "-one");
        ask(TWO, "picture " + name + "-two");
        pause(0.5);
    }

    private void smooth(String what, String watched) {
        int[] n = Arrays.stream(watched.split(" ")).mapToInt(Integer::parseInt).toArray();
        check(what, n[0] > 20 && n[1] * 100 <= n[0] * 8 && n[2] * 100 <= n[0] * 8, "halted " + n[1] + " times and leapt " + n[2] + " times in " + n[0] + " ticks");
    }

    private void near(String what, String seen, Vec3 real, double most) {
        String[] n = seen.split(" ");
        double far = n.length < 3 ? 1.0e9 : new Vec3(Double.parseDouble(n[0]), Double.parseDouble(n[1]), Double.parseDouble(n[2])).distanceTo(real);
        check(what, far <= most, String.format(Locale.ROOT, "%.3f blocks off", far));
    }

    private void until(String what, int seconds, BooleanSupplier so) {
        long until = System.currentTimeMillis() + seconds * 1000L;
        while (System.currentTimeMillis() < until) {
            if (on(so::getAsBoolean)) {
                check(what, true, "after " + (seconds - (until - System.currentTimeMillis()) / 1000L) + " s");
                return;
            }
            pause(0.25);
        }
        check(what, false, "not after " + seconds + " s");
        throw new IllegalStateException("cannot go on after " + what);
    }

    private void check(String what, boolean so, String more) {
        if (so) {
            passed++;
        } else {
            failed++;
        }
        System.out.println("[online] CHECK " + (so ? "PASS " : "FAIL ") + what + ": " + more);
    }

    private static void pause(double seconds) {
        try {
            Thread.sleep((long) (seconds * 1000.0));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
