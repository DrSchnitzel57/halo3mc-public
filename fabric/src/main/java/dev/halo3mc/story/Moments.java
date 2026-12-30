package dev.halo3mc.story;

import dev.halo3mc.HaloShields;
import dev.halo3mc.combat.HaloWeapons;
import dev.halo3mc.dropship.HaloDropship;
import dev.halo3mc.entity.HaloFactions.Team;
import dev.halo3mc.entity.HaloMobEntity;
import dev.halo3mc.scarab.HaloScarab;
import dev.halo3mc.story.Story.Rank;
import dev.halo3mc.vehicle.HaloVehicleEntity;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.ToIntFunction;
import net.fabricmc.fabric.api.entity.event.v1.ServerEntityCombatEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerPlayerEvents;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stat;
import net.minecraft.stats.Stats;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.ItemTags;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.EntityTypes;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.TamableAnimal;
import net.minecraft.world.entity.animal.equine.AbstractHorse;
import net.minecraft.world.entity.item.FallingBlockEntity;
import net.minecraft.world.entity.vehicle.boat.AbstractBoat;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LightLayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.DoorBlock;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

/** Notices what is worth a word: what somebody sees for the first time, does for the first time, and how a fight goes. */
public final class Moments {
    private static final double SEES = 22.0, FIGHTS = 64.0;
    /** Ticks: how often anybody is looked after, how long a fight has to be over to be over, and how long a remark in passing rests. */
    private static final int LOOK = 10, OVER = 20 * 9, REMARK = 20 * 60 * 11;
    private static final long SECOND = 20, MINUTE = 20 * 60;

    /** Who is seen for the first time, by what he is. */
    private record Sight(String scene, Predicate<Entity> who, double near) {
    }

    /** What is done for the first time, by how often Minecraft has counted it. */
    private record Deed(String scene, ToIntFunction<ServerPlayer> often, int times) {
    }

    private static final List<Sight> SIGHTS = List.of(
            new Sight("pig", type(EntityTypes.PIG), 10.0),
            new Sight("cow", type(EntityTypes.COW, EntityTypes.MOOSHROOM), 12.0),
            new Sight("sheep", type(EntityTypes.SHEEP), 12.0),
            new Sight("chicken", e -> e.getType() == EntityTypes.CHICKEN && !e.isVehicle(), 10.0),
            new Sight("wolf", type(EntityTypes.WOLF), 14.0),
            new Sight("fox", type(EntityTypes.FOX), 14.0),
            new Sight("cat", type(EntityTypes.CAT, EntityTypes.OCELOT), 12.0),
            new Sight("bee", type(EntityTypes.BEE), 10.0),
            new Sight("horse", type(EntityTypes.HORSE, EntityTypes.DONKEY, EntityTypes.MULE), 16.0),
            new Sight("camel", type(EntityTypes.CAMEL), 18.0),
            new Sight("dolphin", type(EntityTypes.DOLPHIN), 20.0),
            new Sight("axolotl", type(EntityTypes.AXOLOTL), 12.0),
            new Sight("slime", type(EntityTypes.SLIME, EntityTypes.MAGMA_CUBE), 16.0),
            new Sight("witch", type(EntityTypes.WITCH), 18.0),
            new Sight("pillager", type(EntityTypes.PILLAGER, EntityTypes.VINDICATOR, EntityTypes.EVOKER), 22.0),
            new Sight("ravager", type(EntityTypes.RAVAGER), 28.0),
            new Sight("shulker", type(EntityTypes.SHULKER), 18.0),
            new Sight("blaze", type(EntityTypes.BLAZE), 26.0),
            new Sight("wither_skeleton", type(EntityTypes.WITHER_SKELETON), 22.0),
            new Sight("hoglin", type(EntityTypes.HOGLIN, EntityTypes.ZOGLIN), 22.0),
            new Sight("strider", type(EntityTypes.STRIDER), 20.0),
            new Sight("breeze", type(EntityTypes.BREEZE), 22.0),
            new Sight("bogged", type(EntityTypes.BOGGED), 20.0),
            new Sight("creaking", type(EntityTypes.CREAKING), 24.0),
            new Sight("armadillo", type(EntityTypes.ARMADILLO), 12.0),
            new Sight("sniffer", type(EntityTypes.SNIFFER), 18.0),
            new Sight("allay", type(EntityTypes.ALLAY), 14.0),
            new Sight("frog", type(EntityTypes.FROG), 12.0),
            new Sight("goat", type(EntityTypes.GOAT), 16.0),
            new Sight("silverfish", type(EntityTypes.SILVERFISH), 10.0),
            new Sight("wither", type(EntityTypes.WITHER), 64.0),
            // Future 26.4 mobs matched by registry path so compilation stays portable across 26.3 and 26.4.
            new Sight("copper_golem", namedType("copper_golem"), 14.0),
            new Sight("nautilus", namedType("nautilus", "zombie_nautilus"), 18.0),
            new Sight("parched", namedType("parched"), 20.0),
            new Sight("babyzombie", e -> e instanceof net.minecraft.world.entity.monster.zombie.Zombie z && z.isBaby(), 18.0),
            new Sight("zombie", type(EntityTypes.ZOMBIE), 18.0),
            new Sight("skeleton", type(EntityTypes.SKELETON), SEES),
            new Sight("creeper", type(EntityTypes.CREEPER), 14.0),
            new Sight("enderman", type(EntityTypes.ENDERMAN), SEES),
            new Sight("spider", type(EntityTypes.SPIDER, EntityTypes.CAVE_SPIDER), 14.0),
            new Sight("skyphantom", type(EntityTypes.PHANTOM), 40.0),
            new Sight("deepdark", type(EntityTypes.WARDEN), 40.0),
            new Sight("villager", type(EntityTypes.VILLAGER), 10.0),
            new Sight("golem", type(EntityTypes.IRON_GOLEM), 14.0),
            new Sight("ghast", type(EntityTypes.GHAST), 60.0),
            new Sight("piglin", type(EntityTypes.PIGLIN), 18.0),
            new Sight("dragon", type(EntityTypes.ENDER_DRAGON), 200.0),
            new Sight("cavein", e -> e instanceof FallingBlockEntity, 3.5),
            new Sight("flood", e -> e instanceof HaloMobEntity m && m.team() == Team.FLOOD, 45.0));

