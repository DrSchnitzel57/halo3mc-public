package dev.halo3mc.frontier;

import dev.halo3mc.Halo3Mod;
import java.util.Map;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerPlayer;

/** Minecraft's own advancements for what happens in the war; {@code tools/feats.py} writes them down. */
final class Feats {
    /** What the news about a place is worth. */
    private static final Map<String, String> NEWS = Map.ofEntries(Map.entry("found", "horizon"), Map.entry("rescued", "survivors"), Map.entry("captured", "beachhead"), Map.entry("held", "hold"),
            Map.entry("called", "call"), Map.entry("supplied", "supplies"), Map.entry("raid_over", "village"), Map.entry("scarab_down", "scarab"), Map.entry("scarab_taken", "mine"), Map.entry("leader_down", "leader"));

    private Feats() {
    }

    static void did(ServerPlayer p, String what) {
        var feat = p.level().getServer().getAdvancements().get(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "war/" + what));
        if (feat != null) {
            p.getAdvancements().award(feat, "done");
        }
    }

    static void heard(ServerPlayer p, String news, Site where) {
        String feat = NEWS.get(news);
        if (feat != null && !(news.equals("found") && where != null && where.ours())) {
            did(p, feat);
        }
        if (news.equals("captured") && Frontier.of(p.level()).sites().stream().filter(s -> s.ours() && s.known.contains(p.getUUID())).count() >= 3) {
            did(p, "three");
        }
    }
}
