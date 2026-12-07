package com.cityregions.realestate.region;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.Container;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class Region {
    private static final int MAX_TRADE_SIGNS = 32;

    public enum Type {
        CITY,
        PROPERTY,
        BUILDING,
        ENTRANCE
    }

    public enum SaleMode {
        NONE,
        LOCAL_DIRECT,
        MARKET_DIRECT,
        AUCTION
    }

    public enum Flag {
        BUILD,
        INTERACT,
        CONTAINERS,
        USE_BEDS,
        PVP,
        HARM_PASSIVE,
        /** Doors, trapdoors and fence gates. */
        DOORS,
        /** Buttons and levers. */
        SWITCHES,
        /** Entering the territory at all. */
        ENTER,
        /** Fire started by players. */
        FIRE,
        /** Explosions may damage blocks and entities. */
        EXPLOSIONS,
        /** Pistons, dispensers, droppers, observers and TNT. */
        MACHINES,
        /** Water and lava placed by players. */
        FLUIDS,
        /** Harvesting, planting and trampling crops. */
        FARMING,
        /** Feeding, breeding, milking, shearing and riding animals. */
        ANIMALS,
        /** Entering boats, minecarts and other vehicles. */
        VEHICLES,
        /** Natural spawning of hostile mobs. */
        SPAWN_MOBS,
        /** Picking up items lying on the ground. */
        ITEM_PICKUP,
        /** Editing signs, item frames and armor stands. */
        DECORATIONS
    }

    private final String id;
    private final Type type;
    private final String dimension;
    private final String parentCityId;
    private final String streetName;
    private final String houseNumber;
    private final String unitName;
    private String parentRegionId = "";
    private String entranceNumber = "";
    private String roomNumber = "";
    private UUID owner;
    private final List<Cuboid> zones = new ArrayList<>();
    private final Set<UUID> members = new HashSet<>();
    private final Set<UUID> blacklist = new HashSet<>();
    private final Map<Flag, Boolean> flags = new EnumMap<>(Flag.class);
    private final Set<UUID> rentalApplicants = new HashSet<>();
    private final Map<BlockPos, RentalBlockSnapshot> rentalSnapshots = new LinkedHashMap<>();
    private final Set<BlockPos> tradeSignPositions = new HashSet<>();
    private long rentPriceCents;
    private long rentalPeriodOverrideMillis;
    private long activeRentalPeriodMillis;
    private int taxBasisPoints = 500;
    private int saleTaxBasisPoints = 1_000;
    private int marketSaleCommissionBasisPoints = 500;
    private int marketRentCommissionBasisPoints = 300;
    private UUID tenant;
    private long nextPaymentAt;
    private long graceDeadlineAt;
    private long nextPaymentRetryAt;
    private boolean paymentWarningSent;
    private boolean rollingBack;
    private boolean snapshotLimitReached;
    private boolean tenantBuildAllowed;
    private boolean keepRenovation;
    /** Free text shown on request next to the listing; empty when the owner wrote none. */
    private String description = "";
    public static final int MAX_DESCRIPTION_LENGTH = 1000;
    /** How many listing photos are stored for this unit; the images themselves live on disk. */
    private int photoCount;
    private boolean marketplaceRentListed;
    private long marketplaceRentExpiresAt;
    private SaleMode saleMode = SaleMode.NONE;
    private boolean localSaleListed;
    private boolean marketSaleListed;
    private boolean auctionListed;
    private long directSalePriceCents;
    private long auctionStartingPriceCents;
    private long salePriceCents;
    private long saleListedAt;
    private long marketSaleExpiresAt;
    private long auctionExpiresAt;
    private long auctionStepMillis;
    private UUID auctionBidder;

    public Region(String id, Type type, String dimension, String parentCityId, UUID owner, Cuboid initialZone) {
        this(id, type, dimension, parentCityId, owner, initialZone, "", "", "");
    }

    public Region(
            String id,
            Type type,
            String dimension,
            String parentCityId,
            UUID owner,
            Cuboid initialZone,
            String streetName,
            String houseNumber,
            String unitName
    ) {
        this.id = id;
        this.type = type;
        this.dimension = dimension;
        this.parentCityId = parentCityId;
        this.streetName = streetName;
        this.houseNumber = houseNumber;
        this.unitName = unitName;
        this.owner = owner;
        zones.add(initialZone);
    }

    private Region(
            String id,
            Type type,
            String dimension,
            String parentCityId,
            UUID owner,
            String streetName,
            String houseNumber,
            String unitName
    ) {
        this.id = id;
        this.type = type;
        this.dimension = dimension;
        this.parentCityId = parentCityId;
        this.streetName = streetName;
        this.houseNumber = houseNumber;
        this.unitName = unitName;
        this.owner = owner;
    }

    public String id() {
        return id;
    }

    public Type type() {
        return type;
    }

    public String dimension() {
        return dimension;
    }

    public String parentCityId() {
        return parentCityId;
    }

    public String streetName() {
        return streetName;
    }

    public String houseNumber() {
        return houseNumber;
    }

    public String unitName() {
        return unitName;
    }

    /** Direct parent: city for a house, house for an entrance, entrance for premises, premises for a room. */
    public String parentRegionId() {
        if (!parentRegionId.isEmpty()) {
            return parentRegionId;
        }
        return parentCityId == null ? "" : parentCityId;
    }

    public String entranceNumber() {
        return entranceNumber;
    }

    public String roomNumber() {
        return roomNumber;
    }

    Region placeUnder(String parentRegionId, String entranceNumber, String roomNumber) {
        this.parentRegionId = parentRegionId;
        this.entranceNumber = entranceNumber;
        this.roomNumber = roomNumber;
        return this;
    }

    public UUID owner() {
        return owner;
    }

    public void setOwner(UUID owner) {
        this.owner = owner;
        members.remove(owner);
        blacklist.remove(owner);
    }

    public List<Cuboid> zones() {
        return List.copyOf(zones);
    }

    public boolean contains(BlockPos pos) {
        return zones.stream().anyMatch(zone -> zone.contains(pos));
    }

    public boolean addZone(Cuboid zone) {
        if (zones.contains(zone)) {
            return false;
        }
        zones.add(zone);
        return true;
    }

    boolean extendCityZonesToHeight(int minY, int maxY) {
        if (type != Type.CITY) {
            return false;
        }
        boolean changed = false;
        for (int i = 0; i < zones.size(); i++) {
            Cuboid zone = zones.get(i);
            if (zone.minY() != minY || zone.maxY() != maxY) {
                zones.set(i, new Cuboid(zone.minX(), minY, zone.minZ(), zone.maxX(), maxY, zone.maxZ()));
                changed = true;
            }
        }
        return changed;
    }

    public boolean isMember(UUID player) {
        return members.contains(player);
    }

    public Set<UUID> members() {
        return Set.copyOf(members);
    }

    public void addMember(UUID player) {
        members.add(player);
        blacklist.remove(player);
    }

    public void removeMember(UUID player) {
        members.remove(player);
    }

    public boolean isBlacklisted(UUID player) {
        return blacklist.contains(player);
    }

    public Set<UUID> blacklist() {
        return Set.copyOf(blacklist);
    }

    public void setBlacklisted(UUID player, boolean value) {
        if (value) {
            blacklist.add(player);
            members.remove(player);
        } else {
            blacklist.remove(player);
        }
    }

    public Boolean flag(Flag flag) {
        return flags.get(flag);
    }

    public void setFlag(Flag flag, boolean value) {
        flags.put(flag, value);
    }

    public void clearFlag(Flag flag) {
        flags.remove(flag);
    }

    public long rentPriceCents() {
        return rentPriceCents;
    }

    public long rentalPeriodOverrideMillis() {
        return rentalPeriodOverrideMillis;
    }

    public long activeRentalPeriodMillis() {
        return activeRentalPeriodMillis;
    }

    public boolean setRentalPeriodOverrideMillis(long periodMillis) {
        long day = 24L * 60 * 60 * 1_000;
        if (periodMillis != 0 && (periodMillis < day || periodMillis > 365 * day)) {
            return false;
        }
        rentalPeriodOverrideMillis = periodMillis;
        return true;
    }

    public boolean setRentPriceCents(long rentPriceCents) {
        if (type == Type.CITY || rentPriceCents < 0 || rentPriceCents > 1_000_000_000_000L) {
            return false;
        }
        this.rentPriceCents = rentPriceCents;
        if (rentPriceCents == 0) {
            marketplaceRentListed = false;
            marketplaceRentExpiresAt = 0;
        }
        return true;
    }

    public boolean marketplaceRentListed() {
        return marketplaceRentListed;
    }

    public long marketplaceRentExpiresAt() {
        return marketplaceRentExpiresAt;
    }

    public boolean setMarketplaceRentListed(boolean listed, long nowMillis) {
        if (type == Type.CITY || (listed && (rentPriceCents <= 0 || tenant != null || rollingBack
                || nowMillis <= 0))) {
            return false;
        }
        marketplaceRentListed = listed;
        marketplaceRentExpiresAt = listed ? nowMillis + 14L * 24 * 60 * 60 * 1_000 : 0;
        return true;
    }

    /** When true the tenant's changes stay after the lease ends instead of being rolled back. */
    public boolean keepRenovation() {
        return keepRenovation;
    }

    public int photoCount() {
        return photoCount;
    }

    public void setPhotoCount(int count) {
        photoCount = Math.max(0, Math.min(10, count));
    }

    public String description() {
        return description;
    }

    /** Stores the text; returns false (and keeps the old one) when it is longer than the limit. */
    public boolean setDescription(String text) {
        String cleaned = sanitizeDescription(text);
        if (cleaned == null) {
            return false;
        }
        description = cleaned;
        return true;
    }

    /** Trims, normalises line breaks and drops control characters; null when over the limit. */
    public static String sanitizeDescription(String text) {
        if (text == null) {
            return "";
        }
        StringBuilder builder = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\r') {
                continue;
            }
            if (c == '\n' || c >= ' ' && c != 127 && !Character.isISOControl(c)) {
                builder.append(c);
            }
        }
        String cleaned = builder.toString().strip();
        return cleaned.length() > MAX_DESCRIPTION_LENGTH ? null : cleaned;
    }

    public boolean setKeepRenovation(boolean keepRenovation) {
        if (type == Type.CITY) {
            return false;
        }
        this.keepRenovation = keepRenovation;
        return true;
    }

    public void discardRentalSnapshots() {
        rentalSnapshots.clear();
    }

    /** A rent offer made by a trade sign: price set, free, and at least one sign on the premises. */
    public boolean directRentAvailable() {
        return type != Type.CITY && rentPriceCents > 0 && tenant == null && !rollingBack
                && !tradeSignPositions.isEmpty();
    }

    public boolean tenantBuildAllowed() {
        return tenantBuildAllowed;
    }

    public boolean setTenantBuildAllowed(boolean tenantBuildAllowed) {
        if (type == Type.CITY) {
            return false;
        }
        this.tenantBuildAllowed = tenantBuildAllowed;
        return true;
    }

    public SaleMode saleMode() {
        if (auctionListed) {
            return SaleMode.AUCTION;
        }
        if (marketSaleListed) {
            return SaleMode.MARKET_DIRECT;
        }
        if (localSaleListed) {
            return SaleMode.LOCAL_DIRECT;
        }
        return SaleMode.NONE;
    }

    public long salePriceCents() {
        return auctionListed ? salePriceCents : directSalePriceCents;
    }

    public long directSalePriceCents() {
        return directSalePriceCents;
    }

    public long auctionStartingPriceCents() {
        return auctionStartingPriceCents;
    }

    public long auctionPriceCents() {
        return salePriceCents;
    }

    public boolean localSaleListed() {
        return localSaleListed;
    }

    public boolean marketSaleListed() {
        return marketSaleListed;
    }

    public boolean auctionListed() {
        return auctionListed;
    }

    public long saleListedAt() {
        return saleListedAt;
    }

    public long saleExpiresAt() {
        return auctionListed ? auctionExpiresAt : marketSaleExpiresAt;
    }

    public long marketSaleExpiresAt() {
        return marketSaleExpiresAt;
    }

    public long auctionExpiresAt() {
        return auctionExpiresAt;
    }

    public long auctionStepMillis() {
        return auctionStepMillis;
    }

    public UUID auctionBidder() {
        return auctionBidder;
    }

    public boolean beginSaleListing(SaleMode mode, long priceCents, long nowMillis, long auctionStepMillis) {
        return configureSaleListings(
                mode == SaleMode.LOCAL_DIRECT,
                mode == SaleMode.MARKET_DIRECT,
                mode == SaleMode.AUCTION,
                priceCents,
                nowMillis,
                auctionStepMillis
        );
    }

    /**
     * Adds sale channels. Direct and marketplace listings share one price and can be combined or added
     * one after another; an auction is exclusive: it can only start with no other listing and nothing
     * else can be added while it runs.
     */
    public boolean configureSaleListings(
            boolean local,
            boolean marketplace,
            boolean auction,
            long priceCents,
            long nowMillis,
            long auctionStepMillis
    ) {
        long maxAuctionStep = 14L * 24 * 60 * 60 * 1_000;
        if (type == Type.CITY || (!local && !marketplace && !auction) || priceCents <= 0
                || priceCents > 1_000_000_000_000L || tenant != null || rollingBack || nowMillis <= 0) {
            return false;
        }
        if (auction) {
            if (local || marketplace || saleMode() != SaleMode.NONE
                    || auctionStepMillis != 3L * 24 * 60 * 60 * 1_000
                    && auctionStepMillis != 7L * 24 * 60 * 60 * 1_000
                    && auctionStepMillis != maxAuctionStep) {
                return false;
            }
            auctionListed = true;
            auctionStartingPriceCents = priceCents;
            salePriceCents = priceCents;
            saleListedAt = nowMillis;
            this.auctionStepMillis = auctionStepMillis;
            auctionExpiresAt = nowMillis + auctionStepMillis;
            auctionBidder = null;
            saleMode = saleMode();
            return true;
        }
        if (auctionListed || auctionStepMillis != 0
                || local && localSaleListed || marketplace && marketSaleListed) {
            return false;
        }
        if (saleMode() == SaleMode.NONE) {
            saleListedAt = nowMillis;
        }
        if (directSalePriceCents <= 0) {
            directSalePriceCents = priceCents;
        }
        if (local) {
            localSaleListed = true;
        }
        if (marketplace) {
            marketSaleListed = true;
            marketSaleExpiresAt = nowMillis + 14L * 24 * 60 * 60 * 1_000;
        }
        saleMode = saleMode();
        return true;
    }

    public void disableLocalSale() {
        localSaleListed = false;
        if (!marketSaleListed && !auctionListed) {
            clearSaleListing();
        }
        saleMode = saleMode();
    }

    public void disableMarketSale() {
        expireMarketplaceSaleListing();
    }

    /** Squared distance from a point to the nearest part of this region (0 when inside). */
    public double distanceSqTo(double x, double y, double z) {
        double best = Double.MAX_VALUE;
        for (Cuboid zone : zones) {
            double dx = Math.max(Math.max(zone.minX() - x, 0), x - (zone.maxX() + 1));
            double dy = Math.max(Math.max(zone.minY() - y, 0), y - (zone.maxY() + 1));
            double dz = Math.max(Math.max(zone.minZ() - z, 0), z - (zone.maxZ() + 1));
            best = Math.min(best, dx * dx + dy * dy + dz * dz);
        }
        return best;
    }

    /**
     * A bid must beat the standing one (the first bid may equal the starting price). A bid in the last
     * five minutes extends the lot by thirty minutes.
     */
    public boolean placeAuctionBid(UUID bidder, long bidCents, long nowMillis) {
        if (!auctionListed || bidder.equals(owner) || bidder.equals(auctionBidder)
                || nowMillis >= auctionExpiresAt
                || (auctionBidder == null ? bidCents < salePriceCents : bidCents <= salePriceCents)) {
            return false;
        }
        salePriceCents = bidCents;
        auctionBidder = bidder;
        if (auctionExpiresAt - nowMillis <= 5L * 60 * 1_000) {
            auctionExpiresAt += 30L * 60 * 1_000;
        }
        return true;
    }

    public void expireMarketplaceSaleListing() {
        marketSaleListed = false;
        marketSaleExpiresAt = 0;
        if (!localSaleListed && !auctionListed) {
            clearSaleListing();
        }
        saleMode = saleMode();
    }

    public void expireAuctionListing() {
        auctionListed = false;
        auctionStartingPriceCents = 0;
        salePriceCents = 0;
        auctionExpiresAt = 0;
        auctionStepMillis = 0;
        auctionBidder = null;
        if (!localSaleListed && !marketSaleListed) {
            clearSaleListing();
        }
        saleMode = saleMode();
    }

    public void clearSaleListing() {
        saleMode = SaleMode.NONE;
        localSaleListed = false;
        marketSaleListed = false;
        auctionListed = false;
        directSalePriceCents = 0;
        auctionStartingPriceCents = 0;
        salePriceCents = 0;
        saleListedAt = 0;
        marketSaleExpiresAt = 0;
        auctionExpiresAt = 0;
        auctionStepMillis = 0;
        auctionBidder = null;
    }

    public void transferOwnershipFromSale(UUID newOwner) {
        setOwner(newOwner);
        members.clear();
        blacklist.clear();
        rentalApplicants.clear();
        // The previous owner's protection flags must not lock the new owner out of their own home.
        flags.clear();
        clearSaleListing();
        tenantBuildAllowed = false;
        keepRenovation = false;
        description = "";
        photoCount = 0;
        marketplaceRentListed = false;
        marketplaceRentExpiresAt = 0;
    }

    public int taxBasisPoints() {
        return taxBasisPoints;
    }

    public boolean setTaxBasisPoints(int taxBasisPoints) {
        if (type != Type.CITY || taxBasisPoints < 0 || taxBasisPoints > 10_000) {
            return false;
        }
        this.taxBasisPoints = taxBasisPoints;
        return true;
    }

    public int saleTaxBasisPoints() {
        return saleTaxBasisPoints;
    }

    public boolean setSaleTaxBasisPoints(int basisPoints) {
        if (type != Type.CITY || basisPoints < 0 || basisPoints > 10_000) {
            return false;
        }
        saleTaxBasisPoints = basisPoints;
        return true;
    }

    public int marketSaleCommissionBasisPoints() {
        return marketSaleCommissionBasisPoints;
    }

    public boolean setMarketSaleCommissionBasisPoints(int basisPoints) {
        if (type != Type.CITY || basisPoints < 0 || basisPoints > 10_000) {
            return false;
        }
        marketSaleCommissionBasisPoints = basisPoints;
        return true;
    }

    public int marketRentCommissionBasisPoints() {
        return marketRentCommissionBasisPoints;
    }

    public boolean setMarketRentCommissionBasisPoints(int basisPoints) {
        if (type != Type.CITY || basisPoints < 0 || basisPoints > 10_000) {
            return false;
        }
        marketRentCommissionBasisPoints = basisPoints;
        return true;
    }

    public UUID tenant() {
        return tenant;
    }

    public long nextPaymentAt() {
        return nextPaymentAt;
    }

    public long graceDeadlineAt() {
        return graceDeadlineAt;
    }

    public long nextPaymentRetryAt() {
        return nextPaymentRetryAt;
    }

    public boolean paymentWarningSent() {
        return paymentWarningSent;
    }

    public boolean rollingBack() {
        return rollingBack;
    }

    public boolean markSnapshotLimitReached() {
        if (snapshotLimitReached) {
            return false;
        }
        snapshotLimitReached = true;
        return true;
    }

    public Set<UUID> rentalApplicants() {
        return Set.copyOf(rentalApplicants);
    }

    public boolean applyForRental(UUID player) {
        if (type == Type.CITY || tenant != null || owner.equals(player)
                || rentalApplicants.size() >= 1_000) {
            return false;
        }
        return rentalApplicants.add(player);
    }

    public boolean removeRentalApplicant(UUID player) {
        return rentalApplicants.remove(player);
    }

    public boolean startRental(UUID player, long firstPaymentAt, long rentalPeriodMillis) {
        if (type == Type.CITY || tenant != null || owner.equals(player)
                || firstPaymentAt <= 0 || rentalPeriodMillis <= 0) {
            return false;
        }
        tenant = player;
        nextPaymentAt = firstPaymentAt;
        activeRentalPeriodMillis = rentalPeriodMillis;
        graceDeadlineAt = 0;
        nextPaymentRetryAt = 0;
        paymentWarningSent = false;
        snapshotLimitReached = false;
        rentalApplicants.clear();
        marketplaceRentListed = false;
        marketplaceRentExpiresAt = 0;
        return true;
    }

    public void markPaymentWarningSent() {
        paymentWarningSent = true;
    }

    public void markPaymentOverdue(long graceDeadlineAt, long nextRetryAt) {
        this.graceDeadlineAt = graceDeadlineAt;
        this.nextPaymentRetryAt = nextRetryAt;
    }

    public void markPaymentReceived(long nextPaymentAt) {
        this.nextPaymentAt = nextPaymentAt;
        graceDeadlineAt = 0;
        nextPaymentRetryAt = 0;
        paymentWarningSent = false;
    }

    public void beginRentalRollback() {
        tenant = null;
        nextPaymentAt = 0;
        activeRentalPeriodMillis = 0;
        graceDeadlineAt = 0;
        nextPaymentRetryAt = 0;
        paymentWarningSent = false;
        rentalApplicants.clear();
        rollingBack = true;
    }

    public int rentalSnapshotCount() {
        return rentalSnapshots.size();
    }

    public Set<BlockPos> tradeSignPositions() {
        return Set.copyOf(tradeSignPositions);
    }

    public void clearTradeSigns() {
        tradeSignPositions.clear();
    }

    public boolean addTradeSign(BlockPos pos) {
        return type != Type.CITY && (tradeSignPositions.contains(pos)
                || tradeSignPositions.size() < MAX_TRADE_SIGNS && tradeSignPositions.add(pos.immutable()));
    }

    public boolean removeTradeSign(BlockPos pos) {
        return tradeSignPositions.remove(pos);
    }

    public boolean hasRentalSnapshot(BlockPos pos) {
        return rentalSnapshots.containsKey(pos);
    }

    public List<RentalBlockSnapshot> rentalSnapshots() {
        return List.copyOf(rentalSnapshots.values());
    }

    public boolean recordRentalSnapshot(BlockPos pos, BlockState state, BlockEntity blockEntity, int limit) {
        if (rentalSnapshots.containsKey(pos)) {
            return true;
        }
        if (rentalSnapshots.size() >= limit) {
            return false;
        }
        CompoundTag blockEntityTag = null;
        if (blockEntity != null && !(blockEntity instanceof Container)) {
            blockEntityTag = blockEntity.saveWithFullMetadata();
            blockEntityTag.remove("Items");
            blockEntityTag.remove("items");
        }
        rentalSnapshots.put(pos.immutable(), new RentalBlockSnapshot(
                pos.immutable(),
                NbtUtils.writeBlockState(state),
                blockEntityTag
        ));
        return true;
    }

    public boolean removeRentalSnapshot(BlockPos pos) {
        return rentalSnapshots.remove(pos) != null;
    }

    public void finishRentalRollback() {
        rentalSnapshots.clear();
        rollingBack = false;
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putString("id", id);
        tag.putString("type", type.name());
        tag.putString("dimension", dimension);
        tag.putString("parentCityId", parentCityId == null ? "" : parentCityId);
        tag.putString("streetName", streetName);
        tag.putString("houseNumber", houseNumber);
        tag.putString("unitName", unitName);
        tag.putString("parentRegionId", parentRegionId);
        tag.putString("entranceNumber", entranceNumber);
        tag.putString("roomNumber", roomNumber);
        tag.putUUID("owner", owner);

        ListTag zoneTags = new ListTag();
        zones.forEach(zone -> zoneTags.add(zone.save()));
        tag.put("zones", zoneTags);

        ListTag memberTags = new ListTag();
        members.forEach(uuid -> memberTags.add(uuidTag(uuid)));
        tag.put("members", memberTags);

        ListTag blacklistTags = new ListTag();
        blacklist.forEach(uuid -> blacklistTags.add(uuidTag(uuid)));
        tag.put("blacklist", blacklistTags);

        CompoundTag flagTags = new CompoundTag();
        flags.forEach((flag, value) -> flagTags.putBoolean(flag.name(), value));
        tag.put("flags", flagTags);
        tag.putLong("rentPriceCents", rentPriceCents);
        tag.putLong("rentalPeriodOverrideMillis", rentalPeriodOverrideMillis);
        tag.putLong("activeRentalPeriodMillis", activeRentalPeriodMillis);
        tag.putBoolean("marketplaceRentListed", marketplaceRentListed);
        tag.putLong("marketplaceRentExpiresAt", marketplaceRentExpiresAt);
        tag.putInt("taxBasisPoints", taxBasisPoints);
        tag.putInt("saleTaxBasisPoints", saleTaxBasisPoints);
        tag.putInt("marketSaleCommissionBasisPoints", marketSaleCommissionBasisPoints);
        tag.putInt("marketRentCommissionBasisPoints", marketRentCommissionBasisPoints);
        if (tenant != null) {
            tag.putUUID("tenant", tenant);
        }
        tag.putLong("nextPaymentAt", nextPaymentAt);
        tag.putLong("graceDeadlineAt", graceDeadlineAt);
        tag.putLong("nextPaymentRetryAt", nextPaymentRetryAt);
        tag.putBoolean("paymentWarningSent", paymentWarningSent);
        tag.putBoolean("rollingBack", rollingBack);
        tag.putBoolean("snapshotLimitReached", snapshotLimitReached);
        tag.putBoolean("tenantBuildAllowed", tenantBuildAllowed);
        tag.putBoolean("keepRenovation", keepRenovation);
        tag.putString("description", description);
        tag.putInt("photoCount", photoCount);
        tag.putString("saleMode", saleMode().name());
        tag.putBoolean("localSaleListed", localSaleListed);
        tag.putBoolean("marketSaleListed", marketSaleListed);
        tag.putBoolean("auctionListed", auctionListed);
        tag.putLong("directSalePriceCents", directSalePriceCents);
        tag.putLong("auctionStartingPriceCents", auctionStartingPriceCents);
        tag.putLong("salePriceCents", salePriceCents);
        tag.putLong("saleListedAt", saleListedAt);
        tag.putLong("marketSaleExpiresAt", marketSaleExpiresAt);
        tag.putLong("auctionExpiresAt", auctionExpiresAt);
        tag.putLong("auctionStepMillis", auctionStepMillis);
        if (auctionBidder != null) {
            tag.putUUID("auctionBidder", auctionBidder);
        }

        ListTag applicantTags = new ListTag();
        rentalApplicants.forEach(uuid -> applicantTags.add(uuidTag(uuid)));
        tag.put("rentalApplicants", applicantTags);

        ListTag snapshotTags = new ListTag();
        rentalSnapshots.values().forEach(snapshot -> snapshotTags.add(snapshot.save()));
        tag.put("rentalSnapshots", snapshotTags);
        ListTag tradeSignTags = new ListTag();
        tradeSignPositions.forEach(pos -> tradeSignTags.add(NbtUtils.writeBlockPos(pos)));
        tag.put("tradeSigns", tradeSignTags);
        return tag;
    }

    public static Region load(CompoundTag tag) {
        String parent = tag.getString("parentCityId");
        Region region = new Region(
                tag.getString("id"),
                Type.valueOf(tag.getString("type")),
                tag.getString("dimension"),
                parent.isEmpty() ? null : parent,
                tag.getUUID("owner"),
                tag.getString("streetName"),
                tag.getString("houseNumber"),
                tag.getString("unitName")
        );

        region.placeUnder(
                tag.getString("parentRegionId"),
                tag.getString("entranceNumber"),
                tag.getString("roomNumber")
        );

        ListTag zoneTags = tag.getList("zones", Tag.TAG_COMPOUND);
        for (int i = 0; i < zoneTags.size(); i++) {
            region.zones.add(Cuboid.load(zoneTags.getCompound(i)));
        }

        readUuids(tag.getList("members", Tag.TAG_COMPOUND), region.members);
        readUuids(tag.getList("blacklist", Tag.TAG_COMPOUND), region.blacklist);

        CompoundTag flagTags = tag.getCompound("flags");
        for (Flag flag : Flag.values()) {
            if (flagTags.contains(flag.name())) {
                region.flags.put(flag, flagTags.getBoolean(flag.name()));
            }
        }
        region.rentPriceCents = Math.max(0, Math.min(1_000_000_000_000L, tag.getLong("rentPriceCents")));
        long dayMillis = 24L * 60 * 60 * 1_000;
        long rentalPeriodOverride = tag.getLong("rentalPeriodOverrideMillis");
        region.rentalPeriodOverrideMillis = rentalPeriodOverride == 0
                || rentalPeriodOverride >= dayMillis && rentalPeriodOverride <= 365 * dayMillis
                ? rentalPeriodOverride
                : 0;
        region.activeRentalPeriodMillis = tag.getLong("activeRentalPeriodMillis");
        if (region.activeRentalPeriodMillis < dayMillis || region.activeRentalPeriodMillis > 365 * dayMillis) {
            region.activeRentalPeriodMillis = 0;
        }
        region.marketplaceRentListed = tag.getBoolean("marketplaceRentListed")
                && region.rentPriceCents > 0;
        region.marketplaceRentExpiresAt = region.marketplaceRentListed
                ? Math.max(0, tag.getLong("marketplaceRentExpiresAt"))
                : 0;
        region.taxBasisPoints = tag.contains("taxBasisPoints")
                ? Math.max(0, Math.min(10_000, tag.getInt("taxBasisPoints")))
                : 500;
        region.saleTaxBasisPoints = tag.contains("saleTaxBasisPoints")
                ? Math.max(0, Math.min(10_000, tag.getInt("saleTaxBasisPoints")))
                : 1_000;
        region.marketSaleCommissionBasisPoints = tag.contains("marketSaleCommissionBasisPoints")
                ? Math.max(0, Math.min(10_000, tag.getInt("marketSaleCommissionBasisPoints")))
                : 500;
        region.marketRentCommissionBasisPoints = tag.contains("marketRentCommissionBasisPoints")
                ? Math.max(0, Math.min(10_000, tag.getInt("marketRentCommissionBasisPoints")))
                : 300;
        if (tag.hasUUID("tenant")) {
            region.tenant = tag.getUUID("tenant");
        }
        if (region.tenant == null) {
            region.activeRentalPeriodMillis = 0;
        } else if (region.activeRentalPeriodMillis == 0) {
            region.activeRentalPeriodMillis = 7L * dayMillis;
        }
        region.nextPaymentAt = Math.max(0, tag.getLong("nextPaymentAt"));
        region.graceDeadlineAt = Math.max(0, tag.getLong("graceDeadlineAt"));
        region.nextPaymentRetryAt = Math.max(0, tag.getLong("nextPaymentRetryAt"));
        region.paymentWarningSent = tag.getBoolean("paymentWarningSent");
        region.rollingBack = tag.getBoolean("rollingBack");
        region.snapshotLimitReached = tag.getBoolean("snapshotLimitReached");
        region.tenantBuildAllowed = tag.getBoolean("tenantBuildAllowed");
        region.keepRenovation = tag.getBoolean("keepRenovation");
        String savedDescription = sanitizeDescription(tag.getString("description"));
        region.description = savedDescription == null ? "" : savedDescription;
        region.photoCount = Math.max(0, Math.min(10, tag.getInt("photoCount")));
        try {
            region.saleMode = SaleMode.valueOf(tag.getString("saleMode"));
        } catch (IllegalArgumentException exception) {
            region.saleMode = SaleMode.NONE;
        }
        region.salePriceCents = Math.max(0, Math.min(1_000_000_000_000L, tag.getLong("salePriceCents")));
        region.saleListedAt = Math.max(0, tag.getLong("saleListedAt"));
        region.marketSaleExpiresAt = Math.max(0, tag.getLong("marketSaleExpiresAt"));
        region.auctionExpiresAt = Math.max(0, tag.contains("auctionExpiresAt")
                ? tag.getLong("auctionExpiresAt")
                : tag.getLong("saleExpiresAt"));
        region.auctionStepMillis = Math.max(0, tag.getLong("auctionStepMillis"));
        if (tag.contains("localSaleListed")) {
            region.localSaleListed = tag.getBoolean("localSaleListed");
            region.marketSaleListed = tag.getBoolean("marketSaleListed");
            region.auctionListed = tag.getBoolean("auctionListed");
            region.directSalePriceCents = Math.max(0, Math.min(
                    1_000_000_000_000L,
                    tag.getLong("directSalePriceCents")
            ));
            region.auctionStartingPriceCents = Math.max(0, Math.min(
                    1_000_000_000_000L,
                    tag.getLong("auctionStartingPriceCents")
            ));
        } else {
            region.localSaleListed = region.saleMode == SaleMode.LOCAL_DIRECT;
            region.marketSaleListed = region.saleMode == SaleMode.MARKET_DIRECT;
            region.auctionListed = region.saleMode == SaleMode.AUCTION;
            region.directSalePriceCents = region.localSaleListed || region.marketSaleListed
                    ? region.salePriceCents
                    : 0;
            region.auctionStartingPriceCents = region.auctionListed ? region.salePriceCents : 0;
            if (region.marketSaleListed) {
                region.marketSaleExpiresAt = region.auctionExpiresAt;
            }
            if (region.auctionListed) {
                region.auctionExpiresAt = Math.max(0, tag.getLong("saleExpiresAt"));
            }
        }
        if (tag.hasUUID("auctionBidder")) {
            region.auctionBidder = tag.getUUID("auctionBidder");
        }
        if (region.auctionListed && region.auctionStartingPriceCents <= 0
                || (region.localSaleListed || region.marketSaleListed) && region.directSalePriceCents <= 0) {
            region.clearSaleListing();
        } else if (region.saleMode() == SaleMode.NONE) {
            region.clearSaleListing();
        } else {
            region.saleMode = region.saleMode();
        }

        readUuids(tag.getList("rentalApplicants", Tag.TAG_COMPOUND), region.rentalApplicants);
        ListTag snapshotTags = tag.getList("rentalSnapshots", Tag.TAG_COMPOUND);
        for (int i = 0; i < snapshotTags.size(); i++) {
            RentalBlockSnapshot snapshot = RentalBlockSnapshot.load(snapshotTags.getCompound(i));
            region.rentalSnapshots.put(snapshot.pos(), snapshot);
        }
        ListTag tradeSignTags = tag.getList("tradeSigns", Tag.TAG_COMPOUND);
        for (int i = 0; i < Math.min(tradeSignTags.size(), MAX_TRADE_SIGNS); i++) {
            region.tradeSignPositions.add(NbtUtils.readBlockPos(tradeSignTags.getCompound(i)));
        }
        return region;
    }

    private static CompoundTag uuidTag(UUID uuid) {
        CompoundTag tag = new CompoundTag();
        tag.putUUID("value", uuid);
        return tag;
    }

    private static void readUuids(ListTag tags, Set<UUID> destination) {
        for (int i = 0; i < tags.size(); i++) {
            destination.add(tags.getCompound(i).getUUID("value"));
        }
    }
}
