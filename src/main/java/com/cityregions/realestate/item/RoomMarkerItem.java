package com.cityregions.realestate.item;

import com.cityregions.realestate.permission.PermissionLevels;
import com.cityregions.realestate.region.Region;
import com.cityregions.realestate.region.RegionData;
import net.minecraft.ChatFormatting;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.TooltipFlag;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.Level;

import java.util.List;

/** Lets owners select two corners of a room inside their own premises. */
public class RoomMarkerItem extends Item {
    public RoomMarkerItem(Properties properties) {
        super(properties);
    }

    @Override
    public void appendHoverText(ItemStack stack, Level level, List<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, level, tooltip, flag);
        tooltip.add(Component.translatable("tooltip.cityregions_realestate.room_marker")
                .withStyle(ChatFormatting.GRAY));
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        if (!(context.getPlayer() instanceof ServerPlayer player)) {
            return InteractionResult.SUCCESS;
        }
        BlockPos target = context.getClickedPos().relative(context.getClickedFace());
        RegionData data = RegionData.get(player.serverLevel());
        Region property = data.findAt(
                target,
                player.level().dimension().location().toString(),
                Region.Type.PROPERTY
        );
        Region premises = property != null && data.isRoom(property) ? data.parentOf(property) : property;
        if (PermissionLevels.effectiveLevel(player) < 2
                || premises == null || !premises.owner().equals(player.getUUID())) {
            player.displayClientMessage(
                    Component.translatable("gui.cityregions_realestate.marker_outside"), true);
            return InteractionResult.FAIL;
        }
        boolean first = data.setSelectionPoint(player.getUUID(), target);
        player.displayClientMessage(Component.translatable(
                first ? "gui.cityregions_realestate.point_first" : "gui.cityregions_realestate.point_second",
                target.toShortString()
        ), true);
        return InteractionResult.SUCCESS;
    }
}
