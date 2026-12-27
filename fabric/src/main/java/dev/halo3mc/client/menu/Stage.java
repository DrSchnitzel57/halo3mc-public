package dev.halo3mc.client.menu;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.ProjectionType;
import com.mojang.blaze3d.pipeline.RenderTarget;
import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.renderpearl.api.buffers.GpuBuffer;
import com.mojang.renderpearl.api.buffers.GpuBufferSlice;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.client.FramePace;
import dev.halo3mc.client.HaloAssembly;
import dev.halo3mc.client.fx.FxPicture;
import dev.halo3mc.client.fx.FxStage;
import dev.halo3mc.client.fx.ScreenLook;
import dev.halo3mc.client.model.HaloInputs;
import dev.halo3mc.client.model.HaloLighting;
import dev.halo3mc.client.model.HaloLook;
import dev.halo3mc.client.model.HaloModelFeature;
import dev.halo3mc.client.model.HaloModels;
import dev.halo3mc.motion.HaloMotions;
import dev.halo3mc.motion.HaloPose;
import dev.halo3mc.motion.HaloSkeleton;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.client.renderer.ProjectionMatrixBuffer;
import org.joml.Matrix4f;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.lwjgl.system.MemoryUtil;

/**
 * The scene behind Halo 3's main menu: the storm over the Ark's portal at Voi, the ships about it, and a corner for
 * every lobby. It is Bungie's own scene with their own camera flights, drawn live.
 */
public final class Stage {
    /** Where the camera is: on its flights, or in one of the lobbies. */
    public enum Room { MENU, CAMPAIGN, MATCHMAKING, CUSTOM, EDITOR, THEATER }

    private static final String DUST = "levels/ui/mainmenu/fx/ground_dust/ground_dust.effect";
    private static final float FOV = (float) Math.toRadians(44.0);
    private static final float NEAR = 0.12f, FAR = 60000.0f;
    /** Seconds a cut between rooms takes, as the script has it, and how long the camera drifts to each of its places. */
    private static final float ARRIVES = 0.55f, STAYS = 250.0f / 30.0f, DRIFTS = 700.0f / 30.0f;

    private record View(Vector3f at, Quaternionf turn) {
    }

    private record Flight(String camera, String motion, Map<String, String[]> moves, float rate, float seconds) {
    }

    /** Something that stands or flies about. */
    private static final class Thing {
        final String id;
        final String name;
        final Matrix4f place;
        String graph;
        String motion;
        float rate = 1.0f;
        float first;
        final Map<String, String> holds = new HashMap<>();
        HaloAssembly body;
        HaloPose pose;
        final Map<String, HaloAssembly> held = new HashMap<>();
        boolean missing;

        Thing(String id, String name, Matrix4f place) {
            this.id = id;
            this.name = name;
            this.place = place;
        }

        boolean ready() {
            if (body == null && !missing) {
                body = HaloAssembly.of(id);
                missing = body == null;
                if (body != null) {
                    pose = new HaloPose(body.hull.machine.skeleton);
                    holds.forEach((marker, gun) -> {
                        HaloAssembly a = HaloAssembly.of(gun);
                        if (a != null) {
                            held.put(marker, a);
                        }
                    });
                }
            }
            return body != null;
        }
    }

    private static Stage loaded;
    private static boolean tried;
    private static Room room = Room.MENU;
    private static HaloModelFeature painter;
    private static ProjectionMatrixBuffer lens;

    private final List<Thing> things = new ArrayList<>();
    private final Map<String, View> views = new HashMap<>();
    private final List<Flight> flights = new ArrayList<>();
    private final Map<Room, List<View>> rooms = new HashMap<>();
    private final Map<Room, String> shows = new HashMap<>();
    /** Towards the sun, its light, and what comes from above, from around and from below. */
    private final Vector3f[] light = new Vector3f[5];
    private final Vector3f eye = new Vector3f();
    private final Quaternionf look = new Quaternionf();
    private final FxStage effects = new FxStage();
    private final java.util.Set<Thing> dressed = new java.util.HashSet<>();
    private final ScreenLook picture;
    private final FxPicture.Bloom bloom;
    private Room shown;
    private int flight = -1;
    private double flown;
    private double here;
    private long last;
    private HaloSkeleton cameraBones;
    private HaloPose cameraPose;
    private final java.util.Random random = new java.util.Random();

