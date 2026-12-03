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
                new Cuboid(0, 60, 0, 4, 70, 4),
                "Улица 1",
                "12",
                "кв. 3"
        );
        region.addMember(member);
        region.setBlacklisted(blocked, true);
        region.addZone(new Cuboid(10, 60, 10, 14, 70, 14));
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
        assertEquals("Улица 1", restoredRegion.streetName());
        assertEquals("12", restoredRegion.houseNumber());
        assertEquals("кв. 3", restoredRegion.unitName());
        assertEquals(2, restoredRegion.zones().size());
        assertTrue(restored.hasPropertyAddress("city", "улица 1", "12", "КВ. 3"));
        assertFalse(restored.hasPropertyAddress("another-city", "Улица 1", "12", "кв. 3"));
        assertTrue(restoredRegion.isMember(member));
        assertTrue(restoredRegion.isBlacklisted(blocked));
        assertFalse(restoredRegion.flag(Region.Flag.BUILD));
        assertNull(restoredRegion.flag(Region.Flag.INTERACT));
        assertEquals(new Cuboid(1, 2, 3, 8, 9, 10), restored.selection(selector));
        assertEquals(1, restored.playerLevel(member));
        assertNull(restored.selection(UUID.randomUUID()));
    }

    @Test
    void cityZonesExpandToDimensionHeightWithoutChangingPropertyBounds() {
        Cuboid selectedVolume = new Cuboid(-20, 32, -14, 45, 98, 36);
        Cuboid propertyVolume = new Cuboid(-10, 64, -8, 12, 72, 9);
        RegionData data = new RegionData();
        assertTrue(data.create(new Region(
                "city",
                Region.Type.CITY,
                "minecraft:overworld",
                null,
                UUID.randomUUID(),
                selectedVolume
        )));
        assertTrue(data.create(new Region(
                "property",
                Region.Type.PROPERTY,
                "minecraft:overworld",
                "city",
                UUID.randomUUID(),
                propertyVolume
        )));
        Cuboid netherCityVolume = new Cuboid(100, 40, 100, 120, 80, 120);
        assertTrue(data.create(new Region(
                "nether-city",
                Region.Type.CITY,
                "minecraft:the_nether",
                null,
                UUID.randomUUID(),
                netherCityVolume
        )));

        data.normalizeCityZones("minecraft:overworld", -64, 319);
        data.normalizeCityZones("minecraft:overworld", -64, 319);
        RegionData restoredData = RegionData.load(data.save(new CompoundTag()));
        Region restoredCity = restoredData.region("city");
        Region restoredProperty = restoredData.region("property");

        assertNotNull(restoredCity);
        assertEquals(new Cuboid(-20, -64, -14, 45, 319, 36), restoredCity.zones().get(0));
        assertEquals(Region.Type.CITY, restoredData.findAt(
                new BlockPos(-20, -64, -14),
                "minecraft:overworld",
                Region.Type.CITY
        ).type());
        assertEquals(Region.Type.CITY, restoredData.findAt(
                new BlockPos(45, 319, 36),
                "minecraft:overworld",
                Region.Type.CITY
        ).type());
        assertNull(restoredData.findAt(
                new BlockPos(45, 320, 36),
                "minecraft:overworld",
                Region.Type.CITY
        ));
        assertNotNull(restoredProperty);
        assertEquals(propertyVolume, restoredProperty.zones().get(0));
        assertEquals(netherCityVolume, restoredData.region("nether-city").zones().get(0));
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

    @Test
    void assigningOwnerRemovesThemFromMemberAndBlacklistLists() {
        UUID initialOwner = UUID.randomUUID();
        UUID nextOwner = UUID.randomUUID();
        Region region = new Region(
                "property",
                Region.Type.PROPERTY,
                "minecraft:overworld",
                "city",
                initialOwner,
                new Cuboid(0, 60, 0, 4, 70, 4)
        );
        region.addMember(nextOwner);
        region.setOwner(nextOwner);

        assertEquals(nextOwner, region.owner());
        assertFalse(region.isMember(nextOwner));

        UUID blacklistedOwner = UUID.randomUUID();
        region.setBlacklisted(blacklistedOwner, true);
        region.setOwner(blacklistedOwner);

        assertEquals(blacklistedOwner, region.owner());
        assertFalse(region.isBlacklisted(blacklistedOwner));
    }

    @Test
    void deletingCityAlsoDeletesItsPropertiesButLeavesOtherCitiesUntouched() {
        RegionData data = new RegionData();
        UUID owner = UUID.randomUUID();
        assertTrue(data.create(new Region(
                "city",
                Region.Type.CITY,
                "minecraft:overworld",
                null,
                owner,
                new Cuboid(0, -64, 0, 20, 319, 20)
        )));
        assertTrue(data.create(new Region(
                "city-two",
                Region.Type.CITY,
                "minecraft:overworld",
                null,
                owner,
                new Cuboid(30, -64, 30, 50, 319, 50)
        )));
        assertTrue(data.create(new Region(
                "property",
                Region.Type.PROPERTY,
                "minecraft:overworld",
                "city",
                owner,
                new Cuboid(1, 60, 1, 4, 70, 4)
        )));
        assertTrue(data.create(new Region(
                "other-property",
                Region.Type.PROPERTY,
                "minecraft:overworld",
                "city-two",
                owner,
                new Cuboid(31, 60, 31, 34, 70, 34)
        )));

        assertEquals(2, data.delete("city"));

        assertNull(data.region("city"));
        assertNull(data.region("property"));
        assertNotNull(data.region("city-two"));
        assertNotNull(data.region("other-property"));
        assertEquals(1, data.delete("other-property"));
        assertNotNull(data.region("city-two"));
        assertNull(data.region("other-property"));
        assertEquals(0, data.delete("missing"));
    }

    @Test
    void loadingLegacyPropertyWithoutAddressKeepsThePropertyAndItsZone() {
        UUID owner = UUID.randomUUID();
        RegionData data = new RegionData();
        Region legacyProperty = new Region(
                "legacy-room",
                Region.Type.PROPERTY,
                "minecraft:overworld",
                "city",
                owner,
                new Cuboid(3, 60, 3, 8, 70, 8)
        );
        assertTrue(data.create(legacyProperty));

        RegionData loaded = RegionData.load(data.save(new CompoundTag()));
        Region restored = loaded.region("legacy-room");

        assertNotNull(restored);
        assertEquals("city", restored.parentCityId());
        assertEquals("", restored.streetName());
        assertEquals("", restored.houseNumber());
        assertEquals("", restored.unitName());
        assertEquals(legacyProperty.zones(), restored.zones());
    }
}
