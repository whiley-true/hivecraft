package com.whileytrue.hivecraft.hive;

import com.whileytrue.hivecraft.HiveCraft;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.Map;
import net.minecraft.core.registries.Registries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTab;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.properties.NoteBlockInstrument;
import net.minecraft.world.level.material.MapColor;
import net.minecraft.world.level.material.PushReaction;
import com.whileytrue.hivecraft.compat.HiveMindNetwork;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredHolder;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * The HiveMind and what it is made of: the block itself, its four components (blocks too), the two
 * module casings and the modules ({@link HiveModule}), all in a creative tab of their own.
 *
 * <p>A placed HiveMind is confirmed with a right click, and from then makes a little power, takes
 * modules, and is its team's hive: one to a team, not broken or moved ({@link HiveMindBlock},
 * {@link HiveMindBlockEntity}, {@link HiveLands}). The rest (the game modes that let an enemy break
 * it, the UI it unlocks and the features each module adds) is still to be built.
 */
public final class HiveMind {
    private HiveMind() {}

    /** The four components, by the name each has in the registry after {@code hivemind_}. */
    public static final String[] COMPONENTS = {"power", "computer", "storage", "peripheral"};

    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(HiveCraft.ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(HiveCraft.ID);
    private static final DeferredRegister<BlockEntityType<?>> TYPES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, HiveCraft.ID);
    private static final DeferredRegister<CreativeModeTab> TABS = DeferredRegister.create(Registries.CREATIVE_MODE_TAB, HiveCraft.ID);
    private static final DeferredRegister<net.minecraft.world.item.crafting.RecipeSerializer<?>> RECIPES = DeferredRegister.create(Registries.RECIPE_SERIALIZER, HiveCraft.ID);
    /** The kind of recipe only a player's hand can make ({@code hivecraft:hand_crafted}): the four components'. */
    public static final DeferredHolder<net.minecraft.world.item.crafting.RecipeSerializer<?>, HandCraftedRecipe.Serializer> HAND_CRAFTED =
            RECIPES.register("hand_crafted", HandCraftedRecipe.Serializer::new);

    public static final DeferredBlock<HiveMindBlock> BLOCK = BLOCKS.register("hivemind", () -> new HiveMindBlock(
            casing().noOcclusion().lightLevel(state -> state.getValue(HiveMindBlock.ACTIVE) ? HiveMindBlock.LIGHT : 0)));
    public static final DeferredItem<BlockItem> ITEM = ITEMS.registerSimpleBlockItem("hivemind", BLOCK, new Item.Properties().stacksTo(1));
    public static final DeferredHolder<BlockEntityType<?>, BlockEntityType<HiveMindBlockEntity>> TYPE = TYPES.register("hivemind",
            () -> BlockEntityType.Builder.of(HiveMindBlockEntity::new, BLOCK.get()).build(null));
    /** Whether CC: Tweaked is installed, and so whether a HiveMind is part of the wired networks beside it. */
    public static final boolean NETWORKED = ModList.get().isLoaded("computercraft");

    /** The component blocks, in the order of {@link #COMPONENTS}. */
    public static final Map<String, DeferredBlock<HiveComponentBlock>> COMPONENT_BLOCKS = new LinkedHashMap<>();
    public static final Map<String, DeferredItem<BlockItem>> COMPONENT_ITEMS = new LinkedHashMap<>();

    public static final DeferredItem<Item> CASING = ITEMS.registerSimpleItem("module_casing");
    public static final DeferredItem<Item> ADVANCED_CASING = ITEMS.registerSimpleItem("advanced_module_casing");

    public static final Map<HiveModule, DeferredItem<HiveModuleItem>> MODULES = new EnumMap<>(HiveModule.class);

    static {
        for (String component : COMPONENTS) {
            String name = "hivemind_" + component + "_component";
            DeferredBlock<HiveComponentBlock> block = BLOCKS.register(name, () -> new HiveComponentBlock(casing()));
            COMPONENT_BLOCKS.put(component, block);
            COMPONENT_ITEMS.put(component, ITEMS.registerSimpleBlockItem(name, block, new Item.Properties().stacksTo(1)));
        }
        for (HiveModule module : HiveModule.values()) {
            MODULES.put(module, ITEMS.register(module.itemName(), () -> new HiveModuleItem(module, new Item.Properties().stacksTo(1))));
        }
    }

    public static final DeferredHolder<CreativeModeTab, CreativeModeTab> TAB = TABS.register("hivemind", () -> CreativeModeTab.builder()
            .title(Component.translatable("itemGroup.hivecraft.hivemind"))
            .icon(() -> ITEM.get().getDefaultInstance())
            .displayItems((parameters, output) -> {
                output.accept(ITEM);
                COMPONENT_ITEMS.values().forEach(output::accept);
                output.accept(CASING);
                output.accept(ADVANCED_CASING);
                MODULES.values().forEach(output::accept);
                output.accept(com.whileytrue.hivecraft.compat.WaystoneRules.FRAGMENT_ITEM);
            })
            .build());

    public static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        TABS.register(modBus);
        TYPES.register(modBus);
        RECIPES.register(modBus);
        // power, items and a wired network on every side of a HiveMind
        modBus.addListener((RegisterCapabilitiesEvent event) -> {
            event.registerBlockEntity(Capabilities.EnergyStorage.BLOCK, TYPE.get(), (mind, side) -> mind.power());
            event.registerBlockEntity(Capabilities.ItemHandler.BLOCK, TYPE.get(), (mind, side) -> mind.items());
        });
        if (NETWORKED) HiveMindNetwork.register(modBus);
    }

    /** Dark metal, as hard to mine and to blow up as the team chest, and no piston moves it. */
    private static BlockBehaviour.Properties casing() {
        return BlockBehaviour.Properties.of().mapColor(MapColor.COLOR_GRAY).instrument(NoteBlockInstrument.IRON_XYLOPHONE)
                .sound(SoundType.NETHERITE_BLOCK).requiresCorrectToolForDrops().strength(22.5f, 600.0f).pushReaction(PushReaction.BLOCK);
    }
}
