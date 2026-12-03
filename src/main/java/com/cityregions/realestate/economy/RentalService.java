package com.cityregions.realestate.economy;

import com.cityregions.realestate.region.Region;
import com.cityregions.realestate.region.RegionData;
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
        if (property == null || !data.applyForRental(propertyId, applicant.getUUID())) {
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
        if (property == null || property.type() != Region.Type.PROPERTY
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
        if (property.isBlacklisted(applicantId)) {
            return false;
        }
        Region city = data.region(property.parentCityId());
        if (city == null || city.type() != Region.Type.CITY || city.isBlacklisted(applicantId)) {
            return false;
        }
        if (!collectPeriod(owner.serverLevel(), data, property, applicantId)) {
            return false;
        }
        if (!data.approveRental(propertyId, owner.getUUID(), applicantId, System.currentTimeMillis())) {
            refundPeriod(owner.serverLevel(), data, property, applicantId);
            return false;
        }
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
        if (!data.beginRentalRollback(propertyId, actor.getUUID())) {
            return false;
        }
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
            if (property.type() != Region.Type.PROPERTY || property.tenant() == null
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
            if (collectPeriod(level, data, property, tenant)) {
                property.markPaymentReceived(property.nextPaymentAt() + data.rentPeriodMillis());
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

    private static boolean collectPeriod(
            ServerLevel level,
            RegionData data,
            Region property,
            UUID tenant
    ) {
        long rent = property.rentPriceCents();
        if (rent <= 0) {
            return false;
        }
        Region city = data.region(property.parentCityId());
        if (city == null || city.type() != Region.Type.CITY) {
            return false;
        }
        long tax = (rent * city.taxBasisPoints() + 5_000) / 10_000;
        Map<UUID, Long> changes = new HashMap<>();
        changes.merge(tenant, -rent, Math::addExact);
        changes.merge(property.owner(), rent - tax, Math::addExact);
        if (tax > 0) {
            changes.merge(city.owner(), tax, Math::addExact);
        }
        return EconomyService.applyDeltas(level, changes);
    }

    private static void refundPeriod(
            ServerLevel level,
            RegionData data,
            Region property,
            UUID tenant
    ) {
        long rent = property.rentPriceCents();
        Region city = data.region(property.parentCityId());
        if (rent <= 0 || city == null) {
            return;
        }
        long tax = (rent * city.taxBasisPoints() + 5_000) / 10_000;
        Map<UUID, Long> changes = new HashMap<>();
        changes.merge(tenant, rent, Math::addExact);
        changes.merge(property.owner(), -(rent - tax), Math::addExact);
        if (tax > 0) {
            changes.merge(city.owner(), -tax, Math::addExact);
        }
        if (!EconomyService.applyDeltas(level, changes)) {
            throw new IllegalStateException("Could not refund a failed rental payment");
        }
    }

    private static void expire(ServerLevel level, RegionData data, Region property) {
        UUID tenant = property.tenant();
        UUID owner = property.owner();
        if (!data.beginRentalRollback(property.id(), owner)) {
            throw new IllegalStateException("Could not end expired rental " + property.id());
        }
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
