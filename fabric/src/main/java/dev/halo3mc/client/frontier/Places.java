package dev.halo3mc.client.frontier;

import dev.halo3mc.client.Halo3Client;
import dev.halo3mc.client.forge.ForgeList;
import dev.halo3mc.client.menu.ListScreen;
import dev.halo3mc.client.menu.Picker.Choice;
import dev.halo3mc.combat.HaloWeapons;
import dev.halo3mc.frontier.Bases;
import dev.halo3mc.frontier.FrontierNet.Row;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.minecraft.client.Minecraft;

/** One of Halo's lists over the world: what is out there, what a base has on its rack, and whom to call by radio. */
public final class Places {
    private static final String[] WAYS = {"south", "southwest", "west", "northwest", "north", "northeast", "east", "southeast"};
    private static final String[] HOLDERS = {"Nobody there", "Held by the UNSC", "Held by the Covenant", "Overrun by the Flood"};

    private Places() {
    }

    /** The world map key. */
    public static void map() {
        FrontierClient.ask("map", 0L, "");
    }

    static void open(String what) {
        Minecraft mc = Minecraft.getInstance();
        mc.gui.setScreen(switch (what) {
            case "guns" -> new ListScreen("WEAPON RACK", Places::guns, false);
            case "radio" -> new ListScreen("RADIO", Places::radio, true);
            default -> new ListScreen("KNOWN PLACES", Places::places, true);
        });
    }

    private static Row here() {
        long key = FrontierClient.places().here();
        return FrontierClient.places().rows().stream().filter(r -> r.key() == key && key != 0L).findFirst().orElse(null);
    }

    // ------------------------------------------------------------------ what there is

    private static String way(double dx, double dz) {
        return WAYS[Math.floorMod(Math.round(Math.toDegrees(Math.atan2(-dx, dz)) / 45.0), 8)];
    }

    private static List<Choice> places() {
        Minecraft mc = Minecraft.getInstance();
        List<Choice> out = new ArrayList<>();
        if (mc.player == null) {
            return out;
        }
        if (ForgeList.may()) {
            out.add(new Choice("Forge", "Put troops, machines, ships and whole battles where you look. The " + Halo3Client.FORGE_KEY.getTranslatedKeyMessage().getString() + " key does the same.", -1, false,
                    List.of(), ForgeList::open));
        }
        List<Row> rows = new ArrayList<>(FrontierClient.places().rows());
        rows.sort(Comparator.comparingDouble(r -> Math.hypot(r.x() - mc.player.getX(), r.z() - mc.player.getZ())));
        for (Row r : rows) {
            double dx = r.x() - mc.player.getX(), dz = r.z() - mc.player.getZ();
            int far = (int) Math.round(Math.hypot(dx, dz));
            String where = far < 45 ? "You are there." : far + " m " + way(dx, dz) + ".";
            String about = where + "\n" + (r.state() == 2 ? "Nothing left to do there." : HOLDERS[r.holder()] + "." + (r.boss().isEmpty() ? "" : "\n" + r.boss() + " leads them.")) + (r.state() == 1 ? "\nUNDER ATTACK" : "")
                    + (r.holder() == 1 ? "\nStrength " + r.level() + " of 3, orders left: " + r.orders() : "");
            List<Choice> of = new ArrayList<>();
            if (r.holder() == 1) {
                if (far >= 45) {
                    of.add(new Choice("Travel there", about, -1, false, List.of(), () -> {
                        FrontierClient.ask("travel", r.key(), "");
                        Minecraft.getInstance().gui.setScreen(null);
                    }));
                }
                of.add(new Choice(r.home() ? "Respawn elsewhere" : "Respawn here", r.home() ? "Come back where you slept again." : "Come back here whenever you die.", -1, r.home(),
                        List.of(), () -> {
                            FrontierClient.ask("home", r.key(), "");
                            map();
                        }));
            }
            out.add(new Choice(r.name(), about, -1, false, of, null, r.holder() == 1 ? "outpost" : r.kind()));
        }
        if (rows.isEmpty()) {
            out.add(new Choice("Nothing yet", "Go and look around. Smoke, lights and towers can be seen from afar.", -1, false, List.of(), null));
        }
        return out;
    }

    private static List<Choice> guns() {
        Row base = here();
        List<Choice> out = new ArrayList<>();
        for (int i = 0; i < Bases.GUNS.size(); i++) {
            for (String id : Bases.GUNS.get(i)) {
                var item = HaloWeapons.weaponItem(id);
                if (item == null) {
                    continue;
                }
                boolean has = base != null && base.level() > i;
                out.add(new Choice(item.getDefaultInstance().getHoverName().getString() + (has ? "" : "  -  not yet"), has ? "Take one, fully loaded." : "The base has to be stronger for that.", -1, false, List.of(),
                        has ? () -> FrontierClient.ask("gun", 0L, id) : null));
            }
        }
        return out;
    }

    private static List<Choice> radio() {
        Row base = here();
        int level = base == null ? 0 : base.level(), orders = base == null ? 0 : base.orders();
        List<Choice> out = new ArrayList<>();
        for (Bases.Order o : Bases.ORDERS) {
            boolean can = level >= o.level() && orders >= o.cost();
            String wrong = level < o.level() ? "The base needs strength " + o.level() + " for that." : orders < o.cost() ? "Not enough orders left." : "";
            out.add(new Choice(o.title() + (can ? "" : "  -  not yet"), o.about() + "\n\nTakes " + o.cost() + (o.cost() == 1 ? " order" : " orders") + ", " + orders + " left." + (wrong.isEmpty() ? "" : "\n" + wrong), -1,
                    false, List.of(), can ? () -> {
                        FrontierClient.ask("call", 0L, o.id());
                        Minecraft.getInstance().gui.setScreen(null);
                    } : null, o.id()));
        }
        out.add(new Choice("Supplies", "If you have ore to spare, the base can use it: more orders, and a stronger base." + (level > 0 && level < 3 ? "\n\nStrength " + (level + 1) + ": "
                + Math.min(100, (base == null ? 0 : base.given()) * 100 / Bases.KEPT[level + 1]) + " percent" : ""), -1, false, supplies(), null));
        out.add(new Choice("Other places", "Where to go from here.", -1, false, List.of(), Places::map));
        return out;
    }

    /** What he carries that a base can use. */
    private static List<Choice> supplies() {
        List<Choice> out = new ArrayList<>();
        var p = Minecraft.getInstance().player;
        Bases.WORTH.forEach((item, worth) -> {
            int n = p == null ? 0 : p.getInventory().countItem(item);
            if (n > 0) {
                int all = n * worth;
                out.add(new Choice(item.getDefaultInstance().getHoverName().getString() + " x" + n, all >= Bases.ORDER ? "Worth " + all / Bases.ORDER + (all / Bases.ORDER == 1 ? " order." : " orders.")
                        : "Not quite worth an order by itself, but it counts.", -1, false, List.of(), () -> FrontierClient.ask("supply", 0L,
                        net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(item).toString())));
            }
        });
        if (out.isEmpty()) {
            out.add(new Choice("Nothing the base can use", "Iron, copper, gold, redstone, quartz, amethyst, obsidian, emeralds, diamonds and netherite.", -1, false, List.of(), null));
        }
        return out;
    }
}
