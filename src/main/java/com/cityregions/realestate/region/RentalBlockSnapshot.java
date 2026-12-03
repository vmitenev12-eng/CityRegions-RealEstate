package com.cityregions.realestate.region;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

public record RentalBlockSnapshot(BlockPos pos, CompoundTag stateTag, CompoundTag blockEntityTag) {
    public RentalBlockSnapshot {
        pos = pos.immutable();
        stateTag = stateTag.copy();
        blockEntityTag = blockEntityTag == null ? null : blockEntityTag.copy();
    }

    public CompoundTag save() {
        CompoundTag tag = NbtUtils.writeBlockPos(pos);
        tag.put("state", stateTag.copy());
        if (blockEntityTag != null) {
            tag.put("blockEntity", blockEntityTag.copy());
        }
        return tag;
    }

    public static RentalBlockSnapshot load(CompoundTag tag) {
        return new RentalBlockSnapshot(
                NbtUtils.readBlockPos(tag),
                tag.getCompound("state"),
                tag.contains("blockEntity") ? tag.getCompound("blockEntity") : null
        );
    }

    public void restore(ServerLevel level) {
        BlockState state = NbtUtils.readBlockState(
                level.registryAccess().lookupOrThrow(Registries.BLOCK),
                stateTag
        );
        level.setBlock(pos, state, 3);
        if (blockEntityTag == null) {
            return;
        }
        BlockEntity blockEntity = level.getBlockEntity(pos);
        if (blockEntity != null) {
            blockEntity.load(blockEntityTag.copy());
            blockEntity.setChanged();
        }
    }
}
