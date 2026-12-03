package com.cityregions.realestate.client;

import com.cityregions.realestate.network.RegionNetwork;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

@OnlyIn(Dist.CLIENT)
public final class EconomySettingsScreen extends Screen {
    private static final long DAY_MILLIS = 24L * 60 * 60 * 1_000;

    private final long rentPeriodMillis;
    private final long warningMillis;
    private final long graceMillis;
    private EditBox periodInput;
    private EditBox warningInput;
    private EditBox graceInput;
    private String error = "";

    private EconomySettingsScreen(long rentPeriodMillis, long warningMillis, long graceMillis) {
        super(Component.translatable("economy.cityregions_realestate.settings_title"));
        this.rentPeriodMillis = rentPeriodMillis;
        this.warningMillis = warningMillis;
        this.graceMillis = graceMillis;
    }

    public static void open(long rentPeriodMillis, long warningMillis, long graceMillis) {
        net.minecraft.client.Minecraft.getInstance().setScreen(
                new EconomySettingsScreen(rentPeriodMillis, warningMillis, graceMillis)
        );
    }

    @Override
    protected void init() {
        int panelWidth = Math.min(360, width - 20);
        int left = (width - panelWidth) / 2;
        int top = (height - 210) / 2;
        periodInput = createInput(left + 180, top + 48, days(rentPeriodMillis));
        warningInput = createInput(left + 180, top + 78, days(warningMillis));
        graceInput = createInput(left + 180, top + 108, days(graceMillis));
        addRenderableWidget(periodInput);
        addRenderableWidget(warningInput);
        addRenderableWidget(graceInput);
        addRenderableWidget(Button.builder(
                Component.translatable("gui.cityregions_realestate.save"),
                button -> save()
        ).bounds(left + 10, top + 160, panelWidth - 20, 20).build());
        addRenderableWidget(Button.builder(
                Component.translatable("gui.cityregions_realestate.close"),
                button -> onClose()
        ).bounds(left + 10, top + 184, panelWidth - 20, 20).build());
    }

    private EditBox createInput(int x, int y, String value) {
        EditBox input = new EditBox(font, x, y, 150, 20, Component.empty());
        input.setValue(value);
        input.setFilter(candidate -> candidate.matches("[0-9]{0,3}"));
        return input;
    }

    private static String days(long durationMillis) {
        return Long.toString(Math.round(durationMillis / (double) DAY_MILLIS));
    }

    private void save() {
        try {
            long periodDays = Long.parseLong(periodInput.getValue());
            long warningDays = Long.parseLong(warningInput.getValue());
            long graceDays = Long.parseLong(graceInput.getValue());
            RegionNetwork.requestSetEconomySettings(
                    Math.multiplyExact(periodDays, DAY_MILLIS),
                    Math.multiplyExact(warningDays, DAY_MILLIS),
                    Math.multiplyExact(graceDays, DAY_MILLIS)
            );
            error = "";
        } catch (NumberFormatException | ArithmeticException exception) {
            error = Component.translatable("economy.cityregions_realestate.invalid_terms").getString();
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics);
        int panelWidth = Math.min(360, width - 20);
        int left = (width - panelWidth) / 2;
        int top = (height - 210) / 2;
        graphics.fill(left, top, left + panelWidth, top + 210, 0xE8101722);
        graphics.renderOutline(left, top, panelWidth, 210, 0xFF65758B);
        graphics.drawCenteredString(font, title, width / 2, top + 10, 0xFFFFFFFF);
        graphics.drawString(font, Component.translatable("economy.cityregions_realestate.period_days"),
                left + 10, top + 54, 0xFFD0D8E2);
        graphics.drawString(font, Component.translatable("economy.cityregions_realestate.warning_days"),
                left + 10, top + 84, 0xFFD0D8E2);
        graphics.drawString(font, Component.translatable("economy.cityregions_realestate.grace_days"),
                left + 10, top + 114, 0xFFD0D8E2);
        if (!error.isEmpty()) {
            graphics.drawCenteredString(font, error, width / 2, top + 140, 0xFFFF7777);
        }
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
