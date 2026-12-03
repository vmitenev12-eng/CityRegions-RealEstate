package com.cityregions.realestate.client;

import com.cityregions.realestate.CityRegionsMod;
import com.cityregions.realestate.network.RegionNetwork;
import net.minecraft.client.Minecraft;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

@Mod.EventBusSubscriber(modid = CityRegionsMod.MOD_ID, value = Dist.CLIENT)
public final class RegionKeyHandler {
    private RegionKeyHandler() {
    }

    @SubscribeEvent
    public static void onClientTick(TickEvent.ClientTickEvent event) {
        if (event.phase != TickEvent.Phase.END) {
            return;
        }
        boolean openManagement = RegionKeyMappings.OPEN_MANAGEMENT.consumeClick();
        boolean createRegion = RegionKeyMappings.CREATE_REGION.consumeClick();
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.screen != null) {
            return;
        }
        if (openManagement) {
            RegionNetwork.requestOpenGui();
        }
        if (createRegion) {
            RegionNetwork.requestOpenCreateGui();
        }
    }
}
