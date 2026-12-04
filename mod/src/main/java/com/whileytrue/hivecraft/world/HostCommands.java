package com.whileytrue.hivecraft.world;

import com.google.gson.JsonElement;
import com.google.gson.JsonParser;
import com.mojang.authlib.GameProfile;
import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.context.ParsedCommandNode;
import java.util.List;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.ServerOpListEntry;
import net.neoforged.neoforge.event.CommandEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;

/**
 * Whether the host may run commands alone, with no vote ("host_commands" in the setup's world).
 *
 * On: the host has every command. In a player's own game that is opened to others, where the game's own
 * commands are off for the world, the player whose game it is is made an operator of the highest standing
 * when they join, which is what gives them every command there. On a server that runs on its own the host is whoever its owner has made
 * an operator, and has commands already.
 *
 * Off: the host has no commands of their own. A player, operator or not, can run only what anyone can (the
 * commands that ask for no permission: /hivecraft vote, /msg and the like) and HiveCraft's own
 * (/hivecraft ...), which each say who may run them and which the host needs to keep the game going: the
 * link to the app, the settings, the teams. Anything else is refused with a line saying a vote can run it.
 * The player whose own game it is is no operator. What a vote passes is run by the server and is not
 * touched (CommandVotes), and neither is the server's own console.
 *
 * A world with no setup, or a setup from before it said either way, is left as the game has it.
 */
public final class HostCommands {
    /** The standing that has every command. */
    public static final int HOST_LEVEL = 4;
    /** What the setup says: null = nothing. */
    private static Boolean allowed;

    private HostCommands() {
    }

    public static void started(MinecraftServer server) {
        allowed = read(HiveWorldData.get(server).setup());
    }

    public static void stopped() {
        allowed = null;
    }

    /** Whether a setup lets the host run commands alone; null where it does not say. */
    public static Boolean read(String setup) {
        try {
            JsonElement on = JsonParser.parseString(setup).getAsJsonObject().getAsJsonObject("world").get("host_commands");
            return on != null && on.isJsonPrimitive() && on.getAsJsonPrimitive().isBoolean() ? on.getAsBoolean() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** For the tests: what to go by, in place of the setup. */
    public static void set(Boolean now) {
        allowed = now;
    }

    /** The player whose own game is the server is an operator where the host has commands, and none where not. */
    public static void joined(PlayerEvent.PlayerLoggedInEvent event) {
        if (allowed == null || !(event.getEntity() instanceof ServerPlayer player)) return;
        if (player.server.isSingleplayerOwner(player.getGameProfile())) standing(player.server, player.getGameProfile());
    }

    /** Gives the player whose own game is the server the standing the setup has for the host: an operator where the host has commands, none where not. */
    public static void standing(MinecraftServer server, GameProfile owner) {
        if (allowed == null) return;
        ServerOpListEntry entry = server.getPlayerList().getOps().get(owner);
        if (allowed && (entry == null || entry.getLevel() < HOST_LEVEL)) {
            // written down at the highest standing, which is what "every command" takes: the game's own way of
            // making an operator gives the standing its settings name, which in a player's own game is less
            server.getPlayerList().getOps().add(new ServerOpListEntry(owner, HOST_LEVEL, true));
        } else if (!allowed && entry != null) {
            server.getPlayerList().getOps().remove(owner);
        } else {
            return;
        }
        ServerPlayer online = server.getPlayerList().getPlayer(owner.getId());
        if (online != null) server.getPlayerList().sendPlayerPermissionLevel(online); // their own game learns of it
    }

    /** Whether a command typed by a player is one the host's being without commands stops: not HiveCraft's own, and not one anyone may run. */
    public static boolean stops(ParseResults<CommandSourceStack> typed) {
        List<ParsedCommandNode<CommandSourceStack>> nodes = typed.getContext().getNodes();
        if (nodes.isEmpty()) return false; // no command at all: the game says so itself
        String first = nodes.get(0).getNode().getName();
        if (first.equals("hivecraft")) return false;
        return !nodes.get(0).getNode().canUse(typed.getContext().getSource().withPermission(0));
    }

    /** With the host's commands off, a player's command that needs an operator's standing is refused. */
    public static void typed(CommandEvent event) {
        if (!Boolean.FALSE.equals(allowed)) return;
        CommandSourceStack source = event.getParseResults().getContext().getSource();
        if (!(source.getEntity() instanceof ServerPlayer) || !stops(event.getParseResults())) return;
        event.setCanceled(true);
        source.sendFailure(Component.translatable("hivecraft.host_commands.off"));
    }
}
