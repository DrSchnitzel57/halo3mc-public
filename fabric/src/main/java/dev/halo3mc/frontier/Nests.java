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

    /** How high the flesh lies at a corner of blocks. @param far from the middle, 1 where the place ends */
    private static float high(int seed, int x, int z, BlockPos middle) {
        float far = (float) Math.hypot(x - middle.getX(), z - middle.getZ()) / SitePiece.HALF;
        // Its rim runs out into the ground.
        float rim = Math.clamp((rim(seed, x, z) - far) * 7.0f, 0.0f, 1.0f);
        float bumps = SitePiece.noise(seed + 3, x / 4.2f, z / 4.2f), small = SitePiece.noise(seed + 11, x / 2.1f, z / 2.1f);
        return rim * (Math.max(0.0f, 1.0f - far * far * 9.0f) * 2.4f + Math.max(0.0f, bumps - 0.52f) * 5.5f * Math.max(0.0f, 0.95f - far) + (small - 0.35f) * 0.6f);
    }

    /** How far out it has grown in this direction. */
    private static float rim(int seed, float x, float z) {
        return 0.62f + SitePiece.noise(seed + 29, x / 3.4f, z / 3.4f) * 0.42f;
    }

    /** Lays the flesh over one column of the ground. @param y how high the ground is there */
    static void ground(LevelAccessor level, BlockPos middle, int x, int y, int z) {
        if (flesh == null) {
            flesh = HaloBlock.ALL.stream().filter(b -> b.name.equals("flood_flesh")).findFirst().orElseThrow();
            growth = HaloBlock.ALL.stream().filter(b -> b.name.equals("flood_growth")).findFirst().orElseThrow();
        }
        int seed = middle.getX() * 31 + middle.getZ() * 17;
        float far = (float) Math.hypot(x + 0.5 - middle.getX(), z + 0.5 - middle.getZ()) / SitePiece.HALF;
        if (far > rim(seed, x + 0.5f, z + 0.5f)) {
            return;
        }
        // A whole star of growth lies on five by five blocks.
        boolean old = SitePiece.noise(seed + 41, Math.floorDiv(x, STAR) * 7.3f, Math.floorDiv(z, STAR) * 7.3f) > 0.66f;
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos(x, y, z);
        level.setBlock(at, (old ? growth : flesh).with(Form.FULL), Block.UPDATE_CLIENTS);
        float[] corners = {high(seed, x, z, middle), high(seed, x + 1, z, middle), high(seed, x, z + 1, middle), high(seed, x + 1, z + 1, middle)};
        for (int up = 0; up < 5; up++) {
            int[] deep = new int[4];
            int all = 0;
            for (int i = 0; i < 4; i++) {
                deep[i] = Math.clamp(Math.round((corners[i] - up) * 4.0f), 0, 4);
                all += deep[i];
            }
            if (all < 2 || !level.getBlockState(at.set(x, y + 1 + up, z)).canBeReplaced()) {
                return;
            }
            level.setBlock(at, (old ? growth : flesh).with(Form.lean(0, deep[0], deep[1], deep[2], deep[3])), Block.UPDATE_CLIENTS);
        }
    }

    /** The same for all of one that somebody has put up. */
    static void ground(ServerLevel level, BlockPos middle) {
        for (int x = -SitePiece.HALF; x <= SitePiece.HALF; x++) {
            for (int z = -SitePiece.HALF; z <= SitePiece.HALF; z++) {
                int px = middle.getX() + x, pz = middle.getZ() + z;
                ground(level, middle, px, (int) Math.round(Pitch.ground(level, px + 0.5, pz + 0.5)) - 1, pz);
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
