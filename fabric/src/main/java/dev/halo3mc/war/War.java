package dev.halo3mc.war;

import dev.halo3mc.HaloDifficulty;
import dev.halo3mc.dropship.Dropships;
import dev.halo3mc.dropship.HaloDropship;
import dev.halo3mc.dropship.Loads;
import dev.halo3mc.entity.HaloFactions.Team;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.scarab.HaloScarab;
import dev.halo3mc.scarab.Scarabs;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/**
 * A battle over a Scarab, staged the way Halo's own missions stage theirs: Phantoms set down the first troops and a
 * Pelican brings help; once the field is thinning out the Scarab comes down; from then on both sides send more
 * whenever theirs run low; it ends with the Scarab.
 */
public final class War {
    /** How far it has got. */
    public enum Stage { OPENING, SCARAB, FIGHT, MELTDOWN, WON, OVER }

    /** Halo's scripts send help when a side is down to this many. */
    private static final int LOW = 4;
    private static final double REACH = 150.0;
    /** Ticks: how long the first troops have the field at most, between two ships of one side, and until it is all over. */
    private static final int OPENING_MOST = 20 * 90, OPENING_LEAST = 20 * 25, BETWEEN = 20 * 22, AFTER = 20 * 30;

    /** One of the two sides. */
    private static final class Side {
        final Team team;
        final String ship;
        final List<HaloDropship> ships = new ArrayList<>();
        int next;
        int sent;

        Side(Team team, String ship, int first) {
            this.team = team;
            this.ship = ship;
            next = first;
        }
    }

    final ServerLevel level;
    private final RandomSource random;
    private Vec3 centre;
    private Stage stage = Stage.OPENING;
    private int clock;
    private HaloScarab scarab;
    private final Side covenant = new Side(Team.COVENANT, "phantom", 0);
    private final Side unsc = new Side(Team.UNSC, "pelican", 60);
    private int wheels = 20 * 20;
    private int empty;

    War(ServerLevel level, Vec3 centre) {
        this.level = level;
        this.centre = centre;
        random = level.getRandom();
    }

    /** One that is under way already, with its Scarab on the field. */
    War(ServerLevel level, HaloScarab scarab) {
        this(level, scarab.position());
        this.scarab = scarab;
        stage = Stage.FIGHT;
        covenant.next = unsc.next = 20 * 8;
    }

    public Stage stage() {
        return stage;
    }

    public HaloScarab scarab() {
        return scarab;
    }

    /** Whether somebody there is in the middle of it. */
    public boolean near(Vec3 at) {
        return at.subtract(centre).horizontalDistance() < REACH;
    }

    public Vec3 centre() {
        return centre;
    }

    private void go(Stage next) {
        stage = next;
        clock = 0;
    }

    // ------------------------------------------------------------------ who is there

    private List<ServerPlayer> players() {
        List<ServerPlayer> out = new ArrayList<>();
        for (ServerPlayer p : level.players()) {
            if (p.isAlive() && !p.isSpectator() && p.position().subtract(centre).horizontalDistance() < REACH) {
                out.add(p);
            }
        }
        return out;
    }

    /** How many of a side stand on the field; the Scarab's own crew stays where it is and does not count. */
    private int standing(Team team) {
        int n = 0;
        for (HaloMobEntity mob : level.getEntitiesOfClass(HaloMobEntity.class, new AABB(centre, centre).inflate(REACH, 80.0, REACH),
                m -> m.isAlive() && m.team() == team)) {
            n += scarab != null && scarab.aboard(mob) || mob.getVehicle() instanceof HaloDropship
                    || mob.getVehicle() instanceof HaloVehicleEntity v && v.hooked() ? 0 : 1;
        }
        return n;
    }

    /** How many a side may have at once: more for more players and for harder settings, and never too many to draw. */
    private int most(Team team, int players) {
        int hard = HaloDifficulty.current(level.getDifficulty()).ordinal();
        return team == Team.COVENANT ? Math.min(30, 12 + hard * 2 + players * 4) : Math.min(24, 10 + players * 2);
    }