    private Stage(JsonObject o) {
        for (JsonElement level : o.getAsJsonArray("levels")) {
            things.add(new Thing(level.getAsString(), "", new Matrix4f()));
        }
        things.add(new Thing(o.get("sky").getAsString(), "sky", new Matrix4f()));
        for (JsonElement e : o.getAsJsonArray("things")) {
            JsonObject t = e.getAsJsonObject();
            View v = view(t);
            Matrix4f place = new Matrix4f().translationRotate(v.at, v.turn);
            if (t.has("size")) {
                place.scale(t.get("size").getAsFloat());
            }
            Thing thing = new Thing(t.get("id").getAsString(), t.get("name").getAsString(), place);
            if (t.has("moves")) {
                JsonObject m = t.getAsJsonObject("moves");
                thing.graph = m.get("graph").getAsString();
                thing.motion = m.get("motion").getAsString();
                thing.rate = m.get("rate").getAsFloat();
                thing.first = m.get("first").getAsFloat();
            }
            if (t.has("holds")) {
                t.getAsJsonObject("holds").entrySet().forEach(h -> thing.holds.put(h.getKey(), h.getValue().getAsString()));
            }
            things.add(thing);
        }
        picture = ScreenLook.of(o.getAsJsonObject("look"));
        Vector3f glow = three(o.getAsJsonArray("glow"));
        bloom = new FxPicture.Bloom(glow.x, glow.y, glow.z);
        JsonObject lit = o.getAsJsonObject("light");
        String[] rows = {"towards", "sun", "above", "around", "below"};
        for (int i = 0; i < rows.length; i++) {
            light[i] = three(lit.getAsJsonArray(rows[i]));
        }
        for (JsonElement e : o.getAsJsonArray("dust")) {
            View v = view(e.getAsJsonObject());
            effects.put(DUST, new Matrix4f().translationRotate(v.at, v.turn), () -> room != Room.THEATER);
        }
        o.getAsJsonObject("views").entrySet().forEach(v -> views.put(v.getKey(), view(v.getValue().getAsJsonObject())));
        for (JsonElement e : o.getAsJsonArray("flights")) {
            JsonObject f = e.getAsJsonObject();
            Map<String, String[]> moves = new HashMap<>();
            f.getAsJsonObject("moves").entrySet().forEach(m -> {
                JsonArray a = m.getValue().getAsJsonArray();
                moves.put(m.getKey(), new String[] {a.get(0).getAsString(), a.get(1).getAsString()});
            });
            JsonArray camera = f.getAsJsonArray("camera");
            flights.add(new Flight(camera.get(0).getAsString(), camera.get(1).getAsString(), moves, f.get("rate").getAsFloat(), f.get("seconds").getAsFloat()));
        }
        for (var e : o.getAsJsonObject("rooms").entrySet()) {
            JsonObject r = e.getValue().getAsJsonObject();
            List<View> all = new ArrayList<>();
            for (JsonElement v : r.getAsJsonArray("views")) {
                all.add(views.get(v.getAsString()));
            }
            Room which = Room.valueOf(e.getKey().toUpperCase(java.util.Locale.ROOT));
            rooms.put(which, all);
            shows.put(which, r.get("shows").getAsString());
        }
    }

    private static Vector3f three(JsonArray a) {
        return new Vector3f(a.get(0).getAsFloat(), a.get(1).getAsFloat(), a.get(2).getAsFloat());
    }

    private static View view(JsonObject o) {
        JsonArray a = o.getAsJsonArray("at");
        JsonArray t = o.getAsJsonArray("turn");
        return new View(new Vector3f(a.get(0).getAsFloat(), a.get(1).getAsFloat(), a.get(2).getAsFloat()),
                new Quaternionf(t.get(0).getAsFloat(), t.get(1).getAsFloat(), t.get(2).getAsFloat(), t.get(3).getAsFloat()).normalize());
    }

    private static Stage get() {
        if (!tried) {
            tried = true;
            try {
                byte[] file = HaloModels.read("menu.json");
                if (file != null) {
                    loaded = new Stage(JsonParser.parseString(new String(file, StandardCharsets.UTF_8)).getAsJsonObject());
                }
            } catch (IOException | RuntimeException e) {
                Halo3Mod.LOGGER.error("Could not read Halo's menu scene", e);
            }
        }
        return loaded;
    }

    /** The files changed. */
    public static void forget() {
        if (loaded != null) {
            loaded.effects.end();
        }
        tried = false;
        loaded = null;
        Board.forget();
    }

    /** Takes the camera somewhere else. */
    public static void go(Room to) {
        room = to;
    }

