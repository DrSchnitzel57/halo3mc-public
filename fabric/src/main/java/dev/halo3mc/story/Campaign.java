package dev.halo3mc.story;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import dev.halo3mc.Halo3Mod;
import dev.halo3mc.combat.HaloWeapons;
import dev.halo3mc.mark.Marks;
import dev.halo3mc.scarab.HaloScarab;
import dev.halo3mc.scarab.Scarabs;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.level.saveddata.SavedData;
import net.minecraft.world.level.saveddata.SavedDataType;
import net.minecraft.world.phys.Vec3;

/**
 * Data-driven "Halo 3.5" 4-Act Open-World Campaign director.
 *
 * <p>Enabled by default on newly created worlds (both Survival and Creative) via the normal
 * Create New World screen toggles, and freely toggleable per-world or in {@code HALO SETTINGS} /
 * {@code /halo3 campaign} for existing or imported worlds.</p>
 *
 * <p>Zero forced day-timers: players freely explore, mine, build, and clear FOBs at their own pace,
 * and trigger story milestones whenever they visit the marked landmark (or enter the Nether / End).</p>
 */
public final class Campaign extends SavedData {
    public record Milestone(String id, int act, String title, String objective, String cutscene, String scene,
                            String landmark, int distance, int bearing, String trigger) {
    }

    private static final String RESOURCE = "/halo3mc/campaign.json";
    private static List<Milestone> spec;
    private static volatile Boolean pendingActive;
    private static volatile Boolean pendingCutscenes;

    private static final Codec<Campaign> CODEC = RecordCodecBuilder.create(i -> i.group(
            Codec.BOOL.optionalFieldOf("configured", false).forGetter(c -> c.configured),
            Codec.BOOL.fieldOf("active").forGetter(c -> c.active),
            Codec.BOOL.optionalFieldOf("cutscenes", true).forGetter(c -> c.cutscenes),
            Codec.STRING.listOf().fieldOf("completed").forGetter(c -> c.completed.stream().sorted().toList()),
            BlockPos.CODEC.optionalFieldOf("origin").forGetter(c -> Optional.ofNullable(c.origin)),
            Codec.BOOL.optionalFieldOf("early_nether_warned", false).forGetter(c -> c.earlyNetherWarned),
            Codec.LONG.optionalFieldOf("last_scarab_recall", -100000L).forGetter(c -> c.lastScarabRecall)
    ).apply(i, Campaign::new));

