package com.cityregions.realestate.region;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AddressHierarchyTest {
    private static final String DIMENSION = "minecraft:overworld";
    private static final Cuboid CITY = new Cuboid(0, -64, 0, 100, 319, 100);
    private static final Cuboid HOUSE = new Cuboid(10, 60, 10, 50, 90, 50);
    private static final Cuboid ENTRANCE = new Cuboid(10, 60, 10, 30, 90, 50);
    private static final Cuboid FLAT = new Cuboid(12, 64, 12, 24, 68, 24);
    private static final Cuboid ROOM = new Cuboid(12, 64, 12, 16, 68, 16);
    private static final BlockPos IN_ROOM = new BlockPos(14, 65, 14);

    private final UUID operator = UUID.randomUUID();
    private final UUID owner = UUID.randomUUID();
    private final UUID stranger = UUID.randomUUID();
    private RegionData data;
    private Region flat;

    @BeforeEach
    void setUp() {
        data = new RegionData();
        register(RegionKind.CITY, "town", CITY, "", "", operator, true);
        register(RegionKind.HOUSE, "", HOUSE, "Ленина", "5", operator, true);
        register(RegionKind.ENTRANCE, "", ENTRANCE, "", "2", operator, true);
        flat = register(RegionKind.PREMISES, "", FLAT, "", "17", operator, true).region();
        assertTrue(data.changeOwner(flat, owner));
    }

    private RegionData.Registration register(
            RegionKind kind, String id, Cuboid zone, String street, String number, UUID actor, boolean isOperator) {
        return data.register(kind, id, DIMENSION, zone, zone, street, number, actor, isOperator);
    }

    private Region room() {
        RegionData.Registration result = register(RegionKind.ROOM, "", ROOM, "", "1", owner, false);
        assertEquals(RegionData.RegisterStatus.OK, result.status());
        return result.region();
    }

    private Region rent(Region property, UUID landlord, UUID tenant) {
        assertTrue(property.setRentPriceCents(1_000));
        assertTrue(property.setMarketplaceRentListed(true, System.currentTimeMillis()));
        assertTrue(data.applyForRental(property.id(), tenant));
        assertTrue(data.approveRental(property.id(), landlord, tenant, System.currentTimeMillis()));
        return property;
    }

    @Test
    void addressIsInheritedDownTheHierarchyAndSurvivesSaving() {
        Region room = room();
        Region restored = RegionData.load(data.save(new CompoundTag())).region(room.id());

        assertEquals("Ленина", restored.streetName());
        assertEquals("5", restored.houseNumber());
        assertEquals("2", restored.entranceNumber());
        assertEquals("17", restored.unitName());
        assertEquals("1", restored.roomNumber());
        assertEquals(flat.id(), restored.parentRegionId());
        assertEquals("town", restored.parentCityId());
        assertEquals(owner, restored.owner());
    }

    @Test
    void onlyOperatorsRegisterAnythingButRooms() {
        Cuboid other = new Cuboid(26, 64, 26, 28, 66, 28);
        for (RegionKind kind : List.of(RegionKind.CITY, RegionKind.HOUSE, RegionKind.ENTRANCE, RegionKind.PREMISES)) {
            assertEquals(RegionData.RegisterStatus.NOT_ALLOWED,
                    register(kind, "x", other, "Мира", "9", owner, false).status());
        }
        assertEquals(RegionData.RegisterStatus.NOT_ALLOWED,
                register(RegionKind.ROOM, "", ROOM, "", "1", stranger, false).status());
    }

    @Test
    void placementRulesRejectOutsideOverlapDuplicateAndRoomsInRooms() {
        assertEquals(RegionData.RegisterStatus.NO_PARENT,
                register(RegionKind.ROOM, "", new Cuboid(20, 64, 20, 26, 68, 26), "", "1", owner, false).status());
        room();
        assertEquals(RegionData.RegisterStatus.OVERLAP,
                register(RegionKind.ROOM, "", new Cuboid(16, 64, 16, 18, 68, 18), "", "2", owner, false).status());
        assertEquals(RegionData.RegisterStatus.DUPLICATE_ADDRESS,
                register(RegionKind.ROOM, "", new Cuboid(20, 64, 20, 22, 68, 22), "", "1", owner, false).status());
        // A selection inside a room resolves to the premises and collides with the room: one level only.
        assertEquals(RegionData.RegisterStatus.OVERLAP,
                register(RegionKind.ROOM, "", new Cuboid(13, 65, 13, 14, 66, 14), "", "3", owner, false).status());
        assertEquals(RegionData.RegisterStatus.OVERLAP,
                register(RegionKind.PREMISES, "", ROOM, "", "18", operator, true).status());
    }

    @Test
    void unusedRoomBelongsToItsPremisesAndRentedRoomIsSeparate() {
        Region room = room();
        assertEquals(room.id(), data.findAt(IN_ROOM, DIMENSION, Region.Type.PROPERTY).id());
        assertEquals(flat.id(), data.effectivePropertyAt(IN_ROOM, DIMENSION).id());

        rent(room, owner, stranger);

        assertEquals(room.id(), data.effectivePropertyAt(IN_ROOM, DIMENSION).id());
        assertEquals(room.id(), data.tenantPropertyAt(stranger, IN_ROOM, DIMENSION).id());
        assertNull(data.rentedPropertyAt(new BlockPos(22, 65, 22), DIMENSION));
    }

    @Test
    void flatTenantAlsoGetsTheUnusedRooms() {
        room();
        rent(flat, owner, stranger);

        assertEquals(flat.id(), data.tenantPropertyAt(stranger, IN_ROOM, DIMENSION).id());
    }

    @Test
    void premisesAndOwnRoomsCannotBeLetAtTheSameTime() {
        Region room = room();
        rent(room, owner, stranger);
        assertFalse(data.isFreeForDeal(flat));
        assertFalse(data.changeOwner(flat, stranger));
        assertFalse(data.canDelete(flat.id()));

        assertTrue(data.beginRentalRollback(room.id(), owner));
        assertTrue(data.isFreeForDeal(flat));

        rent(flat, owner, stranger);
        assertFalse(data.isFreeForDeal(room));
        assertEquals(RegionData.RegisterStatus.PARENT_BUSY,
                register(RegionKind.ROOM, "", new Cuboid(20, 64, 20, 22, 68, 22), "", "2", owner, false).status());
    }

    @Test
    void ownRoomsFollowThePremisesButSoldRoomsStay() {
        Region own = room();
        Region sold = register(RegionKind.ROOM, "", new Cuboid(20, 64, 20, 22, 68, 22), "", "2", owner, false).region();
        UUID roomBuyer = UUID.randomUUID();
        assertTrue(data.changeOwner(sold, roomBuyer));
        assertFalse(data.isOwnRoom(sold, roomBuyer));

        assertTrue(data.changeOwner(flat, stranger));

        assertEquals(stranger, own.owner());
        assertEquals(roomBuyer, sold.owner());
        assertTrue(data.isOwnRoom(own, stranger));
        assertEquals(sold.id(), data.effectivePropertyAt(new BlockPos(21, 65, 21), DIMENSION).id());
    }

    @Test
    void deletingAHouseRemovesEverythingInsideIt() {
        room();
        String house = data.parentFor(RegionKind.ENTRANCE, DIMENSION, ENTRANCE).id();

        assertEquals(4, data.delete(house));
        assertEquals(1, data.regions().size());
    }

    @Test
    void coverageAcceptsSelectionsSpanningMergedZones() {
        List<Cuboid> zones = List.of(new Cuboid(0, 0, 0, 4, 4, 4), new Cuboid(5, 0, 0, 9, 4, 4));

        assertTrue(new Cuboid(2, 1, 1, 7, 3, 3).isCoveredBy(zones));
        assertFalse(new Cuboid(2, 1, 1, 10, 3, 3).isCoveredBy(zones));
        assertFalse(new Cuboid(2, 1, 1, 7, 5, 3).isCoveredBy(zones));
    }
}
