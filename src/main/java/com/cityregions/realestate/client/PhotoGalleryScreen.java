package com.cityregions.realestate.client;

import com.cityregions.realestate.network.RegionNetwork;
import com.cityregions.realestate.photo.PhotoCodec;
import com.cityregions.realestate.photo.PhotoStore;
import com.mojang.blaze3d.platform.NativeImage;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;
import net.minecraftforge.fml.loading.FMLPaths;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

/**
 * The photos of a listing: viewers flip through them, the owner also adds pictures from the screenshot
 * folders (EyeMod's and the game's own) and deletes them. Pictures are shrunk on the client before they
 * are sent, and the server shrinks and checks them again.
 */
@OnlyIn(Dist.CLIENT)
public final class PhotoGalleryScreen extends Screen {
    private static final int MAX_PANEL_WIDTH = 420;
    private static final int PANEL_HEIGHT = 250;
    private static final int CLIENT_MAX_INPUT_BYTES = 40_000_000;
    private static final int PICKER_ROWS = 6;

    private static final Map<String, ByteArrayOutputStream> INCOMING = new HashMap<>();

    private final String regionId;
    private final String titleText;
    private final boolean editable;
    private final Screen previous;
    private int count;
    private int slot;
    private boolean picking;
    private int pickerPage;
    private List<Path> pickerFiles = List.of();
    private final Map<Integer, Loaded> textures = new HashMap<>();
    private String status = "";
    private int left;
    private int top;
    private int panelWidth;

    private record Loaded(ResourceLocation location, int width, int height) {
    }

    private PhotoGalleryScreen(String regionId, String title, int count, boolean editable, Screen previous) {
        super(Component.translatable("gui.cityregions_realestate.photos_title", title));
        this.regionId = regionId;
        this.titleText = title;
        this.count = count;
        this.editable = editable;
        this.previous = previous;
    }

    public static void open(String regionId, String title, int count, boolean editable, Screen previous) {
        PhotoGalleryScreen screen = new PhotoGalleryScreen(regionId, title, count, editable, previous);
        Minecraft.getInstance().setScreen(screen);
        screen.requestCurrent();
    }

    private void requestCurrent() {
        if (count > 0 && !textures.containsKey(slot)) {
            RegionNetwork.requestPhoto(regionId, slot);
        }
    }

    /** Called for every packet from the server: a chunk of a photo, or (slot -1) the new photo count. */
    public static void receive(String regionId, int slot, int index, int total, byte[] data) {
        if (!(Minecraft.getInstance().screen instanceof PhotoGalleryScreen screen)
                || !screen.regionId.equals(regionId)) {
            return;
        }
        if (slot < 0) {
            screen.countChanged(total);
            return;
        }
        String key = regionId + "#" + slot;
        if (index == 0) {
            INCOMING.put(key, new ByteArrayOutputStream());
        }
        ByteArrayOutputStream buffer = INCOMING.get(key);
        if (buffer == null) {
            return;
        }
        buffer.writeBytes(data);
        if (index == total - 1) {
            INCOMING.remove(key);
            screen.show(slot, buffer.toByteArray());
        }
    }

    private void countChanged(int newCount) {
        releaseTextures();
        count = newCount;
        slot = Math.max(0, Math.min(slot, count - 1));
        picking = false;
        status = "";
        requestCurrent();
        rebuildWidgets();
    }

