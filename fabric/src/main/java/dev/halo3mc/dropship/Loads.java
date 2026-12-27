package dev.halo3mc.dropship;

import dev.halo3mc.dropship.Dropships.Cargo;
import dev.halo3mc.dropship.Dropships.Load;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** What dropships are known to bring. The squads are those Halo's missions send: a Brute leads, Grunts and Jackals follow. */
public final class Loads {
    private static final Map<String, Map<String, Load>> ALL = Map.of("phantom", phantom(), "pelican", pelican());

    private Loads() {
    }

    public static List<String> names(String ship) {
        return List.copyOf(ALL.getOrDefault(ship, Map.of()).keySet());
    }

    public static Load of(String ship, String name) {
        return ALL.get(ship).get(name);
    }

    private static Map<String, Load> phantom() {
        Map<String, Load> out = new LinkedHashMap<>();
        out.put("troops", Load.of("grunt", false, "brute_captain", "brute", "grunt", "grunt", "grunt", "jackal", "jackal", "grunt"));
        out.put("brutes", Load.of("grunt", false, "brute_captain", "brute", "brute", "brute"));
        out.put("grunts", Load.of("grunt", false, "grunt_major", "grunt", "grunt", "grunt", "grunt", "grunt", "grunt", "grunt", "grunt", "grunt"));
        out.put("lift", Load.of("", true, "brute_captain", "brute", "grunt", "grunt", "jackal", "jackal", "grunt", "grunt"));
        out.put("hunters", Load.of("grunt", true, "hunter", "hunter"));
        out.put("wraith", Load.of("grunt", true, "grunt", "grunt").with(new Cargo("wraith", List.of("brute", "grunt"))));
        out.put("ghosts", Load.of("grunt", true, "grunt", "grunt").with(new Cargo("ghost", List.of("grunt")), new Cargo("ghost", List.of("grunt"))));
        out.put("choppers", Load.of("grunt", true, "grunt", "grunt").with(new Cargo("chopper", List.of("brute")), new Cargo("chopper", List.of("brute"))));
        return out;
    }

    private static Map<String, Load> pelican() {
        Map<String, Load> out = new LinkedHashMap<>();
        out.put("marines", Load.of("marine", false, "marine_sgt", "marine", "marine", "marine", "marine", "marine"));
        out.put("odst", Load.of("marine", false, "odst", "odst", "odst", "odst"));
        out.put("warthog", Load.of("marine", false, "marine", "marine").with(new Cargo("warthog", List.of())));
        out.put("scorpion", Load.of("marine", false, "marine", "marine").with(new Cargo("scorpion", List.of())));
        out.put("mongoose", Load.of("marine", false, "marine", "marine").with(new Cargo("mongoose", List.of())));
        out.put("gauss_hog", Load.of("marine", false, "marine", "marine").with(new Cargo("gauss_hog", List.of())));
        out.put("hornet", Load.of("marine", false, "marine", "marine").with(new Cargo("hornet", List.of())));
        return out;
    }
}