    private static final List<Deed> DEEDS = List.of(new Deed("table", crafted(Items.CRAFTING_TABLE), 1), new Deed("diamond", p -> mined(p, Blocks.DIAMOND_ORE) + mined(p, Blocks.DEEPSLATE_DIAMOND_ORE), 1),
            new Deed("farm", p -> mined(p, Blocks.WHEAT), 3), new Deed("trade", custom(Stats.TRADED_WITH_VILLAGER), 1), new Deed("bed", custom(Stats.SLEEP_IN_BED), 1),
            new Deed("water", p -> p.getStats().getValue(Stats.ITEM_USED.get(Items.WATER_BUCKET)), 2), new Deed("elytra", custom(Stats.AVIATE_ONE_CM), 2000),
            new Deed("dragondead", p -> p.getStats().getValue(Stats.ENTITY_KILLED.get(EntityTypes.ENDER_DRAGON)), 1));

    /** What is kept about somebody while he plays. */
    private static final class Eyes {
        private boolean first = true;
        private int logs;
        private boolean dark, down;
        private double fell;
        private long fought = -1_000_000L, joined, still, armed = -1L;
        private Vec3 was = Vec3.ZERO;
        private int kills, streak;
        private long killed = -1_000_000L;
        /** Kills since a fight began. */
        private int fight;
        private boolean lost;
        private int dug, built, chopped;
        private long marines, elites, grunts, watched;
        private String on = "";
        private boolean flood;
        private int blown;
    }

    private static final Map<UUID, Eyes> EYES = new HashMap<>();

    private Moments() {
    }

    private static Predicate<Entity> type(EntityType<?>... types) {
        List<EntityType<?>> all = List.of(types);
        return e -> all.contains(e.getType());
    }

    private static Predicate<Entity> namedType(String... paths) {
        Set<String> wanted = Set.of(paths);
        return e -> wanted.contains(BuiltInRegistries.ENTITY_TYPE.getKey(e.getType()).getPath());
    }

    private static ToIntFunction<ServerPlayer> custom(net.minecraft.resources.Identifier what) {
        Stat<net.minecraft.resources.Identifier> stat = Stats.CUSTOM.get(what);
        return p -> p.getStats().getValue(stat);
    }

    private static ToIntFunction<ServerPlayer> crafted(Item what) {
        return p -> p.getStats().getValue(Stats.ITEM_CRAFTED.get(what));
    }

    private static int mined(ServerPlayer p, Block what) {
        return p.getStats().getValue(Stats.BLOCK_MINED.get(what));
    }

    static void init() {
        ServerTickEvents.END_SERVER_TICK.register(server -> {
            Finale.tick(server, Story.of(server));
            for (ServerPlayer p : server.getPlayerList().getPlayers()) {
                Story story = Story.of(server);
                story.tick(p);
                if ((server.getTickCount() + p.getId()) % LOOK == 0) {
                    look(story, p);
                }
            }
        });
        ServerPlayerEvents.LEAVE.register(p -> EYES.remove(p.getUUID()));
        ServerPlayerEvents.AFTER_RESPAWN.register((old, now, alive) -> {
            EYES.remove(old.getUUID());
            if (!alive && Story.hears(now)) {
                String deathScene = now.getRespawnConfig() != null ? "death" : "death_nobed";
                if (Script.scene(deathScene) != null) {
                    Story.of(now.level().getServer()).once(now, deathScene, Rank.FIRST);
                }
            }
        });
        ServerEntityCombatEvents.AFTER_KILLED_OTHER_ENTITY.register((level, killer, dead, source) -> {
            if (killer instanceof ServerPlayer p && Story.hears(p)) {
                killed(Story.of(level.getServer()), p, dead, source);
            }
        });
        ServerLivingEntityEvents.AFTER_DAMAGE.register((who, source, dealt, taken, blocked) -> {
            if (who instanceof ServerPlayer p && Story.hears(p)) {
                eyes(p).fought = source.getEntity() instanceof HaloMobEntity ? p.level().getGameTime() : eyes(p).fought;
                if (source.getEntity() != null && source.getEntity().getType() == EntityTypes.CREEPER) {
                    Story.of(p.level().getServer()).once(p, "creeperbang", Rank.FIRST);
                }
            }
            if (who instanceof HaloMobEntity m && m.team() == Team.UNSC && source.getEntity() != null && source.getEntity().getType() == EntityTypes.CREEPER && m.level() instanceof ServerLevel level) {
                near(level, m, 24.0, p -> Story.of(level.getServer()).some(p, "m_creeperbang", Rank.FIGHT, 10 * MINUTE, voices(p, friends(p))));
            }
        });
        ServerLivingEntityEvents.AFTER_DEATH.register((who, source) -> {
            if (who instanceof HaloMobEntity m && m.team() == Team.UNSC && m.level() instanceof ServerLevel level) {
                near(level, m, 16.0, p -> {
                    if (level.getRandom().nextInt(3) == 0) {
                        Story.of(level.getServer()).some(p, "ally_down", Rank.FIGHT, 6 * MINUTE);
                    }
                });
            }
        });
        net.fabricmc.fabric.api.event.player.PlayerBlockBreakEvents.AFTER.register((level, who, pos, state, block) -> {
            if (who instanceof ServerPlayer p && Story.hears(p)) {
                broke(Story.of(p.level().getServer()), p, state);
            }
        });
    }

    private static void near(ServerLevel level, Entity what, double far, java.util.function.Consumer<ServerPlayer> then) {
        level.players().stream().filter(p -> p.distanceTo(what) < far && Story.hears(p)).toList().forEach(then);
    }

