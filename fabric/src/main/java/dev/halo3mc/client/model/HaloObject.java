package dev.halo3mc.client.model;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One kit object: its model, its ranks, its paint and the values it works out for its materials.
 * Written by {@code converter/h3ek/objects.py}.
 */
public final class HaloObject {
    /** A value the object computes: {@code out = function(in)}, silent while {@code off} is zero. */
    public record Export(String input, String output, String off, String scale, HaloFunction function) { }

    /** One permutation a variant may use in a region. A null name leaves the region empty. */
    public record Option(String permutation, float weight, Map<String, String> states) { }

    /** Another object worn at a marker (a turret, a shield emitter, a rocket pod). */
    public record Worn(String parentMarker, String ownMarker, String object) { }

    /**
     * Something an object always carries: engine glow, exhaust, a hum.
     *
     * @param primary   the value of the object that switches it on and drives it; empty for always
     * @param secondary its second value, or empty
     */
    public record Attachment(String kind, String path, String marker, String primary, String secondary) { }

    public record Variant(String name, float value, Map<String, List<Option>> regions, List<Worn> worn) { }

    private record Paint(String variant, float weight, float[] low, float[] high) { }

    public final String key;
    /** Empty for a shot that is nothing but its effects. */
    public final String modelPath;
    /** Kit path of its animation graph, or empty. */
    public final String animation;
    /** The physics model it falls by, and what its surface does when it does; may be empty. */
    public final String physics;
    public final String surfaces;
    /** First-person model and animation graph by whose hands: spartan, elite. */
    public final Map<String, String> firstPerson;
    public final Map<String, String> firstPersonAnimation;
    /** For creatures: the markers weapons hang from, right then left. */
    public final String rightHand;
    public final String leftHand;
    /** For weapons: how it is carried (rifle, pistol, ...) and its short name (ar, br, ...). */
    public final String heldClass;
    public final String heldName;
    private final Map<String, String> whole = new LinkedHashMap<>();
    private final Map<String, Variant> variants = new LinkedHashMap<>();
    private final Map<String, Export> exports = new HashMap<>();
    private final List<List<Paint>> paint = new ArrayList<>();
    public final String defaultVariant;
    public final Attachment[] attachments;
    /** How its shield shimmers, seen from outside and from within; may be empty. */
    public final String shimmer;
    public final String shimmerFirst;

    HaloObject(String key, JsonObject json) {
        this.key = key;
        this.modelPath = string(json, "model");
        shimmer = string(json, "shimmer");
        shimmerFirst = string(json, "shimmer_first");
        if (json.has("whole")) {
            json.getAsJsonObject("whole").entrySet().forEach(e -> whole.put(e.getKey(), text(e.getValue())));
        }
        for (JsonElement v : array(json, "variants")) {
            Variant variant = variant(v.getAsJsonObject());
            variants.putIfAbsent(variant.name(), variant);
        }
        defaultVariant = json.has("default") ? json.get("default").getAsString() : "";
        for (JsonElement channel : array(json, "colours")) {
            List<Paint> rows = new ArrayList<>();
            for (JsonElement row : channel.getAsJsonArray()) {
                JsonObject r = row.getAsJsonObject();
                rows.add(new Paint(r.get("variant").getAsString(), r.get("weight").getAsFloat(),
                        HaloFunction.floats(r.getAsJsonArray("lo")), HaloFunction.floats(r.getAsJsonArray("hi"))));
            }
            paint.add(rows);
        }
        for (JsonElement f : array(json, "functions")) {
            JsonObject r = f.getAsJsonObject();
            exports.putIfAbsent(r.get("out").getAsString(), new Export(string(r, "in"), string(r, "out"),
                    string(r, "off"), string(r, "scale"),
                    r.has("fn") ? HaloFunction.parse(r.getAsJsonObject("fn")) : null));
        }
        JsonArray carried = array(json, "attachments");
        attachments = new Attachment[carried.size()];
        for (int i = 0; i < attachments.length; i++) {
            JsonArray a = carried.get(i).getAsJsonArray();
            attachments[i] = new Attachment(a.get(0).getAsString(), a.get(1).getAsString(), a.get(2).getAsString(),
                    a.get(3).getAsString(), a.get(4).getAsString());
        }
        firstPerson = texts(json, "first_person");
        firstPersonAnimation = texts(json, "first_person_animation");
        animation = string(json, "animation");
        physics = string(json, "physics");
        surfaces = string(json, "surfaces");
        JsonArray hands = array(json, "hands");
        rightHand = hands.size() > 0 ? hands.get(0).getAsString() : "right_hand";
        leftHand = hands.size() > 1 ? hands.get(1).getAsString() : "left_hand";
        JsonArray holds = array(json, "holds");
        heldClass = holds.size() > 0 && !holds.get(0).getAsString().isEmpty() ? holds.get(0).getAsString() : "unarmed";
        heldName = holds.size() > 1 && !holds.get(1).getAsString().isEmpty() ? holds.get(1).getAsString() : "any";
    }

