package dev.halo3mc.story;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.arena.HaloProp;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.TicketType;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3d;
import org.joml.Vector3f;

/**
 * Where the ship came down: the rear half of the Dawn at full size, its torn end dug in and its engines in the air, and behind it the trench it
 * plowed. It is there once in a world and stays. One climbs out of a deck two over the corridor of the story.
 *
 * <p>Places near it are told by {@code along}, blocks from the torn end towards the engines, and {@code aside}.</p>
 */
public final class Wreck extends SavedData {
    public static final String SHIP = "film:objects/cinematics/human/frigate/frigate_destroyed_back/frigate_destroyed_back";
    /** In the ship: the middle of the edge one steps out over, and how far in the deck goes. {@code wreck.py} keeps it open. */
    private static final Vec3 SILL = new Vec3(14.2, 110.3, -10.67);
    public static final double DEEP = 10.6;
    /** How the ship leans, in radians: the engines up, and to one side. */
    private static final float NOSE = (float) Math.toRadians(13.0), SIDE = (float) Math.toRadians(-7.0);
    /** How far the sill lies over the land around it, and how far the earth before it runs out. */
    private static final int RAISED = 11, RUNS_OUT = 34;
    /** The trench: where it begins under the ship, where it ends, half its width and how deep it is at most. */
    private static final int BEGINS = 110, ENDS = 480, HALF = 31, DEPTH = 15;
    /** How far before the sill no tree stands any more, so that one sees the land and something can come down there. */
    private static final int OPEN = 100;
    /** As far to either side as anything is changed. */
    private static final int ASIDE = 84;
    private static final TicketType LOADS = new TicketType(0L, TicketType.FLAG_LOADING | TicketType.FLAG_KEEP_DIMENSION_ACTIVE);
    private static final int QUIET = Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE | Block.UPDATE_SUPPRESS_DROPS;

    private record State(double x, double y, double z, float yaw, boolean there) {
        static final Codec<State> CODEC = RecordCodecBuilder.create(i -> i.group(Codec.DOUBLE.fieldOf("x").forGetter(State::x), Codec.DOUBLE.fieldOf("y").forGetter(State::y),
                Codec.DOUBLE.fieldOf("z").forGetter(State::z), Codec.FLOAT.fieldOf("yaw").forGetter(State::yaw), Codec.BOOL.fieldOf("there").forGetter(State::there))
                .apply(i, State::new));
    }

