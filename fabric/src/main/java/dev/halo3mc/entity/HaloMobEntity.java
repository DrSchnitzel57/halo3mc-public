package dev.halo3mc.entity;

import dev.halo3mc.HaloComponents;
import dev.halo3mc.HaloDifficulty;
import dev.halo3mc.HaloFloodBehaviour;
import dev.halo3mc.HaloSettings;
import dev.halo3mc.HaloShields;
import dev.halo3mc.arms.Vigour;
import dev.halo3mc.arms.Arms;
import dev.halo3mc.arms.Blow;
import dev.halo3mc.arms.Blows;
import dev.halo3mc.arms.Bodies;
import dev.halo3mc.arms.BotGun;
import dev.halo3mc.arms.Grenades;
import dev.halo3mc.arms.Shots;
import dev.halo3mc.arms.Wounds;
import dev.halo3mc.combat.HaloGear;
import dev.halo3mc.combat.HaloGroundWeaponEntity;
import dev.halo3mc.combat.HaloWeaponItem;
import dev.halo3mc.combat.HaloWeapons;
import dev.halo3mc.mind.Brain;
import dev.halo3mc.mind.Feeding;
import dev.halo3mc.mind.Field;
import dev.halo3mc.mind.Minds;
import dev.halo3mc.mind.Speech;
import dev.halo3mc.mind.Stage;
import dev.halo3mc.motion.HaloMotions;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.FloatGoal;
import net.minecraft.world.entity.monster.Enemy;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.storage.ValueInput;
import net.minecraft.world.level.storage.ValueOutput;
import net.minecraft.world.phys.Vec3;

/**
 * One of Halo's creatures: its body, its shield and its wounds, what it holds, whom it fights for, and how it
 * gets about. What it does with all that is up to its {@link Brain}.
 */
