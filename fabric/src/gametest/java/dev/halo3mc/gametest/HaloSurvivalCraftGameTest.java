package dev.halo3mc.gametest;

import com.google.gson.JsonObject;
import dev.halo3mc.HaloComponents;
import dev.halo3mc.combat.HaloEquipment;
import dev.halo3mc.combat.HaloWeaponItem;
import dev.halo3mc.combat.HaloWeapons;
import net.fabricmc.fabric.api.gametest.v1.GameTest;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import net.minecraft.resources.ResourceKey;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.inventory.ContainerInput;
import net.minecraft.world.inventory.ContainerLevelAccess;
import net.minecraft.world.inventory.CraftingMenu;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.CraftingRecipe;
import net.minecraft.world.item.crafting.Recipe;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.Vec3;

import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** Making guns the way a player does: the recipes are there, a real table takes them, and what comes out is loaded. */
public class HaloSurvivalCraftGameTest {
    private static final String EMPTY = "fabric-gametest-api-v1:empty";

    private static ResourceKey<Recipe<?>> recipeKey(String id) {
        return ResourceKey.create(Registries.RECIPE, Identifier.fromNamespaceAndPath("halo3mc", id));
    }

    private static ResourceKey<Recipe<?>> vanillaKey(String id) {
        return ResourceKey.create(Registries.RECIPE, Identifier.parse("minecraft:" + id));
    }

    /** The Halo blocks to build with, and what each is made of besides its own way. */
    private static final List<String> BLOCKS = List.of(
            "ancient_bark", "coastal_concrete_from_light_gray_concrete", "coastal_plaster_from_white_concrete", "coastal_sand", "factory_panel_from_steel_beam",
            "flood_flesh", "flood_growth", "floor_plate_from_steel_beam", "forerunner_base_floor_from_forerunner_metal", "forerunner_dark_plate_from_forerunner_metal",
            "forerunner_floor_from_forerunner_metal", "forerunner_metal", "forerunner_panel_from_forerunner_metal", "forerunner_plate_from_forerunner_metal",
            "forerunner_rail_from_forerunner_metal", "forerunner_ramp_from_forerunner_metal", "forerunner_wall_from_forerunner_metal", "red_steel",
            "rusty_steel", "steel_beam", "unsc_boilerplate_from_unsc_metal_wall", "unsc_concrete_from_gray_concrete",
            "unsc_concrete_sections_from_gray_concrete", "unsc_floor_from_unsc_metal_wall", "unsc_grate_from_unsc_metal_wall", "unsc_metal_wall",
            "unsc_ramp_from_unsc_metal_wall", "unsc_wood_panel", "valley_grass", "valley_rock_from_andesite", "valley_rock_from_stone");

    /** All recipes there ought to be. */
    static Set<String> shippedRecipeIds() {
        Set<String> ids = new TreeSet<>();
        for (String gun : HaloWeapons.allWeaponIds()) {
            ids.add(gun);
            if (!gun.equals("energy_sword") && !gun.equals("gravity_hammer")) {
                ids.add(gun + "_rearm");
            }
        }
        ids.addAll(HaloWeapons.GRENADE_IDS);
        ids.addAll(HaloEquipment.IDS);
        HaloWeapons.VEHICLE_IDS.forEach(v -> ids.add(v + "_spawner"));
        BLOCKS.forEach(b -> ids.add("blocks/" + b));
        return ids;
    }

    // ------------------------------------------------------------------ cell 1

