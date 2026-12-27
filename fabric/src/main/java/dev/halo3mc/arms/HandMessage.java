package dev.halo3mc.arms;

import dev.halo3mc.Halo3Mod;
import java.util.List;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.Identifier;
import net.minecraft.world.phys.Vec3;

/**
 * What a player does with what is in his hands.
 *
 * @param left   whether it is the left hand's doing
 * @param volley what was fired or thrown, or null
 * @param seconds how long ago it happened, or for a swing which one in a row it is
 * @param entity whom it is about, or -1
 * @param name   the part of it that was struck
 */
public record HandMessage(What what, boolean left, Volley volley, Claims claims, float seconds, int entity, String name, Vec3 from,
                          Vec3 way) implements CustomPacketPayload {
    public enum What { FIRE, RELOAD, STOP_RELOAD, SWING, STRIKE, LUNGE, WIND_UP, DEPLOY, LIGHT }

    public static final Type<HandMessage> TYPE = new Type<>(Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "hand"));
    public static final StreamCodec<FriendlyByteBuf, HandMessage> CODEC = StreamCodec.of((buf, m) -> m.write(buf), HandMessage::read);
    private static final Claims NOTHING = new Claims(List.of());

    public static HandMessage of(What what, boolean left) {
        return new HandMessage(what, left, null, NOTHING, 0.0f, -1, "", Vec3.ZERO, Vec3.ZERO);
    }

    public static HandMessage fire(boolean left, Volley volley, Claims claims, float ago) {
        return new HandMessage(What.FIRE, left, volley, claims, ago, -1, "", Vec3.ZERO, Vec3.ZERO);
    }

    public static HandMessage strike(What what, int number, int entity, String skin, Vec3 at, Vec3 way) {
        return new HandMessage(what, false, null, NOTHING, number, entity, skin, at, way);
    }

    private void write(FriendlyByteBuf buf) {
        buf.writeEnum(what);
        buf.writeBoolean(left);
        if (what == What.FIRE) {
            ShotEvents.write(buf, volley);
            claims.write(buf);
            buf.writeFloat(seconds);
            return;
        }
        buf.writeFloat(seconds);
        buf.writeVarInt(entity + 1);
        buf.writeUtf(name, 128);
        buf.writeDouble(from.x);
        buf.writeDouble(from.y);
        buf.writeDouble(from.z);
        buf.writeFloat((float) way.x);
        buf.writeFloat((float) way.y);
        buf.writeFloat((float) way.z);
    }

    private static HandMessage read(FriendlyByteBuf buf) {
        What what = buf.readEnum(What.class);
        boolean left = buf.readBoolean();
        if (what == What.FIRE) {
            return fire(left, ShotEvents.volley(buf), Claims.read(buf), buf.readFloat());
        }
        return new HandMessage(what, left, null, NOTHING, buf.readFloat(), buf.readVarInt() - 1, buf.readUtf(128),
                new Vec3(buf.readDouble(), buf.readDouble(), buf.readDouble()), new Vec3(buf.readFloat(), buf.readFloat(), buf.readFloat()));
    }

    @Override
    public Type<HandMessage> type() {
        return TYPE;
    }
}
