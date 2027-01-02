package dev.halo3mc.client.hud;

import dev.halo3mc.combat.Skulls;
import dev.halo3mc.HaloSpartanMode;
import dev.halo3mc.arms.Arms.Weapon;
import dev.halo3mc.arms.Grenades;
import dev.halo3mc.arms.Guns;
import dev.halo3mc.arms.Arms;
import dev.halo3mc.arms.Mounted;
import dev.halo3mc.client.HaloClientState;
import dev.halo3mc.client.HaloInputHandler;
import dev.halo3mc.client.Pictures;
import dev.halo3mc.client.arms.Aim;
import dev.halo3mc.client.arms.Hands;
import dev.halo3mc.client.arms.Jolts;
import dev.halo3mc.client.fx.FxPlace;
import dev.halo3mc.client.sound.HaloSound;
import dev.halo3mc.combat.HaloEquipmentItem;
import dev.halo3mc.combat.HaloWeaponItem;
import dev.halo3mc.scarab.HaloScarab;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import dev.halo3mc.vehicle.HaloCrew;
import dev.halo3mc.vehicle.HaloVehicleSeats;
import dev.halo3mc.vehicle.Machines;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;
import org.joml.Vector2f;

/** Halo's HUD: it finds out how the player, his guns and his machine are doing and lets their boards show it. */
public final class HaloVisor {
    private static final String[] LAYERS = {"background", "flashes", "parent", "middle", "child", "foreground"};
    /** Halo's slots for grenades, by the game's names for them. */
    private static final Map<String, String> SLOTS = Map.of("frag_grenade", "human", "plasma_grenade", "plasma",
            "spike_grenade", "claymore", "firebomb_grenade", "fire");
    private static final Map<String, String> EMPTY = Map.of("human", "frag", "plasma", "plasma", "claymore", "claymore", "fire", "firebomb");
    private static final Map<String, String> ANCHORS = Map.of("human", "gren_human", "plasma", "gren_plasma", "claymore", "gren_brute",
            "fire", "gren_fire");
    private static final Map<String, String> PICKED = Map.of("human", "gren_human_pickup", "plasma", "gren_plasma_pickup",
            "claymore", "gren_brute_pickup", "fire", "gren_fire_pickup");
    private static final long BEGAN = System.nanoTime();

    private static final HudCanvas CANVAS = new HudCanvas();
    private static HudState BODY = new HudState();
    private static HudState GUN = new HudState();
    private static HudState PAIR = new HudState();
    private static HudState BACK = new HudState();
    private static Anchors ANCHOR = new Anchors();

    /** A board in one of the places a player has for them, and those just leaving it. */
    private static final class Slot {
        private String whose = "";
        private HudBoard board;
        private final List<HudBoard> leaving = new ArrayList<>();

        void take(HudFile.Board file, String whose, float now) {
            if (whose.equals(this.whose) && (board == null) == (file == null)) {
                return;
            }
            this.whose = whose;
            if (board != null) {
                board.leave(now);
                leaving.add(board);
            }
            board = file == null ? null : new HudBoard(file);
            if (board != null) {
                board.ready(now);
            }
        }

        void draw(HudState state, HudFile.Skin skin, String layer, float now) {
            leaving.removeIf(b -> b.gone(now));
            for (HudBoard b : leaving) {
                b.draw(CANVAS, state, skin, ANCHOR, layer, now);
            }
            if (board != null) {
                board.draw(CANVAS, state, skin, ANCHOR, layer, now);
            }
        }

        void clear() {
            whose = "";
            board = null;
            leaving.clear();
        }
    }

    private static final class Anchors implements HudBoard.Anchors {
        private HudFile.Skin skin;
        private final List<String> grenades = new ArrayList<>();
        private boolean paired;
        private boolean alone;
        /** What the gun has locked on to, or null. */
        private Entity locked;

