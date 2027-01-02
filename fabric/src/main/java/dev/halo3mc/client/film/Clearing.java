package dev.halo3mc.client.film;

import dev.halo3mc.client.film.act.Screenplay;
import dev.halo3mc.client.film.act.Troupe;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.Mth;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Quaternionf;
import org.joml.Vector3f;

/**
 * Makes room for a scene that plays out in the world. It is gone through once in the dark, before anybody sees it, and whatever hill, tree or tall grass
 * somebody would walk into, or would stand between the camera and him, is not shown while it plays. Nothing of it happens to the world itself, and
 * nothing that anybody has built goes. So a script may have anybody go anywhere.
 */
final class Clearing {
    private static final double STEP = 1.0 / 12.0;
    private final Film film;
    private final Reel.Scene scene;
    private final Set<Long> walked = new HashSet<>(), way = new HashSet<>();
    private double t;
    private boolean done;
    /** What is not shown just now, and where. */
    private final Map<BlockPos, BlockState> gone = new HashMap<>();
    private ClientLevel where;

    Clearing(Film film, Reel.Scene scene) {
        this.film = film;
        this.scene = scene;
        scene.line().forget();
    }

    /** Goes on with it for a while. @return whether it is through */
    boolean goes(long nanos) {
        long from = System.nanoTime();
        double end = scene.frames() / Reel.RATE;
        while (!done && System.nanoTime() - from < nanos) {
            look(t);
            t += STEP;
            if (t > end) {
                done = true;
                scene.line().forget();
            }
        }
        return done;
    }

    private void look(double t) {
        Troupe troupe = scene.troupe();
        troupe.at(t, film::stageGround);
        for (Troupe.Part p : troupe.parts) {
            if (p.bones == null || p.flesh == null || !p.flesh.whole() || !p.here(t)) {
                continue;
            }
            Vector3f at = p.stands();
            float floor = film.stageGround(at.x, at.z), size = p.size();
            if (Float.isNaN(floor)) {
                continue;
            }
            Vec3 w = film.world(new Vector3f(at.x, at.y + floor, at.z));
            double r = 0.46 * Math.max(0.8, size);
            // What he stands on stays, and a step of one block is a step.
            for (int x = Mth.floor(w.x - r); x <= Mth.floor(w.x + r); x++) {
                for (int z = Mth.floor(w.z - r); z <= Mth.floor(w.z + r); z++) {
                    double ground = film.floorAt(x, z);
                    walked.add(BlockPos.asLong(x, (int) Math.ceil(ground) - 1, z));
                    for (int y = Mth.floor(w.y + 1.02); y <= Mth.floor(w.y + 2.25 * size); y++) {
                        way.add(BlockPos.asLong(x, y, z));
                    }
                }
            }
        }
        double before = 0.0;
        Reel.Shot shot = null;
        for (Reel.Shot s : scene.shots()) {
            shot = s;
            if (t < before + s.frames() / Reel.RATE) {
                break;
            }
            before += s.frames() / Reel.RATE;
        }
        if (shot == null || !(shot.eye() instanceof Screenplay.Eyes eyes)) {
            return;
        }
        Vector3f at = new Vector3f();
        Quaternionf turn = new Quaternionf();
        eyes.lens().at(eyes.since() + Math.min(t - before, shot.frames() / Reel.RATE), scene.line(), this::made, film::stageGround, at, turn);
        ball(at, 0.55);
        // Everybody who is in the picture and not far off is to be seen, and whatever it looks at.
        Vector3f ahead = turn.transform(new Vector3f(0.0f, 0.0f, -1.0f)), goal = eyes.lens().spot(at);
        if (goal != null) {
            free(at, goal);
        }
        for (Troupe.Part p : troupe.parts) {
            if (p.bones == null || p.flesh == null || !p.here(t)) {
                continue;
            }
            Vector3f by = new Vector3f(p.eyes()).sub(at);
            float far = by.length();
            if (!eyes.lens().sees().contains(p.number) && (far > 22.0f || far > 0.5f && by.dot(ahead) / far < 0.87f)) {
                continue;
            }
            free(at, new Vector3f(p.eyes()).add(0.0f, 0.05f, 0.0f));
            free(at, new Vector3f(p.eyes()).add(0.0f, -0.8f * p.size(), 0.0f));
        }
    }

