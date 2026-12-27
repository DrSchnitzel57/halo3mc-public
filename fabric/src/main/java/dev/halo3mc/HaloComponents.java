package dev.halo3mc;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import io.netty.buffer.ByteBuf;
import net.minecraft.core.Registry;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.codec.ByteBufCodecs;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.resources.Identifier;

/**
 * Custom item data components: Halo weapon ammo/heat/reload state. Registered before items so
 * default components resolve (26.3 unobfuscated {@code DataComponentType.builder()}).
 */
public final class HaloComponents {
    /**
     * What is left in a gun.
     *
     * @param heat        0 to 100, where it locks up
     * @param reloadTicks ticks until a reload is done; 0 when none is going on
     * @param battery     1 full to 0 dead, for guns without rounds
     * @param hot         whether it has locked up and must cool right down
     * @param shots       counts every shot it ever fired, so that others can see it go off
     */
    public record WeaponState(int ammo, int reserve, float heat, int reloadTicks, float battery, boolean hot, int shots) {
        public static final Codec<WeaponState> CODEC = RecordCodecBuilder.create(i -> i.group(
                Codec.INT.fieldOf("ammo").orElse(0).forGetter(WeaponState::ammo),
                Codec.INT.fieldOf("reserve").orElse(0).forGetter(WeaponState::reserve),
                Codec.FLOAT.fieldOf("heat").orElse(0f).forGetter(WeaponState::heat),
                Codec.INT.fieldOf("reload_ticks").orElse(0).forGetter(WeaponState::reloadTicks),
                Codec.FLOAT.optionalFieldOf("battery", 1f).forGetter(WeaponState::battery),
                Codec.BOOL.optionalFieldOf("hot", false).forGetter(WeaponState::hot),
                Codec.INT.optionalFieldOf("shots", 0).forGetter(WeaponState::shots)
        ).apply(i, WeaponState::new));

        public static final StreamCodec<ByteBuf, WeaponState> STREAM_CODEC = StreamCodec.composite(
                ByteBufCodecs.VAR_INT, WeaponState::ammo,
                ByteBufCodecs.VAR_INT, WeaponState::reserve,
                ByteBufCodecs.FLOAT, WeaponState::heat,
                ByteBufCodecs.VAR_INT, WeaponState::reloadTicks,
                ByteBufCodecs.FLOAT, WeaponState::battery,
                ByteBufCodecs.BOOL, WeaponState::hot,
                ByteBufCodecs.VAR_INT, WeaponState::shots,
                WeaponState::new
        );

        public WeaponState(int ammo, int reserve, float heat, int reloadTicks) {
            this(ammo, reserve, heat, reloadTicks, 1f, false, 0);
        }
    }

    /** Which of {@code Shape}'s a Halo block will be put down in; nothing for the whole block. */
    public static final DataComponentType<Integer> SHAPE = Registry.register(BuiltInRegistries.DATA_COMPONENT_TYPE,
            Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "shape"),
            DataComponentType.<Integer>builder().persistent(Codec.intRange(0, 63)).networkSynchronized(ByteBufCodecs.VAR_INT).build());

    /** Which of {@code Trophies} a gun is; nothing for one like any other. */
    public static final DataComponentType<String> TROPHY = Registry.register(BuiltInRegistries.DATA_COMPONENT_TYPE,
            Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "trophy"),
            DataComponentType.<String>builder().persistent(Codec.STRING).networkSynchronized(ByteBufCodecs.STRING_UTF8).build());

    public static final DataComponentType<WeaponState> WEAPON_STATE = Registry.register(
            BuiltInRegistries.DATA_COMPONENT_TYPE,
            Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "weapon_state"),
            DataComponentType.<WeaponState>builder()
                    .persistent(WeaponState.CODEC)
                    .networkSynchronized(WeaponState.STREAM_CODEC)
                    .build()
    );

    /** On a gun that has overheated, until it has cooled down far enough to fire again; it goes wherever the gun goes. */
    public static final DataComponentType<net.minecraft.util.Unit> OVERHEAT_LATCH = Registry.register(
            BuiltInRegistries.DATA_COMPONENT_TYPE,
            Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "overheat_latch"),
            DataComponentType.<net.minecraft.util.Unit>builder()
                    .persistent(net.minecraft.util.Unit.CODEC)
                    .networkSynchronized(
                            StreamCodec.unit(net.minecraft.util.Unit.INSTANCE))
                    .build()
    );

    /** Touch the static initialiser during mod init, before the built-in registries freeze. */
    public static void init() {
        // referenced via the field so the class (and its registry entry) initialises eagerly
        WEAPON_STATE.getClass();
        OVERHEAT_LATCH.getClass();
    }

    private HaloComponents() {}
}
