package com.whileytrue.hivecraft.salvage;

import dev.shadowsoffire.placebo.cap.InternalItemHandler;

/** What {@code mixin/SalvagingTableTileMixin} gives Apotheosis' salvaging table: a grid of its own, and a way to its output. */
public interface GridTable {
    /** The twelve slots on the left of the screen, one item each, kept with the block. */
    InternalItemHandler hivecraft$grid();

    /** The six slots on the right: what salvaging made. */
    InternalItemHandler hivecraft$output();

    /** Whether the table had a redstone signal when it was last looked at: a signal that was not there before is a pulse. */
    boolean hivecraft$powered();

    void hivecraft$powered(boolean powered);
}
