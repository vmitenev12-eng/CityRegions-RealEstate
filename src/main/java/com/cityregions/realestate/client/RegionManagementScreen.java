package com.cityregions.realestate.client;

import com.cityregions.realestate.network.RegionNetwork;
import com.cityregions.realestate.network.RegionNetwork.RegionInfo;
import com.cityregions.realestate.region.Region;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.util.List;
import java.util.Locale;

@OnlyIn(Dist.CLIENT)
public final class RegionManagementScreen extends Screen {
    private static final int PANEL_WIDTH = 400;
    private static final int PANEL_HEIGHT = 230;
    private static final int PAGE_SIZE = 5;

    private final List<RegionInfo> regions;
    private final String selectedId;
    private int page;
    private int left;
    private int top;

    private RegionManagementScreen(List<RegionInfo> regions, String selectedId) {
        super(Component.translatable("gui.cityregions_realestate.title"));
        this.regions = List.copyOf(regions);
        this.selectedId = selectedId;
    }

    public static void open(List<RegionInfo> regions, String selectedId) {
        net.minecraft.client.Minecraft.getInstance().setScreen(new RegionManagementScreen(regions, selectedId));
    }

    @Override
    protected void init() {
        left = (width - PANEL_WIDTH) / 2;
        top = (height - PANEL_HEIGHT) / 2;
        int selectedIndex = indexOfSelectedRegion();
        page = selectedIndex < 0 ? 0 : selectedIndex / PAGE_SIZE;
        rebuildRegionWidgets();
    }

    private void rebuildRegionWidgets() {
        clearWidgets();
        int listLeft = left + 10;
        int listTop = top + 36;
        int start = page * PAGE_SIZE;
        for (int row = 0; row < PAGE_SIZE; row++) {
            int index = start + row;
            if (index >= regions.size()) {
                break;
            }
            RegionInfo region = regions.get(index);
            addRenderableWidget(Button.builder(
                    Component.literal(region.id()),
                    button -> {
                        open(regions, region.id());
                    }
            ).bounds(listLeft, listTop + row * 22, 145, 20).build());
        }

        Button previous = Button.builder(
                Component.translatable("gui.cityregions_realestate.previous"),
                button -> {
                    page--;
                    rebuildRegionWidgets();
                }
        ).bounds(listLeft, top + 145, 70, 20).build();
        previous.active = page > 0;
        addRenderableWidget(previous);

        Button next = Button.builder(
                Component.translatable("gui.cityregions_realestate.next"),
                button -> {
                    page++;
                    rebuildRegionWidgets();
                }
        ).bounds(listLeft + 75, top + 145, 70, 20).build();
        next.active = start + PAGE_SIZE < regions.size();
        addRenderableWidget(next);

        RegionInfo selected = selectedRegion();
        if (selected != null) {
            for (Region.Flag flag : Region.Flag.values()) {
                int ordinal = flag.ordinal();
                int row = ordinal / 2;
                int column = ordinal % 2;
                int buttonX = left + 164 + column * 111;
                int buttonY = top + 124 + row * 23;
                int value = selected.flags().get(ordinal);
                int nextValue = switch (value) {
                    case 2 -> 1;
                    case 1 -> 0;
                    default -> 2;
                };
                Component label = Component.translatable(
                        "gui.cityregions_realestate.flag",
                        Component.translatable("gui.cityregions_realestate.flag." + flag.name().toLowerCase(Locale.ROOT)),
                        Component.translatable("gui.cityregions_realestate.value." + (value == 2 ? "inherit" : value == 1 ? "on" : "off"))
                );
                addRenderableWidget(Button.builder(label, button ->
                        RegionNetwork.requestFlagChange(selected.id(), flag, nextValue)
                ).bounds(buttonX, buttonY, 107, 20).build());
            }
        }

        addRenderableWidget(Button.builder(
                Component.translatable("gui.cityregions_realestate.give_wand"),
                button -> RegionNetwork.requestWand()
        ).bounds(left + 10, top + 198, 125, 20).build());
        addRenderableWidget(Button.builder(
                Component.translatable("gui.cityregions_realestate.refresh"),
                button -> RegionNetwork.requestRefresh(selectedId)
        ).bounds(left + 140, top + 198, 100, 20).build());
        addRenderableWidget(Button.builder(
                Component.translatable("gui.cityregions_realestate.close"),
                button -> onClose()
        ).bounds(left + 245, top + 198, 145, 20).build());
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics);
        graphics.fill(left, top, left + PANEL_WIDTH, top + PANEL_HEIGHT, 0xE8101722);
        graphics.renderOutline(left, top, PANEL_WIDTH, PANEL_HEIGHT, 0xFF65758B);
        graphics.drawCenteredString(font, title, width / 2, top + 10, 0xFFFFFFFF);
        graphics.drawString(font, Component.translatable("gui.cityregions_realestate.regions"), left + 10, top + 25, 0xFFE0E7F0);
        graphics.drawString(font, Component.translatable("gui.cityregions_realestate.details"), left + 164, top + 25, 0xFFE0E7F0);

        RegionInfo selected = selectedRegion();
        if (regions.isEmpty()) {
            graphics.drawString(font, Component.translatable("gui.cityregions_realestate.empty"), left + 14, top + 43, 0xFFB7C2D0);
        } else if (selected == null) {
            graphics.drawString(font, Component.translatable("gui.cityregions_realestate.select_region"), left + 184, top + 43, 0xFFB7C2D0);
        } else {
            graphics.drawString(font, Component.translatable("gui.cityregions_realestate.id", selected.id()), left + 164, top + 43, 0xFFFFFFFF);
            graphics.drawString(
                    font,
                    Component.translatable("gui.cityregions_realestate.type", Component.translatable("gui.cityregions_realestate.type." + selected.type().toLowerCase(Locale.ROOT))),
                    left + 164,
                    top + 57,
                    0xFFD0D8E2
            );
            graphics.drawString(font, Component.translatable("gui.cityregions_realestate.dimension", selected.dimension()), left + 164, top + 71, 0xFFD0D8E2);
            graphics.drawString(font, Component.translatable("gui.cityregions_realestate.owner", shortOwner(selected.owner())), left + 164, top + 85, 0xFFD0D8E2);
            graphics.drawString(font, Component.translatable("gui.cityregions_realestate.zones", selected.zoneCount()), left + 164, top + 99, 0xFFD0D8E2);
            if (!selected.parentCityId().isEmpty()) {
                graphics.drawString(font, Component.translatable("gui.cityregions_realestate.parent", selected.parentCityId()), left + 164, top + 112, 0xFFD0D8E2);
            }
        }

        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private RegionInfo selectedRegion() {
        return regions.stream().filter(region -> region.id().equals(selectedId)).findFirst().orElse(null);
    }

    private int indexOfSelectedRegion() {
        for (int i = 0; i < regions.size(); i++) {
            if (regions.get(i).id().equals(selectedId)) {
                return i;
            }
        }
        return -1;
    }

    private static String shortOwner(String owner) {
        return owner.length() > 8 ? owner.substring(0, 8) : owner;
    }
}
