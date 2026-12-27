package dev.halo3mc.client.mission;

import dev.halo3mc.client.fx.FxPlace;
import dev.halo3mc.client.hud.HudFrontier;
import dev.halo3mc.client.sound.HaloSound;
import dev.halo3mc.client.sound.Noises;
import dev.halo3mc.client.sound.Score;
import dev.halo3mc.mission.MissionNet;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;

/** Has the scripts of a level heard and read. */
public final class MissionClient {
    private MissionClient() {
    }

    public static void init() {
        ClientPlayNetworking.registerGlobalReceiver(MissionNet.Cue.TYPE, (cue, context) -> cue(cue));
    }

    private static void cue(MissionNet.Cue c) {
        switch (c.what()) {
            case "music" -> Score.tell(c.which(), true);
            case "quiet" -> Score.tell(c.which(), false);
            case "title" -> {
                String[] words = c.which().split("\n", 2);
                HudFrontier.title(words[0], words.length > 1 ? words[1] : "");
            }
            case "sky" -> dev.halo3mc.client.map.Maps.clear(c.which());
            case "flock" -> Flocks.INSTANCE.tell(c.which(), c.much());
            case "aim" -> HudFrontier.title("New objective", c.which());
            case "sound" -> {
                Minecraft mc = Minecraft.getInstance();
                Entity from = c.where() < 0 || mc.level == null ? null : mc.level.getEntity(c.where());
                FxPlace place = from == null ? HaloSound.at(0.0, 0.0, 0.0) : HaloSound.at(from.getX(), from.getEyeY(), from.getZ());
                HaloSound.play(c.which(), place, c.much(), from == null || from == mc.player, c.where());
            }
            // What comes over the radio is in one's own ear.
            case "radio" -> HaloSound.play(Noises.RADIO + c.which(), HaloSound.at(0.0, 0.0, 0.0), c.much(), true, c.where());
            case "words" -> {
                if (Minecraft.getInstance().options.showSubtitles().get()) {
                    String[] words = c.which().split("\n", 2);
                    HudFrontier.says(words[0], words[1], c.much());
                }
            }
            default -> { }
        }
    }
}
