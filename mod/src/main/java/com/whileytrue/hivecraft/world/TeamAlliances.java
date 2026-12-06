package com.whileytrue.hivecraft.world;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.logging.LogUtils;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import org.slf4j.Logger;

/**
 * Which of the game's teams ({@link Teams}) are allied. An alliance is a named group of teams, and a team
 * is in one alliance or in none; the team of the defeated never is. A world whose setup has alliances off
 * has none at all.
 *
 * The game begins with the setup's starting alliances, which are taken once, the first time the world
 * starts with them; from then on what is kept with the world (hivecraft_alliances.dat) is what stands.
 * Where the setup lets alliances change, the teams change them themselves, a team's leader for the team
 * (Teams.leader):
 *
 *   /hivecraft ally                    the alliances, and who has offered your team one
 *   /hivecraft ally with <team>        offers that team an alliance. When each has offered the other
 *                                      they are allied: the one in no alliance joins the other's, or
 *                                      the two start a new one. Two teams in different alliances cannot:
 *                                      one has to leave its own first
 *   /hivecraft ally withdraw <team>    takes back an offer your team made that team and it has not
 *                                      taken up
 *   /hivecraft ally leave              your team leaves its alliance. One team left alone in an
 *                                      alliance is in none
 *   /hivecraft ally set <team> <name>  the host: puts a team in the alliance of that name, or in none
 *                                      ("none"), whatever the setup says of changing
 *
 * Everyone is told in chat when an alliance is made or left. What an alliance is for is not built here:
 * with FTB Teams installed, the players of a team's allies are its party's allies (compat/FtbParties),
 * which is what FTB Chunks asks; entering an allied colony, allied victory and shared waypoints are to
 * read {@link #allied}.
 */
public final class TeamAlliances extends SavedData {
    private static final String NAME = "hivecraft_alliances";
    private static final Logger LOGGER = LogUtils.getLogger();
    /** What a new alliance is called, the first not in use: the names the app offers for the starting ones. */
    private static final List<String> NAMES = List.of("Alpha", "Bravo", "Charlie", "Delta", "Echo");

    /** How an offer, or leaving, went. */
    public enum Result { OFF, FIXED, NO_SUCH_TEAM, ALREADY, BOTH_ALLIED, OFFERED, ALLIED, NOT_ALLIED, LEFT, NO_OFFER, WITHDRAWN }

    private static volatile boolean on; // whether the world has alliances at all
    private static volatile boolean changing; // whether the teams may change them

    private boolean begun; // whether the setup's starting alliances have been taken
    private final Map<Integer, String> of = new TreeMap<>(); // a team's number to its alliance
    private final Set<Integer> offers = new HashSet<>(); // from * 16 + to

