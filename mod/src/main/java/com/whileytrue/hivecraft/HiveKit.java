package com.whileytrue.hivecraft;

import com.whileytrue.hivecraft.ar.ArControllerBlock;
import com.whileytrue.hivecraft.ar.ArControllerBlockEntity;
import com.whileytrue.hivecraft.client.CrateScreen;
import com.whileytrue.hivecraft.client.TurtleModels;
import com.whileytrue.hivecraft.colony.ColonyBridgeBlock;
import com.whileytrue.hivecraft.colony.ColonyBridgeBlockEntity;
import com.whileytrue.hivecraft.compat.ComputerLimits;
import com.whileytrue.hivecraft.crate.CrateBlock;
import com.whileytrue.hivecraft.crate.CrateBlockEntity;
import com.whileytrue.hivecraft.crate.CrateMenu;
import com.whileytrue.hivecraft.energized.EnergizedBlock;
import com.whileytrue.hivecraft.energized.EnergizedBlockEntity;
import com.whileytrue.hivecraft.power.WakeApi;
import com.whileytrue.hivecraft.power.WakeTimers;
import com.whileytrue.hivecraft.recipe.EnchantedIngredient;
import com.whileytrue.hivecraft.salvage.Salvaging;
import com.whileytrue.hivecraft.turtle.RechargerUpgrade;
import dan200.computercraft.api.ComputerCraftAPI;
import dan200.computercraft.api.peripheral.PeripheralCapability;
import dan200.computercraft.api.turtle.ITurtleUpgrade;
import dan200.computercraft.api.upgrades.UpgradeType;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.flag.FeatureFlags;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.PickaxeItem;
import net.minecraft.world.item.Tiers;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.properties.NoteBlockInstrument;
import net.minecraft.world.level.material.MapColor;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.crafting.IngredientType;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.items.wrapper.InvWrapper;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;
import net.neoforged.neoforge.registries.NeoForgeRegistries;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * What v1's mod added to the game, brought over as it was (2.24.0): the silk mining turtle and the
 * recharging turtle, wake timers for sleeping computers, disk space by computer kind, the salvaging
 * table a computer can work, the Colony Bridge, the AR Controller, the three energized blocks and
 * the crates (two of v1's three). v1 registered all of it in its mod class; here it is in one class of its own.
 *
 * <p>All of it is built on CC: Tweaked, so this class is only loaded, and none of it exists, without
 * that mod (HiveCraft asks). The Colony Bridge also needs MineColonies and is left out without it.
 * Not brought over: the files v1 wrote for its app (status, inventories, force-loaded chunks,
 * backpack settings, item icons), which v2's app does not read.
 */
public final class HiveKit {
    private HiveKit() {}

    public static final String MOD_ID = HiveCraft.ID;
    public static final Logger LOG = LoggerFactory.getLogger(MOD_ID);
    private static final boolean COLONIES = ModList.get().isLoaded("minecolonies");

    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(MOD_ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(MOD_ID);
    private static final DeferredRegister<BlockEntityType<?>> BLOCK_ENTITIES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, MOD_ID);
    private static final DeferredRegister<MenuType<?>> MENUS = DeferredRegister.create(Registries.MENU, MOD_ID);
    private static final DeferredRegister<IngredientType<?>> INGREDIENTS = DeferredRegister.create(NeoForgeRegistries.Keys.INGREDIENT_TYPES, MOD_ID);
    private static final DeferredRegister<UpgradeType<? extends ITurtleUpgrade>> TURTLE_UPGRADES = DeferredRegister.create(ITurtleUpgrade.typeRegistry(), MOD_ID);

    /**
     * The tool of a silk mining turtle: a diamond pickaxe carrying silk touch. It has no recipe of
     * its own and never leaves its turtle (see {@code mixin/TurtleEquipCommandMixin}); the one way
     * to it is the silk turtle recipe, {@code data/hivecraft/recipe/silk_turtle.json}.
     */
    public static final DeferredItem<Item> SILK_PICKAXE = ITEMS.register("silk_pickaxe",
            () -> new PickaxeItem(Tiers.DIAMOND, new Item.Properties().attributes(PickaxeItem.createAttributes(Tiers.DIAMOND, 1.0F, -2.8F))));

    /**
     * The upgrade of a recharging turtle, which swaps batteries (see {@link RechargerUpgrade}).
     * Like the silk pickaxe it has no recipe of its own and {@code turtle.equipLeft/Right} leaves
     * it on; the one way to it is {@code data/hivecraft/recipe/recharger_turtle.json}.
     */
    public static final DeferredItem<Item> RECHARGER = ITEMS.registerSimpleItem("recharger", new Item.Properties().stacksTo(1));
    public static final DeferredHolder<UpgradeType<? extends ITurtleUpgrade>, UpgradeType<RechargerUpgrade>> RECHARGER_UPGRADE =
            TURTLE_UPGRADES.register("recharger", () -> UpgradeType.simpleWithCustomItem(RechargerUpgrade::new));

    /** The Colony Bridge: the way a computer changes things in a MineColonies colony. Null without MineColonies. */
    public static final DeferredBlock<ColonyBridgeBlock> COLONY_BRIDGE = !COLONIES ? null : BLOCKS.register("colony_bridge",
            () -> new ColonyBridgeBlock(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_ORANGE).strength(3.0F, 6.0F).requiresCorrectToolForDrops()));
    public static final DeferredItem<BlockItem> COLONY_BRIDGE_ITEM = !COLONIES ? null : ITEMS.registerSimpleBlockItem(COLONY_BRIDGE);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<ColonyBridgeBlockEntity>> COLONY_BRIDGE_ENTITY = !COLONIES ? null
            : BLOCK_ENTITIES.register("colony_bridge", () -> BlockEntityType.Builder.of(ColonyBridgeBlockEntity::new, COLONY_BRIDGE.get()).build(null));

    /**
     * The AR Controller: the block a computer will draw on its player's glasses through. A place
     * holder for now, a peripheral that knows only who placed it.
     */
    public static final DeferredBlock<ArControllerBlock> AR_CONTROLLER = BLOCKS.register("ar_controller",
            () -> new ArControllerBlock(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_LIGHT_BLUE).strength(3.0F, 6.0F).requiresCorrectToolForDrops()));
    public static final DeferredItem<BlockItem> AR_CONTROLLER_ITEM = ITEMS.registerSimpleBlockItem(AR_CONTROLLER);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<ArControllerBlockEntity>> AR_CONTROLLER_ENTITY =
            BLOCK_ENTITIES.register("ar_controller", () -> BlockEntityType.Builder.of(ArControllerBlockEntity::new, AR_CONTROLLER.get()).build(null));

    /**
     * A barrel's little siblings: two by two and three by three, so whatever fills one stops after four or
     * nine stacks. (v1 had three: its one-slot small crate is gone, and its crate and medium crate are
     * the small crate and the crate here.)
     */
    public static final DeferredBlock<CrateBlock> SMALL_CRATE = BLOCKS.register("small_crate", () -> new CrateBlock(2, crateProperties()));
    public static final DeferredBlock<CrateBlock> CRATE = BLOCKS.register("crate", () -> new CrateBlock(3, crateProperties()));
    public static final DeferredItem<BlockItem> SMALL_CRATE_ITEM = ITEMS.registerSimpleBlockItem(SMALL_CRATE);
    public static final DeferredItem<BlockItem> CRATE_ITEM = ITEMS.registerSimpleBlockItem(CRATE);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<CrateBlockEntity>> CRATE_ENTITY =
            BLOCK_ENTITIES.register("crate", () -> BlockEntityType.Builder.of(CrateBlockEntity::new, SMALL_CRATE.get(), CRATE.get()).build(null));
    public static final DeferredHolder<MenuType<?>, MenuType<CrateMenu>> SMALL_CRATE_MENU =
            MENUS.register("small_crate", () -> new MenuType<>(CrateMenu::small, FeatureFlags.VANILLA_SET));
    public static final DeferredHolder<MenuType<?>, MenuType<CrateMenu>> CRATE_MENU =
            MENUS.register("crate", () -> new MenuType<>(CrateMenu::crate, FeatureFlags.VANILLA_SET));

    /** The Energized Anvil, the Energized Enchanting Table and the Energized Brewing Stand: a computer crafts, enchants and brews with them (see {@link EnergizedBlock}). */
    public static final DeferredBlock<EnergizedBlock> ENERGIZED_ANVIL = BLOCKS.register("energized_anvil",
            () -> new EnergizedBlock(BlockBehaviour.Properties.of().mapColor(MapColor.METAL).requiresCorrectToolForDrops().strength(5.0F, 1200.0F).sound(SoundType.ANVIL)));
    public static final DeferredBlock<EnergizedBlock> ENERGIZED_ENCHANTING_TABLE = BLOCKS.register("energized_enchanting_table",
            () -> new EnergizedBlock(BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_PURPLE).instrument(NoteBlockInstrument.BASEDRUM).requiresCorrectToolForDrops().strength(5.0F, 1200.0F).lightLevel(state -> 7)));
    public static final DeferredBlock<EnergizedBlock> ENERGIZED_BREWING_STAND = BLOCKS.register("energized_brewing_stand",
            () -> new EnergizedBlock(BlockBehaviour.Properties.of().mapColor(MapColor.METAL).requiresCorrectToolForDrops().strength(5.0F, 1200.0F).lightLevel(state -> 1)));
    public static final DeferredItem<BlockItem> ENERGIZED_ANVIL_ITEM = ITEMS.registerSimpleBlockItem(ENERGIZED_ANVIL);
    public static final DeferredItem<BlockItem> ENERGIZED_ENCHANTING_TABLE_ITEM = ITEMS.registerSimpleBlockItem(ENERGIZED_ENCHANTING_TABLE);
    public static final DeferredItem<BlockItem> ENERGIZED_BREWING_STAND_ITEM = ITEMS.registerSimpleBlockItem(ENERGIZED_BREWING_STAND);
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<EnergizedBlockEntity>> ENERGIZED_ENTITY =
            BLOCK_ENTITIES.register("energized", () -> BlockEntityType.Builder.of(EnergizedBlockEntity::new, ENERGIZED_ANVIL.get(), ENERGIZED_ENCHANTING_TABLE.get(), ENERGIZED_BREWING_STAND.get()).build(null));

    private static BlockBehaviour.Properties crateProperties() {
        return BlockBehaviour.Properties.of().mapColor(MapColor.WOOD).instrument(NoteBlockInstrument.BASS).strength(2.5F).sound(SoundType.WOOD).ignitedByLava();
    }

    public static final DeferredHolder<IngredientType<?>, IngredientType<EnchantedIngredient>> ENCHANTED_INGREDIENT =
            INGREDIENTS.register("enchanted", () -> new IngredientType<>(EnchantedIngredient.CODEC));

    public static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        BLOCK_ENTITIES.register(modBus);
        MENUS.register(modBus);
        INGREDIENTS.register(modBus);
        TURTLE_UPGRADES.register(modBus);
        modBus.addListener(HiveKit::onCapabilities);
        modBus.addListener(HiveKit::onCreativeTabs);
        if (FMLEnvironment.dist.isClient()) {
            CrateScreen.register(modBus);
            TurtleModels.register(modBus);
        }
        ComputerCraftAPI.registerAPIFactory(WakeApi::new);
        if (ModList.get().isLoaded(Salvaging.MOD_ID)) Salvaging.registerPeripheral();
        NeoForge.EVENT_BUS.addListener(HiveKit::onServerStarted);
        NeoForge.EVENT_BUS.addListener(HiveKit::onServerTick);
    }

    /** The bridge, the controller and the energized blocks are peripherals on every side; a crate gives and takes items on every side. */
    private static void onCapabilities(RegisterCapabilitiesEvent event) {
        if (COLONIES) event.registerBlockEntity(PeripheralCapability.get(), COLONY_BRIDGE_ENTITY.get(), (bridge, side) -> bridge.peripheral());
        event.registerBlockEntity(PeripheralCapability.get(), AR_CONTROLLER_ENTITY.get(), (controller, side) -> controller.peripheral());
        event.registerBlockEntity(Capabilities.ItemHandler.BLOCK, CRATE_ENTITY.get(), (crate, side) -> new InvWrapper(crate));
        event.registerBlockEntity(PeripheralCapability.get(), ENERGIZED_ENTITY.get(), (energized, side) -> energized.peripheral());
        event.registerBlockEntity(Capabilities.ItemHandler.BLOCK, ENERGIZED_ENTITY.get(), (energized, side) -> energized.slotsFrom(side));
        event.registerBlockEntity(Capabilities.EnergyStorage.BLOCK, ENERGIZED_ENTITY.get(), (energized, side) -> energized.energy());
        event.registerBlockEntity(Capabilities.FluidHandler.BLOCK, ENERGIZED_ENTITY.get(), (energized, side) -> energized.experienceIn());
    }

    private static void onCreativeTabs(BuildCreativeModeTabContentsEvent event) {
        if (event.getTabKey() != CreativeModeTabs.FUNCTIONAL_BLOCKS) return;
        if (COLONIES) event.accept(COLONY_BRIDGE_ITEM.get());
        event.accept(AR_CONTROLLER_ITEM.get());
        event.accept(ENERGIZED_ANVIL_ITEM.get());
        event.accept(ENERGIZED_ENCHANTING_TABLE_ITEM.get());
        event.accept(ENERGIZED_BREWING_STAND_ITEM.get());
        event.accept(SMALL_CRATE_ITEM.get());
        event.accept(CRATE_ITEM.get());
    }

    /** Says in the log whether the disk space patch took: a changed CC: Tweaked must not pass unnoticed. */
    private static void onServerStarted(ServerStartedEvent event) {
        ComputerLimits.patchApplied().ifPresent(applied -> {
            if (applied) LOG.info("CC: Tweaked: disk space by kind, normal {} bytes, advanced {} bytes (0 = CC: Tweaked's own limit)",
                    HiveConfig.COMPUTER_SPACE_NORMAL.get(), HiveConfig.COMPUTER_SPACE_ADVANCED.get());
            else LOG.error("CC: Tweaked is NOT patched: every computer gets the same disk space");
        });
    }

    private static void onServerTick(ServerTickEvent.Post event) {
        if (event.getServer().getTickCount() % WakeTimers.TICKS_PER_SECOND == 0) WakeTimers.tick(event.getServer());
    }
}
