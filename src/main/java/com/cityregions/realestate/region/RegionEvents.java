package com.cityregions.realestate.region;

import com.cityregions.realestate.economy.RentalService;
import com.cityregions.realestate.economy.PropertyTradeService;
import com.cityregions.realestate.network.RegionNetwork;
import com.cityregions.realestate.item.ModItems;
import com.cityregions.realestate.item.TradeSignItem;
import com.cityregions.realestate.permission.PermissionLevels;
import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.Container;
import net.minecraft.world.item.BucketItem;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.material.Fluids;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.entity.player.PlayerEvent;
import net.minecraftforge.event.entity.living.LivingAttackEvent;
import net.minecraftforge.event.entity.player.PlayerInteractEvent;
import net.minecraftforge.event.level.BlockEvent;
import net.minecraftforge.event.level.ExplosionEvent;
import net.minecraftforge.event.level.PistonEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.common.util.BlockSnapshot;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraft.tags.DamageTypeTags;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public final class RegionEvents {
    private final Map<UUID, String> playerCities = new HashMap<>();

    @SubscribeEvent
    public void onPlayerLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            playerCities.remove(player.getUUID());
            RegionNetwork.forgetPlayer(player.getUUID());
            RegionData.get(player.serverLevel()).clearSelection(player.getUUID());
        }
    }

    @SubscribeEvent
    public void onBreak(BlockEvent.BreakEvent event) {
        if (!(event.getPlayer() instanceof ServerPlayer player)) {
            return;
        }
        boolean cropBreak = isCrop(event.getState().getBlock())
                && allowed(player, event.getPos(), Region.Flag.FARMING);
        if (!allowed(player, event.getPos(), Region.Flag.BUILD) && !cropBreak
                && !LittleTilesRegionBridge.mayBypassBuild(player, event.getPos())) {
            event.setCanceled(true);
            deny(player);
            return;
        }
        if (event.getLevel() instanceof net.minecraft.server.level.ServerLevel level
                && level.getBlockEntity(event.getPos())
                instanceof net.minecraft.world.level.block.entity.SignBlockEntity sign
                && TradeSignItem.isTradeSign(sign)) {
            RegionData data = RegionData.get(level);
            Region property = data.unitAt(event.getPos(), level.dimension().location().toString());
            if (property != null && property.removeTradeSign(event.getPos())) {
                data.setDirty();
            }
        }
    }

    @SubscribeEvent
    public void onPlace(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        RegionData data = RegionData.get(player.serverLevel());
        String dimension = player.level().dimension().location().toString();
        if (isBoundaryAffectingBlock(event.getPlacedBlock().getBlock())
                && lockedUnit(data, event.getPos(), dimension, boundaryFlag(event.getPlacedBlock().getBlock()))) {
            event.setCanceled(true);
            deny(player);
            return;
        }
        if (event instanceof BlockEvent.EntityMultiPlaceEvent multiPlaceEvent) {
            for (BlockSnapshot snapshot : multiPlaceEvent.getReplacedBlockSnapshots()) {
                if (isBoundaryAffectingBlock(snapshot.getCurrentBlock().getBlock())
                        && lockedUnit(data, snapshot.getPos(), dimension,
                        boundaryFlag(snapshot.getCurrentBlock().getBlock()))) {
                    event.setCanceled(true);
                    deny(player);
                    return;
                }
                if (!allowed(player, snapshot.getPos(), Region.Flag.BUILD)
                        && !LittleTilesRegionBridge.mayBypassBuild(player, snapshot.getPos())) {
                    event.setCanceled(true);
                    deny(player);
                    return;
                }
            }
        }
        if (!allowed(player, event.getPos(), Region.Flag.BUILD)
                && !(isCrop(event.getPlacedBlock().getBlock())
                && allowed(player, event.getPos(), Region.Flag.FARMING))
                && !LittleTilesRegionBridge.mayBypassBuild(player, event.getPos())) {
            event.setCanceled(true);
            deny(player);
        }
    }

    @SubscribeEvent
    public void onPiston(PistonEvent.Pre event) {
        if (!(event.getLevel() instanceof net.minecraft.server.level.ServerLevel level)) {
            return;
        }
        RegionData data = RegionData.get(level);
        String dimension = level.dimension().location().toString();
        if (lockedUnit(data, event.getPos(), dimension, Region.Flag.MACHINES)
                || lockedUnit(data, event.getFaceOffsetPos(), dimension, Region.Flag.MACHINES)) {
            event.setCanceled(true);
            return;
        }
        net.minecraft.world.level.block.piston.PistonStructureResolver structure = event.getStructureHelper();
        if (!structure.resolve()) {
            return;
        }
        net.minecraft.core.Direction pushDirection = structure.getPushDirection();
        boolean affectsProperty = structure.getToPush().stream().anyMatch(pos ->
                lockedUnit(data, pos, dimension, Region.Flag.MACHINES)
                        || lockedUnit(data, pos.relative(pushDirection), dimension, Region.Flag.MACHINES)
        ) || structure.getToDestroy().stream().anyMatch(pos ->
                lockedUnit(data, pos, dimension, Region.Flag.MACHINES)
        );
        if (affectsProperty) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onExplosionStart(ExplosionEvent.Start event) {
        if (!(event.getLevel() instanceof net.minecraft.server.level.ServerLevel level)) {
            return;
        }
        net.minecraft.world.phys.Vec3 position = event.getExplosion().getPosition();
        BlockPos origin = BlockPos.containing(position.x, position.y, position.z);
        if (lockedUnit(RegionData.get(level), origin, level.dimension().location().toString(),
                Region.Flag.EXPLOSIONS)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onExplosionDetonate(ExplosionEvent.Detonate event) {
        if (!(event.getLevel() instanceof net.minecraft.server.level.ServerLevel level)) {
            return;
        }
        RegionData data = RegionData.get(level);
        String dimension = level.dimension().location().toString();
        event.getAffectedBlocks().removeIf(pos ->
                lockedUnit(data, pos, dimension, Region.Flag.EXPLOSIONS)
                        || cityBlocksBuilding(data, pos, dimension)
                        && !envOpen(data, pos, dimension, Region.Flag.EXPLOSIONS)
        );
        event.getAffectedEntities().removeIf(entity ->
                lockedUnit(data, entity.blockPosition(), dimension, Region.Flag.EXPLOSIONS)
        );
    }

    @SubscribeEvent
    public void onInteract(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }
        if (event.getItemStack().is(ModItems.ROOM_MARKER.get())) {
            // The marker only selects points inside the holder's own premises, so the block is not used.
            event.setUseBlock(net.minecraftforge.eventbus.api.Event.Result.DENY);
            return;
        }
        BlockPos target = event.getPos();
        RegionData data = RegionData.get(player.serverLevel());
        String dimension = player.level().dimension().location().toString();
        net.minecraft.world.level.block.entity.BlockEntity clickedBlockEntity =
                event.getLevel().getBlockEntity(target);
        Region clickedProperty = data.unitAt(target, dimension);
        if (clickedBlockEntity instanceof net.minecraft.world.level.block.entity.SignBlockEntity sign
                && TradeSignItem.isTradeSign(sign)) {
            TradeSignItem.updateSummary(sign, clickedProperty, data);
            if (clickedProperty != null) {
                RegionNetwork.openRentalFor(player, clickedProperty.id());
            } else {
                player.sendSystemMessage(net.minecraft.network.chat.Component.translatable(
                        "economy.cityregions_realestate.trade_sign_outside_property"
                ));
            }
            event.setCanceled(true);
            event.setCancellationResult(net.minecraft.world.InteractionResult.SUCCESS);
            return;
        }
        if (clickedBlockEntity instanceof net.minecraft.world.level.block.entity.SignBlockEntity sign
                && isTradeSign(sign) && clickedProperty != null && isListedForTrade(clickedProperty)) {
            RegionNetwork.openRentalFor(player, clickedProperty.id());
            event.setCanceled(true);
            event.setCancellationResult(net.minecraft.world.InteractionResult.SUCCESS);
            return;
        }
        BlockPos placement = event.getLevel().getBlockState(target).canBeReplaced()
                ? target
                : target.relative(event.getHitVec().getDirection());
        net.minecraft.world.item.ItemStack heldItem = player.getItemInHand(event.getHand());
        boolean placingFluid = heldItem.getItem() instanceof BucketItem bucket
                && bucket.getFluid() != Fluids.EMPTY;
        boolean startingFire = heldItem.is(Items.FLINT_AND_STEEL) || heldItem.is(Items.FIRE_CHARGE);
        Region.Flag hazard = placingFluid ? Region.Flag.FLUIDS : Region.Flag.FIRE;
        if ((placingFluid || startingFire)
                && (lockedUnit(data, target, dimension, hazard)
                || lockedUnit(data, placement, dimension, hazard))) {
            cancel(event);
            deny(player);
            return;
        }
        net.minecraft.resources.ResourceLocation heldKey =
                net.minecraftforge.registries.ForgeRegistries.ITEMS.getKey(heldItem.getItem());
        // LittleTiles placement and edits arrive as their own actions and are judged box by box in
        // LittleTilesRegionBridge, so only the vanilla placement veto is skipped for its items.
        boolean littleTilesItem = heldKey != null && heldKey.getNamespace().equals("littletiles");
        boolean planting = heldItem.getItem() instanceof net.minecraft.world.item.BlockItem crop
                && isCrop(crop.getBlock())
                || heldItem.getItem() instanceof net.minecraft.world.item.HoeItem
                || heldItem.getItem() instanceof net.minecraft.world.item.BoneMealItem;
        if (!littleTilesItem
                && (heldItem.getItem() instanceof net.minecraft.world.item.BlockItem || altersWorld(heldItem))
                && (!(allowed(player, placement, Region.Flag.BUILD)
                || planting && allowed(player, placement, Region.Flag.FARMING))
                || actsOnClickedBlock(heldItem) && !(allowed(player, target, Region.Flag.BUILD)
                || planting && allowed(player, target, Region.Flag.FARMING)))
                && !LittleTilesRegionBridge.mayBypassBuild(player, placement)) {
            // Stop the use itself so the item is not consumed or shown as a ghost block;
            // using the clicked block (door, button, ...) is still judged by its own flag below.
            event.setUseItem(net.minecraftforge.eventbus.api.Event.Result.DENY);
            deny(player);
        }
        net.minecraft.world.level.block.state.BlockState clickedState = event.getLevel().getBlockState(target);
        Region.Flag flag = isPublicTerminal(clickedState)
                ? Region.Flag.INTERACT
                : clickedBlockEntity instanceof net.minecraft.world.level.block.entity.SignBlockEntity
                || changedByUse(clickedState)
                ? Region.Flag.BUILD
                : clickedBlockEntity instanceof Container || holdsItems(clickedState)
                ? Region.Flag.CONTAINERS
                : clickedState.is(BlockTags.BEDS)
                ? Region.Flag.USE_BEDS
                : Region.Flag.INTERACT;
        boolean permitted = allowed(player, target, flag);
        if (!permitted && flag == Region.Flag.BUILD
                && clickedBlockEntity instanceof net.minecraft.world.level.block.entity.SignBlockEntity) {
            permitted = allowed(player, target, Region.Flag.DECORATIONS);
        }
        if (!permitted && flag == Region.Flag.BUILD && isCrop(clickedState.getBlock())) {
            permitted = allowed(player, target, Region.Flag.FARMING);
        }
        Region.Flag door = flag == Region.Flag.INTERACT ? doorFlag(clickedState) : null;
        if (permitted && door != null) {
            permitted = allowed(player, target, door);
        }
        if (!permitted) {
            cancel(event);
            deny(player);
        }
    }

    /** Items that change the world without being blocks: buckets, fire, spawn eggs, hanging items, tools. */
    static boolean altersWorld(net.minecraft.world.item.ItemStack stack) {
        net.minecraft.world.item.Item item = stack.getItem();
        return item instanceof BucketItem
                || stack.is(Items.FLINT_AND_STEEL) || stack.is(Items.FIRE_CHARGE)
                || item instanceof net.minecraft.world.item.SpawnEggItem
                || item instanceof net.minecraft.world.item.HangingEntityItem
                || item instanceof net.minecraft.world.item.ArmorStandItem
                || item instanceof net.minecraft.world.item.BoatItem
                || item instanceof net.minecraft.world.item.MinecartItem
                || item instanceof net.minecraft.world.item.EndCrystalItem
                || item instanceof net.minecraft.world.item.HoeItem
                || item instanceof net.minecraft.world.item.AxeItem
                || item instanceof net.minecraft.world.item.ShovelItem
                || item instanceof net.minecraft.world.item.ShearsItem
                || item instanceof net.minecraft.world.item.BoneMealItem;
    }

    /** Tools, fire and buckets change the block that was clicked, not only the space next to it. */
    private static boolean actsOnClickedBlock(net.minecraft.world.item.ItemStack stack) {
        net.minecraft.world.item.Item item = stack.getItem();
        return item instanceof BucketItem
                || stack.is(Items.FLINT_AND_STEEL) || stack.is(Items.FIRE_CHARGE)
                || item instanceof net.minecraft.world.item.HoeItem
                || item instanceof net.minecraft.world.item.AxeItem
                || item instanceof net.minecraft.world.item.ShovelItem
                || item instanceof net.minecraft.world.item.ShearsItem
                || item instanceof net.minecraft.world.item.BoneMealItem;
    }

    /** Blocks whose right-click changes them (not only opens something), so it counts as building. */
    private static boolean changedByUse(net.minecraft.world.level.block.state.BlockState state) {
        net.minecraft.world.level.block.Block block = state.getBlock();
        return block instanceof net.minecraft.world.level.block.FlowerPotBlock
                || block instanceof net.minecraft.world.level.block.AbstractCauldronBlock
                || block instanceof net.minecraft.world.level.block.JukeboxBlock
                || block instanceof net.minecraft.world.level.block.ComposterBlock
                || block instanceof net.minecraft.world.level.block.CandleBlock
                || block instanceof net.minecraft.world.level.block.CandleCakeBlock
                || block instanceof net.minecraft.world.level.block.CakeBlock
                || block instanceof net.minecraft.world.level.block.NoteBlock
                || block instanceof net.minecraft.world.level.block.CampfireBlock
                || block instanceof net.minecraft.world.level.block.RespawnAnchorBlock
                || block instanceof net.minecraft.world.level.block.SweetBerryBushBlock
                || block instanceof net.minecraft.world.level.block.BeehiveBlock;
    }

    /** Storage-like blocks whose contents are not exposed as a plain {@link Container}. */
    private static boolean holdsItems(net.minecraft.world.level.block.state.BlockState state) {
        net.minecraft.world.level.block.Block block = state.getBlock();
        return block instanceof net.minecraft.world.level.block.LecternBlock
                || block instanceof net.minecraft.world.level.block.ChiseledBookShelfBlock
                || block instanceof net.minecraft.world.level.block.DecoratedPotBlock;
    }

    /** City territory is closed to building by default, so mobs and explosions must not change it either. */
    static boolean cityBlocksBuilding(RegionData data, BlockPos pos, String dimension) {
        Region city = data.findAt(pos, dimension, Region.Type.CITY);
        return city != null && !Boolean.TRUE.equals(city.flag(Region.Flag.BUILD));
    }

    @SubscribeEvent
    public void onFluidSpread(BlockEvent.FluidPlaceBlockEvent event) {
        if (!(event.getLevel() instanceof net.minecraft.server.level.ServerLevel level)) {
            return;
        }
        RegionData data = RegionData.get(level);
        String dimension = level.dimension().location().toString();
        Region source = data.effectivePropertyAt(event.getLiquidPos(), dimension);
        Region destination = data.effectivePropertyAt(event.getPos(), dimension);
        if ((source != null || destination != null)
                && (source == null || destination == null || !source.id().equals(destination.id()))) {
            event.setNewState(event.getOriginalState());
        }
    }

    @SubscribeEvent
    public void onAttack(LivingAttackEvent event) {
        if (isPtm2Npc(event.getEntity())
                && event.getEntity().level() instanceof net.minecraft.server.level.ServerLevel npcLevel
                && !event.getSource().is(DamageTypeTags.BYPASSES_INVULNERABILITY)) {
            if (event.getSource().getEntity() instanceof ServerPlayer attacker) {
                if (!allowed(attacker, event.getEntity().blockPosition(), Region.Flag.HARM_PASSIVE)) {
                    event.setCanceled(true);
                    deny(attacker);
                }
            } else if (npcProtectedAt(RegionData.get(npcLevel), event.getEntity())) {
                event.setCanceled(true);
            }
            return;
        }
        if (!(event.getSource().getEntity() instanceof ServerPlayer player)) {
            return;
        }
        if (event.getEntity() instanceof net.minecraft.world.entity.animal.Animal) {
            BlockPos at = event.getEntity().blockPosition();
            boolean ok = allowed(player, at, Region.Flag.ANIMALS)
                    || allowed(player, at, Region.Flag.HARM_PASSIVE)
                    && !explicitlyDenied(player, at, Region.Flag.ANIMALS);
            if (!ok) {
                event.setCanceled(true);
                deny(player);
            }
            return;
        }
        Region.Flag flag = event.getEntity() instanceof Player
                ? Region.Flag.PVP
                : event.getEntity() instanceof net.minecraft.world.entity.decoration.ArmorStand
                ? Region.Flag.BUILD
                : !(event.getEntity() instanceof net.minecraft.world.entity.monster.Enemy)
                ? Region.Flag.HARM_PASSIVE
                : null;
        if (flag != null && !allowed(player, event.getEntity().blockPosition(), flag)) {
            event.setCanceled(true);
            deny(player);
        }
    }

    @SubscribeEvent
    public void onPlayerTick(TickEvent.PlayerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || !(event.player instanceof ServerPlayer player)) {
            return;
        }
        RegionData data = RegionData.get(player.serverLevel());
        updateCityPresence(player, data);
        enforceEntry(player);
        if (player.tickCount % 10 == 0
                && (PermissionLevels.canManageRegions(player.createCommandSourceStack())
                || player.isHolding(ModItems.ROOM_MARKER.get()))) {
            Cuboid selection = data.selection(player.getUUID());
            if (selection != null) {
                showSelection(player, selection);
            }
        }
    }

    private final Map<UUID, Vec3> lastOpenPosition = new HashMap<>();
    private final Map<UUID, String> lastOpenDimension = new HashMap<>();

    /** Units whose owner closed {@link Region.Flag#ENTER} push strangers back to where they were allowed. */
    private void enforceEntry(ServerPlayer player) {
        if (player.tickCount % 4 != 0 || player.isPassenger() || PermissionLevels.effectiveLevel(player) >= 3) {
            return;
        }
        String dimension = player.level().dimension().location().toString();
        if (explicitlyDenied(player, player.blockPosition(), Region.Flag.ENTER)) {
            Vec3 last = lastOpenPosition.get(player.getUUID());
            if (last != null && dimension.equals(lastOpenDimension.get(player.getUUID()))) {
                player.teleportTo(last.x, last.y, last.z);
                player.displayClientMessage(net.minecraft.network.chat.Component.literal(
                        "Вход сюда закрыт владельцем."), true);
            }
            return;
        }
        lastOpenPosition.put(player.getUUID(), player.position());
        lastOpenDimension.put(player.getUUID(), dimension);
    }

    @SubscribeEvent
    public void onItemPickup(net.minecraftforge.event.entity.player.EntityItemPickupEvent event) {
        if (event.getEntity() instanceof ServerPlayer player
                && explicitlyDenied(player, event.getItem().blockPosition(), Region.Flag.ITEM_PICKUP)) {
            event.setCanceled(true);
        }
    }

    @SubscribeEvent
    public void onMobSpawnCheck(net.minecraftforge.event.entity.living.MobSpawnEvent.PositionCheck event) {
        if (event.getSpawnType() != net.minecraft.world.entity.MobSpawnType.NATURAL
                || !(event.getEntity() instanceof net.minecraft.world.entity.monster.Enemy)) {
            return;
        }
        net.minecraft.server.level.ServerLevel level = event.getLevel().getLevel();
        RegionData data = RegionData.get(level);
        String dimension = level.dimension().location().toString();
        BlockPos pos = BlockPos.containing(event.getX(), event.getY(), event.getZ());
        Region unit = data.effectivePropertyAt(pos, dimension);
        Region city = data.findAt(pos, dimension, Region.Type.CITY);
        Boolean value = unit != null ? unit.flag(Region.Flag.SPAWN_MOBS) : null;
        if (value == null && city != null) {
            value = city.flag(Region.Flag.SPAWN_MOBS);
        }
        if (Boolean.FALSE.equals(value)) {
            event.setResult(net.minecraftforge.eventbus.api.Event.Result.DENY);
        }
    }

    @SubscribeEvent
    public void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || event.getServer().getTickCount() % 20 != 0) {
            return;
        }
        net.minecraft.server.MinecraftServer server = event.getServer();
        RentalService.tick(server.overworld());
        PropertyTradeService.tick(server.overworld());
        if (event.getServer().getTickCount() % 600 == 0) {
            com.cityregions.realestate.photo.PhotoService.tick(server.overworld());
        }
        RegionData data = RegionData.get(server.overworld());
        for (net.minecraft.server.level.ServerLevel level : server.getAllLevels()) {
            data.processRentalRollbacks(level);
        }
    }

    /** Terminals of these mods (ATMs, ticket machines, ...) are used like buttons, not like private chests. */
    private static final java.util.Set<String> PUBLIC_TERMINAL_NAMESPACES = java.util.Set.of("ptm2");

    private static boolean isPublicTerminal(net.minecraft.world.level.block.state.BlockState state) {
        net.minecraft.resources.ResourceLocation key = ForgeRegistries.BLOCKS.getKey(state.getBlock());
        return key != null && PUBLIC_TERMINAL_NAMESPACES.contains(key.getNamespace());
    }

    private static boolean isPtm2Npc(net.minecraft.world.entity.Entity entity) {
        if (entity instanceof Player) {
            return false;
        }
        net.minecraft.resources.ResourceLocation key = ForgeRegistries.ENTITY_TYPES.getKey(entity.getType());
        return key != null && PUBLIC_TERMINAL_NAMESPACES.contains(key.getNamespace())
                && entity instanceof net.minecraft.world.entity.LivingEntity;
    }

    /** City NPCs are protected from every source except void and /kill unless the territory allows harm. */
    private static boolean npcProtectedAt(RegionData data, net.minecraft.world.entity.Entity entity) {
        String dimension = entity.level().dimension().location().toString();
        BlockPos pos = entity.blockPosition();
        Region city = data.findAt(pos, dimension, Region.Type.CITY);
        if (city == null) {
            return false;
        }
        Region property = data.effectivePropertyAt(pos, dimension);
        Boolean flag = property != null ? property.flag(Region.Flag.HARM_PASSIVE) : null;
        if (flag == null) {
            flag = city.flag(Region.Flag.HARM_PASSIVE);
        }
        return !Boolean.TRUE.equals(flag);
    }

    private static boolean isTradeSign(net.minecraft.world.level.block.entity.SignBlockEntity sign) {
        for (int line = 0; line < 4; line++) {
            String text = sign.getFrontText().getMessage(line, false).getString().toLowerCase(java.util.Locale.ROOT);
            if (text.contains("аренд") || text.contains("продаж")
                    || text.contains("rent") || text.contains("sale")) {
                return true;
            }
        }
        return false;
    }

    private static boolean isListedForTrade(Region property) {
        return property.marketplaceRentListed()
                || property.saleMode() != Region.SaleMode.NONE;
    }

    private void updateCityPresence(ServerPlayer player, RegionData data) {
        String dimension = player.level().dimension().location().toString();
        Region city = data.findAt(player.blockPosition(), dimension, Region.Type.CITY);
        String currentCityId = city == null ? "" : city.id();
        String previousCityId = playerCities.put(player.getUUID(), currentCityId);
        if (previousCityId == null) {
            if (city != null) {
                notifyCityEntry(player, city.id());
            }
            return;
        }
        if (previousCityId.equals(currentCityId)) {
            return;
        }
        if (!previousCityId.isEmpty()) {
            player.sendSystemMessage(net.minecraft.network.chat.Component.translatable(
                    "message.cityregions_realestate.city_exit",
                    previousCityId
            ));
        }
        if (city != null) {
            notifyCityEntry(player, city.id());
        }
    }

    private static void notifyCityEntry(ServerPlayer player, String cityId) {
        player.sendSystemMessage(net.minecraft.network.chat.Component.translatable(
                "message.cityregions_realestate.city_enter",
                cityId
        ));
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
        Region property = data.effectivePropertyAt(pos, dimension);
        Region innermost = data.findAt(pos, dimension, Region.Type.PROPERTY);
        if (property != null && property.isBlacklisted(player.getUUID())
                || innermost != null && innermost.isBlacklisted(player.getUUID())) {
            return false;
        }
        if (city != null && city.isBlacklisted(player.getUUID())) {
            return false;
        }

        if (flag == Region.Flag.BUILD && data.hasRental(player.getUUID())) {
            Region rental = data.tenantPropertyAt(
                    player.getUUID(),
                    pos,
                    player.level().dimension().location().toString()
            );
            if (rental != null) {
                // Inside leased premises the owner's tenant-build switch decides.
                return rental.tenantBuildAllowed();
            }
            // Outside the lease the usual rules apply (own flat, city territory, ...).
        }

        if (property != null && owns(property, player.getUUID())) {
            return property.flag(flag) != null ? property.flag(flag) : propertyDefault(flag);
        }
        if (city != null) {
            if (owns(city, player.getUUID())) {
                return true;
            }
            if (property != null) {
                Boolean unitFlag = property.flag(flag);
                if (Boolean.FALSE.equals(unitFlag)) {
                    return false;
                }
                if (Boolean.TRUE.equals(unitFlag) && strangerMayBeAllowed(flag)) {
                    return true;
                }
            }
            Boolean cityFlag = city.flag(flag);
            return cityFlag != null ? cityFlag : cityDefault(flag);
        }
        return true;
    }

    public static boolean isRentalGraceBlock(ServerPlayer player, BlockPos pos) {
        RegionData data = RegionData.get(player.serverLevel());
        String dimension = player.level().dimension().location().toString();
        Region property = data.effectivePropertyAt(pos, dimension);
        return property != null
                && player.getUUID().equals(property.tenant())
                && property.graceDeadlineAt() > System.currentTimeMillis();
    }

    public static boolean mayModifyBoundaryMicroBlock(ServerPlayer player, BlockPos targetPos, MicroBox box) {
        int level = PermissionLevels.effectiveLevel(player);
        if (level < 2 || level >= 3 || !box.isBoundaryLayer()) {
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
            Region property = data.effectivePropertyAt(targetPos.relative(side), dimension);
            if (property == null || property.isBlacklisted(player.getUUID())
                    || !(property.owner().equals(player.getUUID()) || property.isMember(player.getUUID())
                    || player.getUUID().equals(property.tenant()) && property.tenantBuildAllowed())) {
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
        return region.owner().equals(player)
                || region.isMember(player)
                || player.equals(region.tenant());
    }

    private static boolean isBoundaryAffectingBlock(net.minecraft.world.level.block.Block block) {
        return block == Blocks.TNT
                || block == Blocks.PISTON
                || block == Blocks.STICKY_PISTON
                || block == Blocks.DISPENSER
                || block == Blocks.DROPPER
                || block == Blocks.OBSERVER;
    }

    /** Flags that an owner may open to strangers; building, containers, beds and fights stay closed. */
    private static boolean strangerMayBeAllowed(Region.Flag flag) {
        return switch (flag) {
            case INTERACT, DOORS, SWITCHES, FARMING, ANIMALS, VEHICLES, ITEM_PICKUP, DECORATIONS -> true;
            default -> false;
        };
    }

    /** Whether an explicit "off" in the unit (or, outside one, the city) applies to this player. */
    static boolean explicitlyDenied(ServerPlayer player, BlockPos pos, Region.Flag flag) {
        if (PermissionLevels.effectiveLevel(player) >= 3) {
            return false;
        }
        RegionData data = RegionData.get(player.serverLevel());
        String dimension = player.level().dimension().location().toString();
        Region unit = data.effectivePropertyAt(pos, dimension);
        Region city = data.findAt(pos, dimension, Region.Type.CITY);
        Boolean value = unit != null ? unit.flag(flag) : null;
        if (value == null && city != null && !owns(city, player.getUUID())
                && (unit == null || !owns(unit, player.getUUID()))) {
            value = city.flag(flag);
        }
        return Boolean.FALSE.equals(value);
    }

    /** The unit around the position has switched the environment flag on explicitly. */
    static boolean envOpen(RegionData data, BlockPos pos, String dimension, Region.Flag flag) {
        Region unit = data.effectivePropertyAt(pos, dimension);
        return unit != null && Boolean.TRUE.equals(unit.flag(flag));
    }

    /** Premises are closed to {@code flag} unless their owner opened it. */
    static boolean lockedUnit(RegionData data, BlockPos pos, String dimension, Region.Flag flag) {
        return data.findAt(pos, dimension, Region.Type.PROPERTY) != null && !envOpen(data, pos, dimension, flag);
    }

    static boolean isCrop(net.minecraft.world.level.block.Block block) {
        return block instanceof net.minecraft.world.level.block.CropBlock
                || block instanceof net.minecraft.world.level.block.StemBlock
                || block instanceof net.minecraft.world.level.block.AttachedStemBlock
                || block instanceof net.minecraft.world.level.block.StemGrownBlock
                || block instanceof net.minecraft.world.level.block.NetherWartBlock
                || block instanceof net.minecraft.world.level.block.SweetBerryBushBlock
                || block instanceof net.minecraft.world.level.block.CocoaBlock
                || block instanceof net.minecraft.world.level.block.FarmBlock;
    }

    private static Region.Flag boundaryFlag(net.minecraft.world.level.block.Block block) {
        return block == Blocks.TNT ? Region.Flag.EXPLOSIONS : Region.Flag.MACHINES;
    }

    private static Region.Flag doorFlag(net.minecraft.world.level.block.state.BlockState state) {
        net.minecraft.world.level.block.Block block = state.getBlock();
        if (block instanceof net.minecraft.world.level.block.DoorBlock
                || block instanceof net.minecraft.world.level.block.TrapDoorBlock
                || block instanceof net.minecraft.world.level.block.FenceGateBlock) {
            return Region.Flag.DOORS;
        }
        if (block instanceof net.minecraft.world.level.block.ButtonBlock
                || block instanceof net.minecraft.world.level.block.LeverBlock) {
            return Region.Flag.SWITCHES;
        }
        return null;
    }

    private static boolean propertyDefault(Region.Flag flag) {
        return switch (flag) {
            case BUILD, INTERACT, CONTAINERS, USE_BEDS, DOORS, SWITCHES, ENTER, FARMING, ANIMALS,
                    VEHICLES, SPAWN_MOBS, ITEM_PICKUP, DECORATIONS -> true;
            case PVP, HARM_PASSIVE, FIRE, EXPLOSIONS, MACHINES, FLUIDS -> false;
        };
    }

    private static boolean cityDefault(Region.Flag flag) {
        return switch (flag) {
            case INTERACT, DOORS, SWITCHES, ENTER, VEHICLES, SPAWN_MOBS, ITEM_PICKUP -> true;
            case BUILD, CONTAINERS, USE_BEDS, PVP, HARM_PASSIVE, FIRE, EXPLOSIONS, MACHINES, FLUIDS,
                    FARMING, ANIMALS, DECORATIONS -> false;
        };
    }

    private static void cancel(PlayerInteractEvent event) {
        event.setCanceled(true);
        event.setCancellationResult(net.minecraft.world.InteractionResult.FAIL);
    }

    static void deny(ServerPlayer player) {
        com.mojang.logging.LogUtils.getLogger().debug("Denied {} in {}", player.getGameProfile().getName(),
                new Throwable().getStackTrace()[1].getMethodName());
        player.displayClientMessage(net.minecraft.network.chat.Component.literal("У вас нет разрешения в этом регионе."), true);
        // The client already spent the item it tried to place; resend the inventory so it comes back.
        player.containerMenu.sendAllDataToRemote();
        player.inventoryMenu.sendAllDataToRemote();
    }

    private static void showSelection(ServerPlayer player, Cuboid box) {
        List<Vec3> corners = List.of(
                new Vec3(box.minX(), box.minY(), box.minZ()),
                new Vec3(box.minX(), box.minY(), box.maxZ() + 1.0),
                new Vec3(box.minX(), box.maxY() + 1.0, box.minZ()),
                new Vec3(box.minX(), box.maxY() + 1.0, box.maxZ() + 1.0),
                new Vec3(box.maxX() + 1.0, box.minY(), box.minZ()),
                new Vec3(box.maxX() + 1.0, box.minY(), box.maxZ() + 1.0),
                new Vec3(box.maxX() + 1.0, box.maxY() + 1.0, box.minZ()),
                new Vec3(box.maxX() + 1.0, box.maxY() + 1.0, box.maxZ() + 1.0)
        );
        for (int i = 0; i < corners.size(); i++) {
            Vec3 start = corners.get(i);
            for (int j = i + 1; j < corners.size(); j++) {
                Vec3 end = corners.get(j);
                double dx = end.x - start.x;
                double dy = end.y - start.y;
                double dz = end.z - start.z;
                if ((dx != 0 ? 1 : 0) + (dy != 0 ? 1 : 0) + (dz != 0 ? 1 : 0) != 1) {
                    continue;
                }
                int steps = (int) Math.max(Math.abs(dx), Math.max(Math.abs(dy), Math.abs(dz)));
                int samples = Math.min(steps, 128);
                for (int step = 0; step <= samples; step++) {
                    double fraction = samples == 0 ? 0 : (double) step / samples;
                    player.serverLevel().sendParticles(
                            player,
                            ParticleTypes.END_ROD,
                            false,
                            start.x + dx * fraction,
                            start.y + dy * fraction,
                            start.z + dz * fraction,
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
