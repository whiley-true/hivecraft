/**
 * Changes to other mods' classes. Most are for one rule: a player never sees real coordinates
 * (docs/multiplayer.md). JourneyMap and FTB Chunks both draw maps, and both show positions in several
 * places; each class here closes one of them. The rest make JourneyMap the only map: FTB Chunks' map,
 * minimap and waypoints are off, JourneyMap's waypoints are off until HiveCraft has its own, and its
 * mobs show from further away.
 *
 * One class is for another rule: nothing moves through a ComputerCraft network. BasePeripheralMixin closes
 * that door in Advanced Peripherals, on the server as well as the client, and is not optional.
 *
 * The targets are named as text and marked Pseudo, so the mod still loads where one of the two is missing,
 * and nothing here needs their jars to build. Every map injection is optional (the config's defaultRequire is
 * 0): after an update of either mod, check in game that each place is still closed.
 */
package com.whileytrue.hivecraft.mixin;
