package com.whileytrue.hivecraft.world;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * Which player is on which of the game's teams ({@link Teams}), kept in the world's data folder as
 * hivecraft_teams.dat. A player is on one team, is a spectator, or is on none. The teams themselves are not kept here:
 * they are the setup's, and a team is known here by its number alone.
 */
public final class TeamRoster extends SavedData {
    private static final String NAME = "hivecraft_teams";
    /** The team of a player who is on none. */
    public static final int NONE = -1;
    /** The "team" of a player who only watches: they are kept here as a team's players are. */
    public static final int SPECTATOR = -2;

    /** A player on a team, by the name they were last seen with. */
    public record Member(UUID id, String name, int team) {
    }

    private final Map<UUID, Member> members = new HashMap<>();

    public static TeamRoster get(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(new SavedData.Factory<>(TeamRoster::new, TeamRoster::load), NAME);
    }

    /** The number of the team this player is on, or {@link #NONE}. */
    public int teamOf(UUID player) {
        Member member = this.members.get(player);
        return member == null ? NONE : member.team();
    }

    /** Whether a player of this name, in lower case, is on a team or watching. */
    public boolean knows(String name) {
        for (Member member : this.members.values()) {
            if (member.name().equalsIgnoreCase(name)) return true;
        }
        return false;
    }

    /** Puts a player on a team, or among the spectators, off whichever they were on. */
    public void put(UUID player, String name, int team) {
        Member member = new Member(player, name, team);
        if (!member.equals(this.members.put(player, member))) this.setDirty();
    }

    /** Takes a player off their team. False when they were on none. */
    public boolean remove(UUID player) {
        if (this.members.remove(player) == null) return false;
        this.setDirty();
        return true;
    }

    /** A member seen under a new name is kept under it. */
    void seen(UUID player, String name) {
        Member member = this.members.get(player);
        if (member != null && !member.name().equals(name)) this.put(player, name, member.team());
    }

    /** A team's players, by name. */
    public List<Member> members(int team) {
        List<Member> found = new ArrayList<>();
        for (Member member : this.members.values()) {
            if (member.team() == team) found.add(member);
        }
        found.sort(Comparator.comparing(Member::name, String.CASE_INSENSITIVE_ORDER).thenComparing(Member::id));
        return found;
    }

    public static TeamRoster load(CompoundTag tag, HolderLookup.Provider registries) {
        TeamRoster roster = new TeamRoster();
        for (Tag entry : tag.getList("members", Tag.TAG_COMPOUND)) {
            CompoundTag member = (CompoundTag) entry;
            if (!member.hasUUID("id")) continue;
            UUID id = member.getUUID("id");
            roster.members.put(id, new Member(id, member.getString("name"), member.getInt("team")));
        }
        return roster;
    }

    @Override
    public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
        ListTag list = new ListTag();
        for (Member member : this.members.values()) {
            CompoundTag entry = new CompoundTag();
            entry.putUUID("id", member.id());
            entry.putString("name", member.name());
            entry.putInt("team", member.team());
            list.add(entry);
        }
        tag.put("members", list);
        return tag;
    }
}
