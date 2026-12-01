package com.whileytrue.hivecraft.compat;

import com.whileytrue.hivecraft.HiveConfig;
import dev.su5ed.mffs.api.ForceFieldBlock;
import dev.su5ed.mffs.api.Projector;
import dev.su5ed.mffs.blockentity.FortronBlockEntity;
import dev.su5ed.mffs.blockentity.ProjectorBlockEntity;
import java.util.HashSet;
import java.util.Set;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.Mob;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.monster.Creeper;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.projectile.AbstractArrow;
import net.minecraft.world.entity.projectile.Projectile;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Explosion;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModList;
import net.neoforged.fml.event.lifecycle.FMLCommonSetupEvent;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.ProjectileImpactEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

/**
 * Force fields that can be hit. Modular Force Field System's field blocks cannot be broken, and
 * on its own nothing done to them costs anything. Here a hit on a field block takes Fortron from
 * the projector that made it: a player's left click, an arrow or other projectile, an explosion,
 * and a mob that has a target on the far side. A projector that cannot pay is switched off and
 * held off for the breach time ({@link ForceFieldLimits}), and its field falls on the projector's
 * next tick (MFFS does that itself for a projector that is not active).
 *
 * <p>Written against MFFS 5.4.44, which this class is compiled against; nothing here is loaded
 * unless MFFS is installed ({@link #register} is only called then).
 */
public final class ForceFields {
    private ForceFields() {}

    public static final String MFFS = "mffs";

    /** How close to a field a mob must be to hit it, in blocks. */
    private static final double MOB_REACH = 3.0;
    /** Damage of a projectile that is no arrow (a snowball, a trident, a fireball's own impact). */
    private static final double PROJECTILE_DAMAGE = 4.0;
    /** The furthest from an explosion's centre that field blocks are looked for. */
    private static final int MAX_BLAST_REACH = 16;

    public static void register(IEventBus modBus) {
        NeoForge.EVENT_BUS.addListener(ForceFields::playerHit);
        NeoForge.EVENT_BUS.addListener(ForceFields::projectileHit);
        NeoForge.EVENT_BUS.addListener(ForceFields::explosion);
        NeoForge.EVENT_BUS.addListener(ForceFields::mobHit);
        NeoForge.EVENT_BUS.addListener(ForceFieldOwners::placing);
        if (ModList.get().isLoaded("computercraft")) {
            modBus.addListener((FMLCommonSetupEvent event) -> event.enqueueWork(ForceFieldPeripheral::register));
        }
    }

    /**
     * Whether MFFS carries both patches {@link ForceFieldLimits} needs. Loading the classes is what
     * applies them, so a patch that no longer fits a changed MFFS comes to light at world start.
     */
    public static boolean patchApplied() {
        try {
            return patched(FortronBlockEntity.class) && patched(ProjectorBlockEntity.class);
        } catch (Throwable e) { // the patch itself failed to apply
            return false;
        }
    }

    private static boolean patched(Class<?> type) {
        for (java.lang.reflect.Method method : type.getDeclaredMethods()) {
            if (method.getName().contains("hivecraft$")) return true;
        }
        return false;
    }

    /** A left click on a field block, weighed by how far the player's swing has recharged. */
    private static void playerHit(PlayerInteractEvent.LeftClickBlock event) {
        if (event.getAction() != PlayerInteractEvent.LeftClickBlock.Action.START) return;
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        Player player = event.getEntity();
        if (player.isCreative() || player.isSpectator()) return;
        Projector projector = projectorOf(level, event.getPos());
        if (projector == null) return;
        float swing = player.getAttackStrengthScale(0.5f);
        double damage = player.getAttributeValue(Attributes.ATTACK_DAMAGE) * (0.2 + 0.8 * swing * swing);
        player.resetAttackStrengthTicker(); // clicking faster does not hit harder
        strike(level, projector, event.getPos(), damage * HiveConfig.FORTRON_PER_DAMAGE.get());
    }

    private static void projectileHit(ProjectileImpactEvent event) {
        if (!(event.getRayTraceResult() instanceof BlockHitResult hit) || hit.getType() != HitResult.Type.BLOCK) return;
        Projectile projectile = event.getProjectile();
        if (!(projectile.level() instanceof ServerLevel level)) return;
        Projector projector = projectorOf(level, hit.getBlockPos());
        if (projector == null) return;
        double damage = projectile instanceof AbstractArrow arrow
                ? Math.max(1.0, arrow.getBaseDamage() * arrow.getDeltaMovement().length())
                : PROJECTILE_DAMAGE;
        strike(level, projector, hit.getBlockPos(), damage * HiveConfig.FORTRON_PER_DAMAGE.get());
    }

