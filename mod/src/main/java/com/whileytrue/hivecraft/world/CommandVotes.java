package com.whileytrue.hivecraft.world;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

/**
 * Players vote to have a command run. The game's own commands are off for everyone in a HiveCraft world;
 * where the setup lets them ("commands" in its world), a player calls a vote on one and the rest answer:
 *
 *   /hivecraft vote call <command>   calls a vote on a command, written as it would be typed, with or
 *                                    without its slash. Whoever calls it has voted yes.
 *   /hivecraft vote yes | no         answers the vote that is open; an answer can be changed
 *   /hivecraft vote                  says what is being voted on, and how it stands
 *
 * Who has a vote is the setup's choice:
 *
 *   online_vote     the players online now who are on a team
 *   player_vote     every player on a team, online or not
 *   starting_vote   the players the host ticked as starting ("starting_players"), online or not;
 *                   whoever joined later has none
 *   off             nobody: there are no votes
 *
 * A vote passes when the yeses reach command_vote_percent of those who have a vote (51 where the setup
 * does not say; one at least), and the command is then run as the server's console would run it. It fails
 * when enough have said no that it cannot pass, or after VOTE_SECONDS with too few yeses. One vote is open
 * at a time. A few commands can never be voted on (BARRED): those that hand out the host's powers or stop
 * the server, and HiveCraft's own, which are the host's. Nothing is kept across a restart: an open vote is
 * dropped.
 */
public final class CommandVotes {
    public static final int VOTE_SECONDS = 120;
    /** The commands no vote can run, by their first word. */
    public static final Set<String> BARRED = Set.of("op", "deop", "stop", "hivecraft", "whitelist", "ban", "ban-ip", "pardon", "pardon-ip",
            "save-off", "publish", "debug", "perf", "jfr");

    /** Who has a vote. */
    public enum Mode { OFF, ONLINE, PLAYERS, STARTING }

    /** @param percent the share of the votes a command needs */
    public record Rules(Mode mode, int percent, Set<String> starting) {
    }

    private static final Rules NONE = new Rules(Mode.OFF, HostSettings.DEFAULT_VOTE_PERCENT, Set.of());
    private static Rules rules = NONE;
    private static String command; // what is being voted on; null = no vote is open
    private static String calledBy;
    private static long until; // the tick the vote closes at
    private static final Set<String> yes = new HashSet<>(); // names, in lower case
    private static final Set<String> no = new HashSet<>();

    private CommandVotes() {
    }

    public static void started(MinecraftServer server) {
        stopped();
        rules = read(HiveWorldData.get(server).setup());
    }

    public static void stopped() {
        rules = NONE;
        close();
    }

    private static void close() {
        command = null;
        calledBy = null;
        yes.clear();
        no.clear();
    }

    /** The rules a setup sets; a world with no setup, or one that cannot be read, has no votes. */
    public static Rules read(String setup) {
        try {
            JsonObject root = JsonParser.parseString(setup).getAsJsonObject();
            JsonObject world = root.getAsJsonObject("world");
            Mode mode = !world.has("commands") ? Mode.OFF : switch (world.get("commands").getAsString()) {
                case "online_vote" -> Mode.ONLINE;
                case "player_vote" -> Mode.PLAYERS;
                case "starting_vote" -> Mode.STARTING;
                default -> Mode.OFF;
            };
            JsonElement percent = world.get("command_vote_percent");
            Set<String> starting = new HashSet<>();
            JsonObject teams = root.getAsJsonObject("teams");
            if (teams != null && teams.has("starting_players") && teams.get("starting_players").isJsonArray()) {
                teams.getAsJsonArray("starting_players").forEach(name -> starting.add(name.getAsString().toLowerCase(Locale.ROOT)));
            }
            int share = percent != null && percent.isJsonPrimitive() && percent.getAsJsonPrimitive().isNumber()
                    ? Math.max(1, Math.min(100, percent.getAsInt())) : HostSettings.DEFAULT_VOTE_PERCENT;
            return new Rules(mode, share, Set.copyOf(starting));
        } catch (RuntimeException e) {
            return NONE;
        }
    }

    /** For the tests: the rules to go by, in place of the setup's. Any open vote is dropped. */
    public static void set(Rules now) {
        rules = now == null ? NONE : now;
        close();
    }

    /** Everyone who has a vote now, by name in lower case. */
    public static Set<String> voters(MinecraftServer server) {
        Set<String> voters = new HashSet<>();
        TeamRoster roster = TeamRoster.get(server);
        switch (rules.mode()) {
            case STARTING -> voters.addAll(rules.starting());
            case PLAYERS -> {
                for (Teams.Team team : Teams.all()) roster.members(team.number()).forEach(member -> voters.add(member.name().toLowerCase(Locale.ROOT)));
            }
            case ONLINE -> {
                for (ServerPlayer player : server.getPlayerList().getPlayers()) {
                    if (Teams.byId(Teams.of(player)) != null) voters.add(player.getGameProfile().getName().toLowerCase(Locale.ROOT));
                }
            }
            case OFF -> {
            }
        }
        return voters;
    }