    private static Eyes eyes(ServerPlayer p) {
        return EYES.computeIfAbsent(p.getUUID(), u -> new Eyes());
    }

    // ------------------------------------------------------------------ half a second at a time

    private static void look(Story story, ServerPlayer p) {
        if (!Story.hears(p) || dev.halo3mc.arena.Arenas.apart(p.level())) {
            return;
        }
        Eyes eyes = eyes(p);
        ServerLevel level = p.level();
        long now = level.getGameTime();
        if (eyes.first) {
            eyes.first = false;
            eyes.joined = now;
            eyes.dark = level.isDarkOutside();
            arrives(story, p);
        }
        for (Deed d : DEEDS) {
            if (!story.knows(p, d.scene) && d.often.applyAsInt(p) >= d.times) {
                story.once(p, d.scene, Rank.FIRST);
            }
        }
        List<Entity> around = level.getEntities(p, p.getBoundingBox().inflate(FIGHTS, 48.0, FIGHTS), e -> e.isAlive() || e instanceof HaloScarab);
        for (Sight s : SIGHTS) {
            if (story.knows(p, s.scene) || Script.scene(s.scene) == null) {
                continue;
            }
            for (Entity e : around) {
                if (s.who.test(e) && e.distanceTo(p) < s.near && sees(p, e)) {
                    story.onceOf(p, s.scene, 0, Rank.FIRST, l -> Talk.NOBODY);
                    if (s.scene.equals("flood") && story.since("monitor") >= 0) {
                        story.onceOf(p, "flood", 1, Rank.FIRST, l -> Talk.NOBODY);
                    }
                    break;
                }
            }
        }
        around.stream().filter(e -> e.getType() == EntityTypes.ENDER_DRAGON).findFirst().ifPresent(e -> story.once(p, "dragon", Rank.FIRST));
        does(story, p, eyes, around);
        boolean fights = fight(story, p, eyes, around, now);
        if (fights) {
            eyes.fought = now;
        }
        if (!fights && now - eyes.fought > OVER) {
            if (eyes.fight >= 5) {
                List<HaloMobEntity> with = friends(p);
                if (!p.getRandom().nextBoolean() || !story.some(p, with.stream().anyMatch(m -> elite(voice(m))) || with.isEmpty() ? "e_won" : "m_won", Rank.FIGHT, 6 * MINUTE, voices(p, with))) {
                    story.some(p, "calm", Rank.FIGHT, 5 * MINUTE);
                }
            }
            eyes.fight = 0;
            passes(story, p, eyes, around, now);
            if (!Campaign.active(level.getServer())) {
                Plot.next(story, p, eyes.fought, eyes.joined, now);
            }
        }
    }

    /** The story begins for whoever has just come: with the first line in a new world, and further on in one he has lived in. */
    private static void arrives(Story story, ServerPlayer p) {
        ServerLevel over = p.level().getServer().overworld();
        if (story.note(p, "*")) {
            // What he did before anybody spoke to him is old news.
            for (Deed d : DEEDS) {
                if (d.often.applyAsInt(p) >= d.times) {
                    story.note(p, d.scene);
                }
            }
            if (p.getStats().getValue(Stats.CUSTOM.get(Stats.PLAY_TIME)) > 20 * MINUTE) {
                for (String s : List.of("wake", "needgun", "firstgun", "tree", "table", "pig", "chicken", "night", "zombie", "skeleton", "creeper", "spider", "death")) {
                    story.note(p, s);
                }
            }
        }
        if (p.level() == over) {
            // The campaign begins with the ship coming down, which says all of this itself.
            if (Campaign.active(over.getServer())) {
                story.note(p, "wake");
            } else {
                story.once(p, "wake", Rank.STORY);
            }
        }
        if (over.getServer().getPlayerList().getPlayers().size() > 1) {
            for (ServerPlayer o : over.getServer().getPlayerList().getPlayers()) {
                if (o != p && Story.isChief(o) && Story.hears(o)) {
                    story.onceOf(o, "friend", 0, Rank.STORY, l -> l.who().equals("arbiter") ? p.getId() : Talk.NOBODY);
                }
            }
        }
    }

    /** Strict HUD visibility rule: target must be inside the player's view frustum with clear line of sight. */
    static boolean sees(ServerPlayer p, Entity e) {
        Vec3 eye = p.getEyePosition(), center = e.getBoundingBox().getCenter();
        Vec3 to = center.subtract(eye);
        if (to.lengthSqr() < 1e-4) {
            return false;
        }
        return to.normalize().dot(p.getLookAngle()) > 0.74
                && (p.hasLineOfSight(e) || dev.halo3mc.arms.Paths.clearSight(p.level(), eye, center));
    }

    static boolean carriesGun(ServerPlayer p) {
        for (ItemStack stack : p.getInventory()) {
            if (gun(stack)) {
                return true;
            }
        }
        return false;
    }

    private static boolean gun(ItemStack stack) {
        var id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return !stack.isEmpty() && id.getNamespace().equals(dev.halo3mc.Halo3Mod.MOD_ID) && HaloWeapons.WEAPON_IDS.contains(id.getPath());
    }

