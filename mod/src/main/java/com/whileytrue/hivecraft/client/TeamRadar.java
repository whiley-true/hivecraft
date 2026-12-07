package com.whileytrue.hivecraft.client;

import com.mojang.logging.LogUtils;
import com.whileytrue.hivecraft.world.Teams;
import java.lang.ref.WeakReference;
import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.scores.Team;
import org.slf4j.Logger;

/**
 * Which players JourneyMap may show this game's player: those on their own team, and nobody else (since mod
 * 2.74.0; mixin/JourneyMapRadarMixin hands JourneyMap's list of players through here). The team is the
 * scoreboard's, which the server keeps in step with the game's teams (world/TeamBoard) and every game is
 * told, so nothing more has to be sent. A viewer on no team, a spectator or a player not placed yet, is
 * shown no other player. A player JourneyMap knows only by where the server says they are, with nobody of
 * theirs in sight, is on a team by their name, as the scoreboard has it.
 *
 * Jade, which says what the player looks at, goes by the same rule: a player of another team is nothing it
 * can look at (stranger).
 *
 * JourneyMap's list is of its own EntityDTO, which is not compiled against: the player behind each is read
 * from its entityRef by name. Should that fail, nobody is shown, and it is said once.
 */
public final class TeamRadar {
    private static final Logger LOGGER = LogUtils.getLogger();
    private static boolean failed;

    private TeamRadar() {
    }

    /** Whether this is another player who is not on the viewer's team: one whose name the viewer is not to read
     *  (mixin/JadeTargetMixin). Anything that is no player, and the viewer themself, is no stranger. */
    public static boolean stranger(Entity target) {
        Minecraft minecraft = Minecraft.getInstance();
        if (!(target instanceof Player) || target == minecraft.player) return false;
        Team mine = minecraft.player == null ? null : minecraft.player.getTeam();
        Team theirs = target.getTeam();
        return !Teams.sameBoardTeam(mine == null ? null : mine.getName(), theirs == null ? null : theirs.getName());
    }

    private static String owner; // the name Jade is about to write as an animal's owner; null = none was seen

    /** Jade is about to say whose a tamed animal is: this name (mixin/JadeOwnerMixin). */
    public static void ownerNamed(String name) {
        owner = name;
    }

    /** Whether Jade may write the owner it was last about to name: the viewer themself, or a player on the
     *  viewer's team. The owner need not be in the game: the scoreboard has a team's players by name while
     *  they are on it. A name not seen, or of nobody the scoreboard has on a team, is not written. Asked once
     *  for each name. */
    public static boolean ownerShown() {
        String name = owner;
        owner = null;
        Minecraft minecraft = Minecraft.getInstance();
        if (name == null || name.isBlank() || minecraft.player == null || minecraft.level == null) return false;
        if (name.equalsIgnoreCase(minecraft.player.getGameProfile().getName())) return true;
        Team mine = minecraft.player.getTeam();
        Team theirs = minecraft.level.getScoreboard().getPlayersTeam(name);
        return mine != null && theirs != null && Teams.sameBoardTeam(mine.getName(), theirs.getName());
    }

    /** JourneyMap's players (each an EntityDTO), less those who are not on the viewer's team. */
    public static List<?> teamMates(List<?> players) {
        if (players == null || players.isEmpty()) return players;
        List<Object> mates = new ArrayList<>();
        try {
            Minecraft minecraft = Minecraft.getInstance();
            Team mine = minecraft.player == null ? null : minecraft.player.getTeam();
            if (mine == null) return mates;
            for (Object each : players) {
                Field ref = each.getClass().getField("entityRef");
                Object held = ref.get(each) instanceof WeakReference<?> weak ? weak.get() : null;
                Team theirs = held instanceof Entity entity ? entity.getTeam() : null;
                if (theirs != null && Teams.sameBoardTeam(mine.getName(), theirs.getName())) mates.add(each);
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            if (!failed) LOGGER.warn("HiveCraft could not tell whose team JourneyMap's players are on, so it shows none", e);
            failed = true;
            mates.clear();
        }
        return mates;
    }
}
