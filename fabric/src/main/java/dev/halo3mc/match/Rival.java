package dev.halo3mc.match;

import dev.halo3mc.HaloDifficulty;
import dev.halo3mc.HaloShields;
import dev.halo3mc.arms.Arms;
import dev.halo3mc.arms.BotGun;
import dev.halo3mc.arms.Guns;
import dev.halo3mc.combat.HaloGroundWeaponEntity;
import dev.halo3mc.combat.HaloWeaponItem;
import dev.halo3mc.combat.HaloWeapons;
import dev.halo3mc.entity.HaloEntities;
import dev.halo3mc.entity.HaloFactions;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.mind.Rivalry;
import dev.halo3mc.physics.HaloChiefMovement;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.EntitySpawnReason;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

/** A bot in a match. He has a player's body, a player's legs and a player's two guns; only his head is his own. */
public final class Rival extends HaloMobEntity {
    /**
     * Something he has set his mind on.
     *
     * @param thing what lies there for the taking, or null
     */
    public record Goal(String name, Vec3 at, float worth, float near, boolean stays, HaloGroundWeaponEntity thing) {
    }

    private Match match;
    private Seat seat;
    private final BotGun[] guns = new BotGun[2];
    private final String[] ids = {"", ""};
    private int hand;
    private boolean carries;
    private int swaps;
    private final Map<Integer, Integer> noUse = new HashMap<>();
    private final float likes = getRandom().nextFloat();

    public Rival(EntityType<? extends Monster> type, Level level) {
        super(type, level, HaloFactions.SPARTAN);
    }

    /** Has a bot come into the map; null when that did not work. */
    static Rival set(Match match, Seat seat, Spawns.Place at) {
        Rival r = HaloEntities.RIVAL.create(match.level, EntitySpawnReason.EVENT);
        if (r == null) {
            return null;
        }
        r.match = match;
        r.seat = seat;
        r.snapTo(at.at().x, at.at().y, at.at().z, at.yaw(), 0.0f);
        r.turnTo(at.yaw());
        r.setCustomName(net.minecraft.network.chat.Component.literal(seat.name));
        r.paint(seat.colour());
        r.give(0, seat.traits.first.isEmpty() ? "assault_rifle" : seat.traits.first);
        r.give(1, seat.traits.second);
        r.hold(0);
        r.brain().supply(seat.traits.grenades < 0 ? 2 : seat.traits.grenades);
        r.fillShield();
        return match.level.addFreshEntity(r) ? r : null;
    }

    public Seat seat() {
        return seat;
    }

    public Match match() {
        return match;
    }

    // ------------------------------------------------------------------ guns

    private void give(int slot, String name) {
        String id = Pack.id(name);
        ids[slot] = id;
        Arms.Weapon w = id.isEmpty() ? null : Arms.get().weapon(HaloWeaponItem.kitId(id));
        guns[slot] = w == null || w.barrels.isEmpty() ? null
                : new BotGun(w, new Rivalry.Hand(brain().mind, w, getRandom(), skill()), getRandom(), true);
        if (guns[slot] != null) {
            Guns.read(guns[slot].gun, Guns.state(HaloGroundWeaponEntity.freshStack(id)));
        }
    }

    private void hold(int slot) {
        hand = slot;
        wield(ids[slot]);
    }

    @Override
    public BotGun gun() {
        return carries || match == null ? null : guns[hand];
    }

    /** How well he plays, 0 to 3. */
    public int skill() {
        return match == null ? 1 : match.setup.skill();
    }

    /** Takes whichever of his guns is better for somebody that far off. */
    public void arms(double far) {
        if (carries || tickCount < swaps) {
            return;
        }
        double here = worth(hand, far), there = worth(1 - hand, far);
        if (there > here + (here <= 0.0 ? 0.0 : 2.0)) {
            swaps = tickCount + 30;
            hold(1 - hand);
            perform(false, null, "ready", "put_away");
        }
    }

