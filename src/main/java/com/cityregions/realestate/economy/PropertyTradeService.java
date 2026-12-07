package com.cityregions.realestate.economy;

import com.cityregions.realestate.region.Region;
import com.cityregions.realestate.region.RegionData;
import com.cityregions.realestate.item.TradeSignItem;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.math.BigInteger;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public final class PropertyTradeService {
    private static final long MAX_PRICE_CENTS = 1_000_000_000_000L;
    private static final long MAX_MARKET_LISTING_MILLIS = 14L * 24 * 60 * 60 * 1_000;
    private static final long LISTING_FEE_BASIS_POINTS = 50;
    private static final long AUCTION_FEE_BASIS_POINTS = 100;
    /** Non-refundable participation fee charged with every auction bid, paid into the city treasury. */
    public static final long AUCTION_BID_FEE_CENTS = 50_000;
    /** Direct offers (sign only) are visible and usable within this distance of the premises. */
    public static final double DIRECT_DEAL_RADIUS_SQ = 10.0 * 10.0;

    private PropertyTradeService() {
    }

    public static boolean listForSale(
            ServerPlayer seller,
            String propertyId,
            Region.SaleMode mode,
            long priceCents,
            long auctionStepMillis
    ) {
        return configureSaleListings(
                seller,
                propertyId,
                mode == Region.SaleMode.LOCAL_DIRECT,
                mode == Region.SaleMode.MARKET_DIRECT,
                mode == Region.SaleMode.AUCTION,
                priceCents,
                auctionStepMillis
        );
    }

    public static boolean configureSaleListings(
            ServerPlayer seller,
            String propertyId,
            boolean local,
            boolean marketplace,
            boolean auction,
            long priceCents,
            long auctionStepMillis
    ) {
        RegionData data = RegionData.get(seller.serverLevel());
        Region property = data.region(propertyId);
        if (property == null || property.type() == Region.Type.CITY
                || !property.owner().equals(seller.getUUID())
                || property.tenant() != null || property.rollingBack()
                || !data.isFreeForDeal(property)
                || (!local && !marketplace && !auction)
                || priceCents <= 0 || priceCents > MAX_PRICE_CENTS) {
            return false;
        }
        Region city = cityFor(data, property);
        if (city == null) {
            return false;
        }
        if (local && property.tradeSignPositions().isEmpty()) {
            seller.sendSystemMessage(Component.translatable("economy.cityregions_realestate.direct_requires_sign"));
            return false;
        }
        // Direct and marketplace offers share one price; an offer added later keeps the price already set.
        long dealPrice = !auction && property.directSalePriceCents() > 0
                ? property.directSalePriceCents() : priceCents;
        long fee = city.owner().equals(seller.getUUID()) ? 0
                : (marketplace ? percentage(dealPrice, LISTING_FEE_BASIS_POINTS) : 0)
                + (auction ? percentage(priceCents, AUCTION_FEE_BASIS_POINTS) : 0);
        if (!data.canCreditCityTreasury(city.id(), fee)
                || !hasBalanceForFee(seller, fee)
                || !property.configureSaleListings(
                        local,
                        marketplace,
                        auction,
                        priceCents,
                        System.currentTimeMillis(),
                        auctionStepMillis
                )) {
            return false;
        }
        if (fee > 0) {
            if (!EconomyService.applyDeltas(seller.serverLevel(), Map.of(seller.getUUID(), -fee))) {
                undoListing(property, local, marketplace, auction);
                return false;
            }
            if (!data.creditCityTreasury(city.id(), fee)) {
                refund(seller.serverLevel(), seller.getUUID(), fee);
                undoListing(property, local, marketplace, auction);
                return false;
            }
        }
        data.setDirty();
        TradeSignItem.refreshRegion(seller.serverLevel(), data, property);
        return true;
    }

    private static void undoListing(Region property, boolean local, boolean marketplace, boolean auction) {
        if (auction) {
            property.clearSaleListing();
            return;
        }
        if (local) {
            property.disableLocalSale();
        }
        if (marketplace) {
            property.disableMarketSale();
        }
    }

    public static boolean setMarketplaceRentListing(ServerPlayer seller, String propertyId, boolean listed) {
        RegionData data = RegionData.get(seller.serverLevel());
        Region property = data.region(propertyId);
        if (property == null || property.type() == Region.Type.CITY
                || !property.owner().equals(seller.getUUID())
                || property.tenant() != null || property.rollingBack()) {
            return false;
        }
        if (!listed) {
            if (!property.setMarketplaceRentListed(false, 0)) {
                return false;
            }
            data.setDirty();
            TradeSignItem.refreshRegion(seller.serverLevel(), data, property);
            return true;
        }
        if (property.marketplaceRentListed() || property.rentPriceCents() <= 0
                || !data.isFreeForDeal(property)) {
            return false;
        }
        Region city = cityFor(data, property);
        if (city == null) {
            return false;
        }
        long fee = city.owner().equals(seller.getUUID())
                ? 0 : percentage(property.rentPriceCents(), LISTING_FEE_BASIS_POINTS);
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
        TradeSignItem.refreshRegion(seller.serverLevel(), data, property);
        return true;
    }

    public static boolean buy(ServerPlayer buyer, String propertyId) {
        RegionData data = RegionData.get(buyer.serverLevel());
        Region property = data.region(propertyId);
        if (property == null || property.type() == Region.Type.CITY
                || property.owner().equals(buyer.getUUID())
                || (!property.localSaleListed() && !property.marketSaleListed())
                || property.rollingBack()) {
            return false;
        }
        if (!property.marketSaleListed()
                && property.distanceSqTo(buyer.getX(), buyer.getY(), buyer.getZ()) > DIRECT_DEAL_RADIUS_SQ) {
            buyer.sendSystemMessage(Component.translatable("economy.cityregions_realestate.direct_too_far"));
            return false;
        }
        return completeSale(
                buyer.serverLevel(),
                data,
                property,
                buyer.getUUID(),
                property.directSalePriceCents(),
                false,
                property.marketSaleListed()
        );
    }

    public static boolean bid(ServerPlayer bidder, String propertyId, long bidCents) {
        RegionData data = RegionData.get(bidder.serverLevel());
        Region property = data.region(propertyId);
        if (property == null || property.type() == Region.Type.CITY
                || !property.auctionListed()
                || property.owner().equals(bidder.getUUID())
                || bidCents <= 0 || bidCents > MAX_PRICE_CENTS
                || System.currentTimeMillis() >= property.saleExpiresAt()) {
            return false;
        }
        UUID previousBidder = property.auctionBidder();
        if (bidder.getUUID().equals(previousBidder)) {
            bidder.sendSystemMessage(Component.translatable("economy.cityregions_realestate.already_leading"));
            return false;
        }
        long previousBid = previousBidder == null ? 0 : property.auctionPriceCents();
        if (previousBidder == null && bidCents < property.auctionPriceCents()
                || previousBidder != null && bidCents <= previousBid) {
            return false;
        }
        Region city = cityFor(data, property);
        if (city == null) {
            return false;
        }
        long fee = city.owner().equals(bidder.getUUID()) ? 0 : AUCTION_BID_FEE_CENTS;
        if (!data.canCreditCityTreasury(city.id(), fee)) {
            return false;
        }
        // The whole bid is held (taken from the account) until it is outbid or the deal completes;
        // the participation fee is not returned.
        Map<UUID, Long> changes = new HashMap<>();
        changes.put(bidder.getUUID(), -Math.addExact(bidCents, fee));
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
        if (fee > 0 && !data.creditCityTreasury(city.id(), fee)) {
            reverse(bidder.serverLevel(), changes);
            throw new IllegalStateException("Could not credit an auction fee after a validated bid");
        }
        data.setDirty();
        TradeSignItem.refreshRegion(bidder.serverLevel(), data, property);
        notify(bidder.serverLevel(), property.owner(),
                Component.translatable("economy.cityregions_realestate.auction_bid_received", property.id()));
        if (previousBidder != null) {
            notify(bidder.serverLevel(), previousBidder,
                    Component.translatable("economy.cityregions_realestate.auction_outbid", property.id()));
        }
        return true;
    }

    /** channel: 0 = every listing, 1 = direct (sign), 2 = marketplace, 3 = auction. */
    public static boolean cancelListing(ServerPlayer owner, String propertyId, int channel) {
        RegionData data = RegionData.get(owner.serverLevel());
        Region property = data.region(propertyId);
        if (property == null || !property.owner().equals(owner.getUUID())
                || property.saleMode() == Region.SaleMode.NONE || channel < 0 || channel > 3) {
            return false;
        }
        if (property.auctionListed() && (channel == 0 || channel == 3)) {
            if (property.auctionBidder() != null) {
                // Bidders have paid fees and reserved money: a lot with bids runs to the end.
                owner.sendSystemMessage(Component.translatable("economy.cityregions_realestate.auction_has_bids"));
                return false;
            }
            property.clearSaleListing();
        } else if (channel == 0) {
            property.clearSaleListing();
        } else if (channel == 1 && property.localSaleListed()) {
            property.disableLocalSale();
        } else if (channel == 2 && property.marketSaleListed()) {
            property.disableMarketSale();
        } else {
            return false;
        }
        data.setDirty();
        TradeSignItem.refreshRegion(owner.serverLevel(), data, property);
        return true;
    }

    public static void tick(ServerLevel level) {
        RegionData data = RegionData.get(level);
        long now = System.currentTimeMillis();
        for (Region property : data.regions()) {
            if (property.type() == Region.Type.CITY) {
                continue;
            }
            boolean changed = false;
            if (property.marketplaceRentListed() && now >= property.marketplaceRentExpiresAt()) {
                property.setMarketplaceRentListed(false, 0);
                changed = true;
            }
            if (property.marketSaleListed() && now >= property.marketSaleExpiresAt()) {
                property.expireMarketplaceSaleListing();
                changed = true;
            }
            if (property.auctionListed() && now >= property.auctionExpiresAt()
                    && property.auctionBidder() != null) {
                UUID winner = property.auctionBidder();
                if (!completeSale(
                        level,
                        data,
                        property,
                        winner,
                        property.auctionPriceCents(),
                        true,
                        true
                )) {
                    if (changed) {
                        data.setDirty();
                        TradeSignItem.refreshRegion(level, data, property);
                    }
                    continue;
                }
                continue;
            } else if (property.auctionListed() && now >= property.auctionExpiresAt()) {
                // Nobody bid: the lot is taken down and the fees stay with the city.
                property.expireAuctionListing();
                changed = true;
            }
            if (changed) {
                data.setDirty();
                TradeSignItem.refreshRegion(level, data, property);
            }
        }
    }

    private static boolean completeSale(
            ServerLevel level,
            RegionData data,
            Region property,
            UUID buyer,
            long price,
            boolean auctionEscrowed,
            boolean marketplaceSale
    ) {
        Region city = cityFor(data, property);
        if (city == null) {
            return false;
        }
        UUID seller = property.owner();
        // The city owner trades without tax and commission; owners of buildings and premises pay them.
        boolean exempt = city.owner().equals(seller);
        long tax = exempt ? 0 : percentage(price, city.saleTaxBasisPoints());
        long commission = marketplaceSale && !exempt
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
        if (!auctionEscrowed && property.auctionListed() && property.auctionBidder() != null) {
            changes.merge(property.auctionBidder(), property.auctionPriceCents(), Math::addExact);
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
        data.transferRooms(property, seller, buyer);
        data.setDirty();
        if (tenant != null) {
            com.cityregions.realestate.api.ApiEvents.rentalEnded(property, seller, tenant);
        }
        com.cityregions.realestate.api.ApiEvents.ownerChanged(level, property, seller, buyer);
        TradeSignItem.removeSigns(level, data, property);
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
