package com.cityregions.realestate.client;

import com.cityregions.realestate.network.RegionNetwork;
import com.cityregions.realestate.region.Region;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.MultiLineEditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.util.List;

/**
 * The free-text description of a property. It lives on its own screen so that the listing stays short:
 * the owner edits it here, everyone else only reads it.
 */
@OnlyIn(Dist.CLIENT)
public final class DescriptionScreen extends Screen {
    private static final int MAX_PANEL_WIDTH = 420;
    private static final int PANEL_HEIGHT = 250;

    private final String regionId;
    private final String text;
    private final boolean editable;
    private final int photoCount;
    private final Screen previous;
    private MultiLineEditBox editor;
    private String draft;
    private List<FormattedCharSequence> lines = List.of();
    private int firstLine;
    private int visibleLines;
    private int left;
    private int top;
    private int panelWidth;

    private DescriptionScreen(String regionId, String title, String text, boolean editable, int photoCount,
                              Screen previous) {
        this.photoCount = photoCount;
        super(Component.translatable("gui.cityregions_realestate.description_title", title));
        this.regionId = regionId;
        this.text = text;
        this.draft = text;
        this.editable = editable;
        this.previous = previous;
    }

    public static void open(String regionId, String title, String text, boolean editable, int photoCount) {
        Minecraft minecraft = Minecraft.getInstance();
        Screen current = minecraft.screen instanceof DescriptionScreen existing ? existing.previous : minecraft.screen;
        minecraft.setScreen(new DescriptionScreen(regionId, title, text, editable, photoCount, current));
    }

    @Override
    protected void init() {
        panelWidth = Math.min(MAX_PANEL_WIDTH, width - 16);
        left = (width - panelWidth) / 2;
        top = Math.max(4, (height - PANEL_HEIGHT) / 2);
        int panelHeight = Math.min(PANEL_HEIGHT, height - 8);
        int bodyTop = top + 30;
        int bodyHeight = panelHeight - 64 - (editable ? 34 : 0);
        int buttonTop = top + panelHeight - 26;
        Component photosLabel = Component.translatable("gui.cityregions_realestate.photos", photoCount);
        if (editable) {
            addRenderableWidget(Button.builder(photosLabel, button -> openPhotos())
                    .bounds(left + 10, buttonTop - 24, panelWidth - 20, 20).build());
            editor = new MultiLineEditBox(font, left + 10, bodyTop, panelWidth - 20, bodyHeight,
                    Component.translatable("gui.cityregions_realestate.description_hint"), Component.empty());
            editor.setCharacterLimit(Region.MAX_DESCRIPTION_LENGTH);
            editor.setValue(draft);
            editor.setValueListener(value -> draft = value);
            addRenderableWidget(editor);
            int half = (panelWidth - 24) / 2;
            addRenderableWidget(Button.builder(Component.translatable("gui.cityregions_realestate.save"),
                    button -> RegionNetwork.requestSetDescription(regionId, draft)
            ).bounds(left + 10, buttonTop, half, 20).build());
            addRenderableWidget(Button.builder(Component.translatable("gui.cityregions_realestate.back"),
                    button -> onClose()
            ).bounds(left + 14 + half, buttonTop, half, 20).build());
        } else {
            lines = font.split(Component.literal(text.isEmpty()
                    ? Component.translatable("gui.cityregions_realestate.description_empty").getString()
                    : text), panelWidth - 50);
            visibleLines = Math.max(1, bodyHeight / 10);
            firstLine = Math.min(firstLine, Math.max(0, lines.size() - visibleLines));
            addRenderableWidget(Button.builder(Component.literal("▲"), button -> scroll(-visibleLines + 1))
                    .bounds(left + panelWidth - 34, bodyTop, 24, 24).build());
            addRenderableWidget(Button.builder(Component.literal("▼"), button -> scroll(visibleLines - 1))
                    .bounds(left + panelWidth - 34, bodyTop + bodyHeight - 24, 24, 24).build());
            int half = (panelWidth - 24) / 2;
            Button photos = Button.builder(photosLabel, button -> openPhotos())
                    .bounds(left + 10, buttonTop, half, 20).build();
            photos.active = photoCount > 0;
            addRenderableWidget(photos);
            addRenderableWidget(Button.builder(Component.translatable("gui.cityregions_realestate.back"),
                    button -> onClose()
            ).bounds(left + 14 + half, buttonTop, half, 20).build());
        }
    }

    private void openPhotos() {
        PhotoGalleryScreen.open(regionId, title.getString(), photoCount, editable, this);
    }

    private void scroll(int delta) {
        firstLine = Math.max(0, Math.min(Math.max(0, lines.size() - visibleLines), firstLine + delta));
    }

    @Override
    public boolean mouseScrolled(double mouseX, double mouseY, double delta) {
        if (!editable) {
            scroll(delta > 0 ? -2 : 2);
            return true;
        }
        return super.mouseScrolled(mouseX, mouseY, delta);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics);
        int panelHeight = Math.min(PANEL_HEIGHT, height - 8);
        graphics.fill(left, top, left + panelWidth, top + panelHeight, 0xE8101722);
        graphics.renderOutline(left, top, panelWidth, panelHeight, 0xFF65758B);
        graphics.drawString(font, font.plainSubstrByWidth(title.getString(), panelWidth - 20), left + 10, top + 10,
                0xFFFFFFFF);
        if (editable) {
            graphics.drawString(font, Component.translatable("gui.cityregions_realestate.description_counter",
                    draft.length(), Region.MAX_DESCRIPTION_LENGTH), left + 10, top + panelHeight - 64, 0xFFB7C2D0);
        } else {
            int y = top + 34;
            for (int i = firstLine; i < Math.min(lines.size(), firstLine + visibleLines); i++) {
                graphics.drawString(font, lines.get(i), left + 12, y, 0xFFE0E7F0);
                y += 10;
            }
        }
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public void onClose() {
        Minecraft.getInstance().setScreen(previous);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