    private double worth(int slot, double far) {
        if (ids[slot].isEmpty()) {
            return -10.0;
        }
        BotGun g = guns[slot];
        if (g != null && g.empty()) {
            return -5.0;
        }
        return use(ids[slot], far) + (g != null && g.full() < 0.15f ? -1.5 : 0.0);
    }

    /** Puts guns into his hands: he had them before anybody saw him. */
    void arm(String first, String second, int grenades) {
        give(0, first);
        give(1, second);
        hold(0);
        brain().supply(grenades);
    }

    /** What he has in one of his two places, or nothing. */
    String carried(int slot) {
        return ids[slot];
    }

    /** Whether he would do well to look for better guns. */
    boolean poor() {
        return Math.max(use(ids[0], 16.0), use(ids[1], 16.0)) < 7.0 || ids[1].isEmpty() || worth(0, 16.0) < 0.0 && worth(1, 16.0) < 0.0;
    }

    /** How good a gun is for somebody that far off, 0 to 10. */
    static double use(String id, double far) {
        return switch (id) {
            case "rocket_launcher" -> far < 5.0 ? 3.0 : far < 30.0 ? 9.5 : 6.0;
            case "energy_sword" -> far < 7.0 ? 9.5 : far < 14.0 ? 6.0 : 1.0;
            case "gravity_hammer" -> far < 6.0 ? 9.0 : far < 12.0 ? 5.5 : 1.0;
            case "shotgun" -> far < 6.0 ? 9.0 : far < 11.0 ? 5.0 : 1.5;
            case "mauler" -> far < 5.0 ? 7.5 : far < 9.0 ? 4.5 : 1.5;
            case "sniper_rifle", "beam_rifle" -> far < 8.0 ? 3.0 : far < 20.0 ? 6.5 : 9.5;
            case "spartan_laser" -> far < 10.0 ? 2.0 : 6.5;
            case "battle_rifle" -> far < 8.0 ? 5.5 : 8.0;
            case "carbine" -> far < 8.0 ? 5.0 : 7.5;
            case "fuel_rod_gun", "brute_shot" -> far < 5.0 ? 4.0 : far < 24.0 ? 7.5 : 4.0;
            case "missile_pod", "flamethrower" -> far < 9.0 ? 5.5 : 3.0;
            case "assault_rifle" -> far < 12.0 ? 6.0 : far < 20.0 ? 4.0 : 2.0;
            case "smg", "spiker", "plasma_rifle", "needler" -> far < 11.0 ? 5.5 : far < 17.0 ? 3.5 : 1.5;
            case "magnum" -> far < 14.0 ? 4.5 : 3.5;
            case "plasma_pistol" -> 3.0;
            default -> 1.0;
        };
    }

    /** How much better off he would be with something that lies about, 0 for not at all. */
    private double wants(HaloGroundWeaponEntity e) {
        ItemStack s = e.getItem();
        if (s.getItem() instanceof dev.halo3mc.combat.HaloGrenadeItem) {
            return brain().supplies() < 2 ? 2.5 : 0.0;
        }
        String id = e.weaponId();
        if (id == null || !seat.traits.mayTake || Pack.burden(id)) {
            return 0.0;
        }
        for (int i = 0; i < 2; i++) {
            if (ids[i].equals(id)) {
                return guns[i] == null ? 0.0 : guns[i].def.magazine() == null ? Guns.state(s).battery() > guns[i].gun.battery + 0.3f ? 2.0 : 0.0
                        : guns[i].gun.spare < guns[i].def.magazine().loaded ? 2.0 : 0.0;
            }
        }
        double it = use(id, 6.0) + use(id, 18.0) + use(id, 34.0) * 0.4;
        double own = Double.MAX_VALUE;
        for (int i = 0; i < 2; i++) {
            own = Math.min(own, ids[i].isEmpty() || guns[i] != null && guns[i].empty() ? 0.0 : use(ids[i], 6.0) + use(ids[i], 18.0) + use(ids[i], 34.0) * 0.4);
        }
        return Math.max(0.0, (it - own) * 0.45);
    }

