package com.cityregions.realestate.region;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.Collection;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class RegionData extends SavedData {
    private static final String DATA_NAME = "cityregions_realestate";
    private static final System.Logger LOGGER = System.getLogger(RegionData.class.getName());
    public static final long DEFAULT_RENT_PERIOD_MILLIS = 7L * 24 * 60 * 60 * 1_000;
    public static final long DEFAULT_WARNING_MILLIS = 3L * 24 * 60 * 60 * 1_000;
    public static final long DEFAULT_GRACE_MILLIS = 3L * 24 * 60 * 60 * 1_000;
    public static final int MAX_RENTAL_SNAPSHOTS = 100_000;
    private static final int ROLLBACKS_PER_TICK = 128;
    private static final ThreadLocal<Boolean> RESTORING_BLOCKS = ThreadLocal.withInitial(() -> false);
    private static volatile boolean anyActiveRentals;

    private final Map<String, Region> regions = new LinkedHashMap<>();
    private final Map<UUID, BlockPos[]> selections = new HashMap<>();
    private final Map<UUID, Integer> playerLevels = new HashMap<>();
    private final Map<UUID, Long> fallbackBalances = new HashMap<>();
    private final Map<String, Long> cityTreasuries = new HashMap<>();
    private final Set<String> normalizedCityDimensions = new HashSet<>();
    private final List<Region> activeRentalRegions = new ArrayList<>();
    private long rentPeriodMillis = DEFAULT_RENT_PERIOD_MILLIS;
    private long warningMillis = DEFAULT_WARNING_MILLIS;
    private long graceMillis = DEFAULT_GRACE_MILLIS;

    public static RegionData get(ServerLevel level) {
        RegionData data = level.getServer().overworld().getDataStorage()
                .computeIfAbsent(RegionData::load, RegionData::new, DATA_NAME);
        anyActiveRentals = !data.activeRentalRegions.isEmpty();
        data.normalizeCityZones(
                level.dimension().location().toString(),
                level.getMinBuildHeight(),
                level.getMaxBuildHeight() - 1
        );
        return data;
    }

    public static Cuboid fullHeightCityZone(ServerLevel level, Cuboid selected) {
        return new Cuboid(
                selected.minX(),
                level.getMinBuildHeight(),
                selected.minZ(),
                selected.maxX(),
                level.getMaxBuildHeight() - 1,
                selected.maxZ()
        );
    }

    void normalizeCityZones(String dimension, int minY, int maxY) {
        if (!normalizedCityDimensions.add(dimension)) {
            return;
        }
        boolean changed = false;
        for (Region region : regions.values()) {
            if (region.dimension().equals(dimension)) {
                changed |= region.extendCityZonesToHeight(minY, maxY);
            }
        }
        if (changed) {
            setDirty();
        }
    }

    public Collection<Region> regions() {
        return regions.values();
    }

    public Region region(String id) {
        return regions.get(id);
    }

    public boolean hasPropertyAddress(String cityId, String streetName, String houseNumber, String unitName) {
        if (cityId == null || streetName.isBlank() || houseNumber.isBlank() || unitName.isBlank()) {
            return false;
        }
        return regions.values().stream()
                .filter(region -> region.type() == Region.Type.PROPERTY)
                .filter(region -> cityId.equals(region.parentCityId()))
                .anyMatch(region -> region.streetName().equalsIgnoreCase(streetName)
                        && region.houseNumber().equalsIgnoreCase(houseNumber)
                        && region.unitName().equalsIgnoreCase(unitName));
    }

    public boolean create(Region region) {
        if (regions.containsKey(region.id())) {
            return false;
        }
        if (region.type() == Region.Type.PROPERTY
                && hasPropertyAddress(
                        region.parentCityId(),
                        region.streetName(),
                        region.houseNumber(),
                        region.unitName()
                )) {
            return false;
        }
        regions.put(region.id(), region);
        setDirty();
        return true;
    }

    public long rentPeriodMillis() {
        return rentPeriodMillis;
    }

    public long warningMillis() {
        return warningMillis;
    }

    public long graceMillis() {
        return graceMillis;
    }

    public long rentalPeriodFor(Region property) {
        if (property.rentalPeriodOverrideMillis() > 0) {
            return property.rentalPeriodOverrideMillis();
        }
        if (property.type() == Region.Type.CITY) {
            return rentPeriodMillis;
        }
        Region city = regions.get(property.parentCityId());
        return city != null && city.type() == Region.Type.CITY && city.rentalPeriodOverrideMillis() > 0
                ? city.rentalPeriodOverrideMillis()
                : rentPeriodMillis;
    }

    public boolean setRentalTerms(long periodMillis, long warningMillis, long graceMillis) {
        long day = 24L * 60 * 60 * 1_000;
        if (periodMillis < day || periodMillis > 365 * day
                || warningMillis < 0 || warningMillis >= periodMillis
                || graceMillis < 0 || graceMillis > 30 * day) {
            return false;
        }
        this.rentPeriodMillis = periodMillis;
        this.warningMillis = warningMillis;
        this.graceMillis = graceMillis;
        setDirty();
        return true;
    }

    public long fallbackBalanceCents(UUID player) {
        return fallbackBalances.getOrDefault(player, 0L);
    }

    public boolean setFallbackBalanceCents(UUID player, long amountCents) {
        if (amountCents < 0 || amountCents > 9_000_000_000_000_000L) {
            return false;
        }
        fallbackBalances.put(player, amountCents);
        setDirty();
        return true;
    }

    public long cityTreasuryBalanceCents(String cityId) {
        return cityTreasuries.getOrDefault(cityId, 0L);
    }

    public boolean canCreditCityTreasury(String cityId, long amountCents) {
        if (amountCents < 0 || !isCity(cityId)) {
            return false;
        }
        try {
            return Math.addExact(cityTreasuryBalanceCents(cityId), amountCents)
                    <= 9_000_000_000_000_000L;
        } catch (ArithmeticException exception) {
            return false;
        }
    }

    public boolean creditCityTreasury(String cityId, long amountCents) {
        if (!canCreditCityTreasury(cityId, amountCents)) {
            return false;
        }
        cityTreasuries.put(cityId, cityTreasuryBalanceCents(cityId) + amountCents);
        setDirty();
        return true;
    }

    public boolean canWithdrawCityTreasury(String cityId, UUID owner, long amountCents) {
        Region city = regions.get(cityId);
        return city != null && city.type() == Region.Type.CITY && city.owner().equals(owner)
                && amountCents > 0 && cityTreasuryBalanceCents(cityId) >= amountCents;
    }

    public boolean withdrawCityTreasury(String cityId, UUID owner, long amountCents) {
        if (!canWithdrawCityTreasury(cityId, owner, amountCents)) {
            return false;
        }
        cityTreasuries.put(cityId, cityTreasuryBalanceCents(cityId) - amountCents);
        setDirty();
        return true;
    }

    private boolean isCity(String cityId) {
        Region city = regions.get(cityId);
        return city != null && city.type() == Region.Type.CITY;
    }

    public boolean applyForRental(String propertyId, UUID player) {
        Region property = regions.get(propertyId);
        if (property == null || property.type() != Region.Type.PROPERTY
                || property.rentPriceCents() <= 0 || property.rollingBack()
                || !property.marketplaceRentListed()
                || System.currentTimeMillis() >= property.marketplaceRentExpiresAt()
                || property.tenant() != null || property.owner().equals(player)) {
            return false;
        }
        if (!property.applyForRental(player)) {
            return false;
        }
        setDirty();
        return true;
    }

    public boolean approveRental(String propertyId, UUID owner, UUID applicant, long nowMillis) {
        Region property = regions.get(propertyId);
        if (property == null || property.type() != Region.Type.PROPERTY
                || !property.owner().equals(owner)
                || !property.rentalApplicants().contains(applicant)
                || property.tenant() != null || property.rollingBack()) {
            return false;
        }
        long periodMillis = rentalPeriodFor(property);
        if (!property.startRental(applicant, nowMillis + periodMillis, periodMillis)) {
            return false;
        }
        activeRentalRegions.add(property);
        anyActiveRentals = true;
        setDirty();
        return true;
    }

    public boolean rejectRental(String propertyId, UUID owner, UUID applicant) {
        Region property = regions.get(propertyId);
        if (property == null || !property.owner().equals(owner)
                || !property.removeRentalApplicant(applicant)) {
            return false;
        }
        setDirty();
        return true;
    }

    public boolean beginRentalRollback(String propertyId, UUID actor) {
        Region property = regions.get(propertyId);
        if (property == null || property.type() != Region.Type.PROPERTY || property.tenant() == null
                || !(property.owner().equals(actor) || property.tenant().equals(actor))) {
            return false;
        }
        property.beginRentalRollback();
        activeRentalRegions.remove(property);
        anyActiveRentals = !activeRentalRegions.isEmpty();
        if (property.rentalSnapshotCount() == 0) {
            property.finishRentalRollback();
        }
        setDirty();
        return true;
    }

    public Region rentedPropertyAt(BlockPos pos, String dimension) {
        for (Region property : activeRentalRegions) {
            if (property.dimension().equals(dimension) && property.contains(pos)) {
                return property;
            }
        }
        return null;
    }

    public boolean hasRental(UUID tenant) {
        return activeRentalRegions.stream().anyMatch(property -> tenant.equals(property.tenant()));
    }

    public Region tenantPropertyAt(UUID tenant, BlockPos pos, String dimension) {
        for (Region property : activeRentalRegions) {
            if (tenant.equals(property.tenant())
                    && property.dimension().equals(dimension)
                    && property.contains(pos)) {
                return property;
            }
        }
        return null;
    }

    public boolean recordRentalBlockChange(
            ServerLevel level,
            BlockPos pos,
            BlockState originalState,
            BlockEntity originalBlockEntity
    ) {
        if (RESTORING_BLOCKS.get() || activeRentalRegions.isEmpty()) {
            return true;
        }
        Region property = rentedPropertyAt(pos, level.dimension().location().toString());
        if (property == null) {
            return true;
        }
        if (property.hasRentalSnapshot(pos)) {
            return true;
        }
        if (!property.recordRentalSnapshot(
                pos,
                originalState,
                originalBlockEntity,
                MAX_RENTAL_SNAPSHOTS
        )) {
            if (property.markSnapshotLimitReached()) {
                setDirty();
                LOGGER.log(
                        System.Logger.Level.WARNING,
                        "Rental snapshot limit reached for property " + property.id()
                );
                notifySnapshotLimit(level, property.tenant());
                notifySnapshotLimit(level, property.owner());
            }
            return false;
        }
        setDirty();
        return true;
    }

    public void processRentalRollbacks(ServerLevel level) {
        String dimension = level.dimension().location().toString();
        int restored = 0;
        for (Region property : regions.values()) {
            if (!property.rollingBack() || !property.dimension().equals(dimension)) {
                continue;
            }
            for (RentalBlockSnapshot snapshot : property.rentalSnapshots()) {
                if (restored >= ROLLBACKS_PER_TICK) {
                    return;
                }
                level.getChunkAt(snapshot.pos());
                RESTORING_BLOCKS.set(true);
                try {
                    snapshot.restore(level);
                } finally {
                    RESTORING_BLOCKS.set(false);
                }
                property.removeRentalSnapshot(snapshot.pos());
                restored++;
            }
            if (property.rentalSnapshotCount() == 0) {
                property.finishRentalRollback();
            }
        }
        if (restored > 0) {
            setDirty();
        }
    }

    public int delete(String id) {
        if (!canDelete(id)) {
            return 0;
        }
        Region region = regions.remove(id);
        int deletedCount = 1;
        if (region.type() == Region.Type.CITY) {
            cityTreasuries.remove(id);
            int before = regions.size();
            regions.values().removeIf(candidate -> candidate.type() == Region.Type.PROPERTY
                    && id.equals(candidate.parentCityId()));
            deletedCount += before - regions.size();
        }
        setDirty();
        return deletedCount;
    }

    public boolean canDelete(String id) {
        Region region = regions.get(id);
        if (region == null || region.tenant() != null || region.rollingBack()
                || region.saleMode() != Region.SaleMode.NONE
                || region.rentalSnapshotCount() > 0) {
            return false;
        }
        return region.type() != Region.Type.CITY || regions.values().stream()
                .filter(candidate -> candidate.type() == Region.Type.PROPERTY)
                .filter(candidate -> id.equals(candidate.parentCityId()))
                .noneMatch(candidate -> candidate.tenant() != null
                        || candidate.rollingBack()
                        || candidate.saleMode() != Region.SaleMode.NONE
                        || candidate.rentalSnapshotCount() > 0);
    }

    public boolean merge(String id, Cuboid zone) {
        Region region = regions.get(id);
        if (region == null || !region.addZone(zone)) {
            return false;
        }
        setDirty();
        return true;
    }

    public Region findAt(BlockPos pos, String dimension, Region.Type type) {
        return regions.values().stream()
                .filter(region -> region.type() == type)
                .filter(region -> region.dimension().equals(dimension) && region.contains(pos))
                .findFirst()
                .orElse(null);
    }

    public boolean setSelectionPoint(UUID player, BlockPos pos) {
        BlockPos[] points = selections.computeIfAbsent(player, ignored -> new BlockPos[2]);
        int index = points[0] == null || points[1] != null ? 0 : 1;
        points[index] = pos.immutable();
        if (index == 0) {
            points[1] = null;
        }
        setDirty();
        return index == 0;
    }

    public Cuboid selection(UUID player) {
        BlockPos[] points = selections.get(player);
        if (points == null || points[0] == null || points[1] == null) {
            return null;
        }
        return Cuboid.between(points[0], points[1]);
    }

    public void clearSelection(UUID player) {
        if (selections.remove(player) != null) {
            setDirty();
        }
    }

    public int playerLevel(UUID player) {
        return playerLevels.getOrDefault(player, 2);
    }

    public boolean hasPlayerLevel(UUID player) {
        return playerLevels.containsKey(player);
    }

    public boolean setPlayerLevel(UUID player, int level) {
        if (level < 1 || level > 4) {
            return false;
        }
        playerLevels.put(player, level);
        setDirty();
        return true;
    }

    @Override
    public CompoundTag save(CompoundTag tag) {
        ListTag regionTags = new ListTag();
        regions.values().forEach(region -> regionTags.add(region.save()));
        tag.put("regions", regionTags);

        ListTag levelTags = new ListTag();
        playerLevels.forEach((uuid, level) -> {
            CompoundTag entry = new CompoundTag();
            entry.putUUID("player", uuid);
            entry.putInt("level", level);
            levelTags.add(entry);
        });
        tag.put("playerLevels", levelTags);

        ListTag selectionTags = new ListTag();
        selections.forEach((uuid, points) -> {
            if (points[0] == null) {
                return;
            }
            CompoundTag entry = new CompoundTag();
            entry.putUUID("player", uuid);
            entry.put("pos1", NbtUtils.writeBlockPos(points[0]));
            if (points[1] != null) {
                entry.put("pos2", NbtUtils.writeBlockPos(points[1]));
            }
            selectionTags.add(entry);
        });
        tag.put("selections", selectionTags);

        ListTag balanceTags = new ListTag();
        fallbackBalances.forEach((uuid, balance) -> {
            CompoundTag entry = new CompoundTag();
            entry.putUUID("player", uuid);
            entry.putLong("balanceCents", balance);
            balanceTags.add(entry);
        });
        tag.put("fallbackBalances", balanceTags);
        ListTag treasuryTags = new ListTag();
        cityTreasuries.forEach((cityId, balance) -> {
            CompoundTag entry = new CompoundTag();
            entry.putString("cityId", cityId);
            entry.putLong("balanceCents", balance);
            treasuryTags.add(entry);
        });
        tag.put("cityTreasuries", treasuryTags);
        tag.putLong("rentPeriodMillis", rentPeriodMillis);
        tag.putLong("warningMillis", warningMillis);
        tag.putLong("graceMillis", graceMillis);
        return tag;
    }

    public static RegionData load(CompoundTag tag) {
        RegionData data = new RegionData();

        ListTag regionTags = tag.getList("regions", Tag.TAG_COMPOUND);
        for (int i = 0; i < regionTags.size(); i++) {
            Region region = Region.load(regionTags.getCompound(i));
            data.regions.put(region.id(), region);
        }

        ListTag levelTags = tag.getList("playerLevels", Tag.TAG_COMPOUND);
        for (int i = 0; i < levelTags.size(); i++) {
            CompoundTag entry = levelTags.getCompound(i);
            data.playerLevels.put(entry.getUUID("player"), entry.getInt("level"));
        }

        ListTag selectionTags = tag.getList("selections", Tag.TAG_COMPOUND);
        for (int i = 0; i < selectionTags.size(); i++) {
            CompoundTag entry = selectionTags.getCompound(i);
            BlockPos[] points = new BlockPos[2];
            points[0] = NbtUtils.readBlockPos(entry.getCompound("pos1"));
            if (entry.contains("pos2")) {
                points[1] = NbtUtils.readBlockPos(entry.getCompound("pos2"));
            }
            data.selections.put(entry.getUUID("player"), points);
        }
        ListTag balanceTags = tag.getList("fallbackBalances", Tag.TAG_COMPOUND);
        for (int i = 0; i < balanceTags.size(); i++) {
            CompoundTag entry = balanceTags.getCompound(i);
            long balance = entry.getLong("balanceCents");
            if (balance >= 0) {
                data.fallbackBalances.put(entry.getUUID("player"), balance);
            }
        }
        ListTag treasuryTags = tag.getList("cityTreasuries", Tag.TAG_COMPOUND);
        for (int i = 0; i < treasuryTags.size(); i++) {
            CompoundTag entry = treasuryTags.getCompound(i);
            String cityId = entry.getString("cityId");
            long balance = entry.getLong("balanceCents");
            if (balance >= 0 && balance <= 9_000_000_000_000_000L && data.isCity(cityId)) {
                data.cityTreasuries.put(cityId, balance);
            }
        }
        data.rentPeriodMillis = tag.contains("rentPeriodMillis")
                ? tag.getLong("rentPeriodMillis") : DEFAULT_RENT_PERIOD_MILLIS;
        data.warningMillis = tag.contains("warningMillis")
                ? tag.getLong("warningMillis") : DEFAULT_WARNING_MILLIS;
        data.graceMillis = tag.contains("graceMillis")
                ? tag.getLong("graceMillis") : DEFAULT_GRACE_MILLIS;
        if (data.rentPeriodMillis < 24L * 60 * 60 * 1_000
                || data.rentPeriodMillis > 365L * 24 * 60 * 60 * 1_000
                || data.warningMillis < 0 || data.warningMillis >= data.rentPeriodMillis
                || data.graceMillis < 0 || data.graceMillis > 30L * 24 * 60 * 60 * 1_000) {
            data.rentPeriodMillis = DEFAULT_RENT_PERIOD_MILLIS;
            data.warningMillis = DEFAULT_WARNING_MILLIS;
            data.graceMillis = DEFAULT_GRACE_MILLIS;
        }
        data.activeRentalRegions.addAll(data.regions.values().stream()
                .filter(region -> region.type() == Region.Type.PROPERTY)
                .filter(region -> region.tenant() != null && !region.rollingBack())
                .toList());
        return data;
    }

    public static boolean isRestoringBlocks() {
        return RESTORING_BLOCKS.get();
    }

    public static boolean hasActiveRentals() {
        return anyActiveRentals;
    }

    private static void notifySnapshotLimit(ServerLevel level, UUID recipient) {
        if (recipient == null) {
            return;
        }
        ServerPlayer player = level.getServer().getPlayerList().getPlayer(recipient);
        if (player != null) {
            player.sendSystemMessage(net.minecraft.network.chat.Component.translatable(
                    "economy.cityregions_realestate.snapshot_limit"
            ));
        }
    }

    public static void clearActiveRentalFlag() {
        anyActiveRentals = false;
    }
}
