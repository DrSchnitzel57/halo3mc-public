package dev.halo3mc.mind;

import dev.halo3mc.HaloDifficulty;
import dev.halo3mc.arms.Arms;
import dev.halo3mc.arms.Bodies;
import dev.halo3mc.arms.BotGun;
import dev.halo3mc.arms.Flight;
import dev.halo3mc.arms.Grenades;
import dev.halo3mc.arms.Paths;
import dev.halo3mc.entity.Giant;
import dev.halo3mc.entity.HaloFactions;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.mind.Minds.Attitude;
import dev.halo3mc.mind.Minds.Mind;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.effect.MobEffects;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.Vec3;

/**
 * The mind of one of Halo's creatures.
 *
 * <p>It works the way Bungie describes his own: it only knows what it saw, heard or was told; what goes on
 * around it puts it in more or less danger; and out of a list of things it could be doing, sorted by how much
 * they matter, it does the first that applies ({@link Acts}). How far it sees, when it runs and what it dares
 * all stand in its own file ({@link Minds}).</p>
 */
public final class Brain {
    /** What somebody is up to. */
    public enum Status { IDLE, ALERT, SEARCH, FIGHT }

    /** An enemy as this one knows him. */
    public static final class Known {
        public final Entity who;
        /** Set for a machine that is shot at itself. */
        public final Giant giant;
        /** The place on it he aims at. */
        private Vec3 weak;
        /** Where his feet were when last seen. */
        public Vec3 at;
        Vec3 moved = Vec3.ZERO;
        public boolean seen;
        /** Knows what it is, not just that something is there. */
        public boolean sure;
        float noticing;
        public int seenAt = -10000;
        public int hurtAt = -10000;
        public float scary;
        public double far;
        boolean faces;

        Known(Entity who, Vec3 from) {
            this.who = who;
            giant = who instanceof Giant g ? g : null;
            at = who.position();
            weak = giant == null ? null : giant.weak(from);
        }

        /** The one he is after, when it is a creature. */
        public LivingEntity living() {
            return who instanceof LivingEntity l ? l : null;
        }

        /** His middle, as far as is known. */
        public Vec3 middle() {
            return giant != null ? weak : (seen ? who.position() : at).add(0.0, Bodies.middle((LivingEntity) who), 0.0);
        }

        public Vec3 eye() {
            return giant != null ? weak : (seen ? who.position() : at).add(0.0, who.getEyeHeight(), 0.0);
        }
    }

    public final HaloMobEntity mob;
    public final Mind mind;
    public final Legs legs;
    final RandomSource random;
    public Attitude attitude = Attitude.NORMAL;
    private int moodUntil;

    private final Map<Integer, Known> known = new HashMap<>();
    public Known target;
    private int chosenAt;
    public float danger;
    /** What put him there. */
    public String peril = "";
    private float shieldLost;
    float bodyLost;
    private int hurtAt = -10000;
    private int bodyHurtAt = -10000;
    private int shieldHurtAt = -10000;
    private Vec3 heard;
    private int heardAt = -10000;
    private long heardUntil;
    /** Dead to the world: he hears, but he sees nothing. */
    boolean asleep;
    /** He has other things on his mind: nobody a little way off is noticed until something happens. */
    private boolean busy;
    /** When something stuck to him that will go off. */
    int stuckAt = -10000;
    int foughtAt = -10000;
    int readyAt;

    /** Somebody turned up, or somebody died: think again at once. */
    private boolean startled = true;
    private final List<Acts.Act> acts;
    private Acts.Act doing;
    /** Where he looks while his act does not say; and whether his act wants him to shoot. */
    Vec3 gaze;
    boolean fires;
    /** Whether he was free to fire in this tick. */
    boolean fired;
    Vec3 firesAt;
    boolean ducks;

    int nextEvade;
    int nextGrenade;
    int nextMelee;
    int nextCover;
    int nextBerserk;
    int grenades;
    boolean shieldBroke;
    boolean leaderDied;
    int friendsDied;
    private int lastFlight = -1;
    private HaloMobEntity leader;
    private int leaderAt = -1000;
    private int followers;
    private boolean led;
    private int nextOrder;
    /** The piece of equipment he carries; "" for none. */
    public String gear = "";
    private final Map<String, Integer> usedAt = new HashMap<>();
    public final Speech speech;
    final Chatter chatter;

    public Brain(HaloMobEntity mob, String id) {
        this.mob = mob;
        this.mind = Minds.get().mind(id);
        this.random = mob.getRandom();
        this.legs = new Legs(mob);
        this.speech = new Speech(this);
        chatter = new Chatter(this, mob);
        this.acts = mob instanceof dev.halo3mc.match.Rival ? Rivalry.of(this) : Acts.of(this);
        Minds.Grenade g = mind.grenade();
        grenades = g == null ? 0 : Math.round(g.grenadeCount().high() > 0 ? g.grenadeCount().roll(random) : 1.0f);
        gear = carries();
    }

    /** Gives him so many grenades, and no more. */
    public void supply(int grenades) {
        this.grenades = grenades;
    }

    public int supplies() {
        return grenades;
    }

    private String carries() {
        float all = 0.0f;
        for (Minds.Equipment e : mind.equipment) {
            all += e.relativeDropChance();
        }
        float roll = random.nextFloat() * all;
        for (Minds.Equipment e : mind.equipment) {
            roll -= e.relativeDropChance();
            if (roll < 0.0f) {
                return e.equipment();
            }
        }
        return "";
    }