    // ------------------------------------------------------------------ sending ships

    private String load(Side side, List<ServerPlayer> players) {
        boolean first = side.sent == 0;
        if (side.team == Team.UNSC) {
            return first ? "warthog" : side.sent % 3 == 2 ? "odst" : "marines";
        }
        if (stage == Stage.OPENING) {
            return first ? "troops" : side.sent == 1 ? "ghosts" : "lift";
        }
        String[] more = players.size() > 1 || HaloDifficulty.current(level.getDifficulty()).ordinal() >= HaloDifficulty.HEROIC.ordinal()
                ? new String[] {"troops", "ghosts", "brutes", "choppers", "troops", "hunters", "wraith"} : new String[] {"troops", "ghosts", "grunts", "troops", "brutes"};
        return more[side.sent % more.length];
    }

    private boolean send(Side side, String load, List<ServerPlayer> players) {
        ServerPlayer who = players.get(random.nextInt(players.size()));
        Vec3 near = who.position();
        Vec3 off = scarab == null ? near.subtract(centre) : near.subtract(scarab.position());
        double flat = off.horizontalDistance();
        off = flat < 1.0 ? new Vec3(1.0, 0.0, 0.0) : new Vec3(off.x / flat, 0.0, off.z / flat);
        // Help comes down behind those who need it, the others somewhere across from them.
        double way = (side.team == Team.UNSC ? 0.0 : Math.PI * 0.5 * (random.nextBoolean() ? 1.0 : -1.0)) + (random.nextDouble() - 0.5) * 1.4;
        double far = side.team == Team.UNSC ? 16.0 + random.nextDouble() * 10.0 : 34.0 + random.nextDouble() * 16.0;
        Vec3 want = near.add(off.yRot((float) way).scale(far));
        Vec3 zone = Dropships.zone(level, want, 0.0, 22.0);
        if (zone == null || scarab != null && scarab.position().subtract(zone).horizontalDistance() < 34.0 || taken(zone)) {
            return false;
        }
        HaloDropship ship = Dropships.send(level, side.ship, side.team, zone, random.nextFloat() * 360.0f, Loads.of(side.ship, load), 60);
        if (ship == null) {
            return false;
        }
        side.ships.add(ship);
        side.sent++;
        return true;
    }

    private boolean taken(Vec3 zone) {
        for (Side side : List.of(covenant, unsc)) {
            for (HaloDropship ship : side.ships) {
                if (ship.position().subtract(zone).horizontalDistance() < 30.0) {
                    return true;
                }
            }
        }
        return false;
    }

    private void reinforce(Side side, List<ServerPlayer> players, int least) {
        side.ships.removeIf(s -> s.isRemoved() || !s.fightsOn());
        if (--side.next > 0 || players.isEmpty()) {
            return;
        }
        int there = standing(side.team);
        boolean opening = stage == Stage.OPENING && side.sent < (side.team == Team.COVENANT ? 2 + players.size() / 2 : 1);
        if (!opening && (there > least || !side.ships.isEmpty()) || there >= most(side.team, players.size())) {
            side.next = 40;
            return;
        }
        side.next = send(side, load(side, players), players) ? opening ? 20 * 5 : BETWEEN : 30;
    }

    /** Somebody without anything to drive gets something to drive, as long as there is a Scarab to chase. */
    private void bringWheels(List<ServerPlayer> players) {
        if (--wheels > 0 || players.isEmpty() || !unsc.ships.isEmpty()) {
            return;
        }
        wheels = 20 * 15;
        int wanting = 0;
        for (ServerPlayer p : players) {
            wanting += p.getVehicle() == null ? 1 : 0;
        }
        int spare = 0;
        for (HaloVehicleEntity v : level.getEntitiesOfClass(HaloVehicleEntity.class, new AABB(centre, centre).inflate(REACH, 80.0, REACH),
                v -> v.isAlive() && v.crew().at(0) == null && !v.hooked())) {
            spare += switch (v.vehicleId()) {
                case "warthog", "scorpion", "mongoose", "gauss_hog", "hornet" -> 1;
                default -> 0;
            };
        }
        if (wanting > 0 && spare == 0 && send(unsc, new String[] {"scorpion", "warthog", "mongoose"}[brought++ % 3], players)) {
            wheels = 20 * 75;
        }
    }

