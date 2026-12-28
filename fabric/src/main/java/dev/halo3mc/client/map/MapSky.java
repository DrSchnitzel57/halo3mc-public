package dev.halo3mc.client.map;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.GpuFormat;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import com.mojang.renderpearl.api.commands.RenderPass;
import com.mojang.renderpearl.api.pipeline.BindGroupLayout;
import com.mojang.renderpearl.api.pipeline.ColorTargetState;
import com.mojang.renderpearl.api.pipeline.CompareOp;
import com.mojang.renderpearl.api.pipeline.DepthStencilState;
import com.mojang.renderpearl.api.pipeline.PrimitiveTopology;
import com.mojang.renderpearl.api.pipeline.RenderPipeline;
import com.mojang.renderpearl.api.pipeline.UniformType;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.arena.MapThings;
import dev.halo3mc.client.HaloAssembly;
import dev.halo3mc.client.model.HaloModelFeature;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.BindGroupLayouts;
import net.minecraft.client.renderer.ProjectionMatrixBuffer;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/** What hangs over one of Halo's maps: Bungie's own dome with its clouds, mountains and planets, always as far away as it is big. */
final class MapSky {
    private static final float NEAR = 0.5f, FAR = 200000.0f;
    /** So little of the depth of the picture is the sky's: all of it lies behind whatever is in the world. */
    private static final float BEHIND = 1.0e-6f;
    private static HaloModelFeature painter;
    private static ProjectionMatrixBuffer lens;

    private static RenderPipeline beyond;

    /** Something that hangs in it. */
    private static final class Star {
        final int number;
        final MapThings.Thing thing;
        final MapThings.Hung how;
        /** Null while the files lack it, and for what is nothing but sparks. */
        final HaloAssembly body;
        /** Whether it could be put where it belongs just now. */
        boolean there;

        Star(int number, MapThings.Thing thing, MapThings.Hung how) {
            this.number = number;
            this.thing = thing;
            this.how = how;
            body = HaloAssembly.of(thing.look());
        }
    }

    private final String id;
    private final MapThings things;
    private final List<Star> stars = new ArrayList<>();
    private HaloAssembly dome;
    private boolean missing;
    private long last;

    MapSky(String id, MapThings things) {
        this.id = id;
        this.things = things;
    }

    private void hang() {
        things.hung.forEach((number, how) -> {
            if (how.sky().equals(id)) {
                stars.add(new Star(number, things.things.get(number), how));
            }
        });
        // Whatever holds something is put up first.
        stars.sort(java.util.Comparator.comparing(s -> !s.how.to().isEmpty()));
    }

    /** Puts what hangs from the sky where its marks are now: they drift. */
    private void turn(Star star) {
        Matrix4f at = null;
        if (star.how.to().isEmpty()) {
            at = dome.hull.machine.marker(star.how.there(), new Matrix4f());
        } else {
            for (Star other : stars) {
                if (other != star && other.there && other.thing.called() != null && other.thing.called().name().equals(star.how.to())) {
                    at = other.body.hull.machine.marker(star.how.there(), new Matrix4f());
                }
            }
        }
        star.there = at != null;
        if (at == null) {
            return;
        }
        if (!star.how.here().isEmpty()) {
            star.body.place(new Matrix4f());
            Matrix4f own = star.body.hull.machine.marker(star.how.here(), new Matrix4f());
            if (own != null) {
                at.mulAffine(own.invertAffine());
            }
        }
        star.body.place(at.scale(star.thing.size()));
    }