    /** Takes the camera to a moment of one of its flights, for taking pictures. */
    public static void show(Room to, int flight, double at) {
        room = to;
        Stage s = get();
        if (s != null && flight >= 0) {
            s.shown = to;
            s.flight = flight;
            s.flown = at;
        }
    }

    /** What of the scene is there, and where it is seen from. */
    public static String report() {
        Stage s = get();
        if (s == null) {
            return "no scene";
        }
        StringBuilder out = new StringBuilder("eye " + s.eye + " looks " + new Vector3f(0, 0, -1).rotate(s.look));
        for (Thing t : s.things) {
            out.append('\n').append(t.id).append(' ').append(t.name).append(t.body == null ? " missing" : " parts " + t.body.parts.size())
                    .append(s.here(t) ? "" : " hidden");
            if (t.body != null) {
                for (HaloAssembly.Part p : t.body.parts) {
                    out.append(' ').append(p.look().hasSolid() ? "s" : "").append(p.look().hasClear() ? "c" : "").append(p.look().model.nodes.length)
                            .append('@').append(p.machine.bones[0].getTranslation(new Vector3f()).toString(new java.text.DecimalFormat("0")));
                }
            }
        }
        return out.toString();
    }

    public static Room room() {
        return room;
    }

    // ------------------------------------------------------------------ the camera

    private void steer(float dt) {
        if (shown != room) {
            shown = room;
            here = 0.0;
            if (room != Room.MENU && rooms.containsKey(room)) {
                View in = rooms.get(room).getFirst();
                eye.set(in.at);
                look.set(in.turn);
            }
        }
        here += dt;
        if (room == Room.MENU || !rooms.containsKey(room)) {
            fly(dt);
            return;
        }
        List<View> path = rooms.get(room);
        // In with a swing, then from one place to the next without ever quite arriving.
        int leg = here < ARRIVES * 2.5 ? 1 : 1 + (int) ((here - ARRIVES * 2.5) / STAYS + 1) % (path.size() - 1);
        View to = path.get(leg);
        float pull = 1.0f - (float) Math.exp(-dt / (here < ARRIVES * 2.5 ? ARRIVES * 0.4f : DRIFTS * 0.4f));
        eye.lerp(to.at, pull);
        look.slerp(to.turn, pull);
    }

    private void fly(float dt) {
        flown += dt;
        if (flight < 0 || flown >= flights.get(flight).seconds) {
            flight = flight < 0 || flights.size() < 2 ? random.nextInt(flights.size()) : (flight + 1 + random.nextInt(flights.size() - 1)) % flights.size();
            flown = 0.0;
        }
        Flight f = flights.get(flight);
        HaloMotions graph = HaloMotions.get(f.camera);
        HaloMotions.Motion m = graph == null ? null : graph.named(f.motion);
        if (m == null) {
            return;
        }
        if (cameraPose == null) {
            cameraBones = HaloSkeleton.of(graph);
            cameraPose = new HaloPose(cameraBones);
        }
        Matrix4f[] bones = HaloPose.matrices(cameraBones.size());
        cameraPose.rest().play(m, Math.min(m.frames - 1.001f, (float) (flown * 30.0 * f.rate))).place(new Matrix4f(), bones);
        bones[0].getTranslation(eye);
        bones[0].getNormalizedRotation(look);
    }

    // ------------------------------------------------------------------ drawing

    /** Only what has one of these names or ids, for looking into the scene; null for all of it. */
    public static java.util.Set<String> only;

    private boolean here(Thing t) {
        if (only != null) {
            return only.contains(t.id) || only.contains(t.name);
        }
        String n = t.name;
        return switch (room) {
            case MENU -> !n.startsWith("campaign_") && !n.startsWith("custom_") && !n.startsWith("editor_") && !n.equals("cruiser3");
            case THEATER -> !n.startsWith("campaign_") && !n.startsWith("custom_") && !n.startsWith("editor_") && !n.startsWith("banshee");
            default -> !n.startsWith("banshee") && !n.equals("cruiser3")
                    && (!n.startsWith("campaign_") && !n.startsWith("custom_") && !n.startsWith("editor_")
                    || !shows.get(room).isEmpty() && n.startsWith(shows.get(room)));
        };
    }

