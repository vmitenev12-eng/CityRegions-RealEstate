package com.cityregions.realestate.client;

import com.cityregions.realestate.network.RegionNetwork;
import com.cityregions.realestate.network.RegionNetwork.AccessInfo;
import com.cityregions.realestate.network.RegionNetwork.RegionInfo;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.api.distmarker.OnlyIn;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@OnlyIn(Dist.CLIENT)
public final class RentalManagementScreen extends Screen {
    private static final DateTimeFormatter DATE_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm", Locale.ROOT);
    private static final int APPLICANTS_PER_PAGE = 3;

    private final List<RegionInfo> regions;
    private final String selectedId;
    private final boolean canManage;
    private final RegionInfo selected;
    private int applicantPage;
    private EditBox amountInput;
    private String error = "";

    private RentalManagementScreen(List<RegionInfo> regions, String selectedId, boolean canManage) {
        super(Component.translatable("economy.cityregions_realestate.rental_title"));
        this.regions = List.copyOf(regions);
        this.selectedId = selectedId;
        this.canManage = canManage;
        selected = regions.stream().filter(region -> region.id().equals(selectedId)).findFirst().orElse(null);
    }

    public static void open(List<RegionInfo> regions, String selectedId, boolean canManage) {
        Minecraft.getInstance().setScreen(new RentalManagementScreen(regions, selectedId, canManage));
    }

    @Override
    protected void init() {
        int panelWidth = Math.min(420, width - 16);
        int left = (width - panelWidth) / 2;
        int top = (height - 270) / 2;
        addRenderableWidget(Button.builder(
                Component.translatable("gui.cityregions_realestate.back"),
                button -> RegionNetwork.requestRefresh(selectedId)
        ).bounds(left + 8, top + 22, 72, 20).build());
        addRenderableWidget(Button.builder(
                Component.translatable("gui.cityregions_realestate.refresh"),
                button -> RegionNetwork.requestOpenRental(selectedId)
        ).bounds(left + panelWidth - 80, top + 22, 72, 20).build());
        if (selected == null) {
            return;
        }

        if (selected.type().equals("CITY")) {
            buildCityControls(left, top, panelWidth);
        } else {
            buildPropertyControls(left, top, panelWidth);
        }
    }

    private void buildCityControls(int left, int top, int panelWidth) {
        if (!isOwner()) {
            return;
        }
        amountInput = createAmountInput(left + 150, top + 76, selected.taxBasisPoints() / 100.0);
        addRenderableWidget(amountInput);
        addRenderableWidget(Button.builder(
                Component.translatable("gui.cityregions_realestate.save"),
                button -> saveTax()
        ).bounds(left + panelWidth - 90, top + 76, 80, 20).build());
    }

    private void buildPropertyControls(int left, int top, int panelWidth) {
        if (isOwner() && selected.tenantId().isEmpty() && !selected.rollingBack()) {
            amountInput = createAmountInput(left + 150, top + 76, selected.rentPriceCents() / 100.0);
            addRenderableWidget(amountInput);
            addRenderableWidget(Button.builder(
                    Component.translatable("gui.cityregions_realestate.save"),
                    button -> saveRent()
            ).bounds(left + panelWidth - 90, top + 76, 80, 20).build());
        }

        if (!selected.tenantId().isEmpty()
                && (isOwner() || selected.tenantId().equals(currentPlayerId()))) {
            addRenderableWidget(Button.builder(
                    Component.translatable("economy.cityregions_realestate.end_rental"),
                    button -> RegionNetwork.requestEndRental(selected.id())
            ).bounds(left + 10, top + 132, panelWidth - 20, 20).build());
        } else if (isOwner() && selected.tenantId().isEmpty() && !selected.rollingBack()) {
            addRenderableWidget(Button.builder(
                    tenantBuildToggleLabel(),
                    button -> RegionNetwork.requestSetTenantBuildAllowed(
                            selected.id(),
                            !selected.tenantBuildAllowed()
                    )
            ).bounds(left + 10, top + 110, panelWidth - 20, 20).build());
        } else if (selected.tenantId().isEmpty() && !isOwner() && selected.rentPriceCents() > 0
                && !selected.rollingBack()
                && selected.rentalApplicants().stream().noneMatch(
                        applicant -> applicant.playerId().equals(currentPlayerId()))) {
            addRenderableWidget(Button.builder(
                    Component.translatable("economy.cityregions_realestate.apply"),
                    button -> RegionNetwork.requestRentalApplication(selected.id())
            ).bounds(left + 10, top + 110, panelWidth - 20, 20).build());
        }

        if (isOwner() && !selected.rentalApplicants().isEmpty()) {
            addApplicantControls(left, top, panelWidth);
        }
    }

