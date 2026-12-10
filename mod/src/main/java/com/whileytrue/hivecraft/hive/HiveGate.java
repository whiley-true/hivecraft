package com.whileytrue.hivecraft.hive;

import com.whileytrue.hivecraft.world.TeamLimits;
import com.whileytrue.hivecraft.world.Teams;
import java.util.Set;
import java.util.UUID;
import javax.annotation.Nullable;
import net.minecraft.core.BlockPos;
import net.minecraft.core.GlobalPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;

/**
 * What a team may have only once it has founded its hive (confirmed its HiveMind, {@link HiveLands}), so that
 * a team builds its hive first: ComputerCraft's computers and turtles, Refined Storage's controller, and
 * pocket computers (pack/unlock_gates.xlsx, "Behind a founded hive"; decided 2026-12-10).
 *
 * <p>The items are left alone: they are crafted, found and carried at any time (the HiveMind's Computer
 * Component takes two computers), so a team can stock up and place the lot once it founds. The gate is on
 * placing and using, never on a recipe, since autocrafters fire no crafting event.
 *
 * <ul>
 * <li><b>Placing.</b> A player whose team has no hive places none of {@link #gated}. Nothing that is not a
 *     player (a Create deployer, a turtle) places one anywhere but on the hive land of a team that has a hive;
 *     there a computer or a turtle is counted against that team ({@link TeamLimits}).</li>
 * <li><b>One standing from before</b> does not switch on: a computer or turtle written down against a team
 *     with no hive stays off (mixin/ServerComputerMixin asks {@link #mayRun}). One that no team is written
 *     down for (placed in creative, or where the setup has no limit on its kind) is left alone.</li>
 * <li><b>A pocket computer</b> is never placed: it does not open for a player whose team has no hive.</li>
 * </ul>
 *
 * <p>Only in a world with teams, and a player in creative is let by. Not held: a Refined Storage controller
 * standing from before, which works on.
 */
public final class HiveGate {
    private HiveGate() {}

    private static final Set<ResourceLocation> BLOCKS = Set.of(
            ResourceLocation.parse("computercraft:computer_normal"), ResourceLocation.parse("computercraft:computer_advanced"),
            ResourceLocation.parse("computercraft:turtle_normal"), ResourceLocation.parse("computercraft:turtle_advanced"));
    private static final Set<ResourceLocation> POCKETS = Set.of(
            ResourceLocation.parse("computercraft:pocket_computer_normal"), ResourceLocation.parse("computercraft:pocket_computer_advanced"));

    /** Whether a block waits for a founded hive: a computer, a turtle, or Refined Storage's controller in any colour (the creative one is out of the game). */
    public static boolean gated(ResourceLocation block) {
        if (BLOCKS.contains(block)) return true;
        return "refinedstorage".equals(block.getNamespace()) && (block.getPath().equals("controller") || block.getPath().endsWith("_controller"))
                && !block.getPath().contains("creative");
    }

    public static boolean gated(BlockState state) {
        return gated(BuiltInRegistries.BLOCK.getKey(state.getBlock()));
    }

    /** Whether a team has founded its hive. */
    public static boolean founded(MinecraftServer server, @Nullable UUID team) {
        return team != null && HiveLands.get(server).hiveOf(team) != null;
    }

    /** Whether a player may place and use what waits for a hive: always in a world with no teams, and in creative. */
    public static boolean open(Player player) {
        MinecraftServer server = player.getServer();
        return server == null || Teams.all().isEmpty() || player.isCreative() || founded(server, Teams.of(player));
    }

    /** A gated block is placed by a player whose team has a hive, or by a machine on the land of a team that has one. */
    public static void placing(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || Teams.all().isEmpty() || !gated(event.getPlacedBlock())) return;
        if (event.getEntity() instanceof Player player && !(player instanceof FakePlayer)) {
            if (open(player)) return;
            event.setCanceled(true);
            player.displayClientMessage(Component.translatable("hivecraft.gate.no_hive", event.getPlacedBlock().getBlock().getName()), true);
            return;
        }
        UUID land = HiveLands.get(level.getServer()).landAt(level.dimension(), event.getPos());
        if (land == null) {
            event.setCanceled(true);
            return;
        }
        TeamLimits.Kind kind = TeamLimits.Kind.of(event.getPlacedBlock());
        if (kind != null && !TeamLimits.placeFor(level, event.getPos(), land, kind, null)) event.setCanceled(true);
    }

    /** A pocket computer does not open for a player whose team has no hive. */
    public static void using(PlayerInteractEvent.RightClickItem event) {
        if (!POCKETS.contains(BuiltInRegistries.ITEM.getKey(event.getItemStack().getItem())) || open(event.getEntity())) return;
        event.setCanceled(true);
        event.setCancellationResult(InteractionResult.FAIL);
        if (!event.getLevel().isClientSide()) {
            event.getEntity().displayClientMessage(Component.translatable("hivecraft.gate.no_hive", event.getItemStack().getHoverName()), true);
        }
    }

    /**
     * Whether the computer or turtle standing here may switch on: not one written down against a team that
     * has no hive. Anything else (no computer here, nobody's, a world with no teams) may.
     */
    public static boolean mayRun(ServerLevel level, BlockPos pos) {
        if (Teams.all().isEmpty()) return true;
        TeamLimits.Kind kind = TeamLimits.Kind.of(level.getBlockState(pos));
        if (kind != TeamLimits.Kind.COMPUTER && kind != TeamLimits.Kind.TURTLE) return true;
        UUID team = TeamLimits.get(level.getServer()).teamAt(GlobalPos.of(level.dimension(), pos), kind);
        return team == null || founded(level.getServer(), team);
    }
}
