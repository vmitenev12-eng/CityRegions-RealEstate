package com.cityregions.realestate.client;

import com.cityregions.realestate.network.RegionNetwork;
import com.cityregions.realestate.network.RegionNetwork.AccessInfo;
import com.cityregions.realestate.network.RegionNetwork.AccessOperation;
import com.cityregions.realestate.network.RegionNetwork.RegionInfo;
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
public final class RegionAccessScreen extends Screen {
    private static final int MAX_PANEL_WIDTH = 520;
    private static final int MAX_PANEL_HEIGHT = 310;

    private final List<RegionInfo> regions;
    private final String regionId;
    private int panelWidth;
    private int panelHeight;
    private int left;
    private int top;
    private int listTop;
    private int pageSize;
    private int memberPage;
    private int blacklistPage;
    private EditBox playerNameInput;

    private RegionAccessScreen(List<RegionInfo> regions, String regionId) {
        super(Component.translatable("gui.cityregions_realestate.access_title"));
        this.regions = List.copyOf(regions);
        this.regionId = regionId;
    }

    public static void open(List<RegionInfo> regions, String regionId) {
        Minecraft.getInstance().setScreen(new RegionAccessScreen(regions, regionId));
    }

    @Override
    protected void init() {
        panelWidth = Math.min(MAX_PANEL_WIDTH, Math.max(0, width - 12));
        panelHeight = Math.min(MAX_PANEL_HEIGHT, Math.max(0, height - 12));
        left = (width - panelWidth) / 2;
        top = (height - panelHeight) / 2;
        RegionInfo region = selectedRegion();
        boolean hasOwner = region != null && region.type().equals(Region.Type.PROPERTY.name());
        int sideWidth = Math.min(78, Math.max(48, (panelWidth - 24) / 4));

        addRenderableWidget(Button.builder(
                Component.translatable("gui.cityregions_realestate.back"),
                button -> RegionManagementScreen.open(regions, regionId)
        ).bounds(left + 8, top + 23, sideWidth, 20).build());
        addRenderableWidget(Button.builder(
                Component.translatable("gui.cityregions_realestate.refresh"),
                button -> RegionNetwork.requestAccessRefresh(regionId)
        ).bounds(left + panelWidth - sideWidth - 8, top + 23, sideWidth, 20).build());

        playerNameInput = new EditBox(font, left + 10, top + 51,
                Math.max(40, panelWidth - (hasOwner ? sideWidth + 34 : 20)), 20,
                Component.translatable("gui.cityregions_realestate.player_name"));
        playerNameInput.setMaxLength(16);
        playerNameInput.setFilter(value -> value.matches("[A-Za-z0-9_]*"));
        addRenderableWidget(playerNameInput);

        if (hasOwner) {
            addRenderableWidget(Button.builder(
                    Component.translatable("gui.cityregions_realestate.set_owner"),
                    button -> submit(AccessOperation.SET_OWNER)
            ).bounds(left + panelWidth - sideWidth - 10, top + 51, sideWidth, 20).build());
        }

        int actionY = top + 76;
        int actionWidth = (panelWidth - 28) / 2;
        addRenderableWidget(Button.builder(
                Component.translatable("gui.cityregions_realestate.add_member"),
                button -> submit(AccessOperation.ADD_MEMBER)
        ).bounds(left + 10, actionY, actionWidth, 20).build());
        addRenderableWidget(Button.builder(
                Component.translatable("gui.cityregions_realestate.add_blacklist"),
                button -> submit(AccessOperation.ADD_BLACKLIST)
        ).bounds(left + 18 + actionWidth, actionY, actionWidth, 20).build());

        listTop = top + 116;
        pageSize = Math.max(1, Math.min(6, (panelHeight - 150) / 22));
        addListButtons(region == null ? List.of() : region.members(), memberPage, true);
        addListButtons(region == null ? List.of() : region.blacklist(), blacklistPage, false);
        addPagination(region == null ? 0 : region.members().size(), memberPage, true);
        addPagination(region == null ? 0 : region.blacklist().size(), blacklistPage, false);
        setInitialFocus(playerNameInput);
    }

    private void submit(AccessOperation operation) {
        String playerName = playerNameInput.getValue().trim();
        if (!playerName.isEmpty()) {
            RegionNetwork.requestAccessChange(regionId, operation, playerName);
        }
    }