    // ------------------------------------------------------------------ what others tell him

    public Status status() {
        if (target != null) {
            return mob.tickCount - target.seenAt < 60 ? Status.FIGHT : Status.SEARCH;
        }
        return heard != null || mob.tickCount - foughtAt < 200 ? Status.ALERT : Status.IDLE;
    }

    /** Name of what he is doing. */
    public String doing() {
        return doing == null ? "" : doing.name;
    }

    int now() {
        return mob.tickCount;
    }

    ServerLevel level() {
        return (ServerLevel) mob.level();
    }

    HaloDifficulty tier() {
        return mob.haloDifficulty();
    }

    public Minds.Level hardness() {
        return Minds.get().level(tier());
    }

    public Known known(LivingEntity who) {
        return who == null ? null : known.get(who.getId());
    }

    public Iterable<Known> everybody() {
        return known.values();
    }

    /** Somebody points out an enemy. */
    public void tell(Entity who, Vec3 at) {
        if (who == null || !mob.foe(who) || who instanceof Giant && !shoots()) {
            return;
        }
        Known k = known.computeIfAbsent(who.getId(), i -> new Known(who, mob.getEyePosition()));
        if (!k.sure) {
            if (!k.seen) {
                k.at = at;
                k.seenAt = now();
            }
            learned(k, false); // half noticed before, now he knows
        }
    }

    /** Points him at somebody, whatever else he thinks. */
    public void order(LivingEntity who) {
        if (who == null) {
            forget();
            return;
        }
        tell(who, who.position());
        Known k = known.get(who.getId());
        if (k != null) {
            k.hurtAt = now();
            k.at = who.position();
            aimAt(k);
        }
    }

    public void forget() {
        known.clear();
        aimAt(null);
        heard = null;
    }

    /** A blow landed; shares of all his shield and all his body. */
    public void hurt(float shield, float body, boolean broke, LivingEntity by) {
        int now = now();
        hurtAt = now;
        if (shield > 0.0f) {
            shieldLost += shield;
            shieldHurtAt = now;
        }
        if (body > 0.0f) {
            bodyLost += body;
            bodyHurtAt = now;
        }
        shieldBroke |= broke;
        startled = true;
        if (by != null && mob.foe(by)) {
            Known k = known.computeIfAbsent(by.getId(), i -> new Known(by, mob.getEyePosition()));
            k.hurtAt = now;
            k.at = by.position();
            if (!k.seen) {
                k.seenAt = now;
            }
            if (!k.sure) {
                learned(k, true);
            }
        }
    }

    /** One of his own side died where he could see it. */
    public void friendDied(HaloMobEntity who, boolean led, LivingEntity by) {
        chatter.mourns(by);
        if (led) {
            leaderDied = true;
        } else {
            friendsDied++;
        }
        if (!led && mind.can("last_man_berserk") && Field.of(level()).friends(mob, 40.0).stream().noneMatch(f -> f.faction() == mob.faction() && f != who)) {
            // The other one of the pair is gone, or the last of the squad.
            mood(Attitude.AGGRESSIVE, 2400);
            nextMelee = 0;
            if (mind.general.type().equals("hunter")) {
                mob.perform(false, null, "shakefist", "taunt");
            } else if (target != null) {
                mob.goBerserk();
            }
        }
        startled = true;
        if (by != null) {
            tell(by, by.position());
        }
        if (heard == null) {
            hear(who.position());
        }
    }

    /** Something sticks to him, and he knows what it does. */
    public void stuck(LivingEntity by) {
        if (now() - stuckAt < 100) {
            return;
        }
        stuckAt = now();
        startled = true;
        speech.say("stuck_grenade", by);
        if (by != null && mob.foe(by)) {
            tell(by, by.position());
        }
        if (mind.can("stuck_with_grenade_berserk")) {
            mob.goBerserk();
        } else {
            mob.perform(false, null, "panic", "surprise_front");
        }
    }

    /** He heard something there. */
    /** @param is whether he notices only who comes right up to him, until he hears or feels something */
    public void busy(boolean is) {
        busy = is;
    }

    public boolean busy() {
        return busy;
    }

    public void hear(Vec3 at) {
        busy = false;
        heard = at;
        heardAt = now();
        heardUntil = heardAt + 200 + random.nextInt(100);
        if (target == null && readyAt < now()) {
            readyAt = now() + Math.round(Minds.row(mind.ready, attitude).readyTimeBounds().roll(random) * 20.0f);
        }
        startled = true;
    }

    public Vec3 heard() {
        return heard;
    }

    void heardNothing() {
        heard = null;
    }

    int foughtAt() {
        return foughtAt;
    }

    /** Puts him in a mood for a while. */
    /** Where the line goes back to, and until when he tries to get there. */
    Vec3 falls;
    int fallsUntil;

    void falls(Vec3 to) {
        falls = to;
        fallsUntil = now() + 160;
    }

    public void mood(Attitude attitude, int ticks) {
        this.attitude = attitude;
        moodUntil = now() + ticks;
    }

    // ------------------------------------------------------------------ one tick

