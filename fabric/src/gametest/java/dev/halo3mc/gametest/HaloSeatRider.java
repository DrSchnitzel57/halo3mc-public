package dev.halo3mc.gametest;

import com.mojang.authlib.GameProfile;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.GameType;
import net.minecraft.world.level.Level;

/**
 * A second body for the vehicle seat rules, and the reason the Mongoose rear-seat gate can say
 * anything at all about a passenger.
 *
 * <p>The client gametest harness models exactly one client: {@code ClientGameTestContext} offers
 * only {@code worldBuilder()} (one Minecraft, one player), so a second real player cannot be put
 * into a seat here. Every shortcut is closed off by something specific:</p>
 * <ul>
 *   <li>Fabric's {@code FakePlayer} overrides {@code startRiding(Entity, boolean, boolean)} to
 *       return {@code false}, so it refuses to board;</li>
 *   <li>26.3's {@code Entity.addPassenger} throws outright ("Use x.startRiding(y), not
 *       y.addPassenger(x)"), so there is no way around {@code startRiding};</li>
 *   <li>{@code ServerPlayer.startRiding} mounts and then syncs the mount through
 *       {@code this.connection.teleport(...)}, so a player with no network connection throws
 *       {@code NullPointerException} the moment it boards.</li>
 * </ul>
 *
 * <p>{@link Player} is the one class in that hierarchy that mounts through vanilla's own
 * {@code Entity.startRiding} with nothing behind it but {@code gameMode()}. So this is a real
 * {@code Player} entity: it boards with the same call the Chief uses, lands in the hull's own
 * passenger list at a real seat index, and is positioned by the hull's seat markers like any other
 * rider.</p>
 *
 * <p><b>What it does not prove.</b> It has no client and no connection, so it cannot exercise a
 * second client's own seat computation or the network round trip behind it. The gate that uses it
 * says so in its own words.</p>
 */
public final class HaloSeatRider extends Player {
    public HaloSeatRider(Level level, GameProfile profile) {
        super(level, profile);
    }

    @Override
    public GameType gameMode() {
        return GameType.SURVIVAL;
    }
}
