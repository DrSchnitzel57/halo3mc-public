package dev.halo3mc.client;

import dev.halo3mc.Halo3Mod;
import dev.halo3mc.HaloNetworking;
import dev.halo3mc.HaloSpartanMode;
import dev.halo3mc.client.render3d.Halo3MeshReloadListener;
import dev.halo3mc.client.arms.Hands;
import dev.halo3mc.client.fx.FxImpact;
import dev.halo3mc.client.fx.FxShots;
import dev.halo3mc.client.fx.FxRenderer;
import dev.halo3mc.client.hud.HaloVisor;
import dev.halo3mc.client.fx.FxWorld;
import dev.halo3mc.client.sound.HaloSound;
import net.minecraft.commands.arguments.FloatArgument;
import net.minecraft.commands.arguments.StringArgument;
import net.minecraft.commands.suggestions.SuggestionContext;
import dev.halo3mc.combat.HaloWeapons;
import dev.halo3mc.entity.HaloEntities;
import net.fabricmc.api.ClientModInitializer;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.level.LevelRenderEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.VanillaHudElements;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.fabricmc.fabric.api.client.screen.v1.Screens;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.TitleScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.server.packs.PackType;
import net.minecraft.resources.Identifier;

import com.mojang.blaze3d.platform.InputConstants;

/**
 * Client entrypoint for Halo 3 on Minecraft 26.3: shield + weapon HUD, entity renderers,
 * the R reload keybind, the server shield sync receiver, a settings list,
 * the {@code /halo3c settings} client command and a key for it.
 */
public final class Halo3Client implements ClientModInitializer {
    public static final Identifier WEAPON_HUD_ID =
            Identifier.fromNamespaceAndPath(Halo3Mod.MOD_ID, "weapon_panel");

