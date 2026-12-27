package dev.halo3mc.arms;

import dev.halo3mc.HaloComponents;
import dev.halo3mc.HaloComponents.WeaponState;
import dev.halo3mc.HaloSpartanMode;
import dev.halo3mc.arms.Arms.Barrel;
import dev.halo3mc.arms.Arms.Hurt;
import dev.halo3mc.arms.Arms.Swing;
import dev.halo3mc.arms.Arms.Weapon;
import dev.halo3mc.combat.HaloDual;
import dev.halo3mc.combat.HaloWeaponItem;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.SwingAnimation;
import net.minecraft.world.phys.Vec3;

/** What players do with their guns, as far as the server is concerned: it counts rounds, heat and blows. */
public final class Guns {
    /** A gun in one hand and what the server knows of it. */
    private static final class Held {
        ItemStack stack = ItemStack.EMPTY;
        Gun gun;
        /** Shots it may have fired by now, going by how fast it can. */
        float allowed;
        float reloading;
        float reloadFor;
        boolean roundsIn;
        boolean wasEmpty;
        float written;
    }

    private static final class Hands {
        final Held right = new Held();
        final Held left = new Held();
        long struck = -100;
        long threw = -100;
        ServerLevel level;
    }

    private static final Map<UUID, Hands> ALL = new HashMap<>();

    private Guns() {
    }

