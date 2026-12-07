package com.whileytrue.hivecraft.world;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.mojang.authlib.GameProfile;
import com.mojang.logging.LogUtils;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;

/**
 * The changes to the teams, and to the world's settings, that are asked for in the app. The game cannot be reached from the app, so the
 * app hands them over in its answer to a heartbeat (AppLink), as orders: each has an id and a kind, and is
 * carried out here by the rules the /hivecraft commands go by, on the game's own thread. How it went, and a
 * line saying so, goes back with the next heartbeat.
 *
 *   move        player, team, by    puts a player on a team. by "host": as /hivecraft team set. by "player":
 *                                   the player asked for themself, and is held to what they could do in the
 *                                   game: /hivecraft join with no team, /hivecraft switch from one
 *   spectate    player              as /hivecraft team spectate
 *   leader      team, player        as /hivecraft team leader
 *   ally_offer  team, to            as the team's leader's /hivecraft ally with
 *   ally_withdraw team, to          as the team's leader's /hivecraft ally withdraw
 *   ally_leave  team                as the team's leader's /hivecraft ally leave
 *   ally_set    team, alliance      as /hivecraft ally set; no alliance = none
 *   defeat      team                as /hivecraft team defeat
 *   restore     team                as /hivecraft team restore
 *   rename      team, name          gives a team (1 to 5) another name, of 1 to 40 characters and no other
 *                                   team's (Teams.rename); the app writes the event from the next roster
 *   claim, unclaim, load, unload    team, dimension, chunks: a team's chunks claimed, given up, kept loaded
 *                                   or no longer, from the app's Map page (compat/AppClaims)
 *   setting     setting, value      one of the System settings the host may change while the world runs
 *                                   (LiveSettings): its id and the number it is now, 0 for off. The only
 *                                   way one is changed; it needs no teams. Every player is told in chat
 *
 * The app has already seen to who may ask for what (the host, a player for themself, a team's leader). What
 * is checked here is what the game alone knows for sure: room on a team, a team that is out, who is on it.
 * A player is named by their Minecraft name: one who is online, on the roster, or known to the server.
 */
public final class AppOrders {
    private static final Logger LOGGER = LogUtils.getLogger();

    /** How an order went: whether it was carried out, and the line that says so. */
    public record Outcome(boolean ok, String message) {
        static Outcome done(Component line) {
            return new Outcome(true, line.getString());
        }

        static Outcome refused(Component line) {
            return new Outcome(false, line.getString());
        }
    }

    private AppOrders() {
    }

    /** Carries out the orders the app has handed over since the last look, and has the link report each. */
    static void carryOut(MinecraftServer server, AppLink app) {
        for (JsonObject order = app.order(); order != null; order = app.order()) {
            Outcome outcome;
            try {
                outcome = apply(server, order);
            } catch (RuntimeException e) { // an order this game cannot read: said, not thrown at the game
                LOGGER.warn("HiveCraft could not carry out the app's order {}", order, e);
                outcome = new Outcome(false, "The game could not read the order.");
            }
            JsonObject result = new JsonObject();
            result.add("id", order.get("id"));
            result.addProperty("ok", outcome.ok());
            result.addProperty("message", outcome.message());
            app.report(result);
            LOGGER.info("HiveCraft: the app's order {} was {}: {}", order, outcome.ok() ? "carried out" : "refused", outcome.message());
        }
    }

    /** Carries out one order. */
    public static Outcome apply(MinecraftServer server, JsonObject order) {
        String kind = order.get("kind").getAsString();
        if (kind.equals("setting")) {
            String refused = LiveSettings.set(server, text(order, "setting"), order.get("value").getAsDouble());
            // every player is told: a change made in the app shows nowhere else in the game
            if (refused == null) server.getPlayerList().broadcastSystemMessage(notice(server, text(order, "setting")), false);
            return new Outcome(refused == null, refused == null ? text(order, "setting") + " is now " + order.get("value").getAsString() : refused);
        }
        if (Teams.all().isEmpty()) return Outcome.refused(Component.translatable("hivecraft.team.none"));
        return switch (kind) {
            case "move" -> move(server, text(order, "player"), order.get("team").getAsInt(), !"player".equals(text(order, "by")));
            case "spectate" -> spectate(server, text(order, "player"));
            case "leader" -> leader(server, order.get("team").getAsInt(), text(order, "player"));
            case "ally_offer" -> offer(server, order.get("team").getAsInt(), order.get("to").getAsInt());
            case "ally_withdraw" -> withdraw(server, order.get("team").getAsInt(), order.get("to").getAsInt());
            case "ally_leave" -> leave(server, order.get("team").getAsInt());
            case "ally_set" -> ally(server, order.get("team").getAsInt(), text(order, "alliance"));
            case "rename" -> rename(server, order.get("team").getAsInt(), text(order, "name").trim());
            case "defeat", "restore" -> defeat(server, order.get("team").getAsInt(), kind.equals("defeat"));
            case "claim", "unclaim", "load", "unload" -> claims(server, kind, order);
            default -> new Outcome(false, "This game knows no order \"" + kind + "\".");
        };
    }

