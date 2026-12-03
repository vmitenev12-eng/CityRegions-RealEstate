package com.cityregions.realestate.mixin;

import com.cityregions.realestate.region.RegionEvents;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.CompoundContainer;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.inventory.Slot;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(AbstractContainerMenu.class)
public abstract class RentalContainerMenuMixin {
    @Shadow
    public abstract ItemStack getCarried();

    @Inject(method = "clicked", at = @At("HEAD"), cancellable = true)
    private void cityregions$denyRentalDeposits(
            int slotId,
            int button,
            ClickType clickType,
            Player player,
            CallbackInfo callback
    ) {
        if (!(player instanceof ServerPlayer serverPlayer)) {
            return;
        }
        AbstractContainerMenu menu = (AbstractContainerMenu) (Object) this;
        boolean restrictedContainerOpen = menu.slots.stream()
                .map(slot -> slot.container)
                .filter(container -> container != player.getInventory())
                .anyMatch(container -> containsRentalBlockEntity(container, serverPlayer));
        if (!restrictedContainerOpen || slotId < 0 || slotId >= menu.slots.size()) {
            return;
        }

        Slot clickedSlot = menu.slots.get(slotId);
        boolean isContainerSlot = clickedSlot.container != player.getInventory()
                && containsRentalBlockEntity(clickedSlot.container, serverPlayer);
        if (clickType == ClickType.QUICK_MOVE && !isContainerSlot) {
            callback.cancel();
            return;
        }
        if (!isContainerSlot) {
            return;
        }
        boolean depositsIntoContainer = switch (clickType) {
            case PICKUP, QUICK_CRAFT -> !getCarried().isEmpty();
            case SWAP -> button >= 0 && button < 9
                    && !player.getInventory().getItem(button).isEmpty();
            default -> false;
        };
        if (depositsIntoContainer) {
            callback.cancel();
        }
    }

    private static boolean containsRentalBlockEntity(Container container, ServerPlayer player) {
        if (container instanceof net.minecraft.world.level.block.entity.BlockEntity blockEntity) {
            return RegionEvents.isRentalGraceBlock(player, blockEntity.getBlockPos());
        }
        if (container instanceof CompoundContainer compound) {
            CompoundContainerAccessor accessor = (CompoundContainerAccessor) compound;
            return containsRentalBlockEntity(accessor.cityregions$getFirstContainer(), player)
                    || containsRentalBlockEntity(accessor.cityregions$getSecondContainer(), player);
        }
        return false;
    }
}