public class HaloMobEntity extends Monster implements Bodies.Wounded {
    private static final EntityDataAccessor<Float> DATA_SHIELD = SynchedEntityData.defineId(HaloMobEntity.class, EntityDataSerializers.FLOAT);
    /** Set for one who fights on the players' side though his kind does not. */
    private static final EntityDataAccessor<Boolean> DATA_FRIEND = SynchedEntityData.defineId(HaloMobEntity.class, EntityDataSerializers.BOOLEAN);
    /** The motion it acts out, and which one that is by number: {@code name#7}. */
    private static final EntityDataAccessor<String> DATA_ACT = SynchedEntityData.defineId(HaloMobEntity.class, EntityDataSerializers.STRING);
    /** How it stands when that is not up to its own body: crouch, flee, panic, stunned, ... */
    /** What it holds instead of what its kind usually does; {@link #USUAL} for that. */
    private static final EntityDataAccessor<String> DATA_WEAPON = SynchedEntityData.defineId(HaloMobEntity.class, EntityDataSerializers.STRING);
    private static final String USUAL = "usual";
    /** A model it is seen as instead of that of its kind, for somebody there is only one of; "" for none. */
    private static final EntityDataAccessor<String> DATA_GUISE = SynchedEntityData.defineId(HaloMobEntity.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<String> DATA_STANCE = SynchedEntityData.defineId(HaloMobEntity.class, EntityDataSerializers.STRING);
    /** The last blow that shook it: how hard (0, 1), from where (0-3), and which one that is by number. */
    private static final EntityDataAccessor<Integer> DATA_PING = SynchedEntityData.defineId(HaloMobEntity.class, EntityDataSerializers.INT);
    /** Its body is gone; something else lies there or walks on. */
    private static final EntityDataAccessor<Boolean> DATA_GONE = SynchedEntityData.defineId(HaloMobEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> DATA_SHOTS = SynchedEntityData.defineId(HaloMobEntity.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> DATA_READY = SynchedEntityData.defineId(HaloMobEntity.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> DATA_BERSERK = SynchedEntityData.defineId(HaloMobEntity.class, EntityDataSerializers.BOOLEAN);
    /** Broken parts of its body and what is worn over it. */
    private static final EntityDataAccessor<String> DATA_BROKEN = SynchedEntityData.defineId(HaloMobEntity.class, EntityDataSerializers.STRING);

    /** Shares of a second it takes to get to full speed and to stop. */
    private static final double GRIP = 0.055;

    private final HaloFactions faction;
    private Vigour vigour;
    private HaloDifficulty vigourAt;
    private Brain brain;
    private Stage stage;
    private Feeding feeding;

    private float shield;
    private int shieldRest;
    private Wounds wounds;
    /** Where the colour of a team is written among the states of a body's parts. */
    public static final String PAINT = "@paint";
    private String paint = "";
    private String brokenText = "";
    private Map<String, String> broken = Map.of();
    private boolean shattered;
    private int burnsOut;
    private float pain;
    private int painAt = -1000;
    private int softPing = -1000;
    private int hardPing = -1000;
    private int stunnedUntil;
    private int raisedUntil;

    private BotGun arm;
    private int acts;
    private String stance = "";
    private boolean ducks;
    private Vec3 looksAt;
    private float turning = 12.0f;
    private Vec3 flies;
    private float flightPace;
    private boolean leaping;
    private Runnable landing;
    private int litAt = -1;
    private HaloMobEntity eatenBy;
    private float runs;

    private BlockPos overrunSite;
    private UUID squadLeaderId;
    private UUID grudge;
    private int grudgeUntil;
    private Vec3 post;
    private Vec3 order;
    private boolean rounds;
    private UUID followed;
    private boolean holds;
    private HaloCorpse corpse;
    private Vec3 sidles;
    private boolean numb;
    private final Map<String, Integer> fought = new HashMap<>();

    public HaloMobEntity(EntityType<? extends Monster> type, Level level, HaloFactions faction) {
        super(type, level);
        blocksBuilding = false; // whoever wants a block where he stands gets it, and he makes room
        this.faction = faction;
        float hp = Vigour.of(faction, HaloDifficulty.current(level.getDifficulty())).health();
        getAttribute(Attributes.MAX_HEALTH).setBaseValue(hp);
        setHealth(hp);
        getAttribute(Attributes.MOVEMENT_SPEED).setBaseValue(faction.runs() / 20.0);
        getAttribute(Attributes.FOLLOW_RANGE).setBaseValue(64.0); // how far a path may lead
        getAttribute(Attributes.STEP_HEIGHT).setBaseValue(1.05);
        runs = faction.runs();
        shield = shieldCapacity();
        entityData.set(DATA_SHIELD, shield);
        if (faction.has(HaloFactions.Ability.FLYING)) {
            setNoGravity(true);
        }
        setPersistenceRequired();
        moveControl = new Feet(this);
        if (!level.isClientSide()) {
            brain = new Brain(this, faction.id());
        }
    }

    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 30.0)
                .add(Attributes.MOVEMENT_SPEED, 0.25)
                .add(Attributes.ATTACK_DAMAGE, 4.0)
                .add(Attributes.FOLLOW_RANGE, 64.0)
                .add(Attributes.STEP_HEIGHT, 1.05);
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(DATA_SHIELD, 0f);
        builder.define(DATA_FRIEND, false);
        builder.define(DATA_ACT, "");
        builder.define(DATA_STANCE, "");
        builder.define(DATA_WEAPON, USUAL);
        builder.define(DATA_GUISE, "");
        builder.define(DATA_PING, 0);
        builder.define(DATA_GONE, false);
        builder.define(DATA_SHOTS, 0);
        builder.define(DATA_READY, false);
        builder.define(DATA_BERSERK, false);
        builder.define(DATA_BROKEN, "");
    }

    @Override
    protected void registerGoals() {
        goalSelector.addGoal(0, new FloatGoal(this));
    }

    public HaloFactions faction() {
        return faction;
    }

    /** How much it can take at the level it fights at. */
    public Vigour vigour() {
        HaloDifficulty tier = haloDifficulty();
        if (vigour == null || vigourAt != tier) {
            vigour = Vigour.of(faction, tier);
            vigourAt = tier;
        }
        return vigour;
    }

    /** Leaves it standing there without a thought of its own. */
    @Override
    public void removeFreeWill() {
        super.removeFreeWill();
        numb = true;
    }

    /** Whether it does anything of its own accord; it can have that back. */
    public void freeWill(boolean has) {
        numb = !has;
        getNavigation().stop();
    }

    /** What it thinks; only the server knows. */
    public Brain brain() {
        return brain;
    }

    public Stage stage() {
        if (stage == null) {
            stage = new Stage(this);
        }
        return stage;
    }

    public HaloDifficulty haloDifficulty() {
        return HaloDifficulty.current(level().getDifficulty());
    }

    // ------------------------------------------------------------------ sides

    /** Keeps it, and whom it fights, at one place. */
    public void bindOverrunSite(BlockPos terminal) {
        overrunSite = terminal.immutable();
    }

    /** Whether it belongs to a place or a match, where the dead stay dead. */
    public boolean bound() {
        return overrunSite != null || level() instanceof ServerLevel s && dev.halo3mc.match.Matches.of(s) != null;
    }

    private boolean outside(Entity entity) {
        return overrunSite != null && !overrunSite.closerToCenterThan(entity.position(), 96.0);
    }

    public static boolean hardExcludesPlayer(Player player) {
        return player != null && (player.isSpectator() || player.gameMode().isCreative() && !HaloSettings.creativeAggro());
    }

    /** Has it fight on the players' side, whatever the rest of its kind do. */
    public void befriend() {
        entityData.set(DATA_FRIEND, true);
    }

    private boolean friend() {
        return entityData.get(DATA_FRIEND);
    }

    /** Whose side it is on. */
    public HaloFactions.Team team() {
        return friend() ? HaloFactions.Team.UNSC : faction.team();
    }

    /** Whether people have to fear it. */
    public boolean hostileToPlayer() {
        return !friend() && faction.hostileToPlayer();
    }

    /** Whether it goes for players who can be hurt. */
    public boolean engagesPlayer() {
        return !friend() && faction.fightsPlayers();
    }

    /** Whether the two fight when they meet. */
    public boolean hostileTo(HaloMobEntity other) {
        return friend() || other.friend() ? HaloFactions.hostile(team(), other.team()) : faction.hostileTo(other.faction);
    }

    /** Whether it goes for this one, as he is now. */
    public boolean mayTarget(Player player) {
        return player != null && !hardExcludesPlayer(player) && engagesPlayer();
    }

    private boolean resents(Entity who) {
        return who != null && tickCount < grudgeUntil && who.getUUID().equals(grudge);
    }

    /** Whether it would fight somebody. */
    public boolean foe(LivingEntity who) {
        if (who == null || who == this || !who.isAlive() || who.isRemoved() || outside(who) || outside(this)
                || Field.apart != null && Field.apart.test(this, who) || who instanceof HaloMobEntity m && m.taken()) {
            return false;
        }
        if (who instanceof Player player) {
            return !hardExcludesPlayer(player) && (mayTarget(player) || resents(player));
        }
        if (who instanceof HaloMobEntity other) {
            return hostileTo(other) || resents(other) || other.resents(this);
        }
        if (who instanceof net.minecraft.world.entity.npc.villager.AbstractVillager || who instanceof net.minecraft.world.entity.animal.golem.IronGolem) {
            return team() == HaloFactions.Team.COVENANT || team() == HaloFactions.Team.FLOOD || resents(who);
        }
        // Minecraft's own monsters are nobody's friends; everything else is left alone until it starts it.
        return who instanceof Enemy && !who.isInvulnerable() && (team() != HaloFactions.Team.FORERUNNER || resents(who)) || resents(who);
    }

    /** The same for whatever there may be, big machines too. */
    public boolean foe(Entity what) {
        return what instanceof LivingEntity who ? foe(who) : what instanceof Giant g && g.fights() && !what.isRemoved()
                && HaloSides.foes(team(), g.side()) && (Field.apart == null || !Field.apart.test(this, what));
    }

    /** Whether somebody is on its side. */
    public boolean sides(HaloMobEntity other) {
        return other != this && team() == other.team() && !hostileTo(other) && !resents(other);
    }

    /** Whether its blows and shots are meant for somebody. */
    public boolean mayStrikeVictim(Entity victim) {
        return victim instanceof LivingEntity living && foe(living);
    }

    @Override
    public boolean canAttack(LivingEntity target) {
        return target.isAlive() && foe(target);
    }

    @Override
    protected LivingEntity asValidTarget(LivingEntity target) {
        return target != null && target.isAlive() && (!(target instanceof Player p) || !p.isSpectator()) ? target : null;
    }

    /** Points it at somebody. */
    @Override
    public void setTarget(LivingEntity target) {
        if (brain == null || level().isClientSide()) {
            super.setTarget(target);
        } else if (target == null || foe(target)) {
            brain.order(target);
        }
    }

    /** Its brain has settled on somebody. */
    public void noteTarget(LivingEntity target) {
        if (target instanceof HaloMobEntity m) {
            fought.put(m.brain.mind.general.type(), tickCount);
        }
        if (getTargetUnchecked() != target) {
            super.setTarget(target);
        }
    }

    /** Whether it has fought a kind of creature in the last minute. */
    public boolean fought(String type) {
        return tickCount - fought.getOrDefault(type, -100000) < 1200;
    }

    @Override
    public double getVisibilityPercent(ServerLevel level, Entity viewer) {
        // Among Halo's creatures, seeing somebody cloaked is their own business.
        return viewer instanceof HaloMobEntity ? 1.0 : super.getVisibilityPercent(level, viewer);
    }

    @Override
    public boolean isPreventingPlayerRest(ServerLevel level, Player player) {
        return false;
    }

    // ------------------------------------------------------------------ squads and orders

    public void setSquadLeader(UUID leader) {
        squadLeaderId = leader;
    }

    public UUID squadLeaderId() {
        return squadLeaderId;
    }

    /** The leader somebody gave it, while he lives and is about. */
    public HaloMobEntity givenLeader() {
        return squadLeaderId != null && level().getEntity(squadLeaderId) instanceof HaloMobEntity m && m.isAlive() && m.distanceToSqr(this) < 80.0 * 80.0 ? m : null;
    }

    /** Where it stood when it came into this world, or was told to stand. */
    public Vec3 post() {
        return post == null ? position() : post;
    }

    /** Whether it keeps to its post. */
    public boolean holdsPost() {
        return holds;
    }

    public void hold(Vec3 at) {
        post = at;
        holds = true;
        followed = null;
    }

    /** The spots it fights from, or null for wherever it likes. */
    private java.util.List<Vec3> kept;

    /** Has it stay about some spots, whatever happens; null for no longer. */
    public void keep(java.util.List<Vec3> spots) {
        kept = spots == null || spots.isEmpty() ? null : spots;
    }

    public java.util.List<Vec3> keeps() {
        return kept;
    }

    /** From now on it goes with this player. */
    public void join(Player player) {
        holds = false;
        order = null;
        followed = player.getUUID();
    }

    /** Sends it somewhere, for when it has nobody to fight; null calls that off. */
    public void order(Vec3 to) {
        order = to;
        rounds = false;
    }

    /** Sends it on along its round, which nobody runs. */
    public void march(Vec3 to) {
        order = to;
        rounds = true;
    }

    /** Whether it takes its time on the way. */
    public boolean marches() {
        return rounds;
    }

    /** Whether a player has asked it to come along. */
    public boolean joined() {
        return followed != null;
    }

    public Vec3 ordered() {
        if (order != null && order.distanceToSqr(position()) < 9.0) {
            post = order;
            order = null;
        }
        return order;
    }

    /** The player it goes with: whoever asked it to, or one of its own side who is near. */
    public Player follows() {
        if (holds || team() != HaloFactions.Team.UNSC || engagesPlayer()) {
            return null;
        }
        if (followed != null) {
            Player p = level().getPlayerInAnyDimension(followed);
            return p != null && p.isAlive() && p.level() == level() && p.distanceToSqr(this) < 120.0 * 120.0 ? p : null;
        }
        Player near = level().getNearestPlayer(this, 24.0);
        return near == null || near.isSpectator() || near.gameMode().isCreative() ? null : near;
    }

    @Override
    protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        if (hand == InteractionHand.MAIN_HAND && team() == HaloFactions.Team.UNSC && !engagesPlayer() && player.isShiftKeyDown()) {
            if (level() instanceof ServerLevel) {
                if (holds) {
                    holds = false;
                    followed = player.getUUID();
                    answers(player, true);
                } else {
                    hold(position());
                    answers(player, false);
                }
            }
            return InteractionResult.SUCCESS;
        }
        return super.mobInteract(player, hand);
    }

    private void answers(Player player, boolean along) {
        if (!dev.halo3mc.story.Moments.told((net.minecraft.server.level.ServerPlayer) player, this, along)) {
            brain.speech.say(along ? "new_order_fllplr" : "new_order_leaveplr", player);
        }
    }

    // ------------------------------------------------------------------ one tick

    @Override
    protected void customServerAiStep(ServerLevel level) {
        super.customServerAiStep(level);
        if (post == null) {
            post = position();
        }
        if (eatenBy != null && (!eatenBy.isAlive() || eatenBy.feeding().host() != this)) {
            released(eatenBy);
        }
        if (faction == HaloFactions.FLOOD_INFECTION) {
            feeding().tick(level);
        }
        if (getVehicle() instanceof HaloMobEntity by && (by.snatch == null || by.snatch.whom() != this)) {
            stopRiding(); // the world was closed in the meantime
        }
        if (snatch != null && !snatch.goesOn()) {
            snatches(null, null);
        }
        if (taken()) {
            dev.halo3mc.mind.Snatch.endures(this);
        } else if (eatenBy == null && !numb) {
            if (getVehicle() == null && dev.halo3mc.story.Cutscene.quiet(this)) {
                getNavigation().stop();
                setTarget(null);
            } else if (snatch == null || !snatch.tick(level)) {
                brain.tick(level);
            }
        } else if (!numb) {
            getNavigation().stop();
        }
        stage().tick();
        boolean ready = brain.status() != Brain.Status.IDLE;
        entityData.set(DATA_READY, ready);
        String shows = !stance.isEmpty() ? stance : ducks && !flies() ? "crouch" : "";
        if (!shows.equals(entityData.get(DATA_STANCE))) {
            entityData.set(DATA_STANCE, shows);
        }
    }

    /** How far below or above his place he is drawn, so that he walks up a step rather than being on it all at once. */
    private final Steps steps = new Steps();

    public float drawnOff(float partialTick) {
        return steps.off(partialTick);
    }

    /** Out of the blocks that somebody has put where he stands, or that he was put into: to the nearest place where there is room. */
    private void makesRoom(ServerLevel level) {
        Vec3 best = null;
        for (int y = -1; y <= 3; y++) {
            for (int x = -4; x <= 4; x++) {
                for (int z = -4; z <= 4; z++) {
                    Vec3 by = new Vec3(x * 0.5, Math.ceil(getY() - 0.01) - getY() + y, z * 0.5);
                    if ((best == null || by.lengthSqr() < best.lengthSqr()) && level.noCollision(this, getBoundingBox().move(by).deflate(0.01))
                            && !level.noBlockCollision(this, getBoundingBox().move(by.x, by.y - 1.1, by.z))) {
                        best = by;
                    }
                }
            }
        }
        if (best != null) {
            teleportTo(getX() + best.x, getY() + best.y, getZ() + best.z);
        }
    }

    @Override
    public void tick() {
        super.tick();
        if (level().isClientSide()) {
            steps.tick(getY() - yo, Math.hypot(getX() - xo, getZ() - zo), onGround() && !flies() && !isPassenger());
            return;
        }
        if (!(level() instanceof ServerLevel level) || !isAlive()) {
            return;
        }
        if (wounds != null && tickCount % 5 == 0) {
            wounds.rest(0.25f);
        }
        if (tickCount % 6 == 0 && !noPhysics && !isPassenger() && !level.noBlockCollision(this, getBoundingBox().deflate(0.12))) {
            makesRoom(level);
        }
        if (burnsOut > 0 && --burnsOut == 0) {
            hurtServer(level, level.damageSources().onFire(), getHealth() + 1000f);
        }
        if (shieldRest > 0) {
            shieldRest--;
        } else if (shield < shieldCapacity() && (shield > 0f || !armoured())) {
            shield = Math.min(shieldCapacity(), shield + shieldGain());
            entityData.set(DATA_SHIELD, shield);
        }
        if (litAt >= 0 && tickCount - litAt > 80) {
            lettingGo();
        }
        // Whoever changed sides, left or died is let go at once, even while its mind is switched off.
        LivingEntity held = getTargetUnchecked();
        if (outside(this) || held != null && !foe(held)) {
            brain.forget();
            noteTarget(null);
        }
    }

    /** Whether what it wears is no shield but power armour, as a Brute's is: broken once, it is gone. */
    private boolean armoured() {
        Arms.Body b = Arms.get().body(faction.modelId());
        return b != null && b.flags.contains("shield_depletion_is_permanent");
    }

    /** Ticks until its shield begins to come back. Armour takes as long as its own file says, not as long as a mind's. */
    private int shieldWait() {
        Arms.Body b = armoured() ? Arms.get().body(faction.modelId()) : null;
        return Math.max(1, Math.round((b == null ? vigour().shieldAfter() : Math.max(b.shieldAfter, vigour().shieldAfter())) * 20f));
    }

    /** How much of its shield comes back in a tick. */
    protected float shieldGain() {
        return vigour().shieldGain() / 20f / Math.max(0.05f, haloDifficulty().rechargeTime);
    }

    // ------------------------------------------------------------------ getting about

    public boolean flies() {
        return faction.has(HaloFactions.Ability.FLYING);
    }

    /** Sends a flyer somewhere. */
    public void fly(Vec3 to, float pace) {
        flies = to;
        flightPace = pace;
    }

    /** Keeps its eyes on a point; null looks ahead. */
    public void gaze(Vec3 at, float quick) {
        looksAt = at;
        turning = quick;
        if (at != null) {
            getLookControl().setLookAt(at.x, at.y, at.z, quick, quick);
        }
    }

    /** Where its eyes and its gun point; its feet may well go somewhere else. */
    @Override
    public Vec3 getLookAngle() {
        return calculateViewVector(getXRot(), yHeadRot);
    }

    /** Turns it on the spot. */
    public void turnTo(float yaw) {
        setYRot(yaw);
        setYHeadRot(yaw);
        setYBodyRot(yaw);
    }

    public void face(Vec3 way) {
        if (way.horizontalDistanceSqr() > 1.0e-6) {
            turnTo((float) Math.toDegrees(Math.atan2(-way.x, way.z)));
        }
    }

    @Override
    protected net.minecraft.world.entity.InterpolationHandler createInterpolationHandler() {
        return level().isClientSide() ? new Follows(this, getType().updateInterval()) : super.createInterpolationHandler();
    }

    /** Its feet: they go where they are told, straight on, without Minecraft's own idea of when to hop. */
    private static final class Feet extends net.minecraft.world.entity.ai.control.MoveControl {
        private Vec3 way;
        private float pace;

        Feet(HaloMobEntity mob) {
            super(mob);
        }

        @Override
        public void tick() {
            Vec3 to = way;
            way = null;
            if (to == null) {
                super.tick();
                return;
            }
            operation = Operation.WAIT;
            if (to.horizontalDistanceSqr() > 1.0e-6) {
                mob.setYRot(rotlerp(mob.getYRot(), (float) Math.toDegrees(Math.atan2(-to.x, to.z)), 90.0f));
            }
            // The last bit slowly, so that he does not overshoot.
            float near = (float) Math.min(1.0, Math.sqrt(to.horizontalDistanceSqr()) * 2.5);
            mob.setSpeed(pace * near * (float) mob.getAttributeValue(Attributes.MOVEMENT_SPEED));
        }
    }

    /** Has it take a step in a direction, at a share of its running speed. Holds for one tick. */
    public void steer(Vec3 way, float pace) {
        if (moveControl instanceof Feet feet) {
            feet.way = way;
            feet.pace = pace;
        }
    }

    /** Throws itself through the air; {@code landed} happens when it is down again. */
    public void leap(Vec3 speed, Runnable landed) {
        setDeltaMovement(speed);
        setOnGround(false);
        needsSync = true;
        leaping = true;
        landing = landed;
        stage().play(false, null, "leap_start");
    }

    /** Its feet go where it wants to; its body turns to whom it fights. */
    @Override
    protected void tickHeadTurn(float turn) {
        boolean aims = level().isClientSide() ? ready() : looksAt != null;
        if (!aims || stage().busy() && !level().isClientSide()) {
            super.tickHeadTurn(turn);
            return;
        }
        float off = Mth.wrapDegrees(yHeadRot - yBodyRot);
        yBodyRot = Mth.wrapDegrees(yBodyRot + Math.clamp(off, -20.0f, 20.0f));
    }

    @Override
    public void travel(Vec3 input) {
        if (level().isClientSide() || isInWater() || isInLava() || isPassenger()) {
            super.travel(input);
            return;
        }
        Vec3 now = getDeltaMovement();
        if (flies()) {
            glide(now);
            return;
        }
        Vec3 want = stage().step();
        if (sidles != null && want == null) {
            Vec3 off = sidles.subtract(position()).multiply(1.0, 0.0, 1.0);
            double far = off.length();
            want = far < 0.02 ? Vec3.ZERO : off.scale(Math.min(0.17, far * 0.5) / far);
        }
        double grip = onGround() ? GRIP : 0.008;
        if (want != null) {
            now = onGround() || !want.equals(Vec3.ZERO) ? new Vec3(want.x, now.y, want.z) : now;
        } else {
            double fast = Math.abs(input.z) + Math.abs(input.x) > 1.0e-4 && stunnedUntil <= tickCount && eatenBy == null ? getSpeed() : 0.0;
            double turn = Math.toRadians(getYRot());
            double x = -Math.sin(turn) * fast - now.x;
            double z = Math.cos(turn) * fast - now.z;
            double off = Math.hypot(x, z);
            double share = off < grip ? 1.0 : grip / off;
            now = now.add(leaping ? 0.0 : x * share, 0.0, leaping ? 0.0 : z * share);
        }
        setDeltaMovement(now);
        move(MoverType.SELF, now);
        now = getDeltaMovement();
        landed();
        setDeltaMovement(now.x, (now.y - getGravity()) * 0.98, now.z);
        calculateEntityAnimation(false);
    }

    /** Whoever threw himself through the air is down again. */
    protected final void landed() {
        if (leaping && onGround()) {
            leaping = false;
            Runnable done = landing;
            landing = null;
            if (done != null) {
                done.run();
            }
        }
    }

    private void glide(Vec3 now) {
        Vec3 want = Vec3.ZERO;
        double fast = runs / 20.0;
        if (flies != null) {
            Vec3 off = flies.subtract(position());
            double far = off.length();
            if (far > 0.4) {
                want = off.scale(Math.min(fast * flightPace, far * 0.15) / far);
                if (tickCount % 4 == 0 && !dev.halo3mc.arms.Paths.clear(level(), getEyePosition(), getEyePosition().add(off.scale(Math.min(3.0, far) / far)))) {
                    want = want.scale(0.3).add(0.0, fast * 0.8, 0.0);
                }
            } else {
                flies = null;
            }
        } else {
            // Hangs in the air, breathing, a little way over the ground.
            boolean low = !level().noCollision(this, getBoundingBox().move(0.0, -2.0, 0.0));
            want = new Vec3(0.0, Math.sin((tickCount + getId() * 7) * 0.09) * 0.012 + (low ? 0.05 : 0.0), 0.0);
        }
        Vec3 off = want.subtract(now);
        double gain = 0.03;
        now = off.length() < gain ? want : now.add(off.normalize().scale(gain));
        setDeltaMovement(now);
        move(MoverType.SELF, now);
        calculateEntityAnimation(true);
    }

    @Override
    protected void playStepSound(BlockPos at, BlockState on) {
        // Feet are heard by Halo's own tables (HaloActor), from the steps they really make.
        var body = Bodies.of(this);
        if (body == null || body.surfaces.isEmpty()) {
            super.playStepSound(at, on);
        }
    }

    // ------------------------------------------------------------------ acting

    /** Acts something out: {@link Stage#play}. */
    public float perform(boolean goes, Runnable done, String... labels) {
        return stage().play(goes, done, labels);
    }

    /** Tells everybody what it acts out. */
    public void show(String motion) {
        entityData.set(DATA_ACT, motion + "#" + ++acts);
    }

    public String act() {
        return entityData.get(DATA_ACT);
    }

    public int ping() {
        return entityData.get(DATA_PING);
    }

    /** Its whole body is taken up by something. */
    public boolean busy() {
        return stage().busy() || leaping || eatenBy != null;
    }

    public boolean busyHands() {
        return stage().busyHands() || eatenBy != null;
    }

    /** Has it stand in one of Halo's stances, as far as its body knows it; "" is its own way. */
    public void stance(String name) {
        stance = name.isEmpty() || stage().knows(name) ? name : "";
    }

    /** Steps sideways to a spot next to it, whatever its legs were up to; null lets them go again. */
    public void sidle(Vec3 to) {
        sidles = to;
    }

    public String stance() {
        return entityData.get(DATA_STANCE);
    }

    public void crouch(boolean down) {
        ducks = down;
    }

    public boolean isCrouched() {
        return ducks || !stage().knows("crouch");
    }

    public boolean stunned() {
        return tickCount < stunnedUntil;
    }

    public boolean isBerserk() {
        return entityData.get(DATA_BERSERK);
    }

    public void goBerserk() {
        if (!isBerserk()) {
            entityData.set(DATA_BERSERK, true);
            brain.legs.halt();
            perform(false, null, "go_berserk", "berserk");
            brain.speech.cry("brsrk");
            Speech.happens(this, "berserk", null, "");
        }
    }

    public void calmDown() {
        entityData.set(DATA_BERSERK, false);
    }

    // ------------------------------------------------------------------ hands

    /** The game's id of what it holds; empty for bare hands. */
    public String weaponId() {
        String own = entityData.get(DATA_WEAPON);
        return !own.equals(USUAL) ? own : faction.weaponId() == null ? "" : faction.weaponId();
    }

    public String guise() {
        return entityData.get(DATA_GUISE);
    }

    public void guise(String model) {
        entityData.set(DATA_GUISE, model);
        if (brain != null) {
            brain.speech.anew();
        }
    }

    /** Puts something else in its hands; empty for nothing at all. */
    public void wield(String id) {
        entityData.set(DATA_WEAPON, id);
        arm = null;
    }

    /** Has it bring what its kind brings in Halo's own missions, as often as they do. */
    public void equip() {
        String id = HaloArsenal.get().pick(faction, getRandom());
        if (id != null) {
            wield(id);
        }
    }

    /** How it fights with that. */
    public HaloFactions.AttackMode attackMode() {
        String own = entityData.get(DATA_WEAPON);
        if (own.equals(USUAL)) {
            return faction.attackMode();
        }
        return own.isEmpty() ? HaloFactions.AttackMode.MELEE : own.equals("energy_sword") ? HaloFactions.AttackMode.MELEE_LUNGER
                : own.equals("gravity_hammer") ? HaloFactions.AttackMode.MELEE_SMASHER : HaloFactions.AttackMode.RANGED;
    }

    /** What it holds, by the kit's path or the game's id. */
    public String weaponPath() {
        String id = weaponId();
        return id.isEmpty() ? faction.builtInWeaponId() == null ? "" : HaloWeaponItem.kitId(faction.builtInWeaponId()) : HaloWeaponItem.kitId(id);
    }

    /** What it shoots with, held or built in; "" when it only strikes. */
    public String rangedWeaponId() {
        HaloFactions.AttackMode mode = attackMode();
        if (mode != HaloFactions.AttackMode.RANGED && mode != HaloFactions.AttackMode.BUILT_IN_RANGED) {
            return "";
        }
        return !weaponId().isEmpty() ? weaponId() : faction.builtInWeaponId() == null ? "" : faction.builtInWeaponId();
    }

    /** The gun it shoots with, or null. */
    public BotGun gun() {
        if (arm == null && !level().isClientSide() && brain != null && !rangedWeaponId().isEmpty()) {
            Arms.Weapon weapon = Arms.get().weapon(HaloWeaponItem.kitId(rangedWeaponId()));
            arm = weapon == null || weapon.barrels.isEmpty() ? null : new BotGun(weapon, brain.mind, getRandom());
        }
        return arm;
    }

    public int roundsLeft() {
        return arm == null ? -1 : arm.gun.loaded;
    }

    /** A point near the muzzle of whatever somebody holds. */
    public static Vec3 muzzlePoint(LivingEntity shooter) {
        Vec3 look = shooter.getLookAngle();
        Vec3 right = new Vec3(-look.z, 0.0, look.x).normalize().scale(0.30);
        return shooter.getEyePosition().add(look.scale(0.55)).add(right).add(0, -0.18, 0);
    }

    /** One tick of handling its gun. */
    public void fire(ServerLevel level, BotGun gun, boolean may, Entity target, Vec3 point) {
        may &= !dev.halo3mc.story.Cutscene.quiet(this);
        boolean was = gun.reloading();
        int shots = gun.tick(level, this, haloDifficulty(), may, target, point, muzzlePoint(this));
        if (gun.reloading() && !was) {
            perform(false, null, "reload_1", "reload", "o_h_exit");
        }
        if (shots > 0) {
            entityData.set(DATA_SHOTS, shots() + shots);
        }
    }

    /** Whether it may use its own gun where it sits. */
    public boolean firesFromSeat() {
        return getVehicle() instanceof dev.halo3mc.vehicle.HaloVehicleEntity v && v.crew().handsFree(this);
    }

    public int shots() {
        return entityData.get(DATA_SHOTS);
    }

    public boolean ready() {
        return entityData.get(DATA_READY);
    }

    /** Lays hands, or whatever it has, on somebody. */
    public void strike(ServerLevel level, LivingEntity who) {
        Arms.Weapon held = Arms.get().weapon(weaponPath());
        if (held != null && held.path.contains("gravity_hammer")) {
            Shots.of(level).hammer(this, who.position().add(0.0, 0.4, 0.0), getLookAngle());
        }
        Blows.claw(level, this, who);
    }

    @Override
    public boolean doHurtTarget(ServerLevel level, Entity target) {
        return mayStrikeVictim(target) && Blows.claw(level, this, target);
    }

    /** Throws or puts on a piece of equipment by the kit's path; false when it has no such thing here. */
    public boolean useGear(ServerLevel level, String path, String how, Brain.Known at) {
        String name = path.substring(path.lastIndexOf('/') + 1).replaceAll("\\..*", "").replace("_equipment", "");
        String kind = switch (name) {
            case "bubbleshield" -> "bubble_shield";
            case "instantcover" -> "deployable_cover";
            case "jammer" -> "radar_jammer";
            case "powerdrain" -> "power_drainer";
            case "gravlift" -> "grav_lift";
            case "tripmine" -> "trip_mine";
            case "superflare" -> "flare";
            case "autoturret" -> "auto_turret";
            case "regenerator" -> "regenerator";
            default -> "";
        };
        if (kind.isEmpty() || Arms.get().body("gear_" + kind) == null
                || !level.getEntitiesOfClass(HaloGear.class, getBoundingBox().inflate(24.0), g -> g.kind().equals(kind)).isEmpty()) {
            return false; // one of a kind is enough for all of them
        }
        if (how.equals("throw_at_enemy")) {
            face(at.at.subtract(position()));
        }
        return perform(false, () -> HaloGear.toss(level, this, kind), "throw_equipment", "throw_grenade") > 0.0f || HaloGear.toss(level, this, kind) != null;
    }

    /** A Grunt pulls the pins of the two he has in his hands. */
    public void lightUp() {
        if (litAt < 0) {
            litAt = tickCount;
            brain.speech.cry("kamikaze", "brsrk");
        }
    }

    /** And there they go, wherever he is by now. */
    public void lettingGo() {
        if (litAt < 0 || !(level() instanceof ServerLevel level)) {
            return;
        }
        litAt = -1;
        Arms.Round round = Grenades.round("plasma_grenade");
        if (round != null) {
            Arms.Hurt hurt = Arms.get().hurts.get(round.burstHurt);
            Vec3 at = position().add(0.0, getBbHeight() * 0.5, 0.0);
            for (int i = 0; i < 2 && hurt != null; i++) {
                Shots.of(level).show(round.burstAirborne.isEmpty() ? round.burstGround : round.burstAirborne, this, at, new Vec3(0.0, 1.0, 0.0), new Vec3(0.0, 1.0, 0.0));
                Shots.of(level).blast(this, hurt, at, null, 1.0f, e -> true);
            }
        }
        if (isAlive()) {
            kill(level);
        }
    }

    // ------------------------------------------------------------------ the Flood

    public Feeding feeding() {
        if (feeding == null) {
            feeding = new Feeding(this);
        }
        return feeding;
    }

    /** It holds on to somebody. */
    public boolean feeds() {
        return feeding != null && feeding.on();
    }

    // ------------------------------------------------------------------ carried off

    /** What those wear who kneel and wait for somebody to free them. */
    private static final String CAPTIVE = "halo3mc.captive";
    private dev.halo3mc.mind.Snatch snatch;

    /** Has it carry somebody off to a place; null lets him go. */
    public void snatches(HaloMobEntity whom, Vec3 to) {
        if (snatch != null) {
            dev.halo3mc.mind.Snatch last = snatch;
            snatch = null;
            last.over();
        }
        if (whom != null) {
            brain.forget();
            snatch = dev.halo3mc.mind.Snatch.of(this, whom, to);
        }
    }

    public dev.halo3mc.mind.Snatch snatch() {
        return snatch;
    }

    /** Whether it kneels there and waits for somebody to free it. */
    public boolean captive() {
        return entityTags().contains(CAPTIVE);
    }

    public void captive(boolean is) {
        if (is == captive()) {
            return;
        }
        if (is) {
            addTag(CAPTIVE);
            brain.forget();
            stage().stop();
        } else {
            removeTag(CAPTIVE);
            dev.halo3mc.mind.Snatch.frees(this);
        }
    }

    /** Whether somebody has it in his hands. */
    public boolean slung() {
        return getVehicle() instanceof HaloMobEntity;
    }

    /** Whether it can do nothing at all, and nobody means it any harm. */
    public boolean taken() {
        return slung() || !level().isClientSide() && captive();
    }

    /** Over the shoulder that has no gun before it. */
    @Override
    protected Vec3 getPassengerAttachmentPoint(Entity who, net.minecraft.world.entity.EntityDimensions size, float scale) {
        double turn = Math.toRadians(yBodyRot), side = size.width() * 0.36, on = size.width() * 0.2;
        return new Vec3(Math.cos(turn) * side - Math.sin(turn) * on, size.height() * 0.80, Math.sin(turn) * side + Math.cos(turn) * on);
    }

    /** Something has got hold of it. */
    public boolean eaten() {
        return eatenBy != null;
    }

    /** An Infection Form has hold of it; returns how long the struggle takes. */
    public float seized(HaloMobEntity by) {
        eatenBy = by;
        brain.legs.halt();
        stance("");
        float took = perform(false, null, "infection_wrestle");
        float then = 0.0f;
        HaloMotions.Motion morph = stage().find("morph");
        if (morph != null) {
            then = morph.seconds();
        }
        brain.speech.cry("panic_infctnfrm", "pain_mjr");
        if (took > 0.0f) {
            stage().hold(then);
        }
        return took + then;
    }

    public void released(HaloMobEntity by) {
        if (eatenBy == by) {
            eatenBy = null;
            stage().stop();
        }
    }

    /** Leaves without a body, because something else has it. */
    public void vanish() {
        entityData.set(DATA_GONE, true);
        discard();
    }

    /** It has been somebody else until now: as badly hurt, on the same side, after the same enemy. */
    public void becomes(HaloMobEntity was, String motion) {
        joins(was);
        setYRot(was.getYRot());
        yBodyRot = yBodyRotO = was.yBodyRot;
        yHeadRot = yHeadRotO = was.yHeadRot;
        setHealth(Math.max(1.0f, getMaxHealth() * was.getHealth() / Math.max(1.0f, was.getMaxHealth())));
        if (was.hasCustomName()) {
            setCustomName(was.getCustomName());
        }
        perform(false, null, motion);
        if (was.brain.target != null) {
            brain.tell(was.brain.target.who, was.brain.target.at);
        }
    }

    /** Belongs to whatever another belongs to: it came out of him, or got up in his place. */
    public void joins(HaloMobEntity other) {
        other.entityTags().forEach(this::addTag);
    }

    /** A Carrier comes apart. */
    public void detonate(ServerLevel level) {
        if (isAlive()) {
            kill(level);
        }
    }

    // ------------------------------------------------------------------ shield and wounds

    public float shieldCapacity() {
        return vigour().shield();
    }

    public float shieldEnergy() {
        return shield;
    }

    public float shieldFraction() {
        float max = shieldCapacity();
        return max <= 0f ? 0f : Math.clamp(entityData.get(DATA_SHIELD) / max, 0f, 1f);
    }

    public boolean hasShield() {
        return shieldCapacity() > 0f && entityData.get(DATA_SHIELD) > 0f;
    }

    /** Takes all of its shield away, and with it the strength to get it back soon. */
    public void drainShield() {
        shield = 0f;
        entityData.set(DATA_SHIELD, 0f);
        shieldRest = Math.max(shieldRest, 60);
    }

    /** A regenerator is near. Armour takes its time even so, and can be shot to pieces meanwhile. */
    public void mendShield() {
        if (shieldCapacity() > 0f && shield < shieldCapacity() && (shield > 0f || !armoured())) {
            shield = Math.min(shieldCapacity(), shield + shieldCapacity() / (armoured() ? 160f : 35f));
            entityData.set(DATA_SHIELD, shield);
            shieldRest = armoured() ? shieldRest : 0;
        }
    }

    /** Gives it some of its shield back. */
    public void feedShield(float points) {
        shield = Math.min(shieldCapacity(), shield + points);
        entityData.set(DATA_SHIELD, shield);
    }

    public void fillShield() {
        shield = shieldCapacity();
        entityData.set(DATA_SHIELD, shield);
        shieldRest = 0;
    }

    /** Whether a Jackal has his shield in front of him. */
    public boolean shieldRaised() {
        return faction.has(HaloFactions.Ability.SHIELD_REGION) && hasShield() && !stunned() && (ready() || tickCount < raisedUntil);
    }

    private Wounds wounds() {
        if (wounds == null) {
            var body = Bodies.of(this);
            wounds = body == null ? null : new Wounds(body, getMaxHealth() / Arms.HEALTH);
        }
        return wounds;
    }

    public Map<String, String> brokenRegions() {
        String now = entityData.get(DATA_BROKEN);
        if (!now.equals(brokenText)) {
            broken = Wounds.read(now);
            brokenText = now;
        }
        return broken;
    }

    @Override
    public String regionState(String region) {
        if (region.equals("shield") && faction.has(HaloFactions.Ability.SHIELD_REGION)) {
            return shieldLeft() > 0f && shieldRaised() ? "whole" : "drained";
        }
        return brokenRegions().getOrDefault(region, "whole");
    }

    @Override
    public float shieldLeft() {
        return level().isClientSide() ? entityData.get(DATA_SHIELD) : shield;
    }

    /** Whether somebody else has its body now. */
    public boolean isVisualSuppressed() {
        return entityData.get(DATA_GONE);
    }

    @Override
    public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
        if (isInvulnerable() && source.getEntity() instanceof Player && team() != HaloFactions.Team.UNSC && team() != HaloFactions.Team.FORERUNNER
                && !dev.halo3mc.arena.Arenas.apart(level)) {
            setPermanentlyInvulnerable(false); // it was only kept until somebody came
        }
        if (taken() && !source.is(net.minecraft.tags.DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            return false; // they want him alive, and so does everybody else
        }
        if (amount <= 0f || isInvulnerableTo(level, source)) {
            if (faction == HaloFactions.MONITOR && source.getEntity() instanceof net.minecraft.server.level.ServerPlayer p) {
                dev.halo3mc.story.Moments.struck(p, this);
            }
            return false;
        }
        LivingEntity by = source.getEntity() instanceof LivingEntity l && l != this ? l : null;
        if (by instanceof Player && team() != HaloFactions.Team.UNSC && team() != HaloFactions.Team.FORERUNNER) {
            if (source instanceof Blow b && b.kind() == Blow.Kind.MELEE && dev.halo3mc.combat.Skulls.on(level, dev.halo3mc.combat.Skulls.Skull.BLACK_EYE)) {
                dev.halo3mc.HaloShields.fill(by.getUUID());
            }
        }
        if (by != null && (faction.has(HaloFactions.Ability.RETALIATES_ONLY) || !foe(by) && !(by instanceof HaloMobEntity) && !(by instanceof Player))) {
            grudge = by.getUUID();
            grudgeUntil = tickCount + 200;
        }
        raisedUntil = tickCount + 100;
        float health = getHealth();
        float had = shield;
        boolean broke = false;
        float damage = amount;
        float points = 0f;
        if (source instanceof Blow blow && wounds() != null) {
            float scale = blow.points <= 0f ? 1f : amount / (blow.points * Arms.HEALTH);
            boolean against = by instanceof Player && team() != HaloFactions.Team.UNSC && team() != HaloFactions.Team.FORERUNNER;
            if (against && dev.halo3mc.combat.Skulls.on(level, dev.halo3mc.combat.Skulls.Skull.MYTHIC)) {
                scale *= 0.5f;
            }
            var harm = wounds().take(blow, shield, scale, against && dev.halo3mc.combat.Skulls.on(level, dev.halo3mc.combat.Skulls.Skull.TILT));
            var shots = Shots.of(level);
            points = harm.shield + harm.body;
            if (harm.shield > 0f) {
                shield = Math.max(0f, shield - harm.shield);
                shieldRest = shieldWait();
                if (harm.shieldBroke) {
                    broke = true;
                    shield = 0f;
                    if (!wounds.body.shieldGone.isEmpty()) {
                        shots.wear(wounds.body.shieldGone, this, "", null);
                    }
                }
                entityData.set(DATA_SHIELD, shield);
            }
            harm.kills |= blow.behind;
            breakParts(shots, harm, blow.getEntity());
            shattered |= harm.shatters;
            damage = harm.kills ? getHealth() + getAbsorptionAmount() + 1000f : harm.body * Arms.HEALTH;
        } else if (shieldCapacity() > 0f && shield > 0f && !faction.has(HaloFactions.Ability.SHIELD_REGION)) {
            HaloShields.Absorb left = HaloShields.absorbPool(shield, damage);
            broke = left.shieldLeft() <= 0f;
            shield = left.shieldLeft();
            shieldRest = shieldWait();
            entityData.set(DATA_SHIELD, shield);
            damage = left.healthDamage();
            points = amount / Arms.HEALTH;
        } else {
            points = amount / Arms.HEALTH;
        }
        if (damage > 0f && getHealth() - damage < 0.02f) {
            damage += 0.02f; // nobody lives on because of how numbers are rounded
        }
        boolean result = damage > 0f && super.hurtServer(level, source, damage);
        if (!result && had == shield) {
            return false;
        }
        float lost = Math.max(0f, health - getHealth());
        brain.hurt(shieldCapacity() <= 0f ? 0f : (had - shield) / shieldCapacity(), lost / getMaxHealth(), broke, by);
        if (isAlive()) {
            flinch(points, broke, source);
            String kind = kindOf(source);
            if (by != null) {
                Speech.happens(this, "damage", by, kind);
            }
            if (result) {
                brain.speech.cry(lost > getMaxHealth() * 0.4f ? "pain_mjr" : lost > getMaxHealth() * 0.15f ? "pain_mdm" : "pain", "pain");
            } else if (broke) {
                brain.speech.cry("pain_shld", "pain");
            }
        }
        return true;
    }

    /** Halo's name for what a blow was. */
    private static String kindOf(DamageSource source) {
        if (source instanceof Blow b) {
            return switch (b.kind()) {
                case EXPLOSION -> "grenade";
                case MELEE -> "melee";
                case FLAME -> "flame";
                case CRASH -> "vehicle";
                default -> "bullet";
            };
        }
        return "";
    }

    /** It loses its footing for a moment, from one side. @return whether its body knows how */
    private boolean reels(int from) {
        hardPing = tickCount;
        stage().stop();
        HaloMotions g = stage().graph();
        Arms.Weapon w = Arms.get().weapon(weaponPath());
        var m = g == null ? null : g.hurt("combat", w == null ? "unarmed" : g.nearest(w.held), w == null ? "any" : w.name, "h_ping", from);
        if (m != null) {
            stage().play(HaloMotions.variant(m, getRandom().nextFloat()), true, null);
        }
        return m != null;
    }

    /** Something took hold of it from there and tore at it. */
    public void stagger(Vec3 from) {
        if (!isPassenger() && onGround() && eatenBy == null && tickCount - hardPing >= 20) {
            Vec3 way = position().subtract(from);
            reels(HaloMotions.side(way.x, way.z, yBodyRot));
        }
    }

    /** A blow goes through its whole body: a little one makes it wince, a hard one makes it stagger. */
    private void flinch(float points, boolean broke, DamageSource source) {
        Minds.Vitality v = brain.mind.vitality;
        float all = Math.max(1f, getMaxHealth() / Arms.HEALTH + shieldCapacity());
        float fades = Math.max(0.05f, v.currentDamageDecayTime());
        pain = Math.max(0f, pain - Math.max(0, tickCount - painAt - v.currentDamageDecayDelay() * 20f) / 20f / fades) + points / all;
        painAt = tickCount;
        float hard = hasShield() ? v.hardPingThresholdWithShields() : v.hardPingThresholdNoShields();
        if (hard <= 0f) {
            hard = 1f;
        }
        boolean stagger = (pain >= hard || broke) && tickCount - hardPing >= v.hardPingMinInterruptTime() * 20f && !isPassenger() && onGround() && eatenBy == null;
        boolean wince = !stagger && tickCount - softPing >= Math.max(3f, v.softPingMinInterruptTime() * 20f);
        if (stagger || wince) {
            Vec3 way = source instanceof Blow b ? b.way : source.getSourcePosition() == null ? getLookAngle().scale(-1.0) : position().subtract(source.getSourcePosition());
            int from = HaloMotions.side(way.x, way.z, yBodyRot);
            softPing = tickCount;
            if (stagger) {
                pain = 0f;
                if (reels(from)) {
                    return;
                }
            }
            entityData.set(DATA_PING, (ping() / 8 + 1) * 8 + from);
        }
        if (v.stunThreshold() > 0f && points / all >= v.stunThreshold() && source instanceof Blow b && b.kind() == Blow.Kind.MELEE && brain.mind.can("stunned")) {
            stunnedUntil = tickCount + Math.round(v.stunTimeBounds().roll(getRandom()) * 20f);
        }
    }

    private void breakParts(Shots shots, Wounds.Harm harm, Entity by) {
        if (harm.then.isEmpty()) {
            return;
        }
        float over = Wounds.play(shots, this, harm, by);
        if (over > 0f) {
            burnsOut = Math.max(1, Math.round(over * 20f));
        }
        entityData.set(DATA_BROKEN, wounds.text() + paint);
    }

    /** Paints it in one of the colours teams have; less than 0 for its own. */
    protected void paint(int team) {
        paint = team < 0 ? "" : PAINT + "=" + team + ";";
        entityData.set(DATA_BROKEN, (wounds == null ? "" : wounds.text()) + paint);
    }

    @Override
    public void die(DamageSource source) {
        boolean gone = shattered || faction.has(HaloFactions.Ability.CARRIER_EXPLOSION);
        if (level() instanceof ServerLevel level && !dead) {
            if (feeding != null) {
                feeding.drop();
            }
            snatches(null, null);
            LivingEntity by = source.getEntity() instanceof LivingEntity l ? l : null;
            brain.speech.cry(source instanceof Blow b && b.toTheHead(Bodies.of(this)) ? "dth_hdsht" : fallDistance > 8.0 ? "dth_fall" : "dth", "dth");
            Speech.happens(this, "death", by, kindOf(source));
            dev.halo3mc.mind.Chatter.fell(this, by);
            if (faction.id().startsWith("grunt") && source instanceof Blow party && party.toTheHead(Bodies.of(this)) && dev.halo3mc.combat.Skulls.on(level, dev.halo3mc.combat.Skulls.Skull.GRUNT_BIRTHDAY)) {
                Shots.of(level).wear("objects/characters/grunt/fx/grunt_birthday_party", this, "", null);
            }
            HaloEntities.onFactionDeath(level, this, by);
            if (wounds != null) {
                breakParts(Shots.of(level), wounds.die(source instanceof Blow last ? last : null, gone), by);
            }
        }
        super.die(source);
        if (level() instanceof ServerLevel level) {
            boolean turned = HaloFloodBehaviour.rises(level, this, source);
            corpse = turned || gone ? null : HaloCorpse.of(level, this, source);
            if (turned || corpse != null || gone) {
                entityData.set(DATA_GONE, true);
            }
            if (!bound()) {
                spill(level);
            }
            if (litAt >= 0) {
                lettingGo();
            }
        }
    }

    /** Whatever throws the dead about throws what they leave behind. */
    @Override
    public void push(double x, double y, double z) {
        if (corpse != null && corpse.tickCount == 0) {
            corpse.push(x, y, z);
        } else {
            super.push(x, y, z);
        }
    }

    /** How badly it had just been hurt, as a share of all it can take. */
    float agony() {
        return pain;
    }

    /** Which parts of it are off, as told to everybody. */
    String brokenText() {
        return entityData.get(DATA_BROKEN);
    }

    /** Infection Forms come out of what is left of it. */
    private void spill(ServerLevel level) {
        Arms.Body body = Bodies.of(this);
        float most = body == null ? 0f : body.unit.number("death_spawn_count") * (1f + brain.hardness().infectionForms());
        int count = (int) most + (getRandom().nextFloat() < most % 1f ? 1 : 0);
        count = Math.min(count, 40 - level.getEntitiesOfClass(HaloMobEntity.class, getBoundingBox().inflate(24.0), e -> e.faction == HaloFactions.FLOOD_INFECTION).size());
        for (int i = 0; i < count; i++) {
            double angle = getRandom().nextDouble() * Math.PI * 2.0;
            HaloMobEntity one = HaloWeapons.spawnFaction(level, HaloFactions.FLOOD_INFECTION.id(), position().add(Math.cos(angle) * 0.5, 0.6, Math.sin(angle) * 0.5));
            if (one != null) {
                double fast = 0.12 + getRandom().nextDouble() * 0.2;
                one.leap(new Vec3(Math.cos(angle) * fast, 0.3 + getRandom().nextDouble() * 0.2, Math.sin(angle) * fast), null);
                one.joins(this);
            }
        }
    }

    @Override
    public net.minecraft.world.entity.SpawnGroupData finalizeSpawn(net.minecraft.world.level.ServerLevelAccessor level,
            net.minecraft.world.DifficultyInstance difficulty, net.minecraft.world.entity.EntitySpawnReason reason,
            net.minecraft.world.entity.SpawnGroupData group) {
        equip();
        return super.finalizeSpawn(level, difficulty, reason, group);
    }

    @Override
    protected void dropCustomDeathLoot(ServerLevel level, DamageSource source, boolean playerKill) {
        if (dev.halo3mc.match.Matches.of(level) != null) {
            return;
        }
        super.dropCustomDeathLoot(level, source, playerKill);
        String id = rangedWeaponId();
        if (id.isBlank() || !id.equals(weaponId()) || HaloWeapons.weaponItem(id) == null) {
            return;
        }
        ItemStack stack = new ItemStack(HaloWeapons.weaponItem(id));
        stack.set(HaloComponents.WEAPON_STATE, HaloGroundWeaponEntity.dropState(id, dev.halo3mc.combat.Skulls.on(level, dev.halo3mc.combat.Skulls.Skull.FAMINE) ? Math.max(1, roundsLeft() / 2) : roundsLeft()));
        HaloGroundWeaponEntity gun = HaloGroundWeaponEntity.create(level, getX(), getY() + 0.3, getZ(), stack, HaloGroundWeaponEntity.MODE_LOOT, null,
                HaloGroundWeaponEntity.yawFromSpot(blockPosition(), 31L * id.hashCode() + getId())).from(this);
        if (level.addFreshEntity(gun)) {
            dev.halo3mc.combat.Litter.of(level).gun(gun);
        }
    }

    @Override
    public void makePoofParticles() {
        // Halo's dead do not go up in smoke.
    }

    @Override
    protected SoundEvent getHurtSound(DamageSource source) {
        return null; // {@link Speech} cries for it
    }

    @Override
    protected SoundEvent getDeathSound() {
        return null;
    }

    @Override
    protected SoundEvent getAmbientSound() {
        return null;
    }

    // ------------------------------------------------------------------ saved

    @Override
    protected void addAdditionalSaveData(ValueOutput output) {
        super.addAdditionalSaveData(output);
        output.putString("HaloWeapon", entityData.get(DATA_WEAPON));
        output.putString("Guise", guise());
        put(output, "SquadLeaderId", squadLeaderId);
        put(output, "Follows", followed);
        if (overrunSite != null) {
            output.putLong("HaloOverrunAnchor", overrunSite.asLong());
        }
        if (post != null) {
            output.putLong("Post", BlockPos.containing(post).asLong());
        }
        output.putBoolean("HoldsPost", holds);
        output.putBoolean("Friend", friend());
        output.putFloat("Shield", shield);
        if (wounds != null) {
            output.putString("Broken", wounds.text());
        }
    }

    private static void put(ValueOutput output, String key, Object value) {
        if (value != null) {
            output.putString(key, value.toString());
        }
    }

    @Override
    protected void readAdditionalSaveData(ValueInput input) {
        super.readAdditionalSaveData(input);
        // Map makers can stand somebody without a mind of his own in any stance of his animation graph.
        input.getString("HaloPose").filter(p -> stage().knows(p)).ifPresent(p -> entityData.set(DATA_STANCE, p));
        wield(input.getStringOr("HaloWeapon", USUAL));
        guise(input.getStringOr("Guise", ""));
        squadLeaderId = uuid(input.getStringOr("SquadLeaderId", ""));
        followed = uuid(input.getStringOr("Follows", ""));
        overrunSite = input.getLong("HaloOverrunAnchor").map(BlockPos::of).orElse(null);
        post = input.getLong("Post").map(l -> Vec3.atBottomCenterOf(BlockPos.of(l))).orElse(null);
        holds = input.getBooleanOr("HoldsPost", false);
        entityData.set(DATA_FRIEND, input.getBooleanOr("Friend", false));
        shield = Math.min(shieldCapacity(), input.getFloatOr("Shield", shieldCapacity()));
        entityData.set(DATA_SHIELD, shield);
    }

    private static UUID uuid(String raw) {
        try {
            return raw.isBlank() ? null : UUID.fromString(raw);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
