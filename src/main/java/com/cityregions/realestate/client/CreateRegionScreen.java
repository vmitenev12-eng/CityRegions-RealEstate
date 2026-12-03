package com.cityregions.realestate.client;

import com.cityregions.realestate.network.RegionNetwork;
import com.cityregions.realestate.network.RegionNetwork.AddressSuggestion;
import com.cityregions.realestate.region.Cuboid;
import com.cityregions.realestate.region.Region;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

@OnlyIn(Dist.CLIENT)
public final class CreateRegionScreen extends Screen {
    private static final int MAX_PANEL_WIDTH = 460;
    private static final int MAX_PANEL_HEIGHT = 292;
    private static final int ADDRESS_CHOICE_PAGE_LIMIT = 8;

    private final Cuboid selection;
    private final List<String> cities;
    private final List<AddressSuggestion> addressSuggestions;
    private Region.Type type = Region.Type.CITY;
    private int cityIndex;
    private int left;
    private int top;
    private int panelWidth;
    private int panelHeight;
    private EditBox idInput;
    private EditBox streetInput;
    private EditBox houseInput;
    private EditBox unitInput;
    private Button submitButton;
    private Button streetSuggestionButton;
    private Button houseSuggestionButton;
    private AddressField addressSelection;
    private int addressPage;
    private String pendingId = "";
    private String pendingStreet = "";
    private String pendingHouse = "";
    private String pendingUnit = "";

    private CreateRegionScreen(
            Cuboid selection,
            List<String> cities,
            List<AddressSuggestion> addressSuggestions
    ) {
        super(Component.translatable("gui.cityregions_realestate.create_title"));
        this.selection = selection;
        this.cities = List.copyOf(cities);
        this.addressSuggestions = List.copyOf(addressSuggestions);
    }

    public static void open(
            Cuboid selection,
            List<String> cities,
            List<AddressSuggestion> addressSuggestions
    ) {
        Minecraft.getInstance().setScreen(new CreateRegionScreen(selection, cities, addressSuggestions));
    }

    @Override
    protected void init() {
        panelWidth = Math.min(MAX_PANEL_WIDTH, Math.max(0, width - 16));
        panelHeight = Math.min(MAX_PANEL_HEIGHT, Math.max(0, height - 16));
        left = (width - panelWidth) / 2;
        top = (height - panelHeight) / 2;

        if (addressSelection != null) {
            buildAddressChoices();
            return;
        }

        idInput = new EditBox(font, left + 14, top + 50, panelWidth - 28, 20,
                Component.translatable("gui.cityregions_realestate.region_id"));
        idInput.setMaxLength(64);
        idInput.setFilter(value -> value.chars().noneMatch(Character::isWhitespace));
        idInput.setValue(pendingId);
        addRenderableWidget(idInput);

        int typeWidth = (panelWidth - 36) / 2;
        addRenderableWidget(Button.builder(typeLabel(), button -> {
            saveFieldValues();
            type = type == Region.Type.CITY ? Region.Type.PROPERTY : Region.Type.CITY;
            rebuildWidgets();
        }).bounds(left + 14, top + 78, typeWidth, 20).build());

        if (type == Region.Type.PROPERTY && !cities.isEmpty()) {
            addRenderableWidget(Button.builder(cityLabel(), button -> {
                saveFieldValues();
                cityIndex = (cityIndex + 1) % cities.size();
                rebuildWidgets();
            }).bounds(left + 22 + typeWidth, top + 78, panelWidth - typeWidth - 36, 20).build());

            streetSuggestionButton = addAddressField(
                    pendingStreet,
                    110,
                    64,
                    value -> streetInput = value,
                    AddressField.STREET
            );
            houseSuggestionButton = addAddressField(
                    pendingHouse,
                    140,
                    24,
                    value -> houseInput = value,
                    AddressField.HOUSE
            );
            unitInput = addAddressInput(
                    pendingUnit,
                    170,
                    32,
                    value -> unitInput = value
            );
        }

        submitButton = Button.builder(
                Component.translatable("gui.cityregions_realestate.create"),
                button -> createRegion()
        ).bounds(left + 14, top + panelHeight - 30, (panelWidth - 36) / 2, 20).build();
        addRenderableWidget(submitButton);
        addRenderableWidget(Button.builder(
                Component.translatable("gui.cityregions_realestate.cancel"),
                button -> onClose()
        ).bounds(left + 22 + (panelWidth - 36) / 2, top + panelHeight - 30,
                (panelWidth - 36) / 2, 20).build());

        idInput.setResponder(ignored -> updateSubmitButton());
        if (streetInput != null) {
            streetInput.setResponder(ignored -> {
                updateSubmitButton();
                updateSuggestionButtons();
            });
            houseInput.setResponder(ignored -> {
                updateSubmitButton();
                updateSuggestionButtons();
            });
            unitInput.setResponder(ignored -> {
                updateSubmitButton();
            });
        }
        updateSubmitButton();
        updateSuggestionButtons();
        setInitialFocus(idInput);
    }