    public void tick(ServerLevel level) {
        int now = now();
        if (now >= moodUntil) {
            attitude = Attitude.NORMAL;
        }
        fade();
        int beat = now + mob.getId();
        if (beat % 5 == 0 || startled) {
            perceive(level);
        }
        fires = false;
        firesAt = null;
        ducks = false;
        gaze = null;
        if (posed != null) {
            if (now < posedUntil && sinceHurt() > 10) {
                if (doing != null) {
                    doing.stop();
                    doing = null;
                }
                legs.halt();
                mob.stance(posed);
                aim(level);
                speech.tick(level);
                return;
            }
            pose(null, 0);
        }
        if (beat % 4 == 0 || startled) {
            startled = false;
            judge();
            think(level);
        }
        if (doing != null && target == null && doing.needsFoe()) {
            doing.stop();
            doing = null;
        }
        if (doing != null) {
            doing.tick();
        }
        legs.tick();
        aim(level);
        mob.crouch(ducks);
        chatter.tick(level);
        speech.tick(level);
    }

    /** Pain and fear wear off as the files say. */
    private void fade() {
        Minds.Vitality v = mind.vitality;
        int now = now();
        float time = Math.max(0.5f, v.recentDamageDecayTime()) * 20.0f;
        if (now - shieldHurtAt > v.recentDamageDecayDelay() * 20.0f) {
            shieldLost = Math.max(0.0f, shieldLost - 1.0f / time);
        }
        if (now - bodyHurtAt > v.recentDamageDecayDelay() * 20.0f) {
            bodyLost = Math.max(0.0f, bodyLost - 1.0f / time);
        }
    }

    // ------------------------------------------------------------------ eyes and ears

    private void perceive(ServerLevel level) {
        Minds.Perception p = Minds.row(mind.perception, Attitude.NORMAL);
        Field field = Field.of(level);
        Vec3 eye = mob.getEyePosition();
        Vec3 look = mob.getLookAngle();
        List<LivingEntity> strangers = null;
        for (LivingEntity e : field.fighters()) {
            if (e == mob || !e.isAlive()) {
                continue;
            }
            Known k = known.get(e.getId());
            double far = e.distanceTo(mob);
            if (asleep && mob.foe(e) && far < (e.isShiftKeyDown() ? 1.2 : 2.2) && !hides(e, far)) {
                hear(e.position());
            }
            if (k != null) {
                if (mob.foe(e)) {
                    watch(p, eye, look, k, far, far < p.maxVisionDistance() * 1.5 && !hides(e, far)
                            && (k.sure ? knownInView(p, eye, look, e, far) : inView(p, eye, look, e, far)) && clear(level, eye, e));
                }
            } else if (far <= p.maxVisionDistance() && mob.foe(e) && inView(p, eye, look, e, far)) {
                if (strangers == null) {
                    strangers = new ArrayList<>();
                }
                strangers.add(e);
            }
        }
        for (Entity e : shoots() ? field.giants() : List.<Entity>of()) {
            Known k = known.get(e.getId());
            Vec3 at = ((Giant) e).weak(eye);
            double far = at.distanceTo(eye);
            boolean sees = !asleep && mob.foe(e) && far < Math.max(60.0, p.maxVisionDistance()) && Paths.clear(level, eye, at);
            if (k == null && sees) {
                k = new Known(e, eye);
                known.put(e.getId(), k);
            }
            if (k != null) {
                k.weak = at;
                watch(p, eye, look, k, far, sees);
            }
        }
        if (strangers != null && !asleep) {
            // Reserve the nearest checks for players before scanning other potential targets.
            strangers.sort(java.util.Comparator.comparingInt((LivingEntity e) -> e instanceof Player ? 0 : 1)
                    .thenComparingDouble(mob::distanceToSqr));
            for (int i = 0; i < Math.min(6, strangers.size()); i++) {
                if (i >= 4) {
                    java.util.Collections.swap(strangers, i, i + random.nextInt(strangers.size() - i));
                }
                LivingEntity e = strangers.get(i);
                double far = e.distanceTo(mob);
                if (!known.containsKey(e.getId()) && !hides(e, far) && clear(level, eye, e)) {
                    Known k = new Known(e, eye);
                    known.put(e.getId(), k);
                    watch(p, eye, look, k, far, true);
                }
            }
        }
        listen(field, p, eye);
    }