    /** Takes what he came for. */
    private void take(HaloGroundWeaponEntity e) {
        if (e.isRemoved() || distanceTo(e) > 2.2f) {
            return;
        }
        ItemStack s = e.getItem();
        if (s.getItem() instanceof dev.halo3mc.combat.HaloGrenadeItem) {
            brain().supply(Math.min(2, brain().supplies() + s.getCount()));
            e.discard();
            return;
        }
        String id = e.weaponId();
        if (id == null) {
            return;
        }
        for (int i = 0; i < 2; i++) {
            if (ids[i].equals(id) && guns[i] != null) {
                guns[i].gun.spare = Math.min(guns[i].def.magazine() == null ? 0 : guns[i].def.magazine().spare, guns[i].gun.spare
                        + Guns.state(s).ammo() + Guns.state(s).reserve());
                guns[i].gun.battery = Math.max(guns[i].gun.battery, guns[i].def.magazine() == null ? Guns.state(s).battery() : 0.0f);
                e.discard();
                return;
            }
        }
        int slot = ids[1].isEmpty() ? 1 : ids[0].isEmpty() ? 0 : use(ids[0], 14.0) < use(ids[1], 14.0) ? 0 : 1;
        if (!ids[slot].isEmpty()) {
            Pack.lay(match, position().add(0.0, 0.9, 0.0), getLookAngle().scale(0.12), stack(slot));
        }
        give(slot, id);
        if (guns[slot] != null) {
            Guns.read(guns[slot].gun, Guns.state(s));
        }
        e.discard();
        hold(slot);
        swaps = tickCount + 20;
    }

    private ItemStack stack(int slot) {
        ItemStack s = HaloGroundWeaponEntity.freshStack(ids[slot]);
        if (guns[slot] != null && !s.isEmpty()) {
            var g = guns[slot].gun;
            s.set(dev.halo3mc.HaloComponents.WEAPON_STATE, new dev.halo3mc.HaloComponents.WeaponState(g.loaded, g.spare, 0.0f, 0, g.battery, false, 0));
        }
        return s;
    }

    /** Puts something into his arms that is no gun, or takes it out again. */
    void burden(String id) {
        carries = id != null;
        wield(carries ? id : ids[hand]);
    }

    /** Leaves everything he has where he dies. */
    @Override
    protected void dropCustomDeathLoot(ServerLevel level, DamageSource source, boolean playerKill) {
        if (match == null || !seat.traits.mayTake && seat.zombie) {
            return;
        }
        for (int i = 0; i < 2; i++) {
            if (!ids[i].isEmpty() && (guns[i] == null || !guns[i].empty())) {
                Pack.lay(match, position().add(0.0, 1.0, 0.0), new Vec3((getRandom().nextDouble() - 0.5) * 0.2, 0.15, (getRandom().nextDouble() - 0.5) * 0.2), stack(i));
            }
        }
        for (int i = 0; i < brain().supplies(); i++) {
            Pack.lay(match, position().add(0.0, 0.8, 0.0), new Vec3((getRandom().nextDouble() - 0.5) * 0.2, 0.12, (getRandom().nextDouble() - 0.5) * 0.2),
                    new ItemStack(HaloWeapons.get("frag_grenade")));
        }
    }

    // ------------------------------------------------------------------ what he is after

    /**
     * What he does next.
     *
     * @param urgent whether only what will not wait for a fight to end
     * @param last   what he was doing
     */
    public Goal goal(boolean urgent, Goal last) {
        if (match == null || match.stage != Match.Stage.PLAY) {
            return null;
        }
        List<Mode.Task> tasks = new ArrayList<>();
        match.mode.tasks(seat, tasks);
        Goal best = null;
        double most = 0.0;
        for (Mode.Task t : tasks) {
            if (urgent && t.worth() < 8.0f || tickCount < hopelessUntil && t.at().distanceToSqr(hopeless) < 4.0) {
                continue;
            }
            double w = t.worth() * 10.0 - Math.min(40.0, t.at().distanceTo(position()) * 0.12) + (last != null && last.name.equals(t.name()) ? 6.0 : 0.0);
            if (w > most) {
                most = w;
                best = new Goal(t.name(), t.at(), t.worth(), t.near(), t.stays(), null);
            }
        }
        if (urgent) {
            return best;
        }
        if (!carries) {
            for (HaloGroundWeaponEntity e : match.level.getEntitiesOfClass(HaloGroundWeaponEntity.class, getBoundingBox().inflate(34.0))) {
                if (noUse.getOrDefault(e.getId(), 0) > tickCount) {
                    continue;
                }
                double w = wants(e) * 10.0 - e.distanceTo(this) * 0.9 + (last != null && last.thing == e ? 8.0 : 0.0);
                if (w > most) {
                    most = w;
                    best = new Goal("take", e.position(), 3.0f, 1.3f, false, e);
                }
            }
        }
        if (best != null) {
            return best;
        }
        return last != null && last.name.equals("roam") && position().distanceTo(last.at) > 4.0 ? last : roam();
    }

