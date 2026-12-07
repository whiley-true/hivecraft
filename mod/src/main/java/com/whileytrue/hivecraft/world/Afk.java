package com.whileytrue.hivecraft.world;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.food.FoodData;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.ServerChatEvent;
import net.neoforged.neoforge.event.entity.player.AttackEntityEvent;
import net.neoforged.neoforge.event.entity.player.PlayerContainerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * Who is away from their keyboard (since mod 2.74.0). A player is away once they have neither moved, turned
 * nor used anything for the world's Global AFK Detection Time (the setup's "afk_seconds" under "hivecraft",
 * set on the app's Set up game page: HiveWorldData.afkSeconds, 90 where the setup says nothing), and is
 * back the moment they do any of them. Using is what the server
 * hears of: a click on a block, with an item or on a mob, a hit, a container opened, a line of chat. Looked
 * at every tick for every player, on the server.
 *
 * A player carried along counts as moving: one in a cart, or pushed about by water, is not away.
 *
 * A world whose setup has "afk_starves" off (HiveWorldData.afkStarves; off unless the setup says otherwise)
 * spares a player who is away hunger: while they are away their food and saturation go no lower, whatever
 * would have taken them (the exhaustion they had is let go), and hunger does not hurt them (WorldRules.starving).
 * They are as hungry when they come back as when they went. With it on nothing here changes the game.
 *
 * The game's record counts the time a player is away by the same rule (RecordTracker).
 */
public final class Afk {
    /** What is known of a player only while they are in the game. */
    private static final class Seen {
        Vec3 at;
        float yaw, pitch;
        int idle; // ticks since they last moved, turned or used anything
        boolean held; // whether food and saturation are being kept through this tick
        int food;
        float saturation;
    }

    private static final Map<UUID, Seen> SEEN = new HashMap<>();

    private Afk() {
    }

    public static void register() {
        NeoForge.EVENT_BUS.addListener((PlayerTickEvent.Pre event) -> before(event.getEntity()));
        NeoForge.EVENT_BUS.addListener((PlayerTickEvent.Post event) -> after(event.getEntity()));
        NeoForge.EVENT_BUS.addListener((PlayerInteractEvent.RightClickBlock event) -> active(event.getEntity()));
        NeoForge.EVENT_BUS.addListener((PlayerInteractEvent.RightClickItem event) -> active(event.getEntity()));
        NeoForge.EVENT_BUS.addListener((PlayerInteractEvent.LeftClickBlock event) -> active(event.getEntity()));
        NeoForge.EVENT_BUS.addListener((PlayerInteractEvent.EntityInteract event) -> active(event.getEntity()));
        NeoForge.EVENT_BUS.addListener((AttackEntityEvent event) -> active(event.getEntity()));
        NeoForge.EVENT_BUS.addListener((PlayerContainerEvent.Open event) -> active(event.getEntity()));
        NeoForge.EVENT_BUS.addListener((ServerChatEvent event) -> active(event.getPlayer()));
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedInEvent event) -> forget(event.getEntity()));
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent event) -> forget(event.getEntity()));
    }

    /** Only the server's players are looked at: a game's window ticks its own copy of the player on another thread. */
    private static boolean counts(Player player) {
        return !player.level().isClientSide && !(player instanceof FakePlayer);
    }

    /** The player has done something: they are not away, however long they had been. */
    public static void active(Player player) {
        if (!counts(player)) return;
        Seen seen = SEEN.get(player.getUUID());
        if (seen != null) seen.idle = 0;
    }

    public static void forget(Player player) {
        if (counts(player)) SEEN.remove(player.getUUID());
    }

    /** Whether the player has been idle for the Global AFK Detection Time. */
    public static boolean away(Player player) {
        Seen seen = SEEN.get(player.getUUID());
        MinecraftServer server = player.getServer();
        return seen != null && server != null && seen.idle >= ticks(server);
    }

    /** The world's Global AFK Detection Time, in ticks. */
    public static int ticks(MinecraftServer server) {
        return HiveWorldData.get(server).afkSeconds() * 20;
    }

    /** Whether hunger passes this player by for now: they are away, in a world where the away do not starve. */
    public static boolean spared(Player player) {
        MinecraftServer server = player.getServer();
        return server != null && away(player) && !HiveWorldData.get(server).afkStarves();
    }

    /** The start of a player's tick: whether they have moved or turned since the last, and, where hunger
     *  passes them by, what they have to eat now. */
    public static void before(Player player) {
        if (!counts(player)) return;
        Seen seen = SEEN.computeIfAbsent(player.getUUID(), id -> new Seen());
        Vec3 at = player.position();
        boolean moved = seen.at == null || !seen.at.equals(at) || seen.yaw != player.getYRot() || seen.pitch != player.getXRot();
        seen.idle = moved ? 0 : seen.idle + 1;
        seen.at = at;
        seen.yaw = player.getYRot();
        seen.pitch = player.getXRot();
        seen.held = spared(player);
        if (seen.held) {
            FoodData food = player.getFoodData();
            food.setExhaustion(0);
            seen.food = food.getFoodLevel();
            seen.saturation = food.getSaturationLevel();
        }
    }

    /** The end of a player's tick: what the tick took of their food and saturation is given back. */
    public static void after(Player player) {
        Seen seen = counts(player) ? SEEN.get(player.getUUID()) : null;
        if (seen == null || !seen.held) return;
        seen.held = false;
        FoodData food = player.getFoodData();
        if (food.getFoodLevel() < seen.food) food.setFoodLevel(seen.food);
        if (food.getSaturationLevel() < seen.saturation) food.setSaturation(seen.saturation);
    }
}
