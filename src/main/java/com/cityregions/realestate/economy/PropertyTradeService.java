package com.cityregions.realestate.economy;

import com.cityregions.realestate.region.Region;
import com.cityregions.realestate.region.RegionData;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.math.BigInteger;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public final class PropertyTradeService {
    private static final long MAX_MARKET_LISTING_MILLIS = 14L * 24 * 60 * 60 * 1_000;
    private static final long LISTING_FEE_BASIS_POINTS = 50;
    private static final long AUCTION_FEE_BASIS_POINTS = 100;

    private PropertyTradeService() {
    }

    public static boolean listForSale(
            ServerPlayer seller,
            String propertyId,
            Region.SaleMode mode,
            long priceCents,
            long auctionStepMillis
    ) {
        RegionData data = RegionData.get(seller.serverLevel());
        Region property = data.region(propertyId);
        if (property == null || property.type() != Region.Type.PROPERTY
                || !property.owner().equals(seller.getUUID())
                || property.tenant() != null || property.rollingBack()
                || property.saleMode() != Region.SaleMode.NONE) {
            return false;
        }
        Region city = cityFor(data, property);
        if (city == null) {
            return false;
        }
        long fee = mode == Region.SaleMode.MARKET_DIRECT
                ? percentage(priceCents, LISTING_FEE_BASIS_POINTS)
                : mode == Region.SaleMode.AUCTION
                ? percentage(priceCents, AUCTION_FEE_BASIS_POINTS)
                : 0;
        if (!data.canCreditCityTreasury(city.id(), fee)
                || !hasBalanceForFee(seller, fee)
                || !property.beginSaleListing(mode, priceCents, System.currentTimeMillis(), auctionStepMillis)) {
            return false;
        }
        if (fee > 0) {
            if (!EconomyService.applyDeltas(seller.serverLevel(), Map.of(seller.getUUID(), -fee))) {
                property.clearSaleListing();
                return false;
            }
            if (!data.creditCityTreasury(city.id(), fee)) {
                refund(seller.serverLevel(), seller.getUUID(), fee);
                property.clearSaleListing();
                return false;
            }
        }
        data.setDirty();
        return true;
    }

    public static boolean setMarketplaceRentListing(ServerPlayer seller, String propertyId, boolean listed) {
        RegionData data = RegionData.get(seller.serverLevel());
        Region property = data.region(propertyId);
        if (property == null || property.type() != Region.Type.PROPERTY
                || !property.owner().equals(seller.getUUID())
                || property.tenant() != null || property.rollingBack()) {
            return false;
        }
        if (!listed) {
            if (!property.setMarketplaceRentListed(false, 0)) {
                return false;
            }
            data.setDirty();
            return true;
        }
        if (property.marketplaceRentListed() || property.rentPriceCents() <= 0) {
            return false;
        }
        Region city = cityFor(data, property);
        if (city == null) {
            return false;
        }
        long fee = percentage(property.rentPriceCents(), LISTING_FEE_BASIS_POINTS);
        if (!data.canCreditCityTreasury(city.id(), fee) || !hasBalanceForFee(seller, fee)) {
            return false;
        }
        if (fee > 0 && !EconomyService.applyDeltas(seller.serverLevel(), Map.of(seller.getUUID(), -fee))) {
            return false;
        }
        if (!property.setMarketplaceRentListed(true, System.currentTimeMillis())) {
            if (fee > 0) {
                refund(seller.serverLevel(), seller.getUUID(), fee);
            }
            return false;
        }
        if (fee > 0 && !data.creditCityTreasury(city.id(), fee)) {
            property.setMarketplaceRentListed(false, 0);
            refund(seller.serverLevel(), seller.getUUID(), fee);
            return false;
        }
        data.setDirty();
        return true;
    }

    public static boolean buy(ServerPlayer buyer, String propertyId) {
        RegionData data = RegionData.get(buyer.serverLevel());
        Region property = data.region(propertyId);
        if (property == null || property.type() != Region.Type.PROPERTY
                || property.owner().equals(buyer.getUUID())
                || (property.saleMode() != Region.SaleMode.LOCAL_DIRECT
                && property.saleMode() != Region.SaleMode.MARKET_DIRECT)
                || property.rollingBack()) {
            return false;
        }
        return completeSale(buyer.serverLevel(), data, property, buyer.getUUID(), false);
    }

    public static boolean bid(ServerPlayer bidder, String propertyId, long bidCents) {
        RegionData data = RegionData.get(bidder.serverLevel());
        Region property = data.region(propertyId);
        if (property == null || property.type() != Region.Type.PROPERTY
                || property.saleMode() != Region.SaleMode.AUCTION
                || property.owner().equals(bidder.getUUID())
                || bidCents <= 0 || System.currentTimeMillis() >= property.saleExpiresAt()) {
            return false;
        }
        UUID previousBidder = property.auctionBidder();
        long previousBid = previousBidder == null ? 0 : property.salePriceCents();
        if (previousBidder == null && bidCents < property.salePriceCents()
                || previousBidder != null && bidCents <= previousBid) {
            return false;
        }
        Map<UUID, Long> changes = new HashMap<>();
        changes.put(bidder.getUUID(), -bidCents);
        if (previousBidder != null) {
            changes.merge(previousBidder, previousBid, Math::addExact);
        }
        if (!EconomyService.applyDeltas(bidder.serverLevel(), changes)) {
            return false;
        }
        if (!property.placeAuctionBid(bidder.getUUID(), bidCents, System.currentTimeMillis())) {
            reverse(bidder.serverLevel(), changes);
            return false;
        }
        data.setDirty();
        notify(bidder.serverLevel(), property.owner(),
                Component.translatable("economy.cityregions_realestate.auction_bid_received", property.id()));
        if (previousBidder != null) {
            notify(bidder.serverLevel(), previousBidder,
                    Component.translatable("economy.cityregions_realestate.auction_outbid", property.id()));
        }
        return true;
    }

    public static boolean cancelListing(ServerPlayer owner, String propertyId) {
        RegionData data = RegionData.get(owner.serverLevel());
        Region property = data.region(propertyId);
        if (property == null || !property.owner().equals(owner.getUUID())
                || property.saleMode() == Region.SaleMode.NONE) {
            return false;
        }
        UUID bidder = property.auctionBidder();
        long bid = bidder == null ? 0 : property.salePriceCents();
        if (bid > 0 && !EconomyService.applyDeltas(owner.serverLevel(), Map.of(bidder, bid))) {
            return false;
        }
        property.clearSaleListing();
        data.setDirty();
        return true;
    }

    public static void tick(ServerLevel level) {
        RegionData data = RegionData.get(level);
        long now = System.currentTimeMillis();
        for (Region property : data.regions()) {
            if (property.type() != Region.Type.PROPERTY) {
                continue;
            }
            if (property.marketplaceRentListed() && now >= property.marketplaceRentExpiresAt()) {
                property.setMarketplaceRentListed(false, 0);
                data.setDirty();
            }
            if (property.saleMode() == Region.SaleMode.NONE
                    || property.saleMode() == Region.SaleMode.LOCAL_DIRECT
                    || now < property.saleExpiresAt()) {
                continue;
            }
            if (property.saleMode() == Region.SaleMode.AUCTION && property.auctionBidder() != null) {
                UUID winner = property.auctionBidder();
                if (!completeSale(level, data, property, winner, true)) {
                    continue;
                }
            } else {
                property.clearSaleListing();
                data.setDirty();
            }
        }
    }

    private static boolean completeSale(
            ServerLevel level,
            RegionData data,
            Region property,
            UUID buyer,
            boolean auctionEscrowed
    ) {
        Region city = cityFor(data, property);
        if (city == null) {
            return false;
        }
        UUID seller = property.owner();
        long price = property.salePriceCents();
        long tax = percentage(price, city.saleTaxBasisPoints());
        long commission = property.saleMode() == Region.SaleMode.MARKET_DIRECT
                || property.saleMode() == Region.SaleMode.AUCTION
                ? percentage(price, city.marketSaleCommissionBasisPoints())
                : 0;
        long refund = rentalRefund(property, System.currentTimeMillis());
        long treasuryCredit;
        long sellerProceeds;
        try {
            treasuryCredit = Math.addExact(tax, commission);
            sellerProceeds = Math.subtractExact(Math.subtractExact(price, treasuryCredit), refund);
        } catch (ArithmeticException exception) {
            return false;
        }
        if (!data.canCreditCityTreasury(city.id(), treasuryCredit)) {
            return false;
        }
        Map<UUID, Long> changes = new HashMap<>();
        if (!auctionEscrowed) {
            changes.merge(buyer, -price, Math::addExact);
        }
        changes.merge(seller, sellerProceeds, Math::addExact);
        if (refund > 0 && property.tenant() != null) {
            changes.merge(property.tenant(), refund, Math::addExact);
        }
        if (!EconomyService.applyDeltas(level, changes)) {
            return false;
        }
        UUID tenant = property.tenant();
        if (tenant != null && !data.beginRentalRollback(property.id(), seller)) {
            reverse(level, changes);
            return false;
        }
        if (!data.creditCityTreasury(city.id(), treasuryCredit)) {
            reverse(level, changes);
            return false;
        }
        property.transferOwnershipFromSale(buyer);
        data.setDirty();
        notify(level, buyer,
                Component.translatable("economy.cityregions_realestate.sale_completed", property.id()));
        notify(level, seller,
                Component.translatable("economy.cityregions_realestate.sale_completed", property.id()));
        if (tenant != null) {
            notify(level, tenant,
                    Component.translatable("economy.cityregions_realestate.rent_refunded", property.id(), refund / 100.0));
        }
        return true;
    }

    private static long rentalRefund(Region property, long nowMillis) {
        long rentPeriodMillis = property.activeRentalPeriodMillis();
        if (property.tenant() == null || property.rentPriceCents() <= 0
                || property.nextPaymentAt() <= 0 || rentPeriodMillis <= 0) {
            return 0;
        }
        long remaining = Math.min(rentPeriodMillis, Math.max(0, property.nextPaymentAt() - nowMillis));
        return BigInteger.valueOf(property.rentPriceCents())
                .multiply(BigInteger.valueOf(remaining))
                .divide(BigInteger.valueOf(rentPeriodMillis))
                .longValueExact();
    }

    private static Region cityFor(RegionData data, Region property) {
        Region city = data.region(property.parentCityId());
        return city != null && city.type() == Region.Type.CITY ? city : null;
    }

    private static long percentage(long amountCents, long basisPoints) {
        return (amountCents * basisPoints + 5_000) / 10_000;
    }

    private static boolean hasBalanceForFee(ServerPlayer player, long fee) {
        return fee <= 0 || EconomyService.balanceCents(player.serverLevel(), player.getUUID())
                .filter(balance -> balance >= fee)
                .isPresent();
    }

    private static void refund(ServerLevel level, UUID player, long amountCents) {
        if (amountCents > 0 && !EconomyService.applyDeltas(level, Map.of(player, amountCents))) {
            throw new IllegalStateException("Could not refund a failed property transaction");
        }
    }

    private static void reverse(ServerLevel level, Map<UUID, Long> changes) {
        Map<UUID, Long> reverse = new HashMap<>();
        changes.forEach((player, delta) -> reverse.put(player, Math.negateExact(delta)));
        if (!EconomyService.applyDeltas(level, reverse)) {
            throw new IllegalStateException("Could not roll back a failed property transaction");
        }
    }

    private static void notify(ServerLevel level, UUID player, Component message) {
        ServerPlayer recipient = level.getServer().getPlayerList().getPlayer(player);
        if (recipient != null) {
            recipient.sendSystemMessage(message);
        }
    }
}