    private static final SavedDataType<Campaign> TYPE = new SavedDataType<>(
            Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "campaign"),
            () -> new Campaign(false, dev.halo3mc.HaloSettings.is(dev.halo3mc.HaloSettings.Rule.CAMPAIGN),
                    dev.halo3mc.HaloSettings.is(dev.halo3mc.HaloSettings.Rule.CUTSCENES),
                    List.of(), Optional.empty(), false, -100000L),
            CODEC, null);

    private boolean configured;
    private boolean active;
    private boolean cutscenes;
    private final Set<String> completed = new HashSet<>();
    private BlockPos origin;
    private boolean earlyNetherWarned;
    private long lastScarabRecall;

    private Campaign(boolean configured, boolean active, boolean cutscenes, List<String> completed, Optional<BlockPos> origin,
                     boolean earlyNetherWarned, long lastScarabRecall) {
        this.configured = configured;
        this.active = active;
        this.cutscenes = cutscenes;
        this.completed.addAll(completed);
        this.origin = origin.orElse(null);
        this.earlyNetherWarned = earlyNetherWarned;
        this.lastScarabRecall = lastScarabRecall;
    }

    /** Called from the normal Create New World screen toggles before a new world starts. */
    public static void prepareNextWorld(boolean campaignOn, boolean cutscenesOn) {
        pendingActive = campaignOn;
        pendingCutscenes = cutscenesOn;
    }

    public static void init() {
        ServerLifecycleEvents.SERVER_STARTED.register(server -> {
            Boolean nextAct = pendingActive;
            Boolean nextCut = pendingCutscenes;
            pendingActive = null;
            pendingCutscenes = null;
            if (dev.halo3mc.match.Lobby.ours(server)) {
                return;
            }
            Campaign c = of(server);
            if (!c.configured) {
                c.active = nextAct != null ? nextAct : dev.halo3mc.HaloSettings.is(dev.halo3mc.HaloSettings.Rule.CAMPAIGN);
                c.cutscenes = nextCut != null ? nextCut : dev.halo3mc.HaloSettings.is(dev.halo3mc.HaloSettings.Rule.CUTSCENES);
                c.configured = true;
                c.setDirty();
            }
        });
        ServerTickEvents.END_SERVER_TICK.register(Campaign::tick);
    }

    public static Campaign of(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(TYPE);
    }

    public static boolean active(MinecraftServer server) {
        if (server == null || dev.halo3mc.match.Lobby.ours(server) || !dev.halo3mc.HaloSettings.is(dev.halo3mc.HaloSettings.Rule.CAMPAIGN)) {
            return false;
        }
        return of(server).active;
    }

    public static boolean cutscenesEnabled(MinecraftServer server) {
        if (server == null || !dev.halo3mc.HaloSettings.is(dev.halo3mc.HaloSettings.Rule.CUTSCENES)) {
            return false;
        }
        return of(server).cutscenes;
    }

    /** In active Campaign worlds, wild Marines wait until after Commander Adeyemi's radio contact. */
    public static boolean marinesAllowed(MinecraftServer server) {
        if (!active(server)) {
            return true;
        }
        Campaign c = of(server);
        return c.done(Foothold.ID) || !Foothold.can() && (c.done("first_contact") || Story.of(server).since("radio") >= 0);
    }

    /** Elites come after the Arbiter has been found. */
    public static boolean elitesAllowed(MinecraftServer server) {
        return !active(server) || of(server).done("arbiter_rally");
    }

    /** Whether the story says where to go next, so that nothing else has to. */
    public static boolean leads(MinecraftServer server) {
        return active(server) && of(server).current() != null;
    }

    /** For trying things out: everything from a step on is still to come. */
    boolean back(int step) {
        List<Milestone> all = milestones();
        if (step < 0 || step >= all.size()) {
            return false;
        }
        for (int i = 0; i < all.size(); i++) {
            if (i < step) {
                completed.add(all.get(i).id());
            } else {
                completed.remove(all.get(i).id());
            }
        }
        setDirty();
        return true;
    }

    /** A mission of the {@link Saga} is over. */
    void told(String id, List<ServerPlayer> who) {
        if (!completed.add(id)) {
            return;
        }
        setDirty();
        for (ServerPlayer p : who) {
            Story.of(p.level().getServer()).happened(p, id);
        }
    }

    /** There is no Flood about before the wall in the Nether has been broken. */
    public static boolean floodAllowed(MinecraftServer server) {
        return !active(server) || of(server).done("vault_breach");
    }

    public static List<Milestone> milestones() {
        if (spec != null) {
            return spec;
        }
        List<Milestone> list = new ArrayList<>();
        try (InputStream in = Campaign.class.getResourceAsStream(RESOURCE)) {
            if (in != null) {
                JsonObject root = JsonParser.parseReader(new InputStreamReader(in, StandardCharsets.UTF_8)).getAsJsonObject();
                for (JsonElement el : root.getAsJsonArray("milestones")) {
                    JsonObject o = el.getAsJsonObject();
                    list.add(new Milestone(
                            o.get("id").getAsString(),
                            o.get("act").getAsInt(),
                            o.get("title").getAsString(),
                            o.get("objective").getAsString(),
                            o.has("cutscene") ? o.get("cutscene").getAsString() : "",
                            o.has("scene") ? o.get("scene").getAsString() : "",
                            o.has("landmark") ? o.get("landmark").getAsString() : "",
                            o.has("distance") ? o.get("distance").getAsInt() : 0,
                            o.has("bearing") ? o.get("bearing").getAsInt() : 0,
                            o.has("trigger") ? o.get("trigger").getAsString() : "landmark"
                    ));
                }
            }
        } catch (Exception ignored) {
        }
        spec = Collections.unmodifiableList(list);
        return spec;
    }

    public boolean done(String id) {
        return completed.contains(id);
    }

    public Milestone current() {
        for (Milestone m : milestones()) {
            if (!completed.contains(m.id())) {
                return m;
            }
        }
        return null;
    }

    public boolean scarabUnlocked() {
        return done("scarab_yard");
    }

    public String start(ServerPlayer player) {
        if (!active) {
            active = true;
            if (origin == null) {
                origin = player.blockPosition().immutable();
            }
            setDirty();
            trigger(player, milestones().getFirst());
            return "Halo 3.5 Survival Campaign started: " + milestones().getFirst().title();
        }
        return status();
    }

    public String status() {
        if (!active) {
            return "Sandbox mode (Campaign off). Enable 'Halo 3.5 Campaign' in Halo Settings or run '/halo3 campaign start'.";
        }
        Milestone next = current();
        if (next == null) {
            return "Halo 3.5 Survival Campaign complete (" + completed.size() + "/" + milestones().size() + "). Open sandbox active; Scarab recall unlocked.";
        }
        return "Act " + next.act() + " — " + next.title() + ": " + next.objective()
                + " (" + completed.size() + "/" + milestones().size() + " done)";
    }

    public Vec3 landmarkPos(ServerLevel overworld, Milestone m) {
        BlockPos base = origin != null ? origin : overworld.getRespawnData().pos();
        double rad = Math.toRadians(m.bearing());
        int x = base.getX() + (int) Math.round(Math.sin(rad) * m.distance());
        int z = base.getZ() + (int) Math.round(Math.cos(rad) * m.distance());
        int y = overworld.isLoaded(new BlockPos(x, 64, z))
                ? overworld.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, x, z)
                : base.getY();
        return new Vec3(x + 0.5, Math.max(overworld.getSeaLevel() + 1, y) + 2.0, z + 0.5);
    }

    /** Somebody has answered over the radio, which is what the second step is about; {@link Deck} has told it in its own way. */
    void heard(ServerPlayer player) {
        if (active && completed.add("first_contact")) {
            setDirty();
            Story story = Story.of(player.level().getServer());
            story.happened(player, "first_contact");
            story.happened(player, "radio");
        }
    }

    /** Manually advances the current milestone (useful for testing or skipping a stuck beat). */
    public String advance(ServerPlayer player) {
        if (!active) {
            return start(player);
        }
        Milestone next = current();
        if (next == null) {
            return "All Halo 3.5 campaign milestones are already complete.";
        }
        trigger(player, next);
        return "Triggered Act " + next.act() + " — " + next.title();
    }

    /** Recalls or repairs the player's captured Scarab once Scarab Yard is claimed. */
    public String recallScarab(ServerPlayer player) {
        if (!scarabUnlocked() && !player.isCreative()) {
            return "Claim the Brute Scarab Yard in Act 2 first to unlock FOB Scarab recall.";
        }
        ServerLevel level = player.level();
        long now = level.getGameTime();
        if (!player.isCreative() && now - lastScarabRecall < 20L * 90L) {
            long wait = (20L * 90L - (now - lastScarabRecall)) / 20L;
            return "FOB Scarab recovery ready in " + wait + "s.";
        }
        // If the player already has a nearby taken Scarab, repair/restore it instead of duplicating.
        for (HaloScarab existing : Scarabs.in(level)) {
            if (existing.taken() && existing.distanceToSqr(player) < 250.0 * 250.0) {
                existing.discard();
            }
        }
        Vec3 forward = Vec3.directionFromRotation(0.0f, player.getYRot());
        Vec3 spot = player.position().add(forward.scale(28.0));
        int top = level.getHeight(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, (int) Math.floor(spot.x), (int) Math.floor(spot.z));
        String err = Scarabs.drop(level, new Vec3(spot.x, top, spot.z), player.getYRot(), true);
        if (!err.isEmpty()) {
            return err;
        }
        lastScarabRecall = now;
        setDirty();
        return "Captured Scarab inbound from orbit ahead of your position.";
    }

    private void trigger(ServerPlayer player, Milestone m) {
        if (!completed.add(m.id())) {
            return;
        }
        setDirty();
        ServerLevel level = player.level();
        Story story = Story.of(level.getServer());
        story.happened(player, m.id());
        if (m.id().equals("first_contact")) {
            story.happened(player, "radio");
        } else if (m.id().equals("spire_meeting")) {
            story.happened(player, "monitor");
        }
        boolean opening = m.id().equals("dawn_awakening") && level.dimension() == Level.OVERWORLD;
        if (opening && Opening.begin(player, cutscenesEnabled(level.getServer()), at -> {
            origin = at.immutable();
            setDirty();
        })) {
            return;
        }
        Vec3 before = player.position();
        CutsceneStage.Staged staged = opening ? CutsceneStage.land(player)
                : CutsceneStage.stage(level, player, m.cutscene(), player.position(), player.getYRot());
        if (opening) {
            origin = player.blockPosition();
            Together.follow(player, before);
        }
        Vec3 anchor = player.position();
        boolean show = cutscenesEnabled(level.getServer());
        Runnable finish = () -> {
            staged.cleanup();
            CutsceneSpec.Definition def = CutsceneSpec.get(m.cutscene());
            boolean covered = def != null && (show ? def.sequence().stream().anyMatch(part -> part.scene().equals(m.scene()))
                    : def.scene().equals(m.scene()));
            if (!m.scene().isEmpty() && !covered && Script.scene(m.scene()) != null) {
                story.once(player, m.scene(), Story.Rank.STORY);
            }
            if (!opening) onMilestoneComplete(player, m);
        };
        // Give the starting kit before playback so disconnecting cannot forfeit it.
        if (opening) onMilestoneComplete(player, m);
        if (show) {
            Cutscene.play(player, m.cutscene(), anchor, staged.yaw(), staged.focusEntityId(), finish);
        } else {
            CutsceneSpec.Definition def = CutsceneSpec.get(m.cutscene());
            if (def != null && !def.scene().isEmpty() && Script.scene(def.scene()) != null) {
                story.once(player, def.scene(), Story.Rank.STORY);
            }
            finish.run();
        }
    }

    private void onMilestoneComplete(ServerPlayer player, Milestone m) {
        ServerLevel level = player.level();
        switch (m.id()) {
            case "dawn_awakening" -> {
                // Combat-ready immediately inside the Dawn wreck: AR + Magnum if empty-handed.
                if (!Moments.carriesGun(player)) {
                    dev.halo3mc.frontier.Bases.give(player, dev.halo3mc.combat.HaloGroundWeaponEntity.freshStack("assault_rifle"));
                    dev.halo3mc.frontier.Bases.give(player, dev.halo3mc.combat.HaloGroundWeaponEntity.freshStack("magnum"));
                }
            }
            case "fob_drop" -> {
                player.sendSystemMessage(Component.literal("[Halo 3.5] First FOB established — Marines are now active across the ring."));
            }
            case "scarab_yard" -> {
                player.sendSystemMessage(Component.literal("[Halo 3.5] Scarab Yard claimed! Use /halo3 campaign scarab anytime to recall or repair your captured Scarab."));
            }
            case "citadel_two_scarabs" -> {
                // Two Scarabs + Gorvane + allies are already staged live by CutsceneStage during the cutscene.
                player.sendSystemMessage(Component.literal("[Halo 3.5] Two Covenant Scarabs inbound! Call your Scarab with /halo3 campaign scarab!"));
            }
            default -> { }
        }
    }

    /** Where each of them is to go next. */
    private static final java.util.Map<java.util.UUID, Marks.Mark> AIMS = new java.util.HashMap<>();

    private static void aim(ServerPlayer player, Marks.Mark mark) {
        AIMS.put(player.getUUID(), mark);
        Marks.show(player, mark);
    }

    private static void tick(MinecraftServer server) {
        if (server.getTickCount() % 20 != 0) {
            // A mark is only there for as long as it is shown.
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                Marks.Mark aim = AIMS.get(player.getUUID());
                if (aim != null) {
                    Marks.show(player, aim);
                }
            }
            return;
        }
        AIMS.clear();
        if (!active(server)) {
            return;
        }
        Campaign campaign = of(server);
        ServerLevel overworld = server.overworld();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (!player.connection.hasClientLoaded() || !Story.hears(player) || Cutscene.watching(player)) {
                continue;
            }
            if (campaign.origin == null && player.level().dimension() == Level.OVERWORLD) {
                campaign.origin = player.blockPosition().immutable();
                campaign.setDirty();
            }

            // Early Nether Portal warning: if the player lights/approaches a Nether Portal before vault_breach.
            if (!campaign.earlyNetherWarned && !campaign.done("vault_breach")
                    && player.level().dimension() == Level.OVERWORLD
                    && nearBlock(player, Blocks.NETHER_PORTAL, 6)) {
                campaign.earlyNetherWarned = true;
                campaign.setDirty();
                CutsceneStage.Staged staged = CutsceneStage.stage(player.level(), player, "nether_early_warn", player.position(), player.getYRot());
                if (cutscenesEnabled(server)) {
                    Cutscene.play(player, "nether_early_warn", player.position(), staged.yaw(), staged.focusEntityId(), staged::cleanup);
                } else {
                    Story.of(server).once(player, "nether_early_warn", Story.Rank.STORY);
                    staged.cleanup();
                }
                continue;
            }

            Milestone next = campaign.current();
            if (next == null || next.id().equals("first_contact") && (Deck.busy(server) || Fall.in(player) || player.level() != overworld) || Saga.tells(server)) {
                continue;
            }
            if (!next.trigger().equals("spawn")) {
                Saga.aim(player, next.objective());
            }

            switch (next.trigger()) {
                case "spawn" -> {
                    if (player.level().dimension() == Level.OVERWORLD && !player.isPassenger() && Story.isChief(player)) {
                        campaign.trigger(player, next);
                    }
                }
                case "nether" -> {
                    if (player.level().dimension() == Level.NETHER) {
                        campaign.trigger(player, next);
                    } else if (player.level().dimension() == Level.OVERWORLD) {
                        Vec3 mark = campaign.landmarkPos(overworld, milestones().stream()
                                .filter(m -> m.id().equals("vault_breach")).findFirst().orElse(next));
                        aim(player, Marks.Mark.at("campaign", mark, Marks.Icon.GEM, Marks.Tone.STORY, "ENTER NETHER: " + next.title()));
                    }
                }
                case "end" -> {
                    if (player.level().dimension() == Level.END) {
                        campaign.trigger(player, next);
                    } else if (player.level().dimension() == Level.OVERWORLD) {
                        Vec3 mark = campaign.landmarkPos(overworld, next);
                        aim(player, Marks.Mark.at("campaign", mark, Marks.Icon.GEM, Marks.Tone.STORY, next.title()));
                        // Arriving at the Overworld Slipspace Gate landmark builds Humble Corner's pre-lit End Gate live.
                        if (player.position().distanceToSqr(mark) < 28.0 * 28.0 && Story.isChief(player)) {
                            campaign.trigger(player, next);
                        }
                    }
                }
                default -> {
                    if (player.level().dimension() == Level.OVERWORLD) {
                        Vec3 mark = campaign.landmarkPos(overworld, next);
                        aim(player, Marks.Mark.at("campaign", mark, Marks.Icon.GEM, Marks.Tone.STORY, next.title()));
                        if (player.position().distanceToSqr(mark) < 28.0 * 28.0 && Story.isChief(player)) {
                            campaign.trigger(player, next);
                        }
                    }
                }
            }
        }
    }

    private static boolean nearBlock(ServerPlayer player, net.minecraft.world.level.block.Block block, int radius) {
        BlockPos center = player.blockPosition();
        ServerLevel level = player.level();
        for (BlockPos pos : BlockPos.betweenClosed(center.offset(-radius, -3, -radius), center.offset(radius, 4, radius))) {
            if (level.getBlockState(pos).is(block)) {
                return true;
            }
        }
        return false;
    }
}
