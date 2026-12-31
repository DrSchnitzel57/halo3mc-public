package dev.halo3mc.client.hud;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.HaloComponents;
import dev.halo3mc.arms.Arms;
import dev.halo3mc.client.Halo3Client;
import dev.halo3mc.client.HaloClientState;
import dev.halo3mc.client.HaloInputHandler;
import dev.halo3mc.client.arms.Hands;
import dev.halo3mc.client.couch.Seats;
import dev.halo3mc.client.grapple.Tether;
import dev.halo3mc.client.input.Gamepad;
import dev.halo3mc.combat.HaloGrenadeItem;
import dev.halo3mc.combat.HaloWeaponItem;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * One short line the first time a button would help: no lesson, and never the same one twice. It is gone as soon as the button is pressed,
 * and whoever presses it before he is told is never told.
 */
public final class Hints {
    private enum Hint {
        RELOAD("Reload"), MELEE("Melee"), GRENADE("Throw a grenade"), SCOPE("Look through the scope"), HOOK("Throw the grappling hook"),
        LIGHT("Flashlight"), MINING("Hold it to mine with a gun in your hand"), KIND("Other grenades");

        private final String words;

        Hint(String words) {
            this.words = words;
        }

        private KeyMapping key(Minecraft mc) {
            return switch (this) {
                case RELOAD -> Halo3Client.RELOAD_KEY;
                case MELEE -> Halo3Client.MELEE_KEY;
                case GRENADE -> Halo3Client.GRENADE_KEY;
                case SCOPE -> mc.options.keyUse;
                case HOOK -> Halo3Client.GRAPPLE_KEY;
                case LIGHT -> Halo3Client.LIGHT_KEY;
                case MINING -> Halo3Client.MINING_KEY;
                case KIND -> Halo3Client.GRENADE_NEXT_KEY;
            };
        }
    }

    /** Ticks one stays, and how long it is quiet after it; and how often anybody looks whether one is due. */
    private static final int STAYS = 20 * 7, GAP = 20 * 25, LOOKS = 10;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    /** What he does not need to be told any more; null until somebody asks. On a couch only the first player's is kept in the file. */
    private static Set<String> known;
    private static boolean on = true;
    private static Hint now;
    private static int since, rests = 20 * 20, dark;

    private Hints() {
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("halo3mc").resolve("hints.json");
    }

    private static Set<String> known() {
        if (known == null) {
            known = new HashSet<>();
            if (Seats.first() && Files.isRegularFile(file())) {
                try {
                    JsonObject root = GSON.fromJson(Files.readString(file()), JsonObject.class);
                    on = !root.has("on") || root.get("on").getAsBoolean();
                    root.getAsJsonArray("known").forEach(e -> known.add(e.getAsString()));
                } catch (IOException | RuntimeException e) {
                    Halo3Mod.LOGGER.warn("Could not read {}: {}", file(), e.toString());
                }
            }
        }
        return known;
    }

    private static void save() {
        if (!Seats.first()) {
            return;
        }
        JsonObject root = new JsonObject();
        root.addProperty("on", on);
        root.add("known", GSON.toJsonTree(new java.util.TreeSet<>(known())));
        try {
            Files.createDirectories(file().getParent());
            Files.writeString(file(), GSON.toJson(root));
        } catch (IOException e) {
            Halo3Mod.LOGGER.warn("Could not write {}: {}", file(), e.toString());
        }
    }

    public static boolean on() {
        known();
        return on;
    }

    public static void on(boolean is) {
        known();
        on = is;
        now = null;
        save();
    }

    /** All of them once more. */
    public static void again() {
        known().clear();
        on = true;
        save();
    }

    private static void learned(Hint h) {
        if (known().add(h.name().toLowerCase(Locale.ROOT))) {
            save();
        }
        if (now == h) {
            now = null;
            rests = GAP;
        }
    }

