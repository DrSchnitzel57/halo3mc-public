package dev.halo3mc.arms;

import dev.halo3mc.Halo3Mod;
import dev.halo3mc.arms.Arms.Act;
import dev.halo3mc.arms.Arms.Hurt;
import dev.halo3mc.arms.Arms.Material;
import dev.halo3mc.arms.Arms.Round;
import dev.halo3mc.arms.Arms.Weapon;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;

/** What players are told about shots, blows and effects around them, in the order it happened. */
public record ShotEvents(List<Event> events) implements CustomPacketPayload {
    public static final Type<ShotEvents> TYPE = new Type<>(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "shots"));
    public static final StreamCodec<FriendlyByteBuf, ShotEvents> CODEC = StreamCodec.of((buf, p) -> p.write(buf), ShotEvents::read);

    public sealed interface Event {
        /** Where it happened, for deciding who hears of it. */
        Vec3 where();
    }

    /** A gun went off, or something was thrown. */
    public record Fired(Volley volley) implements Event {
        @Override
        public Vec3 where() {
            return volley.from();
        }
    }

    /** A shot of a volley struck something. {@code entity} is -1 for the ground. */
    public record Met(int owner, int number, int index, int contact, Act act, Vec3 at, Vec3 normal, Vec3 before,
                      Material material, int entity, String skin) implements Event {
        @Override
        public Vec3 where() {
            return at;
        }
    }

    /** The countdown of a shot began. */
    public record Lit(int owner, int number, int index, Vec3 at) implements Event {
        @Override
        public Vec3 where() {
            return at;
        }
    }

    /** A shot went off; {@code combined} when it was one of many that went off together. */
    public record Burst(int owner, int number, int index, Round round, Vec3 at, Vec3 normal, int entity, boolean combined)
            implements Event {
        @Override
        public Vec3 where() {
            return at;
        }
    }

    /** One of Halo's effects at a place in the world. */
    public record Shown(String effect, Vec3 at, Vec3 normal, Vec3 way) implements Event {
        @Override
        public Vec3 where() {
            return at;
        }
    }

    /** One of Halo's effects that stays with a marker of something. */
    public record Worn(String effect, int entity, String marker, Vec3 at) implements Event {
        @Override
        public Vec3 where() {
            return at;
        }
    }

    /** Something touched a surface: what the table of its kind says comes of that. */
    public record Touched(String table, int row, Material material, Vec3 at, Vec3 normal, Vec3 way) implements Event {
        @Override
        public Vec3 where() {
            return at;
        }
    }

    /** You were hurt: by what, from where and how much of it got through the shield. */
    public record Felt(Hurt hurt, Vec3 at, Vec3 way, float shield, float body, int by) implements Event {
        @Override
        public Vec3 where() {
            return at;
        }
    }

    @Override
    public Type<ShotEvents> type() {
        return TYPE;
    }

    // ------------------------------------------------------------------ writing it down

    /** Kit paths are long; both sides know them all, so a number will do. */
    private static final class Names {
        final Arms arms;
        final Map<Integer, Weapon> weapons = new HashMap<>();
        final Map<Integer, Round> rounds = new HashMap<>();
        final Map<Integer, Hurt> hurts = new HashMap<>();
        final Map<Integer, Material> materials = new HashMap<>();

        Names(Arms arms) {
            this.arms = arms;
            arms.weapons.values().forEach(w -> weapons.put(w.path.hashCode(), w));
            arms.rounds.values().forEach(r -> rounds.put(r.path.hashCode(), r));
            arms.hurts.values().forEach(h -> hurts.put(h.path.hashCode(), h));
            arms.materials.values().forEach(m -> materials.put(m.name.hashCode(), m));
        }
    }

    private static volatile Names names;

    private static Names names() {
        Names n = names;
        if (n == null || n.arms != Arms.get()) {
            n = new Names(Arms.get());
            names = n;
        }
        return n;
    }

    static Weapon weapon(int number) {
        return names().weapons.get(number);
    }

    private static void write(FriendlyByteBuf buf, Vec3 v) {
        buf.writeDouble(v.x);
        buf.writeDouble(v.y);
        buf.writeDouble(v.z);
    }

    private static Vec3 place(FriendlyByteBuf buf) {
        return new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble());
    }

    private static void small(FriendlyByteBuf buf, Vec3 v) {
        buf.writeFloat((float) v.x);
        buf.writeFloat((float) v.y);
        buf.writeFloat((float) v.z);
    }

    private static Vec3 small(FriendlyByteBuf buf) {
        return new Vec3(buf.readFloat(), buf.readFloat(), buf.readFloat());
    }

    static void write(FriendlyByteBuf buf, Volley v) {
        buf.writeInt(v.weapon() == null ? 0 : v.weapon().path.hashCode());
        buf.writeByte(v.barrel());
        buf.writeInt(v.round().path.hashCode());
        buf.writeVarInt(v.owner());
        buf.writeVarInt(v.number());
        buf.writeByte(v.slot());
        write(buf, v.from());
        // The way decides everything after it, so it goes across unrounded.
        write(buf, v.way());
        buf.writeFloat(v.stray());
        buf.writeFloat(v.least());
        buf.writeInt(v.seed());
        buf.writeFloat(v.pace());
        buf.writeVarInt(v.target() + 1);
        buf.writeFloat(v.targetHeight());
        buf.writeVarInt(v.machine() + 1);
    }

    /** Null when this side does not know the gun or the round. */
    static Volley volley(FriendlyByteBuf buf) {
        int gun = buf.readInt();
        int barrel = buf.readByte();
        Weapon w = names().weapons.get(gun);
        Round round = names().rounds.get(buf.readInt());
        Volley v = new Volley(w, barrel, round, buf.readVarInt(), buf.readVarInt(), buf.readByte(), place(buf), place(buf),
                buf.readFloat(), buf.readFloat(), buf.readInt(), buf.readFloat(), buf.readVarInt() - 1, buf.readFloat(), buf.readVarInt() - 1);
        return round == null || gun != 0 && (w == null || barrel < 0 || barrel >= w.barrels.size()) ? null : v;
    }

    private void write(FriendlyByteBuf buf) {
        buf.writeVarInt(events.size());
        for (Event event : events) {
            switch (event) {
                case Fired e -> {
                    buf.writeByte(0);
                    write(buf, e.volley);
                }
                case Met e -> {
                    buf.writeByte(1);
                    buf.writeVarInt(e.owner);
                    buf.writeVarInt(e.number);
                    buf.writeVarInt(e.index);
                    buf.writeVarInt(e.contact);
                    buf.writeByte(e.act.ordinal());
                    write(buf, e.at);
                    small(buf, e.normal);
                    small(buf, e.before);
                    buf.writeInt(e.material == null ? 0 : e.material.name.hashCode());
                    buf.writeVarInt(e.entity + 1);
                    buf.writeUtf(e.skin);
                }
                case Lit e -> {
                    buf.writeByte(2);
                    buf.writeVarInt(e.owner);
                    buf.writeVarInt(e.number);
                    buf.writeVarInt(e.index);
                    write(buf, e.at);
                }
                case Burst e -> {
                    buf.writeByte(3);
                    buf.writeVarInt(e.owner);
                    buf.writeVarInt(e.number);
                    buf.writeVarInt(e.index);
                    buf.writeInt(e.round.path.hashCode());
                    write(buf, e.at);
                    small(buf, e.normal);
                    buf.writeVarInt(e.entity + 1);
                    buf.writeBoolean(e.combined);
                }
                case Shown e -> {
                    buf.writeByte(4);
                    buf.writeUtf(e.effect);
                    write(buf, e.at);
                    small(buf, e.normal);
                    small(buf, e.way);
                }
                case Worn e -> {
                    buf.writeByte(5);
                    buf.writeUtf(e.effect);
                    buf.writeVarInt(e.entity);
                    buf.writeUtf(e.marker);
                    write(buf, e.at);
                }
                case Touched e -> {
                    buf.writeByte(7);
                    buf.writeUtf(e.table);
                    buf.writeByte(e.row);
                    buf.writeInt(e.material == null ? 0 : e.material.name.hashCode());
                    write(buf, e.at);
                    small(buf, e.normal);
                    small(buf, e.way);
                }
                case Felt e -> {
                    buf.writeByte(6);
                    buf.writeInt(e.hurt == null ? 0 : e.hurt.path.hashCode());
                    write(buf, e.at);
                    small(buf, e.way);
                    buf.writeFloat(e.shield);
                    buf.writeFloat(e.body);
                    buf.writeVarInt(e.by + 1);
                }
            }
        }
    }

    private static ShotEvents read(FriendlyByteBuf buf) {
        int count = buf.readVarInt();
        List<Event> events = new ArrayList<>(Math.min(count, 1024));
        for (int i = 0; i < count; i++) {
            Event e = switch (buf.readByte()) {
                case 0 -> {
                    Volley v = volley(buf);
                    yield v == null ? null : new Fired(v);
                }
                case 1 -> new Met(buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), buf.readVarInt(),
                        Act.values()[Math.clamp(buf.readByte(), 0, Act.values().length - 1)], place(buf), small(buf), small(buf),
                        names().materials.get(buf.readInt()), buf.readVarInt() - 1, buf.readUtf());
                case 2 -> new Lit(buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), place(buf));
                case 3 -> {
                    Burst b = new Burst(buf.readVarInt(), buf.readVarInt(), buf.readVarInt(), names().rounds.get(buf.readInt()),
                            place(buf), small(buf), buf.readVarInt() - 1, buf.readBoolean());
                    yield b.round == null ? null : b;
                }
                case 4 -> new Shown(buf.readUtf(), place(buf), small(buf), small(buf));
                case 5 -> new Worn(buf.readUtf(), buf.readVarInt(), buf.readUtf(), place(buf));
                case 6 -> new Felt(names().hurts.get(buf.readInt()), place(buf), small(buf), buf.readFloat(), buf.readFloat(),
                        buf.readVarInt() - 1);
                case 7 -> {
                    Touched t = new Touched(buf.readUtf(), buf.readByte(), names().materials.get(buf.readInt()), place(buf), small(buf), small(buf));
                    yield t.material == null ? null : t;
                }
                default -> throw new IllegalStateException("An event of a kind this version does not know");
            };
            if (e != null) {
                events.add(e);
            }
        }
        return new ShotEvents(events);
    }
}
