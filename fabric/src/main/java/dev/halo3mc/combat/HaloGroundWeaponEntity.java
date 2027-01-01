package dev.halo3mc.combat;

import dev.halo3mc.HaloComponents;
import dev.halo3mc.entity.HaloEntities;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;

/**
 * A Halo gun lying in the world, for whoever walks over it. It never goes away by itself: a gun does not wear out.
 * What somebody dropped is {@link #MODE_LOOT}; {@link #MODE_PLACED} belongs to a place in {@link HaloPickups}, which
 * puts another there after a while.
 */
public class HaloGroundWeaponEntity extends ItemEntity {
    public static final int MODE_LOOT = 0;
    public static final int MODE_PLACED = 1;

    private int mode = MODE_LOOT;
    /** For how many of its ticks it has not moved. */
    private int still;
    /** Its place in {@link HaloPickups}, or null. */
    private String spotKey;
    private boolean removalReported;
    private static final net.minecraft.network.syncher.EntityDataAccessor<Integer> DATA_FROM =
            net.minecraft.network.syncher.SynchedEntityData.defineId(HaloGroundWeaponEntity.class, net.minecraft.network.syncher.EntityDataSerializers.INT);

    /** Whether somebody has set it down just so, and how; everything else falls. */
    private static final net.minecraft.network.syncher.EntityDataAccessor<Boolean> DATA_LAID =
            net.minecraft.network.syncher.SynchedEntityData.defineId(HaloGroundWeaponEntity.class, net.minecraft.network.syncher.EntityDataSerializers.BOOLEAN);
    private static final net.minecraft.network.syncher.EntityDataAccessor<org.joml.Quaternionfc> DATA_TURN =
            net.minecraft.network.syncher.SynchedEntityData.defineId(HaloGroundWeaponEntity.class, net.minecraft.network.syncher.EntityDataSerializers.QUATERNION);

    /** Sets it down exactly like this, as Bungie set down the guns of their maps. */
    private static final net.minecraft.network.syncher.EntityDataAccessor<Integer> DATA_PAINT =
            net.minecraft.network.syncher.SynchedEntityData.defineId(HaloGroundWeaponEntity.class, net.minecraft.network.syncher.EntityDataSerializers.INT);

    /** The team whose colours it has; less than 0 for its own. */
    public int paint() {
        return entityData.get(DATA_PAINT);
    }

    public void paint(int team) {
        entityData.set(DATA_PAINT, team);
    }

    public void lie(org.joml.Quaternionf turn) {
        entityData.set(DATA_TURN, new org.joml.Quaternionf(turn));
        entityData.set(DATA_LAID, true);
        setNoGravity(true);
        setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
    }

    /** How it was set down, or null when it lies as it fell. */
    public org.joml.Quaternionfc laid() {
        return entityData.get(DATA_LAID) ? entityData.get(DATA_TURN) : null;
    }

    public HaloGroundWeaponEntity(EntityType<? extends HaloGroundWeaponEntity> type, Level level) {
        super(type, level);
    }

