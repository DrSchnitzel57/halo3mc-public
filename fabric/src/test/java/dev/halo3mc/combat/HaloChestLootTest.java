package dev.halo3mc.combat;

import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import net.minecraft.SharedConstants;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.storage.loot.LootContext;
import net.minecraft.world.level.storage.loot.LootParams;
import net.minecraft.world.level.storage.loot.LootPool;
import net.minecraft.world.level.storage.loot.LootTable;
import net.minecraft.world.level.storage.loot.entries.EmptyLootItem;
import net.minecraft.world.level.storage.loot.entries.LootItem;
import net.minecraft.world.level.storage.loot.entries.LootPoolEntryContainer;
import net.minecraft.world.level.storage.loot.parameters.LootContextParamSets;
import net.minecraft.world.level.storage.loot.providers.number.ints.ConstantValue;

import dev.halo3mc.HaloComponents;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Now and then a heavy gun lies in a chest, loaded, and nothing else about Minecraft's chests changes. Things that are
 * not registered here are stood in for by Minecraft's own ({@link #STUBS}).
 */
class HaloChestLootTest {

    static {
        // A plain JUnit JVM never runs the game's boot sequence; the loot
        // classes need the vanilla registries bootstrapped (same call the
        // dedicated server makes before it touches a registry). bootStrap()
        // freezes the built-in registries at the end; the Fabric loader keeps
        // them open for mods in the real game, so this JVM opens the
        // data-component registry just long enough for HaloComponents' static
        // registration (WEAPON_STATE, OVERHEAT_LATCH), then re-freezes.
        SharedConstants.tryDetectVersion();
        net.minecraft.server.Bootstrap.bootStrap();
        setRegistryFrozen(net.minecraft.core.registries.BuiltInRegistries.DATA_COMPONENT_TYPE,
                false);
        HaloComponents.WEAPON_STATE.getClass(); // force HaloComponents.<clinit>
        setRegistryFrozen(net.minecraft.core.registries.BuiltInRegistries.DATA_COMPONENT_TYPE,
                true);
        // Same step the real server runs on resource reload
        // (ReloadableServerResources): bake+bind the pending default component
        // maps, without which every ItemStack construction fails "Components
        // not bound yet". The WORLD lookup is sufficient here — and necessary
        // order-independence: createReloadableLookup() additionally runs the
        // DATALOADER entity-loot validation over the live built-in registries,
        // which HaloCommandsSuggestionTest pollutes with mod entities (warthog
        // has no datagen loot table), so a shared suite JVM would fail on
        // class ORDER rather than on this contract.
        var lookup = net.minecraft.data.registries.VanillaRegistries.createWorldLookup();
        for (var pending
                : net.minecraft.core.registries.BuiltInRegistries.DATA_COMPONENT_INITIALIZERS
                        .build(lookup)) {
            pending.apply();
        }
    }

    private static void setRegistryFrozen(Object registry, boolean frozen) {
        try {
            java.lang.reflect.Field f =
                    net.minecraft.core.MappedRegistry.class.getDeclaredField("frozen");
            f.setAccessible(true);
            f.setBoolean(registry, frozen);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("cannot toggle registry freeze", e);
        }
    }

    /**
     * Stand-in items for the six looted ids. Constructing a NEW Item in a JUnit
     * JVM is impossible after bootstrap (vanilla {@code Item.<init>} demands an
     * intrusive holder from the frozen built-in registry — Fabric's modular
     * registry that permits mod registration only exists in the game), so the
     * draw-path tests use distinct vanilla items per id. The draw itself is
     * item-agnostic (weights, gate, components ride any item); the real guns
     * rendering and being shootable is the live arm's job, not this test's.
     */
    private static final Map<String, Item> STUBS = Map.of(
            "rocket_launcher", Items.IRON_BLOCK,
            "spartan_laser", Items.BLAZE_ROD,
            "fuel_rod_gun", Items.MAGMA_CREAM,
            "missile_pod", Items.FIREWORK_ROCKET,
            "flamethrower", Items.BUCKET,
            "brute_shot", Items.COBBLESTONE);

    private static Item stub(String weaponId) {
        return STUBS.get(weaponId);
    }

    /** Reverse of {@link #STUBS}: drawn item -> the weapon id it stands in for. */
    private static String idFor(Item item) {
        for (var e : STUBS.entrySet()) {
            if (e.getValue() == item) {
                return e.getKey();
            }
        }
        return null;
    }

    private static LootPool productionPool() {
        return HaloChestLoot.heavyPool(HaloChestLootTest::stub);
    }

    private static LootParams emptyParams() {
        return new LootParams.Builder((net.minecraft.server.level.ServerLevel) null)
                .create(LootContextParamSets.EMPTY);
    }