    private void show(int shownSlot, byte[] jpeg) {
        try {
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(jpeg));
            if (image == null) {
                return;
            }
            NativeImage pixels = new NativeImage(image.getWidth(), image.getHeight(), false);
            for (int y = 0; y < image.getHeight(); y++) {
                for (int x = 0; x < image.getWidth(); x++) {
                    int argb = image.getRGB(x, y);
                    int abgr = 0xFF000000 | (argb & 0xFF) << 16 | (argb >> 8 & 0xFF) << 8 | (argb >> 16 & 0xFF);
                    pixels.setPixelRGBA(x, y, abgr);
                }
            }
            ResourceLocation location = Minecraft.getInstance().getTextureManager()
                    .register("cityregions_photo", new DynamicTexture(pixels));
            Loaded old = textures.put(shownSlot, new Loaded(location, image.getWidth(), image.getHeight()));
            if (old != null) {
                Minecraft.getInstance().getTextureManager().release(old.location());
            }
        } catch (IOException ignored) {
            status = Component.translatable("gui.cityregions_realestate.photo_rejected").getString();
        }
    }

    private void releaseTextures() {
        for (Loaded loaded : textures.values()) {
            Minecraft.getInstance().getTextureManager().release(loaded.location());
        }
        textures.clear();
    }

    @Override
    protected void init() {
        panelWidth = Math.min(MAX_PANEL_WIDTH, width - 16);
        left = (width - panelWidth) / 2;
        top = Math.max(4, (height - PANEL_HEIGHT) / 2);
        int bottom = top + Math.min(PANEL_HEIGHT, height - 8) - 26;
        if (picking) {
            buildPicker(bottom);
            return;
        }
        int arrow = 30;
        Button back = Button.builder(Component.literal("◀"), button -> turn(-1))
                .bounds(left + 10, bottom - 26, arrow, 20).build();
        back.active = slot > 0;
        addRenderableWidget(back);
        Button next = Button.builder(Component.literal("▶"), button -> turn(1))
                .bounds(left + panelWidth - 10 - arrow, bottom - 26, arrow, 20).build();
        next.active = slot < count - 1;
        addRenderableWidget(next);
        if (editable) {
            int middle = panelWidth - 20 - 2 * arrow - 8;
            int half = (middle - 4) / 2;
            Button add = Button.builder(Component.translatable("gui.cityregions_realestate.photo_add"),
                    button -> {
                        picking = true;
                        pickerPage = 0;
                        pickerFiles = listScreenshots();
                        rebuildWidgets();
                    }).bounds(left + 14 + arrow, bottom - 26, half, 20).build();
            add.active = count < PhotoStore.MAX_PHOTOS;
            addRenderableWidget(add);
            Button delete = Button.builder(Component.translatable("gui.cityregions_realestate.photo_delete"),
                    button -> RegionNetwork.requestDeletePhoto(regionId, slot))
                    .bounds(left + 18 + arrow + half, bottom - 26, half, 20).build();
            delete.active = count > 0;
            addRenderableWidget(delete);
        }
        addRenderableWidget(Button.builder(Component.translatable("gui.cityregions_realestate.back"),
                button -> onClose()).bounds(left + 10, bottom, panelWidth - 20, 20).build());
    }

    private void turn(int delta) {
        slot = Math.max(0, Math.min(count - 1, slot + delta));
        requestCurrent();
        rebuildWidgets();
    }

    private List<Path> listScreenshots() {
        List<Path> result = new ArrayList<>();
        Path game = FMLPaths.GAMEDIR.get().resolve("screenshots");
        for (Path folder : List.of(game.resolve("eyemod"), game, FMLPaths.GAMEDIR.get().resolve("screenshots")
                .resolve("cityphone"))) {
            if (!Files.isDirectory(folder)) {
                continue;
            }
            try (Stream<Path> files = Files.list(folder)) {
                files.filter(Files::isRegularFile).filter(path -> {
                    String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
                    return name.endsWith(".png") || name.endsWith(".jpg") || name.endsWith(".jpeg");
                }).forEach(result::add);
            } catch (IOException ignored) {
                // An unreadable folder simply offers no pictures.
            }
        }
        result.sort(Comparator.comparingLong((Path path) -> path.toFile().lastModified()).reversed());
        return result.size() > 60 ? new ArrayList<>(result.subList(0, 60)) : result;
    }

    private void buildPicker(int bottom) {
        int pages = Math.max(1, (pickerFiles.size() + PICKER_ROWS - 1) / PICKER_ROWS);
        pickerPage = Math.max(0, Math.min(pickerPage, pages - 1));
        for (int i = 0; i < PICKER_ROWS; i++) {
            int index = pickerPage * PICKER_ROWS + i;
            if (index >= pickerFiles.size()) {
                break;
            }
            Path file = pickerFiles.get(index);
            String label = file.getParent().getFileName() + "/" + file.getFileName();
            addRenderableWidget(Button.builder(Component.literal(font.plainSubstrByWidth(label, panelWidth - 40)),
                    button -> upload(file)).bounds(left + 10, top + 34 + i * 24, panelWidth - 20, 20).build());
        }
        int half = (panelWidth - 24) / 2;
        Button previousPage = Button.builder(Component.literal("◀"), button -> {
            pickerPage--;
            rebuildWidgets();
        }).bounds(left + 10, bottom - 26, half, 20).build();
        previousPage.active = pickerPage > 0;
        addRenderableWidget(previousPage);
        Button nextPage = Button.builder(Component.literal("▶"), button -> {
            pickerPage++;
            rebuildWidgets();
        }).bounds(left + 14 + half, bottom - 26, half, 20).build();
        nextPage.active = pickerPage < pages - 1;
        addRenderableWidget(nextPage);
        addRenderableWidget(Button.builder(Component.translatable("gui.cityregions_realestate.back"), button -> {
            picking = false;
            rebuildWidgets();
        }).bounds(left + 10, bottom, panelWidth - 20, 20).build());
    }

    private void upload(Path file) {
        try {
            if (Files.size(file) > CLIENT_MAX_INPUT_BYTES) {
                status = Component.translatable("gui.cityregions_realestate.photo_rejected").getString();
                return;
            }
            byte[] jpeg = PhotoCodec.reencode(Files.readAllBytes(file), PhotoCodec.MAX_SIDE, CLIENT_MAX_INPUT_BYTES);
            RegionNetwork.sendPhotoToServer(regionId, jpeg);
            status = Component.translatable("gui.cityregions_realestate.photo_sending").getString();
            picking = false;
            rebuildWidgets();
        } catch (IOException exception) {
            status = Component.translatable("gui.cityregions_realestate.photo_rejected").getString();
        }
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics);
        int panelHeight = Math.min(PANEL_HEIGHT, height - 8);
        graphics.fill(left, top, left + panelWidth, top + panelHeight, 0xE8101722);
        graphics.renderOutline(left, top, panelWidth, panelHeight, 0xFF65758B);
        graphics.drawString(font, font.plainSubstrByWidth(title.getString(), panelWidth - 20), left + 10, top + 10,
                0xFFFFFFFF);
        if (picking) {
            graphics.drawString(font, Component.translatable("gui.cityregions_realestate.photo_pick"),
                    left + 10, top + 22, 0xFFB7C2D0);
            if (pickerFiles.isEmpty()) {
                graphics.drawString(font, Component.translatable("gui.cityregions_realestate.photo_none_found"),
                        left + 10, top + 40, 0xFFE0E7F0);
            }
        } else {
            int areaTop = top + 26;
            int areaWidth = panelWidth - 20;
            int areaHeight = panelHeight - 26 - 26 - 34;
            Loaded loaded = textures.get(slot);
            if (count == 0) {
                graphics.drawCenteredString(font, Component.translatable("gui.cityregions_realestate.photos_empty"),
                        left + panelWidth / 2, areaTop + areaHeight / 2, 0xFFB7C2D0);
            } else if (loaded == null) {
                graphics.drawCenteredString(font, Component.translatable("gui.cityregions_realestate.photo_loading"),
                        left + panelWidth / 2, areaTop + areaHeight / 2, 0xFFB7C2D0);
            } else {
                double scale = Math.min((double) areaWidth / loaded.width(), (double) areaHeight / loaded.height());
                int drawWidth = Math.max(1, (int) (loaded.width() * scale));
                int drawHeight = Math.max(1, (int) (loaded.height() * scale));
                int x = left + 10 + (areaWidth - drawWidth) / 2;
                int y = areaTop + (areaHeight - drawHeight) / 2;
                graphics.blit(loaded.location(), x, y, drawWidth, drawHeight, 0f, 0f,
                        loaded.width(), loaded.height(), loaded.width(), loaded.height());
            }
            if (count > 0) {
                graphics.drawCenteredString(font, (slot + 1) + " / " + count, left + panelWidth / 2,
                        top + panelHeight - 26 - 26 - 8 - 14 + 22, 0xFFE0E7F0);
            }
        }
        if (!status.isEmpty()) {
            graphics.drawString(font, font.plainSubstrByWidth(status, panelWidth - 20), left + 10,
                    top + panelHeight - 66, 0xFFFFD27F);
        }
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    @Override
    public void onClose() {
        releaseTextures();
        Minecraft.getInstance().setScreen(previous);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