    private void free(Vector3f at, Vector3f to) {
        Vector3f by = new Vector3f(to).sub(at);
        float far = by.length();
        for (float k = 0.3f; far < 48.0f && k < far - 0.3f; k += 0.35f) {
            ball(new Vector3f(by).mul(k / far).add(at), k < 2.0f ? 0.30 : 0.16);
        }
    }

    private void ball(Vector3f at, double r) {
        Vec3 w = film.world(at);
        for (int x = Mth.floor(w.x - r); x <= Mth.floor(w.x + r); x++) {
            for (int y = Mth.floor(w.y - r); y <= Mth.floor(w.y + r); y++) {
                for (int z = Mth.floor(w.z - r); z <= Mth.floor(w.z + r); z++) {
                    way.add(BlockPos.asLong(x, y, z));
                }
            }
        }
    }

    /** How much of a way is free when nothing counts but what somebody has built. */
    private float made(Vector3f from, Vector3f to) {
        ClientLevel level = Minecraft.getInstance().level;
        float far = from.distance(to);
        BlockPos.MutableBlockPos at = new BlockPos.MutableBlockPos();
        for (float k = 0.2f; level != null && k < far; k += 0.2f) {
            Vec3 w = film.world(new Vector3f(to).sub(from).mul(k / far).add(from));
            BlockState s = level.getBlockState(at.set(Mth.floor(w.x), Mth.floor(w.y), Mth.floor(w.z)));
            if (!s.isAir() && !wild(s) && !s.getCollisionShape(level, at).isEmpty()) {
                return Math.max(k - 0.2f, 0.0f) / far;
            }
        }
        return 1.0f;
    }

    private static boolean wild(BlockState s) {
        return s.canBeReplaced() || s.is(BlockTags.BASE_STONE_OVERWORLD) || s.is(BlockTags.SUBSTRATE_OVERWORLD) || s.is(BlockTags.TERRACOTTA) || s.is(BlockTags.LOGS) || s.is(BlockTags.LEAVES) || s.is(BlockTags.SNOW) || s.is(BlockTags.ICE)
                || s.is(BlockTags.SAND) || s.is(BlockTags.DIRT) || s.is(Blocks.GRAVEL) || s.is(Blocks.CACTUS) || s.is(Blocks.SUGAR_CANE) || s.is(Blocks.BAMBOO) || dev.halo3mc.frontier.SitePiece.grown(s);
    }

    /** Has it gone when the scene begins. */
    void begins() {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null) {
            return;
        }
        where = level;
        way.removeAll(walked);
        for (long p : way) {
            BlockPos at = BlockPos.of(p);
            BlockState s = level.getBlockState(at);
            if (!s.isAir() && s.getFluidState().isEmpty() && wild(s)) {
                gone.put(at, s);
                level.setBlock(at, Blocks.AIR.defaultBlockState(), Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
            }
        }
        dev.halo3mc.Halo3Mod.LOGGER.info("Scene {}: {} blocks are not shown", scene.name(), gone.size());
    }

    /** Everything is there again. */
    void back() {
        ClientLevel level = Minecraft.getInstance().level;
        if (level != null && level == where) {
            gone.forEach((at, s) -> {
                if (level.getBlockState(at).isAir()) {
                    level.setBlock(at, s, Block.UPDATE_CLIENTS | Block.UPDATE_KNOWN_SHAPE);
                }
            });
        }
        gone.clear();
        where = null;
    }
}
