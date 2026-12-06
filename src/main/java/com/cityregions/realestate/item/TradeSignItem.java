package com.cityregions.realestate.item;

import com.cityregions.realestate.network.RegionNetwork;
import com.cityregions.realestate.region.Region;
import com.cityregions.realestate.region.RegionData;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.SignItem;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.entity.SignText;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;

import java.math.BigDecimal;

public final class TradeSignItem extends SignItem {
    public static final String MARKER = "[CR-TRADE]";

    public TradeSignItem(Item.Properties properties, Block standing, Block wall) {
        super(properties, standing, wall);
    }

    @Override
    protected boolean updateCustomBlockEntityTag(
            BlockPos pos,
            Level level,
            Player player,
            net.minecraft.world.item.ItemStack stack,
            BlockState state
    ) {
        if (!(level instanceof ServerLevel serverLevel)
                || !(level.getBlockEntity(pos) instanceof SignBlockEntity sign)) {
            return true;
        }
        RegionData data = RegionData.get(serverLevel);
        Region property = data.findAt(
                pos,
                serverLevel.dimension().location().toString(),
                Region.Type.PROPERTY
        );
        if (property != null && player instanceof ServerPlayer serverPlayer) {
            if (!property.addTradeSign(pos)) {
                serverPlayer.sendSystemMessage(Component.translatable(
                        "economy.cityregions_realestate.trade_sign_limit"
                ));
            } else {
                data.setDirty();
            }
        }
        updateSummary(sign, property, data);
        if (player instanceof ServerPlayer serverPlayer) {
            if (property == null) {
                serverPlayer.sendSystemMessage(Component.translatable(
                        "economy.cityregions_realestate.trade_sign_outside_property"
                ));
            } else {
                RegionNetwork.openRentalFor(serverPlayer, property.id());
            }
        }
        return true;
    }

    public static void refreshRegion(ServerLevel level, RegionData data, Region property) {
        if (property == null || !property.dimension().equals(level.dimension().location().toString())) {
            return;
        }
        boolean changed = false;
        for (BlockPos pos : property.tradeSignPositions()) {
            if (!level.hasChunkAt(pos)) {
                continue;
            }
            if (level.getBlockEntity(pos) instanceof SignBlockEntity sign && isTradeSign(sign)) {
                updateSummary(sign, property, data);
            } else {
                changed |= property.removeTradeSign(pos);
            }
        }
        if (changed) {
            data.setDirty();
        }
    }

    /** A finished deal takes its signs down; the owner puts up a new one for the next offer. */
    public static void removeSigns(ServerLevel level, RegionData data, Region property) {
        if (property == null || !property.dimension().equals(level.dimension().location().toString())) {
            return;
        }
        for (BlockPos pos : property.tradeSignPositions()) {
            if (level.hasChunkAt(pos) && level.getBlockEntity(pos) instanceof SignBlockEntity sign
                    && isTradeSign(sign)) {
                level.removeBlock(pos, false);
            }
        }
        property.clearTradeSigns();
        data.setDirty();
    }

    public static boolean isTradeSign(SignBlockEntity sign) {
        return MARKER.equals(sign.getFrontText().getMessage(0, false).getString());
    }

    public static void updateSummary(SignBlockEntity sign, Region property, RegionData data) {
        SignText text = new SignText()
                .setMessage(0, Component.literal(MARKER));
        if (property != null && property.rentPriceCents() > 0) {
            text = text.setMessage(1, Component.translatable(
                    "sign.cityregions_realestate.rent",
                    money(property.rentPriceCents())
            )).setMessage(2, Component.translatable(
                    "sign.cityregions_realestate.period",
                    Math.max(1, data.rentalPeriodFor(property) / (24L * 60 * 60 * 1_000))
            ));
        }
        if (property != null && (property.localSaleListed() || property.marketSaleListed())) {
            text = text.setMessage(3, Component.translatable(
                    "sign.cityregions_realestate.sale",
                    money(property.directSalePriceCents())
            ));
        } else if (property != null && property.auctionListed()) {
            text = text.setMessage(3, Component.translatable(
                    "sign.cityregions_realestate.auction",
                    money(property.auctionPriceCents())
            ));
        }
        sign.setText(text, true);
        sign.setChanged();
        sign.getLevel().sendBlockUpdated(sign.getBlockPos(), sign.getBlockState(), sign.getBlockState(), 3);
    }

    private static String money(long cents) {
        return BigDecimal.valueOf(cents, 2).stripTrailingZeros().toPlainString();
    }
}
