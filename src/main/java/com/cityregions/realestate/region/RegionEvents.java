package com.cityregions.realestate.region;

import com.cityregions.realestate.permission.PermissionLevels;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.Container;
import net.minecraft.world.entity.animal.Animal;
import net.minecraft.world.entity.player.Player;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.common.util.BlockSnapshot;

import java.util.List;
import java.util.UUID;

public final class RegionEvents {
    @SubscribeEvent
    public void onBreak(BlockEvent.BreakEvent event) {
        if (event.getPlayer() instanceof ServerPlayer player
                && !allowed(player, event.getPos(), Region.Flag.BUILD)
                && !LittleTilesRegionBridge.mayBypassBuild(player, event.getPos())) {
            event.setCanceled(true);
            deny(player);
        }
    }

    @SubscribeEvent
    public void onPlace(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        if (event instanceof BlockEvent.EntityMultiPlaceEvent multiPlaceEvent) {
            for (BlockSnapshot snapshot : multiPlaceEvent.getReplacedBlockSnapshots()) {
                if (!allowed(player, snapshot.getPos(), Region.Flag.BUILD)
                        && !LittleTilesRegionBridge.mayBypassBuild(player, snapshot.getPos())) {
                    event.setCanceled(true);
                    deny(player);
                    return;
                }
            }
        }
        if (!allowed(player, event.getPos(), Region.Flag.BUILD)
                && !LittleTilesRegionBridge.mayBypassBuild(player, event.getPos())) {
            event.setCanceled(true);
            deny(player);
        }
    }

    @SubscribeEvent
    public void onInteract(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        Region.Flag flag = event.getLevel().getBlockEntity(event.getPos()) instanceof Container
                ? Region.Flag.CONTAINERS
                : event.getLevel().getBlockState(event.getPos()).is(BlockTags.BEDS)
                ? Region.Flag.USE_BEDS
                : Region.Flag.INTERACT;
        if (!allowed(player, event.getPos(), flag)) {
            cancel(event);
            deny(player);
        }
    }

    @SubscribeEvent
    public void onAttack(LivingAttackEvent event) {
        if (!(event.getSource().getEntity() instanceof ServerPlayer player)) {
            return;
        }
        Region.Flag flag = event.getEntity() instanceof Player
                ? Region.Flag.PVP
                : event.getEntity() instanceof Animal
                ? Region.Flag.HARM_PASSIVE
                : null;
        if (flag != null && !allowed(player, event.getEntity().blockPosition(), flag)) {
            event.setCanceled(true);
            deny(player);
        }
    }

