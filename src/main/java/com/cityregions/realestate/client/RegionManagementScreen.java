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
import java.util.function.Consumer;

@OnlyIn(Dist.CLIENT)
public final class RegionManagementScreen extends Screen {
    private static final int MAX_PANEL_WIDTH = 420;
    private static final int MAX_PANEL_HEIGHT = 260;
    private static final int PAGE_SIZE_LIMIT = 7;
    private static final String LEGACY_STREET = "\u0000legacy-street";
    private static final String LEGACY_HOUSE = "\u0000legacy-house";
    private static final String LEGACY_UNIT_PREFIX = "\u0000legacy-unit:";

    private final List<RegionInfo> regions;
    private final boolean canManage;
    private String selectedId = "";
    private String selectedCityId = "";
    private View view = View.CITIES;
    private int page;
    private int left;
    private int top;
    private int panelWidth;
    private int panelHeight;
    private int pageSize;
    private String selectedStreet = "";
    private String selectedHouse = "";
    private String selectedUnit = "";

    private RegionManagementScreen(
            List<RegionInfo> regions,
            String selectedId,
            boolean detailsScreen,
            boolean canManage
    ) {
        super(Component.translatable("gui.cityregions_realestate.title"));
        this.regions = List.copyOf(regions);
        this.canManage = canManage;
        RegionInfo selected = regionById(selectedId);
        if (selected != null) {
            this.selectedId = selected.id();
            if (selected.type().equals(Region.Type.CITY.name())) {
                selectedCityId = selected.id();
                view = detailsScreen ? View.DETAILS : View.STREETS;
            } else {
                selectedCityId = selected.parentCityId();
                view = View.DETAILS;
            }
        }
    }

    public static void open(List<RegionInfo> regions, String selectedId) {
        open(regions, selectedId, false, true);
    }

    public static void open(List<RegionInfo> regions, String selectedId, boolean detailsScreen) {
        open(regions, selectedId, detailsScreen, true);
    }

    public static void open(
            List<RegionInfo> regions,
            String selectedId,
            boolean detailsScreen,
            boolean canManage
    ) {
        net.minecraft.client.Minecraft.getInstance().setScreen(
                new RegionManagementScreen(regions, selectedId, detailsScreen, canManage)
        );
    }

    @Override
    protected void init() {
        panelWidth = Math.min(MAX_PANEL_WIDTH, Math.max(0, width - 16));
        panelHeight = Math.min(MAX_PANEL_HEIGHT, Math.max(0, height - 16));
        left = (width - panelWidth) / 2;
        top = (height - panelHeight) / 2;
        pageSize = Math.max(1, Math.min(PAGE_SIZE_LIMIT, (panelHeight - 101) / 22));
        page = 0;
        rebuildRegionWidgets();
    }

    private void rebuildRegionWidgets() {
        clearWidgets();
        switch (view) {
            case CITIES -> {
                buildRegionList(cities(), this::selectCity, top + 48);
                addFooter();
            }
            case STREETS -> buildAddressChoices(Filter.STREET);
            case HOUSES -> buildAddressChoices(Filter.HOUSE);
            case UNITS -> buildAddressChoices(Filter.UNIT);
            case PROPERTIES -> buildPropertyList();
            case DETAILS -> buildDetails();
            case DELETE_CONFIRMATION -> buildDeleteConfirmation();
        }
    }

    private void buildRegionList(List<RegionInfo> entries, Consumer<RegionInfo> onSelect, int listTop) {
        addRegionButtons(entries, onSelect, listTop);
        addPagination(entries, listTop + pageSize * 22 + 3);
    }

    private void buildPropertyList() {
        addRenderableWidget(Button.builder(
                Component.translatable("gui.cityregions_realestate.back"),
                button -> {
                    view = View.UNITS;
                    page = 0;
                    rebuildRegionWidgets();
                }
        ).bounds(left + 8, top + 22, buttonWidth(72), 20).build());
        List<RegionInfo> entries = filteredProperties();
        pageSize = Math.max(1, Math.min(PAGE_SIZE_LIMIT, (panelHeight - 101) / 22));
        int listTop = top + 48;
        buildRegionList(entries, entry -> openDetails(entry.id()), listTop);
        addFooter();
    }

