package dev.halo3mc.arena;

import dev.halo3mc.Halo3Mod;
import dev.halo3mc.physics.HaloChiefMovement;
import dev.halo3mc.physics.hull.ConvexVolume;
import dev.halo3mc.physics.hull.HullLibrary;
import dev.halo3mc.physics.hull.HullPose;
import dev.halo3mc.physics.hull.HullSpec;
import dev.halo3mc.physics.hull.Hulls;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2IntOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.stream.IntStream;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.VoxelShape;
import org.joml.Quaternionf;
import org.joml.Vector3d;

/**
 * Where people can walk in one of Halo's maps or on a {@link Field}, and how they get from one place to another: a place to stand in every
 * column of blocks and floor, found by walking out from where Bungie sets people down, with the steps, drops, leaps
 * and lifts between them. Made away from the game's own thread, and again when the map has been changed.
 */
public final class Roads {
    public static final byte WALK = 0, DROP = 1, LEAP = 2, LIFT = 3;

    /** One step of a way. {@code how} is how one gets there from the step before. */
    public record Step(Vec3 at, byte how, int node) {
    }

    /** A thing that throws people somewhere. */
    private record Cannon(HullPose pose, HullSpec.Lift lift, ConvexVolume zone) {
    }

    private static final int[][] WAYS = {{1, 0}, {0, 1}, {-1, 0}, {0, -1}, {1, 1}, {-1, 1}, {-1, -1}, {1, -1}};
    /** Room somebody needs over his feet, and to each side. */
    private static final double TALL = 1.95, HALF = 0.3;
    private static final double STEP = 1.05;
    private static final double DEEP = 18.0;