    private void addListButtons(List<AccessInfo> entries, int page, boolean members) {
        int columnWidth = (panelWidth - 30) / 2;
        int columnX = left + 10 + (members ? 0 : columnWidth + 10);
        int removeWidth = Math.min(50, Math.max(34, columnWidth / 3));
        for (int row = 0; row < pageSize; row++) {
            int index = page * pageSize + row;
            if (index >= entries.size()) {
                break;
            }
            AccessInfo entry = entries.get(index);
            AccessOperation operation = members ? AccessOperation.REMOVE_MEMBER : AccessOperation.REMOVE_BLACKLIST;
            addRenderableWidget(Button.builder(
                    Component.translatable("gui.cityregions_realestate.remove_short"),
                    button -> RegionNetwork.requestAccessChange(regionId, operation, entry.playerId())
            ).bounds(
                    columnX + columnWidth - removeWidth,
                    listTop + row * 22,
                    removeWidth,
                    20
            ).build());
        }
    }

    private void addPagination(int entryCount, int page, boolean members) {
        int columnWidth = (panelWidth - 30) / 2;
        int columnX = left + 10 + (members ? 0 : columnWidth + 10);
        int buttonWidth = (columnWidth - 4) / 2;
        int y = listTop + pageSize * 22 + 2;
        Button previous = Button.builder(
                Component.translatable("gui.cityregions_realestate.previous"),
                button -> {
                    if (members) {
                        memberPage--;
                    } else {
                        blacklistPage--;
                    }
                    rebuildWidgets();
                }
        ).bounds(columnX, y, buttonWidth, 20).build();
        previous.active = page > 0;
        addRenderableWidget(previous);

        Button next = Button.builder(
                Component.translatable("gui.cityregions_realestate.next"),
                button -> {
                    if (members) {
                        memberPage++;
                    } else {
                        blacklistPage++;
                    }
                    rebuildWidgets();
                }
        ).bounds(columnX + buttonWidth + 4, y, buttonWidth, 20).build();
        next.active = (page + 1) * pageSize < entryCount;
        addRenderableWidget(next);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics);
        graphics.fill(left, top, left + panelWidth, top + panelHeight, 0xE8101722);
        graphics.renderOutline(left, top, panelWidth, panelHeight, 0xFF65758B);
        graphics.drawCenteredString(font, title, width / 2, top + 7, 0xFFFFFFFF);
        RegionInfo region = selectedRegion();
        if (region == null) {
            graphics.drawString(font, Component.translatable("gui.cityregions_realestate.region_missing"),
                    left + 10, top + 50, 0xFFFF7777);
        } else {
            graphics.drawString(font, Component.literal(region.id()), left + 94, top + 29, 0xFFE0E7F0);
            if (region.type().equals(Region.Type.PROPERTY.name())) {
                Component owner = region.ownerName().isEmpty()
                        ? Component.translatable("gui.cityregions_realestate.owner_unknown")
                        : Component.literal(region.ownerName());
                graphics.drawString(font, Component.translatable("gui.cityregions_realestate.owner", owner),
                        left + 10, top + 37, 0xFFD0D8E2);
            }
            renderEntries(graphics, region.members(), true);
            renderEntries(graphics, region.blacklist(), false);
        }

        int columnWidth = (panelWidth - 30) / 2;
        graphics.drawString(font, Component.translatable("gui.cityregions_realestate.members"),
                left + 10, top + 101, 0xFFE0E7F0);
        graphics.drawString(font, Component.translatable("gui.cityregions_realestate.blacklist"),
                left + columnWidth + 20, top + 101, 0xFFE0E7F0);
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    private void renderEntries(GuiGraphics graphics, List<AccessInfo> entries, boolean members) {
        int columnWidth = (panelWidth - 30) / 2;
        int columnX = left + 10 + (members ? 0 : columnWidth + 10);
        int removeWidth = Math.min(50, Math.max(34, columnWidth / 3));
        for (int row = 0; row < pageSize; row++) {
            int index = (members ? memberPage : blacklistPage) * pageSize + row;
            if (index >= entries.size()) {
                break;
            }
            AccessInfo entry = entries.get(index);
            String name = entry.playerName().isEmpty()
                    ? entry.playerId().substring(0, Math.min(8, entry.playerId().length()))
                    : entry.playerName();
            graphics.drawString(font, font.plainSubstrByWidth(name, columnWidth - removeWidth - 6),
                    columnX, listTop + row * 22 + 6, 0xFFD0D8E2);
        }
    }

    private RegionInfo selectedRegion() {
        return regions.stream().filter(region -> region.id().equals(regionId)).findFirst().orElse(null);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