    private int brought;

    // ------------------------------------------------------------------ every tick

    /** False once it is over. */
    boolean tick() {
        clock++;
        List<ServerPlayer> players = players();
        empty = players.isEmpty() ? empty + 1 : 0;
        if (empty > 20 * 60 * 3) {
            go(Stage.OVER); // everybody has gone home
        }
        switch (stage) {
            case OPENING -> {
                reinforce(covenant, players, 0);
                reinforce(unsc, players, 0);
                boolean thin = clock > OPENING_LEAST && covenant.ships.isEmpty() && standing(Team.COVENANT) <= LOW;
                if ((thin || clock > OPENING_MOST) && !players.isEmpty()) {
                    call(players);
                }
            }
            case SCARAB -> {
                if (scarab == null || scarab.isRemoved()) {
                    go(Stage.OVER);
                } else if (scarab.stage() != HaloScarab.Stage.ARRIVING) {
                    covenant.next = 20 * 10;
                    unsc.next = 20 * 4;
                    go(Stage.FIGHT);
                }
            }
            case FIGHT -> {
                if (scarab == null || scarab.isRemoved()) {
                    go(Stage.OVER);
                    break;
                }
                // The field goes where the Scarab goes.
                centre = scarab.position();
                reinforce(covenant, players, LOW);
                reinforce(unsc, players, LOW);
                bringWheels(players);
                if (scarab.taken()) {
                    go(Stage.WON);
                } else if (scarab.stage() == HaloScarab.Stage.DYING) {
                    go(Stage.MELTDOWN);
                }
            }
            case MELTDOWN -> {
                if (scarab.isRemoved() || scarab.wrecked()) {
                    go(Stage.WON);
                }
            }
            case WON -> {
                if (clock > AFTER) {
                    go(Stage.OVER);
                }
            }
            case OVER -> { }
        }
        return stage != Stage.OVER;
    }

    /** Has the Scarab come down where everybody can see it, and nobody is under it. */
    private void call(List<ServerPlayer> players) {
        ServerPlayer who = players.getFirst();
        double way = Math.toRadians(who.getYRot()) + (random.nextDouble() - 0.5) * 0.9;
        for (int i = 0; i < 12; i++) {
            double a = way + i * Math.PI / 6.0 * (i % 2 == 0 ? 1 : -1);
            Vec3 at = who.position().add(-Math.sin(a) * 66.0, 0.0, Math.cos(a) * 66.0);
            boolean clear = players.stream().allMatch(p -> p.position().subtract(at).horizontalDistance() > 34.0);
            if (clear && Scarabs.drop(level, at, (float) Mth.wrapDegrees(Math.toDegrees(a) + 180.0)).isEmpty()) {
                scarab = Scarabs.in(level).getLast();
                scarab.wars(true);
                go(Stage.SCARAB);
                return;
            }
        }
        clock = OPENING_MOST - 100; // no room now; perhaps in a moment
    }

    String describe() {
        return stage.name().toLowerCase(Locale.ROOT) + " at " + Mth.floor(centre.x) + " " + Mth.floor(centre.z) + ", Covenant " + standing(Team.COVENANT)
                + " (" + covenant.sent + " ships), UNSC " + standing(Team.UNSC) + " (" + unsc.sent + " ships)";
    }

    void call() {
        if (stage == Stage.OPENING) {
            clock = OPENING_MOST;
        }
    }
}
