package com.cityregions.realestate.economy;

import com.cityregions.realestate.region.Region;
import com.cityregions.realestate.region.RegionData;
import com.cityregions.realestate.item.TradeSignItem;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

public final class RentalService {
    private static final long RETRY_INTERVAL_MILLIS = 60L * 60 * 1_000;

    private RentalService() {
    }

    public static boolean apply(ServerPlayer applicant, String propertyId) {
        RegionData data = RegionData.get(applicant.serverLevel());
        Region property = data.region(propertyId);
        if (property == null) {
            return false;
        }
        boolean viaMarketplace = property.marketplaceRentListed()
                && System.currentTimeMillis() < property.marketplaceRentExpiresAt();
        if (!viaMarketplace && property.distanceSqTo(applicant.getX(), applicant.getY(), applicant.getZ())
                > PropertyTradeService.DIRECT_DEAL_RADIUS_SQ) {
            applicant.sendSystemMessage(Component.translatable("economy.cityregions_realestate.direct_too_far"));
            return false;
        }
        if (!data.applyForRental(propertyId, applicant.getUUID())) {
            return false;
        }
        notify(applicant.serverLevel(), property.owner(),
                Component.translatable("economy.cityregions_realestate.rental_application", applicant.getGameProfile().getName(), propertyId));
        return true;
    }

    public static boolean decide(
            ServerPlayer owner,
            String propertyId,
            UUID applicantId,
            boolean accepted
    ) {
        RegionData data = RegionData.get(owner.serverLevel());
        Region property = data.region(propertyId);
        if (property == null || property.type() == Region.Type.CITY
                || !property.owner().equals(owner.getUUID())
                || !property.rentalApplicants().contains(applicantId)
                || property.tenant() != null || property.rollingBack()) {
            return false;
        }
        if (!accepted) {
            boolean rejected = data.rejectRental(propertyId, owner.getUUID(), applicantId);
            if (rejected) {
                notify(owner.serverLevel(), applicantId,
                        Component.translatable("economy.cityregions_realestate.rental_rejected", propertyId));
            }
            return rejected;
        }
        if (property.isBlacklisted(applicantId) || !data.isFreeForDeal(property)) {
            return false;
        }
        Region city = data.region(property.parentCityId());
        if (city == null || city.type() != Region.Type.CITY || city.isBlacklisted(applicantId)) {
            return false;
        }
        if (!collectPeriod(owner.serverLevel(), data, property, applicantId, property.marketplaceRentListed())) {
            return false;
        }
        if (!data.approveRental(propertyId, owner.getUUID(), applicantId, System.currentTimeMillis())) {
            refundPeriod(owner.serverLevel(), data, property, applicantId, property.marketplaceRentListed());
            return false;
        }
        TradeSignItem.removeSigns(owner.serverLevel(), data, property);
        notify(owner.serverLevel(), applicantId,
                Component.translatable("economy.cityregions_realestate.rental_accepted", propertyId));
        return true;
    }

    public static boolean end(ServerPlayer actor, String propertyId) {
        RegionData data = RegionData.get(actor.serverLevel());
        Region property = data.region(propertyId);
        if (property == null || property.tenant() == null) {
            return false;
        }
        UUID tenant = property.tenant();
        UUID owner = property.owner();
        if (!(owner.equals(actor.getUUID()) || tenant.equals(actor.getUUID()))) {
            return false;
        }
        if (!refundUnusedPeriod(actor.serverLevel(), data, property, tenant)) {
            actor.sendSystemMessage(Component.translatable("economy.cityregions_realestate.rental_refund_failed"));
            return false;
        }
        if (!data.beginRentalRollback(propertyId, actor.getUUID())) {
            return false;
        }
        com.cityregions.realestate.api.ApiEvents.rentalEnded(property, owner, tenant);
        TradeSignItem.refreshRegion(actor.serverLevel(), data, property);
        notify(actor.serverLevel(), tenant,
                Component.translatable("economy.cityregions_realestate.rental_ended", propertyId));
        if (!tenant.equals(owner)) {
            notify(actor.serverLevel(), owner,
                    Component.translatable("economy.cityregions_realestate.rental_ended", propertyId));
        }
        return true;
    }