    @Override
    protected void defineSynchedData(net.minecraft.network.syncher.SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_FROM, -1);
        builder.define(DATA_LAID, false);
        builder.define(DATA_PAINT, -1);
        builder.define(DATA_TURN, new org.joml.Quaternionf());
    }

    /** Who let go of it just now, by entity id, or -1. */
    public int from() {
        return entityData.get(DATA_FROM);
    }

    /** It comes out of somebody's hands. */
    public HaloGroundWeaponEntity from(net.minecraft.world.entity.Entity who) {
        entityData.set(DATA_FROM, who.getId());
        return this;
    }

    /** A gun thrown away the way Minecraft does it is one of ours all the same. */
    public static net.minecraft.world.entity.Entity adopt(net.minecraft.world.entity.Entity entity, ServerLevel level) {
        if (entity.getClass() != ItemEntity.class || !(((ItemEntity) entity).getItem().getItem() instanceof HaloWeaponItem)) {
            return entity;
        }
        ItemEntity thrown = (ItemEntity) entity;
        HaloGroundWeaponEntity e = create(level, thrown.getX(), thrown.getY(), thrown.getZ(), thrown.getItem().copy(), MODE_LOOT, null, thrown.getYRot());
        e.setDeltaMovement(thrown.getDeltaMovement());
        if (thrown.hasPickUpDelay()) {
            e.setPickUpDelay(40);
        }
        return e;
    }

    /** Makes one; whoever asked for it puts it into the level. */
    public static HaloGroundWeaponEntity create(Level level, double x, double y, double z,
                                                ItemStack stack, int mode, String spotKey, float yawDeg) {
        HaloGroundWeaponEntity e = new HaloGroundWeaponEntity(HaloEntities.GROUND_WEAPON, level);
        e.setItem(stack);
        e.setPos(x, y, z);
        e.setYRot(yawDeg);
        e.setNoPickUpDelay();
        e.mode = mode;
        e.spotKey = spotKey;
        if (mode == MODE_PLACED) {
            e.setUUID(HaloPickups.ownerId(spotKey));
            e.setNoGravity(true);
            e.setDeltaMovement(net.minecraft.world.phys.Vec3.ZERO);
        }
        return e;
    }

    // Its place puts it back; it must not come out of the chunk's own file as well.
    @Override
    public boolean shouldBeSaved() {
        return mode != MODE_PLACED && super.shouldBeSaved();
    }

    @Override
    public boolean canUsePortal(boolean allowPassengers) {
        return mode != MODE_PLACED && super.canUsePortal(allowPassengers);
    }

    @Override
    public void playerTouch(Player player) {
        // Two who touch it at once must not both get it.
        if (isRemoved() || player.isSpectator() || !player.isAlive()) return;
        if (player instanceof net.minecraft.server.level.ServerPlayer p && (dev.halo3mc.match.Matches.touches(p, this) || dev.halo3mc.story.Deck.touches(p, this))) {
            return;
        }
        if (mode == MODE_PLACED && level() instanceof ServerLevel level
                && !HaloPickups.owns(level, this)) return;
        if (player instanceof net.minecraft.server.level.ServerPlayer p && dev.halo3mc.match.Pack.fills(p, this)) {
            return;
        }
        super.playerTouch(player);
    }

    @Override
    public void tick() {
        // Nothing pushes a gun that has come to rest; it looks about now and then whether its ground is still there.
        if (still > 20 && (tickCount + getId()) % 10 != 0) {
            xo = getX();
            yo = getY();
            zo = getZ();
            return;
        }
        double x = getX(), y = getY(), z = getZ();
        super.tick();
        boolean moved = Math.abs(getX() - x) + Math.abs(getY() - y) + Math.abs(getZ() - z) > 1.0e-3;
        still = !moved && (onGround() || isNoGravity()) && !hasPickUpDelay() ? still + 1 : 0;
        if (!isRemoved()) {
            // Minecraft only makes this last half an hour, so it is said again and again.
            setUnlimitedLifetime();
        }
    }

    /** However it went, unless only because nobody is near, its place starts waiting for the next one. */
    @Override
    public void onRemoval(net.minecraft.world.entity.Entity.RemovalReason reason) {
        super.onRemoval(reason);
        if (!removalReported && reason.shouldDestroy()
                && !level().isClientSide() && mode == MODE_PLACED && spotKey != null) {
            removalReported = true;
            HaloPickups.noteTaken((ServerLevel) level(), this);
        }
    }

    public int mode() {
        return mode;
    }
    public String spotKey() {
        return spotKey;
    }

    /** Which gun it is, or null for something else. */
    public String weaponId() {
        return getItem().getItem() instanceof HaloWeaponItem gun ? gun.weaponId() : null;
    }

    /** One that nobody has fired yet, with its spare rounds. */
    public static ItemStack freshStack(String weaponId) {
        net.minecraft.world.item.Item item = HaloWeapons.weaponItem(weaponId);
        if (item == null) return ItemStack.EMPTY;
        ItemStack stack = new ItemStack(item);
        stack.set(HaloComponents.WEAPON_STATE, dropState(weaponId, -1));
        return stack;
    }

    /** What is left in a gun somebody dropped. */
    public static HaloComponents.WeaponState dropState(String weaponId, int mobMagazineLeft) {
        return HaloWeaponBundles.dropState(weaponId, mobMagazineLeft);
    }

    public static float yawFromSpot(BlockPos pos, long salt) {
        return HaloWeaponBundles.yawFromSpot(pos, salt);
    }

    @Override
    protected void addAdditionalSaveData(ValueOutput output) {
        super.addAdditionalSaveData(output);
        output.putInt("HaloGunMode", mode);
        if (spotKey != null) {
            output.putString("HaloGunSpot", spotKey);
        }
    }

    @Override
    protected void readAdditionalSaveData(ValueInput input) {
        super.readAdditionalSaveData(input);
        mode = input.getIntOr("HaloGunMode", MODE_LOOT);
        spotKey = input.getString("HaloGunSpot").orElse(null);
    }
}
