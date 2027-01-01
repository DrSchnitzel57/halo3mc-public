package dev.halo3mc.client.model;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * How one object looks right now: which meshes are on, its paint, and its place among the ranks.
 * Looks are shared and never change; ask for another one when the object is damaged.
 */
public final class HaloLook {
    private static final Map<String, HaloLook> CACHE = new ConcurrentHashMap<>();
    private static final int ROLLS = 8;
    private static final float[] WHITE = {1.0f, 1.0f, 1.0f};

    public final HaloModel model;
    public final HaloObject object;
    public final int[] meshes;
    private final Map<String, String> pieces;
    /** The same numbers as a value, so looks showing the same pieces draw together. */
    final java.util.List<Integer> meshList;
    final boolean hasSolid;
    final boolean hasClear;
    public boolean hasSolid() {
        return hasSolid;
    }

    public boolean hasClear() {
        return hasClear;
    }

    /** Paint channels 0..3 as amounts of light, twelve floats. */
    public final float[] paint = new float[12];
    /** Whether it wears the stripes of a match's player (1) or none (0): the Chief has none. */
    float stripes = 1.0f;
    /** Whether its glow has the colour of its paint (1), as the wall around a hill does. */
    float tinted;
    public final float variant;
    /** Radius around the model origin that holds the whole thing, blocks. */
    public final float radius;

    private HaloLook(HaloModel model, HaloObject object, String variantName, Map<String, String> pieces, float roll) {
        this.model = model;
        this.object = object;
        this.pieces = pieces;
        this.meshes = model.meshes(pieces);
        this.meshList = java.util.Arrays.stream(meshes).boxed().toList();
        boolean anySolid = false;
        boolean anyClear = false;
        for (int mesh : meshes) {
            for (HaloModel.Part part : model.meshes[mesh].parts()) {
                anySolid |= !part.clear();
                anyClear |= part.clear();
            }
        }
        this.hasSolid = anySolid;
        this.hasClear = anyClear;
        HaloObject.Variant v = object == null ? null : object.variant(variantName);
        variant = v == null ? 0.0f : v.value();
        for (int channel = 0; channel < 4; channel++) {
            float[] c = object == null ? null : object.colour(channel, variantName, roll);
            for (int i = 0; i < 3; i++) {
                paint[channel * 3 + i] = c == null ? WHITE[i] : c[i];
            }
        }
        if (object != null && object.key.startsWith("objects/characters/masterchief/")) {
            stripes = 0.0f;
        }
        float far = 0.0f;
        for (int mesh : meshes) {
            float[] b = model.meshes[mesh].box();
            float x = Math.max(Math.abs(b[0]), Math.abs(b[3]));
            float y = Math.max(Math.abs(b[1]), Math.abs(b[4]));
            float z = Math.max(Math.abs(b[2]), Math.abs(b[5]));
            far = Math.max(far, x * x + y * y + z * z);
        }
        radius = (float) Math.sqrt(far);
    }

    /** The look of one of the game's ids, untouched; null when the kit library does not have it. */
    public static HaloLook of(String id) {
        return of(id, 0);
    }

    /**
     * @param seed the creature's own number: settles paint shade and spare armour choices
     */
    public static HaloLook of(String id, int seed) {
        return of(id, seed, "", null);
    }

    /**
     * @param states region to damage state ("medium", "destroyed", ...); its text form keys the cache
     * @param states may be null for an undamaged object
     */
    public static HaloLook of(String id, int seed, String stateKey, Map<String, String> states) {
        HaloModels.Entry entry = HaloModels.entry(id);
        if (entry == null) {
            return null;
        }
        int roll = Math.floorMod(seed * 0x9E3779B9 >>> 16, ROLLS);
        String key = id + "/" + roll + "/" + stateKey;
        HaloLook look = CACHE.get(key);
        if (look != null) {
            return look;
        }
        HaloModel model = HaloModels.model(entry.modelPath());
        if (model == null) {
            return null;
        }
        float at = (roll + 0.5f) / ROLLS;
        Map<String, String> pieces = entry.object() == null ? model.firstPieces()
                : entry.object().pieces(entry.variant(), r -> states == null ? null : states.getOrDefault(r,
                        states.get("*")), at);
        look = new HaloLook(model, entry.object(), entry.variant(), pieces, at);
        String team = states == null ? null : states.get(dev.halo3mc.entity.HaloMobEntity.PAINT);
        if (team != null) {
            look.wear(Integer.parseInt(team));
        }
        CACHE.put(key, look);
        return look;
    }

    private final java.util.Map<Integer, HaloLook> painted = new java.util.concurrent.ConcurrentHashMap<>();

    /** The same thing in the colours of a team; less than 0 for its own. */
    public HaloLook painted(int team) {
        return team < 0 ? this : painted.computeIfAbsent(team, t -> {
            HaloLook look = new HaloLook(this);
            look.wear(t);
            return look;
        });
    }