    /** How many yeses pass a vote among this many voters: the setup's share of them, rounded up, and one at least. */
    public static int needed(int voters, int percent) {
        return Math.max(1, (voters * percent + 99) / 100);
    }

    private static String plain(String typed) {
        String plain = typed.strip();
        while (plain.startsWith("/")) plain = plain.substring(1).strip();
        return plain;
    }

    /** The first word of a command, without its slash or a mod's name before a colon, in lower case. */
    public static String firstWord(String typed) {
        String plain = plain(typed);
        int space = plain.indexOf(' ');
        String word = (space < 0 ? plain : plain.substring(0, space)).toLowerCase(Locale.ROOT);
        return word.substring(word.indexOf(':') + 1);
    }

    /** Calls a vote. The answer is why not, as the key of its words, or null when it was called. */
    public static String call(MinecraftServer server, String voter, String typed) {
        String name = voter.toLowerCase(Locale.ROOT);
        if (rules.mode() == Mode.OFF) return "hivecraft.vote.off";
        if (command != null) return "hivecraft.vote.open_already";
        if (!voters(server).contains(name)) return "hivecraft.vote.no_vote";
        String word = firstWord(typed);
        if (word.isEmpty() || BARRED.contains(word)) return "hivecraft.vote.barred";
        command = plain(typed);
        calledBy = voter;
        until = server.getTickCount() + VOTE_SECONDS * 20L;
        yes.add(name);
        return null;
    }

    /** Answers the open vote. The answer is why not, as the key of its words, or null when it was counted. */
    public static String answer(MinecraftServer server, String voter, boolean agrees) {
        String name = voter.toLowerCase(Locale.ROOT);
        if (command == null) return "hivecraft.vote.none";
        if (!voters(server).contains(name)) return "hivecraft.vote.no_vote";
        (agrees ? no : yes).remove(name);
        (agrees ? yes : no).add(name);
        return null;
    }

    /** What is being voted on, or null. */
    public static String open() {
        return command;
    }

    /** How the open vote stands: 1 passed, -1 failed, 0 still open. Votes of those who no longer have one are not counted. */
    public static int standing(MinecraftServer server) {
        Set<String> voters = voters(server);
        int needed = needed(voters.size(), rules.percent());
        long yeses = yes.stream().filter(voters::contains).count(), noes = no.stream().filter(voters::contains).count();
        if (yeses >= needed) return 1;
        if (voters.size() - noes < needed || server.getTickCount() >= until) return -1;
        return 0;
    }

    /** Every second: an open vote that has passed has its command run, and one that cannot pass is closed. */
    public static void tick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        if (command == null || server.getTickCount() % 20 != 0) return;
        int stands = standing(server);
        if (stands == 0) return;
        String voted = command;
        close();
        if (stands < 0) {
            say(server, Component.translatable("hivecraft.vote.failed", voted).withStyle(ChatFormatting.GRAY));
            return;
        }
        say(server, Component.translatable("hivecraft.vote.passed", voted).withStyle(ChatFormatting.GREEN));
        server.getCommands().performPrefixedCommand(server.createCommandSourceStack(), voted);
    }

    private static void say(MinecraftServer server, Component words) {
        server.getPlayerList().broadcastSystemMessage(words, false);
    }

    private static int refused(CommandSourceStack source, String why) {
        source.sendFailure(Component.translatable(why));
        return 0;
    }

    public static void commands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("hivecraft").then(Commands.literal("vote")
                .executes(context -> {
                    MinecraftServer server = context.getSource().getServer();
                    if (command == null) return refused(context.getSource(), rules.mode() == Mode.OFF ? "hivecraft.vote.off" : "hivecraft.vote.none");
                    Set<String> voters = voters(server);
                    long yeses = yes.stream().filter(voters::contains).count();
                    String voted = command, by = calledBy;
                    int needed = needed(voters.size(), rules.percent());
                    context.getSource().sendSuccess(() -> Component.translatable("hivecraft.vote.status", voted, by, yeses, needed), false);
                    return 1;
                })
                .then(Commands.literal("call").then(Commands.argument("command", StringArgumentType.greedyString()).executes(context -> {
                    ServerPlayer player = context.getSource().getPlayerOrException();
                    MinecraftServer server = context.getSource().getServer();
                    String why = call(server, player.getGameProfile().getName(), StringArgumentType.getString(context, "command"));
                    if (why != null) return refused(context.getSource(), why);
                    say(server, Component.translatable("hivecraft.vote.called", player.getGameProfile().getName(), command,
                            needed(voters(server).size(), rules.percent()), VOTE_SECONDS).withStyle(ChatFormatting.YELLOW));
                    return 1;
                })))
                .then(Commands.literal("yes").executes(context -> answered(context.getSource(), true)))
                .then(Commands.literal("no").executes(context -> answered(context.getSource(), false)))));
    }

    private static int answered(CommandSourceStack source, boolean agrees) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        String why = answer(source.getServer(), player.getGameProfile().getName(), agrees);
        if (why != null) return refused(source, why);
        source.sendSuccess(() -> Component.translatable(agrees ? "hivecraft.vote.said_yes" : "hivecraft.vote.said_no"), false);
        return 1;
    }
}
