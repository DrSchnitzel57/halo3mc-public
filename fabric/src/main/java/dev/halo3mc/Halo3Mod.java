package dev.halo3mc;

import dev.halo3mc.combat.HaloWeapons;
import dev.halo3mc.entity.HaloEntities;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.creativetab.v1.CreativeModeTabEvents;
import net.fabricmc.fabric.api.creativetab.v1.FabricCreativeModeTab;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;

public final class Halo3Mod implements ModInitializer {
    public static final String MOD_ID = "halo3mc";
    public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

    public static final ResourceKey<CreativeModeTab> CREATIVE_TAB = ResourceKey.create(
            Registries.CREATIVE_MODE_TAB, Identifier.fromNamespaceAndPath(MOD_ID, "main"));

    @Override
    public void onInitialize() {
        HaloSettings.load(configDir().resolve("settings.json"));
        HaloComponents.init();
        dev.halo3mc.combat.HaloCoverBlock.register();
        dev.halo3mc.arena.Arenas.register();
        dev.halo3mc.net.Hello.register();
        dev.halo3mc.vista.Vistas.register();
        HaloEntities.registerAll();
        HaloWeapons.registerAll();
        dev.halo3mc.combat.HaloPickups.init();
        dev.halo3mc.combat.HaloChestLoot.init();
        HaloNetworking.registerCommon();
        dev.halo3mc.match.Matches.register();
        dev.halo3mc.scarab.HaloScarab.init();
        dev.halo3mc.dropship.HaloDropship.init();
        dev.halo3mc.mark.Marks.init();
        dev.halo3mc.mind.Mood.init();
        dev.halo3mc.war.Wars.init();
        dev.halo3mc.frontier.Frontier.init();
        dev.halo3mc.story.Story.init();
        dev.halo3mc.grapple.Grapples.init();
        dev.halo3mc.combat.Flashlight.init();
        OldWorlds.register();
        HaloShields.registerServerEvents();
        HaloSpartanMode.registerServerEvents();
        HaloStarterKit.init();
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STARTING
                .register(server -> {
                    HaloDifficulty.resetSession();
                });
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STOPPED
                .register(server -> HaloDifficulty.resetSession());
        registerCreativeTab();
        registerBlocksTab();

        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
            HaloCommands.register(dispatcher);
            HaloSpawn.register(dispatcher);
        });

        net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.JOIN
                .register((handler, sender, server) -> {
                    ServerPlayer player = handler.getPlayer();
                    // send the world rules first so the HUD and destruction behave before
                    // anything else, then hand out Halo's "you just landed" kit once per player
                    ServerPlayNetworking.send(player, HaloSettings.payload());
                    HaloStarterKit.giveIfNeeded(player);
                });

        dev.halo3mc.arms.Guns.register();
        dev.halo3mc.physics.jolt.HaloJoltWorlds.register();
        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLevelEvents.UNLOAD.register(
                (server, level) -> dev.halo3mc.physics.hull.Hulls.close(level));
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                HaloShields.tick(player);
            }
            dev.halo3mc.combat.HaloEquipment.tick(server);
            // Last, once vehicles, the Scarab and dropships are all where this tick leaves them.
            for (net.minecraft.server.level.ServerLevel level : server.getAllLevels()) {
                dev.halo3mc.physics.hull.Hulls.endTick(level);
            }
        });

        net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents.SERVER_STOPPING.register(server -> {
            dev.halo3mc.combat.HaloEquipment.onServerStopping();
        });

        LOGGER.info("Halo 3 is here, {}", HaloFiles.present() ? "with your own Halo files" : "but its files are not: see README.md");
    }

    private static void registerCreativeTab() {
        CreativeModeTab tab = FabricCreativeModeTab.builder()
                .title(Component.translatable("itemGroup.halo3mc.main"))
                .icon(() -> new ItemStack(HaloWeapons.get("assault_rifle")))
                .build();
        Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB, CREATIVE_TAB, tab);
        CreativeModeTabEvents.modifyOutputEvent(CREATIVE_TAB).register(output -> {
            for (Item item : HaloWeapons.all().values()) {
                output.accept(item);
            }
        });
    }

    /** Everything there is to build with, each in all its shapes. */
    private static void registerBlocksTab() {
        CreativeModeTab tab = FabricCreativeModeTab.builder().title(Component.translatable("itemGroup.halo3mc.blocks"))
                .icon(() -> new ItemStack(dev.halo3mc.arena.HaloBlock.ALL.getFirst()))
                .displayItems((parameters, output) -> {
                    for (dev.halo3mc.arena.Shape shape : dev.halo3mc.arena.Shape.values()) {
                        for (dev.halo3mc.arena.HaloBlock block : dev.halo3mc.arena.HaloBlock.ALL) {
                            output.accept(shape.on(new ItemStack(block)));
                        }
                    }
                }).build();
        Registry.register(BuiltInRegistries.CREATIVE_MODE_TAB, Identifier.fromNamespaceAndPath(MOD_ID, "blocks"), tab);
    }

    public static Path configDir() {
        return FabricLoader.getInstance().getConfigDir().resolve(MOD_ID);
    }

}
