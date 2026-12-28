package dev.halo3mc;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.suggestion.Suggestions;
import dev.halo3mc.combat.HaloWeapons;
import dev.halo3mc.entity.HaloEntities;
import dev.halo3mc.entity.HaloFactions;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Whatever can be named in {@code /halo3} is offered while typing, and is exactly what it takes; a wrong name is answered
 * with the right ones.
 */
class HaloCommandsSuggestionTest {

    static {
        net.minecraft.SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        // The entity-registration phase (intrusive holders + unfrozen writes, open for mods in a
        // game JVM between bootstrap and freeze) is closed when bootStrap() returns; reopen both
        // latches for ENTITY_TYPE so HaloEntities' static registration — the vehicle suggestion
        // source — can class-init here exactly like it does at mod init in a game.
        try {
            var registry = net.minecraft.core.registries.BuiltInRegistries.ENTITY_TYPE;
            var holders = net.minecraft.core.MappedRegistry.class.getDeclaredField("unregisteredIntrusiveHolders");
            holders.setAccessible(true);
            holders.set(registry, new java.util.IdentityHashMap<Object, Object>());
            var frozen = net.minecraft.core.MappedRegistry.class.getDeclaredField("frozen");
            frozen.setAccessible(true);
            frozen.setBoolean(registry, false);
            Class.forName("dev.halo3mc.entity.HaloEntities");
            frozen.setBoolean(registry, true);
        } catch (ReflectiveOperationException | LinkageError e) {
            throw new AssertionError("cannot reopen the ENTITY_TYPE registration phase for JUnit", e);
        }
    }

    // ------------------------------------------------------------- harness

    /** Records what the command answers (success and failure land here as plain strings). */
    private static final class Recorder implements CommandSource {
        final List<String> messages = new ArrayList<>();

        @Override
        public void sendSystemMessage(Component message) {
            messages.add(message.getString());
        }

        @Override
        public boolean acceptsSuccess() {
            return true;
        }

        @Override
        public boolean acceptsFailure() {
            return true;
        }

        @Override
        public boolean shouldInformAdmins() {
            return true;
        }
    }

    private static CommandSourceStack source(Recorder recorder) {
        // No player/server is needed on any path under test: every failing-value branch answers
        // before getPlayerOrException, and every suggestion provider reads static/disk state only.
        return new CommandSourceStack(recorder, Vec3.ZERO, Vec2.ZERO, (ServerLevel) null,
                PermissionSet.ALL_PERMISSIONS, (MinecraftServer) null, (Entity) null);
    }

    @Test
    void playerCannotMutateWorldOrGlobalSettingsButCanGetHelpAndLeave() throws Exception {
        var player = new CommandSourceStack(new Recorder(), Vec3.ZERO, Vec2.ZERO, null,
                PermissionSet.NO_PERMISSIONS, (MinecraftServer) null, (Entity) null);
        var d = dispatcher();
        for (String sub : List.of("tower", "map reset", "battle stop", "spawn grunt", "arena",
                "settings destruction FULL", "legendary", "scarab start", "vehicle ghost", "phantom", "fob rally abandon test 1",
                "fob vehicle abandon test 1", "landmark", "stats reload", "weapon battle_rifle",
                "match start guardian slayer", "match stop")) {
            assertThrows(CommandSyntaxException.class, () -> d.execute("halo3 " + sub, player), sub);
        }
        assertTrue(d.execute("halo3 help", player) > 0);
        for (String sub : List.of("match lobby", "match join", "match leave", "map leave")) {
            assertTrue(d.parse("halo3 " + sub, player).getContext().getCommand() != null, sub);
        }
    }

    private static CommandDispatcher<CommandSourceStack> dispatcher() {
        CommandDispatcher<CommandSourceStack> d = new CommandDispatcher<>();
        HaloCommands.register(d);
        return d;
    }