    private Button addAddressField(
            String value,
            int rowY,
            int maxLength,
            java.util.function.Consumer<EditBox> inputConsumer,
            AddressField field
    ) {
        int selectorWidth = Math.min(140, Math.max(64, (panelWidth - 38) / 3));
        int inputWidth = Math.max(36, panelWidth - selectorWidth - 34);
        addAddressInput(value, rowY, maxLength, inputWidth, inputConsumer);

        Button selectExisting = Button.builder(
                Component.translatable("gui.cityregions_realestate.select_existing"),
                button -> openAddressChoices(field)
        ).bounds(left + panelWidth - selectorWidth - 14, top + rowY, selectorWidth, 20).build();
        addRenderableWidget(selectExisting);
        return selectExisting;
    }

    private EditBox addAddressInput(
            String value,
            int rowY,
            int maxLength,
            Consumer<EditBox> inputConsumer
    ) {
        return addAddressInput(value, rowY, maxLength, panelWidth - 28, inputConsumer);
    }

    private EditBox addAddressInput(
            String value,
            int rowY,
            int maxLength,
            int inputWidth,
            Consumer<EditBox> inputConsumer
    ) {
        EditBox input = new EditBox(font, left + 14, top + rowY, inputWidth, 20, Component.empty());
        input.setMaxLength(maxLength);
        input.setFilter(candidate -> candidate.chars().noneMatch(Character::isISOControl));
        input.setValue(value);
        addRenderableWidget(input);
        inputConsumer.accept(input);
        return input;
    }

    private void openAddressChoices(AddressField field) {
        saveFieldValues();
        addressSelection = field;
        addressPage = 0;
        rebuildWidgets();
    }

    private void buildAddressChoices() {
        List<String> choices = addressChoices();
        int pageSize = Math.max(1, Math.min(ADDRESS_CHOICE_PAGE_LIMIT, (panelHeight - 108) / 22));
        int pageCount = (choices.size() + pageSize - 1) / pageSize;
        addressPage = Math.min(addressPage, Math.max(0, pageCount - 1));

        addRenderableWidget(Button.builder(
                Component.translatable("gui.cityregions_realestate.back"),
                button -> {
                    addressSelection = null;
                    rebuildWidgets();
                }
        ).bounds(left + 8, top + 22, Math.min(72, panelWidth - 16), 20).build());

        for (int row = 0; row < pageSize; row++) {
            int index = addressPage * pageSize + row;
            if (index >= choices.size()) {
                break;
            }
            String choice = choices.get(index);
            addRenderableWidget(Button.builder(
                    Component.literal(font.plainSubstrByWidth(choice, panelWidth - 36)),
                    button -> selectAddressChoice(choice)
            ).bounds(left + 10, top + 48 + row * 22, panelWidth - 20, 20).build());
        }

        int paginationY = top + panelHeight - 30;
        int buttonWidth = Math.max(40, (panelWidth - 28) / 2);
        if (addressPage > 0) {
            addRenderableWidget(Button.builder(
                    Component.translatable("gui.cityregions_realestate.previous"),
                    button -> {
                        addressPage--;
                        rebuildWidgets();
                    }
            ).bounds(left + 10, paginationY, buttonWidth, 20).build());
        }
        if (addressPage + 1 < pageCount) {
            addRenderableWidget(Button.builder(
                    Component.translatable("gui.cityregions_realestate.next"),
                    button -> {
                        addressPage++;
                        rebuildWidgets();
                    }
            ).bounds(left + panelWidth - buttonWidth - 10, paginationY, buttonWidth, 20).build());
        }
    }

    private void selectAddressChoice(String choice) {
        if (addressSelection == AddressField.STREET) {
            pendingStreet = choice;
            pendingHouse = "";
            pendingUnit = "";
        } else if (addressSelection == AddressField.HOUSE) {
            pendingHouse = choice;
            pendingUnit = "";
        }
        addressSelection = null;
        addressPage = 0;
        rebuildWidgets();
    }

    private List<String> addressChoices() {
        return addressSelection == AddressField.STREET ? streetChoices() : houseChoices();
    }

    private List<String> streetChoices() {
        String cityId = selectedCityId();
        return addressSuggestions.stream()
                .filter(suggestion -> suggestion.cityId().equals(cityId))
                .map(AddressSuggestion::streetName)
                .distinct()
                .sorted(NaturalStringComparator.INSTANCE)
                .toList();
    }

    private List<String> houseChoices() {
        String cityId = selectedCityId();
        String street = streetInput == null ? pendingStreet.trim() : streetInput.getValue().trim();
        return addressSuggestions.stream()
                .filter(suggestion -> suggestion.cityId().equals(cityId)
                        && suggestion.streetName().equalsIgnoreCase(street))
                .map(AddressSuggestion::houseNumber)
                .distinct()
                .sorted(NaturalStringComparator.INSTANCE)
                .toList();
    }

    private void saveFieldValues() {
        pendingId = idInput.getValue();
        if (streetInput != null) {
            pendingStreet = streetInput.getValue();
            pendingHouse = houseInput.getValue();
            pendingUnit = unitInput.getValue();
        }
    }

