package com.whileytrue.hivecraft.gametest;

import com.whileytrue.hivecraft.hive.HiveComponentBlock;
import com.whileytrue.hivecraft.hive.HiveMind;
import com.whileytrue.hivecraft.hive.HiveMindBlock;
import com.whileytrue.hivecraft.hive.HiveModule;
import com.whileytrue.hivecraft.HiveConfig;
import com.whileytrue.hivecraft.hive.HiveMindBlockEntity;
import com.whileytrue.hivecraft.hive.HiveMindBlockEntity.Offer;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.GameType;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.energy.IEnergyStorage;
import net.neoforged.neoforge.items.IItemHandler;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/**
 * Game tests for the HiveMind's blocks and items: {@code gradlew runGameTestServer} in mod/. They
 * show that everything is there and can be placed, that a right click wakes a HiveMind, that an
 * awake one makes power and offers it and its slots on every side, how a module is fitted, and that
 * in a world with teams a confirmed one is its team's and is not broken. The
 * recipes and the wired network are not tested here: the test server has none of the mods they need.
 * Only loaded by the game test server: NeoForge leaves this class alone in a normal game.
 */
@GameTestHolder("hivecraft")
@PrefixGameTestTemplate(false)
public class HiveMindTests {
    private static final BlockPos PLACE = new BlockPos(2, 2, 2);
    private static final java.util.Set<String> LOGGER_NOTE = new java.util.HashSet<>(); // the components whose recipes the test server has

