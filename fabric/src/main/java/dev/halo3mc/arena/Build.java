package dev.halo3mc.arena;

import dev.halo3mc.Halo3Mod;
import dev.halo3mc.arena.MapThings.Thing;
import dev.halo3mc.combat.HaloGroundWeaponEntity;
import dev.halo3mc.combat.HaloWeapons;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtAccounter;
import net.minecraft.nbt.NbtIo;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;

/**
 * A map somebody built in Minecraft: a piece of his world as it was when he saved it, with what stands and lies in it and
 * the marks he set for the games. Each is a file of its own that can be given to others.
 */
public final class Build {
    /** What the names of all of them begin with, among the names of maps. */
    public static final String NAME = "mine/";
    /** Of the land around it so much comes along, so that it does not end where the map does; and so much below and above its middle. */
    private static final int AROUND = 26, BELOW = 48, ABOVE = 90;
    private static final String ENDS = ".halomap";

    public final String id, title, by;
    /** How far it goes from its middle, and how many it is for; 0 for any. */
    public final int reach;
    final int wide, tall, middle;
    private final BlockState[] palette;
    private final short[] cells;
    /** Chests and signs, by where they are. */
    final Map<BlockPos, CompoundTag> kept = new java.util.HashMap<>();
    /** The marks, guns, machines and crates, from its middle. */
    public final List<Thing> things = new ArrayList<>();
    /** What it is like there: colours of grass and water. */
    final String biome;

    private Build(String id, String title, String by, int reach, int wide, int tall, int middle, BlockState[] palette, short[] cells, String biome) {
        this.id = id;
        this.title = title;
        this.by = by;
        this.reach = reach;
        this.wide = wide;
        this.tall = tall;
        this.middle = middle;
        this.palette = palette;
        this.cells = cells;
        this.biome = biome;
    }

    /** A block by how far it is from the middle; null outside of it. */
    BlockState block(int x, int y, int z) {
        int cx = x + wide / 2, cy = y + middle, cz = z + wide / 2;
        return cx < 0 || cy < 0 || cz < 0 || cx >= wide || cy >= tall || cz >= wide ? null : palette[cells[(cy * wide + cz) * wide + cx] & 0xFFFF];
    }

    // ------------------------------------------------------------------ those there are

    private static final Map<String, Build> READ = new ConcurrentHashMap<>();

    /** Where they are kept: beside the worlds, so that all worlds have them. */
    public static Path folder() {
        Path game;
        try {
            game = FabricLoader.getInstance().getGameDir();
        } catch (IllegalStateException e) {
            game = Path.of(""); // there is no game around this
        }
        return game.resolve("halo3mc").resolve("maps");
    }

    /** Their ids and titles, those that come with the game first. */
    public static Map<String, String> all() {
        Map<String, String> out = new java.util.LinkedHashMap<>();
        for (String own : OWN) {
            Build b = get(own);
            if (b != null) {
                out.put(own, b.title);
            }
        }
        Map<String, String> theirs = new TreeMap<>();
        if (Files.isDirectory(folder())) {
            try (Stream<Path> files = Files.list(folder())) {
                files.map(p -> p.getFileName().toString()).filter(n -> n.endsWith(ENDS)).map(n -> n.substring(0, n.length() - ENDS.length())).forEach(n -> {
                    Build b = get(n);
                    if (b != null) {
                        theirs.put(n, b.title);
                    }
                });
            } catch (IOException e) {
                Halo3Mod.LOGGER.warn("Own maps cannot be read", e);
            }
        }
        out.putAll(theirs);
        return out;
    }

    /** Those that come with the game. */
    public static final List<String> OWN = List.of("grifball");

    public static boolean is(String map) {
        return map.startsWith(NAME);
    }

