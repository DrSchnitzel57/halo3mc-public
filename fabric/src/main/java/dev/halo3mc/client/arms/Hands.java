package dev.halo3mc.client.arms;

import dev.halo3mc.HaloComponents.WeaponState;
import dev.halo3mc.HaloSpartanMode;
import dev.halo3mc.HaloZoom;
import dev.halo3mc.arms.Arms;
import dev.halo3mc.arms.Arms.Barrel;
import dev.halo3mc.arms.Arms.Firing;
import dev.halo3mc.arms.Arms.Help;
import dev.halo3mc.arms.Arms.Hurt;
import dev.halo3mc.arms.Arms.Round;
import dev.halo3mc.arms.Arms.Weapon;
import dev.halo3mc.arms.Bodies;
import dev.halo3mc.arms.Claims;
import dev.halo3mc.arms.Flight;
import dev.halo3mc.arms.Grenades;
import dev.halo3mc.arms.Gun;
import dev.halo3mc.arms.Guns;
import dev.halo3mc.arms.Locks;
import dev.halo3mc.arms.HandMessage;
import dev.halo3mc.arms.HandMessage.What;
import dev.halo3mc.arms.Moves;
import dev.halo3mc.arms.Paths;
import dev.halo3mc.arms.ShotEvents;
import dev.halo3mc.arms.Touches;
import dev.halo3mc.arms.Volley;
import dev.halo3mc.client.HaloCameraOwner;
import dev.halo3mc.client.HaloClientState;
import dev.halo3mc.client.HaloInputHandler;
import dev.halo3mc.client.Pictures;
import dev.halo3mc.client.fx.FxImpact;
import dev.halo3mc.client.fx.FxModels;
import dev.halo3mc.client.fx.FxShots;
import dev.halo3mc.client.fx.FxWorld;
import dev.halo3mc.client.model.HaloInputs;
import dev.halo3mc.client.sound.HaloSound;
import dev.halo3mc.client.render3d.HaloFPRenderer;
import dev.halo3mc.combat.HaloDual;
import dev.halo3mc.combat.HaloGrenadeItem;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * The player's own hands. Everything they do happens here at once, picture by picture: the trigger, the reload,
 * the blow and the throw. The server is told and keeps count.
 */
public final class Hands {
    public static final Hands INSTANCE = new Hands();
    /** A mouse needs less of the help Halo gives a thumb. */
    private static final float HELP = 0.6f;

    /** One gun in one hand. */
    public final class Side implements Gun.Hand {
        final boolean left;
        Weapon def;
        Gun gun;
        private int slot = -1;
        private WeaponState last;
        /** Shots fired here, counted on from what the item says. */
        private int shots;
        private float quiet;
        private float unanswered;
        private float ready;
        private float reloading;
        private float reloadFor;
        private boolean wasEmpty;
        private boolean in;
        /** Whether the hand is on its way with the next round already. */
        private boolean handed;
        private boolean down;

        Side(boolean left) {
            this.left = left;
        }

        void take(LocalPlayer player, ItemStack stack, int slot) {
            Weapon w = Guns.of(stack);
            if (w != def || slot != this.slot) {
                if (gun != null) {
                    gun.release();
                }
                def = w;
                this.slot = slot;
                last = null;
                reloading = 0.0f;
                gun = w == null ? null : new Gun(w, ThreadLocalRandom.current());
                if (gun != null) {
                    shots = Guns.state(stack).shots();
                    quiet = 10.0f;
                    ready = w.readySeconds > 0.0f ? w.readySeconds : Math.min(0.6f, Moves.seconds(w, "ready", 0.4f));
                }
            }
            if (gun == null) {
                return;
            }
            gun.bottomless = Guns.bottomless(player);
            WeaponState s = Guns.state(stack);
            if (!s.equals(last)) {
                last = s;
                unanswered = 0.0f;
                read(s);
            }
        }

        /** What the server says of the gun, less the shots it has not heard of yet. */
        private void read(WeaponState s) {
            int more = shots - s.shots();
            if (more < 0) {
                shots = s.shots();
                more = 0;
            }
            float heat = gun.heat;
            boolean hot = gun.hot;
            Guns.read(gun, s);
            int each = def.barrels.isEmpty() ? 1 : Math.max(1, def.barrels.getFirst().roundsPerShot);
            gun.loaded = Math.max(0, s.ammo() - more * each);
            if (quiet < 0.5f || more > 0) {
                gun.heat = heat;
                gun.hot = hot;
            }
        }

        void step(LocalPlayer player, float dt, boolean pulled) {
            if (gun == null) {
                return;
            }
            quiet += dt;
            ready = Math.max(0.0f, ready - dt);
            if (last != null && shots != last.shots() && (unanswered += dt) > 1.2f) {
                shots = last.shots(); // the server would have none of it
                unanswered = 0.0f;
                read(last);
            }
            if (reloading > 0.0f) {
                reload(dt);
            }
            if (pulled && !down && reloading > 0.0f && def.magazine().single && gun.loaded > 0) {
                breakOff();
            }
            down = pulled;
            gun.pair = pair();
            gun.busy = ready > 0.0f || reloading > 0.0f || busy > 0.0f;
            gun.step(dt, pulled, this);
            if (def.magazine() != null && gun.loaded == 0 && gun.canReload() && !gun.firing() && !gun.recovering() && !gun.busy) {
                startReload(); // an empty gun is reloaded without being told
            }
        }

