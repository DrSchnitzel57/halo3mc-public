package dev.halo3mc.client.map;

import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import dev.halo3mc.arena.Arenas;
import dev.halo3mc.arena.GroundMessage;
import dev.halo3mc.arena.MapGround;
import dev.halo3mc.arena.Terrain;
import dev.halo3mc.arena.HaloBlock;
import dev.halo3mc.arena.MapThings;
import dev.halo3mc.client.model.BlockMaterials;
import dev.halo3mc.client.model.HaloModelFeature;
import dev.halo3mc.client.model.MapView;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientChunkEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Util;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** What of Halo's makes up the world around the player: his blocks, and the map he is in with its ground and its look. */
public final class Maps {
    private static MapView look;
    /** Something looked at outside of any map, for pictures. */
    private static boolean shown;
    private static String coming = "";
    private static CompletableFuture<MapGround> ground;
    /** What the server said before the ground was there. */
    private static GroundMessage told;
    private static BlockLook blocks;
    private static final BlockMaterials.Drawer DRAWER = new BlockMaterials.Drawer();
    /** What belongs to the map that is drawn. */
    private static MapThings things;
    /** Which of its places the camera is in. */
    private static MapThings.Place here;
    private static MapGlow light;
    private static final Map<String, MapSky> SKIES = new HashMap<>();
    /** What is not to be seen in them just now, by the numbers it has among the things of a level; null before anybody said. */
    private static java.util.Set<Integer> clear;
    /** How often the eye has doubled the light it lets in. */
    private static float eye = Float.NaN;
    /** Whether the last look at the place told anything. */
    private static boolean used;
    private static long blinked;

    private Maps() {
    }

    public static void register() {
        BlockMaterials.register();
        MapSky.register();
        MapEye.register();
        ClientTickEvents.START_CLIENT_TICK.register(mc -> tick(mc.level));
        ClientChunkEvents.CHUNK_LOAD.register((level, chunk) -> {
            Terrain.chunk(level, chunk.getPos().x(), chunk.getPos().z());
            blocks(level).loaded(chunk);
        });
        ClientChunkEvents.CHUNK_UNLOAD.register((level, chunk) -> {
            Terrain.chunk(level, chunk.getPos().x(), chunk.getPos().z());
            blocks(level).unloaded(chunk.getPos().x(), chunk.getPos().z());
        });
        ClientPlayNetworking.registerGlobalReceiver(GroundMessage.TYPE, (message, context) -> {
            ClientLevel level = context.client().level;
            MapGround map = level == null ? null : Terrain.mapOf(level);
            if (map == null || !map.name.equals(message.map())) {
                told = message;
            } else {
                apply(Terrain.at(level), message);
            }
        });
    }

    private static BlockLook blocks(ClientLevel level) {
        if (blocks == null || blocks.level() != level) {
            if (blocks != null) {
                blocks.close();
            }
            blocks = new BlockLook(level);
        }
        return blocks;
    }

    /** A block of the level the player is in has become another. */
    public static void changed(ClientLevel level, BlockPos pos, BlockState before, BlockState after) {
        dev.halo3mc.client.fx.Daylight.changed(level, pos);
        if (before.getBlock() instanceof HaloBlock || after.getBlock() instanceof HaloBlock || before.isSolidRender() != after.isSolidRender()) {
            blocks(level).stale(pos.getX(), pos.getY(), pos.getZ());
        }
    }

    /** The light in a section is another. */
    public static void lit(ClientLevel level, int x, int y, int z) {
        blocks(level).staleSection(x, y, z);
    }

    /** Starts to read a map before anybody is in it. */
    public static void expect(String map) {
        if (!coming.equals(map)) {
            coming = map;
            ground = CompletableFuture.supplyAsync(() -> {
                MapGround g = MapGround.get(map);
                if (g != null) {
                    Terrain.prepare(g);
                }
                return g;
            }, Util.ioPool());
        }
        if (look == null || !look.name.equals(map)) {
            drop();
            things = MapThings.get(map);
            look = new MapView(map, things);
            light = new MapGlow(map, things);
            here = null;
            eye = Float.NaN;
            MapEye.forget();
        }
    }

