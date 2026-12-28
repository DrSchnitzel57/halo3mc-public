package dev.halo3mc.client.map;

import dev.halo3mc.arena.Form;
import dev.halo3mc.arena.HaloBlock;
import dev.halo3mc.arena.MapGround;
import dev.halo3mc.arena.Terrain;
import dev.halo3mc.client.model.BlockMaterials;
import it.unimi.dsi.fastutil.ints.IntArrayList;
import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongLinkedOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.util.Util;
import net.minecraft.world.level.LightLayer;
import java.util.concurrent.CompletableFuture;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;

/**
 * How Halo blocks look: Halo's own materials on every face that shows, in the light the world has there. In one of
 * Halo's maps most faces wear what Bungie made for that very spot, which {@code MapLook} draws; here is the rest.
 */
public final class BlockLook {
    private final ClientLevel level;
    private final Long2ObjectOpenHashMap<BlockMaterials.Section> sections = new Long2ObjectOpenHashMap<>();
    private final LongLinkedOpenHashSet stale = new LongLinkedOpenHashSet();
    /** Sections in or beside which a block is another than it was at first. */
    private final it.unimi.dsi.fastutil.longs.LongOpenHashSet changed = new it.unimi.dsi.fastutil.longs.LongOpenHashSet();
    /** Faces of a map without a picture, by section: number of the block and its face. */
    private Long2ObjectOpenHashMap<IntArrayList> plain;
    private MapGround plainOf;
    // What the section being built looks like, with one block more all around.
    private static final int WIDE = 18;
    private final BlockState[] states = new BlockState[WIDE * WIDE * WIDE];
    private final byte[] lamps = new byte[states.length];
    private final byte[] skies = new byte[states.length];
    private final BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();

    BlockLook(ClientLevel level) {
        this.level = level;
    }

    ClientLevel level() {
        return level;
    }

    // ------------------------------------------------------------------ what has changed

    /** A block is another. That is seen to before what has only come into view. */
    void stale(int x, int y, int z) {
        boolean converted = Terrain.mapOf(level) != null;
        for (int sx = (x - 1) >> 4; sx <= (x + 1) >> 4; sx++) {
            for (int sz = (z - 1) >> 4; sz <= (z + 1) >> 4; sz++) {
                for (int sy = (y - 1) >> 4; sy <= (y + 1) >> 4; sy++) {
                    long key = SectionPos.asLong(sx, sy, sz);
                    if (converted) {
                        changed.add(key);
                    } else if (!needsMesh(key, sx, sy, sz)) {
                        continue;
                    }
                    stale.addAndMoveToFirst(key);
                }
            }
        }
    }

    private boolean needsMesh(long key, int x, int y, int z) {
        // Queue existing meshes even after their last Halo block was removed.
        if (sections.containsKey(key)) return true;
        LevelChunk chunk = level.getChunkSource().getChunkNow(x, z);
        if (chunk == null) return false;
        int row = chunk.getSectionIndexFromSectionY(y);
        return row >= 0 && row < chunk.getSectionsCount() && chunk.getSection(row).maybeHas(b -> b.getBlock() instanceof HaloBlock);
    }

    void staleSection(int x, int y, int z) {
        long key = SectionPos.asLong(x, y, z);
        if (Terrain.mapOf(level) != null || needsMesh(key, x, y, z)) {
            stale.add(key);
        }
    }

    void loaded(LevelChunk chunk) {
        for (int i = 0; i < chunk.getSectionsCount(); i++) {
            LevelChunkSection s = chunk.getSection(i);
            if (!s.hasOnlyAir() && s.maybeHas(b -> b.getBlock() instanceof HaloBlock)) {
                stale.add(SectionPos.asLong(chunk.getPos().x(), chunk.getSectionYFromSectionIndex(i), chunk.getPos().z()));
            }
        }
    }

    void unloaded(int x, int z) {
        for (int y = level.getMinSectionY(); y <= level.getMaxSectionY(); y++) {
            drop(SectionPos.asLong(x, y, z));
        }
    }

    private void drop(long key) {
        stale.remove(key);
        changed.remove(key);
        BlockMaterials.Section old = sections.remove(key);
        if (old != null) {
            old.close();
        }
    }

    void close() {
        sections.values().forEach(BlockMaterials.Section::close);
        sections.clear();
        stale.clear();
        changed.clear();
    }

    Iterable<BlockMaterials.Section> sections() {
        return sections.values();
    }