    public static final KeyMapping RELOAD_KEY = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.halo3mc.reload", InputConstants.Type.KEYBOARD, InputConstants.KEY_R,
            KeyMapping.Category.MISC));
    public static final KeyMapping SETUP_KEY = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.halo3mc.setup", InputConstants.Type.KEYBOARD, InputConstants.KEY_O,
            KeyMapping.Category.MISC));
    /** Halo throws grenades on a dedicated key; the number in the pack's HUD says which. */
    public static final KeyMapping GRENADE_KEY = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.halo3mc.grenade", InputConstants.Type.KEYBOARD, InputConstants.KEY_G,
            KeyMapping.Category.MISC));
    /** Goes on to the next kind of grenade. */
    public static final KeyMapping GRENADE_NEXT_KEY = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.halo3mc.grenade_next", InputConstants.Type.KEYBOARD, InputConstants.KEY_H,
            KeyMapping.Category.MISC));
    /** Halo's rifle-whack / energy sword / hammer live on F, never on an empty LMB. */
    public static final KeyMapping MELEE_KEY = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.halo3mc.melee", InputConstants.Type.KEYBOARD, InputConstants.KEY_F,
            KeyMapping.Category.MISC));
    /** The places out there that are known. */
    public static final KeyMapping FOB_MAP_KEY = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.halo3mc.fobmap", InputConstants.Type.KEYBOARD, InputConstants.KEY_M,
            KeyMapping.Category.MISC));
    /** Halo's Forge, for whoever may build. */
    public static final KeyMapping FORGE_KEY = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.halo3mc.forge", InputConstants.Type.KEYBOARD, InputConstants.KEY_N,
            KeyMapping.Category.MISC));
    /** The hook on his left wrist. */
    public static final KeyMapping GRAPPLE_KEY = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.halo3mc.grapple", InputConstants.Type.KEYBOARD, InputConstants.KEY_C,
            KeyMapping.Category.MISC));
    /** The light on his helmet. */
    public static final KeyMapping LIGHT_KEY = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.halo3mc.flashlight", InputConstants.Type.KEYBOARD, InputConstants.KEY_X,
            KeyMapping.Category.MISC));
    public static final KeyMapping MINING_KEY = KeyMappingHelper.registerKeyMapping(new KeyMapping(
            "key.halo3mc.mining", InputConstants.Type.KEYBOARD, InputConstants.KEY_V,
            KeyMapping.Category.MISC));

    @Override
    public void onInitializeClient() {
        dev.halo3mc.HaloFiles.setClientSource(dev.halo3mc.client.model.HaloModels::open);
        dev.halo3mc.client.model.HaloModelFeature.register();
        FxRenderer.register();
        dev.halo3mc.client.map.MapMist.register();
        dev.halo3mc.client.model.MapLook.register();
        dev.halo3mc.client.map.Maps.register();
        dev.halo3mc.client.item.HaloItemModel.register();
        dev.halo3mc.client.grapple.Tether.init();
        dev.halo3mc.client.hud.HudCanvas.register();
        dev.halo3mc.client.sky.HaloSky.register();
        dev.halo3mc.client.vista.Vista.register();
        net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking.registerGlobalReceiver(dev.halo3mc.vista.Vistas.Plot.TYPE, (plot, context) -> dev.halo3mc.client.vista.Vista.comes(plot));
        dev.halo3mc.client.story.FallView.init();
        dev.halo3mc.client.map.Giants.init();
        dev.halo3mc.arms.Bodies.setDrawn(new DrawnBodies());
        ClientPlayNetworking.registerGlobalReceiver(dev.halo3mc.arms.ShotEvents.TYPE,
                (payload, context) -> FxShots.INSTANCE.receive(payload, Hands.INSTANCE::felt));
        FrameLog.register();
        dev.halo3mc.client.menu.PauseButtons.register();
        LevelRenderEvents.COLLECT_SUBMITS.register(context -> {
            FrameLog.begin(FrameLog.Part.GATHER);
            FrameLog.watch("maps", dev.halo3mc.client.map.Maps::prepare);
            dev.halo3mc.client.model.Shadows.INSTANCE.begin();
            dev.halo3mc.client.render3d.HaloPlayerRenderer.ownShadow(context.poseStack(), context.submitNodeCollector());
            FrameLog.watch("shots", () -> FxShots.INSTANCE.draw(context.poseStack(), context.submitNodeCollector()));
            FrameLog.watch("loose", () -> dev.halo3mc.client.loose.Loose.INSTANCE.draw(context.poseStack(), context.submitNodeCollector()));
            dev.halo3mc.client.loose.Dangles.INSTANCE.draw(context.poseStack(), context.submitNodeCollector());
            dev.halo3mc.client.grapple.Tether.draw(context.poseStack(), context.submitNodeCollector());
            dev.halo3mc.client.film.Film.draw(context.poseStack(), context.submitNodeCollector());
            dev.halo3mc.client.story.FallView.draw(context.poseStack(), context.submitNodeCollector());
            dev.halo3mc.client.fx.FxZone.draw(context.poseStack(), context.submitNodeCollector());
            dev.halo3mc.client.mission.Flocks.INSTANCE.draw(context.poseStack(), context.submitNodeCollector());
            FrameLog.watch("effects", FxWorld.INSTANCE::update);
            FrameLog.end(FrameLog.Part.GATHER);
        });
        LevelRenderEvents.BEFORE_BLOCK_OUTLINE.register((context, outline) -> {
            Minecraft mc = Minecraft.getInstance();
            return mc.player == null || HaloInputHandler.mining(mc) || !HaloInputHandler.haloControlsActive(mc);
        });
        LevelRenderEvents.AFTER_RENDER_PASS.register(context -> {
            if (dev.halo3mc.client.Compat.irisShaderPackActive()) {
                return;
            }
            FrameLog.begin(FrameLog.Part.EFFECTS);
            FxRenderer.INSTANCE.world();
            FrameLog.count(FrameLog.Part.EFFECTS, FxRenderer.INSTANCE.lastDraws);
            FrameLog.end(FrameLog.Part.EFFECTS);
        });
        dev.halo3mc.vehicle.HaloVehicleEntity.setClientController(
                new Helm());
        HaloEntityRenderers.register();

        ResourceManagerHelper.get(PackType.CLIENT_RESOURCES)
                .registerReloadListener(new Halo3MeshReloadListener());
        // Behind the loading screen, once Minecraft has read the shaders.
        var shaders = net.minecraft.resources.Identifier.fromNamespaceAndPath(dev.halo3mc.Halo3Mod.MOD_ID, "shaders");
        var loader = net.fabricmc.fabric.api.resource.v1.ResourceLoader.get(PackType.CLIENT_RESOURCES);
        loader.registerReloadListener(shaders, (net.minecraft.server.packs.resources.ResourceManagerReloadListener) resources -> GpuPass.prepare());
        loader.addListenerOrdering(net.fabricmc.fabric.api.resource.v1.reloader.ResourceReloaderKeys.Client.SHADERS, shaders);

        // Halo owns the crosshair while a Halo weapon is held or a vehicle is ridden: vanilla's
        // white plus would double up with (and hide behind) the CHUD reticle.
        HudElementRegistry.replaceElement(VanillaHudElements.CROSSHAIR, vanilla ->
                gui -> {
                    if (!HaloVisor.ownsCrosshair()) {
                        vanilla.extractRenderState(gui);
                    }
                });

        // Nothing of Minecraft's lies over the picture in a scope, or anywhere in a match.
        for (Identifier part : java.util.List.of(VanillaHudElements.HOTBAR, VanillaHudElements.HEALTH_BAR, VanillaHudElements.ARMOR_BAR,
                VanillaHudElements.FOOD_BAR, VanillaHudElements.AIR_BAR, VanillaHudElements.INFO_BAR,
                VanillaHudElements.EXPERIENCE_LEVEL, VanillaHudElements.HELD_ITEM_TOOLTIP, VanillaHudElements.MOB_EFFECTS)) {
            boolean life = part == VanillaHudElements.HEALTH_BAR || part == VanillaHudElements.FOOD_BAR;
            HudElementRegistry.replaceElement(part, vanilla -> gui -> {
                if (!(life && halosHealth())
                        && !HaloVisor.scoped()
                        && !(dev.halo3mc.client.match.MatchClient.plays() && !dev.halo3mc.client.match.MatchClient.survivalInventory())
                        && !dev.halo3mc.client.match.LobbyScreen.covers()) {
                    vanilla.extractRenderState(gui);
                }
            });
        }

        // The lobby hides the world, and whatever is said in it.
        for (Identifier part : java.util.List.of(VanillaHudElements.CHAT, VanillaHudElements.SCOREBOARD, VanillaHudElements.BOSS_BAR, VanillaHudElements.OVERLAY_MESSAGE,
                VanillaHudElements.TITLE_AND_SUBTITLE, VanillaHudElements.PLAYER_LIST)) {
            HudElementRegistry.replaceElement(part, vanilla -> gui -> {
                if (!dev.halo3mc.client.match.LobbyScreen.covers()) {
                    vanilla.extractRenderState(gui);
                }
            });
        }

        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientEntityEvents.ENTITY_LOAD
                .register((entity, level) -> {
                    if (entity instanceof net.minecraft.client.player.LocalPlayer) HaloHitReactions.resetBody();
                });
        net.fabricmc.fabric.api.client.networking.v1.ClientConfigurationNetworking.registerGlobalReceiver(dev.halo3mc.net.Hello.TYPE,
                (theirs, context) -> context.responseSender().sendPacket(dev.halo3mc.net.Hello.mine()));
        ClientPlayNetworking.registerGlobalReceiver(HaloNetworking.ShieldSyncPayload.TYPE,
                (payload, context) -> {
                    if (!RemoteSettings.INSTANCE.accepts(context.responseSender())) return;
                    HaloVisor.setShield(payload.shield(), payload.maxShield());
                    dev.halo3mc.client.HaloHitReactions.onImpactSynced(
                            payload.attackerId(), payload.impactX(), payload.impactY(), payload.impactZ());
                });

        ClientPlayNetworking.registerGlobalReceiver(HaloNetworking.AppearancePayload.TYPE,
                (payload, context) -> {
                    if (RemoteSettings.INSTANCE.accepts(context.responseSender())) {
                        HaloSpartanMode.setAppearanceClient(payload.player(), payload.who());
                    }
                });
        ClientPlayNetworking.registerGlobalReceiver(HaloNetworking.SpartanModePayload.TYPE,
                (payload, context) -> {
                    if (RemoteSettings.INSTANCE.accepts(context.responseSender())) {
                        HaloSpartanMode.setOnClient(payload.player(), payload.on());
                    }
                });

        net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> dev.halo3mc.client.model.Ahead.start());
        net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents.JOIN
                .register((handler, sender, client) -> {
                    HaloSpartanMode.clearClient();
                    HaloHitReactions.resetBody();
                    RemoteSettings.INSTANCE.join(handler, sender, handler.getConnection().isMemoryConnection());
                });
        ClientPlayNetworking.registerGlobalReceiver(HaloNetworking.SettingsPayload.TYPE,
                (payload, context) -> RemoteSettings.INSTANCE.receive(context.responseSender(), payload));


        ClientPlayNetworking.registerGlobalReceiver(HaloNetworking.VehiclePosePayload.TYPE, (payload, context) -> {
            if (context.client().level != null
                    && context.client().level.getEntity(payload.entityId()) instanceof dev.halo3mc.vehicle.HaloVehicleEntity machine) {
                machine.heard(payload);
            }
        });

        ClientPlayNetworking.registerGlobalReceiver(HaloNetworking.ScarabStancePayload.TYPE, (payload, context) -> {
            if (context.client().level != null
                    && context.client().level.getEntity(payload.entityId()) instanceof dev.halo3mc.scarab.HaloScarab scarab) {
                scarab.receive(payload.tick(), slot -> slot.set(payload.stance()));
            }
        });
        ClientPlayNetworking.registerGlobalReceiver(dev.halo3mc.mind.Mood.Payload.TYPE,
                (payload, context) -> dev.halo3mc.client.sound.Score.feel(payload));
        ClientPlayNetworking.registerGlobalReceiver(dev.halo3mc.mark.Marks.Payload.TYPE,
                (payload, context) -> dev.halo3mc.client.hud.HudMarks.take(payload.marks()));
        dev.halo3mc.client.story.Talks.init();
        dev.halo3mc.client.input.Gamepad.init();
        dev.halo3mc.client.couch.Seats.init();
        ClientTickEvents.END_LEVEL_TICK.register(HaloHullView::endTick);
        ClientTickEvents.END_LEVEL_TICK.register(level -> FrameLog.watch("loose", dev.halo3mc.client.loose.Loose.INSTANCE::tick));
        ClientTickEvents.START_CLIENT_TICK.register(client -> FrameLog.watch("hands", Hands.INSTANCE::tick));
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            dev.halo3mc.client.vista.Vista.tick(client);
            dev.halo3mc.client.sky.Round.tick(client);
            dev.halo3mc.client.Compat.far(client.level != null && dev.halo3mc.client.sky.HaloSky.over(client.level));
            if (client.level == null) {
                dev.halo3mc.client.sky.HaloSky.uploaded(); // there when the first world is
            }
            FrameLog.watch("visor", HaloVisor::tick);
            FrameLog.watch("steps", HaloSteps::tick);
            if (client.player != null && client.player.tickCount % 10 == 0) {
                dev.halo3mc.client.render3d.HaloFPRenderer.fetch(client.player);
            }
            // The Halo action keys are drained whether or not they act, so a click that landed in
            // Halo context cannot fire later with ordinary gear in hand. Outside Halo context
            // nothing Halo-side happens at all: the key belongs to Minecraft again, and
            // MinecraftGunplayMixin only takes a vanilla action bound to the same key on a tick
            // where Halo will really act (see HaloInputHandler.drainReplacedVanillaKeys).
            HaloInputHandler.hang(client);
            HaloInputHandler.trade(client);
            while (RELOAD_KEY.consumeClick()) {
                if (!HaloInputHandler.pilotingScarab(client) && client.player != null && client.gui.screen() == null && client.player.getMainHandItem().getItem() instanceof dev.halo3mc.arena.HaloBlockItem) {
                    ClientPlayNetworking.send(new dev.halo3mc.arena.ShapeMessage(client.player.isShiftKeyDown()));
                } else if (HaloInputHandler.pilotingScarab(client)) {
                    HaloInputHandler.swapScarabWeapon(client);
                } else if (HaloInputHandler.wantsReload(client)) {
                    Hands.INSTANCE.reload();
                }
            }
            while (GRENADE_KEY.consumeClick()) {
                if (HaloInputHandler.wantsGrenade(client)) {
                    Hands.INSTANCE.throwGrenade(client.player);
                }
            }
            while (LIGHT_KEY.consumeClick()) {
                if (client.player != null && client.gui.screen() == null && dev.halo3mc.HaloSpartanMode.isOn(client.player)
                        && !dev.halo3mc.client.match.MatchClient.plays()) {
                    ClientPlayNetworking.send(dev.halo3mc.arms.HandMessage.of(dev.halo3mc.arms.HandMessage.What.LIGHT, false));
                    HaloSound.ui("sound/weapons/battle_rifle/flashlight");
                }
            }
            while (GRENADE_NEXT_KEY.consumeClick()) {
                if (HaloInputHandler.wantsGrenade(client)) {
                    Hands.INSTANCE.nextGrenade(client.player);
                }
            }
            while (MELEE_KEY.consumeClick()) {
                if (HaloInputHandler.wantsMelee(client)) {
                    Hands.INSTANCE.swing(client.player, false);
                }
            }
            while (SETUP_KEY.consumeClick()) {
                if (client.gui.screen() == null) {
                    dev.halo3mc.client.menu.Rules.open(null);
                }
            }
            while (FOB_MAP_KEY.consumeClick()) {
                if (client.level != null && client.player != null && client.gui.screen() == null) {
                    dev.halo3mc.client.frontier.Places.map();
                }
            }
            while (GRAPPLE_KEY.consumeClick()) {
                if (!HaloInputHandler.pilotingScarab(client)) {
                    dev.halo3mc.client.grapple.Tether.press();
                }
            }
            FrameLog.watch("hook", dev.halo3mc.client.grapple.Tether::tick);
            while (FORGE_KEY.consumeClick()) {
                if (client.gui.screen() == null && dev.halo3mc.client.forge.ForgeList.may()) {
                    dev.halo3mc.client.forge.ForgeList.open();
                }
            }
            // Whose keys they are, and the chase camera
            HaloInputHandler.onClientTick(client);
            HaloVehicleCameraController.onClientTick(client);
            // The ONE camera owner: user perspective intent, forced heavy carry / chase,
            // shoulder framing; restores intent when a forced mode settles (no persistent FP lock).
            HaloCameraOwner.onClientTick(client);
            HaloHitReactions.onClientTick(client);
            if (dev.halo3mc.client.couch.Seats.first()) {
                FrameLog.watch("music", dev.halo3mc.client.sound.Score::tick);
                FrameLog.watch("echo", dev.halo3mc.client.sound.Echo::tick);
                FrameLog.watch("air", dev.halo3mc.client.sound.Air::tick);
                FrameLog.watch("sound", HaloSound::tick);
            }
        });

        // Leaving a world must not leave the score playing over the title screen, and must not
        // leave the first-person rig holding another world's shot/reload state (its reset() was
        // never called by anything, so fire state persisted across worlds and equips).
        Farewell.when(handler -> {
            if (RemoteSettings.INSTANCE.disconnect(handler)) {
                HaloSpartanMode.clearClient();
                HaloHitReactions.resetBody();
            }
            dev.halo3mc.client.render3d.HaloFPRenderer.reset();
            if (dev.halo3mc.client.couch.Seats.first()) {
                HaloSound.clear();
            }
            dev.halo3mc.client.hud.HudMarks.take(java.util.List.of());
            HaloCameraOwner.reset();
            HaloHullView.clear();
            Hands.INSTANCE.clear();
        });

        dev.halo3mc.client.match.MatchClient.register();
        dev.halo3mc.client.frontier.FrontierClient.init();
        dev.halo3mc.client.mission.MissionClient.init();
        ScreenEvents.AFTER_INIT.register((client, screen, scaledWidth, scaledHeight) -> {
            if (screen instanceof TitleScreen title) {
                dev.halo3mc.client.menu.MainMenu.dress(title, scaledWidth, scaledHeight);
            }
        });

        // Client-only commands live under /halo3c (NOT /halo3) because Fabric's
        // ClientCommandInternals intercepts any root literal it recognizes and treats unknown
        // subcommands as DISPATCHER_UNKNOWN_ARGUMENT (position 6), blocking every server /halo3
        // command (/halo3 tower, /halo3 scarab, /halo3 match, /halo3 phantom, etc.).
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, registryAccess) ->
                dispatcher.register(ClientCommands.literal("halo3c")
                        .then(ClientCommands.literal("preview").executes(ctx -> {
                            if (dev.halo3mc.client.story.CameraPreview.start(Minecraft.getInstance())) {
                                return 1;
                            }
                            ctx.getSource().sendError(Component.literal("Use first person on foot in a local Creative world."));
                            return 0;
                        }))
                        .then(ClientCommands.literal("settings").executes(ctx -> {
                            dev.halo3mc.client.menu.Rules.open(null);
                            return 1;
                        }))
                        .then(ClientCommands.literal("lobby").executes(ctx -> {
                            dev.halo3mc.client.match.LobbyWorld.open(null);
                            return 1;
                        }))
                        // Plays any of Halo's effects where the player looks.
                        .then(ClientCommands.literal("fx")
                                .then(ClientCommands.argument("effect", StringArgument.greedyString())
                                        .executes(ctx -> {
                                            Minecraft minecraft = Minecraft.getInstance();
                                            var hit = minecraft.player.pick(64.0, 1.0f, false);
                                            var normal = hit instanceof net.minecraft.world.phys.BlockHitResult block
                                                    ? block.getDirection().getUnitVec3() : net.minecraft.world.phys.Vec3.ZERO;
                                            FxWorld.INSTANCE.play(StringArgument.getString(ctx, "effect").trim(),
                                                    new FxImpact(hit.getLocation(), normal, minecraft.player.getLookAngle(), 1.0f, 1.0f));
                                            return 1;
                                        })))
                        .then(ClientCommands.literal("sky")
                                .executes(ctx -> {
                                    dev.halo3mc.client.sky.HaloSky.enabled = !dev.halo3mc.client.sky.HaloSky.enabled;
                                    ctx.getSource().sendFeedback(Component.literal(
                                            dev.halo3mc.client.sky.HaloSky.enabled ? "The sky of a Halo" : "Minecraft's own sky"));
                                    return 1;
                                }))
                        // Halo 3's music: a piece or a kind of piece now, or as it comes again.
                        .then(ClientCommands.literal("music")
                                .executes(ctx -> {
                                    ctx.getSource().sendFeedback(Component.literal("Music: " + dev.halo3mc.client.sound.Score.now()));
                                    return 1;
                                })
                                .then(ClientCommands.argument("piece", StringArgument.word())
                                        .suggests((ctx, builder) -> SuggestionContext.suggest(dev.halo3mc.client.sound.Score.names(), builder))
                                        .executes(ctx -> {
                                            String name = StringArgument.getString(ctx, "piece");
                                            if (!dev.halo3mc.client.sound.Score.ask(name)) {
                                                ctx.getSource().sendError(Component.literal("There is no piece called " + name));
                                                return 0;
                                            }
                                            ctx.getSource().sendFeedback(Component.literal("Music: " + dev.halo3mc.client.sound.Score.now()));
                                            return 1;
                                        })))));

        Halo3Mod.LOGGER.info("Halo 3 client initialized (weapons={}, factions={}, vehicles={})",
                HaloWeapons.allWeaponIds().size(), HaloEntities.mobs().size(),
                HaloEntities.vehicles().size());
    }

    /** Whether the visor says all there is to know about how he is. */
    private static boolean halosHealth() {
        var player = Minecraft.getInstance().player;
        return player != null && dev.halo3mc.HaloSpartanMode.isOn(player) && RemoteSettings.is(dev.halo3mc.HaloSettings.Rule.HALO_HEALTH);
    }
}
