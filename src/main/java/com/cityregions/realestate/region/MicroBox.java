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

    public List<Direction> boundaryFaces() {
        if (!isSingleSixteenthCube()) {
            return List.of();
        }

        List<Direction> faces = new ArrayList<>(3);
        if (minX == 0) {
            faces.add(Direction.WEST);
        }
        if (maxX == gridCount) {
            faces.add(Direction.EAST);
        }
        if (minY == 0) {
            faces.add(Direction.DOWN);
        }
        if (maxY == gridCount) {
            faces.add(Direction.UP);
        }
        if (minZ == 0) {
            faces.add(Direction.NORTH);
        }
        if (maxZ == gridCount) {
            faces.add(Direction.SOUTH);
        }
        return faces;
    }

    private boolean isValidAxis(int min, int max, int sideLength) {
        return min >= 0 && max <= gridCount && max - min == sideLength;
    }
}