        // ---------------------------------------------------------------- reloading

        boolean startReload() {
            if (gun == null || def.magazine() == null || reloading > 0.0f || !gun.canReload() || busy > 0.0f) {
                return false;
            }
            wasEmpty = gun.loaded == 0;
            in = false;
            handed = false;
            reloadFor = 0.0f;
            send(HandMessage.of(What.RELOAD, left));
            unzoom();
            if (def.magazine().single) {
                reloadFor = -Moves.seconds(def, "reload_enter", 0.2f);
                reloading = Moves.oneRound(def) - reloadFor;
                HaloFPRenderer.act(left, "reload_enter");
            } else {
                reloading = Moves.reloadSeconds(def, wasEmpty, pair());
                if (!HaloFPRenderer.act(left, Moves.reload(wasEmpty))) {
                    HaloFPRenderer.act(left, Moves.reload(!wasEmpty));
                }
            }
            return true;
        }

        private void reload(float dt) {
            reloadFor += dt;
            reloading -= dt;
            if (def.magazine().single) {
                float each = Moves.oneRound(def);
                if (reloadFor >= 0.0f && !handed) {
                    handed = true;
                    for (String name : Moves.ONE_ROUND) {
                        if (HaloFPRenderer.act(left, name)) {
                            break;
                        }
                    }
                }
                if (!in && reloadFor >= Moves.oneRoundIn(def)) {
                    in = true;
                    gun.fill();
                }
                if (reloadFor >= each) {
                    reloadFor -= each;
                    in = false;
                    handed = false;
                    if (gun.canReload()) {
                        reloading = each + 0.05f;
                    } else {
                        reloading = 0.0f;
                        ready = Moves.seconds(def, "reload_exit", 0.2f);
                        HaloFPRenderer.act(left, "reload_exit");
                    }
                } else if (reloading <= 0.0f) {
                    reloading = 0.01f;
                }
                return;
            }
            if (!in && reloadFor >= Moves.roundsIn(def, wasEmpty, pair())) {
                in = true;
                gun.fill();
            }
            reloading = Math.max(0.0f, reloading);
        }

        /** Stops a reload; rounds that are in stay in. */
        void breakOff() {
            if (gun == null || reloading <= 0.0f) {
                return;
            }
            reloading = 0.0f;
            send(HandMessage.of(What.STOP_RELOAD, left));
            if (def.magazine().single) {
                HaloFPRenderer.act(left, "reload_exit");
                ready = Math.min(0.25f, Moves.seconds(def, "reload_exit", 0.2f));
            } else {
                HaloFPRenderer.stop(left, "reload");
            }
        }

        // ---------------------------------------------------------------- the gun itself

        @Override
        public void shot(int barrel, float ago, float worked, int run, boolean opens) {
            LocalPlayer player = Minecraft.getInstance().player;
            Barrel b = def.barrels.get(barrel);
            Round round = Arms.get().rounds.get(b.round);
            if (player == null || round == null) {
                return;
            }
            player.setSprinting(false);
            shots++;
            quiet = 0.0f;
            unanswered = 0.0f;
            boolean zoomed = HaloClientState.isZoomed();
            Vec3 eye = eye(player);
            Vec3 way = help(player, eye, aim(player, eye), zoomed);
            Arms.Stray stray = gun.pair ? b.strayInPairs : b.stray;
            boolean steady = zoomed && def.flags.contains("use_error_when_unzoomed");
            Entity target = round.guided() ? chased(player, eye, way) : null;
            Volley v = new Volley(def, barrel, round, player.getId(), ++number, left ? 1 : 0, eye, way,
                    steady ? 0.0f : stray.angle(worked), steady ? 0.0f : stray.least(), ThreadLocalRandom.current().nextInt(), 1.0f,
                    target == null ? -1 : target.getId(), target == null ? 0.0f : Bodies.middle(target));
            Claims claims = FxShots.INSTANCE.fire(v, player, muzzle(player, b, eye));
            send(HandMessage.fire(left, v, claims, ago));
            Firing f = firing(b, run);
            if (f != null) {
                effect(player, f.effect, FxShots.INSTANCE.end(v));
                Jolts.add(f.shake, way.scale(-1.0), 1.0f);
            }
            float kick = (float) Math.toDegrees(b.kickLow + (b.kickHigh - b.kickLow) * worked);
            if (kick > 0.0f) {
                player.setXRot(Math.max(-90.0f, player.getXRot() - kick));
            }
            if (barrel == 0 || !HaloFPRenderer.act(left, "fire_2")) {
                HaloFPRenderer.act(left, "fire_1");
            }
        }

        @Override
        public void empty(int barrel) {
            LocalPlayer player = Minecraft.getInstance().player;
            Firing f = firing(def.barrels.get(barrel), 1);
            if (f != null && !f.empty.isEmpty() && player != null) {
                effect(player, f.empty + "." + f.emptyKind, null);
            }
        }

