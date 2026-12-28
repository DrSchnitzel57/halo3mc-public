package dev.halo3mc.gametest;

import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestion;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.ParseContext;
import net.minecraft.commands.suggestions.SuggestionContext;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.Registry;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.flag.FeatureFlagSet;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.function.Supplier;
import java.util.stream.Stream;

/** {@code /halo3} on a running server: what is offered while typing, and what it says to a wrong name. */
public class HaloCommandsGameTest {
    private static final String EMPTY = "fabric-gametest-api-v1:empty";

    /** Records the command's answers (success and failure) instead of chat. */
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

    private static CommandSourceStack sourceAt(GameTestHelper helper, Recorder recorder) {
        return new CommandSourceStack(recorder, helper.absoluteVec(new Vec3(0.5, 1.0, 0.5)),
                Vec2.ZERO, helper.getLevel(), PermissionSet.ALL_PERMISSIONS,
                helper.getLevel().getServer(), null);
    }

    private static CommandSourceStack nonOpSourceAt(GameTestHelper helper, Recorder recorder) {
        return new CommandSourceStack(recorder, helper.absoluteVec(new Vec3(0.5, 1.0, 0.5)),
                Vec2.ZERO, helper.getLevel(), PermissionSet.NO_PERMISSIONS,
                helper.getLevel().getServer(), null);
    }

    private static SuggestionContext suggestionContext(GameTestHelper helper, PermissionSet permissions) {
        MinecraftServer server = helper.getLevel().getServer();
        Vec3 pos = helper.absoluteVec(new Vec3(0.5, 1.0, 0.5));
        return new SuggestionContext() {
            @Override public PermissionSet permissions() { return permissions; }
            @Override public FeatureFlagSet enabledFeatures() { return helper.getLevel().enabledFeatures(); }
            @Override public Collection<String> onlinePlayerNames() { return List.of(); }
            @Override public Collection<String> allTeams() { return List.of(); }
            @Override public Stream<Identifier> availableSounds() { return Stream.empty(); }
            @Override public Stream<Identifier> availablePostEffects() { return Stream.empty(); }
            @Override public MinecraftServer server() { return server; }
            @Override public Level level() { return helper.getLevel(); }
            @Override public Set<ResourceKey<Level>> levels() { return server.levelKeys(); }
            @Override public Entity entity() { return null; }
            @Override public Vec3 position() { return pos; }
            @Override public HolderLookup.Provider holderLookups() { return server.registryAccess(); }
            @Override public CompletableFuture<Suggestions> suggestObjectiveNames(CommandContext<?> c, SuggestionsBuilder b) { return Suggestions.empty(); }
            @Override public CompletableFuture<Suggestions> customSuggestion(CommandContext<?> c) { return Suggestions.empty(); }
            @Override public <E> CompletableFuture<Suggestions> suggestRegistryElements(CommandContext<?> c, ResourceKey<? extends Registry<? extends E>> k, ElementSuggestionType t, SuggestionsBuilder b, Predicate<E> p) { return Suggestions.empty(); }
        };
    }

    private static List<String> completions(GameTestHelper helper, String input, PermissionSet permissions) {
        var box = helper.getLevel().getServer().getCommands().suggestionBox();
        try {
            String stripped = input.startsWith("/") ? input.substring(1) : input;
            var parse = box.parse(stripped, suggestionContext(helper, permissions));
            return parse.computeSuggestions(stripped.length())
                    .get(5, TimeUnit.SECONDS).getList().stream()
                    .map(Suggestion::getText).toList();
        } catch (Exception e) {
            throw helper.assertionException("completion for '" + input + "' failed: " + e);
        }
    }

    private static List<String> completions(GameTestHelper helper, String input) {
        return completions(helper, input, PermissionSet.ALL_PERMISSIONS);
    }