        @Override
        public boolean at(String anchor, Vector2f out) {
            float w = CANVAS.wide;
            float h = HudFile.HIGH;
            float left = w * skin.safeX;
            float top = h * skin.safeY;
            switch (anchor) {
                case "top_left" -> out.set(left, top);
                case "top_right" -> out.set(w - left, top);
                case "bottom_right" -> out.set(w - left, h - top);
                case "bottom_left" -> out.set(left, h - top);
                case "top_center" -> out.set(w * 0.5f, top);
                case "bottom_center" -> out.set(w * 0.5f, h - top);
                case "center", "center2", "crosshair" -> out.set(w * 0.5f, h * 0.5f);
                case "weapon_target" -> {
                    return locked != null && HudMarks.seen(locked, Minecraft.getInstance().getDeltaTracker().getGameTimeDeltaPartialTick(false), w, out);
                }
                case "gren_human", "gren_plasma", "gren_brute", "gren_fire" -> {
                    int i = grenades.indexOf(anchor);
                    out.set(left + i * skin.grenadeStep, top);
                    return i >= 0;
                }
                case "equipment" -> out.set(left, top + (paired ? skin.gearPaired : alone ? skin.gearAlone : 0.0f));
                default -> {
                    return HudMatch.anchor(anchor, w - left, h - top, out);
                }
            }
            return true;
        }
    }

    // the shield as the server last told it
    private static float shield = 70.0f;
    private static float most = 70.0f;
    private static boolean told;
    private static float before = 70.0f;
    private static float hurtAt = -1000.0f;
    private static float roseAt = -1000.0f;

    private static Slot SPARTAN = new Slot();
    private static Slot RIGHT = new Slot();
    private static Slot LEFT = new Slot();
    private static Slot SPARE = new Slot();
    private static Slot GEAR = new Slot();
    private static Slot SCORE = new Slot();
    private static LocalPlayer wearer;
    /** The gun held before this one. */
    private static Weapon last;
    private static Weapon held;
    private static Map<String, Integer> CARRIED = new HashMap<>();
    private static int rounds;
    private static Weapon counted;
    private static float woke;
    private static Map<String, HaloSound.Going> LOOPS = new HashMap<>();

    private HaloVisor() {
    }

    /** Seconds since the game began. */
    static float now() {
        return (System.nanoTime() - BEGAN) / 1.0e9f;
    }

    // ------------------------------------------------------------------ the shield

    public static void resetShield() {
        told = false;
        shield = most = before = 70.0f;
        hurtAt = roseAt = -1000.0f;
    }

    public static void setShield(float value, float max) {
        float next = Math.max(0.0f, value);
        if (told && next < shield - 0.01f) {
            before = Math.max(shown(), shield);
            hurtAt = now();
            Minecraft mc = Minecraft.getInstance();
            LocalPlayer player = mc == null ? null : mc.player;
            HudFile file = player == null ? null : HudFile.get();
            if (file != null) {
                String sound = cut(skin(file, player).sounds.getOrDefault("shield_damaged", ""));
                if (!sound.isEmpty()) {
                    HaloSound.play(sound, ears(player), 1.0f, true, player.getId());
                }
            }
        } else if (told && next > shield + 0.01f) {
            roseAt = now();
        }
        told = true;
        shield = next;
        most = Math.max(1.0f, max);
    }

    public static float shield() {
        return shield;
    }

    /** Seconds since it last lost anything. */
    public static float sinceHurt() {
        return now() - hurtAt;
    }

    /** What the bar still shows of what was just lost: it holds for a moment and then runs out. */
    private static float shown() {
        float since = now() - hurtAt;
        return since > 3.0f ? shield : Math.max(shield, before - Math.max(0.0f, since - 0.35f) * most * 1.2f);
    }

    // ------------------------------------------------------------------ whose crosshair it is

