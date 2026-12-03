package com.cityregions.realestate.client;

import com.cityregions.realestate.CityRegionsMod;
import net.minecraft.client.KeyMapping;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.RegisterKeyMappingsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.lwjgl.glfw.GLFW;

@Mod.EventBusSubscriber(modid = CityRegionsMod.MOD_ID, bus = Mod.EventBusSubscriber.Bus.MOD, value = Dist.CLIENT)
public final class RegionKeyMappings {
    public static final KeyMapping OPEN_MANAGEMENT = new KeyMapping(
            "key.cityregions_realestate.open_management",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_G,
            "key.categories.cityregions_realestate"
    );
    public static final KeyMapping CREATE_REGION = new KeyMapping(
            "key.cityregions_realestate.create_region",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_LEFT_ALT,
            "key.categories.cityregions_realestate"
    );
    public static final KeyMapping OPEN_ECONOMY_SETTINGS = new KeyMapping(
            "key.cityregions_realestate.open_economy_settings",
            InputConstants.Type.KEYSYM,
            GLFW.GLFW_KEY_R,
            "key.categories.cityregions_realestate"
    );

    private RegionKeyMappings() {
    }

    @SubscribeEvent
    public static void register(RegisterKeyMappingsEvent event) {
        event.register(OPEN_MANAGEMENT);
        event.register(CREATE_REGION);
        event.register(OPEN_ECONOMY_SETTINGS);
    }
}