    public static void tick(ServerLevel level) {
        RegionData data = RegionData.get(level);
        long now = System.currentTimeMillis();
        for (Region property : data.regions()) {
            if (property.type() == Region.Type.CITY || property.tenant() == null
                    || property.rollingBack()) {
                continue;
            }
            UUID tenant = property.tenant();
            if (!property.paymentWarningSent()
                    && now >= property.nextPaymentAt() - data.warningMillis()) {
                ServerPlayer onlineTenant = level.getServer().getPlayerList().getPlayer(tenant);
                if (onlineTenant != null) {
                    onlineTenant.sendSystemMessage(Component.translatable(
                            "economy.cityregions_realestate.payment_warning",
                            property.id(),
                            Math.max(0, property.rentPriceCents()) / 100.0
                    ));
                    property.markPaymentWarningSent();
                    data.setDirty();
                }
            }
            if (now < property.nextPaymentAt()) {
                continue;
            }
            if (property.graceDeadlineAt() > 0) {
                if (now >= property.graceDeadlineAt()) {
                    expire(level, data, property);
                    continue;
                }
                if (now < property.nextPaymentRetryAt()) {
                    continue;
                }
            }
            if (collectPeriod(level, data, property, tenant, false)) {
                property.markPaymentReceived(property.nextPaymentAt() + property.activeRentalPeriodMillis());
                data.setDirty();
                notify(level, tenant,
                        Component.translatable("economy.cityregions_realestate.rent_paid", property.id()));
                notify(level, property.owner(),
                        Component.translatable("economy.cityregions_realestate.rent_received", property.id()));
                continue;
            }
            if (property.graceDeadlineAt() == 0) {
                long deadline = property.nextPaymentAt() + data.graceMillis();
                property.markPaymentOverdue(deadline, now + RETRY_INTERVAL_MILLIS);
                data.setDirty();
                notify(level, tenant,
                        Component.translatable("economy.cityregions_realestate.payment_overdue", property.id()));
                notify(level, property.owner(),
                        Component.translatable("economy.cityregions_realestate.tenant_payment_overdue", property.id()));
            } else {
                property.markPaymentOverdue(property.graceDeadlineAt(), now + RETRY_INTERVAL_MILLIS);
                data.setDirty();
            }
        }
    }

    /** Tax and marketplace commission on one rent payment; the city owner is exempt, everyone else pays. */
    private static long rentCharges(Region city, Region property, long rent, boolean marketplaceCommission) {
        if (city.owner().equals(property.owner())) {
            return 0;
        }
        long rentTax = (rent * city.taxBasisPoints() + 5_000) / 10_000;
        long marketFee = marketplaceCommission
                ? (rent * city.marketRentCommissionBasisPoints() + 5_000) / 10_000
                : 0;
        return Math.addExact(rentTax, marketFee);
    }

    /**
     * Gives the tenant back the unused part of the paid period (tax is returned from the treasury,
     * the rest from the owner). Marketplace commission is not returned. False when it cannot be paid.
     */
    private static boolean refundUnusedPeriod(ServerLevel level, RegionData data, Region property, UUID tenant) {
        long period = property.activeRentalPeriodMillis();
        long rent = property.rentPriceCents();
        long remaining = property.nextPaymentAt() - System.currentTimeMillis();
        if (property.graceDeadlineAt() > 0 || period <= 0 || rent <= 0 || remaining <= 0) {
            return true;
        }
        remaining = Math.min(remaining, period);
        long refund = java.math.BigInteger.valueOf(rent)
                .multiply(java.math.BigInteger.valueOf(remaining))
                .divide(java.math.BigInteger.valueOf(period))
                .longValueExact();
        if (refund <= 0) {
            return true;
        }
        Region city = data.region(property.parentCityId());
        long tax = city == null ? 0 : rentCharges(city, property, refund, false);
        Map<UUID, Long> changes = new HashMap<>();
        changes.merge(tenant, refund, Math::addExact);
        changes.merge(property.owner(), -(refund - tax), Math::addExact);
        if (tax > 0 && !data.canWithdrawCityTreasury(city.id(), city.owner(), tax)) {
            return false;
        }
        if (!EconomyService.applyDeltas(level, changes)) {
            return false;
        }
        if (tax > 0 && !data.withdrawCityTreasury(city.id(), city.owner(), tax)) {
            Map<UUID, Long> reversal = new HashMap<>();
            changes.forEach((player, delta) -> reversal.put(player, Math.negateExact(delta)));
            EconomyService.applyDeltas(level, reversal);
            return false;
        }
        notify(level, tenant, Component.translatable(
                "economy.cityregions_realestate.rental_refund", refund / 100.0));
        return true;
    }

