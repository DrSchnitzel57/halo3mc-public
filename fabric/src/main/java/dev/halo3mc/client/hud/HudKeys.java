package dev.halo3mc.client.hud;

import dev.halo3mc.client.Halo3Client;
import dev.halo3mc.client.HaloInputHandler;
import dev.halo3mc.client.input.Gamepad;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;

/** Puts the player's own keys, or the buttons of his own controller, where Halo's messages have those of an Xbox. */
public final class HudKeys {
    private HudKeys() {
    }

    public static String fill(String text) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            KeyMapping key = c < '\ue400' || c > '\ue4ff' && c != '\ue101' && c != '\ue102' ? null : key(c);
            if (key != null) {
                String on = Gamepad.inUse() ? Gamepad.label(key) : null;
                out.append('[').append(on != null ? on : key.getTranslatedKeyMessage().getString()).append(']');
            } else {
                out.append(c);
            }
        }
        return out.toString();
    }

    private static KeyMapping key(char button) {
        var o = Minecraft.getInstance().options;
        return switch (button) {
            case '\ue443' -> o.keyJump;
            case '\ue45f' -> o.keyDrop;
            case '\ue445', '\ue45e' -> HaloInputHandler.haloControlsActive(Minecraft.getInstance()) || HaloInputHandler.offered(Minecraft.getInstance()) ? o.keyInventory : o.keyUse;
            case '\ue446' -> Halo3Client.RELOAD_KEY;
            case '\ue447' -> Halo3Client.MELEE_KEY;
            case '\ue449' -> Halo3Client.GRENADE_KEY;
            case '\ue4f0' -> Halo3Client.GRENADE_NEXT_KEY; // ours: Halo has no button for it
            case '\ue44a' -> o.keyAttack;
            case '\ue44d' -> o.keyShift;
            case '\ue44e' -> o.keyUse;
            default -> null;
        };
    }
}
