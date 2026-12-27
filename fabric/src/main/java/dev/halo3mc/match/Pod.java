package dev.halo3mc.match;

import dev.halo3mc.arena.Field;
import dev.halo3mc.arena.HaloProp;
import dev.halo3mc.arms.Shots;
import dev.halo3mc.entity.HaloEntities;
import java.util.function.Consumer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.InterpolationHandler;
import net.minecraft.world.entity.LinearInterpolationHandler;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Input;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;

/** A pod on its way down from orbit. Whoever sits in it steers it a little; the last stretch it just falls. */
public final class Pod extends HaloProp {
    private static final String MAN = "map:objects/vehicles/insertion_pod/insertion_pod", GUNS = "map:objects/gear/human/military/resupply_capsule_unfired/resupply_capsule_unfired";
    private static final String FX = "objects/vehicles/insertion_pod/fx/";
    /** Blocks it falls in a tick: at first, and once it is near the ground. */
    private static final double GLIDES = 0.55, DIVES = 2.5;
    /** From so far above the ground on it only falls. */
    private static final double NEAR = 60.0;
    /** Blocks it goes to a side in a tick at most. */
    private static final double STEERS = 1.15;
    /** Ticks between the blow and the doors. */
    private static final int OPENS = 18;

    /** Where it wants to come down when nobody steers it, or null. */
    private Vec3 aim;
    private Consumer<Pod> opens;
    private Vec3 aside = Vec3.ZERO;
    private double speed = DIVES;
    private float yaw;
    private boolean guns;
    private int since = -1;

    public Pod(EntityType<? extends Pod> type, Level level) {
        super(type, level);
    }

    /**
     * Lets one go.
     *
     * @param guns  whether it has supplies in it rather than somebody
     * @param opens what happens when its doors come off; it is gone after that
     */
    static Pod drop(ServerLevel level, Vec3 from, float yaw, Vec3 aim, boolean guns, Consumer<Pod> opens) {
        Pod p = new Pod(HaloEntities.POD, level);
        p.aim = aim;
        p.opens = opens;
        p.yaw = yaw;
        p.guns = guns;
        p.setPos(from);
        p.look(guns ? GUNS : MAN, new Quaternionf().rotationY((float) Math.toRadians(180.0f - yaw)));
        level.addFreshEntity(p);
        if (!guns) {
            Shots.of(level).heard("sound/device_machines/insertion_pods/pod_insert", from);
        }
        return p;
    }

    public float yaw() {
        return yaw;
    }

    void aim(Vec3 at) {
        aim = at;
    }

    boolean down() {
        return since >= 0;
    }

    @Override
    protected InterpolationHandler createInterpolationHandler() {
        return LinearInterpolationHandler.create(this, 3);
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double distance) {
        return distance < 400.0 * 400.0;
    }

    @Override
    protected void positionRider(Entity who, MoveFunction move) {
        move.accept(who, getX(), getY() + 0.7, getZ());
    }