    private static final Codec<Wreck> CODEC = RecordCodecBuilder.create(i -> i.group(State.CODEC.optionalFieldOf("at").forGetter(w -> java.util.Optional.ofNullable(w.at)),
            Codec.LONG.listOf().optionalFieldOf("done", List.of()).forGetter(w -> List.copyOf(w.done)), Codec.INT.optionalFieldOf("step", 0).forGetter(w -> w.step),
            Codec.BOOL.optionalFieldOf("furnished", false).forGetter(w -> w.furnished), Codec.INT.optionalFieldOf("shape", 0).forGetter(w -> w.shape), Codec.STRING.listOf().optionalFieldOf("said", List.of()).forGetter(w -> List.copyOf(w.said)))
            .apply(i, (at, done, step, furnished, shape, said) -> {
                Wreck w = new Wreck(at.orElse(null), done);
                w.step = step;
                w.furnished = furnished;
                w.shape = shape;
                w.said.addAll(said);
                return w;
            }));
    private static final SavedDataType<Wreck> TYPE = new SavedDataType<>(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "wreck"), () -> new Wreck(null, List.of()), CODEC, null);

    /** Null while there is none. */
    private State at;

    /** Which chunks it has changed already, while it is not done. */
    private final java.util.Set<Long> done = new java.util.HashSet<>();

    /** How far the search for the cell has got, and whether its rooms have been filled; {@link Deck} sees to both. */
    private int step;
    private boolean furnished;
    /** Which shape of the rooms this world has; see {@link Inside#SHAPE}. */
    private int shape;
    /** What has been said in the rooms, by scene; {@link Inside} sees to it. */
    private final java.util.Set<String> said = new java.util.TreeSet<>();

    private Wreck(State at, List<Long> done) {
        this.at = at;
        this.done.addAll(done);
    }

    private static Work work;

    public static void init() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            if (work == null && server.getTickCount() % 100 == 0) {
                // It was coming down when the world was closed.
                Wreck wreck = of(server);
                if (wreck.at != null && !wreck.at.there) {
                    work = new Work(server.overworld(), wreck, null);
                } else if (wreck.at != null) {
                    wreck.stays(server.overworld());
                    Deck.roof(server.overworld(), wreck);
                }
            }
            if (work != null && work.goesOn()) {
                work = null;
            }
        });
        ServerLifecycleEvents.SERVER_STOPPED.register(s -> work = null);
    }

    /** Whoever does away with everything around him ({@code /kill @e}) does not mean the ship. */
    private void stays(ServerLevel level) {
        BlockPos sill = BlockPos.containing(at.x, at.y, at.z);
        if (level.isPositionEntityTicking(sill) && level.getEntitiesOfClass(HaloProp.class, new net.minecraft.world.phys.AABB(sill).inflate(3.0), p -> p.what().equals(SHIP)).isEmpty()) {
            launch(level);
        }
    }

    /** Puts the ship there. */
    private void launch(ServerLevel level) {
        Vector3f off = turn(at.yaw).transform(SILL.toVector3f()).negate();
        HaloProp.set(level, SHIP, new Vec3(at.x, at.y, at.z), turn(at.yaw), -1, new Vec3(off.x, off.y, off.z));
    }

    public static Wreck of(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(TYPE);
    }

    /** Whether it lies there, with everything around it. */
    public boolean there() {
        return at != null && at.there;
    }

    int step() {
        return step;
    }

    void step(int now) {
        step = now;
        setDirty();
    }

    /** @return whether this is the first time */
    boolean says(String scene) {
        if (!said.add(scene)) {
            return false;
        }
        setDirty();
        return true;
    }

    boolean hasSaid(String scene) {
        return said.contains(scene);
    }

    void saysAgain() {
        said.clear();
        setDirty();
    }

    boolean furnished() {
        return furnished;
    }

    void furnished(boolean now) {
        furnished = now;
        setDirty();
    }

    int shape() {
        return shape;
    }

    void shape(int now) {
        shape = now;
        setDirty();
    }

    /** How it is turned; whoever asks gets one of his own. */
    Quaternionf turn() {
        return turn(at.yaw);
    }

    /** Where one steps out into the world. */
    public Vec3 sill() {
        return new Vec3(at.x, at.y, at.z);
    }

    /** Which way one looks then. */
    public float yaw() {
        return at.yaw;
    }

    private static Quaternionf turn(float yaw) {
        return new Quaternionf().rotationY((float) Math.toRadians(90.0 - yaw)).rotateZ(NOSE).rotateX(SIDE);
    }

    /** A place in the world. @param of counted in the ship, from the sill: towards the engines, up, aside */
    public Vec3 in(Vec3 of) {
        Vector3f v = turn(at.yaw).transform(new Vector3f((float) of.x, (float) of.y, (float) of.z));
        return sill().add(v.x, v.y, v.z);
    }

    /** The other way about. */
    public Vec3 from(Vec3 place) {
        Vec3 d = place.subtract(sill());
        Vector3f v = turn(at.yaw).conjugate().transform(new Vector3f((float) d.x, (float) d.y, (float) d.z));
        return new Vec3(v.x, v.y, v.z);
    }

    /**
     * Has it come down somewhere near a place, a little at a time.
     *
     * @return false when there is one, or one is coming
     */
    public static boolean comes(ServerLevel level, BlockPos near) {
        Wreck wreck = of(level.getServer());
        if (wreck.at != null || work != null) {
            return false;
        }
        work = new Work(level, wreck, near);
        return true;
    }

    /** How far it has got, 0 to 1. */
    public static float share(MinecraftServer server) {
        return work == null ? of(server).there() ? 1.0f : 0.0f : work.share();
    }

    // ------------------------------------------------------------------ the land

    /** What becomes of a column: how many blocks go, or how many are heaped on it. */
    private static double shape(double along, double aside, double rough) {
        double side = Math.abs(aside), all = 0.0;
        if (along > BEGINS) {
            double far = Math.clamp((ENDS - along) / 140.0, 0.0, 1.0), near = Math.clamp((along - BEGINS) / 40.0, 0.0, 1.0);
            double deep = DEPTH * Math.sqrt(far) * near * (0.85 + 0.3 * rough);
            double half = HALF * (0.55 + 0.45 * Math.sqrt(far));
            if (side < half) {
                all = -deep * (1.0 - Math.pow(side / half, 2.6));
            } else if (side < half + 15.0) {
                double t = (side - half) / 15.0;
                all = 6.5 * Math.sqrt(far) * near * Math.sin(Math.PI * Math.sqrt(t)) * (0.6 + 0.8 * rough);
            }
            // Where its engines scraped along.
            all *= 0.72 + 0.56 * lumps(along / 31.0, aside / 90.0 + 7.0);
            double groove = Math.abs(side - 62.0);
            if (groove < 11.0 && along < ENDS - 130) {
                all = Math.min(all, -5.0 * (1.0 - groove * groove / 121.0) * Math.clamp((along - 170.0) / 30.0, 0.0, 1.0) * Math.clamp((ENDS - 130 - along) / 60.0, 0.0, 1.0) * (0.5 + rough));
            }
        }
        if (along < BEGINS + 20.0) {
            // It pushed the land before it, and to either side.
            double front = along < 2.0 ? Math.clamp((along + RUNS_OUT) / (RUNS_OUT + 2.0), 0.0, 1.0) : 1.0;
            double back = Math.clamp((BEGINS + 20.0 - along) / 60.0, 0.0, 1.0);
            double wide = 34.0 - 0.10 * Math.max(along, 0.0), over = Math.clamp((wide + 20.0 - side) / 20.0, 0.0, 1.0);
            double smooth = front * front * (3.0 - 2.0 * front) * over * over * (3.0 - 2.0 * over) * back;
            all = Math.max(all, smooth * RAISED * (side < 7.0 && along < 4.0 ? 1.0 : 0.70 + 0.34 * rough + 0.30 * lumps(along / 13.0 + 3.0, aside / 13.0)));
        }
        return all;
    }

    /** Hills and holes a few blocks wide, 0 to 1. */
    private static double rough(int x, int z) {
        return (lumps(x / 7.0, z / 7.0) * 2.0 + lumps(x / 2.7, z / 2.7)) / 3.0;
    }

    private static double lumps(double x, double z) {
        int i = Mth.floor(x), k = Mth.floor(z);
        double u = x - i, w = z - k;
        u = u * u * (3.0 - 2.0 * u);
        w = w * w * (3.0 - 2.0 * w);
        return Mth.lerp(w, Mth.lerp(u, dice(i, k), dice(i + 1, k)), Mth.lerp(u, dice(i, k + 1), dice(i + 1, k + 1)));
    }

    private static double dice(int x, int z) {
        long n = x * 341873128712L + z * 132897987541L;
        n = (n ^ n >>> 27) * 0x94D049BB133111EBL;
        return ((n ^ n >>> 31) & 0xFFFF) / 65535.0;
    }

    /** Looks for land and changes it, for as long as it takes. */
    private static final class Work {
        private static final long EACH_TICK = 14_000_000L;
        private final ServerLevel level;
        private final Wreck wreck;
        private final BlockPos near;
        private CompletableFuture<State> search;
        private final Deque<ChunkPos> waits = new ArrayDeque<>();
        private final List<ChunkPos> loads = new ArrayList<>();
        private int all = 1;
        private State at;
        private Vec3 ahead, aside;

        Work(ServerLevel level, Wreck wreck, BlockPos near) {
            this.level = level;
            this.wreck = wreck;
            this.near = near;
            search = wreck.at != null ? CompletableFuture.completedFuture(wreck.at)
                    : CompletableFuture.supplyAsync(this::search, net.minecraft.util.Util.backgroundExecutor());
        }

        float share() {
            return at == null ? 0.02f : 0.05f + 0.95f * (1.0f - (float) (waits.size() + loads.size()) / all);
        }

        private int height(double x, double z, Heightmap.Types type) {
            return 1 + level.getChunkSource().getGenerator().getFirstOccupiedHeight(Mth.floor(x), Mth.floor(z), type, level, level.getChunkSource().randomState());
        }

        /** The flattest dry land around, and the best way to lie on it. */
        private State search() {
            State best = null;
            double least = Double.MAX_VALUE;
            for (int ring = 0; ring < 14; ring++) {
                for (int spot = 0; spot < (ring == 0 ? 1 : 6); spot++) {
                    double round = spot * Math.PI / 3.0 + ring * 0.5, far = ring * (90.0 + ring * 9.0), x = near.getX() + Math.cos(round) * far, z = near.getZ() + Math.sin(round) * far;
                    for (int way = 0; way < 8; way++) {
                        float yaw = way * 45.0f;
                        Vec3 out = Vec3.directionFromRotation(0.0f, yaw), right = new Vec3(-out.z, 0.0, out.x);
                        int ground = height(x, z, Heightmap.Types.WORLD_SURFACE_WG);
                        double cost = ring * 5.0;
                        for (int a = -70; a <= 450 && cost < least; a += 40) {
                            for (int s = -60; s <= 60; s += 40) {
                                double px = x - out.x * a + right.x * s, pz = z - out.z * a + right.z * s;
                                int top = height(px, pz, Heightmap.Types.WORLD_SURFACE_WG);
                                boolean wet = top > height(px, pz, Heightmap.Types.OCEAN_FLOOR_WG);
                                double off = Math.abs(top - ground);
                                cost += (wet ? a < 60 ? 60.0 : 14.0 : 0.0) + Math.max(0.0, off - 5.0) * (a < 60 ? 2.5 : 0.8);
                            }
                        }
                        if (cost < least) {
                            least = cost;
                            best = new State(x, ground + RAISED + 0.3, z, yaw, false);
                        }
                    }
                }
                if (least < 30.0 + ring * 10.0) {
                    break;
                }
            }
            Halo3Mod.LOGGER.info("The Dawn comes down at {} (ground for {})", best, Math.round(least));
            return best;
        }

        /** @return whether it is done */
        boolean goesOn() {
            if (at == null) {
                if (!search.isDone()) {
                    return false;
                }
                begin(search.join());
            }
            while (loads.size() < 48 && !waits.isEmpty()) {
                ChunkPos c = waits.poll();
                level.getChunkSource().addTicketWithRadius(LOADS, c, 1);
                loads.add(c);
            }
            long until = System.nanoTime() + EACH_TICK;
            for (var it = loads.iterator(); it.hasNext() && System.nanoTime() < until; ) {
                ChunkPos c = it.next();
                LevelChunk chunk = level.getChunkSource().getChunkNow(c.x(), c.z());
                if (chunk == null || !around(c)) {
                    continue;
                }
                change(chunk);
                wreck.done.add(c.pack());
                wreck.setDirty();
                level.getChunkSource().removeTicketWithRadius(LOADS, c, 1);
                it.remove();
            }
            if (!waits.isEmpty() || !loads.isEmpty()) {
                return false;
            }
            wreck.at = new State(at.x, at.y, at.z, at.yaw, true);
            wreck.done.clear();
            wreck.setDirty();
            strew();
            return true;
        }

        /** Lengths of the corridor that broke away, smoke and fire. */
        private void strew() {
            for (int i = 0; i < 9; i++) {
                double along = 250.0 + i * 24.0 + dice(i, 5) * 14.0, across = (dice(i, 6) - 0.5) * (i % 3 == 0 ? 110.0 : 44.0);
                Vec3 p = place(along, across);
                Quaternionf turn = new Quaternionf().rotationY((float) (dice(i, 7) * 6.28)).rotateZ((float) (dice(i, 8) - 0.5) * 0.7f).rotateX((float) (dice(i, 9) - 0.5) * 0.9f);
                HaloProp.set(level, String.format(java.util.Locale.ROOT, "film:halo3mc/torn/torn_%02d", i * 2 % 16), p.add(0.0, 1.1, 0.0), turn, -1);
                if (i % 3 == 1) {
                    prop("map:levels/solo/030_outskirts/fx/crashed_phantom/crashed_phantom_fire", p.add(ahead.scale(5.0)));
                }
            }
            prop("map:levels/solo/010_jungle/fx/smoke/smoke_thick_large_windy_crash/smoke_thick_large_windy_crash", wreck.in(new Vec3(58.0, 30.0, 12.0)));
            prop("map:levels/solo/010_jungle/fx/smoke/smoke_thick_large_windy_crash/smoke_thick_large_windy_crash", wreck.in(new Vec3(190.0, 12.0, 60.0)));
            prop("map:levels/solo/050_floodvoi/fx/fire/fire_large_far/fire_large_far", place(300.0, 8.0));
            prop("map:levels/solo/050_floodvoi/fx/fire/fire_medium/fire_medium", place(-7.0, 9.5));
            prop("map:levels/solo/030_outskirts/fx/crashed_phantom/crashed_phantom_smoke", place(-16.0, -13.0));
        }

        private void prop(String what, Vec3 at) {
            HaloProp.set(level, what, at, new Quaternionf(), -1);
        }

        /** On the ground there. */
        private Vec3 place(double along, double across) {
            double x = at.x + ahead.x * along + aside.x * across, z = at.z + ahead.z * along + aside.z * across;
            level.getChunkAt(BlockPos.containing(x, 0.0, z));
            return new Vec3(x, level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, Mth.floor(x), Mth.floor(z)), z);
        }

        private boolean around(ChunkPos c) {
            for (int i = 0; i < 9; i++) {
                if (level.getChunkSource().getChunkNow(c.x() + i % 3 - 1, c.z() + i / 3 - 1) == null) {
                    return false;
                }
            }
            return true;
        }

        private void begin(State found) {
            boolean anew = wreck.at == null;
            at = found;
            wreck.at = found;
            wreck.setDirty();
            Vec3 out = Vec3.directionFromRotation(0.0f, at.yaw);
            ahead = out.scale(-1.0);
            aside = new Vec3(-out.z, 0.0, out.x);
            java.util.Set<ChunkPos> seen = new java.util.LinkedHashSet<>();
            // First where one climbs out, then away from there.
            for (int a = -OPEN - 2; a <= ENDS; a += 8) {
                int wide = a < -RUNS_OUT - 8 ? 44 : ASIDE;
                for (int s = -wide; s <= wide; s += 8) {
                    seen.add(ChunkPos.containing(BlockPos.containing(at.x + ahead.x * a + aside.x * s, 0.0, at.z + ahead.z * a + aside.z * s)));
                }
            }
            seen.removeIf(c -> wreck.done.contains(c.pack()));
            waits.addAll(seen);
            all = Math.max(1, waits.size());
            if (!anew) {
                return;
            }
            BlockPos sill = BlockPos.containing(at.x, at.y, at.z);
            level.getChunkAt(sill);
            wreck.launch(level);
        }

        private void change(LevelChunk chunk) {
            int x0 = chunk.getPos().getMinBlockX(), z0 = chunk.getPos().getMinBlockZ();
            BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
            for (int i = 0; i < 256; i++) {
                int x = x0 + (i & 15), z = z0 + (i >> 4);
                double dx = x + 0.5 - at.x, dz = z + 0.5 - at.z;
                double along = dx * ahead.x + dz * ahead.z, across = dx * aside.x + dz * aside.z;
                if (along < -OPEN || along > ENDS + 4 || Math.abs(across) > ASIDE) {
                    continue;
                }
                column(chunk, p, x, z, along, across);
            }
        }

        private void column(LevelChunk chunk, BlockPos.MutableBlockPos p, int x, int z, double along, double across) {
            double rough = rough(x, z), by = shape(along, across, rough);
            boolean under = along > -2.0 && along < 285.0;
            if (Math.abs(by) < 0.5 && !under) {
                if (along < 0.0 && Math.hypot((along + 50.0) * 0.72, across) < 34.0 + 8.0 * lumps(x / 9.0, z / 9.0)) {
                    fell(chunk, p, x, z);
                }
                return;
            }
            int top = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x & 15, z & 15), y = top;
            // Trees and whatever else grew there went with it.
            while (y > level.getMinY()) {
                BlockState s = chunk.getBlockState(p.set(x, y, z));
                if (!s.isAir()) {
                    if (!grown(s)) {
                        break;
                    }
                    level.setBlock(p, Blocks.AIR.defaultBlockState(), QUIET);
                }
                y--;
            }
            boolean wet = !chunk.getBlockState(p.set(x, y, z)).getFluidState().isEmpty();
            double burnt = Math.clamp(1.15 - Math.abs(along - 60.0) / 420.0, 0.0, 1.0);
            if (by <= -0.5) {
                int down = (int) Math.round(-by);
                for (int n = 0; n < down; n++) {
                    level.setBlock(p.set(x, y - n, z), wet ? Blocks.WATER.defaultBlockState() : Blocks.AIR.defaultBlockState(), QUIET);
                }
                for (int n = 0; n < 2; n++) {
                    level.setBlock(p.set(x, y - down - n, z), scar(x, z, n, burnt), QUIET);
                }
                if (!wet && dice(x * 7 + 3, z * 5 - 1) > 0.9965 && burnt > 0.4) {
                    level.setBlock(p.set(x, y - down, z), Blocks.NETHERRACK.defaultBlockState(), QUIET);
                    level.setBlock(p.set(x, y - down + 1, z), Blocks.FIRE.defaultBlockState(), QUIET);
                }
            } else if (by >= 0.5) {
                int up = (int) Math.round(by);
                int from = y;
                if (wet) {
                    while (from > level.getMinY() && !chunk.getBlockState(p.set(x, from, z)).getFluidState().isEmpty()) {
                        from--;
                    }
                }
                for (int h = from + 1; h <= y + up; h++) {
                    level.setBlock(p.set(x, h, z), h > y + up - 2 ? scar(x, z, y + up - h, burnt * 0.6) : Blocks.DIRT.defaultBlockState(), QUIET);
                }
                level.setBlock(p.set(x, y, z), Blocks.DIRT.defaultBlockState(), QUIET);
            } else if (rough > 0.35) {
                level.setBlock(p.set(x, y, z), scar(x, z, 0, burnt * 0.5), QUIET);
            }
            // The deck one climbs out of stays free, and the way from it.
            if (along > -9.0 && along < DEEP + 2.0 && Math.abs(across) < 6.5) {
                for (int h = Mth.floor(at.y) - 3; h < at.y + 8.0; h++) {
                    Vec3 in = wreck.from(new Vec3(x + 0.5, h + 0.5, z + 0.5));
                    if (Math.abs(in.z) < 4.1 && in.y > -0.35 && in.y < 4.3 || along < 1.0 && h + 0.9 > at.y) {
                        level.setBlock(p.set(x, h, z), Blocks.AIR.defaultBlockState(), QUIET);
                    }
                }
            }
        }

        /** Trees go, and what is low stays. */
        private void fell(LevelChunk chunk, BlockPos.MutableBlockPos p, int x, int z) {
            for (int y = chunk.getHeight(Heightmap.Types.WORLD_SURFACE, x & 15, z & 15); y > level.getMinY(); y--) {
                BlockState s = chunk.getBlockState(p.set(x, y, z));
                if (s.is(BlockTags.LOGS) || s.is(BlockTags.LEAVES) || s.is(Blocks.BROWN_MUSHROOM_BLOCK) || s.is(Blocks.RED_MUSHROOM_BLOCK) || s.is(Blocks.MUSHROOM_STEM)
                        || s.is(Blocks.BEE_NEST) || s.is(Blocks.VINE) || s.is(Blocks.BAMBOO)) {
                    level.setBlock(p, Blocks.AIR.defaultBlockState(), QUIET);
                } else if (!s.isAir() && !s.canBeReplaced()) {
                    return;
                }
            }
        }

        /** What is left lying open. @param burnt how close to the fire it was, 0 to 1 */
        private BlockState scar(int x, int z, int deep, double burnt) {
            double d = dice(x * 3 + deep, z * 3 - deep), patch = lumps(x / 5.0 + 40.0, z / 5.0);
            if (patch * burnt > 0.52) {
                return (d > 0.985 ? Blocks.MAGMA_BLOCK : d > 0.5 ? Blocks.BLACKSTONE : Blocks.BASALT).defaultBlockState();
            }
            return (d > 0.90 ? Blocks.GRAVEL : d > 0.52 ? Blocks.COARSE_DIRT : d > 0.47 ? Blocks.ROOTED_DIRT : d > 0.44 ? Blocks.COBBLED_DEEPSLATE : Blocks.DIRT).defaultBlockState();
        }

        private static boolean grown(BlockState s) {
            return s.is(BlockTags.LOGS) || s.is(BlockTags.LEAVES) || s.canBeReplaced() && s.getFluidState().isEmpty() || s.is(Blocks.BEE_NEST) || s.is(BlockTags.FLOWERS)
                    || s.is(Blocks.BROWN_MUSHROOM_BLOCK) || s.is(Blocks.RED_MUSHROOM_BLOCK) || s.is(Blocks.MUSHROOM_STEM) || s.is(Blocks.CACTUS) || s.is(Blocks.PUMPKIN)
                    || s.is(Blocks.MELON) || s.is(Blocks.SUGAR_CANE) || s.is(Blocks.BAMBOO) || s.is(Blocks.SWEET_BERRY_BUSH) || s.is(Blocks.PINK_PETALS);
        }
    }
}