    private static boolean collectPeriod(
            ServerLevel level,
            RegionData data,
            Region property,
            UUID tenant,
            boolean marketplaceCommission
    ) {
        long rent = property.rentPriceCents();
        if (rent <= 0) {
            return false;
        }
        Region city = data.region(property.parentCityId());
        if (city == null || city.type() != Region.Type.CITY) {
            return false;
        }
        long tax = rentCharges(city, property, rent, marketplaceCommission);
        if (tax > 0 && !data.canCreditCityTreasury(city.id(), tax)) {
            return false;
        }
        Map<UUID, Long> changes = new HashMap<>();
        changes.merge(tenant, -rent, Math::addExact);
        changes.merge(property.owner(), rent - tax, Math::addExact);
        if (!EconomyService.applyDeltas(level, changes)) {
            return false;
        }
        if (tax > 0 && !data.creditCityTreasury(city.id(), tax)) {
            Map<UUID, Long> reversal = new HashMap<>();
            changes.forEach((player, delta) -> reversal.put(player, Math.negateExact(delta)));
            if (!EconomyService.applyDeltas(level, reversal)) {
                throw new IllegalStateException("Could not reverse a failed rental transaction");
            }
            return false;
        }
        return true;
    }

    private static void refundPeriod(
            ServerLevel level,
            RegionData data,
            Region property,
            UUID tenant,
            boolean marketplaceCommission
    ) {
        long rent = property.rentPriceCents();
        Region city = data.region(property.parentCityId());
        if (rent <= 0 || city == null) {
            return;
        }
        long tax = rentCharges(city, property, rent, marketplaceCommission);
        Map<UUID, Long> changes = new HashMap<>();
        changes.merge(tenant, rent, Math::addExact);
        changes.merge(property.owner(), -(rent - tax), Math::addExact);
        if (tax > 0 && !data.canWithdrawCityTreasury(city.id(), city.owner(), tax)) {
            throw new IllegalStateException("Could not reverse a rental tax transfer");
        }
        if (tax > 0 && !data.withdrawCityTreasury(city.id(), city.owner(), tax)) {
            throw new IllegalStateException("Could not reverse a rental tax transfer");
        }
        if (!EconomyService.applyDeltas(level, changes)) {
            if (tax > 0 && !data.creditCityTreasury(city.id(), tax)) {
                throw new IllegalStateException("Could not restore a rental tax transfer");
            }
            throw new IllegalStateException("Could not refund a failed rental payment");
        }
    }

    private static void expire(ServerLevel level, RegionData data, Region property) {
        UUID tenant = property.tenant();
        UUID owner = property.owner();
        if (!data.beginRentalRollback(property.id(), owner)) {
            throw new IllegalStateException("Could not end expired rental " + property.id());
        }
        com.cityregions.realestate.api.ApiEvents.rentalEnded(property, owner, tenant);
        TradeSignItem.refreshRegion(level, data, property);
        notify(level, tenant,
                Component.translatable("economy.cityregions_realestate.rental_expired", property.id()));
        notify(level, owner,
                Component.translatable("economy.cityregions_realestate.rental_expired", property.id()));
    }

    private static void notify(ServerLevel level, UUID recipient, Component message) {
        ServerPlayer player = level.getServer().getPlayerList().getPlayer(recipient);
        if (player != null) {
            player.sendSystemMessage(message);
        }
    }
}