    /**
     * All bundled recipes LOAD on the live server (datapack wiring — every ingredient
     * resolves against the real registries or loading goes red), ordinary Minecraft
     * recipes are untouched (iron-pickaxe lookup still wins its own grid, bread still
     * loads), and the starter grid is found by the REAL server matcher.
     */
    @GameTest(structure = EMPTY)
    public void haloRecipesLoadAndMatchOnTheLiveServer(GameTestHelper helper) {
        ServerLevel level = (ServerLevel) helper.getLevel();
        var manager = level.getServer().getRecipeManager();

        Set<String> loaded = new TreeSet<>();
        for (RecipeHolder<?> holder : manager.getRecipes()) {
            Identifier id = holder.id().identifier();
            if (id.getNamespace().equals("halo3mc")) {
                loaded.add(id.getPath());
            }
        }
        helper.assertTrue(loaded.equals(shippedRecipeIds()),
                "the live server must load exactly the shipped halo3mc recipes — missing "
                        + shippedRecipeIds().stream().filter(r -> !loaded.contains(r)).toList()
                        + ", unexpected " + loaded
                        .stream().filter(r -> !shippedRecipeIds().contains(r)).toList());

        // The copper starter pattern, checked against the REAL server matcher with the
        // specific recipe (vanilla's own "player picked this recipe" overload — a plain
        // first-match lookup could legitimately return an overlapping vanilla recipe).
        var magnumGrid = CraftingInput.of(2, 2, List.of(
                new ItemStack(Items.COPPER_INGOT), new ItemStack(Items.STICK),
                new ItemStack(Items.COPPER_INGOT), new ItemStack(Items.COPPER_INGOT)));
        var magnumHolder = manager.byKey(recipeKey("magnum"));
        helper.assertTrue(magnumHolder.isPresent(), "the magnum build recipe must be loaded");
        var found = manager.getRecipeFor(RecipeType.CRAFTING, magnumGrid, level, recipeKey("magnum"));
        helper.assertTrue(found.isPresent() && found.get().id().equals(recipeKey("magnum")),
                "the live matcher must accept the magnum build grid, got "
                        + found.map(h -> h.id().toString()).orElse("<none>"));
        ItemStack result = found.get().value().assemble(magnumGrid);
        helper.assertTrue(result.is(HaloWeapons.get("magnum")),
                "the matched recipe must assemble the magnum");
        // The ResourceKey overload erases to Recipe<?>; the bundled build recipes are all
        // shaped (CraftingRecipe) — the cast is part of the contract, not convenience.
        CraftingRecipe magnumRecipe = (CraftingRecipe) found.get().value();
        helper.assertTrue(magnumRecipe.getRemainingItems(magnumGrid).stream()
                        .allMatch(ItemStack::isEmpty),
                "gun recipes must not leak container remainders");

        // Ordinary recipes unchanged (additive-slice control): vanilla's own lookup.
        // NOTE: CraftingInput.of trims the row/column bounding box of the non-empty
        // stacks, so this is the 3x2 pickaxe shape the shaped matcher expects.
        var pickaxeGrid = CraftingInput.of(3, 3, List.of(
                new ItemStack(Items.IRON_INGOT), new ItemStack(Items.IRON_INGOT),
                new ItemStack(Items.IRON_INGOT), ItemStack.EMPTY,
                new ItemStack(Items.STICK), ItemStack.EMPTY,
                ItemStack.EMPTY, new ItemStack(Items.STICK), ItemStack.EMPTY));
        var pickaxeHolder = manager.byKey(vanillaKey("iron_pickaxe"));
        helper.assertTrue(pickaxeHolder.isPresent(), "vanilla iron_pickaxe must be loaded");
        var pickaxe = manager.getRecipeFor(RecipeType.CRAFTING, pickaxeGrid, level,
                vanillaKey("iron_pickaxe"));
        helper.assertTrue(pickaxe.isPresent()
                        && pickaxe.get().id().equals(vanillaKey("iron_pickaxe")),
                "the ordinary iron_pickaxe recipe must still match its own grid");
        helper.assertTrue(manager.byKey(vanillaKey("bread")).isPresent(),
                "vanilla bread recipe must still be loaded");
        helper.succeed();
    }

    // ------------------------------------------------------------------ fixture

