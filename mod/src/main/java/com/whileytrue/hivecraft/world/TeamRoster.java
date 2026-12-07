package com.whileytrue.hivecraft.world;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.world.level.saveddata.SavedData;

/**
 * Which player is on which of the game's teams ({@link Teams}), kept in the world's data folder as
 * hivecraft_teams.dat, with which teams are defeated. A player is on one team, is a spectator, or is on none. The teams themselves are not kept here:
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
    private final Map<Integer, UUID> leaders = new HashMap<>(); // a team's number to the player who leads it
    private final Set<Integer> defeated = new HashSet<>(); // the numbers of the teams that are out of the game
    private final Map<Integer, String[]> renamed = new HashMap<>(); // a team's number to the name the setup had for it, and the name it was given since
    private final Map<UUID, String> awaiting = new HashMap<>(); // a defeated team's players on no team yet: "choose" or "host"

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

    /** The player of this name who is on a team or watching, or null. */
    public Member named(String name) {
        for (Member member : this.members.values()) {
            if (member.name().equalsIgnoreCase(name)) return member;
        }
        return null;
    }

    /** Puts a player on a team, or among the spectators, off whichever they were on. */
    public void put(UUID player, String name, int team) {
        Member member = new Member(player, name, team);
        if (!member.equals(this.members.put(player, member)) | this.awaiting.remove(player) != null) this.setDirty();
    }

    /** The player written down as a team's leader, or null; they may have left the team since (Teams.leader sees to that). */
    public UUID leader(int team) {
        return this.leaders.get(team);
    }

    public void setLeader(int team, UUID player) {
        if (!player.equals(this.leaders.put(team, player))) this.setDirty();
    }

    /** Whether a team is out of the game. */
    public boolean isDefeated(int team) {
        return this.defeated.contains(team);
    }

    /** Marks a team as out of the game, or as back in it. False when it was so already. */
    public boolean setDefeated(int team, boolean out) {
        if (out ? !this.defeated.add(team) : !this.defeated.remove(team)) return false;
        this.setDirty();
        return true;
    }

    /** The name a team was given in the game (AppOrders: "rename") in place of the one the setup has for it;
     *  null where it was given none, or the setup has another name for the team since: the setup's then stands. */
    public String renamed(int team, String setupName) {
        String[] names = this.renamed.get(team);
        if (names == null) return null;
        if (names[0].equals(setupName)) return names[1];
        this.renamed.remove(team); // the host has named the team anew in the setup
        this.setDirty();
        return null;
    }

    /** Keeps the name a team is given in the game, with the name the setup had for it then. */
    public void rename(int team, String setupName, String name) {
        this.renamed.put(team, new String[] {setupName, name});
        this.setDirty();
    }

    /** Takes a defeated team's player off it to wait for a team: one they pick ("choose") or the host does ("host"). */
    public void await(UUID player, String rule) {
        this.members.remove(player);
        this.awaiting.put(player, rule);
        this.setDirty();
    }

    /** How a player on no team is waiting for one since their team was defeated: "choose", "host", or null. */
    public String awaiting(UUID player) {
        return this.awaiting.get(player);
    }

    /** Takes a player off their team. False when they were on none. */
    public boolean remove(UUID player) {
        if (this.members.remove(player) == null & this.awaiting.remove(player) == null) return false;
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
        for (int team : tag.getIntArray("defeated")) roster.defeated.add(team);
        for (Tag entry : tag.getList("leaders", Tag.TAG_COMPOUND)) {
            CompoundTag leader = (CompoundTag) entry;
            if (leader.hasUUID("id")) roster.leaders.put(leader.getInt("team"), leader.getUUID("id"));
        }
        for (Tag entry : tag.getList("renamed", Tag.TAG_COMPOUND)) {
            CompoundTag one = (CompoundTag) entry;
            roster.renamed.put(one.getInt("team"), new String[] {one.getString("from"), one.getString("name")});
        }
        for (Tag entry : tag.getList("awaiting", Tag.TAG_COMPOUND)) {
            CompoundTag waiting = (CompoundTag) entry;
            if (waiting.hasUUID("id")) roster.awaiting.put(waiting.getUUID("id"), waiting.getString("rule"));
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
        tag.putIntArray("defeated", new ArrayList<>(this.defeated));
        ListTag leading = new ListTag();
        this.leaders.forEach((team, id) -> {
            CompoundTag entry = new CompoundTag();
            entry.putInt("team", team);
            entry.putUUID("id", id);
            leading.add(entry);
        });
        tag.put("leaders", leading);
        ListTag names = new ListTag();
        this.renamed.forEach((team, was) -> {
            CompoundTag entry = new CompoundTag();
            entry.putInt("team", team);
            entry.putString("from", was[0]);
            entry.putString("name", was[1]);
            names.add(entry);
        });
        tag.put("renamed", names);
        ListTag waiting = new ListTag();
        this.awaiting.forEach((id, rule) -> {
            CompoundTag entry = new CompoundTag();
            entry.putUUID("id", id);
            entry.putString("rule", rule);
            waiting.add(entry);
        });
        tag.put("awaiting", waiting);
        return tag;
    }
}
