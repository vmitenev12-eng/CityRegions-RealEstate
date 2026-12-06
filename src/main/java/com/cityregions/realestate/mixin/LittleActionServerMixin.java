package com.cityregions.realestate.mixin;

import com.cityregions.realestate.region.LittleTilesRegionBridge;
import net.minecraft.server.level.ServerPlayer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Pseudo;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * LittleTiles actions sent by a client are run through {@code LittleAction.executeServer}, not through
 * {@code LittleActionHandlerServer.execute}, so the region check has to start here.
 */
@Pseudo
@Mixin(targets = "team.creative.littletiles.common.action.LittleAction", remap = false)
public abstract class LittleActionServerMixin {
    @Inject(method = "executeServer", at = @At("HEAD"), cancellable = true, remap = false)
    private void cityregions$checkPacketAction(ServerPlayer player, CallbackInfo callback) {
        if (!LittleTilesRegionBridge.begin(player, this)) {
            callback.cancel();
        }
    }

    @Inject(method = "executeServer", at = @At("RETURN"), remap = false)
    private void cityregions$clearPacketScope(ServerPlayer player, CallbackInfo callback) {
        LittleTilesRegionBridge.finish();
    }
}