    /** Where he would drive: what has to be done, or else to wherever the others are. */
    public Goal ride(Goal last) {
        if (match == null) {
            return null;
        }
        match.mode.wheels = true;
        try {
            return drive(last);
        } finally {
            match.mode.wheels = false;
        }
    }

    private Goal drive(Goal last) {
        Goal g = goal(true, last);
        if (g != null || match == null || match.stage != Match.Stage.PLAY) {
            return g;
        }
        List<Mode.Task> tasks = new ArrayList<>();
        match.mode.tasks(seat, tasks);
        Mode.Task best = tasks.stream().max(java.util.Comparator.comparingDouble(Mode.Task::worth)).orElse(null);
        if (best != null) {
            return new Goal(best.name(), best.at(), best.worth(), best.near(), best.stays(), null);
        }
        return last != null && last.name.equals("roam") && position().distanceTo(last.at) > 14.0 ? last : roam();
    }

    /** A place high above the map for somebody who flies about, at least so far away where there is one. */
    public Vec3 beat(double least) {
        List<Spawns.Place> all = match.spawns.all();
        Vec3 best = position();
        double most = -1.0e9;
        for (int i = 0; i < 8 && !all.isEmpty(); i++) {
            Vec3 p = all.get(getRandom().nextInt(all.size())).at();
            double far = Math.hypot(p.x - getX(), p.z - getZ());
            double w = getRandom().nextDouble() * 20.0 - Math.max(0.0, least - far);
            if (w > most) {
                most = w;
                best = p;
            }
        }
        return new Vec3(best.x, Math.max(best.y + 24.0, getY() - 6.0), best.z);
    }

    /** Whether he would get into something at all, and how much he likes to: 0 to 1. */
    public float driving() {
        return match == null || carries || seat.zombie || !seat.traits.mayTake && seat.traits.vehicles < 1 ? -1.0f : likes;
    }

    public boolean noUse(net.minecraft.world.entity.Entity e) {
        return noUse.getOrDefault(e.getId(), 0) > tickCount;
    }

    public void leave(net.minecraft.world.entity.Entity e, int ticks) {
        noUse.put(e.getId(), tickCount + ticks);
    }

    /**
     * Somewhere people are likely to be. On a small map that is around the next corner; on a large one it is where the fight
     * is, and whoever has nothing to do goes there.
     */
    /** Somewhere else on the map, for whoever has stood in one place for long enough. */
    public Goal round() {
        Goal g = roam();
        return g == null ? null : new Goal(g.name, g.at, 4.9f, 14.0f, false, null);
    }

