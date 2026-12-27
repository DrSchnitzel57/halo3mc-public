package dev.halo3mc.client.fx;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import dev.halo3mc.client.model.HaloTextures;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import org.joml.Vector3f;

/**
 * Halo's effect files as the game holds them. Lengths, speeds and sizes are in blocks here and times in
 * seconds; angles are in radians. Directions use a model's own axes: right, up, back.
 */
final class FxTags {
    static final float BLOCKS = 3.048f;
    private static final float RAD = (float) (Math.PI / 180.0);

    private FxTags() {
    }

    /** A thing an effect starts. */
    record Ref(String kind, String path) {
        static Ref of(JsonElement e) {
            if (e == null) {
                return null;
            }
            JsonArray a = e.getAsJsonArray();
            return new Ref(a.get(0).getAsString(), a.get(1).getAsString());
        }

        /** From a kit path, with its kind behind a dot unless it is an effect. */
        static Ref of(String path) {
            int dot = path.lastIndexOf('.');
            return path.isEmpty() ? null : dot < 0 ? new Ref("effect", path) : new Ref(path.substring(dot + 1), path.substring(0, dot));
        }
    }

    /** Slides from one vector to another. */
    record Between(Vector3f a, Vector3f b, FxValue at) {
        static Between of(JsonObject from, String name, float scale) {
            JsonObject o = from.getAsJsonObject(name);
            return o == null ? null : new Between(vector(o.getAsJsonArray("a")).mul(scale),
                    vector(o.getAsJsonArray("b")).mul(scale), FxValue.of(o, "at", 0.0f));
        }

        Vector3f at(float[] in, Vector3f out) {
            return a.lerp(b, at.at(in), out);
        }
    }

    /** The way something leaves, turned and tilted away from its place's own forward. */
    record Heading(float yawA, float pitchA, float yawB, float pitchB, FxValue at) { }

    // ------------------------------------------------------------------ looks

    enum Blend { OPAQUE, ADD, ADD_ALPHA, ALPHA, PREMULTIPLIED, MULTIPLY, MULTIPLY_TWICE, INVERSE_ALPHA, MULTIPLY_ADD, MAXIMUM }

    /** How a surface is coloured and mixed into the picture. */
    static final class Material {
        static final int DIFFUSE = 0;
        static final int BILLBOARD_ALPHA = 1;
        static final int SPRITE_ALPHA = 2;
        static final int PALETTE = 3;
        static final int PALETTE_BILLBOARD_ALPHA = 4;
        static final int PALETTE_SPRITE_ALPHA = 5;
        static final int VECTOR_ALPHA = 6;
        static final int FLARE = 7;

        final Blend blend;
        final int albedo;
        /** 0 glows by itself, 1 lit as a whole, 2 lit by its shape. */
        final int lit;
        final boolean blackPoint;
        final boolean fogged;
        final boolean frameBlend;
        final boolean distorts;
        final boolean glows;
        final float fadeDepth;
        final float firstScale;
        final float lastScale;
        final float distortion;
        final int layer;
        /** Whether it is painted onto the world and shares its light. */
        final boolean painted;
        final Vector3f own;
        final HaloTextures.Entry[] maps = new HaloTextures.Entry[3];
        final boolean[] clamps = new boolean[6];
        final float[] place = new float[4];
        final Vector3f tint;
        final float tintAmount;

