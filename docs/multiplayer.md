# Multiplayer with competing hives

The design v2 is built towards, as agreed on 2026-11-30. Nothing here is built yet.

**Goal:** several hives compete on one server without being able to find each other, even when players
stream.

## Coordinates

- Players never see real coordinates. `reducedDebugInfo` hides them in F3, and the pack ships no minimap,
  coordinate HUD or position overlays.
- Each hive has one fixed origin, set when the hive is placed and its base footprint is defined. Players,
  the UI and in-game Lua all use coordinates relative to that origin.
- The backend and mod store real coordinates and translate at the API edge, based on the logged-in
  player's hive.
- Y stays real. The origin snaps to a multiple of 16 so chunks and nether portal maths still work.
- The footprint can also serve as the claim-protection area.

## Player position popout

- Each player logs in to the UI, linked to their Minecraft account by a one-time code from an in-game
  command.
- A popout window shows their own position (relative) and targeted block, pushed from the server-side mod
  over a websocket.
- It carries a "do not stream this window" warning, ideally with hold-to-reveal or blur.

## Accepted as fine

- Backend multi-tenancy and forced authentication: real work, but straightforward.
- Capturing turtles and sniffing wireless traffic: treated as gameplay, as long as it isn't too easy or
  annoying.
- X-ray: honour rules.
- Offline raiding: handled by rules and claim protection.
- Server load: per-hive limits and rate limits.
- The host is trusted and sees everything; players get keys for the UI. Teams build their tools against
  the host's API with a key of their team; no team runs an API of its own (decided 2026-12-02, `v2.md`).
- Teams are decided at setup.

## Still open

- How v1 gives turtles their position, and making that relative (not yet checked in the code).
- Whether the main UI needs a streamer mask on top of relative coordinates, since a rival who finds one of
  your turtles and sees it on your stream can work out your offset.
- What players see before their hive is placed.
- How cross-hive interactions work with no shared coordinate system.
- Checking in game exactly what `reducedDebugInfo` still shows.
- Making sure chat, death messages and our own packages never print positions.

## Where the v2 instance stands against this

The `HiveCraft v2` instance is a copy of v1's. Since 2026-12-01 the mod closes the first two gaps (what it
changes, place by place, is in `mod/README.md`); none of it has been checked in game yet:

- JourneyMap is the only map, with every coordinate display taken off by the mod. FTB Chunks stays for
  claims and force loading; its map, minimap and waypoints are switched off. JourneyMap's waypoints are
  switched off too, until HiveCraft has its own.
- `reducedDebugInfo` is put on by the mod each time a world set up on the Host Game screen starts.
- Not looked at: other mods that print positions (MineColonies' screens, Waystones, Jade, ComputerCraft's
  `gps`), chat and death messages.
- Not built: waypoints for a team, an alliance or everyone, the explored-chunks rule for setting one, and
  choosing which waypoints show from the UI.
- Every world is opened to other players by its host's game, on the port chosen at setup. A dedicated
  server is expected to be a main way to run a game as well; what the mod does on one so far is in
  `mod/README.md` (the host there is an operator of level 4, or the console).