        @Override
        public void misfire(int barrel) {
            LocalPlayer player = Minecraft.getInstance().player;
            Firing f = firing(def.barrels.get(barrel), 1);
            if (f != null && player != null) {
                effect(player, f.misfire, null);
            }
        }

        @Override
        public void overheated() {
            LocalPlayer player = Minecraft.getInstance().player;
            HaloFPRenderer.act(left, "overheating");
            if (player != null) {
                effect(player, def.overheated, null);
                Jolts.add(def.overheatedShake, player.getLookAngle().scale(-1.0), 1.0f);
            }
        }

        @Override
        public void cooled() {
            HaloFPRenderer.act(left, "o_h_exit");
        }

        private static Firing firing(Barrel b, int run) {
            for (Firing f : b.firings) {
                if (run >= f.from && (f.to <= 0 || run <= f.to)) {
                    return f;
                }
            }
            return b.firings.isEmpty() ? null : b.firings.getFirst();
        }

        /** What this gun is called among everything drawn of its holder. */
        private String key() {
            String own = def.path + ".weapon";
            return left && right.def == def ? own + "#2" : own;
        }

        private void effect(LocalPlayer player, String effect, dev.halo3mc.client.fx.FxPlace end) {
            if (effect.isEmpty()) {
                return;
            }
            boolean near = Minecraft.getInstance().options.getCameraType().isFirstPerson();
            if (near && HaloClientState.isScoped()) {
                FxModels.hear(effect);
            } else if (!FxModels.play(near ? FxModels.HAND : player.getId(), key(), effect, 1.0f, 1.0f, false, end)) {
                Vec3 at = eye(player).add(player.getLookAngle());
                FxWorld.INSTANCE.play(effect, new FxImpact(at, player.getLookAngle(), player.getLookAngle(), 1.0f, 1.0f));
            }
        }

        /** Where its shots are seen to leave. */
        private Vec3 muzzle(LocalPlayer player, Barrel b, Vec3 eye) {
            boolean near = Minecraft.getInstance().options.getCameraType().isFirstPerson();
            String marker = b.marker.isEmpty() ? "primary_trigger" : b.marker;
            Vec3 at = near && HaloClientState.isScoped() ? null : FxModels.marker(near ? FxModels.HAND : player.getId(), key(), marker);
            if (at != null && at.distanceTo(eye) < 5.0) {
                return at;
            }
            Vec3 look = player.getLookAngle();
            Vec3 aside = new Vec3(-look.z, 0.0, look.x).normalize();
            return eye.add(look.scale(0.7)).add(0.0, -0.22, 0.0).add(aside.scale(left ? -0.2 : 0.2));
        }

        // ---------------------------------------------------------------- for whoever shows it

        public Weapon weapon() {
            return def;
        }

        public int loaded() {
            return gun == null ? 0 : gun.loaded;
        }

        public int spare() {
            return gun == null ? 0 : gun.spare;
        }

        /** 0 to 1. */
        public float heat() {
            return gun == null || def.overheatsAt <= 0.0f ? 0.0f : Math.clamp(gun.heat / def.overheatsAt, 0.0f, 1.0f);
        }

        public boolean hot() {
            return gun != null && gun.hot;
        }

        public float battery() {
            return gun == null ? 1.0f : gun.battery;
        }

        public float charge() {
            return gun == null ? 0.0f : gun.charge;
        }

        public boolean reloading() {
            return reloading > 0.0f;
        }

        /** What the hands do between everything else. */
        public String rest() {
            return gun == null ? "idle" : gun.hot ? "overheated" : gun.charge >= 1.0f ? "overcharged" : "idle";
        }

        /** Tells a drawn gun how it is doing, in Halo's words. */
        public void values(HaloInputs v) {
            if (gun == null) {
                return;
            }
            boolean firing = gun.firing();
            boolean pair = gun.pair;
            int full = def.magazine() == null ? 0 : def.magazine().loaded;
            v.set("illumination", gun.glow()).set("primary_ejection_port", gun.ejecting()).set("primary_charged", gun.charge)
                    .set("primary_trigger_down", down && !gun.busy ? 1.0f : 0.0f)
                    .set("primary_barrel_firing", firing ? 1.0f : 0.0f)
                    .set("primary_barrel_firing_single", firing && !pair ? 1.0f : 0.0f)
                    .set("primary_barrel_firing_dual_left", firing && pair && left ? 1.0f : 0.0f)
                    .set("primary_barrel_firing_dual_right", firing && pair && !left ? 1.0f : 0.0f)
                    .set("primary_barrel_spin", gun.spin())
                    .set("heat", heat()).set("overheated", gun.hot ? 1.0f : 0.0f).set("age", 1.0f - gun.battery)
                    .set("ready", ready > 0.0f ? 0.0f : 1.0f).set("stowed", 0.0f)
                    .set("primary_ammunition", full <= 0 ? 1.0f : Math.clamp(gun.loaded / (float) full, 0.0f, 1.0f))
                    .set("primary_ammunition_ones", gun.loaded % 10 / 10.0f)
                    .set("primary_ammunition_tens", Math.min(gun.loaded, 99) / 10 / 10.0f)
                    .set("electrical_power", gun.battery > 0.0f || gun.bottomless ? 1.0f : 0.0f)
                    .set("turned_on", gun.battery > 0.0f || gun.bottomless ? 1.0f : 0.0f);
        }
    }

