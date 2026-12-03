package com.cityregions.realestate.mixin;

import com.cityregions.realestate.region.RegionData;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Mixin(Level.class)
public abstract class RentalBlockChangeMixin {
    @Inject(method = "setBlock", at = @At("HEAD"), cancellable = true)
    private void cityregions$captureRentalBlockState(
            BlockPos pos,
            BlockState newState,
            int flags,
            CallbackInfoReturnable<Boolean> callback
    ) {
        Level level = (Level) (Object) this;
        if (level.isClientSide || !RegionData.hasActiveRentals()
                || RegionData.isRestoringBlocks()
                || !(level instanceof ServerLevel serverLevel)) {
            return;
        }
        BlockState oldState = level.getBlockState(pos);
        if (oldState.equals(newState)) {
            return;
        }
        BlockEntity oldBlockEntity = level.getBlockEntity(pos);
        if (!RegionData.get(serverLevel).recordRentalBlockChange(
                serverLevel,
                pos,
                oldState,
                oldBlockEntity
        )) {
            callback.setReturnValue(false);
        }
    }
}
