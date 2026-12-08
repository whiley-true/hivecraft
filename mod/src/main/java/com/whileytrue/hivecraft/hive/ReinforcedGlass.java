package com.whileytrue.hivecraft.hive;

import com.whileytrue.hivecraft.HiveCraft;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.TransparentBlock;
import net.minecraft.world.level.block.state.BlockBehaviour;
import net.minecraft.world.level.block.state.properties.NoteBlockInstrument;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.event.BuildCreativeModeTabContentsEvent;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

/**
 * Reinforced glass, brought over from v1: glass in a steel frame, for a window onto something that
 * may blow up, and what the HiveMind's parts are glazed with. Plain glass gives way to any explosion
 * (blast resistance 0.3), this one to none, nor to a wither or the dragon (the {@code wither_immune}
 * and {@code dragon_immune} tags). It breaks in twice the time glass does ({@link #HARDNESS}, glass's 0.3
 * doubled), with any tool or none: no tool is quicker on it, as none is on glass. It drops itself.
 */
public final class ReinforcedGlass {
    private ReinforcedGlass() {}

    /** Bedrock's blast resistance. */
    public static final float BLAST_PROOF = 3_600_000.0F;
    /** Twice glass's hardness, so it takes twice as long to break. */
    public static final float HARDNESS = 0.6F;

    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(HiveCraft.ID);
    private static final DeferredRegister.Items ITEMS = DeferredRegister.createItems(HiveCraft.ID);

    public static final DeferredBlock<TransparentBlock> BLOCK = BLOCKS.register("reinforced_glass",
            () -> new TransparentBlock(BlockBehaviour.Properties.of().instrument(NoteBlockInstrument.HAT).strength(HARDNESS, BLAST_PROOF).sound(SoundType.GLASS).noOcclusion()
                    .isValidSpawn((state, level, pos, type) -> false).isRedstoneConductor((state, level, pos) -> false)
                    .isSuffocating((state, level, pos) -> false).isViewBlocking((state, level, pos) -> false)));
    public static final DeferredItem<BlockItem> ITEM = ITEMS.registerSimpleBlockItem(BLOCK);

    public static void register(IEventBus modBus) {
        BLOCKS.register(modBus);
        ITEMS.register(modBus);
        modBus.addListener((BuildCreativeModeTabContentsEvent event) -> {
            if (event.getTabKey() == CreativeModeTabs.BUILDING_BLOCKS) event.accept(ITEM);
        });
    }
}