    public final Side right = new Side(false);
    public final Side left = new Side(true);
    private int number;
    /** Seconds the hands are taken up by a blow or a throw. */
    private float busy;
    private boolean clicked;
    private boolean usedBefore;
    private boolean pulledBefore;
    /** What the trigger was held for before it became this gun's: it has to be let go first. */
    private boolean spoiled;

    // a blow under way
    private float strikeIn = Float.NaN;
    /** Ticks he has been throwing himself at somebody, or -1. */
    private int dash = -1;
    /** Blocks a tick, and after how many ticks he is not going to get there. */
    private static final double DASH = 1.5;
    private static final int DASH_LASTS = 10;
    private int blow;
    private float sinceBlow = 10.0f;
    private boolean lunging;
    private Entity prey;
    // a throw under way
    private float throwIn = Float.NaN;
    private String thrown = "";
    private String chosen = "";

    private Hands() {
    }

    private static void send(HandMessage m) {
        if (ClientPlayNetworking.canSend(HandMessage.TYPE)) {
            ClientPlayNetworking.send(m);
        }
    }

    /** Forgets everything: another world, or none. */
    public void clear() {
        right.def = null;
        right.gun = null;
        right.slot = -1;
        left.def = null;
        left.gun = null;
        left.slot = -1;
        busy = 0.0f;
        strikeIn = Float.NaN;
        dash = -1;
        throwIn = Float.NaN;
        prey = null;
        Jolts.clear();
        FxShots.INSTANCE.clear();
    }

    /** A pull too short for a picture still counts. */
    public void clicked() {
        clicked = true;
    }

    private boolean pair() {
        return left.gun != null && right.gun != null;
    }

    public boolean paired() {
        return pair();
    }

    /** Whether the hands are Halo's to use right now. */
    private static boolean free(Minecraft mc, LocalPlayer player) {
        return mc.gui.screen() == null && player.isAlive() && !player.isSpectator()
                && !(player.getVehicle() instanceof HaloVehicleEntity) && !HaloInputHandler.mining(mc);
    }

    /** Once a picture, before it is drawn. */
    public void frame() {
        Minecraft mc = Minecraft.getInstance();
        Pictures.next();
        float dt = Pictures.seconds();
        LocalPlayer player = mc.player;
        if (player == null || mc.level == null) {
            if (right.gun != null || left.gun != null) {
                clear();
            }
            return;
        }
        HaloClientState.updateZoomEase();
        HaloSound.frame();
        dev.halo3mc.client.model.HaloTextures.upload();
        Jolts.frame(dt);
        FxShots.INSTANCE.update(dt);
        Weapon before = right.def;
        int slotBefore = right.slot;
        right.take(player, player.getMainHandItem(), player.getInventory().getSelectedSlot());
        left.take(player, HaloDual.isDualWielding(player) ? player.getOffhandItem() : ItemStack.EMPTY, 40);
        if (right.def != before || right.slot != slotBefore) {
            unzoomNow();
            strikeIn = Float.NaN;
            dash = -1;
            busy = Float.isNaN(throwIn) ? 0.0f : busy;
            spoiled = mc.options.keyAttack.isDown() && before == null;
        }
        boolean can = free(mc, player);
        boolean held = mc.options.keyAttack.isDown() && !dev.halo3mc.client.forge.ForgeHand.holds();
        spoiled &= held;
        boolean pull = can && !spoiled && (held || clicked);
        clicked = false;
        boolean use = can && mc.options.keyUse.isDown();
        busy = Math.max(0.0f, busy - dt);
        sinceBlow += dt;
        boolean edge = pull && !pulledBefore;
        if (right.gun != null && right.def.barrels.isEmpty()) {
            if (edge) {
                swing(player, true);
            }
        } else {
            right.step(player, dt, pull);
        }
        left.step(player, dt, use && pair());
        if (edge && player.getMainHandItem().getItem() instanceof HaloGrenadeItem grenade) {
            windUp(player, grenade.grenadeId());
        }
        if (use && !usedBefore && !pair() && right.gun != null) {
            if (right.def.flags.contains("must_be_readied") && right.def.held.equals("turret") || right.def.path.contains("/turret/")) {
                send(HandMessage.of(What.DEPLOY, false));
            } else if (!right.reloading() && busy <= 0.0f) {
                zoom();
            }
        }
        usedBefore = use;
        pulledBefore = pull;
        if (!can) {
            strikeIn = Float.NaN;
            dash = -1;
            throwIn = Float.NaN;
        }
        blow(player, dt);
        letGo(player, dt);
    }

    // ------------------------------------------------------------------ aiming

    private static Vec3 eye(LocalPlayer player) {
        return player.getEyePosition(Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(true));
    }

