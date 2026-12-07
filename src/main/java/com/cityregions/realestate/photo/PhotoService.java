package com.cityregions.realestate.photo;

import com.cityregions.realestate.region.Region;
import com.cityregions.realestate.region.RegionData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.storage.LevelResource;

/** Server-side access to the listing photos and their clean-up. */
public final class PhotoService {
    private PhotoService() {
    }

    public static PhotoStore store(ServerLevel level) {
        return new PhotoStore(level.getServer().getWorldPath(LevelResource.ROOT).resolve("cityregions_photos"));
    }

    public static boolean isListed(Region region) {
        return region.localSaleListed() || region.marketSaleListed() || region.auctionListed()
                || region.directRentAvailable() || region.marketplaceRentListed();
    }

    /** Photos live as long as the listing: they are dropped once the object is no longer offered. */
    public static void tick(ServerLevel level) {
        RegionData data = RegionData.get(level);
        PhotoStore store = store(level);
        boolean changed = false;
        for (Region region : data.regions()) {
            if (region.type() == Region.Type.CITY) {
                continue;
            }
            if (region.photoCount() > 0 && !isListed(region)) {
                region.setPhotoCount(0);
                changed = true;
            }
            if (region.photoCount() == 0) {
                store.removeAll(region.id());
            }
        }
        if (changed) {
            data.setDirty();
        }
    }
}
