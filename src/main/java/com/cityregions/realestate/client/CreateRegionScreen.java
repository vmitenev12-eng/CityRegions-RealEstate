package com.cityregions.realestate.client;

import com.cityregions.realestate.network.RegionNetwork;
import com.cityregions.realestate.network.RegionNetwork.CreateOption;
import com.cityregions.realestate.region.Cuboid;
import com.cityregions.realestate.region.RegionKind;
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

/**
 * Registration form. The parent is detected from the selection on the server, so only the new part of the
 * address is typed: street and number for a house, a single number below that.
 */
@OnlyIn(Dist.CLIENT)
public final class CreateRegionScreen extends Screen {
    private static final int MAX_PANEL_WIDTH = 420;
    private static final int MAX_PANEL_HEIGHT = 210;

    private final Cuboid selection;
    private final List<CreateOption> options;
    private final List<String> streets;
    private int optionIndex;
    private int streetIndex = -1;
    private int left;
    private int top;
    private int panelWidth;
    private int panelHeight;
    private EditBox streetInput;
    private EditBox numberInput;
    private Button submitButton;
    private String pendingStreet = "";
    private String pendingNumber = "";

    private CreateRegionScreen(Cuboid selection, List<CreateOption> options, List<String> streets) {
        super(Component.translatable("gui.cityregions_realestate.create_title"));
        this.selection = selection;
        this.options = List.copyOf(options);
        this.streets = streets.stream().sorted(NaturalStringComparator.INSTANCE).toList();
        // Start with the deepest kind the selection fits into.
        for (int i = 0; i < this.options.size(); i++) {
            if (!this.options.get(i).parentId().isEmpty()) {
                optionIndex = i;
            }
        }
    }

    public static void open(Cuboid selection, List<CreateOption> options, List<String> streets) {
        Minecraft.getInstance().setScreen(new CreateRegionScreen(selection, options, streets));
    }

    @Override
    protected void init() {
        panelWidth = Math.min(MAX_PANEL_WIDTH, Math.max(0, width - 16));
        panelHeight = Math.min(MAX_PANEL_HEIGHT, Math.max(0, height - 16));
        left = (width - panelWidth) / 2;
        top = (height - panelHeight) / 2;
        streetInput = null;
        numberInput = null;

        Button typeButton = Button.builder(Component.translatable(
                "gui.cityregions_realestate.region_type", kindName(option().kind())
        ), button -> {
            saveFieldValues();
            optionIndex = (optionIndex + 1) % options.size();
            pendingNumber = "";
            rebuildWidgets();
        }).bounds(left + 14, top + 40, panelWidth - 28, 20).build();
        typeButton.active = options.size() > 1;
        addRenderableWidget(typeButton);

        RegionKind kind = option().kind();
        if (isAvailable()) {
            if (kind == RegionKind.HOUSE) {
                int chooserWidth = streets.isEmpty() ? 0 : Math.min(130, (panelWidth - 34) / 3);
                streetInput = createInput(pendingStreet, top + 86, 64, panelWidth - 28 - chooserWidth
                        - (chooserWidth == 0 ? 0 : 6));
                if (chooserWidth > 0) {
                    addRenderableWidget(Button.builder(
                            Component.translatable("gui.cityregions_realestate.select_existing"),
                            button -> {
                                streetIndex = (streetIndex + 1) % streets.size();
                                streetInput.setValue(streets.get(streetIndex));
                            }
                    ).bounds(left + panelWidth - chooserWidth - 14, top + 86, chooserWidth, 20).build());
                }
            }
            numberInput = createInput(
                    pendingNumber,
                    top + (kind == RegionKind.HOUSE ? 120 : 108),
                    kind == RegionKind.CITY ? 64 : kind == RegionKind.HOUSE ? 24 : 32,
                    panelWidth - 28
            );
        }

        int buttonWidth = (panelWidth - 36) / 2;
        submitButton = Button.builder(
                Component.translatable("gui.cityregions_realestate.create"),
                button -> createRegion()
        ).bounds(left + 14, top + panelHeight - 30, buttonWidth, 20).build();
        addRenderableWidget(submitButton);
        addRenderableWidget(Button.builder(
                Component.translatable("gui.cityregions_realestate.cancel"),
                button -> onClose()
        ).bounds(left + 22 + buttonWidth, top + panelHeight - 30, buttonWidth, 20).build());

        if (streetInput != null) {
            streetInput.setResponder(ignored -> updateSubmitButton());
        }
        if (numberInput != null) {
            numberInput.setResponder(ignored -> updateSubmitButton());
            setInitialFocus(streetInput != null ? streetInput : numberInput);
        }
        updateSubmitButton();
    }

