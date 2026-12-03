package com.cityregions.realestate.mixin;

import com.cityregions.realestate.region.LittleTilesRegionBridge;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Coerce;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

@Pseudo
@Mixin(targets = "team.creative.littletiles.server.level.handler.LittleActionHandlerServer", remap = false)
public abstract class LittleTilesActionHandlerMixin {
    @Inject(method = "execute", at = @At("HEAD"), cancellable = true, remap = false)
    private static <T> void cityregions$checkAction(
            ServerPlayer player,
            @Coerce Object action,
            CallbackInfoReturnable<T> callback
    ) {
        if (!LittleTilesRegionBridge.begin(player, action)) {
                callback.setReturnValue(LittleTilesRegionBridge.failedResult(action));
        }
    }

    @Inject(method = "execute", at = @At("RETURN"), remap = false)
    private static <T> void cityregions$clearActionScope(
            ServerPlayer player,
            @Coerce Object action,
            CallbackInfoReturnable<T> callback
    ) {
        LittleTilesRegionBridge.finish();
    }
}