    private void pose(Thing t, double seconds) {
        String graph = t.graph;
        String motion = t.motion;
        float rate = t.rate;
        double at = seconds;
        Flight f = room == Room.MENU && flight >= 0 ? flights.get(flight) : null;
        String[] now = f == null ? null : f.moves.get(t.name);
        if (now != null) {
            graph = now[0];
            motion = now[1];
            rate = f.rate;
            at = flown;
        }
        HaloMotions moves = graph == null ? null : HaloMotions.get(graph);
        HaloMotions.Motion m = moves == null ? null : moves.named(motion);
        t.body.update((float) 0.0);
        if (m == null) {
            t.body.place(t.place);
            return;
        }
        double frame = t.first + at * 30.0 * rate;
        float in = now != null ? (float) Math.min(frame, m.frames - 1.001) : (float) (frame % Math.max(1, m.frames - 1));
        Matrix4f[] bones = HaloPose.matrices(t.body.hull.machine.skeleton.size());
        t.pose.rest().play(m, in).place(t.place, bones);
        t.body.place(bones);
        Matrix4f hand = new Matrix4f();
        t.held.forEach((marker, gun) -> {
            if (t.body.hull.machine.marker(marker, hand) != null) {
                gun.update(0.0f);
                gun.place(new Matrix4f(hand));
            }
        });
    }


    /** What lights a thing: Bungie lit the Ark, the clouds, the storm and the ships each on their own. */
    private enum Light {
        // Towards the light: degrees round the camera's axis and from in front, then colour and strength; two of them.
        ARK(80, 130, 1.0f, 0.7137f, 0.4314f, 1.5f, 300, 170, 0.0745f, 0.149f, 0.9961f, 1.5f),
        CLOUDS(95, 50, 0.6549f, 0.7294f, 0.9843f, 3.0f, 0, 0, 0, 0, 0, 0),
        SHIPS(95, 70, 1.0f, 0.7137f, 0.4314f, 1.5f, 290, 95, 0.2353f, 0.2824f, 0.9765f, 1.0f),
        STORM(80, 45, 0.6549f, 0.7294f, 0.9843f, 2.8f, 0, 0, 0, 0, 0, 0),
        GROUND(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);

        final float[] one;
        final float[] two;

        Light(float d1, float f1, float r1, float g1, float b1, float s1, float d2, float f2, float r2, float g2, float b2, float s2) {
            one = new float[] {d1, f1, r1, g1, b1, s1};
            two = new float[] {d2, f2, r2, g2, b2, s2};
        }

        static Light of(Thing t) {
            return switch (t.id) {
                case "menu_ark" -> ARK;
                case "menu_storm" -> STORM;
                case "menu_clouds" -> CLOUDS;
                case "menu_cruiser", "menu_cruiser_far" -> SHIPS;
                default -> GROUND;
            };
        }

        private static Vector3f way(float[] l, Quaternionf anchor) {
            double d = Math.toRadians(l[0]);
            double f = Math.toRadians(l[1]);
            // In front of the anchor's camera is -z; a light "from the front" comes from behind that camera.
            return new Vector3f((float) (Math.sin(f) * Math.cos(d)), (float) (Math.sin(f) * Math.sin(d)), (float) Math.cos(f)).rotate(anchor);
        }

        HaloLighting.Stage light(Stage s, Quaternionf anchor, Quaternionf camera) {
            if (this == GROUND) {
                return new HaloLighting.Stage(s.light[0], 1.0f, s.light[1], s.light[2], s.light[3], s.light[4], camera);
            }
            Vector3f back = new Vector3f(two[2], two[3], two[4]).mul(two[5]);
            return new HaloLighting.Stage(way(one, anchor), 1.0f, new Vector3f(one[2], one[3], one[4]).mul(one[5]),
                    new Vector3f(back).mul(0.16f).add(0.05f, 0.05f, 0.07f), new Vector3f(back).mul(0.24f).add(0.05f, 0.04f, 0.05f),
                    new Vector3f(back).mul(0.40f).add(0.02f, 0.02f, 0.03f), camera);
        }
    }

    private static GpuBufferSlice haze(float r, float g, float b, float from, float to) {
        ByteBuffer block = MemoryUtil.memAlloc(48).order(ByteOrder.nativeOrder());
        try {
            block.putFloat(r).putFloat(g).putFloat(b).putFloat(1.0f);
            block.putFloat(from).putFloat(to).putFloat(1.0e7f).putFloat(1.1e7f).putFloat(1.0e7f).putFloat(1.0e7f).putFloat(0.0f).putFloat(0.0f).flip();
            return RenderSystem.getDevice().createCommandEncoder().transientMemory().uploadGpu(block, 256, GpuBuffer.USAGE_UNIFORM);
        } finally {
            MemoryUtil.memFree(block);
        }
    }