    private void buildAddressChoices(Filter filter) {
        List<String> entries = filterChoices(filter);
        pageSize = Math.max(1, Math.min(PAGE_SIZE_LIMIT, (panelHeight - 101) / 22));
        addRenderableWidget(Button.builder(
                Component.translatable("gui.cityregions_realestate.back"),
                button -> {
                    if (filter == Filter.STREET) {
                        view = View.CITIES;
                        selectedId = "";
                    } else {
                        view = filter == Filter.HOUSE ? View.STREETS : View.HOUSES;
                    }
                    page = 0;
                    rebuildRegionWidgets();
                }
        ).bounds(left + 8, top + 22, buttonWidth(72), 20).build());
        if (filter == Filter.STREET) {
            addRenderableWidget(Button.builder(
                    Component.translatable("gui.cityregions_realestate.manage_city"),
                    button -> openDetails(selectedCityId)
            ).bounds(left + panelWidth - buttonWidth(110) - 8, top + 22, buttonWidth(110), 20).build());
        }
        for (int row = 0; row < pageSize; row++) {
            int index = page * pageSize + row;
            if (index >= entries.size()) {
                break;
            }
            String entry = entries.get(index);
            addRenderableWidget(Button.builder(
                    addressChoiceLabel(filter, entry, panelWidth - 36),
                    button -> selectAddressChoice(filter, entry)
            ).bounds(left + 10, top + 48 + row * 22, panelWidth - 20, 20).build());
        }
        addStringPagination(entries, top + 48 + pageSize * 22 + 3);
        addFooter();
    }

    private void selectAddressChoice(Filter filter, String choice) {
        switch (filter) {
            case STREET -> {
                selectedStreet = choice;
                selectedHouse = "";
                selectedUnit = "";
                view = View.HOUSES;
            }
            case HOUSE -> {
                selectedHouse = choice;
                selectedUnit = "";
                view = View.UNITS;
            }
            case UNIT -> {
                selectedUnit = choice;
                List<RegionInfo> matches = filteredProperties();
                if (matches.size() == 1) {
                    openDetails(matches.get(0).id());
                    return;
                }
                view = View.PROPERTIES;
            }
        }
        page = 0;
        rebuildRegionWidgets();
    }

    private void addRegionButtons(List<RegionInfo> entries, Consumer<RegionInfo> onSelect, int listTop) {
        for (int row = 0; row < pageSize; row++) {
            int index = page * pageSize + row;
            if (index >= entries.size()) {
                break;
            }
            RegionInfo entry = entries.get(index);
            Component label = entry.type().equals(Region.Type.PROPERTY.name())
                    ? Component.literal(propertyLabel(entry))
                    : Component.literal(entry.id());
            addRenderableWidget(Button.builder(label, button -> onSelect.accept(entry))
                    .bounds(left + 10, listTop + row * 22, panelWidth - 20, 20)
                    .build());
        }
    }

