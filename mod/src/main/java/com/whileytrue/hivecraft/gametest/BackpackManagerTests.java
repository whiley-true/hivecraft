package com.whileytrue.hivecraft.gametest;

import com.whileytrue.hivecraft.HiveKit;
import com.whileytrue.hivecraft.backpack.BackpackGear;
import com.whileytrue.hivecraft.backpack.BackpackManagerBlockEntity;
import com.whileytrue.hivecraft.backpack.BackpackManagerPeripheral;
import com.whileytrue.hivecraft.backpack.Backpacks;
import com.mojang.authlib.GameProfile;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.component.DataComponentType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.minecraft.world.level.block.Blocks;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.common.util.FakePlayerFactory;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;
import net.p3pp3rf1y.sophisticatedbackpacks.backpack.wrapper.BackpackWrapper;
import net.p3pp3rf1y.sophisticatedbackpacks.backpack.wrapper.IBackpackWrapper;
import net.p3pp3rf1y.sophisticatedbackpacks.init.ModItems;

/** The Backpack Manager: a real player, a real backpack with the link in it, a barrel on top, and every way it says no. */
@GameTestHolder(HiveKit.MOD_ID)
@PrefixGameTestTemplate(false)
public final class BackpackManagerTests {
    private BackpackManagerTests() {}