    private static void tick(ClientLevel level) {
        String map = level == null ? null : Arenas.mapOf(level);
        if (map == null) {
            if (level != null && look != null && !shown) {
                drop();
                coming = "";
                ground = null;
            }
            return;
        }
        shown = false;
        if (Terrain.mapOf(level) != null) {
            return;
        }
        expect(map);
        if (!ground.isDone()) {
            return;
        }
        MapGround own = ground.join();
        if (own == null) {
            return;
        }
        Terrain terrain = Terrain.open(level, own);
        if (told != null && told.map().equals(map)) {
            apply(terrain, told);
        }
        told = null;
    }

    private static void apply(Terrain terrain, GroundMessage message) {
        if (message.whole()) {
            for (long at : terrain.touched().toLongArray()) {
                terrain.touch(BlockPos.getX(at), BlockPos.getY(at), BlockPos.getZ(at), false);
            }
        }
        ClientLevel level = Minecraft.getInstance().level;
        for (long[] some : new long[][] {message.touched(), message.mended()}) {
            for (long at : some) {
                blocks(level).stale(BlockPos.getX(at), BlockPos.getY(at), BlockPos.getZ(at));
            }
        }
        for (long at : message.touched()) {
            terrain.touch(BlockPos.getX(at), BlockPos.getY(at), BlockPos.getZ(at), true);
        }
        for (long at : message.mended()) {
            terrain.touch(BlockPos.getX(at), BlockPos.getY(at), BlockPos.getZ(at), false);
        }
    }

    /** Whether the player is in one of Halo's levels, or on his way in. */
    public static boolean entering() {
        ClientLevel level = Minecraft.getInstance().level;
        return level != null && Arenas.mapOf(level) != null;
    }

    /** Whether it can be walked in and seen as it is to look. */
    public static boolean there() {
        ClientLevel level = Minecraft.getInstance().level;
        if (level == null || look == null || Minecraft.getInstance().player == null
                || !Terrain.arrived(level, Minecraft.getInstance().player.blockPosition())) {
            return false;
        }
        // Without the player's own files there is nothing to wait for.
        return look.failed() || Terrain.mapOf(level) != null && look.whole(Minecraft.getInstance().player.position());
    }

    private static void drop() {
        if (look != null) {
            look.close();
            look = null;
            things = null;
            here = null;
            light = null;
            SKIES.clear();
            clear = null;
        }
        HaloModelFeature.light(null);
    }

    /** In words, for whoever wants to know. */
    public static String said() {
        return look == null ? "" : look.said();
    }

    /** Shows a map around the world's zero, or none. */
    public static void show(String name, float level) {
        shown = !name.isEmpty();
        if (look != null && !look.name.equals(name)) {
            drop();
        }
        if (look == null && shown) {
            look = new MapView(name);
        }
        if (look != null) {
            look.level = level;
        }
    }

