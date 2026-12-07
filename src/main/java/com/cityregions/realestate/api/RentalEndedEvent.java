package com.cityregions.realestate.api;

import net.minecraftforge.eventbus.api.Event;

import java.util.UUID;

/**
 * Posted (server side) when a lease ends and the rollback of the tenant's changes begins. Devices the
 * tenant placed can be removed or reset by listeners; {@link #keepRenovation()} tells whether the owner
 * agreed to keep the tenant's changes.
 */
public class RentalEndedEvent extends Event {
    private final String regionId;
    private final String dimension;
    private final UUID owner;
    private final UUID tenant;
    private final boolean keepRenovation;

    public RentalEndedEvent(String regionId, String dimension, UUID owner, UUID tenant, boolean keepRenovation) {
        this.regionId = regionId;
        this.dimension = dimension;
        this.owner = owner;
        this.tenant = tenant;
        this.keepRenovation = keepRenovation;
    }

    public String regionId() {
        return regionId;
    }

    public String dimension() {
        return dimension;
    }

    public UUID owner() {
        return owner;
    }

    public UUID tenant() {
        return tenant;
    }

    public boolean keepRenovation() {
        return keepRenovation;
    }
}