    /** A team's chunks claimed, given up, kept loaded or no longer: FTB Chunks' doing, so only with it and FTB Teams installed. */
    private static Outcome claims(MinecraftServer server, String kind, JsonObject order) {
        if (!net.neoforged.fml.ModList.get().isLoaded("ftbchunks") || !net.neoforged.fml.ModList.get().isLoaded("ftbteams")) {
            return new Outcome(false, "This game has no FTB Chunks, so nothing is claimed.");
        }
        return com.whileytrue.hivecraft.compat.AppClaims.change(server, kind, order.get("team").getAsInt(), text(order, "dimension"), order.getAsJsonArray("chunks"));
    }

    /** The line every player is sent in chat when the host changes a setting in the app. */
    public static Component notice(MinecraftServer server, String setting) {
        return Component.translatable("hivecraft.setting.changed", LiveSettings.words(server, SystemSettings.byId(setting)));
    }

    private static String text(JsonObject from, String name) {
        JsonElement value = from.get(name);
        return value != null && value.isJsonPrimitive() ? value.getAsString() : "";
    }

    /** The player of this name: one who is online, else one on the roster, else one the server knows; or null. */
    private static GameProfile player(MinecraftServer server, String name) {
        ServerPlayer online = server.getPlayerList().getPlayerByName(name);
        if (online != null) return online.getGameProfile();
        TeamRoster.Member member = TeamRoster.get(server).named(name);
        if (member != null) return new GameProfile(member.id(), member.name());
        return server.getProfileCache() == null || name.isEmpty() ? null : server.getProfileCache().get(name).orElse(null);
    }

    private static Outcome unknown(String name) {
        return Outcome.refused(Component.translatable("hivecraft.order.no_player", name));
    }

    private static Outcome move(MinecraftServer server, String name, int number, boolean byHost) {
        GameProfile player = player(server, name);
        if (player == null) return unknown(name);
        TeamRoster roster = TeamRoster.get(server);
        Teams.Team team = Teams.byNumber(number);
        if (team == null) return Outcome.refused(Component.translatable("hivecraft.team.unknown", number));
        if (roster.teamOf(player.getId()) == number) return Outcome.done(Component.translatable("hivecraft.switch.same", Teams.named(team)));
        String refusal;
        if (byHost) {
            refusal = roster.isDefeated(number) ? "hivecraft.team.is_defeated"
                    : Teams.room(roster, team, player.getId(), player.getName()) ? null : "hivecraft.team.full";
        } else if (roster.teamOf(player.getId()) == TeamRoster.NONE) { // as /hivecraft join
            refusal = !Teams.mayPick(roster, player.getId()) ? "hivecraft.team.join.not_yours"
                    : number == Teams.DEFEATED ? "hivecraft.team.unknown"
                    : roster.isDefeated(number) ? "hivecraft.team.is_defeated"
                    : Teams.room(roster, team, player.getId(), player.getName()) ? null : "hivecraft.team.full";
        } else { // as /hivecraft switch
            refusal = Teams.switchRefusal(roster, player.getId(), player.getName(), number);
        }
        if (refusal != null) return Outcome.refused(Component.translatable(refusal, refusal.endsWith(".unknown") ? number : Teams.named(team)));
        Teams.assign(server, player.getId(), player.getName(), number);
        return Outcome.done(Component.translatable("hivecraft.team.set", player.getName(), Teams.named(team)));
    }

    private static Outcome spectate(MinecraftServer server, String name) {
        GameProfile player = player(server, name);
        if (player == null) return unknown(name);
        TeamRoster roster = TeamRoster.get(server);
        if (roster.teamOf(player.getId()) != TeamRoster.SPECTATOR) {
            if (!Teams.roomToWatch(roster)) return Outcome.refused(Component.translatable("hivecraft.team.no_spectators"));
            Teams.assign(server, player.getId(), player.getName(), TeamRoster.SPECTATOR);
        }
        return Outcome.done(Component.translatable("hivecraft.team.set_watching", player.getName()));
    }

