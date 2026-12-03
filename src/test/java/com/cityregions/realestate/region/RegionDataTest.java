package com.cityregions.realestate.region;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RegionDataTest {
    @Test
    void cuboidUsesInclusiveNormalizedBounds() {
        Cuboid cuboid = Cuboid.between(new BlockPos(8, 10, -3), new BlockPos(-2, -4, 5));

        assertTrue(cuboid.contains(new BlockPos(-2, -4, -3)));
        assertTrue(cuboid.contains(new BlockPos(8, 10, 5)));
        assertFalse(cuboid.contains(new BlockPos(9, 0, 0)));
        assertTrue(cuboid.contains(new Cuboid(-1, -3, -2, 4, 7, 4)));
    }

    @Test
    void regionDataRoundTripRetainsAccessAndSelection() {
        UUID owner = UUID.randomUUID();
        UUID member = UUID.randomUUID();
        UUID blocked = UUID.randomUUID();
        UUID selector = UUID.randomUUID();
        RegionData data = new RegionData();
        Region region = new Region(
                "apt-1",
                Region.Type.PROPERTY,
                "minecraft:overworld",
                "city",
                owner,
                new Cuboid(0, 60, 0, 4, 70, 4)
        );
        region.addMember(member);
        region.setBlacklisted(blocked, true);
        region.setFlag(Region.Flag.BUILD, false);
        region.setFlag(Region.Flag.INTERACT, true);
        region.clearFlag(Region.Flag.INTERACT);
        assertTrue(data.create(region));
        assertFalse(data.create(region));
        data.setSelectionPoint(selector, new BlockPos(1, 2, 3));
        data.setSelectionPoint(selector, new BlockPos(8, 9, 10));
        data.setPlayerLevel(member, 1);

        RegionData restored = RegionData.load(data.save(new CompoundTag()));
        Region restoredRegion = restored.region("apt-1");

        assertNotNull(restoredRegion);
        assertEquals(owner, restoredRegion.owner());
        assertTrue(restoredRegion.isMember(member));
        assertTrue(restoredRegion.isBlacklisted(blocked));
        assertFalse(restoredRegion.flag(Region.Flag.BUILD));
        assertNull(restoredRegion.flag(Region.Flag.INTERACT));
        assertEquals(new Cuboid(1, 2, 3, 8, 9, 10), restored.selection(selector));
        assertEquals(1, restored.playerLevel(member));
        assertNull(restored.selection(UUID.randomUUID()));
    }

    @Test
    void cityRegionRetainsItsSelectedThreeDimensionalVolume() {
        Cuboid selectedVolume = new Cuboid(-20, 32, -14, 45, 98, 36);
        RegionData data = new RegionData();
        assertTrue(data.create(new Region(
                "city",
                Region.Type.CITY,
                "minecraft:overworld",
                null,
                UUID.randomUUID(),
                selectedVolume
        )));

        Region restored = RegionData.load(data.save(new CompoundTag())).region("city");

        assertNotNull(restored);
        assertEquals(selectedVolume, restored.zones().get(0));
    }

    @Test
    void clearingSelectionRemovesPersistentPlayerPoints() {
        UUID player = UUID.randomUUID();
        RegionData data = new RegionData();
        data.setSelectionPoint(player, new BlockPos(1, 2, 3));
        data.setSelectionPoint(player, new BlockPos(8, 9, 10));
        assertNotNull(data.selection(player));

        data.clearSelection(player);

        assertNull(data.selection(player));
        assertNull(RegionData.load(data.save(new CompoundTag())).selection(player));
    }
}
