package dev.halo3mc;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.arguments.FloatArgument;
import net.minecraft.commands.arguments.IntegerArgument;
import net.minecraft.commands.arguments.StringArgument;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import dev.halo3mc.combat.HaloWeapons;
import dev.halo3mc.entity.HaloEntities;
import dev.halo3mc.entity.HaloFactions;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import net.minecraft.commands.CommandPermissionLevels;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.suggestions.SuggestionContext;
import net.minecraft.commands.suggestions.SuggestionProviders;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.phys.Vec3;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.function.Supplier;

/** {@code /halo3}: sets things up by hand. Whatever can be named is offered while typing. */
public final class HaloCommands {
    private HaloCommands() {}

    /** {@code /halo3 help} surface: one line per subcommand, static text (lists tab-complete). */
    private static final List<String> HELP_LINES = List.of(
            "  map visit <name>                  go to Guardian, The Pit, Valhalla or Last Resort",
            "  map leave                         back to where you were",
            "  map reset                         put the map you are in back as it was",
            "  arena                             flat platform + one of each base faction around you",
            "/spawn <anything> [how many]        a Scarab, a vehicle, a gun or somebody, where you look, in every world and level",
            "  spawn <faction> [count 1-32]      spawn Halo units at you (roster tab-completes)",
            "  vehicle <type>                    spawn a Halo vehicle (types tab-complete)",
            "  weapon <id>                       give yourself a Halo weapon (ids tab-complete)",
            "  shield <0..280>                   set your shield energy",
            "  spartan [on|off]                  Master Chief body + Spartan physics",
            "  settings                          show all settings",
            "  settings destruction <FULL|SOFT_ONLY>   what explosions may break",
            "  settings <rule> <on|off>          the rules tab-complete",
            "  site place <kind>|capture|attack|scarab|strengthen|list   places out in the world",
            "  patrol <kind>|list                sends something past you",
            "  forge <what>                      what the Forge menu does, for example: forge squad marines",
            "  scarab start|stop|info            multi-stage Scarab boss battle (legs -> kneel -> core)",
            "  match lobby|start <map> <game>|join|leave|stop   Slayer, Flags, Assault, Oddball, King, Territories, Juggernaut, VIP, Infection, Firefight",
            "  phantom                           call in a live Covenant Phantom dropship squad",
            "  legendary                         toggle Legendary difficulty",
            "  help                              this list");

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("halo3");
        // Bare /halo3 was an opaque "incomplete command" error; it now shows the help surface.
        root.executes(ctx -> sendHelp(ctx.getSource()));