    private void addApplicantControls(int left, int top, int panelWidth) {
        List<AccessInfo> applicants = selected.rentalApplicants();
        int pageCount = (applicants.size() + APPLICANTS_PER_PAGE - 1) / APPLICANTS_PER_PAGE;
        int first = applicantPage * APPLICANTS_PER_PAGE;
        for (int row = 0; row < APPLICANTS_PER_PAGE; row++) {
            int index = first + row;
            if (index >= applicants.size()) {
                break;
            }
            AccessInfo applicant = applicants.get(index);
            int y = top + 150 + row * 22;
            addRenderableWidget(Button.builder(
                    Component.translatable("economy.cityregions_realestate.accept"),
                    button -> decide(applicant, true)
            ).bounds(left + panelWidth - 170, y, 76, 20).build());
            addRenderableWidget(Button.builder(
                    Component.translatable("economy.cityregions_realestate.reject"),
                    button -> decide(applicant, false)
            ).bounds(left + panelWidth - 88, y, 78, 20).build());
        }
        if (pageCount > 1) {
            Button previous = Button.builder(
                    Component.translatable("gui.cityregions_realestate.previous"),
                    button -> {
                        applicantPage--;
                        rebuildWidgets();
                    }
            ).bounds(left + 10, top + 220, (panelWidth - 24) / 2, 20).build();
            previous.active = applicantPage > 0;
            addRenderableWidget(previous);
            Button next = Button.builder(
                    Component.translatable("gui.cityregions_realestate.next"),
                    button -> {
                        applicantPage++;
                        rebuildWidgets();
                    }
            ).bounds(left + panelWidth / 2 + 2, top + 220, (panelWidth - 24) / 2, 20).build();
            next.active = applicantPage + 1 < pageCount;
            addRenderableWidget(next);
        }
    }

    private EditBox createAmountInput(int x, int y, double value) {
        EditBox input = new EditBox(font, x, y, 130, 20, Component.empty());
        input.setValue(BigDecimal.valueOf(value).stripTrailingZeros().toPlainString());
        input.setFilter(candidate -> candidate.matches("[0-9]{0,12}(\\.[0-9]{0,2})?"));
        return input;
    }

    private void saveRent() {
        try {
            long cents = new BigDecimal(amountInput.getValue())
                    .setScale(2, RoundingMode.HALF_UP)
                    .movePointRight(2)
                    .longValueExact();
            RegionNetwork.requestSetRentPrice(selected.id(), cents);
            error = "";
        } catch (NumberFormatException | ArithmeticException exception) {
            error = Component.translatable("economy.cityregions_realestate.invalid_amount").getString();
        }
    }

    private void saveTax() {
        try {
            int basisPoints = new BigDecimal(amountInput.getValue())
                    .movePointRight(2)
                    .setScale(0, RoundingMode.HALF_UP)
                    .intValueExact();
            RegionNetwork.requestSetTaxRate(selected.id(), basisPoints);
            error = "";
        } catch (NumberFormatException | ArithmeticException exception) {
            error = Component.translatable("economy.cityregions_realestate.invalid_tax").getString();
        }
    }

    private void decide(AccessInfo applicant, boolean accepted) {
        try {
            RegionNetwork.requestRentalDecision(
                    selected.id(),
                    UUID.fromString(applicant.playerId()),
                    accepted
            );
        } catch (IllegalArgumentException exception) {
            error = Component.translatable("gui.cityregions_realestate.invalid_request").getString();
        }
    }

    private String currentPlayerId() {
        return Minecraft.getInstance().player == null
                ? ""
                : Minecraft.getInstance().player.getUUID().toString();
    }

    private boolean isOwner() {
        return selected != null && selected.ownerId().equals(currentPlayerId());
    }