    /** Sees somebody, or does not see him any more. */
    private void watch(Minds.Perception p, Vec3 eye, Vec3 look, Known k, double far, boolean sees) {
        Entity e = k.who;
        k.far = far;
        k.seen = sees;
        if (!sees) {
            return;
        }
        k.at = k.giant == null ? e.position() : new Vec3(k.weak.x, e.level().getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Mth.floor(k.weak.x),
                Mth.floor(k.weak.z)), k.weak.z);
        k.moved = e instanceof Player pl ? pl.getKnownMovement() : e.getDeltaMovement();
        k.seenAt = now();
        k.faces = faces(e, mob);
        if (!k.sure && busy && far > 9.0) {
            return;
        }
        if (!k.sure) {
            double angle = Math.acos(Math.clamp(look.dot(k.eye().subtract(eye).normalize()), -1.0, 1.0));
            float quick = (angle < p.centralVisionAngle() || far < p.peripheralDistance() ? 1.0f : 0.5f) * (far > p.maxVisionDistance() * 0.5 ? 0.6f : 1.0f);
            k.noticing += 0.25f * quick / Math.max(0.05f, p.perceptionTime());
            if (k.noticing >= 1.0f) {
                learned(k, true);
            }
        }
    }

    private void listen(Field field, Minds.Perception p, Vec3 eye) {
        for (Field.Noise n : field.noises()) {
            if (level().getGameTime() - n.when() > Field.HEARD || n.by() == mob || n.at().distanceTo(eye) > p.hearingDistance() * n.far()) {
                continue;
            }
            if (n.by() instanceof LivingEntity by && mob.foe(by)) {
                Known k = known.get(by.getId());
                if (k != null && k.sure) {
                    if (!k.seen && n.at().distanceTo(eye) < p.maxVisionDistance()) {
                        k.at = n.at(); // his gun gives him away
                    }
                } else if (target == null) {
                    hear(n.at());
                }
            } else if (target == null && n.by() instanceof HaloMobEntity friend && mob.sides(friend) && n.at().distanceTo(eye) < p.hearingDistance() * 0.5 && heard == null) {
                hear(n.at());
            }
        }
    }

    /** Eyes see far ahead, less far to the side, and what is close from the corner of the eye. */
    private boolean inView(Minds.Perception p, Vec3 eye, Vec3 look, LivingEntity e, double far) {
        Vec3 way = e.getEyePosition().subtract(eye);
        double angle = Math.acos(Math.clamp(look.dot(way.normalize()), -1.0, 1.0));
        double reach;
        if (angle <= p.centralVisionAngle()) {
            reach = p.maxVisionDistance();
        } else if (angle <= p.maxVisionAngle()) {
            double share = (angle - p.centralVisionAngle()) / Math.max(0.01, p.maxVisionAngle() - p.centralVisionAngle());
            reach = Mth.lerp(share, p.maxVisionDistance(), Math.max(p.peripheralDistance(), p.maxVisionDistance() * 0.4));
        } else {
            reach = angle <= p.peripheralVisionAngle() ? p.peripheralDistance() : 0.0;
        }
        if (e.isShiftKeyDown()) {
            reach *= 0.5;
        }
        return far <= reach || far < e.getBbWidth() + mob.getBbWidth() + 0.5;
    }

    /** Somebody known is followed with the eyes; he only gets away behind one's back. */
    private boolean knownInView(Minds.Perception p, Vec3 eye, Vec3 look, LivingEntity e, double far) {
        return far < p.peripheralDistance() || now() - foughtAt < 100
                || Math.acos(Math.clamp(look.dot(e.getEyePosition().subtract(eye).normalize()), -1.0, 1.0)) <= p.peripheralVisionAngle();
    }

    private boolean hides(LivingEntity e, double far) {
        if (Cloak.hides(e, mob)) {
            return true;
        }
        return e.hasEffect(MobEffects.INVISIBILITY) && !(e instanceof HaloMobEntity) && far > 4.0 && Field.of(level()).shot(e) == null;
    }

    private static boolean clear(ServerLevel level, Vec3 eye, LivingEntity e) {
        return Paths.clearSight(level, eye, e.getEyePosition()) || Paths.clearSight(level, eye, e.position().add(0.0, Bodies.middle(e), 0.0));
    }

    /** Whether he can hurt anything he cannot walk up to. */
    private boolean shoots() {
        return mob.gun() != null || mob.getVehicle() instanceof dev.halo3mc.vehicle.HaloVehicleEntity v && !v.gunPath(mob).isEmpty();
    }

    /** Whether he has something in his hands, or under them, that a big machine would feel. */
    private boolean heavy() {
        if (mob.getVehicle() instanceof dev.halo3mc.vehicle.HaloVehicleEntity v && !mob.firesFromSeat()) {
            return Giant.minds(Arms.get().weapon(v.gunPath(mob)));
        }
        return mob.gun() != null && Giant.minds(mob.gun().def);
    }

    private static boolean faces(Entity who, LivingEntity whom) {
        Vec3 way = whom.getEyePosition().subtract(who.getEyePosition());
        return who.getLookAngle().dot(way.normalize()) > 0.86;
    }

    /** He knows what he has in front of him, and so do those around him. */
    private void learned(Known k, boolean tells) {
        busy = false;
        boolean first = status() == Status.IDLE;
        k.sure = true;
        k.scary = scariness(k.who);
        k.far = k.giant != null ? k.weak.distanceTo(mob.position()) : k.who.distanceTo(mob);
        startled = true;
        if (first) {
            readyAt = now() + Math.round(Minds.row(mind.ready, attitude).readyTimeBounds().roll(random) * 20.0f);
        }
        if (!tells) {
            return;
        }
        Minds.Perception p = Minds.row(mind.perception, Attitude.NORMAL);
        if (first && k.seen && k.far < p.firstAckSurpriseDistance() && mind.can("surprise") && !mob.busy()) {
            boolean behind = mob.getLookAngle().dot(k.at.subtract(mob.position()).normalize()) < 0.0;
            mob.perform(false, null, behind ? "surprise_back" : "surprise_front");
            speech.say("surprised", k.who);
        } else {
            speech.say(first ? "sighted_first" : "sighted_new", k.who);
        }
        if (k.who instanceof LivingEntity who) {
            chatter.sees(who);
        }
        Minds.Rules rules = Minds.get().rules;
        for (HaloMobEntity friend : Field.of(level()).friends(mob, Math.max(12.0f, first ? rules.idleClumpDistance() : rules.dangerousClumpDistance()))) {
            friend.brain().tell(k.who, k.at);
        }
    }

    /** How scary somebody is: what he is, and what he has in his hands. */
    public static float scariness(Entity who) {
        Minds.Rules rules = Minds.get().rules;
        float own;
        Arms.Weapon held = null;
        if (who instanceof HaloMobEntity m) {
            own = m.isBerserk() ? rules.berserkingActorScariness() : m.brain() == null ? 0.0f : m.brain().mind.general.scariness();
            held = m.gun() == null ? null : m.gun().def;
        } else if (who instanceof Player p) {
            own = rules.playerScariness();
            held = dev.halo3mc.arms.Guns.of(p.getMainHandItem());
        } else {
            own = 2.0f;
        }
        if (who.getVehicle() instanceof dev.halo3mc.vehicle.HaloVehicleEntity) {
            own += 6.0f;
        }
        return own + (held == null ? 0.0f : held.scary);
    }

    // ------------------------------------------------------------------ judgement

    private void judge() {
        // (An act that needs somebody ends by itself when nobody is left; see tick.)
        int now = now();
        float memory = Math.max(6.0f, Minds.row(mind.preSearch, attitude).maxPresearchTime().high() + Minds.row(mind.search, attitude).searchTime().high());
        known.values().removeIf(k -> !k.who.isAlive() || k.who.isRemoved() || now - k.seenAt > memory * 20.0f
                || !k.sure && now - k.seenAt > 60 || !mob.foe(k.who));
        Known best = null;
        double most = -1.0e9;
        Field field = Field.of(level());
        for (Known k : known.values()) {
            k.far = (k.giant != null ? k.weak : k.seen ? k.who.position() : k.at).distanceTo(mob.position());
            if (!k.sure || apart(k)) {
                continue;
            }
            double worth = -k.far * 0.18;
            worth += k.seen ? 6.0 : -0.02 * (now - k.seenAt);
            worth += now - k.hurtAt < 60 ? 5.0 : 0.0;
            // Nobody changes his mind about whom to shoot every moment.
            worth += k == target ? now - chosenAt < 60 && k.seen ? 12.0 : 3.5 : 0.0;
            worth += k.faces && field.shot(k.who) != null ? 1.5 : 0.0;
            worth += likes.contains(k.who.getUUID()) ? 9.0 : 0.0;
            // Rifles are for people; whoever has something bigger looks for something bigger to use it on.
            worth += k.who instanceof Player ? 1.0 : k.who instanceof HaloMobEntity ? 0.5 : k.giant == null ? -1.0 : heavy() ? 10.0 : -12.0;
            if (worth > most) {
                most = worth;
                best = k;
            }
        }
        aimAt(best);
        if (target != null && target.seen) {
            foughtAt = now;
        }
        fear(field);
    }

    /** Those with a number of their own fight nobody but each other; -1 for everybody else. */
    public int band = -1;

    private boolean apart(Known k) {
        return band >= 0 && !(k.who instanceof HaloMobEntity other && other.brain().band == band);
    }

    /** Whom he has been told to go for before anybody else. */
    public java.util.Set<java.util.UUID> likes = java.util.Set.of();

    private void aimAt(Known k) {
        if (k != target) {
            chosenAt = now();
        }
        target = k;
        mob.noteTarget(k == null ? null : k.living());
    }

    /** How much danger he is in: the worst thing that is going on, by Halo's own scale. */
    private void fear(Field field) {
        Minds.Rules r = Minds.get().rules;
        Minds.Vitality v = mind.vitality;
        danger = 0.0f;
        peril = "";
        for (Known k : known.values()) {
            if (!k.sure || now() - k.seenAt > 60) {
                continue;
            }
            if (k.seen && k.faces) {
                worse(r.dangerBroadlyFacing(), "facing");
            }
            if (k.seen && k.far < 2.0f * Minds.WU) {
                worse(r.dangerExtremelyClose(), "close");
            }
            Field.Shot shot = field.shot(k.who);
            if (shot != null) {
                Vec3 to = mob.getBoundingBox().getCenter().subtract(shot.from());
                double along = to.dot(shot.way());
                if (along > 0.0) {
                    double off = to.subtract(shot.way().scale(along)).length();
                    if (off < 1.0 + mob.getBbWidth()) {
                        worse(r.dangerShootingAt(), "shot at");
                    } else if (off < r.projectileDistance()) {
                        worse(r.dangerShootingNear(), "shooting");
                    }
                }
            }
        }
        if (shieldLost > 0.0f) {
            worse(shieldLost > v.extendedShieldDamageThreshold() && v.extendedShieldDamageThreshold() > 0.0f ? r.dangerExetendedShieldDamage() : r.dangerShieldDamage(), "shield");
        }
        if (bodyLost > 0.0f) {
            worse(bodyLost > v.extendedBodyDamageThreshold() && v.extendedBodyDamageThreshold() > 0.0f ? r.dangerExtendedBodyDamage() : r.dangerBodyDamage(), "body");
        }
    }

    private void worse(float much, String why) {
        if (much > danger) {
            danger = much;
            peril = why;
        }
    }

    /** Ticks since anything hurt him. */
    public int sinceHurt() {
        return now() - hurtAt;
    }

    // ------------------------------------------------------------------ squads

    /** Whoever he looks up to; null when that is nobody. */
    public HaloMobEntity leader() {
        if (now() - leaderAt > 40 || leader != null && !leader.isAlive()) {
            leaderAt = now();
            leader = null;
            followers = 0;
            int mine = rank(mob);
            int most = mine;
            HaloMobEntity given = mob.givenLeader();
            for (HaloMobEntity f : Field.of(level()).friends(mob, Minds.WU * 12.0)) {
                int r = rank(f);
                if (r < mine) {
                    followers++;
                }
                // Hunters come in pairs, bound to each other; one of the two leads the way.
            if (r == mine && leader == null && mind.general.type().equals("hunter") && f.faction() == mob.faction() && f.getId() < mob.getId()) {
                leader = f;
            }
            if (r > most) {
                    most = r;
                    leader = f;
                }
            }
            if (given != null) {
                leader = given;
            }
        }
        return leader;
    }

    /** Whether he looked up to somebody the last time it mattered, even if that one is dead by now. */
    public boolean followed(HaloMobEntity who) {
        return leader == who;
    }

    /** How many look up to him. */
    public int followers() {
        leader();
        return followers;
    }

    /** Whether his file says how to drive a machine. */
    public static boolean drives(HaloMobEntity who, String machine) {
        return who.brain() != null && Wheel.file(who.brain().mind, machine) != null;
    }

    static int rank(HaloMobEntity who) {
        Mind m = who.brain().mind;
        return m.general.rank() + switch (m.general.type()) {
            case "elite" -> 30;
            case "brute" -> 25;
            case "hunter" -> 15;
            case "marine" -> 10;
            case "jackal", "sentinel" -> 5;
            default -> 0;
        };
    }

    /** Whether everybody who looked up to him is gone. */
    boolean leaderAbandoned() {
        boolean had = led;
        led = followers() > 0;
        return had && !led;
    }

    /** Whoever leads sends the others in, or calls them back, with a word and a wave. */
    void lead(boolean begins) {
        if (followers() == 0 || mob.busyHands() || mob.busy() || now() < nextOrder || target == null || danger >= 6.0f) {
            return;
        }
        nextOrder = now() + 300 + random.nextInt(400);
        List<HaloMobEntity> friends = Field.of(level()).friends(mob, Minds.WU * 12.0);
        int foes = 0;
        for (Known k : known.values()) {
            foes += k.sure && now() - k.seenAt < 100 ? 1 : 0;
        }
        boolean back = !begins && mob.getHealth() < mob.getMaxHealth() * 0.4f && foes > friends.size();
        String says = back ? "new_order_fallback" : begins ? "new_order_advance" : "new_order_charge";
        mob.perform(false, null, back ? "fallback" : "signal_attack", back ? "wave" : "advance", "point");
        speech.say(says, target.who);
        for (HaloMobEntity f : friends) {
            if (rank(f) < rank(mob)) {
                f.brain().mood(back ? Attitude.TIMID : Attitude.AGGRESSIVE, 160);
            }
        }
    }

    // ------------------------------------------------------------------ what to do

    private void think(ServerLevel level) {
        if (decide(level)) {
            // Everything that happened since the last time has been looked at by whatever wanted to know.
            shieldBroke = false;
            if (leaderDied) {
                mood(Attitude.TIMID, 400); // without him they think twice
            }
            leaderDied = false;
            friendsDied = 0;
        }
    }

    /** Whether he had a mind to spare. */
    private boolean decide(ServerLevel level) {
        if (mob.busy() || mob.isPassenger() && !(doing instanceof Acts.Riding)) {
            if (!mob.isPassenger()) {
                return false;
            }
        }
        if (!mob.isPassenger() && !(doing != null && doing.stubborn()) && impulses(level)) {
            return false;
        }
        Acts.rage(this);
        for (Acts.Act a : acts) {
            if (a == doing) {
                if (a.goes()) {
                    a.think();
                    return true;
                }
                a.stop();
                doing = null;
                if (!a.wants()) {
                    continue;
                }
                begin(a);
                return true;
            }
            if (a.wants()) {
                if (doing != null) {
                    doing.stop();
                }
                begin(a);
                return true;
            }
        }
        doing = null;
        return true;
    }

    private void begin(Acts.Act a) {
        doing = a;
        a.since = now();
        a.start();
    }

    /** Things done on the spur of the moment. */
    private boolean impulses(ServerLevel level) {
        return leapFromGrenade(level) || evade() || throwGrenade(level) || useGear(level);
    }

    /** Somebody who sees a grenade roll up leaps away from it, or does not see it in time. */
    private boolean leapFromGrenade(ServerLevel level) {
        Flight f = Field.of(level).danger(mob.position().add(0.0, 0.5, 0.0));
        if (f == null || f.seed == lastFlight || f.stuck == mob) {
            return false;
        }
        lastFlight = f.seed;
        if (f.owner == mob || random.nextFloat() >= mind.movement.diveGrenadeChance() && !foeWith(dev.halo3mc.combat.Skulls.Skull.TOUGH_LUCK)) {
            return false;
        }
        speech.say("grenade", f.owner instanceof LivingEntity l ? l : null);
        Vec3 away = mob.position().subtract(f.at).multiply(1.0, 0.0, 1.0);
        return aside(away.lengthSqr() < 1.0e-4 ? mob.getLookAngle().scale(-1.0) : away.normalize(), "dive");
    }

    /** Whether a skull is on that makes it harder for us, and he is one of them. */
    boolean foeWith(dev.halo3mc.combat.Skulls.Skull skull) {
        return mob.team() != dev.halo3mc.entity.HaloFactions.Team.UNSC && mob.team() != dev.halo3mc.entity.HaloFactions.Team.FORERUNNER && dev.halo3mc.combat.Skulls.on(level(), skull);
    }

    private boolean evade() {
        Minds.Evasion e = Minds.row(mind.evasion, attitude);
        if (!mind.can("evasion_impulse") || target == null || !target.seen || now() < nextEvade || mob.flies()
                || danger < e.evasionDangerThreshold() || !(peril.equals("shot at") || sinceHurt() < 20 || Field.of(level()).shot(target.who) != null && target.faces)) {
            return false;
        }
        nextEvade = now() + Math.max(10, Math.round(e.evasionDelayTimer() * 20.0f));
        if (random.nextFloat() >= e.evasionChance() && !foeWith(dev.halo3mc.combat.Skulls.Skull.TOUGH_LUCK)) {
            return false;
        }
        Vec3 to = target.at.subtract(mob.position()).multiply(1.0, 0.0, 1.0).normalize();
        Vec3 side = new Vec3(-to.z, 0.0, to.x).scale(random.nextBoolean() ? 1.0 : -1.0);
        boolean dives = mind.can("dive_impulse") && random.nextFloat() < e.diveRetreatChance();
        return aside(side, dives ? "dive" : "evade") || aside(side.scale(-1.0), dives ? "dive" : "evade");
    }

    /** Throws himself one way, when there is room. */
    private boolean aside(Vec3 way, String how) {
        if (!mob.onGround()) {
            return false;
        }
        double reach = 3.0 + mob.getBbWidth();
        Vec3 chest = mob.position().add(0.0, mob.getBbHeight() * 0.4, 0.0);
        if (!Paths.clear(level(), chest, chest.add(way.scale(reach)))
                || Spots.ground(level(), mob, mob.getX() + way.x * 2.5, mob.getY(), mob.getZ() + way.z * 2.5, 1, 2) == null) {
            return false;
        }
        float yaw = mob.yBodyRot * Mth.DEG_TO_RAD;
        double ahead = -Mth.sin(yaw) * way.x + Mth.cos(yaw) * way.z;
        double left = Mth.cos(yaw) * way.x + Mth.sin(yaw) * way.z;
        String to = Math.abs(ahead) > Math.abs(left) && how.equals("dive") ? "front" : left > 0.0 ? "left" : "right";
        legs.halt();
        if (to.equals("front")) {
            mob.face(way);
        }
        return mob.perform(true, null, how + "_" + to, (how.equals("dive") ? "evade_" : "dive_") + to) > 0.0f;
    }

    private boolean throwGrenade(ServerLevel level) {
        Minds.Grenade g = mind.grenade();
        if (g == null || grenades <= 0 || target == null || !target.seen || now() < nextGrenade || !mind.can("grenade_impulse") || !mob.onGround()
                || !g.grenadeRanges().holds(target.far) || now() < readyAt) {
            return false;
        }
        nextGrenade = now() + Math.max(20, Math.round(g.grenadeThrowDelay() * Math.max(0.1f, hardness().grenadeTimerScale()) * 20.0f));
        int around = 0;
        for (Known k : known.values()) {
            around += k.at.distanceTo(target.at) < g.enemyRadius() ? 1 : 0;
        }
        boolean machine = target.who.getVehicle() instanceof dev.halo3mc.vehicle.HaloVehicleEntity;
        float chance = machine && mind.can("anti_vehicle_grenade") ? g.antiVehicleGrenadeChance() : g.grenadeChance();
        if (foeWith(dev.halo3mc.combat.Skulls.Skull.CATCH)) {
            chance = Math.max(chance * 2.5f, 0.5f);
            grenades = Math.max(grenades, 2);
            nextGrenade = now() + 60 + random.nextInt(60);
        }
        if (around < g.minimumEnemyCount() || random.nextFloat() >= chance * hardness().grenadeChanceScale()) {
            return false;
        }
        return lob(level, g, target.at);
    }

    /** Throws one there, unless one of his own stands too close to it. */
    boolean lob(ServerLevel level, Minds.Grenade g, Vec3 to) {
        for (HaloMobEntity f : Field.of(level).friends(mob, 40.0)) {
            if (f.position().distanceTo(to) < g.collateralDamageRadius()) {
                return false;
            }
        }
        Entity at = target == null ? null : target.who;
        legs.halt();
        mob.face(to.subtract(mob.position()));
        float took = mob.perform(false, () -> {
            grenades--;
            Vec3 hand = mob.getEyePosition().add(mob.getLookAngle().scale(0.4));
            Grenades.toss(level, mob, g.id(), hand, to);
        }, "throw_grenade");
        if (took <= 0.0f) {
            return false;
        }
        speech.say("throwing_grenade", at);
        return true;
    }

    private boolean useGear(ServerLevel level) {
        // Whoever the story is about does not fill the whole fight with white light.
        if (gear.isEmpty() || target == null || !mind.can("equipment") || gear.equals("flare") && mob.entityTags().contains("halo3mc.lasts")) {
            return false;
        }
        for (Minds.Equipment e : mind.equipment) {
            if (!e.equipment().equals(gear)) {
                continue;
            }
            for (Minds.Use use : e.equipmentUse()) {
                boolean due = switch (use.useWhen()) {
                    case "combat" -> target.seen && target.far < 40.0;
                    case "cover" -> doing instanceof Acts.Cover;
                    case "shield" -> mob.shieldCapacity() > 0.0f && !mob.hasShield();
                    case "health" -> mob.getHealth() < mob.getMaxHealth() * 0.5f;
                    case "uncover" -> doing().equals("uncover");
                    case "berserk" -> mob.isBerserk();
                    case "investigate" -> doing().equals("investigate");
                    default -> false;
                };
                if (!due || now() - usedAt.getOrDefault(use.useWhen(), -10000) < 100) {
                    continue;
                }
                usedAt.put(use.useWhen(), now());
                float chance = tier().ordinal() >= HaloDifficulty.HEROIC.ordinal() && use.legendary() > 0.0f ? use.legendary() : use.easyNormal();
                if (random.nextFloat() < chance && mob.useGear(level, gear, use.useHow(), target)) {
                    gear = "";
                    return true;
                }
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ hands and eyes

    /** The gun he has, or null. */
    BotGun gun() {
        return mob.gun();
    }

    /** What his file says of the gun he has; null when he has none or it says nothing. */
    Minds.Weapon habits() {
        return gun() == null ? null : gun().trigger.habits;
    }

    /** How far off he fights with what he has. */
    Minds.Span range() {
        Minds.Weapon w = habits();
        return w == null ? new Minds.Span(2.5f * Minds.WU, 7.0f * Minds.WU) : w.range(attitude);
    }

    float reach() {
        Minds.Weapon w = habits();
        return w == null || w.maximumFiringRange() <= 0.0f ? 14.0f * Minds.WU : w.maximumFiringRange();
    }

    private String posed;
    private int posedUntil;

    /** For so many ticks he keeps to one of Halo's stances and does nothing else, unless he is hurt; null calls that off. */
    public void pose(String stance, int ticks) {
        if (posed != null && stance == null) {
            mob.stance("");
        }
        posed = stance;
        posedUntil = now() + ticks;
    }

    private java.util.function.Supplier<Vec3> attends;
    private int attendsUntil;

    /** For so many ticks he looks at something while he has nobody to fight; null calls that off. */
    public void attend(java.util.function.Supplier<Vec3> what, int ticks) {
        attends = what;
        attendsUntil = now() + ticks;
    }

    private void aim(ServerLevel level) {
        Known t = target;
        Vec3 at = firesAt != null ? firesAt : t != null && (t.seen || now() - t.seenAt < 60) ? t.middle() : null;
        Vec3 look = gaze != null ? gaze : at != null || attends == null || now() > attendsUntil ? at : attends.get();
        if (look != null) {
            boolean quick = status() == Status.FIGHT;
            mob.gaze(look, quick ? 30.0f : 12.0f);
        } else {
            mob.gaze(null, 10.0f);
        }
        BotGun gun = gun();
        if (gun == null || mob.isPassenger() && !mob.firesFromSeat()) {
            return;
        }
        boolean may = fires && (t != null || firesAt != null) && at != null && !mob.busyHands() && now() >= readyAt && at.distanceTo(mob.position()) <= reach();
        if (may) {
            Minds.Weapon w = habits();
            Vec3 way = at.subtract(mob.getEyePosition());
            may = way.normalize().dot(mob.getLookAngle()) > 0.9 && (gun.bursting() || !friendInTheWay(level, way))
                    && !(w != null && w.is("must_crouch_to_shoot") && !mob.isCrouched() && !gun.bursting() && !(ducks = true));
        }
        fired = may;
        mob.fire(level, gun, may, t == null ? null : t.who, at == null && t != null ? t.middle() : at);
    }

    private boolean friendInTheWay(ServerLevel level, Vec3 way) {
        double far = way.length();
        Vec3 dir = way.scale(1.0 / Math.max(0.01, far));
        for (HaloMobEntity f : Field.of(level).friends(mob, Math.min(40.0, far))) {
            Vec3 to = f.getBoundingBox().getCenter().subtract(mob.getEyePosition());
            double along = to.dot(dir);
            if (along > 0.5 && along < far && to.subtract(dir.scale(along)).lengthSqr() < 0.36 + f.getBbWidth() * f.getBbWidth() * 0.25) {
                return true;
            }
        }
        return false;
    }

    /** A straight answer for whoever asks from outside. */
    public String describe() {
        List<String> parts = new ArrayList<>();
        parts.add(status().name().toLowerCase(java.util.Locale.ROOT));
        parts.add(doing == null ? "" : doing.says());
        parts.add(String.format(java.util.Locale.ROOT, "danger %.1f %s", danger, peril));
        parts.add(target == null ? "nobody" : target.who.getType().toShortString() + (target.seen ? " seen" : " hidden") + String.format(java.util.Locale.ROOT, " %.1f", target.far));
        return String.join(", ", parts);
    }

    boolean unarmed() {
        HaloFactions.AttackMode mode = mob.attackMode();
        return gun() == null || mode == HaloFactions.AttackMode.MELEE || mode == HaloFactions.AttackMode.MELEE_LUNGER;
    }
}