    /** Builds what has changed, for no longer than this many nanoseconds. */
    void work(long most) {
        if (stale.isEmpty()) {
            return;
        }
        MapGround map = Terrain.mapOf(level);
        if (map != plainOf) {
            plainOf = map;
            plain = null;
            sorting = map == null ? null : CompletableFuture.supplyAsync(() -> sorted(map), Util.backgroundExecutor());
        }
        if (sorting != null) {
            // A level has millions of them.
            if (!sorting.isDone()) {
                return;
            }
            plain = sorting.join();
            sorting = null;
        }
        long start = System.nanoTime();
        while (!stale.isEmpty() && System.nanoTime() - start < most) {
            long key = stale.removeFirstLong();
            BlockMaterials.Corners made = build(SectionPos.x(key), SectionPos.y(key), SectionPos.z(key), map);
            BlockMaterials.Section old = sections.remove(key);
            if (old != null) {
                old.close();
            }
            if (made != null && !made.isEmpty()) {
                sections.put(key, new BlockMaterials.Section(SectionPos.x(key) << 4, SectionPos.y(key) << 4, SectionPos.z(key) << 4, made));
            }
        }
    }

    private CompletableFuture<Long2ObjectOpenHashMap<IntArrayList>> sorting;

    private static Long2ObjectOpenHashMap<IntArrayList> sorted(MapGround map) {
        Long2ObjectOpenHashMap<IntArrayList> out = new Long2ObjectOpenHashMap<>();
        for (int i = 0; i < map.plainBlocks.length; i++) {
            int x = BlockPos.getX(map.plainBlocks[i]), y = BlockPos.getY(map.plainBlocks[i]), z = BlockPos.getZ(map.plainBlocks[i]);
            IntArrayList to = out.computeIfAbsent(SectionPos.asLong(x >> 4, y >> 4, z >> 4), k -> new IntArrayList());
            to.add((y & 15) << 8 | (z & 15) << 4 | x & 15);
            to.add(map.plainFaces[i]);
        }
        return out;
    }

    // ------------------------------------------------------------------ building

    private static int index(int x, int y, int z) {
        return ((y + 1) * WIDE + z + 1) * WIDE + x + 1;
    }

    private BlockMaterials.Corners build(int sx, int sy, int sz, MapGround map) {
        LevelChunk chunk = level.getChunkSource().getChunkNow(sx, sz);
        int row = chunk == null ? -1 : chunk.getSectionIndexFromSectionY(sy);
        if (row < 0 || row >= chunk.getSectionsCount()) {
            return null;
        }
        LevelChunkSection section = chunk.getSection(row);
        if (section.hasOnlyAir() || !section.maybeHas(b -> b.getBlock() instanceof HaloBlock)) {
            return null;
        }
        int ox = sx << 4, oy = sy << 4, oz = sz << 4;
        IntArrayList bare = plain == null ? null : plain.get(SectionPos.asLong(sx, sy, sz));
        // Of what is as Bungie made it nothing is left to draw.
        if (map != null && bare == null && !changed.contains(SectionPos.asLong(sx, sy, sz)) && map.covers(ox, oy, oz) && map.covers(ox + 15, oy + 15, oz + 15)) {
            return null;
        }
        for (int y = -1; y < 17; y++) {
            for (int z = -1; z < 17; z++) {
                for (int x = -1; x < 17; x++) {
                    int i = index(x, y, z);
                    at.set(ox + x, oy + y, oz + z);
                    states[i] = level.getBlockState(at);
                    lamps[i] = (byte) Math.max(level.getBrightness(LightLayer.BLOCK, at), states[i].getLightEmission());
                    skies[i] = (byte) level.getBrightness(LightLayer.SKY, at);
                }
            }
        }
        java.util.BitSet without = null;
        if (bare != null) {
            without = new java.util.BitSet();
            for (int i = 0; i < bare.size(); i += 2) {
                without.set(bare.getInt(i) * 32 + bare.getInt(i + 1));
            }
        }
        BlockMaterials.Corners out = new BlockMaterials.Corners();
        for (int y = 0; y < 16; y++) {
            for (int z = 0; z < 16; z++) {
                for (int x = 0; x < 16; x++) {
                    BlockState state = states[index(x, y, z)];
                    if (!(state.getBlock() instanceof HaloBlock block)) {
                        continue;
                    }
                    Form form = HaloBlock.form(state);
                    boolean own = map != null && map.covers(ox + x, oy + y, oz + z) && !Terrain.at(level).touched(ox + x, oy + y, oz + z);
                    for (int f = 0; f < form.faces.length; f++) {
                        Form.Face face = form.faces[f];
                        if (face.side >= 0 && hidden(states[index(x + dx(face.side), y + dy(face.side), z + dz(face.side))], face)) {
                            continue;
                        }
                        if (own && (without == null || !without.get(((y << 8 | z << 4) | x) * 32 + f))
                                && !(face.side >= 0 && hidden(map.block(ox + x + dx(face.side), oy + y + dy(face.side), oz + z + dz(face.side)), face))) {
                            continue; // Bungie's own surface lies here
                        }
                        face(out, block, face, x, y, z, ox, oy, oz);
                    }
                }
            }
        }
        return out;
    }