    private Goal roam() {
        List<Spawns.Place> all = match.spawns.all();
        // How far off the nearest of the others is: everybody has some idea of that, from the shooting and the dying.
        double off = 1.0e9;
        for (Seat s : match.seats) {
            if (s.alive() && s != seat && !s.friend(seat)) {
                off = Math.min(off, s.body.position().distanceTo(position()));
            }
        }
        boolean far = off > 60.0 && off < 1.0e8;
        Vec3 best = null;
        double most = -1.0e9;
        for (int i = 0; i < (far ? 14 : 6) && !all.isEmpty(); i++) {
            Vec3 p = all.get(getRandom().nextInt(all.size())).at();
            double w = getRandom().nextDouble() * 20.0 - Math.abs(p.distanceTo(position()) - (far ? off * 0.7 : 35.0)) * (far ? 0.05 : 0.4);
            double nearest = off;
            for (Seat s : match.seats) {
                if (s.alive() && s != seat) {
                    double d = s.body.position().distanceTo(p);
                    // Drawn to where the fight is, and to whoever leads.
                    w += (s.friend(seat) ? 3.0 : 9.0) * Math.max(0.0, 1.0 - d / (far ? 60.0 : 26.0));
                    nearest = s.friend(seat) ? nearest : Math.min(nearest, d);
                }
            }
            w += far ? 34.0 * (1.0 - nearest / off) : 0.0;
            if (w > most) {
                most = w;
                best = p;
            }
        }
        return best == null ? null : new Goal("roam", best, 1.0f, 3.0f, false, null);
    }

    public boolean still(Goal g) {
        return g.thing == null || !g.thing.isRemoved();
    }

    /** @return whether he is through with it */
    public boolean arrived(Goal g) {
        if (g.thing != null) {
            take(g.thing);
            noUse.put(g.thing.getId(), tickCount + 200);
            return true;
        }
        return !g.stays;
    }

    /** Where he has just found no way to, and until when he does something else instead of standing about. */
    private Vec3 hopeless = Vec3.ZERO;
    private int hopelessUntil;

    public void gaveUp(Goal g) {
        if (g.thing != null) {
            noUse.put(g.thing.getId(), tickCount + 600);
        } else {
            hopeless = g.at; // there may be a way from somewhere else
            hopelessUntil = tickCount + 120;
        }
    }

    // ------------------------------------------------------------------ friend and foe

    @Override
    public boolean foe(LivingEntity who) {
        if (match == null) {
            return super.foe(who);
        }
        if (who == null || who == this || !who.isAlive()) {
            return false;
        }
        Seat other = match.seat(who);
        if (other == null) {
            return match.mode.foe(who);
        }
        double shy = match.mode.shy();
        if (other.bot && who.distanceToSqr(this) > shy * shy && seat.harms.stream().noneMatch(m -> m.by() == other)) {
            return false; // on wide land nobody picks every fight he sees
        }
        return other.body == who && !other.friend(seat) && !(who instanceof Player p && p.isSpectator());
    }

    @Override
    public boolean sides(HaloMobEntity other) {
        return match == null ? super.sides(other) : other != this && other instanceof Rival r && r.match == match && r.seat.friend(seat);
    }

    @Override
    public HaloDifficulty haloDifficulty() {
        return match == null ? super.haloDifficulty() : HaloDifficulty.values()[Math.clamp(match.setup.skill(), 0, 3)];
    }

    /** Whether somebody still has a shield worth speaking of. */
    public static boolean shielded(LivingEntity who) {
        return who instanceof HaloMobEntity m ? m.shieldFraction() > 0.05f : who instanceof Player p && HaloShields.fraction(p.getUUID()) > 0.05f;
    }

    // ------------------------------------------------------------------ his body

    @Override
    public float shieldCapacity() {
        return super.shieldCapacity() * (seat == null ? 1.0f : seat.traits.shields);
    }

    @Override
    protected float shieldGain() {
        return super.shieldGain() * (seat == null ? 1.0f : seat.traits.recharge) * (match == null ? 1.0f : Math.max(0.05f, haloDifficulty().rechargeTime));
    }

    @Override
    public boolean hurtServer(ServerLevel level, DamageSource source, float amount) {
        float before = shieldLeft() + getHealth() / Arms.HEALTH;
        boolean done = super.hurtServer(level, source, amount);
        if (match != null && done) {
            match.hurt(this, source.getEntity(), Math.min(before, before - shieldLeft() - Math.max(0.0f, getHealth()) / Arms.HEALTH));
        }
        return done;
    }

    /** How fast he goes, as a share of a run. */
    public float haste(boolean far) {
        boolean sprints = far && !carries && brain().target == null;
        setSprinting(sprints);
        return sprints ? 1.3f : 1.0f;
    }