    /** A recipe only a player's hand can make is found at a crafting table a player works, and nowhere else. */
    @GameTest(template = "empty", batch = "hivemind")
    public static void aComponentIsMadeByAPlayersHandAlone(GameTestHelper helper) {
        net.minecraft.world.item.crafting.ShapedRecipePattern shape = net.minecraft.world.item.crafting.ShapedRecipePattern.of(
                java.util.Map.of('A', net.minecraft.world.item.crafting.Ingredient.of(net.minecraft.world.item.Items.DIRT)), "A");
        net.minecraft.world.item.ItemStack stone = new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.STONE);
        net.minecraft.world.item.crafting.ShapedRecipe shaped = new net.minecraft.world.item.crafting.ShapedRecipe("", net.minecraft.world.item.crafting.CraftingBookCategory.MISC, shape, stone);
        com.whileytrue.hivecraft.hive.HandCraftedRecipe byHand = new com.whileytrue.hivecraft.hive.HandCraftedRecipe("", net.minecraft.world.item.crafting.CraftingBookCategory.MISC, shape, stone, true);
        net.minecraft.world.item.crafting.CraftingInput dirt = net.minecraft.world.item.crafting.CraftingInput.of(1, 1, java.util.List.of(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.DIRT)));
        helper.assertTrue(shaped.matches(dirt, helper.getLevel()) && !byHand.matches(dirt, helper.getLevel()), "a machine that looks the recipe up finds none");
        helper.assertTrue(byHand.getSerializer() == HiveMind.HAND_CRAFTED.get() && byHand.getWidth() == 1, "it is a recipe of its own kind, shaped as a shaped one");

        // a crafting table worked by a machine's stand-in for a player: the game's look at its grid is seen, and it is nobody
        net.minecraft.server.level.ServerPlayer machine = net.neoforged.neoforge.common.util.FakePlayerFactory.getMinecraft(helper.getLevel());
        net.minecraft.world.inventory.CraftingMenu table = new net.minecraft.world.inventory.CraftingMenu(1, machine.getInventory(),
                net.minecraft.world.inventory.ContainerLevelAccess.create(helper.getLevel(), helper.absolutePos(PLACE)));
        table.getSlot(1).set(new net.minecraft.world.item.ItemStack(net.minecraft.world.item.Items.OAK_LOG));
        helper.assertTrue(table.getSlot(0).getItem().is(net.minecraft.world.item.Items.OAK_PLANKS), "the table works as it always did");
        helper.assertTrue(machine.getUUID().equals(com.whileytrue.hivecraft.hive.HandCraft.last()), "the game's look at a grid says who is at it");
        com.whileytrue.hivecraft.hive.HandCraft.begin(machine);
        helper.assertFalse(com.whileytrue.hivecraft.hive.HandCraft.byHand() || byHand.matches(dirt, helper.getLevel()), "a machine's stand-in for a player is nobody");
        com.whileytrue.hivecraft.hive.HandCraft.end();
        // a player: while the game looks at their grid the recipe is found, and not after
        net.minecraft.server.level.ServerPlayer player = new net.minecraft.server.level.ServerPlayer(helper.getLevel().getServer(), helper.getLevel(),
                new com.mojang.authlib.GameProfile(java.util.UUID.randomUUID(), "HandTest"), net.minecraft.server.level.ClientInformation.createDefault());
        com.whileytrue.hivecraft.hive.HandCraft.begin(player);
        boolean found = byHand.matches(dirt, helper.getLevel());
        com.whileytrue.hivecraft.hive.HandCraft.end();
        helper.assertTrue(found, "a player's hand finds the recipe");
        helper.assertFalse(byHand.matches(dirt, helper.getLevel()), "and it is gone again after");

        // the four components are recipes of this kind, where the mods they are made of are there
        net.minecraft.world.item.crafting.RecipeManager recipes = helper.getLevel().getServer().getRecipeManager();
        for (String component : HiveMind.COMPONENTS) {
            java.util.Optional<net.minecraft.world.item.crafting.RecipeHolder<?>> recipe = recipes.byKey(ResourceLocation.fromNamespaceAndPath(com.whileytrue.hivecraft.HiveCraft.ID, "hivemind_" + component + "_component"));
            helper.assertTrue(recipe.isEmpty() || recipe.get().value() instanceof com.whileytrue.hivecraft.hive.HandCraftedRecipe, "the " + component + " component is made by hand alone");
            if (recipe.isPresent()) LOGGER_NOTE.add(component);
        }
        helper.assertTrue(net.minecraft.core.registries.BuiltInRegistries.ITEM.containsKey(ResourceLocation.parse("advancedperipherals:chat_box")) == LOGGER_NOTE.contains("peripheral")
                || !net.neoforged.fml.ModList.get().isLoaded("mekanism"), "the peripheral component's recipe reads, with its chat box, where Advanced Peripherals is");
        helper.succeed();
    }

    /** The HiveMind, its four components, the two casings and a module of every kind are items of the game. */
    @GameTest(template = "empty", batch = "hivemind")
    public static void everythingIsRegistered(GameTestHelper helper) {
        helper.assertTrue(item("hivemind") instanceof BlockItem, "the HiveMind is a block with an item");
        for (String component : HiveMind.COMPONENTS) {
            helper.assertTrue(item("hivemind_" + component + "_component") instanceof BlockItem, component + " component is a block with an item");
        }
        helper.assertTrue(item("module_casing") == HiveMind.CASING.get(), "the module casing");
        helper.assertTrue(item("advanced_module_casing") == HiveMind.ADVANCED_CASING.get(), "the advanced module casing");
        helper.assertTrue(HiveMind.MODULES.size() == HiveModule.values().length, "a module item for every module");
        for (HiveModule module : HiveModule.values()) {
            Item found = item(module.itemName());
            helper.assertTrue(found == HiveMind.MODULES.get(module).get(), module.itemName() + " is registered");
            helper.assertFalse(found instanceof BlockItem, module.itemName() + " cannot be placed");
            helper.assertTrue(found.getDefaultInstance().getMaxStackSize() == 1, module.itemName() + " does not stack");
        }
        helper.succeed();
    }

    /** A placed HiveMind is asleep and dark; awake it gives light. Every component can be placed. */
    @GameTest(template = "empty", batch = "hivemind")
    public static void theBlocksCanBePlaced(GameTestHelper helper) {
        BlockState asleep = HiveMind.BLOCK.get().defaultBlockState();
        helper.setBlock(PLACE, asleep);
        helper.assertBlockPresent(HiveMind.BLOCK.get(), PLACE);
        helper.assertFalse(asleep.getValue(HiveMindBlock.ACTIVE), "a placed HiveMind is asleep");
        helper.assertTrue(asleep.getLightEmission() == 0, "and dark");
        helper.assertTrue(asleep.setValue(HiveMindBlock.ACTIVE, true).getLightEmission() == HiveMindBlock.LIGHT, "awake, it gives light");
        for (HiveComponentBlock component : HiveMind.COMPONENT_BLOCKS.values().stream().map(block -> block.get()).toList()) {
            helper.setBlock(PLACE, component);
            helper.assertBlockPresent(component, PLACE);
        }
        helper.succeed();
    }

    /** A right click with an empty hand wakes a HiveMind; awake it makes power, and offers it and nine slots on every side. */
    @GameTest(template = "empty", batch = "hivemind")
    public static void aRightClickWakesItAndItMakesPower(GameTestHelper helper) {
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        HiveMindBlockEntity mind = place(helper);
        BlockPos at = helper.absolutePos(PLACE);
        helper.assertTrue(mind.power().getEnergyStored() == 0, "asleep, it has made no power");
        click(helper, player, ItemStack.EMPTY);
        helper.assertTrue(helper.getBlockState(PLACE).getValue(HiveMindBlock.ACTIVE), "a right click wakes it");
        helper.runAfterDelay(10, () -> {
            for (Direction side : Direction.values()) {
                IEnergyStorage power = helper.getLevel().getCapability(Capabilities.EnergyStorage.BLOCK, at, side);
                IItemHandler items = helper.getLevel().getCapability(Capabilities.ItemHandler.BLOCK, at, side);
                helper.assertTrue(power != null && power.canExtract() && !power.canReceive(), "power can be drawn from the " + side + " side, and not put in");
                helper.assertTrue(items != null && items.getSlots() == HiveMindBlockEntity.SLOTS, "nine slots on the " + side + " side");
            }
            int made = mind.power().getEnergyStored();
            int rate = HiveConfig.HIVEMIND_POWER.get();
            helper.assertTrue(made >= rate * 5 && made <= rate * 12, "awake, it makes its power each tick: " + made);
            helper.assertTrue(mind.power().extractEnergy(rate, false) == rate, "and gives it up when asked");
            IItemHandler items = mind.items();
            helper.assertTrue(items.insertItem(0, new ItemStack(Items.DIAMOND), false).isEmpty(), "a pipe can put an item in");
            ItemStack module = HiveMind.MODULES.get(HiveModule.RC).get().getDefaultInstance();
            helper.assertTrue(items.insertItem(1, module, false).getCount() == 1, "but never a module");
            helper.setBlock(PLACE, net.minecraft.world.level.block.Blocks.AIR);
            helper.assertTrue(helper.getEntities(net.minecraft.world.entity.EntityType.ITEM).size() == 1, "broken, it spills what was in its slots");
            helper.killAllEntities();
            helper.succeed();
        });
    }

    /** A module is fitted by holding it to an awake HiveMind twice; it is used up, stays, and is saved. */
    @GameTest(template = "empty", batch = "hivemind")
    public static void aModuleIsFittedByAskingTwice(GameTestHelper helper) {
        Player player = helper.makeMockPlayer(GameType.SURVIVAL);
        HiveMindBlockEntity mind = place(helper);
        helper.assertTrue(mind.offer(player, HiveModule.RC) == Offer.ASLEEP, "a sleeping HiveMind takes no module");
        click(helper, player, ItemStack.EMPTY);

        ItemStack held = HiveMind.MODULES.get(HiveModule.RC).get().getDefaultInstance();
        click(helper, player, held);
        helper.assertTrue(mind.modules().isEmpty() && held.getCount() == 1, "the first click only asks");
        click(helper, player, held);
        helper.assertTrue(mind.modules().contains(HiveModule.RC), "the second fits the module");
        helper.assertTrue(held.isEmpty(), "and uses it up");
        helper.assertTrue(mind.offer(player, HiveModule.RC) == Offer.FITTED_ALREADY, "a module is fitted once");

        helper.assertTrue(mind.offer(player, HiveModule.AUTOMATION) == Offer.NEEDS_ANOTHER, "Automation needs Crafting as well as RC");
        helper.assertTrue(mind.offer(player, HiveModule.CRAFTING) == Offer.ASK_AGAIN, "Crafting is asked about");
        helper.assertTrue(mind.offer(helper.makeMockPlayer(GameType.SURVIVAL), HiveModule.CRAFTING) == Offer.ASK_AGAIN, "another player's click is no answer");
        helper.assertTrue(mind.offer(player, HiveModule.CRAFTING) == Offer.ASK_AGAIN, "and starts the asking again");
        helper.assertTrue(mind.offer(player, HiveModule.CRAFTING) == Offer.FITTED, "the same player's second click is");
        helper.assertTrue(mind.offer(player, HiveModule.AUTOMATION) == Offer.ASK_AGAIN, "now Automation can be fitted");

        CompoundTag saved = mind.saveWithoutMetadata(helper.getLevel().registryAccess());
        HiveMindBlockEntity again = new HiveMindBlockEntity(mind.getBlockPos(), mind.getBlockState());
        again.loadWithComponents(saved, helper.getLevel().registryAccess());
        helper.assertTrue(again.modules().equals(mind.modules()) && again.modules().size() == 2, "the modules are saved");
        HiveMindBlockEntity told = new HiveMindBlockEntity(mind.getBlockPos(), mind.getBlockState());
        told.loadWithComponents(mind.getUpdateTag(helper.getLevel().registryAccess()), helper.getLevel().registryAccess());
        helper.assertTrue(told.modules().equals(mind.modules()), "and the clients are told which");

        helper.setBlock(PLACE, net.minecraft.world.level.block.Blocks.AIR);
        helper.assertTrue(helper.getEntities(net.minecraft.world.entity.EntityType.ITEM).isEmpty(), "broken, it drops no module");
        helper.succeed();
    }

    private static final String TEAMS = """
            {"teams": {"teams": [
                {"team": 1, "name": "Reds", "colour": "red", "leader": "random", "hive": true},
                {"team": 2, "name": "Blues", "colour": "blue", "leader": "random", "hive": true},
                {"team": 3, "name": "Greens", "colour": "green", "leader": "random", "hive": false}]}}""";

    /**
     * In a world with teams a HiveMind is confirmed by asking twice and is then its team's hive: one to a
     * team, only its team's to fit modules to, and not mined, broken or blown up.
     */
    @GameTest(template = "empty", batch = "hivemind")
    public static void aConfirmedHiveMindIsItsTeamsAndIsNotBroken(GameTestHelper helper) {
        net.minecraft.server.MinecraftServer server = helper.getLevel().getServer();
        com.whileytrue.hivecraft.world.HiveWorldData data = com.whileytrue.hivecraft.world.HiveWorldData.get(server);
        com.whileytrue.hivecraft.world.TeamRoster roster = com.whileytrue.hivecraft.world.TeamRoster.get(server);
        com.whileytrue.hivecraft.hive.HiveLands lands = com.whileytrue.hivecraft.hive.HiveLands.get(server);
        java.util.function.IntFunction<java.util.UUID> team = com.whileytrue.hivecraft.world.Teams::id;
        String before = data.setup();
        Player red = helper.makeMockPlayer(GameType.SURVIVAL), otherRed = helper.makeMockPlayer(GameType.SURVIVAL);
        Player blue = helper.makeMockPlayer(GameType.SURVIVAL), green = helper.makeMockPlayer(GameType.SURVIVAL);
        Player nobody = helper.makeMockPlayer(GameType.SURVIVAL), host = helper.makeMockPlayer(GameType.CREATIVE);
        BlockPos second = PLACE.offset(2, 0, 0);
        BlockPos at = helper.absolutePos(PLACE);
        try {
            data.setSetup(TEAMS);
            com.whileytrue.hivecraft.world.Teams.started(server);
            roster.put(red.getUUID(), "Red", 1);
            roster.put(otherRed.getUUID(), "OtherRed", 1);
            roster.put(blue.getUUID(), "Blue", 2);
            roster.put(green.getUUID(), "Green", 3);
            for (int number = 1; number <= 3; number++) lands.setHive(team.apply(number), null);
            HiveMindBlockEntity mind = place(helper);
            BlockState asleep = helper.getBlockState(PLACE);

            click(helper, nobody, ItemStack.EMPTY);
            click(helper, nobody, ItemStack.EMPTY);
            click(helper, green, ItemStack.EMPTY);
            click(helper, green, ItemStack.EMPTY);
            helper.assertFalse(helper.getBlockState(PLACE).getValue(HiveMindBlock.ACTIVE), "a player on no team, or on one that may have no hive, founds none");
            click(helper, red, ItemStack.EMPTY);
            helper.assertFalse(helper.getBlockState(PLACE).getValue(HiveMindBlock.ACTIVE), "the first click only asks");
            click(helper, otherRed, ItemStack.EMPTY);
            helper.assertFalse(helper.getBlockState(PLACE).getValue(HiveMindBlock.ACTIVE), "a team mate's click is no answer");
            helper.assertFalse(mind.founded(), "asleep, it is nobody's");
            helper.assertTrue(asleep.getDestroyProgress(red, helper.getLevel(), at) > 0 || !red.hasCorrectToolForDrops(asleep), "and can be picked up again");
            float soft = asleep.getExplosionResistance(helper.getLevel(), at, null);
            click(helper, otherRed, ItemStack.EMPTY);
            BlockState awake = helper.getBlockState(PLACE);
            helper.assertTrue(awake.getValue(HiveMindBlock.ACTIVE), "the same player's second click confirms it");
            helper.assertTrue(team.apply(1).equals(mind.team()) && mind.founded(), "and it is their team's hive");
            helper.assertTrue(net.minecraft.core.GlobalPos.of(helper.getLevel().dimension(), at).equals(lands.hiveOf(team.apply(1))), "with land");
            HiveMindBlockEntity told = new HiveMindBlockEntity(mind.getBlockPos(), mind.getBlockState());
            told.loadWithComponents(mind.getUpdateTag(helper.getLevel().registryAccess()), helper.getLevel().registryAccess());
            helper.assertTrue(told.founded(), "the clients are told it is a team's hive");

            // one to a team
            helper.setBlock(second, HiveMind.BLOCK.get());
            BlockPos secondAt = helper.absolutePos(second);
            for (int clicks = 0; clicks < 2; clicks++) {
                helper.getLevel().getBlockState(secondAt).useWithoutItem(helper.getLevel(), red, new BlockHitResult(Vec3.atCenterOf(secondAt), Direction.UP, secondAt, false));
            }
            helper.assertFalse(helper.getBlockState(second).getValue(HiveMindBlock.ACTIVE), "a team with a hive confirms no second HiveMind");
            for (int clicks = 0; clicks < 2; clicks++) {
                helper.getLevel().getBlockState(secondAt).useWithoutItem(helper.getLevel(), blue, new BlockHitResult(Vec3.atCenterOf(secondAt), Direction.UP, secondAt, false));
            }
            helper.assertTrue(helper.getBlockState(second).getValue(HiveMindBlock.ACTIVE) && team.apply(2).equals(((HiveMindBlockEntity) helper.getBlockEntity(second)).team()),
                    "another team confirms it as its own");

            // whose it is
            ItemStack module = HiveMind.MODULES.get(HiveModule.RC).get().getDefaultInstance();
            click(helper, blue, module);
            click(helper, blue, module);
            helper.assertTrue(mind.modules().isEmpty() && module.getCount() == 1, "another team fits no module to it");
            click(helper, red, module);
            click(helper, red, module);
            helper.assertTrue(mind.modules().contains(HiveModule.RC), "its own team does");

            // not broken
            helper.assertTrue(awake.getDestroyProgress(red, helper.getLevel(), at) == 0 && awake.getDestroyProgress(blue, helper.getLevel(), at) == 0, "nobody mines a team's hive, its own team included");
            helper.assertTrue(awake.getDestroyProgress(host, helper.getLevel(), at) > 0, "but for a player in creative");
            helper.assertTrue(awake.getExplosionResistance(helper.getLevel(), at, null) > soft * 100, "no explosion breaks it");
            helper.assertFalse(awake.canEntityDestroy(helper.getLevel(), at, red), "nor a mob that breaks blocks");
            helper.assertTrue(awake.getPistonPushReaction() == net.minecraft.world.level.material.PushReaction.BLOCK, "nor does a piston move it");
            helper.assertTrue(awake.is(net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.BLOCK, ResourceLocation.parse("c:relocation_not_supported"))), "nor a mod that carries blocks");
            helper.assertTrue(net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event.level.BlockEvent.BreakEvent(helper.getLevel(), at, awake, blue)).isCanceled(), "an enemy's breaking is refused");
            helper.assertTrue(net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event.level.BlockEvent.BreakEvent(helper.getLevel(), at, awake, red)).isCanceled(), "and its own team's");
            helper.assertFalse(net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event.level.BlockEvent.BreakEvent(helper.getLevel(), at, awake, host)).isCanceled(), "the host in creative takes it away");
            helper.assertFalse(net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event.level.BlockEvent.BreakEvent(helper.getLevel(), secondAt.east(), asleep, blue)).isCanceled(), "a HiveMind that is nobody's is broken as any block");

            // a deathmatch: an enemy mines it down with a diamond pickaxe, in two minutes
            ItemStack diamond = new ItemStack(Items.DIAMOND_PICKAXE);
            blue.setItemInHand(InteractionHand.MAIN_HAND, diamond);
            helper.assertTrue(awake.getDestroyProgress(blue, helper.getLevel(), at) == 0, "with no deathmatch a diamond pickaxe is no help to an enemy");
            data.setSetup(TEAMS.replace("{\"teams\": {", "{\"win_conditions\": {\"conditions\": [\"score\", \"deathmatch\"]}, \"teams\": {"));
            com.whileytrue.hivecraft.world.Teams.started(server);
            helper.assertTrue(com.whileytrue.hivecraft.hive.HiveLands.deathmatch(server), "the setup's ways to win are read");
            float mined = awake.getDestroyProgress(blue, helper.getLevel(), at);
            helper.assertTrue(Math.abs(mined * 2400 - 1) < 0.001, "in a deathmatch an enemy with a diamond pickaxe takes two minutes: " + mined);
            blue.setItemInHand(InteractionHand.MAIN_HAND, new ItemStack(Items.IRON_PICKAXE));
            helper.assertTrue(awake.getDestroyProgress(blue, helper.getLevel(), at) == 0, "an iron pickaxe does nothing");
            helper.assertTrue(net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event.level.BlockEvent.BreakEvent(helper.getLevel(), at, awake, blue)).isCanceled(), "and breaks nothing");
            red.setItemInHand(InteractionHand.MAIN_HAND, diamond);
            helper.assertTrue(awake.getDestroyProgress(red, helper.getLevel(), at) == 0, "its own team still cannot mine it");
            com.whileytrue.hivecraft.world.TeamAlliances alliances = com.whileytrue.hivecraft.world.TeamAlliances.get(server);
            blue.setItemInHand(InteractionHand.MAIN_HAND, diamond);
            CompoundTag toldNow = mind.getUpdateTag(helper.getLevel().registryAccess());
            helper.assertTrue(toldNow.getBoolean("enemies") && toldNow.getString("board").equals(com.whileytrue.hivecraft.world.Teams.boardName(1)), "the clients are told an enemy can break it, and whose it is");
            helper.assertFalse(net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(new net.neoforged.neoforge.event.level.BlockEvent.BreakEvent(helper.getLevel(), at, awake, blue)).isCanceled(), "the enemy's breaking goes through");
            net.minecraft.world.level.block.Block.dropResources(awake, helper.getLevel(), at, mind, blue, diamond);
            helper.assertTrue(helper.getEntities(net.minecraft.world.entity.EntityType.ITEM).isEmpty(), "and the HiveMind is destroyed, not dropped");
            helper.assertTrue(alliances != null, "alliances are there to ask");
            com.whileytrue.hivecraft.hive.HiveLands.fallen(helper.getLevel(), at, team.apply(1));
            helper.assertTrue(lands.hiveOf(team.apply(1)) != null && !roster.isDefeated(1), "while the block stands its team is not defeated");
            data.setHeldForDefeat(false);
            helper.setBlock(PLACE, net.minecraft.world.level.block.Blocks.AIR);
            com.whileytrue.hivecraft.hive.HiveLands.fallen(helper.getLevel(), at, team.apply(1));
            helper.assertTrue(lands.hiveOf(team.apply(1)) == null && roster.isDefeated(1), "a team whose hive an enemy broke has no hive and is defeated");
            helper.assertTrue(data.heldForDefeat(), "and the game is held for the host");
            com.whileytrue.hivecraft.world.Teams.restore(server, 1);
            helper.assertFalse(data.heldForDefeat() || roster.isDefeated(1), "restoring the team lets the game go on");
            roster.put(red.getUUID(), "Red", 1);
            lands.setHive(team.apply(1), net.minecraft.core.GlobalPos.of(helper.getLevel().dimension(), at));

            // gone (the host took it): the team can found another
            helper.setBlock(PLACE, net.minecraft.world.level.block.Blocks.AIR);
            helper.assertTrue(com.whileytrue.hivecraft.hive.HiveLands.refusal(server, red) == com.whileytrue.hivecraft.hive.HiveLands.Refusal.NONE, "a team whose hive is gone may found another");
        } finally {
            helper.setBlock(PLACE, net.minecraft.world.level.block.Blocks.AIR);
            helper.setBlock(second, net.minecraft.world.level.block.Blocks.AIR);
            helper.killAllEntities();
            for (int number = 1; number <= 3; number++) lands.setHive(team.apply(number), null);
            roster.setDefeated(1, false);
            data.setHeldForDefeat(false);
            for (Player player : java.util.List.of(red, otherRed, blue, green)) roster.remove(player.getUUID());
            data.setSetup(before);
            com.whileytrue.hivecraft.world.Teams.started(server);
        }
        helper.succeed();
    }

    private static HiveMindBlockEntity place(GameTestHelper helper) {
        helper.setBlock(PLACE, HiveMind.BLOCK.get());
        return (HiveMindBlockEntity) helper.getBlockEntity(PLACE);
    }

    /** The player right-clicks the HiveMind with this in the main hand. */
    private static void click(GameTestHelper helper, Player player, ItemStack held) {
        BlockPos at = helper.absolutePos(PLACE);
        player.setItemInHand(InteractionHand.MAIN_HAND, held);
        BlockHitResult hit = new BlockHitResult(Vec3.atCenterOf(at), Direction.UP, at, false);
        BlockState state = helper.getLevel().getBlockState(at);
        if (held.isEmpty() || !state.useItemOn(held, helper.getLevel(), player, InteractionHand.MAIN_HAND, hit).consumesAction()) {
            state.useWithoutItem(helper.getLevel(), player, hit);
        }
    }

    private static Item item(String name) {
        return BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("hivecraft", name));
    }
}