    private void buildDetails() {
        RegionInfo selected = selectedRegion();
        addRenderableWidget(Button.builder(
                Component.translatable("gui.cityregions_realestate.back"),
                button -> {
                    if (selected != null && selected.type().equals(Region.Type.CITY.name())) {
                        view = View.STREETS;
                        page = 0;
                    } else {
                        view = View.PROPERTIES;
                        page = pageFor(filteredProperties(), selectedId);
                    }
                    rebuildRegionWidgets();
                }
        ).bounds(left + 8, top + 22, buttonWidth(72), 20).build());
        if (selected == null) {
            return;
        }
        if (canManage) {
            int sideButtonWidth = buttonWidth(72);
            addRenderableWidget(Button.builder(
                    Component.translatable("gui.cityregions_realestate.access"),
                    button -> RegionNetwork.requestAccessRefresh(selected.id())
            ).bounds(left + sideButtonWidth + 12, top + 22,
                    Math.max(40, panelWidth - sideButtonWidth * 2 - 24), 20).build());
            addRenderableWidget(Button.builder(
                    Component.translatable("gui.cityregions_realestate.delete"),
                    button -> {
                        view = View.DELETE_CONFIRMATION;
                        rebuildRegionWidgets();
                    }
            ).bounds(left + panelWidth - sideButtonWidth - 8, top + 22, sideButtonWidth, 20).build());
        }

        int actionY = top + (canManage ? 46 : 22);
        int actionWidth = canManage ? (panelWidth - 30) / 2 : panelWidth - 20;
        if (canManage) {
            addRenderableWidget(Button.builder(
                    Component.translatable("gui.cityregions_realestate.merge_zone"),
                    button -> RegionNetwork.requestMergeSelection(selected.id())
            ).bounds(left + 10, actionY, actionWidth, 20).build());
        }
        addRenderableWidget(Button.builder(
                Component.translatable("economy.cityregions_realestate.open_rental"),
                button -> RegionNetwork.requestOpenRental(selected.id())
        ).bounds(left + (canManage ? actionWidth + 20 : 10), actionY, actionWidth, 20).build());

        boolean compact = panelHeight < 220;
        int flagsTop = compact ? top + panelHeight - 72 : top + 178;
        int flagWidth = (panelWidth - 30) / 2;
        for (Region.Flag flag : canManage ? Region.Flag.values() : new Region.Flag[0]) {
            int ordinal = flag.ordinal();
            int row = ordinal / 2;
            int column = ordinal % 2;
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
            ).bounds(left + 10 + column * (flagWidth + 10), flagsTop + row * 22, flagWidth, 20).build());
        }
    }

    private void buildDeleteConfirmation() {
        int buttonWidth = (panelWidth - 36) / 2;
        addRenderableWidget(Button.builder(
                Component.translatable("gui.cityregions_realestate.back"),
                button -> {
                    view = View.DETAILS;
                    rebuildRegionWidgets();
                }
        ).bounds(left + 10, top + panelHeight - 30, buttonWidth, 20).build());
        addRenderableWidget(Button.builder(
                Component.translatable("gui.cityregions_realestate.delete_confirm"),
                button -> {
                    RegionInfo selected = selectedRegion();
                    if (selected != null) {
                        RegionNetwork.requestDeleteRegion(selected.id());
                    }
                }
        ).bounds(left + 26 + buttonWidth, top + panelHeight - 30, buttonWidth, 20).build());
    }

    private List<String> filterChoices(Filter filter) {
        return switch (filter) {
            case STREET -> properties().stream()
                    .map(property -> property.streetName().isBlank() ? LEGACY_STREET : property.streetName())
                    .distinct()
                    .sorted(NaturalStringComparator.INSTANCE)
                    .toList();
            case HOUSE -> properties().stream()
                    .filter(this::matchesSelectedStreet)
                    .map(property -> property.houseNumber().isBlank() ? LEGACY_HOUSE : property.houseNumber())
                    .distinct()
                    .sorted(NaturalStringComparator.INSTANCE)
                    .toList();
            case UNIT -> properties().stream()
                    .filter(this::matchesSelectedStreet)
                    .filter(this::matchesSelectedHouse)
                    .map(property -> property.unitName().isBlank()
                            ? LEGACY_UNIT_PREFIX + property.id()
                            : property.unitName())
                    .distinct()
                    .sorted(NaturalStringComparator.INSTANCE)
                    .toList();
        };
    }

    private Component addressChoiceLabel(Filter filter, String value, int maxWidth) {
        if (value.equals(LEGACY_STREET)) {
            return Component.translatable("gui.cityregions_realestate.legacy_street");
        }
        if (value.equals(LEGACY_HOUSE)) {
            return Component.translatable("gui.cityregions_realestate.legacy_house");
        }
        if (filter == Filter.UNIT && value.startsWith(LEGACY_UNIT_PREFIX)) {
            return Component.translatable(
                    "gui.cityregions_realestate.legacy_unit",
                    font.plainSubstrByWidth(value.substring(LEGACY_UNIT_PREFIX.length()), maxWidth - 90)
            );
        }
        return Component.literal(font.plainSubstrByWidth(value, maxWidth));
    }

    private boolean matchesSelectedStreet(RegionInfo property) {
        return selectedStreet.equals(LEGACY_STREET)
                ? property.streetName().isBlank()
                : property.streetName().equalsIgnoreCase(selectedStreet);
    }

    private boolean matchesSelectedHouse(RegionInfo property) {
        return selectedHouse.equals(LEGACY_HOUSE)
                ? property.houseNumber().isBlank()
                : property.houseNumber().equalsIgnoreCase(selectedHouse);
    }

    private void addPagination(List<RegionInfo> entries, int y) {
        int buttonWidth = Math.max(44, (panelWidth - 24) / 2);
        Button previous = Button.builder(
                Component.translatable("gui.cityregions_realestate.previous"),
                button -> {
                    page--;
                    rebuildRegionWidgets();
                }
        ).bounds(left + 8, y, buttonWidth, 20).build();
        previous.active = page > 0;
        addRenderableWidget(previous);

        Button next = Button.builder(
                Component.translatable("gui.cityregions_realestate.next"),
                button -> {
                    page++;
                    rebuildRegionWidgets();
                }
        ).bounds(left + panelWidth - buttonWidth - 8, y, buttonWidth, 20).build();
        next.active = (page + 1) * pageSize < entries.size();
        addRenderableWidget(next);
    }

    private void addStringPagination(List<String> entries, int y) {
        int paginationWidth = Math.max(44, (panelWidth - 24) / 2);
        Button previous = Button.builder(
                Component.translatable("gui.cityregions_realestate.previous"),
                button -> {
                    page--;
                    rebuildRegionWidgets();
                }
        ).bounds(left + 8, y, paginationWidth, 20).build();
        previous.active = page > 0;
        addRenderableWidget(previous);

        Button next = Button.builder(
                Component.translatable("gui.cityregions_realestate.next"),
                button -> {
                    page++;
                    rebuildRegionWidgets();
                }
        ).bounds(left + panelWidth - paginationWidth - 8, y, paginationWidth, 20).build();
        next.active = (page + 1) * pageSize < entries.size();
        addRenderableWidget(next);
    }

    private void addFooter() {
        int gap = 4;
        int buttonWidth = (panelWidth - 24 - gap * 3) / 4;
        int y = top + panelHeight - 26;
        addRenderableWidget(Button.builder(
                Component.translatable("gui.cityregions_realestate.wand_short"),
                button -> RegionNetwork.requestWand()
        ).bounds(left + 8, y, buttonWidth, 20).build());
        addRenderableWidget(Button.builder(
                Component.translatable("economy.cityregions_realestate.marketplace"),
                button -> RegionNetwork.requestOpenRental("")
        ).bounds(left + 8 + buttonWidth + gap, y, buttonWidth, 20).build());
        addRenderableWidget(Button.builder(
                Component.translatable("gui.cityregions_realestate.refresh"),
                button -> RegionNetwork.requestRefresh(selectedId)
        ).bounds(left + 8 + (buttonWidth + gap) * 2, y, buttonWidth, 20).build());
        addRenderableWidget(Button.builder(
                Component.translatable("gui.cityregions_realestate.close"),
                button -> onClose()
        ).bounds(left + 8 + (buttonWidth + gap) * 3, y, buttonWidth, 20).build());
    }

    private void selectCity(RegionInfo city) {
        selectedCityId = city.id();
        selectedId = city.id();
        selectedStreet = "";
        selectedHouse = "";
        selectedUnit = "";
        view = View.STREETS;
        page = 0;
        rebuildRegionWidgets();
    }

    private void openDetails(String id) {
        selectedId = id;
        view = View.DETAILS;
        rebuildRegionWidgets();
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics);
        graphics.fill(left, top, left + panelWidth, top + panelHeight, 0xE8101722);
        graphics.renderOutline(left, top, panelWidth, panelHeight, 0xFF65758B);
        graphics.drawCenteredString(font, title, width / 2, top + 7, 0xFFFFFFFF);

        if (view == View.CITIES) {
            graphics.drawString(font, Component.translatable("gui.cityregions_realestate.cities"),
                    left + 10, top + 31, 0xFFE0E7F0);
            if (cities().isEmpty()) {
                drawClipped(graphics, Component.translatable("gui.cityregions_realestate.empty_cities"),
                        left + 12, top + 52, panelWidth - 24);
            }
        } else if (view == View.STREETS || view == View.HOUSES || view == View.UNITS) {
            RegionInfo city = regionById(selectedCityId);
            String cityName = city == null ? "" : city.id();
            Component heading = switch (view) {
                case STREETS -> Component.translatable("gui.cityregions_realestate.street_choices", cityName);
                case HOUSES -> Component.translatable(
                        "gui.cityregions_realestate.house_choices",
                        displaySelection(Filter.STREET, selectedStreet)
                );
                case UNITS -> Component.translatable(
                        "gui.cityregions_realestate.unit_choices",
                        displaySelection(Filter.STREET, selectedStreet),
                        displaySelection(Filter.HOUSE, selectedHouse)
                );
                default -> throw new IllegalStateException("Unexpected address selection view " + view);
            };
            drawClipped(graphics, heading, left + 10, top + 30, panelWidth - 20);
            Filter filter = switch (view) {
                case STREETS -> Filter.STREET;
                case HOUSES -> Filter.HOUSE;
                case UNITS -> Filter.UNIT;
                default -> throw new IllegalStateException("Unexpected address selection view " + view);
            };
            if (filterChoices(filter).isEmpty()) {
                drawClipped(graphics, Component.translatable("gui.cityregions_realestate.empty_address_choices"),
                        left + 12, top + 52, panelWidth - 24);
            }
        } else if (view == View.PROPERTIES) {
            drawClipped(graphics, Component.translatable(
                            "gui.cityregions_realestate.property_results",
                            displaySelection(Filter.STREET, selectedStreet),
                            displaySelection(Filter.HOUSE, selectedHouse),
                            displaySelection(Filter.UNIT, selectedUnit)),
                    left + 12, top + 29, panelWidth - 24);
            if (filteredProperties().isEmpty()) {
                drawClipped(graphics, Component.translatable("gui.cityregions_realestate.empty_properties"),
                        left + 12, top + 52, panelWidth - 24);
            }
        } else if (view == View.DELETE_CONFIRMATION) {
            renderDeleteConfirmation(graphics);
        } else {
            if (selectedRegion() == null) {
                drawClipped(graphics, Component.translatable("gui.cityregions_realestate.select_region"),
                        left + 10, top + 50, panelWidth - 20);
            }
            renderDetails(graphics);
        }
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    private void renderDeleteConfirmation(GuiGraphics graphics) {
        RegionInfo selected = selectedRegion();
        if (selected == null) {
            return;
        }
        long childCount = regions.stream()
                .filter(region -> region.type().equals(Region.Type.PROPERTY.name()))
                .filter(region -> region.parentCityId().equals(selected.id()))
                .count();
        Component warning = selected.type().equals(Region.Type.CITY.name())
                ? Component.translatable("gui.cityregions_realestate.delete_city_warning", selected.id(), childCount)
                : Component.translatable("gui.cityregions_realestate.delete_property_warning", propertyLabel(selected));
        drawClipped(graphics, warning, left + 12, top + 64, panelWidth - 24);
    }

    private void renderDetails(GuiGraphics graphics) {
        RegionInfo selected = selectedRegion();
        if (selected == null) {
            return;
        }
        boolean compact = panelHeight < 220;
        int textWidth = panelWidth - 24;
        int lineY = top + 74;
        int lineStep = compact ? 11 : 13;
        drawClipped(graphics, Component.translatable("gui.cityregions_realestate.id", selected.id()),
                left + 12, lineY, textWidth);
        lineY += lineStep;
        drawClipped(graphics, Component.translatable(
                        "gui.cityregions_realestate.type",
                        Component.translatable("gui.cityregions_realestate.type."
                                + selected.type().toLowerCase(Locale.ROOT))),
                left + 12, lineY, textWidth);
        lineY += lineStep;
        if (selected.type().equals(Region.Type.PROPERTY.name())) {
            drawClipped(graphics, Component.translatable(
                            "gui.cityregions_realestate.property_address",
                            selected.streetName().isBlank()
                                    ? Component.translatable("gui.cityregions_realestate.legacy_street")
                                    : Component.literal(selected.streetName()),
                            selected.houseNumber().isBlank()
                                    ? Component.translatable("gui.cityregions_realestate.legacy_house")
                                    : Component.literal(selected.houseNumber()),
                            selected.unitName().isBlank()
                                    ? Component.translatable("gui.cityregions_realestate.legacy_unit", selected.id())
                                    : Component.literal(selected.unitName())),
                    left + 12, lineY, textWidth);
            lineY += lineStep;
        }
        Component owner = selected.ownerName().isEmpty()
                ? Component.translatable("gui.cityregions_realestate.owner_unknown")
                : Component.literal(selected.ownerName());
        drawClipped(graphics, Component.translatable("gui.cityregions_realestate.owner", owner),
                left + 12, lineY, textWidth);
        if (!compact) {
            lineY += lineStep;
            drawClipped(graphics, Component.translatable("gui.cityregions_realestate.dimension", selected.dimension()),
                    left + 12, lineY, textWidth);
            lineY += lineStep;
            drawClipped(graphics, Component.translatable("gui.cityregions_realestate.zones", selected.zoneCount()),
                    left + 12, lineY, textWidth);
            if (!selected.parentCityId().isEmpty()) {
                lineY += lineStep;
                drawClipped(graphics, Component.translatable("gui.cityregions_realestate.parent", selected.parentCityId()),
                        left + 12, lineY, textWidth);
            }
        }
    }

    private void drawClipped(GuiGraphics graphics, Component component, int x, int y, int maxWidth) {
        if (maxWidth > 0) {
            graphics.drawString(font, font.plainSubstrByWidth(component.getString(), maxWidth), x, y, 0xFFD0D8E2);
        }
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
                .sorted((left, right) -> {
                    int street = NaturalStringComparator.INSTANCE.compare(
                            sortStreet(left),
                            sortStreet(right)
                    );
                    if (street != 0) {
                        return street;
                    }
                    int house = NaturalStringComparator.INSTANCE.compare(
                            left.houseNumber(),
                            right.houseNumber()
                    );
                    if (house != 0) {
                        return house;
                    }
                    int unit = NaturalStringComparator.INSTANCE.compare(left.unitName(), right.unitName());
                    return unit != 0
                            ? unit
                            : NaturalStringComparator.INSTANCE.compare(left.id(), right.id());
                })
                .toList();
    }

    private String sortStreet(RegionInfo property) {
        return property.streetName().isBlank() ? property.id() : property.streetName();
    }

    private List<RegionInfo> filteredProperties() {
        return properties().stream()
                .filter(this::matchesSelectedStreet)
                .filter(this::matchesSelectedHouse)
                .filter(region -> selectedUnit.startsWith(LEGACY_UNIT_PREFIX)
                        ? region.id().equals(selectedUnit.substring(LEGACY_UNIT_PREFIX.length()))
                        && region.unitName().isBlank()
                        : region.unitName().equalsIgnoreCase(selectedUnit))
                .toList();
    }

    private Component displaySelection(Filter filter, String value) {
        if (filter == Filter.STREET && value.equals(LEGACY_STREET)) {
            return Component.translatable("gui.cityregions_realestate.legacy_street");
        }
        if (filter == Filter.HOUSE && value.equals(LEGACY_HOUSE)) {
            return Component.translatable("gui.cityregions_realestate.legacy_house");
        }
        if (filter == Filter.UNIT && value.startsWith(LEGACY_UNIT_PREFIX)) {
            return Component.translatable(
                    "gui.cityregions_realestate.legacy_unit",
                    value.substring(LEGACY_UNIT_PREFIX.length())
            );
        }
        return Component.literal(value);
    }

    private String propertyLabel(RegionInfo property) {
        if (property.streetName().isBlank()) {
            return property.id();
        }
        return property.streetName() + " " + property.houseNumber() + ", "
                + property.unitName() + " [" + property.id() + "]";
    }

    private RegionInfo selectedRegion() {
        return regionById(selectedId);
    }

    private RegionInfo regionById(String id) {
        return regions.stream().filter(region -> region.id().equals(id)).findFirst().orElse(null);
    }

    private int buttonWidth(int preferred) {
        return Math.min(preferred, Math.max(40, (panelWidth - 24) / 3));
    }

    private int pageFor(List<RegionInfo> entries, String id) {
        for (int index = 0; index < entries.size(); index++) {
            if (entries.get(index).id().equals(id)) {
                return index / pageSize;
            }
        }
        return 0;
    }

    private enum View {
        CITIES,
        STREETS,
        HOUSES,
        UNITS,
        PROPERTIES,
        DETAILS,
        DELETE_CONFIRMATION
    }

    private enum Filter {
        STREET,
        HOUSE,
        UNIT
    }
}