    private static ItemStack item(String id) {
        return new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(id)));
    }

    @SuppressWarnings("unchecked")
    private static ItemStack cardFor(UUID owner) {
        ItemStack card = item("advancedperipherals:memory_card");
        DataComponentType<UUID> type = (DataComponentType<UUID>) BuiltInRegistries.DATA_COMPONENT_TYPE.get(ResourceLocation.parse("advancedperipherals:owner_id"));
        card.set(type, owner);
        return card;
    }

    private static ItemStack backpack(boolean linked) {
        ItemStack stack = new ItemStack(ModItems.BACKPACK.get());
        IBackpackWrapper wrapper = BackpackWrapper.fromStack(stack);
        wrapper.getInventoryHandler().getSlots(); // touching the inventory gives it its storage uuid
        if (linked) wrapper.getUpgradeHandler().setStackInSlot(0, new ItemStack(BackpackGear.LINK.get()));
        return stack;
    }

    /**
     * The server's players by uuid, to put a stand-in player among them: the game test's own mock
     * player cannot join while Curios is installed (it sends the newcomer a packet no mock takes).
     */
    @SuppressWarnings("unchecked")
    private static Map<UUID, ServerPlayer> online(GameTestHelper helper) throws Exception {
        var field = net.minecraft.server.players.PlayerList.class.getDeclaredField("playersByUUID");
        field.setAccessible(true);
        return (Map<UUID, ServerPlayer>) field.get(helper.getLevel().getServer().getPlayerList());
    }

    private static String why(Object[] answer) {
        return answer.length > 1 && answer[0] == null ? String.valueOf(answer[1]) : "";
    }

    private static int count(Container container, net.minecraft.world.item.Item item) {
        int n = 0;
        for (int i = 0; i < container.getContainerSize(); i++) if (container.getItem(i).is(item)) n += container.getItem(i).getCount();
        return n;
    }

    @GameTest(template = "empty")
    public static void aComputerWorksALinkedBackpackThroughTheManager(GameTestHelper helper) throws Exception {
        if (!ModList.get().isLoaded("sophisticatedbackpacks") || !ModList.get().isLoaded("advancedperipherals")) {
            HiveKit.LOG.warn("NOT CHECKED: Sophisticated Backpacks or Advanced Peripherals is not in this run, so the Backpack Manager was not tried");
            helper.succeed();
            return;
        }
        // the two recipes
        var grid = List.of(new ItemStack(Items.GOLD_INGOT), new ItemStack(Items.ENDER_EYE), new ItemStack(Items.GOLD_INGOT),
                new ItemStack(Items.IRON_INGOT), item("sophisticatedbackpacks:upgrade_base"), new ItemStack(Items.IRON_INGOT),
                new ItemStack(Items.REDSTONE_BLOCK), item("computercraft:wireless_modem_advanced"), new ItemStack(Items.REDSTONE_BLOCK));
        var link = helper.getLevel().getRecipeManager().getRecipeFor(RecipeType.CRAFTING, CraftingInput.of(3, 3, grid), helper.getLevel());
        helper.assertTrue(link.isPresent() && link.get().id().toString().equals("hivecraft:backpack_link"), "the link's recipe is found: " + link.map(r -> r.id()));
        var block = List.of(new ItemStack(Items.IRON_INGOT), new ItemStack(Items.LEATHER), new ItemStack(Items.IRON_INGOT),
                new ItemStack(Items.REDSTONE), item("advancedperipherals:peripheral_casing"), new ItemStack(Items.REDSTONE),
                new ItemStack(Items.IRON_INGOT), item("computercraft:wired_modem"), new ItemStack(Items.IRON_INGOT));
        var made = helper.getLevel().getRecipeManager().getRecipeFor(RecipeType.CRAFTING, CraftingInput.of(3, 3, block), helper.getLevel());
        helper.assertTrue(made.isPresent() && made.get().id().toString().equals("hivecraft:backpack_manager"), "the manager's recipe is found: " + made.map(r -> r.id()));

        BlockPos at = new BlockPos(1, 1, 1);
        helper.setBlock(at, BackpackGear.BLOCK.get());
        helper.setBlock(at.above(), Blocks.BARREL);
        BackpackManagerBlockEntity manager = helper.getBlockEntity(at);
        Container barrel = helper.getBlockEntity(at.above());
        barrel.setItem(0, new ItemStack(Items.BREAD, 10));
        barrel.setItem(1, new ItemStack(Items.APPLE, 5));
        BackpackManagerPeripheral lua = manager.peripheral();
        Optional<Map<?, ?>> bread6 = Optional.of(Map.of("name", "minecraft:bread", "count", 6.0));

        helper.assertTrue(why(lua.importItem("up", bread6, Optional.empty())).contains("No memory card"), "no card, no service: " + why(lua.importItem("up", bread6, Optional.empty())));
        manager.setCard(item("advancedperipherals:memory_card"));
        helper.assertTrue(lua.getOwner()[0] == null && why(lua.listBackpacks()).contains("not bound"), "a blank card names nobody");
        manager.setCard(cardFor(UUID.randomUUID()));
        helper.assertTrue(why(lua.listBackpacks()).contains("not in the world"), "a player who is away cannot be served");

        ServerPlayer player = FakePlayerFactory.get(helper.getLevel(), new GameProfile(UUID.randomUUID(), "hive_backpacker"));
        Map<UUID, ServerPlayer> online = online(helper);
        online.put(player.getUUID(), player);
        try {
            manager.setCard(cardFor(player.getUUID()));
            helper.assertTrue(player.getUUID().toString().equals(lua.getOwner()[0]), "the owner is the card's player");
            player.getInventory().setItem(9, backpack(false));
            helper.assertTrue(((List<?>) lua.listBackpacks()[0]).isEmpty() && why(lua.importItem("up", bread6, Optional.empty())).contains("no backpack with a Backpack Link"),
                    "a backpack without the link is left alone: " + why(lua.importItem("up", bread6, Optional.empty())));
            // the backpack's own screen: the link carried on the cursor, a click on the first upgrade slot. A
            // backpack only takes items in the tag sophisticatedbackpacks:upgrade, whatever class they are.
            ItemStack opened = new ItemStack(ModItems.DIAMOND_BACKPACK.get());
            BackpackWrapper.fromStack(opened).getInventoryHandler().getSlots();
            player.getInventory().setItem(20, opened);
            var screen = new net.p3pp3rf1y.sophisticatedbackpacks.common.gui.BackpackContainer(1, player,
                    new net.p3pp3rf1y.sophisticatedbackpacks.common.gui.BackpackContext.Item("main", 20));
            screen.setCarried(new ItemStack(BackpackGear.LINK.get()));
            screen.clicked(screen.getFirstUpgradeSlot(), 0, net.minecraft.world.inventory.ClickType.PICKUP, player);
            helper.assertTrue(BackpackWrapper.fromStack(player.getInventory().getItem(20)).getUpgradeHandler().getStackInSlot(0).is(BackpackGear.LINK.get())
                    && screen.getCarried().isEmpty(), "a click in the backpack's screen puts the link in its upgrade slot: "
                    + screen.getErrorUpgradeSlotChangeResult().flatMap(r -> r.getErrorMessage()).map(m -> m.getString()).orElse("no error given"));
            screen.setCarried(new ItemStack(Items.DIAMOND));
            screen.clicked(screen.getFirstUpgradeSlot() + 1, 0, net.minecraft.world.inventory.ClickType.PICKUP, player);
            helper.assertTrue(screen.getCarried().is(Items.DIAMOND), "and still no diamond");
            player.getInventory().setItem(20, ItemStack.EMPTY);
            ItemStack linked = backpack(true);
            player.getInventory().setItem(10, linked);
            List<?> found = (List<?>) lua.listBackpacks()[0];
            helper.assertTrue(found.size() == 1 && Boolean.TRUE.equals(((Map<?, ?>) found.get(0)).get("active")) && Boolean.FALSE.equals(((Map<?, ?>) found.get(0)).get("ignored")),
                    "one linked backpack is listed, and it is the active one: " + found);
            helper.assertTrue(Backpacks.wasLinked(player.getInventory().getItem(10)) && !Backpacks.wasLinked(player.getInventory().getItem(9)),
                    "being seen with the link marks the stack in the player's inventory, and only that one");
            String uuid = String.valueOf(((Map<?, ?>) found.get(0)).get("uuid"));
            helper.assertTrue(lua.sides().equals(List.of("up")), "the barrel is on the up side: " + lua.sides());

            // barrel -> backpack
            Object[] in = lua.importItem("@up", bread6, Optional.empty());
            helper.assertTrue(Integer.valueOf(6).equals(in[0]), "6 bread go in: " + why(in));
            helper.assertTrue(count(barrel, Items.BREAD) == 4, "and left the barrel: " + count(barrel, Items.BREAD));
            Map<?, ?> slots = (Map<?, ?>) lua.list(Optional.of(uuid))[0];
            Map<?, ?> first = (Map<?, ?>) slots.get(1);
            helper.assertTrue(slots.size() == 1 && "minecraft:bread".equals(first.get("name")) && Integer.valueOf(6).equals(first.get("count")), "the backpack lists them in slot 1: " + slots);
            Object[] slotted = lua.importItem("top", Optional.of(Map.of("name", "minecraft:apple", "count", 2.0, "toSlot", 5.0)), Optional.of(uuid));
            helper.assertTrue(Integer.valueOf(2).equals(slotted[0]) && BackpackWrapper.fromStack(linked).getInventoryHandler().getStackInSlot(4).is(Items.APPLE), "2 apples land in slot 5: " + why(slotted));

            // backpack -> barrel
            Object[] out = lua.exportItem("up", Optional.of(Map.of("name", "minecraft:bread", "count", 4.0, "fromSlot", 1.0)), Optional.empty());
            helper.assertTrue(Integer.valueOf(4).equals(out[0]) && count(barrel, Items.BREAD) == 8, "4 bread come back out: " + why(out) + " " + count(barrel, Items.BREAD));
            Object[] none = lua.exportItem("up", Optional.of(Map.of("name", "minecraft:diamond")), Optional.empty());
            helper.assertTrue(Integer.valueOf(0).equals(none[0]), "what it does not hold moves nothing");

            // the ways it says no
            helper.assertTrue(why(lua.importItem("north", bread6, Optional.empty())).contains("No inventory"), "no inventory on that side");
            helper.assertTrue(why(lua.list(Optional.of(UUID.randomUUID().toString()))).contains("has no backpack"), "a uuid that is not on the player");
            helper.assertTrue(why(lua.importItem("up", Optional.of(Map.of("toSlot", 9999.0)), Optional.empty())).contains("no slot 9999"), "a slot it does not have");
            // one linked backpack per player: of several the lowest slot is the active one, a worn one before any carried
            ItemStack second = backpack(true);
            player.getInventory().setItem(11, second);
            List<?> two = (List<?>) lua.listBackpacks()[0];
            helper.assertTrue(two.size() == 2 && uuid.equals(((Map<?, ?>) two.get(0)).get("uuid")) && Boolean.TRUE.equals(((Map<?, ?>) two.get(0)).get("active"))
                    && Boolean.FALSE.equals(((Map<?, ?>) two.get(1)).get("active")) && Boolean.TRUE.equals(((Map<?, ?>) two.get(1)).get("ignored")), "two linked backpacks: the lower slot is active, the other ignored: " + two);
            String secondUuid = String.valueOf(((Map<?, ?>) two.get(1)).get("uuid"));
            helper.assertTrue(!secondUuid.equals(uuid), "and they are two backpacks: " + two);
            helper.assertTrue(((Map<?, ?>) lua.list(Optional.empty())[0]).containsKey(5), "without a uuid the active one answers: " + why(lua.list(Optional.empty())));
            helper.assertTrue(lua.list(Optional.of(uuid))[0] != null, "and by its uuid");
            helper.assertTrue(why(lua.list(Optional.of(secondUuid))).contains("is ignored"), "the other one is ignored: " + why(lua.list(Optional.of(secondUuid))));
            ItemStack worn = backpack(true);
            player.getInventory().armor.set(2, worn);
            List<?> three = (List<?>) lua.listBackpacks()[0];
            helper.assertTrue(three.size() == 3 && Boolean.TRUE.equals(((Map<?, ?>) three.get(0)).get("worn")) && Boolean.TRUE.equals(((Map<?, ?>) three.get(0)).get("active"))
                    && uuid.equals(((Map<?, ?>) three.get(1)).get("uuid")) && Boolean.TRUE.equals(((Map<?, ?>) three.get(1)).get("ignored")), "a worn one comes before the carried ones: " + three);
            helper.assertTrue(why(lua.list(Optional.of(uuid))).contains("is ignored"), "which are then ignored: " + why(lua.list(Optional.of(uuid))));
            player.getInventory().armor.set(2, ItemStack.EMPTY);
            // taking the link out ends it, and the manager follows the link to the backpack that still has one
            BackpackWrapper.fromStack(linked).getUpgradeHandler().setStackInSlot(0, ItemStack.EMPTY);
            helper.assertTrue(why(lua.list(Optional.of(uuid))).contains("has no backpack"), "a backpack whose link was taken out is left alone");
            List<?> moved = (List<?>) lua.listBackpacks()[0];
            helper.assertTrue(moved.size() == 1 && secondUuid.equals(((Map<?, ?>) moved.get(0)).get("uuid")) && Boolean.TRUE.equals(((Map<?, ?>) moved.get(0)).get("active"))
                    && lua.list(Optional.empty())[0] != null, "the other linked backpack is the active one from the next call on: " + moved);
            helper.assertTrue(Backpacks.wasLinked(linked) && uuid.equals(BackpackWrapper.fromStack(linked).getContentsUuid().map(Object::toString).orElse(null)),
                    "a backpack that carried a link keeps its uuid and its mark");
        } finally {
            online.remove(player.getUUID());
        }
        HiveKit.LOG.info("CHECKED: a Backpack Manager moves items in and out of a linked backpack on its card's player, and refuses the rest");
        helper.succeed();
    }
}
