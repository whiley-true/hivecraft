package com.whileytrue.hivecraft.mixin;

import com.whileytrue.hivecraft.salvage.GridTable;
import com.whileytrue.hivecraft.salvage.Salvaging;
import dev.shadowsoffire.apotheosis.affix.salvaging.SalvagingTableTile;
import dev.shadowsoffire.placebo.cap.InternalItemHandler;
import dev.shadowsoffire.placebo.menu.BlockEntityMenu;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.MenuType;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.Redirect;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * The salvaging screen shows the table's own grid (see {@link Salvaging}) where it had twelve
 * slots of its own, so what a pipe put in is there to see, and closing the screen leaves the grid
 * as it is in place of handing the items back.
 *
 * <p>Written against Apotheosis 8.3.6; {@code require} makes a changed method fail at load.
 */
@Pseudo
@Mixin(targets = Salvaging.MENU, remap = false)
public abstract class SalvagingMenuMixin extends BlockEntityMenu<SalvagingTableTile> {
    private SalvagingMenuMixin(MenuType<?> type, int id, Inventory inventory, BlockPos pos) {
        super(type, id, inventory, pos);
    }

    @Redirect(method = "<init>", at = @At(value = "NEW", target = "dev/shadowsoffire/placebo/cap/InternalItemHandler"), require = 1, remap = false)
    private InternalItemHandler hivecraft$theTablesGrid(int size) {
        return tile instanceof GridTable table ? table.hivecraft$grid() : new InternalItemHandler(size);
    }

    @Inject(method = "removed", at = @At("HEAD"), cancellable = true, require = 1, remap = false)
    private void hivecraft$theGridStays(Player player, CallbackInfo done) {
        if (tile instanceof GridTable) {
            super.removed(player);
            done.cancel();
        }
    }
}
