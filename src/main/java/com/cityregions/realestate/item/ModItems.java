package com.cityregions.realestate.item;

import com.cityregions.realestate.CityRegionsMod;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import net.minecraftforge.registries.RegistryObject;

public final class ModItems {
    public static final DeferredRegister<Item> ITEMS =
            DeferredRegister.create(ForgeRegistries.ITEMS, CityRegionsMod.MOD_ID);

    public static final RegistryObject<Item> OPERATOR_AXE = ITEMS.register(
            "operator_axe",
            () -> new OperatorAxeItem(new Item.Properties().stacksTo(1).rarity(Rarity.EPIC))
    );

    private ModItems() {
    }
}
