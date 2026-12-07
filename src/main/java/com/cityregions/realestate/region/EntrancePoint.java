package com.cityregions.realestate.region;

import java.util.List;

/**
 * Where people walk into an entrance: the middle of the face by which the entrance sticks out of its
 * house furthest, or the middle of the entrance when it does not stick out at all.
 */
public record EntrancePoint(int x, int y, int z) {
    public static EntrancePoint of(List<Cuboid> entranceZones, List<Cuboid> houseZones) {
        Cuboid entrance = bounds(entranceZones);
        Cuboid house = bounds(houseZones);
        int west = house.minX() - entrance.minX();
        int east = entrance.maxX() - house.maxX();
        int north = house.minZ() - entrance.minZ();
        int south = entrance.maxZ() - house.maxZ();
        int best = Math.max(Math.max(west, east), Math.max(north, south));
        int centerX = (entrance.minX() + entrance.maxX()) / 2;
        int centerZ = (entrance.minZ() + entrance.maxZ()) / 2;
        int y = entrance.minY();
        if (best <= 0) {
            return new EntrancePoint(centerX, y, centerZ);
        }
        if (best == west) {
            return new EntrancePoint(entrance.minX(), y, centerZ);
        }
        if (best == east) {
            return new EntrancePoint(entrance.maxX(), y, centerZ);
        }
        return best == north
                ? new EntrancePoint(centerX, y, entrance.minZ())
                : new EntrancePoint(centerX, y, entrance.maxZ());
    }

    private static Cuboid bounds(List<Cuboid> zones) {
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
