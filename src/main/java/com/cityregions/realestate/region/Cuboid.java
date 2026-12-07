package com.cityregions.realestate.region;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;

public record Cuboid(int minX, int minY, int minZ, int maxX, int maxY, int maxZ) {
    public static Cuboid between(BlockPos first, BlockPos second) {
        return new Cuboid(
                Math.min(first.getX(), second.getX()),
                Math.min(first.getY(), second.getY()),
                Math.min(first.getZ(), second.getZ()),
                Math.max(first.getX(), second.getX()),
                Math.max(first.getY(), second.getY()),
                Math.max(first.getZ(), second.getZ())
        );
    }

    /** The same box grown by the given number of blocks to the north, south, west and east. */
    public Cuboid inflatedHorizontally(int blocks) {
        return new Cuboid(minX - blocks, minY, minZ - blocks, maxX + blocks, maxY, maxZ + blocks);
    }

    public boolean contains(BlockPos pos) {
        return pos.getX() >= minX && pos.getX() <= maxX
                && pos.getY() >= minY && pos.getY() <= maxY
                && pos.getZ() >= minZ && pos.getZ() <= maxZ;
    }

    public boolean contains(Cuboid other) {
        return other.minX >= minX && other.maxX <= maxX
                && other.minY >= minY && other.maxY <= maxY
                && other.minZ >= minZ && other.maxZ <= maxZ;
    }

    public boolean intersects(Cuboid other) {
        return minX <= other.maxX && maxX >= other.minX
                && minY <= other.maxY && maxY >= other.minY
                && minZ <= other.maxZ && maxZ >= other.minZ;
    }

    /** True when every block of this cuboid lies in at least one of the given zones. */
    public boolean isCoveredBy(java.util.List<Cuboid> zones) {
        java.util.List<Cuboid> remaining = new java.util.ArrayList<>();
        remaining.add(this);
        for (Cuboid zone : zones) {
            java.util.List<Cuboid> next = new java.util.ArrayList<>();
            for (Cuboid piece : remaining) {
                piece.subtract(zone, next);
            }
            remaining = next;
            if (remaining.isEmpty()) {
                return true;
            }
        }
        return false;
    }

    private void subtract(Cuboid cut, java.util.List<Cuboid> result) {
        if (!intersects(cut)) {
            result.add(this);
            return;
        }
        int x1 = Math.max(minX, cut.minX);
        int x2 = Math.min(maxX, cut.maxX);
        int y1 = Math.max(minY, cut.minY);
        int y2 = Math.min(maxY, cut.maxY);
        if (minX < x1) result.add(new Cuboid(minX, minY, minZ, x1 - 1, maxY, maxZ));
        if (maxX > x2) result.add(new Cuboid(x2 + 1, minY, minZ, maxX, maxY, maxZ));
        if (minY < y1) result.add(new Cuboid(x1, minY, minZ, x2, y1 - 1, maxZ));
        if (maxY > y2) result.add(new Cuboid(x1, y2 + 1, minZ, x2, maxY, maxZ));
        if (minZ < cut.minZ) result.add(new Cuboid(x1, y1, minZ, x2, y2, cut.minZ - 1));
        if (maxZ > cut.maxZ) result.add(new Cuboid(x1, y1, cut.maxZ + 1, x2, y2, maxZ));
    }

    public CompoundTag save() {
        CompoundTag tag = new CompoundTag();
        tag.putInt("minX", minX);
        tag.putInt("minY", minY);
        tag.putInt("minZ", minZ);
        tag.putInt("maxX", maxX);
        tag.putInt("maxY", maxY);
        tag.putInt("maxZ", maxZ);
        return tag;
    }

    public static Cuboid load(CompoundTag tag) {
        return new Cuboid(
                tag.getInt("minX"),
                tag.getInt("minY"),
                tag.getInt("minZ"),
                tag.getInt("maxX"),
                tag.getInt("maxY"),
                tag.getInt("maxZ")
        );
    }
}