    private static List<ItemStack> draw(LootTable table, long seed) {
        List<ItemStack> out = new ArrayList<>();
        // LootContext.Builder.create dereferences level.getServer() (registry
        // lookup for dynamic drops); a null level therefore cannot use it, and
        // a real ServerLevel is far too heavy for a pure draw. The direct
        // constructor seeds the RNG exactly like the container path
        // (RandomizableContainer.unpackLootTable -> same seeded context), and
        // none of these entries resolve dynamic drops, so a null resolver is
        // never touched.
        LootContext ctx;
        try {
            java.lang.reflect.Constructor<LootContext> ctor = LootContext.class
                    .getDeclaredConstructor(LootParams.class, net.minecraft.util.RandomSource.class,
                            net.minecraft.core.HolderGetter.Provider.class);
            ctor.setAccessible(true);
            ctx = ctor.newInstance(emptyParams(), net.minecraft.util.RandomSource.create(seed),
                    null);
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("cannot build a seeded loot context", e);
        }
        table.getRandomItemsRaw(ctx, out::add);
        return out;
    }

    /** A stand-in for a vanilla chest table: ordinary entries, fixed rolls. */
    private static LootPool.Builder vanillaStylePool() {
        return LootPool.lootPool()
                .setRolls(net.minecraft.core.Holder.direct(new ConstantValue(2)))
                .add(LootItem.lootTableItem(Items.IRON_SWORD).setWeight(3))
                .add(LootItem.lootTableItem(Items.BREAD).setWeight(7))
                .add(EmptyLootItem.emptyItem().setWeight(2));
    }

    /** Gate 5 by name: authorised tables exist in real 26.3 data. */
    @Test
    void chestLootRollsHeaviesOnlyInAuthorisedTables() {
        for (ResourceKey<LootTable> key : HaloChestLoot.AUTHORISED_TABLES) {
            String path = "/data/" + key.identifier().getNamespace() + "/"
                    + "loot_table/" + key.identifier().getPath() + ".json";
            try (InputStream in = HaloChestLootTest.class.getResourceAsStream(path)) {
                assertNotNull(in,
                        "authorised loot table is not real 26.3 data: " + key.identifier()
                                + " (looked for classpath " + path + ")");
            } catch (java.io.IOException e) {
                fail("unreadable loot table data for " + key.identifier() + ": " + e);
            }
        }
        // And the vetted list is exactly the plan's scope, nothing silently added:
        assertEquals(11, HaloChestLoot.AUTHORISED_TABLES.size(),
                "the vetted table list changed — widening scope is a new decision");
    }

    @Test
    void poolGatesAtPolicyChanceRollsAtMostOneGunAndSplitsWeights() {
        LootTable table = LootTable.lootTable()
                .withPool(HaloChestLoot.heavyPoolBuilder(HaloChestLootTest::stub))
                .build();

        // Structural: one entry per authored weapon, weights as authored.
        LootPool pool = productionPool();
        assertEquals(HaloChestLoot.HEAVY_WEAPONS.size() + HaloChestLoot.RARE_WEAPONS.size(),
                pool.entries.size(), "one entry per looted weapon");
        int heavies = 0;
        int rares = 0;
        for (LootPoolEntryContainer entry : pool.entries) {
            try {
                java.lang.reflect.Field w = net.minecraft.world.level.storage.loot.entries
                        .UniformContainerBase.class.getDeclaredField("weight");
                w.setAccessible(true);
                int weight = w.getInt(entry);
                if (weight == HaloChestLoot.HEAVY_WEIGHT) {
                    heavies++;
                } else if (weight == HaloChestLoot.RARE_WEIGHT) {
                    rares++;
                }
            } catch (ReflectiveOperationException e) {
                fail("cannot read entry weight: " + e);
            }
        }
        assertEquals(HaloChestLoot.HEAVY_WEAPONS.size(), heavies);
        assertEquals(HaloChestLoot.RARE_WEAPONS.size(), rares);

        // Behavioural: the gate lands in the labelled 3-5 % policy band over a
        // deterministic seed sweep, and never yields more than one gun per draw.
        int guns = 0;
        int heavyGuns = 0;
        int draws = 8000;
        for (long seed = 1; seed <= draws; seed++) {
            List<ItemStack> out = draw(table, seed);
            int gunCount = 0;
            for (ItemStack s : out) {
                if (s.has(HaloComponents.WEAPON_STATE)) {
                    gunCount++;
                    String id = idFor(s.getItem());
                    assertNotNull(id, "a WEAPON_STATE stack that is not a looted id");
                    if (HaloChestLoot.HEAVY_WEAPONS.contains(id)) {
                        heavyGuns++;
                    }
                }
            }
            assertTrue(gunCount <= 1, "seed " + seed + " drew " + gunCount
                    + " guns from one pool roll — the pool must roll at most one");
            guns += gunCount;
        }
        double rate = (double) guns / draws;
        assertTrue(rate > 0.024 && rate < 0.056,
                "heavy rate " + rate + " outside the labelled ~4% policy band (2.4-5.6%)");
        double heavyShare = (double) heavyGuns / guns;
        assertTrue(heavyShare > 0.55 && heavyShare < 0.75,
                "heavy share " + heavyShare + " away from the authored "
                        + HaloChestLoot.HEAVY_WEIGHT + "/" + HaloChestLoot.RARE_WEIGHT
                        + " split");
    }

