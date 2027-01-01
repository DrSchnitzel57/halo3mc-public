package dev.halo3mc.frontier;

import dev.halo3mc.arena.Form;
import dev.halo3mc.arena.HaloBlock;
import dev.halo3mc.arena.HaloProp;
import dev.halo3mc.arms.Shots;
import dev.halo3mc.combat.HaloWeapons;
import dev.halo3mc.entity.HaloMobEntity;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;

/** Where the Flood has settled: flesh over the ground, and sacks that burst when somebody comes near or shoots at them. */
public final class Nests {
    private static final String SACK = "halo3mc.sack";
    private static final String BURSTS = "objects/characters/floodcarrier/fx/body_destroyed";
    /** So near a sack does not wait any longer, and how many come out of one. */
    private static final double NEAR = 5.0;
    private static final int INSIDE = 3;
    /** Over so many blocks the picture of the growth reaches, as {@code halo_blocks.json} says. */
    private static final int STAR = 5;
    private static HaloBlock flesh, growth;

    private Nests() {
    }

    // ------------------------------------------------------------------ the ground

    /** How high the flesh lies over the evened ground at a corner of blocks. @param far from the middle, 1 where the place ends */
    private static float high(int seed, int x, int z, float far, float rim) {
        // Its rim runs out into the ground.
        float deep = Math.clamp((rim - far) * 3.0f, 0.0f, 1.0f);
        deep = deep * deep * (3.0f - 2.0f * deep);
        float round = Math.clamp(1.0f - far * 1.5f, 0.0f, 1.0f), bumps = SitePiece.noise(seed + 3, x / 5.5f, z / 5.5f), small = SitePiece.noise(seed + 11, x / 2.6f, z / 2.6f);
        return deep * (round * round * (3.0f - 2.0f * round) * 4.6f + Math.max(0.0f, bumps - 0.5f) * 7.0f * Math.max(0.0f, 1.0f - far) + 0.35f + small * 0.45f);
    }

    /** How far out it has grown in this direction. */
    private static float rim(int seed, float x, float z) {
        return 0.60f + SitePiece.noise(seed + 29, x / 4.6f, z / 4.6f) * 0.44f;
    }

    /** It has settled there: lays it over the ground, whose steps it evens out, and puts up what grows from it. */
    static void settle(ServerLevel level, BlockPos middle) {
        ground(level, middle);
        var random = level.getRandom();
        double first = random.nextDouble() * Math.PI * 2.0;
        for (int i = 0; i < 9; i++) {
            // In its ships they hang from above; here they reach up.
            boolean large = i < 3;
            double a = first + i * 2.4, far = large ? 3.5 + i * 2.2 : 5.0 + random.nextDouble() * 9.0;
            double x = middle.getX() + 0.5 + Math.cos(a) * far, z = middle.getZ() + 0.5 + Math.sin(a) * far;
            HaloProp p = HaloProp.set(level, "map:objects/levels/solo/060_floodship/flood_danglers/" + (large ? "large_dangler/large_dangler" : i < 6 ? "medium_dangler/medium_dangler" : "small_dangler/small_dangler"),
                    new net.minecraft.world.phys.Vec3(x, Pitch.ground(level, x, z) - 0.6, z), new org.joml.Quaternionf().rotationY((float) (random.nextDouble() * Math.PI * 2.0))
                            .rotateX((float) Math.PI + (random.nextFloat() - 0.5f) * 0.5f).rotateZ((random.nextFloat() - 0.5f) * 0.5f), -1);
            if (p != null) {
                p.addTag(GROWS);
            }
        }
    }

    private static final String GROWS = "halo3mc_nest_grows";

