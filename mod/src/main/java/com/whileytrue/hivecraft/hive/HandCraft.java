package com.whileytrue.hivecraft.hive;

import java.util.UUID;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.common.CommonHooks;
import net.neoforged.neoforge.common.util.FakePlayer;

/**
 * Who is crafting, while the game works out what a crafting table makes for a player (mixin/CraftingMenuMixin
 * says so, round the game's own look at the grid). A recipe that only a player's hand can make
 * (HandCraftedRecipe) asks here: anything else that looks recipes up (a crafter block, a turtle, an
 * autocrafter, a mechanical crafter) has nobody crafting, and finds no such recipe.
 */
public final class HandCraft {
    private static final ThreadLocal<Player> CRAFTER = new ThreadLocal<>();
    private static volatile UUID last; // whoever the game last looked at a grid for, a machine's stand-in too (the game tests ask)

    private HandCraft() {
    }

    /** The game begins to look at a crafting grid for this player. A machine's stand-in for a player is nobody. */
    public static void begin(Player player) {
        last = player.getUUID();
        if (player instanceof ServerPlayer && !(player instanceof FakePlayer)) CRAFTER.set(player);
    }

    public static void end() {
        CRAFTER.remove();
    }

    /** Whether a player is crafting by hand now: at a crafting table, or taking what it made. */
    public static boolean byHand() {
        Player taking = CommonHooks.getCraftingPlayer(); // set by the game while the grid is emptied
        return CRAFTER.get() != null || taking instanceof ServerPlayer && !(taking instanceof FakePlayer);
    }

    public static UUID last() {
        return last;
    }
}
