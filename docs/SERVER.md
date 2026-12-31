# Playing with friends

Everybody needs three things: Minecraft 26.4.1 with Fabric and Fabric API, the same `halo3mc.jar`, and Halo's files made from **his own copy** of Halo 3
([README](../README.md) says how). Nobody may hand his converted files on, so the game never sends them to anybody.

## In your own world

1. Open the world, press Esc, and choose **Open to LAN**. Up to 8 players.
2. Friends in the same network find it under Multiplayer. Friends elsewhere need a way in: forward the port on your router, or use a
   tool such as Tailscale that puts your computers into one private network.

Whoever comes in late, dies or drops out comes back beside the others. Your computer does the work of the server as well as your own game.

## A server of its own

Better for more than two or three, and for a world that stays open while you are away.

1. Get Java 25 and the [Fabric server](https://fabricmc.net/use/server/) for 26.4.1. Start it once, set `eula=true` in `eula.txt`.
2. Put these into its `mods` folder: Fabric API, `halo3mc.jar`, `halo3mc-core-assets.jar` and the maps and levels you want to play. No Sodium, no Iris: they only draw.
3. Give it memory: `java -Xmx6G -jar fabric-server-launch.jar nogui`.
4. In `server.properties`: `max-players=8`, `view-distance=10`, `simulation-distance=8`. Keep `online-mode=true`.
5. A new server lets in only whom you name: type `whitelist add FriendsName` in its window for each of you.
6. Make yourself an operator with `op YourName` there. Then everything works as at home: `/spawn`, `/halo3 match`, `/halo3 settings`.

The server's own settings count for everybody (`config/halo3mc/settings.json`, or `/halo3 settings`).

## When somebody cannot join

- **"You are not white-listed on this server!"**: `whitelist add HisName` in the server's window.
- **"You and this server have different versions of Halo 3.5"**: both need the same `halo3mc.jar`. The other files can stay.
- **"… does not have Guardian"**: he has not converted that map. He can still play in worlds and on the maps he has.
- **He falls through the ground of a Halo map**: his files are from an older converter. He converts them again.

## Lag

Bots, vehicles and bullets are worked out by the server, so it needs a quick processor more than a graphics card. What matters most for a player is how
long the way to the server takes, not how fast his line is.