        root.then(mapCommands().requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS)));
        root.then(patrolCommands().requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS)));
        root.then(Commands.literal("forge").requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS)).then(Commands.argument("what", StringArgument.greedyString())
                .executes(ctx -> dev.halo3mc.forge.Forge.ask(ctx.getSource().getPlayerOrException(), StringArgument.getString(ctx, "what")) ? 1
                        : usage(ctx.getSource(), "There is no such thing, or no room for it here."))));
        root.then(siteCommands().requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS)));
        root.then(arenaCommand().requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS)));
        root.then(spawnCommand().requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS)));
        root.then(vehicleCommand().requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS)));
        root.then(weaponCommand().requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS)));
        root.then(shieldCommand().requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS)));
        root.then(spartanCommand());
        root.then(settingsCommands().requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS)));
        root.then(matchCommands());
        root.then(scarabCommands());
        root.then(dropshipCommand("phantom").requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS)));
        root.then(dropshipCommand("pelican").requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS)));
        // Whoever has found a skull turns it on and off; for trying things out one can be found or laid down by command.
        root.then(Commands.literal("skull").then(Commands.argument("skull", StringArgument.word())
                .suggests(suggest(() -> java.util.Arrays.stream(dev.halo3mc.combat.Skulls.Skull.values()).map(dev.halo3mc.combat.Skulls.Skull::id).toList()))
                .then(Commands.literal("on").executes(ctx -> skull(ctx, true)))
                .then(Commands.literal("off").executes(ctx -> skull(ctx, false)))
                .then(Commands.literal("find").requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS)).executes(ctx -> {
                    var which = dev.halo3mc.combat.Skulls.of(StringArgument.getString(ctx, "skull"));
                    if (which != null) {
                        dev.halo3mc.combat.Skulls.find(ctx.getSource().getServer(), which);
                    }
                    return which == null ? 0 : 1;
                }))
                .then(Commands.literal("lay").requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS)).executes(ctx -> {
                    var which = dev.halo3mc.combat.Skulls.of(StringArgument.getString(ctx, "skull"));
                    if (which != null) {
                        dev.halo3mc.combat.Skulls.set(ctx.getSource().getLevel(), which, ctx.getSource().getPosition(), 0.0f);
                    }
                    return which == null ? 0 : 1;
                }))));
        root.then(Commands.literal("campaign")
                .executes(ctx -> {
                    ctx.getSource().sendSuccess(() -> Component.literal("[halo3mc] " + dev.halo3mc.story.Campaign.of(ctx.getSource().getServer()).status()), false);
                    return 1;
                })
                .then(Commands.literal("status").executes(ctx -> {
                    ctx.getSource().sendSuccess(() -> Component.literal("[halo3mc] " + dev.halo3mc.story.Campaign.of(ctx.getSource().getServer()).status()), false);
                    return 1;
                }))
                .then(Commands.literal("start").executes(ctx -> {
                    String msg = dev.halo3mc.story.Campaign.of(ctx.getSource().getServer()).start(ctx.getSource().getPlayerOrException());
                    ctx.getSource().sendSuccess(() -> Component.literal("[halo3mc] " + msg), false);
                    return 1;
                }))
                .then(Commands.literal("advance").requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS)).executes(ctx -> {
                    String msg = dev.halo3mc.story.Campaign.of(ctx.getSource().getServer()).advance(ctx.getSource().getPlayerOrException());
                    ctx.getSource().sendSuccess(() -> Component.literal("[halo3mc] " + msg), false);
                    return 1;
                }))
                .then(Commands.literal("mission").requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS))
                        .then(Commands.argument("number", IntegerArgument.integer(0, 30)).executes(ctx ->
                                dev.halo3mc.story.Saga.back(ctx.getSource().getServer(), IntegerArgument.getInteger(ctx, "number")) ? 1 : 0)))
                .then(Commands.literal("anew").requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS)).executes(ctx -> dev.halo3mc.story.Saga.forget(ctx.getSource().getServer()) ? 1 : 0))
                .then(Commands.literal("goal").requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS))
                        .then(Commands.argument("number", IntegerArgument.integer(0, 30)).executes(ctx ->
                                dev.halo3mc.story.Saga.skip(ctx.getSource().getServer(), IntegerArgument.getInteger(ctx, "number")) ? 1 : 0)))
                // Has the nearest Brute carry off the nearest Marine, to a place some way off.
                .then(Commands.literal("snatch").requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS)).executes(ctx -> {
                    var p = ctx.getSource().getPlayerOrException();
                    var near = p.level().getEntitiesOfClass(dev.halo3mc.entity.HaloMobEntity.class, p.getBoundingBox().inflate(60.0));
                    near.sort(java.util.Comparator.comparingDouble(p::distanceTo));
                    var brute = near.stream().filter(m -> m.faction().id().startsWith("brute")).findFirst().orElse(null);
                    var whom = near.stream().filter(m -> m.faction().id().startsWith("marine")).findFirst().orElse(null);
                    if (brute == null || whom == null) {
                        return 0;
                    }
                    brute.snatches(whom, p.position().add(net.minecraft.world.phys.Vec3.directionFromRotation(0.0f, p.getYRot()).scale(24.0)));
                    return 1;
                }))
                .then(Commands.literal("scarab").executes(ctx -> {
                    String msg = dev.halo3mc.story.Campaign.of(ctx.getSource().getServer()).recallScarab(ctx.getSource().getPlayerOrException());
                    ctx.getSource().sendSuccess(() -> Component.literal("[halo3mc] " + msg), false);
                    return 1;
                }))
                // The opening: what one watches, and then what one plays; or only that.
                .then(Commands.literal("crash").requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS))
                        .executes(ctx -> dev.halo3mc.story.Cutscene.crash(ctx.getSource().getPlayerOrException()) ? 1 : 0)
                        .then(Commands.literal("wreck").executes(ctx -> {
                            var p = ctx.getSource().getPlayerOrException();
                            return dev.halo3mc.story.Wreck.comes(p.level(), p.blockPosition()) ? 1 : 0;
                        }))
                        .then(Commands.literal("wake").executes(ctx -> {
                            var p = ctx.getSource().getPlayerOrException();
                            return dev.halo3mc.story.Inside.again(p) ? 1 : 0;
                        }))
                        .then(Commands.literal("run").executes(ctx -> dev.halo3mc.story.Fall.begin(ctx.getSource().getPlayerOrException()) ? 1 : 0)))
                .then(Commands.literal("cutscene").requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS))
                        .then(Commands.argument("id", StringArgument.word())
                                .suggests(suggest(() -> dev.halo3mc.story.CutsceneSpec.all().keySet()))
                                .executes(ctx -> {
                                    var p = ctx.getSource().getPlayerOrException();
                                    String id = StringArgument.getString(ctx, "id");
                                    if (dev.halo3mc.story.Cutscene.watching(p)) return 0;
                                    if (dev.halo3mc.story.CutsceneSpec.get(id) != null && !dev.halo3mc.story.CutsceneSpec.get(id).film().isEmpty()) {
                                        if (dev.halo3mc.story.Cutscene.film(p, id)) return 1;
                                        ctx.getSource().sendFailure(Component.literal("[halo3mc] The files of Halo's films are not here yet."));
                                        return 0;
                                    }
                                    var staged = dev.halo3mc.story.CutsceneStage.stage(p.level(), p, id, p.position(), p.getYRot());
                                    boolean ok = dev.halo3mc.story.Cutscene.play(p, id, p.position(), staged.yaw(), staged.focusEntityId(), staged::cleanup);
                                    ctx.getSource().sendSuccess(() -> Component.literal(ok ? "[halo3mc] Playing cutscene: " + id : "[halo3mc] Unknown cutscene: " + id), false);
                                    return ok ? 1 : 0;
                                }))));
        root.then(Commands.literal("story")
                .then(Commands.literal("again").executes(ctx -> {
                    dev.halo3mc.story.Story.again(ctx.getSource().getPlayerOrException());
                    ctx.getSource().sendSuccess(() -> Component.literal("[halo3mc] Chief and Cortana begin again."), false);
                    return 1;
                }))
                .then(Commands.literal("ending").requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS)).executes(ctx -> {
                    boolean there = dev.halo3mc.story.Finale.here(ctx.getSource().getPlayerOrException());
                    ctx.getSource().sendSuccess(() -> Component.literal(there ? "[halo3mc] The way into the control room comes up somewhere near." : "[halo3mc] There is no control room here."), false);
                    return there ? 1 : 0;
                }).then(Commands.literal("go").executes(ctx -> dev.halo3mc.story.Finale.go(ctx.getSource().getPlayerOrException()) ? 1 : 0)))
                .then(Commands.literal("say").requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS))
                        .then(Commands.argument("scene", StringArgument.word()).suggests(suggest(() -> dev.halo3mc.story.Script.scenes().keySet()))
                                .executes(ctx -> dev.halo3mc.story.Story.show(ctx.getSource().getPlayerOrException(), StringArgument.getString(ctx, "scene"), 0) ? 1 : 0)
                                .then(Commands.argument("talk", IntegerArgument.integer(1, 12)).executes(ctx ->
                                        dev.halo3mc.story.Story.show(ctx.getSource().getPlayerOrException(), StringArgument.getString(ctx, "scene"), IntegerArgument.getInteger(ctx, "talk") - 1) ? 1 : 0)))));
        root.then(Commands.literal("manual").executes(ctx -> {
            dev.halo3mc.HaloStarterKit.printManual(ctx.getSource());
            return 1;
        }));
        root.then(Commands.literal("help").executes(ctx -> sendHelp(ctx.getSource())));
        root.then(Commands.literal("legendary").requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS)).executes(ctx -> {
            boolean now = !HaloDifficulty.legendaryEnabled();
            HaloDifficulty.setLegendary(now);
            HaloDifficulty tier = HaloDifficulty.current(ctx.getSource().getLevel().getDifficulty());
            ctx.getSource().sendSuccess(() -> Component.literal("[halo3mc] Legendary "
                    + (now ? "on" : "off") + " -- this world plays at " + tier.name()), true);
            return 1;
        }));

        dispatcher.register(root);
    }

    // ------------------------------------------------------------- suggestion sources

    /**
     * A completion source over one accessor's live value set. The lambda defers the read to
     * completion time, so suggestions ALWAYS read the same list the execute path accepts.
     */
    private static int skull(com.mojang.brigadier.context.CommandContext<CommandSourceStack> ctx, boolean on) {
        var which = dev.halo3mc.combat.Skulls.of(StringArgument.getString(ctx, "skull"));
        boolean did = which != null && dev.halo3mc.combat.Skulls.of(ctx.getSource().getServer()).turn(ctx.getSource().getServer(), which, on);
        if (!did) {
            ctx.getSource().sendFailure(Component.literal("[halo3mc] Nobody has found that one yet."));
        }
        return did ? 1 : 0;
    }

    static SuggestionProvider<CommandSourceStack> suggest(Supplier<Iterable<String>> values) {
        return SuggestionProviders.serverOnly(new net.minecraft.commands.suggestions.ServerOnlyCustomSuggestion() {
            @Override
            public java.util.concurrent.CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> generate(
                    com.mojang.brigadier.context.CommandContext<? extends SuggestionContext> ctx,
                    com.mojang.brigadier.suggestion.SuggestionsBuilder builder) {
                return SuggestionContext.suggest(values.get(), builder);
            }

            @Override
            public java.util.concurrent.CompletableFuture<com.mojang.brigadier.suggestion.Suggestions> generate(
                    net.minecraft.server.MinecraftServer server,
                    com.mojang.brigadier.context.CommandContext<? extends SuggestionContext> ctx,
                    com.mojang.brigadier.suggestion.SuggestionsBuilder builder) {
                return SuggestionContext.suggest(values.get(), builder);
            }
        });
    }

    private static String choices(List<String> names) {
        return names.isEmpty() ? "(none; run the converter)" : String.join(", ", names);
    }

    private static int sendHelp(CommandSourceStack src) {
        src.sendSuccess(() -> Component.literal(
                "[halo3mc] /halo3 commands:\n" + String.join("\n", HELP_LINES)), false);
        return HELP_LINES.size();
    }

    /** Bare-subcommand answer: a readable usage line instead of Brigadier's raw error. */
    private static int usage(CommandSourceStack src, String text) {
        src.sendFailure(Component.literal("[halo3mc] " + text));
        return 0;
    }

    /** The places out in the world, for whoever wants to set one up where he stands or hurry things along. */
    private static LiteralArgumentBuilder<CommandSourceStack> siteCommands() {
        LiteralArgumentBuilder<CommandSourceStack> site = Commands.literal("site");
        LiteralArgumentBuilder<CommandSourceStack> place = Commands.literal("place");
        for (dev.halo3mc.frontier.Kind kind : dev.halo3mc.frontier.Kind.values()) {
            place.then(Commands.literal(kind.id()).executes(ctx -> site(ctx.getSource(), kind, null))
                    .then(Commands.argument("camp", StringArgument.word()).suggests(suggest(() -> List.copyOf(dev.halo3mc.frontier.Camps.all().keySet())))
                            .executes(ctx -> site(ctx.getSource(), kind, StringArgument.getString(ctx, "camp")))));
        }
        site.then(place);
        for (String what : List.of("capture", "attack", "scarab", "strengthen")) {
            site.then(Commands.literal(what).executes(ctx -> dev.halo3mc.frontier.Frontier.of(ctx.getSource().getLevel()).hurry(ctx.getSource().getLevel(), ctx.getSource().getPosition(), what)
                    ? 1 : usage(ctx.getSource(), "There is nothing here to do that with.")));
        }
        site.then(Commands.literal("list").executes(ctx -> {
            String all = dev.halo3mc.frontier.Frontier.of(ctx.getSource().getLevel()).describe(ctx.getSource().getPosition());
            ctx.getSource().sendSuccess(() -> Component.literal(all), false);
            return 1;
        }));
        return site;
    }

    private static LiteralArgumentBuilder<CommandSourceStack> patrolCommands() {
        LiteralArgumentBuilder<CommandSourceStack> patrol = Commands.literal("patrol");
        for (dev.halo3mc.frontier.Patrols.Kind kind : dev.halo3mc.frontier.Patrols.Kind.values()) {
            patrol.then(Commands.literal(kind.id()).executes(ctx -> dev.halo3mc.frontier.Patrols.of(ctx.getSource().getLevel()).send(kind, ctx.getSource().getPlayerOrException())
                    ? 1 : usage(ctx.getSource(), "There is no room for that here.")));
        }
        patrol.then(Commands.literal("list").executes(ctx -> {
            String all = dev.halo3mc.frontier.Patrols.of(ctx.getSource().getLevel()).describe();
            ctx.getSource().sendSuccess(() -> Component.literal(all), false);
            return 1;
        }));
        return patrol;
    }

    private static int site(CommandSourceStack source, dev.halo3mc.frontier.Kind kind, String camp) {
        dev.halo3mc.frontier.Frontier.of(source.getLevel()).place(source.getLevel(), kind, camp, Math.round(source.getRotation().y / 90.0f) & 3,
                BlockPos.containing(source.getPosition()));
        return 1;
    }

    private static LiteralArgumentBuilder<CommandSourceStack> mapCommands() {
        LiteralArgumentBuilder<CommandSourceStack> map = Commands.literal("map");
        map.executes(ctx -> usage(ctx.getSource(),
                "usage: /halo3 map visit <" + String.join(" | ", dev.halo3mc.arena.Arenas.all()) + "> | map leave | map reset"));

        map.then(Commands.literal("visit").then(Commands.argument("name", StringArgument.word())
                .suggests(suggest(dev.halo3mc.arena.Arenas::all))
                .executes(ctx -> dev.halo3mc.match.Lobby.visit(ctx.getSource().getPlayerOrException(), StringArgument.getString(ctx, "name")) ? 1
                        : usage(ctx.getSource(), "There is no such map here."))));
        map.then(Commands.literal("leave").executes(ctx -> dev.halo3mc.match.Lobby.quit(ctx.getSource().getPlayerOrException()) ? 1
                : usage(ctx.getSource(), "You are not in one of Halo's maps.")));
        map.then(Commands.literal("reset").executes(ctx -> {
            int count = dev.halo3mc.arena.Arenas.restore(ctx.getSource().getLevel());
            dev.halo3mc.mission.Mission mission = dev.halo3mc.mission.Mission.of(ctx.getSource().getLevel());
            if (mission != null) {
                mission.again(0);
            }
            ctx.getSource().sendSuccess(() -> Component.literal("[halo3mc] The map is as it was; blocks put back: " + count), false);
            return 1;
        }));
        // What goes on in a level that is played along: how far it is, whether it goes on at all, and its marked places.
        map.then(Commands.literal("story").executes(ctx -> story(ctx.getSource(), m -> m.said()))
                .then(Commands.literal("on").executes(ctx -> story(ctx.getSource(), m -> m.rest(false))))
                .then(Commands.literal("begin").then(Commands.argument("point", IntegerArgument.integer(0, 2)).executes(ctx -> story(ctx.getSource(), m -> {
                    int from = IntegerArgument.getInteger(ctx, "point");
                    m.again(from);
                    return "It begins again: " + dev.halo3mc.mission.Mission.POINTS.get(from);
                }))))
                .then(Commands.literal("tell").then(Commands.argument("script", StringArgument.word()).executes(ctx ->
                        story(ctx.getSource(), m -> m.tell(StringArgument.getString(ctx, "script"))))))
                .then(Commands.literal("off").executes(ctx -> story(ctx.getSource(), m -> m.rest(true))))
                .then(Commands.literal("none").executes(ctx -> story(ctx.getSource(), m -> m.alone()))));
        map.then(Commands.literal("go").then(Commands.argument("place", StringArgument.word()).suggests(SuggestionProviders.serverOnly((server, ctx, builder) -> {
            dev.halo3mc.mission.Mission m = ctx.getSource().level() instanceof ServerLevel sl ? dev.halo3mc.mission.Mission.of(sl) : null;
            return SuggestionContext.suggest(m == null ? List.of() : m.places(), builder);
        })).executes(ctx -> story(ctx.getSource(), m -> m.go(ctx.getSource().getPlayer(), StringArgument.getString(ctx, "place"))))));

        return map;
    }

    private static int story(CommandSourceStack source, java.util.function.Function<dev.halo3mc.mission.Mission, String> what) {
        dev.halo3mc.mission.Mission mission = dev.halo3mc.mission.Mission.of(source.getLevel());
        if (mission == null) {
            return usage(source, "You are not in one of Halo's campaign levels.");
        }
        String said = what.apply(mission);
        source.sendSuccess(() -> Component.literal("[halo3mc] " + said), false);
        return 1;
    }

    /** A floor with one of everybody on it. */
    private static LiteralArgumentBuilder<CommandSourceStack> arenaCommand() {
        return Commands.literal("arena").requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS)).executes(ctx -> {
            CommandSourceStack src = ctx.getSource();
            ServerLevel level = src.getLevel();
            BlockPos origin = BlockPos.containing(src.getPosition()).below();
            int placed = 0;
            for (int x = -16; x <= 16; x++) {
                for (int z = -16; z <= 16; z++) {
                    level.setBlock(origin.offset(x, 0, z),
                            net.minecraft.world.level.block.Blocks.DEEPSLATE_TILES.defaultBlockState(), 3);
                    placed++;
                }
            }
            String[] squad = {"grunt", "jackal", "elite", "brute", "hunter", "flood", "marine"};
            for (int i = 0; i < squad.length; i++) {
                double angle = Math.PI * 2 * i / squad.length;
                HaloWeapons.spawnFaction(level, squad[i],
                        origin.getX() + Math.cos(angle) * 6.0 + 0.5, origin.getY() + 1,
                        origin.getZ() + Math.sin(angle) * 6.0 + 0.5);
            }
            final int placedCount = placed;
            src.sendSuccess(() -> Component.literal("[halo3mc] Built arena (" + placedCount
                    + " blocks, 7 factions) at " + origin.toShortString()), false);
            return placed;
        });
    }

    private static LiteralArgumentBuilder<CommandSourceStack> spawnCommand() {
        LiteralArgumentBuilder<CommandSourceStack> spawn = Commands.literal("spawn");
        spawn.executes(ctx -> usage(ctx.getSource(),
                "usage: /halo3 spawn <faction> [count 1-32] — the roster tab-completes; "
                        + "faction failure lists valid ids"));
        return spawn.then(Commands.argument("faction", StringArgument.word())
                // every roster id tab-completes, so the full Halo 3 roster is discoverable
                .suggests(suggest(HaloFactions::ids))
                .executes(ctx -> spawnFaction(ctx.getSource(),
                        StringArgument.getString(ctx, "faction"), 1))
                .then(Commands.argument("count", IntegerArgument.integer(1, 32))
                        .executes(ctx -> spawnFaction(ctx.getSource(),
                                StringArgument.getString(ctx, "faction"),
                                IntegerArgument.getInteger(ctx, "count")))));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> vehicleCommand() {
        LiteralArgumentBuilder<CommandSourceStack> vehicle = Commands.literal("vehicle");
        vehicle.executes(ctx -> usage(ctx.getSource(),
                "usage: /halo3 vehicle <type> — valid: "
                        + choices(List.copyOf(HaloEntities.vehicles().keySet()))));
        return vehicle.then(Commands.argument("type", StringArgument.word())
                // the completion list IS the registration map the command looks up
                .suggests(suggest(() -> HaloEntities.vehicles().keySet()))
                .executes(ctx -> {
                    CommandSourceStack src = ctx.getSource();
                    String type = StringArgument.getString(ctx, "type");
                    EntityType<HaloVehicleEntity> entityType = HaloEntities.vehicles().get(type);
                    if (entityType == null) {
                        src.sendFailure(Component.literal("[halo3mc] Unknown vehicle " + type
                                + " (valid: "
                                + String.join(", ", HaloEntities.vehicles().keySet()) + ")"));
                        return 0;
                    }
                    Vec3 look = src.getEntity() != null ? src.getEntity().getLookAngle() : Vec3.ZERO;
                    Vec3 pos = src.getPosition().add(look.scale(4));
                    HaloVehicleEntity vehicleEntity = entityType.create(src.getLevel(),
                            net.minecraft.world.entity.EntitySpawnReason.COMMAND);
                    if (vehicleEntity == null) return 0;
                    vehicleEntity.setPos(pos.x, pos.y, pos.z);
                    src.getLevel().addFreshEntity(vehicleEntity);
                    src.sendSuccess(() -> Component.literal("[halo3mc] Spawned vehicle " + type), false);
                    return 1;
                }));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> weaponCommand() {
        LiteralArgumentBuilder<CommandSourceStack> weapon = Commands.literal("weapon");
        weapon.executes(ctx -> usage(ctx.getSource(),
                "usage: /halo3 weapon <id> — ids tab-complete; unknown ids list them"));
        return weapon.then(Commands.argument("id", StringArgument.word())
                // the completion list is the same id set weaponItem() resolves
                .suggests(suggest(HaloWeapons::allWeaponIds))
                .executes(ctx -> {
                    CommandSourceStack src = ctx.getSource();
                    String id = StringArgument.getString(ctx, "id");
                    var item = HaloWeapons.weaponItem(id);
                    if (item == null) {
                        src.sendFailure(Component.literal("[halo3mc] Unknown weapon " + id
                                + ". Known: " + String.join(", ", HaloWeapons.allWeaponIds())));
                        return 0;
                    }
                    ServerPlayer player = src.getPlayerOrException();
                    player.getInventory().add(new net.minecraft.world.item.ItemStack(item));
                    src.sendSuccess(() -> Component.literal("[halo3mc] Gave " + id), false);
                    return 1;
                }));
    }

    /** {@code /halo3 spartan [on|off]}: Master Chief body + Spartan physics, synced to the client. */
    private static LiteralArgumentBuilder<CommandSourceStack> spartanCommand() {
        LiteralArgumentBuilder<CommandSourceStack> spartan = Commands.literal("spartan");
        spartan.executes(ctx -> {
            ServerPlayer player = ctx.getSource().getPlayerOrException();
            ctx.getSource().sendSuccess(() -> Component.literal("[halo3mc] "
                    + HaloSpartanMode.describe(player)), false);
            return 1;
        });
        spartan.then(Commands.literal("on").executes(ctx -> setSpartan(ctx.getSource(), true)));
        spartan.then(Commands.literal("off").executes(ctx -> setSpartan(ctx.getSource(), false)));
        var species = Commands.literal("species");
        for (var who : HaloSpartanMode.Appearance.values()) {
            species.then(Commands.literal(who.id()).executes(ctx -> selectSpecies(ctx.getSource(), who)));
        }
        return spartan.then(species);
    }

    private static int selectSpecies(CommandSourceStack source, HaloSpartanMode.Appearance who)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        HaloSpartanMode.choose(source.getPlayerOrException(), who);
        source.sendSuccess(() -> Component.literal("Halo body: " + who.title()), false);
        return 1;
    }

    private static int setSpartan(CommandSourceStack src, boolean on)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = src.getPlayerOrException();
        HaloSpartanMode.setOnServer(player, on);
        src.sendSuccess(() -> Component.literal("[halo3mc] " + HaloSpartanMode.describe(player)), false);
        return 1;
    }

    private static LiteralArgumentBuilder<CommandSourceStack> shieldCommand() {
        // FloatArgumentType names its valid range (0..280) in the parse error.
        LiteralArgumentBuilder<CommandSourceStack> shield = Commands.literal("shield");
        shield.executes(ctx -> usage(ctx.getSource(), "usage: /halo3 shield <0..280>"));
        return shield.then(Commands.argument("value", FloatArgument.floatArg(0f, 280f))
                .executes(ctx -> {
                    ServerPlayer player = ctx.getSource().getPlayerOrException();
                    float val = FloatArgument.getFloat(ctx, "value");
                    HaloShields.over(player.getUUID(), val);
                    ctx.getSource().sendSuccess(() -> Component.literal("[halo3mc] Shield set to " + val), false);
                    return 1;
                }));
    }

    private static int spawnFaction(CommandSourceStack src, String faction, int count) {
        if (!HaloFactions.ids().contains(faction)) {
            src.sendFailure(Component.literal("[halo3mc] Unknown faction " + faction
                    + ". Known: " + String.join(", ", HaloFactions.ids())));
            return 0;
        }
        ServerLevel level = src.getLevel();
        Vec3 base = src.getPosition();
        int spawned = 0;
        for (int i = 0; i < count; i++) {
            double angle = (Math.PI * 2 * i) / Math.max(1, count);
            HaloMobEntity mob = HaloWeapons.spawnFaction(level, faction,
                    base.x + Math.cos(angle) * 3.0, base.y, base.z + Math.sin(angle) * 3.0);
            if (mob != null) spawned++;
        }
        final int total = spawned;
        src.sendSuccess(() -> Component.literal("[halo3mc] Spawned " + total + " " + faction), false);
        return spawned;
    }

    // ---------------------------------------------------------------- settings
    private static LiteralArgumentBuilder<CommandSourceStack> settingsCommands() {
        LiteralArgumentBuilder<CommandSourceStack> settings = Commands.literal("settings");
        settings.executes(ctx -> {
            StringBuilder line = new StringBuilder("[halo3mc] settings:");
            HaloSettings.status().forEach((key, value) -> line.append(' ').append(key).append('=').append(value));
            ctx.getSource().sendSuccess(() -> Component.literal(line.toString()), false);
            return 1;
        });
        settings.then(Commands.literal("destruction")
                .executes(ctx -> usage(ctx.getSource(),
                        "usage: /halo3 settings destruction <"
                                + String.join("|", destructionModes()) + ">"))
                .then(Commands.argument("mode", StringArgument.word())
                        .suggests(suggest(HaloCommands::destructionModes))
                        .executes(ctx -> {
                            HaloSettings.Mode mode = HaloSettings.Mode.parse(
                                    StringArgument.getString(ctx, "mode"));
                            HaloSettings.setDestruction(mode);
                            sync(ctx.getSource());
                            ctx.getSource().sendSuccess(() -> Component.literal(
                                    "[halo3mc] destruction mode: " + mode.name()), true);
                            return 1;
                        })));
        for (HaloSettings.Rule rule : HaloSettings.Rule.values()) {
            settings.then(Commands.literal(rule.key())
                    .executes(ctx -> usage(ctx.getSource(), rule.about + " Now " + (HaloSettings.is(rule) ? "on" : "off") + "."))
                    .then(Commands.literal("on").executes(ctx -> set(ctx.getSource(), rule, true)))
                    .then(Commands.literal("off").executes(ctx -> set(ctx.getSource(), rule, false))));
        }
        return settings;
    }

    private static int set(CommandSourceStack source, HaloSettings.Rule rule, boolean on) {
        HaloSettings.set(rule, on);
        sync(source);
        source.sendSuccess(() -> Component.literal("[halo3mc] " + rule.title + ": " + (on ? "on" : "off")), true);
        return 1;
    }

    private static List<String> destructionModes() {
        return Arrays.stream(HaloSettings.Mode.values()).map(Enum::name).toList();
    }

    /** Tells everybody. */
    private static void sync(CommandSourceStack source) {
        if (source.getServer() != null) {
            HaloNetworking.syncSettings(source.getServer().overworld());
        }
    }

    /** Everything a match can be played on, as one types it: {@code guardian}, {@code wilds.forest}, {@code mine.grifball}. */
    private static List<String> grounds() {
        List<String> out = new java.util.ArrayList<>(dev.halo3mc.arena.Arenas.MAPS.keySet());
        dev.halo3mc.arena.Wilds.LANDS.keySet().forEach(l -> out.add("wilds." + l));
        dev.halo3mc.arena.Build.all().keySet().forEach(m -> out.add("mine." + m));
        return out;
    }

    /** Matches without going through the lobby's screen, and for whoever sits at a server's console. */
    private static LiteralArgumentBuilder<CommandSourceStack> matchCommands() {
        var games = suggest(() -> {
            var file = dev.halo3mc.match.MatchFile.get();
            return file == null ? List.of() : List.copyOf(file.kinds.keySet());
        });
        com.mojang.brigadier.Command<CommandSourceStack> start = ctx -> {
            var usual = dev.halo3mc.match.Setup.USUAL;
            int variant = number(ctx, "variant", 1) - 1;
            var setup = usual.on(StringArgument.getString(ctx, "map").replaceFirst("[.]", "/")).playing(StringArgument.getString(ctx, "game"), variant);
            var rules = dev.halo3mc.match.MatchFile.get() == null ? null : dev.halo3mc.match.MatchFile.get().variant(setup.kind(), variant);
            setup = rules == null ? setup : rules.suit(setup, List.of()); // as many people as it wants
            setup = setup.with(number(ctx, "players", setup.places()), number(ctx, "skill", usual.skill())).to(number(ctx, "score", 0), 0);
            var who = ctx.getSource().getPlayer();
            String wrong = dev.halo3mc.match.Lobby.start(ctx.getSource().getServer(), setup, who == null ? List.of() : List.of(who));
            return wrong == null ? 1 : usage(ctx.getSource(), wrong);
        };
        return Commands.literal("match")
                .executes(ctx -> usage(ctx.getSource(), "usage: /halo3 match lobby | start <map> <game> [variant] [players] [skill] [score] | rotation on|off | join | leave | stop"))
                .then(Commands.literal("lobby").executes(ctx -> {
                    dev.halo3mc.match.Lobby.enter(ctx.getSource().getPlayerOrException());
                    return 1;
                }))
                .then(Commands.literal("join").executes(ctx -> dev.halo3mc.match.Lobby.join(ctx.getSource().getPlayerOrException()) ? 1
                        : usage(ctx.getSource(), "Nobody is playing right now.")))
                .then(Commands.literal("leave").executes(ctx -> dev.halo3mc.match.Lobby.quit(ctx.getSource().getPlayerOrException()) ? 1
                        : usage(ctx.getSource(), "You are not in a match.")))
                .then(Commands.literal("stop").requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS)).executes(ctx ->
                        dev.halo3mc.match.Matches.stop(ctx.getSource().getServer()) > 0 ? 1 : usage(ctx.getSource(), "Nobody is playing right now.")))
                .then(Commands.literal("rotation").requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS))
                        .then(Commands.literal("on").executes(ctx -> rotation(ctx.getSource(), true)))
                        .then(Commands.literal("off").executes(ctx -> rotation(ctx.getSource(), false))))
                .then(Commands.literal("start").requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS))
                        .then(Commands.argument("map", StringArgument.word()).suggests(suggest(HaloCommands::grounds))
                                .then(Commands.argument("game", StringArgument.word()).suggests(games).executes(start)
                                        .then(Commands.argument("variant", IntegerArgument.integer(1, 20)).executes(start)
                                                .then(Commands.argument("players", IntegerArgument.integer(1, 100)).executes(start)
                                                        .then(Commands.argument("skill", IntegerArgument.integer(0, 3)).executes(start)
                                                                .then(Commands.argument("score", IntegerArgument.integer(0, 1000)).executes(start))))))));
    }

    /** Has the server play one match after the other, as config/halo3mc/matches.json says. */
    private static int rotation(CommandSourceStack source, boolean on) {
        dev.halo3mc.match.Rotation.run(on);
        source.sendSuccess(() -> Component.literal(dev.halo3mc.match.Rotation.runs() ? "[halo3mc] The server plays one match after the other now."
                : "[halo3mc] The server starts no more matches by itself."), true);
        return 1;
    }

    private static int number(com.mojang.brigadier.context.CommandContext<CommandSourceStack> ctx, String name, int otherwise) {
        return ctx.getNodes().stream().anyMatch(n -> n.getNode().getName().equals(name)) ? IntegerArgument.getInteger(ctx, name) : otherwise;
    }

    /** Calls in a dropship with one of the loads it is known to bring. */
    private static LiteralArgumentBuilder<CommandSourceStack> dropshipCommand(String id) {
        var all = Commands.literal(id).executes(ctx -> dropship(ctx.getSource(), id, dev.halo3mc.dropship.Loads.names(id).getFirst(), Float.NaN));
        for (String load : dev.halo3mc.dropship.Loads.names(id)) {
            all.then(Commands.literal(load).executes(ctx -> dropship(ctx.getSource(), id, load, Float.NaN))
                    .then(Commands.argument("bearing", FloatArgument.floatArg(-180, 180))
                            .executes(ctx -> dropship(ctx.getSource(), id, load,
                                    FloatArgument.getFloat(ctx, "bearing")))));
        }
        return all;
    }

    /** @param from the way it comes in, or NaN for across whoever calls it */
    private static int dropship(CommandSourceStack source, String id, String load, float from) {
        Vec3 look = Vec3.directionFromRotation(0.0f, source.getRotation().y);
        Vec3 zone = dev.halo3mc.dropship.Dropships.zone(source.getLevel(), source.getPosition().add(look.scale(26.0)), 0.0, 10.0);
        float bearing = Float.isNaN(from) ? source.getRotation().y + 90.0f + source.getLevel().getRandom().nextFloat() * 60.0f : from;
        var ship = zone == null ? null : dev.halo3mc.dropship.Dropships.send(source.getLevel(), id,
                id.equals("pelican") ? HaloFactions.Team.UNSC : HaloFactions.Team.COVENANT, zone, bearing,
                dev.halo3mc.dropship.Loads.of(id, load), 160);
        if (ship == null) {
            source.sendFailure(Component.literal(zone == null ? "[halo3mc] There is no level ground for it here."
                    : "[halo3mc] The converted Halo files do not include it."));
            return 0;
        }
        source.sendSuccess(() -> Component.literal("[halo3mc] " + (id.equals("pelican") ? "Pelican" : "Phantom") + " inbound"), true);
        return 1;
    }

    private static LiteralArgumentBuilder<CommandSourceStack> scarabCommands() {
        return Commands.literal("scarab")
                .executes(ctx -> {
                    ctx.getSource().sendSuccess(() -> Component.literal(
                            dev.halo3mc.scarab.Scarabs.info(ctx.getSource().getLevel())), false);
                    return 1;
                })
                .then(Commands.literal("info").executes(ctx -> {
                    ctx.getSource().sendSuccess(() -> Component.literal(
                            dev.halo3mc.scarab.Scarabs.info(ctx.getSource().getLevel())), false);
                    return 1;
                }))
                .then(Commands.literal("stop").requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS)).executes(ctx -> {
                    int gone = dev.halo3mc.scarab.Scarabs.stop(ctx.getSource().getLevel());
                    if (gone == 0) {
                        ctx.getSource().sendFailure(Component.literal("[halo3mc] There is no Scarab here."));
                    }
                    return gone;
                }))
                .then(Commands.literal("lead").requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS))
                        .then(Commands.argument("forward", FloatArgument.floatArg(-1, 1))
                                .then(Commands.argument("right", FloatArgument.floatArg(-1, 1))
                                        .executes(ctx -> {
                                            var all = dev.halo3mc.scarab.Scarabs.in(ctx.getSource().getLevel());
                                            for (var scarab : all) {
                                                scarab.setQuiet(true);
                                                scarab.lead(FloatArgument.getFloat(ctx, "forward"),
                                                        FloatArgument.getFloat(ctx, "right"));
                                            }
                                            return all.size();
                                        }))))
                .then(Commands.literal("break").requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS))
                        .then(Commands.argument("part", StringArgument.word())
                                .suggests(SuggestionProviders.serverOnly((server, ctx, builder) -> SuggestionContext.suggest(
                                        java.util.Arrays.stream(dev.halo3mc.scarab.HaloScarab.Section.values()).map(e -> e.name().toLowerCase(java.util.Locale.ROOT)), builder)))
                                .executes(ctx -> {
                                    // For whoever wants to see one kneel or go up without a rocket in his hands.
                                    int struck = 0;
                                    for (var scarab : dev.halo3mc.scarab.Scarabs.in(ctx.getSource().getLevel())) {
                                        struck += scarab.ruin(ctx.getSource().getLevel(), StringArgument.getString(ctx, "part")) ? 1 : 0;
                                    }
                                    return struck;
                                })))
                .then(Commands.literal("wake").requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS)).executes(ctx -> {
                    // Gives those that stand about a crew and a mind of their own.
                    int woken = 0;
                    for (var scarab : dev.halo3mc.scarab.Scarabs.in(ctx.getSource().getLevel())) {
                        woken += scarab.wake() ? 1 : 0;
                    }
                    return woken;
                }))
                .then(Commands.literal("stand").requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS)).executes(ctx -> {
                    // On its feet here at once and minding its own business: for building scenes and looking around.
                    var source = ctx.getSource();
                    var scarab = dev.halo3mc.scarab.Scarabs.stand(source.getLevel(), source.getPosition().x,
                            source.getPosition().z, source.getRotation().y);
                    if (scarab == null) {
                        source.sendFailure(Component.literal("[halo3mc] " + dev.halo3mc.scarab.Scarabs.missing()));
                        return 0;
                    }
                    scarab.setQuiet(true);
                    return 1;
                }))
                .then(Commands.literal("battle").requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS)).executes(ctx -> {
                    var source = ctx.getSource();
                    String err = dev.halo3mc.war.Wars.start(source.getLevel(), source.getPosition());
                    if (!err.isEmpty()) {
                        source.sendFailure(Component.literal("[halo3mc] " + err));
                        return 0;
                    }
                    source.sendSuccess(() -> Component.literal("Phantoms are on their way. The Scarab comes after them."), true);
                    return 1;
                }).then(Commands.literal("info").executes(ctx -> {
                    ctx.getSource().sendSuccess(() -> Component.literal(dev.halo3mc.war.Wars.info(ctx.getSource().getLevel())), false);
                    return 1;
                })).then(Commands.literal("now").executes(ctx -> {
                    dev.halo3mc.war.Wars.hurry(ctx.getSource().getLevel());
                    return 1;
                })).then(Commands.literal("stop").executes(ctx -> dev.halo3mc.war.Wars.stop(ctx.getSource().getLevel()))))
                .then(Commands.literal("start").requires(Commands.hasPermission(CommandPermissionLevels.LEVEL_GAMEMASTERS)).executes(ctx -> {
                    ServerPlayer player = ctx.getSource().getPlayer();
                    if (player == null) {
                        ctx.getSource().sendFailure(Component.literal("[halo3mc] /halo3 scarab start requires a player"));
                        return 0;
                    }
                    String err = dev.halo3mc.scarab.Scarabs.start(ctx.getSource().getLevel(), player);
                    if (!err.isEmpty()) {
                        ctx.getSource().sendFailure(Component.literal("[halo3mc] " + err));
                        return 0;
                    }
                    return 1;
                }));
    }
}