    /** Once a picture, before anything of it is drawn. */
    public static void prepare() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        var camera = mc.gameRenderer.mainCamera();
        BlockLook own = blocks(mc.level);
        own.work(3_000_000L);
        DRAWER.prepare(own.sections(), camera.position(), camera.getViewRotationProjectionMatrix(new Matrix4f()),
                (mc.options.getEffectiveRenderDistance() + 1) * 16.0);
        if (look == null) {
            return;
        }
        Vec3 from = camera.position();
        if (!shown && things != null) {
            here = things.place(from.x, from.y, from.z, here);
            look.move(things, here, from, Math.clamp(mc.options.getEffectiveRenderDistance() * 16.0, 96.0, 320.0));
            light.move(from);
        }
        if (!shown) {
            look.level = open(camera);
        }
        look.air = here == null ? null : here.air;
        look.dome = here == null ? null : here.dome;
        look.prepare(from, Vec3.ZERO, camera.getViewRotationProjectionMatrix(new Matrix4f()), Terrain.mapOf(mc.level) == null ? null : Terrain.at(mc.level),
                !shown && !there());
        HaloModelFeature.light(light != null && light.ready() && look.block() != null && !shown ? LIGHT : null);
    }

    /** The world is on the picture, and nothing else yet. */
    public static void seen(RenderTarget target) {
        if (look != null && !shown && here != null && there()) {
            MapEye.look(target, look.level);
        }
    }

    private static final float[] SCRATCH = new float[16];
    /** How bright the skies of the levels are painted, about. */
    private static final double SKY = 0.6;

    /** How much light the eye lets in: as much as brings what it sees to the brightness Bungie wanted, slowly. */
    private static float open(net.minecraft.client.Camera camera) {
        if (here == null || !light.ready()) {
            return 3.0f;
        }
        // What the picture itself tells, or until there is one the light that lies on things.
        double seen = MapEye.bright();
        float want = Math.clamp((float) (Math.log(here.eyeAim / (Double.isNaN(seen) ? lit(camera) : seen)) / Math.log(2.0)), here.eyeLeast, here.eyeMost);
        long now = System.nanoTime();
        float dt = Math.min((now - blinked) / 1.0e9f, 0.25f);
        blinked = now;
        // With the first picture of a place it is used to it at once.
        boolean fresh = !Double.isNaN(seen) && !used;
        used = !Double.isNaN(seen);
        eye = Float.isNaN(eye) || fresh ? want : eye + (want - eye) * (1.0f - (float) Math.exp(-dt * 1.2f));
        return (float) Math.pow(2.0, eye);
    }

    /** What light the sky stands in. */
    private static float overhead() {
        float open = light.open();
        return open > 0.0f ? open : here.overhead;
    }

    /** How bright what lies before the eye is by the light that falls on it. */
    private static double lit(net.minecraft.client.Camera camera) {
        Vec3 from = camera.position();
        Terrain terrain = Terrain.at(Minecraft.getInstance().level);
        double sum = 0;
        for (int i = 0; i < 9; i++) {
            Vector3f way = new Vector3f((i % 3 - 1) * 0.55f, (i / 3 - 1) * 0.35f, -1.0f).rotate(camera.rotation()).normalize();
            Vec3 to = from.add(way.x * 120.0, way.y * 120.0, way.z * 120.0);
            Terrain.Meeting m = terrain.meet(from, to, true);
            Vec3 at = m == null ? to : m.at().add(m.normal().scale(0.8));
            // Where nothing is there is sky.
            sum += Math.log(m == null ? SKY * overhead() : Math.max(light.bright(at.x, at.y, at.z, SCRATCH), 1.0e-4));
        }
        return Math.exp(sum / 9.0);
    }

    /** The light moving things stand in, once the map is there. */
    private static final HaloModelFeature.Light LIGHT = new HaloModelFeature.Light() {
        @Override
        public void at(float x, float y, float z, float[] into) {
            if (light != null) {
                Vec3 from = Minecraft.getInstance().gameRenderer.mainCamera().position();
                light.at(from.x + x, from.y + y + 0.9, from.z + z, into);
            }
        }

        @Override
        public GpuBufferSlice map() {
            return look == null ? null : look.block();
        }
    };

    /** Has something in the skies of a level gone, and all else back. @param which its numbers, with spaces between */
    public static void clear(String which) {
        java.util.Set<Integer> out = new java.util.HashSet<>();
        for (String n : which.split(" ")) {
            if (!n.isEmpty()) {
                out.add(Integer.valueOf(n));
            }
        }
        clear = out;
    }

    private static final Matrix4f LEVEL_PROJECTION = new Matrix4f();

    public static void levelProjection(Matrix4f projection) {
        LEVEL_PROJECTION.set(projection);
    }

    /** Draws the sky of the map the player is in; false when it has none. */
    public static boolean sky() {
        over = null;
        if (here == null || here.sky.isEmpty() || look == null) {
            return false;
        }
        MapSky sky = SKIES.computeIfAbsent(here.sky, id -> new MapSky(id, things));
        if (!sky.ready(LEVEL_PROJECTION, clear, look.domeBlock(), things != null && things.places.size() > 1 ? look.block() : null, overhead())) {
            return false;
        }
        over = sky;
        return true;
    }

    /** The sky that {@link #sky} made ready. */
    private static MapSky over;

    public static void sky(RenderPass pass) {
        over.draw(pass);
    }

    /** Whether patches of mist lie over what is seen just now. */
    public static boolean misty() {
        return entering() && here != null && here.mist != null && look != null && look.block() != null;
    }

    /** Lays them over it. */
    public static void mist(RenderTarget target, com.mojang.renderpearl.api.textures.GpuTextureView depth) {
        MapMist.draw(target, depth, look.block(), here.mist);
    }

    public static void draw(RenderPass pass, boolean clear) {
        var space = dev.halo3mc.client.film.Film.space();
        if (space != null && space.alone()) {
            return;
        }
        if (!clear) {
            DRAWER.draw(pass, Minecraft.getInstance().gameRenderer.levelLightmap());
        }
        if (look != null) {
            look.draw(pass, clear);
        }
    }
}