        Material(JsonObject json) {
            JsonObject opt = json.getAsJsonObject("opt");
            JsonObject vals = json.getAsJsonObject("vals");
            JsonObject files = json.getAsJsonObject("maps");
            blend = switch (text(opt, "blend_mode")) {
                case "opaque" -> Blend.OPAQUE;
                case "additive", "add_src_times_dstalpha" -> Blend.ADD;
                case "add_src_times_srcalpha" -> Blend.ADD_ALPHA;
                case "pre_multiplied_alpha" -> Blend.PREMULTIPLIED;
                case "multiply" -> Blend.MULTIPLY;
                case "double_multiply" -> Blend.MULTIPLY_TWICE;
                case "inv_alpha_blend" -> Blend.INVERSE_ALPHA;
                case "multiply_add" -> Blend.MULTIPLY_ADD;
                case "maximum" -> Blend.MAXIMUM;
                default -> Blend.ALPHA;
            };
            albedo = switch (text(opt, "albedo")) {
                case "diffuse_plus_billboard_alpha" -> BILLBOARD_ALPHA;
                case "diffuse_plus_sprite_alpha", "diffuse_plus_alpha", "diffuse_plus_alpha_mask" -> SPRITE_ALPHA;
                case "palettized" -> PALETTE;
                case "palettized_plus_billboard_alpha" -> PALETTE_BILLBOARD_ALPHA;
                case "palettized_plus_sprite_alpha", "palettized_plus_alpha" -> PALETTE_SPRITE_ALPHA;
                case "vector_alpha", "vector_alpha_drop_shadow" -> VECTOR_ALPHA;
                default -> DIFFUSE;
            };
            lit = switch (text(opt, "lighting")) {
                case "per_vertex_ravi_order_0" -> 1;
                case "per_pixel_ravi_order_3" -> 2;
                default -> 0;
            };
            blackPoint = text(opt, "black_point").equals("on");
            fogged = text(opt, "fog").equals("on");
            frameBlend = text(opt, "frame_blend").equals("on");
            distorts = text(opt, "specialized_rendering").startsWith("distortion");
            glows = !text(opt, "render_targets").equals("ldr_only");
            // What only darkens or brightens what is there leaves the light on it alone.
            painted = text(opt, "render_pass").equals("pre_lighting") && blend != Blend.MULTIPLY && blend != Blend.MULTIPLY_TWICE;
            fadeDepth = text(opt, "depth_fade").equals("on") ? Math.max(number(vals, "depth_fade_range", 0.1f), 1e-3f) * BLOCKS : 0.0f;
            firstScale = number(vals, "starting_uv_scale", 1.0f);
            lastScale = number(vals, "ending_uv_scale", 1.0f);
            distortion = number(vals, "distortion_scale", 1.0f);
            own = text(opt, "self_illumination").equals("constant_color") && vals.has("self_illum_color")
                    ? vector(vals.getAsJsonArray("self_illum_color")) : null;
            layer = json.has("layer") ? json.get("layer").getAsInt() : 2;
            JsonElement tone = vals.get("tint_color");
            boolean tints = !text(opt, "tinting").isEmpty() && !text(opt, "tinting").equals("none");
            tint = tints && tone != null ? vector(tone.getAsJsonArray()).mul(number(vals, "intensity", 1.0f)) : null;
            tintAmount = text(opt, "tinting").equals("partially_modulated") ? number(vals, "modulation_factor", 0.5f)
                    : text(opt, "tinting").equals("unmodulated") ? 0.0f : 1.0f;
            map(files, "base_map", 0);
            map(files, albedo == VECTOR_ALPHA ? "vector_map" : "alpha_map", 1);
            map(files, "palette", 2);
        }

        private Material(HaloTextures.Entry picture) {
            blend = Blend.ADD;
            albedo = FLARE;
            lit = 0;
            blackPoint = fogged = frameBlend = distorts = painted = false;
            glows = true;
            fadeDepth = 0.0f;
            firstScale = lastScale = distortion = tintAmount = 1.0f;
            layer = 4;
            own = tint = null;
            maps[0] = picture;
            place[0] = place[1] = 1.0f;
        }

        private static final Map<HaloTextures.Entry, Material> FLARES = new IdentityHashMap<>();

        /** The glare of a light: added on, with its bright middle left white. */
        static Material flare(HaloTextures.Entry picture) {
            return FLARES.computeIfAbsent(picture, Material::new);
        }

        static void clear() {
            FLARES.clear();
        }

        private void map(JsonObject files, String name, int slot) {
            JsonObject m = files.getAsJsonObject(name);
            if (slot == 0) {
                place[0] = place[1] = 1.0f;
            }
            if (m == null) {
                return;
            }
            maps[slot] = HaloTextures.get(m.get("tex").getAsString());
            JsonElement clamp = m.get("clamp");
            clamps[slot * 2] = clampAt(clamp, 0);
            clamps[slot * 2 + 1] = clampAt(clamp, 1);
            if (slot == 0) {
                JsonArray xf = m.getAsJsonArray("xf");
                for (int i = 0; i < 4; i++) {
                    place[i] = xf.get(i).getAsFloat();
                }
            }
        }