    /**
     * A genuine connected survival player (the documented real-ServerPlayer recipe:
     * placeNewPlayer over a loopback socket whose sink only listens; packets drain into
     * the kernel buffer like a client that stopped reading). Returns null and fails the
     * helper when the chain cannot come up.
     */
    private static RealPlayer bringUpRealPlayer(GameTestHelper helper, String nameTag) {
        ServerLevel level = (ServerLevel) helper.getLevel();
        var server = level.getServer();
        com.mojang.authlib.GameProfile profile = new com.mojang.authlib.GameProfile(
                java.util.UUID.randomUUID(), nameTag);
        ServerPlayer sp = new ServerPlayer(server, level, profile,
                net.minecraft.server.level.ClientInformation.createDefault());
        java.net.ServerSocket sink;
        try {
            sink = new java.net.ServerSocket(0, 16, java.net.InetAddress.getLoopbackAddress());
        } catch (java.io.IOException unavailable) {
            helper.fail("no loopback socket — the real-player chain cannot run: " + unavailable);
            return null;
        }
        net.minecraft.network.Connection conn = new net.minecraft.network.Connection(
                net.minecraft.network.protocol.PacketFlow.SERVERBOUND);
        io.netty.channel.ChannelFuture linked = net.minecraft.network.Connection.connect(
                new java.net.InetSocketAddress(java.net.InetAddress.getLoopbackAddress(),
                        sink.getLocalPort()),
                net.minecraft.server.network.EventLoopGroupHolder.remote(false), conn);
        linked.awaitUninterruptibly(5000L);
        // channelActive lands on the netty loop AFTER the connect promise completes.
        for (int settle = 0; settle < 200 && !conn.isConnected(); settle++) {
            try {
                Thread.sleep(5);
            } catch (InterruptedException interrupted) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        if (!conn.isConnected()) {
            try {
                sink.close();
            } catch (java.io.IOException ignored) {
                // nothing left to close
            }
            helper.fail("loopback connection never came up (done=" + linked.isDone()
                    + " cause=" + linked.cause() + ")");
            return null;
        }
        server.getPlayerList().placeNewPlayer(conn, sp,
                net.minecraft.server.network.CommonListenerCookie.createInitial(profile, false));
        sp.setGameMode(GameType.SURVIVAL);
        sp.setPermanentlyInvulnerable(true); // the claim is crafting, not surviving the arena
        Vec3 park = helper.absoluteVec(new Vec3(3.5, 26.5, 3.5)); // above sibling fire envelopes
        sp.setPos(park.x, park.y, park.z);
        Runnable cleanup = () -> {
            try {
                server.getPlayerList().remove(sp);
            } catch (RuntimeException ignored) {
                sp.remove(net.minecraft.world.entity.Entity.RemovalReason.DISCARDED);
            }
            try {
                conn.disconnect(Component.literal("h3mc proof done"));
            } catch (RuntimeException alreadyGone) {
                // the leave path may already have closed it
            }
            try {
                sink.close();
            } catch (java.io.IOException ignored) {
                // nothing left to close
            }
            dev.halo3mc.arms.Guns.forget(sp.getUUID());
        };
        return new RealPlayer(sp, cleanup);
    }

    private record RealPlayer(ServerPlayer player, Runnable cleanup) {
    }

    private static CraftingMenu openTable(GameTestHelper helper, ServerPlayer player) {
        BlockPos tableHere = BlockPos.containing(helper.absoluteVec(new Vec3(2.5, 1.0, 2.5)));
        return new CraftingMenu(1, player.getInventory(),
                ContainerLevelAccess.create(helper.getLevel(), tableHere));
    }

    /** Put a row-major grid (nulls empty) into the table slots and run vanilla's refresh. */
    private static void fillGrid(CraftingMenu menu, ItemStack... grid9) {
        for (int i = 0; i < 9; i++) {
            ItemStack stack = i < grid9.length ? grid9[i] : null;
            menu.getSlot(1 + i).set(stack == null ? ItemStack.EMPTY : stack);
        }
        menu.slotsChanged(null); // vanilla update hook; CraftingMenu ignores the argument
    }

    /**
     * Shift-click the result slot through the real click path. 26.3's
     * {@code AbstractContainerMenu#clicked(slotId, buttonNum, input, player)} takes the
     * SLOT as its first argument (the state id is checked upstream in
     * {@code ServerGamePacketListenerImpl} before the same call), so the fixture passes
     * the result slot index; the carried-predicted stack mirrors what the client's local
     * prediction has already set before the click packet goes out.
     */
    private static void takeResult(CraftingMenu menu, ServerPlayer player) {
        ItemStack predicted = menu.getSlot(0).getItem().copy();
        if (predicted.isEmpty()) {
            predicted = new ItemStack(HaloWeapons.get("magnum")); // never set; shape only
        }
        player.containerMenu = menu; // the prediction lives on the player's open menu
        menu.setCarried(predicted);
        menu.clicked(0, 0, ContainerInput.QUICK_MOVE, player);
        menu.setCarried(ItemStack.EMPTY);
    }

    private static ItemStack heldWeapon(ServerPlayer player, String weaponId) {
        net.minecraft.world.item.Item item = HaloWeapons.get(weaponId);
        for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) {
            ItemStack stack = player.getInventory().getItem(slot);
            if (stack.is(item)) {
                return stack;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ cell 2

    /**
     * A REAL connected survival player crafts the copper starter and the iron-tier MA5C
     * through the genuine {@link CraftingMenu} table flow (result slot appears, shift-click
     * consumes exactly the pattern and lands the gun), every fresh craft arrives FULL from
     * Halo's files, and the workbench rearm (gun + one iron) refills a gun whose finite
     * reserve was spent — the survival ammo loop with no commands.
     */
    @GameTest(structure = EMPTY, maxTicks = 400)
    public void realPlayerCraftsRearsAndReloadsInSurvival(GameTestHelper helper) {
        RealPlayer fixture = bringUpRealPlayer(helper, "h3mcCraftProof");
        if (fixture == null) {
            return; // helper already failed
        }
        ServerPlayer sp = fixture.player();
        Runnable cleanup = fixture.cleanup();
        ServerLevel level = (ServerLevel) helper.getLevel();
        helper.runAfterDelay(2, () -> {
            try {
                craftRearmReloadPhase(helper, level, sp);
            } finally {
                cleanup.run();
            }
        });
    }

    private static void craftRearmReloadPhase(GameTestHelper helper, ServerLevel level,
                                              ServerPlayer sp) {
        StringBuilder setup = new StringBuilder();
        for (int slot = 0; slot < sp.getInventory().getContainerSize(); slot++) {
            ItemStack stack = sp.getInventory().getItem(slot);
            if (!stack.isEmpty()) {
                setup.append(slot).append('=').append(stack).append(' ');
            }
        }
        // Only what he makes here counts.
        sp.getInventory().clearContent();
        CraftingMenu menu = openTable(helper, sp);

        // Starter tier: M6G = ["C","C","S"] (one column), crafted on the real table.
        // Ingredients are the ordinary day-one copper/stick haul (fixture stands in for
        // mining + furnace; the ACQUISITION claim is the recipe flow itself).
        fillGrid(menu,
                new ItemStack(Items.COPPER_INGOT), new ItemStack(Items.STICK), null,
                new ItemStack(Items.COPPER_INGOT), new ItemStack(Items.COPPER_INGOT));
        if (!menu.getSlot(0).getItem().is(HaloWeapons.get("magnum"))) {
            helper.fail("the copper-tier magnum pattern must yield the gun, got "
                    + menu.getSlot(0).getItem());
            return;
        }
        takeResult(menu, sp);
        ItemStack magnum = heldWeapon(sp, "magnum");
        if (magnum == null) {
            StringBuilder pack = new StringBuilder();
            for (int slot = 0; slot < sp.getInventory().getContainerSize(); slot++) {
                ItemStack stack = sp.getInventory().getItem(slot);
                if (!stack.isEmpty()) {
                    pack.append(slot).append('=').append(stack).append(' ');
                }
            }
            StringBuilder grid = new StringBuilder();
            for (int i = 1; i <= 9; i++) {
                grid.append(menu.getSlot(i).getItem()).append(' ');
            }
            helper.fail("the crafted magnum must land in the player's inventory — pack["
                    + pack + "] grid[" + grid + "] result=" + menu.getSlot(0).getItem()
                    + "] setupPack[" + setup + "]");
            return;
        }
        // Read the state the way the MOD's own firing/reload code does (getOrDefault
        // over the item default): a fresh crafting stack carries no explicit patch, and
        // HaloWeaponItem's default is the full magazine, and that is all there is to it.
        HaloWeaponItem magnumItem = (HaloWeaponItem) magnum.getItem();
        HaloComponents.WeaponState freshMag =
                magnum.getOrDefault(HaloComponents.WEAPON_STATE, magnumItem.defaultState());
        int magFull = magnumItem.gun().magazine().loaded;
        if (freshMag == null || freshMag.ammo() != magFull
                || freshMag.reserve() < magFull) {
            helper.fail("a fresh craft must be full, got " + freshMag);
            return;
        }
        boolean magnumGridClear = true;
        for (int i = 1; i <= 9; i++) {
            magnumGridClear &= menu.getSlot(i).getItem().isEmpty();
        }
        if (!magnumGridClear) {
            helper.fail("the table consumed exactly the magnum pattern (grid must be empty)");
            return;
        }

        // Iron tier: MA5C (["IC","IS"] = 2 iron + 1 copper + 1 stick). One spare iron stays
        // in the pack: the rearm below must spend only the GRID's iron, never the pack's.
        sp.getInventory().add(new ItemStack(Items.IRON_INGOT, 2));
        fillGrid(menu,
                new ItemStack(Items.IRON_INGOT), new ItemStack(Items.COPPER_INGOT), null,
                new ItemStack(Items.IRON_INGOT), new ItemStack(Items.STICK), null);
        if (!menu.getSlot(0).getItem().is(HaloWeapons.get("assault_rifle"))) {
            helper.fail("the iron-tier assault rifle pattern must yield the gun, got "
                    + menu.getSlot(0).getItem());
            return;
        }
        takeResult(menu, sp);
        ItemStack ar = heldWeapon(sp, "assault_rifle");
        if (ar == null) {
            helper.fail("the crafted assault rifle must land in the inventory");
            return;
        }
        int arFull = ((HaloWeaponItem) ar.getItem()).gun().magazine().loaded;

        // Spend the whole reserve (fixture write; the firing drain itself is proven by
        // the SWF/step gates): dry survival gun -> reload refuses.
        ar.set(HaloComponents.WEAPON_STATE, new HaloComponents.WeaponState(0, 0, 0f, 0));
        if (reload(sp, ar)) {
            helper.fail("a survival gun with zero reserve must refuse to reload");
            return;
        }

        // Workbench rearm: gun + one iron -> full gun (vanilla crafting yields a fresh
        // stack; HaloWeaponItem.components() refills it from Halo's files; heat/latch clear).
        ItemStack dry = ar.copy();
        for (int slot = 0; slot < sp.getInventory().getContainerSize(); slot++) {
            if (sp.getInventory().getItem(slot) == ar) {
                sp.getInventory().setItem(slot, ItemStack.EMPTY); // the table takes it out
                break;
            }
        }
        int ironBefore = sp.getInventory().countItem(Items.IRON_INGOT);
        fillGrid(menu, dry, new ItemStack(Items.IRON_INGOT));
        if (!menu.getSlot(0).getItem().is(HaloWeapons.get("assault_rifle"))) {
            helper.fail("gun + one iron must offer the rearm recipe on the real table");
            return;
        }
        takeResult(menu, sp);
        ItemStack rearmed = heldWeapon(sp, "assault_rifle");
        HaloComponents.WeaponState full = rearmed == null ? null
                : rearmed.getOrDefault(HaloComponents.WEAPON_STATE,
                        ((HaloWeaponItem) rearmed.getItem()).defaultState());
        if (full == null || full.ammo() != arFull
                || full.reserve() < ((HaloWeaponItem) ar.getItem()).gun().magazine().spare) {
            helper.fail("the rearm must restore the full magazine + reserve, got " + full);
            return;
        }
        if (sp.getInventory().countItem(Items.IRON_INGOT) != ironBefore) {
            helper.fail("the rearm's one iron came from the grid, not the pack");
            return;
        }

        // Spend one round and reload on the real stack: the normal R path accepts again
        // and arms the authored countdown (finishReload arithmetic = step gates).
        rearmed.set(HaloComponents.WEAPON_STATE,
                new HaloComponents.WeaponState(arFull - 1, full.reserve(), 0f, 0));
        if (!reload(sp, rearmed)) {
            helper.fail("reload must be accepted again after the rearm refilled the reserve");
            return;
        }
        HaloComponents.WeaponState reloading = rearmed.get(HaloComponents.WEAPON_STATE);
        if (reloading == null || reloading.reloadTicks() <= 0) {
            helper.fail("the accepted reload must arm its authored countdown, got " + reloading);
            return;
        }
        helper.succeed();
    }

    // ------------------------------------------------------------------ cell 3

    /**
     * Recipe-book discovery on a REAL connected survival player: holding a tier's key
     * material fires vanilla's own {@code inventory_changed} trigger, the bundled
     * advancement completes and its reward grants the recipe into the book, and HIGHER
     * tiers stay locked until their own milestone. Holding a gun reveals its rearm line.
     * No {@code /recipe}, no creative, no grants (the harness-inherited pack is cleared
     * and any login-completed bundled advancement is revoked first). Each check pairs
     * the two halves of
     * the real gate: the bundled advancement's completion in the player's ledger AND the
     * recipe in {@code ServerRecipeBook} — {@code handlePlaceRecipe} grants a book click
     * only for recipes the book knows, so the pair IS what the player can craft. The
     * key materials are read from the shipped advancement JSONs themselves, and the
     * end-to-end CRAFT of a discovered recipe is cell 2's job.
     */
    @GameTest(structure = EMPTY, maxTicks = 400)
    public void survivalRecipeBookUnlocksFollowTierMilestones(GameTestHelper helper) {
        RealPlayer fixture = bringUpRealPlayer(helper, "h3mcBookProof");
        if (fixture == null) {
            return; // helper already failed
        }
        helper.runAfterDelay(2, () ->
                discoveryPhase(helper, fixture.player(), fixture.cleanup(), 0));
    }

    /**
     * The shipped advancement JSON, read from the SAME classloader resource the server
     * loads datapacks from — so the tier expectations below are the shipped artifact,
     * not a table copied into the fixture.
     */
    private static JsonObject shippedAdvancement(String recipeId) {
        try (var in = HaloSurvivalCraftGameTest.class.getClassLoader().getResourceAsStream(
                "data/halo3mc/advancement/recipes/equipment/" + recipeId + ".json")) {
            if (in == null) {
                throw new IllegalStateException("bundled advancement missing for " + recipeId);
            }
            return com.google.gson.JsonParser.parseReader(
                    new java.io.InputStreamReader(in, java.nio.charset.StandardCharsets.UTF_8))
                    .getAsJsonObject();
        } catch (java.io.IOException unreadable) {
            throw new IllegalStateException(unreadable);
        }
    }

    /** The recipe's bundled unlock advancement, read straight from the datapack manager. */
    private static net.minecraft.advancements.AdvancementHolder advancementKey(
            ServerPlayer sp, String recipeId) {
        var loaded = sp.level().getServer().getAdvancements()
                .get(Identifier.fromNamespaceAndPath("halo3mc",
                        "recipes/equipment/" + recipeId));
        if (loaded == null) {
            throw new IllegalStateException("bundled advancement not loaded: " + recipeId);
        }
        return loaded;
    }

    /** True iff the player's ledger shows that advancement completed. */
    private static boolean advancementDone(ServerPlayer sp, String recipeId) {
        var progress = sp.getAdvancements()
                .getOrStartProgress(advancementKey(sp, recipeId));
        return progress.isDone();
    }

    /** The exact vanilla material the recipe's shipped advancement gates discovery on. */
    private static ItemStack keyMaterial(String recipeId) {
        for (var entry : shippedAdvancement(recipeId).getAsJsonObject("criteria").entrySet()) {
            var criterion = entry.getValue().getAsJsonObject();
            if (!"minecraft:inventory_changed".equals(criterion.get("trigger").getAsString())) {
                continue;
            }
            String item = criterion.getAsJsonObject("conditions").getAsJsonArray("items")
                    .get(0).getAsJsonObject().get("items").getAsString();
            return new ItemStack(BuiltInRegistries.ITEM.getValueOrThrow(
                    ResourceKey.create(Registries.ITEM, Identifier.parse(item))));
        }
        throw new IllegalStateException("no inventory_changed gate on " + recipeId);
    }

    /**
     * The recipes the book KNOWS ({@code ServerRecipeBook#pack}; its {@code known} set is
     * exactly what {@code contains} answers and what {@code handlePlaceRecipe} gates a
     * book click on). Vanilla keeps it protected with no accessor — this walks the one
     * public snapshot method instead of restating the fixture's own bookkeeping.
     */
    @SuppressWarnings("unchecked")
    private static java.util.Collection<ResourceKey<Recipe<?>>> knownRecipes(ServerPlayer sp) {
        try {
            for (var method : sp.getRecipeBook().getClass().getMethods()) {
                if (!method.getName().equals("pack") || method.getParameterCount() != 0) {
                    continue;
                }
                var packed = method.invoke(sp.getRecipeBook());
                for (var field : packed.getClass().getDeclaredFields()) {
                    if (field.getName().equals("known")) {
                        field.setAccessible(true);
                        return (java.util.Collection<ResourceKey<Recipe<?>>>) field.get(packed);
                    }
                }
            }
            throw new IllegalStateException("ServerRecipeBook.pack()/known not found");
        } catch (ReflectiveOperationException broken) {
            throw new IllegalStateException(broken);
        }
    }

    /** The book KNOWS the recipe (the set vanilla's {@code handlePlaceRecipe} gates a
     *  book click on). */
    private static boolean bookKnown(ServerPlayer sp, String recipeId) {
        return knownRecipes(sp).contains(recipeKey(recipeId));
    }

    /** The full discovery fact: advancement completed AND the book knows the recipe —
     *  {@code ServerGamePacketListenerImpl#handlePlaceRecipe} grants a book click only
     *  for recipes the book knows, so this pair IS what the client can craft. */
    private static boolean discovered(ServerPlayer sp, String recipeId) {
        return advancementDone(sp, recipeId) && bookKnown(sp, recipeId);
    }

    private static void discoveryPhase(GameTestHelper helper, ServerPlayer sp,
                                       Runnable cleanup, int step) {
        java.util.function.Consumer<String> fail = msg -> {
            cleanup.run();
            helper.fail(msg);
        };
        switch (step) {
            case 0 -> {
                if (sp.isCreative()) {
                    fail.accept("the discovery player must be in survival for the claim");
                    return;
                }
                // Fixture hygiene: the loopback ServerPlayer inherits this harness's
                // inventory (a gun + grenades), and an inherited gun LEGITIMATELY
                // completes the hold-the-gun rearm advancement at login (
                // completedCriteria=[has_hold_gun]). The milestone claim is about a
                // player carrying none of the gear, so normalise first: empty the pack,
                // revoke any bundled advancement a login-time trigger already completed,
                // and drop its recipe rewards from the book. Discovery then happens only
                // through natural triggers on materials the phases below actually pick
                // up — still no /recipe, no creative, no grants.
                sp.getInventory().clearContent();
                for (var holder : sp.level().getServer().getAdvancements()
                        .getAllAdvancements()) {
                    if (!"halo3mc".equals(holder.id().getNamespace())) {
                        continue;
                    }
                    var done = new java.util.ArrayList<String>();
                    sp.getAdvancements().getOrStartProgress(holder)
                            .getCompletedCriteria().forEach(done::add);
                    for (String criterion : done) {
                        sp.getAdvancements().revoke(holder, criterion);
                    }
                    for (var recipe : holder.value().rewards().recipes()) {
                        sp.getRecipeBook().remove(recipe);
                    }
                }
                if (bookKnown(sp, "magnum") || bookKnown(sp, "assault_rifle")
                        || bookKnown(sp, "spartan_laser")
                        || bookKnown(sp, "sentinel_beam")) {
                    fail.accept("a fresh survival player must start with none of the"
                            + " Halo recipes");
                    return;
                }
                if (bookKnown(sp, "assault_rifle")) {
                    fail.accept("the real recipe-book path must refuse everything for a"
                            + " fresh survival player");
                    return;
                }
                sp.getInventory().add(keyMaterial("magnum"));
                helper.runAfterDelay(2, () -> discoveryPhase(helper, sp, cleanup, 1));
            }
            case 1 -> {
                if (!discovered(sp, "magnum")) {
                    fail.accept("holding copper must reveal the copper starter tier (magnum)"
                            + " via the bundled advancement — no recipe grant, no commands");
                    return;
                }
                if (discovered(sp, "assault_rifle")) {
                    fail.accept("iron-tier recipes must NOT be unlocked by copper alone");
                    return;
                }
                sp.getInventory().add(keyMaterial("assault_rifle"));
                sp.getInventory().add(keyMaterial("magnum"));
                helper.runAfterDelay(2, () -> discoveryPhase(helper, sp, cleanup, 2));
            }
            case 2 -> {
                if (!discovered(sp, "assault_rifle")) {
                    fail.accept("holding iron must reveal the iron-tier UNSC core"
                            + " (assault rifle)");
                    return;
                }
                if (bookKnown(sp, "spartan_laser") || bookKnown(sp, "sentinel_beam")) {
                    fail.accept("netherite- and End-tier recipes must NOT be unlocked by iron");
                    return;
                }
                if (bookKnown(sp, "assault_rifle_rearm")) {
                    var progress = sp.getAdvancements()
                            .getOrStartProgress(advancementKey(sp, "assault_rifle_rearm"));
                    var completed = new java.util.ArrayList<String>();
                    progress.getCompletedCriteria().forEach(completed::add);
                    fail.accept("the rearm line must wait for the gun itself — done="
                            + progress.isDone() + " completedCriteria=" + completed);
                    return;
                }
                sp.getInventory().add(new ItemStack(HaloWeapons.get("assault_rifle")));
                helper.runAfterDelay(2, () -> discoveryPhase(helper, sp, cleanup, 3));
            }
            case 3 -> {
                if (!discovered(sp, "assault_rifle_rearm")) {
                    fail.accept("holding the gun must reveal its rearm recipe (workbench"
                            + " resupply must be discoverable from the gun itself)");
                    return;
                }
                sp.getInventory().add(keyMaterial("spartan_laser"));
                helper.runAfterDelay(2, () -> discoveryPhase(helper, sp, cleanup, 4));
            }
            case 4 -> {
                if (!discovered(sp, "spartan_laser")) {
                    fail.accept("netherite must reveal the heavy tier (spartan laser)");
                    return;
                }
                if (bookKnown(sp, "sentinel_beam")) {
                    fail.accept("the Forerunner gate must wait for the End (end rod)");
                    return;
                }
                sp.getInventory().add(keyMaterial("sentinel_beam"));
                helper.runAfterDelay(2, () -> discoveryPhase(helper, sp, cleanup, 5));
            }
            case 5 -> {
                if (!discovered(sp, "sentinel_beam")) {
                    fail.accept("an end rod must reveal the End-tier Sentinel Beam");
                    return;
                }
                cleanup.run();
                helper.succeed();
            }
            default -> fail.accept("unreachable step " + step);
        }
    }

    /** The player takes a gun into his hand and presses reload. */
    private static boolean reload(ServerPlayer player, ItemStack gun) {
        player.setItemInHand(net.minecraft.world.InteractionHand.MAIN_HAND, gun);
        return dev.halo3mc.arms.Guns.startReload(player, false);
    }
}