    @Override
    public boolean shouldBeSaved() {
        return false;
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide()) {
            getInterpolation().interpolate();
            return;
        }
        if (!(level() instanceof ServerLevel level)) {
            return;
        }
        if (since >= 0) {
            if (++since == OPENS) {
                open(level);
            }
            return;
        }
        double ground = ground(level, getX(), getZ()), left = getY() - ground;
        Vec3 push = push(left);
        aside = aside.lerp(push, 0.12);
        speed += ((left < NEAR || dives() || guns ? DIVES : GLIDES) - speed) * 0.09;
        double y = getY() - speed;
        look(look(), new Quaternionf().rotationY((float) Math.toRadians(180.0f - yaw)).premul(new Quaternionf().rotationXYZ((float) aside.z * 0.2f, 0.0f, (float) -aside.x * 0.2f)));
        if (y > ground) {
            setPos(getX() + aside.x, y, getZ() + aside.z);
            return;
        }
        look(look(), new Quaternionf().rotationY((float) Math.toRadians(180.0f - yaw)));
        setPos(getX(), ground, getZ());
        since = 0;
        lands(level);
    }

    private boolean dives() {
        return getFirstPassenger() instanceof ServerPlayer p && p.getLastClientInput().jump();
    }

    /** Which way it is pushed: by whoever is in it, or towards where it is to go. */
    private Vec3 push(double left) {
        if (left < 14.0) {
            return Vec3.ZERO;
        }
        Vec3 way = Vec3.ZERO;
        if (getFirstPassenger() instanceof ServerPlayer p) {
            Input in = p.getLastClientInput();
            Vec3 ahead = Vec3.directionFromRotation(0.0f, p.getYRot()), right = new Vec3(-ahead.z, 0.0, ahead.x);
            way = ahead.scale((in.forward() ? 1.0 : 0.0) - (in.backward() ? 1.0 : 0.0)).add(right.scale((in.right() ? 1.0 : 0.0) - (in.left() ? 1.0 : 0.0)));
            way = way.lengthSqr() > 1.0 ? way.normalize() : way;
        } else if (aim != null) {
            Vec3 off = new Vec3(aim.x - getX(), 0.0, aim.z - getZ());
            way = off.length() < 1.0 ? off.scale(0.2) : off.normalize().scale(Math.min(1.0, off.length() / 18.0));
        }
        way = way.scale(STEERS);
        Field field = level() instanceof ServerLevel s ? Field.of(s) : null;
        if (field != null && Math.hypot(getX() + way.x * 8.0 - field.x, getZ() + way.z * 8.0 - field.z) > field.reach) {
            return new Vec3(field.x - getX(), 0.0, field.z - getZ()).normalize().scale(0.5); // no farther
        }
        return way;
    }

    /** The ground somewhere, below any tree. */
    static double ground(ServerLevel level, double x, double z) {
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        if (!level.isLoaded(at.set(x, 64.0, z))) {
            Field field = Field.of(level);
            return field == null ? level.getSeaLevel() : field.height(x, z);
        }
        int y = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Mth.floor(x), Mth.floor(z));
        while (y > level.getMinY() + 1 && soft(level.getBlockState(at.set(x, y - 1, z)))) {
            y--;
        }
        return y;
    }

    private static boolean soft(BlockState s) {
        return s.isAir() || s.is(BlockTags.LEAVES) || s.is(BlockTags.LOGS) || s.is(BlockTags.REPLACEABLE) && s.getFluidState().isEmpty();
    }

    private void lands(ServerLevel level) {
        // Whatever tree stood there does so no longer.
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        int x = blockPosition().getX(), y = Mth.floor(getY()), z = blockPosition().getZ();
        for (int i = -2; i <= 2; i++) {
            for (int k = -2; k <= 2; k++) {
                if (i * i + k * k > 6) {
                    continue;
                }
                for (int up = 0; up < 26; up++) {
                    BlockState s = level.getBlockState(at.set(x + i, y + up, z + k));
                    if (!s.isAir() && soft(s)) {
                        level.setBlock(at, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                    }
                }
                for (int off = 1; off >= -2; off--) {
                    BlockState s = level.getBlockState(at.set(x + i, y + off, z + k));
                    if (s.is(Blocks.GRASS_BLOCK) || s.is(Blocks.PODZOL) || s.is(Blocks.SNOW_BLOCK) || s.is(Blocks.MOSS_BLOCK)) {
                        level.setBlock(at, ((i + k & 1) == 0 ? Blocks.COARSE_DIRT : Blocks.DIRT).defaultBlockState(), Block.UPDATE_CLIENTS);
                    }
                }
            }
        }
        Shots.of(level).show(FX + "landing", this, position(), new Vec3(0.0, 1.0, 0.0), new Vec3(0.0, -1.0, 0.0));
        Match match = Matches.of(level);
        Entity by = getFirstPassenger();
        for (LivingEntity e : level.getEntitiesOfClass(LivingEntity.class, AABB.ofSize(position(), 6.0, 6.0, 6.0), e -> e != by && e.isAlive() && e.distanceToSqr(this) < 7.0)) {
            Seat mine = match == null ? null : match.seat(by), his = match == null ? null : match.seat(e);
            if (mine == null || his == null || !mine.friend(his)) {
                e.hurtServer(level, by == null ? level.damageSources().flyIntoWall() : level.damageSources().mobAttack((LivingEntity) by), 200.0f);
            }
        }
    }

    /** The doors go, and what was a pod is a piece of the land from then on. */
    private void open(ServerLevel level) {
        boolean man = look().equals(MAN);
        Shots.of(level).show(FX + "hatches_blown", this, position().add(0.0, man ? 0.0 : 1.0, 0.0), Vec3.directionFromRotation(0.0f, yaw), Vec3.ZERO);
        ejectPassengers();
        HaloProp stays = HaloProp.set(level, man ? MAN + "@bare" : GUNS.replace("unfired", "fired"), position(), new Quaternionf().rotationY((float) Math.toRadians(180.0f - yaw)), -1);
        stays.addTag("halo3mc.pod");
        opens.accept(this);
        discard();
    }

    /** Where whoever was in it comes out. */
    Vec3 before() {
        Vec3 out = position().add(Vec3.directionFromRotation(0.0f, yaw).scale(2.1));
        return new Vec3(out.x, level() instanceof ServerLevel s ? Math.max(ground(s, out.x, out.z), getY() - 1.0) : getY(), out.z);
    }
}