        private static boolean clampAt(JsonElement clamp, int axis) {
            return clamp != null && (clamp.isJsonArray() ? clamp.getAsJsonArray().get(axis) : clamp).getAsInt() != 0;
        }

        /** Whether everything it is painted with has arrived. */
        boolean ready() {
            for (HaloTextures.Entry map : maps) {
                if (map != null && !map.ready()) {
                    return false;
                }
            }
            return true;
        }
    }

    /** One of the shapes a solid particle can have. */
    record Shape(float[] points, float[] uvs, float[] normals, int[] corners) { }

    /** What dies, hits or trails from a particle. */
    record Follow(Ref ref, int when, float skip, int a, int b) { }

    static final class Look {
        static final int FLIP_U = 1;
        static final int FLIP_V = 1 << 1;
        static final int SPIN_START = 1 << 2;
        static final int STANDS_UP = 1 << 5;
        static final int BRIGHT_ALPHA = 1 << 6;
        static final int EDGE_FADE = 1 << 7;
        static final int MOTION_BLUR = 1 << 8;

        final int flags;
        final int looks;
        final int faces;
        final float curve;
        final float edgeRange;
        final float edgeCutoff;
        final float blurAspect;
        final Material material;
        final FxValue aspect;
        final FxValue colour;
        final FxValue bright;
        final FxValue alpha;
        final int plays;
        final FxValue frame;
        final FxValue rate;
        final FxValue palette;
        final float[] frames;
        final float[] quad;
        final Shape[] shapes;
        final List<Follow> follows = new ArrayList<>();

        Look(JsonObject json) {
            flags = whole(json, "flags");
            looks = whole(json, "looks");
            faces = whole(json, "faces");
            curve = number(json, "curve", 0.0f);
            edgeRange = (float) Math.toRadians(pair(json, "edge", 0));
            edgeCutoff = (float) Math.toRadians(pair(json, "edge", 1));
            blurAspect = json.has("blur") ? json.getAsJsonArray("blur").get(2).getAsFloat() : 0.0f;
            material = new Material(json.getAsJsonObject("material"));
            aspect = FxValue.of(json, "aspect", 0.0f);
            colour = FxValue.of(json, "color", 0.0f);
            bright = FxValue.of(json, "bright", 0.0f);
            alpha = FxValue.of(json, "alpha", 0.0f);
            plays = whole(json, "plays");
            frame = FxValue.of(json, "frame", 0.0f);
            rate = FxValue.of(json, "rate", 0.0f);
            palette = FxValue.of(json, "palette", 0.0f);
            frames = flat(json.getAsJsonArray("frames"), new float[]{0.0f, 0.0f, 1.0f, 1.0f});
            quad = json.has("quad") ? floats(json.getAsJsonArray("quad")) : new float[]{-1.0f, -1.0f, 2.0f, 2.0f};
            JsonArray list = json.getAsJsonArray("model");
            shapes = list == null ? null : new Shape[list.size()];
            for (int i = 0; shapes != null && i < shapes.length; i++) {
                JsonObject s = list.get(i).getAsJsonObject();
                shapes[i] = new Shape(floats(s.getAsJsonArray("at")), floats(s.getAsJsonArray("uv")),
                        floats(s.getAsJsonArray("n")), whole(s.getAsJsonArray("tri")));
            }
            follow(json, "with", 0);
            follow(json, "hits", 1);
            follow(json, "dies", 2);
            if (json.has("more")) {
                for (JsonElement e : json.getAsJsonArray("more")) {
                    JsonObject o = e.getAsJsonObject();
                    follows.add(new Follow(Ref.of(o.get("is")), whole(o, "when"), number(o, "skip", 0.0f), whole(o, "a"), whole(o, "b")));
                }
            }
        }

        private void follow(JsonObject json, String name, int when) {
            Ref ref = Ref.of(json.get(name));
            if (ref != null) {
                follows.add(new Follow(ref, when, 0.0f, FxValue.A, FxValue.B));
            }
        }
    }

    // ------------------------------------------------------------------ effects

    static final class Emitter {
        static final int PHYSICS = 1;
        static final int COLLIDES = 0b111110;

