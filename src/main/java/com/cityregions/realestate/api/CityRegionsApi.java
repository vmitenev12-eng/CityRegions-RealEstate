package com.cityregions.realestate.api;

import com.cityregions.realestate.economy.PropertyTradeService;
import com.cityregions.realestate.economy.RentalService;
import com.cityregions.realestate.region.Cuboid;
import com.cityregions.realestate.region.EntrancePoint;
import com.cityregions.realestate.region.Region;
import com.cityregions.realestate.region.RegionData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Server-side entry point for other mods (phones, PCs, navigators). Reads never change anything; the
 * three actions go through the same services and checks as the in-game screens, so a phone cannot do
 * what the player could not do at a trade sign or in the market.
 */
public final class CityRegionsApi {
    private CityRegionsApi() {
    }

    /** What a listing or a map needs to know about one house, entrance, premises or room. */
    public record Lot(
            String id,
            String kind,
            String cityId,
            String parentId,
            String street,
            String house,
            String entrance,
            String unit,
            String room,
            UUID owner,
            UUID tenant,
            String saleMode,
            long salePriceCents,
            long saleExpiresAt,
            boolean rentListed,
            long rentPriceCents,
            boolean hasDescription,
            String dimension,
            Cuboid bounds,
            EntrancePoint door
    ) {
        /** Offered for sale, for rent, or at auction. */
        public boolean listed() {
            return !"NONE".equals(saleMode) || rentListed;
        }
    }

    /** The outline of a house with the text that is written on the map: street and number only. */
    public record HouseOutline(String id, String cityId, String street, String number, String dimension,
                               List<Cuboid> zones) {
    }

    public static List<Lot> lots(ServerLevel level) {
        RegionData data = RegionData.get(level);
        return data.regions().stream()
                .filter(region -> region.type() != Region.Type.CITY)
                .map(region -> toLot(data, region))
                .toList();
    }

    public static List<Lot> listedLots(ServerLevel level) {
        return lots(level).stream().filter(Lot::listed).toList();
    }

    public static Optional<Lot> lot(ServerLevel level, String id) {
        RegionData data = RegionData.get(level);
        Region region = data.region(id);
        return region == null || region.type() == Region.Type.CITY
                ? Optional.empty()
                : Optional.of(toLot(data, region));
    }

    public static List<HouseOutline> houseOutlines(ServerLevel level) {
        return RegionData.get(level).regions().stream()
                .filter(region -> region.type() == Region.Type.BUILDING)
                .map(region -> new HouseOutline(region.id(), region.parentCityId(), region.streetName(),
                        region.houseNumber(), region.dimension(), List.copyOf(region.zones())))
                .toList();
    }

    /** The description is public only while the object is listed; its owner and tenant always see it. */
    public static Optional<String> description(ServerLevel level, UUID viewer, String id) {
        RegionData data = RegionData.get(level);
        Region region = data.region(id);
        if (region == null || region.type() == Region.Type.CITY) {
            return Optional.empty();
        }
        boolean involved = viewer.equals(region.owner()) || viewer.equals(region.tenant());
        return involved || toLot(data, region).listed()
                ? Optional.of(region.description())
                : Optional.empty();
    }

    public static boolean buy(ServerPlayer buyer, String id) {
        return PropertyTradeService.buy(buyer, id);
    }

    public static boolean bid(ServerPlayer bidder, String id, long bidCents) {
        return PropertyTradeService.bid(bidder, id, bidCents);
    }

    public static boolean applyForRental(ServerPlayer applicant, String id) {
        return RentalService.apply(applicant, id);
    }

    private static Lot toLot(RegionData data, Region region) {
        Region house = region;
        while (house != null && house.type() != Region.Type.BUILDING) {
            house = data.parentOf(house);
        }
        EntrancePoint door = region.type() == Region.Type.ENTRANCE && house != null
                ? EntrancePoint.of(region.zones(), house.zones())
                : null;
        Cuboid bounds = region.zones().isEmpty() ? null : boundsOf(region.zones());
        boolean saleListed = region.saleMode() != Region.SaleMode.NONE;
        return new Lot(
                region.id(),
                data.kindOf(region).name(),
                region.parentCityId(),
                region.parentRegionId(),
                region.streetName(),
                region.houseNumber(),
                region.entranceNumber(),
                region.unitName(),
                region.roomNumber(),
                region.owner(),
                region.tenant(),
                region.saleMode().name(),
                saleListed ? region.salePriceCents() : 0,
                saleListed ? region.saleExpiresAt() : 0,
                region.directRentAvailable() || region.marketplaceRentListed(),
                region.rentPriceCents(),
                !region.description().isEmpty(),
                region.dimension(),
                bounds,
                door
        );
    }

    private static Cuboid boundsOf(List<Cuboid> zones) {
        int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, minZ = Integer.MAX_VALUE;
        int maxX = Integer.MIN_VALUE, maxY = Integer.MIN_VALUE, maxZ = Integer.MIN_VALUE;
        for (Cuboid zone : zones) {
            minX = Math.min(minX, zone.minX());
            minY = Math.min(minY, zone.minY());
            minZ = Math.min(minZ, zone.minZ());
            maxX = Math.max(maxX, zone.maxX());
            maxY = Math.max(maxY, zone.maxY());
            maxZ = Math.max(maxZ, zone.maxZ());
        }
        return new Cuboid(minX, minY, minZ, maxX, maxY, maxZ);
    }
}