    private EditBox createInput(String value, int y, int maxLength, int inputWidth) {
        EditBox input = new EditBox(font, left + 14, y, inputWidth, 20, Component.empty());
        input.setMaxLength(maxLength);
        input.setFilter(candidate -> candidate.chars().noneMatch(Character::isISOControl));
        input.setValue(value);
        addRenderableWidget(input);
        return input;
    }

    private CreateOption option() {
        return options.get(optionIndex);
    }

    private boolean isAvailable() {
        return option().kind() == RegionKind.CITY || !option().parentId().isEmpty();
    }

    private void saveFieldValues() {
        if (streetInput != null) {
            pendingStreet = streetInput.getValue();
        }
        if (numberInput != null) {
            pendingNumber = numberInput.getValue();
        }
    }

    private void createRegion() {
        saveFieldValues();
        RegionKind kind = option().kind();
        String value = pendingNumber.trim();
        RegionNetwork.requestCreateRegion(
                kind,
                kind == RegionKind.CITY ? value : "",
                kind == RegionKind.HOUSE ? pendingStreet.trim() : "",
                kind == RegionKind.CITY ? "" : value
        );
    }

    private void updateSubmitButton() {
        submitButton.active = isAvailable()
                && numberInput != null && !numberInput.getValue().isBlank()
                && (streetInput == null || !streetInput.getValue().isBlank())
                && (option().kind() != RegionKind.CITY
                || numberInput.getValue().chars().noneMatch(Character::isWhitespace));
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics);
        graphics.fill(left, top, left + panelWidth, top + panelHeight, 0xE8101722);
        graphics.renderOutline(left, top, panelWidth, panelHeight, 0xFF65758B);
        graphics.drawCenteredString(font, title, width / 2, top + 8, 0xFFFFFFFF);
        draw(graphics, Component.translatable("gui.cityregions_realestate.selection_bounds",
                selection.minX(), selection.minY(), selection.minZ(),
                selection.maxX(), selection.maxY(), selection.maxZ()), top + 24);

        CreateOption option = option();
        if (!isAvailable()) {
            draw(graphics, Component.translatable("gui.cityregions_realestate.no_parent."
                    + option.kind().name().toLowerCase(Locale.ROOT)), top + 78);
        } else if (option.kind() == RegionKind.CITY) {
            draw(graphics, Component.translatable("gui.cityregions_realestate.city_volume"), top + 68);
            draw(graphics, Component.translatable("gui.cityregions_realestate.region_id"), top + 97);
        } else if (option.kind() == RegionKind.HOUSE) {
            draw(graphics, Component.translatable("gui.cityregions_realestate.city_choice", option.parentId()),
                    top + 64);
            draw(graphics, Component.translatable("gui.cityregions_realestate.street_name"), top + 76);
            draw(graphics, Component.translatable("gui.cityregions_realestate.house_number"), top + 110);
        } else {
            draw(graphics, Component.literal(AddressText.of(
                    option.streetName(),
                    option.houseNumber(),
                    option.entranceNumber(),
                    option.unitName(),
                    ""
            )), top + 76);
            draw(graphics, Component.translatable("gui.cityregions_realestate.number."
                    + option.kind().name().toLowerCase(Locale.ROOT)), top + 97);
        }
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    private void draw(GuiGraphics graphics, Component text, int y) {
        graphics.drawString(font, font.plainSubstrByWidth(text.getString(), panelWidth - 28),
                left + 14, y, 0xFFD0D8E2);
    }

    private static Component kindName(RegionKind kind) {
        return Component.translatable("gui.cityregions_realestate.kind." + kind.name().toLowerCase(Locale.ROOT));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
