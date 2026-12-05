package com.whileytrue.hivecraft.colony;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.minecolonies.api.IMinecoloniesAPI;
import com.minecolonies.api.colony.IColony;
import com.minecolonies.api.colony.IColonyManager;
import com.minecolonies.api.eventbus.events.colony.ColonyCreatedModEvent;
import com.mojang.logging.LogUtils;
import com.whileytrue.hivecraft.hive.HiveLands;
import com.whileytrue.hivecraft.potion.Trespass;
import com.whileytrue.hivecraft.world.HiveWorldData;
import com.whileytrue.hivecraft.world.TeamAlliances;
import com.whileytrue.hivecraft.world.TeamRoster;
import com.whileytrue.hivecraft.world.Teams;
import com.whileytrue.hivecraft.world.WorldStart;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.server.ServerStartedEvent;
import net.neoforged.neoforge.event.server.ServerStoppedEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import org.slf4j.Logger;

/**
 * The rules about colonies that the setup's Colony protection sets, and where a colony may be founded.
 * Only with MineColonies installed, and only in a world with teams. A colony is its owner's team's.
 *
 * Founding: a colony whose town hall is not on its owner's team's hive land (hive/HiveLands) is taken down
 * again the moment it is made. HiveLands already refuses the town hall block there; this is for a town
 * hall that got there another way (a supply camp or ship).
 *
 * Entering ({@code hivecraft.colony.enemy_colony_entry}): what happens to a player inside the colony of a
 * team that is neither theirs nor allied with theirs (TeamAlliances), looked at once a second:
 *
 *   on      nothing
 *   drain   they lose health and experience while there: {@code colony_drain} (1 to 10) quarter-hearts of
 *           health and as many points of experience a second. Armour does not help. With
 *           {@code colony_drain_kills} off the drain stops at half a heart; on, which it is unless the
 *           setup says otherwise, it kills.
 *   off     they are put back where they last stood outside it
 *
 * A player with the Trespass effect (the Potion of Trespass) is left alone under either rule. So is a
 * spectator, a player in creative, a player with no team, and anyone while the game is held. A colony whose
 * owner is on no team is nobody's, and anyone may enter it.
 */
public final class ColonyRules {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static final int LOOK_EVERY = 20;
    private static final float HEALTH_PER_POINT = 0.5F; // a quarter of a heart for each point of drain, a second
    private static final float LEAST_HEALTH = 1.0F; // where a drain that cannot kill stops

    /** What the setup says of entering an enemy colony. */
    public enum Entry { ON, DRAIN, OFF }

    /** @param drain 1 to 10
     *  @param kills whether the drain can take a player's last health */
    public record Rules(Entry entry, int drain, boolean kills) {
    }

    private static final Rules NONE = new Rules(Entry.ON, 0, true);
    private static volatile Rules rules = NONE;
    private static final Map<UUID, Vec3> outside = new HashMap<>(); // where each player last stood outside an enemy colony
    private static final Map<UUID, Level> outsideIn = new HashMap<>();
    private static boolean listening; // whether MineColonies has been asked to say when a colony is made

    private ColonyRules() {
    }