    private static List<String> runCaptured(GameTestHelper helper, String input) {
        var commands = helper.getLevel().getServer().getCommands();
        Recorder recorder = new Recorder();
        CommandSourceStack source = sourceAt(helper, recorder);
        String stripped = input.startsWith("/") ? input.substring(1) : input;
        try {
            var parsed = commands.parseBox().parse(stripped, ParseContext.of(source));
            parsed.unpack();
            Commands.performCommand(source, parsed, stripped);
        } catch (CommandSyntaxException e) {
            // The whole defect being fixed: bad values must ANSWER, never surface an exception.
            throw helper.assertionException(input + " answered with a raw exception: " + e.getMessage());
        }
        return recorder.messages;
    }

    private static String single(Supplier<List<String>> run) {
        List<String> messages = run.get();
        if (messages.size() != 1) {
            throw new IllegalStateException("expected exactly one answer, got " + messages);
        }
        return messages.get(0);
    }

    @GameTest(structure = EMPTY)
    public void wrongWeaponVehicleAndFactionAnswerWithTheirLists(GameTestHelper helper) {
        String weapon = single(() -> runCaptured(helper, "/halo3 weapon definitely_not_a_weapon"));
        if (!weapon.contains("Unknown weapon") || !weapon.contains("assault_rifle")
                || !weapon.contains("fuel_rod_gun")) {
            throw helper.assertionException("weapon failure must list the ids: " + weapon);
        }
        String vehicle = single(() -> runCaptured(helper, "/halo3 vehicle banana"));
        if (!vehicle.contains("Unknown vehicle banana") || !vehicle.contains("warthog")
                || !vehicle.contains("warthog_turret")) {
            throw helper.assertionException("vehicle failure must list the keys: " + vehicle);
        }
        String faction = single(() ->
                runCaptured(helper, "/halo3 spawn definitely_not_a_faction"));
        if (!faction.contains("Unknown faction") || !faction.contains("elite")
                || !faction.contains("guilty_spark")) {
            throw helper.assertionException("faction failure must list the roster: " + faction);
        }
        helper.succeed();
    }

    @GameTest(structure = EMPTY)
    public void helpAndBareUsageAnswerInGame(GameTestHelper helper) {
        String help = single(() -> runCaptured(helper, "/halo3 help"));
        for (String needle : List.of("map visit <name>", "vehicle <type>", "weapon <id>",
                "spawn <faction>", "settings", "legendary", "help")) {
            if (!help.contains(needle)) {
                throw helper.assertionException("help missing '" + needle + "': " + help);
            }
        }
        String usage = single(() -> runCaptured(helper, "/halo3 vehicle"));
        if (!usage.contains("usage: /halo3 vehicle <type>") || !usage.contains("warthog")) {
            throw helper.assertionException("bare vehicle must answer usage with the keys: " + usage);
        }
        helper.succeed();
    }

    @GameTest(structure = EMPTY)
    public void nonOperatorCannotStartAMatch(GameTestHelper helper) {
        var commands = helper.getLevel().getServer().getCommands();
        for (String cmd : List.of("halo3 match start valhalla slayer", "halo3 match stop")) {
            boolean rejected = false;
            try {
                CommandSourceStack nonOp = nonOpSourceAt(helper, new Recorder());
                var parsed = commands.parseBox().parse(cmd, ParseContext.of(nonOp));
                parsed.unpack();
                Commands.performCommand(nonOp, parsed, cmd);
            } catch (CommandSyntaxException expected) {
                rejected = true;
            }
            if (!rejected) {
                throw helper.assertionException("non-operator was allowed to execute '/" + cmd + "'");
            }
        }
        List<String> nonOpCompletions = completions(helper, "/halo3 match start ", PermissionSet.NO_PERMISSIONS);
        if (!nonOpCompletions.isEmpty()) {
            throw helper.assertionException("non-operator received match completions: "
                    + nonOpCompletions);
        }
        // Positive control: an operator still gets the maps.
        List<String> opCompletions = completions(helper, "/halo3 match start ");
        if (!opCompletions.contains("guardian")) {
            throw helper.assertionException("operator lost match completions: " + opCompletions);
        }
        helper.succeed();
    }
}