    private static Map<String, String> texts(JsonObject json, String key) {
        Map<String, String> out = new HashMap<>();
        if (json.has(key)) {
            json.getAsJsonObject(key).entrySet().forEach(e -> out.put(e.getKey(), text(e.getValue())));
        }
        return Map.copyOf(out);
    }

    private static Variant variant(JsonObject json) {
        Map<String, List<Option>> regions = new LinkedHashMap<>();
        for (var region : json.getAsJsonObject("regions").entrySet()) {
            List<Option> options = new ArrayList<>();
            for (JsonElement o : region.getValue().getAsJsonArray()) {
                JsonArray row = o.getAsJsonArray();
                Map<String, String> states = new HashMap<>();
                if (row.size() > 2) {
                    row.get(2).getAsJsonObject().entrySet().forEach(e -> states.put(e.getKey(), text(e.getValue())));
                }
                options.add(new Option(text(row.get(0)), row.get(1).getAsFloat(), states));
            }
            regions.put(region.getKey(), options);
        }
        List<Worn> worn = new ArrayList<>();
        for (JsonElement o : array(json, "objects")) {
            JsonObject r = o.getAsJsonObject();
            worn.add(new Worn(string(r, "at"), string(r, "own"), string(r, "object") + "." + string(r, "type")));
        }
        return new Variant(json.get("name").getAsString(), json.get("value").getAsFloat(), regions, worn);
    }

    private static String text(JsonElement e) {
        return e == null || e.isJsonNull() ? null : e.getAsString();
    }

    private static String string(JsonObject json, String key) {
        return json.has(key) && !json.get(key).isJsonNull() ? json.get(key).getAsString() : "";
    }

    private static JsonArray array(JsonObject json, String key) {
        return json.has(key) ? json.getAsJsonArray(key) : new JsonArray();
    }

    Export export(String name) {
        return exports.get(name);
    }

    public Variant variant(String name) {
        Variant v = variants.get(name);
        return v != null ? v : variants.get(defaultVariant);
    }

    public Map<String, Variant> variants() {
        return variants;
    }

    /**
     * The permutation shown in every region.
     *
     * @param state Halo's damage state for a region: default, minor, medium, major or destroyed;
     *              "off" hides the region
     * @param roll  0..1, fixed per creature, for regions that list several choices
     */
    public Map<String, String> pieces(String variantName, java.util.function.Function<String, String> state, float roll) {
        Map<String, String> out = new LinkedHashMap<>(whole);
        Variant variant = variant(variantName);
        if (variant != null) {
            variant.regions().forEach((region, options) -> {
                Option option = pick(options, roll);
                String name = option.permutation();
                String now = state.apply(region);
                if ("off".equals(now)) {
                    name = null;
                } else if (now != null && !now.equals("default") && option.states().get(now) != null) {
                    name = option.states().get(now);
                }
                out.put(region, name);
            });
        }
        return out;
    }

    private static Option pick(List<Option> options, float roll) {
        float total = 0.0f;
        for (Option o : options) {
            total += o.weight();
        }
        if (total <= 0.0f) {
            return options.get(Math.min((int) (roll * options.size()), options.size() - 1));
        }
        float at = roll * total;
        for (Option o : options) {
            at -= o.weight();
            if (at < 0.0f && o.weight() > 0.0f) {
                return o;
            }
        }
        return options.getFirst();
    }

    /** Paint channel 0..3 of a variant, or null when the object has none. */
    public float[] colour(int channel, String variantName, float roll) {
        if (channel >= paint.size()) {
            return null;
        }
        List<Paint> rows = paint.get(channel);
        List<Paint> named = rows.stream().filter(p -> p.variant().equals(variantName)).toList();
        List<Paint> any = named.isEmpty() ? rows.stream().filter(p -> p.variant().isEmpty()).toList() : named;
        if (any.isEmpty()) {
            return null;
        }
        Paint p = any.get(Math.min((int) (roll * any.size()), any.size() - 1));
        float t = any.size() == 1 ? roll : roll * any.size() % 1.0f;
        float[] out = new float[3];
        for (int i = 0; i < 3; i++) {
            out[i] = p.low()[i] + (p.high()[i] - p.low()[i]) * t;
        }
        return out;
    }
}