        final String shape;
        final int axisKind;
        final int axis;
        final float scrollU;
        final float scrollV;
        final Between off;
        final Heading way;
        final FxValue radius;
        final FxValue angle;
        final FxValue axisAngle;
        final FxValue count;
        final FxValue most;
        final FxValue rate;
        final FxValue life;
        final int moves;
        final FxValue gravity;
        final FxValue drag;
        final FxValue spinDrag;
        final FxValue bounce;
        final FxValue rub;
        final Between pull;
        final FxValue speed;
        final FxValue turn;
        final FxValue spin;
        final FxValue size;
        final FxValue scale;
        final FxValue tint;
        final FxValue alpha;
        final FxValue black;

        Emitter(JsonObject json) {
            shape = text(json, "shape");
            axisKind = whole(json, "models");
            axis = whole(json, "axis");
            scrollU = pair(json, "uv", 0);
            scrollV = pair(json, "uv", 1);
            off = Between.of(json, "off", BLOCKS);
            JsonObject w = json.getAsJsonObject("way");
            way = w == null ? null : new Heading(pair(w, "a", 0), pair(w, "a", 1), pair(w, "b", 0), pair(w, "b", 1),
                    FxValue.of(w, "at", 0.0f));
            radius = FxValue.of(json, "radius", 0.0f, BLOCKS);
            angle = FxValue.of(json, "angle", 0.0f, RAD);
            axisAngle = FxValue.of(json, "axis_angle", 0.0f, RAD);
            count = FxValue.of(json, "count", 0.0f);
            most = FxValue.of(json, "most", 0.0f);
            rate = FxValue.of(json, "rate", 0.0f);
            life = FxValue.of(json, "life", 0.0f);
            moves = whole(json, "moves");
            gravity = FxValue.of(json, "gravity", 0.0f, 4.1712594f * BLOCKS);
            drag = FxValue.of(json, "drag", 0.0f);
            spinDrag = FxValue.of(json, "spin_drag", 0.0f);
            JsonArray b = json.getAsJsonArray("bounce");
            bounce = b == null ? FxValue.ZERO : FxValue.of(b.get(0), 1.0f);
            rub = b == null ? FxValue.ZERO : FxValue.of(b.get(1), 1.0f);
            pull = Between.of(json, "pull", BLOCKS);
            speed = FxValue.of(json, "speed", 0.0f, BLOCKS);
            turn = FxValue.of(json, "turn", 0.0f);
            spin = FxValue.of(json, "spin", 0.0f);
            size = FxValue.of(json, "size", 0.0f, BLOCKS);
            scale = FxValue.of(json, "scale", 0.0f);
            tint = FxValue.of(json, "tint", 0.0f);
            alpha = FxValue.of(json, "alpha", 0.0f);
            black = FxValue.of(json, "black", 0.0f);
        }
    }

    static final class System {
        static final int RUNS_UNSEEN = 1 << 1;
        static final int ALWAYS_DETAILED = 1 << 2;
        static final int INHERITS_SPEED = 1 << 5;
        static final int HIDDEN = 1 << 6;
        static final int DIES_WITH_EFFECT = 1 << 11;

        final Ref particle;
        final int at;
        final boolean local;
        final int in;
        final int view;
        final float bias;
        final int flags;
        final float nearRange;
        final float nearCutoff;
        final float[] detail = new float[4];
        final Emitter[] emitters;

        System(JsonObject json) {
            particle = new Ref("particle", json.get("particle").getAsString());
            at = whole(json, "at");
            local = whole(json, "local") == 1;
            in = whole(json, "in");
            view = whole(json, "view");
            bias = number(json, "bias", 0.0f) * BLOCKS;
            flags = whole(json, "flags");
            nearRange = pair(json, "near", 0) * BLOCKS;
            nearCutoff = pair(json, "near", 1) * BLOCKS;
            for (int i = 0; i < 4; i++) {
                detail[i] = json.has("lod") ? json.getAsJsonArray("lod").get(i).getAsFloat() * BLOCKS : 0.0f;
            }
            JsonArray list = json.getAsJsonArray("emitters");
            emitters = new Emitter[list == null ? 0 : list.size()];
            for (int i = 0; i < emitters.length; i++) {
                emitters[i] = new Emitter(list.get(i).getAsJsonObject());
            }
        }

