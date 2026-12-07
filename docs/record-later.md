# The game's record: what is still to add

The record (`backend/app/record.py`, `mod/.../world/GameRecord.java` and `RecordTracker.java`, the app's
Record page) keeps what a game's wrap-up is made of. On 2026-12-07 the host chose what to add now and what
to leave until a team has **founded its HiveMind**, since none of the three below has anything to show
before then. **Come back to this file when the first hive is founded** (the timeline's "founded their
hive" event; `hive:<team>` in `game_event`).

## Left for later

### Hive growth
A colony's size over time, for each team: citizens, buildings and their levels, happiness, and the day
each building was first placed and each level reached. MineColonies has all of it; `colony/` in the mod
already reads colonies (`ColonyBridge`). Send it with the heartbeat's `holdings` and keep a copy with each
five-minute snapshot, as `stat_snapshot` does for players.

### Raids
Each raid as one record: the day and time, its kind (`raid_types` of the setup), how many raiders came,
how long it lasted, how many citizens and raiders died, and whether it was repelled. The setup's raid
rules are written by `RaidRules`; the raid's own events are MineColonies' and Custom Raids'.

### Automation
- Computers and turtles per team over time (the limits are already counted: `TeamLimits`).
- Blocks mined by turtles against blocks mined by hand, and turtle fuel burned.
- Mekanism power generated and stored per team, with "first to a megawatt" as a first.
- Geo and environment scans, and requests to the app, per team (already counted for their rate limits).

## Decided against, so they are not asked again
- **Team chest contents over time**: no.
- **Chat statistics**: no.
- **Items picked up and dropped**: no.
- **Beds slept in**: no.

## Known gaps in what is kept
- Nothing of where players were, or of kills and deaths in detail, before mod 2.70.0 / 2.71.0 reached the
  world (day 20 of the first game). Advancements earned before then are placed on the world's day
  the scores say it then was.
- A MekaSuit counts as a jetpack where its body armour has a jetpack unit fitted (read from the suit's
  saved data, since 2.72.0); flight by its gravitational modulator does not.
- Advancements from before 2.71.0 are given the world's day from the scores, which hold the clock on the
  wall beside the world's day every five minutes: right to within five minutes of play.
- Who a photo shows is worked out from where its player looked (a cone of 40 degrees, 48 blocks, in line
  of sight), not from the picture.
- The game has no end of its own yet: the host ends it on the Record page.
