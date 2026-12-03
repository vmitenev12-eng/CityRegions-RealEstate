package com.cityregions.realestate.network;

import com.cityregions.realestate.CityRegionsMod;
import com.cityregions.realestate.command.RegionCommands;
import com.cityregions.realestate.permission.PermissionLevels;
import com.cityregions.realestate.region.Cuboid;
import com.cityregions.realestate.region.Region;
import com.cityregions.realestate.region.RegionData;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.fml.DistExecutor;
import net.minecraftforge.network.NetworkDirection;
import net.minecraftforge.network.NetworkEvent;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.PacketDistributor;
import net.minecraftforge.network.simple.SimpleChannel;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;

public final class RegionNetwork {
    private static final String PROTOCOL_VERSION = "5";
    private static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(CityRegionsMod.MOD_ID, "main"),
            () -> PROTOCOL_VERSION,
            PROTOCOL_VERSION::equals,
            PROTOCOL_VERSION::equals
    );
    private static int packetId;

    private RegionNetwork() {
    }

    public static void register() {
        CHANNEL.messageBuilder(GuiActionPacket.class, packetId++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(GuiActionPacket::encode)
                .decoder(GuiActionPacket::new)
                .consumerMainThread(GuiActionPacket::handle)
                .add();
        CHANNEL.messageBuilder(RegionSnapshotPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(RegionSnapshotPacket::encode)
                .decoder(RegionSnapshotPacket::new)
                .consumerMainThread(RegionSnapshotPacket::handle)
                .add();
        CHANNEL.messageBuilder(CreateRegionContextPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(CreateRegionContextPacket::encode)
                .decoder(CreateRegionContextPacket::new)
                .consumerMainThread(CreateRegionContextPacket::handle)
                .add();
    }

    public static void openFor(ServerPlayer player) {
        sendSnapshot(player, "");
    }

    public static void requestRefresh(String selectedId) {
        CHANNEL.sendToServer(new GuiActionPacket(GuiAction.REFRESH, selectedId, "", -1, 0));
    }

    public static void requestAccessRefresh(String regionId) {
        CHANNEL.sendToServer(new GuiActionPacket(GuiAction.REFRESH_ACCESS, regionId, "", -1, 0));
    }

    public static void requestAccessChange(String regionId, AccessOperation operation, String target) {
        CHANNEL.sendToServer(new GuiActionPacket(
                GuiAction.CHANGE_ACCESS,
                regionId,
                target,
                operation.ordinal(),
                0
        ));
    }

    public static void requestOpenGui() {
        CHANNEL.sendToServer(new GuiActionPacket(GuiAction.OPEN_GUI, "", "", -1, 0));
    }

    public static void requestOpenCreateGui() {
        CHANNEL.sendToServer(new GuiActionPacket(GuiAction.OPEN_CREATE_GUI, "", "", -1, 0));
    }

    public static void requestFlagChange(String regionId, Region.Flag flag, int value) {
        CHANNEL.sendToServer(new GuiActionPacket(GuiAction.SET_FLAG, regionId, "", flag.ordinal(), value));
    }

    public static void requestCreateRegion(
            String id,
            Region.Type type,
            String parentCityId,
            String streetName,
            String houseNumber,
            String unitName
    ) {
        CHANNEL.sendToServer(new GuiActionPacket(
                GuiAction.CREATE_REGION,
                id,
                parentCityId,
                type.ordinal(),
                0,
                streetName,
                houseNumber,
                unitName
        ));
    }

    public static void requestWand() {
        CHANNEL.sendToServer(new GuiActionPacket(GuiAction.GIVE_WAND, "", "", -1, 0));
    }

    public static void requestDeleteRegion(String regionId) {
        CHANNEL.sendToServer(new GuiActionPacket(GuiAction.DELETE_REGION, regionId, "", -1, 0));
    }

    public static void requestMergeSelection(String regionId) {
        CHANNEL.sendToServer(new GuiActionPacket(GuiAction.MERGE_SELECTION, regionId, "", -1, 0));
    }

    private static void sendSnapshot(ServerPlayer player, String selectedId) {
        sendSnapshot(player, selectedId, false);
    }

    private static void sendSnapshot(ServerPlayer player, String selectedId, boolean accessScreen) {
        sendSnapshot(player, selectedId, accessScreen, false);
    }

    private static void sendSnapshot(ServerPlayer player, String selectedId, boolean accessScreen, boolean detailsScreen) {
        MinecraftServer server = player.serverLevel().getServer();
        List<RegionInfo> regions = RegionData.get(player.serverLevel()).regions().stream()
                .map(region -> RegionInfo.from(
                        region,
                        server,
                        accessScreen && region.id().equals(selectedId)
                ))
                .toList();
        CHANNEL.send(
                PacketDistributor.PLAYER.with(() -> player),
                new RegionSnapshotPacket(regions, selectedId, accessScreen, detailsScreen)
        );
    }

    public enum AccessOperation {
        SET_OWNER,
        ADD_MEMBER,
        REMOVE_MEMBER,
        ADD_BLACKLIST,
        REMOVE_BLACKLIST
    }

    private enum GuiAction {
        REFRESH,
        REFRESH_ACCESS,
        OPEN_GUI,
        OPEN_CREATE_GUI,
        CREATE_REGION,
        SET_FLAG,
        CHANGE_ACCESS,
        DELETE_REGION,
        MERGE_SELECTION,
        GIVE_WAND
    }

    private static final class GuiActionPacket {
        private final GuiAction action;
        private final String regionId;
        private final String parentCityId;
        private final int flagOrdinal;
        private final int flagValue;
        private final String streetName;
        private final String houseNumber;
        private final String unitName;

        private GuiActionPacket(
                GuiAction action,
                String regionId,
                String parentCityId,
                int flagOrdinal,
                int flagValue
        ) {
            this(action, regionId, parentCityId, flagOrdinal, flagValue, "", "", "");
        }

        private GuiActionPacket(
                GuiAction action,
                String regionId,
                String parentCityId,
                int flagOrdinal,
                int flagValue,
                String streetName,
                String houseNumber,
                String unitName
        ) {
            this.action = action;
            this.regionId = regionId;
            this.parentCityId = parentCityId;
            this.flagOrdinal = flagOrdinal;
            this.flagValue = flagValue;
            this.streetName = streetName;
            this.houseNumber = houseNumber;
            this.unitName = unitName;
        }

        private GuiActionPacket(FriendlyByteBuf buffer) {
            int actionOrdinal = buffer.readUnsignedByte();
            if (actionOrdinal >= GuiAction.values().length) {
                throw new IllegalArgumentException("Unknown GUI action " + actionOrdinal);
            }
            action = GuiAction.values()[actionOrdinal];
            regionId = buffer.readUtf();
            parentCityId = buffer.readUtf();
            flagOrdinal = buffer.readByte();
            flagValue = buffer.readUnsignedByte();
            streetName = buffer.readUtf();
            houseNumber = buffer.readUtf();
            unitName = buffer.readUtf();
            if (flagValue > 2) {
                throw new IllegalArgumentException("Invalid flag value " + flagValue);
            }
        }

        private void encode(FriendlyByteBuf buffer) {
            buffer.writeByte(action.ordinal());
            buffer.writeUtf(regionId);
            buffer.writeUtf(parentCityId);
            buffer.writeByte(flagOrdinal);
            buffer.writeByte(flagValue);
            buffer.writeUtf(streetName);
            buffer.writeUtf(houseNumber);
            buffer.writeUtf(unitName);
        }

        private void handle(Supplier<NetworkEvent.Context> contextSupplier) {
            NetworkEvent.Context context = contextSupplier.get();
            ServerPlayer player = context.getSender();
            if (player != null) {
                context.enqueueWork(() -> handleFor(player));
            }
            context.setPacketHandled(true);
        }

        private void handleFor(ServerPlayer player) {
            if (!PermissionLevels.canManageRegions(player.createCommandSourceStack())) {
                player.sendSystemMessage(Component.translatable("gui.cityregions_realestate.permission_denied"));
                return;
            }

            switch (action) {
                case REFRESH -> sendSnapshot(player, regionId);
                case REFRESH_ACCESS -> sendSnapshot(player, regionId, true);
                case OPEN_GUI -> sendSnapshot(player, "");
                case OPEN_CREATE_GUI -> openCreateGui(player);
                case CREATE_REGION -> createRegion(player);
                case CHANGE_ACCESS -> changeAccess(player);
                case DELETE_REGION -> deleteRegion(player);
                case MERGE_SELECTION -> mergeSelection(player);
                case GIVE_WAND -> {
                    RegionCommands.giveWand(player);
                    sendSnapshot(player, regionId);
                }
                case SET_FLAG -> setFlag(player);
            }
        }

        private void openCreateGui(ServerPlayer player) {
            RegionData data = RegionData.get(player.serverLevel());
            Cuboid selection = data.selection(player.getUUID());
            if (selection == null) {
                player.sendSystemMessage(Component.translatable("gui.cityregions_realestate.selection_required"));
                return;
            }
            String dimension = player.level().dimension().location().toString();
            List<String> cities = data.regions().stream()
                    .filter(region -> region.type() == Region.Type.CITY && region.dimension().equals(dimension))
                    .map(Region::id)
                    .toList();
            List<AddressSuggestion> suggestions = data.regions().stream()
                    .filter(region -> region.type() == Region.Type.PROPERTY
                            && region.dimension().equals(dimension)
                            && !region.streetName().isBlank()
                            && !region.houseNumber().isBlank()
                            && !region.unitName().isBlank())
                    .map(region -> new AddressSuggestion(
                            region.parentCityId(),
                            region.streetName(),
                            region.houseNumber(),
                            region.unitName()
                    ))
                    .distinct()
                    .limit(10_000)
                    .toList();
            CHANNEL.send(
                    PacketDistributor.PLAYER.with(() -> player),
                    new CreateRegionContextPacket(selection, cities, suggestions)
            );
        }

        private void createRegion(ServerPlayer player) {
            Region.Type[] types = Region.Type.values();
            if (flagOrdinal < 0 || flagOrdinal >= types.length || regionId.isBlank() || regionId.length() > 64
                    || regionId.chars().anyMatch(Character::isWhitespace)) {
                player.sendSystemMessage(Component.translatable("gui.cityregions_realestate.invalid_request"));
                return;
            }
            String normalizedStreet = streetName.trim();
            String normalizedHouse = houseNumber.trim();
            String normalizedUnit = unitName.trim();

            RegionData data = RegionData.get(player.serverLevel());
            if (data.region(regionId) != null) {
                player.sendSystemMessage(Component.translatable("gui.cityregions_realestate.duplicate_id", regionId));
                return;
            }
            Cuboid selection = data.selection(player.getUUID());
            if (selection == null) {
                player.sendSystemMessage(Component.translatable("gui.cityregions_realestate.selection_required"));
                return;
            }
            String dimension = player.level().dimension().location().toString();
            Region created;
            if (types[flagOrdinal] == Region.Type.CITY) {
                created = new Region(
                        regionId,
                        Region.Type.CITY,
                        dimension,
                        null,
                        player.getUUID(),
                        RegionData.fullHeightCityZone(player.serverLevel(), selection)
                );
            } else {
                Region city = data.region(parentCityId);
                if (city == null || city.type() != Region.Type.CITY || !city.dimension().equals(dimension)
                        || city.zones().stream().noneMatch(zone -> zone.contains(selection))) {
                    player.sendSystemMessage(Component.translatable("gui.cityregions_realestate.property_outside_city"));
                    return;
                }
                if (!validAddressPart(normalizedStreet, 64)
                        || !validAddressPart(normalizedHouse, 24)
                        || !validAddressPart(normalizedUnit, 32)) {
                    player.sendSystemMessage(Component.translatable("gui.cityregions_realestate.invalid_address"));
                    return;
                }
                if (data.hasPropertyAddress(city.id(), normalizedStreet, normalizedHouse, normalizedUnit)) {
                    player.sendSystemMessage(Component.translatable("gui.cityregions_realestate.duplicate_address"));
                    return;
                }
                created = new Region(
                        regionId,
                        Region.Type.PROPERTY,
                        dimension,
                        city.id(),
                        player.getUUID(),
                        selection,
                        normalizedStreet,
                        normalizedHouse,
                        normalizedUnit
                );
            }
            if (!data.create(created)) {
                player.sendSystemMessage(Component.translatable("gui.cityregions_realestate.duplicate_id", regionId));
                return;
            }
            player.sendSystemMessage(Component.translatable("gui.cityregions_realestate.created", regionId));
            sendSnapshot(player, regionId);
        }

        private static boolean validAddressPart(String value, int maxLength) {
            return !value.isBlank()
                    && value.length() <= maxLength
                    && value.chars().noneMatch(Character::isISOControl);
        }

        private void deleteRegion(ServerPlayer player) {
            RegionData data = RegionData.get(player.serverLevel());
            Region region = data.region(regionId);
            if (region == null) {
                player.sendSystemMessage(Component.translatable("gui.cityregions_realestate.region_missing"));
                sendSnapshot(player, "");
                return;
            }
            String returnCityId = region.type() == Region.Type.PROPERTY ? region.parentCityId() : "";
            int deletedCount = data.delete(regionId);
            if (deletedCount == 0) {
                player.sendSystemMessage(Component.translatable("gui.cityregions_realestate.region_missing"));
                sendSnapshot(player, "");
                return;
            }
            player.sendSystemMessage(Component.translatable(
                    "gui.cityregions_realestate.region_deleted",
                    regionId,
                    deletedCount
            ));
            sendSnapshot(player, returnCityId);
        }

        private void mergeSelection(ServerPlayer player) {
            RegionData data = RegionData.get(player.serverLevel());
            Cuboid selection = data.selection(player.getUUID());
            if (selection == null) {
                player.sendSystemMessage(Component.translatable("gui.cityregions_realestate.selection_required"));
                return;
            }
            RegionCommands.MergeResult result = RegionCommands.mergeSelectedRegion(player, regionId, selection);
            player.sendSystemMessage(result.message());
            if (result.success()) {
                sendSnapshot(player, regionId, false, true);
            }
        }

        private void changeAccess(ServerPlayer player) {
            AccessOperation[] operations = AccessOperation.values();
            if (flagOrdinal < 0 || flagOrdinal >= operations.length) {
                player.sendSystemMessage(Component.translatable("gui.cityregions_realestate.invalid_request"));
                return;
            }
            RegionData data = RegionData.get(player.serverLevel());
            Region region = data.region(regionId);
            if (region == null) {
                player.sendSystemMessage(Component.translatable("gui.cityregions_realestate.region_missing"));
                sendSnapshot(player, "");
                return;
            }

            AccessOperation operation = operations[flagOrdinal];
            UUID targetId;
            if (operation == AccessOperation.REMOVE_MEMBER || operation == AccessOperation.REMOVE_BLACKLIST) {
                try {
                    targetId = UUID.fromString(parentCityId);
                } catch (IllegalArgumentException exception) {
                    player.sendSystemMessage(Component.translatable("gui.cityregions_realestate.invalid_request"));
                    return;
                }
            } else {
                if (!parentCityId.matches("[A-Za-z0-9_]{3,16}")) {
                    player.sendSystemMessage(Component.translatable("gui.cityregions_realestate.invalid_player_name"));
                    return;
                }
                com.mojang.authlib.GameProfile profile = resolveProfile(player, parentCityId);
                if (profile == null || profile.getId() == null) {
                    player.sendSystemMessage(Component.translatable(
                            "gui.cityregions_realestate.player_not_found",
                            parentCityId
                    ));
                    return;
                }
                targetId = profile.getId();
            }

            switch (operation) {
                case SET_OWNER -> {
                    if (region.type() != Region.Type.PROPERTY) {
                        player.sendSystemMessage(Component.translatable("gui.cityregions_realestate.owner_property_only"));
                        return;
                    }
                    region.setOwner(targetId);
                }
                case ADD_MEMBER -> region.addMember(targetId);
                case REMOVE_MEMBER -> region.removeMember(targetId);
                case ADD_BLACKLIST -> {
                    if (region.owner().equals(targetId)) {
                        player.sendSystemMessage(Component.translatable("gui.cityregions_realestate.owner_cannot_be_blacklisted"));
                        return;
                    }
                    region.setBlacklisted(targetId, true);
                }
                case REMOVE_BLACKLIST -> region.setBlacklisted(targetId, false);
            }

            data.setDirty();
            player.sendSystemMessage(Component.translatable("gui.cityregions_realestate.access_updated"));
            sendSnapshot(player, regionId, true);
        }

        private static com.mojang.authlib.GameProfile resolveProfile(ServerPlayer player, String name) {
            ServerPlayer onlinePlayer = player.serverLevel().getServer().getPlayerList().getPlayerByName(name);
            if (onlinePlayer != null) {
                return onlinePlayer.getGameProfile();
            }
            return player.serverLevel().getServer().getProfileCache().get(name).orElse(null);
        }

        private void setFlag(ServerPlayer player) {
            Region.Flag[] flags = Region.Flag.values();
            if (flagOrdinal < 0 || flagOrdinal >= flags.length) {
                player.sendSystemMessage(Component.translatable("gui.cityregions_realestate.invalid_request"));
                return;
            }

            Region region = RegionData.get(player.serverLevel()).region(regionId);
            if (region == null) {
                player.sendSystemMessage(Component.translatable("gui.cityregions_realestate.region_missing"));
                sendSnapshot(player, "");
                return;
            }
            if (flagValue == 2) {
                region.clearFlag(flags[flagOrdinal]);
            } else {
                region.setFlag(flags[flagOrdinal], flagValue == 1);
            }
            RegionData.get(player.serverLevel()).setDirty();
            sendSnapshot(player, regionId, false, region.type() == Region.Type.CITY);
        }
    }

    private static final class CreateRegionContextPacket {
        private final Cuboid selection;
        private final List<String> cities;
        private final List<AddressSuggestion> addressSuggestions;

        private CreateRegionContextPacket(
                Cuboid selection,
                List<String> cities,
                List<AddressSuggestion> addressSuggestions
        ) {
            this.selection = selection;
            this.cities = List.copyOf(cities);
            this.addressSuggestions = List.copyOf(addressSuggestions);
        }

        private CreateRegionContextPacket(FriendlyByteBuf buffer) {
            selection = new Cuboid(
                    buffer.readInt(),
                    buffer.readInt(),
                    buffer.readInt(),
                    buffer.readInt(),
                    buffer.readInt(),
                    buffer.readInt()
            );
            int count = buffer.readVarInt();
            if (count < 0 || count > 10_000) {
                throw new IllegalArgumentException("Invalid city count " + count);
            }
            List<String> decoded = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                decoded.add(buffer.readUtf());
            }
            cities = List.copyOf(decoded);
            int suggestionCount = buffer.readVarInt();
            if (suggestionCount < 0 || suggestionCount > 10_000) {
                throw new IllegalArgumentException("Invalid address suggestion count " + suggestionCount);
            }
            List<AddressSuggestion> decodedSuggestions = new ArrayList<>(suggestionCount);
            for (int i = 0; i < suggestionCount; i++) {
                decodedSuggestions.add(new AddressSuggestion(
                        buffer.readUtf(),
                        buffer.readUtf(),
                        buffer.readUtf(),
                        buffer.readUtf()
                ));
            }
            addressSuggestions = List.copyOf(decodedSuggestions);
        }

        private void encode(FriendlyByteBuf buffer) {
            buffer.writeInt(selection.minX());
            buffer.writeInt(selection.minY());
            buffer.writeInt(selection.minZ());
            buffer.writeInt(selection.maxX());
            buffer.writeInt(selection.maxY());
            buffer.writeInt(selection.maxZ());
            buffer.writeVarInt(cities.size());
            cities.forEach(buffer::writeUtf);
            buffer.writeVarInt(addressSuggestions.size());
            addressSuggestions.forEach(suggestion -> {
                buffer.writeUtf(suggestion.cityId());
                buffer.writeUtf(suggestion.streetName());
                buffer.writeUtf(suggestion.houseNumber());
                buffer.writeUtf(suggestion.unitName());
            });
        }

        private void handle(Supplier<NetworkEvent.Context> contextSupplier) {
            NetworkEvent.Context context = contextSupplier.get();
            context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(
                    Dist.CLIENT,
                    () -> () -> com.cityregions.realestate.client.CreateRegionScreen.open(
                            selection,
                            cities,
                            addressSuggestions
                    )
            ));
            context.setPacketHandled(true);
        }
    }

    private static final class RegionSnapshotPacket {
        private final List<RegionInfo> regions;
        private final String selectedId;
        private final boolean accessScreen;
        private final boolean detailsScreen;

        private RegionSnapshotPacket(
                List<RegionInfo> regions,
                String selectedId,
                boolean accessScreen,
                boolean detailsScreen
        ) {
            this.regions = List.copyOf(regions);
            this.selectedId = selectedId;
            this.accessScreen = accessScreen;
            this.detailsScreen = detailsScreen;
        }

        private RegionSnapshotPacket(FriendlyByteBuf buffer) {
            int count = buffer.readVarInt();
            if (count < 0 || count > 100_000) {
                throw new IllegalArgumentException("Invalid region count " + count);
            }
            List<RegionInfo> decoded = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                decoded.add(RegionInfo.decode(buffer));
            }
            regions = List.copyOf(decoded);
            selectedId = buffer.readUtf();
            accessScreen = buffer.readBoolean();
            detailsScreen = buffer.readBoolean();
        }

        private void encode(FriendlyByteBuf buffer) {
            buffer.writeVarInt(regions.size());
            regions.forEach(region -> region.encode(buffer));
            buffer.writeUtf(selectedId);
            buffer.writeBoolean(accessScreen);
            buffer.writeBoolean(detailsScreen);
        }

        private void handle(Supplier<NetworkEvent.Context> contextSupplier) {
            NetworkEvent.Context context = contextSupplier.get();
            context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(
                    Dist.CLIENT,
                    () -> () -> {
                        if (accessScreen) {
                            com.cityregions.realestate.client.RegionAccessScreen.open(regions, selectedId);
                        } else {
                            com.cityregions.realestate.client.RegionManagementScreen.open(
                                    regions,
                                    selectedId,
                                    detailsScreen
                            );
                        }
                    }
            ));
            context.setPacketHandled(true);
        }
    }

    public record RegionInfo(
            String id,
            String type,
            String dimension,
            String parentCityId,
            String streetName,
            String houseNumber,
            String unitName,
            String ownerName,
            int zoneCount,
            List<Integer> flags,
            List<AccessInfo> members,
            List<AccessInfo> blacklist
    ) {
        private static RegionInfo from(Region region, MinecraftServer server, boolean includeAccessLists) {
            List<Integer> flagValues = new ArrayList<>(Region.Flag.values().length);
            for (Region.Flag flag : Region.Flag.values()) {
                Boolean value = region.flag(flag);
                flagValues.add(value == null ? 2 : value ? 1 : 0);
            }
            ServerPlayer ownerPlayer = server.getPlayerList().getPlayer(region.owner());
            String ownerName = ownerPlayer != null
                    ? ownerPlayer.getGameProfile().getName()
                    : server.getProfileCache().get(region.owner())
                            .map(com.mojang.authlib.GameProfile::getName)
                            .orElse("");
            List<AccessInfo> members = includeAccessLists
                    ? region.members().stream()
                            .map(id -> AccessInfo.from(id, server))
                            .sorted(Comparator.comparing(AccessInfo::playerName))
                            .toList()
                    : List.of();
            List<AccessInfo> blacklist = includeAccessLists
                    ? region.blacklist().stream()
                            .map(id -> AccessInfo.from(id, server))
                            .sorted(Comparator.comparing(AccessInfo::playerName))
                            .toList()
                    : List.of();
            return new RegionInfo(
                    region.id(),
                    region.type().name(),
                    region.dimension(),
                    region.parentCityId() == null ? "" : region.parentCityId(),
                    region.streetName(),
                    region.houseNumber(),
                    region.unitName(),
                    ownerName,
                    region.zones().size(),
                    List.copyOf(flagValues),
                    members,
                    blacklist
            );
        }

        private void encode(FriendlyByteBuf buffer) {
            buffer.writeUtf(id);
            buffer.writeUtf(type);
            buffer.writeUtf(dimension);
            buffer.writeUtf(parentCityId);
            buffer.writeUtf(streetName);
            buffer.writeUtf(houseNumber);
            buffer.writeUtf(unitName);
            buffer.writeUtf(ownerName);
            buffer.writeVarInt(zoneCount);
            buffer.writeVarInt(flags.size());
            flags.forEach(buffer::writeByte);
            writeAccessEntries(buffer, members);
            writeAccessEntries(buffer, blacklist);
        }

        private static RegionInfo decode(FriendlyByteBuf buffer) {
            String id = buffer.readUtf();
            String type = buffer.readUtf();
            String dimension = buffer.readUtf();
            String parentCityId = buffer.readUtf();
            String streetName = buffer.readUtf();
            String houseNumber = buffer.readUtf();
            String unitName = buffer.readUtf();
            String ownerName = buffer.readUtf();
            int zoneCount = buffer.readVarInt();
            int flagCount = buffer.readVarInt();
            if (flagCount != Region.Flag.values().length || zoneCount < 0) {
                throw new IllegalArgumentException("Invalid region snapshot data");
            }
            List<Integer> flags = new ArrayList<>(flagCount);
            for (int i = 0; i < flagCount; i++) {
                int value = buffer.readUnsignedByte();
                if (value > 2) {
                    throw new IllegalArgumentException("Invalid flag value " + value);
                }
                flags.add(value);
            }
            List<AccessInfo> members = readAccessEntries(buffer);
            List<AccessInfo> blacklist = readAccessEntries(buffer);
            return new RegionInfo(
                    id,
                    type,
                    dimension,
                    parentCityId,
                    streetName,
                    houseNumber,
                    unitName,
                    ownerName,
                    zoneCount,
                    List.copyOf(flags),
                    members,
                    blacklist
            );
        }

        private static void writeAccessEntries(FriendlyByteBuf buffer, List<AccessInfo> entries) {
            buffer.writeVarInt(entries.size());
            entries.forEach(entry -> {
                buffer.writeUtf(entry.playerId());
                buffer.writeUtf(entry.playerName());
            });
        }

        private static List<AccessInfo> readAccessEntries(FriendlyByteBuf buffer) {
            int count = buffer.readVarInt();
            if (count < 0 || count > 10_000) {
                throw new IllegalArgumentException("Invalid region access list size " + count);
            }
            List<AccessInfo> entries = new ArrayList<>(count);
            for (int i = 0; i < count; i++) {
                entries.add(new AccessInfo(buffer.readUtf(), buffer.readUtf()));
            }
            return List.copyOf(entries);
        }
    }

    public record AccessInfo(String playerId, String playerName) {
        private static AccessInfo from(UUID playerId, MinecraftServer server) {
            ServerPlayer onlinePlayer = server.getPlayerList().getPlayer(playerId);
            String name = onlinePlayer != null
                    ? onlinePlayer.getGameProfile().getName()
                    : server.getProfileCache().get(playerId)
                            .map(com.mojang.authlib.GameProfile::getName)
                            .orElse("");
            return new AccessInfo(playerId.toString(), name);
        }
    }

    public record AddressSuggestion(String cityId, String streetName, String houseNumber, String unitName) {
    }
}