    /** Every tick. @return what there is to say, or nothing */
    static String tick(Minecraft mc, LocalPlayer p) {
        if (!on() || known().size() == Hint.values().length) {
            return "";
        }
        for (Hint h : Hint.values()) {
            if (h.key(mc).isDown() && does(h, mc)) {
                learned(h);
            }
        }
        if (now != null) {
            if (++since > STAYS) {
                learned(now);
                return "";
            }
            KeyMapping key = now.key(mc);
            String button = Gamepad.inUse() ? Gamepad.label(key) : key.getTranslatedKeyMessage().getString();
            return button == null || button.isEmpty() ? "" : "[" + button + "] " + now.words;
        }
        if (--rests > 0 || p.tickCount % LOOKS != 0 || !p.isAlive() || p.isSpectator() || p.getVehicle() != null) {
            return "";
        }
        for (Hint h : Hint.values()) {
            if (!known().contains(h.name().toLowerCase(Locale.ROOT)) && wants(h, mc, p)) {
                now = h;
                since = 0;
                break;
            }
        }
        return "";
    }

    /** Whether the button does this just now: some of them are Minecraft's own as well. */
    private static boolean does(Hint h, Minecraft mc) {
        return switch (h) {
            case SCOPE -> HaloClientState.scoped;
            case HOOK -> Tether.out();
            case RELOAD, MELEE, GRENADE, KIND, MINING -> HaloInputHandler.haloControlsActive(mc);
            case LIGHT -> true;
        };
    }

    private static boolean wants(Hint h, Minecraft mc, LocalPlayer p) {
        ItemStack held = p.getMainHandItem();
        HaloComponents.WeaponState gun = held.get(HaloComponents.WEAPON_STATE);
        Arms.Weapon what = held.getItem() instanceof HaloWeaponItem w ? Arms.get().weapon(w.weaponId()) : null;
        return switch (h) {
            case RELOAD -> gun != null && what != null && !what.magazines.isEmpty() && gun.reserve() > 0 && gun.reloadTicks() == 0
                    && gun.ammo() * 4 <= what.magazines.getFirst().loaded;
            case MELEE -> what != null && foes(p, 0.0, 3.4, false) > 0;
            case GRENADE -> what != null && kinds(p) > 0 && foes(p, 7.0, 20.0, false) >= 3;
            case SCOPE -> what != null && what.zooms > 0 && foes(p, 32.0, 110.0, true) > 0;
            case HOOK -> what != null && Tether.ready() >= 1.0f && wall(mc, p);
            case LIGHT -> {
                boolean night = p.level().getMaxLocalRawBrightness(BlockPos.containing(p.getEyePosition())) < 3;
                dark = night ? dark + LOOKS : 0;
                yield dark > 20 * 4;
            }
            case MINING -> what != null && mc.options.keyAttack.isDown() && mc.hitResult instanceof BlockHitResult b && b.getType() == HitResult.Type.BLOCK
                    && b.getLocation().distanceTo(p.getEyePosition()) < 4.5 && !dev.halo3mc.arena.Arenas.apart(p.level()) && foes(p, 0.0, 40.0, false) == 0;
            case KIND -> what != null && kinds(p) > 1 && foes(p, 0.0, 30.0, false) > 0;
        };
    }

    /** How many kinds of grenades he has. */
    private static int kinds(LocalPlayer p) {
        Set<Item> all = new HashSet<>();
        for (int i = 0; i < p.getInventory().getContainerSize(); i++) {
            if (p.getInventory().getItem(i).getItem() instanceof HaloGrenadeItem g) {
                all.add(g);
            }
        }
        return all.size();
    }

    private static int foes(LocalPlayer p, double least, double most, boolean ahead) {
        int n = 0;
        Vec3 look = p.getLookAngle();
        for (Entity e : Minecraft.getInstance().level.entitiesForRendering()) {
            double far = e.distanceTo(p);
            if (far >= least && far <= most && e.isAlive() && Hands.hostile(p, e)
                    && (!ahead || e.position().subtract(p.position()).normalize().dot(look) > 0.95 && p.hasLineOfSight(e))) {
                n++;
            }
        }
        return n;
    }

    /** Whether he stands before something that is too high to jump on, but not for a hook. */
    private static boolean wall(Minecraft mc, LocalPlayer p) {
        Vec3 ahead = p.position().add(Vec3.directionFromRotation(0.0f, p.getYRot()).scale(2.5));
        boolean stands = p.onGround();
        for (int y = 0; y < 5 && stands; y++) {
            stands = !mc.level.getBlockState(BlockPos.containing(ahead.add(0.0, y + 0.5, 0.0))).getCollisionShape(mc.level, BlockPos.containing(ahead.add(0.0, y + 0.5, 0.0))).isEmpty();
        }
        return stands && mc.level.canSeeSky(BlockPos.containing(p.getEyePosition()));
    }
}
