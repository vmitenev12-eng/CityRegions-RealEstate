package com.cityregions.realestate.network;

import com.cityregions.realestate.CityRegionsMod;
import com.cityregions.realestate.command.RegionCommands;
import com.cityregions.realestate.permission.PermissionLevels;
import com.cityregions.realestate.economy.EconomyService;
import com.cityregions.realestate.region.Cuboid;
import com.cityregions.realestate.region.Region;
import com.cityregions.realestate.region.RegionData;
import com.cityregions.realestate.region.RegionKind;
import com.cityregions.realestate.economy.RentalService;
import com.cityregions.realestate.economy.PropertyTradeService;
import com.cityregions.realestate.item.TradeSignItem;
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
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

public final class RegionNetwork {
    private static final String PROTOCOL_VERSION = "18";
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
        CHANNEL.messageBuilder(PhotoUploadPacket.class, packetId++, NetworkDirection.PLAY_TO_SERVER)
                .encoder(PhotoUploadPacket::encode)
                .decoder(PhotoUploadPacket::new)
                .consumerMainThread(PhotoUploadPacket::handle)
                .add();
        CHANNEL.messageBuilder(PhotoDataPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(PhotoDataPacket::encode)
                .decoder(PhotoDataPacket::new)
                .consumerMainThread(PhotoDataPacket::handle)
                .add();
        CHANNEL.messageBuilder(DescriptionPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(DescriptionPacket::encode)
                .decoder(DescriptionPacket::new)
                .consumerMainThread(DescriptionPacket::handle)
                .add();
        CHANNEL.messageBuilder(CreateRegionContextPacket.class, packetId++, NetworkDirection.PLAY_TO_CLIENT)
                .encoder(CreateRegionContextPacket::encode)
                .decoder(CreateRegionContextPacket::new)
                .consumerMainThread(CreateRegionContextPacket::handle)
                .add();
    }

    public static final int PHOTO_CHUNK_BYTES = 24_000;
    private static final int PHOTO_MAX_CHUNKS = 8;
    private static final long PHOTO_UPLOAD_COOLDOWN_MILLIS = 2_000;
    private static final java.util.Map<UUID, PendingUpload> PENDING_UPLOADS =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.Map<UUID, Long> LAST_UPLOAD = new java.util.concurrent.ConcurrentHashMap<>();

    private static final class PendingUpload {
        private final String regionId;
        private final int total;
        private final java.io.ByteArrayOutputStream data = new java.io.ByteArrayOutputStream();
        private int next;

        private PendingUpload(String regionId, int total) {
            this.regionId = regionId;
            this.total = total;
        }
    }

    public static void sendPhotoToServer(String regionId, byte[] jpeg) {
        int total = (jpeg.length + PHOTO_CHUNK_BYTES - 1) / PHOTO_CHUNK_BYTES;
        for (int index = 0; index < total; index++) {
            int from = index * PHOTO_CHUNK_BYTES;
            CHANNEL.sendToServer(new PhotoUploadPacket(regionId, index, total,
                    java.util.Arrays.copyOfRange(jpeg, from, Math.min(jpeg.length, from + PHOTO_CHUNK_BYTES))));
        }
    }

    public static void requestPhoto(String regionId, int slot) {
        CHANNEL.sendToServer(new GuiActionPacket(GuiAction.REQUEST_PHOTO, regionId, "", slot, 0));
    }

    public static void requestDeletePhoto(String regionId, int slot) {
        CHANNEL.sendToServer(new GuiActionPacket(GuiAction.DELETE_PHOTO, regionId, "", slot, 0));
    }

    private static final class PhotoUploadPacket {
        private final String regionId;
        private final int index;
        private final int total;
        private final byte[] data;

        private PhotoUploadPacket(String regionId, int index, int total, byte[] data) {
            this.regionId = regionId;
            this.index = index;
            this.total = total;
            this.data = data;
        }

        private PhotoUploadPacket(FriendlyByteBuf buffer) {
            this(buffer.readUtf(128), buffer.readVarInt(), buffer.readVarInt(), buffer.readByteArray(PHOTO_CHUNK_BYTES));
        }

        private void encode(FriendlyByteBuf buffer) {
            buffer.writeUtf(regionId, 128);
            buffer.writeVarInt(index);
            buffer.writeVarInt(total);
            buffer.writeByteArray(data);
        }

        private void handle(Supplier<NetworkEvent.Context> contextSupplier) {
            NetworkEvent.Context context = contextSupplier.get();
            ServerPlayer player = context.getSender();
            context.enqueueWork(() -> {
                if (player != null) {
                    receive(player);
                }
            });
            context.setPacketHandled(true);
        }

        private void receive(ServerPlayer player) {
            UUID id = player.getUUID();
            PendingUpload pending = PENDING_UPLOADS.get(id);
            if (index == 0) {
                if (total < 1 || total > PHOTO_MAX_CHUNKS
                        || System.currentTimeMillis() - LAST_UPLOAD.getOrDefault(id, 0L)
                        < PHOTO_UPLOAD_COOLDOWN_MILLIS) {
                    PENDING_UPLOADS.remove(id);
                    return;
                }
                pending = new PendingUpload(regionId, total);
                PENDING_UPLOADS.put(id, pending);
            }
            if (pending == null || index != pending.next || total != pending.total
                    || !regionId.equals(pending.regionId)) {
                PENDING_UPLOADS.remove(id);
                return;
            }
            pending.data.writeBytes(data);
            pending.next++;
            if (pending.next < pending.total) {
                return;
            }
            LAST_UPLOAD.put(id, System.currentTimeMillis());
            PENDING_UPLOADS.remove(id);
            finish(player, pending.regionId, pending.data.toByteArray());
        }

        private void finish(ServerPlayer player, String regionId, byte[] raw) {
            RegionData data = RegionData.get(player.serverLevel());
            Region region = data.region(regionId);
            if (region == null || !GuiActionPacket.canEditDescription(player, region)
                    || !com.cityregions.realestate.photo.PhotoService.isListed(region)) {
                player.sendSystemMessage(Component.translatable("gui.cityregions_realestate.photo_not_listed"));
                return;
            }
            try {
                byte[] jpeg = com.cityregions.realestate.photo.PhotoCodec.reencode(
                        raw, com.cityregions.realestate.photo.PhotoCodec.MAX_SIDE);
                int count = com.cityregions.realestate.photo.PhotoService.store(player.serverLevel())
                        .add(regionId, jpeg);
                if (count < 0) {
                    player.sendSystemMessage(Component.translatable("gui.cityregions_realestate.photo_limit"));
                    return;
                }
                region.setPhotoCount(count);
                data.setDirty();
                CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new PhotoDataPacket(regionId, -1, 0, count, new byte[0]));
            } catch (java.io.IOException exception) {
                player.sendSystemMessage(Component.translatable("gui.cityregions_realestate.photo_rejected"));
            }
        }
    }

    /** Server to client: one chunk of a photo, or (slot -1) the new photo count of the object. */
    private static final class PhotoDataPacket {
        private final String regionId;
        private final int slot;
        private final int index;
        private final int total;
        private final byte[] data;

        private PhotoDataPacket(String regionId, int slot, int index, int total, byte[] data) {
            this.regionId = regionId;
            this.slot = slot;
            this.index = index;
            this.total = total;
            this.data = data;
        }

        private PhotoDataPacket(FriendlyByteBuf buffer) {
            this(buffer.readUtf(128), buffer.readVarInt() - 1, buffer.readVarInt(), buffer.readVarInt(),
                    buffer.readByteArray(PHOTO_CHUNK_BYTES));
        }

        private void encode(FriendlyByteBuf buffer) {
            buffer.writeUtf(regionId, 128);
            buffer.writeVarInt(slot + 1);
            buffer.writeVarInt(index);
            buffer.writeVarInt(total);
            buffer.writeByteArray(data);
        }

