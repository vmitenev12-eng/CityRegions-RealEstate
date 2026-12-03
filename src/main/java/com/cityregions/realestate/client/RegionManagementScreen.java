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
    private static final int PANEL_WIDTH = 630;
    private static final int PANEL_HEIGHT = 260;
    private static final int PAGE_SIZE = 5;

    private final List<RegionInfo> regions;
    private String selectedId;
    private String selectedCityId = "";
    private int cityPage;
    private int propertyPage;
    private int left;
    private int top;

    private RegionManagementScreen(List<RegionInfo> regions, String selectedId) {
        super(Component.translatable("gui.cityregions_realestate.title"));
        this.regions = List.copyOf(regions);
        this.selectedId = selectedId;
        RegionInfo selected = regionById(selectedId);
        if (selected != null) {
            selectedCityId = selected.type().equals(Region.Type.CITY.name())
                    ? selected.id()
                    : selected.parentCityId();
        }
    }

    public static void open(List<RegionInfo> regions, String selectedId) {
        net.minecraft.client.Minecraft.getInstance().setScreen(new RegionManagementScreen(regions, selectedId));
    }

    @Override
    protected void init() {
        left = (width - PANEL_WIDTH) / 2;
        top = (height - PANEL_HEIGHT) / 2;
        cityPage = pageFor(cities(), selectedCityId);
        propertyPage = pageFor(properties(), selectedId);
        rebuildRegionWidgets();
    }

    private void rebuildRegionWidgets() {
        clearWidgets();
        List<RegionInfo> cities = cities();
        List<RegionInfo> properties = properties();
        int listTop = top + 44;
        addRegionButtons(cities, cityPage, left + 10, 125, listTop, this::selectCity);
        addRegionButtons(properties, propertyPage, left + 145, 155, listTop, this::selectProperty);
        addPageButtons(cities.size(), cityPage, left + 10, 125, top + 162, true);
        addPageButtons(properties.size(), propertyPage, left + 145, 155, top + 162, false);

        RegionInfo selected = selectedRegion();
        if (selected != null) {
            for (Region.Flag flag : Region.Flag.values()) {
                int ordinal = flag.ordinal();
                int row = ordinal / 2;
                int column = ordinal % 2;
                int buttonX = left + 310 + column * 150;
                int buttonY = top + 139 + row * 23;
                int value = selected.flags().get(ordinal);
                int nextValue = switch (value) {
                    case 2 -> 1;
                    case 1 -> 0;
                    default -> 2;
                };
                Component label = Component.translatable(
                        "gui.cityregions_realestate.flag",
                        Component.translatable("gui.cityregions_realestate.flag." + flag.name().toLowerCase(Locale.ROOT)),
                        Component.translatable("gui.cityregions_realestate.value." + (value == 2 ? "default" : value == 1 ? "on" : "off"))
                );
                addRenderableWidget(Button.builder(label, button ->
                        RegionNetwork.requestFlagChange(selected.id(), flag, nextValue)
                ).bounds(buttonX, buttonY, 145, 20).build());
            }
        }

        addRenderableWidget(Button.builder(
                Component.translatable("gui.cityregions_realestate.give_wand"),
                button -> RegionNetwork.requestWand()
        ).bounds(left + 10, top + 230, 125, 20).build());
        addRenderableWidget(Button.builder(
                Component.translatable("gui.cityregions_realestate.refresh"),
                button -> RegionNetwork.requestRefresh(selectedId)
        ).bounds(left + 140, top + 230, 100, 20).build());
        addRenderableWidget(Button.builder(
                Component.translatable("gui.cityregions_realestate.close"),
                button -> onClose()
        ).bounds(left + 245, top + 230, 145, 20).build());
    }

    private void addRegionButtons(
            List<RegionInfo> entries,
            int page,
            int x,
            int width,
            int y,
            java.util.function.Consumer<RegionInfo> onSelect
    ) {
        int start = page * PAGE_SIZE;
        for (int row = 0; row < PAGE_SIZE && start + row < entries.size(); row++) {
            RegionInfo region = entries.get(start + row);
            addRenderableWidget(Button.builder(Component.literal(region.id()), button -> onSelect.accept(region))
                    .bounds(x, y + row * 22, width, 20)
                    .build());
        }
    }

    private void addPageButtons(int entryCount, int page, int x, int width, int y, boolean cityList) {
        int halfWidth = (width - 4) / 2;
        Button previous = Button.builder(
                Component.translatable("gui.cityregions_realestate.previous"),
                button -> {
                    if (cityList) {
                        cityPage--;
                    } else {
                        propertyPage--;
                    }
                    rebuildRegionWidgets();
                }
        ).bounds(x, y, halfWidth, 20).build();
        previous.active = page > 0;
        addRenderableWidget(previous);

        Button next = Button.builder(
                Component.translatable("gui.cityregions_realestate.next"),
                button -> {
                    if (cityList) {
                        cityPage++;
                    } else {
                        propertyPage++;
                    }
                    rebuildRegionWidgets();
                }
        ).bounds(x + halfWidth + 4, y, width - halfWidth - 4, 20).build();
        next.active = (page + 1) * PAGE_SIZE < entryCount;
        addRenderableWidget(next);
    }

    private void selectCity(RegionInfo city) {
        selectedCityId = city.id();
        selectedId = city.id();
        cityPage = pageFor(cities(), selectedCityId);
        propertyPage = 0;
        rebuildRegionWidgets();
    }

    private void selectProperty(RegionInfo property) {
        selectedId = property.id();
        propertyPage = pageFor(properties(), selectedId);
        rebuildRegionWidgets();
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics);
        graphics.fill(left, top, left + PANEL_WIDTH, top + PANEL_HEIGHT, 0xE8101722);
        graphics.renderOutline(left, top, PANEL_WIDTH, PANEL_HEIGHT, 0xFF65758B);
        graphics.drawCenteredString(font, title, width / 2, top + 10, 0xFFFFFFFF);
        graphics.drawString(font, Component.translatable("gui.cityregions_realestate.cities"), left + 10, top + 28, 0xFFE0E7F0);
        graphics.drawString(font, Component.translatable("gui.cityregions_realestate.properties"), left + 145, top + 28, 0xFFE0E7F0);
        graphics.drawString(font, Component.translatable("gui.cityregions_realestate.details"), left + 310, top + 28, 0xFFE0E7F0);

        List<RegionInfo> cityList = cities();
        List<RegionInfo> propertyList = properties();
        if (cityList.isEmpty()) {
            graphics.drawString(font, Component.translatable("gui.cityregions_realestate.empty_cities"),
                    left + 10, top + 46, 0xFFB7C2D0);
        }
        if (selectedCityId.isEmpty()) {
            graphics.drawString(font, Component.translatable("gui.cityregions_realestate.select_city"),
                    left + 145, top + 46, 0xFFB7C2D0);
        } else if (propertyList.isEmpty()) {
            graphics.drawString(font, Component.translatable("gui.cityregions_realestate.empty_properties"),
                    left + 145, top + 46, 0xFFB7C2D0);
        }

        RegionInfo selected = selectedRegion();
        if (selected == null) {
            graphics.drawString(font, Component.translatable("gui.cityregions_realestate.select_region"),
                    left + 310, top + 46, 0xFFB7C2D0);
        } else {
            graphics.drawString(font, Component.translatable("gui.cityregions_realestate.id", selected.id()), left + 310, top + 46, 0xFFFFFFFF);
            graphics.drawString(
                    font,
                    Component.translatable("gui.cityregions_realestate.type", Component.translatable("gui.cityregions_realestate.type." + selected.type().toLowerCase(Locale.ROOT))),
                    left + 310,
                    top + 60,
                    0xFFD0D8E2
            );
            graphics.drawString(font, Component.translatable("gui.cityregions_realestate.dimension", selected.dimension()), left + 310, top + 74, 0xFFD0D8E2);
            Component owner = selected.ownerName().isEmpty()
                    ? Component.translatable("gui.cityregions_realestate.owner_unknown")
                    : Component.literal(selected.ownerName());
            graphics.drawString(font, Component.translatable("gui.cityregions_realestate.owner", owner), left + 310, top + 88, 0xFFD0D8E2);
            graphics.drawString(font, Component.translatable("gui.cityregions_realestate.zones", selected.zoneCount()), left + 310, top + 102, 0xFFD0D8E2);
            if (!selected.parentCityId().isEmpty()) {
                graphics.drawString(font, Component.translatable("gui.cityregions_realestate.parent", selected.parentCityId()), left + 310, top + 116, 0xFFD0D8E2);
            }
        }

        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private List<RegionInfo> cities() {
        return regions.stream()
                .filter(region -> region.type().equals(Region.Type.CITY.name()))
                .toList();
    }

    private List<RegionInfo> properties() {
        if (selectedCityId.isEmpty()) {
            return List.of();
        }
        return regions.stream()
                .filter(region -> region.type().equals(Region.Type.PROPERTY.name())
                        && region.parentCityId().equals(selectedCityId))
                .toList();
    }

    private RegionInfo selectedRegion() {
        return regionById(selectedId);
    }

    private RegionInfo regionById(String id) {
        return regions.stream().filter(region -> region.id().equals(id)).findFirst().orElse(null);
    }

    private static int pageFor(List<RegionInfo> entries, String id) {
        for (int index = 0; index < entries.size(); index++) {
            if (entries.get(index).id().equals(id)) {
                return index / PAGE_SIZE;
            }
        }
        return 0;
    }
}
