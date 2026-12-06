package com.cityregions.realestate.region;

import net.minecraft.core.Direction;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MicroBoxTest {
    @Test
    void acceptsOneSixteenthCubeAndReportsTouchedBoundaryFaces() {
        MicroBox box = new MicroBox(0, 3, 5, 1, 4, 6, 16);

        assertTrue(box.isSingleSixteenthCube());
        assertEquals(List.of(Direction.WEST), box.boundaryFaces());
    }

    @Test
    void rejectsLargerBoxesAndCoordinatesOutsideTheBlock() {
        assertFalse(new MicroBox(0, 0, 0, 2, 1, 1, 16).isSingleSixteenthCube());
        assertFalse(new MicroBox(16, 0, 0, 17, 1, 1, 16).isSingleSixteenthCube());
        assertFalse(new MicroBox(0, 0, 0, 1, 1, 1, 8).isSingleSixteenthCube());
        assertFalse(new MicroBox(0, 0, 0, 1, 2, 1, 16).isSingleSixteenthCube());
    }

    @Test
    void supportsHigherLittleTilesGrids() {
        assertTrue(new MicroBox(0, 12, 31, 4, 16, 35, 64).isSingleSixteenthCube());
        assertEquals(
                List.of(Direction.EAST),
                new MicroBox(60, 12, 31, 64, 16, 35, 64).boundaryFaces()
        );
    }

    @Test
    void acceptsWallPlatesOneSixteenthThick() {
        MicroBox wall = new MicroBox(0, 0, 0, 1, 16, 16, 16);

        assertTrue(wall.isBoundaryLayer());
        assertEquals(List.of(Direction.WEST), wall.boundaryFaces());
        assertFalse(new MicroBox(1, 0, 0, 2, 16, 16, 16).isBoundaryLayer());
        assertFalse(new MicroBox(0, 0, 0, 2, 16, 16, 16).isBoundaryLayer());
    }

    @Test
    void finerGridPlatesAtMostOneSixteenthThickQualify() {
        MicroBox thin = new MicroBox(0, 13, 2, 1, 27, 13, 32);

        assertTrue(thin.isBoundaryLayer());
        assertEquals(List.of(Direction.WEST), thin.boundaryFaces());
        assertTrue(new MicroBox(0, 13, 2, 2, 27, 13, 32).isBoundaryLayer());
        assertFalse(new MicroBox(0, 13, 2, 3, 27, 13, 32).isBoundaryLayer());
    }
}