    /** What he does, on foot or on something. */
    private static void does(Story story, ServerPlayer p, Eyes eyes, List<Entity> around) {
        ServerLevel level = p.level();
        long now = level.getGameTime();
        // How far he fell.
        eyes.fell = Math.max(p.fallDistance, p.onGround() ? eyes.fell : Math.max(eyes.fell, p.fallDistance));
        if (p.onGround()) {
            if (eyes.fell > 26.0) {
                story.once(p, "fall", Rank.FIRST);
            }
            eyes.fell = 0.0;
        }
        boolean open = level.getBrightness(LightLayer.SKY, p.blockPosition()) > 12;
        boolean dark = level.dimension() == Level.OVERWORLD && level.isDarkOutside();
        if (dark && !eyes.dark && open) {
            story.once(p, "night", Rank.FIRST);
        }
        if (dark != eyes.dark) {
            eyes.dark = dark;
            if (!dark && level.dimension() == Level.OVERWORLD && story.since("radio") >= 0) {
                story.some(p, "morning", Rank.IDLE, 60 * MINUTE);
            } else if (dark && open && story.since("radio") >= 0) {
                story.some(p, "flood_warning", Rank.FIRST, 55 * MINUTE);
            }
        }
        if (open && level.isThundering()) {
            story.once(p, "rain", Rank.FIRST);
        }
        if (level.dimension() == Level.NETHER) {
            story.once(p, "nether", Rank.FIRST);
        } else if (!story.knows(p, "portal") && level.getPoiManager().findClosest(t -> t.is(net.minecraft.world.entity.ai.village.poi.PoiTypes.NETHER_PORTAL), p.blockPosition(), 7,
                net.minecraft.world.entity.ai.village.poi.PoiManager.Occupancy.ANY).isPresent()) {
            story.once(p, "portal", Rank.FIRST);
        }
        if (!story.knows(p, "lava")) {
            Vec3 eye = p.getEyePosition();
            HitResult hit = level.clip(new ClipContext(eye, eye.add(p.getLookAngle().scale(9.0)), ClipContext.Block.OUTLINE, ClipContext.Fluid.ANY, p));
            if (hit.getType() == HitResult.Type.BLOCK && level.getFluidState(BlockPos.containing(hit.getLocation().add(p.getLookAngle().scale(0.05)))).is(net.minecraft.tags.FluidTags.LAVA)) {
                story.once(p, "lava", Rank.FIRST);
            }
        }
        if (!story.knows(p, "house") && !open && doors(p) >= 1 && p.getStats().getValue(Stats.CUSTOM.get(Stats.PLAY_TIME)) > 6 * MINUTE && indoors(level, p.blockPosition())) {
            story.once(p, "house", Rank.FIRST);
        }
        if (!story.knows(p, "wolf") && around.stream().anyMatch(e -> e instanceof TamableAnimal t && t.isOwnedBy(p) && t.distanceTo(p) < 10.0)) {
            story.once(p, "wolf", Rank.FIRST);
        }
        String on = p.getVehicle() instanceof HaloVehicleEntity v ? v.vehicleId() : p.getVehicle() instanceof AbstractHorse ? "horse" : p.getVehicle() instanceof AbstractBoat ? "boat" : "";
        if (!on.equals(eyes.on)) {
            eyes.on = on;
            switch (on) {
                case "warthog", "gauss_hog", "troop_hog" -> story.once(p, "warthog", Rank.FIRST);
                case "hornet", "banshee" -> story.once(p, "flying", Rank.FIRST);
                case "scorpion" -> story.once(p, "tank", Rank.FIRST);
                case dev.halo3mc.vehicle.Machines.HELM -> story.once(p, "ownscarab", Rank.FIRST);
                case "horse" -> story.once(p, "horse", Rank.FIRST);
                case "boat" -> story.once(p, "boat", Rank.FIRST);
                default -> { }
            }
        }
        if (dev.halo3mc.grapple.Grapples.holds(p)) {
            story.once(p, "hook", Rank.FIRST);
        }
        for (Item item : HaloWeapons.WEAPON_IDS.stream().map(HaloWeapons::weaponItem).toList()) {
            if (!story.knows(p, "firstgun") && item != null && crafted(item).applyAsInt(p) > 0) {
                story.once(p, "firstgun", Rank.FIRST);
            }
        }
        if (now - eyes.fought < 6 * SECOND && last(p.getMainHandItem())) {
            story.some(p, "ammo", Rank.FIGHT, 8 * MINUTE);
        }
        // His shield.
        if (dev.halo3mc.HaloSpartanMode.isOn(p)) {
            float left = HaloShields.fraction(p.getUUID());
            if (left <= 0.01f && !eyes.down) {
                eyes.down = true;
                story.some(p, "shields", Rank.FIGHT, 35 * SECOND);
            } else if (left > 0.98f && eyes.down) {
                eyes.down = false;
                if (now - eyes.fought < 15 * SECOND && p.getRandom().nextInt(3) == 0) {
                    story.some(p, "shields_up", Rank.FIGHT, 6 * MINUTE);
                }
            }
        }
    }

    /** Whether what is in the gun is all there is. */
    private static boolean last(ItemStack stack) {
        var gun = stack.getItem() instanceof dev.halo3mc.combat.HaloWeaponItem ? dev.halo3mc.arms.Guns.of(stack) : null;
        if (gun == null || gun.magazine() == null) {
            return false;
        }
        var state = dev.halo3mc.arms.Guns.state(stack);
        return state.reserve() == 0 && state.ammo() > 0 && state.ammo() <= gun.magazine().loaded;
    }

    private static int doors(ServerPlayer p) {
        int all = 0;
        for (var door : BuiltInRegistries.ITEM.getTagOrEmpty(ItemTags.WOODEN_DOORS)) {
            all += p.getStats().getValue(Stats.ITEM_USED.get(door.value()));
        }
        return all;
    }

    /** A room with a door. */
    private static boolean indoors(ServerLevel level, BlockPos at) {
        if (level.canSeeSky(at.above())) {
            return false;
        }
        for (BlockPos b : BlockPos.betweenClosed(at.offset(-5, -1, -5), at.offset(5, 2, 5))) {
            if (level.getBlockState(b).getBlock() instanceof DoorBlock) {
                return true;
            }
        }
        return false;
    }

    // ------------------------------------------------------------------ fights