        /** How much of it is left this far away, 0 to 1. */
        float detail(float distance) {
            if ((flags & ALWAYS_DETAILED) != 0) {
                return 1.0f;
            }
            float in = detail[0] <= 0.0f && detail[1] <= 0.0f ? 1.0f
                    : Math.clamp((distance - detail[0]) / Math.max(detail[1], 1e-3f), 0.0f, 1.0f);
            float out = detail[2] <= 0.0f ? 1.0f
                    : 1.0f - Math.clamp((distance - detail[2]) / Math.max(detail[3], 1e-3f), 0.0f, 1.0f);
            return in * out;
        }
    }

    record Part(Ref ref, int at, int to, int flags, int in, int view, float speedLow, float speedHigh, float cone,
                float yaw, float pitch, float spinLow, float spinHigh, float sizeLow, float sizeHigh, Vector3f off, float faceYaw, float facePitch,
                int a, int b) {
        static final int FACES_DOWN = 1;

        static Part of(JsonObject json) {
            return new Part(Ref.of(json.get("is")), whole(json, "at"), json.has("to") ? json.get("to").getAsInt() : 0,
                    whole(json, "flags"), whole(json, "in"), whole(json, "view"), pair(json, "speed", 0) * BLOCKS,
                    pair(json, "speed", 1) * BLOCKS, number(json, "cone", 0.0f), pair(json, "way", 0), pair(json, "way", 1),
                    pair(json, "spin", 0), pair(json, "spin", 1), pair(json, "size", 0), pair(json, "size", 1),
                    json.has("off") ? vector(json.getAsJsonArray("off")).mul(BLOCKS) : new Vector3f(),
                    pair(json, "face", 0), pair(json, "face", 1), whole(json, "a"), whole(json, "b"));
        }
    }

    static final class Event {
        final int flags;
        final float skip;
        final float delayLow;
        final float delayHigh;
        final float timeLow;
        final float timeHigh;
        final List<Part> parts = new ArrayList<>();
        final List<System> systems = new ArrayList<>();

        Event(Ref only) {
            flags = 0;
            skip = delayLow = delayHigh = timeLow = timeHigh = 0.0f;
            parts.add(new Part(only, 0, 0, 0, 0, 0, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f, 0.0f, new Vector3f(), 0.0f, 0.0f, 0, 0));
        }

        Event(JsonObject json) {
            flags = whole(json, "flags");
            skip = number(json, "skip", 0.0f);
            delayLow = pair(json, "delay", 0);
            delayHigh = pair(json, "delay", 1);
            timeLow = pair(json, "time", 0);
            timeHigh = pair(json, "time", 1);
            if (json.has("parts")) {
                json.getAsJsonArray("parts").forEach(p -> parts.add(Part.of(p.getAsJsonObject())));
            }
            if (json.has("systems")) {
                json.getAsJsonArray("systems").forEach(s -> systems.add(new System(s.getAsJsonObject())));
            }
        }
    }

    static final class Effect {
        static final int DIES_WITH_OWNER = 1;
        static final int PARALLEL = 1 << 1;
        static final int WORLD_TURN = 1 << 4;

        final int flags;
        final int loop;
        final String[] places;
        final Event[] events;
        final float far;
        String name = "";

        /** One thing on its own, running for as long as what it is attached to. */
        Effect(Ref only) {
            flags = DIES_WITH_OWNER;
            loop = 0;
            places = new String[]{""};
            events = new Event[]{new Event(only)};
            far = 0.0f;
            name = only.path() + "." + only.kind();
        }

        Effect(JsonObject json) {
            flags = whole(json, "flags");
            loop = json.has("loop") ? json.get("loop").getAsInt() : 0;
            JsonArray list = json.getAsJsonArray("places");
            places = new String[list == null ? 0 : list.size()];
            for (int i = 0; i < places.length; i++) {
                places[i] = list.get(i).getAsString();
            }
            list = json.getAsJsonArray("events");
            events = new Event[list == null ? 0 : list.size()];
            for (int i = 0; i < events.length; i++) {
                events[i] = new Event(list.get(i).getAsJsonObject());
            }
            far = number(json, "far", 0.0f) * BLOCKS;
        }
    }

    // ------------------------------------------------------------------ ribbons, beams and glows