    private Component tenantBuildToggleLabel() {
        return Component.translatable(
                "economy.cityregions_realestate.tenant_build_toggle",
                Component.translatable(selected.tenantBuildAllowed()
                        ? "economy.cityregions_realestate.enabled"
                        : "economy.cityregions_realestate.disabled")
        );
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        renderBackground(graphics);
        int panelWidth = Math.min(420, width - 16);
        int left = (width - panelWidth) / 2;
        int top = (height - 270) / 2;
        graphics.fill(left, top, left + panelWidth, top + 270, 0xE8101722);
        graphics.renderOutline(left, top, panelWidth, 270, 0xFF65758B);
        graphics.drawCenteredString(font, title, width / 2, top + 8, 0xFFFFFFFF);
        if (selected != null) {
            graphics.drawString(font, Component.literal(selected.id()), left + 10, top + 50, 0xFFD0D8E2);
            if (selected.type().equals("CITY")) {
                graphics.drawString(font, Component.translatable(
                                "economy.cityregions_realestate.city_tax",
                                selected.taxBasisPoints() / 100.0
                        ),
                        left + 10, top + 60, 0xFFD0D8E2);
                if (isOwner()) {
                    graphics.drawString(font, Component.translatable("economy.cityregions_realestate.tax_input"),
                            left + 10, top + 82, 0xFFD0D8E2);
                } else {
                    graphics.drawString(font, Component.translatable("economy.cityregions_realestate.city_owner_only"),
                            left + 10, top + 84, 0xFFFFCC77);
                }
            } else {
                graphics.drawString(font, Component.translatable(
                                "economy.cityregions_realestate.rent_price",
                                selected.rentPriceCents() / 100.0
                        ),
                        left + 10, top + 62, 0xFFD0D8E2);
                if (isOwner() && selected.tenantId().isEmpty() && !selected.rollingBack()) {
                    graphics.drawString(font, Component.translatable("economy.cityregions_realestate.rent_input"),
                            left + 10, top + 82, 0xFFD0D8E2);
                }
                if (!selected.tenantId().isEmpty()) {
                    Component status = selected.graceDeadlineAt() > 0
                            ? Component.translatable(
                                    "economy.cityregions_realestate.lease_grace",
                                    selected.tenantName(),
                                    date(selected.graceDeadlineAt())
                            )
                            : Component.translatable(
                                    "economy.cityregions_realestate.lease_active",
                                    selected.tenantName(),
                                    date(selected.nextPaymentAt())
                            );
                    graphics.drawString(font, status, left + 10, top + 86, 0xFFD0D8E2);
                    graphics.drawString(font, Component.translatable(
                                    "economy.cityregions_realestate.tenant_build_status",
                                    Component.translatable(selected.tenantBuildAllowed()
                                            ? "economy.cityregions_realestate.enabled"
                                            : "economy.cityregions_realestate.disabled")
                            ),
                            left + 10, top + 108, 0xFFD0D8E2);
                } else if (selected.rollingBack()) {
                    graphics.drawString(font,
                            Component.translatable("economy.cityregions_realestate.rollback_in_progress"),
                            left + 10, top + 86, 0xFFFFCC77);
                }
                if (isOwner() && !selected.rentalApplicants().isEmpty()) {
                    graphics.drawString(font, Component.translatable(
                                    "economy.cityregions_realestate.applicants",
                                    selected.rentalApplicants().size()
                            ),
                            left + 10, top + 136, 0xFFD0D8E2);
                    for (int row = 0; row < APPLICANTS_PER_PAGE; row++) {
                        int index = applicantPage * APPLICANTS_PER_PAGE + row;
                        if (index >= selected.rentalApplicants().size()) {
                            break;
                        }
                        AccessInfo applicant = selected.rentalApplicants().get(index);
                        graphics.drawString(font,
                                applicant.playerName().isEmpty() ? applicant.playerId() : applicant.playerName(),
                                left + 10, top + 156 + row * 22, 0xFFD0D8E2);
                    }
                }
            }
        }
        if (!error.isEmpty()) {
            graphics.drawCenteredString(font, error, width / 2, top + 246, 0xFFFF7777);
        }
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    private static String date(long timestamp) {
        return DATE_FORMAT.format(Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault()));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