    /** Null when there is none of that name, or it cannot be read. */
    public static Build get(String id) {
        Build known = READ.get(id);
        if (known != null) {
            return known;
        }
        Path file = folder().resolve(id + ENDS);
        try (InputStream in = !id.matches("[a-z0-9_]+") ? null : OWN.contains(id) ? Build.class.getResourceAsStream("/halo3mc/maps/" + id + ENDS) : Files.isRegularFile(file) ? Files.newInputStream(file) : null) {
            if (in == null) {
                return null;
            }
            Build b = read(id, NbtIo.readCompressed(in, NbtAccounter.unlimitedHeap()));
            READ.put(id, b);
            return b;
        } catch (IOException | RuntimeException e) {
            Halo3Mod.LOGGER.error("The map {} cannot be read", id, e);
            return null;
        }
    }

    /** Takes one off the list for good. */
    public static boolean delete(String id) {
        READ.remove(id);
        try {
            return id.matches("[a-z0-9_]+") && Files.deleteIfExists(folder().resolve(id + ENDS));
        } catch (IOException e) {
            return false;
        }
    }

    // ------------------------------------------------------------------ keeping one

    /** What a title is called as a file. */
    public static String id(String title) {
        String id = title.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "_").replaceAll("^_+|_+$", "");
        return id.isEmpty() ? "map" : id;
    }

    /**
     * Saves a piece of a world.
     *
     * @param at its middle
     * @return what is wrong, or null
     */
    public static String save(ServerLevel level, BlockPos at, int reach, String title, String by) {
        int wide = (reach + AROUND) * 2 + 1, low = Math.max(level.getMinY(), at.getY() - BELOW), high = Math.min(level.getMaxY(), at.getY() + ABOVE), tall = high - low + 1;
        Object2IntOpenHashMap<BlockState> numbers = new Object2IntOpenHashMap<>();
        numbers.defaultReturnValue(-1);
        List<BlockState> palette = new ArrayList<>(List.of(Blocks.AIR.defaultBlockState()));
        numbers.put(palette.getFirst(), 0);
        ByteArrayOutputStream runs = new ByteArrayOutputStream();
        ListTag kept = new ListTag();
        int run = 0, last = -1;
        BlockPos.MutableBlockPos p = new BlockPos.MutableBlockPos();
        int x0 = at.getX() - wide / 2, z0 = at.getZ() - wide / 2;
        for (int y = low; y <= high; y++) {
            for (int z = z0; z < z0 + wide; z++) {
                for (int x = x0; x < x0 + wide; x++) {
                    BlockState s = level.getBlockState(p.set(x, y, z));
                    int n = s.isAir() ? 0 : numbers.getInt(s);
                    if (n < 0) {
                        n = palette.size();
                        numbers.put(s, n);
                        palette.add(s);
                    }
                    if (n == last) {
                        run++;
                    } else {
                        write(runs, run, last);
                        run = 1;
                        last = n;
                    }
                    BlockEntity has = s.hasBlockEntity() ? level.getBlockEntity(p) : null;
                    if (has != null) {
                        CompoundTag tag = has.saveWithFullMetadata(level.registryAccess());
                        tag.putInt("x", x - at.getX());
                        tag.putInt("y", y - at.getY());
                        tag.putInt("z", z - at.getZ());
                        kept.add(tag);
                    }
                }
            }
        }
        write(runs, run, last);
        if (palette.size() > 65000) {
            return "There are too many different blocks in it";
        }
        CompoundTag out = new CompoundTag();
        out.putInt("format", 1);
        out.putString("title", title);
        out.putString("by", by);
        out.putInt("reach", reach);
        out.putInt("wide", wide);
        out.putInt("tall", tall);
        out.putInt("middle", at.getY() - low);
        out.putString("biome", level.getBiome(at).unwrapKey().map(k -> k.identifier().toString()).orElse("minecraft:plains"));
        ListTag states = new ListTag();
        palette.forEach(s -> states.add(NbtUtils.writeBlockState(s)));
        out.put("palette", states);
        out.putByteArray("cells", runs.toByteArray());
        out.put("kept", kept);
        ListTag things = new ListTag();
        for (Thing t : stands(level, at, reach)) {
            things.add(write(t));
        }
        out.put("things", things);
        String id = id(title);
        if (OWN.contains(id)) {
            return "There is a map of that name already";
        }
        try {
            Files.createDirectories(folder());
            Path file = folder().resolve(id + ENDS), part = folder().resolve(id + ".part");
            NbtIo.writeCompressed(out, part);
            Files.move(part, file, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            Halo3Mod.LOGGER.error("The map {} cannot be saved", id, e);
            return "The file could not be written";
        }
        READ.remove(id);
        return null;
    }

    /** Everything of Halo's in it, marks and all, from its middle. */
    private static List<Thing> stands(ServerLevel level, BlockPos at, int reach) {
        List<Thing> out = new ArrayList<>();
        Vec3 middle = Vec3.atBottomCenterOf(at);
        AABB box = new AABB(at).inflate(reach, 0, reach).setMinY(at.getY() - BELOW).setMaxY(at.getY() + ABOVE);
        for (Entity e : level.getEntities((Entity) null, box, e -> true)) {
            Vec3 there = e.position().subtract(middle);
            switch (e) {
                case HaloProp prop when prop.use().startsWith(Stake.USE) -> {
                    Stake stake = Stake.of(prop);
                    if (stake != null) {
                        out.addAll(stake.things(there, prop.turn()));
                    }
                }
                case HaloProp prop -> out.add(new Thing(prop.what().replaceFirst("^map:", ""), "crates", there, new Quaternionf(prop.turn()), 1.0f,
                        prop.look().contains("@") ? prop.look().substring(prop.look().indexOf('@') + 1) : "", 0, 0, 8, 0, 0, 0, 0, 0, 0, 0, 0.0f, 0.0f, 0.0f, 0.0f, null));
                case HaloGroundWeaponEntity gun -> lies(out, gun.getItem(), there, gun.getYRot());
                case net.minecraft.world.entity.item.ItemEntity item -> lies(out, item.getItem(), there, item.getYRot());
                case HaloVehicleEntity v when v.carrier() == null -> out.add(thing("vehicle:" + v.vehicleId(), "vehicles", there, turn(v.getYRot()), strong(v.vehicleId()) ? 180 : 60));
                case dev.halo3mc.scarab.HaloScarab scarab -> out.add(thing("scarab", "giants", there, turn(scarab.getYRot()), 0));
                default -> { }
            }
        }
        return out;
    }

    private static boolean strong(String vehicle) {
        return List.of("banshee", "wraith", "scorpion", "hornet").contains(vehicle);
    }

    private static void lies(List<Thing> out, net.minecraft.world.item.ItemStack stack, Vec3 at, float yaw) {
        String id = BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath();
        if (HaloWeapons.get(id) == stack.getItem()) {
            boolean gun = HaloWeapons.weaponItem(id) != null, best = List.of("sniper_rifle", "beam_rifle", "rocket_launcher", "spartan_laser", "fuel_rod_gun", "energy_sword", "gravity_hammer", "missile_pod",
                    "flamethrower").contains(id);
            out.add(thing("item:" + id, gun ? "weapons" : "equipment", at.add(0.0, 0.2, 0.0), turn(yaw), best ? 150 : gun ? 30 : 20));
        }
    }

    static Quaternionf turn(float yaw) {
        return new Quaternionf().rotationY((float) Math.toRadians(180.0f - yaw));
    }

    static Thing thing(String what, String kind, Vec3 at, Quaternionf turn, int every) {
        return new Thing(what, kind, at, turn, 1.0f, "", 0, 0, 8, 0, 0, 0, every, 60, 0, 0, 0.0f, 0.0f, 0.0f, 0.0f, null);
    }

    /** The same thing, so much farther on. */
    static Thing moved(Thing t, Vec3 by) {
        return new Thing(t.what(), t.kind(), t.at().add(by), t.turn(), t.size(), t.variant(), t.games(), t.even(), t.team(), t.order(), t.least(), t.most(), t.every(), t.gone(), t.channel(), t.shape(), t.wide(),
                t.deep(), t.up(), t.down(), t.called());
    }

    // ------------------------------------------------------------------ the file

    private static void write(ByteArrayOutputStream out, int run, int what) {
        if (run > 0) {
            number(out, run);
            number(out, what);
        }
    }

    private static void number(ByteArrayOutputStream out, int n) {
        while (n > 127) {
            out.write(n & 127 | 128);
            n >>>= 7;
        }
        out.write(n);
    }

    private static int number(ByteArrayInputStream in) {
        int n = 0;
        for (int shift = 0; ; shift += 7) {
            int b = in.read();
            if (b < 0) {
                throw new IllegalStateException("it ends in the middle");
            }
            n |= (b & 127) << shift;
            if (b < 128) {
                return n;
            }
        }
    }

    private static CompoundTag write(Thing t) {
        CompoundTag o = new CompoundTag();
        o.putString("what", t.what());
        o.putString("kind", t.kind());
        o.putDouble("x", t.at().x);
        o.putDouble("y", t.at().y);
        o.putDouble("z", t.at().z);
        Quaternionfc q = t.turn();
        o.putFloat("qx", q.x());
        o.putFloat("qy", q.y());
        o.putFloat("qz", q.z());
        o.putFloat("qw", q.w());
        o.putString("variant", t.variant());
        for (Map.Entry<String, Integer> e : Map.of("games", t.games(), "even", t.even(), "team", t.team(), "order", t.order(), "every", t.every(), "gone", t.gone(), "shape", t.shape()).entrySet()) {
            o.putInt(e.getKey(), e.getValue());
        }
        for (Map.Entry<String, Float> e : Map.of("wide", t.wide(), "deep", t.deep(), "up", t.up(), "down", t.down()).entrySet()) {
            o.putFloat(e.getKey(), e.getValue());
        }
        return o;
    }

    private static Thing thing(CompoundTag o) {
        return new Thing(o.getStringOr("what", ""), o.getStringOr("kind", ""), new Vec3(o.getDoubleOr("x", 0), o.getDoubleOr("y", 0), o.getDoubleOr("z", 0)),
                new Quaternionf(o.getFloatOr("qx", 0), o.getFloatOr("qy", 0), o.getFloatOr("qz", 0), o.getFloatOr("qw", 1)), 1.0f, o.getStringOr("variant", ""), o.getIntOr("games", 0), o.getIntOr("even", 0),
                o.getIntOr("team", 8), o.getIntOr("order", 0), 0, 0, o.getIntOr("every", 0), o.getIntOr("gone", 0), 0, o.getIntOr("shape", 0), o.getFloatOr("wide", 0), o.getFloatOr("deep", 0), o.getFloatOr("up", 0),
                o.getFloatOr("down", 0), null);
    }

    private static Build read(String id, CompoundTag in) {
        HolderGetter<Block> blocks = BuiltInRegistries.BLOCK;
        ListTag states = in.getListOrEmpty("palette");
        BlockState[] palette = new BlockState[states.size()];
        for (int i = 0; i < palette.length; i++) {
            palette[i] = NbtUtils.readBlockState(blocks, states.getCompoundOrEmpty(i));
        }
        int wide = in.getIntOr("wide", 0), tall = in.getIntOr("tall", 0);
        if (wide <= 0 || tall <= 0 || (long) wide * wide * tall > 60_000_000L) {
            throw new IllegalStateException("no map has " + wide + " by " + tall + " blocks");
        }
        short[] cells = new short[wide * wide * tall];
        ByteArrayInputStream runs = new ByteArrayInputStream(in.getByteArray("cells").orElse(new byte[0]));
        for (int at = 0; at < cells.length; ) {
            int run = number(runs), what = number(runs);
            java.util.Arrays.fill(cells, at, at += run, (short) what);
        }
        Build b = new Build(id, in.getStringOr("title", id), in.getStringOr("by", ""), in.getIntOr("reach", 40), wide, tall, in.getIntOr("middle", 0), palette, cells, in.getStringOr("biome", "minecraft:plains"));
        for (var t : in.getListOrEmpty("kept")) {
            CompoundTag tag = (CompoundTag) t;
            b.kept.put(new BlockPos(tag.getIntOr("x", 0), tag.getIntOr("y", 0), tag.getIntOr("z", 0)), tag);
        }
        for (var t : in.getListOrEmpty("things")) {
            b.things.add(thing((CompoundTag) t));
        }
        return b;
    }
}