    private static net.minecraft.commands.suggestions.SuggestionContext suggestionContext() {
        return new net.minecraft.commands.suggestions.SuggestionContext() {
            @Override public PermissionSet permissions() { return PermissionSet.ALL_PERMISSIONS; }
            @Override public net.minecraft.world.flag.FeatureFlagSet enabledFeatures() { return net.minecraft.world.flag.FeatureFlagSet.of(); }
            @Override public java.util.Collection<String> onlinePlayerNames() { return List.of(); }
            @Override public java.util.Collection<String> allTeams() { return List.of(); }
            @Override public java.util.stream.Stream<net.minecraft.resources.Identifier> availableSounds() { return java.util.stream.Stream.empty(); }
            @Override public java.util.stream.Stream<net.minecraft.resources.Identifier> availablePostEffects() { return java.util.stream.Stream.empty(); }
            @Override public net.minecraft.server.MinecraftServer server() { return null; }
            @Override public net.minecraft.world.level.Level level() { return null; }
            @Override public Set<net.minecraft.resources.ResourceKey<net.minecraft.world.level.Level>> levels() { return Set.of(); }
            @Override public net.minecraft.world.entity.Entity entity() { return null; }
            @Override public Vec3 position() { return Vec3.ZERO; }
            @Override public net.minecraft.core.HolderLookup.Provider holderLookups() { return null; }
            @Override public java.util.concurrent.CompletableFuture<Suggestions> suggestObjectiveNames(com.mojang.brigadier.context.CommandContext<?> c, com.mojang.brigadier.suggestion.SuggestionsBuilder b) { return Suggestions.empty(); }
            @Override public java.util.concurrent.CompletableFuture<Suggestions> customSuggestion(com.mojang.brigadier.context.CommandContext<?> c) { return Suggestions.empty(); }
            @Override public <E> java.util.concurrent.CompletableFuture<Suggestions> suggestRegistryElements(com.mojang.brigadier.context.CommandContext<?> c, net.minecraft.resources.ResourceKey<? extends net.minecraft.core.Registry<? extends E>> k, ElementSuggestionType t, com.mojang.brigadier.suggestion.SuggestionsBuilder b, java.util.function.Predicate<E> p) { return Suggestions.empty(); }
        };
    }

    /** Tab-completion at the END of {@code input} — the client's cursor position when it asks.
     *  The leading slash is stripped because vanilla's command layer does the same before it
     *  hands the string to Brigadier (raw Brigadier treats "/halo3" as an unknown literal). */
    private static List<String> suggestions(CommandDispatcher<CommandSourceStack> d, String input) {
        Suggestions s;
        try {
            var box = net.minecraft.commands.SuggestionBox.fromFullTree(d);
            var parse = box.parse(stripSlash(input), suggestionContext());
            s = parse.computeSuggestions(input.length() - 1).join();
        } catch (Exception e) {
            throw new AssertionError("completion for '" + input + "' threw " + e, e);
        }
        return s.getList().stream().map(Suggestion::getText).toList();
    }

    private static String stripSlash(String input) {
        return input.startsWith("/") ? input.substring(1) : input;
    }

    private static Set<String> set(String... values) {
        return new LinkedHashSet<>(List.of(values));
    }

    /** Runs {@code input} and returns the recorded answer; fails if the run threw an exception. */
    private static List<String> run(CommandDispatcher<CommandSourceStack> d, String input) {
        Recorder recorder = new Recorder();
        try {
            d.execute(stripSlash(input), source(recorder));
        } catch (CommandSyntaxException e) {
            throw new AssertionError(input + " answered with a raw exception: " + e.getMessage(), e);
        }
        return recorder.messages;
    }

    private static String singleFailure(List<String> messages) {
        assertEquals(1, messages.size(), "expected exactly one answer message");
        return messages.get(0);
    }

    // ------------------------------------------------- suggestion sources per argument

    @Test
    void mapsCompleteWhereverOneIsAskedFor() {
        CommandDispatcher<CommandSourceStack> d = dispatcher();
        Set<String> maps = dev.halo3mc.arena.Arenas.MAPS.keySet();
        assertEquals(new java.util.TreeSet<>(dev.halo3mc.arena.Arenas.all()), new java.util.TreeSet<>(suggestions(d, "/halo3 map visit ")));
        // Matches are played on Halo's maps, on every kind of Minecraft's land, and on maps somebody built.
        Set<String> grounds = new java.util.TreeSet<>(maps);
        dev.halo3mc.arena.Wilds.LANDS.keySet().forEach(l -> grounds.add("wilds." + l));
        dev.halo3mc.arena.Build.all().keySet().forEach(m -> grounds.add("mine." + m));
        assertTrue(grounds.contains("wilds.forest") && grounds.contains("mine.grifball"));
        assertEquals(grounds, new java.util.TreeSet<>(suggestions(d, "/halo3 match start ")));
        assertEquals(List.of("guardian"), suggestions(d, "/halo3 map visit gu"));
    }

