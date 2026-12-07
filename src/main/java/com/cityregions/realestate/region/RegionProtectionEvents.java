package com.cityregions.realestate.region;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.decoration.ArmorStand;
import net.minecraft.world.entity.decoration.HangingEntity;
import net.minecraft.world.entity.boss.enderdragon.EndCrystal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.vehicle.AbstractMinecart;
import net.minecraft.world.entity.vehicle.Boat;
import net.minecraft.world.entity.vehicle.ContainerEntity;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.EntityHitResult;
import net.minecraftforge.event.entity.ProjectileImpactEvent;
import net.minecraftforge.event.entity.living.LivingDestroyBlockEvent;
import net.minecraftforge.event.entity.player.AttackEntityEvent;
import net.minecraftforge.event.entity.player.FillBucketEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

/** Protection against everything that is not a plain block break, placement or use. */
public final class RegionProtectionEvents {
    /** Hanging items, stands, crystals and vehicles are part of a building: hurting them counts as building. */
    private static boolean isBuildingEntity(Entity entity) {
        return entity instanceof HangingEntity
                || entity instanceof ArmorStand
                || entity instanceof EndCrystal
                || entity instanceof Boat
                || entity instanceof AbstractMinecart;
    }

    @SubscribeEvent
    public void onAttackEntity(AttackEntityEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !isBuildingEntity(event.getTarget())) {
            return;
        }
        boolean decoration = event.getTarget() instanceof HangingEntity || event.getTarget() instanceof ArmorStand;
        if (!RegionEvents.allowed(player, event.getTarget().blockPosition(), Region.Flag.BUILD)
                && !(decoration && RegionEvents.allowed(player, event.getTarget().blockPosition(),
                Region.Flag.DECORATIONS))) {
            event.setCanceled(true);
            RegionEvents.deny(player);
        }
    }

    @SubscribeEvent
    public void onEntityInteract(PlayerInteractEvent.EntityInteract event) {
        guardEntityUse(event, event.getTarget());
    }

    @SubscribeEvent
    public void onEntityInteractSpecific(PlayerInteractEvent.EntityInteractSpecific event) {
        guardEntityUse(event, event.getTarget());
    }

    private static void guardEntityUse(PlayerInteractEvent event, Entity target) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        if (target instanceof net.minecraft.world.entity.animal.Animal
                && RegionEvents.explicitlyDenied(player, target.blockPosition(), Region.Flag.ANIMALS)) {
            event.setCanceled(true);
            event.setCancellationResult(net.minecraft.world.InteractionResult.FAIL);
            RegionEvents.deny(player);
            return;
        }
        if ((target instanceof Boat || target instanceof AbstractMinecart)
                && !(target instanceof ContainerEntity)
                && !RegionEvents.allowed(player, target.blockPosition(), Region.Flag.VEHICLES)) {
            event.setCanceled(true);
            event.setCancellationResult(net.minecraft.world.InteractionResult.FAIL);
            RegionEvents.deny(player);
            return;
        }
        Region.Flag flag = target instanceof ContainerEntity
                ? Region.Flag.CONTAINERS
                : target instanceof HangingEntity || target instanceof ArmorStand
                ? Region.Flag.BUILD
                : null;
        boolean decoration = target instanceof HangingEntity || target instanceof ArmorStand;
        if (flag != null && !RegionEvents.allowed(player, target.blockPosition(), flag)
                && !(decoration && RegionEvents.allowed(player, target.blockPosition(), Region.Flag.DECORATIONS))) {
            event.setCanceled(true);
            event.setCancellationResult(net.minecraft.world.InteractionResult.FAIL);
            RegionEvents.deny(player);
        }
    }

    @SubscribeEvent
    public void onProjectileImpact(ProjectileImpactEvent event) {
        if (event.getProjectile().getOwner() instanceof ServerPlayer player
                && event.getRayTraceResult() instanceof EntityHitResult hit
                && isBuildingEntity(hit.getEntity())
                && !RegionEvents.allowed(player, hit.getEntity().blockPosition(), Region.Flag.BUILD)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onBucket(FillBucketEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)
                || !(event.getTarget() instanceof BlockHitResult hit)) {
            return;
        }
        BlockPos target = hit.getBlockPos();
        BlockPos placement = target.relative(hit.getDirection());
        boolean placingFluid = event.getEmptyBucket().getItem() instanceof BucketItem bucket
                && bucket.getFluid() != Fluids.EMPTY;
        RegionData data = RegionData.get(player.serverLevel());
        String dimension = player.level().dimension().location().toString();
        boolean insideProperty = RegionEvents.lockedUnit(data, target, dimension, Region.Flag.FLUIDS)
                || RegionEvents.lockedUnit(data, placement, dimension, Region.Flag.FLUIDS);
        if ((placingFluid && insideProperty)
                || !RegionEvents.allowed(player, target, Region.Flag.BUILD)
                || !RegionEvents.allowed(player, placement, Region.Flag.BUILD)) {
            event.setCanceled(true);
            RegionEvents.deny(player);
        }
    }

    /** Wither, zombies and other mobs do not get to break city blocks. */
    @SubscribeEvent
    public void onMobDestroysBlock(LivingDestroyBlockEvent event) {
        if (event.getEntity() instanceof Player
                || !(event.getEntity().level() instanceof ServerLevel level)) {
            return;
        }
        RegionData data = RegionData.get(level);
        String dimension = level.dimension().location().toString();
        if (RegionEvents.lockedUnit(data, event.getPos(), dimension, Region.Flag.EXPLOSIONS)
                || RegionEvents.cityBlocksBuilding(data, event.getPos(), dimension)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onFarmlandTrample(BlockEvent.FarmlandTrampleEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) {
            return;
        }
        if (event.getEntity() instanceof ServerPlayer player) {
            if (!RegionEvents.allowed(player, event.getPos(), Region.Flag.BUILD)
                    && !RegionEvents.allowed(player, event.getPos(), Region.Flag.FARMING)) {
                event.setCanceled(true);
            }
            return;
        }
        RegionData data = RegionData.get(level);
        String dimension = level.dimension().location().toString();
        if ((data.findAt(event.getPos(), dimension, Region.Type.PROPERTY) != null
                || RegionEvents.cityBlocksBuilding(data, event.getPos(), dimension))
                && !RegionEvents.envOpen(data, event.getPos(), dimension, Region.Flag.FARMING)) {
            event.setCanceled(true);
        }
    }
}