    private static final ExecutorService WORK = Executors.newFixedThreadPool(2, r -> {
        Thread t = new Thread(r, "halo3mc roads");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY + 1);
        return t;
    });

    private static final java.util.concurrent.ForkJoinPool SEEKERS = new java.util.concurrent.ForkJoinPool(Math.max(2, Runtime.getRuntime().availableProcessors() / 6), pool -> {
        java.util.concurrent.ForkJoinWorkerThread t = java.util.concurrent.ForkJoinPool.defaultForkJoinWorkerThreadFactory.newThread(pool);
        t.setName("halo3mc seekers");
        t.setPriority(Thread.MIN_PRIORITY + 1);
        return t;
    }, null, false);

    /** Of a level that is played along only what lies so far around each player is known, and again once he has gone so far. */
    private static final double AROUND = 176.0, GONE = 72.0;

    private static final class Held {
        /** What they are the ways of. */
        Object ground;
        Roads now;
        List<Vec3> middles = List.of();
        CompletableFuture<Roads> next;
        int changes = -1;
        long asked;
    }

    private static final Map<ServerLevel, Held> ALL = new WeakHashMap<>();

    // ------------------------------------------------------------------ what there is

    /** One of the two there is. */
    private final MapGround map;
    private final Field field;
    private float[] x = new float[4096], y = new float[4096], z = new float[4096];
    private int count;
    /** The first node in a column of blocks, and the next one in the same. */
    private final Long2IntOpenHashMap first = new Long2IntOpenHashMap();
    private int[] next = new int[4096];
    private int[][] to = new int[4096][];
    private float[][] cost = new float[4096][];
    private byte[][] how = new byte[4096][];
    /** What makes a node worse than it is by itself: something in the way, or somebody got stuck there. */
    private volatile float[] worse = new float[0];
    private byte[] room;
    private final Map<Integer, List<Integer>> blocked = new HashMap<>();
    private final Map<Integer, Vec3> stood = new HashMap<>();

    // While it is being made.
    private Long2ObjectOpenHashMap<BlockState> changed;
    private Map<Long, java.util.Optional<MapGround.Column>> columns = new java.util.concurrent.ConcurrentHashMap<>();
    /** Where the players are of whom not everything is needed; null for all of the map. */
    private final List<Vec3> middles;
    private final List<AABB> falls;
    private final double leap;
    private final double fall;
    private final double run;

    /** A solid piece of something that stands in the map: a crate, a ramp, a whole Elephant. */
    private record Solid(ConvexVolume volume, HullPose pose, AABB box) {
    }

    /** Those by the columns of four by four blocks they reach into. */
    private final Long2ObjectOpenHashMap<List<Solid>> solids = new Long2ObjectOpenHashMap<>();

    private Roads(MapGround map, Field field, List<AABB> falls, Long2ObjectOpenHashMap<BlockState> changed, List<Vec3> middles) {
        this.map = map;
        this.field = field;
        this.middles = middles;
        this.falls = falls;
        this.changed = changed;
        first.defaultReturnValue(-1);
        HaloChiefMovement.Pace p = HaloChiefMovement.pace();
        leap = p.jump();
        fall = p.gravity();
        run = p.forward();
    }

    /** The roads of a map, or null while they are being made or where there are none. */
    public static Roads of(ServerLevel level) {
        MapGround map = Terrain.mapOf(level);
        Field field = map == null ? Field.of(level) : null;
        if (map == null && (field == null || field.chart != null)) {
            return null;
        }
        Object ground = map == null ? field : map;
        Held held = ALL.compute(level, (l, h) -> h == null || h.ground != ground ? new Held() : h);
        held.ground = ground;
        String name = map == null ? field.map : map.name;
        if (held.next != null && held.next.isDone()) {
            try {
                held.now = held.next.join();
            } catch (RuntimeException e) {
                Halo3Mod.LOGGER.error("Could not find the ways of {}", name, e);
            }
            held.next = null;
        }
        it.unimi.dsi.fastutil.longs.LongSet touched = map == null ? field.touched : level.getDataStorage().computeIfAbsent(MapChanges.TYPE).touched;
        int version = map == null ? field.version : Terrain.at(level).changes();
        boolean along = Arenas.LEVELS.containsKey(name);
        if (along && level.players().isEmpty()) {
            return held.now;
        }
        boolean moved = along && level.players().stream().anyMatch(p -> held.middles.stream().noneMatch(m -> m.subtract(p.position()).horizontalDistance() < GONE));
        if (held.next == null && (held.changes != version || moved) && (held.now == null || moved && level.getGameTime() - held.asked > 200 || level.getGameTime() - held.asked > (along ? 1200 : 200))) {
            held.changes = version;
            List<Vec3> middles = along ? level.players().stream().map(net.minecraft.world.entity.Entity::position).toList() : null;
            held.middles = middles;
            held.asked = level.getGameTime();
            MapThings things = map == null ? field.things : MapThings.get(name);
            if (things == null) {
                return held.now;
            }
            Long2ObjectOpenHashMap<BlockState> changed = new Long2ObjectOpenHashMap<>();
            BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
            for (long l : touched) {
                at.set(l);
                if (level.isLoaded(at)) {
                    changed.put(l, level.getBlockState(at));
                }
            }
            held.next = CompletableFuture.supplyAsync(() -> {
                long start = System.nanoTime();
                Roads roads = new Roads(map, field, things.falls, changed, middles);
                roads.make(things);
                Halo3Mod.LOGGER.info("Ways of {}: {} places in {} ms", name, roads.count, (System.nanoTime() - start) / 1000000);
                return roads;
            }, WORK);
        }
        return held.now;
    }

    /** The ways of a field on which nothing stands yet, found from everywhere on it. */
    static Roads bare(Field field, MapThings from) {
        Roads roads = new Roads(null, field, List.of(), new Long2ObjectOpenHashMap<>(), null);
        roads.make(from);
        return roads;
    }

    /** Work on the ground that nobody has to wait for. */
    static <T> CompletableFuture<T> work(java.util.function.Supplier<T> what) {
        return CompletableFuture.supplyAsync(what, WORK);
    }

    /** Waits until they are there; for tests. */
    public static Roads now(ServerLevel level) {
        Roads r = of(level);
        Held held = ALL.get(level);
        if (r == null && held != null && held.next != null) {
            held.next.join();
            return of(level);
        }
        return r;
    }

    // ------------------------------------------------------------------ lines

    private BlockState block(int bx, int by, int bz) {
        if (!changed.isEmpty()) {
            BlockState s = changed.get(BlockPos.asLong(bx, by, bz));
            if (s != null) {
                return s;
            }
        }
        if (field != null) {
            return field.block(bx, by, bz);
        }
        BlockState s = columns.computeIfAbsent(column(bx >> 4, bz >> 4), k -> java.util.Optional.ofNullable(map.blocks(bx >> 4, bz >> 4)))
                .map(c -> c.block(bx, by, bz)).orElse(null);
        return s == null ? Blocks.AIR.defaultBlockState() : s;
    }

    private void solid(MapThings.Thing t) {
        boolean ship = t.name().equals("behemoth");
        if (!ship && (!t.kind().equals("crates") && !t.kind().equals("scenery") || !MapStock.stands(t) || t.called() != null && t.called().waits())) {
            return;
        }
        HullSpec spec = HullLibrary.get(ship ? "elephant" : "map:" + t.what());
        if (spec == null || !near(t.at().x, t.at().z)) {
            return;
        }
        Quaternionf turn = t.turn();
        HullPose pose = new HullPose().set(t.at().x, t.at().y, t.at().z, turn.x, turn.y, turn.z, turn.w);
        for (HullSpec.Part part : spec.standing(false)) {
            if (part.zone() != HullSpec.Zone.SOLID) {
                continue;
            }
            ConvexVolume v = part.volume();
            AABB box = null;
            for (int i = 0; i < 8; i++) {
                Vector3d c = pose.toWorld(new Vector3d((i & 1) == 0 ? v.minX : v.maxX, (i & 2) == 0 ? v.minY : v.maxY, (i & 4) == 0 ? v.minZ : v.maxZ));
                AABB one = new AABB(c.x, c.y, c.z, c.x, c.y, c.z);
                box = box == null ? one : box.minmax(one);
            }
            Solid s = new Solid(v, pose, box);
            for (int cx = Math.floorDiv((int) Math.floor(box.minX), 4); cx <= Math.floorDiv((int) Math.floor(box.maxX), 4); cx++) {
                for (int cz = Math.floorDiv((int) Math.floor(box.minZ), 4); cz <= Math.floorDiv((int) Math.floor(box.maxZ), 4); cz++) {
                    solids.computeIfAbsent(column(cx, cz), k -> new ArrayList<>()).add(s);
                }
            }
        }
    }

    /** The first of those a line meets, if it is nearer than what it has met already. */
    private double solid(double ax, double ay, double az, double dx, double dy, double dz, double best, double[] normal) {
        if (solids.isEmpty()) {
            return best;
        }
        double lx = Math.min(ax, ax + dx), hx = Math.max(ax, ax + dx), ly = Math.min(ay, ay + dy), hy = Math.max(ay, ay + dy), lz = Math.min(az, az + dz), hz = Math.max(az, az + dz);
        float[] face = new float[3];
        for (int cx = Math.floorDiv((int) Math.floor(lx), 4); cx <= Math.floorDiv((int) Math.floor(hx), 4); cx++) {
            for (int cz = Math.floorDiv((int) Math.floor(lz), 4); cz <= Math.floorDiv((int) Math.floor(hz), 4); cz++) {
                List<Solid> here = solids.get(column(cx, cz));
                if (here == null) {
                    continue;
                }
                for (Solid s : here) {
                    if (!s.box.intersects(lx, ly, lz, hx, hy, hz)) {
                        continue;
                    }
                    Vector3d from = s.pose.toLocal(new Vector3d(ax, ay, az)), along = s.pose.toLocal(new Vector3d(ax + dx, ay + dy, az + dz)).sub(from);
                    double t = s.volume.clip(from.x, from.y, from.z, along.x, along.y, along.z, face);
                    if (t >= 0.0 && t < best) {
                        best = t;
                        normal[0] = s.pose.turn.transform(new org.joml.Vector3f(face)).y;
                    }
                }
            }
        }
        return best;
    }

    /** The first thing a line meets: how far along, and how steep; the line is met from in front only. */
    private double meet(double ax, double ay, double az, double bx, double by, double bz, double[] normal) {
        double dx = bx - ax, dy = by - ay, dz = bz - az;
        double best = 2.0;
        double[] share = new double[1];
        MapGround.Sieve there = changed.isEmpty() ? null : (t, s) -> !changed.containsKey(BlockPos.asLong((int) Math.floor(ax + dx * s),
                (int) Math.floor(ay + dy * s), (int) Math.floor(az + dz * s)));
        int t = map != null && map.triangles > 0 ? map.meet(ax, ay, az, dx, dy, dz, false, there, share) : -1;
        if (t >= 0) {
            best = share[0];
            normal[0] = Math.abs(map.normals[t * 3 + 1]);
        }
        best = solid(ax, ay, az, dx, dy, dz, best, normal);
        Vec3 from = new Vec3(ax, ay, az), end = new Vec3(bx, by, bz);
        double[] found = {best};
        BlockGetter.traverseBlocks(from, best < 1.0 ? new Vec3(ax + dx * best, ay + dy * best, az + dz * best) : end, this, (roads, pos) -> {
            BlockState state = block(pos.getX(), pos.getY(), pos.getZ());
            if (state.isAir()) {
                return null;
            }
            if (state.getBlock() instanceof HaloBlock b) {
                Terrain.Meeting m = Terrain.meet(b, HaloBlock.form(state), pos, from, end);
                if (m == null || m.share() >= found[0]) {
                    return null;
                }
                found[0] = m.share();
                normal[0] = m.normal().y;
                return this;
            }
            VoxelShape shape = state.getCollisionShape(EmptyBlockGetter.INSTANCE, pos);
            var hit = shape.isEmpty() ? null : shape.clip(from, end, pos);
            if (hit == null) {
                return null;
            }
            double s = hit.getLocation().distanceTo(from) / Math.max(1.0e-6, from.distanceTo(end));
            if (s >= found[0]) {
                return null;
            }
            found[0] = s;
            normal[0] = hit.getDirection().getStepY() == 0 ? 0.0 : 1.0;
            return this;
        }, roads -> null);
        return found[0];
    }

    private boolean clear(double ax, double ay, double az, double bx, double by, double bz) {
        return meet(ax, ay, az, bx, by, bz, new double[1]) > 1.0;
    }

    /** The floor under a point, or NaN when there is none that one could stand on. */
    private double floor(double px, double high, double low, double pz) {
        double[] n = new double[1];
        double s = meet(px, high, pz, px, low, pz, n);
        return s > 1.0 || n[0] < 0.6 ? Double.NaN : high + (low - high) * s;
    }

    private boolean roomy(double px, double floor, double pz) {
        if (!clear(px, floor + 0.1, pz, px, floor + TALL, pz)) {
            return false;
        }
        // Not half inside a wall: across the body, both ways, from its middle outwards.
        for (double h : new double[] {0.6, 1.6}) {
            for (int i = 0; i < 4; i++) {
                if (!clear(px, floor + h, pz, px + WAYS[i][0] * 0.28, floor + h, pz + WAYS[i][1] * 0.28)) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Whether a body fits all the way between two columns with its feet at a height. */
    private boolean passes(double ax, double az, double bx, double bz, double feet) {
        double dx = bx - ax, dz = bz - az, l = Math.hypot(dx, dz);
        double sx = -dz / l * HALF, sz = dx / l * HALF;
        for (double h : new double[] {0.45, 1.1, 1.8}) {
            if (!clear(ax + sx, feet + h, az + sz, bx + sx, feet + h, bz + sz) || !clear(ax - sx, feet + h, az - sz, bx - sx, feet + h, bz - sz)) {
                return false;
            }
        }
        return true;
    }

    private boolean lost(double px, double py, double pz) {
        if (field != null && !field.good(block((int) Math.floor(px), (int) Math.floor(py - 0.1), (int) Math.floor(pz)),
                block((int) Math.floor(px), (int) Math.floor(py + 0.1), (int) Math.floor(pz)), block((int) Math.floor(px), (int) Math.floor(py + 1.1), (int) Math.floor(pz)), px, py, pz)) {
            return true;
        }
        for (AABB pit : falls) {
            if (pit.contains(px, py, pz)) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ finding them

    /** Somewhere one can get to from a node. */
    private record Reach(float x, float y, float z, byte how, float cost) {
    }

    private int add(double px, double py, double pz) {
        int bx = (int) Math.floor(px), bz = (int) Math.floor(pz);
        long column = column(bx, bz);
        int f = first.get(column);
        for (int i = f; i >= 0; i = next[i]) {
            if (Math.abs(y[i] - py) < 0.5) {
                return i;
            }
        }
        if (count == x.length) {
            int more = count * 2;
            x = Arrays.copyOf(x, more);
            y = Arrays.copyOf(y, more);
            z = Arrays.copyOf(z, more);
            next = Arrays.copyOf(next, more);
            to = Arrays.copyOf(to, more);
            cost = Arrays.copyOf(cost, more);
            how = Arrays.copyOf(how, more);
        }
        x[count] = (float) px;
        y[count] = (float) py;
        z[count] = (float) pz;
        next[count] = f;
        first.put(column, count);
        return count++;
    }

    private static long column(int bx, int bz) {
        return (long) bx << 32 | bz & 0xFFFFFFFFL;
    }

    private boolean near(double px, double pz) {
        if (field != null) {
            return field.holds(px, pz);
        }
        if (middles == null) {
            return true;
        }
        for (Vec3 m : middles) {
            if (Math.abs(m.x - px) < AROUND && Math.abs(m.z - pz) < AROUND) {
                return true;
            }
        }
        return false;
    }

    private void make(MapThings things) {
        things.things.forEach(this::solid);
        things.footholds.forEach(this::seed);
        for (MapThings.Thing t : things.things) {
            boolean stands = t.name().equals("respawn_point") || t.kind().equals("weapons") || t.name().endsWith("_flag_spawn_point")
                    || t.name().endsWith("_ball_spawn_point");
            if (stands) {
                seed(t.at());
            }
        }
        int done = 0;
        while (done < count && count < 400000) {
            int from = done, until = count;
            // By a few of its own: with all the processor has, whoever draws would come to a crawl for a second and more.
            List<List<Reach>> found = SEEKERS.submit(() -> IntStream.range(from, until).parallel().mapToObj(this::around).toList()).join();
            for (int i = from; i < until; i++) {
                List<Reach> all = found.get(i - from);
                int[] ends = new int[all.size()];
                float[] costs = new float[all.size()];
                byte[] kinds = new byte[all.size()];
                int n = 0;
                for (Reach r : all) {
                    int end = near(r.x, r.z) ? add(r.x, r.y, r.z) : i;
                    if (end != i) {
                        ends[n] = end;
                        costs[n] = r.cost;
                        kinds[n++] = r.how;
                    }
                }
                to[i] = Arrays.copyOf(ends, n);
                cost[i] = Arrays.copyOf(costs, n);
                how[i] = Arrays.copyOf(kinds, n);
            }
            done = until;
        }
        for (int i = done; i < count; i++) {
            to[i] = new int[0];
            cost[i] = new float[0];
            how[i] = new byte[0];
        }
        lifts(things);
        reaches(things);
        worse = new float[count];
        widths();
        changed = new Long2ObjectOpenHashMap<>(0);
        columns = Map.of();
    }

    /** Where somebody gets on foot who comes back at one of the map's places for that; null when it has none. */
    private boolean[] walked;

    private void reaches(MapThings things) {
        int[] todo = new int[count];
        int many = 0;
        boolean[] been = new boolean[count];
        for (MapThings.Thing t : things.things) {
            int n = t.name().equals("respawn_point") ? near(t.at(), 2.5) : -1;
            if (n >= 0 && !been[n]) {
                been[n] = true;
                todo[many++] = n;
            }
        }
        for (int i = 0; i < many; i++) {
            for (int o : to[todo[i]]) {
                if (!been[o]) {
                    been[o] = true;
                    todo[many++] = o;
                }
            }
        }
        walked = many == 0 ? null : been;
    }

    /** The nearest node to a place that anybody gets to at all, or -1. */
    public int reached(Vec3 p, double within) {
        return walked == null ? near(p, within) : near(p, within, true);
    }

    /** How many blocks there are to the next wall or edge, for whoever comes with a machine. */
    private void widths() {
        room = new byte[count];
        java.util.Arrays.fill(room, (byte) 100);
        it.unimi.dsi.fastutil.ints.IntArrayFIFOQueue todo = new it.unimi.dsi.fastutil.ints.IntArrayFIFOQueue();
        for (int i = 0; i < count; i++) {
            int open = 0;
            for (int k = 0; k < to[i].length; k++) {
                open += how[i][k] == WALK && Math.abs(y[to[i][k]] - y[i]) < 0.95f ? 1 : 0;
            }
            if (open < 8) {
                room[i] = 0;
                todo.enqueue(i);
            }
        }
        while (!todo.isEmpty()) {
            int i = todo.dequeueInt();
            for (int k = 0; k < to[i].length; k++) {
                int o = to[i][k];
                if (how[i][k] == WALK && room[o] > room[i] + 1) {
                    room[o] = (byte) (room[i] + 1);
                    todo.enqueue(o);
                }
            }
        }
    }

    private void seed(Vec3 at) {
        double px = Math.floor(at.x) + 0.5, pz = Math.floor(at.z) + 0.5;
        double f = near(px, pz) ? floor(px, at.y + 1.2, at.y - 2.0, pz) : Double.NaN;
        if (!Double.isNaN(f) && roomy(px, f, pz) && (field == null || !lost(px, f, pz))) {
            add(px, f, pz);
        }
    }

    /** Everywhere one can get to from a node in one go. */
    private List<Reach> around(int i) {
        List<Reach> out = new ArrayList<>(8);
        double ax = x[i], ay = y[i], az = z[i];
        double high = Math.min(3.0, leap * leap / (2.0 * fall)) - 0.35;
        for (int w = 0; w < 8; w++) {
            double bx = ax + WAYS[w][0], bz = az + WAYS[w][1];
            double far = w < 4 ? 1.0 : 1.4142;
            boolean open = clear(ax, ay + 1.3, az, bx, ay + 1.3, bz);
            double by = open ? floor(bx, ay + 1.3, ay - DEEP, bz) : Double.NaN;
            boolean gap = open && Double.isNaN(by);
            if (!Double.isNaN(by)) {
                double rise = by - ay;
                boolean walks = rise <= STEP && rise >= -1.3;
                if (!walks && Math.abs(rise) <= 1.7 && rise <= 1.3) {
                    double middle = floor((ax + bx) * 0.5, ay + 1.3, ay - 2.0, (az + bz) * 0.5);
                    walks = Math.abs(middle - (ay + by) * 0.5) < 0.3;
                }
                if (walks || rise < 0.0) {
                    if (passes(ax, az, bx, bz, Math.max(ay, by)) && roomy(bx, by, bz) && !lost(bx, by, bz)) {
                        out.add(new Reach((float) bx, (float) by, (float) bz, walks ? WALK : DROP,
                                (float) (walks ? far + Math.abs(rise) * 0.4 : far + 0.5 - rise * 0.5)));
                    }
                    gap = !walks;
                } else {
                    gap = false;
                }
            }
            if (w < 4 && !open || !Double.isNaN(by) && by - ay > STEP) {
                up(out, ax, ay, az, bx, bz, high);
            }
            if (gap) {
                over(out, ax, ay, az, w, high);
            }
        }
        return out;
    }

    /** Up onto a ledge right in front. */
    private void up(List<Reach> out, double ax, double ay, double az, double bx, double bz, double high) {
        double by = floor(bx, ay + high, ay + STEP, bz);
        if (Double.isNaN(by) || !clear(ax, ay + 1.0, az, ax, by + TALL + 0.2, az) || !passes(ax, az, bx, bz, by) || !roomy(bx, by, bz) || lost(bx, by, bz)) {
            return;
        }
        out.add(new Reach((float) bx, (float) by, (float) bz, LEAP, (float) (4.0 + (by - ay) * 1.5)));
    }

    /** Over a hole, onto whatever comes next in that direction. */
    private void over(List<Reach> out, double ax, double ay, double az, int w, double high) {
        double unit = w < 4 ? 1.0 : 1.4142;
        for (int n = 2; n * unit <= 7.2; n++) {
            double bx = ax + WAYS[w][0] * n, bz = az + WAYS[w][1] * n;
            double by = floor(bx, ay + high * 0.8, ay - 4.0, bz);
            if (Double.isNaN(by) || !roomy(bx, by, bz) || lost(bx, by, bz)) {
                continue;
            }
            double far = n * unit;
            double[] v = throwTo(far, by - ay);
            if (v == null) {
                return;
            }
            double lx = ax, ly = ay, lz = az;
            double time = far / v[0];
            for (int k = 1; k <= 8; k++) {
                double t = time * k / 8;
                double px = ax + (bx - ax) * k / 8, pz = az + (bz - az) * k / 8, py = ay + v[1] * t - fall * t * t * 0.5;
                if (!clear(lx, ly + 0.35, lz, px, py + 0.35, pz) || !clear(lx, ly + 1.85, lz, px, py + 1.85, pz)) {
                    return;
                }
                lx = px;
                ly = py;
                lz = pz;
            }
            out.add(new Reach((float) bx, (float) by, (float) bz, LEAP, (float) (far + 5.0)));
            return;
        }
    }

    /** How fast one has to go along and up to land that far off and that much higher; null when nobody can. */
    private double[] throwTo(double far, double rise) {
        return throwTo(far, rise, run, leap, fall);
    }

    public static double[] throwTo(double far, double rise, double run, double leap, double fall) {
        double under = leap * leap - 2.0 * fall * (rise + 0.1);
        if (under < 0.0) {
            return null;
        }
        double time = (leap + Math.sqrt(under)) / fall;
        double along = far / time;
        return along > run ? null : new double[] {along, leap};
    }

    private void lifts(MapThings things) {
        for (MapThings.Thing t : things.things) {
            if (t.kind().equals("weapons") || t.kind().equals("vehicles") || t.kind().equals("areas")) {
                continue;
            }
            HullSpec spec = HullLibrary.get("map:" + t.what());
            if (spec == null || spec.lifts().isEmpty()) {
                continue;
            }
            HullPose pose = new HullPose();
            pose.x = t.at().x;
            pose.y = t.at().y;
            pose.z = t.at().z;
            pose.turn.set(t.turn());
            for (HullSpec.Part part : spec.lifts()) {
                if (!part.lift().ignoresPeople()) {
                    ride(new Cannon(pose, part.lift(), part.volume()));
                }
            }
        }
    }

    /** From every node in the pull of a lift to where it lets go. */
    private void ride(Cannon c) {
        Vector3d p = new Vector3d();
        for (int i = 0; i < count; i++) {
            c.pose.toLocal(p.set(x[i], y[i] + 0.9, z[i]));
            boolean in = c.zone.contains(p.x, p.y, p.z);
            if (!in) {
                continue;
            }
            Vec3 at = new Vec3(x[i], y[i] + 0.02, z[i]);
            Vec3 v = Vec3.ZERO;
            int end = -1;
            int ticks = 0;
            for (; ticks < 300; ticks++) {
                c.pose.toLocal(p.set(at.x, at.y + 0.9, at.z));
                if (c.zone.contains(p.x, p.y, p.z)) {
                    v = Hulls.lifted(c.pose, c.lift, v, fall, p);
                }
                double[] n = new double[1];
                double s = meet(at.x, at.y + 0.1, at.z, at.x + v.x, at.y + 0.1 + v.y, at.z + v.z, n);
                if (s <= 1.0) {
                    if (n[0] < 0.5 || v.y > 0.0) {
                        // Against a wall or a ceiling: down from there.
                        Vec3 stop = at.add(v.scale(Math.max(0.0, s - 0.1)));
                        double f = floor(stop.x, stop.y + 0.3, stop.y - DEEP * 2, stop.z);
                        end = Double.isNaN(f) ? -1 : near(new Vec3(stop.x, f, stop.z), 2.5);
                    } else {
                        end = near(at.add(v.scale(s)), 2.5);
                    }
                    break;
                }
                at = at.add(v);
                v = v.add(0.0, -fall, 0.0);
                if (lost(at.x, at.y, at.z) || at.y < (map == null ? field.low : map.lowY) - 20) {
                    break;
                }
            }
            if (end >= 0 && end != i && flat(i, end) + Math.abs(y[i] - y[end]) > 5.0) {
                int n = to[i].length;
                to[i] = Arrays.copyOf(to[i], n + 1);
                cost[i] = Arrays.copyOf(cost[i], n + 1);
                how[i] = Arrays.copyOf(how[i], n + 1);
                to[i][n] = end;
                cost[i][n] = (float) (ticks * run * 0.8 + 2.0);
                how[i][n] = LIFT;
            }
        }
    }

    // ------------------------------------------------------------------ asking

    public int size() {
        return count;
    }

    public Vec3 at(int node) {
        return new Vec3(x[node], y[node], z[node]);
    }

    /** Blocks from a node to the next wall or edge. */
    int room(int node) {
        return room[node];
    }

    /**
     * How far it is on foot from a node to all others, endless where nobody gets.
     *
     * @param back to it from all others instead
     */
    float[] far(int node, boolean back) {
        int[][] ways = to;
        float[][] costs = cost;
        if (back) {
            int[] many = new int[count];
            for (int i = 0; i < count; i++) {
                for (int o : to[i]) {
                    many[o]++;
                }
            }
            ways = new int[count][];
            costs = new float[count][];
            for (int i = 0; i < count; i++) {
                ways[i] = new int[many[i]];
                costs[i] = new float[many[i]];
            }
            for (int i = 0; i < count; i++) {
                for (int k = 0; k < to[i].length; k++) {
                    int o = to[i][k], n = --many[o];
                    ways[o][n] = i;
                    costs[o][n] = cost[i][k];
                }
            }
        }
        float[] out = new float[count];
        Arrays.fill(out, Float.POSITIVE_INFINITY);
        Mind m = MIND.get();
        m.fit(count);
        out[node] = m.f[node] = 0.0f;
        m.push(node);
        while (!m.heap.isEmpty()) {
            int n = m.pop();
            for (int k = 0; k < ways[n].length; k++) {
                int o = ways[n][k];
                float g = out[n] + costs[n][k];
                if (g >= out[o]) {
                    continue;
                }
                boolean known = out[o] != Float.POSITIVE_INFINITY;
                out[o] = m.f[o] = g;
                if (known && m.slot[o] >= 0) {
                    m.up(m.slot[o]);
                } else {
                    m.push(o);
                }
            }
        }
        return out;
    }

    private double flat(int a, int b) {
        return Math.hypot(x[a] - x[b], z[a] - z[b]);
    }

    /** The node of a column nearest to a height, or -1. */
    public int in(int bx, int bz, double height, double within) {
        int best = -1;
        for (int i = first.get(column(bx, bz)); i >= 0; i = next[i]) {
            double d = Math.abs(y[i] - height);
            if (d <= within) {
                within = d;
                best = i;
            }
        }
        return best;
    }

    /** The node of a column nearest to a height, no more than {@code up} above and {@code down} below it, or -1. */
    public int in(int bx, int bz, double height, double up, double down) {
        int best = -1;
        double most = Double.MAX_VALUE;
        for (int i = first.get(column(bx, bz)); i >= 0; i = next[i]) {
            double d = y[i] - height;
            if (d <= up && d >= -down && Math.abs(d) < most) {
                most = Math.abs(d);
                best = i;
            }
        }
        return best;
    }

    /** Whether whoever steps there falls into nothing: no place to stand a little below, and no block either. */
    public boolean deep(ServerLevel level, double px, double feet, double pz) {
        int bx = (int) Math.floor(px), bz = (int) Math.floor(pz);
        if (in(bx, bz, feet - 1.5, 3.0) >= 0) {
            return false;
        }
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        for (int i = 1; i >= -5; i--) {
            p.set(bx, (int) Math.floor(feet) + i, bz);
            if (!level.getBlockState(p).getCollisionShape(level, p).isEmpty()) {
                return false;
            }
        }
        return true;
    }

    /** The node nearest to a place, or -1 when there is none within reach. */
    public int near(Vec3 p, double within) {
        return near(p, within, false);
    }

    private int near(Vec3 p, double within, boolean gets) {
        int bx = (int) Math.floor(p.x), bz = (int) Math.floor(p.z);
        int best = -1;
        double most = within * within + 1.0e-6;
        int r = (int) Math.ceil(within);
        for (int ring = 0; ring <= r; ring++) {
            if (best >= 0 && (ring - 1) * (ring - 1) > most) {
                break;
            }
            for (int dx = -ring; dx <= ring; dx++) {
                for (int dz = -ring; dz <= ring; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != ring) {
                        continue;
                    }
                    for (int i = first.get(column(bx + dx, bz + dz)); i >= 0; i = next[i]) {
                        double ox = x[i] - p.x, oy = (y[i] - p.y) * 1.5, oz = z[i] - p.z;
                        double d = ox * ox + oy * oy + oz * oz;
                        if (d < most && (!gets || walked[i])) {
                            most = d;
                            best = i;
                        }
                    }
                }
            }
        }
        return best;
    }

    /** Whether somebody can go straight from one place to another on foot. */
    public boolean straight(Vec3 a, Vec3 b) {
        return straight(a, b, 0.3);
    }

    /** The same for something wider. */
    public boolean straight(Vec3 a, Vec3 b, double half) {
        double dx = b.x - a.x, dz = b.z - a.z, far = Math.hypot(dx, dz);
        int steps = (int) Math.ceil(far / 0.5);
        double h = a.y;
        float[] bad = worse;
        for (int side = -1; side <= 1; side += 2) {
            double sx = far < 0.01 ? 0 : -dz / far * half * side, sz = far < 0.01 ? 0 : dx / far * half * side;
            h = a.y;
            for (int k = 1; k <= steps; k++) {
                double px = a.x + dx * k / steps + sx, pz = a.z + dz * k / steps + sz;
                int n = in((int) Math.floor(px), (int) Math.floor(pz), h, 1.2);
                if (n < 0 || bad.length > n && bad[n] > 5.0f) {
                    return false;
                }
                h = y[n];
            }
        }
        return Math.abs(h - b.y) < 1.3;
    }

    private static final class Mind {
        float[] g = new float[0];
        float[] f;
        int[] from;
        byte[] by;
        int[] stamp;
        int[] slot;
        int now;
        final IntArrayList heap = new IntArrayList();

        void fit(int n) {
            if (g.length < n) {
                g = new float[n];
                f = new float[n];
                from = new int[n];
                by = new byte[n];
                stamp = new int[n];
                slot = new int[n];
                now = 0;
            }
            now++;
            heap.clear();
        }

        void push(int n) {
            slot[n] = heap.size();
            heap.add(n);
            up(slot[n]);
        }

        void up(int i) {
            int n = heap.getInt(i);
            while (i > 0) {
                int p = (i - 1) / 2, o = heap.getInt(p);
                if (f[o] <= f[n]) {
                    break;
                }
                heap.set(i, o);
                slot[o] = i;
                i = p;
            }
            heap.set(i, n);
            slot[n] = i;
        }

        int pop() {
            int top = heap.getInt(0);
            slot[top] = -1;
            int last = heap.removeInt(heap.size() - 1);
            if (!heap.isEmpty()) {
                int i = 0, size = heap.size();
                while (true) {
                    int c = i * 2 + 1;
                    if (c >= size) {
                        break;
                    }
                    if (c + 1 < size && f[heap.getInt(c + 1)] < f[heap.getInt(c)]) {
                        c++;
                    }
                    int o = heap.getInt(c);
                    if (f[last] <= f[o]) {
                        break;
                    }
                    heap.set(i, o);
                    slot[o] = i;
                    i = c;
                }
                heap.set(i, last);
                slot[last] = i;
            }
            return top;
        }
    }

    private static final ThreadLocal<Mind> MIND = ThreadLocal.withInitial(Mind::new);

    /** Looks for a way without holding anybody up. */
    public CompletableFuture<List<Step>> ask(Vec3 a, Vec3 b, int taste) {
        return CompletableFuture.supplyAsync(() -> way(a, b, taste, 0), WORK);
    }

    /** The same for something on wheels that needs so many blocks to both sides. */
    public CompletableFuture<List<Step>> drive(Vec3 a, Vec3 b, int taste, int wide) {
        return CompletableFuture.supplyAsync(() -> way(a, b, taste, Math.max(1, wide)), WORK);
    }

    /**
     * The way from one place to another, or as near as one gets; null when there is none at all.
     *
     * @param taste people of different taste go different ways where several are about as good
     * @param wide  how much room there has to be to both sides, 0 for people
     */
    public List<Step> way(Vec3 a, Vec3 b, int taste, int wide) {
        int from = near(a, wide > 0 ? 6.0 : 4.0), end = reached(b, 6.0);
        end = end < 0 ? near(b, 6.0) : end;
        if (from < 0 || end < 0) {
            return null;
        }
        Mind m = MIND.get();
        m.fit(count);
        float[] bad = worse;
        double gx = x[end], gy = y[end], gz = z[end];
        m.g[from] = 0.0f;
        m.f[from] = 0.0f;
        m.from[from] = -1;
        m.stamp[from] = m.now;
        m.push(from);
        int best = from;
        double nearest = Double.MAX_VALUE;
        while (!m.heap.isEmpty()) {
            int n = m.pop();
            double left = Math.sqrt((x[n] - gx) * (x[n] - gx) + (z[n] - gz) * (z[n] - gz) + (y[n] - gy) * (y[n] - gy));
            if (left < nearest) {
                nearest = left;
                best = n;
            }
            if (n == end) {
                break;
            }
            for (int k = 0; k < to[n].length; k++) {
                int o = to[n][k];
                float c = cost[n][k];
                if (wide > 0) {
                    if (how[n][k] > DROP || how[n][k] == DROP && y[n] - y[o] > 2.5f || room[o] == 0 && room[n] > 0) {
                        continue;
                    }
                    c += Math.max(0, wide - room[o]) * 2.5f;
                }
                // Everybody likes other corners better, over stretches of a few blocks.
                c *= 1.0f + 0.45f * liking((int) x[o] >> 3, (int) y[o] >> 2, (int) z[o] >> 3, taste);
                c += bad[o];
                float g = m.g[n] + c;
                boolean known = m.stamp[o] == m.now;
                if (known && g >= m.g[o]) {
                    continue;
                }
                m.g[o] = g;
                m.f[o] = g + (float) Math.sqrt((x[o] - gx) * (x[o] - gx) + (z[o] - gz) * (z[o] - gz) + (y[o] - gy) * (y[o] - gy)) * 0.8f;
                m.from[o] = n;
                m.by[o] = how[n][k];
                if (known && m.slot[o] >= 0) {
                    m.up(m.slot[o]);
                } else {
                    m.stamp[o] = m.now;
                    m.push(o);
                }
            }
        }
        List<Step> out = new ArrayList<>();
        for (int n = best; n >= 0; n = m.from[n]) {
            out.add(new Step(at(n), m.from[n] < 0 ? WALK : m.by[n], n));
        }
        return out.reversed();
    }

    private static float liking(int a, int b, int c, int taste) {
        int h = (a * 73856093 ^ b * 19349663 ^ c * 83492791) + taste * 0x9E3779B9;
        h ^= h >>> 15;
        h *= 0x2C1B3C6D;
        h ^= h >>> 12;
        return (h & 1023) / 1023.0f;
    }

    /** Somebody could not get on there; others think twice for a while. */
    public void stuck(int node) {
        if (node >= 0 && node < worse.length) {
            worse[node] = Math.min(60.0f, worse[node] + 12.0f);
        }
    }

    /** Things that stand in the way are known to be there, and old trouble is slowly forgotten. Now and then. */
    public void mind(ServerLevel level, List<? extends Entity> solid) {
        float[] now = worse.clone();
        for (int i = 0; i < now.length; i++) {
            if (now[i] > 0.0f && now[i] < 500.0f) {
                now[i] = Math.max(0.0f, now[i] - 1.0f);
            }
        }
        Hulls hulls = Hulls.of(level);
        java.util.Set<Integer> here = new java.util.HashSet<>();
        for (Entity e : solid) {
            here.add(e.getId());
            Vec3 was = stood.get(e.getId());
            if (hulls == null || was != null && was.distanceToSqr(e.position()) < 0.04) {
                continue;
            }
            stood.put(e.getId(), e.position());
            free(now, blocked.remove(e.getId()));
            List<Integer> in = new ArrayList<>();
            AABB box = e.getBoundingBox().inflate(0.4);
            if (box.getXsize() * box.getZsize() < 4000.0) {
                for (int bx = (int) Math.floor(box.minX); bx <= box.maxX; bx++) {
                    for (int bz = (int) Math.floor(box.minZ); bz <= box.maxZ; bz++) {
                        for (int i = first.get(column(bx, bz)); i >= 0; i = next[i]) {
                            if (y[i] < box.maxY && y[i] + TALL > box.minY && within(hulls, e, i)) {
                                in.add(i);
                                now[i] = now[i] % 500.0f + 1000.0f;
                            }
                        }
                    }
                }
            }
            blocked.put(e.getId(), in);
        }
        for (Integer id : new ArrayList<>(blocked.keySet())) {
            if (!here.contains(id)) {
                free(now, blocked.remove(id));
                stood.remove(id);
            }
        }
        worse = now;
    }

    private static void free(float[] now, List<Integer> nodes) {
        if (nodes != null) {
            for (int i : nodes) {
                now[i] %= 500.0f;
            }
        }
    }

    private boolean within(Hulls hulls, Entity e, int i) {
        double[] nearest = {9.0};
        for (double h : new double[] {0.5, 1.1, 1.7}) {
            hulls.near(e, new Vec3(x[i], y[i] + h, z[i]), 0.35, (part, d) -> nearest[0] = Math.min(nearest[0], d));
        }
        return nearest[0] < 0.3;
    }

    /** How often each way of getting on is used; for looking at them. */
    public int[] kinds() {
        int[] out = new int[4];
        for (int i = 0; i < count; i++) {
            for (byte b : how[i]) {
                out[b]++;
            }
        }
        return out;
    }
}