    private static boolean fight(Story story, ServerPlayer p, Eyes eyes, List<Entity> around, long now) {
        List<HaloMobEntity> foes = new ArrayList<>();
        int flood = 0, grunts = 0, vehicles = 0;
        HaloMobEntity chief = null, sniper = null;
        int hunters = 0;
        boolean seen = false;
        HaloScarab scarab = null;
        HaloDropship ship = null;
        for (Entity e : around) {
            if (e instanceof HaloMobEntity m && m.isAlive() && m.team() != Team.UNSC && m.engagesPlayer() && m.distanceTo(p) < FIGHTS) {
                foes.add(m);
                String id = m.faction().id();
                flood += m.team() == Team.FLOOD ? 1 : 0;
                grunts += id.startsWith("grunt") ? 1 : 0;
                chief = id.equals("brute_chieftain") ? m : chief;
                sniper = id.equals("jackal_sniper") ? m : sniper;
                hunters += id.equals("hunter") ? 1 : 0;
                vehicles += m.getVehicle() instanceof HaloVehicleEntity ? 1 : 0;
                seen |= m.getTarget() == p;
            } else if (e instanceof HaloScarab s && s.side() != Team.UNSC && !s.wrecked()) {
                scarab = s;
            } else if (e instanceof HaloDropship d && d.side() == Team.COVENANT && d.stage() == HaloDropship.Stage.HOLDING) {
                ship = d;
            }
        }
        if (scarab == null) {
            scarab = p.level().getEntitiesOfClass(HaloScarab.class, p.getBoundingBox().inflate(190.0), s -> s.side() != Team.UNSC && !s.wrecked()).stream().findFirst().orElse(null);
        }
        if (scarab != null && sees(p, scarab)) {
            if (scarab.distanceTo(p) > 60.0) {
                story.some(p, "scarab_far", Rank.FIGHT, 15 * MINUTE);
            } else if (scarab.fights()) {
                boolean kneels = scarab.stage() == HaloScarab.Stage.DOWN || scarab.stage() == HaloScarab.Stage.BUCKLING;
                near(story, p, kneels ? scarab.aboard(p) ? 2 : 1 : 0);
            }
        }
        if (scarab != null) {
            eyes.lost = true;
        }
        eyes.flood |= flood > 1;
        if (!seen && scarab == null) {
            return false;
        }
        if (p.getRandom().nextInt(3) == 0 && others(story, p, eyes, foes, flood, scarab, now)) {
            return seen;
        }
        if (chief != null && chief.distanceTo(p) < 26.0 && sees(p, chief)) {
            story.some(p, "chieftain", Rank.FIGHT, 6 * MINUTE);
        } else if (hunters > 0) {
            story.some(p, "hunters", Rank.FIGHT, 8 * MINUTE);
        } else if (flood >= 3) {
            story.some(p, "flood_fight", Rank.FIGHT, 70 * SECOND);
        } else if (sniper != null && sees(p, sniper)) {
            story.some(p, "sniper", Rank.FIGHT, 8 * MINUTE);
        } else if (ship != null && sees(p, ship)) {
            story.some(p, "dropship", Rank.FIGHT, 6 * MINUTE);
        } else if (vehicles > 0) {
            story.some(p, "vehicles", Rank.FIGHT, 5 * MINUTE);
        } else if (flood > 0 && foes.size() - flood > 1) {
            story.some(p, "enemies_fight", Rank.FIGHT, 10 * MINUTE);
        } else if (foes.size() >= 11) {
            story.some(p, "see_many", Rank.FIGHT, 6 * MINUTE);
        } else if (grunts == foes.size() && grunts > 1) {
            story.some(p, "grunts", Rank.FIGHT, 8 * MINUTE);
        } else if (eyes.fight >= 5 && foes.size() <= 2 && !foes.isEmpty()) {
            story.some(p, "few_left", Rank.FIGHT, 5 * MINUTE);
        } else {
            for (HaloMobEntity m : foes) {
                if (m.isBerserk() && m.distanceTo(p) < 18.0 && m.getTarget() == p) {
                    story.some(p, "brute", Rank.FIGHT, 4 * MINUTE);
                    break;
                }
            }
        }
        return seen;
    }

    /** In a fight others have something to say too: who is after him, and who is with him. */
    private static boolean others(Story story, ServerPlayer p, Eyes eyes, List<HaloMobEntity> foes, int flood, HaloScarab scarab, long now) {
        HaloMobEntity brute = null;
        List<HaloMobEntity> small = new ArrayList<>(), running = new ArrayList<>();
        for (HaloMobEntity m : foes) {
            boolean after = m.getTarget() == p && m.distanceTo(p) < 30.0;
            if (after && voice(m).equals("gorvane")) {
                brute = m;
            } else if (after && m.faction().id().startsWith("grunt")) {
                small.add(m);
            }
            if (m.distanceTo(p) < 30.0 && m.faction().id().startsWith("grunt") && (m.stance().equals("flee") || m.stance().equals("panic"))) {
                running.add(m);
            }
        }
        boolean begins = now - eyes.fought > OVER || eyes.fight == 0;
        if (running.size() > 1 && story.some(p, "g_flee", Rank.FIGHT, 4 * MINUTE, two(running)) || begins && small.size() > 1 && story.some(p, "g_seen", Rank.FIGHT, 5 * MINUTE, two(small))) {
            return true;
        }
        if (brute != null && story.some(p, begins ? "b_seen" : "b_taunt", Rank.FIGHT, 4 * MINUTE, Story.by(brute))) {
            return true;
        }
        List<HaloMobEntity> with = friends(p);
        var voices = voices(p, with);
        if (scarab != null && sees(p, scarab) && story.some(p, "e_scarab", Rank.FIGHT, 12 * MINUTE, voices)) {
            return true;
        }
        if (flood > 1 && story.some(p, "e_flood", Rank.FIGHT, 8 * MINUTE, voices)) {
            return true;
        }
        if (with.stream().anyMatch(m -> m.getTarget() instanceof net.minecraft.world.entity.monster.Enemy && !(m.getTarget() instanceof HaloMobEntity)) && story.some(p, "m_mobs", Rank.FIGHT, 8 * MINUTE, voices)) {
            return true;
        }
        return foes.size() > 2 && flood == 0 && story.some(p, "e_fight", Rank.FIGHT, 3 * MINUTE, voices);
    }

