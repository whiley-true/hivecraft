package com.whileytrue.hivecraft.turtle;

import com.whileytrue.hivecraft.HiveKit;
import dan200.computercraft.api.peripheral.IPeripheral;
import dan200.computercraft.api.turtle.AbstractTurtleUpgrade;
import dan200.computercraft.api.turtle.ITurtleAccess;
import dan200.computercraft.api.turtle.ITurtleUpgrade;
import dan200.computercraft.api.turtle.TurtleSide;
import dan200.computercraft.api.turtle.TurtleUpgradeType;
import dan200.computercraft.api.upgrades.UpgradeType;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModList;

/**
 * The upgrade of a recharging turtle: a peripheral of type {@code recharger} that swaps the
 * battery of the computer or turtle next to it (or its own) for one in its inventory. The one way
 * to it is the recipe, {@code data/hivecraft/recipe/recharger_turtle.json}; without CC: Battery
 * there is nothing to swap and the upgrade is no peripheral at all.
 */
public final class RechargerUpgrade extends AbstractTurtleUpgrade {
    public RechargerUpgrade(ItemStack item) {
        super(TurtleUpgradeType.PERIPHERAL, "upgrade.hivecraft.recharger.adjective", item);
    }

    @Override
    public UpgradeType<? extends ITurtleUpgrade> getType() {
        return HiveKit.RECHARGER_UPGRADE.get();
    }

    @Override
    public IPeripheral createPeripheral(ITurtleAccess turtle, TurtleSide side) {
        return ModList.get().isLoaded(Batteries.MOD_ID) ? new RechargerPeripheral(turtle, side) : null;
    }
}