    /** Whether Halo's crosshair stands in for Minecraft's: with a gun, at a wheel, or with nothing in hand at all. */
    public static boolean ownsCrosshair() {
        Minecraft mc = Minecraft.getInstance();
        if (HudFile.get() == null || mc.player == null) {
            return false;
        }
        return HaloInputHandler.haloControlsActive(mc) || mc.player.getMainHandItem().isEmpty() && HaloSpartanMode.isOn(mc.player);
    }

    /** Whether the picture is seen through a scope, which leaves no room for anything of Minecraft's. */
    public static boolean scoped() {
        Minecraft mc = Minecraft.getInstance();
        if (HudFile.get() == null) {
            return false;
        }
        if (HaloInputHandler.pilotingScarab(mc) && dev.halo3mc.client.HaloVehicleCameraController.scarabScoped()) {
            return true;
        }
        return HaloClientState.scoped && mc.options.getCameraType().isFirstPerson();
    }

    // ------------------------------------------------------------------ every tick

    public static void tick() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        HudFile file = HudFile.get();
        if (player == null || mc.level == null || file == null) {
            CARRIED.clear();
            return;
        }
        if (mc.gui.screen() == null) {
            String wants = dev.halo3mc.client.forge.ForgeHand.prompt();
            wants = wants.isEmpty() ? invitation(file, mc, player) : wants;
            wants = HudKeys.fill(wants.isEmpty() ? HudMatch.prompt(file, mc, player) : wants);
            String hint = Hints.tick(mc, player);
            HudWords.prompt(wants.isEmpty() ? hint : wants);
        }
        Map<String, Integer> has = new HashMap<>();
        for (int i = 0; i < player.getInventory().getContainerSize(); i++) {
            ItemStack s = player.getInventory().getItem(i);
            if (s.getItem() instanceof HaloWeaponItem w && w.gun() != null) {
                has.merge(w.gun().path, s.getCount(), Integer::sum);
            } else if (s.getItem() instanceof HaloEquipmentItem e) {
                has.merge(HudGear.path(e.equipmentId()), s.getCount(), Integer::sum);
            }
        }
        for (String id : Grenades.ids()) {
            has.put(id, Grenades.count(player, id));
        }
        // What was in his pockets when he came does not count as found.
        if (!CARRIED.isEmpty() && mc.gui.screen() == null && now() - woke > 1.0f) {
            has.forEach((what, n) -> {
                int more = n - CARRIED.getOrDefault(what, 0);
                if (more <= 0) {
                    return;
                }
                if (SLOTS.containsKey(what)) {
                    BODY.moment("unit_impulse_state/" + PICKED.get(SLOTS.get(what)), now(), more);
                } else if (!CARRIED.containsKey(what)) {
                    HudWords.news(HudKeys.fill(file.says(what, "picked_up")));
                }
            });
        }
        CARRIED.clear();
        CARRIED.putAll(has);
        CARRIED.put("", 0);
        Weapon gun = Hands.INSTANCE.right.weapon();
        int loaded = Hands.INSTANCE.right.loaded() + Hands.INSTANCE.right.spare();
        if (gun != null && gun == counted && loaded > rounds && mc.gui.screen() == null) {
            int more = loaded - rounds;
            GUN.moment("weapon_impulse_state/ammo_pickup", now(), more);
            String word = file.word(gun.path, "pickup");
            int end = word.lastIndexOf('_');
            HudWords.news(file.words.getOrDefault((end < 0 ? word : word.substring(0, end)) + (more == 1 ? "_ammo_singular" : "_ammo_plural"), "")
                    .replace("\ue425", Integer.toString(more)));
        }
        counted = gun;
        rounds = loaded;
        sounds(file, player);
    }

    /** What he could do with the machine next to him, or with the one he hangs on to. */
    private static String invitation(HudFile file, Minecraft mc, LocalPlayer player) {
        if (player.getVehicle() instanceof HaloVehicleEntity ride) {
            HaloCrew.Rider me = ride.crew().of(player);
            HaloVehicleSeats.Seat seat = me == null || me.act != HaloCrew.Act.HOLD ? null : HaloVehicleSeats.seat(ride.vehicleId(), me.seat);
            if (ride.tearable() && me != null && me.ready()) {
                return file.saysOf(ride.vehicleId(), me.seat, "in_seat");
            }
            String both = seat == null ? "" : file.says("@" + seat.label(), "boarding_melee") + "\n" + file.says("@" + seat.label(), "boarding_grenade");
            return both.strip();
        }
        dev.halo3mc.arena.HaloProp pull = player.isPassenger() ? null : HaloInputHandler.nearestSwitch(mc);
        dev.halo3mc.arena.Stake stake = pull == null ? null : dev.halo3mc.arena.Stake.of(pull);
        if (stake != null) {
            return "\ue45e to change: " + stake.sort().title() + (stake.team() < 4 ? ", " + dev.halo3mc.client.match.MatchClient.name(stake.team()) : "") + (stake.sort().numbered() ? " " + (stake.number() + 1) : "")
                    + (stake.name().isEmpty() ? "" : ", " + stake.name());
        }
        if (pull != null && !pull.use().isEmpty()) {
            return "\ue45e " + switch (pull.use()) {
                case "ammo" -> "to resupply";
                case "guns" -> "to take a weapon";
                case "radio" -> "to use the radio";
                case "rest" -> "to rest until morning";
                case "beacon" -> "to switch off the beacon";
                case "begin" -> "to call them in now";
                case "core" -> "to pull it out";
                case "free" -> "to let them out";
                case "index" -> "to take the Index";
                case "recorder" -> "to play the recorder";
                default -> pull.use().startsWith(dev.halo3mc.combat.Skulls.USE) ? "to pick up the skull" : "to search it";
            };
        }
        if (pull != null && pull.device() != null) {
            return file.words.getOrDefault(pull.device().says(), "");
        }
        HaloVehicleEntity near = player.isPassenger() ? null : HaloInputHandler.nearestVehicle(mc);
        dev.halo3mc.entity.HaloMobEntity friend = near != null || dev.halo3mc.client.match.MatchClient.view() != null ? null : dev.halo3mc.combat.Trade.near(player);
        if (friend != null) {
            return file.says(friend.weaponPath(), "swap");
        }
        if (near == null || Machines.isHelm(near.vehicleId())) {
            return screens(player, near);
        }
        HaloCrew.Offer offer = near.crew().offer(player);
        return offer == null ? "" : file.saysSeat(near.vehicleId(), offer.label());
    }

    /** What can be done before the screens of a Scarab, or why nothing can. */
    private static String screens(LocalPlayer player, HaloVehicleEntity free) {
        if (free != null) {
            return "\ue45e " + (free.carrier() instanceof HaloScarab s && s.taken() ? "to drive the Scarab" : "to take the Scarab");
        }
        for (HaloVehicleEntity helm : player.isPassenger() ? List.<HaloVehicleEntity>of() : player.level().getEntitiesOfClass(HaloVehicleEntity.class, player.getBoundingBox().inflate(4.0),
                v -> Machines.isHelm(v.vehicleId()))) {
            if (helm.carrier() instanceof HaloScarab s && !s.taken() && s.crewed() > 0) {
                return s.crewed() == 1 ? "One of its crew is still aboard" : s.crewed() + " of its crew are still aboard";
            }
        }
        return "";
    }

    private static FxPlace ears(LocalPlayer player) {
        return out -> {
            Vec3 at = player.getEyePosition();
            out.at(at.x, at.y, at.z);
            return true;
        };
    }

    private static String cut(String path) {
        int dot = path.lastIndexOf('.');
        return dot < 0 ? path : path.substring(0, dot);
    }

    /** The shield's own noises: running low, gone, and coming back. */
    private static void sounds(HudFile file, LocalPlayer player) {
        boolean worn = told && player.isAlive() && HaloSpartanMode.isOn(player);
        boolean rising = worn && now() - roseAt < 0.4f && shield < most - 0.01f;
        float share = shield / most;
        loop(file, player, "shield_recharging", rising);
        loop(file, player, "shield_empty", worn && !rising && share <= 0.001f);
        loop(file, player, "shield_low", worn && !rising && share > 0.001f && share <= 0.25f);
    }

    private static void loop(HudFile file, LocalPlayer player, String when, boolean on) {
        HaloSound.Going going = LOOPS.get(when);
        if (on && going == null) {
            String path = cut(skin(file, player).sounds.getOrDefault(when, ""));
            if (!path.isEmpty()) {
                LOOPS.put(when, HaloSound.loop(path, ears(player), 1.0f, true, player.getId()));
            }
        } else if (!on && going != null) {
            going.stop();
            LOOPS.remove(when);
        }
    }

    // ------------------------------------------------------------------ every picture

    private static HudFile.Skin skin(HudFile file, LocalPlayer player) {
        HudFile.Skin elite = HaloSpartanMode.isElite(player) ? file.skins.get("dervish") : null;
        return elite != null ? elite : file.skins.get("default");
    }

    public static void clear() {
        for (Slot s : new Slot[] {SPARTAN, RIGHT, LEFT, SPARE, GEAR, SCORE}) {
            s.clear();
        }
        wearer = null;
        held = last = counted = null;
        CARRIED.clear();
        LOOPS.values().forEach(HaloSound.Going::stop);
        LOOPS.clear();
        HudSensor.clear();
        HudHits.clear();
        HudWords.clear();
    }

    /** After a change of resource packs. */
    public static void reload() {
        clear();
        HudFile.clear();
        HudFont.clear();
    }

    /** Draws it all over the finished picture. */
    public static void draw() {
        Minecraft mc = Minecraft.getInstance();
        LocalPlayer player = mc.player;
        HudFile file = HudFile.get();
        if (file == null || player == null || mc.level == null || mc.gui.hud.isHidden() || mc.gui.screen() instanceof dev.halo3mc.client.story.LiveCamera
                || dev.halo3mc.client.match.LobbyScreen.covers() || SkullNews.on(Skulls.Skull.BLIND)) {
            return;
        }
        float now = now();
        if (HudMatch.instead(CANVAS, file.skins.get("default"), mc, now) || player.isSpectator()) {
            // Whoever comes back finds his own things about him, and nothing hurts yet.
            woke = now;
            resetShield();
            HudHits.clear();
            return;
        }
        if (player != wearer) {
            clear();
            wearer = player;
            woke = now;
        }
        if (!player.isAlive()) {
            return;
        }
        HudFile.Skin skin = skin(file, player);
        boolean elite = skin == file.skins.get("dervish");
        boolean suit = HaloSpartanMode.isOn(player);
        var main = mc.gameRenderer.mainRenderTarget();
        CANVAS.begin(skin, main.width, main.height);
        ANCHOR.skin = skin;
        HaloVehicleEntity ride = player.getVehicle() instanceof HaloVehicleEntity v ? v : null;
        Hands hands = Hands.INSTANCE;
        Weapon gun = ride == null ? hands.right.weapon() : null;
        Weapon second = ride == null && hands.paired() ? hands.left.weapon() : null;
        if (gun != held) {
            if (held != null) {
                last = held;
            }
            held = gun;
        }

        body(player, ride, gun, second, elite, suit);
        SPARTAN.take(suit ? file.board(elite ? "objects/characters/elite/mp_elite/mp_elite"
                : "objects/characters/masterchief/mp_masterchief/mp_masterchief") : null, elite ? "elite" : "spartan", now);
        if (ride != null) {
            seat(file, ride, player, now);
        } else {
            RIGHT.take(gun == null ? null : file.board(gun.path), gun == null ? "" : gun.path + player.getInventory().getSelectedSlot(), now);
        }
        LEFT.take(second == null ? null : file.board(second.path), second == null ? "" : second.path, now);
        Weapon stowed = ride != null || second != null ? null : stowed(player, gun);
        SPARE.take(stowed == null ? null : file.board(stowed.path), stowed == null ? "" : stowed.path, now);
        SCORE.take(HudMatch.on() ? file.boards.get("ui/chud/scoreboard") : null, "score", now);
        String gear = ride != null || !suit ? "" : HudGear.carried(player);
        GEAR.take(gear.isEmpty() ? null : file.board(gear), gear, now);
        ANCHOR.locked = ride != null ? HELM_LOCK.now(player, ride) : gun == null ? null : hands.locked(player);
        if (gun != null) {
            gun(GUN, hands.right, "right_hand", RIGHT);
        } else {
            GUN.from(BODY).set("weapon_armed_state/right_hand");
        }
        GUN.set("weapon_misc_state/locked_on_" + (ANCHOR.locked != null ? "available" : "unavailable"));
        if (ANCHOR.locked != null && gun != null && gun.tracks.equals("plasma")) {
            GUN.set("weapon_crosshair_state/enemy", false).set("weapon_crosshair_state/enemy_headshot", false).set("weapon_crosshair_state/friendly", false)
                    .set("weapon_crosshair_state/normal", false).set("weapon_crosshair_state/plasma_track");
        }
        if (second != null) {
            gun(PAIR, hands.left, "left_hand", LEFT);
        }
        BACK.from(BODY).set("weapon_armed_state/backpack").value("weapon_ammo_loaded", 1.0f);

        float yaw = player.getViewYRot(mc.getDeltaTracker().getGameTimeDeltaPartialTick(false));
        float dt = Pictures.seconds();
        if (suit) {
            HudHits.draw(CANVAS, "ui/chud/bitmaps/chud_microtexture", 48.0f * main.height / HudFile.HIGH, yaw, dt);
        }
        HudMarks.draw(CANVAS, skin, mc.getDeltaTracker().getGameTimeDeltaPartialTick(false));
        for (String layer : LAYERS) {
            SPARTAN.draw(BODY, skin, layer, now);
            SPARE.draw(BACK, skin, layer, now);
            RIGHT.draw(GUN, skin, layer, now);
            LEFT.draw(PAIR, skin, layer, now);
            GEAR.draw(BODY, skin, layer, now);
            SCORE.draw(BODY, skin, layer, now);
            if (layer.equals("parent") && suit && !scoped()) {
                Vec3 at = player.getPosition(mc.getDeltaTracker().getGameTimeDeltaPartialTick(false));
                HudSensor.draw(CANVAS, skin, player, mc.level, at, yaw, now);
            }
        }
        HudWords.draw(CANVAS, skin, now, dt);
        HudFrontier.draw(CANVAS, skin, now, dt);
        if (suit && !scoped()) {
            HudGrapple.draw(CANVAS, skin, dt);
        }
        HudMatch.draw(CANVAS, skin, now);
        // A world comes out of the black it was loaded behind.
        int black = Math.round(dev.halo3mc.client.menu.Loading.black() * 255.0f);
        CANVAS.end(black > 0 ? black << 24 : Jolts.tint());
    }

    /** What the gun of the machine he sits in has locked on to. */
    private static final class HelmLock {
        private long at = Long.MIN_VALUE;
        private Entity locked;

        Entity now(LocalPlayer player, HaloVehicleEntity ride) {
            long now = player.level().getGameTime();
            if (now != at) {
                at = now;
                int seat = ride.seatIndexOf(player);
                Weapon w = Arms.get().weapon(Mounted.path(ride.vehicleId(), seat <= 0 ? 0 : 1));
                w = w == null && seat > 0 ? Arms.get().weapon(Mounted.path(ride.vehicleId(), 0)) : w;
                Vec3 eye = player.getEyePosition();
                locked = w == null ? null : dev.halo3mc.arms.Locks.on(player, w, eye, Aim.INSTANCE.at().subtract(eye).normalize());
            }
            return locked;
        }
    }

    private static HelmLock HELM_LOCK = new HelmLock();

    private static void seat(HudFile file, HaloVehicleEntity ride, LocalPlayer player, float now) {
        int at = ride.seatIndexOf(player);
        HaloVehicleSeats.Seat[] seats = HaloVehicleSeats.seats(ride.vehicleId());
        HudFile.Board board = Machines.isHelm(ride.vehicleId()) ? file.boards.get("ui/chud/v_wraith")
                : seats == null || at < 0 || at >= seats.length ? null : file.seat(seats[at].label());
        if (board == null) {
            String driven = Mounted.path(ride.vehicleId(), 0);
            String manned = Mounted.path(ride.vehicleId(), 1);
            boolean gunner = seats != null && at > 0 && at < seats.length && !seats[at].mount().isEmpty();
            board = at == 0 ? file.board(driven) : gunner ? file.board(manned.isEmpty() ? driven : manned) : null;
        }
        RIGHT.take(board != null ? board : file.boards.get("ui/chud/unarmed"), ride.vehicleId() + "@" + at, now);
    }

    /** What is on his back: the gun he last held, or the next one down his belt. */
    private static Weapon stowed(LocalPlayer player, Weapon gun) {
        Weapon first = null;
        for (int i = 0; i < 9; i++) {
            if (i != player.getInventory().getSelectedSlot() && player.getInventory().getItem(i).getItem() instanceof HaloWeaponItem w
                    && w.gun() != null) {
                if (w.gun() == last && last != gun) {
                    return last;
                }
                first = first == null ? w.gun() : first;
            }
        }
        return first;
    }

    private static void body(LocalPlayer player, HaloVehicleEntity ride, Weapon gun, Weapon second, boolean elite, boolean suit) {
        Minecraft mc = Minecraft.getInstance();
        BODY.clear();
        BODY.set("skin_state/" + (elite ? "elite" : "spartan"));
        if (!HudMatch.fill(BODY, skin(HudFile.get(), player))) {
            BODY.set("game_state/campaign_solo");
        }
        boolean scarabScope = ride != null && Machines.isHelm(ride.vehicleId()) && dev.halo3mc.client.HaloVehicleCameraController.scarabScoped();
        boolean near = (mc.options.getCameraType().isFirstPerson() && ride == null) || scarabScope;
        BODY.set("unit_misc_state/" + (near ? "first_person" : "third_person"));
        boolean zoomed = (scoped() && near);
        boolean scope = zoomed && !scarabScope && gun != null && gun.zooms > 0;
        BODY.set("unit_zoom_state/" + (!zoomed || !scope ? "unzoomed" : HaloClientState.zoomIndex >= 2 ? "zoom_lvl_2" : "zoom_lvl_1"));
        BODY.set("unit_misc_state/" + (zoomed && !scope ? "binoculars_enabled" : "binoculars_disabled"));
        BODY.set("hidden_state/zoomed", zoomed);
        BODY.set("hidden_state/grenades_unusable", ride != null);
        boolean armed = gun != null || ride != null || !ownsCrosshair();
        BODY.set("unit_armed_state/" + (second != null ? "dual_wielding" : armed ? "single_wielding" : "unarmed"));
        BODY.set("unit_misc_state/motion_sensor_enabled", suit && !SkullNews.on(Skulls.Skull.FOG)).set("hindsight_state/sensor_range_25m");
        BODY.set("unit_misc_state/shield_available", suit);
        BODY.value("shield_amount", Math.min(1.0f, shield / most) * 255.0f);
        BODY.value("shield_recent_damage", Math.min(1.0f, shown() / most) * 255.0f);
        var guard = player.getEffect(net.minecraft.world.effect.MobEffects.RESISTANCE);
        BODY.set("invincible", guard != null && guard.getAmplifier() >= 4);
        for (int i = 2; i <= 4; i++) { // a stronger shield lies over the full bar in bars of other colours
            BODY.set("unit_misc_state/overshield_" + i, Math.max(shield, shown()) > most * (i - 1) + 0.01f);
            BODY.value("shield_amount_" + i, Math.clamp(shield / most - i + 1, 0.0f, 1.0f) * 255.0f);
            BODY.value("shield_recent_damage_" + i, Math.clamp(shown() / most - i + 1, 0.0f, 1.0f) * 255.0f);
        }
        BODY.set("non_weapon_flash/shield_empty", told && shield <= 0.001f).set("non_weapon_flash/shield_low", told && shield <= most * 0.25f);

        // grenades
        String chosen = Hands.INSTANCE.grenade(player);
        ANCHOR.grenades.clear();
        ANCHOR.paired = second != null;
        boolean any = Guns.bottomless(player);
        for (String id : Grenades.ids()) {
            String slot = SLOTS.get(id);
            if (slot == null) {
                continue;
            }
            int n = Grenades.count(player, id);
            if (n > 0 || any || slot.equals("human") || slot.equals("plasma")) {
                ANCHOR.grenades.add(ANCHORS.get(slot));
            }
            BODY.value("grenade_count@" + ANCHORS.get(slot), n);
            BODY.set("non_weapon_flash/" + EMPTY.get(slot) + "_empty", n == 0 && !any && id.equals(chosen));
            BODY.set("unit_misc_state/" + slot + "_gren_selected", id.equals(chosen));
        }
        ANCHOR.alone = ANCHOR.grenades.isEmpty();

        // what he looks at
        int sight = Hands.INSTANCE.sight(player);
        BODY.value("autoaim", sight);
        BODY.set("weapon_crosshair_state/" + (sight > 0 ? Hands.INSTANCE.atHead() ? "enemy_headshot" : "enemy" : sight < 0 ? "friendly" : "normal"));
        if (zoomed) {
            BODY.value("camera_yaw", (player.getYRot() % 360.0f + 360.0f) % 360.0f / 360.0f);
            BODY.value("camera_pitch", (player.getXRot() + 90.0f) / 180.0f);
            double far = Aim.INSTANCE.far();
            BODY.set("misc_state/sniper_flava_available", far < Aim.FAR - 1.0);
            BODY.value("flava_tgt_distance", (float) far);
            BODY.value("flava_tgt_elevation", (float) (Aim.INSTANCE.at().y - player.getEyeY()));
        }
    }

    private static void gun(HudState out, Hands.Side side, String where, Slot slot) {
        Weapon w = side.weapon();
        out.from(BODY).set("weapon_armed_state/" + where);
        out.value("weapon_ammo_loaded", side.loaded()).value("weapon_ammo_reserve", side.spare());
        out.value("weapon_heat", side.heat() * 255.0f).value("weapon_battery", side.battery() * 100.0f);
        out.value("weapon_charge", side.charge());
        HudFile.Board board = slot.board == null ? null : slot.board.file;
        if (board != null && w.magazine() != null) {
            out.set("weapon_flash/ammo_loaded_low", side.loaded() <= board.ammoLow);
            out.set("weapon_flash/ammo_loaded_empty", side.loaded() == 0);
            out.set("weapon_flash/ammo_reserve_empty", side.spare() == 0);
        } else if (board != null) {
            out.set("weapon_flash/battery_low", side.battery() * 100.0f <= board.batteryLow);
            out.set("weapon_flash/battery_empty", side.battery() <= 0.0f);
        }
        out.set("weapon_flash/overheating", side.hot());
    }
}
