package com.whileytrue.hivecraft.backpack;

import com.whileytrue.hivecraft.HiveCraft;
import dan200.computercraft.api.peripheral.PeripheralCapability;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * The Backpack Manager and the Backpack Link, brought over from v1 as they were: a peripheral that
 * works a player's backpack as Advanced Peripherals' Inventory Manager works their inventory, and
 * the Sophisticated Backpacks upgrade a backpack must carry for it.
 *
 * <p>Both need CC: Tweaked and Sophisticated Backpacks, so this class is only loaded, and the two
 * only exist, when both are installed (HiveCraft asks).
 */
public final class BackpackGear {
    private BackpackGear() {}

    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(HiveCraft.ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(HiveCraft.ID);
    private static final DeferredRegister<BlockEntityType<?>> TYPES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, HiveCraft.ID);

    public static final DeferredBlock<BackpackManagerBlock> BLOCK = BLOCKS.register("backpack_manager",
            () -> new BackpackManagerBlock(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_CYAN).strength(3.0F, 6.0F).requiresCorrectToolForDrops()));
    public static final DeferredItem<BlockItem> ITEM = ITEMS.registerSimpleBlockItem(BLOCK);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<BackpackManagerBlockEntity>> TYPE = TYPES.register("backpack_manager",
            () -> BlockEntityType.Builder.of(BackpackManagerBlockEntity::new, BLOCK.get()).build(null));
    /** The link is a Sophisticated Backpacks item class, made through {@link BackpackItems}. */
    public static final DeferredItem<Item> LINK = ITEMS.register("backpack_link", BackpackItems::link);

    public static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        TYPES.register(modBus);
        modBus.addListener((RegisterCapabilitiesEvent event) ->
                event.registerBlockEntity(PeripheralCapability.get(), TYPE.get(), (manager, side) -> manager.peripheral()));
        modBus.addListener((BuildCreativeModeTabContentsEvent event) -> {
            if (event.getTabKey() == CreativeModeTabs.FUNCTIONAL_BLOCKS) {
                event.accept(ITEM);
                event.accept(LINK);
            }
        });
    }
}
