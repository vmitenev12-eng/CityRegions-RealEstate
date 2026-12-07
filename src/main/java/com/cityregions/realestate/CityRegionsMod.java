package com.cityregions.realestate;

import com.cityregions.realestate.command.RegionCommands;
import com.cityregions.realestate.item.ModItems;
import com.cityregions.realestate.network.RegionNetwork;
import com.cityregions.realestate.permission.PermissionLevels;
import com.cityregions.realestate.region.RegionEvents;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.IEventBus;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.javafmlmod.FMLJavaModLoadingContext;

@Mod(CityRegionsMod.MOD_ID)
public class CityRegionsMod {
    public static final String MOD_ID = "cityregions_realestate";

    public CityRegionsMod() {
        IEventBus modBus = FMLJavaModLoadingContext.get().getModEventBus();
        ModItems.ITEMS.register(modBus);
        RegionNetwork.register();
        MinecraftForge.EVENT_BUS.register(new RegionEvents());
        MinecraftForge.EVENT_BUS.register(new com.cityregions.realestate.region.RegionProtectionEvents());
        MinecraftForge.EVENT_BUS.register(new PermissionLevels());
        MinecraftForge.EVENT_BUS.addListener(this::registerCommands);
    }

    private void registerCommands(RegisterCommandsEvent event) {
        RegionCommands.register(event.getDispatcher());
    }
}
