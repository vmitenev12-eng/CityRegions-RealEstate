package com.cityregions.realestate.client;

import com.cityregions.realestate.network.RegionNetwork;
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

@OnlyIn(Dist.CLIENT)
public final class CreateRegionScreen extends Screen {
    private static final int PANEL_WIDTH = 320;
    private static final int PANEL_HEIGHT = 210;

    private final Cuboid selection;
    private final List<String> cities;
    private Region.Type type = Region.Type.CITY;
    private int cityIndex;
    private int left;
    private int top;
    private EditBox idInput;
    private Button submitButton;
    private String pendingId = "";

    private CreateRegionScreen(Cuboid selection, List<String> cities) {
        super(Component.translatable("gui.cityregions_realestate.create_title"));
        this.selection = selection;
        this.cities = List.copyOf(cities);
    }

    public static void open(Cuboid selection, List<String> cities) {
        Minecraft.getInstance().setScreen(new CreateRegionScreen(selection, cities));
    }

    @Override
    protected void init() {
        left = (width - PANEL_WIDTH) / 2;
        top = (height - PANEL_HEIGHT) / 2;
        idInput = new EditBox(font, left + 14, top + 55, PANEL_WIDTH - 28, 20,
                Component.translatable("gui.cityregions_realestate.region_id"));
        idInput.setMaxLength(64);
        idInput.setFilter(value -> value.chars().noneMatch(Character::isWhitespace));
        idInput.setValue(pendingId);
        addRenderableWidget(idInput);

        addRenderableWidget(Button.builder(typeLabel(), button -> {
            pendingId = idInput.getValue();
            type = type == Region.Type.CITY ? Region.Type.PROPERTY : Region.Type.CITY;
            rebuildWidgets();
        }).bounds(left + 14, top + 84, 138, 20).build());

        if (type == Region.Type.PROPERTY && !cities.isEmpty()) {
            addRenderableWidget(Button.builder(cityLabel(), button -> {
                pendingId = idInput.getValue();
                cityIndex = (cityIndex + 1) % cities.size();
                rebuildWidgets();
            }).bounds(left + 158, top + 84, PANEL_WIDTH - 172, 20).build());
        }

        submitButton = Button.builder(
                Component.translatable("gui.cityregions_realestate.create"),
                button -> createRegion()
        ).bounds(left + 14, top + 176, 140, 20).build();
        updateSubmitButton();
        idInput.setResponder(ignored -> updateSubmitButton());
        addRenderableWidget(submitButton);
        addRenderableWidget(Button.builder(
                Component.translatable("gui.cityregions_realestate.cancel"),
                button -> onClose()
        ).bounds(left + 166, top + 176, PANEL_WIDTH - 180, 20).build());
        setInitialFocus(idInput);
    }

    private void createRegion() {
        String id = idInput.getValue().trim();
        if (id.isEmpty() || (type == Region.Type.PROPERTY && cities.isEmpty())) {
            return;
        }
        String cityId = type == Region.Type.PROPERTY ? cities.get(cityIndex) : "";
        RegionNetwork.requestCreateRegion(id, type, cityId);
    }

    private void updateSubmitButton() {
        submitButton.active = !idInput.getValue().isBlank()
                && (type == Region.Type.CITY || !cities.isEmpty());
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics);
        graphics.fill(left, top, left + PANEL_WIDTH, top + PANEL_HEIGHT, 0xE8101722);
        graphics.renderOutline(left, top, PANEL_WIDTH, PANEL_HEIGHT, 0xFF65758B);
        graphics.drawCenteredString(font, title, width / 2, top + 12, 0xFFFFFFFF);
        graphics.drawString(font, Component.translatable("gui.cityregions_realestate.selection_bounds",
                selection.minX(), selection.minY(), selection.minZ(),
                selection.maxX(), selection.maxY(), selection.maxZ()), left + 14, top + 31, 0xFFD0D8E2);
        if (type == Region.Type.PROPERTY && cities.isEmpty()) {
            graphics.drawString(font, Component.translatable("gui.cityregions_realestate.no_cities"),
                    left + 14, top + 112, 0xFFFFAA66);
        } else if (type == Region.Type.CITY) {
            graphics.drawString(font, Component.translatable("gui.cityregions_realestate.city_volume"),
                    left + 14, top + 112, 0xFFB7C2D0);
        } else {
            graphics.drawString(font, Component.translatable("gui.cityregions_realestate.choose_city"),
                    left + 14, top + 112, 0xFFB7C2D0);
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
                Component.translatable("gui.cityregions_realestate.type." + type.name().toLowerCase(java.util.Locale.ROOT))
        );
    }

    private Component cityLabel() {
        return Component.translatable("gui.cityregions_realestate.city_choice", cities.get(cityIndex));
    }
}
