package com.cityregions.realestate.client;

import com.cityregions.realestate.network.RegionNetwork;
import com.cityregions.realestate.network.RegionNetwork.AccessInfo;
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
    private static final int APPLICANTS_PER_PAGE = 2;

    private final List<RegionInfo> regions;
    private final String selectedId;
    private final boolean canManage;
    private final RegionInfo selected;
    private final long rentPeriodMillis;
    private PropertyListMode listMode = PropertyListMode.OWNED;
    private final long openedAt = System.currentTimeMillis();
    private boolean saleSettings;
    private boolean localSaleSelected = true;
    private boolean marketSaleSelected;
    private boolean auctionSelected;
    private int auctionDurationIndex = 0;
    private int propertyPage;
    private int filterIndex;
    private int kindIndex;
    private int applicantPage;
    private EditBox amountInput;
    private EditBox salePriceInput;
    private EditBox bidInput;
    private EditBox periodInput;
    private EditBox[] cityRateInputs;
    private EditBox treasuryWithdrawInput;
    private Button auctionDurationButton;
    private String salePriceDraft = "";
    private String error = "";
    private static final int[] AUCTION_DURATIONS_DAYS = {3, 7, 14};

    private RentalManagementScreen(
            List<RegionInfo> regions,
            String selectedId,
            boolean canManage,
            long rentPeriodMillis
    ) {
        super(Component.translatable("economy.cityregions_realestate.rental_title"));
        this.regions = List.copyOf(regions);
        this.selectedId = selectedId;
        this.canManage = canManage;
        this.rentPeriodMillis = rentPeriodMillis;
        selected = regions.stream().filter(region -> region.id().equals(selectedId)).findFirst().orElse(null);
        if (selected == null) {
            boolean waiting = regions.stream().anyMatch(region -> !region.type().equals("CITY")
                    && (canManage || region.ownerId().equals(currentPlayerId()))
                    && !region.rentalApplicants().isEmpty());
            if (waiting) {
                listMode = PropertyListMode.INBOX;
            }
        }
    }

    public static void open(
            List<RegionInfo> regions,
            String selectedId,
            boolean canManage,
            long rentPeriodMillis
    ) {
        Minecraft.getInstance().setScreen(
                new RentalManagementScreen(regions, selectedId, canManage, rentPeriodMillis)
        );
    }

    @Override
    protected void init() {
        int panelWidth = Math.min(420, width - 16);
        int left = (width - panelWidth) / 2;
        int top = (height - 270) / 2;
        addRenderableWidget(Button.builder(
                Component.translatable("gui.cityregions_realestate.back"),
                button -> {
                    if (selected == null && !canManage) {
                        onClose();
                    } else {
                        RegionNetwork.requestRefresh(canManage ? selectedId : "");
                    }
                }
        ).bounds(left + 8, top + 22, 72, 20).build());
        if (selected != null && !selected.type().equals("CITY")) {
            addRenderableWidget(Button.builder(
                    Component.translatable("economy.cityregions_realestate.property_list"),
                    button -> openPropertyList(PropertyListMode.OWNED)
            ).bounds(left + 86, top + 22, 120, 20).build());
        }
        addRenderableWidget(Button.builder(
                Component.translatable("gui.cityregions_realestate.refresh"),
                button -> RegionNetwork.requestOpenRental(selectedId)
        ).bounds(left + panelWidth - 80, top + 22, 72, 20).build());
        if (selected == null) {
            buildPropertyList(left, top, panelWidth);
            return;
        }

        if (selected.type().equals("CITY")) {
            buildCityControls(left, top, panelWidth);
        } else {
            if (isOwner()) {
                int tabWidth = (panelWidth - 28) / 3;
                addRenderableWidget(Button.builder(
                        Component.translatable("economy.cityregions_realestate.rental_settings"),
                        button -> {
                            saleSettings = false;
                            rebuildWidgets();
                        }
                ).bounds(left + 10, top + 50, tabWidth, 20).build());
                addRenderableWidget(Button.builder(
                        Component.translatable("economy.cityregions_realestate.sale_settings"),
                        button -> {
                            saleSettings = true;
                            rebuildWidgets();
                        }
                ).bounds(left + 14 + tabWidth, top + 50, tabWidth, 20).build());
                addRenderableWidget(Button.builder(
                        Component.translatable("gui.cityregions_realestate.description"),
                        button -> RegionNetwork.requestDescription(selected.id())
                ).bounds(left + 18 + tabWidth * 2, top + 50, tabWidth, 20).build());
            } else if (selected.hasDescription() || selected.photoCount() > 0) {
                addRenderableWidget(Button.builder(
                        Component.translatable("gui.cityregions_realestate.description"),
                        button -> RegionNetwork.requestDescription(selected.id())
                ).bounds(left + 10, top + 244, panelWidth - 20, 20).build());
            }
            buildPropertyControls(left, top, panelWidth);
        }
    }

    private void buildCityControls(int left, int top, int panelWidth) {
        if (!isOwner()) {
            return;
        }
        cityRateInputs = new EditBox[]{
                createAmountInput(left + 10, top + 102, selected.taxBasisPoints() / 100.0),
                createAmountInput(left + panelWidth / 2 + 2, top + 102,
                        selected.saleTaxBasisPoints() / 100.0),
                createAmountInput(left + 10, top + 148,
                        selected.marketSaleCommissionBasisPoints() / 100.0),
                createAmountInput(left + panelWidth / 2 + 2, top + 148,
                        selected.marketRentCommissionBasisPoints() / 100.0)
        };
        for (EditBox input : cityRateInputs) {
            addRenderableWidget(input);
        }
        periodInput = createDaysInput(
                left + panelWidth - 212,
                top + 64,
                selected.rentalPeriodOverrideMillis() / (24L * 60 * 60 * 1_000)
        );
        addRenderableWidget(periodInput);
        addRenderableWidget(Button.builder(
                Component.translatable("economy.cityregions_realestate.save_period"),
                button -> saveRentalPeriod()
        ).bounds(left + panelWidth - 120, top + 64, 110, 20).build());
        addRenderableWidget(Button.builder(
                Component.translatable("gui.cityregions_realestate.save"),
                button -> saveCityTradeRates()
        ).bounds(left + 10, top + 174, panelWidth - 20, 20).build());
        treasuryWithdrawInput = createAmountInput(left + 10, top + 220, 0);
        addRenderableWidget(treasuryWithdrawInput);
        int withdrawWidth = (panelWidth - 160) / 2;
        addRenderableWidget(Button.builder(
                Component.translatable("economy.cityregions_realestate.withdraw_treasury"),
                button -> withdrawTreasury()
        ).bounds(left + 146, top + 220, withdrawWidth, 20).build());
        addRenderableWidget(Button.builder(
                Component.translatable("economy.cityregions_realestate.withdraw_all"),
                button -> RegionNetwork.requestWithdrawAllCityTreasury(selected.id())
        ).bounds(left + 150 + withdrawWidth, top + 220, withdrawWidth, 20).build());
    }

    private void buildPropertyControls(int left, int top, int panelWidth) {
        if (isOwner()) {
            if (saleSettings) {
                buildSaleSettings(left, top, panelWidth);
                return;
            }
            if (selected.tenantId().isEmpty() && !selected.rollingBack()) {
                amountInput = createAmountInput(left + 150, top + 106, selected.rentPriceCents() / 100.0);
                addRenderableWidget(amountInput);
                addRenderableWidget(Button.builder(
                        Component.translatable("gui.cityregions_realestate.save"),
                        button -> saveRent()
                ).bounds(left + panelWidth - 90, top + 106, 80, 20).build());
                periodInput = createDaysInput(
                        left + panelWidth - 212,
                        top + 130,
                        selected.rentalPeriodOverrideMillis() / (24L * 60 * 60 * 1_000)
                );
                addRenderableWidget(periodInput);
                addRenderableWidget(Button.builder(
                        Component.translatable("economy.cityregions_realestate.save_period"),
                        button -> saveRentalPeriod()
                ).bounds(left + panelWidth - 120, top + 130, 110, 20).build());
                int half = (panelWidth - 24) / 2;
                addRenderableWidget(Button.builder(
                        tenantBuildToggleLabel(),
                        button -> RegionNetwork.requestSetTenantBuildAllowed(
                                selected.id(),
                                !selected.tenantBuildAllowed()
                        )
                ).bounds(left + 10, top + 154, half, 20).build());
                addRenderableWidget(Button.builder(
                        Component.translatable(
                                "economy.cityregions_realestate.keep_renovation_toggle",
                                Component.translatable(selected.keepRenovation()
                                        ? "economy.cityregions_realestate.enabled"
                                        : "economy.cityregions_realestate.disabled")),
                        button -> RegionNetwork.requestSetKeepRenovation(
                                selected.id(),
                                !selected.keepRenovation()
                        )
                ).bounds(left + 14 + half, top + 154, half, 20).build());
                if (selected.rentPriceCents() > 0) {
                    addRenderableWidget(Button.builder(
                            Component.translatable(selected.marketplaceRentListed()
                                    ? "economy.cityregions_realestate.unlist_market_rent"
                                    : "economy.cityregions_realestate.list_market_rent"),
                            button -> RegionNetwork.requestSetMarketplaceRent(
                                    selected.id(),
                                    !selected.marketplaceRentListed()
                            )
                    ).bounds(left + 10, top + 178, panelWidth - 20, 20).build());
                }
            } else if (!selected.tenantId().isEmpty()) {
                addRenderableWidget(Button.builder(
                        Component.translatable("economy.cityregions_realestate.end_rental"),
                        button -> RegionNetwork.requestEndRental(selected.id())
                ).bounds(left + 10, top + 168, panelWidth - 20, 20).build());
            }
            if (isOwner() && !selected.rentalApplicants().isEmpty()) {
                addApplicantControls(left, top, panelWidth);
            }
            return;
        }

        if (!selected.tenantId().isEmpty() && selected.tenantId().equals(currentPlayerId())) {
            addRenderableWidget(Button.builder(
                    Component.translatable("economy.cityregions_realestate.end_rental"),
                    button -> RegionNetwork.requestEndRental(selected.id())
            ).bounds(left + 10, top + 144, panelWidth - 20, 20).build());
        } else if ((selected.marketplaceRentListed() || selected.directRentListed())
                && selected.tenantId().isEmpty()
                && !selected.rollingBack()
                && selected.rentalApplicants().stream().noneMatch(
                        applicant -> applicant.playerId().equals(currentPlayerId()))) {
            addRenderableWidget(Button.builder(
                    Component.translatable("economy.cityregions_realestate.apply"),
                    button -> RegionNetwork.requestRentalApplication(selected.id())
            ).bounds(left + 10, top + 168, panelWidth - 20, 20).build());
        }
        if (selected.localSaleListed() || selected.marketSaleListed()) {
            addRenderableWidget(Button.builder(
                    Component.translatable("economy.cityregions_realestate.buy_property"),
                    button -> RegionNetwork.requestBuyProperty(selected.id())
            ).bounds(left + 10, top + 192, panelWidth - 20, 20).build());
        }
        if (selected.auctionListed()
                && !selected.ownerId().equals(currentPlayerId())) {
            bidInput = createAmountInput(left + 150, top + 216,
                    selected.salePriceCents() / 100.0 + (selected.auctionBidderId().isEmpty() ? 0 : 0.01));
            addRenderableWidget(bidInput);
            addRenderableWidget(Button.builder(
                    Component.translatable("economy.cityregions_realestate.place_bid"),
                    button -> submitBid()
            ).bounds(left + panelWidth - 90, top + 216, 80, 20).build());
        }
    }

    private void buildSaleSettings(int left, int top, int panelWidth) {
        if (!selected.tenantId().isEmpty() || selected.rollingBack()) {
            return;
        }
        boolean auction = selected.auctionListed();
        boolean direct = selected.localSaleListed() || selected.marketSaleListed();
        if (!auction) {
            salePriceInput = createAmountInput(left + 150, top + 104,
                    direct ? selected.directSalePriceCents() / 100.0 : 0);
            if (direct) {
                // Direct and marketplace offers share one price, fixed by the first of them.
                salePriceInput.setEditable(false);
            } else {
                if (!salePriceDraft.isBlank()) {
                    salePriceInput.setValue(salePriceDraft);
                }
                salePriceInput.setResponder(value -> salePriceDraft = value);
            }
            addRenderableWidget(salePriceInput);
        }
        int width = panelWidth - 20;
        addChannelButton(left + 10, top + 130, width, 1, selected.localSaleListed(), auction,
                "channel_local");
        addChannelButton(left + 10, top + 154, width, 2, selected.marketSaleListed(), auction,
                "channel_market");
        addChannelButton(left + 10, top + 178, width, 3, auction, direct, "channel_auction");
        if (!auction && !direct) {
            addRenderableWidget(Button.builder(
                    Component.translatable(
                            "economy.cityregions_realestate.auction_duration",
                            AUCTION_DURATIONS_DAYS[auctionDurationIndex]
                    ),
                    button -> {
                        if (salePriceInput != null) {
                            salePriceDraft = salePriceInput.getValue();
                        }
                        auctionDurationIndex = (auctionDurationIndex + 1) % AUCTION_DURATIONS_DAYS.length;
                        rebuildWidgets();
                    }
            ).bounds(left + 10, top + 202, width, 20).build());
        }
    }

    private void addChannelButton(int x, int y, int width, int channel, boolean listed, boolean blocked, String key) {
        Button button = Button.builder(
                Component.translatable("economy.cityregions_realestate." + key + (listed ? "_cancel" : "")),
                current -> {
                    if (listed) {
                        RegionNetwork.requestCancelSaleListing(selected.id(), channel);
                    } else {
                        submitSaleListing(channel);
                    }
                }
        ).bounds(x, y, width, 20).build();
        button.active = listed
                ? !(channel == 3 && !selected.auctionBidderId().isEmpty())
                : !blocked;
        addRenderableWidget(button);
    }

    private void addListingToggle(
            int x,
            int y,
            int width,
            String translationKey,
            boolean initialValue,
            java.util.function.Consumer<Boolean> setter
    ) {
        Button button = Button.builder(
                listingToggleLabel(translationKey, initialValue),
                current -> {
                    boolean selected = switch (translationKey) {
                        case "local_sale_toggle" -> localSaleSelected;
                        case "market_sale_toggle" -> marketSaleSelected;
                        case "auction_toggle" -> auctionSelected;
                        default -> throw new IllegalArgumentException("Unknown listing option " + translationKey);
                    };
                    selected = !selected;
                    setter.accept(selected);
                    current.setMessage(listingToggleLabel(translationKey, selected));
                    if ("auction_toggle".equals(translationKey) && auctionDurationButton != null) {
                        auctionDurationButton.active = selected;
                    }
                }
        ).bounds(x, y, width, 20).build();
        addRenderableWidget(button);
    }

    private Component listingToggleLabel(String key, boolean enabled) {
        return Component.translatable(
                "economy.cityregions_realestate." + key,
                Component.translatable(enabled
                        ? "economy.cityregions_realestate.enabled"
                        : "economy.cityregions_realestate.disabled")
        );
    }

    private void buildPropertyList(int left, int top, int panelWidth) {
            PropertyListMode[] modes = PropertyListMode.values();
            for (int index = 0; index < modes.length; index++) {
                PropertyListMode mode = modes[index];
                int tabWidth = (panelWidth - 28) / modes.length;
                Button tab = Button.builder(
                        Component.translatable(mode.translationKey()),
                        button -> {
                            listMode = mode;
                            propertyPage = 0;
                            filterIndex = 0;
                            rebuildWidgets();
                        }
                ).bounds(left + 10 + index * (tabWidth + 4), top + 50, tabWidth, 20).build();
                tab.active = mode != listMode;
                addRenderableWidget(tab);
            }

            addRenderableWidget(Button.builder(
                    Component.translatable("gui.cityregions_realestate.kind_filter",
                            Component.translatable(KIND_KEYS[kindIndex])),
                    button -> {
                        kindIndex = (kindIndex + 1) % KIND_KEYS.length;
                        propertyPage = 0;
                        rebuildWidgets();
                    }
            ).bounds(left + 88, top + 22, panelWidth - 96, 20).build());

            String[] filters = filterKeys();
            if (filters.length > 0) {
                filterIndex = Math.min(filterIndex, filters.length - 1);
                int filterWidth = (panelWidth - 20 - (filters.length - 1) * 3) / filters.length;
                for (int index = 0; index < filters.length; index++) {
                    int chosen = index;
                    Button filter = Button.builder(
                            Component.translatable(filters[index]),
                            button -> {
                                filterIndex = chosen;
                                propertyPage = 0;
                                rebuildWidgets();
                            }
                    ).bounds(left + 10 + index * (filterWidth + 3), top + 72, filterWidth, 18).build();
                    filter.active = index != filterIndex;
                    addRenderableWidget(filter);
                }
            }

            List<RegionInfo> properties = propertyEntries();
            int pageSize = 6;
            int pageCount = Math.max(1, (properties.size() + pageSize - 1) / pageSize);
            propertyPage = Math.min(propertyPage, pageCount - 1);
            for (int row = 0; row < pageSize; row++) {
                int index = propertyPage * pageSize + row;
                if (index >= properties.size()) {
                    break;
                }
                RegionInfo property = properties.get(index);
                addRenderableWidget(Button.builder(
                        Component.literal(font.plainSubstrByWidth(propertyLabel(property), panelWidth - 30)),
                        button -> Minecraft.getInstance().setScreen(new RentalManagementScreen(
                                regions,
                                property.id(),
                                canManage,
                                rentPeriodMillis
                        ))
                ).bounds(left + 10, top + 94 + row * 22, panelWidth - 20, 20).build());
        }
        if (pageCount > 1) {
            Button previous = Button.builder(
                    Component.translatable("gui.cityregions_realestate.previous"),
                    button -> {
                        propertyPage--;
                        rebuildWidgets();
                    }
            ).bounds(left + 10, top + 235, (panelWidth - 24) / 2, 20).build();
            previous.active = propertyPage > 0;
            addRenderableWidget(previous);
            Button next = Button.builder(
                    Component.translatable("gui.cityregions_realestate.next"),
                    button -> {
                        propertyPage++;
                        rebuildWidgets();
                    }
            ).bounds(left + panelWidth / 2 + 2, top + 235, (panelWidth - 24) / 2, 20).build();
            next.active = propertyPage + 1 < pageCount;
            addRenderableWidget(next);
        }
    }

    private List<RegionInfo> propertyEntries() {
        return regions.stream()
                .filter(region -> !region.type().equals("CITY"))
                .filter(this::matchesKind)
                .filter(this::isVisibleInMarket)
                .sorted((first, second) -> propertyLabel(first).compareToIgnoreCase(propertyLabel(second)))
                .toList();
    }

    private void openPropertyList(PropertyListMode mode) {
        RentalManagementScreen screen = new RentalManagementScreen(regions, "", canManage, rentPeriodMillis);
        screen.listMode = mode;
        Minecraft.getInstance().setScreen(screen);
    }

    private boolean isAvailableForRent(RegionInfo region) {
        return region.rentPriceCents() > 0
                && region.tenantId().isEmpty()
                && !region.rollingBack()
                && !region.ownerId().equals(currentPlayerId());
    }

    private String[] filterKeys() {
        return switch (listMode) {
            case MARKET -> new String[]{
                    "gui.cityregions_realestate.filter.all",
                    "gui.cityregions_realestate.filter.sale",
                    "gui.cityregions_realestate.filter.rent",
                    "gui.cityregions_realestate.filter.auction"
            };
            case INBOX -> new String[]{
                    "gui.cityregions_realestate.filter.all",
                    "gui.cityregions_realestate.filter.applications",
                    "gui.cityregions_realestate.filter.auction",
                    "gui.cityregions_realestate.filter.lots"
            };
            default -> new String[0];
        };
    }

    private boolean hasMarketRent(RegionInfo region) {
        return region.marketplaceRentListed()
                && region.marketplaceRentExpiresAt() > System.currentTimeMillis()
                && isAvailableForRent(region);
    }

    private boolean hasLot(RegionInfo region) {
        return region.localSaleListed() || region.marketSaleListed()
                || region.directRentListed() || region.marketplaceRentListed();
    }

    private boolean isVisibleInMarket(RegionInfo region) {
        boolean mine = region.ownerId().equals(currentPlayerId());
        return switch (listMode) {
            case OWNED -> mine;
            case RENTED -> region.tenantId().equals(currentPlayerId());
            // The exchange shows marketplace offers and auctions; direct deals are made at the sign.
            case MARKET -> !mine && switch (filterIndex) {
                case 1 -> region.marketSaleListed();
                case 2 -> hasMarketRent(region);
                case 3 -> region.auctionListed();
                default -> hasMarketRent(region) || region.marketSaleListed() || region.auctionListed();
            };
            // Owners see their own properties that need attention; the operator sees every property.
            case INBOX -> (canManage || mine) && switch (filterIndex) {
                case 1 -> !region.rentalApplicants().isEmpty();
                case 2 -> region.auctionListed();
                case 3 -> hasLot(region);
                default -> !region.rentalApplicants().isEmpty() || region.auctionListed() || hasLot(region);
            };
        };
    }

    private String inboxNote(RegionInfo region) {
        java.util.List<String> parts = new java.util.ArrayList<>();
        if (!region.rentalApplicants().isEmpty()) {
            parts.add(Component.translatable("gui.cityregions_realestate.inbox.applications",
                    region.rentalApplicants().size()).getString());
        }
        if (region.auctionListed()) {
            parts.add(Component.translatable(region.auctionBidderName().isEmpty()
                            ? "gui.cityregions_realestate.inbox.auction_no_bids"
                            : "gui.cityregions_realestate.inbox.auction_bid",
                    region.auctionBidderName()).getString());
        }
        if (region.localSaleListed() || region.marketSaleListed()) {
            parts.add(Component.translatable("gui.cityregions_realestate.inbox.sale").getString());
        }
        if (region.directRentListed() || region.marketplaceRentListed()) {
            parts.add(Component.translatable("gui.cityregions_realestate.inbox.rent").getString());
        }
        return String.join(", ", parts);
    }

    private static final String[] KIND_KEYS = {
            "gui.cityregions_realestate.kind.all",
            "gui.cityregions_realestate.kind.house",
            "gui.cityregions_realestate.kind.entrance",
            "gui.cityregions_realestate.kind.premises"
    };

    private boolean isRoomKind(RegionInfo region) {
        return region.type().equals("PROPERTY") && regions.stream()
                .anyMatch(parent -> parent.id().equals(region.parentRegionId())
                        && parent.type().equals("PROPERTY"));
    }

    private boolean matchesKind(RegionInfo region) {
        return switch (kindIndex) {
            case 1 -> region.type().equals("BUILDING");
            case 2 -> region.type().equals("ENTRANCE");
            case 3 -> region.type().equals("PROPERTY");
            default -> true;
        };
    }

    private String kindTag(RegionInfo region) {
        String key = region.type().equals("BUILDING") ? "house"
                : region.type().equals("ENTRANCE") ? "entrance"
                : isRoomKind(region) ? "room" : "premises";
        return Component.translatable("gui.cityregions_realestate.kind.tag." + key).getString();
    }

    private String propertyLabel(RegionInfo property) {
        String address = kindTag(property) + " " + address(property);
        if (listMode == PropertyListMode.INBOX) {
            return address + " — " + inboxNote(property);
        }
        if (property.localSaleListed() || property.marketSaleListed()) {
            return address + " — " + property.directSalePriceCents() / 100.0;
        }
        if (property.auctionListed()) {
            return address + " — " + property.auctionPriceCents() / 100.0;
        }
        return property.rentPriceCents() > 0
                ? address + " — " + property.rentPriceCents() / 100.0
                : address;
    }

    private static String address(RegionInfo property) {
        return property.streetName().isBlank()
                ? property.id()
                : AddressText.of(property.streetName(), property.houseNumber(), property.entranceNumber(),
                        property.unitName(), property.roomNumber());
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
            int y = top + 198 + row * 22;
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
            ).bounds(left + 10, top + 242, (panelWidth - 24) / 2, 20).build();
            previous.active = applicantPage > 0;
            addRenderableWidget(previous);
            Button next = Button.builder(
                    Component.translatable("gui.cityregions_realestate.next"),
                    button -> {
                        applicantPage++;
                        rebuildWidgets();
                    }
            ).bounds(left + panelWidth / 2 + 2, top + 242, (panelWidth - 24) / 2, 20).build();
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

    private EditBox createDaysInput(int x, int y, long days) {
        EditBox input = new EditBox(font, x, y, 80, 20, Component.empty());
        input.setValue(Long.toString(days));
        input.setFilter(candidate -> candidate.matches("[0-9]{0,3}"));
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

    private void saveCityTradeRates() {
        try {
            RegionNetwork.requestSetCityTradeRates(
                    selected.id(),
                    parseBasisPoints(cityRateInputs[0]),
                    parseBasisPoints(cityRateInputs[1]),
                    parseBasisPoints(cityRateInputs[2]),
                    parseBasisPoints(cityRateInputs[3])
            );
            error = "";
        } catch (NumberFormatException | ArithmeticException exception) {
            error = Component.translatable("economy.cityregions_realestate.invalid_tax").getString();
        }
    }

    private void saveRentalPeriod() {
        try {
            int days = Integer.parseInt(periodInput.getValue());
            if (days < 0 || days > 365) {
                throw new NumberFormatException("Rental period out of range");
            }
            RegionNetwork.requestSetRentalPeriod(selected.id(), days);
            error = "";
        } catch (NumberFormatException exception) {
            error = Component.translatable("economy.cityregions_realestate.invalid_rental_period").getString();
        }
    }

    private int parseBasisPoints(EditBox input) {
        return new BigDecimal(input.getValue())
                .movePointRight(2)
                .setScale(0, RoundingMode.HALF_UP)
                .intValueExact();
    }

    private void withdrawTreasury() {
        try {
            long amount = new BigDecimal(treasuryWithdrawInput.getValue())
                    .setScale(2, RoundingMode.HALF_UP)
                    .movePointRight(2)
                    .longValueExact();
            RegionNetwork.requestWithdrawCityTreasury(selected.id(), amount);
            error = "";
        } catch (NumberFormatException | ArithmeticException exception) {
            error = Component.translatable("economy.cityregions_realestate.invalid_amount").getString();
        }
    }

    private void submitSaleListing(int channel) {
        try {
            boolean localSaleSelected = channel == 1;
            boolean marketSaleSelected = channel == 2;
            boolean auctionSelected = channel == 3;
            long price = new BigDecimal(salePriceInput.getValue())
                    .setScale(2, RoundingMode.HALF_UP)
                    .movePointRight(2)
                    .longValueExact();
            long auctionStepMillis = auctionSelected
                    ? AUCTION_DURATIONS_DAYS[auctionDurationIndex] * 24L * 60 * 60 * 1_000
                    : 0;
            RegionNetwork.requestConfigureSaleListings(
                    selected.id(),
                    localSaleSelected,
                    marketSaleSelected,
                    auctionSelected,
                    price,
                    auctionStepMillis
            );
            error = "";
        } catch (NumberFormatException | ArithmeticException exception) {
            error = Component.translatable("economy.cityregions_realestate.invalid_amount").getString();
        }
    }

    private void submitBid() {
        try {
            long bid = new BigDecimal(bidInput.getValue())
                    .setScale(2, RoundingMode.HALF_UP)
                    .movePointRight(2)
                    .longValueExact();
            RegionNetwork.requestAuctionBid(selected.id(), bid);
            error = "";
        } catch (NumberFormatException | ArithmeticException exception) {
            error = Component.translatable("economy.cityregions_realestate.invalid_amount").getString();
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
        if (selected == null) {
            if (propertyEntries().isEmpty()) {
                graphics.drawCenteredString(
                        font,
                        Component.translatable("economy.cityregions_realestate.market_empty"),
                        width / 2,
                        top + 104,
                        0xFFB7C2D0
                );
            }
        } else if (selected.type().equals("CITY")) {
            renderCity(graphics, left, top, panelWidth);
        } else {
            renderProperty(graphics, left, top);
        }
        if (!error.isEmpty()) {
            graphics.drawCenteredString(font, error, width / 2, top + 246, 0xFFFF7777);
        }
        super.render(graphics, mouseX, mouseY, partialTick);
    }

    private void renderCity(GuiGraphics graphics, int left, int top, int panelWidth) {
        graphics.drawString(font, Component.literal(selected.id()), left + 10, top + 50, 0xFFD0D8E2);
        graphics.drawString(font, Component.translatable("economy.cityregions_realestate.rent_tax_label"),
                left + 10, top + 90, 0xFFD0D8E2);
        graphics.drawString(font, Component.translatable("economy.cityregions_realestate.sale_tax_label"),
                left + panelWidth / 2 + 2, top + 90, 0xFFD0D8E2);
        graphics.drawString(font, Component.translatable("economy.cityregions_realestate.market_sale_fee_label"),
                left + 10, top + 136, 0xFFD0D8E2);
        graphics.drawString(font, Component.translatable("economy.cityregions_realestate.market_rent_fee_label"),
                left + panelWidth / 2 + 2, top + 136, 0xFFD0D8E2);
        graphics.drawString(font, Component.translatable("economy.cityregions_realestate.rental_period_override"),
                left + 10, top + 68, 0xFFD0D8E2);
        graphics.drawString(font, Component.translatable(
                        "economy.cityregions_realestate.treasury_balance",
                        selected.cityTreasuryBalanceCents() / 100.0
                ),
                left + 10, top + 200, 0xFFD0D8E2);
        if (!isOwner()) {
            graphics.drawString(font, Component.translatable("economy.cityregions_realestate.city_owner_only"),
                    left + 10, top + 82, 0xFFFFCC77);
        }
    }

    private void renderProperty(GuiGraphics graphics, int left, int top) {
        int infoTop = isOwner() ? 78 : 50;
        graphics.drawString(font, Component.translatable(
                        "gui.cityregions_realestate.owner",
                        selected.ownerName().isBlank()
                                ? Component.translatable("gui.cityregions_realestate.owner_unknown").getString()
                                : selected.ownerName()
                ),
                left + 10, top + infoTop, 0xFFD0D8E2);
        graphics.drawString(font, address(selected), left + 10, top + infoTop + 14, 0xFFD0D8E2);
        if (isOwner() && saleSettings) {
            renderSaleSettings(graphics, left, top);
            return;
        }
        if (isOwner() && selected.tenantId().isEmpty() && !selected.rollingBack()) {
            graphics.drawString(font, Component.translatable("economy.cityregions_realestate.rent_input"),
                    left + 10, top + 108, 0xFFD0D8E2);
            graphics.drawString(font, Component.translatable("economy.cityregions_realestate.rental_period_override"),
                    left + 10, top + 132, 0xFFD0D8E2);
        } else {
            graphics.drawString(font, Component.translatable(
                            "economy.cityregions_realestate.rent_price",
                            selected.rentPriceCents() / 100.0
                    ),
                    left + 10, top + infoTop + 30, 0xFFD0D8E2);
        }
        if (!isOwner() && selected.tenantId().isEmpty() && selected.rentPriceCents() > 0) {
            graphics.drawString(font, Component.translatable(
                            "economy.cityregions_realestate.rent_terms",
                            Math.max(1, selected.effectiveRentalPeriodMillis() / (24L * 60 * 60 * 1_000)),
                            Component.translatable(selected.tenantBuildAllowed()
                                    ? "economy.cityregions_realestate.enabled"
                                    : "economy.cityregions_realestate.disabled")
                    ),
                    left + 10, top + 96, 0xFFD0D8E2);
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
            graphics.drawString(font, status, left + 10, top + 122, 0xFFD0D8E2);
            graphics.drawString(font, Component.translatable(
                            "economy.cityregions_realestate.tenant_build_status",
                            Component.translatable(selected.tenantBuildAllowed()
                                    ? "economy.cityregions_realestate.enabled"
                                    : "economy.cityregions_realestate.disabled")
                    ),
                    left + 10, top + 136, 0xFFD0D8E2);
        } else if (selected.rollingBack()) {
            graphics.drawString(font,
                    Component.translatable("economy.cityregions_realestate.rollback_in_progress"),
                    left + 10, top + 122, 0xFFFFCC77);
        }
        if (!isOwner() && (selected.localSaleListed() || selected.marketSaleListed()
                || selected.auctionListed())) {
            double advertisedPrice = selected.localSaleListed() || selected.marketSaleListed()
                    ? selected.directSalePriceCents() / 100.0
                    : selected.auctionPriceCents() / 100.0;
            graphics.drawString(font, Component.translatable(
                            "economy.cityregions_realestate.rental_sale_warning",
                            advertisedPrice
                    ),
                    left + 10, top + 112, 0xFFFFCC77);
        }
        if (!isOwner() && selected.auctionListed()) {
            renderAuctionInfo(graphics, left, top + 146);
            graphics.drawString(font,
                    Component.translatable("economy.cityregions_realestate.auction_fee_notice",
                            500),
                    left + 10, top + 178, 0xFFB7C2D0);
            graphics.drawString(font,
                    Component.translatable("economy.cityregions_realestate.your_bid"),
                    left + 10, top + 222, 0xFFD0D8E2);
        }
        if (isOwner() && selected.marketplaceRentListed() && selected.rentalApplicants().isEmpty()) {
            graphics.drawString(font, Component.translatable(
                            "economy.cityregions_realestate.market_rent_expiry",
                            date(selected.marketplaceRentExpiresAt())
                    ),
                    left + 10, top + 204, 0xFFFFCC77);
        }
        if (isOwner() && !selected.rentalApplicants().isEmpty()) {
            graphics.drawString(font, Component.translatable(
                            "economy.cityregions_realestate.applicants",
                            selected.rentalApplicants().size()
                    ),
                    left + 10, top + 194, 0xFFD0D8E2);
            for (int row = 0; row < APPLICANTS_PER_PAGE; row++) {
                int index = applicantPage * APPLICANTS_PER_PAGE + row;
                if (index >= selected.rentalApplicants().size()) {
                    break;
                }
                AccessInfo applicant = selected.rentalApplicants().get(index);
                graphics.drawString(font,
                        applicant.playerName().isEmpty() ? applicant.playerId() : applicant.playerName(),
                        left + 10, top + 198 + row * 22, 0xFFD0D8E2);
            }
        }
    }

    private void renderSaleSettings(GuiGraphics graphics, int left, int top) {
        if (!selected.tenantId().isEmpty() || selected.rollingBack()) {
            graphics.drawString(font,
                    Component.translatable("economy.cityregions_realestate.sale_blocked_by_rental"),
                    left + 10, top + 124, 0xFFFFCC77);
            return;
        }
        boolean direct = selected.localSaleListed() || selected.marketSaleListed();
        if (selected.auctionListed()) {
            renderAuctionInfo(graphics, left, top + 204);
            return;
        }
        graphics.drawString(font, Component.translatable("economy.cityregions_realestate.sale_price_input"),
                left + 10, top + 108, 0xFFD0D8E2);
        if (direct) {
            if (selected.marketSaleExpiresAt() > 0) {
                graphics.drawString(font, Component.translatable(
                                "economy.cityregions_realestate.sale_deadline",
                                date(selected.marketSaleExpiresAt())
                        ),
                        left + 10, top + 206, 0xFFD0D8E2);
            }
            graphics.drawString(font,
                    Component.translatable("economy.cityregions_realestate.direct_sign_hint"),
                    left + 10, top + 220, 0xFFB7C2D0);
        }
        graphics.drawString(font, Component.translatable(
                        "economy.cityregions_realestate.sale_fee_notice", 0.5, 1.0),
                left + 10, top + 234, 0xFFB7C2D0);
    }

    /** Current bid, the leading bidder and the live countdown of an auction lot. */
    private void renderAuctionInfo(GuiGraphics graphics, int left, int y) {
        long remaining = Math.max(0, selected.auctionRemainingMillis()
                - (System.currentTimeMillis() - openedAt));
        Component leader = selected.auctionBidderName().isBlank()
                ? Component.translatable("economy.cityregions_realestate.auction_no_bids")
                : Component.literal(selected.auctionBidderName());
        graphics.drawString(font, Component.translatable(
                        "economy.cityregions_realestate.auction_current",
                        selected.auctionPriceCents() / 100.0, leader),
                left + 10, y, 0xFFD0D8E2);
        graphics.drawString(font, Component.translatable(
                        "economy.cityregions_realestate.auction_remaining", duration(remaining)),
                left + 10, y + 14, remaining < 5L * 60 * 1_000 ? 0xFFFFCC77 : 0xFFD0D8E2);
    }

    private static String duration(long millis) {
        long seconds = millis / 1_000;
        long days = seconds / 86_400;
        long hours = seconds % 86_400 / 3_600;
        long minutes = seconds % 3_600 / 60;
        long rest = seconds % 60;
        return days > 0
                ? String.format("%d д %02d:%02d:%02d", days, hours, minutes, rest)
                : String.format("%02d:%02d:%02d", hours, minutes, rest);
    }

    private enum PropertyListMode {
        MARKET("gui.cityregions_realestate.hub.market"),
        OWNED("gui.cityregions_realestate.hub.owned"),
        RENTED("gui.cityregions_realestate.hub.rented"),
        INBOX("gui.cityregions_realestate.hub.inbox");

        private final String translationKey;

        PropertyListMode(String translationKey) {
            this.translationKey = translationKey;
        }

        private String translationKey() {
            return translationKey;
        }
    }

    private static String date(long timestamp) {
        return DATE_FORMAT.format(Instant.ofEpochMilli(timestamp).atZone(ZoneId.systemDefault()));
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }
}