    @Test
    void poolAttachmentKeepsVanillaOutputByteIdenticalPerSeed() {
        LootTable vanillaOnly = LootTable.lootTable().withPool(vanillaStylePool()).build();
        LootTable withHalo = LootTable.lootTable()
                .withPool(vanillaStylePool())
                .withPool(HaloChestLoot.heavyPoolBuilder(HaloChestLootTest::stub))
                .build();
        for (long seed = 1; seed <= 500; seed++) {
            List<ItemStack> base = draw(vanillaOnly, seed);
            List<ItemStack> merged = draw(withHalo, seed);
            List<ItemStack> vanillaPart = new ArrayList<>();
            int guns = 0;
            for (ItemStack s : merged) {
                if (s.has(HaloComponents.WEAPON_STATE)) {
                    guns++;
                } else {
                    vanillaPart.add(s);
                }
            }
            assertTrue(guns <= 1);
            assertEquals(base.size(), vanillaPart.size(),
                    "seed " + seed + ": the injected pool changed the vanilla draw");
            for (int i = 0; i < base.size(); i++) {
                assertTrue(ItemStack.isSameItemSameComponents(base.get(i), vanillaPart.get(i)),
                        "seed " + seed + " entry " + i + " differs with the pool attached");
            }
        }
    }

    @Test
    void unlistedTablesRollExactlyAsBeforeTheModifier() {
        LootTable.Builder unlisted = LootTable.lootTable().withPool(vanillaStylePool());
        LootTable.Builder listed = LootTable.lootTable().withPool(vanillaStylePool());
        HaloChestLoot.modify(ResourceKey.create(Registries.LOOT_TABLE,
                Identifier.fromNamespaceAndPath("minecraft", "chests/village/village_plains_house")),
                unlisted, null, null);
        HaloChestLoot.modify(HaloChestLoot.AUTHORISED_TABLES.iterator().next(),
                listed, null, null);
        LootTable untouched = unlisted.build();
        LootTable grown = listed.build();
        // The unlisted key left the builder exactly as it was — same rolls,
        // per seed, byte-identical (an unlisted table gained no behaviour).
        for (long seed = 1; seed <= 400; seed++) {
            assertTrue(sameLists(draw(vanillaOnlyRef(), seed), draw(untouched, seed)),
                    "an unlisted table gained behaviour — seed " + seed);
        }
        // The authorised key gained exactly one pool. Its entries resolve only
        // when the real item registry is live (in a JUnit JVM ITEMS is empty
        // until the mod registers it), so the shape check here is the pool
        // count; entry content is pinned by the resolver-parameterised tests
        // above, and the real registry arm is the live chest probe's job.
        assertEquals(1, poolCount(untouched));
        assertEquals(2, poolCount(grown), "an authorised table must gain exactly one pool");
    }

    private static int poolCount(LootTable table) {
        try {
            java.lang.reflect.Field f = LootTable.class.getDeclaredField("pools");
            f.setAccessible(true);
            return ((List<?>) f.get(table)).size();
        } catch (ReflectiveOperationException e) {
            throw new AssertionError("cannot read LootTable.pools", e);
        }
    }

    private static LootTable vanillaOnlyRef() {
        return LootTable.lootTable().withPool(vanillaStylePool()).build();
    }

    @Test
    void sameSeedDrawsTheSameListTwice() {
        LootTable table = LootTable.lootTable()
                .withPool(vanillaStylePool())
                .withPool(HaloChestLoot.heavyPoolBuilder(HaloChestLootTest::stub))
                .build();
        for (long seed : new long[]{7L, 12345L, 987654321L, Long.MAX_VALUE - 1}) {
            assertTrue(sameLists(draw(table, seed), draw(table, seed)),
                    "seed " + seed + " re-rolled differently — a chest storing its"
                            + " first-open result could not stay stable across reopens");
        }
    }

    /** 26.3 has no ItemStack.listEquals — compare stacks item+component-exactly. */
    private static boolean sameLists(List<ItemStack> a, List<ItemStack> b) {
        if (a.size() != b.size()) {
            return false;
        }
        for (int i = 0; i < a.size(); i++) {
            if (!ItemStack.isSameItemSameComponents(a.get(i), b.get(i))) {
                return false;
            }
        }
        return true;
    }
}