    /** Two of them talk, whoever they are. */
    private static Function<Script.Line, Integer> two(List<HaloMobEntity> small) {
        return l -> small.get(l.who().equals("flup") ? 1 : 0).getId();
    }

    /** Below or on a Scarab: each in its own moment. */
    private static void near(Story story, ServerPlayer p, int talk) {
        if (story.quiet(p, 3 * SECOND) && story.note(p, "scarab_near." + talk + "@" + p.level().getGameTime() / (6 * MINUTE))) {
            Story.show(p, "scarab_near", talk);
        }
    }

    private static void killed(Story story, ServerPlayer p, LivingEntity dead, DamageSource source) {
        Eyes eyes = eyes(p);
        long now = p.level().getGameTime();
        if (dead.getType() == EntityTypes.ZOMBIE && story.knows(p, "zombie")) {
            story.onceOf(p, "zombie", 1, Rank.FIRST, l -> Talk.NOBODY);
        }
        if (dead.getType() == EntityTypes.PIG || dead.getType() == EntityTypes.COW) {
            watches(story, p, eyes, "h_cow", 40 * MINUTE);
        }
        if (!(dead instanceof HaloMobEntity m) || m.team() == Team.UNSC) {
            return;
        }
        eyes.kills++;
        eyes.fight++;
        eyes.fought = now;
        eyes.streak = now - eyes.killed < 7 * SECOND ? eyes.streak + 1 : 1;
        eyes.killed = now;
        String how = source.typeHolder().unwrapKey().map(k -> k.identifier().getPath()).orElse("");
        String id = m.faction().id();
        if (id.startsWith("brute_captain") && p.distanceTo(m) < 30.0 && p.getRandom().nextBoolean() && story.some(p, "b_dying", Rank.FIGHT, 10 * MINUTE, Story.by(m))) {
            return;
        }
        if (id.equals("brute_chieftain")) {
            story.some(p, "chieftain", Rank.FIGHT, 20 * SECOND);
        } else if (how.equals("crash")) {
            story.some(p, "splat", Rank.FIGHT, 6 * MINUTE);
        } else if (eyes.streak >= 6) {
            story.some(p, "streak", Rank.FIGHT, 5 * MINUTE);
        } else if (p.distanceTo(m) > 85.0 && how.equals("bullet")) {
            story.some(p, "longshot", Rank.FIGHT, 6 * MINUTE);
        } else if (how.equals("melee") && (p.getMainHandItem().is(HaloWeapons.weaponItem("energy_sword")) || p.getMainHandItem().is(HaloWeapons.weaponItem("gravity_hammer")))) {
            story.some(p, "sword", Rank.FIGHT, 10 * MINUTE);
        }
    }

    /** Somebody has been stuck with a grenade by a player. */
    public static void stuck(ServerPlayer p) {
        if (Story.hears(p)) {
            Story.of(p.level().getServer()).some(p, "stick", Rank.FIGHT, 6 * MINUTE);
        }
    }

    /** Somebody shot at the ring's Monitor, which does not mind much. */
    public static void struck(ServerPlayer p, HaloMobEntity who) {
        if (Story.hears(p)) {
            Story.of(p.level().getServer()).some(p, "h_hit", Rank.FIGHT, 2 * MINUTE, Story.by(who));
        }
    }

    /** A blast of his took this many blocks. */
    public static void blew(ServerPlayer p, int blocks) {
        if (Story.hears(p) && (eyes(p).blown += blocks) > 500) {
            eyes(p).blown = 0;
            watches(Story.of(p.level().getServer()), p, eyes(p), "h_boom", 50 * MINUTE);
        }
    }

    /** He has asked one of ours along, or to stay. @return whether there was an answer */
    public static boolean told(ServerPlayer p, HaloMobEntity who, boolean along) {
        return Story.hears(p) && !voice(who).isEmpty()
                && Story.of(p.level().getServer()).some(p, (elite(voice(who)) ? "e_" : "m_") + (along ? "follow" : "stay"), Rank.FIGHT, 5 * MINUTE, voices(p, List.of(who)));
    }

    // ------------------------------------------------------------------ in passing

    private static void broke(Story story, ServerPlayer p, net.minecraft.world.level.block.state.BlockState state) {
        Eyes eyes = eyes(p);
        eyes.dug++;
        if (!state.is(BlockTags.LOGS)) {
            return;
        }
        eyes.chopped++;
        if (!p.getMainHandItem().is(ItemTags.AXES)) {
            story.once(p, "tree", Rank.FIRST);
        }
        if (eyes.chopped % 60 == 0) {
            watches(story, p, eyes, "h_tree", 40 * MINUTE);
        }
    }

    /** The Monitor has something to say about it, once it has shown itself. */
    private static void watches(Story story, ServerPlayer p, Eyes eyes, String scene, long rests) {
        long now = p.level().getGameTime();
        if (story.since("monitor") >= 0 && now - eyes.watched > 4 * MINUTE && story.some(p, scene, Rank.IDLE, rests)) {
            eyes.watched = now;
        }
    }