    @Test
    void weaponIdsCompleteFromTheWeaponRegistryAndPartialInputFilters() {
        CommandDispatcher<CommandSourceStack> d = dispatcher();
        Set<String> expected = new LinkedHashSet<>(HaloWeapons.allWeaponIds());
        assertEquals(expected, set(suggestions(d, "/halo3 weapon ").toArray(String[]::new)),
                "weapon must complete exactly the ids weaponItem() resolves");
        assertTrue(expected.containsAll(suggestions(d, "/halo3 weapon pla")),
                "partial input must only ever complete to real ids");
        assertTrue(suggestions(d, "/halo3 weapon pla").contains("plasma_pistol"));
        assertTrue(suggestions(d, "/halo3 weapon plasma_r").contains("plasma_rifle"));
    }

    @Test
    void vehicleKeysCompleteFromTheRegistrationMapTheCommandLooksUp() {
        CommandDispatcher<CommandSourceStack> d = dispatcher();
        Set<String> expected = new LinkedHashSet<>(HaloEntities.vehicles().keySet());
        assertEquals(expected, set(suggestions(d, "/halo3 vehicle ").toArray(String[]::new)),
                "vehicle must complete exactly HaloEntities.vehicles() — the execute-path map");
        assertEquals(set("ghost"), set(suggestions(d, "/halo3 vehicle gho").toArray(String[]::new)));
    }

    @Test
    void factionCompletesTheFullRoster() {
        CommandDispatcher<CommandSourceStack> d = dispatcher();
        Set<String> expected = new LinkedHashSet<>(HaloFactions.ids());
        assertEquals(expected, set(suggestions(d, "/halo3 spawn ").toArray(String[]::new)),
                "spawn must complete the roster HaloFactions.ids() accepts");
        assertTrue(HaloFactions.ids().containsAll(suggestions(d, "/halo3 spawn elite_")),
                "partial input must only ever complete to roster ids");
        assertTrue(suggestions(d, "/halo3 spawn elite_").contains("elite_specops_commander"));
    }

    @Test
    void enumAndTokenArgumentsCompleteTheirValidSets() {
        CommandDispatcher<CommandSourceStack> d = dispatcher();
        assertEquals(set("FULL", "SOFT_ONLY"),
                set(suggestions(d, "/halo3 settings destruction ").toArray(String[]::new)));
        assertEquals(set("on", "off"),
                set(suggestions(d, "/halo3 settings spartan ").toArray(String[]::new)),
                "a rule is on or off");
        assertTrue(suggestions(d, "/halo3 settings starter_kit ").contains("on"));
    }

    @Test
    void numericArgumentsNameTheirValidRange() {
        CommandDispatcher<CommandSourceStack> d = dispatcher();
        CommandSyntaxException count = assertThrows(CommandSyntaxException.class,
                () -> d.execute(stripSlash("/halo3 spawn elite 99"), source(new Recorder())));
        assertTrue(count.getMessage().contains("1") && count.getMessage().contains("32"),
                "count error must name the 1..32 range, got: " + count.getMessage());
        CommandSyntaxException shield = assertThrows(CommandSyntaxException.class,
                () -> d.execute(stripSlash("/halo3 shield 999"), source(new Recorder())));
        assertTrue(shield.getMessage().contains("280"),
                "shield error must name the 0..280 range, got: " + shield.getMessage());
    }

    // ------------------------------------------------------ readable failure answers

    @Test
    void unknownWeaponAnswersWithTheWeaponIds() {
        String answer = singleFailure(run(dispatcher(), "/halo3 weapon definitely_not_a_weapon"));
        assertTrue(answer.contains("Unknown weapon"), answer);
        assertTrue(answer.contains("assault_rifle") && answer.contains("fuel_rod_gun"),
                "failure must name the valid ids: " + answer);
        assertEquals(HaloWeapons.allWeaponIds().size(),
                countIds(answer, HaloWeapons.allWeaponIds()),
                "failure should carry the whole id list");
    }

