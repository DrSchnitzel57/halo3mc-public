package dev.halo3mc.gametest;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestion;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.commands.CommandSource;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.server.permissions.PermissionSet;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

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

    private static List<String> completions(GameTestHelper helper, String input) {
        CommandDispatcher<CommandSourceStack> dispatcher =
                helper.getLevel().getServer().getCommands().getDispatcher();
        try {
            String stripped = input.startsWith("/") ? input.substring(1) : input;
            var parse = dispatcher.parse(stripped, sourceAt(helper, new Recorder()));
            return dispatcher.getCompletionSuggestions(parse, stripped.length())
                    .get(5, TimeUnit.SECONDS).getList().stream()
                    .map(Suggestion::getText).toList();
        } catch (Exception e) {
            throw helper.assertionException("completion for '" + input + "' failed: " + e);
        }
    }

    private static List<String> runCaptured(GameTestHelper helper, String input) {
        CommandDispatcher<CommandSourceStack> dispatcher =
                helper.getLevel().getServer().getCommands().getDispatcher();
        Recorder recorder = new Recorder();
        try {
            dispatcher.execute(input.startsWith("/") ? input.substring(1) : input,
                    sourceAt(helper, recorder));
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
        CommandDispatcher<CommandSourceStack> dispatcher =
                helper.getLevel().getServer().getCommands().getDispatcher();
        for (String cmd : List.of("halo3 match start valhalla slayer", "halo3 match stop")) {
            boolean rejected = false;
            try {
                dispatcher.execute(cmd, nonOpSourceAt(helper, new Recorder()));
            } catch (CommandSyntaxException expected) {
                rejected = true;
            }
            if (!rejected) {
                throw helper.assertionException("non-operator was allowed to execute '/" + cmd + "'");
            }
        }
        try {
            String stripped = "halo3 match start ";
            var parse = dispatcher.parse(stripped, nonOpSourceAt(helper, new Recorder()));
            List<String> nonOpCompletions = dispatcher.getCompletionSuggestions(parse, stripped.length())
                    .get(5, TimeUnit.SECONDS).getList().stream()
                    .map(Suggestion::getText).toList();
            if (!nonOpCompletions.isEmpty()) {
                throw helper.assertionException("non-operator received match completions: "
                        + nonOpCompletions);
            }
        } catch (Exception e) {
            throw helper.assertionException("non-operator completion check failed: " + e);
        }
        // Positive control: an operator still gets the maps.
        List<String> opCompletions = completions(helper, "/halo3 match start ");
        if (!opCompletions.contains("guardian")) {
            throw helper.assertionException("operator lost match completions: " + opCompletions);
        }
        helper.succeed();
    }
}