    /**
     * Draws the scene over everything on a target.
     *
     * @return false when the files lack it
     */
    public static boolean draw(RenderTarget target) {
        if (Loading.take()) {
            Loading.paint(target);
            return true;
        }
        Stage s = get();
        if (s == null || !target.hasDepth()) {
            return false;
        }
        MainMenu.follow();
        s.paint(target);
        MainMenu.paint(target);
        ListScreen.paint(target);
        return true;
    }

    /**
     * Draws nothing but the scene, for whatever else belongs in front of it.
     *
     * @return false when the files lack it
     */
    public static boolean backdrop(RenderTarget target) {
        Stage s = get();
        if (s == null || !target.hasDepth()) {
            return false;
        }
        s.paint(target);
        return true;
    }

    private void paint(RenderTarget target) {
        long now = System.nanoTime();
        float dt = last == 0 ? 0.0f : FramePace.even(Math.min(0.1f, (now - last) / 1.0e9f));
        last = now;
        steer(dt);
        if (painter == null) {
            painter = new HaloModelFeature();
            lens = new ProjectionMatrixBuffer("halo stage");
        }
        double seconds = now / 1.0e9 % 86400.0;
        Map<Light, List<HaloModelFeature.Submit>> lit = new java.util.EnumMap<>(Light.class);
        List<HaloModelFeature.Submit> sky = new ArrayList<>();
        for (Thing t : things) {
            if (!here(t) || !t.ready()) {
                continue;
            }
            pose(t, seconds);
            List<HaloModelFeature.Submit> into = t.name.equals("sky") ? sky : lit.computeIfAbsent(Light.of(t), l -> new ArrayList<>());
            t.body.gather(into, t.name.equals("sky") ? new Vector3f() : eye);
            t.held.values().forEach(gun -> gun.gather(into, eye));
            if (dressed.add(t)) {
                effects.wear(t.body, () -> here(t));
            }
        }
        View anchor = views.get("light_anchor");
        Quaternionf anchorTurn = anchor == null ? new Quaternionf() : anchor.turn;
        Matrix4f view = new Matrix4f().rotation(new Quaternionf(look).conjugate());
        var encoder = RenderSystem.getDevice().createCommandEncoder();
        encoder.clearColorAndDepthTextures(target.getColorTexture(), new org.joml.Vector4f(0.02f, 0.02f, 0.03f, 1.0f), target.getDepthTexture(), 0.0);
        GpuBufferSlice fogBefore = RenderSystem.getShaderFog();
        RenderSystem.backupProjectionMatrix();
        try {
            // Near and far trade places: the game counts depth backwards.
            Matrix4f through = new Matrix4f().setPerspective(FOV, target.width / (float) Math.max(1, target.height), FAR, NEAR, true);
            RenderSystem.setProjectionMatrix(lens.getBuffer(through), ProjectionType.PERSPECTIVE);
            RenderSystem.setShaderFog(haze(0.0f, 0.0f, 0.0f, 1.0e7f, 1.1e7f));
            HaloLighting.stage = Light.GROUND.light(this, anchorTurn, look);
            painter.paint(target, sky, view);
            encoder.clearDepthTexture(target.getDepthTexture(), 0.0);
            RenderSystem.setShaderFog(haze(0.30f, 0.27f, 0.30f, 40.0f, 5200.0f));
            // All that is solid first; then what can be seen through, from far to near.
            for (boolean clear : new boolean[] {false, true}) {
                for (Light light : new Light[] {Light.STORM, Light.CLOUDS, Light.ARK, Light.SHIPS, Light.GROUND}) {
                    List<HaloModelFeature.Submit> some = lit.getOrDefault(light, List.of()).stream().filter(x -> x.clear() == clear).toList();
                    if (!some.isEmpty()) {
                        HaloLighting.stage = light.light(this, anchorTurn, look);
                        painter.paint(target, some, view);
                    }
                }
            }
            HaloLighting.stage = Light.GROUND.light(this, anchorTurn, look);
            RenderSystem.getModelViewStack().pushMatrix().set(view);
            try {
                effects.draw(target, eye, look, dt);
            } finally {
                RenderSystem.getModelViewStack().popMatrix();
            }
        } finally {
            HaloLighting.stage = null;
            RenderSystem.restoreProjectionMatrix();
            RenderSystem.setShaderFog(fogBefore);
        }
        FxPicture.INSTANCE.develop(target, picture, bloom);
        encoder.clearDepthTexture(target.getDepthTexture(), 0.0);
    }
}
