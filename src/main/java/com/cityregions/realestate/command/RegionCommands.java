package com.cityregions.realestate.command;

import com.cityregions.realestate.economy.EconomyService;
import com.cityregions.realestate.item.ModItems;
import com.cityregions.realestate.network.RegionNetwork;
import com.cityregions.realestate.permission.PermissionLevels;
import com.cityregions.realestate.region.Cuboid;
import com.cityregions.realestate.region.Region;
import com.cityregions.realestate.region.RegionData;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.GameProfileArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.Collection;
import java.math.BigDecimal;
import java.math.RoundingMode;

public final class RegionCommands {
    private RegionCommands() {
    }

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("cregion")
                .then(Commands.literal("gui")
                        .requires(PermissionLevels::canManageRegions)
                        .executes(context -> openGui(context.getSource().getPlayerOrException())))
                .then(Commands.literal("wand")
                        .requires(PermissionLevels::canManageRegions)
                        .executes(context -> giveWand(context.getSource().getPlayerOrException())))
                .then(Commands.literal("city")
                        .then(Commands.literal("create")
                                .requires(PermissionLevels::canManageRegions)
                                .then(Commands.argument("id", StringArgumentType.word())
                                        .executes(context -> createCity(
                                                context.getSource(),
                                                StringArgumentType.getString(context, "id")
                                        )))))
                .then(Commands.literal("property")
                        .then(Commands.literal("create")
                                .requires(PermissionLevels::canManageRegions)
                                .then(Commands.argument("id", StringArgumentType.word())
                                        .then(Commands.argument("city", StringArgumentType.word())
                                                .executes(context -> createProperty(
                                                        context.getSource(),
                                                        StringArgumentType.getString(context, "id"),
                                                        StringArgumentType.getString(context, "city")
                                                ))))))
                .then(Commands.literal("merge")
                        .requires(PermissionLevels::canManageRegions)
                        .then(Commands.argument("id", StringArgumentType.word())
                                .executes(context -> merge(
                                        context.getSource(),
                                        StringArgumentType.getString(context, "id")
                                ))))
                .then(Commands.literal("flag")
                        .requires(PermissionLevels::canManageRegions)
                        .then(Commands.argument("id", StringArgumentType.word())
                                .then(Commands.argument("flag", StringArgumentType.word())
                                        .then(Commands.argument("value", BoolArgumentType.bool())
                                                .executes(context -> setFlag(
                                                        context.getSource(),
                                                        StringArgumentType.getString(context, "id"),
                                                        StringArgumentType.getString(context, "flag"),
                                                        BoolArgumentType.getBool(context, "value")
                                                ))))))
                .then(Commands.literal("trust")
                        .requires(PermissionLevels::canManageRegions)
                        .then(Commands.argument("id", StringArgumentType.word())
                                .then(Commands.argument("player", GameProfileArgument.gameProfile())
                                        .executes(context -> setPlayerRegionAccess(
                                                context.getSource(),
                                                StringArgumentType.getString(context, "id"),
                                                GameProfileArgument.getGameProfiles(context, "player"),
                                                true
                                        )))))
                .then(Commands.literal("blacklist")
                        .requires(PermissionLevels::canManageRegions)
                        .then(Commands.argument("id", StringArgumentType.word())
                                .then(Commands.argument("player", GameProfileArgument.gameProfile())
                                        .executes(context -> setPlayerBlacklist(
                                                context.getSource(),
                                                StringArgumentType.getString(context, "id"),
                                                GameProfileArgument.getGameProfiles(context, "player"),
                                                true
                                        )))))
                .then(Commands.literal("unblacklist")
                        .requires(PermissionLevels::canManageRegions)
                        .then(Commands.argument("id", StringArgumentType.word())
                                .then(Commands.argument("player", GameProfileArgument.gameProfile())
                                        .executes(context -> setPlayerBlacklist(
                                                context.getSource(),
                                                StringArgumentType.getString(context, "id"),
                                                GameProfileArgument.getGameProfiles(context, "player"),
                                                false
                                        )))))
                .then(Commands.literal("untrust")
                        .requires(PermissionLevels::canManageRegions)
                        .then(Commands.argument("id", StringArgumentType.word())
                                .then(Commands.argument("player", GameProfileArgument.gameProfile())
                                        .executes(context -> setPlayerRegionAccess(
                                                context.getSource(),
                                                StringArgumentType.getString(context, "id"),
                                                GameProfileArgument.getGameProfiles(context, "player"),
                                                false
                                        )))))
                .then(Commands.literal("rank")
                        .requires(source -> source.hasPermission(2))
                        .then(Commands.argument("player", GameProfileArgument.gameProfile())
                                .then(Commands.argument("level", IntegerArgumentType.integer(1, 4))
                                        .executes(context -> setRank(
                                                context.getSource(),
                                                GameProfileArgument.getGameProfiles(context, "player"),
                                                IntegerArgumentType.getInteger(context, "level")
                                        ))))));
        dispatcher.register(Commands.literal("cregion")
                .then(Commands.literal("balance")
                        .executes(context -> showBalance(context.getSource().getPlayerOrException()))
                        .then(Commands.literal("set")
                                .requires(source -> source.hasPermission(2) && !EconomyService.usesPtm2())
                                .then(Commands.argument("player", GameProfileArgument.gameProfile())
                                        .then(Commands.argument(
                                                        "amount",
                                                        DoubleArgumentType.doubleArg(0, 1_000_000_000)
                                                )
                                                .executes(context -> setFallbackBalance(
                                                        context.getSource(),
                                                        GameProfileArgument.getGameProfiles(context, "player"),
                                                        DoubleArgumentType.getDouble(context, "amount")
                                                ))
                                        )
                                )
                        )
                )
        );
        dispatcher.register(Commands.literal("cregion")
                .then(Commands.literal("owner")
                        .requires(PermissionLevels::canManageRegions)
                        .then(Commands.argument("id", StringArgumentType.word())
                                .then(Commands.argument("player", GameProfileArgument.gameProfile())
                                        .executes(context -> setOwner(
                                                context.getSource(),
                                                StringArgumentType.getString(context, "id"),
                                                GameProfileArgument.getGameProfiles(context, "player")
                                        ))))));
    }

    private static int showBalance(ServerPlayer player) {
        EconomyService.balanceCents(player.serverLevel(), player.getUUID()).ifPresentOrElse(
                balance -> player.sendSystemMessage(Component.translatable(
                        "economy.cityregions_realestate.balance",
                        balance / 100.0
                )),
                () -> player.sendSystemMessage(Component.translatable(
                        "economy.cityregions_realestate.account_missing"
                ))
        );
        return 1;
    }

    private static int setFallbackBalance(
            CommandSourceStack source,
            Collection<com.mojang.authlib.GameProfile> profiles,
            double amount
    ) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        long balanceCents = BigDecimal.valueOf(amount)
                .movePointRight(2)
                .setScale(0, RoundingMode.HALF_UP)
                .longValueExact();
        RegionData data = RegionData.get(source.getLevel());
        int updated = 0;
        for (com.mojang.authlib.GameProfile profile : profiles) {
            if (profile.getId() != null && data.setFallbackBalanceCents(profile.getId(), balanceCents)) {
                updated++;
            }
        }
        int updatedCount = updated;
        source.sendSuccess(() -> Component.translatable(
                "economy.cityregions_realestate.balance_set",
                updatedCount,
                balanceCents / 100.0
        ), true);
        return updated;
    }

    public static int giveWand(ServerPlayer player) {
        ItemStack wand = new ItemStack(ModItems.OPERATOR_AXE.get());
        if (!player.getInventory().add(wand)) {
            player.drop(wand, false);
        }
        player.sendSystemMessage(Component.literal("Топор оператора выдан: ПКМ по блоку задает точку выделения."));
        return 1;
    }

    private static int openGui(ServerPlayer player) {
        RegionNetwork.openFor(player);
        return 1;
    }

    private static int createCity(CommandSourceStack source, String id) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        Cuboid selection = selection(source, player);
        if (selection == null) {
            return 0;
        }
        Cuboid cityZone = RegionData.fullHeightCityZone(player.serverLevel(), selection);
        Region region = new Region(
                id,
                Region.Type.CITY,
                player.level().dimension().location().toString(),
                null,
                player.getUUID(),
                cityZone
        );
        if (!RegionData.get(player.serverLevel()).create(region)) {
            source.sendFailure(Component.literal("Регион с таким ID уже существует."));
            return 0;
        }
        source.sendSuccess(() -> Component.literal("Город создан: " + id), true);
        return 1;
    }

    private static int createProperty(CommandSourceStack source, String id, String cityId) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        RegionData data = RegionData.get(player.serverLevel());
        Region city = data.region(cityId);
        if (city == null || city.type() != Region.Type.CITY
                || !city.dimension().equals(player.level().dimension().location().toString())) {
            source.sendFailure(Component.literal("Город не найден в этом измерении."));
            return 0;
        }
        Cuboid selection = selection(source, player);
        if (selection == null) {
            return 0;
        }
        boolean contained = false;
        for (Cuboid zone : city.zones()) {
            if (zone.contains(selection)) {
                contained = true;
                break;
            }
        }
        if (!contained) {
            source.sendFailure(Component.literal("Квартира должна целиком находиться в одном кубе города."));
            return 0;
        }
        Region property = new Region(
                id,
                Region.Type.PROPERTY,
                city.dimension(),
                cityId,
                player.getUUID(),
                selection
        );
        if (!data.create(property)) {
            source.sendFailure(Component.literal("Регион с таким ID уже существует."));
            return 0;
        }
        source.sendSuccess(() -> Component.literal("Объект недвижимости создан: " + id), true);
        return 1;
    }

    private static int merge(CommandSourceStack source, String id) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        Cuboid selected = selection(source, player);
        if (selected == null) {
            return 0;
        }
        MergeResult result = mergeSelectedRegion(player, id, selected);
        if (!result.success()) {
            source.sendFailure(result.message());
            return 0;
        }
        source.sendSuccess(() -> result.message(), true);
        return 1;
    }

    public static MergeResult mergeSelectedRegion(ServerPlayer player, String id, Cuboid selected) {
        Region region = RegionData.get(player.serverLevel()).region(id);
        if (region == null || !region.dimension().equals(player.level().dimension().location().toString())) {
            return new MergeResult(false, Component.translatable("gui.cityregions_realestate.merge_region_missing"));
        }
        Cuboid areaToMerge = region.type() == Region.Type.CITY
                ? RegionData.fullHeightCityZone(player.serverLevel(), selected)
                : selected;
        if (region.type() != Region.Type.CITY) {
            Region city = RegionData.get(player.serverLevel()).region(region.parentCityId());
            boolean contained = city != null && city.zones().stream().anyMatch(zone -> zone.contains(areaToMerge));
            if (!contained) {
                return new MergeResult(false, Component.translatable("gui.cityregions_realestate.merge_outside_city"));
            }
        }
        if (!RegionData.get(player.serverLevel()).merge(id, areaToMerge)) {
            return new MergeResult(false, Component.translatable("gui.cityregions_realestate.merge_failed"));
        }
        return new MergeResult(
                true,
                Component.translatable("gui.cityregions_realestate.merge_success", id)
        );
    }

    public record MergeResult(boolean success, Component message) {
    }

    private static int setFlag(CommandSourceStack source, String id, String name, boolean value) throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        Region region = RegionData.get(player.serverLevel()).region(id);
        Region.Flag flag;
        try {
            flag = Region.Flag.valueOf(name.toUpperCase(java.util.Locale.ROOT));
        } catch (IllegalArgumentException exception) {
            source.sendFailure(Component.literal("Неизвестный флаг. Доступны: BUILD, INTERACT, CONTAINERS, USE_BEDS, PVP, HARM_PASSIVE."));
            return 0;
        }
        if (region == null) {
            source.sendFailure(Component.literal("Регион не найден."));
            return 0;
        }
        region.setFlag(flag, value);
        RegionData.get(player.serverLevel()).setDirty();
        source.sendSuccess(() -> Component.literal("Флаг " + flag + " региона " + id + " = " + value), true);
        return 1;
    }

    private static int setPlayerRegionAccess(CommandSourceStack source, String id, Collection<com.mojang.authlib.GameProfile> profiles, boolean add)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        Region region = RegionData.get(player.serverLevel()).region(id);
        if (region == null) {
            source.sendFailure(Component.literal("Регион не найден."));
            return 0;
        }
        for (com.mojang.authlib.GameProfile profile : profiles) {
            if (add) {
                region.addMember(profile.getId());
            } else {
                region.removeMember(profile.getId());
            }
        }
        RegionData.get(player.serverLevel()).setDirty();
        source.sendSuccess(() -> Component.literal("Список доступа региона обновлен."), true);
        return 1;
    }

    private static int setPlayerBlacklist(CommandSourceStack source, String id, Collection<com.mojang.authlib.GameProfile> profiles, boolean add)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        Region region = RegionData.get(player.serverLevel()).region(id);
        if (region == null) {
            source.sendFailure(Component.literal("Регион не найден."));
            return 0;
        }
        for (com.mojang.authlib.GameProfile profile : profiles) {
            region.setBlacklisted(profile.getId(), add);
        }
        RegionData.get(player.serverLevel()).setDirty();
        source.sendSuccess(() -> Component.literal("Черный список региона обновлен."), true);
        return 1;
    }

    private static int setOwner(CommandSourceStack source, String id, Collection<com.mojang.authlib.GameProfile> profiles)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        ServerPlayer player = source.getPlayerOrException();
        RegionData data = RegionData.get(player.serverLevel());
        Region region = data.region(id);
        if (region == null || region.type() != Region.Type.PROPERTY || profiles.size() != 1) {
            source.sendFailure(Component.literal("Укажите один существующий регион недвижимости и одного игрока."));
            return 0;
        }
        if (region.tenant() != null || region.rollingBack()
                || region.saleMode() != Region.SaleMode.NONE) {
            source.sendFailure(Component.translatable(
                    "economy.cityregions_realestate.owner_change_denied"
            ));
            return 0;
        }
        region.setOwner(profiles.iterator().next().getId());
        data.setDirty();
        source.sendSuccess(() -> Component.literal("Владелец объекта обновлен."), true);
        return 1;
    }

    private static int setRank(CommandSourceStack source, Collection<com.mojang.authlib.GameProfile> profiles, int level)
            throws com.mojang.brigadier.exceptions.CommandSyntaxException {
        if (level == 4 && source.getEntity() != null) {
            source.sendFailure(Component.literal("Уровень оператора можно назначить только из консоли сервера."));
            return 0;
        }
        RegionData data = RegionData.get(source.getLevel());
        for (com.mojang.authlib.GameProfile profile : profiles) {
            data.setPlayerLevel(profile.getId(), level);
        }
        source.sendSuccess(() -> Component.literal("Уровень прав обновлен: " + level), true);
        return 1;
    }

    private static Cuboid selection(CommandSourceStack source, ServerPlayer player) {
        Cuboid selected = RegionData.get(player.serverLevel()).selection(player.getUUID());
        if (selected == null) {
            source.sendFailure(Component.literal("Сначала выделите две точки топориком оператора."));
            return null;
        }
        return selected;
    }
}