    public static void register() {
        PayloadTypeRegistry.serverboundPlay().register(HandMessage.TYPE, HandMessage.CODEC);
        PayloadTypeRegistry.clientboundPlay().register(ShotEvents.TYPE, ShotEvents.CODEC);
        ServerPlayNetworking.registerGlobalReceiver(HandMessage.TYPE, (message, context) -> receive(context.player(), message));
        ServerTickEvents.END_SERVER_TICK.register(server -> server.getPlayerList().getPlayers().forEach(Guns::tick));
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> forget(handler.player.getUUID()));
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> ALL.clear());
        Shots.register();
    }

    public static void forget(UUID player) {
        ALL.remove(player);
    }

    // ------------------------------------------------------------------ the gun in an item

    /** The gun behind an item, or null for anything else. */
    public static Weapon of(ItemStack stack) {
        Weapon trophy = Trophies.gun(stack);
        return trophy != null ? trophy : stack.getItem() instanceof HaloWeaponItem item ? item.gun() : null;
    }

    /** Fresh from the forge: a full magazine and as many rounds as anyone may carry. */
    public static WeaponState full(ItemStack stack) {
        Weapon w = of(stack);
        var m = w == null ? null : w.magazine();
        return new WeaponState(m == null ? 0 : m.loaded, m == null ? 0 : m.spare, 0f, 0);
    }

    public static WeaponState state(ItemStack stack) {
        WeaponState s = stack.get(HaloComponents.WEAPON_STATE);
        return s != null ? s : full(stack);
    }

    public static boolean bottomless(Player player) {
        return player.hasInfiniteMaterials() || player.level() instanceof ServerLevel && dev.halo3mc.match.Matches.endless(player);
    }

    /** Sets a gun up from what its item says. */
    public static void read(Gun gun, WeaponState s) {
        gun.loaded = s.ammo();
        gun.spare = s.reserve();
        gun.heat = s.heat() / 100.0f * Math.max(0.01f, gun.def.overheatsAt);
        gun.battery = s.battery();
        gun.hot = s.hot();
    }

    private static void write(Held h, int shots) {
        Gun g = h.gun;
        int ticks = h.reloading > 0.0f ? Math.max(1, Math.round(h.reloading * 20.0f)) : 0;
        h.stack.set(HaloComponents.WEAPON_STATE, new WeaponState(g.loaded, g.spare,
                g.def.overheatsAt <= 0.0f ? 0.0f : Math.min(100.0f, g.heat / g.def.overheatsAt * 100.0f), ticks, g.battery, g.hot,
                state(h.stack).shots() + shots));
        h.written = g.heat;
    }

    /** A gun nobody holds cools by itself. */
    public static void cool(ItemStack stack, float seconds) {
        Weapon w = of(stack);
        WeaponState s = state(stack);
        if (w == null || s.heat() <= 0.0f && s.reloadTicks() == 0) {
            return;
        }
        Gun g = new Gun(w, new java.util.Random(0));
        read(g, s);
        g.cool(seconds);
        stack.set(HaloComponents.WEAPON_STATE, new WeaponState(s.ammo(), s.reserve(), g.heat / Math.max(0.01f, w.overheatsAt) * 100.0f, 0,
                s.battery(), g.hot, s.shots()));
    }

    private static Held held(ServerPlayer player, boolean left) {
        Hands hands = ALL.computeIfAbsent(player.getUUID(), id -> new Hands());
        Held h = left ? hands.left : hands.right;
        ItemStack stack = player.getItemInHand(left ? InteractionHand.OFF_HAND : InteractionHand.MAIN_HAND);
        Weapon w = left && !HaloDual.isDualWielding(player) ? null : of(stack);
        if (h.stack != stack || (h.gun == null ? null : h.gun.def) != w) {
            if (h.gun != null && h.reloading > 0.0f && !h.stack.isEmpty()) {
                h.reloading = 0.0f; // putting it away breaks a reload off
                write(h, 0);
            }
            h.stack = stack;
            h.reloading = 0.0f;
            h.gun = w == null ? null : new Gun(w, player.getRandom()::nextInt);
            if (h.gun != null) {
                read(h.gun, state(stack));
                h.written = h.gun.heat;
                if (state(stack).reloadTicks() > 0) {
                    write(h, 0);
                }
            }
            h.allowed = 1.0f;
        }
        if (h.gun != null) {
            WeaponState s = state(stack);
            // Others put rounds in and take them out as well: crates, commands, the same gun picked up again.
            h.gun.loaded = s.ammo();
            h.gun.spare = s.reserve();
            h.gun.battery = s.battery();
            h.gun.bottomless = bottomless(player);
            h.gun.pair = HaloDual.isDualWielding(player);
        }
        return h.gun == null ? null : h;
    }

    // ------------------------------------------------------------------ each tick

    static void tick(ServerPlayer player) {
        Hands hands = ALL.get(player.getUUID());
        if (hands != null && hands.level != player.level()) {
            boolean moved = hands.level != null;
            hands.level = player.level();
            for (Held h : moved ? new Held[] {hands.right, hands.left} : new Held[0]) {
                if (h.gun != null && h.reloading > 0.0f) {
                    h.reloading = 0.0f; // going to another world breaks a reload off, and the gun has to say so
                    write(h, 0);
                }
            }
        }
        for (int side = 0; side < 2; side++) {
            Held h = held(player, side == 1);
            if (h == null) {
                continue;
            }
            Weapon w = h.gun.def;
            boolean cooled = h.gun.cool(0.05f);
            if (!w.barrels.isEmpty()) {
                float most = 0.0f;
                for (Barrel b : w.barrels) {
                    most = Math.max(most, Gun.fastest(b));
                    h.allowed = Math.max(h.allowed, 0.0f);
                }
                h.allowed = Math.min(h.allowed + most * 0.05f * 1.2f, Math.max(6.0f, most * 0.4f));
            }
            boolean told = false;
            if (h.reloading > 0.0f) {
                told = reload(player, h);
            }
            if (told || cooled || Math.abs(h.gun.heat - h.written) > 0.12f || h.written > 0.0f && h.gun.heat <= 0.0f) {
                write(h, 0);
            }
        }
    }

    /** One tick of a reload; true when something changed that others should know. */
    private static boolean reload(ServerPlayer player, Held h) {
        Weapon w = h.gun.def;
        h.reloadFor += 0.05f;
        h.reloading -= 0.05f;
        if (w.magazine().single) {
            boolean news = false;
            if (!h.roundsIn && h.reloadFor >= Moves.oneRoundIn(w)) {
                h.roundsIn = true;
                h.gun.fill();
                news = true;
            }
            float each = Moves.oneRound(w);
            if (h.reloadFor >= each) {
                h.reloadFor -= each;
                h.roundsIn = false;
                h.reloading = h.gun.canReload() ? each + 0.1f : 0.0f;
                news = true;
            }
            return news;
        }
        if (!h.roundsIn && h.reloadFor >= Moves.roundsIn(w, h.wasEmpty, h.gun.pair)) {
            h.roundsIn = true;
            h.gun.fill();
            return true;
        }
        if (h.reloading <= 0.0f) {
            h.reloading = 0.0f;
            return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ what players ask for

    static void receive(ServerPlayer player, HandMessage m) {
        if (!player.isAlive() || player.isSpectator() || !(player.level() instanceof ServerLevel level)) {
            return;
        }
        switch (m.what()) {
            case FIRE -> fire(level, player, m);
            case RELOAD -> startReload(player, m.left());
            case STOP_RELOAD -> {
                Held h = held(player, m.left());
                if (h != null && h.reloading > 0.0f) {
                    h.reloading = 0.0f;
                    write(h, 0);
                }
            }
            case SWING -> player.swing(InteractionHand.MAIN_HAND, SwingAnimation.DEFAULT, false);
            case STRIKE, LUNGE -> strike(level, player, m);
            case WIND_UP -> player.swing(InteractionHand.OFF_HAND, SwingAnimation.DEFAULT, false);
            case DEPLOY -> HaloVehicleEntity.deployTurret(player);
            case LIGHT -> dev.halo3mc.combat.Flashlight.flick(player);
        }
    }

    private static void fire(ServerLevel level, ServerPlayer player, HandMessage m) {
        Held h = held(player, m.left());
        Volley v = m.volley();
        if (v != null && v.weapon() == null) {
            Grenades.thrown(level, player, v);
            return;
        }
        if (h == null || v == null || v.weapon() != h.gun.def || !player.isAlive()) {
            return;
        }
        Barrel b = h.gun.def.barrels.get(v.barrel());
        Vec3 eye = player.getEyePosition();
        double drift = 2.0 + player.getDeltaMovement().length() * 8.0;
        if (v.from().distanceTo(eye) > drift || !v.round().path.equals(b.round) || !h.gun.fed(v.barrel())
                || h.gun.hot && b.shotsHigh <= 1 || h.allowed < 0.5f) {
            return;
        }
        h.allowed -= 1.0f;
        if (h.reloading > 0.0f) {
            if (!h.gun.def.magazine().single && !h.roundsIn && h.reloading > 0.15f) {
                return;
            }
            h.reloading = 0.0f;
        }
        h.gun.spend(v.barrel());
        write(h, 1);
        Volley own = new Volley(v.weapon(), v.barrel(), v.round(), player.getId(), v.number(), m.left() ? 1 : 0, v.from(), v.way(),
                v.stray(), v.least(), v.seed(), 1.0f, v.target(), v.targetHeight());
        Shots.of(level).send(own, player, null, h.gun.pair ? b.pairDamage : 1.0f, m.claims(), true, Math.clamp(m.seconds(), 0.0f, 0.2f));
    }

    /** Starts a reload in one hand; false when there is nothing to do. */
    public static boolean startReload(ServerPlayer player, boolean left) {
        Held h = held(player, left);
        if (h == null || h.reloading > 0.0f || h.gun.def.magazine() == null || !h.gun.canReload()) {
            return false;
        }
        Weapon w = h.gun.def;
        h.wasEmpty = h.gun.loaded == 0;
        h.roundsIn = false;
        h.reloadFor = 0.0f;
        if (w.magazine().single) {
            h.reloadFor = -Moves.seconds(w, "reload_enter", 0.2f);
            h.reloading = Moves.oneRound(w) - h.reloadFor + 0.1f;
        } else {
            h.reloading = Moves.reloadSeconds(w, h.wasEmpty, h.gun.pair);
        }
        write(h, 0);
        return true;
    }

    // ------------------------------------------------------------------ blows with the gun itself

    private static void strike(ServerLevel level, ServerPlayer player, HandMessage m) {
        Weapon w = of(player.getMainHandItem());
        if (w == null || !HaloSpartanMode.isOn(player) && !w.blade()) {
            return;
        }
        Hands hands = ALL.computeIfAbsent(player.getUUID(), id -> new Hands());
        long now = level.getGameTime();
        if (now - hands.struck < 6) {
            return;
        }
        hands.struck = now;
        Held h = held(player, false);
        boolean dead = w.runsOnBattery() && w.blade() && h != null && h.gun.battery <= 0.0f && !bottomless(player);
        Swing swing = dead && w.emptySwing.any() ? w.emptySwing
                : m.what() == HandMessage.What.LUNGE && w.lunge.any() ? w.lunge : w.swings[Math.clamp((int) m.seconds(), 0, 2)];
        Hurt hurt = Arms.get().hurts.get(swing.hurt());
        Entity victim = m.entity() < 0 ? null : level.getEntity(m.entity());
        double reach = Math.max(w.swingReach, 1.5) + 3.5;
        Vec3 way = m.way().lengthSqr() < 1e-6 ? player.getLookAngle() : m.way().normalize();
        if (hurt == null) {
            return;
        }
        // Only the great swing of a hammer sends its wave out, and that is what costs it power; the other end of it is a stick.
        boolean wave = w.held.equals("hammer") && m.what() == HandMessage.What.LUNGE && !dead;
        if (wave) {
            Shots.of(level).hammer(player, m.from(), way);
        }
        if (victim != null && victim != player && Bodies.strikes(victim)
                && victim.getBoundingBox().inflate(0.5).distanceToSqr(player.getEyePosition()) < reach * reach) {
            var skin = Bodies.skin(victim, m.name());
            var body = Bodies.of(victim);
            var on = new Flight.Contact(0.0, m.from(), way.scale(-1.0), body != null && Bodies.shielded(victim, body, skin)
                    ? body.shieldMaterial : skin.material(), victim, m.name(), "", null, false);
            boolean alive = victim.isAlive();
            Blows.swing(level, player, hurt, on, way);
            if (h != null && w.blade() && !dead && alive && !victim.isAlive() && w.flags.contains("weapon_ages_with_each_kill")) {
                h.gun.battery = Math.max(0.0f, h.gun.battery - 0.1f);
                write(h, 0);
            }
        }
        if (h != null && w.batteryPerSwing > 0.0f && m.what() == HandMessage.What.LUNGE && !bottomless(player)) {
            h.gun.battery = Math.max(0.0f, h.gun.battery - w.batteryPerSwing);
            write(h, 0);
        }
    }

    /** What somebody does to get something off himself: the time of his last blow or throw, and how much is left in his guns. */
    public static double effort(ServerPlayer player) {
        Hands hands = ALL.get(player.getUUID());
        WeaponState a = state(player.getMainHandItem()), b = state(player.getOffhandItem());
        return (hands == null ? 0.0 : hands.struck * 1.0e4 + hands.threw * 1.0e4) - a.ammo() - b.ammo() - a.battery() - b.battery() + a.shots() * 0.001;
    }

    /** Whether a thrower has waited long enough since his last one. */
    static boolean mayThrow(ServerPlayer player) {
        Hands hands = ALL.computeIfAbsent(player.getUUID(), id -> new Hands());
        long now = player.level().getGameTime();
        if (now - hands.threw < 8) {
            return false;
        }
        hands.threw = now;
        return true;
    }
}