    /** The way to whatever the crosshair lies on. */
    private static Vec3 aim(LocalPlayer player, Vec3 eye) {
        Vec3 look = player.getViewVector(1.0f);
        if (HaloCameraOwner.shoulderBlend() < 0.01f || Minecraft.getInstance().options.getCameraType().isFirstPerson()) {
            return look;
        }
        var camera = Minecraft.getInstance().gameRenderer.mainCamera();
        Vec3 from = camera.position();
        // Nothing between the camera and the player counts.
        from = from.add(look.scale(Math.max(0.0, eye.subtract(from).dot(look))));
        Vec3 to = from.add(look.scale(240.0));
        Flight.Contact c = Paths.of(player.level(), player).meet(null, from, to);
        Vec3 way = (c == null ? to : c.at()).subtract(eye);
        return way.dot(look) < 0.3 ? look : way.normalize();
    }

    /** Whether a gun is meant for somebody. */
    public static boolean hostile(LocalPlayer player, Entity e) {
        if (e == player || !(e instanceof LivingEntity living) || !living.isAlive() || player.isAlliedTo(e)) {
            return false;
        }
        Boolean foe = dev.halo3mc.client.match.MatchClient.foe(e);
        if (foe != null) {
            return foe;
        }
        if (e instanceof HaloMobEntity mob) {
            return mob.hostileToPlayer();
        }
        return e instanceof Monster || e instanceof Player && HaloSpartanMode.isOn((Player) e);
    }

    private long looked = Long.MIN_VALUE;
    private int sight;

    /** What the crosshair is on: 1 for an enemy near enough for the gun to help, -1 for a friend, 0 for neither. */
    public int sight(LocalPlayer player) {
        long now = player.level().getGameTime();
        if (now == looked) {
            return sight;
        }
        looked = now;
        Entity on = Aim.INSTANCE.on();
        boolean riding = player.getVehicle() instanceof HaloVehicleEntity;
        Weapon w = riding ? null : right.def;
        if (w != null && w.shotHelp.reach() > 0.0f) {
            sight = nearest(player, player.getEyePosition(), player.getLookAngle(), w.shotHelp, 1.0f) != null
                    || on != null && target(player, on) && Aim.INSTANCE.far() <= w.shotHelp.reach() ? 1 : 0;
        } else {
            sight = on != null && target(player, on) && Aim.INSTANCE.far() < (riding ? 160.0 : 8.0) ? 1 : 0;
        }
        if (sight == 0 && on != null && Aim.INSTANCE.far() < 60.0 && (on instanceof HaloMobEntity || on instanceof Player) && on.isAlive()) {
            sight = -1;
        }
        return sight;
    }

    /** A machine counts as whoever drives it. */
    private static boolean target(LocalPlayer player, Entity e) {
        return hostile(player, e) || e instanceof dev.halo3mc.scarab.HaloScarab
                || e instanceof HaloVehicleEntity && e.getFirstPassenger() != null && hostile(player, e.getFirstPassenger());
    }

    /** Whether it is on a head this gun could end him by. */
    public boolean atHead() {
        Entity on = Aim.INSTANCE.on();
        Arms.Body body = on == null || Aim.INSTANCE.skin().isEmpty() ? null : Bodies.of(on);
        var skin = body == null ? null : Bodies.skin(on, Aim.INSTANCE.skin());
        Arms.Section part = skin == null ? null : body.section(skin.section());
        return part != null && part.headshots();
    }

    /** How far, in radians, a way misses a body by; the place on it that is nearest goes into {@code near}. */
    private static double miss(Vec3 eye, Vec3 way, Entity e, Vec3[] near) {
        Vec3 low = e.position().add(0.0, e.getBbHeight() * 0.25, 0.0);
        Vec3 high = e.position().add(0.0, e.getBbHeight() * 0.92, 0.0);
        double best = Double.MAX_VALUE;
        for (int i = 0; i <= 8; i++) {
            Vec3 at = low.lerp(high, i / 8.0);
            Vec3 to = at.subtract(eye);
            double far = to.length();
            if (far < 0.1) {
                continue;
            }
            double angle = Math.acos(Math.clamp(to.dot(way) / far, -1.0, 1.0));
            if (angle < best) {
                best = angle;
                near[0] = at;
                near[1] = new Vec3(far, Math.atan2(Math.min(e.getBbWidth() * 0.4, 0.8), far), 0.0);
            }
        }
        return best;
    }

    private record Found(Entity entity, Vec3 at, double off, double wide) {
    }

    private static Found nearest(LocalPlayer player, Vec3 eye, Vec3 way, Help help, float share) {
        if (help.angle() <= 0.0f || help.reach() <= 0.0f) {
            return null;
        }
        Found best = null;
        double least = Double.MAX_VALUE;
        AABB around = new AABB(eye, eye.add(way.scale(help.reach()))).inflate(3.0);
        Vec3[] near = new Vec3[2];
        for (Entity e : player.level().getEntities(player, around, e -> hostile(player, e))) {
            double off = miss(eye, way, e, near);
            if (off == Double.MAX_VALUE) {
                continue;
            }
            double far = near[1].x;
            double wide = near[1].y;
            double fall = help.falloff() <= 0.0f || help.falloff() >= help.reach() ? 1.0
                    : 1.0 - Math.clamp((far - help.falloff()) / (help.reach() - help.falloff()), 0.0, 1.0);
            double miss = Math.max(0.0, off - wide);
            if (far > help.reach() || miss > help.angle() * share * fall || off >= least || !Paths.clear(player.level(), eye, near[0])) {
                continue;
            }
            least = off;
            best = new Found(e, near[0], off, wide);
        }
        return best;
    }