    private static void passes(Story story, ServerPlayer p, Eyes eyes, List<Entity> around, long now) {
        ServerLevel level = p.level();
        if (p.position().distanceToSqr(eyes.was) > 9.0) {
            eyes.was = p.position();
            eyes.still = now;
        }
        if (elites(story, p, eyes, around, now) || marines(story, p, eyes, around, now) || covenant(story, p, eyes, around, now)) {
            return;
        }
        boolean open = level.getBrightness(LightLayer.SKY, p.blockPosition()) > 0;
        if (level.dimension() != Level.OVERWORLD) {
            return;
        }
        if (p.getY() > 135.0 && p.onGround() && level.canSeeSky(p.blockPosition())) {
            watches(story, p, eyes, "h_view", 120 * MINUTE);
        }
        if (eyes.flood) {
            eyes.flood = false;
            watches(story, p, eyes, "h_flood", 100 * MINUTE);
        }
        if (eyes.dug > 700) {
            eyes.dug = 0;
            watches(story, p, eyes, "h_dig", 60 * MINUTE);
        }
        if (eyes.on.equals("warthog") && p.getVehicle().getDeltaMovement().horizontalDistance() > 0.6 && level.getBlockState(p.blockPosition().below(2)).is(Blocks.GRASS_BLOCK)) {
            watches(story, p, eyes, "h_smooth", 120 * MINUTE);
        }
        if (now - eyes.joined < 5 * MINUTE || !story.quiet(p, REMARK) || p.getRandom().nextInt(40) != 0) {
            return;
        }
        int placed = placed(p);
        boolean builds = placed - eyes.built > 120;
        eyes.built = placed;
        if (now - eyes.still > 3 * MINUTE) {
            story.some(p, "idle_idle", Rank.IDLE, 60 * MINUTE);
        } else if (builds) {
            if (story.since("monitor") >= 0 && p.getRandom().nextInt(3) == 0) {
                story.some(p, "h_build", Rank.IDLE, 60 * MINUTE);
            } else {
                story.some(p, "idle_build", Rank.IDLE, REMARK);
            }
        } else if (!open && p.getY() < 45.0) {
            story.some(p, "idle_cave", Rank.IDLE, REMARK);
        } else if (dev.halo3mc.HaloSpartanMode.who(p) == dev.halo3mc.HaloSpartanMode.Appearance.ARBITER) {
            story.some(p, "e_ask", Rank.IDLE, 2 * REMARK, voices(p, List.of()));
        } else if (level.isDarkOutside()) {
            story.some(p, story.since("monitor") >= 0 && p.getRandom().nextInt(3) == 0 ? "h_night" : "idle_night", Rank.IDLE, REMARK);
        } else {
            story.some(p, "idle", Rank.IDLE, REMARK);
        }
    }

    private static int placed(ServerPlayer p) {
        ItemStack held = p.getMainHandItem();
        return held.getItem() instanceof net.minecraft.world.item.BlockItem ? p.getStats().getValue(Stats.ITEM_USED.get(held.getItem())) : 0;
    }

    // ------------------------------------------------------------------ those about him

    /** Which of those near says a line, by his voice, or one who plays. */
    private static Function<Script.Line, Integer> voices(ServerPlayer p, List<HaloMobEntity> near) {
        return l -> near.stream().filter(m -> voice(m).equals(l.who())).findFirst().map(Entity::getId).orElseGet(() -> switch (l.who()) {
            case "arbiter" -> p.level().players().stream().filter(o -> o.distanceTo(p) < 30.0 && dev.halo3mc.HaloSpartanMode.who(o) == dev.halo3mc.HaloSpartanMode.Appearance.ARBITER)
                    .min(Comparator.comparingDouble(o -> o.distanceTo(p))).map(Entity::getId).orElse(Talk.LEFT_OUT);
            case "chief", "cortana" -> Talk.NOBODY;
            default -> Talk.LEFT_OUT;
        });
    }

    /** Those on his side near him who have something to say. */
    private static List<HaloMobEntity> friends(ServerPlayer p) {
        return p.level().getEntitiesOfClass(HaloMobEntity.class, p.getBoundingBox().inflate(16.0, 8.0, 16.0), m -> m.isAlive() && m.team() == Team.UNSC && !voice(m).isEmpty());
    }

    private static boolean elite(String voice) {
        return voice.equals("orna") || voice.equals("kesh") || voice.equals("arbiter");
    }

    /** Whose voice of the story somebody has, or empty. */
    static String voice(HaloMobEntity m) {
        String id = m.faction().id();
        boolean odd = (m.getUUID().getLeastSignificantBits() & 1) != 0;
        return switch (id) {
            case "marine_sgt" -> "vance";
            case "marine", "odst" -> odd ? "dunn" : "ruiz";
            case "grunt", "grunt_major", "grunt_heavy", "grunt_ultra" -> odd ? "yaptik" : "flup";
            case "arbiter" -> "arbiter";
            case "elite_major", "elite_specops_commander" -> m.team() == Team.UNSC ? "orna" : "";
            default -> id.startsWith("brute") ? "gorvane" : id.startsWith("elite") && m.team() == Team.UNSC ? "kesh" : "";
        };
    }

    /** Somebody near with a voice, for trying things out. */
    static int voice(ServerPlayer p, String who) {
        return p.level().getEntitiesOfClass(HaloMobEntity.class, p.getBoundingBox().inflate(24.0), m -> voice(m).equals(who)).stream()
                .min(Comparator.comparingDouble(m -> m.distanceTo(p))).map(Entity::getId).orElse(Talk.NOBODY);
    }

    /** The Elites who fight on his side. */
    private static boolean elites(Story story, ServerPlayer p, Eyes eyes, List<Entity> around, long now) {
        if (now < eyes.elites) {
            return false;
        }
        List<HaloMobEntity> near = friends(p).stream().filter(m -> elite(voice(m))).toList();
        List<String> all = near.stream().map(Moments::voice).distinct().toList();
        if (all.isEmpty()) {
            return false;
        }
        ServerLevel level = p.level();
        var voices = voices(p, near);
        eyes.elites = now + 40 * SECOND + p.getRandom().nextInt(600);
        if (all.contains("arbiter") && story.once(p, "e_arbiter", Rank.STORY, voices) || all.contains("orna") && all.contains("kesh") && story.once(p, "e_meet", Rank.STORY, voices)) {
            return true;
        }
        String scene = all.equals(List.of("arbiter")) ? "e_ask" : level.isDarkOutside() && p.getRandom().nextBoolean() ? "e_night"
                : around.stream().anyMatch(e -> e.getType() == EntityTypes.VILLAGER && e.distanceTo(p) < 24.0) ? "e_villager" : indoors(level, p.blockPosition()) ? "e_house"
                : all.contains("arbiter") && p.getRandom().nextInt(3) == 0 ? "e_ask" : "e_talk";
        return story.some(p, scene, Rank.FIGHT, scene.equals("e_talk") ? 60 * SECOND : 12 * MINUTE, voices);
    }

