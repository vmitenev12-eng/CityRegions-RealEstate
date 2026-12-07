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

import java.util.ArrayList;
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
    private static final String LEGACY_ENTRANCE = "\u0000legacy-entrance";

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
    private String selectedEntrance = "";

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
                selectedStreet = selected.streetName().isBlank() ? LEGACY_STREET : selected.streetName();
                selectedHouse = selected.houseNumber().isBlank() ? LEGACY_HOUSE : selected.houseNumber();
                selectedEntrance = selected.entranceNumber().isBlank()
                        ? LEGACY_ENTRANCE : selected.entranceNumber();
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
            case ENTRANCES -> buildAddressChoices(Filter.ENTRANCE);
            case UNITS -> buildUnitList();
            case ROOMS -> buildRoomList();
            case DETAILS -> buildDetails();
            case FLAGS -> buildFlags();
            case DELETE_CONFIRMATION -> buildDeleteConfirmation();
        }
    }

    private void buildRegionList(List<RegionInfo> entries, Consumer<RegionInfo> onSelect, int listTop) {
        addRegionButtons(entries, onSelect, listTop);
        addPagination(entries, listTop + pageSize * 22 + 3);
    }

    private void addBackButton(Runnable action) {
        addRenderableWidget(Button.builder(
                Component.translatable("gui.cityregions_realestate.back"),
                button -> {
                    page = 0;
                    action.run();
                    rebuildRegionWidgets();
                }
        ).bounds(left + 8, top + 22, buttonWidth(72), 20).build());
    }

    private void addTopRightButton(String translationKey, Runnable action) {
        addRenderableWidget(Button.builder(
                Component.translatable(translationKey),
                button -> action.run()
        ).bounds(left + panelWidth - buttonWidth(130) - 8, top + 22, buttonWidth(130), 20).build());
    }

    private void buildUnitList() {
        addBackButton(() -> view = selectedEntrance.equals(LEGACY_ENTRANCE) && entranceChoices().size() <= 1
                ? View.HOUSES : View.ENTRANCES);
        RegionInfo entrance = structure("ENTRANCE");
        if (canManage && entrance != null) {
            addTopRightButton("gui.cityregions_realestate.manage_entrance", () -> {
                openDetails(entrance.id());
            });
        }
        buildRegionList(unitEntries(), entry -> openDetails(entry.id()), top + 48);
        addFooter();
    }

    private void buildRoomList() {
        RegionInfo premises = selectedRegion();
        if (premises == null) {
            view = View.CITIES;
            rebuildRegionWidgets();
            return;
        }
        addBackButton(() -> view = View.DETAILS);
        if (isOwnedByViewer(premises)) {
            addTopRightButton("gui.cityregions_realestate.get_marker",
                    () -> RegionNetwork.requestRoomMarker(premises.id()));
        }
        buildRegionList(roomsOf(premises.id()), entry -> openDetails(entry.id()), top + 48);
        addFooter();
    }

    private void buildAddressChoices(Filter filter) {
        List<String> entries = filterChoices(filter);
        addBackButton(() -> {
            if (filter == Filter.STREET) {
                view = View.CITIES;
                selectedId = "";
            } else {
                view = filter == Filter.HOUSE ? View.STREETS : View.HOUSES;
            }
        });
        if (filter == Filter.STREET) {
            addTopRightButton("gui.cityregions_realestate.manage_city", () -> openDetails(selectedCityId));
        }
        RegionInfo house = filter == Filter.ENTRANCE ? structure("BUILDING") : null;
        if (canManage && house != null) {
            addTopRightButton("gui.cityregions_realestate.manage_house", () -> openDetails(house.id()));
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
                view = View.HOUSES;
            }
            case HOUSE -> {
                selectedHouse = choice;
                selectedEntrance = LEGACY_ENTRANCE;
                // Addresses made before entrances existed go straight to the premises.
                List<String> entrances = entranceChoices();
                view = structure("BUILDING") == null && entrances.equals(List.of(LEGACY_ENTRANCE))
                        ? View.UNITS : View.ENTRANCES;
            }
            case ENTRANCE -> {
                selectedEntrance = choice;
                view = View.UNITS;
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
        addBackButton(() -> {
            if (selected == null) {
                view = View.CITIES;
                return;
            }
            switch (selected.type()) {
                case "CITY" -> view = View.STREETS;
                case "BUILDING" -> view = View.ENTRANCES;
                case "ENTRANCE" -> view = View.UNITS;
                default -> {
                    if (isRoom(selected)) {
                        selectedId = selected.parentRegionId();
                        view = View.ROOMS;
                    } else {
                        view = View.UNITS;
                        page = pageFor(unitEntries(), selected.id());
                    }
                }
            }
        });
        if (selected == null) {
            return;
        }
        boolean property = selected.type().equals(Region.Type.PROPERTY.name());
        boolean structure = selected.type().equals("BUILDING") || selected.type().equals("ENTRANCE");
        boolean mayDelete = canManage || isOwnRoom(selected);
        int sideButtonWidth = buttonWidth(72);
        if (canManage) {
            addRenderableWidget(Button.builder(
                    Component.translatable("gui.cityregions_realestate.access"),
                    button -> RegionNetwork.requestAccessRefresh(selected.id())
            ).bounds(left + sideButtonWidth + 12, top + 22,
                    Math.max(40, panelWidth - sideButtonWidth * 2 - 24), 20).build());
        }
        if (mayDelete) {
            addRenderableWidget(Button.builder(
                    Component.translatable("gui.cityregions_realestate.delete"),
                    button -> {
                        view = View.DELETE_CONFIRMATION;
                        rebuildRegionWidgets();
                    }
            ).bounds(left + panelWidth - sideButtonWidth - 8, top + 22, sideButtonWidth, 20).build());
        }

        int actionY = top + (canManage || mayDelete ? 46 : 22);
        List<Button.Builder> actions = new ArrayList<>();
        if (canManage) {
            actions.add(Button.builder(
                    Component.translatable("gui.cityregions_realestate.merge_zone"),
                    button -> RegionNetwork.requestMergeSelection(selected.id())
            ));
        }
        actions.add(Button.builder(
                Component.translatable("economy.cityregions_realestate.open_rental"),
                button -> RegionNetwork.requestOpenRental(selected.id())
        ));
        if (mayEditFlags(selected)) {
            actions.add(Button.builder(
                    Component.translatable("gui.cityregions_realestate.flags"),
                    button -> {
                        view = View.FLAGS;
                        rebuildRegionWidgets();
                    }
            ));
        }
        if (property && !isRoom(selected)
                && (isOwnedByViewer(selected) || !roomsOf(selected.id()).isEmpty())) {
            actions.add(Button.builder(
                    Component.translatable("gui.cityregions_realestate.rooms", roomsOf(selected.id()).size()),
                    button -> {
                        view = View.ROOMS;
                        page = 0;
                        rebuildRegionWidgets();
                    }
            ));
        }
        if (!actions.isEmpty()) {
            int actionWidth = (panelWidth - 20 - 6 * (actions.size() - 1)) / actions.size();
            for (int i = 0; i < actions.size(); i++) {
                addRenderableWidget(actions.get(i)
                        .bounds(left + 10 + i * (actionWidth + 6), actionY, actionWidth, 20)
                        .build());
            }
        }

    }

    private static final Region.Flag[][] FLAG_GROUPS = {
            {Region.Flag.BUILD, Region.Flag.INTERACT, Region.Flag.CONTAINERS, Region.Flag.USE_BEDS,
                    Region.Flag.PVP, Region.Flag.HARM_PASSIVE},
            {Region.Flag.ENTER, Region.Flag.DOORS, Region.Flag.SWITCHES},
            {Region.Flag.FIRE, Region.Flag.EXPLOSIONS, Region.Flag.MACHINES, Region.Flag.FLUIDS},
            {Region.Flag.FARMING, Region.Flag.ANIMALS, Region.Flag.VEHICLES},
            {Region.Flag.SPAWN_MOBS, Region.Flag.ITEM_PICKUP, Region.Flag.DECORATIONS}
    };
    private static final String[] FLAG_GROUP_KEYS = {"basic", "entry", "fire", "farm", "mobs"};
    private int flagGroup;

    private boolean mayEditFlags(RegionInfo region) {
        return canManage || !region.type().equals(Region.Type.CITY.name()) && isOwnedByViewer(region)
                && region.tenantId().isEmpty();
    }

    private void buildFlags() {
        RegionInfo selected = selectedRegion();
        addBackButton(() -> view = View.DETAILS);
        if (selected == null || !mayEditFlags(selected)) {
            return;
        }
        addRenderableWidget(Button.builder(
                Component.translatable("gui.cityregions_realestate.flag_group",
                        Component.translatable("gui.cityregions_realestate.flag_group."
                                + FLAG_GROUP_KEYS[flagGroup])),
                button -> {
                    flagGroup = (flagGroup + 1) % FLAG_GROUPS.length;
                    rebuildRegionWidgets();
                }
        ).bounds(left + 10, top + 46, panelWidth - 20, 20).build());
        int flagWidth = (panelWidth - 30) / 2;
        Region.Flag[] flags = FLAG_GROUPS[flagGroup];
        for (int i = 0; i < flags.length; i++) {
            Region.Flag flag = flags[i];
            int value = selected.flags().get(flag.ordinal());
            int nextValue = switch (value) {
                case 2 -> 1;
                case 1 -> 0;
                default -> 2;
            };
            String key = flag.name().toLowerCase(Locale.ROOT);
            Component label = Component.translatable(
                    "gui.cityregions_realestate.flag",
                    Component.translatable("gui.cityregions_realestate.flag." + key),
                    Component.translatable("gui.cityregions_realestate.value."
                            + (value == 2 ? "default" : value == 1 ? "on" : "off"))
            );
            addRenderableWidget(Button.builder(label, button ->
                            RegionNetwork.requestFlagChange(selected.id(), flag, nextValue))
                    .tooltip(net.minecraft.client.gui.components.Tooltip.create(
                            Component.translatable("gui.cityregions_realestate.flag." + key + ".tip")))
                    .bounds(left + 10 + (i % 2) * (flagWidth + 10), top + 72 + (i / 2) * 22, flagWidth, 20)
                    .build());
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

    /** Houses, entrances and premises of the selected city; rooms are listed under their premises. */
    private List<RegionInfo> addressed() {
        return regions.stream()
                .filter(region -> !region.type().equals(Region.Type.CITY.name())
                        && region.parentCityId().equals(selectedCityId)
                        && !isRoom(region))
                .toList();
    }

    private List<String> filterChoices(Filter filter) {
        return switch (filter) {
            case STREET -> addressed().stream()
                    .map(region -> region.streetName().isBlank() ? LEGACY_STREET : region.streetName())
                    .distinct()
                    .sorted(NaturalStringComparator.INSTANCE)
                    .toList();
            case HOUSE -> addressed().stream()
                    .filter(this::matchesSelectedStreet)
                    .map(region -> region.houseNumber().isBlank() ? LEGACY_HOUSE : region.houseNumber())
                    .distinct()
                    .sorted(NaturalStringComparator.INSTANCE)
                    .toList();
            case ENTRANCE -> entranceChoices();
        };
    }

    private List<String> entranceChoices() {
        return addressed().stream()
                .filter(this::matchesSelectedStreet)
                .filter(this::matchesSelectedHouse)
                .filter(region -> !region.type().equals("BUILDING"))
                .map(region -> region.entranceNumber().isBlank() ? LEGACY_ENTRANCE : region.entranceNumber())
                .distinct()
                .sorted(NaturalStringComparator.INSTANCE)
                .toList();
    }

    /** The house or entrance region at the current address position, if one is registered. */
    private RegionInfo structure(String type) {
        return addressed().stream()
                .filter(region -> region.type().equals(type))
                .filter(this::matchesSelectedStreet)
                .filter(this::matchesSelectedHouse)
                .filter(region -> type.equals("BUILDING")
                        || region.entranceNumber().equalsIgnoreCase(selectedEntrance))
                .findFirst()
                .orElse(null);
    }

    private List<RegionInfo> unitEntries() {
        return addressed().stream()
                .filter(region -> region.type().equals(Region.Type.PROPERTY.name()))
                .filter(this::matchesSelectedStreet)
                .filter(this::matchesSelectedHouse)
                .filter(region -> selectedEntrance.equals(LEGACY_ENTRANCE)
                        ? region.entranceNumber().isBlank()
                        : region.entranceNumber().equalsIgnoreCase(selectedEntrance))
                .sorted((first, second) -> NaturalStringComparator.INSTANCE.compare(
                        first.unitName(), second.unitName()))
                .toList();
    }

    private List<RegionInfo> roomsOf(String premisesId) {
        return regions.stream()
                .filter(region -> region.type().equals(Region.Type.PROPERTY.name())
                        && region.parentRegionId().equals(premisesId))
                .sorted((first, second) -> NaturalStringComparator.INSTANCE.compare(
                        first.roomNumber(), second.roomNumber()))
                .toList();
    }

    private boolean isRoom(RegionInfo region) {
        RegionInfo parent = regionById(region.parentRegionId());
        return region.type().equals(Region.Type.PROPERTY.name())
                && parent != null && parent.type().equals(Region.Type.PROPERTY.name());
    }

    private boolean isOwnedByViewer(RegionInfo region) {
        net.minecraft.client.player.LocalPlayer player = net.minecraft.client.Minecraft.getInstance().player;
        return player != null && region.ownerId().equals(player.getUUID().toString());
    }

    private boolean isOwnRoom(RegionInfo region) {
        RegionInfo parent = regionById(region.parentRegionId());
        return !region.type().equals(Region.Type.CITY.name()) && isOwnedByViewer(region)
                && parent != null && !parent.type().equals(Region.Type.CITY.name())
                && isOwnedByViewer(parent);
    }

    private Component addressChoiceLabel(Filter filter, String value, int maxWidth) {
        if (value.equals(LEGACY_STREET)) {
            return Component.translatable("gui.cityregions_realestate.legacy_street");
        }
        if (value.equals(LEGACY_HOUSE)) {
            return Component.translatable("gui.cityregions_realestate.legacy_house");
        }
        if (value.equals(LEGACY_ENTRANCE)) {
            return Component.translatable("gui.cityregions_realestate.legacy_entrance");
        }
        if (filter == Filter.ENTRANCE) {
            return Component.translatable("gui.cityregions_realestate.address.entrance", value);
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
                Component.translatable(canManage
                        ? "gui.cityregions_realestate.wand_short"
                        : "gui.cityregions_realestate.marker_short"),
                button -> {
                    if (canManage) {
                        RegionNetwork.requestWand();
                    } else {
                        RegionNetwork.requestRoomMarker(selectedId);
                    }
                }
        ).bounds(left + 8, y, buttonWidth, 20).build());
        addRenderableWidget(Button.builder(
                Component.translatable("gui.cityregions_realestate.hub.title"),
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
        selectedEntrance = "";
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
        boolean browsing = view == View.STREETS || view == View.HOUSES || view == View.ENTRANCES
                || view == View.UNITS;
        if (!browsing) {
            graphics.drawCenteredString(font, title, width / 2, top + 7, 0xFFFFFFFF);
        }

        if (view == View.CITIES) {
            graphics.drawString(font, Component.translatable("gui.cityregions_realestate.cities"),
                    left + 10, top + 31, 0xFFE0E7F0);
            if (cities().isEmpty()) {
                drawClipped(graphics, Component.translatable("gui.cityregions_realestate.empty_cities"),
                        left + 12, top + 52, panelWidth - 24);
            }
        } else if (view == View.STREETS || view == View.HOUSES || view == View.ENTRANCES
                || view == View.UNITS) {
            Component heading = switch (view) {
                case STREETS -> Component.translatable(
                        "gui.cityregions_realestate.street_choices", selectedCityId);
                case HOUSES -> Component.translatable(
                        "gui.cityregions_realestate.house_choices",
                        displaySelection(Filter.STREET, selectedStreet));
                case ENTRANCES -> Component.translatable(
                        "gui.cityregions_realestate.entrance_choices",
                        displaySelection(Filter.STREET, selectedStreet),
                        displaySelection(Filter.HOUSE, selectedHouse));
                default -> Component.translatable(
                        "gui.cityregions_realestate.unit_choices",
                        displaySelection(Filter.STREET, selectedStreet),
                        displaySelection(Filter.HOUSE, selectedHouse));
            };
            // The row below holds buttons, so the heading takes the place of the title.
            graphics.drawCenteredString(font, font.plainSubstrByWidth(heading.getString(), panelWidth - 20),
                    width / 2, top + 7, 0xFFFFFFFF);
            boolean empty = switch (view) {
                case STREETS -> filterChoices(Filter.STREET).isEmpty();
                case HOUSES -> filterChoices(Filter.HOUSE).isEmpty();
                case ENTRANCES -> entranceChoices().isEmpty();
                default -> unitEntries().isEmpty();
            };
            if (empty) {
                drawClipped(graphics, Component.translatable("gui.cityregions_realestate.empty_address_choices"),
                        left + 12, top + 52, panelWidth - 24);
            }
        } else if (view == View.ROOMS) {
            RegionInfo premises = selectedRegion();
            if (premises != null && roomsOf(premises.id()).isEmpty()) {
                drawClipped(graphics, Component.translatable("gui.cityregions_realestate.rooms_hint"),
                        left + 12, top + 52, panelWidth - 24);
            }
        } else if (view == View.FLAGS) {
            RegionInfo selected = selectedRegion();
            if (selected != null) {
                drawClipped(graphics, Component.translatable("gui.cityregions_realestate.flags_title",
                        selected.id()), left + 10, top + 8, panelWidth - 20);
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
        long childCount = selected.type().equals(Region.Type.CITY.name())
                ? regions.stream()
                        .filter(region -> !region.type().equals(Region.Type.CITY.name())
                                && region.parentCityId().equals(selected.id()))
                        .count()
                : descendantCount(selected.id());
        Component warning = selected.type().equals(Region.Type.CITY.name())
                ? Component.translatable("gui.cityregions_realestate.delete_city_warning", selected.id(), childCount)
                : Component.translatable("gui.cityregions_realestate.delete_region_warning",
                        propertyLabel(selected), childCount);
        drawClipped(graphics, warning, left + 12, top + 64, panelWidth - 24);
    }

    private long descendantCount(String id) {
        return regions.stream()
                .filter(region -> !region.type().equals(Region.Type.CITY.name())
                        && region.parentRegionId().equals(id))
                .mapToLong(region -> 1 + descendantCount(region.id()))
                .sum();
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
        if (!selected.type().equals(Region.Type.CITY.name())) {
            drawClipped(graphics, Component.literal(propertyLabel(selected)), left + 12, lineY, textWidth);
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

    private Component displaySelection(Filter filter, String value) {
        if (filter == Filter.STREET && value.equals(LEGACY_STREET)) {
            return Component.translatable("gui.cityregions_realestate.legacy_street");
        }
        if (filter == Filter.HOUSE && value.equals(LEGACY_HOUSE)) {
            return Component.translatable("gui.cityregions_realestate.legacy_house");
        }
        return Component.literal(value);
    }

    private String propertyLabel(RegionInfo property) {
        if (property.streetName().isBlank()) {
            return property.id();
        }
        return AddressText.of(property.streetName(), property.houseNumber(), property.entranceNumber(),
                property.unitName(), property.roomNumber());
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
        ENTRANCES,
        UNITS,
        ROOMS,
        DETAILS,
        FLAGS,
        DELETE_CONFIRMATION
    }

    private enum Filter {
        STREET,
        HOUSE,
        ENTRANCE
    }
}