    /** Halo bends shots that just miss toward whoever they were meant for. */
    private Vec3 help(LocalPlayer player, Vec3 eye, Vec3 way, boolean zoomed) {
        Weapon w = right.def;
        if (w == null || w.helpOnlyZoomed && !zoomed) {
            return way;
        }
        Found f = nearest(player, eye, way, w.shotHelp, HELP);
        if (f == null || f.off <= f.wide * 0.8) {
            return way;
        }
        Vec3 to = f.at.subtract(eye).normalize();
        // Just far enough to touch him.
        double part = Math.clamp((f.off - f.wide * 0.8) / f.off, 0.0, 1.0);
        return way.lerp(to, part).normalize();
    }

    private long lockedAt = Long.MIN_VALUE;
    private Entity locked;

    /** What the gun in his hand would lock on to now; one that has to be charged first locks on to nothing before it is. */
    public Entity locked(LocalPlayer player) {
        long now = player.level().getGameTime();
        if (now != lockedAt) {
            lockedAt = now;
            Weapon w = right.def;
            boolean ready = w != null && (w.tracks.equals("human") || w.tracks.equals("plasma") && right.charge() >= 1.0f);
            locked = ready ? chased(player, player.getEyePosition(), player.getViewVector(1.0f)) : null;
        }
        return locked;
    }

    /** Whom needles and the like go after. */
    private Entity chased(LocalPlayer player, Vec3 eye, Vec3 way) {
        Weapon w = right.def;
        if (w == null) {
            return null;
        }
        Entity locked = Locks.on(player, w, eye, way);
        if (locked != null || w.tracks.equals("human")) {
            return locked;
        }
        Found f = nearest(player, eye, way, new Help(w.aimHelp.angle(), Math.max(w.aimHelp.reach(), 60.0f), 0.0f), 1.0f);
        return f == null ? null : f.entity;
    }

    // ------------------------------------------------------------------ scopes

    /** Cycles the active weapon's scope zoom (or binoculars). */
    public void zoom() {
        Weapon w = right.def;
        if (w == null || w.barrels.isEmpty()) {
            return;
        }
        float[] cycle = HaloZoom.cycle(w.zooms, w.zoomLow, w.zoomHigh);
        int next = HaloZoom.nextIndex(cycle, HaloClientState.zoomIndex);
        float factor = HaloZoom.factorAt(cycle, next);
        HaloClientState.zoomIndex = next;
        HaloClientState.requestZoom(factor, factor > 1.0f);
        HaloClientState.zoomWeapon = dev.halo3mc.client.render3d.Halo3Models.weaponId(Minecraft.getInstance().player.getMainHandItem());
        click(w, factor > 1.001f ? "zoom_in_sound" : "zoom_out_sound");
    }

    /** One of the noises a weapon makes in its holder's ears. */
    private static void click(Weapon w, String name) {
        String path = w == null ? "" : w.row.path(name);
        if (!path.isEmpty()) {
            HaloSound.play(path, HaloSound.at(0.0, 0.0, 0.0), 1.0f, true, 0);
        }
    }

    /** Takes the eye off the scope. */
    public void unzoom() {
        if (HaloClientState.targetZoomFactor > 1.001f) {
            HaloClientState.requestZoom(1.0f, false);
            HaloClientState.zoomIndex = 0;
            click(right.def, "zoom_out_sound");
        }
    }

    private static void unzoomNow() {
        HaloClientState.resetZoom();
    }

    // ------------------------------------------------------------------ reloads, asked for

