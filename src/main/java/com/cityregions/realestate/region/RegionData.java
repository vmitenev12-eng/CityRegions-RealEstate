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

    public static final int MAX_ROOMS_PER_PREMISES = 64;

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

    public enum RegisterStatus {
        OK,
        NOT_ALLOWED,
        NO_PARENT,
        OVERLAP,
        DUPLICATE_ADDRESS,
        DUPLICATE_ID,
        INVALID_INPUT,
        PARENT_BUSY,
        ROOM_LIMIT
    }

    public record Registration(RegisterStatus status, Region region) {
        private static Registration failed(RegisterStatus status) {
            return new Registration(status, null);
        }
    }

    public Region parentOf(Region region) {
        return region.type() == Region.Type.CITY ? null : regions.get(region.parentRegionId());
    }

    public boolean isRoom(Region region) {
        if (region.type() != Region.Type.PROPERTY) {
            return false;
        }
        Region parent = parentOf(region);
        return parent != null && parent.type() == Region.Type.PROPERTY;
    }

    public RegionKind kindOf(Region region) {
        return switch (region.type()) {
            case CITY -> RegionKind.CITY;
            case BUILDING -> RegionKind.HOUSE;
            case ENTRANCE -> RegionKind.ENTRANCE;
            case PROPERTY -> isRoom(region) ? RegionKind.ROOM : RegionKind.PREMISES;
        };
    }

    public List<Region> childrenOf(String id) {
        return regions.values().stream()
                .filter(region -> region.type() != Region.Type.CITY && id.equals(region.parentRegionId()))
                .toList();
    }

    /** How far an entrance may stick out of its house, so that navigation can find the door. */
    public static final int ENTRANCE_PROTRUSION = 3;

    /** The area in which a child of this kind may lie: entrances may protrude slightly from the house. */
    private static List<Cuboid> coverageFor(RegionKind kind, Region parent) {
        if (kind != RegionKind.ENTRANCE) {
            return parent.zones();
        }
        return parent.zones().stream().map(zone -> zone.inflatedHorizontally(ENTRANCE_PROTRUSION)).toList();
    }

    /** The region that a new region of this kind would be placed into, or null. */
    public Region parentFor(RegionKind kind, String dimension, Cuboid selection) {
        RegionKind parentKind = switch (kind) {
            case CITY -> null;
            case HOUSE -> RegionKind.CITY;
            case ENTRANCE -> RegionKind.HOUSE;
            case PREMISES -> RegionKind.ENTRANCE;
            case ROOM -> RegionKind.PREMISES;
        };
        if (parentKind == null) {
            return null;
        }
        return regions.values().stream()
                .filter(region -> region.dimension().equals(dimension) && kindOf(region) == parentKind)
                .filter(region -> selection.isCoveredBy(coverageFor(kind, region)))
                .findFirst()
                .orElse(null);
    }

    private boolean overlapsSameKind(RegionKind kind, String dimension, Cuboid zone, String ignoredId) {
        return regions.values().stream()
                .filter(region -> !region.id().equals(ignoredId))
                .filter(region -> region.dimension().equals(dimension) && kindOf(region) == kind)
                .anyMatch(region -> region.zones().stream().anyMatch(zone::intersects));
    }

    /** Whether the zone may be added to an existing house, entrance, premises or room. */
    public boolean canExtend(Region region, Cuboid zone) {
        if (region.type() == Region.Type.CITY) {
            return true;
        }
        Region parent = parentOf(region);
        return parent != null && zone.isCoveredBy(coverageFor(kindOf(region), parent))
                && !overlapsSameKind(kindOf(region), region.dimension(), zone, region.id());
    }

    private static boolean validPart(String value, int maxLength) {
        return !value.isBlank() && value.length() <= maxLength
                && value.chars().noneMatch(Character::isISOControl);
    }

    private String nextId(String cityId, String prefix) {
        for (int number = 1; ; number++) {
            String id = cityId + "-" + prefix + number;
            if (!regions.containsKey(id)) {
                return id;
            }
        }
    }

    /**
     * Registers a region from a selection. The parent and every inherited part of the address are taken
     * from the region that covers the selection. Operators may register anything; other players only a
     * room inside premises they own.
     *
     * @param cityId   manual identifier, used only for cities
     * @param street   used only for houses
     * @param number   house, entrance, premises or room number
     * @param cityZone full-height zone, used only for cities
     */
    public Registration register(
            RegionKind kind,
            String cityId,
            String dimension,
            Cuboid selection,
            Cuboid cityZone,
            String street,
            String number,
            UUID actor,
            boolean operator
    ) {
        if (!operator && (kind == RegionKind.CITY || kind == RegionKind.HOUSE)) {
            return Registration.failed(RegisterStatus.NOT_ALLOWED);
        }
        if (kind == RegionKind.CITY) {
            if (cityId.isBlank() || cityId.length() > 64 || cityId.chars().anyMatch(Character::isWhitespace)) {
                return Registration.failed(RegisterStatus.INVALID_INPUT);
            }
            Region city = new Region(cityId, Region.Type.CITY, dimension, null, actor, cityZone);
            return create(city)
                    ? new Registration(RegisterStatus.OK, city)
                    : Registration.failed(RegisterStatus.DUPLICATE_ID);
        }
        Region parent = parentFor(kind, dimension, selection);
        if (parent == null) {
            return Registration.failed(RegisterStatus.NO_PARENT);
        }
        if (parent.type() != Region.Type.CITY) {
            // Owners divide their own house into entrances, an entrance into premises, premises into rooms.
            if (!operator && !parent.owner().equals(actor)) {
                return Registration.failed(RegisterStatus.NOT_ALLOWED);
            }
            for (Region up = parent; up != null && up.type() != Region.Type.CITY; up = parentOf(up)) {
                if (hasLease(up) || up.saleMode() != Region.SaleMode.NONE) {
                    return Registration.failed(RegisterStatus.PARENT_BUSY);
                }
            }
            if (childrenOf(parent.id()).size() >= MAX_ROOMS_PER_PREMISES) {
                return Registration.failed(RegisterStatus.ROOM_LIMIT);
            }
        }
        String value = number.trim();
        String streetValue = street.trim();
        if (!validPart(value, kind == RegionKind.HOUSE ? 24 : 32)
                || kind == RegionKind.HOUSE && !validPart(streetValue, 64)) {
            return Registration.failed(RegisterStatus.INVALID_INPUT);
        }
        if (overlapsSameKind(kind, dimension, selection, "")) {
            return Registration.failed(RegisterStatus.OVERLAP);
        }

        String parentCity = parent.type() == Region.Type.CITY ? parent.id() : parent.parentCityId();
        String streetName = kind == RegionKind.HOUSE ? streetValue : parent.streetName();
        String houseNumber = kind == RegionKind.HOUSE ? value : parent.houseNumber();
        String entranceNumber = kind == RegionKind.ENTRANCE ? value : parent.entranceNumber();
        String unitName = kind == RegionKind.PREMISES ? value : parent.unitName();
        String roomNumber = kind == RegionKind.ROOM ? value : "";
        boolean duplicate = regions.values().stream()
                .filter(region -> parentCity.equals(region.parentCityId()) && kindOf(region) == kind)
                .anyMatch(region -> region.streetName().equalsIgnoreCase(streetName)
                        && region.houseNumber().equalsIgnoreCase(houseNumber)
                        && region.entranceNumber().equalsIgnoreCase(entranceNumber)
                        && region.unitName().equalsIgnoreCase(unitName)
                        && region.roomNumber().equalsIgnoreCase(roomNumber));
        if (duplicate) {
            return Registration.failed(RegisterStatus.DUPLICATE_ADDRESS);
        }

        Region.Type type = switch (kind) {
            case HOUSE -> Region.Type.BUILDING;
            case ENTRANCE -> Region.Type.ENTRANCE;
            default -> Region.Type.PROPERTY;
        };
        String prefix = switch (kind) {
            case HOUSE -> "h";
            case ENTRANCE -> "e";
            case ROOM -> "r";
            default -> "p";
        };
        Region created = new Region(
                nextId(parentCity, prefix),
                type,
                dimension,
                parentCity,
                kind == RegionKind.ROOM ? parent.owner() : actor,
                selection,
                streetName,
                houseNumber,
                unitName
        ).placeUnder(parent.id(), entranceNumber, roomNumber);
        regions.put(created.id(), created);
        setDirty();
        return new Registration(RegisterStatus.OK, created);
    }

    /** A room is a separate unit only once it is rented out or belongs to someone else. */
    private boolean isSeparateRoom(Region room, Region premises) {
        return room.tenant() != null || room.rollingBack() || room.rentalSnapshotCount() > 0
                || !room.owner().equals(premises.owner());
    }

    /** The innermost house, entrance, premises or room at the position, whoever holds it. */
    public Region unitAt(BlockPos pos, String dimension) {
        Region property = findAt(pos, dimension, Region.Type.PROPERTY);
        if (property != null) {
            return property;
        }
        Region entrance = findAt(pos, dimension, Region.Type.ENTRANCE);
        return entrance != null ? entrance : findAt(pos, dimension, Region.Type.BUILDING);
    }

    /**
     * The unit whose rights apply at the position: an occupied room, otherwise its premises; a house or
     * entrance when nothing smaller is there. Units that belong to a leased house or entrance and have
     * been neither sold nor rented on share its lease.
     */
    public Region effectivePropertyAt(BlockPos pos, String dimension) {
        Region unit = unitAt(pos, dimension);
        if (unit == null) {
            return null;
        }
        if (isRoom(unit)) {
            Region premises = parentOf(unit);
            unit = isSeparateRoom(unit, premises) || !premises.contains(pos) ? unit : premises;
        }
        while (true) {
            Region parent = parentOf(unit);
            if (parent == null || parent.type() == Region.Type.CITY
                    || parent.tenant() == null || parent.rollingBack()
                    || !unit.owner().equals(parent.owner())
                    || hasLease(unit) || unit.saleMode() != Region.SaleMode.NONE) {
                return unit;
            }
            unit = parent;
        }
    }

    private static boolean hasLease(Region region) {
        return region.tenant() != null || region.rollingBack() || region.rentalSnapshotCount() > 0;
    }

    /**
     * A unit cannot be rented or sold while the same owner's units around or inside it are rented or
     * on sale. Units that belong to someone else restrict nothing.
     */
    public boolean isFreeForDeal(Region unit) {
        if (unit.type() == Region.Type.CITY) {
            return false;
        }
        for (Region parent = parentOf(unit); parent != null && parent.type() != Region.Type.CITY;
             parent = parentOf(parent)) {
            if (parent.owner().equals(unit.owner())
                    && (hasLease(parent) || parent.saleMode() != Region.SaleMode.NONE)) {
                return false;
            }
        }
        return ownDescendants(unit).stream()
                .noneMatch(child -> hasLease(child) || child.saleMode() != Region.SaleMode.NONE);
    }

    /** Units below the root that its owner still holds, reached without passing through someone else's. */
    private List<Region> ownDescendants(Region root) {
        List<Region> result = new ArrayList<>();
        List<Region> queue = new ArrayList<>(List.of(root));
        for (int i = 0; i < queue.size(); i++) {
            for (Region child : childrenOf(queue.get(i).id())) {
                if (child.owner().equals(root.owner())) {
                    result.add(child);
                    queue.add(child);
                }
            }
        }
        return result;
    }

    /** Moves everything the previous owner still held below the unit to the new owner. */
    public void transferRooms(Region unit, UUID previousOwner, UUID newOwner) {
        List<Region> queue = new ArrayList<>(List.of(unit));
        for (int i = 0; i < queue.size(); i++) {
            for (Region child : childrenOf(queue.get(i).id())) {
                if (child.owner().equals(previousOwner)) {
                    child.transferOwnershipFromSale(newOwner);
                    queue.add(child);
                }
            }
        }
        setDirty();
    }

    public boolean changeOwner(Region unit, UUID newOwner) {
        if (unit.type() == Region.Type.CITY || unit.tenant() != null || unit.rollingBack()
                || unit.saleMode() != Region.SaleMode.NONE || !isFreeForDeal(unit)) {
            return false;
        }
        UUID previous = unit.owner();
        unit.setOwner(newOwner);
        if (!previous.equals(newOwner)) {
            transferRooms(unit, previous, newOwner);
        }
        setDirty();
        return true;
    }

    /** Owners may remove what they cut out of their own units; cities and houses are removed by operators. */
    public boolean isOwnRoom(Region region, UUID player) {
        if (region == null || region.type() == Region.Type.CITY || !region.owner().equals(player)) {
            return false;
        }
        Region parent = parentOf(region);
        return parent != null && parent.type() != Region.Type.CITY && parent.owner().equals(player);
    }

    private List<Region> subtree(Region root) {
        List<Region> result = new ArrayList<>();
        result.add(root);
        for (int i = 0; i < result.size(); i++) {
            Region current = result.get(i);
            if (current.type() == Region.Type.CITY) {
                regions.values().stream()
                        .filter(region -> region.type() != Region.Type.CITY
                                && current.id().equals(region.parentCityId()))
                        .forEach(result::add);
                break;
            }
            result.addAll(childrenOf(current.id()));
        }
        return result;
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

    /** Withdrawal whose permission was already checked by the caller (city owner or manager). */
    public boolean withdrawCityTreasuryAsOwner(String cityId, long amountCents) {
        Region city = regions.get(cityId);
        if (city == null) {
            return false;
        }
        return withdrawCityTreasury(cityId, city.owner(), amountCents);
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
        if (property == null || property.type() == Region.Type.CITY
                || property.rentPriceCents() <= 0 || property.rollingBack()
                || !(property.directRentAvailable()
                || property.marketplaceRentListed()
                && System.currentTimeMillis() < property.marketplaceRentExpiresAt())
                || property.tenant() != null || property.owner().equals(player)
                || !isFreeForDeal(property)) {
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
        if (property == null || property.type() == Region.Type.CITY
                || !property.owner().equals(owner)
                || !property.rentalApplicants().contains(applicant)
                || property.tenant() != null || property.rollingBack()
                || !isFreeForDeal(property)) {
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
        if (property == null || property.type() == Region.Type.CITY || property.tenant() == null
                || !(property.owner().equals(actor) || property.tenant().equals(actor))) {
            return false;
        }
        property.beginRentalRollback();
        if (property.keepRenovation()) {
            property.discardRentalSnapshots();
        }
        activeRentalRegions.remove(property);
        anyActiveRentals = !activeRentalRegions.isEmpty();
        if (property.rentalSnapshotCount() == 0) {
            property.finishRentalRollback();
        }
        setDirty();
        return true;
    }

    public Region rentedPropertyAt(BlockPos pos, String dimension) {
        boolean insideLease = false;
        for (Region property : activeRentalRegions) {
            if (property.dimension().equals(dimension) && property.contains(pos)) {
                insideLease = true;
                break;
            }
        }
        if (!insideLease) {
            return null;
        }
        Region effective = effectivePropertyAt(pos, dimension);
        return effective != null && effective.tenant() != null && !effective.rollingBack() ? effective : null;
    }

    public boolean hasRental(UUID tenant) {
        return activeRentalRegions.stream().anyMatch(property -> tenant.equals(property.tenant()));
    }

    public Region tenantPropertyAt(UUID tenant, BlockPos pos, String dimension) {
        Region property = rentedPropertyAt(pos, dimension);
        return property != null && tenant.equals(property.tenant()) ? property : null;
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
        List<Region> removed = subtree(regions.get(id));
        if (removed.get(0).type() == Region.Type.CITY) {
            cityTreasuries.remove(id);
        }
        removed.forEach(region -> regions.remove(region.id()));
        setDirty();
        return removed.size();
    }

    public boolean canDelete(String id) {
        Region region = regions.get(id);
        return region != null && subtree(region).stream()
                .noneMatch(candidate -> hasLease(candidate) || candidate.saleMode() != Region.SaleMode.NONE);
    }

    public boolean merge(String id, Cuboid zone) {
        Region region = regions.get(id);
        if (region == null || !region.addZone(zone)) {
            return false;
        }
        setDirty();
        return true;
    }

    /** For properties the innermost region wins: a room before the premises around it. */
    public Region findAt(BlockPos pos, String dimension, Region.Type type) {
        Region found = null;
        for (Region region : regions.values()) {
            if (region.type() != type || !region.dimension().equals(dimension) || !region.contains(pos)) {
                continue;
            }
            if (type != Region.Type.PROPERTY || isRoom(region)) {
                return region;
            }
            if (found == null) {
                found = region;
            }
        }
        return found;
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
                .filter(region -> region.type() != Region.Type.CITY)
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
