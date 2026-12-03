package com.whileytrue.hivecraft.world;

import java.lang.reflect.Method;
import java.util.Optional;
import java.util.UUID;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.player.Player;

/**
 * Who is on which team, and what a team is called and coloured. A team is the player's FTB Teams
 * team (its party, or the player's own team of one), reached by name: FTB Teams is no build
 * dependency. Without FTB Teams every player is a team. HiveCraft's own teams are not built yet:
 * when they are, this is the one place to change.
 */
public final class Teams {
    private Teams() {}

    /** The team a player belongs to: the FTB Teams team, or the player alone. */
    public static UUID of(Player player) {
        try {
            Object manager = manager();
            if (manager != null) {
                Method find = Class.forName("dev.ftb.mods.ftbteams.api.TeamManager").getMethod("getTeamForPlayerID", UUID.class);
                Optional<?> team = (Optional<?>) find.invoke(manager, player.getUUID());
                if (team.isPresent()) {
                    return (UUID) Class.forName("dev.ftb.mods.ftbteams.api.Team").getMethod("getTeamId").invoke(team.get());
                }
            }
        } catch (ReflectiveOperationException | LinkageError | ClassCastException e) {
            // no FTB Teams, or a changed one: every player is a team
        }
        return player.getUUID();
    }

    /** What the team is called: its FTB Teams name, or the name of the player who is the team; "" if neither is known. */
    public static String name(MinecraftServer server, UUID team) {
        try {
            Object found = team(team);
            if (found != null) {
                Component name = (Component) Class.forName("dev.ftb.mods.ftbteams.api.Team").getMethod("getName").invoke(found);
                return name.getString();
            }
        } catch (ReflectiveOperationException | LinkageError | ClassCastException e) {
            // as in of()
        }
        Player alone = server.getPlayerList().getPlayer(team);
        if (alone != null) return alone.getGameProfile().getName();
        if (server.getProfileCache() == null) return "";
        return server.getProfileCache().get(team).map(profile -> profile.getName()).orElse("");
    }

    /** The team's colour as 0xRRGGBB: its FTB Teams colour, or one worked out from its id, the same every time. */
    public static int colour(UUID team) {
        try {
            Object found = team(team);
            if (found != null) {
                Object property = Class.forName("dev.ftb.mods.ftbteams.api.property.TeamProperties").getField("COLOR").get(null);
                Method get = Class.forName("dev.ftb.mods.ftbteams.api.Team")
                        .getMethod("getProperty", Class.forName("dev.ftb.mods.ftbteams.api.property.TeamProperty"));
                Object colour = get.invoke(found, property);
                return (Integer) colour.getClass().getMethod("rgb").invoke(colour) & 0xFFFFFF;
            }
        } catch (ReflectiveOperationException | LinkageError | ClassCastException | NullPointerException e) {
            // as in of()
        }
        float hue = (team.hashCode() & 0xFFFF) / 65536.0f;
        return Mth.hsvToRgb(hue, 0.75f, 0.95f) & 0xFFFFFF;
    }

    /** The FTB Teams team with this id, or null. */
    private static Object team(UUID id) throws ReflectiveOperationException {
        Object manager = manager();
        if (manager == null) return null;
        Method find = Class.forName("dev.ftb.mods.ftbteams.api.TeamManager").getMethod("getTeamByID", UUID.class);
        return ((Optional<?>) find.invoke(manager, id)).orElse(null);
    }

    /** FTB Teams' manager, or null while it has none (no world is running). Throws without FTB Teams. */
    private static Object manager() throws ReflectiveOperationException {
        Object api = Class.forName("dev.ftb.mods.ftbteams.api.FTBTeamsAPI").getMethod("api").invoke(null);
        Class<?> apiType = Class.forName("dev.ftb.mods.ftbteams.api.FTBTeamsAPI$API");
        if (!(Boolean) apiType.getMethod("isManagerLoaded").invoke(api)) return null;
        return apiType.getMethod("getManager").invoke(api);
    }
}