    public void reload() {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null && free(Minecraft.getInstance(), player)) {
            right.startReload();
            left.startReload();
        }
    }

    // ------------------------------------------------------------------ blows

    /** Strikes with whatever is in the hand; {@code lunge} for blades that throw themselves at somebody. */
    public void swing(LocalPlayer player, boolean lunge) {
        if (!Float.isNaN(strikeIn) || dash >= 0 || busy > 0.0f || right.def == null || !free(Minecraft.getInstance(), player)) {
            return;
        }
        Weapon w = right.def;
        right.breakOff();
        left.breakOff();
        unzoom();
        player.setSprinting(false);
        Vec3 eye = eye(player);
        Vec3 way = player.getViewVector(1.0f);
        float reach = Math.max(w.swingReach, 1.6f);
        float far = lunge ? Math.max(reach, w.shotHelp.reach()) : reach * 1.45f;
        Found f = nearest(player, eye, way, new Help(Math.max(w.swingAngle, lunge ? w.shotHelp.angle() * 1.5f : 0.35f), far + 0.6f, 0.0f), 1.0f);
        prey = f == null ? null : f.entity;
        lunging = lunge && w.lunge.any() && (prey != null || w.flags.contains("allows_unaimed_lunge"));
        blow = sinceBlow > 1.6f ? 0 : (blow + 1) % 3;
        sinceBlow = 0.0f;
        send(HandMessage.of(What.SWING, false));
        if (lunging && prey != null && gap(player) > 0.4) {
            // Halo does this in two parts: first there, as fast as it takes, and only then the blow.
            HaloFPRenderer.act(false, player.onGround() ? "melee_dash" : "melee_dash_airborne");
            dash = 0;
            busy = DASH_LASTS / 20.0f + 0.1f;
            return;
        }
        strike(player);
        if (prey != null) {
            // Close enough counts: the last steps are taken for him.
            double gap = gap(player);
            if (gap > 0.05) {
                Vec3 push = prey.position().subtract(player.position()).normalize().scale(Math.min(gap / Math.max(strikeIn, 0.1), 9.0) / 20.0);
                player.setDeltaMovement(push.x, Math.max(player.getDeltaMovement().y, Math.min(push.y, 0.45)), push.z);
            }
        }
    }

    /** Begins the blow itself. */
    private void strike(LocalPlayer player) {
        Weapon w = right.def;
        boolean air = !player.onGround();
        String[] names = lunging && prey == null
                ? new String[] {air ? "melee_lunge_unaimed_airborne" : "melee_lunge_unaimed", "melee_lunge_unaimed", "melee_lunge", "melee_strike_1"} : lunging
                ? new String[] {air ? "melee_lunge_airborne" : "melee_lunge", "melee_lunge", "melee_strike_1"}
                : new String[] {blow == 1 ? "melee_strike_2" : "melee_strike_1", "melee_strike_1", "melee"};
        String name = names[names.length - 1];
        for (String n : names) {
            if (HaloFPRenderer.act(false, n)) {
                name = n;
                break;
            }
        }
        strikeIn = Moves.key(w, name, 0.18f);
        busy = Math.max(strikeIn + 0.15f, Moves.free(w, name, 0.65f));
    }

    /** How many blocks are left until {@link #prey} can be struck. */
    private double gap(LocalPlayer player) {
        return Math.max(0.0, prey.position().distanceTo(player.position()) - 1.7 - prey.getBbWidth() * 0.5);
    }

    /** Throws him at whoever he lunges for; call before he moves. */
    public void tick() {
        LocalPlayer player = Minecraft.getInstance().player;
        if (dash < 0 || player == null) {
            return;
        }
        double gap = prey == null || right.def == null ? 0.0 : gap(player);
        if (gap <= 0.4 || ++dash > DASH_LASTS || dash > 3 && player.horizontalCollision || !prey.isAlive()) {
            dash = -1;
            if (right.def != null) {
                Vec3 now = player.getDeltaMovement(); // he is there: no running on through the other
                player.setDeltaMovement(now.x * 0.15, now.y, now.z * 0.15);
                strike(player);
            }
            return;
        }
        Vec3 now = player.getDeltaMovement(), to = prey.position().subtract(player.position());
        Vec3 push = to.normalize().scale(Math.min(gap, DASH));
        // Along the ground he keeps to it; up a ledge or out of the air he goes straight there.
        boolean level = player.onGround() && Math.abs(to.y) < 0.7;
        player.setDeltaMovement(push.x, level ? now.y : push.y + 0.04, push.z);
        player.resetFallDistance();
    }

    private void blow(LocalPlayer player, float dt) {
        if (Float.isNaN(strikeIn)) {
            return;
        }
        strikeIn -= dt;
        if (strikeIn > 0.0f) {
            return;
        }
        strikeIn = Float.NaN;
        Weapon w = right.def;
        if (w == null) {
            return;
        }
        if (prey != null) {
            Vec3 now = player.getDeltaMovement(); // he is there: no running on through the other
            player.setDeltaMovement(now.x * 0.15, now.y, now.z * 0.15);
        }
        Vec3 eye = eye(player);
        Vec3 way = player.getViewVector(1.0f);
        double reach = Math.max(w.swingReach, 1.6f) + (prey != null ? 1.3 : 0.5);
        Flight.Contact c = struck(player, eye, way, reach, w.swingAngle);
        if (lunging && w.held.equals("hammer")) {
            Vec3 to = eye.add(way.scale(3.2));
            Flight.Contact ground = new Paths(player.level(), player, e -> false).meet(null, eye, to);
            Vec3 at = c != null ? c.at() : ground != null ? ground.at() : to.subtract(0.0, 0.8, 0.0);
            c = c != null ? c : new Flight.Contact(0.0, at, way.scale(-1.0), Arms.get().material("default_material"), null, "", "", null, false);
        }
        Arms.Swing swing = lunging && w.lunge.any() ? w.lunge : w.swings[blow];
        Hurt feel = Arms.get().hurts.get(swing.feel());
        if (feel != null) {
            Jolts.add(feel.jolt, way.scale(-1.0), 1.0f);
            Jolts.add(feel.shake, way.scale(-1.0), 1.0f);
        }
        send(HandMessage.strike(lunging ? What.LUNGE : What.STRIKE, blow, c == null || c.entity() == null ? -1 : c.entity().getId(),
                c == null ? "" : c.skin(), c == null ? eye.add(way.scale(reach)) : c.at(), way));
        if (c != null && (c.entity() != null || c.block() != null)) {
            FxShots.touch(w.surfaces, Touches.MELEE, c.material(), new FxImpact(c.at(), c.normal(), way, 1.0f, 1.0f));
        }
        prey = null;
    }

    /** The first thing in the way of a swing: straight ahead, or a little to a side. */
    private Flight.Contact struck(LocalPlayer player, Vec3 eye, Vec3 way, double reach, float angle) {
        Paths paths = Paths.of(player.level(), player);
        Flight.Contact wall = null;
        for (int i = 0; i < 9; i++) {
            Vec3 on = i == 0 ? way : Flight.astray(way, Math.max(angle, 0.3f), i % 2 == 0 ? 1.0f : 0.55f, (i - 1) / 8.0f);
            Flight.Contact c = paths.meet(null, eye, eye.add(on.scale(reach)));
            if (c != null && c.entity() != null) {
                return c;
            }
            wall = i == 0 ? c : wall;
        }
        if (prey != null && prey.isAlive()) {
            Vec3 to = prey.position().add(0.0, prey.getBbHeight() * 0.6, 0.0).subtract(eye);
            if (to.length() - prey.getBbWidth() * 0.5 < reach + 0.4) {
                Flight.Contact c = paths.meet(null, eye, eye.add(to.normalize().scale(reach + 1.0)));
                if (c != null && c.entity() != null) {
                    return c;
                }
            }
        }
        return wall != null && !wall.liquid() && wall.at().distanceTo(eye) < reach - 0.3 ? wall : null;
    }

    // ------------------------------------------------------------------ grenades

    /** The kind that would be thrown now, or empty when there is none left. */
    public String grenade(Player player) {
        boolean any = Guns.bottomless(player);
        if (!chosen.isEmpty() && (any || Grenades.count(player, chosen) > 0)) {
            return chosen;
        }
        for (String id : Grenades.ids()) {
            if (Grenades.count(player, id) > 0) {
                return id;
            }
        }
        return any ? Grenades.ids().getFirst() : "";
    }

    /** Goes on to the next kind the player has some of. */
    public void nextGrenade(Player player) {
        List<String> ids = Grenades.ids();
        int from = Math.max(0, ids.indexOf(grenade(player)));
        for (int i = 1; i <= ids.size(); i++) {
            String id = ids.get((from + i) % ids.size());
            if (Guns.bottomless(player) || Grenades.count(player, id) > 0) {
                chosen = id;
                return;
            }
        }
    }

    public void throwGrenade(LocalPlayer player) {
        ItemStack held = player.getMainHandItem();
        windUp(player, held.getItem() instanceof HaloGrenadeItem g ? g.grenadeId() : grenade(player));
    }

    private void windUp(LocalPlayer player, String id) {
        if (id.isEmpty() || busy > 0.0f || !Float.isNaN(throwIn) || pair() || !free(Minecraft.getInstance(), player)
                || right.def != null && right.def.flags.contains("prevents_grenade_throwing")) {
            return;
        }
        right.breakOff();
        unzoom();
        player.setSprinting(false);
        thrown = id;
        HaloFPRenderer.act(false, "throw_grenade");
        Weapon w = right.def;
        throwIn = w == null ? 0.2f : Moves.key(w, "throw_grenade", 0.25f);
        busy = w == null ? 0.6f : Math.max(throwIn + 0.1f, Moves.seconds(w, "throw_grenade", 0.8f) * 0.9f);
        send(HandMessage.of(What.WIND_UP, false));
    }

    private void letGo(LocalPlayer player, float dt) {
        if (Float.isNaN(throwIn) || (throwIn -= dt) > 0.0f) {
            return;
        }
        throwIn = Float.NaN;
        Round round = Grenades.round(thrown);
        if (round == null) {
            return;
        }
        Vec3 eye = eye(player);
        Vec3 look = player.getViewVector(1.0f);
        Vec3 aside = new Vec3(-look.z, 0.0, look.x);
        aside = aside.lengthSqr() < 1e-6 ? Vec3.ZERO : aside.normalize();
        Vec3 speed = look.scale(Grenades.speed(player)).add(player.getDeltaMovement().multiply(20.0, 0.0, 20.0));
        Vec3 from = eye.add(aside.scale(-0.12)).add(look.scale(0.15)).add(0.0, -0.05, 0.0);
        Volley v = new Volley(null, 0, round, player.getId(), ++number, 0, from, speed.normalize(), 0.0f, 0.0f,
                ThreadLocalRandom.current().nextInt(), (float) speed.length(), -1, 0.0f);
        FxShots.INSTANCE.fire(v, player, eye.add(aside.scale(-0.3)).add(look.scale(0.45)).add(0.0, -0.2, 0.0));
        send(HandMessage.fire(false, v, new Claims(List.of()), 0.0f));
        FxWorld.INSTANCE.play(Grenades.effect(thrown), new FxImpact(from, look, look, 1.0f, 1.0f));
    }

    // ------------------------------------------------------------------ being hurt

    /** The server says something got through to the player. */
    public void felt(ShotEvents.Felt felt) {
        Jolts.hurt(felt);
        if (felt.shield() + felt.body() > 0.0f) {
            unzoom();
        }
    }
}