    static void register() {
        beyond = RenderPipelines.register(RenderPipeline.builder()
                .withLocation(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "pipeline/halo_beyond"))
                .withVertexShader(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "core/halo_mist"))
                .withFragmentShader(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "core/halo_beyond"))
                .withBindGroupLayout(BindGroupLayouts.DYNAMIC_TRANSFORMS)
                .withBindGroupLayout(BindGroupLayouts.PROJECTION)
                .withBindGroupLayout(BindGroupLayout.builder().withUniform("HaloMap", UniformType.UNIFORM_BUFFER).build())
                .withPrimitiveTopology(PrimitiveTopology.TRIANGLES)
                .withColorTargetState(new ColorTargetState(Optional.empty(), GpuFormat.RGBA8_UNORM, ColorTargetState.WRITE_COLOR))
                .withShaderDefine("HALO_BEYOND")
                .withDepthStencilState(new DepthStencilState(CompareOp.GREATER_THAN_OR_EQUAL, false))
                .withCull(false)
                .build());
    }

    /** Open water all around, for where a level ends before its sky begins. */
    private void beyond(RenderPass pass) {
        pass.setPipeline(RenderSystem.getCompiledPipeline(beyond));
        RenderSystem.bindDefaultUniforms(pass);
        pass.setUniform("DynamicTransforms", transforms);
        pass.setUniform("HaloMap", water);
        pass.draw(3, 1, 0, 0);
    }

    private GpuBufferSlice through, water, transforms;

    /** Draws it wherever nothing stands before it. */
    void draw(RenderPass pass) {
        painter.show(pass, through);
        if (water != null) {
            beyond(pass); // under its foot the dome is black
        }
    }

    /**
     * Has everything ready for {@link #draw}.
     *
     * @param clear which of what hangs in it is not to be seen; null when nobody says
     * @param air the block of numbers {@code halo_probe.glsl} reads, for what is that far away
     * @param map the same for the level itself, when it lies in open water; else null
     * @param lit how much light it stands in
     */
    boolean ready(java.util.Set<Integer> clear, GpuBufferSlice air, GpuBufferSlice map, float lit) {
        if (dome == null && !missing) {
            dome = HaloAssembly.of(id);
            missing = dome == null;
            if (dome != null && things != null) {
                hang();
            }
        }
        if (dome == null || air == null) {
            return false;
        }
        if (painter == null) {
            painter = new HaloModelFeature();
            lens = new ProjectionMatrixBuffer("halo sky");
        }
        long now = System.nanoTime();
        float dt = last == 0 ? 0.0f : Math.min(0.1f, (now - last) / 1.0e9f);
        dome.update(dt);
        last = now;
        dome.place(new Matrix4f());
        List<HaloModelFeature.Submit> all = new ArrayList<>();
        dome.gather(all, new Vector3f());
        for (Star star : stars) {
            star.there = false;
            if (star.body == null || (clear == null ? star.thing.called() != null && star.thing.called().waits() : clear.contains(star.number))) {
                continue;
            }
            star.body.hull.machine.values.set("alive", 1.0f).set("power", 1.0f);
            star.body.update(dt);
            turn(star);
            if (star.there) {
                star.body.gather(all, new Vector3f());
            }
        }
        var camera = Minecraft.getInstance().gameRenderer.mainCamera();
        // The same eye as the world's, only that it sees further.
        Matrix4f seen = camera.getViewRotationProjectionMatrix(new Matrix4f());
        Matrix4f turn = new Matrix4f().rotation(new org.joml.Quaternionf(camera.rotation()).conjugate());
        Matrix4f own = seen.mul(new Matrix4f(turn).invert(), new Matrix4f());
        // Keep the live projection's bob and hurt transforms. Only remap reverse-Z depth.
        float depth = NEAR / (FAR - NEAR);
        own.m02(-depth * own.m03()).m12(-depth * own.m13()).m22(-depth * own.m23())
                .m32(FAR * depth - depth * own.m33());
        through = lens.getBuffer(new Matrix4f().scaling(1.0f, 1.0f, BEHIND).mul(own));
        painter.around = air;
        painter.even = lit;
        painter.volumetricMist = Maps.misty();
        painter.ready(all, turn);
        water = map;
        transforms = map == null ? null : RenderSystem.getDynamicUniforms().writeTransform(RenderSystem.getModelViewMatrixCopy());
        return true;
    }
}
