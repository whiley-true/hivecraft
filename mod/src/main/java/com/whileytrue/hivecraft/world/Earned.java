package com.whileytrue.hivecraft.world;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ExperienceOrb;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.player.Player;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.living.FinalizeSpawnEvent;
import net.neoforged.neoforge.event.entity.living.LivingDeathEvent;
import net.neoforged.neoforge.event.entity.living.LivingExperienceDropEvent;
import net.neoforged.neoforge.event.entity.player.PlayerXpEvent;

/**
 * What a player has earned towards their team's score, counted here because the game's own counts cannot
 * tell a mob that a spawner made from one that came by itself (since mod 2.51.0). A team that farms a
 * spawner earns nothing from it:
 *
 *   experience  every experience orb a player picks up counts for what it is worth, but the orbs of a mob a
 *               spawner made, which are marked as they drop. It only goes up: spending levels and dying
 *               take nothing from it. Experience that reaches a player with no orb (a tank of liquid
 *               experience, a command) is not counted, wherever it first came from
 *   mob kills   every mob a player kills themself counts, but one a spawner made. A machine's kill, made
 *               in a player's name, is nobody's
 *
 * A mob is a spawner's when a spawner or a trial spawner made it: it is marked as it spawns, and the game's
 * own note of how a mob came is read too. Both counts are kept on the player, through death and across
 * dimensions, and start at nothing in a world that ran before this. PlayerStats tells the app them.
 *
 * Not covered: an orb of a spawner's mob that the game merges into another orb of the same worth lying
 * beside it takes that orb's mark, so now and then a few points go the wrong way, either way.
 */
public final class Earned {
    private static final String SPAWNER = "hivecraft_spawner"; // on a mob a spawner made, and on its orbs
    private static final String EXPERIENCE = "hivecraft_xp_earned";
    private static final String KILLS = "hivecraft_mob_kills";

    private Earned() {
    }

    public static void register() {
        NeoForge.EVENT_BUS.addListener(Earned::spawned);
        NeoForge.EVENT_BUS.addListener(Earned::dropped);
        NeoForge.EVENT_BUS.addListener(Earned::picked);
        NeoForge.EVENT_BUS.addListener(Earned::killed);
    }

    private static boolean spawners(MobSpawnType how) {
        return how == MobSpawnType.SPAWNER || how == MobSpawnType.TRIAL_SPAWNER;
    }

    /** Whether a spawner made this: a mob marked as it spawned, or whose own note says so; an orb such a mob dropped. */
    public static boolean ofSpawner(Entity entity) {
        return entity.getPersistentData().getBoolean(SPAWNER) || (entity instanceof Mob mob && spawners(mob.getSpawnType()));
    }

    /** Marks a mob, or an orb, as a spawner's. */
    public static void mark(Entity entity) {
        entity.getPersistentData().putBoolean(SPAWNER, true);
    }

    private static void spawned(FinalizeSpawnEvent event) {
        if (spawners(event.getSpawnType())) mark(event.getEntity());
    }

    /** A spawner's mob drops its experience as marked orbs, which count for nobody. */
    private static void dropped(LivingExperienceDropEvent event) {
        LivingEntity dead = event.getEntity();
        if (!(dead.level() instanceof ServerLevel level) || !ofSpawner(dead)) return;
        int left = event.getDroppedExperience();
        event.setCanceled(true);
        while (left > 0) {
            int worth = ExperienceOrb.getExperienceValue(left);
            left -= worth;
            ExperienceOrb orb = new ExperienceOrb(level, dead.getX(), dead.getY(), dead.getZ(), worth);
            mark(orb);
            level.addFreshEntity(orb);
        }
    }

    private static void picked(PlayerXpEvent.PickupXp event) {
        if (event.getEntity() instanceof ServerPlayer player && !(player instanceof FakePlayer) && !ofSpawner(event.getOrb())) add(player, EXPERIENCE, event.getOrb().getValue());
    }

    private static void killed(LivingDeathEvent event) {
        LivingEntity dead = event.getEntity();
        if (dead.level().isClientSide() || dead instanceof Player || !(dead instanceof Mob) || ofSpawner(dead)) return;
        if (event.getSource().getEntity() instanceof ServerPlayer killer && !(killer instanceof FakePlayer)) add(killer, KILLS, 1);
    }

    private static void add(Player player, String what, int count) {
        CompoundTag all = player.getPersistentData();
        CompoundTag kept = all.getCompound(Player.PERSISTED_NBT_TAG); // what a player keeps through death
        kept.putInt(what, (int) Math.min(Integer.MAX_VALUE, (long) kept.getInt(what) + Math.max(0, count)));
        all.put(Player.PERSISTED_NBT_TAG, kept);
    }

    /** Counts experience as picked up: for the game tests, which have no orb to pick up. */
    public static void earn(Player player, int experience, int kills) {
        add(player, EXPERIENCE, experience);
        add(player, KILLS, kills);
    }

    /** The experience a player has earned, in points. */
    public static int experience(Player player) {
        return player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG).getInt(EXPERIENCE);
    }

    /** The mobs a player has killed that count. */
    public static int kills(Player player) {
        return player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG).getInt(KILLS);
    }
}