        private void handle(Supplier<NetworkEvent.Context> contextSupplier) {
            NetworkEvent.Context context = contextSupplier.get();
            context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(
                    Dist.CLIENT,
                    () -> () -> com.cityregions.realestate.client.PhotoGalleryScreen.receive(
                            regionId, slot, index, total, data)
            ));
            context.setPacketHandled(true);
        }
    }

    private static final class DescriptionPacket {
        private final String regionId;
        private final String title;
        private final String text;
        private final boolean editable;
        private final int photoCount;

        private DescriptionPacket(String regionId, String title, String text, boolean editable, int photoCount) {
            this.photoCount = photoCount;
            this.regionId = regionId;
            this.title = title;
            this.text = text;
            this.editable = editable;
        }

        private DescriptionPacket(FriendlyByteBuf buffer) {
            this(buffer.readUtf(128), buffer.readUtf(256),
                    buffer.readUtf(Region.MAX_DESCRIPTION_LENGTH), buffer.readBoolean(), buffer.readVarInt());
        }

        private void encode(FriendlyByteBuf buffer) {
            buffer.writeUtf(regionId, 128);
            buffer.writeUtf(title, 256);
            buffer.writeUtf(text, Region.MAX_DESCRIPTION_LENGTH);
            buffer.writeBoolean(editable);
            buffer.writeVarInt(photoCount);
        }

        private void handle(Supplier<NetworkEvent.Context> contextSupplier) {
            NetworkEvent.Context context = contextSupplier.get();
            context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(
                    Dist.CLIENT,
                    () -> () -> com.cityregions.realestate.client.DescriptionScreen.open(
                            regionId, title, text, editable, photoCount)
            ));
            context.setPacketHandled(true);
        }
    }

    public static void openFor(ServerPlayer player) {
        sendSnapshot(player, "");
    }

    public static void openRentalFor(ServerPlayer player, String propertyId) {
        sendRentalSnapshot(player, propertyId);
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

    public static void requestCreateRegion(RegionKind kind, String cityId, String street, String number) {
        CHANNEL.sendToServer(new GuiActionPacket(
                GuiAction.CREATE_REGION,
                cityId,
                "",
                kind.ordinal(),
                0,
                street,
                "",
                number
        ));
    }

    public static void requestRoomMarker(String regionId) {
        CHANNEL.sendToServer(new GuiActionPacket(GuiAction.GIVE_ROOM_MARKER, regionId, "", -1, 0));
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

    public static void requestOpenRental(String regionId) {
        CHANNEL.sendToServer(new GuiActionPacket(GuiAction.OPEN_RENTAL, regionId, "", -1, 0));
    }

    public static void requestSetRentPrice(String regionId, long priceCents) {
        CHANNEL.sendToServer(new GuiActionPacket(
                GuiAction.SET_RENT_PRICE,
                regionId,
                "",
                -1,
                0,
                "",
                "",
                "",
                priceCents,
                0,
                0
        ));
    }

    public static void requestDescription(String regionId) {
        CHANNEL.sendToServer(new GuiActionPacket(GuiAction.GET_DESCRIPTION, regionId, "", -1, 0));
    }

    public static void requestSetDescription(String regionId, String text) {
        CHANNEL.sendToServer(new GuiActionPacket(
                GuiAction.SET_DESCRIPTION, regionId, "", -1, 0, "", "", text));
    }

    public static void requestSetKeepRenovation(String regionId, boolean keep) {
        CHANNEL.sendToServer(new GuiActionPacket(
                GuiAction.SET_KEEP_RENOVATION,
                regionId,
                "",
                -1,
                keep ? 1 : 0
        ));
    }

    public static void requestWithdrawAllCityTreasury(String cityId) {
        CHANNEL.sendToServer(new GuiActionPacket(
                GuiAction.WITHDRAW_CITY_TREASURY,
                cityId,
                "",
                -1,
                1,
                "",
                "",
                "",
                0,
                0,
                0
        ));
    }

    public static void requestSetTenantBuildAllowed(String regionId, boolean allowed) {
        CHANNEL.sendToServer(new GuiActionPacket(
                GuiAction.SET_TENANT_BUILD_ALLOWED,
                regionId,
                "",
                -1,
                allowed ? 1 : 0
        ));
    }

    public static void requestSetTaxRate(String cityId, int taxBasisPoints) {
        CHANNEL.sendToServer(new GuiActionPacket(
                GuiAction.SET_TAX_RATE,
                cityId,
                "",
                -1,
                0,
                "",
                "",
                "",
                taxBasisPoints,
                0,
                0
        ));
    }

    public static void requestRentalApplication(String propertyId) {
        CHANNEL.sendToServer(new GuiActionPacket(GuiAction.APPLY_RENTAL, propertyId, "", -1, 0));
    }

    public static void requestRentalDecision(String propertyId, UUID applicant, boolean accepted) {
        CHANNEL.sendToServer(new GuiActionPacket(
                GuiAction.DECIDE_RENTAL,
                propertyId,
                applicant.toString(),
                -1,
                accepted ? 1 : 0
        ));
    }

    public static void requestEndRental(String propertyId) {
        CHANNEL.sendToServer(new GuiActionPacket(GuiAction.END_RENTAL, propertyId, "", -1, 0));
    }

    public static void requestSetMarketplaceRent(String propertyId, boolean listed) {
        CHANNEL.sendToServer(new GuiActionPacket(
                GuiAction.SET_MARKET_RENT,
                propertyId,
                "",
                -1,
                listed ? 1 : 0
        ));
    }

    public static void requestSetRentalPeriod(String regionId, int days) {
        CHANNEL.sendToServer(new GuiActionPacket(
                GuiAction.SET_RENTAL_PERIOD,
                regionId,
                "",
                -1,
                0,
                "",
                "",
                "",
                days,
                0,
                0
        ));
    }

    public static void requestConfigureSaleListings(
            String propertyId,
            boolean local,
            boolean marketplace,
            boolean auction,
            long priceCents,
            long auctionStepMillis
    ) {
        int listingMask = (local ? 1 : 0) | (marketplace ? 2 : 0) | (auction ? 4 : 0);
        CHANNEL.sendToServer(new GuiActionPacket(
                GuiAction.LIST_FOR_SALE,
                propertyId,
                "",
                -1,
                listingMask,
                "",
                "",
                "",
                priceCents,
                auctionStepMillis,
                0
        ));
    }

    public static void requestCancelSaleListing(String propertyId) {
        requestCancelSaleListing(propertyId, 0);
    }

    /** channel: 0 = all, 1 = direct (sign), 2 = marketplace, 3 = auction. */
    public static void requestCancelSaleListing(String propertyId, int channel) {
        CHANNEL.sendToServer(new GuiActionPacket(GuiAction.CANCEL_SALE_LISTING, propertyId, "", -1, channel));
    }

    public static void requestBuyProperty(String propertyId) {
        CHANNEL.sendToServer(new GuiActionPacket(GuiAction.BUY_PROPERTY, propertyId, "", -1, 0));
    }

    public static void requestAuctionBid(String propertyId, long bidCents) {
        CHANNEL.sendToServer(new GuiActionPacket(
                GuiAction.BID_AUCTION,
                propertyId,
                "",
                -1,
                0,
                "",
                "",
                "",
                bidCents,
                0,
                0
        ));
    }

    public static void requestSetCityTradeRates(
            String cityId,
            int rentTaxBasisPoints,
            int saleTaxBasisPoints,
            int marketSaleCommissionBasisPoints,
            int marketRentCommissionBasisPoints
    ) {
        CHANNEL.sendToServer(new GuiActionPacket(
                GuiAction.SET_CITY_TRADE_RATES,
                cityId,
                "",
                -1,
                0,
                "",
                "",
                "",
                rentTaxBasisPoints,
                saleTaxBasisPoints,
                marketSaleCommissionBasisPoints,
                marketRentCommissionBasisPoints
        ));
    }

    public static void requestWithdrawCityTreasury(String cityId, long amountCents) {
        CHANNEL.sendToServer(new GuiActionPacket(
                GuiAction.WITHDRAW_CITY_TREASURY,
                cityId,
                "",
                -1,
                0,
                "",
                "",
                "",
                amountCents,
                0,
                0
        ));
    }

    public static void requestOpenEconomySettings() {
        CHANNEL.sendToServer(new GuiActionPacket(GuiAction.OPEN_ECONOMY_SETTINGS, "", "", -1, 0));
    }

    public static void requestSetEconomySettings(long periodMillis, long warningMillis, long graceMillis) {
        CHANNEL.sendToServer(new GuiActionPacket(
                GuiAction.SET_ECONOMY_SETTINGS,
                "",
                "",
                -1,
                0,
                "",
                "",
                "",
                periodMillis,
                warningMillis,
                graceMillis
        ));
    }

    private static void sendSnapshot(ServerPlayer player, String selectedId) {
        sendSnapshot(player, selectedId, false);
    }

    private static void sendSnapshot(ServerPlayer player, String selectedId, boolean accessScreen) {
        sendSnapshot(player, selectedId, accessScreen, false);
    }

    private static void sendSnapshot(ServerPlayer player, String selectedId, boolean accessScreen, boolean detailsScreen) {
        sendSnapshot(player, selectedId, accessScreen, detailsScreen, false);
    }

    private static void sendSnapshot(
            ServerPlayer player,
            String selectedId,
            boolean accessScreen,
            boolean detailsScreen,
            boolean rentalScreen
    ) {
        MinecraftServer server = player.serverLevel().getServer();
        RegionData data = RegionData.get(player.serverLevel());
        boolean operatorView = PermissionLevels.canManageRegions(player.createCommandSourceStack());
        List<RegionInfo> regions = data.regions().stream()
                .map(region -> RegionInfo.from(
                        region,
                        server,
                        accessScreen && region.id().equals(selectedId),
                        player.getUUID(),
                        data,
                        operatorView
                ))
                .toList();
        CHANNEL.send(
                PacketDistributor.PLAYER.with(() -> player),
                new RegionSnapshotPacket(
                        regions,
                        selectedId,
                        accessScreen,
                        detailsScreen,
                        rentalScreen,
                        PermissionLevels.canManageRegions(player.createCommandSourceStack()),
                        false,
                        data.rentPeriodMillis(),
                        data.warningMillis(),
                        data.graceMillis()
                )
        );
    }

    private static void sendRentalSnapshot(ServerPlayer player, String selectedId) {
        sendSnapshot(player, selectedId, false, false, true);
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
        OPEN_RENTAL,
        OPEN_ECONOMY_SETTINGS,
        SET_CITY_TRADE_RATES,
        WITHDRAW_CITY_TREASURY,
        CREATE_REGION,
        SET_FLAG,
        SET_RENT_PRICE,
        SET_TENANT_BUILD_ALLOWED,
        SET_KEEP_RENOVATION,
        SET_TAX_RATE,
        SET_ECONOMY_SETTINGS,
        APPLY_RENTAL,
        DECIDE_RENTAL,
        END_RENTAL,
        SET_MARKET_RENT,
        SET_RENTAL_PERIOD,
        LIST_FOR_SALE,
        CANCEL_SALE_LISTING,
        BUY_PROPERTY,
        BID_AUCTION,
        CHANGE_ACCESS,
        DELETE_REGION,
        MERGE_SELECTION,
        GIVE_WAND,
        GIVE_ROOM_MARKER,
        GET_DESCRIPTION,
        SET_DESCRIPTION,
        REQUEST_PHOTO,
        DELETE_PHOTO
    }

    private static final int MAX_ACTIONS_PER_SECOND = 30;
    private static final java.util.Map<UUID, long[]> ACTION_BUDGET = new java.util.concurrent.ConcurrentHashMap<>();

    /** A modified client could flood the server with actions that each rebuild a full snapshot. */
    private static boolean withinActionBudget(UUID player) {
        long now = System.currentTimeMillis();
        long[] window = ACTION_BUDGET.computeIfAbsent(player, id -> new long[]{now, 0});
        if (now - window[0] >= 1_000) {
            window[0] = now;
            window[1] = 0;
        }
        return ++window[1] <= MAX_ACTIONS_PER_SECOND;
    }

    public static void forgetPlayer(UUID player) {
        ACTION_BUDGET.remove(player);
        PENDING_UPLOADS.remove(player);
        LAST_UPLOAD.remove(player);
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
        private final long valueA;
        private final long valueB;
        private final long valueC;
        private final long valueD;

        private GuiActionPacket(
                GuiAction action,
                String regionId,
                String parentCityId,
                int flagOrdinal,
                int flagValue
        ) {
            this(action, regionId, parentCityId, flagOrdinal, flagValue, "", "", "", 0, 0, 0, 0);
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
            this(action, regionId, parentCityId, flagOrdinal, flagValue,
                    streetName, houseNumber, unitName, 0, 0, 0, 0);
        }

        private GuiActionPacket(
                GuiAction action,
                String regionId,
                String parentCityId,
                int flagOrdinal,
                int flagValue,
                String streetName,
                String houseNumber,
                String unitName,
                long valueA,
                long valueB,
                long valueC
        ) {
            this(action, regionId, parentCityId, flagOrdinal, flagValue,
                    streetName, houseNumber, unitName, valueA, valueB, valueC, 0);
        }

        private GuiActionPacket(
                GuiAction action,
                String regionId,
                String parentCityId,
                int flagOrdinal,
                int flagValue,
                String streetName,
                String houseNumber,
                String unitName,
                long valueA,
                long valueB,
                long valueC,
                long valueD
        ) {
            this.action = action;
            this.regionId = regionId;
            this.parentCityId = parentCityId;
            this.flagOrdinal = flagOrdinal;
            this.flagValue = flagValue;
            this.streetName = streetName;
            this.houseNumber = houseNumber;
            this.unitName = unitName;
            this.valueA = valueA;
            this.valueB = valueB;
            this.valueC = valueC;
            this.valueD = valueD;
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
            valueA = buffer.readLong();
            valueB = buffer.readLong();
            valueC = buffer.readLong();
            valueD = buffer.readLong();
            int maxFlagValue = action == GuiAction.LIST_FOR_SALE ? 7
                    : action == GuiAction.CANCEL_SALE_LISTING ? 3 : 2;
            if (flagValue > maxFlagValue) {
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
            buffer.writeLong(valueA);
            buffer.writeLong(valueB);
            buffer.writeLong(valueC);
            buffer.writeLong(valueD);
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
            if (!withinActionBudget(player.getUUID())) {
                return;
            }
            boolean publicAction = switch (action) {
                case OPEN_GUI, REFRESH, OPEN_RENTAL, APPLY_RENTAL, DECIDE_RENTAL, END_RENTAL,
                        SET_RENT_PRICE, SET_TENANT_BUILD_ALLOWED, SET_KEEP_RENOVATION, SET_TAX_RATE, SET_MARKET_RENT,
                        SET_RENTAL_PERIOD, LIST_FOR_SALE, CANCEL_SALE_LISTING, BUY_PROPERTY, BID_AUCTION,
                        SET_CITY_TRADE_RATES, WITHDRAW_CITY_TREASURY,
                        // Owners tune the flags of their own house, entrance, premises or room.
                        SET_FLAG,
                        // Both check the listing and ownership themselves.
                        GET_DESCRIPTION, SET_DESCRIPTION, REQUEST_PHOTO, DELETE_PHOTO,
                        // These check ownership themselves: owners may manage rooms in their premises.
                        OPEN_CREATE_GUI, CREATE_REGION, DELETE_REGION, GIVE_ROOM_MARKER -> true;
                default -> false;
            };
            boolean canManage = PermissionLevels.canManageRegions(player.createCommandSourceStack());
            if (!publicAction && !canManage) {
                player.sendSystemMessage(Component.translatable("gui.cityregions_realestate.permission_denied"));
                return;
            }

            switch (action) {
                case REFRESH -> sendSnapshot(player, regionId);
                case REFRESH_ACCESS -> sendSnapshot(player, regionId, true);
                case OPEN_GUI -> sendSnapshot(player, "");
                case OPEN_CREATE_GUI -> openCreateGui(player);
                case OPEN_RENTAL -> openRentalGui(player);
                case OPEN_ECONOMY_SETTINGS -> sendEconomySettings(player);
                case CREATE_REGION -> createRegion(player);
                case CHANGE_ACCESS -> changeAccess(player);
                case DELETE_REGION -> deleteRegion(player);
                case MERGE_SELECTION -> mergeSelection(player);
                case GIVE_WAND -> {
                    RegionCommands.giveWand(player);
                    sendSnapshot(player, regionId);
                }
                case GIVE_ROOM_MARKER -> {
                    if (RegionCommands.giveRoomMarker(player)) {
                        sendSnapshot(player, regionId);
                    }
                }
                case SET_FLAG -> setFlag(player);
                case SET_RENT_PRICE -> setRentPrice(player);
                case SET_TENANT_BUILD_ALLOWED -> setTenantBuildAllowed(player);
                case SET_KEEP_RENOVATION -> setKeepRenovation(player);
                case GET_DESCRIPTION -> sendDescription(player);
                case SET_DESCRIPTION -> setDescription(player);
                case REQUEST_PHOTO -> sendPhoto(player);
                case DELETE_PHOTO -> deletePhoto(player);
                case SET_TAX_RATE -> setTaxRate(player);
                case SET_CITY_TRADE_RATES -> setCityTradeRates(player);
                case WITHDRAW_CITY_TREASURY -> withdrawCityTreasury(player);
                case SET_ECONOMY_SETTINGS -> setEconomySettings(player);
                case APPLY_RENTAL -> applyForRental(player);
                case DECIDE_RENTAL -> decideRental(player);
                case END_RENTAL -> endRental(player);
                case SET_MARKET_RENT -> setMarketplaceRent(player);
                case SET_RENTAL_PERIOD -> setRentalPeriod(player);
                case LIST_FOR_SALE -> listForSale(player);
                case CANCEL_SALE_LISTING -> cancelSaleListing(player);
                case BUY_PROPERTY -> buyProperty(player);
                case BID_AUCTION -> bidAuction(player);
            }
        }

        private void openRentalGui(ServerPlayer player) {
            Region region = regionId.isBlank()
                    ? null
                    : RegionData.get(player.serverLevel()).region(regionId);
            if (!regionId.isBlank() && region == null) {
                player.sendSystemMessage(Component.translatable("gui.cityregions_realestate.region_missing"));
                return;
            }
            sendRentalSnapshot(player, regionId);
        }

        private void setCityTradeRates(ServerPlayer player) {
            RegionData data = RegionData.get(player.serverLevel());
            Region city = data.region(regionId);
            if (city == null || city.type() != Region.Type.CITY
                    || !city.owner().equals(player.getUUID())
                    || valueA < 0 || valueA > 10_000 || valueB < 0 || valueB > 10_000
                    || valueC < 0 || valueC > 10_000 || valueD < 0 || valueD > 10_000) {
                player.sendSystemMessage(Component.translatable("economy.cityregions_realestate.city_rates_denied"));
                return;
            }
            city.setTaxBasisPoints((int) valueA);
            city.setSaleTaxBasisPoints((int) valueB);
            city.setMarketSaleCommissionBasisPoints((int) valueC);
            city.setMarketRentCommissionBasisPoints((int) valueD);
            data.setDirty();
            player.sendSystemMessage(Component.translatable("economy.cityregions_realestate.city_rates_saved"));
            sendRentalSnapshot(player, regionId);
        }

        private void withdrawCityTreasury(ServerPlayer player) {
            RegionData data = RegionData.get(player.serverLevel());
            Region city = data.region(regionId);
            if (city == null || city.type() != Region.Type.CITY) {
                player.sendSystemMessage(Component.translatable("gui.cityregions_realestate.region_missing"));
                return;
            }
            boolean mayWithdraw = city.owner().equals(player.getUUID())
                    || PermissionLevels.canManageRegions(player.createCommandSourceStack());
            if (!mayWithdraw) {
                player.sendSystemMessage(Component.translatable("economy.cityregions_realestate.treasury_withdraw_denied"));
                return;
            }
            long balance = data.cityTreasuryBalanceCents(regionId);
            long amount = flagValue == 1 ? balance : valueA;
            if (amount <= 0) {
                player.sendSystemMessage(Component.translatable(
                        balance <= 0
                                ? "economy.cityregions_realestate.treasury_empty"
                                : "economy.cityregions_realestate.treasury_withdraw_zero"));
                return;
            }
            if (amount > balance) {
                player.sendSystemMessage(Component.translatable(
                        "economy.cityregions_realestate.treasury_withdraw_insufficient", balance / 100.0));
                return;
            }
            if (!EconomyService.applyDeltas(player.serverLevel(), Map.of(player.getUUID(), amount))) {
                player.sendSystemMessage(Component.translatable("economy.cityregions_realestate.treasury_withdraw_account"));
                return;
            }
            if (!data.withdrawCityTreasuryAsOwner(regionId, amount)) {
                if (!EconomyService.applyDeltas(player.serverLevel(), Map.of(player.getUUID(), -amount))) {
                    throw new IllegalStateException("Could not reverse a failed city treasury withdrawal");
                }
                player.sendSystemMessage(Component.translatable("economy.cityregions_realestate.treasury_withdraw_denied"));
                return;
            }
            player.sendSystemMessage(Component.translatable(
                    "economy.cityregions_realestate.treasury_withdrawn",
                    amount / 100.0
            ));
            sendRentalSnapshot(player, regionId);
        }

        private void setMarketplaceRent(ServerPlayer player) {
            Region property = RegionData.get(player.serverLevel()).region(regionId);
            if (flagValue == 1 && property != null && property.owner().equals(player.getUUID())
                    && property.rentPriceCents() > 0) {
                long fee = (property.rentPriceCents() * 50 + 5_000) / 10_000;
                if (fee > 0 && EconomyService.balanceCents(player.serverLevel(), player.getUUID())
                        .filter(balance -> balance >= fee).isEmpty()) {
                    player.sendSystemMessage(Component.translatable(
                            "economy.cityregions_realestate.insufficient_listing_balance",
                            fee / 100.0
                    ));
                    return;
                }
            }
            if (!PropertyTradeService.setMarketplaceRentListing(player, regionId, flagValue == 1)) {
                player.sendSystemMessage(Component.translatable("economy.cityregions_realestate.market_rent_failed"));
                return;
            }
            player.sendSystemMessage(Component.translatable(
                    flagValue == 1
                            ? "economy.cityregions_realestate.market_rent_listed"
                            : "economy.cityregions_realestate.market_rent_unlisted"
            ));
            sendRentalSnapshot(player, regionId);
        }

        private void setRentalPeriod(ServerPlayer player) {
            RegionData data = RegionData.get(player.serverLevel());
            Region region = data.region(regionId);
            long dayMillis = 24L * 60 * 60 * 1_000;
            boolean owner = region != null && region.owner().equals(player.getUUID());
            if (!owner || (region.type() != Region.Type.CITY
                    && (region.tenant() != null || region.rollingBack()))
                    || valueA < 0 || valueA > 365
                    || (valueA != 0 && valueA < 1)
                    || !region.setRentalPeriodOverrideMillis(valueA * dayMillis)) {
                player.sendSystemMessage(Component.translatable(
                        "economy.cityregions_realestate.rental_period_denied"
                ));
                return;
            }
            data.setDirty();
            TradeSignItem.refreshRegion(player.serverLevel(), data, region);
            player.sendSystemMessage(Component.translatable("economy.cityregions_realestate.rental_period_saved"));
            sendRentalSnapshot(player, regionId);
        }

        private void listForSale(ServerPlayer player) {
            if (flagValue <= 0 || (flagValue & ~7) != 0
                    || !PropertyTradeService.configureSaleListings(
                            player,
                            regionId,
                            (flagValue & 1) != 0,
                            (flagValue & 2) != 0,
                            (flagValue & 4) != 0,
                            valueA,
                            valueB
                    )) {
                player.sendSystemMessage(Component.translatable("economy.cityregions_realestate.sale_listing_failed"));
                return;
            }
            player.sendSystemMessage(Component.translatable("economy.cityregions_realestate.sale_listing_created"));
            sendRentalSnapshot(player, regionId);
        }

        private void cancelSaleListing(ServerPlayer player) {
            if (!PropertyTradeService.cancelListing(player, regionId, flagValue)) {
                player.sendSystemMessage(Component.translatable("economy.cityregions_realestate.sale_cancel_failed"));
                return;
            }
            sendRentalSnapshot(player, regionId);
        }

        private void buyProperty(ServerPlayer player) {
            if (!PropertyTradeService.buy(player, regionId)) {
                player.sendSystemMessage(Component.translatable("economy.cityregions_realestate.purchase_failed"));
                return;
            }
            sendRentalSnapshot(player, regionId);
        }

        private void bidAuction(ServerPlayer player) {
            if (!PropertyTradeService.bid(player, regionId, valueA)) {
                player.sendSystemMessage(Component.translatable("economy.cityregions_realestate.bid_failed"));
                return;
            }
            sendRentalSnapshot(player, regionId);
        }

        private void sendEconomySettings(ServerPlayer player) {
            RegionData data = RegionData.get(player.serverLevel());
            CHANNEL.send(
                    PacketDistributor.PLAYER.with(() -> player),
                    RegionSnapshotPacket.operatorSettings(data.rentPeriodMillis(), data.warningMillis(), data.graceMillis())
            );
        }

        private void setEconomySettings(ServerPlayer player) {
            RegionData data = RegionData.get(player.serverLevel());
            if (!data.setRentalTerms(valueA, valueB, valueC)) {
                player.sendSystemMessage(Component.translatable("economy.cityregions_realestate.invalid_terms"));
                return;
            }
            player.sendSystemMessage(Component.translatable("economy.cityregions_realestate.terms_saved"));
            sendEconomySettings(player);
        }

        private void setRentPrice(ServerPlayer player) {
            RegionData data = RegionData.get(player.serverLevel());
            Region property = data.region(regionId);
            if (property == null || property.type() == Region.Type.CITY
                    || !property.owner().equals(player.getUUID())
                    || property.tenant() != null || property.rollingBack()
                    || !property.setRentPriceCents(valueA)) {
                player.sendSystemMessage(Component.translatable("economy.cityregions_realestate.rent_setting_denied"));
                return;
            }
            data.setDirty();
            TradeSignItem.refreshRegion(player.serverLevel(), data, property);
            player.sendSystemMessage(Component.translatable("economy.cityregions_realestate.rent_saved"));
            sendRentalSnapshot(player, regionId);
        }

        private void setTaxRate(ServerPlayer player) {
            RegionData data = RegionData.get(player.serverLevel());
            Region city = data.region(regionId);
            if (city == null || city.type() != Region.Type.CITY
                    || !city.owner().equals(player.getUUID())
                    || valueA < 0 || valueA > 10_000
                    || !city.setTaxBasisPoints((int) valueA)) {
                player.sendSystemMessage(Component.translatable("economy.cityregions_realestate.tax_setting_denied"));
                return;
            }
            data.setDirty();
            player.sendSystemMessage(Component.translatable("economy.cityregions_realestate.tax_saved"));
            sendRentalSnapshot(player, regionId);
        }

        private static boolean canEditDescription(ServerPlayer player, Region region) {
            return region.type() != Region.Type.CITY
                    && (PermissionLevels.canManageRegions(player.createCommandSourceStack())
                    || region.owner().equals(player.getUUID())
                    && region.tenant() == null && !region.rollingBack());
        }

        private static boolean canReadDescription(ServerPlayer player, Region region) {
            return region.type() != Region.Type.CITY
                    && (canEditDescription(player, region)
                    || region.owner().equals(player.getUUID())
                    || player.getUUID().equals(region.tenant())
                    || region.localSaleListed() || region.marketSaleListed() || region.auctionListed()
                    || region.directRentAvailable() || region.marketplaceRentListed());
        }

        private void sendDescription(ServerPlayer player) {
            Region region = RegionData.get(player.serverLevel()).region(regionId);
            if (region == null || !canReadDescription(player, region)) {
                player.sendSystemMessage(Component.translatable("gui.cityregions_realestate.permission_denied"));
                return;
            }
            CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new DescriptionPacket(
                    region.id(), RegionInfo.addressOf(region), region.description(),
                    canEditDescription(player, region), region.photoCount()));
        }

        private void sendPhoto(ServerPlayer player) {
            Region region = RegionData.get(player.serverLevel()).region(regionId);
            if (region == null || !canReadDescription(player, region)
                    || flagOrdinal < 0 || flagOrdinal >= region.photoCount()) {
                return;
            }
            try {
                byte[] jpeg = com.cityregions.realestate.photo.PhotoService.store(player.serverLevel())
                        .read(regionId, flagOrdinal);
                int total = (jpeg.length + PHOTO_CHUNK_BYTES - 1) / PHOTO_CHUNK_BYTES;
                for (int index = 0; index < total; index++) {
                    int from = index * PHOTO_CHUNK_BYTES;
                    CHANNEL.send(PacketDistributor.PLAYER.with(() -> player), new PhotoDataPacket(regionId,
                            flagOrdinal, index, total,
                            java.util.Arrays.copyOfRange(jpeg, from, Math.min(jpeg.length, from + PHOTO_CHUNK_BYTES))));
                }
            } catch (java.io.IOException ignored) {
                // The file is gone; the count is fixed by the next clean-up.
            }
        }

        private void deletePhoto(ServerPlayer player) {
            RegionData data = RegionData.get(player.serverLevel());
            Region region = data.region(regionId);
            if (region == null || !canEditDescription(player, region)) {
                player.sendSystemMessage(Component.translatable("gui.cityregions_realestate.permission_denied"));
                return;
            }
            try {
                int count = com.cityregions.realestate.photo.PhotoService.store(player.serverLevel())
                        .remove(regionId, flagOrdinal);
                region.setPhotoCount(count);
                data.setDirty();
                CHANNEL.send(PacketDistributor.PLAYER.with(() -> player),
                        new PhotoDataPacket(regionId, -1, 0, count, new byte[0]));
            } catch (java.io.IOException exception) {
                player.sendSystemMessage(Component.translatable("gui.cityregions_realestate.photo_rejected"));
            }
        }

        private void setDescription(ServerPlayer player) {
            RegionData data = RegionData.get(player.serverLevel());
            Region region = data.region(regionId);
            if (region == null || !canEditDescription(player, region)) {
                player.sendSystemMessage(Component.translatable("gui.cityregions_realestate.permission_denied"));
                return;
            }
            if (!region.setDescription(unitName)) {
                player.sendSystemMessage(Component.translatable(
                        "gui.cityregions_realestate.description_too_long", Region.MAX_DESCRIPTION_LENGTH));
                return;
            }
            data.setDirty();
            player.sendSystemMessage(Component.translatable("gui.cityregions_realestate.description_saved"));
            sendRentalSnapshot(player, regionId);
        }

        private void setKeepRenovation(ServerPlayer player) {
            RegionData data = RegionData.get(player.serverLevel());
            Region property = data.region(regionId);
            if (property == null || property.type() == Region.Type.CITY
                    || !property.owner().equals(player.getUUID())
                    || flagValue > 1 || !property.setKeepRenovation(flagValue == 1)) {
                player.sendSystemMessage(Component.translatable(
                        "economy.cityregions_realestate.tenant_build_setting_denied"
                ));
                return;
            }
            data.setDirty();
            sendRentalSnapshot(player, regionId);
        }

        private void setTenantBuildAllowed(ServerPlayer player) {
            RegionData data = RegionData.get(player.serverLevel());
            Region property = data.region(regionId);
            if (property == null || property.type() == Region.Type.CITY
                    || !property.owner().equals(player.getUUID())
                    || property.tenant() != null || property.rollingBack()
                    || flagValue > 1 || !property.setTenantBuildAllowed(flagValue == 1)) {
                player.sendSystemMessage(Component.translatable(
                        "economy.cityregions_realestate.tenant_build_setting_denied"
                ));
                return;
            }
            data.setDirty();
            player.sendSystemMessage(Component.translatable(
                    flagValue == 1
                            ? "economy.cityregions_realestate.tenant_build_enabled"
                            : "economy.cityregions_realestate.tenant_build_disabled"
            ));
            sendRentalSnapshot(player, regionId);
        }

        private void applyForRental(ServerPlayer player) {
            if (!RentalService.apply(player, regionId)) {
                player.sendSystemMessage(Component.translatable("economy.cityregions_realestate.application_failed"));
                return;
            }
            player.sendSystemMessage(Component.translatable("economy.cityregions_realestate.application_sent"));
            sendRentalSnapshot(player, regionId);
        }

        private void decideRental(ServerPlayer player) {
            UUID applicant;
            try {
                applicant = UUID.fromString(parentCityId);
            } catch (IllegalArgumentException exception) {
                player.sendSystemMessage(Component.translatable("gui.cityregions_realestate.invalid_request"));
                return;
            }
            if (!RentalService.decide(player, regionId, applicant, flagValue == 1)) {
                player.sendSystemMessage(Component.translatable("economy.cityregions_realestate.decision_failed"));
                return;
            }
            player.sendSystemMessage(Component.translatable(
                    flagValue == 1
                            ? "economy.cityregions_realestate.rental_started"
                            : "economy.cityregions_realestate.application_rejected"
            ));
            sendRentalSnapshot(player, regionId);
        }

        private void endRental(ServerPlayer player) {
            if (!RentalService.end(player, regionId)) {
                player.sendSystemMessage(Component.translatable("economy.cityregions_realestate.end_denied"));
                return;
            }
            player.sendSystemMessage(Component.translatable("economy.cityregions_realestate.rollback_started"));
            sendRentalSnapshot(player, regionId);
        }

        private void openCreateGui(ServerPlayer player) {
            RegionData data = RegionData.get(player.serverLevel());
            boolean operator = PermissionLevels.canManageRegions(player.createCommandSourceStack());
            if (!operator && !RegionCommands.ownsPremises(player)) {
                player.sendSystemMessage(Component.translatable("gui.cityregions_realestate.permission_denied"));
                return;
            }
            Cuboid selection = data.selection(player.getUUID());
            if (selection == null) {
                player.sendSystemMessage(Component.translatable("gui.cityregions_realestate.selection_required"));
                return;
            }
            String dimension = player.level().dimension().location().toString();
            List<CreateOption> options = new ArrayList<>();
            for (RegionKind kind : RegionKind.values()) {
                if (!operator && (kind == RegionKind.CITY || kind == RegionKind.HOUSE)) {
                    continue;
                }
                Region parent = data.parentFor(kind, dimension, selection);
                if (!operator && parent != null && !parent.owner().equals(player.getUUID())) {
                    parent = null;
                }
                options.add(parent == null
                        ? new CreateOption(kind, "", "", "", "", "")
                        : new CreateOption(
                                kind,
                                parent.id(),
                                parent.streetName(),
                                parent.houseNumber(),
                                parent.entranceNumber(),
                                parent.unitName()
                        ));
            }
            Region city = data.parentFor(RegionKind.HOUSE, dimension, selection);
            List<String> streets = city == null || !operator
                    ? List.of()
                    : data.regions().stream()
                            .filter(region -> city.id().equals(region.parentCityId())
                                    && !region.streetName().isBlank())
                            .map(Region::streetName)
                            .distinct()
                            .limit(1_000)
                            .toList();
            CHANNEL.send(
                    PacketDistributor.PLAYER.with(() -> player),
                    new CreateRegionContextPacket(selection, options, streets)
            );
        }

        private void createRegion(ServerPlayer player) {
            RegionKind[] kinds = RegionKind.values();
            if (flagOrdinal < 0 || flagOrdinal >= kinds.length) {
                player.sendSystemMessage(Component.translatable("gui.cityregions_realestate.invalid_request"));
                return;
            }
            RegionData.Registration result = RegionCommands.register(
                    player, kinds[flagOrdinal], regionId, streetName, unitName);
            player.sendSystemMessage(RegionCommands.registrationMessage(result));
            if (result.status() == RegionData.RegisterStatus.OK) {
                sendSnapshot(player, result.region().id());
            }
        }

        private void deleteRegion(ServerPlayer player) {
            RegionData data = RegionData.get(player.serverLevel());
            Region region = data.region(regionId);
            if (region == null) {
                player.sendSystemMessage(Component.translatable("gui.cityregions_realestate.region_missing"));
                sendSnapshot(player, "");
                return;
            }
            if (!PermissionLevels.canManageRegions(player.createCommandSourceStack())
                    && (PermissionLevels.effectiveLevel(player) < 2
                    || !data.isOwnRoom(region, player.getUUID()))) {
                player.sendSystemMessage(Component.translatable("gui.cityregions_realestate.permission_denied"));
                return;
            }
            if (!data.canDelete(regionId)) {
                player.sendSystemMessage(Component.translatable(
                        "economy.cityregions_realestate.cannot_delete_rented_region"
                ));
                return;
            }
            String returnCityId = region.type() == Region.Type.CITY ? ""
                    : data.isRoom(region) ? region.parentRegionId() : region.parentCityId();
            com.cityregions.realestate.photo.PhotoService.store(player.serverLevel()).removeAll(regionId);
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
                    if (region.type() == Region.Type.CITY) {
                        player.sendSystemMessage(Component.translatable("gui.cityregions_realestate.owner_property_only"));
                        return;
                    }
                    if (region.tenant() != null || region.rollingBack()
                            || region.saleMode() != Region.SaleMode.NONE) {
                        player.sendSystemMessage(Component.translatable(
                                "economy.cityregions_realestate.owner_change_denied"
                        ));
                        return;
                    }
                    UUID previousOwner = region.owner();
                    if (!data.changeOwner(region, targetId)) {
                        player.sendSystemMessage(Component.translatable(
                                "economy.cityregions_realestate.owner_change_denied"
                        ));
                        return;
                    }
                    com.cityregions.realestate.api.ApiEvents.ownerChanged(
                            player.serverLevel(), region, previousOwner, targetId);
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
            boolean operator = PermissionLevels.canManageRegions(player.createCommandSourceStack());
            if (!operator && (region.type() == Region.Type.CITY || !region.owner().equals(player.getUUID())
                    || region.tenant() != null || region.rollingBack())) {
                player.sendSystemMessage(Component.translatable("gui.cityregions_realestate.permission_denied"));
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
        private final List<CreateOption> options;
        private final List<String> streets;

        private CreateRegionContextPacket(Cuboid selection, List<CreateOption> options, List<String> streets) {
            this.selection = selection;
            this.options = List.copyOf(options);
            this.streets = List.copyOf(streets);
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
            int optionCount = buffer.readVarInt();
            if (optionCount < 1 || optionCount > RegionKind.values().length) {
                throw new IllegalArgumentException("Invalid create option count " + optionCount);
            }
            List<CreateOption> decodedOptions = new ArrayList<>(optionCount);
            for (int i = 0; i < optionCount; i++) {
                decodedOptions.add(new CreateOption(
                        buffer.readEnum(RegionKind.class),
                        buffer.readUtf(),
                        buffer.readUtf(),
                        buffer.readUtf(),
                        buffer.readUtf(),
                        buffer.readUtf()
                ));
            }
            options = List.copyOf(decodedOptions);
            int streetCount = buffer.readVarInt();
            if (streetCount < 0 || streetCount > 1_000) {
                throw new IllegalArgumentException("Invalid street count " + streetCount);
            }
            List<String> decodedStreets = new ArrayList<>(streetCount);
            for (int i = 0; i < streetCount; i++) {
                decodedStreets.add(buffer.readUtf());
            }
            streets = List.copyOf(decodedStreets);
        }

        private void encode(FriendlyByteBuf buffer) {
            buffer.writeInt(selection.minX());
            buffer.writeInt(selection.minY());
            buffer.writeInt(selection.minZ());
            buffer.writeInt(selection.maxX());
            buffer.writeInt(selection.maxY());
            buffer.writeInt(selection.maxZ());
            buffer.writeVarInt(options.size());
            options.forEach(option -> {
                buffer.writeEnum(option.kind());
                buffer.writeUtf(option.parentId());
                buffer.writeUtf(option.streetName());
                buffer.writeUtf(option.houseNumber());
                buffer.writeUtf(option.entranceNumber());
                buffer.writeUtf(option.unitName());
            });
            buffer.writeVarInt(streets.size());
            streets.forEach(buffer::writeUtf);
        }

        private void handle(Supplier<NetworkEvent.Context> contextSupplier) {
            NetworkEvent.Context context = contextSupplier.get();
            context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(
                    Dist.CLIENT,
                    () -> () -> com.cityregions.realestate.client.CreateRegionScreen.open(
                            selection,
                            options,
                            streets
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
        private final boolean rentalScreen;
        private final boolean canManage;
        private final boolean operatorSettingsScreen;
        private final long rentPeriodMillis;
        private final long warningMillis;
        private final long graceMillis;

        private RegionSnapshotPacket(
                List<RegionInfo> regions,
                String selectedId,
                boolean accessScreen,
                boolean detailsScreen,
                boolean rentalScreen,
                boolean canManage,
                boolean operatorSettingsScreen,
                long rentPeriodMillis,
                long warningMillis,
                long graceMillis
        ) {
            this.regions = List.copyOf(regions);
            this.selectedId = selectedId;
            this.accessScreen = accessScreen;
            this.detailsScreen = detailsScreen;
            this.rentalScreen = rentalScreen;
            this.canManage = canManage;
            this.operatorSettingsScreen = operatorSettingsScreen;
            this.rentPeriodMillis = rentPeriodMillis;
            this.warningMillis = warningMillis;
            this.graceMillis = graceMillis;
        }

        private static RegionSnapshotPacket operatorSettings(
                long rentPeriodMillis,
                long warningMillis,
                long graceMillis
        ) {
            return new RegionSnapshotPacket(
                    List.of(),
                    "",
                    false,
                    false,
                    false,
                    false,
                    true,
                    rentPeriodMillis,
                    warningMillis,
                    graceMillis
            );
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
            rentalScreen = buffer.readBoolean();
            canManage = buffer.readBoolean();
            operatorSettingsScreen = buffer.readBoolean();
            rentPeriodMillis = buffer.readLong();
            warningMillis = buffer.readLong();
            graceMillis = buffer.readLong();
        }

        private void encode(FriendlyByteBuf buffer) {
            buffer.writeVarInt(regions.size());
            regions.forEach(region -> region.encode(buffer));
            buffer.writeUtf(selectedId);
            buffer.writeBoolean(accessScreen);
            buffer.writeBoolean(detailsScreen);
            buffer.writeBoolean(rentalScreen);
            buffer.writeBoolean(canManage);
            buffer.writeBoolean(operatorSettingsScreen);
            buffer.writeLong(rentPeriodMillis);
            buffer.writeLong(warningMillis);
            buffer.writeLong(graceMillis);
        }

        private void handle(Supplier<NetworkEvent.Context> contextSupplier) {
            NetworkEvent.Context context = contextSupplier.get();
            context.enqueueWork(() -> DistExecutor.unsafeRunWhenOn(
                    Dist.CLIENT,
                    () -> () -> {
                        if (operatorSettingsScreen) {
                            com.cityregions.realestate.client.EconomySettingsScreen.open(
                                    rentPeriodMillis,
                                    warningMillis,
                                    graceMillis
                            );
                        } else if (accessScreen) {
                            com.cityregions.realestate.client.RegionAccessScreen.open(regions, selectedId);
                        } else if (rentalScreen) {
                            com.cityregions.realestate.client.RentalManagementScreen.open(
                                    regions,
                                    selectedId,
                                    canManage,
                                    rentPeriodMillis
                            );
                        } else if (!canManage && !detailsScreen && selectedId.isEmpty()) {
                            // Players get their own overview: exchange, own property, rented property.
                            com.cityregions.realestate.client.RentalManagementScreen.open(
                                    regions,
                                    "",
                                    false,
                                    rentPeriodMillis
                            );
                        } else {
                            com.cityregions.realestate.client.RegionManagementScreen.open(
                                    regions,
                                    selectedId,
                                    detailsScreen,
                                    canManage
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
            String parentRegionId,
            String entranceNumber,
            String roomNumber,
            String ownerId,
            String ownerName,
            long rentPriceCents,
            long rentalPeriodOverrideMillis,
            long effectiveRentalPeriodMillis,
            int taxBasisPoints,
            int saleTaxBasisPoints,
            int marketSaleCommissionBasisPoints,
            int marketRentCommissionBasisPoints,
            long cityTreasuryBalanceCents,
            boolean marketplaceRentListed,
            long marketplaceRentExpiresAt,
            boolean localSaleListed,
            boolean marketSaleListed,
            boolean auctionListed,
            long directSalePriceCents,
            long auctionStartingPriceCents,
            long auctionPriceCents,
            long marketSaleExpiresAt,
            long auctionExpiresAt,
            String saleMode,
            long salePriceCents,
            long saleExpiresAt,
            String auctionBidderId,
            String auctionBidderName,
            long auctionRemainingMillis,
            String tenantId,
            String tenantName,
            long nextPaymentAt,
            long graceDeadlineAt,
            boolean rollingBack,
            boolean tenantBuildAllowed,
            boolean keepRenovation,
            boolean directRentListed,
            boolean hasDescription,
            int photoCount,
            int zoneCount,
            List<Integer> flags,
            List<AccessInfo> members,
            List<AccessInfo> blacklist,
            List<AccessInfo> rentalApplicants
    ) {
        private static String addressOf(Region region) {
            String address = (region.streetName() + " " + region.houseNumber()).strip();
            return address.isEmpty() ? region.id() : address + " (" + region.id() + ")";
        }

        private static RegionInfo from(
                Region region,
                MinecraftServer server,
                boolean includeAccessLists,
                UUID viewerId,
                RegionData data,
                boolean operatorView
        ) {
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
            UUID tenantId = region.tenant();
            String tenantName = tenantId == null
                    ? ""
                    : AccessInfo.from(tenantId, server).playerName();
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
            List<AccessInfo> applicants = region.owner().equals(viewerId) || operatorView
                    ? region.rentalApplicants().stream()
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
                    region.parentRegionId(),
                    region.entranceNumber(),
                    region.roomNumber(),
                    region.owner().toString(),
                    ownerName,
                    region.rentPriceCents(),
                    region.rentalPeriodOverrideMillis(),
                    data.rentalPeriodFor(region),
                    region.taxBasisPoints(),
                    region.saleTaxBasisPoints(),
                    region.marketSaleCommissionBasisPoints(),
                    region.marketRentCommissionBasisPoints(),
                    region.type() == Region.Type.CITY ? data.cityTreasuryBalanceCents(region.id()) : 0,
                    region.marketplaceRentListed(),
                    region.marketplaceRentExpiresAt(),
                    region.localSaleListed(),
                    region.marketSaleListed(),
                    region.auctionListed(),
                    region.directSalePriceCents(),
                    region.auctionStartingPriceCents(),
                    region.auctionPriceCents(),
                    region.marketSaleExpiresAt(),
                    region.auctionExpiresAt(),
                    region.saleMode().name(),
                    region.salePriceCents(),
                    region.saleExpiresAt(),
                    region.auctionBidder() == null ? "" : region.auctionBidder().toString(),
                    region.auctionBidder() == null
                            ? "" : AccessInfo.from(region.auctionBidder(), server).playerName(),
                    region.auctionListed()
                            ? Math.max(0, region.auctionExpiresAt() - System.currentTimeMillis()) : 0,
                    tenantId == null ? "" : tenantId.toString(),
                    tenantName,
                    region.nextPaymentAt(),
                    region.graceDeadlineAt(),
                    region.rollingBack(),
                    region.tenantBuildAllowed(),
                    region.keepRenovation(),
                    region.directRentAvailable(),
                    !region.description().isEmpty(),
                    region.photoCount(),
                    region.zones().size(),
                    List.copyOf(flagValues),
                    members,
                    blacklist,
                    applicants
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
            buffer.writeUtf(parentRegionId);
            buffer.writeUtf(entranceNumber);
            buffer.writeUtf(roomNumber);
            buffer.writeUtf(ownerId);
            buffer.writeUtf(ownerName);
            buffer.writeLong(rentPriceCents);
            buffer.writeLong(rentalPeriodOverrideMillis);
            buffer.writeLong(effectiveRentalPeriodMillis);
            buffer.writeInt(taxBasisPoints);
            buffer.writeInt(saleTaxBasisPoints);
            buffer.writeInt(marketSaleCommissionBasisPoints);
            buffer.writeInt(marketRentCommissionBasisPoints);
            buffer.writeLong(cityTreasuryBalanceCents);
            buffer.writeBoolean(marketplaceRentListed);
            buffer.writeLong(marketplaceRentExpiresAt);
            buffer.writeBoolean(localSaleListed);
            buffer.writeBoolean(marketSaleListed);
            buffer.writeBoolean(auctionListed);
            buffer.writeLong(directSalePriceCents);
            buffer.writeLong(auctionStartingPriceCents);
            buffer.writeLong(auctionPriceCents);
            buffer.writeLong(marketSaleExpiresAt);
            buffer.writeLong(auctionExpiresAt);
            buffer.writeUtf(saleMode);
            buffer.writeLong(salePriceCents);
            buffer.writeLong(saleExpiresAt);
            buffer.writeUtf(auctionBidderId);
            buffer.writeUtf(auctionBidderName);
            buffer.writeLong(auctionRemainingMillis);
            buffer.writeUtf(tenantId);
            buffer.writeUtf(tenantName);
            buffer.writeLong(nextPaymentAt);
            buffer.writeLong(graceDeadlineAt);
            buffer.writeBoolean(rollingBack);
            buffer.writeBoolean(tenantBuildAllowed);
            buffer.writeBoolean(keepRenovation);
            buffer.writeBoolean(directRentListed);
            buffer.writeBoolean(hasDescription);
            buffer.writeVarInt(photoCount);
            buffer.writeVarInt(zoneCount);
            buffer.writeVarInt(flags.size());
            flags.forEach(buffer::writeByte);
            writeAccessEntries(buffer, members);
            writeAccessEntries(buffer, blacklist);
            writeAccessEntries(buffer, rentalApplicants);
        }

        private static RegionInfo decode(FriendlyByteBuf buffer) {
            String id = buffer.readUtf();
            String type = buffer.readUtf();
            String dimension = buffer.readUtf();
            String parentCityId = buffer.readUtf();
            String streetName = buffer.readUtf();
            String houseNumber = buffer.readUtf();
            String unitName = buffer.readUtf();
            String parentRegionId = buffer.readUtf();
            String entranceNumber = buffer.readUtf();
            String roomNumber = buffer.readUtf();
            String ownerId = buffer.readUtf();
            String ownerName = buffer.readUtf();
            long rentPriceCents = buffer.readLong();
            long rentalPeriodOverrideMillis = buffer.readLong();
            long effectiveRentalPeriodMillis = buffer.readLong();
            int taxBasisPoints = buffer.readInt();
            int saleTaxBasisPoints = buffer.readInt();
            int marketSaleCommissionBasisPoints = buffer.readInt();
            int marketRentCommissionBasisPoints = buffer.readInt();
            long cityTreasuryBalanceCents = buffer.readLong();
            boolean marketplaceRentListed = buffer.readBoolean();
            long marketplaceRentExpiresAt = buffer.readLong();
            boolean localSaleListed = buffer.readBoolean();
            boolean marketSaleListed = buffer.readBoolean();
            boolean auctionListed = buffer.readBoolean();
            long directSalePriceCents = buffer.readLong();
            long auctionStartingPriceCents = buffer.readLong();
            long auctionPriceCents = buffer.readLong();
            long marketSaleExpiresAt = buffer.readLong();
            long auctionExpiresAt = buffer.readLong();
            String saleMode = buffer.readUtf();
            long salePriceCents = buffer.readLong();
            long saleExpiresAt = buffer.readLong();
            String auctionBidderId = buffer.readUtf();
            String auctionBidderName = buffer.readUtf();
            long auctionRemainingMillis = buffer.readLong();
            String tenantId = buffer.readUtf();
            String tenantName = buffer.readUtf();
            long nextPaymentAt = buffer.readLong();
            long graceDeadlineAt = buffer.readLong();
            boolean rollingBack = buffer.readBoolean();
            boolean tenantBuildAllowed = buffer.readBoolean();
            boolean keepRenovation = buffer.readBoolean();
            boolean directRentListed = buffer.readBoolean();
            boolean hasDescription = buffer.readBoolean();
            int photoCount = buffer.readVarInt();
            int zoneCount = buffer.readVarInt();
            int flagCount = buffer.readVarInt();
            if (flagCount != Region.Flag.values().length || zoneCount < 0
                    || rentPriceCents < 0 || taxBasisPoints < 0 || taxBasisPoints > 10_000
                    || saleTaxBasisPoints < 0 || saleTaxBasisPoints > 10_000
                    || marketSaleCommissionBasisPoints < 0 || marketSaleCommissionBasisPoints > 10_000
                    || marketRentCommissionBasisPoints < 0 || marketRentCommissionBasisPoints > 10_000
                    || cityTreasuryBalanceCents < 0 || salePriceCents < 0 || saleExpiresAt < 0
                    || directSalePriceCents < 0 || auctionStartingPriceCents < 0 || auctionPriceCents < 0
                    || marketSaleExpiresAt < 0 || auctionExpiresAt < 0
                    || marketplaceRentExpiresAt < 0 || rentalPeriodOverrideMillis < 0
                    || (rentalPeriodOverrideMillis != 0
                    && (rentalPeriodOverrideMillis < 24L * 60 * 60 * 1_000
                    || rentalPeriodOverrideMillis > 365L * 24 * 60 * 60 * 1_000))
                    || effectiveRentalPeriodMillis < 24L * 60 * 60 * 1_000
                    || effectiveRentalPeriodMillis > 365L * 24 * 60 * 60 * 1_000
                    || localSaleListed && directSalePriceCents == 0
                    || marketSaleListed && directSalePriceCents == 0
                    || auctionListed && auctionStartingPriceCents == 0
                    || !List.of("NONE", "LOCAL_DIRECT", "MARKET_DIRECT", "AUCTION").contains(saleMode)) {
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
            List<AccessInfo> applicants = readAccessEntries(buffer);
            return new RegionInfo(
                    id,
                    type,
                    dimension,
                    parentCityId,
                    streetName,
                    houseNumber,
                    unitName,
                    parentRegionId,
                    entranceNumber,
                    roomNumber,
                    ownerId,
                    ownerName,
                    rentPriceCents,
                    rentalPeriodOverrideMillis,
                    effectiveRentalPeriodMillis,
                    taxBasisPoints,
                    saleTaxBasisPoints,
                    marketSaleCommissionBasisPoints,
                    marketRentCommissionBasisPoints,
                    cityTreasuryBalanceCents,
                    marketplaceRentListed,
                    marketplaceRentExpiresAt,
                    localSaleListed,
                    marketSaleListed,
                    auctionListed,
                    directSalePriceCents,
                    auctionStartingPriceCents,
                    auctionPriceCents,
                    marketSaleExpiresAt,
                    auctionExpiresAt,
                    saleMode,
                    salePriceCents,
                    saleExpiresAt,
                    auctionBidderId,
                    auctionBidderName,
                    auctionRemainingMillis,
                    tenantId,
                    tenantName,
                    nextPaymentAt,
                    graceDeadlineAt,
                    rollingBack,
                    tenantBuildAllowed,
                    keepRenovation,
                    directRentListed,
                    hasDescription,
                    photoCount,
                    zoneCount,
                    List.copyOf(flags),
                    members,
                    blacklist,
                    applicants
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

    /** One registrable kind and the address inherited from its parent; parentId is empty if there is none. */
    public record CreateOption(
            RegionKind kind,
            String parentId,
            String streetName,
            String houseNumber,
            String entranceNumber,
            String unitName
    ) {
    }
}
