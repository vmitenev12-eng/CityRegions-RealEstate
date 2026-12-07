package com.cityregions.realestate.region;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import org.junit.jupiter.api.Test;

import java.util.Set;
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

    @Test
    void propertyAddressCannotDuplicateAUnitWithinTheSameHouse() {
        UUID owner = UUID.randomUUID();
        RegionData data = new RegionData();
        assertTrue(data.create(new Region(
                "first-unit",
                Region.Type.PROPERTY,
                "minecraft:overworld",
                "city",
                owner,
                new Cuboid(0, 60, 0, 4, 70, 4),
                "Main Street",
                "12 B",
                "A 1"
        )));

        assertFalse(data.create(new Region(
                "duplicate-unit",
                Region.Type.PROPERTY,
                "minecraft:overworld",
                "city",
                owner,
                new Cuboid(5, 60, 0, 9, 70, 4),
                "main street",
                "12 b",
                "a 1"
        )));
        assertTrue(data.create(new Region(
                "another-unit",
                Region.Type.PROPERTY,
                "minecraft:overworld",
                "city",
                owner,
                new Cuboid(10, 60, 0, 14, 70, 4),
                "Main Street",
                "12 B",
                "B 2"
        )));
        assertTrue(data.create(new Region(
                "same-unit-other-house",
                Region.Type.PROPERTY,
                "minecraft:overworld",
                "city",
                owner,
                new Cuboid(15, 60, 0, 19, 70, 4),
                "Main Street",
                "14",
                "A 1"
        )));
        assertTrue(data.create(new Region(
                "same-unit-other-city",
                Region.Type.PROPERTY,
                "minecraft:overworld",
                "another-city",
                owner,
                new Cuboid(20, 60, 0, 24, 70, 4),
                "Main Street",
                "12 B",
                "A 1"
        )));
    }

    @Test
    void rentalTermsBalancesAndApprovedLeaseSurviveRoundTrip() {
        UUID owner = UUID.randomUUID();
        UUID tenant = UUID.randomUUID();
        RegionData data = new RegionData();
        Region city = new Region(
                "city",
                Region.Type.CITY,
                "minecraft:overworld",
                null,
                owner,
                new Cuboid(0, -64, 0, 20, 319, 20)
        );
        Region property = new Region(
                "property",
                Region.Type.PROPERTY,
                "minecraft:overworld",
                "city",
                owner,
                new Cuboid(1, 60, 1, 4, 70, 4)
        );
        assertTrue(city.setTaxBasisPoints(750));
        assertTrue(property.setRentPriceCents(12_345));
        assertFalse(property.tenantBuildAllowed());
        assertTrue(property.setTenantBuildAllowed(true));
        assertTrue(data.create(city));
        assertTrue(data.create(property));
        assertTrue(data.setFallbackBalanceCents(tenant, 20_000));
        assertTrue(property.setMarketplaceRentListed(true, System.currentTimeMillis()));
        assertTrue(data.setRentalTerms(
                14L * 24 * 60 * 60 * 1_000,
                2L * 24 * 60 * 60 * 1_000,
                4L * 24 * 60 * 60 * 1_000
        ));
        assertTrue(data.applyForRental("property", tenant));
        assertTrue(data.approveRental("property", owner, tenant, 1_000));

        RegionData restoredData = RegionData.load(data.save(new CompoundTag()));
        Region restoredCity = restoredData.region("city");
        Region restoredProperty = restoredData.region("property");

        assertNotNull(restoredCity);
        assertEquals(750, restoredCity.taxBasisPoints());
        assertEquals(tenant, restoredProperty.tenant());
        assertEquals(12_345, restoredProperty.rentPriceCents());
        assertTrue(restoredProperty.tenantBuildAllowed());
        assertTrue(restoredData.hasRental(tenant));
        assertEquals(
                restoredProperty,
                restoredData.tenantPropertyAt(tenant, new BlockPos(2, 64, 2), "minecraft:overworld")
        );
        assertNull(restoredData.tenantPropertyAt(
                tenant,
                new BlockPos(30, 64, 30),
                "minecraft:overworld"
        ));
        assertEquals(1_000 + 14L * 24 * 60 * 60 * 1_000, restoredProperty.nextPaymentAt());
        assertEquals(20_000, restoredData.fallbackBalanceCents(tenant));
        assertEquals(14L * 24 * 60 * 60 * 1_000, restoredData.rentPeriodMillis());
        assertEquals(2L * 24 * 60 * 60 * 1_000, restoredData.warningMillis());
        assertEquals(4L * 24 * 60 * 60 * 1_000, restoredData.graceMillis());
    }

    @Test
    void activeRentalPreventsDeletingPropertyOrItsCity() {
        UUID owner = UUID.randomUUID();
        UUID tenant = UUID.randomUUID();
        RegionData data = new RegionData();
        Region city = new Region(
                "city",
                Region.Type.CITY,
                "minecraft:overworld",
                null,
                owner,
                new Cuboid(0, -64, 0, 20, 319, 20)
        );
        Region property = new Region(
                "property",
                Region.Type.PROPERTY,
                "minecraft:overworld",
                "city",
                owner,
                new Cuboid(1, 60, 1, 4, 70, 4)
        );
        property.setRentPriceCents(1_000);
        assertTrue(data.create(city));
        assertTrue(data.create(property));
        assertTrue(property.setMarketplaceRentListed(true, System.currentTimeMillis()));
        assertTrue(data.applyForRental(property.id(), tenant));
        assertTrue(data.approveRental(property.id(), owner, tenant, 1_000));

        assertFalse(data.canDelete(property.id()));
        assertFalse(data.canDelete(city.id()));
        assertEquals(0, data.delete(property.id()));
        assertNotNull(data.region(property.id()));
    }

    @Test
    void tradeListingsAndCityTreasurySurviveRoundTripAndBlockDeletion() {
        UUID owner = UUID.randomUUID();
        RegionData data = new RegionData();
        Region city = new Region(
                "city",
                Region.Type.CITY,
                "minecraft:overworld",
                null,
                owner,
                new Cuboid(0, -64, 0, 20, 319, 20)
        );
        Region property = new Region(
                "property",
                Region.Type.PROPERTY,
                "minecraft:overworld",
                "city",
                owner,
                new Cuboid(1, 60, 1, 4, 70, 4)
        );
        assertTrue(data.create(city));
        assertTrue(data.create(property));
        assertTrue(data.creditCityTreasury(city.id(), 12_345));
        assertFalse(property.beginSaleListing(
                Region.SaleMode.AUCTION,
                100_000,
                1_000,
                2L * 24 * 60 * 60 * 1_000
        ));
        assertTrue(property.beginSaleListing(
                Region.SaleMode.AUCTION,
                100_000,
                1_000,
                3L * 24 * 60 * 60 * 1_000
        ));
        assertFalse(data.canDelete(property.id()));
        assertFalse(data.canDelete(city.id()));

        RegionData restored = RegionData.load(data.save(new CompoundTag()));
        Region restoredProperty = restored.region(property.id());
        assertEquals(12_345, restored.cityTreasuryBalanceCents(city.id()));
        assertEquals(Region.SaleMode.AUCTION, restoredProperty.saleMode());
        assertEquals(100_000, restoredProperty.salePriceCents());
        assertEquals(1_000 + 3L * 24 * 60 * 60 * 1_000, restoredProperty.saleExpiresAt());
        assertFalse(restored.canDelete(property.id()));

        restoredProperty.clearSaleListing();
        assertEquals(2, restored.delete(city.id()));
        assertEquals(0, restored.cityTreasuryBalanceCents(city.id()));
    }

    @Test
    void rentalApplicationsRequireAnActiveMarketplaceListing() {
        UUID owner = UUID.randomUUID();
        UUID applicant = UUID.randomUUID();
        RegionData data = new RegionData();
        Region property = new Region(
                "property",
                Region.Type.PROPERTY,
                "minecraft:overworld",
                "city",
                owner,
                new Cuboid(1, 60, 1, 4, 70, 4)
        );
        assertTrue(property.setRentPriceCents(1_000));
        assertTrue(data.create(property));

        assertFalse(data.applyForRental(property.id(), applicant));
        assertTrue(property.setMarketplaceRentListed(true, 1_000));
        assertFalse(data.applyForRental(property.id(), applicant));
        assertTrue(property.setMarketplaceRentListed(true, System.currentTimeMillis()));
        assertTrue(data.applyForRental(property.id(), applicant));
    }

    @Test
    void saleListingCreatedBeforeRentalRemainsActiveForTheLease() {
        UUID owner = UUID.randomUUID();
        UUID tenant = UUID.randomUUID();
        RegionData data = new RegionData();
        Region city = new Region(
                "city",
                Region.Type.CITY,
                "minecraft:overworld",
                null,
                owner,
                new Cuboid(0, -64, 0, 20, 319, 20)
        );
        Region property = new Region(
                "property",
                Region.Type.PROPERTY,
                "minecraft:overworld",
                "city",
                owner,
                new Cuboid(1, 60, 1, 4, 70, 4)
        );
        assertTrue(property.setRentPriceCents(1_000));
        assertTrue(data.create(city));
        assertTrue(data.create(property));
        long now = System.currentTimeMillis();
        assertTrue(property.beginSaleListing(Region.SaleMode.LOCAL_DIRECT, 100_000, now, 0));
        assertTrue(property.setMarketplaceRentListed(true, now));
        assertTrue(data.applyForRental(property.id(), tenant));
        assertTrue(data.approveRental(property.id(), owner, tenant, now));

        assertEquals(tenant, property.tenant());
        assertFalse(property.marketplaceRentListed());
        assertEquals(Region.SaleMode.LOCAL_DIRECT, property.saleMode());
        assertFalse(property.beginSaleListing(Region.SaleMode.AUCTION, 100_000, now, 3L * 24 * 60 * 60 * 1_000));
    }

    @Test
    void saleListingsSurviveSaveAndExpireIndependently() {
        Region property = new Region(
                "property",
                Region.Type.PROPERTY,
                "minecraft:overworld",
                "city",
                UUID.randomUUID(),
                new Cuboid(0, 60, 0, 4, 70, 4)
        );
        long start = System.currentTimeMillis();
        assertTrue(property.configureSaleListings(true, true, false, 100_000, start, 0));

        Region restored = Region.load(property.save());
        assertTrue(restored.localSaleListed());
        assertTrue(restored.marketSaleListed());
        assertEquals(100_000, restored.directSalePriceCents());
        restored.expireMarketplaceSaleListing();
        assertTrue(restored.localSaleListed());
        assertFalse(restored.marketSaleListed());

        Region lot = new Region("lot", Region.Type.PROPERTY, "minecraft:overworld", "city",
                UUID.randomUUID(), new Cuboid(10, 60, 10, 14, 70, 14));
        assertTrue(lot.configureSaleListings(false, false, true, 100_000, start, 7L * 24 * 60 * 60 * 1_000));
        UUID bidder = UUID.randomUUID();
        assertTrue(lot.placeAuctionBid(bidder, 125_000, start + 1_000));
        Region restoredLot = Region.load(lot.save());
        assertEquals(bidder, restoredLot.auctionBidder());
        assertEquals(125_000, restoredLot.auctionPriceCents());
        restoredLot.expireAuctionListing();
        assertEquals(Region.SaleMode.NONE, restoredLot.saleMode());
    }

    @Test
    void tradeSignPositionsArePersistedAndBounded() {
        Region property = new Region(
                "property",
                Region.Type.PROPERTY,
                "minecraft:overworld",
                "city",
                UUID.randomUUID(),
                new Cuboid(0, 60, 0, 4, 70, 4)
        );
        BlockPos sign = new BlockPos(2, 65, 2);

        assertTrue(property.addTradeSign(sign));
        assertTrue(property.addTradeSign(sign));
        assertEquals(Set.of(sign), Region.load(property.save()).tradeSignPositions());
        assertTrue(property.removeTradeSign(sign));
        assertFalse(property.removeTradeSign(sign));
    }

    @Test
    void signOfferAllowsApplicationsWithoutMarketplaceListingAndCanBeClearedAfterTheDeal() {
        UUID owner = UUID.randomUUID();
        UUID applicant = UUID.randomUUID();
        RegionData data = new RegionData();
        Region property = new Region(
                "sign-property",
                Region.Type.PROPERTY,
                "minecraft:overworld",
                "city",
                owner,
                new Cuboid(1, 60, 1, 4, 70, 4)
        );
        assertTrue(property.setRentPriceCents(1_000));
        assertTrue(data.create(property));

        assertFalse(property.directRentAvailable());
        assertFalse(data.applyForRental(property.id(), applicant));
        assertTrue(property.addTradeSign(new BlockPos(2, 61, 1)));
        assertTrue(property.directRentAvailable());
        assertTrue(data.applyForRental(property.id(), applicant));

        property.clearTradeSigns();
        assertTrue(property.tradeSignPositions().isEmpty());
        assertFalse(property.directRentAvailable());
    }

    @Test
    void keepRenovationDiscardsSnapshotsInsteadOfRollingBack() {
        UUID owner = UUID.randomUUID();
        UUID tenant = UUID.randomUUID();
        RegionData data = new RegionData();
        Region property = new Region(
                "keep-property",
                Region.Type.PROPERTY,
                "minecraft:overworld",
                "city",
                owner,
                new Cuboid(1, 60, 1, 4, 70, 4)
        );
        assertTrue(property.setRentPriceCents(1_000));
        assertTrue(property.addTradeSign(new BlockPos(2, 61, 1)));
        assertTrue(data.create(property));
        assertTrue(data.applyForRental(property.id(), tenant));
        assertTrue(data.approveRental(property.id(), owner, tenant, System.currentTimeMillis()));
        assertTrue(property.setKeepRenovation(true));

        assertTrue(data.beginRentalRollback(property.id(), owner));
        assertFalse(property.rollingBack());
        assertEquals(0, property.rentalSnapshotCount());
        assertTrue(Region.load(property.save()).keepRenovation());
    }

    private static Region freeProperty(String id, UUID owner) {
        return new Region(id, Region.Type.PROPERTY, "minecraft:overworld", "city", owner,
                new Cuboid(1, 60, 1, 4, 70, 4));
    }

    @Test
    void directAndMarketplaceListingsCombineButAuctionIsExclusive() {
        UUID owner = UUID.randomUUID();
        long now = System.currentTimeMillis();
        long threeDays = 3L * 24 * 60 * 60 * 1_000;

        Region combined = freeProperty("combined", owner);
        assertTrue(combined.configureSaleListings(true, false, false, 100_000, now, 0));
        assertTrue(combined.configureSaleListings(false, true, false, 999_999, now, 0));
        assertEquals(100_000, combined.directSalePriceCents());
        assertTrue(combined.localSaleListed() && combined.marketSaleListed());
        assertFalse(combined.configureSaleListings(false, false, true, 100_000, now, threeDays));
        combined.disableLocalSale();
        assertTrue(combined.marketSaleListed());
        assertFalse(combined.localSaleListed());

        Region auction = freeProperty("auction", owner);
        assertTrue(auction.configureSaleListings(false, false, true, 100_000, now, threeDays));
        assertFalse(auction.configureSaleListings(true, false, false, 100_000, now, 0));
        assertFalse(auction.configureSaleListings(false, true, false, 100_000, now, 0));
    }

    @Test
    void auctionBidsMustBeatTheLeaderAndLateBidsExtendTheLot() {
        UUID owner = UUID.randomUUID();
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        long start = System.currentTimeMillis();
        long threeDays = 3L * 24 * 60 * 60 * 1_000;
        Region property = freeProperty("late", owner);
        assertTrue(property.configureSaleListings(false, false, true, 100_000, start, threeDays));
        long end = property.auctionExpiresAt();

        assertFalse(property.placeAuctionBid(first, 99_999, start + 1_000));
        assertTrue(property.placeAuctionBid(first, 100_000, start + 1_000));
        assertEquals(end, property.auctionExpiresAt());
        assertFalse(property.placeAuctionBid(first, 120_000, start + 2_000));
        assertFalse(property.placeAuctionBid(second, 100_000, start + 2_000));
        assertTrue(property.placeAuctionBid(second, 100_001, end - 60_000));
        assertEquals(end + 30L * 60 * 1_000, property.auctionExpiresAt());
        assertEquals(second, property.auctionBidder());
    }

    @Test
    void distanceToRegionIsZeroInsideAndGrowsOutside() {
        Region property = freeProperty("distance", UUID.randomUUID());

        assertEquals(0.0, property.distanceSqTo(2.5, 65, 2.5));
        assertEquals(100.0, property.distanceSqTo(15, 65, 2.5));
    }

    @Test
    void saleTransferClearsPreviousOwnersProtectionFlags() {
        UUID seller = UUID.randomUUID();
        UUID buyer = UUID.randomUUID();
        Region property = new Region(
                "flag-property",
                Region.Type.PROPERTY,
                "minecraft:overworld",
                "city",
                seller,
                new Cuboid(1, 60, 1, 4, 70, 4)
        );
        property.setFlag(Region.Flag.BUILD, false);

        property.transferOwnershipFromSale(buyer);

        assertEquals(buyer, property.owner());
        assertNull(property.flag(Region.Flag.BUILD));
    }

    private static final String DIM = "minecraft:overworld";

    private RegionData cityWithHouse(UUID mayor, UUID houseOwner) {
        RegionData data = new RegionData();
        Cuboid all = new Cuboid(0, 0, 0, 100, 100, 100);
        assertEquals(RegionData.RegisterStatus.OK, data.register(RegionKind.CITY, "c", DIM, all, all,
                "", "", mayor, true).status());
        Region house = data.register(RegionKind.HOUSE, "", DIM, new Cuboid(0, 0, 0, 40, 40, 40), all,
                "Ул", "1", mayor, true).region();
        assertNotNull(house);
        house.setOwner(houseOwner);
        return data;
    }

    @Test
    void ownerDividesOwnHouseIntoEntrancePremisesAndRoomButStrangerCannot() {
        UUID mayor = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        UUID stranger = UUID.randomUUID();
        RegionData data = cityWithHouse(mayor, owner);
        Cuboid entranceZone = new Cuboid(0, 0, 0, 20, 40, 40);

        assertEquals(RegionData.RegisterStatus.NOT_ALLOWED, data.register(RegionKind.ENTRANCE, "", DIM,
                entranceZone, entranceZone, "", "1", stranger, false).status());
        assertEquals(RegionData.RegisterStatus.NOT_ALLOWED, data.register(RegionKind.HOUSE, "", DIM,
                entranceZone, entranceZone, "Ул", "2", owner, false).status());
        Region entrance = data.register(RegionKind.ENTRANCE, "", DIM, entranceZone, entranceZone,
                "", "1", owner, false).region();
        assertNotNull(entrance);
        assertEquals(owner, entrance.owner());
        Cuboid flat = new Cuboid(0, 0, 0, 10, 10, 10);
        Region premises = data.register(RegionKind.PREMISES, "", DIM, flat, flat, "", "5", owner, false).region();
        assertNotNull(premises);
        assertEquals(RegionKind.PREMISES, data.kindOf(premises));
        assertTrue(premises == data.unitAt(new BlockPos(2, 2, 2), DIM));
        assertTrue(data.isOwnRoom(premises, owner));
    }

    @Test
    void leasedHouseBlocksDivisionAndTenantRightsReachUnsoldChildren() {
        UUID mayor = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        UUID tenant = UUID.randomUUID();
        RegionData data = cityWithHouse(mayor, owner);
        Cuboid entranceZone = new Cuboid(0, 0, 0, 20, 40, 40);
        Region entrance = data.register(RegionKind.ENTRANCE, "", DIM, entranceZone, entranceZone,
                "", "1", owner, false).region();
        Region house = data.parentOf(entrance);

        assertTrue(data.isFreeForDeal(house));
        assertTrue(data.isFreeForDeal(entrance));
        assertTrue(house.setRentPriceCents(1000));
        assertTrue(house.startRental(tenant, System.currentTimeMillis() + 86_400_000L, 86_400_000L));

        assertFalse(data.isFreeForDeal(entrance));
        assertTrue(house == data.effectivePropertyAt(new BlockPos(2, 2, 2), DIM));
        assertEquals(RegionData.RegisterStatus.PARENT_BUSY, data.register(RegionKind.PREMISES, "", DIM,
                new Cuboid(0, 0, 0, 5, 5, 5), entranceZone, "", "9", owner, false).status());
    }

    @Test
    void houseSaleMovesOnlyUnitsTheSellerStillHolds() {
        UUID mayor = UUID.randomUUID();
        UUID seller = UUID.randomUUID();
        UUID buyer = UUID.randomUUID();
        UUID neighbour = UUID.randomUUID();
        RegionData data = cityWithHouse(mayor, seller);
        Cuboid a = new Cuboid(0, 0, 0, 20, 40, 40);
        Cuboid b = new Cuboid(21, 0, 0, 40, 40, 40);
        Region first = data.register(RegionKind.ENTRANCE, "", DIM, a, a, "", "1", seller, false).region();
        Region second = data.register(RegionKind.ENTRANCE, "", DIM, b, b, "", "2", seller, false).region();
        second.transferOwnershipFromSale(neighbour);
        Region house = data.parentOf(first);

        data.transferRooms(house, seller, buyer);

        assertEquals(buyer, first.owner());
        assertEquals(neighbour, second.owner());
        assertTrue(data.changeOwner(house, buyer));
    }

    @Test
    void descriptionKeepsLineBreaksRejectsOverLimitAndClearsOnSale() {
        UUID mayor = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        RegionData data = cityWithHouse(mayor, owner);
        Region house = data.unitAt(new BlockPos(2, 2, 2), DIM);

        assertEquals("", house.description());
        assertTrue(house.setDescription("  Светлый дом\r\nРядом метро\u0007  "));
        assertEquals("Светлый дом\nРядом метро", house.description());
        assertTrue(house.setDescription("x".repeat(Region.MAX_DESCRIPTION_LENGTH)));
        assertFalse(house.setDescription("x".repeat(Region.MAX_DESCRIPTION_LENGTH + 1)));
        assertEquals(Region.MAX_DESCRIPTION_LENGTH, house.description().length());
        assertEquals(Region.MAX_DESCRIPTION_LENGTH,
                Region.load(house.save()).description().length());

        house.transferOwnershipFromSale(UUID.randomUUID());
        assertEquals("", house.description());
    }

    @Test
    void entranceMayStickOutOfHouseByAFewBlocksButNotFurther() {
        UUID mayor = UUID.randomUUID();
        UUID owner = UUID.randomUUID();
        RegionData data = cityWithHouse(mayor, owner);
        Cuboid near = new Cuboid(-RegionData.ENTRANCE_PROTRUSION, 0, 10, 10, 40, 20);
        Cuboid far = new Cuboid(-RegionData.ENTRANCE_PROTRUSION - 1, 0, 25, 10, 40, 30);

        Region entrance = data.register(RegionKind.ENTRANCE, "", DIM, near, near, "", "1", owner, false).region();
        assertNotNull(entrance);
        assertEquals(RegionData.RegisterStatus.NO_PARENT, data.register(RegionKind.ENTRANCE, "", DIM, far, far,
                "", "2", owner, false).status());

        EntrancePoint door = EntrancePoint.of(entrance.zones(), data.parentOf(entrance).zones());
        assertEquals(-RegionData.ENTRANCE_PROTRUSION, door.x());
        assertEquals(15, door.z());
    }

    @Test
    void entrancePointIsTheCentreWhenNothingSticksOut() {
        EntrancePoint door = EntrancePoint.of(
                java.util.List.of(new Cuboid(0, 5, 0, 10, 9, 20)),
                java.util.List.of(new Cuboid(0, 0, 0, 40, 40, 40)));
        assertEquals(5, door.x());
        assertEquals(5, door.y());
        assertEquals(10, door.z());
    }
}
