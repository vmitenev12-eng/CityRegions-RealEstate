package com.cityregions.realestate.item;

import com.cityregions.realestate.CityRegionsMod;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.Rarity;
import net.minecraft.world.level.block.Blocks;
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
    public static final RegistryObject<Item> ROOM_MARKER = ITEMS.register(
            "room_marker",
            () -> new RoomMarkerItem(new Item.Properties().stacksTo(1))
    );
    public static final RegistryObject<Item> TRADE_SIGN = ITEMS.register(
            "trade_sign",
            () -> new TradeSignItem(
                    new Item.Properties(),
                    Blocks.OAK_SIGN,
                    Blocks.OAK_WALL_SIGN
            )
    );

    private ModItems() {
    }
}
