package online;

import dev.halo3mc.HaloComponents;
import dev.halo3mc.HaloNetworking.VehicleActionPayload;
import dev.halo3mc.HaloSpartanMode;
import dev.halo3mc.client.story.CutsceneScreen;
import dev.halo3mc.client.story.Talks;
import java.io.File;
import java.util.Locale;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.gui.screens.ConnectScreen;
import net.minecraft.client.gui.screens.DisconnectedScreen;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.multiplayer.resolver.ServerAddress;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/** One of two real games that play together on a real server: goes there by itself and does what the server's script says. */
public final class Friend implements ClientModInitializer {

    private static final String WHERE = System.getProperty("online.at", "127.0.0.1:25599");
    private static final long GIVES_UP = System.currentTimeMillis() + 1000L * 60 * Integer.getInteger("online.minutes", 20);

    private long next;
    private boolean been, over;
    private int comesBack = -1;
    /** Whom he keeps in his sights, and for how many ticks he still pulls. */
    private int aims = -1, pulls;
    private int walks;
    private int leaves;
    private int waits;
    /** How the thing he watches moves in his own game. */
    private int watched = -1, ticks, halts, leaps;
    private double before = -1.0, last = -1.0;

    @Override
    public void onInitializeClient() {
        ClientPlayNetworking.registerGlobalReceiver(Words.Ask.TYPE, (ask, context) -> {
            String says;
            try {
                says = does(Minecraft.getInstance(), ask.what().split(" "));
            } catch (RuntimeException e) {
                says = "wrong " + e;
            }
            if (Minecraft.getInstance().getConnection() != null) {
                ClientPlayNetworking.send(new Words.Answer(ask.number(), says));
            }
        });
        ClientTickEvents.END_CLIENT_TICK.register(this::tick);
    }

    private void tick(Minecraft mc) {
        if (System.currentTimeMillis() > GIVES_UP) {
            say("FAIL", "in-time", "this game was not done after its time");
            System.exit(1);
        }
        if (mc.level == null) {
            outside(mc);
            return;
        }
        been = true;
        if (leaves > 0 && --leaves == 0) {
            mc.schedule(mc::disconnectWithProgressScreen);
            return;
        }
        mc.getFramerateLimitTracker().onInputReceived();
        hold(mc.options.keyUp, walks > 0);
        walks = Math.max(0, walks - 1);
        Entity at = aims < 0 ? null : mc.level.getEntity(aims);
        if (at != null && mc.player != null) {
            // He is a tick further when the shot leaves, and a hand on a mouse turns the view at once, not over a tick.
            Vec3 to = at.position().add(at.getX() - at.xo, at.getBbHeight() * 0.55, at.getZ() - at.zo).subtract(mc.player.getEyePosition());
            mc.player.setYRot((float) Math.toDegrees(Math.atan2(-to.x, to.z)));
            mc.player.setXRot((float) -Math.toDegrees(Math.asin(to.y / to.length())));
            mc.player.yRotO = mc.player.getYRot();
            mc.player.xRotO = mc.player.getXRot();
        }
        hold(mc.options.keyAttack, pulls > 0);
        pulls = Math.max(0, pulls - 1);
        Entity seen = watched < 0 ? null : mc.level.getEntity(watched);
        if (seen != null) {
            double now = Math.hypot(seen.getX() - seen.xo, seen.getZ() - seen.zo);
            if (before > 0.05 && now > 0.05) {
                ticks++;
                halts += last < 0.55 * Math.min(before, now) ? 1 : 0;
                leaps += last > 1.6 * Math.max(before, now) ? 1 : 0;
            }
            before = last;
            last = now;
        }
    }

    /** At the title: he goes to the server, and once he was told that it is over he goes home. */
    private void outside(Minecraft mc) {
        if (over) {
            mc.stop();
            return;
        }
        boolean refused = mc.gui.screen() instanceof DisconnectedScreen;
        if (refused && Words.pretends) {
            String says = mc.gui.screen().getNarrationMessage().getString().replace('\n', ' ');
            say(says.contains("different versions of Halo 3.5") ? "PASS" : "FAIL", "other-version-is-told", says);
            Words.pretends = false;
        }
        boolean waits = mc.gui.screen() instanceof ConnectScreen; // whoever asks again throws himself out
        if (mc.gui.overlay() != null || mc.gui.screen() == null || System.currentTimeMillis() < next + (waits ? 80_000L : 0L)) {
            return;
        }
        if (refused) {
            System.out.println("[online] refused: " + mc.gui.screen().getNarrationMessage().getString().replace('\n', ' '));
        }
        next = System.currentTimeMillis() + 8000L;
        ServerData server = new ServerData("Test", WHERE, ServerData.Type.OTHER);
        ConnectScreen.startConnecting(new TitleScreen(), mc, ServerAddress.parseString(WHERE), server, false, null);
    }

