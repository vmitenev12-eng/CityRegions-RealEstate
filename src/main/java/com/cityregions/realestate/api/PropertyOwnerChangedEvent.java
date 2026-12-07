package com.cityregions.realestate.api;

import net.minecraftforge.eventbus.api.Event;

import java.util.UUID;

/**
 * Posted on the Forge event bus (server side) after a house, entrance, premises or room was sold or its
 * owner was changed by an operator. Other mods use it to reset what the previous owner set up there,
 * for example the owner of a router or a PC.
 */
public class PropertyOwnerChangedEvent extends Event {
    private final String regionId;
    private final String dimension;
    private final UUID previousOwner;
    private final UUID newOwner;

    public PropertyOwnerChangedEvent(String regionId, String dimension, UUID previousOwner, UUID newOwner) {
        this.regionId = regionId;
        this.dimension = dimension;
        this.previousOwner = previousOwner;
        this.newOwner = newOwner;
    }

    public String regionId() {
        return regionId;
    }

    public String dimension() {
        return dimension;
    }

    public UUID previousOwner() {
        return previousOwner;
    }

    public UUID newOwner() {
        return newOwner;
    }
}