    private static Outcome leader(MinecraftServer server, int number, String name) {
        Teams.Team team = Teams.byNumber(number);
        if (team == null) return Outcome.refused(Component.translatable("hivecraft.team.unknown", number));
        TeamRoster.Member member = TeamRoster.get(server).named(name);
        if (member == null || member.team() != number) return Outcome.refused(Component.translatable("hivecraft.team.leader.not_member", Teams.named(team)));
        Teams.lead(server, team, member.id(), member.name());
        return Outcome.done(Component.translatable("hivecraft.team.leader.set", member.name(), Teams.named(team)));
    }

    private static Outcome offer(MinecraftServer server, int from, int to) {
        Teams.Team mine = Teams.byNumber(from);
        Teams.Team theirs = Teams.byNumber(to);
        if (mine == null || theirs == null) return Outcome.refused(Component.translatable("hivecraft.team.unknown", mine == null ? from : to));
        TeamAlliances.Result result = TeamAlliances.offering(server, mine, to);
        return switch (result) {
            case OFFERED -> Outcome.done(Component.translatable("hivecraft.ally.offered", Teams.named(theirs)));
            case ALLIED -> Outcome.done(Component.translatable("hivecraft.ally.allied", Teams.named(mine), Teams.named(theirs), TeamAlliances.get(server).of(to)));
            default -> Outcome.refused(Component.translatable("hivecraft.ally." + result.name().toLowerCase(java.util.Locale.ROOT), to));
        };
    }

    private static Outcome withdraw(MinecraftServer server, int from, int to) {
        Teams.Team mine = Teams.byNumber(from);
        Teams.Team theirs = Teams.byNumber(to);
        if (mine == null || theirs == null) return Outcome.refused(Component.translatable("hivecraft.team.unknown", mine == null ? from : to));
        TeamAlliances.Result result = TeamAlliances.withdrawing(server, mine, to);
        return result == TeamAlliances.Result.WITHDRAWN ? Outcome.done(Component.translatable("hivecraft.ally.withdrawn", Teams.named(theirs)))
                : Outcome.refused(Component.translatable("hivecraft.ally." + result.name().toLowerCase(java.util.Locale.ROOT), to));
    }

    private static Outcome leave(MinecraftServer server, int number) {
        Teams.Team team = Teams.byNumber(number);
        if (team == null) return Outcome.refused(Component.translatable("hivecraft.team.unknown", number));
        String alliance = TeamAlliances.get(server).of(number);
        TeamAlliances.Result result = TeamAlliances.leaving(server, team);
        return result == TeamAlliances.Result.LEFT ? Outcome.done(Component.translatable("hivecraft.ally.left", Teams.named(team), alliance))
                : Outcome.refused(Component.translatable("hivecraft.ally." + result.name().toLowerCase(java.util.Locale.ROOT), number));
    }

    private static Outcome ally(MinecraftServer server, int number, String alliance) {
        Teams.Team team = Teams.byNumber(number);
        if (team == null || number == Teams.DEFEATED) return Outcome.refused(Component.translatable("hivecraft.team.unknown", number));
        boolean none = alliance.isBlank();
        if (!TeamAlliances.setting(server, team, none ? null : alliance.trim())) return Outcome.refused(Component.translatable("hivecraft.ally.off"));
        return Outcome.done(none ? Component.translatable("hivecraft.ally.set_none", Teams.named(team))
                : Component.translatable("hivecraft.ally.set", Teams.named(team), alliance.trim()));
    }

    private static Outcome rename(MinecraftServer server, int number, String name) {
        String refusal = Teams.renameRefusal(number, name);
        if (refusal != null) return Outcome.refused(Component.translatable(refusal, refusal.endsWith(".unknown") ? number : name));
        String was = Teams.byNumber(number).name();
        Teams.rename(server, number, name);
        return Outcome.done(Component.translatable("hivecraft.team.renamed", was, name));
    }

    private static Outcome defeat(MinecraftServer server, int number, boolean out) {
        Teams.Team team = Teams.byNumber(number);
        if (team == null || number == Teams.DEFEATED) return Outcome.refused(Component.translatable("hivecraft.team.unknown", number));
        if (out ? !Teams.defeat(server, number) : !Teams.restore(server, number)) {
            return Outcome.refused(Component.translatable(out ? "hivecraft.team.is_defeated" : "hivecraft.team.not_defeated", Teams.named(team)));
        }
        return Outcome.done(Component.translatable(out ? "hivecraft.team.defeated" : "hivecraft.team.restored", Teams.named(team)));
    }
}
