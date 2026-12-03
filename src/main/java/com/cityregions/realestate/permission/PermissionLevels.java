package com.cityregions.realestate.permission;

import com.cityregions.realestate.region.RegionData;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraftforge.event.CommandEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;

import java.util.Set;

public final class PermissionLevels {
    private static final Set<String> OBSERVER_COMMANDS = Set.of(
            "help", "msg", "tell", "w", "me", "list", "trigger", "teammsg", "tm"
    );

    public static boolean canManageRegions(CommandSourceStack source) {
        if (source.hasPermission(2)) {
            return true;
        }
        return source.getEntity() instanceof ServerPlayer player
                && effectiveLevel(player) >= 3;
    }

    public static int effectiveLevel(ServerPlayer player) {
        RegionData data = RegionData.get(player.serverLevel());
        if (data.hasPlayerLevel(player.getUUID())) {
            return data.playerLevel(player.getUUID());
        }
        return player.hasPermissions(2) ? 4 : 2;
    }

    @SubscribeEvent
    public void onCommand(CommandEvent event) {
        CommandSourceStack source = event.getParseResults().getContext().getSource();
        if (!(source.getEntity() instanceof ServerPlayer player)
                || effectiveLevel(player) != 1) {
            return;
        }

        String input = event.getParseResults().getReader().getString();
        String command = input.startsWith("/") ? input.substring(1) : input;
        String root = command.split("\\s+", 2)[0].toLowerCase(java.util.Locale.ROOT);
        if (!OBSERVER_COMMANDS.contains(root)) {
            event.setCanceled(true);
            source.sendFailure(Component.literal("Статус наблюдателя запрещает эту команду."));
        }
    }
}
