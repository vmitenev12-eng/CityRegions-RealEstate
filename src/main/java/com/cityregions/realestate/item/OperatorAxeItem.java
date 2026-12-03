package com.cityregions.realestate.item;

import com.cityregions.realestate.permission.PermissionLevels;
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

public class OperatorAxeItem extends Item {
    public OperatorAxeItem(Properties properties) {
        super(properties);
    }

    @Override
    public void appendHoverText(ItemStack stack, Level level, List<Component> tooltip, TooltipFlag flag) {
        super.appendHoverText(stack, level, tooltip, flag);
        tooltip.add(Component.translatable("tooltip.cityregions_realestate.operator_axe")
                .withStyle(ChatFormatting.GRAY));
    }

    @Override
    public InteractionResult useOn(UseOnContext context) {
        if (!(context.getPlayer() instanceof ServerPlayer player)
                || !PermissionLevels.canManageRegions(player.createCommandSourceStack())) {
            return InteractionResult.PASS;
        }

        BlockPos target = context.getClickedPos().relative(context.getClickedFace());
        RegionData data = RegionData.get(player.serverLevel());
        boolean first = data.setSelectionPoint(player.getUUID(), target);
        player.displayClientMessage(
                Component.literal((first ? "Точка 1: " : "Точка 2: ") + target.toShortString()),
                true
        );
        return InteractionResult.SUCCESS;
    }
}
