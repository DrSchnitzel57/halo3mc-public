package dev.halo3mc.match;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;

/**
 * What has been chosen in the lobby.
 *
 * @param number  which of Bungie's variants of the kind
 * @param score   what it takes to win, 0 for what the variant says
 * @param minutes how long a round lasts at most, 0 for what the variant says, -1 for no end
 * @param places  how many play in all; bots take the places nobody has
 * @param skill   0 recruit to 3 legendary
 * @param teams   how many teams, where there are any
 * @param hurts    whether friends can hurt each other
 * @param breaks   whether the map can be broken
 * @param bases    whether enemies hold the best places in a battle royale
 * @param survival whether players use the full 9-slot Survival inventory &amp; HUD instead of Halo's 2-gun cap
 */
public record Setup(String map, String kind, int number, int score, int minutes, int places, int skill, int teams,
                    boolean hurts, boolean breaks, boolean bases, boolean survival) {
    public static final Setup USUAL = new Setup("guardian", "slayer", 0, 0, 0, 8, 1, 2, true, false, true, false);

    public static final Codec<Setup> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.STRING.optionalFieldOf("map", "guardian").forGetter(Setup::map),
            Codec.STRING.optionalFieldOf("game", "slayer").forGetter(Setup::kind),
            Codec.INT.optionalFieldOf("variant", 0).forGetter(Setup::number),
            Codec.INT.optionalFieldOf("score", 0).forGetter(Setup::score),
            Codec.INT.optionalFieldOf("minutes", 0).forGetter(Setup::minutes),
            Codec.INT.optionalFieldOf("players", 8).forGetter(Setup::places),
            Codec.INT.optionalFieldOf("bot_skill", 1).forGetter(Setup::skill),
            Codec.INT.optionalFieldOf("teams", 2).forGetter(Setup::teams),
            Codec.BOOL.optionalFieldOf("friendly_fire", true).forGetter(Setup::hurts),
            Codec.BOOL.optionalFieldOf("breakable", false).forGetter(Setup::breaks),
            Codec.BOOL.optionalFieldOf("enemy_bases", true).forGetter(Setup::bases),
            Codec.BOOL.optionalFieldOf("survival_inventory", false).forGetter(Setup::survival)
    ).apply(i, Setup::new));
    public static final StreamCodec<ByteBuf, Setup> STREAM = ByteBufCodecs.fromCodecTrusted(CODEC);

    /** What a level that is played along is, among the games. */
    public static final String CAMPAIGN = "campaign";

    /** Whether it is no match but one of the campaign's levels. */
    public boolean along() {
        return kind.equals(CAMPAIGN);
    }

    /** Within what can be played. */
    public Setup sane() {
        return new Setup(map, kind, Math.max(0, number), Math.clamp(score, 0, 1000), Math.clamp(minutes, -1, 60), kind.equals(Royale.KIND) ? Math.clamp(places, 10, 100) : Math.clamp(places, 1, 16),
                Math.clamp(skill, 0, 3), Math.clamp(teams, 2, 4), hurts, breaks, bases, survival);
    }

    public Setup on(String map) {
        return new Setup(map, kind, number, score, minutes, places, skill, teams, hurts, breaks, bases, survival);
    }

    /** Whether a game is one of finding things and building with them: it begins with Minecraft's whole inventory, all others with two guns. */
    public static boolean gathers(String kind) {
        return kind.equals("firefight") || kind.equals(Royale.KIND);
    }

    public Setup playing(String kind, int number) {
        // Whoever plays another variant of the same game keeps what he chose.
        boolean survival = kind.equals(this.kind) ? this.survival : gathers(kind);
        if (kind.equals(Royale.KIND) != this.kind.equals(Royale.KIND)) {
            boolean wide = kind.equals(Royale.KIND);
            return new Setup(wide && !dev.halo3mc.arena.Wilds.is(map) ? "wilds/anywhere" : map, kind, number, 0, 0, wide ? 50 : USUAL.places, skill, teams, hurts, breaks, bases, survival);
        }
        // No match is played in one of the campaign's levels.
        return new Setup(dev.halo3mc.arena.Arenas.MAPS.containsKey(map) || dev.halo3mc.arena.Wilds.made(map) ? map : USUAL.map, kind, number, 0, 0, places, skill, teams, hurts, breaks, bases, survival);
    }

    /** Where to begin in a level: nowhere, it is to be a world without a story. */
    public static final int ALONE = 99;

    /** @param from 0 for where they had got to, {@link #ALONE}, or one more than which of {@link dev.halo3mc.mission.Mission#POINTS} */
    public Setup along(String level, int from) {
        return new Setup(level, CAMPAIGN, from, 0, 0, places, skill, teams, hurts, breaks, bases, survival);
    }

    public Setup to(int score, int minutes) {
        return new Setup(map, kind, number, score, minutes, places, skill, teams, hurts, breaks, bases, survival);
    }

    public Setup with(int places, int skill) {
        return new Setup(map, kind, number, score, minutes, places, skill, teams, hurts, breaks, bases, survival);
    }

    public Setup guarded(boolean bases) {
        return new Setup(map, kind, number, score, minutes, places, skill, teams, hurts, breaks, bases, survival);
    }

    public Setup sides(int teams, boolean hurts, boolean breaks) {
        return new Setup(map, kind, number, score, minutes, places, skill, teams, hurts, breaks, bases, survival);
    }

    public Setup inventory(boolean survival) {
        return new Setup(map, kind, number, score, minutes, places, skill, teams, hurts, breaks, bases, survival);
    }
}
