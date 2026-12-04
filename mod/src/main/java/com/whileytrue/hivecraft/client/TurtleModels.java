package com.whileytrue.hivecraft.client;

import com.whileytrue.hivecraft.HiveKit;
import dan200.computercraft.api.client.turtle.RegisterTurtleModellersEvent;
import dan200.computercraft.api.client.turtle.TurtleUpgradeModeller;
import net.neoforged.bus.api.IEventBus;

/** How the mod's own turtle upgrades look on a turtle: the recharger shows its item flat on the side, as a tool does. */
public final class TurtleModels {
    private TurtleModels() {}

    /** Client only: called from the mod's constructor when there is a client to draw on. */
    public static void register(IEventBus modBus) {
        modBus.addListener((RegisterTurtleModellersEvent event) ->
                event.register(HiveKit.RECHARGER_UPGRADE.get(), TurtleUpgradeModeller.flatItem()));
    }
}
