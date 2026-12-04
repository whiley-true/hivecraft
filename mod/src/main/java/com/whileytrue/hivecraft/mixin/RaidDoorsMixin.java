package com.whileytrue.hivecraft.mixin;

import com.whileytrue.hivecraft.colony.ColonyRules;
import com.whileytrue.hivecraft.world.RaidRules;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.goal.BreakDoorGoal;
import net.minecraft.world.entity.ai.goal.DoorInteractGoal;
import net.neoforged.fml.ModList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * Doors the setup keeps from raiders. A mob that breaks doors, the game's own zombie or one of MineColonies'
 * raiders (whose door breaking is built on the game's), does not begin on a door the setup protects
 * ({@link RaidRules#spared}); and where the setup has raiders breaking no doors at all, no mob begins on a
 * door that stands inside a colony. MineColonies' own setting stops its raiders; this stops the game's
 * zombies that Custom Raids sends as well.
 */
@Mixin(BreakDoorGoal.class)
public abstract class RaidDoorsMixin extends DoorInteractGoal {
    private RaidDoorsMixin(Mob mob) {
        super(mob);
    }

    @Inject(method = "canUse", at = @At("RETURN"), cancellable = true)
    private void hivecraft$leaveProtectedDoors(CallbackInfoReturnable<Boolean> may) {
        if (!may.getReturnValue() || !(this.mob.level() instanceof ServerLevel level)) return;
        if (RaidRules.spared(level.getBlockState(this.doorPos))) may.setReturnValue(false);
        else if (RaidRules.doorsHold() && ModList.get().isLoaded("minecolonies") && ColonyRules.inColony(level, this.doorPos)) may.setReturnValue(false);
    }
}
