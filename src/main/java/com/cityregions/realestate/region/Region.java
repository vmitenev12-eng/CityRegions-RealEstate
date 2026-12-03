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
    public enum Type {
        CITY,
        PROPERTY
    }

    public enum Flag {
        BUILD,
        INTERACT,
        CONTAINERS,
        USE_BEDS,
        PVP,
        HARM_PASSIVE
    }

    private final String id;
    private final Type type;
    private final String dimension;
    private final String parentCityId;
    private final String streetName;
    private final String houseNumber;
    private final String unitName;
    private UUID owner;
    private final List<Cuboid> zones = new ArrayList<>();
    private final Set<UUID> members = new HashSet<>();
    private final Set<UUID> blacklist = new HashSet<>();
    private final Map<Flag, Boolean> flags = new EnumMap<>(Flag.class);
    private final Set<UUID> rentalApplicants = new HashSet<>();
    private final Map<BlockPos, RentalBlockSnapshot> rentalSnapshots = new LinkedHashMap<>();
    private long rentPriceCents;
    private int taxBasisPoints;
    private UUID tenant;
    private long nextPaymentAt;
    private long graceDeadlineAt;
    private long nextPaymentRetryAt;
    private boolean paymentWarningSent;
    private boolean rollingBack;
    private boolean snapshotLimitReached;
    private boolean tenantBuildAllowed;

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

    public boolean setRentPriceCents(long rentPriceCents) {
        if (type != Type.PROPERTY || rentPriceCents < 0 || rentPriceCents > 1_000_000_000_000L) {
            return false;
        }
        this.rentPriceCents = rentPriceCents;
        return true;
    }

    public boolean tenantBuildAllowed() {
        return tenantBuildAllowed;
    }

    public boolean setTenantBuildAllowed(boolean tenantBuildAllowed) {
        if (type != Type.PROPERTY) {
            return false;
        }
        this.tenantBuildAllowed = tenantBuildAllowed;
        return true;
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
        if (type != Type.PROPERTY || tenant != null || owner.equals(player)
                || rentalApplicants.size() >= 1_000) {
            return false;
        }
        return rentalApplicants.add(player);
    }

    public boolean removeRentalApplicant(UUID player) {
        return rentalApplicants.remove(player);
    }

    public boolean startRental(UUID player, long firstPaymentAt) {
        if (type != Type.PROPERTY || tenant != null || owner.equals(player) || firstPaymentAt <= 0) {
            return false;
        }
        tenant = player;
        nextPaymentAt = firstPaymentAt;
        graceDeadlineAt = 0;
        nextPaymentRetryAt = 0;
        paymentWarningSent = false;
        snapshotLimitReached = false;
        rentalApplicants.clear();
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
        graceDeadlineAt = 0;
        nextPaymentRetryAt = 0;
        paymentWarningSent = false;
        rentalApplicants.clear();
        rollingBack = true;
    }

    public int rentalSnapshotCount() {
        return rentalSnapshots.size();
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
        tag.putInt("taxBasisPoints", taxBasisPoints);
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

        ListTag applicantTags = new ListTag();
        rentalApplicants.forEach(uuid -> applicantTags.add(uuidTag(uuid)));
        tag.put("rentalApplicants", applicantTags);

        ListTag snapshotTags = new ListTag();
        rentalSnapshots.values().forEach(snapshot -> snapshotTags.add(snapshot.save()));
        tag.put("rentalSnapshots", snapshotTags);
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
        region.taxBasisPoints = Math.max(0, Math.min(10_000, tag.getInt("taxBasisPoints")));
        if (tag.hasUUID("tenant")) {
            region.tenant = tag.getUUID("tenant");
        }
        region.nextPaymentAt = Math.max(0, tag.getLong("nextPaymentAt"));
        region.graceDeadlineAt = Math.max(0, tag.getLong("graceDeadlineAt"));
        region.nextPaymentRetryAt = Math.max(0, tag.getLong("nextPaymentRetryAt"));
        region.paymentWarningSent = tag.getBoolean("paymentWarningSent");
        region.rollingBack = tag.getBoolean("rollingBack");
        region.snapshotLimitReached = tag.getBoolean("snapshotLimitReached");
        region.tenantBuildAllowed = tag.getBoolean("tenantBuildAllowed");

        readUuids(tag.getList("rentalApplicants", Tag.TAG_COMPOUND), region.rentalApplicants);
        ListTag snapshotTags = tag.getList("rentalSnapshots", Tag.TAG_COMPOUND);
        for (int i = 0; i < snapshotTags.size(); i++) {
            RentalBlockSnapshot snapshot = RentalBlockSnapshot.load(snapshotTags.getCompound(i));
            region.rentalSnapshots.put(snapshot.pos(), snapshot);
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