    private HaloLook(HaloLook of) {
        model = of.model;
        object = of.object;
        pieces = of.pieces;
        meshes = of.meshes;
        meshList = of.meshList;
        hasSolid = of.hasSolid;
        hasClear = of.hasClear;
        variant = of.variant;
        radius = of.radius;
        System.arraycopy(of.paint, 0, paint, 0, paint.length);
    }

    /** Puts it in the colours of a team. */
    private void wear(int team) {
        dev.halo3mc.match.MatchFile file = dev.halo3mc.match.MatchFile.get();
        if (file == null || team < 0 || team >= file.teams.length) {
            return;
        }
        stripes = 1.0f;
        for (int i = 0; i < 3; i++) {
            float c = file.teams[team][i];
            paint[i] = c;
            paint[3 + i] = c;
            paint[6 + i] = 0.75f;
            paint[9 + i] = c * 0.3f + 0.02f;
        }
    }

    /** A weapon's first-person model with the weapon's own functions, or null. */
    public static HaloLook firstPerson(String id, boolean elite) {
        HaloModels.Entry entry = HaloModels.entry(id);
        if (entry == null || entry.object() == null) {
            return null;
        }
        Map<String, String> hands = entry.object().firstPerson;
        String path = hands.getOrDefault(elite ? "elite" : "spartan", hands.get("spartan"));
        if (path == null) {
            return null;
        }
        String key = "fp/" + id + "/" + elite;
        HaloLook look = CACHE.get(key);
        if (look != null) {
            return look;
        }
        HaloModel model = HaloModels.model(path);
        if (model == null) {
            return null;
        }
        look = new HaloLook(model, entry.object(), entry.variant(), model.firstPieces(), 0.5f);
        CACHE.put(key, look);
        return look;
    }

    /** Starts fetching everything this look needs, so it is ready before it is first seen. */
    /** Whether everything it shows has been read, or never will be. */
    public boolean ready() {
        boolean all = true;
        for (int mesh : meshes) {
            for (HaloModel.Part part : model.meshes[mesh].parts()) {
                for (HaloMaterial.Slot slot : model.materials[part.material()].slots) {
                    HaloTextures.Entry e = slot == null ? null : HaloTextures.get(slot);
                    all &= e == null || e.ready() || e.failed;
                }
            }
        }
        return all;
    }

    /** The same for what hangs on something and has its paint. */
    public static HaloLook of(HaloModel model, HaloLook on) {
        HaloLook look = of(model);
        System.arraycopy(on.paint, 0, look.paint, 0, look.paint.length);
        look.tinted = on.tinted;
        look.prepare();
        return look;
    }

    /** One that shines in a colour of its own, amounts of light. */
    public static HaloLook of(HaloModel model, float r, float g, float b) {
        HaloLook look = of(model);
        look.tinted = 1.0f;
        look.tint(r, g, b);
        look.prepare();
        return look;
    }

    public void tint(float r, float g, float b) {
        paint[0] = r;
        paint[1] = g;
        paint[2] = b;
    }

    /** The look of something without a file of its own. */
    public static HaloLook of(HaloModel model) {
        return new HaloLook(model, null, "", model.firstPieces(), 0.5f);
    }

    /** Sends for its pictures. @return whether all of them are there, or will never be */
    public boolean prepare() {
        boolean all = true;
        for (int mesh : meshes) {
            for (HaloModel.Part part : model.meshes[mesh].parts()) {
                for (HaloMaterial.Slot slot : model.materials[part.material()].slots) {
                    if (slot != null) {
                        HaloTextures.Entry e = HaloTextures.get(slot);
                        all &= e.ready() || e.failed;
                    }
                }
            }
        }
        return all;
    }

    /** Whether a marker belongs to something this look shows. */
    public boolean has(HaloModel.Marker marker) {
        if (marker.region() < 0 || marker.region() >= model.regions.length || marker.permutation() < 0) {
            return true;
        }
        HaloModel.Region region = model.regions[marker.region()];
        return marker.permutation() < region.permutations().size()
                && region.permutations().get(marker.permutation()).name().equals(pieces.get(region.name()));
    }

    /** Whether something it shows carries a marker of this name. */
    public boolean has(String marker) {
        for (HaloModel.Marker m : model.markers) {
            if (m.name().equals(marker) && has(m)) {
                return true;
            }
        }
        return false;
    }

    /** Bind-pose box around everything shown: low x, y, z then high x, y, z. */
    public float[] bounds() {
        float[] out = null;
        for (int mesh : meshes) {
            float[] b = model.meshes[mesh].box();
            if (out == null) {
                out = b.clone();
                continue;
            }
            for (int i = 0; i < 3; i++) {
                out[i] = Math.min(out[i], b[i]);
                out[i + 3] = Math.max(out[i + 3], b[i + 3]);
            }
        }
        return out == null ? new float[6] : out;
    }

    static void clear() {
        CACHE.clear();
    }
}