    private void createRegion() {
        saveFieldValues();
        String id = pendingId.trim();
        if (id.isEmpty() || (type == Region.Type.PROPERTY && cities.isEmpty())) {
            return;
        }
        String cityId = type == Region.Type.PROPERTY ? selectedCityId() : "";
        RegionNetwork.requestCreateRegion(
                id,
                type,
                cityId,
                type == Region.Type.PROPERTY ? pendingStreet.trim() : "",
                type == Region.Type.PROPERTY ? pendingHouse.trim() : "",
                type == Region.Type.PROPERTY ? pendingUnit.trim() : ""
        );
    }

    private void updateSubmitButton() {
        boolean hasAddress = type == Region.Type.CITY
                || (!cities.isEmpty()
                && streetInput != null && !streetInput.getValue().isBlank()
                && houseInput != null && !houseInput.getValue().isBlank()
                && unitInput != null && !unitInput.getValue().isBlank());
        submitButton.active = !idInput.getValue().isBlank() && hasAddress && !hasDuplicateAddress();
    }

    private void updateSuggestionButtons() {
        if (streetSuggestionButton != null) {
            streetSuggestionButton.active = !streetChoices().isEmpty();
            houseSuggestionButton.active = !houseChoices().isEmpty();
        }
    }

    private boolean hasDuplicateAddress() {
        if (type != Region.Type.PROPERTY || streetInput == null || houseInput == null || unitInput == null) {
            return false;
        }
        String street = streetInput.getValue().trim();
        String house = houseInput.getValue().trim();
        String unit = unitInput.getValue().trim();
        return addressSuggestions.stream()
                .anyMatch(suggestion -> suggestion.cityId().equals(selectedCityId())
                        && suggestion.streetName().equalsIgnoreCase(street)
                        && suggestion.houseNumber().equalsIgnoreCase(house)
                        && suggestion.unitName().equalsIgnoreCase(unit));
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics);
        graphics.fill(left, top, left + panelWidth, top + panelHeight, 0xE8101722);
        graphics.renderOutline(left, top, panelWidth, panelHeight, 0xFF65758B);
        graphics.drawCenteredString(font, title, width / 2, top + 10, 0xFFFFFFFF);
        if (addressSelection != null) {
            Component heading = addressSelection == AddressField.STREET
                    ? Component.translatable("gui.cityregions_realestate.choose_street")
                    : Component.translatable(
                            "gui.cityregions_realestate.choose_house",
                            streetInput == null ? pendingStreet : streetInput.getValue().trim()
                    );
            graphics.drawString(font, heading, left + 10, top + 34, 0xFFE0E7F0);
            if (addressChoices().isEmpty()) {
                graphics.drawString(font, Component.translatable("gui.cityregions_realestate.empty_address_choices"),
                        left + 12, top + 58, 0xFFD0D8E2);
            }
            super.render(graphics, mouseX, mouseY, partialTick);
            return;
        }
        graphics.drawString(font, Component.translatable("gui.cityregions_realestate.selection_bounds",
                selection.minX(), selection.minY(), selection.minZ(),
                selection.maxX(), selection.maxY(), selection.maxZ()), left + 14, top + 30, 0xFFD0D8E2);
        graphics.drawString(font, Component.translatable("gui.cityregions_realestate.region_id"),
                left + 14, top + 39, 0xFFE0E7F0);
        if (type == Region.Type.PROPERTY && !cities.isEmpty()) {
            graphics.drawString(font, Component.translatable("gui.cityregions_realestate.street_name"),
                    left + 14, top + 99, 0xFFE0E7F0);
            graphics.drawString(font, Component.translatable("gui.cityregions_realestate.house_number"),
                    left + 14, top + 129, 0xFFE0E7F0);
            graphics.drawString(font, Component.translatable("gui.cityregions_realestate.unit_name"),
                    left + 14, top + 159, 0xFFE0E7F0);
        }
        if (type == Region.Type.PROPERTY && cities.isEmpty()) {
            graphics.drawString(font, Component.translatable("gui.cityregions_realestate.no_cities"),
                    left + 14, top + 112, 0xFFFFAA66);
        } else if (type == Region.Type.CITY) {
            graphics.drawString(font, Component.translatable("gui.cityregions_realestate.city_volume"),
                    left + 14, top + 112, 0xFFB7C2D0);
        } else {
            graphics.drawString(font, Component.translatable(hasDuplicateAddress()
                            ? "gui.cityregions_realestate.duplicate_address"
                            : "gui.cityregions_realestate.address_hint"),
                    left + 14, top + 202, 0xFFB7C2D0);
        }
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    private Component typeLabel() {
        return Component.translatable(
                "gui.cityregions_realestate.region_type",
                Component.translatable("gui.cityregions_realestate.type." + type.name().toLowerCase(Locale.ROOT))
        );
    }

    private Component cityLabel() {
        return Component.translatable("gui.cityregions_realestate.city_choice", selectedCityId());
    }

    private String selectedCityId() {
        return cities.get(cityIndex);
    }

    private enum AddressField {
        STREET,
        HOUSE
    }
}
