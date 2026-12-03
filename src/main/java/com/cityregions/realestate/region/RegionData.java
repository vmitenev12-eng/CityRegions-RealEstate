package com.cityregions.realestate.region;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

public final class RegionData extends SavedData {
    private static final String DATA_NAME = "cityregions_realestate";

    private final Map<String, Region> regions = new LinkedHashMap<>();
    private final Map<UUID, BlockPos[]> selections = new HashMap<>();
    private final Map<UUID, Integer> playerLevels = new HashMap<>();
    private final Set<String> normalizedCityDimensions = new HashSet<>();

    public static RegionData get(ServerLevel level) {
        RegionData data = level.getServer().overworld().getDataStorage()
                .computeIfAbsent(RegionData::load, RegionData::new, DATA_NAME);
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
        if (streetName.isBlank() || houseNumber.isBlank() || unitName.isBlank()) {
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
        regions.put(region.id(), region);
        setDirty();
        return true;
    }

    public int delete(String id) {
        Region region = regions.remove(id);
        if (region == null) {
            return 0;
        }
        int deletedCount = 1;
        if (region.type() == Region.Type.CITY) {
            int before = regions.size();
            regions.values().removeIf(candidate -> candidate.type() == Region.Type.PROPERTY
                    && id.equals(candidate.parentCityId()));
            deletedCount += before - regions.size();
        }
        setDirty();
        return deletedCount;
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
        return data;
    }
}