    public static void register() {
        NeoForge.EVENT_BUS.addListener((ServerStartedEvent event) -> {
            rules = read(HiveWorldData.get(event.getServer()).setup());
            if (!listening) { // MineColonies has no API to ask until it has been made itself, which is after this mod
                IMinecoloniesAPI.getInstance().getEventBus().subscribe(ColonyCreatedModEvent.class, made -> founded(made.getColony()));
                listening = true;
            }
        });
        NeoForge.EVENT_BUS.addListener((ServerStoppedEvent event) -> {
            rules = NONE;
            outside.clear();
            outsideIn.clear();
        });
        NeoForge.EVENT_BUS.addListener(ColonyRules::tick);
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent event) -> {
            outside.remove(event.getEntity().getUUID());
            outsideIn.remove(event.getEntity().getUUID());
        });
    }

    /** The rules a setup sets; a world with no setup, or one that cannot be read, has none. */
    public static Rules read(String setup) {
        try {
            JsonObject colony = JsonParser.parseString(setup).getAsJsonObject().getAsJsonObject("hivecraft").getAsJsonObject("colony");
            JsonElement entry = colony.get("enemy_colony_entry");
            Entry how = entry == null ? Entry.ON : switch (entry.getAsString()) {
                case "drain" -> Entry.DRAIN;
                case "off" -> Entry.OFF;
                default -> Entry.ON;
            };
            int drain = colony.has("colony_drain") ? Math.max(1, Math.min(10, colony.get("colony_drain").getAsInt())) : 3;
            boolean kills = !colony.has("colony_drain_kills") || colony.get("colony_drain_kills").getAsBoolean();
            return new Rules(how, drain, kills);
        } catch (RuntimeException e) {
            return NONE;
        }
    }

    public static Rules rules() {
        return rules;
    }

    /** For the tests: the rules to go by, in place of the setup's. */
    public static void set(Rules now) {
        rules = now == null ? NONE : now;
    }

    /** Whether a place is inside any colony's borders. */
    public static boolean inColony(ServerLevel level, BlockPos pos) {
        return IColonyManager.getInstance().isCoordinateInAnyColony(level, pos);
    }

    /** The number of the team whose colony stands at a place; null where none stands, or its owner is on no team. */
    public static Integer teamAt(ServerLevel level, BlockPos pos) {
        IColony colony = IColonyManager.getInstance().getIColony(level, pos);
        return colony == null ? null : teamOf(level.getServer(), colony);
    }

    private static Integer teamOf(MinecraftServer server, IColony colony) {
        UUID owner = colony.getPermissions().getOwner();
        if (owner == null) return null;
        int team = TeamRoster.get(server).teamOf(owner);
        return team == TeamRoster.NONE || team == TeamRoster.SPECTATOR ? null : team;
    }

    /** A colony was made: it stays only on its owner's team's hive land. */
    private static void founded(IColony colony) {
        if (Teams.all().isEmpty() || !(colony.getWorld() instanceof ServerLevel level)) return;
        Integer number = teamOf(level.getServer(), colony);
        Teams.Team team = number == null ? null : Teams.byNumber(number);
        if (team != null && HiveLands.get(level.getServer()).hiveLand(team.id(), colony.getDimension(), colony.getCenter())) return;
        LOGGER.info("HiveCraft: the colony {} was founded off its team's hive land, and is taken down", colony.getName());
        ServerPlayer owner = level.getServer().getPlayerList().getPlayer(colony.getPermissions().getOwner());
        if (owner != null) owner.displayClientMessage(Component.translatable(team == null || HiveLands.get(level.getServer()).hiveOf(team.id()) == null
                ? "hivecraft.hive.town_hall.no_hive" : "hivecraft.hive.town_hall.outside"), false);
        int id = colony.getID();
        // not from inside MineColonies' own making of it: on the server's next turn
        level.getServer().execute(() -> IColonyManager.getInstance().deleteColonyByDimension(id, false, level.dimension()));
    }

    /** Whether this player is, where they stand, inside the colony of a team that is neither theirs nor an ally's. */
    public static boolean trespassing(ServerPlayer player) {
        MinecraftServer server = player.server;
        Teams.Team team = Teams.byId(Teams.of(player));
        if (team == null) return false;
        Integer owner = teamAt(player.serverLevel(), player.blockPosition());
        return owner != null && owner != team.number() && !TeamAlliances.get(server).allied(team.number(), owner);
    }

    public static void tick(ServerTickEvent.Post event) {
        MinecraftServer server = event.getServer();
        Rules now = rules;
        if (now.entry() == Entry.ON || server.getTickCount() % LOOK_EVERY != 0 || Teams.all().isEmpty() || !WorldStart.running()) return;
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (player.isSpectator() || player.isCreative() || !player.isAlive()) continue;
            if (!trespassing(player)) {
                outside.put(player.getUUID(), player.position());
                outsideIn.put(player.getUUID(), player.level());
                continue;
            }
            if (player.hasEffect(Trespass.EFFECT)) continue;
            if (now.entry() == Entry.DRAIN) drain(player, now);
            else sendOut(player);
        }
    }

    /** One second of the drain. */
    public static void drain(ServerPlayer player, Rules now) {
        if (player.totalExperience > 0 || player.experienceLevel > 0) player.giveExperiencePoints(-Math.min(now.drain(), Math.max(1, player.totalExperience)));
        float takes = healthTaken(now, player.getHealth());
        if (takes > 0) {
            player.invulnerableTime = 0; // the drain is steady: nothing else that hurt them just now holds it off
            player.hurt(player.damageSources().magic(), takes);
        }
        if (player.isAlive()) player.displayClientMessage(Component.translatable("hivecraft.colony.drained"), true);
    }

    /** How much health one second of the drain takes from a player with this much: a drain that cannot kill leaves half a heart. */
    public static float healthTaken(Rules now, float health) {
        float takes = now.drain() * HEALTH_PER_POINT;
        return now.kills() ? takes : Math.max(0, Math.min(takes, health - LEAST_HEALTH));
    }

    /** Puts a player back where they last stood outside; one who was never seen outside goes to the world's spawn. */
    private static void sendOut(ServerPlayer player) {
        Vec3 back = outside.get(player.getUUID());
        if (back != null && outsideIn.get(player.getUUID()) instanceof ServerLevel level) {
            player.teleportTo(level, back.x, back.y, back.z, player.getYRot(), player.getXRot());
        } else {
            BlockPos spawn = player.server.overworld().getSharedSpawnPos();
            player.teleportTo(player.server.overworld(), spawn.getX() + 0.5, spawn.getY(), spawn.getZ() + 0.5, player.getYRot(), player.getXRot());
        }
        player.displayClientMessage(Component.translatable("hivecraft.colony.kept_out"), true);
    }
}