    static final class Trail {
        final int looks;
        final int shape;
        final int sides;
        final float originRange;
        final float originCutoff;
        final float edgeRange;
        final float edgeCutoff;
        final FxValue rate;
        final FxValue life;
        final Between pull;
        final FxValue size;
        final Between off;
        final FxValue turn;
        final FxValue spin;
        final Material material;
        final float tileU;
        final float tileV;
        final float scrollU;
        final float scrollV;
        final FxValue colour;
        final FxValue alpha;
        final FxValue alpha2;
        final FxValue black;
        final FxValue palette;
        final FxValue bright;

        Trail(JsonObject json) {
            looks = whole(json, "looks");
            shape = whole(json, "shape");
            sides = Math.max(3, whole(json, "sides"));
            originRange = pair(json, "origin", 0) * BLOCKS;
            originCutoff = pair(json, "origin", 1) * BLOCKS;
            edgeRange = (float) Math.toRadians(pair(json, "edge", 0));
            edgeCutoff = (float) Math.toRadians(pair(json, "edge", 1));
            rate = FxValue.of(json, "rate", 0.0f);
            life = FxValue.of(json, "life", 0.0f);
            pull = Between.of(json, "pull", BLOCKS);
            size = FxValue.of(json, "size", 0.0f, BLOCKS);
            off = Between.of(json, "off", BLOCKS);
            turn = FxValue.of(json, "turn", 0.0f);
            spin = FxValue.of(json, "spin", 0.0f);
            material = new Material(json.getAsJsonObject("material"));
            tileU = json.has("tile") ? pair(json, "tile", 0) / BLOCKS : 0.0f;
            tileV = json.has("tile") ? pair(json, "tile", 1) : 0.0f;
            scrollU = pair(json, "scroll", 0);
            scrollV = pair(json, "scroll", 1);
            colour = FxValue.of(json, "color", 0.0f);
            alpha = FxValue.of(json, "alpha", 0.0f);
            alpha2 = FxValue.of(json, "alpha2", 0.0f);
            black = FxValue.of(json, "black", 0.0f);
            palette = FxValue.of(json, "palette", 0.0f);
            bright = FxValue.of(json, "bright", 0.0f);
        }
    }

    static final class Beam {
        final int shape;
        final int sides;
        final Material material;
        final float tileU;
        final float tileV;
        final float scrollU;
        final float scrollV;
        final float originRange;
        final float originCutoff;
        final float edgeRange;
        final float edgeCutoff;
        final FxValue length;
        final FxValue off;
        final FxValue density;
        final Between shift;
        final FxValue turn;
        final FxValue size;
        final FxValue colour;
        final FxValue alpha;
        final FxValue black;
        final FxValue palette;
        final FxValue bright;

        Beam(JsonObject json) {
            shape = whole(json, "shape");
            sides = Math.max(3, whole(json, "sides"));
            material = new Material(json.getAsJsonObject("material"));
            tileU = pair(json, "tile", 0) / BLOCKS;
            tileV = pair(json, "tile", 1);
            scrollU = pair(json, "scroll", 0);
            scrollV = pair(json, "scroll", 1);
            originRange = pair(json, "origin", 0) * BLOCKS;
            originCutoff = pair(json, "origin", 1) * BLOCKS;
            edgeRange = (float) Math.toRadians(pair(json, "edge", 0));
            edgeCutoff = (float) Math.toRadians(pair(json, "edge", 1));
            length = FxValue.of(json, "length", 0.0f, BLOCKS);
            off = FxValue.of(json, "off", 0.0f, BLOCKS);
            density = FxValue.of(json, "density", 0.0f, 1.0f / BLOCKS);
            shift = Between.of(json, "shift", BLOCKS);
            turn = FxValue.of(json, "turn", 0.0f);
            size = FxValue.of(json, "size", 0.0f, BLOCKS);
            colour = FxValue.of(json, "color", 0.0f);
            alpha = FxValue.of(json, "alpha", 0.0f);
            black = FxValue.of(json, "black", 0.0f);
            palette = FxValue.of(json, "palette", 0.0f);
            bright = FxValue.of(json, "bright", 0.0f);
        }
    }

    static final class Glow {
        final Material material;
        final float ratio;
        final FxValue length;
        final FxValue off;
        final FxValue density;
        final FxValue step;
        final FxValue size;
        final FxValue colour;
        final FxValue alpha;
        final FxValue bright;