    public float tracker() {
        return seat == null ? 0.0f : seat.traits.tracker * 0.8f;
    }

    /** From how far off he can lay hands on somebody. */
    public float reach() {
        String id = weaponId();
        return id.equals("energy_sword") ? 4.4f : id.equals("gravity_hammer") ? 3.4f : 2.3f;
    }

    /** Lays hands on somebody. @return ticks until he can do it again */
    public int swing(LivingEntity who) {
        face(who.position().subtract(position()));
        if (weaponId().equals("energy_sword") && distanceTo(who) > 2.2f && onGround()) {
            Vec3 way = who.position().subtract(position());
            setDeltaMovement(way.normalize().scale(0.55).add(0.0, 0.12, 0.0));
        }
        float took = perform(false, () -> {
            if (who.isAlive() && distanceTo(who) < reach() + 0.6f && hasLineOfSight(who)) {
                strike((ServerLevel) level(), who);
            }
        }, "melee_strike_1", "melee", "melee_tackle");
        if (took <= 0.0f) {
            strike((ServerLevel) level(), who);
        }
        return 22 - skill() * 2;
    }

    /** Jumps, going on the way he goes. */
    public void hop() {
        if (onGround()) {
            HaloChiefMovement.Pace p = HaloChiefMovement.pace();
            Vec3 v = getDeltaMovement();
            leap(new Vec3(v.x, p.jump(), v.z), null);
        }
    }

    @Override
    protected void customServerAiStep(ServerLevel level) {
        Rivalry.feel(this);
        super.customServerAiStep(level);
        if (match != null && match.wide() && isInWater() && !isPassenger()) {
            swim(level);
        }
    }

    private Vec3 ashore;
    private int looksOn;

    /** Nobody fights in the water: he makes for the nearest land. */
    private void swim(ServerLevel level) {
        if (tickCount >= looksOn) {
            looksOn = tickCount + 60;
            ashore = null;
            double most = -1.0e9;
            for (int i = 0; i < 40; i++) {
                double a = i * 0.785 + (i / 8) * 0.3, far = 5.0 + (i / 8) * 7.0, x = getX() + Math.cos(a) * far, z = getZ() + Math.sin(a) * far, y = Pod.ground(level, x, z);
                double w = -far - Math.abs(y - getY()) * 2.0;
                if (w > most && level.getFluidState(net.minecraft.core.BlockPos.containing(x, y - 0.5, z)).isEmpty()) {
                    most = w;
                    ashore = new Vec3(x, y, z);
                }
            }
        }
        if (ashore == null) {
            return;
        }
        Vec3 way = ashore.subtract(position()).multiply(1.0, 0.0, 1.0);
        way = way.lengthSqr() < 0.01 ? Vec3.ZERO : way.normalize().scale(0.19);
        setDeltaMovement(way.x, horizontalCollision ? 0.34 : isUnderWater() ? 0.14 : 0.03, way.z);
        turnTo((float) Math.toDegrees(Math.atan2(-way.x, way.z)));
    }

    /** Runs, jumps and falls exactly as a player does. */
    @Override
    public void travel(Vec3 input) {
        if (level().isClientSide() || match == null || isInWater() || isInLava() || isPassenger() || stage().step() != null) {
            super.travel(input);
            return;
        }
        HaloChiefMovement.Pace p = HaloChiefMovement.pace();
        double full = getAttributeValue(Attributes.MOVEMENT_SPEED);
        double pace = Math.abs(input.z) > 1.0e-4 && full > 0.0 ? getSpeed() / full : 0.0;
        double haste = Math.max(1.0, pace) * seat.traits.speed;
        double turn = Math.toRadians(getYRot() - yHeadRot);
        double keys = Math.min(1.0, pace);
        boolean ground = onGround();
        Vec3 v = HaloChiefMovement.along(p, getDeltaMovement(), yHeadRot, Math.cos(turn) * keys, -Math.sin(turn) * keys, ground, isCrouched(), haste, 1.0, 1.0, 0.6);
        if (ground && v.y <= 0.0 && !brain().legs.leaves()) {
            v = careful(v);
        }
        double gravity = p.gravity() * seat.traits.gravity;
        boolean standing = ground && v.y <= 0.0;
        double down = standing ? -0.0784 : v.y - gravity * 0.5;
        setDeltaMovement(v.x, down, v.z);
        move(MoverType.SELF, getDeltaMovement());
        landed();
        Vec3 after = getDeltaMovement();
        double next = standing || after.y != down ? after.y - gravity : v.y - gravity;
        setDeltaMovement(after.x, Math.max(next, -3.5), after.z);
        calculateEntityAnimation(false);
    }

