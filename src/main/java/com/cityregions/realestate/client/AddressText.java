package com.cityregions.realestate.client;

import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

/** Builds "street, house, entrance, premises, room" from whichever parts are filled in. */
@OnlyIn(Dist.CLIENT)
final class AddressText {
    private AddressText() {
    }

    static String of(String street, String house, String entrance, String unit, String room) {
        StringBuilder text = new StringBuilder(street);
        append(text, "gui.cityregions_realestate.address.house", house);
        append(text, "gui.cityregions_realestate.address.entrance", entrance);
        append(text, "gui.cityregions_realestate.address.premises", unit);
        append(text, "gui.cityregions_realestate.address.room", room);
        return text.toString();
    }

    private static void append(StringBuilder text, String key, String value) {
        if (value.isBlank()) {
            return;
        }
        if (text.length() > 0) {
            text.append(", ");
        }
        text.append(Component.translatable(key, value).getString());
    }
}
