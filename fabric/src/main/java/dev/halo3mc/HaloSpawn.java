package dev.halo3mc;

import com.mojang.brigadier.CommandDispatcher;
import dev.halo3mc.arena.Terrain;
import dev.halo3mc.combat.HaloWeapons;
import dev.halo3mc.dropship.Dropships;
import dev.halo3mc.dropship.Loads;
import dev.halo3mc.entity.HaloEntities;
import dev.halo3mc.entity.HaloFactions;
import dev.halo3mc.scarab.Scarabs;
import java.util.List;
import java.util.TreeSet;
import net.minecraft.commands.CommandPermissionLevels;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.IntegerArgument;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/**
 * {@code /spawn <anything of Halo's> [how many]}: it stands where he looks, in every world, on every map and level, whatever is going on
 * there. Where there is no room it stands at the nearest place that has some; it is never refused for want of room.
 */
public final class HaloSpawn {
    /** What is called for by a name of its own: one's own Scarab, one with its crew, and the ships that bring somebody. */
    private static final String SCARAB = "scarab", MANNED = "enemy_scarab";
    private static final double REACH = 48.0;

    private HaloSpawn() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        if (dispatcher.getRoot().getChild("spawn") != null) {
            return; // somebody else's
        }
        dispatcher.register(Commands.literal("spawn").requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS))
                .then(Commands.argument("what", StringArgument.word()).suggests(HaloCommands.suggest(() -> names()))
                        .executes(ctx -> spawn(ctx.getSource(), StringArgument.getString(ctx, "what"), 1))
                        .then(Commands.argument("count", IntegerArgument.integer(1, 64))
                                .executes(ctx -> spawn(ctx.getSource(), StringArgument.getString(ctx, "what"), IntegerArgument.getInteger(ctx, "count"))))));
    }

    /** Everything it knows, in order. */
    static TreeSet<String> names() {
        TreeSet<String> all = new TreeSet<>(HaloFactions.ids());
        all.addAll(HaloEntities.vehicles().keySet());
        all.addAll(HaloWeapons.allWeaponIds());
        all.addAll(List.of(SCARAB, MANNED, "pelican", "phantom"));
        return all;
    }

    private static int spawn(CommandSourceStack source, String what, int count) {
        ServerLevel level = source.getLevel();
        int done = 0;
        String wrong = names().contains(what) ? "" : "Nothing is called " + what + ". Begin to type a name, and the game shows what there is.";
        for (int i = 0; i < count && wrong.isEmpty(); i++) {
            wrong = one(source, level, what, i, count);
            done += wrong.isEmpty() ? 1 : 0;
        }
        if (done == 0) {
            source.sendFailure(Component.literal(wrong));
            return 0;
        }
        String said = done == 1 ? "Spawned: " + what.replace('_', ' ') : "Spawned: " + done + " " + what.replace('_', ' ');
        source.sendSuccess(() -> Component.literal(said), true);
        return done;
    }

    /** @return why not, or an empty text */
    private static String one(CommandSourceStack source, ServerLevel level, String what, int number, int count) {
        float yaw = source.getRotation().y;
        if (what.equals(SCARAB) || what.equals(MANNED)) {
            if (!Scarabs.missing().isEmpty()) {
                return Scarabs.missing();
            }
            Vec3 flat = Vec3.directionFromRotation(0.0f, yaw + number * 50.0f), at = source.getPosition().add(flat.scale(46.0));
            level.getChunk(BlockPos.containing(at));
            if (what.equals(SCARAB)) {
                var scarab = Scarabs.stand(level, at.x, at.z, yaw + number * 50.0f);
                if (scarab == null) {
                    return "The Scarab could not be made.";
                }
                scarab.take(null);
                return "";
            }
            return Scarabs.call(level, at, yaw + 180.0f);
        }
        if (what.equals("pelican") || what.equals("phantom")) {
            Vec3 look = Vec3.directionFromRotation(0.0f, yaw).scale(26.0);
            Vec3 zone = Dropships.zone(level, source.getPosition().add(look), 0.0, 14.0);
            zone = zone == null ? aim(source, level) : zone;
            return Dropships.send(level, what, what.equals("pelican") ? HaloFactions.Team.UNSC : HaloFactions.Team.COVENANT, zone, yaw + 90.0f + number * 40.0f,
                    Loads.of(what, Loads.names(what).getFirst()), 160) == null ? "The converted Halo files do not include it." : "";
        }
        Vec3 at = aim(source, level);
        if (count > 1) {
            // In rings about the place, so that they do not stand in each other.
            int ring = (int) Math.ceil((Math.sqrt(number + 1.0) - 1.0) / 2.0);
            double a = number * 2.399963;
            double wide = HaloEntities.vehicles().containsKey(what) ? 7.0 : 2.2;
            at = at.add(Math.cos(a) * ring * wide, 0.0, Math.sin(a) * ring * wide);
        }
        EntityType<? extends Entity> vehicle = HaloEntities.vehicles().get(what), mob = HaloEntities.mobs().get(what);
        if (vehicle != null) {
            return Dropships.machine(level, what, room(level, vehicle, at), yaw) == null ? "It could not be made." : "";
        }
        if (mob != null) {
            var who = HaloWeapons.spawnFaction(level, what, room(level, mob, at));
            if (who == null) {
                return "It could not be made.";
            }
            who.setYRot(yaw + 180.0f);
            return "";
        }
        var item = HaloWeapons.weaponItem(what);
        if (item == null) {
            return "The converted Halo files do not include it.";
        }
        ItemEntity lies = new ItemEntity(level, at.x, at.y + 0.4, at.z, new ItemStack(item));
        lies.setDeltaMovement(Vec3.ZERO);
        lies.setDefaultPickUpDelay();
        return level.addFreshEntity(lies) ? "" : "It could not be made.";
    }

    /** Where he looks, on blocks as well as on the ground of Halo's own maps; the ground before him when that is nowhere near. */
    private static Vec3 aim(CommandSourceStack source, ServerLevel level) {
        Entity who = source.getEntity();
        if (who == null) {
            return source.getPosition();
        }
        Vec3 eye = who.getEyePosition(), to = eye.add(who.getLookAngle().scale(REACH));
        Vec3 at = meets(level, who, eye, to);
        if (at == null) {
            Vec3 ahead = who.position().add(Vec3.directionFromRotation(0.0f, who.getYRot()).scale(8.0));
            at = meets(level, who, ahead.add(0.0, 3.0, 0.0), ahead.add(0.0, -24.0, 0.0));
            return at == null ? ahead : at;
        }
        return at;
    }

    private static Vec3 meets(ServerLevel level, Entity who, Vec3 from, Vec3 to) {
        HitResult hit = level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, who));
        Vec3 at = hit.getType() == HitResult.Type.MISS ? null : hit.getLocation();
        Terrain ground = Terrain.known(level);
        Terrain.Meeting met = ground == null ? null : ground.meet(from, to, false);
        if (met != null && (at == null || met.at().distanceToSqr(from) < at.distanceToSqr(from))) {
            at = met.at();
        }
        // A wall is met on its face; what is to stand there needs a step back.
        return at == null ? null : at.subtract(to.subtract(from).normalize().scale(0.6)).add(0.0, 0.1, 0.0);
    }

    /** The nearest place to that one where something of this size is in nobody's way; that very place when there is none. */
    private static Vec3 room(ServerLevel level, EntityType<?> what, Vec3 at) {
        float wide = what.getWidth(), high = what.getHeight();
        for (int up = 0; up <= 6; up++) {
            for (int ring = 0; ring <= 6; ring++) {
                for (int n = 0; n < Math.max(1, ring * 8); n++) {
                    double a = Math.PI * 2.0 * n / Math.max(1, ring * 8);
                    Vec3 there = at.add(Math.cos(a) * ring * 1.5, up * 0.75, Math.sin(a) * ring * 1.5);
                    if (level.noCollision(AABB.ofSize(there.add(0.0, high * 0.5 + 0.05, 0.0), wide, high, wide))) {
                        return there;
                    }
                }
            }
        }
        return at;
    }
}
