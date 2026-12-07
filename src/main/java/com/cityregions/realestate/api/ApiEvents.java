package com.cityregions.realestate.api;

import com.cityregions.realestate.region.Region;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.common.MinecraftForge;

import java.util.UUID;

/** Posts the API events; kept in one place so that every code path reports changes the same way. */
public final class ApiEvents {
    private ApiEvents() {
    }

    public static void ownerChanged(ServerLevel level, Region region, UUID previousOwner, UUID newOwner) {
        if (!previousOwner.equals(newOwner)) {
            MinecraftForge.EVENT_BUS.post(new PropertyOwnerChangedEvent(
                    region.id(), region.dimension(), previousOwner, newOwner));
        }
    }

    public static void rentalEnded(Region region, UUID owner, UUID tenant) {
        MinecraftForge.EVENT_BUS.post(new RentalEndedEvent(
                region.id(), region.dimension(), owner, tenant, region.keepRenovation()));
    }
}