    @Test
    void unknownVehicleAnswersWithTheVehicleKeys() {
        String answer = singleFailure(run(dispatcher(), "/halo3 vehicle banana"));
        assertTrue(answer.contains("Unknown vehicle banana"), answer);
        for (String key : HaloEntities.vehicles().keySet()) {
            assertTrue(answer.contains(key), "valid vehicle missing from failure: " + key);
        }
    }

    @Test
    void unknownFactionAnswersWithTheRoster() {
        String answer = singleFailure(run(dispatcher(), "/halo3 spawn definitely_not_a_faction"));
        assertTrue(answer.contains("Unknown faction"), answer);
        assertTrue(answer.contains("elite") && answer.contains("guilty_spark"),
                "failure must name the roster: " + answer);
    }

    // ------------------------------------------------------------ help + usage surface

    @Test
    void helpListsEverySubcommandAndBareRootShowsItToo() {
        CommandDispatcher<CommandSourceStack> d = dispatcher();
        List<String> messages = run(d, "/halo3 help");
        assertEquals(1, messages.size());
        String text = messages.get(0);
        for (String needle : List.of("map visit <name>", "map leave", "map reset", "arena",
                "spawn <faction>", "vehicle <type>", "weapon <id>", "shield",
                "spartan", "settings", "legendary", "patrol", "site", "forge", "match", "help")) {
            assertTrue(text.contains(needle), "help missing '" + needle + "':\n" + text);
        }
        // Bare /halo3 shows the same surface instead of Brigadier's raw incomplete error.
        assertEquals(run(d, "/halo3"), List.of(text));
    }

    @Test
    void bareSubcommandsAnswerWithUsageInsteadOfAnOpaqueError() {
        CommandDispatcher<CommandSourceStack> d = dispatcher();
        assertUsage(d, "/halo3 vehicle", "usage: /halo3 vehicle <type>", "warthog");
        assertUsage(d, "/halo3 weapon", "usage: /halo3 weapon <id>");
        assertUsage(d, "/halo3 spawn", "usage: /halo3 spawn <faction>");
        assertUsage(d, "/halo3 map", "usage: /halo3 map");
        assertUsage(d, "/halo3 shield", "usage: /halo3 shield");
        assertUsage(d, "/halo3 settings destruction", "FULL|SOFT_ONLY");
        assertUsage(d, "/halo3 settings spartan", HaloSettings.Rule.SPARTAN.about);
    }

    private static void assertUsage(CommandDispatcher<CommandSourceStack> d, String input,
                                    String... needles) {
        String answer = singleFailure(run(d, input));
        for (String needle : needles) {
            assertTrue(answer.contains(needle), input + " must answer '" + needle + "', got: " + answer);
        }
    }

    // ----------------------------------------------------------- red control

    /**
     * The control that keeps the equality assertions above honest: an argument registered
     * WITHOUT a {@code .suggests(...)} answers completion with nothing. If a provider in
     * {@link HaloCommands} were removed, its test's expected-set assertion goes red exactly
     * like this probe proves an empty list is what "no provider" looks like.
     */
    @Test
    void anArgumentWithoutASuggestionSourceSuggestsNothing() {
        CommandDispatcher<CommandSourceStack> bare = new CommandDispatcher<>();
        bare.register(Commands.literal("probe")
                .then(Commands.argument("name", net.minecraft.commands.arguments.StringArgument.word())));
        assertEquals(List.of(), suggestions(bare, "/probe "),
                "a bare argument must complete to nothing — provider-removal red control");
    }

    private static int countIds(String haystack, List<String> ids) {
        return (int) ids.stream().filter(haystack::contains).count();
    }

    /** Guards the harness itself: the recorder really sees sendFailure/sendSuccess traffic. */
    @Test
    void recorderCapturesBothAnswerKinds() {
        CommandDispatcher<CommandSourceStack> d = new CommandDispatcher<>();
        d.register(Commands.literal("ping")
                .executes(ctx -> {
                    ctx.getSource().sendSuccess(() -> Component.literal("ok"), false);
                    ctx.getSource().sendFailure(Component.literal("bad"));
                    return 1;
                }));
        List<String> messages = run(d, "/ping");
        assertEquals(List.of("ok", "bad"), messages.stream()
                .map(m -> m.contains("ok") ? "ok" : "bad").collect(Collectors.toList()));
    }
}