    private static boolean marines(Story story, ServerPlayer p, Eyes eyes, List<Entity> around, long now) {
        if (now < eyes.marines) {
            return false;
        }
        List<HaloMobEntity> near = around.stream().filter(e -> e instanceof HaloMobEntity m && m.team() == Team.UNSC && m.distanceTo(p) < 13.0 && !voice(m).isEmpty()).map(HaloMobEntity.class::cast).toList();
        if (near.isEmpty()) {
            return false;
        }
        ServerLevel level = p.level();
        BlockPos at = near.getFirst().blockPosition();
        String scene = Story.isChief(p) && !story.knows(p, "m_chief") ? "m_chief" : near.stream().anyMatch(m -> m.getVehicle() != null && m.getVehicle() == p.getVehicle()) ? "m_ride"
                : around.stream().anyMatch(type(EntityTypes.CREEPER)::test) ? "m_creeper" : around.stream().anyMatch(e -> e instanceof HaloScarab) ? "m_scarab"
                : level.isDarkOutside() ? "m_night" : around.stream().anyMatch(e -> e.getType() == EntityTypes.VILLAGER && e.distanceTo(p) < 24.0) ? "m_villager"
                : around.stream().anyMatch(e -> (e.getType() == EntityTypes.COW || e.getType() == EntityTypes.PIG || e.getType() == EntityTypes.SHEEP) && e.distanceTo(p) < 18.0) ? "m_cow"
                : lies(level, at, s -> s.is(BlockTags.SAND) || s.is(Blocks.GRAVEL)) ? "m_sand" : lies(level, at, s -> s.is(BlockTags.CAMPFIRES) || s.is(Blocks.FURNACE)) ? "m_food"
                : indoors(level, p.blockPosition()) ? "m_house" : p.getRandom().nextInt(3) == 0 ? "m_tree" : "m_arrive";
        boolean first = story.note(p, scene);
        eyes.marines = now + (first ? 40 * SECOND : 150 * SECOND) + p.getRandom().nextInt(600);
        return story.some(p, scene, first ? Rank.FIRST : Rank.FIGHT, 12 * MINUTE, voices(p, near));
    }

    private static boolean lies(ServerLevel level, BlockPos at, Predicate<net.minecraft.world.level.block.state.BlockState> what) {
        for (BlockPos b : BlockPos.betweenClosed(at.offset(-4, -2, -4), at.offset(4, 1, 4))) {
            if (what.test(level.getBlockState(b))) {
                return true;
            }
        }
        return false;
    }

    /** Those who do not know that he is there talk among themselves. */
    private static boolean covenant(Story story, ServerPlayer p, Eyes eyes, List<Entity> around, long now) {
        if (now < eyes.grunts) {
            return false;
        }
        List<HaloMobEntity> near = around.stream().filter(e -> e instanceof HaloMobEntity m && m.team() == Team.COVENANT && m.getTarget() == null && m.distanceTo(p) < 30.0 && !voice(m).isEmpty())
                .map(HaloMobEntity.class::cast).toList();
        List<HaloMobEntity> small = near.stream().filter(m -> !voice(m).equals("gorvane")).toList();
        if (near.isEmpty()) {
            return false;
        }
        eyes.grunts = now + 45 * SECOND + p.getRandom().nextInt(600);
        if (small.size() >= 2 && p.getRandom().nextInt(3) > 0) {
            String scene = around.stream().anyMatch(e -> e.getType() == EntityTypes.CREEPER && small.getFirst().distanceTo(e) < 16.0) ? "g_creeper" : p.level().isDarkOutside() && p.getRandom().nextBoolean() ? "g_night" : "g_talk";
            return story.some(p, scene, Rank.FIGHT, 30 * SECOND, two(small));
        }
        return near.size() > small.size() && story.some(p, "b_talk", Rank.FIGHT, 2 * MINUTE, voices(p, near));
    }

    // ------------------------------------------------------------------ news of the war

    /**
     * What the visor tells about a place is worth a word as well.
     *
     * @param kind  what kind of place it is, or empty
     * @param enemy whether somebody else holds it
     */
    public static void heard(ServerPlayer p, String news, String kind, boolean enemy) {
        if (!Story.hears(p)) {
            return;
        }
        Story story = Story.of(p.level().getServer());
        switch (news) {
            case "found" -> {
                String scene = "new_" + kind;
                if (!enemy && !kind.equals("drop") || Script.scene(scene) == null || story.since("radio") >= 0 && story.once(p, scene, Rank.FIRST)) {
                    return;
                }
                if (enemy) {
                    story.some(p, "see_base", Rank.FIGHT, 4 * MINUTE);
                }
            }
            case "captured" -> {
                Plot.taken(story, p);
                if (!story.once(p, "firstbase", Rank.STORY)) {
                    story.some(p, "taken", Rank.FIRST, 2 * MINUTE);
                }
            }
            case "cleared" -> {
                if (kind.equals("battery")) {
                    story.some(p, "gun_dead", Rank.FIRST, 10 * MINUTE);
                }
            }
            case "rescued" -> story.some(p, "saved", Rank.FIRST, 10 * MINUTE);
            case "attack" -> story.some(p, "under_attack", Rank.FIRST, 3 * MINUTE);
            case "held" -> story.some(p, "base_held", Rank.FIRST, 3 * MINUTE);
            case "lost" -> story.some(p, "base_lost", Rank.FIRST, 3 * MINUTE);
            case "called", "supplied" -> story.some(p, "air", Rank.FIGHT, 4 * MINUTE);
            case "scarab" -> story.some(p, "scarab_warning", Rank.FIRST, 10 * MINUTE);
            case "scarab_down" -> story.some(p, "scarab_dead", Rank.FIRST, 5 * MINUTE);
            default -> { }
        }
    }
}