    public static TeamAlliances get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(new SavedData.Factory<>(TeamAlliances::new, TeamAlliances::load), NAME);
    }

    /** Reads the setup's rules, and the first time takes its starting alliances. After Teams has read the teams. */
    static void started(MinecraftServer server) {
        on = false;
        changing = false;
        String setup = HiveWorldData.get(server).setup();
        if (setup.isEmpty() || Teams.all().isEmpty()) return;
        try {
            JsonObject section = JsonParser.parseString(setup).getAsJsonObject().getAsJsonObject("teams");
            on = section.has("alliances") && section.get("alliances").getAsBoolean();
            changing = on && (!section.has("alliance_changing") || section.get("alliance_changing").getAsBoolean());
            TeamAlliances alliances = get(server);
            if (on && !alliances.begun) {
                if (section.has("starting_alliances")) {
                    for (JsonElement entry : section.getAsJsonArray("starting_alliances")) {
                        JsonObject alliance = entry.getAsJsonObject();
                        String name = alliance.get("name").getAsString().trim();
                        for (JsonElement team : alliance.getAsJsonArray("teams")) {
                            if (!name.isEmpty() && playing(team.getAsInt())) alliances.of.put(team.getAsInt(), name);
                        }
                    }
                }
                alliances.begun = true;
                alliances.setDirty();
            }
        } catch (RuntimeException e) {
            LOGGER.warn("HiveCraft could not read the alliances of the world's setup, so the game has none", e);
            on = false;
            changing = false;
        }
    }

    static void stopped() {
        on = false;
        changing = false;
    }

    private static boolean playing(int team) {
        return team != Teams.DEFEATED && Teams.byNumber(team) != null;
    }

    /** Forgets every alliance and offer, and that the starting alliances were ever taken. */
    public void clear() {
        this.begun = false;
        this.of.clear();
        this.offers.clear();
        this.setDirty();
    }

    /** The alliance a team is in, or null: it is in none, or the world has no alliances. */
    public String of(int team) {
        return on ? this.of.get(team) : null;
    }

    /** Whether two different teams are allied. */
    public boolean allied(int team, int other) {
        String alliance = this.of(team);
        return team != other && alliance != null && alliance.equals(this.of(other));
    }

    /** The teams allied with a team, by number. */
    public Set<Integer> allies(int team) {
        Set<Integer> allies = new TreeSet<>();
        for (Integer other : this.of.keySet()) {
            if (this.allied(team, other)) allies.add(other);
        }
        return allies;
    }

    /** The alliances, each with its teams' numbers; none where the world has no alliances. */
    public Map<String, Set<Integer>> all() {
        Map<String, Set<Integer>> all = new TreeMap<>();
        if (on) this.of.forEach((team, alliance) -> all.computeIfAbsent(alliance, name -> new TreeSet<>()).add(team));
        return all;
    }

    /** The teams that have offered this one an alliance and not had it taken up. */
    public Set<Integer> offersTo(int team) {
        Set<Integer> from = new TreeSet<>();
        for (int offer : this.offers) {
            if (offer % 16 == team) from.add(offer / 16);
        }
        return from;
    }

    /** One team offers another an alliance; when each has offered the other, they are allied. */
    public Result offer(int from, int to) {
        if (!on) return Result.OFF;
        if (!changing) return Result.FIXED;
        if (from == to || !playing(from) || !playing(to)) return Result.NO_SUCH_TEAM;
        if (this.allied(from, to)) return Result.ALREADY;
        String mine = this.of.get(from);
        String theirs = this.of.get(to);
        if (mine != null && theirs != null) return Result.BOTH_ALLIED;
        if (!this.offers.remove(to * 16 + from)) {
            this.offers.add(from * 16 + to);
            this.setDirty();
            return Result.OFFERED;
        }
        String alliance = theirs != null ? theirs : mine != null ? mine : this.unused();
        this.of.put(from, alliance);
        this.of.put(to, alliance);
        this.setDirty();
        return Result.ALLIED;
    }

    /** A team takes back an offer it made another and that team has not taken up. */
    public Result withdraw(int from, int to) {
        if (!on) return Result.OFF;
        if (!changing) return Result.FIXED;
        if (!this.offers.remove(from * 16 + to)) return Result.NO_OFFER;
        this.setDirty();
        return Result.WITHDRAWN;
    }

    /** A team leaves its alliance; a team left alone in one is then in none. */
    public Result leave(int team) {
        if (!on) return Result.OFF;
        if (!changing) return Result.FIXED;
        if (!this.of.containsKey(team)) return Result.NOT_ALLIED;
        this.put(team, null);
        return Result.LEFT;
    }

    /** Puts a team in an alliance, or with null in none, whatever the setup says of changing: the host's, and a defeated team's. */
    public void put(int team, String alliance) {
        String before = alliance == null ? this.of.remove(team) : this.of.put(team, alliance);
        this.offers.removeIf(offer -> offer % 16 == team || offer / 16 == team);
        if (before != null && !before.equals(alliance)) {
            List<Integer> left = new ArrayList<>();
            this.of.forEach((other, name) -> {
                if (name.equals(before)) left.add(other);
            });
            if (left.size() == 1) this.of.remove(left.get(0)); // an alliance of one is none
        }
        this.setDirty();
    }

    private String unused() {
        for (String name : NAMES) {
            if (!this.of.containsValue(name)) return name;
        }
        return "Alliance " + (this.of.size() + 1);
    }

    // ---------------------------------------------------------------- the commands

    public static void commands(RegisterCommandsEvent event) {
        event.getDispatcher().register(Commands.literal("hivecraft")
                .then(Commands.literal("ally")
                        .executes(context -> list(context.getSource()))
                        .then(Commands.literal("with").requires(CommandSourceStack::isPlayer)
                                .then(Commands.argument("team", IntegerArgumentType.integer(1)).executes(TeamAlliances::with)))
                        .then(Commands.literal("withdraw").requires(CommandSourceStack::isPlayer)
                                .then(Commands.argument("team", IntegerArgumentType.integer(1)).executes(TeamAlliances::withdrawn)))
                        .then(Commands.literal("leave").requires(CommandSourceStack::isPlayer).executes(TeamAlliances::leaving))
                        .then(Commands.literal("set").requires(WorldStart::host)
                                .then(Commands.argument("team", IntegerArgumentType.integer(1))
                                        .then(Commands.argument("alliance", StringArgumentType.greedyString()).executes(TeamAlliances::set))))));
    }

    private static Component teams(Set<Integer> numbers) {
        String names = numbers.stream().map(number -> Teams.byNumber(number) == null ? "?" : Teams.byNumber(number).name()).collect(Collectors.joining(", "));
        return Component.literal(names);
    }

    private static int list(CommandSourceStack source) {
        if (!on) {
            source.sendFailure(Component.translatable("hivecraft.ally.off"));
            return 0;
        }
        TeamAlliances alliances = get(source.getServer());
        Map<String, Set<Integer>> all = alliances.all();
        if (all.isEmpty()) source.sendSuccess(() -> Component.translatable("hivecraft.ally.no_alliances"), false);
        all.forEach((name, numbers) -> source.sendSuccess(() -> Component.translatable("hivecraft.ally.line", name, teams(numbers)), false));
        ServerPlayer player = source.getPlayer();
        Teams.Team mine = player == null ? null : Teams.byId(Teams.of(player));
        if (mine != null && !alliances.offersTo(mine.number()).isEmpty()) {
            source.sendSuccess(() -> Component.translatable("hivecraft.ally.offers", teams(alliances.offersTo(mine.number()))), false);
        }
        return all.size();
    }

    /** The team a command's player speaks for, or null with a line to them: only a team's leader speaks for it (Teams.leader). */
    private static Teams.Team speaker(CommandSourceStack source) throws CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        Teams.Team mine = Teams.byId(Teams.of(player));
        if (mine == null) {
            source.sendFailure(Component.translatable("hivecraft.ally.no_team"));
            return null;
        }
        TeamRoster.Member leader = Teams.leader(TeamRoster.get(source.getServer()), mine);
        if (leader == null || !leader.id().equals(player.getUUID())) {
            source.sendFailure(Component.translatable("hivecraft.ally.not_leader", leader == null ? "?" : leader.name()));
            return null;
        }
        return mine;
    }

    private static int with(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        MinecraftServer server = source.getServer();
        Teams.Team mine = speaker(source);
        if (mine == null) return 0;
        int number = IntegerArgumentType.getInteger(context, "team");
        Result result = offering(server, mine, number);
        if (result == Result.OFFERED || result == Result.ALLIED) return 1;
        source.sendFailure(Component.translatable("hivecraft.ally." + result.name().toLowerCase(java.util.Locale.ROOT), number));
        return 0;
    }

    /** A team offers another an alliance, and whoever it concerns is told: the two teams of an offer, everyone of an alliance made. */
    static Result offering(MinecraftServer server, Teams.Team mine, int number) {
        Teams.Team theirs = Teams.byNumber(number);
        Result result = get(server).offer(mine.number(), number);
        if (result == Result.OFFERED) {
            tell(server, mine.number(), Component.translatable("hivecraft.ally.offered", Teams.named(theirs)));
            tell(server, number, Component.translatable("hivecraft.ally.offer", Teams.named(mine), mine.number()));
        } else if (result == Result.ALLIED) {
            server.getPlayerList().broadcastSystemMessage(
                    Component.translatable("hivecraft.ally.allied", Teams.named(mine), Teams.named(theirs), get(server).of(number)), false);
            Teams.follow(server);
        }
        return result;
    }

    /** A team takes back the offer it made another, and the two teams are told. */
    static Result withdrawing(MinecraftServer server, Teams.Team mine, int number) {
        Result result = get(server).withdraw(mine.number(), number);
        if (result == Result.WITHDRAWN) {
            tell(server, mine.number(), Component.translatable("hivecraft.ally.withdrawn", Teams.named(Teams.byNumber(number))));
            tell(server, number, Component.translatable("hivecraft.ally.withdrew", Teams.named(mine)));
        }
        return result;
    }

    private static int withdrawn(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        Teams.Team mine = speaker(source);
        if (mine == null) return 0;
        int number = IntegerArgumentType.getInteger(context, "team");
        Result result = withdrawing(source.getServer(), mine, number);
        if (result == Result.WITHDRAWN) return 1;
        source.sendFailure(Component.translatable("hivecraft.ally." + result.name().toLowerCase(java.util.Locale.ROOT), number));
        return 0;
    }

    /** A team leaves its alliance, and everyone is told. */
    static Result leaving(MinecraftServer server, Teams.Team mine) {
        String alliance = get(server).of(mine.number());
        Result result = get(server).leave(mine.number());
        if (result == Result.LEFT) {
            server.getPlayerList().broadcastSystemMessage(Component.translatable("hivecraft.ally.left", Teams.named(mine), alliance), false);
            Teams.follow(server);
        }
        return result;
    }

    /** Puts a team in an alliance, or with null in none, whatever the setup says of changing, and everyone is told. False in a world with no alliances. */
    static boolean setting(MinecraftServer server, Teams.Team team, String alliance) {
        if (!on) return false;
        get(server).put(team.number(), alliance);
        server.getPlayerList().broadcastSystemMessage(alliance == null
                ? Component.translatable("hivecraft.ally.set_none", Teams.named(team))
                : Component.translatable("hivecraft.ally.set", Teams.named(team), alliance), false);
        Teams.follow(server);
        return true;
    }

    private static int leaving(CommandContext<CommandSourceStack> context) throws CommandSyntaxException {
        CommandSourceStack source = context.getSource();
        MinecraftServer server = source.getServer();
        Teams.Team mine = speaker(source);
        if (mine == null) return 0;
        Result result = leaving(server, mine);
        if (result == Result.LEFT) return 1;
        source.sendFailure(Component.translatable("hivecraft.ally." + result.name().toLowerCase(java.util.Locale.ROOT), mine.number()));
        return 0;
    }

    private static int set(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        int number = IntegerArgumentType.getInteger(context, "team");
        String alliance = StringArgumentType.getString(context, "alliance").trim();
        Teams.Team team = Teams.byNumber(number);
        if (!on || team == null || alliance.isEmpty()) {
            source.sendFailure(Component.translatable(on ? "hivecraft.team.unknown" : "hivecraft.ally.off", number));
            return 0;
        }
        setting(source.getServer(), team, alliance.equalsIgnoreCase("none") ? null : alliance);
        return 1;
    }

    /** Says a line to every player of a team who is online. */
    private static void tell(MinecraftServer server, int team, Component line) {
        TeamRoster roster = TeamRoster.get(server);
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (roster.teamOf(player.getUUID()) == team) player.sendSystemMessage(line);
        }
    }

    // ---------------------------------------------------------------- kept with the world

    public static TeamAlliances load(CompoundTag tag, HolderLookup.Provider registries) {
        TeamAlliances alliances = new TeamAlliances();
        alliances.begun = tag.getBoolean("begun");
        for (Tag entry : tag.getList("teams", Tag.TAG_COMPOUND)) {
            CompoundTag team = (CompoundTag) entry;
            alliances.of.put(team.getInt("team"), team.getString("alliance"));
        }
        for (int offer : tag.getIntArray("offers")) alliances.offers.add(offer);
        return alliances;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        tag.putBoolean("begun", this.begun);
        ListTag teams = new ListTag();
        this.of.forEach((number, alliance) -> {
            CompoundTag team = new CompoundTag();
            team.putInt("team", number);
            team.putString("alliance", alliance);
            teams.add(team);
        });
        tag.put("teams", teams);
        tag.putIntArray("offers", new ArrayList<>(this.offers));
        return tag;
    }
}
