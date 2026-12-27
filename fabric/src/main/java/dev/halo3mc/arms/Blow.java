package dev.halo3mc.arms;

import dev.halo3mc.arms.Arms.Hurt;
import dev.halo3mc.arms.Arms.Skin;
import net.minecraft.core.Holder;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.damagesource.DamageType;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec3;

/**
 * One of Halo's blows on its way through Minecraft's rules: what struck, how hard, where and on what. Things of
 * Halo's own making read all of it; for the rest it is damage of a kind like any other.
 */
public final class Blow extends DamageSource {
    /** Shows up in chat as what killed you. */
    public enum Kind {
        BULLET, PLASMA, NEEDLE, EXPLOSION, MELEE, FLAME, BEAM, CRASH;

        final ResourceKey<DamageType> key = ResourceKey.create(Registries.DAMAGE_TYPE,
                Identifier.fromNamespaceAndPath("halo3mc", name().toLowerCase(java.util.Locale.ROOT)));

        static Kind of(Hurt hurt) {
            if (hurt.wide() && !hurt.category.equals("melee") || hurt.kind.startsWith("explosion")) {
                return EXPLOSION;
            }
            return switch (hurt.category) {
                case "plasma" -> hurt.kind.equals("laser") ? BEAM : PLASMA;
                case "needle" -> NEEDLE;
                case "melee" -> MELEE;
                case "flame" -> FLAME;
                case "falling" -> CRASH;
                default -> hurt.kind.equals("melee") || hurt.kind.equals("cutting") ? MELEE
                        : hurt.kind.equals("collision") ? CRASH : hurt.kind.startsWith("plasma") ? PLASMA : BULLET;
            };
        }
    }

    public final Hurt hurt;
    /** Halo points before any armour. */
    public final float points;
    /** The part it struck; for a blast, the whole. */
    public final Skin skin;
    public final Vec3 at;
    /** The way it was going. */
    public final Vec3 way;
    /** Whether it struck the thing itself rather than reaching it through the air. */
    public final boolean direct;
    /** Whether it lands on somebody who never saw it coming. */
    public boolean behind;

    public Blow(ServerLevel level, Entity what, Entity who, Hurt hurt, float points, Skin skin, Vec3 at, Vec3 way, boolean direct) {
        super(type(level, Kind.of(hurt)), what, who);
        this.hurt = hurt;
        this.points = points;
        this.skin = skin;
        this.at = at;
        this.way = way;
        this.direct = direct;
    }

    public Kind kind() {
        return Kind.of(hurt);
    }

    private static Holder<DamageType> type(ServerLevel level, Kind kind) {
        var types = level.registryAccess().lookupOrThrow(Registries.DAMAGE_TYPE);
        var found = types.get(kind.key);
        return found.isPresent() ? found.get() : level.damageSources().generic().typeHolder();
    }

    @Override
    public Vec3 getSourcePosition() {
        // Minecraft turns and pushes people away from here: from whoever shot, or from the middle of the blast.
        return direct && getEntity() != null ? getEntity().position() : at;
    }

    /** Whether it can kill with one hit to an unprotected head. */
    public boolean toTheHead(Arms.Body body) {
        if (!direct || !hurt.headshots()) {
            return false;
        }
        Arms.Section s = body == null ? null : body.section(skin.section());
        return body == null ? skin.name().equals("head") : s != null && s.headshots();
    }
}