        Glow(JsonObject json) {
            material = new Material(json.getAsJsonObject("material"));
            ratio = number(json, "ratio", 1.0f);
            length = FxValue.of(json, "length", 0.0f, BLOCKS);
            off = FxValue.of(json, "off", 0.0f, BLOCKS);
            density = FxValue.of(json, "density", 0.0f, 1.0f / BLOCKS);
            step = FxValue.of(json, "step", 0.0f, BLOCKS);
            size = FxValue.of(json, "size", 0.0f, BLOCKS);
            colour = FxValue.of(json, "color", 0.0f);
            alpha = FxValue.of(json, "alpha", 0.0f);
            bright = FxValue.of(json, "bright", 0.0f);
        }
    }

    // ------------------------------------------------------------------ marks, lamps, flares

    static final class Mark {
        final Material material;
        final float[] frames;
        final float sizeLow;
        final float sizeHigh;
        final float fadeLow;
        final float fadeHigh;
        final float lifeLow;
        final float lifeHigh;
        final float clamp;

        Mark(JsonObject json) {
            material = new Material(json.getAsJsonObject("material"));
            frames = flat(json.getAsJsonArray("frames"), new float[]{0.0f, 0.0f, 1.0f, 1.0f});
            sizeLow = pair(json, "size", 0) * BLOCKS;
            sizeHigh = pair(json, "size", 1) * BLOCKS;
            fadeLow = pair(json, "fade", 0);
            fadeHigh = pair(json, "fade", 1);
            lifeLow = pair(json, "life", 0);
            lifeHigh = pair(json, "life", 1);
            clamp = number(json, "clamp", 0.0f);
        }
    }

    static final class Marks {
        static final int RANDOM_TURN = 1;
        static final int FLIP_U = 1 << 1;
        static final int FLIP_V = 1 << 2;

        final int flags;
        final List<Mark> marks = new ArrayList<>();

        Marks(JsonObject json) {
            flags = whole(json, "flags");
            if (json.has("marks")) {
                json.getAsJsonArray("marks").forEach(m -> marks.add(new Mark(m.getAsJsonObject())));
            }
        }
    }

    static final class Lamp {
        /** Only for whoever wears it, or only for everybody else. */
        static final int OWN_EYES = 4, OTHERS = 8;

        final int flags;
        final boolean cone;
        final boolean gel;
        final float reach;
        final float soft;
        final float fov;
        final float life;
        final FxValue colour;
        final FxValue bright;

        Lamp(JsonObject json) {
            flags = whole(json, "flags");
            cone = whole(json, "cone") == 1;
            gel = json.has("gel");
            reach = number(json, "reach", 0.0f) * BLOCKS;
            soft = Math.max(number(json, "soft", 0.0f), 0.01f) * BLOCKS * BLOCKS;
            fov = number(json, "fov", 0.0f);
            life = number(json, "life", 0.0f);
            colour = FxValue.of(json, "color", 0.0f);
            bright = FxValue.of(json, "bright", 0.0f);
        }
    }

    static final class Screen {
        static final int OFF = 1, BEYOND = 2, OWN_EYES = 4, FROM_BEHIND = 8;

        final int flags;
        final float reach;
        final float life;
        final FxValue far;
        final FxValue time;
        final FxValue angle;
        final float exposure;
        final float left;
        final float right;
        final float saturation;
        final float desaturation;
        final float contrast;
        final float darker;
        final float lighter;
        final Vector3f filter;
        final Vector3f floor;

        Screen(JsonObject json) {
            flags = whole(json, "flags");
            reach = number(json, "reach", 0.0f) * BLOCKS;
            life = number(json, "life", 0.0f);
            far = FxValue.of(json, "far", 1.0f);
            time = FxValue.of(json, "time", 1.0f);
            angle = FxValue.of(json, "angle", 1.0f);
            exposure = number(json, "exposure", 0.0f);
            left = pair(json, "hue", 0);
            right = pair(json, "hue", 1);
            saturation = pair(json, "saturate", 0);
            desaturation = pair(json, "saturate", 1);
            contrast = number(json, "contrast", 0.0f);
            darker = pair(json, "gamma", 0);
            lighter = pair(json, "gamma", 1);
            filter = json.has("filter") ? vector(json.getAsJsonArray("filter")) : new Vector3f(1.0f);
            floor = json.has("floor") ? vector(json.getAsJsonArray("floor")) : new Vector3f();
        }
    }

