package com.whileytrue.hivecraft.world;

import com.google.gson.JsonObject;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.advancements.AdvancementHolder;
import net.minecraft.advancements.AdvancementProgress;
import net.minecraft.advancements.CriterionProgress;
import net.minecraft.advancements.DisplayInfo;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.stats.Stats;
import net.minecraft.world.damagesource.DamageSource;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.common.util.FakePlayer;
import net.neoforged.neoforge.event.entity.living.LivingDamageEvent;
import net.neoforged.neoforge.event.entity.player.AdvancementEvent;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.tick.PlayerTickEvent;

/**
 * What a player does that the game's own statistics do not count, kept for the app's record of the game
 * (GameRecord; since mod 2.71.0). Looked at once a second for each player, while the game runs:
 *
 *   underground   the longest they have gone without seeing the sky, below sea level in the overworld
 *   awake         the longest they have gone without sleeping (the game's own count, at its highest)
 *   session       the longest they have stayed in the game in one go
 *   afk           the time they have stood still without looking about, after the first minute of it
 *   furthest      the furthest they have been from home: their bed or respawn anchor, in its dimension,
 *                 or the world's spawn in the overworld while they have none
 *   jetpack       how far they have flown with a jetpack on their chest, off the ground and not gliding,
 *                 and the first time they did, which is a moment ("first"). A MekaSuit's body armour with
 *                 a jetpack unit fitted is a jetpack too (since mod 2.72.0): whichever a player flies
 *                 with first is their first flight. A suit flying by its gravitational modulator is not
 *   portals       how often they have gone into or out of the Nether
 *
 * These are kept on the player, through death, and told to the app with the game's own statistics
 * (GameRecord.more). And the moments, each told once (GameRecord.moment):
 *
 *   death         a death in detail: the kind of damage, who or what killed, how many items they carried
 *                 (none where the world keeps inventories) and their levels
 *   return        back within 8 blocks of where they died, inside half an hour: how long it took
 *   near_miss     hurt down to a heart or less, and alive. One until they are back above three hearts
 *   first         every advancement a player earns that has a name to show. The ones a player earned
 *                 before this was counted are told once when they next join, with the day they were
 *                 earned by the clock on the wall ("earned_at"), since the world's own day is not kept
 */
public final class RecordTracker {
    private static final String KEPT = "hivecraft_record";
    private static final int EVERY = 20; // ticks between two looks at a player
    private static final int AFK_AFTER = 60 * 20; // ticks of standing still before it counts
    private static final int RETURN_WITHIN = 30 * 60 * 20; // ticks after a death a return still counts in
    private static final double BACK = 8; // blocks from where they died
    private static final float NEAR_MISS = 2, SAFE = 6; // health: a heart or less, and back above three

    /** What is known of a player only while they are in the game. */
    private static final class Now {
        long joined;
        Vec3 last;
        float yaw, pitch;
        int still;
        boolean airborne, low;
    }

    private static final Map<UUID, Now> NOW = new HashMap<>();

    private RecordTracker() {
    }