    private static void hold(KeyMapping key, boolean down) {
        if (key.isDown() != down) {
            key.setDown(down);
        }
    }

    private static void say(String how, String what, String more) {
        System.out.println("[online] CHECK " + how + " " + what + ": " + more);
    }

    private static String at(Vec3 p) {
        return String.format(Locale.ROOT, "%.3f %.3f %.3f", p.x, p.y, p.z);
    }

    private String does(Minecraft mc, String[] w) {
        switch (w[0]) {
            case "who" -> {
                Entity e = mc.level.getEntity(Integer.parseInt(w[1]));
                return !(e instanceof net.minecraft.world.entity.player.Player p) ? "nobody" : HaloSpartanMode.isOn(p) + " " + HaloSpartanMode.who(p);
            }
            case "where" -> {
                Entity e = mc.level.getEntity(Integer.parseInt(w[1]));
                return e == null ? "nowhere" : at(e.position());
            }
            case "me" -> {
                return at(mc.player.position()) + " " + mc.player.isAlive() + " " + (mc.player.getVehicle() == null ? -1 : mc.player.getVehicle().getId());
            }
            case "aim" -> {
                aims = Integer.parseInt(w[1]);
                return "";
            }
            case "fire" -> {
                pulls = Integer.parseInt(w[1]);
                return "";
            }
            case "sees" -> { // what is in front of his barrel, for when shots go astray
                Entity e = mc.level.getEntity(Integer.parseInt(w[1]));
                var c = dev.halo3mc.arms.Paths.of(mc.level, mc.player).meet(null, mc.player.getEyePosition(), mc.player.getEyePosition().add(mc.player.getLookAngle().scale(60.0)));
                return "stands at " + at(mc.player.position()) + " and looks " + at(mc.player.getLookAngle()) + ", he is " + (e == null ? "gone" : "at " + at(e.position()) + " alive " + e.isAlive())
                    + ", in the way " + (c == null ? "nothing" : c.entity() == null ? "a wall at " + at(c.at()) : c.entity().getId() + "") + ", screen " + mc.gui.screen() + ", " + mc.getFps() + " pictures a second";
            }
            case "struck" -> {
                return String.valueOf(Words.struck);
            }
            case "pictures" -> {
                return String.valueOf(mc.getFps());
            }
            case "fired" -> {
                var state = mc.player.getMainHandItem().get(HaloComponents.WEAPON_STATE);
                return state == null ? "0" : String.valueOf(state.shots());
            }
            case "walk" -> {
                walks = Integer.parseInt(w[1]);
                return "";
            }
            case "mount" -> {
                ClientPlayNetworking.send(new VehicleActionPayload("mount", Integer.parseInt(w[1])));
                return "";
            }
            case "dismount" -> {
                ClientPlayNetworking.send(new VehicleActionPayload("dismount", -1));
                return "";
            }
            case "watch" -> {
                watched = Integer.parseInt(w[1]);
                ticks = halts = leaps = 0;
                before = last = -1.0;
                return "";
            }
            case "watched" -> {
                return ticks + " " + halts + " " + leaps;
            }
            case "scene" -> {
                return mc.gui.screen() instanceof CutsceneScreen s ? s.sceneId() + " " + s.begun() + " " + String.format(Locale.ROOT, "%.3f", s.progress()) : "none";
            }
            case "shaders" -> {
                return dev.halo3mc.client.Compat.irisShaderPackActive() + ", " + mc.getFps() + " pictures a second on "
                    + com.mojang.blaze3d.systems.RenderSystem.getDevice().getDeviceInfo().backendName();
            }
            case "lines" -> {
                return String.valueOf(Talks.count());
            }
            case "respawn" -> {
                mc.player.respawn();
                return "";
            }
            case "picture" -> {
                File to = new File(mc.gameDirectory, w[1] + ".png");
                Screenshot.takeScreenshot(mc.gameRenderer.mainRenderTarget(), image -> Thread.startVirtualThread(() -> {
                    try (image) {
                        image.writeToFile(to.toPath());
                    } catch (java.io.IOException e) {
                        System.out.println("[online] no picture " + e);
                    }
                }));
                return "";
            }
            case "leave" -> {
                next = System.currentTimeMillis() + 1000L * Integer.parseInt(w[1]);
                leaves = 3; // his answer has to get out first
                return "";
            }
            case "pretend" -> {
                Words.pretends = true;
                return "";
            }
            case "over" -> {
                over = true;
                return "";
            }
            default -> {
                return "what?";
            }
        }
    }
}
