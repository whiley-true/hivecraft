package com.whileytrue.hivecraft.world;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * The settings that cost the server, as numbers: what the Config page of the Host Game screen sets before a
 * world exists, and what the host may change afterwards while it runs (LiveSettings). Kept here, away from
 * any screen, because a server that runs on its own needs them too.
 *
 * The starting values that v1 had are v1's: what the pack ran with.
 */
public final class SystemSettings {
    public static final int MAX_HIVES = 5;

    // Performance
    public static final Num VIEW = new Num("view_distance", 4, 24, 1, 10);
    public static final Num SIMULATION = new Num("simulation_distance", 5, 24, 1, 8);
    public static final Num HIVES = new Num("max_hives", 1, MAX_HIVES, 1, 1);
    /** Chunks a team may keep running with nobody near. */
    public static final Num ACTIVE_CHUNKS = new Num("active_chunks_per_team", 25, 500, 25, 125);
    /** Citizens one colony may have at work at once. 250 is what the pack's MineColonies allows a colony. */
    public static final Num ACTIVE_CITIZENS = new Num("max_active_citizens", 25, 500, 25, 250);
    public static final List<Num> PERFORMANCE = List.of(VIEW, SIMULATION, HIVES, ACTIVE_CHUNKS, ACTIVE_CITIZENS);

    // Computers
    public static final Num COMPUTER_MS = new Num("computer_ms_per_tick", 1, 50, 1, 10);
    public static final Num BLOCK_COOLDOWN = new Num("block_scan_cooldown", 10, 100, 5, 10, 10, false);
    public static final Num ENTITY_COOLDOWN = new Num("entity_scan_cooldown", 10, 100, 5, 10, 10, false);
    public static final Num SCAN_FREE = new Num("scan_free_radius", 8, 24, 1, 8);
    public static final Num SCAN_MAX = new Num("scan_max_radius", 8, 64, 4, 24);
    public static final List<Num> COMPUTERS = List.of(COMPUTER_MS, BLOCK_COOLDOWN, ENTITY_COOLDOWN, SCAN_FREE, SCAN_MAX);

    // What a team may have, where it costs the server: the things that scan, run programs and load chunks.
    // Colony integrators and player detectors are not limited: each only reads what is already there (its
    // own colony, the players online) when asked. Environment detectors are: they scan for entities.
    // These are written inside "team_limits".
    public static final Num TEAM_COMPUTERS = new Num("computers_per_team", 5, 200, 5, 50);
    public static final Num TEAM_TURTLES = new Num("turtles_per_team", 5, 200, 5, 50);
    /** Pocket computers a team may hold, in its players' hands and its team chest together (PocketLimit): 0 is no limit. */
    public static final Num TEAM_POCKETS = new Num("pocket_computers_per_team", 0, 100, 1, 10, 1, true);
    /** Geo scanners and environment detectors: 0 is no limit on how many, their scans a minute still hold. */
    public static final Num TEAM_GEO = new Num("geo_scanners_per_team", 0, 32, 1, 8, 1, true);
    public static final Num TEAM_ENVIRONMENT = new Num("environment_detectors_per_team", 0, 32, 1, 8, 1, true);
    /** Block scans a minute, by all of a team's geo scanners together. */
    public static final Num GEO_SCANS = new Num("geo_scans_per_minute_per_team", 10, 600, 10, 60);
    /** Entity scans a minute, by all of a team's environment detectors together. */
    public static final Num ENVIRONMENT_SCANS = new Num("environment_scans_per_minute_per_team", 10, 600, 10, 60);
    public static final List<Num> TEAM_LIMITS = List.of(TEAM_COMPUTERS, TEAM_TURTLES, TEAM_POCKETS, TEAM_GEO, TEAM_ENVIRONMENT, GEO_SCANS, ENVIRONMENT_SCANS);
    /** Beside TEAM_LIMITS, and only while chunk-loading turtles are on at all ("chunk_loading_turtles"). */
    public static final Num TURTLES_LOADING = new Num("chunk_loading_turtles_per_team", 1, 50, 1, 4);
    /** Whether turtles may load chunks at all: beside TURTLES_LOADING, and fixed with it. */
    public static final String CHUNK_TURTLES = "chunk_loading_turtles";

    /** What cannot be changed once the game has started. Everything else here can be, by the host. */
    public static final Set<Num> LOCKED = Set.of(HIVES, BLOCK_COOLDOWN, ENTITY_COOLDOWN, SCAN_FREE, SCAN_MAX, TURTLES_LOADING);

    private static final List<Num> ALL = new ArrayList<>();

    static {
        ALL.addAll(PERFORMANCE);
        ALL.addAll(COMPUTERS);
        ALL.addAll(TEAM_LIMITS);
        ALL.add(TURTLES_LOADING);
    }

    private SystemSettings() {
    }

    /** Every setting here, in the order it is shown. */
    public static List<Num> all() {
        return List.copyOf(ALL);
    }

    /** Whether a setting is written inside "team_limits", not straight into "system". */
    public static boolean teamLimit(Num setting) {
        return TEAM_LIMITS.contains(setting) || setting.equals(TURTLES_LOADING);
    }

    /** The setting of this id, or null. */
    public static Num byId(String id) {
        for (Num setting : ALL) {
            if (setting.id().equals(id)) return setting;
        }
        return null;
    }
}