    public static void register() {
        NeoForge.EVENT_BUS.addListener(RecordTracker::tick);
        NeoForge.EVENT_BUS.addListener(RecordTracker::hurt);
        NeoForge.EVENT_BUS.addListener(RecordTracker::earned);
        NeoForge.EVENT_BUS.addListener(RecordTracker::joined);
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerLoggedOutEvent event) -> NOW.remove(event.getEntity().getUUID()));
        NeoForge.EVENT_BUS.addListener((PlayerEvent.PlayerChangedDimensionEvent event) -> {
            if (event.getEntity() instanceof ServerPlayer player && (event.getFrom() == Level.NETHER || event.getTo() == Level.NETHER)) add(player, "portal_uses", 1);
        });
    }

    private static CompoundTag kept(Player player) {
        return player.getPersistentData().getCompound(Player.PERSISTED_NBT_TAG).getCompound(KEPT);
    }

    private static void keep(Player player, CompoundTag kept) {
        CompoundTag all = player.getPersistentData();
        CompoundTag through = all.getCompound(Player.PERSISTED_NBT_TAG); // what a player keeps through death
        through.put(KEPT, kept);
        all.put(Player.PERSISTED_NBT_TAG, through);
    }

    private static void add(Player player, String what, long count) {
        CompoundTag kept = kept(player);
        kept.putLong(what, kept.getLong(what) + count);
        keep(player, kept);
    }

    /** What is kept of a player, beside the game's own statistics for them (GameRecord.more). */
    static void into(JsonObject more, ServerPlayer player) {
        CompoundTag kept = kept(player);
        for (String what : new String[] {"best_underground_ticks", "best_awake_ticks", "best_session_ticks", "afk_ticks", "furthest_from_home", "portal_uses", "jetpack_cm", "near_misses"}) {
            more.addProperty(what, kept.getLong(what));
        }
    }

    private static boolean counts(Player player) {
        return player instanceof ServerPlayer && !(player instanceof FakePlayer) && !player.isSpectator();
    }

    private static void tick(PlayerTickEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || player.tickCount % EVERY != 0 || !counts(player) || !player.isAlive() || !WorldStart.running()) return;
        Now now = NOW.computeIfAbsent(player.getUUID(), id -> new Now());
        long tick = player.server.getTickCount();
        if (now.joined == 0) now.joined = tick;
        CompoundTag kept = kept(player);
        Level level = player.level();
        Vec3 at = player.position();

        boolean under = level.dimension() == Level.OVERWORLD && at.y < level.getSeaLevel() && !level.canSeeSky(player.blockPosition());
        long underground = under ? kept.getLong("underground_ticks") + EVERY : 0;
        kept.putLong("underground_ticks", underground);
        best(kept, "best_underground_ticks", underground);
        best(kept, "best_awake_ticks", player.getStats().getValue(Stats.CUSTOM.get(Stats.TIME_SINCE_REST)));
        best(kept, "best_session_ticks", tick - now.joined);

        boolean moved = now.last == null || now.last.distanceToSqr(at) > 0.01 || now.yaw != player.getYRot() || now.pitch != player.getXRot();
        now.still = moved ? 0 : now.still + EVERY;
        if (now.still > AFK_AFTER) kept.putLong("afk_ticks", kept.getLong("afk_ticks") + EVERY);

        BlockPos home = player.getRespawnPosition();
        if (home != null ? player.getRespawnDimension() == level.dimension() : level.dimension() == Level.OVERWORLD) {
            if (home == null) home = level.getSharedSpawnPos();
            best(kept, "furthest_from_home", (long) Math.sqrt(Math.pow(at.x - home.getX(), 2) + Math.pow(at.z - home.getZ(), 2)));
        }

        ItemStack chest = player.getItemBySlot(EquipmentSlot.CHEST);
        boolean suit = !jetpack(chest) && suitWithJetpack(player, chest);
        boolean flying = (suit || jetpack(chest)) && !player.onGround() && !player.isFallFlying() && !player.isInWater() && !player.isPassenger() && !player.getAbilities().flying;
        if (flying && now.airborne && now.last != null) { // off the ground at two looks running: a jump is not a flight
            kept.putLong("jetpack_cm", kept.getLong("jetpack_cm") + (long) (now.last.distanceTo(at) * 100));
            if (!kept.getBoolean("jetpack_flown")) {
                kept.putBoolean("jetpack_flown", true);
                String name = player.getGameProfile().getName();
                JsonObject data = new JsonObject();
                data.addProperty("what", "jetpack");
                data.addProperty("title", "First jetpack flight");
                data.addProperty("with", suit ? "mekasuit" : "jetpack");
                GameRecord.moment("first:" + name + ":jetpack", "first", name, name + (suit ? " took off in a MekaSuit for the first time" : " took off with a jetpack for the first time"), GameRecord.place(player), data);
            }
        }
        now.airborne = flying;

        if (kept.contains("death_id")) {
            long since = level.getGameTime() - kept.getLong("death_tick");
            boolean back = kept.getString("death_dimension").equals(level.dimension().location().toString())
                    && at.distanceToSqr(kept.getInt("death_x") + 0.5, kept.getInt("death_y"), kept.getInt("death_z") + 0.5) <= BACK * BACK;
            if (back) {
                String name = player.getGameProfile().getName();
                JsonObject data = new JsonObject();
                data.addProperty("death", kept.getString("death_id"));
                data.addProperty("ticks", since);
                GameRecord.moment(UUID.randomUUID().toString(), "return", name, name + " got back to where they died", GameRecord.place(player), data);
            }
            if (back || since > RETURN_WITHIN || since < 0) kept.remove("death_id");
        }
        if (now.low && player.getHealth() > SAFE) now.low = false;
        now.last = at;
        now.yaw = player.getYRot();
        now.pitch = player.getXRot();
        keep(player, kept);
    }

    private static void best(CompoundTag kept, String what, long value) {
        if (value > kept.getLong(what)) kept.putLong(what, value);
    }

    /** Whether this is a jetpack: Mekanism's, plain or armoured, or another mod's that says so in its name. */
    public static boolean jetpack(ItemStack stack) {
        return !stack.isEmpty() && jetpack(BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath());
    }

    /** Whether this is a MekaSuit's body armour with a jetpack unit fitted: the suit keeps its units in its own
     *  data, which is read as it is saved, so nothing here needs Mekanism to be there. */
    private static boolean suitWithJetpack(ServerPlayer player, ItemStack stack) {
        if (stack.isEmpty() || !BuiltInRegistries.ITEM.getKey(stack.getItem()).getPath().equals("mekasuit_bodyarmor")) return false;
        try {
            return fitted(stack.save(player.registryAccess()).toString());
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** Whether a suit's data, as it is saved, names a jetpack unit among what is fitted to it. */
    public static boolean fitted(String saved) {
        return saved.contains("jetpack_unit");
    }

    /** Whether an item of this name is a jetpack: "jetpack", "jetpack_armored". */
    public static boolean jetpack(String item) {
        return item.contains("jetpack");
    }

    /** What a kind of damage is called: "minecraft:fall". */
    private static String cause(DamageSource source) {
        return source.typeHolder().unwrapKey().map(key -> key.location().toString()).orElse(source.getMsgId());
    }

    /** Who or what is behind a hurt: a player's name, a mob's id, or null where there is nobody. */
    private static String by(DamageSource source) {
        Entity entity = source.getEntity();
        if (entity == null) return null;
        return entity instanceof Player player ? player.getGameProfile().getName() : BuiltInRegistries.ENTITY_TYPE.getKey(entity.getType()).toString();
    }

    private static void hurt(LivingDamageEvent.Post event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !counts(player) || !player.isAlive() || player.getHealth() <= 0 || player.getHealth() > NEAR_MISS) return;
        Now now = NOW.computeIfAbsent(player.getUUID(), id -> new Now());
        if (now.low) return;
        now.low = true;
        add(player, "near_misses", 1);
        String name = player.getGameProfile().getName();
        JsonObject data = new JsonObject();
        data.addProperty("health", Math.round(player.getHealth() * 10) / 10.0);
        data.addProperty("cause", cause(event.getSource()));
        String killer = by(event.getSource());
        if (killer != null) data.addProperty("killer", killer);
        GameRecord.moment(UUID.randomUUID().toString(), "near_miss", name, name + " survived on " + (player.getHealth() <= 1 ? "half a heart" : "one heart"), GameRecord.place(player), data);
    }

    /** A player has died (GameEvents hears of it, before anything is dropped): the death is told in detail, and where it was is kept for their return. */
    static void died(ServerPlayer player, DamageSource source, String line) {
        if (!counts(player)) return;
        int items = 0;
        if (!player.level().getGameRules().getBoolean(GameRules.RULE_KEEPINVENTORY)) {
            for (int slot = 0; slot < player.getInventory().getContainerSize(); slot++) items += player.getInventory().getItem(slot).getCount();
        }
        String id = UUID.randomUUID().toString();
        JsonObject data = new JsonObject();
        data.addProperty("cause", cause(source));
        String killer = by(source);
        if (killer != null) data.addProperty("killer", killer);
        data.addProperty("items", items);
        data.addProperty("levels", player.experienceLevel);
        GameRecord.moment(id, "death", player.getGameProfile().getName(), line, GameRecord.place(player), data);
        CompoundTag kept = kept(player);
        kept.putString("death_id", id);
        kept.putString("death_dimension", player.level().dimension().location().toString());
        kept.putInt("death_x", player.getBlockX());
        kept.putInt("death_y", player.getBlockY());
        kept.putInt("death_z", player.getBlockZ());
        kept.putLong("death_tick", player.level().getGameTime());
        kept.putLong("underground_ticks", 0);
        keep(player, kept);
    }

    private static void earned(AdvancementEvent.AdvancementEarnEvent event) {
        if (event.getEntity() instanceof ServerPlayer player && counts(player)) first(player, event.getAdvancement(), null);
    }

    /** An advancement a player has earned, as a moment: only one with a name to show. @param when when it was earned, where that was before now; else null */
    private static void first(ServerPlayer player, AdvancementHolder advancement, Instant when) {
        DisplayInfo shown = advancement.value().display().orElse(null);
        if (shown == null) return; // a recipe unlocked, or the root of nothing
        String name = player.getGameProfile().getName();
        String title = shown.getTitle().getString();
        JsonObject data = new JsonObject();
        data.addProperty("what", advancement.id().toString());
        data.addProperty("title", title);
        data.addProperty("rank", shown.getType().getSerializedName());
        if (when != null) data.addProperty("earned_at", when.toString());
        GameRecord.moment(key(name, advancement.id().toString()), "first", name, name + " earned " + title, when == null ? GameRecord.place(player) : null, data);
    }

    /** What makes a first the only one of its kind: the player and what it is. */
    public static String key(String player, String what) {
        String key = "first:" + player + ":" + what;
        return key.length() > 120 ? key.substring(0, 120) : key;
    }

    /** A player who joins is told to the app with what they had earned before this was counted, once. */
    private static void joined(PlayerEvent.PlayerLoggedInEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !counts(player)) return;
        NOW.remove(player.getUUID());
        CompoundTag kept = kept(player);
        if (kept.getBoolean("firsts_told")) return;
        kept.putBoolean("firsts_told", true);
        keep(player, kept);
        for (AdvancementHolder advancement : player.server.getAdvancements().getAllAdvancements()) {
            AdvancementProgress progress = player.getAdvancements().getOrStartProgress(advancement);
            if (!progress.isDone()) continue;
            Instant when = Instant.EPOCH;
            for (String criterion : progress.getCompletedCriteria()) {
                CriterionProgress one = progress.getCriterion(criterion);
                if (one != null && one.getObtained() != null && one.getObtained().isAfter(when)) when = one.getObtained();
            }
            first(player, advancement, when);
        }
    }
}