    @SubscribeEvent
    public void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)
                || player.tickCount % 10 != 0 || PermissionLevels.effectiveLevel(player) < 3) {
            return;
        }
        Cuboid selection = RegionData.get(player.serverLevel()).selection(player.getUUID());
        if (selection != null) {
            showSelection(player, selection);
        }
    }

    public static boolean allowed(ServerPlayer player, BlockPos pos, Region.Flag flag) {
        RegionData data = RegionData.get(player.serverLevel());
        int level = PermissionLevels.effectiveLevel(player);
        if (level >= 3) {
            return true;
        }
        if (level == 1) {
            return false;
        }

        String dimension = player.level().dimension().location().toString();
        Region city = data.findAt(pos, dimension, Region.Type.CITY);
        Region property = data.findAt(pos, dimension, Region.Type.PROPERTY);
        if (property != null && property.isBlacklisted(player.getUUID())) {
            return false;
        }
        if (city != null && city.isBlacklisted(player.getUUID())) {
            return false;
        }

        if (property != null && owns(property, player.getUUID())) {
            return property.flag(flag) != null ? property.flag(flag) : propertyDefault(flag);
        }
        if (city != null) {
            if (owns(city, player.getUUID())) {
                return true;
            }
            Boolean cityFlag = city.flag(flag);
            return cityFlag != null ? cityFlag : cityDefault(flag);
        }
        return true;
    }

    public static boolean mayModifyBoundaryMicroBlock(ServerPlayer player, BlockPos targetPos, MicroBox box) {
        int level = PermissionLevels.effectiveLevel(player);
        if (level < 2 || level >= 3 || !box.isSingleSixteenthCube()) {
            return false;
        }

        RegionData data = RegionData.get(player.serverLevel());
        String dimension = player.level().dimension().location().toString();
        Region targetProperty = data.findAt(targetPos, dimension, Region.Type.PROPERTY);
        if (targetProperty != null) {
            return false;
        }
        Region targetCity = data.findAt(targetPos, dimension, Region.Type.CITY);
        if (targetCity != null && targetCity.isBlacklisted(player.getUUID())) {
            return false;
        }

        for (net.minecraft.core.Direction side : box.boundaryFaces()) {
            Region property = data.findAt(targetPos.relative(side), dimension, Region.Type.PROPERTY);
            if (property == null || property.isBlacklisted(player.getUUID())
                    || !(property.owner().equals(player.getUUID()) || property.isMember(player.getUUID()))) {
                continue;
            }

            Region city = data.region(property.parentCityId());
            if (city != null && city.isBlacklisted(player.getUUID())) {
                continue;
            }
            if (Boolean.FALSE.equals(property.flag(Region.Flag.BUILD))) {
                continue;
            }
            return true;
        }
        return false;
    }

    private static boolean owns(Region region, UUID player) {
        return region.owner().equals(player) || region.isMember(player);
    }

    private static boolean propertyDefault(Region.Flag flag) {
        return switch (flag) {
            case BUILD, CONTAINERS, USE_BEDS -> true;
            case INTERACT, PVP, HARM_PASSIVE -> false;
        };
    }

    private static boolean cityDefault(Region.Flag flag) {
        return switch (flag) {
            case INTERACT -> true;
            case BUILD, CONTAINERS, USE_BEDS, PVP, HARM_PASSIVE -> false;
        };
    }

    private static void cancel(PlayerInteractEvent event) {
        event.setCanceled(true);
        event.setCancellationResult(net.minecraft.world.InteractionResult.FAIL);
    }

    private static void deny(ServerPlayer player) {
        player.displayClientMessage(net.minecraft.network.chat.Component.literal("У вас нет разрешения в этом регионе."), true);
    }

    private static void showSelection(ServerPlayer player, Cuboid box) {
        List<BlockPos> corners = List.of(
                new BlockPos(box.minX(), box.minY(), box.minZ()),
                new BlockPos(box.minX(), box.minY(), box.maxZ()),
                new BlockPos(box.minX(), box.maxY(), box.minZ()),
                new BlockPos(box.minX(), box.maxY(), box.maxZ()),
                new BlockPos(box.maxX(), box.minY(), box.minZ()),
                new BlockPos(box.maxX(), box.minY(), box.maxZ()),
                new BlockPos(box.maxX(), box.maxY(), box.minZ()),
                new BlockPos(box.maxX(), box.maxY(), box.maxZ())
        );
        for (int i = 0; i < corners.size(); i++) {
            BlockPos start = corners.get(i);
            for (int j = i + 1; j < corners.size(); j++) {
                BlockPos end = corners.get(j);
                int dx = end.getX() - start.getX();
                int dy = end.getY() - start.getY();
                int dz = end.getZ() - start.getZ();
                if ((dx != 0 ? 1 : 0) + (dy != 0 ? 1 : 0) + (dz != 0 ? 1 : 0) != 1) {
                    continue;
                }
                int steps = Math.max(Math.abs(dx), Math.max(Math.abs(dy), Math.abs(dz)));
                int samples = Math.min(steps, 64);
                for (int step = 0; step <= samples; step++) {
                    double fraction = samples == 0 ? 0 : (double) step / samples;
                    player.serverLevel().sendParticles(
                            player,
                            ParticleTypes.END_ROD,
                            false,
                            start.getX() + 0.5 + dx * fraction,
                            start.getY() + 0.5 + dy * fraction,
                            start.getZ() + 0.5 + dz * fraction,
                            1,
                            0,
                            0,
                            0,
                            0
                    );
                }
            }
        }
    }
}
