package dev.halo3mc;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.fabricmc.fabric.api.attachment.v1.AttachmentRegistry;
import net.fabricmc.fabric.api.attachment.v1.AttachmentType;
import net.minecraft.resources.Identifier;
import net.minecraft.world.level.GameType;
import dev.halo3mc.combat.HaloWeapons;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

/** One opportunity per new Survival profile. Only outstanding counts survive a full inventory. */
public final class HaloStarterKit {
    private HaloStarterKit() {
    }

    record Owed(int rifle, int magnum, int frags) {
        static final Owed NONE = new Owed(0, 0, 0);
        static final Owed KIT = new Owed(1, 1, 2);
        static final Codec<Owed> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.intRange(0, 1).fieldOf("rifle").forGetter(Owed::rifle),
                Codec.intRange(0, 1).fieldOf("magnum").forGetter(Owed::magnum),
                Codec.intRange(0, 2).fieldOf("frags").forGetter(Owed::frags)
        ).apply(i, Owed::new));

        static Owed initial(boolean loaded, boolean eligible) {
            return !loaded && eligible ? KIT : NONE;
        }

        static Owed afterDeath(boolean keepInventory, boolean eligible) {
            return !keepInventory && eligible ? KIT : NONE;
        }

        Owed reconcile(int r, int m, int f) {
            return new Owed(Math.min(rifle, Math.max(0, 1 - r)),
                    Math.min(magnum, Math.max(0, 1 - m)), Math.min(frags, Math.max(0, 2 - f)));
        }
    }

    private static final AttachmentType<Boolean> LOADED = AttachmentRegistry.<Boolean>builder()
            .buildAndRegister(Identifier.fromNamespaceAndPath("halo3mc", "loaded_profile"));
    // Transient, deliberately NOT copied to the next body.
    private static final AttachmentType<Boolean> RESPAWN_HANDLED = AttachmentRegistry.<Boolean>builder()
            .buildAndRegister(Identifier.fromNamespaceAndPath("halo3mc", "starter_respawn_handled"));
    private static final AttachmentType<Owed> OWED = AttachmentRegistry.<Owed>builder()
            .persistent(Owed.CODEC).copyOnDeath()
            .buildAndRegister(Identifier.fromNamespaceAndPath("halo3mc", "starter_owed"));

    public static void markLoaded(ServerPlayer player) {
        player.setAttached(LOADED, true);
    }

    /** Whether he has been in this world before. */
    public static boolean returns(ServerPlayer player) {
        return player.hasAttached(LOADED);
    }

    static void init() {
        // Fabric calls AFTER_RESPAWN at PlayerList.respawn's tail, after inventory restoration.
        net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents.AFTER_RESPAWN.register((old, player, alive) -> {
            if (alive || old == player || player.hasAttached(RESPAWN_HANDLED)) return;
            player.setAttached(RESPAWN_HANDLED, true);
            boolean keep = dev.halo3mc.arena.Arenas.keeps(old) || player.level().getGameRules().get(
                    net.minecraft.world.level.gamerules.GameRules.KEEP_INVENTORY);
            player.setAttached(OWED, Owed.afterDeath(keep, eligible(player) && !old.isSpectator()));
            deliver(player);
        });
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (server.getTickCount() % 20 != 0) return;
            for (ServerPlayer player : server.getPlayerList().getPlayers()) deliver(player);
        });
    }

    private static boolean eligible(ServerPlayer player) {
        return HaloSettings.starterKit() && player.gameMode() == GameType.SURVIVAL
                && !dev.halo3mc.match.Matches.plays(player);
    }

    public static void giveIfNeeded(ServerPlayer player) {
        if (!player.hasAttached(OWED)) {
            Owed first = Owed.initial(player.hasAttached(LOADED), eligible(player));
            player.setAttached(OWED, first);
            if (first == Owed.KIT) {
                for (String line : MANUAL_LINES) player.sendSystemMessage(Component.literal(line));
            }
        }
        deliver(player);
    }

    private static void deliver(ServerPlayer player) {
        Owed owed = player.getAttached(OWED);
        if (owed == null || owed.equals(Owed.NONE) || !player.isAlive() || !eligible(player)) return;
        var inv = player.getInventory();
        Owed due = owed.reconcile(inv.countItem(HaloWeapons.get("assault_rifle")),
                inv.countItem(HaloWeapons.get("magnum")), inv.countItem(HaloWeapons.get("frag_grenade")));
        Owed remaining = new Owed(store(player, "assault_rifle", due.rifle()),
                store(player, "magnum", due.magnum()), store(player, "frag_grenade", due.frags()));
        if (!remaining.equals(owed)) player.setAttached(OWED, remaining);
    }

    private static int store(ServerPlayer player, String id, int due) {
        if (due == 0) return 0;
        var inventory = player.getInventory();
        var item = HaloWeapons.get(id);
        int before = inventory.countItem(item);
        inventory.add(new ItemStack(item, due));
        int stored = inventory.countItem(item) - before;
        return due - Math.clamp(stored, 0, due);
    }

    /** The first page for whoever is new here; {@code /halo3 manual} shows it again. */
    public static final java.util.List<String> MANUAL_LINES = java.util.List.of(
            "[halo3] The short of it (/halo3 manual shows this again):",
            "[halo3]  - You are a Spartan. The bar at the top is your shield: five quiet seconds bring it back.",
            "[halo3]  - With a Halo gun in hand: left button fires, right button zooms, R reloads, F hits, G throws a grenade,"
                    + " H picks another kind. With anything else in hand it is plain Minecraft; hold V to dig with a gun in hand.",
            "[halo3]  - C throws the grappling hook, X is the light on your helmet. E gets you into machines and out again; Space brakes, and Ctrl gives a boost to what has one.",
            "[halo3]  - Smoke, towers and lights on the horizon are worth a look. Clear a place out, stand in its middle,"
                    + " and it is yours: Marines, ammunition, a weapon rack and a radio to call for more.",
            "[halo3]  - M shows the places you know: travel to your own, or choose where to come back.",
            "[halo3]  - Fighting earns everything. Ore is welcome at any base's radio, but nobody has to bring it.",
            "[halo3]  - O has Halo's settings. In creative, N opens the Forge: troops, machines and whole battles.");

    /** Says it again. */
    public static void printManual(net.minecraft.commands.CommandSourceStack src) {
        for (String line : MANUAL_LINES) {
            src.sendSystemMessage(Component.literal(line));
        }
    }
}