    static void ground(ServerLevel level, BlockPos middle) {
        if (flesh == null) {
            flesh = HaloBlock.ALL.stream().filter(b -> b.name.equals("flood_flesh")).findFirst().orElseThrow();
            growth = HaloBlock.ALL.stream().filter(b -> b.name.equals("flood_growth")).findFirst().orElseThrow();
        }
        int seed = middle.getX() * 31 + middle.getZ() * 17, half = SitePiece.HALF, more = 4, wide = half * 2 + 1 + more * 2;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        int[] top = new int[wide * wide];
        float[] even = new float[wide * wide];
        for (int i = 0; i < top.length; i++) {
            int x = middle.getX() - half - more + i % wide, z = middle.getZ() - half - more + i / wide;
            int y = level.getHeight(net.minecraft.world.level.levelgen.Heightmap.Types.WORLD_SURFACE, x, z) - 1;
            while (y > level.getMinY() && (SitePiece.grown(level.getBlockState(at.set(x, y, z))) || level.getBlockState(at).getBlock() == flesh || level.getBlockState(at).getBlock() == growth)) {
                y--;
            }
            top[i] = y;
            even[i] = y + 1;
        }
        for (int pass = 0; pass < 5; pass++) {
            float[] next = even.clone();
            for (int z = 1; z < wide - 1; z++) {
                for (int x = 1; x < wide - 1; x++) {
                    float sum = 0.0f;
                    for (int k = 0; k < 9; k++) {
                        sum += even[(z + k / 3 - 1) * wide + x + k % 3 - 1];
                    }
                    next[z * wide + x] = sum / 9.0f;
                }
            }
            even = next;
        }
        for (int z = more; z < wide - more; z++) {
            for (int x = more; x < wide - more; x++) {
                int px = middle.getX() - half - more + x, pz = middle.getZ() - half - more + z, y = top[z * wide + x];
                float far = (float) Math.hypot(x - half - more, z - half - more) / half, rim = rim(seed, px + 0.5f, pz + 0.5f);
                // Beyond the rim it only creeps, in veins.
                if (far > rim && (far > rim + 0.22f || SitePiece.noise(seed + 53, px / 1.9f, pz / 1.9f) < 0.62f) || !level.getBlockState(at.set(px, y, pz)).getFluidState().isEmpty()) {
                    continue;
                }
                // What grew there is gone.
                for (int up = y + 1; up < y + 24 && far < rim; up++) {
                    if (!level.getBlockState(at.setY(up)).isAir() && SitePiece.grown(level.getBlockState(at))) {
                        level.setBlock(at, net.minecraft.world.level.block.Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS);
                    }
                }
                // A whole star of growth lies on five by five blocks.
                boolean old = SitePiece.noise(seed + 41, Math.floorDiv(px, STAR) * 7.3f, Math.floorDiv(pz, STAR) * 7.3f) > 0.66f;
                HaloBlock of = old ? growth : flesh;
                level.setBlock(at.setY(y), of.with(Form.FULL), Block.UPDATE_CLIENTS);
                if (far > rim) {
                    continue;
                }
                float[] corners = new float[4];
                for (int i = 0; i < 4; i++) {
                    int cx = x + (i & 1), cz = z + (i >> 1);
                    float ground = (even[cz * wide + cx] + even[cz * wide + cx - 1] + even[(cz - 1) * wide + cx] + even[(cz - 1) * wide + cx - 1]) * 0.25f;
                    float away = (float) Math.hypot(cx - 0.5 - half - more, cz - 0.5 - half - more) / half;
                    corners[i] = ground + high(seed, px + (i & 1), pz + (i >> 1), away, rim(seed, px + (i & 1), pz + (i >> 1))) - (y + 1);
                }
                for (int up = 0; up < 9; up++) {
                    int[] deep = new int[4];
                    int all = 0;
                    for (int i = 0; i < 4; i++) {
                        deep[i] = Math.clamp(Math.round((corners[i] - up) * 4.0f), 0, 4);
                        all += deep[i];
                    }
                    if (all < 2 || !level.getBlockState(at.set(px, y + 1 + up, pz)).canBeReplaced()) {
                        break;
                    }
                    level.setBlock(at, of.with(all == 16 ? Form.FULL : Form.lean(0, deep[0], deep[1], deep[2], deep[3])), Block.UPDATE_CLIENTS);
                }
            }
        }
    }

    // ------------------------------------------------------------------ the sacks

    static void dress(List<Entity> props) {
        for (Entity e : props) {
            if (e instanceof HaloProp p && p.what().contains("/floodball_pulsing")) {
                p.addTag(SACK);
            }
        }
    }

    private static List<HaloProp> sacks(ServerLevel level, Site s) {
        return level.getEntitiesOfClass(HaloProp.class, AABB.ofSize(s.at(), 60.0, 40.0, 60.0), p -> p.entityTags().contains(SACK));
    }

    /** @return how many have not burst yet */
    static int tick(ServerLevel level, Site s, List<ServerPlayer> all) {
        List<HaloProp> left = sacks(level, s);
        for (HaloProp p : left) {
            if (all.stream().anyMatch(o -> !o.isCreative() && !o.isSpectator() && o.distanceToSqr(p) < NEAR * NEAR)) {
                burst(level, p);
                return left.size() - 1; // one after the other
            }
        }
        return left.size();
    }

    /** What was in it is out. @return whether it was one */
    public static boolean burst(ServerLevel level, HaloProp sack) {
        if (!sack.entityTags().contains(SACK) || sack.isRemoved()) {
            return false;
        }
        Vec3 at = sack.position().add(0.0, 0.6, 0.0);
        Shots.of(level).show(BURSTS, sack, at, new Vec3(0.0, 1.0, 0.0), Vec3.ZERO);
        sack.discard();
        if (level.getDifficulty() == net.minecraft.world.Difficulty.PEACEFUL) {
            return true;
        }
        Site s = Frontier.of(level).nearest(at, 60.0, x -> x.kind == Kind.NEST);
        for (int i = 0; i < INSIDE; i++) {
            double a = level.getRandom().nextDouble() * Math.PI * 2.0;
            HaloMobEntity form = HaloWeapons.spawnFaction(level, "flood_infection", at.add(Math.cos(a) * 0.5, 0.2, Math.sin(a) * 0.5));
            if (form != null) {
                form.setDeltaMovement(Math.cos(a) * 0.22, 0.32, Math.sin(a) * 0.22);
                if (s != null) {
                    s.foes.add(form.getUUID());
                    form.bindOverrunSite(s.middle);
                }
            }
        }
        return true;
    }
}