    record Ray(int flags, HaloTextures.Entry map, int image, float turn, float along, FxValue radius, FxValue wide, FxValue high,
               FxValue bright, Vector3f colour, float modulation, float tintPower) { }

    static final class Flare {
        final int flags;
        final float falloff;
        final float cutoff;
        final int curve;
        final float near0;
        final float near1;
        final float far0;
        final float far1;
        final List<Ray> rays = new ArrayList<>();
        final FxValue time;
        final FxValue with;
        final FxValue age;
        final FxValue timeColour;
        final FxValue ageColour;
        final FxValue withColour;

        Flare(JsonObject json) {
            flags = whole(json, "flags");
            falloff = pair(json, "falls", 0);
            cutoff = pair(json, "falls", 1);
            curve = whole(json, "shape");
            near0 = pair(json, "near", 0) * BLOCKS;
            near1 = pair(json, "near", 1) * BLOCKS;
            far0 = pair(json, "far", 0) * BLOCKS;
            far1 = pair(json, "far", 1) * BLOCKS;
            String shared = text(json, "tex");
            if (json.has("rays")) {
                for (JsonElement e : json.getAsJsonArray("rays")) {
                    JsonObject r = e.getAsJsonObject();
                    String own = r.has("tex") ? text(r, "tex") : shared;
                    if (own.isEmpty()) {
                        continue;
                    }
                    rays.add(new Ray(whole(r, "flags"), HaloTextures.get(own), whole(r, "image"), number(r, "turn", 0.0f),
                            number(r, "along", 0.0f), FxValue.of(r, "radius", 0.0f, BLOCKS), FxValue.of(r, "wide", 0.0f),
                            FxValue.of(r, "high", 0.0f), FxValue.of(r, "bright", 0.0f),
                            r.has("color") ? vector(r.getAsJsonArray("color")) : new Vector3f(),
                            number(r, "mod", 0.0f), number(r, "tint", 1.0f)));
                }
            }
            time = optional(json, "time");
            with = optional(json, "with");
            age = optional(json, "age");
            timeColour = optional(json, "time_color");
            withColour = optional(json, "with_color");
            ageColour = optional(json, "age_color");
        }

        private static FxValue optional(JsonObject json, String name) {
            return json.has(name) ? FxValue.of(json.get(name), 1.0f) : null;
        }
    }

    // ------------------------------------------------------------------ reading

    static String text(JsonObject o, String name) {
        JsonElement e = o.get(name);
        return e == null ? "" : e.getAsString();
    }

    static float number(JsonObject o, String name, float fallback) {
        JsonElement e = o.get(name);
        return e == null ? fallback : e.getAsFloat();
    }

    static int whole(JsonObject o, String name) {
        JsonElement e = o.get(name);
        return e == null ? 0 : e.getAsInt();
    }

    /** One of a pair of numbers; 0 when the pair is left out. */
    static float pair(JsonObject o, String name, int which) {
        JsonArray a = o.getAsJsonArray(name);
        return a == null ? 0.0f : a.get(which).getAsFloat();
    }

    static Vector3f vector(JsonArray a) {
        // Ribbons are moved sideways only: two numbers.
        return new Vector3f(a.get(0).getAsFloat(), a.get(1).getAsFloat(), a.size() > 2 ? a.get(2).getAsFloat() : 0.0f);
    }

    static float[] floats(JsonArray a) {
        float[] out = new float[a.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = a.get(i).getAsFloat();
        }
        return out;
    }

    static int[] whole(JsonArray a) {
        int[] out = new int[a.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = a.get(i).getAsInt();
        }
        return out;
    }

    private static float[] flat(JsonArray rows, float[] fallback) {
        if (rows == null || rows.isEmpty()) {
            return fallback;
        }
        float[] out = new float[rows.size() * 4];
        for (int i = 0; i < rows.size(); i++) {
            for (int j = 0; j < 4; j++) {
                out[i * 4 + j] = rows.get(i).getAsJsonArray().get(j).getAsFloat();
            }
        }
        return out;
    }
}
