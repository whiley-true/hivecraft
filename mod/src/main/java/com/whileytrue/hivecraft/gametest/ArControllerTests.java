package com.whileytrue.hivecraft.gametest;

import com.whileytrue.hivecraft.HiveKit;
import com.whileytrue.hivecraft.backpack.BackpackGear;
import com.whileytrue.hivecraft.ar.ArControllerBlockEntity;
import com.whileytrue.hivecraft.ar.ArControllerPeripheral;
import dan200.computercraft.api.peripheral.IPeripheral;
import dan200.computercraft.api.peripheral.PeripheralCapability;
import java.util.List;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.crafting.CraftingInput;
import net.minecraft.world.item.crafting.RecipeType;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

/** The AR Controller as it is today: a recipe, a peripheral on every side, and the owner it keeps. */
@GameTestHolder(HiveKit.MOD_ID)
@PrefixGameTestTemplate(false)
public final class ArControllerTests {
    private ArControllerTests() {}

    private static ItemStack item(String id) {
        return new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(id)));
    }

    @GameTest(template = "empty")
    public static void theArControllerIsAPeripheralThatKnowsItsOwner(GameTestHelper helper) {
        if (ModList.get().isLoaded("advancedperipherals")) {
            var grid = List.of(new ItemStack(Items.GLASS_PANE), new ItemStack(Items.SPYGLASS), new ItemStack(Items.GLASS_PANE),
                    new ItemStack(Items.REDSTONE), item("advancedperipherals:peripheral_casing"), new ItemStack(Items.REDSTONE),
                    new ItemStack(Items.IRON_INGOT), item("computercraft:wired_modem"), new ItemStack(Items.IRON_INGOT));
            var made = helper.getLevel().getRecipeManager().getRecipeFor(RecipeType.CRAFTING, CraftingInput.of(3, 3, grid), helper.getLevel());
            helper.assertTrue(made.isPresent() && made.get().id().toString().equals("hivecraft:ar_controller"), "the controller's recipe is found: " + made.map(r -> r.id()));
        } else {
            HiveKit.LOG.warn("NOT CHECKED: Advanced Peripherals is not in this run, so the AR Controller's recipe was not tried");
        }

        BlockPos at = new BlockPos(1, 1, 1);
        helper.setBlock(at, HiveKit.AR_CONTROLLER.get());
        ArControllerBlockEntity entity = helper.getBlockEntity(at);
        IPeripheral seen = helper.getLevel().getCapability(PeripheralCapability.get(), helper.absolutePos(at), Direction.NORTH);
        helper.assertTrue(seen instanceof ArControllerPeripheral, "the block is a peripheral: " + seen);
        ArControllerPeripheral controller = entity.peripheral();
        helper.assertTrue(controller.getType().equals("ar_controller"), "its type is ar_controller: " + controller.getType());

        helper.assertTrue(controller.getOwner().isEmpty() && controller.getOwnerUuid() == null, "set down by nobody it has no owner");
        UUID owner = UUID.randomUUID();
        entity.setOwner(owner, "hive_wearer");
        helper.assertTrue(controller.getOwner().equals("hive_wearer") && owner.toString().equals(controller.getOwnerUuid()), "it names its owner: " + controller.getOwner());
        helper.assertTrue(!controller.isOwnerOnline(), "an owner who is not in the world is not online");
        Object[] ready = controller.isReady();
        helper.assertTrue(Boolean.FALSE.equals(ready[0]) && ready.length == 2, "it says it cannot draw yet");

        // the owner survives a save and a load
        var saved = entity.saveWithoutMetadata(helper.getLevel().registryAccess());
        ArControllerBlockEntity again = new ArControllerBlockEntity(helper.absolutePos(at), entity.getBlockState());
        again.loadWithComponents(saved, helper.getLevel().registryAccess());
        helper.assertTrue(owner.equals(again.owner()) && again.ownerName().equals("hive_wearer"), "the owner is kept with the block");
        helper.succeed();
    }
}