    /** Nobody who strafes or backs away in a fight steps over the edge of the map. */
    private Vec3 careful(Vec3 v) {
        double fast = Math.hypot(v.x, v.z);
        if (fast < 0.02 || !(level() instanceof ServerLevel level)) {
            return v;
        }
        dev.halo3mc.arena.Roads roads = dev.halo3mc.arena.Roads.of(level);
        if (roads == null) {
            return v;
        }
        double by = 0.35 / fast + 2.5;
        if (!roads.deep(level, getX() + v.x * by, getY(), getZ() + v.z * by)) {
            return v;
        }
        // Along the edge is fine.
        if (Math.abs(v.x) > 0.02 && !roads.deep(level, getX() + v.x * by, getY(), getZ())) {
            return new Vec3(v.x, v.y, 0.0);
        }
        if (Math.abs(v.z) > 0.02 && !roads.deep(level, getX(), getY(), getZ() + v.z * by)) {
            return new Vec3(0.0, v.y, v.z);
        }
        return new Vec3(0.0, v.y, 0.0);
    }

    @Override
    public boolean isCrouched() {
        return super.isCrouched() && brain() != null && !brain().doing().equals("duel");
    }

    @Override
    public boolean causeFallDamage(double far, float share, DamageSource source) {
        return false; // the armour takes the landing
    }

    @Override
    public boolean shouldBeSaved() {
        return false;
    }

    @Override
    public boolean removeWhenFarAway(double far) {
        return false;
    }

    @Override
    public boolean isPersistenceRequired() {
        return true;
    }

    // ------------------------------------------------------------------ names

    private static List<String> all;

    /** Names for bots, in no order. */
    static List<String> names(Random random) {
        if (all == null) {
            all = List.of("Dutch", "Romeo", "Mickey", "Kestrel", "Jorge", "Sable", "Hammond", "Vega", "Onyx", "Bishop", "Cutter", "Ronin", "Echo", "Talon",
                    "Marlow", "Quill", "Rook", "Sterling", "Tundra", "Umber", "Vandal", "Whisper", "Yarrow", "Zephyr", "Atlas", "Bracken", "Cinder", "Drake",
                    "Falcon", "Granite", "Harrier", "Indigo", "Jackdaw", "Kodiak", "Lancer", "Magpie", "Nomad", "Osprey", "Pilgrim", "Quartz", "Raptor", "Saber",
                    "Tempest", "Ursa", "Viper", "Warden", "Xenon", "Yukon", "Zenith", "Anvil", "Bramble", "Cobalt", "Dagger", "Ember", "Flint", "Gale",
                    "Hatchet", "Iron", "Jasper", "Kite", "Lynx", "Mako", "Nickel", "Orion", "Pike", "Quiver", "Rust", "Slate", "Thorn", "Umbra",
                    "Vesper", "Wolfe", "Yates", "Zane", "Archer", "Boone", "Cole", "Dawson", "Ellis", "Frost", "Graves", "Hayes", "Ingram", "Judd",
                    "Knox", "Locke", "Mercer", "North", "Oakes", "Pryce", "Reyes", "Stone", "Tanaka", "Vance", "Wells", "Yorke", "Ash", "Birch",
                    "Crow", "Dune", "Elk", "Fern", "Grizzly", "Hawk", "Ivy", "Jade", "Knight", "Lark", "Moss", "Nova");
        }
        List<String> out = new ArrayList<>(all);
        Collections.shuffle(out, random);
        return out;
    }
}
