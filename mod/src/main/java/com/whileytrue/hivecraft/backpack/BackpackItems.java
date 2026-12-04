package com.whileytrue.hivecraft.backpack;

import net.minecraft.world.item.Item;
import net.neoforged.fml.ModList;

/** The door to the Sophisticated Backpacks classes for code that must load without that mod. */
public final class BackpackItems {
    private BackpackItems() {}

    public static boolean loaded() {
        return ModList.get().isLoaded(Backpacks.MOD_ID);
    }

    /** A new Backpack Link item; call only when {@link #loaded()}. */
    public static Item link() {
        return Backpacks.link();
    }
}
