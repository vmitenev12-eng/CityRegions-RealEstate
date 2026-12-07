package com.cityregions.realestate.region;

import net.minecraft.core.Direction;

import java.util.ArrayList;
import java.util.List;

public record MicroBox(int minX, int minY, int minZ, int maxX, int maxY, int maxZ, int gridCount) {
    public boolean isSingleSixteenthCube() {
        if (gridCount < 16 || gridCount % 16 != 0) {
            return false;
        }
        int sideLength = gridCount / 16;
        return isValidAxis(minX, maxX, sideLength)
                && isValidAxis(minY, maxY, sideLength)
                && isValidAxis(minZ, maxZ, sideLength);
    }

    /**
     * A layer lying against a block face: the box is at most one sixteenth of a block thick along at
     * least one axis (so a finer 1/32 grid plate qualifies too) and flush with the block boundary on that axis. It may be
     * any size along the other axes, so wall plates qualify, not only single cubes.
     */
    public boolean isBoundaryLayer() {
        return !boundaryFaces().isEmpty();
    }

    public List<Direction> boundaryFaces() {
        if (gridCount < 16 || gridCount % 16 != 0) {
            return List.of();
        }
        int side = gridCount / 16;
        if (!inside(minX, maxX) || !inside(minY, maxY) || !inside(minZ, maxZ)) {
            return List.of();
        }

        List<Direction> faces = new ArrayList<>(3);
        if (maxX - minX <= side) {
            if (minX == 0) {
                faces.add(Direction.WEST);
            }
            if (maxX == gridCount) {
                faces.add(Direction.EAST);
            }
        }
        if (maxY - minY <= side) {
            if (minY == 0) {
                faces.add(Direction.DOWN);
            }
            if (maxY == gridCount) {
                faces.add(Direction.UP);
            }
        }
        if (maxZ - minZ <= side) {
            if (minZ == 0) {
                faces.add(Direction.NORTH);
            }
            if (maxZ == gridCount) {
                faces.add(Direction.SOUTH);
            }
        }
        return faces;
    }

    private boolean inside(int min, int max) {
        return min >= 0 && max <= gridCount && max > min;
    }

    private boolean isValidAxis(int min, int max, int sideLength) {
        return min >= 0 && max <= gridCount && max - min == sideLength;
    }
}
