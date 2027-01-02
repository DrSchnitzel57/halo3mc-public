package dev.halo3mc.match;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.phys.Vec3;

/**
 * A match as one of its players sees it.
 *
 * @param stage  0 before it begins, 1 in a round, 2 between two, 3 over
 * @param left   ticks until the stage ends, less than 0 when nothing ends it
 * @param points what each team has, all rounds together
 * @param me     which of the seats is his, less than 0 for none
 * @param back   ticks until he is back: 0 while he lives, less than 0 when he does not come back
 * @param killer the seat of whoever got him, or less than 0
 * @param corpse the body he left
 * @param tracker how far his motion tracker sees, in blocks
 * @param note   how it stands, where points do not say it
 * @param where  what the place he is at is called, on a map somebody built; empty for nothing
 * @param stand  where his team is shown before it begins, and whoever has won when it is over; null where there is no room for that
 * @param faces  which way they look there, as Minecraft counts
 */
public record MatchView(String map, String kind, String title, int stage, int left, int goal, int round, int rounds, int teams, int[] points,
                        List<Chair> chairs, List<Sign> signs, int me, int back, int killer, int corpse, boolean carries, float tracker, String note, String where, boolean survival,
                        Vec3 stand, float faces) {
    public record Chair(UUID id, String name, boolean bot, int team, int colour, int score, int kills, int deaths, int assists, int best,
                        boolean here, boolean alive, boolean zombie, boolean crowned, int entity, int medals, String gun) {
    }

    /**
     * Something that shows through walls.
     *
     * @param seat  whose head it hangs over, or less than 0
     * @param number which one of several it is, or 0
     * @param shape for a place one can stand in: 0 none, 1 sphere, 2 cylinder, 3 box
     */
    public record Sign(String kind, Vec3 at, int team, int seat, float share, int number, int shape, float wide, float deep, float up, float down, float turn) {
    }

    public Chair mine() {
        return me >= 0 && me < chairs.size() ? chairs.get(me) : null;
    }

    public boolean friend(Chair a, Chair b) {
        return a == b || a != null && b != null && (teams > 0 && a.team == b.team || kind.equals("infection") && a.zombie == b.zombie
                || kind.equals("juggernaut") && a.crowned == b.crowned || kind.equals("royale") && a.team == b.team);
    }

    void write(FriendlyByteBuf b) {
        b.writeUtf(map);
        b.writeUtf(kind);
        b.writeUtf(title);
        b.writeByte(stage);
        b.writeVarInt(left + 1);
        b.writeVarInt(goal);
        b.writeByte(round);
        b.writeByte(rounds);
        b.writeByte(teams);
        b.writeVarIntArray(points);
        b.writeVarInt(chairs.size());
        for (Chair c : chairs) {
            b.writeUUID(c.id);
            b.writeUtf(c.name);
            b.writeByte((c.bot ? 1 : 0) | (c.here ? 2 : 0) | (c.alive ? 4 : 0) | (c.zombie ? 8 : 0) | (c.crowned ? 16 : 0));
            b.writeByte(c.team);
            b.writeByte(c.colour);
            b.writeInt(c.score);
            b.writeVarInt(c.kills);
            b.writeVarInt(c.deaths);
            b.writeVarInt(c.assists);
            b.writeVarInt(c.best);
            b.writeVarInt(c.entity + 1);
            b.writeVarInt(c.medals);
            b.writeUtf(c.gun);
        }
        b.writeVarInt(signs.size());
        for (Sign s : signs) {
            b.writeUtf(s.kind);
            b.writeDouble(s.at.x);
            b.writeDouble(s.at.y);
            b.writeDouble(s.at.z);
            b.writeByte(s.team);
            b.writeByte(s.seat);
            b.writeFloat(s.share);
            b.writeByte(s.number);
            b.writeByte(s.shape);
            if (s.shape > 0) {
                b.writeFloat(s.wide);
                b.writeFloat(s.deep);
                b.writeFloat(s.up);
                b.writeFloat(s.down);
                b.writeFloat(s.turn);
            }
        }
        b.writeByte(me);
        b.writeVarInt(back + 1);
        b.writeByte(killer);
        b.writeVarInt(corpse + 1);
        b.writeBoolean(carries);
        b.writeFloat(tracker);
        b.writeUtf(note);
        b.writeUtf(where);
        b.writeBoolean(survival);
        b.writeBoolean(stand != null);
        if (stand != null) {
            b.writeDouble(stand.x);
            b.writeDouble(stand.y);
            b.writeDouble(stand.z);
            b.writeFloat(faces);
        }
    }

    static MatchView read(FriendlyByteBuf b) {
        String map = b.readUtf(), kind = b.readUtf(), title = b.readUtf();
        int stage = b.readByte(), left = b.readVarInt() - 1, goal = b.readVarInt(), round = b.readByte(), rounds = b.readByte(), teams = b.readByte();
        int[] points = b.readVarIntArray(16);
        List<Chair> chairs = new ArrayList<>();
        for (int n = Math.min(128, b.readVarInt()); n > 0; n--) {
            UUID id = b.readUUID();
            String name = b.readUtf();
            int is = b.readByte();
            chairs.add(new Chair(id, name, (is & 1) != 0, b.readByte(), b.readByte(), b.readInt(), b.readVarInt(), b.readVarInt(), b.readVarInt(),
                    b.readVarInt(), (is & 2) != 0, (is & 4) != 0, (is & 8) != 0, (is & 16) != 0, b.readVarInt() - 1, b.readVarInt(), b.readUtf()));
        }
        List<Sign> signs = new ArrayList<>();
        for (int n = Math.min(256, b.readVarInt()); n > 0; n--) {
            String what = b.readUtf();
            Vec3 at = new Vec3(b.readDouble(), b.readDouble(), b.readDouble());
            int team = b.readByte(), seat = b.readByte();
            float share = b.readFloat();
            int number = b.readByte(), shape = b.readByte();
            signs.add(shape > 0 ? new Sign(what, at, team, seat, share, number, shape, b.readFloat(), b.readFloat(), b.readFloat(), b.readFloat(), b.readFloat())
                    : new Sign(what, at, team, seat, share, number, 0, 0, 0, 0, 0, 0));
        }
        int me = b.readByte(), back = b.readVarInt() - 1, killer = b.readByte(), corpse = b.readVarInt() - 1;
        boolean carries = b.readBoolean();
        float tracker = b.readFloat();
        String note = b.readUtf(), where = b.readUtf();
        boolean survival = b.readBoolean(), shown = b.readBoolean();
        Vec3 at = shown ? new Vec3(b.readDouble(), b.readDouble(), b.readDouble()) : null;
        return new MatchView(map, kind, title, stage, left, goal, round, rounds, teams, points, chairs, signs, me, back, killer, corpse, carries, tracker, note, where, survival,
                at, shown ? b.readFloat() : 0.0f);
    }
}