    /** Every projector with a field block in reach of the blast pays once, by the explosion's power. */
    private static void explosion(ExplosionEvent.Detonate event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        int perPower = HiveConfig.FORTRON_PER_EXPLOSION_POWER.get();
        if (perPower <= 0) return;
        Explosion explosion = event.getExplosion();
        float power = explosion.radius();
        BlockPos centre = BlockPos.containing(explosion.center());
        int reach = Math.min(MAX_BLAST_REACH, Mth.ceil(power * 2.0f));
        Set<BlockPos> paid = new HashSet<>();
        for (BlockPos pos : BlockPos.betweenClosed(centre.offset(-reach, -reach, -reach), centre.offset(reach, reach, reach))) {
            if (pos.distSqr(centre) > (double) reach * reach) continue;
            Projector projector = projectorOf(level, pos);
            if (projector == null || !paid.add(projector.be().getBlockPos())) continue;
            strike(level, projector, pos.immutable(), (double) power * perPower);
        }
    }

    /**
     * A mob whose target is behind a field, with the field in reach, hits the field once a second.
     * Mobs do not walk into a field, so this looks along the line to the target, not at collisions.
     */
    private static void mobHit(EntityTickEvent.Post event) {
        if (!(event.getEntity() instanceof Mob mob) || !(mob.level() instanceof ServerLevel level)) return;
        if ((mob.tickCount + mob.getId()) % 20 != 0 || !HiveConfig.MOBS_HIT_FIELDS.get()) return;
        LivingEntity target = mob.getTarget();
        if (target == null || !target.isAlive()) return;
        BlockHitResult hit = fieldBetween(level, mob, target, MOB_REACH);
        if (hit == null) return;
        Projector projector = projectorOf(level, hit.getBlockPos());
        if (projector == null) return;
        if (mob instanceof Creeper creeper) { // a creeper does not punch: it goes off, and the blast is what costs
            creeper.ignite();
            return;
        }
        double damage = mob.getAttributes().hasAttribute(Attributes.ATTACK_DAMAGE)
                ? Math.max(1.0, mob.getAttributeValue(Attributes.ATTACK_DAMAGE)) : 2.0;
        mob.swing(InteractionHand.MAIN_HAND);
        strike(level, projector, hit.getBlockPos(), damage * HiveConfig.FORTRON_PER_DAMAGE.get());
    }

    /**
     * The field block that is the first thing on the line from the mob's eyes to its target's, no
     * further from the mob than {@code reach}; null when the line is clear that far or meets
     * something else first.
     */
    public static BlockHitResult fieldBetween(ServerLevel level, Mob mob, LivingEntity target, double reach) {
        Vec3 from = mob.getEyePosition();
        Vec3 line = target.getEyePosition().subtract(from);
        if (line.lengthSqr() < 1.0e-4) return null;
        Vec3 to = line.lengthSqr() > reach * reach ? from.add(line.normalize().scale(reach)) : from.add(line);
        BlockHitResult hit = level.clip(new ClipContext(from, to, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, mob));
        if (hit.getType() != HitResult.Type.BLOCK) return null;
        return level.getBlockState(hit.getBlockPos()).getBlock() instanceof ForceFieldBlock ? hit : null;
    }

    /** The projector behind a field block, or null when the block is no field or its projector is gone. */
    private static Projector projectorOf(ServerLevel level, BlockPos pos) {
        if (!(level.getBlockState(pos).getBlock() instanceof ForceFieldBlock field)) return null;
        return field.getProjector(level, pos).orElse(null);
    }

    /** Takes the Fortron from the projector; one that cannot pay it all is emptied and switched off. */
    private static void strike(ServerLevel level, Projector projector, BlockPos at, double fortron) {
        int cost = (int) Math.min(Integer.MAX_VALUE, Math.round(fortron));
        if (cost <= 0 || !(projector.be() instanceof FortronBlockEntity machine)) return;
        boolean held = machine.fortronStorage.extractFortron(cost, false) >= cost;
        if (!held) {
            machine.setActive(false);
            if (machine instanceof ProjectorBlockEntity breached) ForceFieldLimits.breach(breached);
        }
        level.sendParticles(ParticleTypes.ELECTRIC_SPARK, at.getX() + 0.5, at.getY() + 0.5, at.getZ() + 0.5, held ? 6 : 30, 0.4, 0.4, 0.4, 0.05);
        level.playSound(null, at, held ? SoundEvents.SHIELD_BLOCK : SoundEvents.SHIELD_BREAK, SoundSource.BLOCKS, 0.8f, held ? 1.4f : 0.7f);
    }
}