    private static boolean hidden(BlockState beside, Form.Face face) {
        return beside != null && (beside.getBlock() instanceof HaloBlock ? HaloBlock.form(beside).hides(opposite(face.side), face) : beside.isSolidRender());
    }

    private static int opposite(int side) {
        return side ^ 1;
    }

    private static int dx(int side) {
        return side == 4 ? -1 : side == 5 ? 1 : 0;
    }

    private static int dy(int side) {
        return side == 0 ? -1 : side == 1 ? 1 : 0;
    }

    private static int dz(int side) {
        return side == 2 ? -1 : side == 3 ? 1 : 0;
    }

    /** What is steeper than this is a wall. */
    private static final float SLOPE = 0.2f;
    private final float[] corner = new float[11];

    private void face(BlockMaterials.Corners out, HaloBlock block, Form.Face f, int x, int y, int z, int ox, int oy, int oz) {
        float ax = Math.abs(f.nx), ay = Math.abs(f.ny), az = Math.abs(f.nz);
        int most = ay >= ax && ay >= az ? 1 : ax >= az ? 0 : 2;
        int spread = BlockMaterials.spread(block);
        int n = f.corners.length / 3;
        out.face(block, n);
        for (int i = 0; i < n; i++) {
            BlockMaterials.corner(f, i, x, y, z, ox, oy, oz, spread, corner);
            if (block.soft && f.ny > SLOPE) {
                round(x, y, z, corner);
            }
            int light = light(f, most, x, y, z, f.corners[i * 3], f.corners[i * 3 + 1], f.corners[i * 3 + 2]);
            out.corner(corner, block.soft ? light : light | 255 << 24);
        }
    }

    /** Turns a corner of something soft the way all the faces that meet there look, so that no edges show. */
    private void round(int x, int y, int z, float[] corner) {
        int cx = Math.round(corner[0]), cz = Math.round(corner[2]);
        float nx = 0.0f, ny = 0.0f, nz = 0.0f;
        for (int i = 0; i < 12; i++) {
            int bx = cx - (i & 1), by = y - 1 + i / 4, bz = cz - (i >> 1 & 1);
            if (!(states[index(bx, by, bz)].getBlock() instanceof HaloBlock b) || !b.soft) {
                continue;
            }
            for (Form.Face f : HaloBlock.form(states[index(bx, by, bz)]).faces) {
                for (int k = 0; f.ny > SLOPE && k < f.corners.length; k += 3) {
                    if (Math.abs(bx + f.corners[k] - corner[0]) + Math.abs(by + f.corners[k + 1] - corner[1]) + Math.abs(bz + f.corners[k + 2] - corner[2]) < 0.01f) {
                        nx += f.nx;
                        ny += f.ny;
                        nz += f.nz;
                    }
                }
            }
        }
        float l = (float) Math.sqrt(nx * nx + ny * ny + nz * nz);
        corner[5] = nx / l;
        corner[6] = ny / l;
        corner[7] = nz / l;
    }

    /** Light at a corner: the middle of the four places around it in front of the face, and how open they are. */
    private int light(Form.Face f, int most, int x, int y, int z, float px, float py, float pz) {
        int fx = x, fy = y, fz = z;
        if (f.side >= 0) {
            fx += dx(f.side);
            fy += dy(f.side);
            fz += dz(f.side);
        }
        int a = most == 0 ? 1 : 0, b = most == 2 ? 1 : 2;
        float[] p = {px, py, pz};
        int lamp = 0, sky = 0, open = 0;
        int blocked = 0;
        for (int i = 0; i < 4; i++) {
            int[] c = {fx, fy, fz};
            c[a] += (i & 1) == 0 ? 0 : p[a] < 0.5f ? -1 : 1;
            c[b] += (i & 2) == 0 ? 0 : p[b] < 0.5f ? -1 : 1;
            // Not at the middle of an edge.
            if ((i & 1) != 0 && Math.abs(p[a] - 0.5f) < 0.49f || (i & 2) != 0 && Math.abs(p[b] - 0.5f) < 0.49f) {
                c[a] = a == 0 ? fx : fy;
                c[b] = b == 1 ? fy : fz;
            }
            int k = index(Math.clamp(c[0], -1, 16), Math.clamp(c[1], -1, 16), Math.clamp(c[2], -1, 16));
            BlockState s = states[k];
            if (i > 0 && (s.getBlock() instanceof HaloBlock ? HaloBlock.form(s) == Form.FULL : s.isSolidRender())) {
                blocked++;
                continue;
            }
            lamp += lamps[k];
            sky += skies[k];
            open++;
        }
        lamp = lamp * 16 / open;
        sky = sky * 16 / open;
        int free = 255 - blocked * 52;
        return Math.min(lamp, 240) | Math.min(sky, 240) << 8 | free << 16;
    }
}
