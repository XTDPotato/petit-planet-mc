package xbgd;

import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.Tag;
import net.minecraft.network.chat.Component;
import net.minecraft.tags.TagKey;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

import java.math.BigInteger;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;

class BackpackScreen extends Screen {
    private static final float TEXT_SCALE = 0.85f;
    private static final int MENU_COLOR = 0xFF403D38;
    private static final int MENU_ROW = 0xFF49453D;
    private static final int MENU_GOLD = 0xFFF2D269;
    private static final int MENU_HOVER = 0xFFFFFACD;
    private static final int MENU_ROW_HEIGHT = 21;
    private static final String ALL = "all";
    private static final int SLOT_OVERLAY_Z = 310;
    private static final int MENU_Z = 360;
    private static final int DETAIL_SHEET_WIDTH = 284;
    // Both sheet textures have their header crest at x=124 of 640.
    private static final int DETAIL_ICON_X = Math.round(DETAIL_SHEET_WIDTH * 124f / 640f);
    private static final TagKey<Item> TREES = TagKey.create(Registries.ITEM, Xbgd.id("backpack/trees"));
    private static final List<EquipmentSlot> OUTFIT_SLOTS = List.of(
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET);

    enum Category {
        FOOD("food", ALL, "luca", "gifts", "idea_cards", "recipe_cards", "meals", "meteors", "key_items"),
        MATERIALS("materials", "seeds", "flower_seeds", "fertilizer", "plants", "gathering", "misc"),
        BEASTS("beasts", ALL, "aquatic", "land", "shore"),
        CLOTHING("clothing", ALL, "one_piece", "tops", "bottoms", "socks", "shoes", "accessories"),
        FURNITURE("furniture", ALL, "living", "functional", "decor", "room", "outdoor", "facilities"),
        TOOLS("tools", ALL, "blueprints", "handheld", "misc");

        final String id;
        final List<String> filters;
        final List<TagKey<Item>> tags;

        Category(String id, String... filters) {
            this.id = id;
            this.filters = List.of(filters);
            tags = this.filters.stream()
                    .map(filter -> TagKey.create(Registries.ITEM, Xbgd.id("backpack/" + id + "/" + filter)))
                    .toList();
        }

        Component title() { return Component.translatable("screen.xbgd.category." + id); }

        String matchingFilter(ItemStack stack) {
            for (int i = 0; i < filters.size(); i++) {
                if (!ALL.equals(filters.get(i)) && stack.is(tags.get(i))) return filters.get(i);
            }
            return null;
        }
    }
    private enum Sort {
        DEFAULT("default"), RARITY("rarity"), PRICE("price");
        final String id;
        Sort(String id) { this.id = id; }
        Component title() { return Component.translatable("screen.xbgd.backpack.sort." + id); }
    }
    private enum Menu { FILTER, SORT }

    private record Entry(int slot, ItemStack stack, BigInteger total, int part) {
        Entry(int slot, ItemStack stack, BigInteger total) { this(slot, stack, total, 0); }
        Entry part(int index) { return new Entry(slot, stack, total, index); }
        int count() { return BagStacks.count(total, part); }
        Long salePrice() {
            var data = stack.get(DataComponents.CUSTOM_DATA);
            if (data == null) return null;
            var tag = data.copyTag();
            return tag.contains("xbgd_sale_price", Tag.TAG_ANY_NUMERIC) ? tag.getLong("xbgd_sale_price") : null;
        }
    }
    private record Hit(int x, int y, int w, int h, Runnable action) {
        boolean contains(double mx, double my) { return mx >= x && mx < x + w && my >= y && my < y + h; }
    }
    private record ViewKey(BackpackStorage bag, MealState meals, Category category, String filter,
                           Sort sort, boolean descending, boolean mealsOpen, String query, String language) {}
    private record Grid(List<Entry> entries, long[] ends) {
        long slots() { return ends.length == 0 ? 0 : ends[ends.length - 1]; }
        int groupAt(long index) {
            int result = Arrays.binarySearch(ends, index + 1);
            return result < 0 ? -result - 1 : result;
        }
    }
    private record Cell(int x, int y, Entry entry, boolean carried) {}

    private final long opened = Util.getMillis();
    private long closing = -1;
    private final MealScroll scroll = new MealScroll();
    private final MealScroll filterScroll = new MealScroll();
    private final MealScroll summaryScroll = new MealScroll();
    private final MealScroll infoScroll = new MealScroll();
    private final List<Hit> hits = new ArrayList<>();
    private final List<Hit> menuHits = new ArrayList<>();
    private final EnumMap<Category, String> filters = new EnumMap<>(Category.class);
    private Entry selected;
    private Entry hoveredStack;
    private Category category = Category.FOOD;
    private long selectedAt;
    private long frameAt;
    private float frameStep;
    private int mouseX;
    private int mouseY;
    private int gridRight;
    private int detailTop;
    private int detailBottom;
    private Sort sort = Sort.DEFAULT;
    private boolean descending;
    private long infoOpened = -1, infoClosing = -1;
    private Hit infoBounds;
    private Hit infoViewport;
    private Hit infoToggle;
    private Hit summaryViewport;
    private boolean infoExpanded, infoTogglePressed;
    private float infoScale = 1;
    private long coinInfoOpened = -1, coinInfoClosing = -1;
    private Hit coinInfoBounds;
    private Menu menu;
    private long menuOpened;
    private Hit menuBounds;
    private Hit filterViewport;
    private Hit filterButton;
    private Hit sortButton;
    private int menuAnchorX;
    private int menuAnchorY;
    private float menuScale = 1;
    private boolean outfitOpen;
    private boolean mealsOpen;
    private long mealPanelChangedAt;
    private float previousMealPanelAmount;
    private final int[] lastCarried = new int[MealState.SLOT_COUNT];
    private final long[] packedAt = new long[MealState.SLOT_COUNT];
    private boolean searchOpen;
    private String pressedButton;
    private long buttonPressedAt;
    private Runnable pendingAction;
    private boolean letterDismissed;
    private final HashMap<String, Float> hoverAmounts = new HashMap<>();
    private int quantity = 1;
    private boolean choosingQuantity;
    private boolean quantityDragging;
    private Hit quantitySliderBounds;
    private Hit quantityMinusBounds;
    private Hit quantityPlusBounds;
    private int quantitySliderMinX;
    private int quantitySliderMaxX;
    private int quantitySliderY;
    private int quantitySliderSag;
    private int left;
    private int listBottom;
    private int detailLeft;
    private boolean dragging;
    private double lastY;
    private double pressY;
    private double pressX;
    private Hit pressed;
    private MealScroll pressedScroll;
    private Hit pressedViewport;
    private EditBox search;
    private String query = "";
    private ViewKey viewKey;
    private Grid viewGrid;

    BackpackScreen() { this(false); }

    BackpackScreen(boolean openMeals) {
        super(Component.translatable("screen.xbgd.backpack"));
        mealsOpen = openMeals;
        mealPanelChangedAt = Util.getMillis();
        for (int i = 0; i < lastCarried.length; i++) lastCarried[i] = MealNetwork.clientState.carriedId(i);
    }

    float opacity(long now) {
        return closing < 0 ? MealArt.smooth((now - opened) / 285f) : 1 - MealArt.smooth((now - closing) / 220f);
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override protected void init() {
        int panel = panelWidth();
        search = new EditBox(font, width - panel + 8, height - 22, panel - 55, 17,
                Component.translatable("screen.xbgd.search_items"));
        search.setHint(Component.translatable("screen.xbgd.search_items"));
        search.setBordered(false);
        search.setValue(query);
        search.setResponder(value -> { query = value; selected = null; scroll.reset(); });
        search.setVisible(searchOpen);
        addWidget(search);
    }
    @Override public void onClose() {
        if (closing >= 0) return;
        closing = Util.getMillis();
        closeMenu();
        cancelPress();
    }
    @Override public void tick() {
        long now = Util.getMillis();
        if (pendingAction != null && now - buttonPressedAt >= 145) {
            var action = pendingAction;
            pendingAction = null;
            action.run();
        }
        if (closing < 0 && minecraft.screen == this && !letterDismissed && !mealsOpen
                && !MealNetwork.clientBackpack.letter.isEmpty())
            openLetter(0);
        if (closing >= 0 && now - closing >= 220 && minecraft.screen == this) super.onClose();
    }

    private void openLetter(int slot) {
        if (closing >= 0 || minecraft.screen != this || StarRewards.preview(MealNetwork.clientBackpack, slot).isEmpty()) return;
        if (slot == 0) letterDismissed = true;
        cancelPress();
        minecraft.pushGuiLayer(new StarLetterScreen(slot));
    }

    int panelWidth() { return Math.min(Math.min(218, Math.max(126, width * 34 / 100)), 34 + 4 * stride()); }
    int stride() { return Math.max(1, (height - 53) / 9); }

    private Grid grid() {
        var key = new ViewKey(MealNetwork.clientBackpack, MealNetwork.clientState, category, activeFilter(),
                sort, descending, mealsOpen, query, minecraft.getLanguageManager().getSelected());
        if (key.equals(viewKey)) return viewGrid;
        var list = new ArrayList<Entry>();
        if (category == Category.FOOD && includes("meals")) {
            for (var meal : MealState.Meal.values()) {
                var count = MealNetwork.clientState.count(meal);
                if (count.signum() > 0 && (!mealsOpen || meal.strength > 0))
                    list.add(new Entry(meal.slotId(), new ItemStack(meal.item()), count));
            }
        }
        for (var entry : MealNetwork.clientBackpack.entries()) {
            if (mealsOpen && Xbgd.storedStrength(entry.stack()) <= 0) continue;
            if (ToolWheel.isTool(entry.stack())) continue;
            String group = category.matchingFilter(entry.stack());
            if (category == Category.FOOD && Xbgd.storedStrength(entry.stack()) > 0) group = "meals";
            if (group == null && category == Category.MATERIALS
                    && Arrays.stream(Category.values()).noneMatch(other -> other.matchingFilter(entry.stack()) != null))
                group = "misc";
            if (group != null && includes(group)) {
                list.add(new Entry(entry.slot(), entry.stack(), BigInteger.valueOf(entry.count())));
            }
        }
        String filter = query.strip().toLowerCase(Locale.ROOT);
        if (!filter.isEmpty()) list.removeIf(entry -> !entry.stack().getHoverName().getString().toLowerCase(Locale.ROOT).contains(filter));
        switch (sort) {
            case DEFAULT -> {
                Comparator<Entry> order;
                if (category == Category.BEASTS || category == Category.CLOTHING
                        || category == Category.FURNITURE) {
                    order = Comparator.comparing((Entry entry) -> quality(entry.stack()), Comparator.reverseOrder())
                            .thenComparingInt(entry -> defaultGroupOrder(entry.stack()));
                } else order = Comparator.comparingInt((Entry entry) -> defaultGroupOrder(entry.stack()))
                        .thenComparing(entry -> category == Category.FOOD ? quality(entry.stack()) : ItemQuality.COMMON,
                                Comparator.reverseOrder());
                list.sort(descending ? order.reversed() : order);
            }
            case RARITY -> {
                var order = Comparator.comparing((Entry entry) -> quality(entry.stack()));
                list.sort(descending ? order.reversed() : order);
            }
            case PRICE -> {
                Comparator<Long> order = descending ? Comparator.reverseOrder() : Comparator.naturalOrder();
                list.sort(Comparator.comparing(Entry::salePrice, Comparator.nullsLast(order)));
            }
        }
        long[] ends = new long[list.size()];
        long slots = 0;
        for (int i = 0; i < ends.length; i++) ends[i] = slots += BagStacks.slots(list.get(i).total());
        viewGrid = new Grid(list, ends);
        viewKey = key;
        return viewGrid;
    }

    private int defaultGroupOrder(ItemStack stack) {
        String group = category.matchingFilter(stack);
        if (category == Category.FOOD && (MealState.Meal.of(stack) != null || Xbgd.storedStrength(stack) > 0)) group = "meals";
        int rank = group == null ? Integer.MAX_VALUE : category.filters.indexOf(group);
        if (rank < 0) rank = Integer.MAX_VALUE;
        if (category == Category.MATERIALS && rank != Integer.MAX_VALUE) {
            List<String> subtypes = "gathering".equals(group) ? List.of("crops", "materials", "flowers")
                    : "misc".equals(group) ? List.of("meat", "eggs", "milk") : List.of();
            int subrank = 0;
            for (String subtype : subtypes) {
                if (subtype.equals("crops") && Showcase.isCrop(stack)) break;
                if (stack.is(TagKey.create(Registries.ITEM,
                        Xbgd.id("backpack/materials/" + group + "/" + subtype)))) break;
                subrank++;
            }
            return rank * 4 + subrank;
        }
        return rank;
    }

    private boolean includes(String type) {
        return ALL.equals(activeFilter()) || type.equals(activeFilter());
    }

    private String activeFilter() {
        return mealsOpen ? "meals" : filters.getOrDefault(category, ALL);
    }

    private float hover(String id, boolean over) {
        float value = hoverAmounts.getOrDefault(id, 0f);
        value += ((over ? 1f : 0f) - value) * frameStep;
        hoverAmounts.put(id, value);
        return value;
    }

    private void button(GuiGraphics gui, String label, int x, int y, int w, int h, Runnable action) {
        String id = "button:" + label;
        var hit = new Hit(x, y, w, h, () -> {
            pressedButton = id;
            buttonPressedAt = Util.getMillis();
            pendingAction = action;
        });
        float hover = hover(id, hit.contains(mouseX, mouseY));
        float flash = id.equals(pressedButton) ? 1 - MealArt.smooth((frameAt - buttonPressedAt) / 240f) : 0;
        float light = 0.86f * hover + (1 - 0.86f * hover) * flash;
        float scale = 1 + 0.065f * hover;
        int cx = x + w / 2;
        int cy = y + h / 2;
        gui.pose().pushPose();
        gui.pose().translate(cx, cy, 0);
        gui.pose().scale(scale, scale, 1);
        gui.pose().translate(-cx, -cy, 0);
        MealArt.roundedPanel(gui, x, y, w, h, Math.min(8, h / 2), blend(MealArt.DARK, 0xFFFFF9C9, light));
        if (w >= 45) {
            MealArt.disc(gui, x + 9, cy, 3, blend(0xFFFFE972, MealArt.TEXT, light));
            MealArt.disc(gui, x + 9, cy, 1, blend(MealArt.DARK, MealArt.LIGHT, light));
        }
        detailText(gui, Component.translatable(label).getString(), cx + (w >= 45 ? 4 : 0), y + (h - 7) / 2,
                w - (w >= 45 ? 23 : 5), .85f, blend(0xFFFFFAD9, MealArt.TEXT, light), true, true);
        gui.pose().popPose();
        hits.add(hit);
    }

    private static int blend(int from, int to, float t) {
        int result = 0xFF000000;
        for (int shift = 0; shift <= 16; shift += 8) {
            int a = (from >> shift) & 255;
            int b = (to >> shift) & 255;
            result |= Math.round(a + (b - a) * t) << shift;
        }
        return result;
    }

    private void select(Entry entry) {
        if (selected == null || selected.slot() != entry.slot() || selected.part() != entry.part()) selectedAt = Util.getMillis();
        if (selected == null || selected.slot() != entry.slot()) summaryScroll.reset();
        selected = entry;
        quantity = 1;
        choosingQuantity = false;
    }

    @Override public void render(GuiGraphics gui, int mx, int my, float partial) {
        // Keep the original page intact and the world visible behind the letter.
        if (minecraft.screen instanceof StarLetterScreen) return;
        hits.clear();
        menuHits.clear();
        summaryViewport = null;
        long now = Util.getMillis();
        frameStep = (float)(1 - Math.exp(-Math.clamp(now - frameAt, 0, 50) / 52.0));
        frameAt = now;
        for (int i = 0; i < lastCarried.length; i++) {
            int carried = MealNetwork.clientState.carriedId(i);
            if (carried != lastCarried[i]) {
                packedAt[i] = mealsOpen && carried != 0 ? now : 0;
                lastCarried[i] = carried;
            }
        }
        mouseX = mx;
        mouseY = my;
        float alpha = opacity(now);
        float motion = closing < 0 ? MealArt.springIn((now - opened) / 285f) : alpha;
        if (alpha <= 0) return;
        int panel = panelWidth();
        left = width - panel + Math.round((1 - motion) * (panel + 12));
        gridRight = left + panel - 27;
        listBottom = height - 25;
        detailLeft = left;
        var previousGrid = viewGrid;
        var grid = grid();
        var entries = grid.entries();
        if (selected != null && grid != previousGrid) {
            var previous = selected;
            selected = entries.stream().filter(e -> e.slot() == previous.slot()
                    && ItemStack.isSameItemSameComponents(e.stack(), previous.stack()))
                    .map(e -> e.part(previous.part())).filter(e -> e.count() > 0).findFirst().orElse(null);
            if (selected == null) {
                choosingQuantity = false;
                quantityDragging = false;
                infoOpened = -1;
                // A claimed star has no slot to restore. Keep the detail pane on an adjacent star.
                if (previousGrid != null && StarRewards.isStar(previous.stack())) {
                    int index = previousGrid.entries().indexOf(previous);
                    for (int i = index; i >= 0 && i >= index - 1; i--) {
                        if (i < entries.size() && StarRewards.isStar(entries.get(i).stack())) {
                            selected = entries.get(i);
                            summaryScroll.reset();
                            break;
                        }
                    }
                }
            } else quantity = Math.min(quantity, selected.count());
        }
        gui.setColor(1, 1, 1, alpha);
        if (selected != null) {
            gui.enableScissor(0, 0, Math.max(0, Math.min(left + 1, width)), height);
            details(gui, panel, now);
            gui.disableScissor();
        }
        gui.drawManaged(() -> {
            for (int y = 0; y < height; y += 2) {
                int edge = listEdge(y);
                if (edge < width) gui.fill(edge, y, width, Math.min(height, y + 2), MealArt.PANEL);
            }
            gui.fill(left + panel - 3, 0, left + panel, height, 0xFFD3CEB9);
        });
        ClientBackpack.drawToggle(gui, 8, 6, true, ClientBackpack.itemMode());
        hits.add(new Hit(8, 6, 26, 20, () -> ClientBackpack.switchTo(false)));
        drawLabel(gui, title, 39, 12, Math.max(20, width - panel - 45), MealArt.LIGHT, true);
        MealArt.disc(gui, left + 6, 14, 2, MealArt.TEXT);
        int closeX = left + panel - 15;
        String balance = Integer.toString(CoinCounter.displayed(MealNetwork.clientState.coins(), now));
        int badgeWidth = Math.min(Math.max(41, 19 + font.width(balance)), Math.max(22, panel - 48));
        int badgeX = closeX - 16 - badgeWidth;
        drawLabel(gui, category.title(), left + 12, 10, badgeX - left - 15, MealArt.TEXT, true);
        var coinBadge = new Hit(badgeX, 4, badgeWidth, 17, () -> {
            coinInfoOpened = Util.getMillis();
            coinInfoClosing = -1;
        });
        float coinHover = hover("coin_badge", coinBadge.contains(mx, my));
        gui.pose().pushPose();
        gui.pose().translate(badgeX + badgeWidth / 2f, 12.5f, 0);
        float coinScale = 1 + .055f * coinHover;
        gui.pose().scale(coinScale, coinScale, 1);
        gui.pose().translate(-(badgeX + badgeWidth / 2f), -12.5f, 0);
        MealArt.roundedPanel(gui, badgeX, 5, badgeWidth, 15, 7, 0xFF352E2A);
        MealArt.icon(gui, "twig_coin", badgeX + 2, 6, 13);
        detailText(gui, balance, badgeX + 16, 8, badgeWidth - 19, .9f, 0xFFFFFAD9, false, true);
        gui.pose().popPose();
        hits.add(coinBadge);
        var close = new Hit(closeX - 10, 2, 21, 21, this::onClose);
        float hot = hover("backpack_close", close.contains(mx,my));
        MealArt.disc(gui, closeX, 12, 10, blend(0xFFE6E2CF, MealArt.LIGHT, hot));
        int size = 10 + Math.round(2 * hot);
        MealArt.icon(gui, "backpack_close", closeX-size/2, 12-size/2, size);
        hits.add(close);
        Component categoryTip = categoryRail(gui, panel);
        int stride = stride();
        int topY = 28;
        int viewport = Math.max(1, listBottom - topY);
        int columnsStep = (panel - 34) / 4;
        long slots = grid.slots();
        long rows = Math.max((slots + 3) / 4, 9);
        double rowHeight = viewport / 9.0;
        scroll.advance(now, (rows - 9) * rowHeight);
        int radius = Math.max(3, Math.min(columnsStep, stride) / 2 - 2);
        gui.enableScissor(Math.max(0, Math.min(width, left)), topY, Math.min(width, gridRight), Math.max(topY, listBottom));
        long firstRow = Math.max(0, (long)Math.floor(scroll.position() / rowHeight) - 1);
        hoveredStack = null;
        var cells = new ArrayList<Cell>(52);
        int group = grid.groupAt(firstRow * 4);
        for (long i = firstRow * 4; i < Math.min(rows, firstRow + 13) * 4; i++) {
            int cx = left + 6 + columnsStep / 2 + (int)(i % 4) * columnsStep;
            int cy = topY + (int)Math.floor((i / 4 + 0.5) * rowHeight - scroll.position());
            if (cy + radius < topY || cy - radius - 6 >= listBottom) continue;
            Entry entry = null;
            if (i < slots) {
                while (i >= grid.ends()[group]) group++;
                long start = group == 0 ? 0 : grid.ends()[group - 1];
                entry = entries.get(group).part((int)(i - start));
            }
            cells.add(new Cell(cx, cy, entry, entry != null && mealsOpen && MealNetwork.clientState.carriesId(entry.slot())));
        }
        gui.drawManaged(() -> {
            for (var cell : cells) {
                var entry = cell.entry();
                int cx = cell.x(), cy = cell.y();
                if (entry == null) {
                    drawEmptySlot(gui, cx, cy, radius);
                    continue;
                }
                if (cell.carried()) MealArt.ring(gui, cx, cy, radius + 2, 2, MealArt.LIGHT);
                if (!mealsOpen && selected != null && entry.slot() == selected.slot() && entry.part() == selected.part()) {
                    float pulse = (float) ((Math.sin((now - selectedAt) / 760.0 * Math.PI * 2) + 1) * 0.5);
                    MealArt.ring(gui, cx, cy, radius + 2 + Math.round(1.5f * pulse), 2, MealArt.LIGHT);
                }
                MealArt.disc(gui, cx, cy, radius, qualityColor(entry.stack()));
            }
        });
        int iconSize = Math.max(10, radius * 2 - 4);
        for (var cell : cells) {
            var entry = cell.entry();
            if (entry == null) continue;
            int cx = cell.x(), cy = cell.y();
            drawItem(gui, entry.stack(), cx, cy, iconSize);
            if (cell.carried()) {
                gui.pose().pushPose();
                gui.pose().translate(0, 0, SLOT_OVERLAY_Z);
                sprite(gui, "pouch_check", cx + radius - 6, cy - radius - 2, 9, 7);
                gui.pose().popPose();
            }
            int count = entry.count();
            if (count > 1) drawCount(gui, BigInteger.valueOf(count), cx + radius - 1, cy + radius - 9, stride - 4);
            int top = Math.max(topY, cy - radius - 3);
            var hit = new Hit(cx - radius - 2, top, radius * 2 + 4,
                    Math.min(listBottom, cy + radius + 1) - top, () -> {
                        select(entry);
                        if (mealsOpen) MealNetwork.send(MealNetwork.Action.TOGGLE_CARRIED, entry.slot());
                    });
            hits.add(hit);
            if (hit.contains(mx, my)) hoveredStack = entry;
        }
        gui.disableScissor();
        footer(gui, panel, partial);
        shortcut(gui);
        if (!mealsOpen && !MealNetwork.clientBackpack.letter.isEmpty())
            button(gui, "screen.xbgd.star_claim", 9, 32, 61, 17, () -> letterDismissed = false);
        renderMenu(gui, now);
        if (infoOpened >= 0 && selected != null) renderInfo(gui, now);
        if (coinInfoOpened >= 0) renderCoinInfo(gui, now);
        gui.flush();
        gui.setColor(1, 1, 1, 1);
        if (closing >= 0 || menu != null || infoOpened >= 0 || coinInfoOpened >= 0) return;
        if (mx >= 8 && mx < 34 && my >= 6 && my < 26) {
            gui.renderTooltip(font, ClientBackpack.tooltip(true), mx, my);
        } else if (categoryTip != null) {
            gui.renderTooltip(font, categoryTip, mx, my);
        } else if (filterButton.contains(mx, my)) {
            gui.renderTooltip(font, Component.translatable("screen.xbgd.backpack.filter",
                    filterTitle(activeFilter())), mx, my);
        }
    }

    static ItemQuality quality(ItemStack stack) {
        return ItemQuality.fromGrade(grade(stack));
    }

    private static int grade(ItemStack stack) {
        var fish = AquaticCatalog.of(stack);
        if (fish != null) return CatchQuality.override(stack, fish.quality());
        var shore = ShoreSpecies.of(stack);
        if (shore != null) return CatchQuality.override(stack, shore.quality);
        var data = stack.get(net.minecraft.core.component.DataComponents.CUSTOM_DATA);
        if (data != null) {
            var tag = data.copyTag();
            if (tag.contains(CatchQuality.KEY, net.minecraft.nbt.Tag.TAG_ANY_NUMERIC))
                return CatchQuality.override(stack, 0);
        }
        var meal = MealState.Meal.of(stack);
        if (meal != null) return meal.quality;
        int plantQuality = PlantCatalog.quality(stack);
        return plantQuality >= 0 ? plantQuality : switch (stack.getRarity()) {
            case RARE, EPIC -> ItemQuality.PURPLE.grade;
            default -> ItemQuality.COMMON.grade;
        };
    }

    static int qualityColor(ItemStack stack) {
        return quality(stack).background;
    }

    static void drawEmptySlot(GuiGraphics gui, int x, int y, int radius) {
        MealArt.ring(gui, x, y, radius, Math.max(1,radius/7), 0xFFDEDBC5);
        gui.fill(x, y-2, x+1, y+3, 0xFFDEDBC5);
        gui.fill(x-2, y, x+3, y+1, 0xFFDEDBC5);
    }

    private Component categoryRail(GuiGraphics gui, int panel) {
        Component tip = null;
        var categories = Category.values();
        int gap = Math.clamp((height - 56) / categories.length, 13, 25);
        int radius = Math.min(10, (gap - 3) / 2);
        int x = left + panel - 15;
        int firstY = height / 2 - gap * (categories.length - 1) / 2;
        for (int index = 0; index < categories.length; index++) {
            var option = categories[index];
            int y = firstY + index * gap;
            var hit = new Hit(x - radius - 1, y - radius - 1, radius * 2 + 2, radius * 2 + 2, () -> {
                if (category == option) return;
                category = option;
                selected = null;
                outfitOpen = false;
                mealsOpen = false;
                previousMealPanelAmount = 0;
                mealPanelChangedAt = 0;
                scroll.reset();
            });
            boolean over = hit.contains(mouseX, mouseY);
            if (over) tip = option.title();
            float scale = 1 + 0.14f * hover(option.id, over);
            boolean active = category == option;
            gui.pose().pushPose();
            gui.pose().translate(x, y, 0);
            gui.pose().scale(scale, scale, 1);
            MealArt.disc(gui, 0, 0, radius, active ? MealArt.DARK : 0xFFD2CDB7);
            BackpackIcons.draw(gui, option.id, Math.max(7, radius * 2 - 5), active ? MealArt.LIGHT : MealArt.TEXT);
            gui.pose().popPose();
            hits.add(hit);
        }
        return tip;
    }

    private void footer(GuiGraphics gui, int panel, float partial) {
        int filterX = left + 16;
        int x = left + 29;
        int y = height - 22;
        int w = panel - 60;
        filterButton = new Hit(filterX - 9, y, 19, 18, () -> toggleMenu(Menu.FILTER));
        sortButton = new Hit(x, y, w, 17, () -> toggleMenu(Menu.SORT));
        int centerY = y + 8;
        boolean filtered = !ALL.equals(activeFilter());
        float highlight = hover("filter", filterButton.contains(mouseX, mouseY));
        MealArt.disc(gui, filterX, centerY, 9,
                menu == Menu.FILTER || filtered ? MENU_GOLD : blend(MealArt.EMPTY, MENU_HOVER, highlight));
        for (int row = 0; row < 4; row++) {
            gui.fill(filterX - 5 + row, centerY - 4 + row, filterX + 4 - row, centerY - 3 + row, MealArt.TEXT);
        }
        gui.fill(filterX - 2, centerY, filterX, centerY + 4, MealArt.TEXT);
        for (int dot = -1; dot <= 3; dot += 2) {
            gui.fill(filterX + 3, centerY + dot, filterX + 4, centerY + dot + 1, MealArt.TEXT);
        }
        hits.add(filterButton);
        MealArt.roundedPanel(gui, x, y, w, 17, 7, MealArt.EMPTY);
        if (searchOpen) {
            search.setX(x + 5);
            search.setY(y + 5);
            search.setWidth(w - 10);
            search.setTextColor(MealArt.TEXT);
            search.render(gui, mouseX, mouseY, partial);
        } else {
            drawLabel(gui, sort.title(), x + 6, y + 5, w - 23, MealArt.TEXT, true);
            chevron(gui, x + w - 9, centerY, !descending, MealArt.TEXT);
            hits.add(sortButton);
        }
        int searchX = left + panel - 16;
        MealArt.disc(gui, searchX, y + 8, 9, searchOpen ? MealArt.FILLED : MealArt.DARK);
        MealArt.magnifier(gui, searchX, y + 8);
        hits.add(new Hit(searchX - 9, y - 1, 18, 18, () -> {
            closeMenu();
            searchOpen = !searchOpen;
            search.setVisible(searchOpen);
            setFocused(searchOpen ? search : null);
            if (!searchOpen) search.setValue("");
        }));
    }

    private void shortcut(GuiGraphics gui) {
        if (category != Category.FOOD && category != Category.CLOTHING) return;
        boolean meals = category == Category.FOOD;
        Component label = Component.translatable(meals ? "screen.xbgd.meals" : "screen.xbgd.quick_outfit");
        int x = 20;
        int y = height - 19;
        int labelWidth = Math.min(Math.max(36, width - panelWidth() - 42), (int) (font.width(label) * TEXT_SCALE) + 2);
        var hit = new Hit(x - 12, y - 12, mealsOpen ? 24 : 29 + labelWidth, 24, () -> {
            if (meals) {
                long now = Util.getMillis();
                previousMealPanelAmount = mealPanelAmount(now);
                mealPanelChangedAt = now;
                mealsOpen = !mealsOpen;
                selected = null;
                choosingQuantity = false;
                scroll.reset();
            } else {
                outfitOpen = !outfitOpen;
                selected = null;
            }
        });
        if (meals) renderMealSlots(gui, y + 4);
        float amount = hover("shortcut", hit.contains(mouseX, mouseY));
        MealArt.disc(gui, x, y, 11, blend(MealArt.DARK, MENU_ROW, amount));
        if (meals) {
            MealArt.icon(gui, mealsOpen ? "back" : "utensils", x - 7, y - (mealsOpen ? 7 : 8), 14);
            if (!mealsOpen) {
                for (int i = 0; i < MealState.SLOT_COUNT; i++) MealArt.disc(gui, x - 4 + i * 4, y + 6, 1,
                        MealNetwork.clientState.carriedId(i) != 0 ? MENU_GOLD : 0xFF9A8F7A);
            }
        } else {
            gui.pose().pushPose();
            gui.pose().translate(x, y, 0);
            BackpackIcons.draw(gui, "hanger", 14, MealArt.LIGHT);
            gui.pose().popPose();
        }
        if (!mealsOpen) drawLabel(gui, label, x + 16, y - 4, labelWidth, MealArt.LIGHT, true);
        hits.add(hit);

        if (outfitOpen && !meals && minecraft.player != null) {
            int panelY = y - 60;
            int panelWidth = Math.min(112, Math.max(84, left - 16));
            MealArt.roundedPanel(gui, 8, panelY, panelWidth, 43, 9, MENU_COLOR);
            drawLabel(gui, label, 8 + panelWidth / 2, panelY + 6, panelWidth - 8, MealArt.LIGHT, false);
            for (int i = 0; i < OUTFIT_SLOTS.size(); i++) {
                int slotX = 8 + (i * 2 + 1) * panelWidth / 8;
                MealArt.disc(gui, slotX, panelY + 27, 9, MENU_ROW);
                var stack = minecraft.player.getItemBySlot(OUTFIT_SLOTS.get(i));
                if (!stack.isEmpty()) drawItem(gui, stack, slotX, panelY + 27, 15);
            }
            hits.add(new Hit(8, panelY, panelWidth, 43, () -> {}));
        }
    }

    private float mealPanelAmount(long now) {
        float progress = (now - mealPanelChangedAt) / (mealsOpen ? 245f : 170f);
        float eased = mealsOpen ? MealArt.springIn(progress) : MealArt.smooth(progress);
        return previousMealPanelAmount + ((mealsOpen ? 1 : 0) - previousMealPanelAmount) * eased;
    }

    private void renderMealSlots(GuiGraphics gui, int bottom) {
        float amount = mealPanelAmount(frameAt);
        if (amount <= 0.01f) return;
        var meals = MealNetwork.clientState;
        int panelX = 23;
        int padding = 8;
        int gap = 6;
        int radius = mealSlotRadius();
        int panelWidth = 2 * padding + MealState.SLOT_COUNT * 2 * radius + (MealState.SLOT_COUNT - 1) * gap;
        int titleHeight = font.lineHeight;
        int panelHeight = 2 * padding + titleHeight + 8 + 2 * radius;
        int top = bottom - Math.round(panelHeight * Math.min(1, amount));
        int y = bottom - padding - radius;
        gui.enableScissor(panelX, top, panelX + panelWidth, bottom);
        MealArt.roundedPanel(gui, panelX, bottom - panelHeight, panelWidth, panelHeight, 11, 0x80352E2A);
        detailText(gui, detailLabel("meal_bag_hint"), panelX + panelWidth / 2,
                bottom - panelHeight + padding, panelWidth - 2 * padding, .88f, MealArt.LIGHT, true, true);
        if (mealsOpen) hits.add(new Hit(panelX, top, panelWidth, bottom - top, () -> {}));
        for (int i = 0; i < MealState.SLOT_COUNT; i++) {
            int x = panelX + padding + radius + i * (2 * radius + gap);
            var meal = meals.slot(i);
            var stored = MealNetwork.clientBackpack.get(meals.carriedId(i));
            var stack = meal != null ? new ItemStack(meal.item()) : stored != null ? stored.stack() : ItemStack.EMPTY;
            float itemScale = 1;
            long age = frameAt - packedAt[i];
            if (packedAt[i] != 0 && age < 290) {
                float pulse = age < 90 ? MealArt.smooth(age / 90f) : 1 - MealArt.smooth((age - 90) / 200f);
                itemScale *= 1 + .10f * pulse;
            }
            gui.pose().pushPose();
            gui.pose().translate(x, y, 0);
            float slotScale = itemScale * radius / 11f;
            gui.pose().scale(slotScale, slotScale, 1);
            MealArt.disc(gui, 0, 0, 11, stack.isEmpty() ? MealArt.DARK : qualityColor(stack));
            if (stack.isEmpty()) MealArt.icon(gui, "utensils", -7, -7, 14);
            else drawItem(gui, stack, 0, 0, 18);
            if (!stack.isEmpty()) {
                gui.pose().translate(0, 0, SLOT_OVERLAY_Z);
                String count = meal != null ? meals.count(meal).toString() : Long.toString(stored.count());
                drawPouchCount(gui, count);
            }
            gui.pose().popPose();
        }
        gui.disableScissor();
    }

    private int mealSlotRadius() {
        return Math.clamp((left - 63) / 6, 4, 17);
    }

    private void drawPouchCount(GuiGraphics gui, String count) {
        float scale = .7f;
        int width = font.width(count);
        if (width * scale > 20) {
            count = font.plainSubstrByWidth(count, (int)(20 / scale) - font.width("+")) + "+";
            width = font.width(count);
        }
        gui.pose().pushPose();
        gui.pose().translate(11 - width * scale, 5, 0);
        gui.pose().scale(scale, scale, 1);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dy = -1; dy <= 1; dy++) {
                if (dx != 0 || dy != 0) gui.drawString(font, count, dx, dy, 0xFFFFF4D9, false);
            }
        }
        gui.drawString(font, count, 0, 0, 0xFF56412A, false);
        gui.pose().popPose();
    }

    private static Component filterTitle(String filter) {
        return Component.translatable("screen.xbgd.backpack.filter." + filter);
    }

    private void toggleMenu(Menu next) {
        if (menu == next) {
            closeMenu();
            return;
        }
        closeMenu();
        setFocused(null);
        menu = next;
        menuOpened = Util.getMillis();
        filterScroll.reset();
    }

    private void closeMenu() {
        if (pressedScroll == filterScroll) cancelPress();
        menu = null;
        menuBounds = filterViewport = null;
        menuHits.clear();
    }

    private void setFilter(String filter) {
        if (mealsOpen && filter.equals("meals")) {
            closeMenu();
            return;
        }
        if (mealsOpen) {
            previousMealPanelAmount = mealPanelAmount(frameAt);
            mealPanelChangedAt = frameAt;
            mealsOpen = false;
            filters.remove(category);
        }
        if (ALL.equals(filter) || filter.equals(filters.get(category))) filters.remove(category);
        else filters.put(category, filter);
        selected = null;
        scroll.reset();
        closeMenu();
    }

    private void renderMenu(GuiGraphics gui, long now) {
        if (menu == null) return;
        boolean filter = menu == Menu.FILTER;
        Hit anchor = filter ? filterButton : sortButton;
        menuAnchorX = anchor.x() + anchor.w() / 2;
        menuAnchorY = anchor.y() + anchor.h() / 2;
        menuScale = Math.max(0.05f, MealArt.springIn((now - menuOpened) / 240f));
        int w = filter ? 84 : 104;
        int x = Math.clamp(menuAnchorX - w / 2, 4, width - w - 4);
        int optionCount = filter ? category.filters.size() : 5;
        int visibleRows = filter ? Math.min(optionCount, 5) : optionCount;
        int bottom = anchor.y() - 2;
        int viewport = Math.min(visibleRows * MENU_ROW_HEIGHT, Math.max(1, bottom - 16));
        int y = bottom - viewport - 10;
        menuBounds = new Hit(x, y, w, viewport + 10, null);
        gui.flush();
        gui.pose().pushPose();
        gui.pose().translate(menuAnchorX, menuAnchorY, MENU_Z);
        gui.pose().scale(menuScale, menuScale, 1);
        gui.pose().translate(-menuAnchorX, -menuAnchorY, 0);
        MealArt.roundedPanel(gui, x, y, w, viewport + 10, 9, MENU_COLOR);
        MealArt.disc(gui, menuAnchorX, bottom - 2, 4, MENU_COLOR);
        int top = y + 5;
        if (filter) {
            filterViewport = new Hit(x + 5, top, w - 10, viewport, null);
            filterScroll.advance(now, optionCount * MENU_ROW_HEIGHT - viewport);
            renderMenuRows(gui, top, x, w, viewport, filterScroll.position(), optionCount, true);
        } else {
            renderMenuRows(gui, top, x, w, viewport, 0, optionCount, false);
        }
        gui.pose().popPose();
    }

    private void renderMenuRows(GuiGraphics gui, int top, int x, int w, int viewport, double offset,
                                int optionCount, boolean filter) {
        gui.enableScissor((int) Math.floor(menuAnchorX + (x + 4 - menuAnchorX) * menuScale),
                (int) Math.floor(menuAnchorY + (top - menuAnchorY) * menuScale),
                (int) Math.ceil(menuAnchorX + (x + w - 4 - menuAnchorX) * menuScale),
                (int) Math.ceil(menuAnchorY + (top + viewport - menuAnchorY) * menuScale));
        double mx = menuX(mouseX);
        double my = menuY(mouseY);
        int rowStep = filter ? MENU_ROW_HEIGHT : Math.min(MENU_ROW_HEIGHT, Math.max(1, viewport / optionCount));
        int rowHeight = Math.max(1, rowStep - 3);
        int position = (int) Math.floor(offset);
        gui.pose().pushPose();
        gui.pose().translate(0, (float) (position - offset), 0);
        for (int i = 0; i < optionCount; i++) {
            int y = top + i * rowStep - position + 1;
            int clippedTop = Math.max(top, y);
            int clippedBottom = Math.min(top + viewport, y + rowHeight);
            if (clippedTop >= clippedBottom) continue;
            if (filter) {
                String option = category.filters.get(i);
                boolean active = option.equals(activeFilter());
                menuRow(gui, filterTitle(option), x + 6, y, w - 12, rowHeight, clippedTop, clippedBottom,
                        active, true, false, mx, my, "filter:" + option, () -> setFilter(option));
            } else {
                Sort option = i < 3 ? Sort.values()[i] : null;
                boolean reverse = i == 4;
                Component text = option != null ? option.title() : Component.translatable(
                        "screen.xbgd.backpack.sort." + (reverse ? "descending" : "ascending"));
                menuRow(gui, text, x + 6, y, w - 12, rowHeight, clippedTop, clippedBottom,
                        option != null ? sort == option : descending == reverse, false, option == null, mx, my,
                        "sort:" + i, () -> {
                            if (option == null) descending = reverse;
                            else sort = option;
                            scroll.reset();
                        });
            }
        }
        gui.pose().popPose();
        gui.disableScissor();
    }

    private void menuRow(GuiGraphics gui, Component title, int x, int y, int w, int height, int clippedTop,
                         int clippedBottom, boolean active, boolean center, boolean direction,
                         double mx, double my, String id, Runnable action) {
        var hit = new Hit(x, clippedTop, w, clippedBottom - clippedTop, action);
        menuHits.add(hit);
        boolean over = hit.contains(mx, my) && !dragging;
        float highlight = hover(id, over);
        int bg = direction ? blend(MENU_COLOR, MENU_ROW, highlight)
                : active ? MENU_GOLD : blend(MENU_ROW, MENU_HOVER, highlight);
        int ink = direction ? (active ? MealArt.LIGHT : 0xFFB9B39F)
                : active ? MealArt.TEXT : blend(MealArt.LIGHT, MealArt.TEXT, highlight);
        MealArt.roundedPanel(gui, x, y, w, height, Math.min(7, height / 2), bg);
        if (!center) {
            int marker = active ? (direction ? MENU_GOLD : MealArt.TEXT) : 0xFF777063;
            MealArt.disc(gui, x + 8, y + height / 2, 4, marker);
            MealArt.disc(gui, x + 8, y + height / 2, 2, bg);
            if (active && direction) MealArt.disc(gui, x + 8, y + height / 2, 1, marker);
        }
        drawLabel(gui, title, center ? x + w / 2 : x + 17, y + (height - 7) / 2, w - (center ? 6 : 21), ink, !center);
    }

    private double menuX(double x) { return menuAnchorX + (x - menuAnchorX) / menuScale; }
    private double menuY(double y) { return menuAnchorY + (y - menuAnchorY) / menuScale; }

    private static void chevron(GuiGraphics gui, int x, int y, boolean up, int color) {
        for (int i = 0; i < 3; i++) {
            int row = up ? y + i - 1 : y - i + 1;
            gui.fill(x - i, row, x + i + 1, row + 1, color);
        }
    }

    static void drawItem(GuiGraphics gui, ItemStack stack, int cx, int cy, int size) {
        var key = net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (key.getNamespace().equals(Xbgd.ID)) {
            if (stack.is(Xbgd.RECIPE_CARD.get())) {
                StarLetterScreen.drawRecipeCard(gui, stack, cx, cy, size);
                return;
            }
            int x = cx - size / 2, y = cy - size / 2;
            var land = ShoreSpecies.of(stack);
            var fish = AquaticCatalog.of(stack);
            if ((land != null && land.land() && MealArt.drawAtlasIcon(gui, "item/land/" + land.id, x, y, size))
                    || (fish != null && MealArt.drawAtlasIcon(gui, "item/aquatic/" + fish.id(), x, y, size))
                    || MealArt.drawItemIcon(gui, key.getPath(), x, y, size)) return;
        }
        gui.pose().pushPose();
        gui.pose().translate(cx - size / 2f, cy - size / 2f, 0);
        gui.pose().scale(size / 16f, size / 16f, 1);
        gui.renderItem(stack, 0, 0);
        gui.pose().popPose();
    }

    private void drawCount(GuiGraphics gui, BigInteger count, int center, int top, int maxWidth) {
        float scale = 0.68f;
        int limit = (int)((maxWidth - 4) / scale);
        String label = count.toString();
        if (font.width(label) > limit) label = font.plainSubstrByWidth(label, limit - font.width("+")) + "+";
        int textWidth = font.width(label);
        int badgeWidth = (int)Math.ceil(textWidth * scale) + 5;
        gui.pose().pushPose();
        gui.pose().translate(center, top, SLOT_OVERLAY_Z);
        MealArt.roundedPanel(gui, -badgeWidth, 0, badgeWidth, 9, 3, MealArt.DARK);
        gui.pose().translate(-textWidth * scale - 2, 1, 0);
        gui.pose().scale(scale, scale, 1);
        gui.drawString(font, label, 0, 0, MealArt.LIGHT, false);
        gui.pose().popPose();
    }

    private void drawLabel(GuiGraphics gui, Component label, int x, int y, int maxWidth, int color, boolean leftAligned) {
        String text = font.plainSubstrByWidth(label.getString(), (int)(maxWidth / TEXT_SCALE));
        gui.pose().pushPose();
        gui.pose().translate(x, y, 0);
        gui.pose().scale(TEXT_SCALE, TEXT_SCALE, 1);
        gui.drawString(font, text, leftAligned ? 0 : -font.width(text) / 2, 0, color, false);
        gui.pose().popPose();
    }

    private void details(GuiGraphics gui, int panel, long now) {
        int w = Math.min(138, Math.max(70, width - panel - 12));
        float shown = MealArt.springIn((now - selectedAt) / 290f);
        int x = left - Math.round((w - 3) * shown);
        if (mealsOpen) {
            mealSummary(gui, x, w, now);
            return;
        }
        var plan = Furniture.card(selected.stack());
        var furnishing = Furniture.get(selected.stack());
        boolean food = category == Category.FOOD;
        boolean dish = MealState.Meal.fromSlot(selected.slot()) != null;
        boolean crop = Showcase.isCrop(selected.stack());
        boolean plant = PlantCatalog.contains(selected.stack());
        boolean tree = selected.stack().is(TREES);
        boolean specimen = Museum.habitat(selected.stack()) != null;
        boolean land = Museum.habitat(selected.stack()) == Museum.Habitat.LAND;
        boolean landSummary = land && !choosingQuantity;
        int h = choosingQuantity ? 198 : food || crop || plant ? 197 : 167;
        int y = Math.max(28, (height - h) / 2);
        detailLeft = x;
        if (choosingQuantity) {
            detailTop = y;
            detailBottom = y + h;
            MealArt.roundedPanel(gui, x, y, w + 17, h, 18, MealArt.PANEL);
        } else {
            detailTop = Math.max(2, y - (landSummary ? 30 : 12));
            detailBottom = y + h + 12;
            attachedSummary(gui, x, detailTop, w, landSummary ? y + 146 : detailBottom);
        }
        drawItem(gui, selected.stack(), x + w / 2, y + (landSummary ? 0 : 21),
                landSummary ? Math.min(Math.min(64, 2 * (y - 2)), w * 55 / 100) : 49);
        int center = x + w / 2;
        detailText(gui, selected.stack().getHoverName().getString(), center, y + (landSummary ? 34 : 47),
                w - 12, landSummary ? 1.22f : .98f, 0xFF5F492E, true, true);
        int divider = landSummary ? Math.round(w * .43f) : w / 2;
        MealArt.roundedPanel(gui,center-divider/2,y+(landSummary ? 46 : 58),divider,2,1,
                tree || land ? 0xFFC9C8BD : detailQuality());
        var info = ItemInfo.of(selected.stack());
        var foodDetail = FoodDetails.of(selected.stack());
        var meal = MealState.Meal.of(selected.stack());
        String kind = itemKind(info, foodDetail);
        if (landSummary) detailText(gui, kind, center, y + 53, w - 12, 1f, 0xFF8D806A, true, true);
        else drawLabel(gui, Component.literal(kind), center, y+64,w-12,0xFF817563,false);
        var custom = selected.stack().get(net.minecraft.core.component.DataComponents.CUSTOM_DATA);
        var landSpecies = land ? ShoreSpecies.of(selected.stack()) : null;
        int size = custom != null && custom.copyTag().contains("size") ? custom.copyTag().getInt("size")
                : landSpecies != null && landSpecies.min() > 0 ? landSpecies.referenceSize() : 0;
        if (!choosingQuantity && size > 0) {
            String measurement = String.format(Locale.ROOT, "%.2f", size / 100.0);
            String length = land ? Component.translatable("detail.xbgd.land.length", measurement).getString()
                    : detailLabel("size", measurement);
            int lengthW = Math.min(w - 22, Math.round(font.width(length) * .87f));
            gui.pose().pushPose();
            int lengthY = y + (landSummary ? 65 : 76);
            gui.pose().translate(center - lengthW / 2 - 6, lengthY + 4, 0);
            BackpackIcons.draw(gui, "ruler", 8, 0xFF8D7F6A);
            gui.pose().popPose();
            detailText(gui, length, center + 5, lengthY, lengthW + 1, .87f, 0xFF817563, true, false);
        }
        if (choosingQuantity) {
            drawLabel(gui,Component.translatable("screen.xbgd.quantity", selected.count()),center,y+76,w-10,0xFF817563,false);
        } else if (plan != null) {
            int row = y + 89;
            detailText(gui,plan.label(),center,y+75,w-15,.78f,0xff877556,true,false);
            for (var need : plan.needs()) {
                long owned = need.owned(MealNetwork.clientBackpack);
                drawItem(gui, StarRewards.item(need.id()),x+15,row+4,10);
                detailText(gui,need.name(),x+23,row,w-68,.78f,0xff685737,false,false);
                detailText(gui,Math.min(9999,owned)+"/"+need.count(),x+w-25,row,35,.75f,
                        owned>=need.count()?0xff56763c:0xffb15239,true,false);
                row+=11;
            }
        } else if (furnishing!=null) {
            detailText(gui,furnishing.label(),center,y+75,w-16,.8f,0xff877556,true,false);
        } else if (land && quality(selected.stack()) != ItemQuality.COMMON) {
            gui.pose().pushPose();
            gui.pose().translate(x + w * .066f, y + 10, 0);
            BackpackIcons.draw(gui, "spark", 10, 0xFF9A9275);
            BackpackIcons.draw(gui, "spark", 7, 0xFFFFF8D2);
            gui.pose().popPose();
        } else if (specimen && !land) {
            boolean donated = MealNetwork.clientDonated.contains(Museum.species(selected.stack()));
            String status = detailLabel(donated ? "donated" : "undonated");
            int badgeW = Math.min(w - 4, Math.round(font.width(status) * .78f) + 22);
            int badgeX = Math.max(2, x - 2);
            MealArt.roundedPanel(gui, badgeX, y, badgeW, 14, 7, 0xFFE5E2C9);
            MealArt.roundedPanel(gui, badgeX + 2, y + 2, badgeW - 4, 10, 5,
                    donated ? 0xFF4D7658 : 0xFF648A60);
            detailText(gui, status, badgeX + 6, y + 4, badgeW - 22, .78f, 0xFFF0E5A9, false, true);
            gui.pose().pushPose();
            gui.pose().translate(badgeX + badgeW - 8, y + 7, 0);
            BackpackIcons.draw(gui, "museum", 9, 0xFFF0E5A9);
            gui.pose().popPose();
        } else if (crop) {
            drawLabel(gui, Component.translatable("screen.xbgd.restore", Xbgd.storedStrength(selected.stack())), center, y+76,w-10,0xFF817563,false);
        } else if (tree && !info.cuisine().isBlank()) {
            boolean specialty = ItemInfo.isIslandSpecialty(selected.stack());
            int badgeWidth = Math.min(w - 12, Math.round(font.width(info.cuisine()) * .78f) + (specialty ? 23 : 12));
            int badgeX = center - badgeWidth / 2;
            MealArt.roundedPanel(gui, badgeX, y + 79, badgeWidth, 13, 6, 0xFFDED9C3);
            if (specialty) {
                gui.pose().pushPose();
                gui.pose().translate(badgeX + 8, y + 85, 0);
                MealArt.disc(gui, 0, 0, 4, 0xFF6D8FBA);
                BackpackIcons.draw(gui, "specialty", 6, 0xFFFFFCF2);
                gui.pose().popPose();
            }
            detailText(gui, info.cuisine(), center + (specialty ? 6 : 0), y + 82,
                    badgeWidth - (specialty ? 19 : 8), .78f, 0xFF8F816C, true, false);
        } else if (plant && !info.cuisine().isBlank()) {
            drawLabel(gui,Component.literal(info.cuisine()),center,y+84,w-10,0xFF817563,false);
        } else if (meal != null) {
            drawLabel(gui, Component.translatable("screen.xbgd.restore", meal.strength), center, y+76,w-10,0xFF817563,false);
            traitRow(gui, foodDetail == null ? info.traitLabels() : foodDetail.traitLabels(),
                    center, y+85,w-12,false);
            String cuisine = foodDetail == null ? info.cuisine() : java.util.Objects.toString(foodDetail.cuisine(), "");
            if (!cuisine.isBlank()) {
                boolean hexia = FoodDetails.hasHexiaCuisine(selected.stack()) || ItemInfo.hasHexiaRegion(selected.stack());
                int cw = Math.round(font.width(cuisine)*.78f)+(hexia?18:10);
                MealArt.roundedPanel(gui,center-cw/2,y+99,cw,12,6,0xFFDED9C3);
                if(hexia) sprite(gui,"hexia",center-cw/2+4,y+101,8,8);
                detailText(gui,cuisine,center+(hexia?5:0),y+102,cw-8,.78f,0xFF8F816C,true,false);
            }
        }
        if (!choosingQuantity) {
            int linkY = y+(plan!=null ? 146 : StarRewards.isStar(selected.stack()) ? 140 : specimen ? 107 : tree || meal != null ? 117 : plant && !crop ? 106 : 90);
            detailsLink(gui, center, linkY, w);
        }
        int max = selected.count();
        int buttonX = x + w / 7;
        int buttonW = w - 2 * (w / 7);
        if (choosingQuantity) {
            quantity = Math.clamp(quantity, 1, Math.max(1, max));
            drawQuantitySlider(gui, x, y, w, max, now, mouseX, mouseY);
            button(gui, "screen.xbgd.drop", buttonX, y + 151, buttonW, 17, this::drop);
            button(gui, "screen.xbgd.cancel", buttonX, y + 171, buttonW, 17, () -> choosingQuantity = false);
        } else {
            if (plan!=null && !plan.needs().isEmpty()) {
                int slot = selected.slot();
                boolean ready=plan.needs().stream().allMatch(n -> n.owned(MealNetwork.clientBackpack)>=n.count());
                if (ready) button(gui,"screen.xbgd.craft_furniture",buttonX,y+158,buttonW,17,
                        () -> MealNetwork.send(MealNetwork.Action.CRAFT_FURNITURE,slot));
                else drawLabel(gui,Component.translatable("screen.xbgd.need_materials"),center,y+162,
                        w-14,0xffae543d,false);
                button(gui,"screen.xbgd.drop",buttonX,y+179,buttonW,17,this::beginDrop);
            } else if (StarRewards.isStar(selected.stack())) {
                int slot = selected.slot();
                button(gui, "screen.xbgd.star_open", buttonX, y + 158, buttonW, 19,
                        () -> openLetter(slot));
            } else if (StarRewards.furniture(selected.stack())) {
                button(gui, "screen.xbgd.decorate", buttonX, y + 110, buttonW, 18, this::decorate);
                button(gui, "screen.xbgd.drop", buttonX, y + 132, buttonW, 18, this::beginDrop);
            } else if (food && dish) {
                int actionWidth = Math.min(buttonW,w*65/100);
                int first = x+w*23/100;
                button(gui, "screen.xbgd.eat", first, y + 132, actionWidth, 18,
                        () -> MealNetwork.send(MealNetwork.Action.EAT_ITEM, selected.slot()));
                button(gui, "screen.xbgd.decorate", first+2, y + 152, actionWidth, 18, this::decorate);
                button(gui, "screen.xbgd.hold", first+5, y + 172, actionWidth, 18, this::showcase);
            } else if (crop || Showcase.isFood(selected.stack())) {
                button(gui, "screen.xbgd.eat", buttonX, y + 101, buttonW, 18,
                        () -> MealNetwork.send(MealNetwork.Action.EAT_ITEM, selected.slot()));
                button(gui, "screen.xbgd.decorate", buttonX, y + 122, buttonW, 18, this::decorate);
                button(gui, ItemInfo.isVegetable(selected.stack()) ? "screen.xbgd.showcase" : "screen.xbgd.hold",
                        buttonX, y + 143, buttonW, 18, this::showcase);
                button(gui, "screen.xbgd.drop", buttonX, y + 164, buttonW, 18, this::beginDrop);
            } else if (tree) {
                int actionWidth = Math.min(buttonW, w * 65 / 100);
                int first = x + w * 23 / 100;
                button(gui, "screen.xbgd.plant_on_ground", first, y + 132, actionWidth, 18, this::decorate);
                button(gui, "screen.xbgd.drop", first + 2, y + 152, actionWidth, 18, this::beginDrop);
            } else if (plant) {
                button(gui,"screen.xbgd.decorate",buttonX,y+122,buttonW,18,this::decorate);
                button(gui,"screen.xbgd.showcase",buttonX+2,y+143,buttonW,18,this::showcase);
                button(gui,"screen.xbgd.drop",buttonX+4,y+164,buttonW,18,this::beginDrop);
            } else if (land) {
                int actionWidth = w * 62 / 100;
                int first = x + w * 28 / 100;
                button(gui, "screen.xbgd.drop", first, y + 122, actionWidth, 18, this::beginDrop);
                button(gui, "screen.xbgd.showcase", first + 2, y + 143, actionWidth, 18, this::showcase);
            } else if (specimen) {
                button(gui, "screen.xbgd.drop", buttonX, y + 122, buttonW, 18, this::beginDrop);
                button(gui, "screen.xbgd.showcase", buttonX, y + 143, buttonW, 18, this::showcase);
            } else {
                button(gui, "screen.xbgd.drop", buttonX, y + 99, buttonW, 18, this::beginDrop);
            }
        }
    }

    private void mealSummary(GuiGraphics gui, int x, int w, long now) {
        int pouchTop = height - 15 - (24 + font.lineHeight + 2 * mealSlotRadius());
        int top = Math.max(27, (pouchTop - 176 + 27) / 2);
        int bottom = Math.max(top + 77, Math.min(top + 176, pouchTop - 4));
        int center = x + w / 2;
        ItemStack stack = selected.stack();
        var meal = MealState.Meal.fromSlot(selected.slot());
        var info = ItemInfo.of(stack);
        var food = FoodDetails.of(stack);

        detailLeft = x;
        detailTop = top;
        detailBottom = bottom;
        attachedSummary(gui, x, top, w, bottom);
        int iconSize = Math.min(w / 2, Math.clamp((bottom - top - 53) / 2, 18, 56));
        drawItem(gui, stack, center, top + iconSize / 2 + 2, iconSize);
        int titleY = top + iconSize + 6;
        detailText(gui, stack.getHoverName().getString(), center, titleY, w - 12, 1.12f, 0xFF5F492E, true, true);
        MealArt.roundedPanel(gui, center - w / 5, titleY + 12, 2 * (w / 5), 2, 1, detailQuality());
        drawLabel(gui, Component.literal(itemKind(info, food)), center, titleY + 17, w - 12, 0xFF817563, false);

        int bodyTop = titleY + 29, bodyBottom = bottom - 16;
        int bodyHeight = bodyBottom - bodyTop;
        int inset = Math.max(8, w / 9), textWidth = w - 2 * inset - 7;
        var lines = new ArrayList<String>();
        lines.add(Component.translatable("screen.xbgd.restore", meal != null ? meal.strength
                : Xbgd.storedStrength(stack)).getString());
        if (food != null) {
            if (food.effectSummary() != null && !food.effectSummary().isBlank())
                lines.addAll(infoLines(food.effectSummary(), (int)(textWidth / .88f)));
            if (food.effect() != null && !food.effect().isBlank())
                lines.addAll(infoLines(food.effect(), (int)(textWidth / .88f)));
        } else if (!info.effect().isBlank()) {
            lines.addAll(infoLines(info.effect(), (int)(textWidth / .88f)));
        }
        int contentHeight = lines.size() * 11;
        int limit = Math.max(0, contentHeight - bodyHeight);
        summaryScroll.advance(now, limit);
        int clipLeft = Math.max(0, x + inset), clipRight = Math.min(left, x + w - inset + 2);
        if (clipRight > clipLeft && bodyHeight > 0) {
            gui.enableScissor(clipLeft, bodyTop, clipRight, bodyBottom);
            gui.pose().pushPose();
            gui.pose().translate(0, -summaryScroll.position(), 0);
            for (int i = 0; i < lines.size(); i++)
                detailText(gui, lines.get(i), center, bodyTop + 11 * i, textWidth, .88f, 0xFF817563, true, i == 0);
            gui.pose().popPose();
            gui.disableScissor();
            if (limit > 0) {
                summaryViewport = new Hit(clipLeft, bodyTop, clipRight - clipLeft, bodyHeight, null);
                scrollRail(gui, x + w - inset, bodyTop, bodyHeight, contentHeight, summaryScroll.position());
            }
        }
        detailsLink(gui, center, bottom - 11, w);
    }

    private static void scrollRail(GuiGraphics gui, int x, int top, int viewport, int content, double offset) {
        int thumb = Math.clamp(viewport * viewport / content, Math.min(8, viewport), viewport);
        int y = top + (int)Math.round((viewport - thumb) * Math.clamp(offset / (content - viewport), 0, 1));
        MealArt.roundedPanel(gui, x, top, 3, viewport, 1, 0xFFDED9C3);
        MealArt.roundedPanel(gui, x, y, 3, thumb, 1, 0xFFB9B099);
    }

    private void detailsLink(GuiGraphics gui, int center, int y, int w) {
        String details = detailLabel("link");
        int linkWidth = Math.max(38, Math.min(w, Math.round(.83f * font.width(details)) + 16));
        var link = new Hit(center - linkWidth / 2, y - 3, linkWidth, 12, () -> {
            infoOpened = Util.getMillis();
            infoClosing = -1;
            infoExpanded = infoTogglePressed = false;
            infoScroll.reset();
            infoBounds = infoViewport = infoToggle = null;
        });
        hits.add(link);
        float t = hover("details", link.contains(mouseX, mouseY));
        gui.pose().pushPose();
        gui.pose().translate(center, y, 0);
        gui.pose().scale(1 + .09f * t, 1 + .09f * t, 1);
        detailText(gui, details, -3, 0, linkWidth - 12, .83f, blend(0xFFC79D38, 0xFF765023, t), true, true);
        sprite(gui, "arrow", Math.min(linkWidth - 12, Math.round(.83f * font.width(details))) / 2 + 1, 1, 4, 6);
        gui.pose().popPose();
    }

    private int listEdge(int y) {
        double norm = 2.0 * y / height - 1;
        return left - (int)(9 * (1 - norm * norm));
    }

    private void attachedSummary(GuiGraphics gui, int x, int top, int w, int bottom) {
        float radius = Math.min(w / 2f, (bottom - top) * .45f);
        float blendRadius = Math.min(20, w * .145f);
        for (int y = Math.max(0, top); y < Math.min(height, bottom); y++) {
            float dy = Math.max(0, Math.max(top + radius - y - .5f, y + .5f - (bottom - radius)));
            float inset = radius - (float)Math.sqrt(Math.max(0, radius * radius - dy * dy));
            int rail = listEdge(y & ~1);
            int right = x + w - Math.round(inset);
            gui.fill(x + Math.round(inset), y, right, y + 1, MealArt.PANEL);
            // Round only the concave join; the exposed cap keeps its original circular profile.
            int start = Math.max(right, (int)Math.floor(rail - blendRadius));
            for (int px = start; px < rail; px++) {
                float dx = Math.max(0, Math.abs(px + .5f - x - w / 2f) - (w / 2f - radius));
                float cap = (float)Math.sqrt(dx * dx + dy * dy) - radius;
                float list = rail - px - .5f;
                float blend = Math.max(0, blendRadius - Math.abs(cap - list)) / blendRadius;
                if (Math.min(cap, list) <= blendRadius * .25f * blend * blend)
                    gui.fill(px, y, px + 1, y + 1, MealArt.PANEL);
            }
        }
    }

    private int detailQuality() {
        var quality = quality(selected.stack());
        return quality == ItemQuality.PURPLE ? 0xFF9F85A5 : quality.background;
    }

    private String itemKind(ItemInfo info, FoodDetails food) {
        if (selected.stack().is(TREES)) return detailLabel("tree");
        return food == null ? info.type(selected.stack()) : food.kind();
    }

    private static void sprite(GuiGraphics gui,String id,int x,int y,int w,int h) {
        gui.blit(Xbgd.id("textures/gui/detail/"+id+".png"),x,y,w,h,0,0,1,1,1,1);
    }

    private void detailText(GuiGraphics gui,String text,int x,int y,int max,float size,int ink,boolean center,boolean bold) {
        var label=Component.literal(text).withStyle(style -> style.withBold(bold));
        int width=font.width(label);
        float scale=Math.min(size,max/(float)Math.max(1,width));
        gui.pose().pushPose();
        gui.pose().translate(x,y,0);
        gui.pose().scale(scale,scale,1);
        gui.drawString(font,label,center?-width/2:0,0,ink,false);
        gui.pose().popPose();
    }

    private static String detailLabel(String key, Object... arguments) {
        return Component.translatable("screen.xbgd.item_info." + key, arguments).getString();
    }

    private void traitRow(GuiGraphics gui,List<String> words,int anchor,int y,int max,boolean caption) {
        if(words.isEmpty()) return;
        String ingredients = detailLabel("ingredients");
        int captionWidth = Math.max(19, Math.round(.82f * font.width(ingredients)));
        int start=caption ? 17+captionWidth : 11;
        int width=start;
        for(String word:words) width+=Math.round(.82f*font.width(word))+12;
        float scale=Math.min(1,max/(float)width);
        gui.pose().pushPose();
        gui.pose().translate(caption?anchor:anchor-width*scale/2,y,0);
        gui.pose().scale(scale,scale,1);
        sprite(gui,"traits",0,1,9,9);
        if(caption) {
            gui.fill(11,2,12,9,0xFFD4CDB6);
            detailText(gui,ingredients,15,2,captionWidth,.82f,0xFF9E9582,false,false);
        }
        for(String word:words) {
            int w=Math.round(.82f*font.width(word))+9;
            MealArt.roundedPanel(gui,start,0,w,11,5,caption?0xFFF7F4DD:0xFFF5F1D9);
            detailText(gui,word,start+w/2,2,w-6,.82f,0xFFA39985,true,false);
            start+=w+3;
        }
        gui.pose().popPose();
    }

    private List<String> infoLines(String text, int width) {
        var lines = new ArrayList<String>();
        var wrapped = font.split(Component.literal(text), width);
        for (var line : wrapped) {
            var plain = new StringBuilder();
            line.accept((index, style, codePoint) -> { plain.appendCodePoint(codePoint); return true; });
            lines.add(plain.toString());
        }
        return lines;
    }

    private void renderInfo(GuiGraphics gui, long now) {
        float opacity = infoClosing < 0 ? MealArt.smooth((now-infoOpened)/190f)
                : 1-MealArt.smooth((now-infoClosing)/155f);
        if (infoClosing >= 0 && opacity <= 0) { infoOpened=infoClosing=-1; return; }
        var info = ItemInfo.of(selected.stack());
        var foodDetail = FoodDetails.of(selected.stack());
        var meal = MealState.Meal.of(selected.stack());
        int w = DETAIL_SHEET_WIDTH;
        int inset = w / 10;
        int textWidth = w - 2 * inset;
        String description = foodDetail == null || foodDetail.description() == null
                ? info.description() : foodDetail.description();
        String season = MarketRenderer.season(selected.stack());
        var lines = infoLines((season.isEmpty() ? "" : season + "\n") + description, (int)(textWidth / .92f));
        var observations = FishObservations.rows(selected.stack());
        var shore = ShoreSpecies.of(selected.stack());
        if (observations.isEmpty() && shore != null) observations = shore.details();
        var rows = !observations.isEmpty() ? observations : foodDetail == null
                ? (info.effect().isBlank() ? List.<FoodDetails.Row>of()
                        : List.of(new FoodDetails.Row("screen.xbgd.item_info.effect", info.effect())))
                : foodDetail.rows();
        int labelWidth = 67;
        int valueWidth = textWidth - labelWidth;
        var values = infoExpanded
                ? rows.stream().map(row -> infoLines(row.value(), (int)(valueWidth / .90f))).toList()
                : List.<List<String>>of();
        int rowsHeight = values.stream().mapToInt(value -> 5 + value.size() * 11).sum();
        if (rowsHeight > 0) rowsHeight += 5;
        var traits = foodDetail == null ? info.traitLabels() : foodDetail.traitLabels();
        int strength = meal == null ? Xbgd.storedStrength(selected.stack()) : meal.strength;
        String region = foodDetail == null ? info.cuisine() : java.util.Objects.toString(foodDetail.cuisine(), "");
        boolean showRegion = !region.isBlank();
        String source = foodDetail == null || foodDetail.source() == null || foodDetail.source().isBlank()
                ? info.source() : foodDetail.source();
        boolean fish = AquaticCatalog.of(selected.stack()) != null;
        var sourceLines = infoLines(source, (int)((textWidth - 20) / .97f));
        int sourceHeight = fish ? sourceLines.size() * 19 : sourceLines.size() * 11;
        int bodyHeight = lines.size() * 11 + rowsHeight + (traits.isEmpty() ? 0 : 15)
                + (strength > 0 ? 14 : 0) + (showRegion ? 15 : 0) + (fish ? 26 : 35) + sourceHeight;
        int bodyTop = 78;
        int h = Math.min(248, bodyTop + bodyHeight + 14);
        int bodyBottom = h - 14;
        int viewportHeight = bodyBottom - bodyTop;
        int scrollLimit = Math.max(0, bodyHeight - viewportHeight);
        infoScroll.advance(now, scrollLimit);
        float fit=detailSheetScale(w,h);
        gui.flush();
        minecraft.gameRenderer.processBlurEffect(opacity);
        minecraft.getMainRenderTarget().bindWrite(false);
        gui.pose().pushPose();
        gui.pose().translate(width/2f,height*.48f,450);
        gui.fill(-width,-height,width,height,ToolWheel.color(0xFF201E1B,.43f*opacity));
        float scale=(.87f+.13f*opacity)*fit;
        infoScale = scale;
        gui.pose().scale(scale,scale,1);
        gui.pose().translate(-w/2f,-h/2f,0);
        gui.setColor(1,1,1,opacity);
        sprite(gui,"sheet",0,0,w,h);
        int titleX = w * 34 / 100;
        int discY = 46;
        MealArt.disc(gui, DETAIL_ICON_X, discY, 23, detailQuality());
        drawItem(gui, selected.stack(), DETAIL_ICON_X, discY - 4, 47);
        detailText(gui,selected.stack().getHoverName().getString(),titleX,37,w-inset-titleX,1.18f,0xFF5A4732,false,true);
        for (int dx=titleX;dx<w-inset;dx+=3) gui.fill(dx,54,dx+1,55,0xFFC9C5B3);
        String kind = itemKind(info, foodDetail);
        String owned=detailLabel("owned", selected.total());
        int ownedWidth=Math.min(w/4,Math.round(font.width(owned)*.87f));
        detailText(gui,kind,titleX,59,fish ? w-inset-ownedWidth-titleX-5 : 72,.87f,0xFF9E9582,false,false);
        detailText(gui,owned,w-inset-ownedWidth,59,ownedWidth,.87f,0xFF9E9582,false,false);
        float screenX = (width - w * scale) / 2;
        float screenY = height * .48f - h * scale / 2;
        infoToggle = null;
        if (!rows.isEmpty()) {
            int toggleX = w - inset - 10, toggleY = 27;
            int x = (int)Math.floor(screenX + (toggleX - 9) * scale);
            int y = (int)Math.floor(screenY + (toggleY - 9) * scale);
            infoToggle = new Hit(x, y, (int)Math.ceil(18 * scale), (int)Math.ceil(18 * scale), null);
            boolean over = infoClosing < 0 && infoToggle.contains(mouseX, mouseY);
            float zoom = hover("info_toggle", over && !infoTogglePressed);
            gui.pose().pushPose();
            gui.pose().translate(toggleX, toggleY, 0);
            gui.pose().scale(1 + .10f * zoom, 1 + .10f * zoom, 1);
            MealArt.roundedPanel(gui, -9, -9, 18, 18, 7, infoExpanded ? 0xFFE6D6AA : 0xFFF5F1D9);
            int ink = blend(0xFF8D7F6A, 0xFF765023, zoom);
            gui.renderOutline(-4, -5, 8, 10, ink);
            gui.fill(-2, -2, 2, -1, ink);
            gui.fill(-2, 1, 2, 2, ink);
            gui.pose().popPose();
        }
        gui.enableScissor((int)Math.floor(screenX + inset * scale),
                (int)Math.floor(screenY + bodyTop * scale),
                (int)Math.ceil(screenX + (w - inset) * scale),
                (int)Math.ceil(screenY + bodyBottom * scale));
        gui.pose().pushPose();
        gui.pose().translate(0, -infoScroll.position(), 0);
        int y = bodyTop;
        if (strength > 0) {
            detailText(gui,Component.translatable("screen.xbgd.restore", strength).getString(),inset,y,textWidth,.95f,0xFF776852,false,true);
            y+=14;
        }
        for(String line:lines) {
            detailText(gui,line,inset,y,w-2*inset,.92f,0xFF776852,false,false);
            y+=11;
        }
        if (!traits.isEmpty()) {
            traitRow(gui,traits,inset,y+2,textWidth,true);
            y+=15;
        }
        if (showRegion) {
            int chipWidth=Math.min(textWidth,font.width(region)+22);
            MealArt.roundedPanel(gui,inset,y+1,chipWidth,13,6,0xFFE3DEC8);
            if (FoodDetails.hasHexiaCuisine(selected.stack()) || ItemInfo.hasHexiaRegion(selected.stack()))
                sprite(gui,"hexia",inset+3,y+3,8,8);
            detailText(gui,region,inset+14,y+3,chipWidth-15,.82f,0xFF817563,false,false);
            y+=15;
        }
        detailText(gui,detailLabel("source"),inset,y+9,textWidth,.97f,0xFF8D7F6A,false,true);
        if (fish) {
            y += 22;
            for (String line : sourceLines) {
                MealArt.roundedPanel(gui,inset,y,textWidth,16,8,0xFFF7F4DD);
                gui.pose().pushPose();
                gui.pose().translate(inset + 4, y + 8, 0);
                BackpackIcons.draw(gui, "spark", 6, 0xFFE8E5CF);
                gui.pose().popPose();
                detailText(gui,line,inset+12,y+4,textWidth-22,.97f,0xFF5A4732,false,true);
                y += 19;
            }
        } else {
            MealArt.roundedPanel(gui,inset,y+22,textWidth,12 + sourceLines.size() * 11,11,0xFFF7F4DD);
            for (String line : sourceLines) {
                detailText(gui,line,inset+10,y+29,textWidth-20,.97f,0xFF5A4732,false,true);
                y += 11;
            }
            y += 40;
        }
        for (int i = 0; i < values.size(); i++) {
            detailText(gui, Component.translatable(rows.get(i).label()).getString(),
                    inset, y, labelWidth - 5, .90f, 0xFF8D7F6A, false, true);
            for (String line : values.get(i)) {
                detailText(gui, line, inset + labelWidth, y, valueWidth, .90f, 0xFF776852, false, false);
                y += 11;
            }
            y += 5;
        }
        gui.pose().popPose();
        gui.disableScissor();
        if (scrollLimit > 0)
            scrollRail(gui, w - inset + 5, bodyTop, viewportHeight, bodyHeight, infoScroll.position());
        gui.flush();
        gui.setColor(1,1,1,1);
        gui.pose().popPose();
        infoBounds = new Hit((int)screenX, (int)screenY, (int)(w * scale), (int)(h * scale), null);
        infoViewport = scrollLimit > 0 ? new Hit(infoBounds.x, (int)(screenY + bodyTop * scale),
                infoBounds.w, (int)(viewportHeight * scale), null) : null;
        if (infoClosing < 0 && !infoTogglePressed && infoToggle != null && infoToggle.contains(mouseX, mouseY)) {
            gui.renderTooltip(font, Component.translatable(infoExpanded ? "screen.xbgd.item_info.collapse"
                    : "screen.xbgd.item_info.expand"), mouseX, mouseY);
        }
    }

    private float detailSheetScale(int w, int h) {
        return Math.min(width * .47f / w, Math.min(height * .75f / w, (height - 12f) / h));
    }

    private void renderCoinInfo(GuiGraphics gui, long now) {
        float opacity = coinInfoClosing < 0 ? MealArt.smooth((now - coinInfoOpened) / 210f)
                : 1 - MealArt.smooth((now - coinInfoClosing) / 165f);
        if (coinInfoClosing >= 0 && opacity <= 0) {
            coinInfoOpened = coinInfoClosing = -1;
            coinInfoBounds = null;
            return;
        }
        int w = DETAIL_SHEET_WIDTH, h = 162;
        float fit = detailSheetScale(w, h);
        float scale = (.88f + .12f * opacity) * fit;
        int balance = CoinCounter.displayed(MealNetwork.clientState.coins(), now);

        gui.flush();
        minecraft.gameRenderer.processBlurEffect(opacity);
        minecraft.getMainRenderTarget().bindWrite(false);
        gui.pose().pushPose();
        gui.pose().translate(width / 2f, height * .48f, 450);
        gui.fill(-width, -height, width, height, ToolWheel.color(0xFF201E1B, .43f * opacity));
        gui.pose().scale(scale, scale, 1);
        gui.pose().translate(-w / 2f, -h / 2f, 0);
        gui.setColor(1, 1, 1, opacity);
        sprite(gui, "coin_sheet", 0, 0, w, h);

        int titleX = 94;
        MealArt.disc(gui, DETAIL_ICON_X, 37, 24, MealArt.FILLED);
        MealArt.icon(gui, "twig_coin", DETAIL_ICON_X - 23, 10, 46);
        detailText(gui, detailLabel("coin_name"), titleX, 29, 150, 1.18f, 0xFF5A4732, false, true);
        for (int x = titleX; x < w - 25; x += 3) gui.fill(x,45,x+1,46,0xFFC9C5B3);
        detailText(gui, detailLabel("currency"), titleX, 50, 60, .87f, 0xFF9E9582, false, false);
        String owned = detailLabel("owned", balance);
        int ownedWidth = Math.round(font.width(owned) * .87f);
        detailText(gui, owned, w - 25 - ownedWidth, 50, ownedWidth, .87f, 0xFF9E9582, false, false);
        int y = 73;
        for (String line : infoLines(detailLabel("coin_description"), (int)((w - 50) / .92f))) {
            detailText(gui, line, 25, y, w - 50, .92f, 0xFF776852, false, false);
            y += 11;
        }
        gui.flush();
        gui.setColor(1, 1, 1, 1);
        gui.pose().popPose();
        coinInfoBounds = new Hit((int) (width / 2f - w * scale / 2),
                (int) (height * .48f - h * scale / 2), (int) (w * scale), (int) (h * scale), null);
    }

    private void drawQuantitySlider(GuiGraphics gui, int x, int y, int w,
                                    int max, long now, int mx, int my) {
        int minusX = x + 11;
        int plusX = x + w - 25;
        int knobRadius = Math.clamp((w - 62) / 3, 4, 11);
        int clearance = 12 + knobRadius;
        quantitySliderMinX = minusX + clearance;
        quantitySliderMaxX = plusX - clearance;
        quantitySliderY = y + 128;
        quantitySliderSag = 10;
        int span = quantitySliderMaxX - quantitySliderMinX;
        quantitySliderBounds = new Hit(quantitySliderMinX - 8, quantitySliderY - 8,
                span + 17, quantitySliderSag + 17, null);
        quantityMinusBounds = new Hit(minusX - 10, quantitySliderY - 10, 21, 21, null);
        quantityPlusBounds = new Hit(plusX - 10, quantitySliderY - 10, 21, 21, null);

        float progress = max <= 1 ? 0 : (quantity - 1f) / (max - 1f);
        int knobX = quantitySliderMinX + Math.round(span * progress);
        int knobY = sliderY((knobX - minusX) / (float)(plusX - minusX));
        for (int px = minusX + 9; px <= plusX - 9; px++) {
            int py = sliderY((px - minusX) / (float)(plusX - minusX));
            gui.fill(px, py - 5, px + 1, py + 6, 0xFF494641);
            if (quantity > 1 && px >= quantitySliderMinX && px <= knobX)
                gui.fill(px, py - 1, px + 1, py + 2, MENU_GOLD);
        }

        boolean atMinimum = quantity <= 1;
        boolean atMaximum = quantity >= max;
        drawQuantityStep(gui, minusX, quantitySliderY, false, atMinimum,
                quantityMinusBounds.contains(mx, my));
        drawQuantityStep(gui, plusX, quantitySliderY, true, atMaximum,
                quantityPlusBounds.contains(mx, my));

        boolean overKnob = Math.hypot(mx - knobX, my - knobY) <= 13;
        float hover = hover("quantity_knob", overKnob);
        float scale = 1 + 0.08f * hover;
        gui.pose().pushPose();
        gui.pose().translate(knobX, knobY, 0);
        gui.pose().scale(scale, scale, 1);
        gui.pose().translate(-knobX, -knobY, 0);
        MealArt.disc(gui, knobX, knobY, knobRadius, MENU_GOLD);
        MealArt.disc(gui, knobX, knobY, knobRadius - 3, blend(0xFFD1A32B, 0xFFFFF1A8, hover));
        gui.pose().popPose();
        drawQuantityBubble(gui, knobX, knobY - 28, quantity);
    }

    private int sliderY(float progress) {
        return quantitySliderY + Math.round(quantitySliderSag * (float) Math.sin(Math.PI * progress));
    }

    private void drawQuantityStep(GuiGraphics gui, int x, int y, boolean plus, boolean disabled, boolean over) {
        float opacity = disabled ? 0.5f : 1f;
        float scale = 1 + 0.05f * (over && !disabled ? 1 : 0);
        gui.pose().pushPose();
        gui.pose().translate(x, y, 0);
        gui.pose().scale(scale, scale, 1);
        gui.pose().translate(-x, -y, 0);
        MealArt.disc(gui, x, y, 10, ToolWheel.color(0xFF37332F, opacity));
        int ink = ToolWheel.color(MealArt.LIGHT, opacity);
        gui.fill(x - 4, y - 1, x + 5, y + 2, ink);
        if (plus) gui.fill(x - 1, y - 4, x + 2, y + 5, ink);
        gui.pose().popPose();
    }

    private void drawQuantityBubble(GuiGraphics gui, int x, int y, int value) {
        gui.pose().pushPose();
        gui.pose().translate(x, y, 0);
        MealArt.disc(gui, 0, -2, 12, MENU_GOLD);
        gui.fill(-5, 7, 6, 10, MENU_GOLD);
        gui.fill(-4, 9, 5, 11, MENU_GOLD);
        String text = Integer.toString(value);
        int textX = -font.width(text) / 2;
        gui.drawString(font, text, textX, -7, MealArt.LIGHT, false);
        gui.drawString(font, text, textX + 1, -7, MealArt.LIGHT, false);
        gui.pose().popPose();
    }

    private void updateQuantity(double mouseX) {
        if (selected == null) return;
        int max = selected.count();
        if (max <= 1) {
            quantity = 1;
            return;
        }
        float progress = (float) Math.clamp((mouseX - quantitySliderMinX)
                / (quantitySliderMaxX - quantitySliderMinX), 0, 1);
        quantity = Math.clamp(1 + Math.round(progress * (max - 1)), 1, max);
    }

    private void decorate() {
        MealNetwork.send(MealNetwork.Action.EQUIP_TOOL, 0);
        ClientPlacement.start(selected.slot(), selected.stack());
        minecraft.setScreen(null);
    }

    private void beginDrop() {
        if (selected == null) return;
        int max = selected.count();
        if (max > 1) {
            quantity = Math.clamp(quantity, 1, max);
            choosingQuantity = true;
        } else {
            quantity = 1;
            drop();
        }
    }

    private void showcase() {
        if (selected == null) return;
        MealNetwork.send(MealNetwork.Action.SHOWCASE, selected.slot());
        onClose();
    }

    private void drop() {
        if (selected == null) return;
        MealNetwork.drop(selected.slot(), selected.part(), quantity);
        selected = null;
        minecraft.setScreen(null);
    }

    private static Hit at(List<Hit> targets, double x, double y) {
        for (int i = targets.size() - 1; i >= 0; i--) if (targets.get(i).contains(x, y)) return targets.get(i);
        return null;
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (infoOpened>=0) {
            if (infoClosing < 0 && button == 0) {
                infoTogglePressed = infoToggle != null && infoToggle.contains(x, y);
                if (infoBounds != null && !infoBounds.contains(x, y)) infoClosing = Util.getMillis();
                else if (infoViewport != null && infoViewport.contains(x, y))
                    beginPress(infoScroll, infoViewport, null, x, y);
            }
            return true;
        }
        if (coinInfoOpened >= 0) {
            if (coinInfoClosing < 0 && (coinInfoBounds == null || !coinInfoBounds.contains(x, y)))
                coinInfoClosing = Util.getMillis();
            return true;
        }
        if (closing >= 0 || pendingAction != null || button != 0) return true;
        if (choosingQuantity && quantityMinusBounds != null && quantityMinusBounds.contains(x, y)) {
            if (quantity > 1) quantity--;
            return true;
        }
        if (choosingQuantity && quantityPlusBounds != null && quantityPlusBounds.contains(x, y)) {
            if (selected != null) {
                int max = selected.count();
                if (quantity < max) quantity++;
            }
            return true;
        }
        if (choosingQuantity && quantitySliderBounds != null && quantitySliderBounds.contains(x, y)) {
            quantityDragging = true;
            updateQuantity(x);
            return true;
        }
        if (menu != null) {
            double mx = menuX(x);
            double my = menuY(y);
            Hit hit = at(menuHits, mx, my);
            if (menu == Menu.FILTER && filterViewport != null && filterViewport.contains(mx, my)) {
                beginPress(filterScroll, filterViewport, hit, mx, my);
            } else if (hit != null) {
                hit.action.run();
            } else if (menuBounds == null || !menuBounds.contains(mx, my)) {
                Menu previous = menu;
                closeMenu();
                if (previous != Menu.FILTER && filterButton != null && filterButton.contains(x, y)) toggleMenu(Menu.FILTER);
                if (previous != Menu.SORT && sortButton != null && !searchOpen && sortButton.contains(x, y)) toggleMenu(Menu.SORT);
            }
            return true;
        }
        if (searchOpen && search.isMouseOver(x, y)) return super.mouseClicked(x, y, button);
        setFocused(null);
        Hit hit = at(hits, x, y);
        var viewport = new Hit(left, 28, gridRight - left, listBottom - 28, null);
        if (summaryViewport != null && summaryViewport.contains(x, y)) {
            beginPress(summaryScroll, summaryViewport, null, x, y);
        } else if (viewport.contains(x, y)) {
            beginPress(scroll, viewport, hit, x, y);
        } else if (hit != null) hit.action.run();
        else if (x < left - 9 && (selected == null || x < detailLeft || y < detailTop || y > detailBottom)) onClose();
        return true;
    }

    private void beginPress(MealScroll target, Hit viewport, Hit hit, double x, double y) {
        pressedScroll = target;
        pressedViewport = viewport;
        pressed = hit;
        lastY = pressY = y;
        pressX = x;
        dragging = false;
        target.begin(Util.getMillis());
    }

    private void cancelPress() {
        if (pressedScroll != null) pressedScroll.end(Util.getMillis());
        pressedScroll = null;
        pressedViewport = pressed = null;
        dragging = false;
    }

    @Override public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        if (button == 0 && quantityDragging && choosingQuantity) {
            updateQuantity(x);
            return true;
        }
        if (button != 0 || closing >= 0 || pressedScroll == null) return super.mouseDragged(x, y, button, dx, dy);
        double localX = pressedScroll == filterScroll ? menuX(x) : x;
        double localY = pressedScroll == filterScroll ? menuY(y) : y;
        if (!dragging && Math.hypot(localX - pressX, localY - pressY) > 3) {
            dragging = true;
            lastY = pressY;
        }
        if (dragging) pressedScroll.drag((lastY - localY) / (pressedScroll == infoScroll ? infoScale : 1),
                Util.getMillis());
        lastY = localY;
        return true;
    }

    @Override public boolean mouseReleased(double x, double y, int button) {
        if (infoOpened >= 0 && button == 0) {
            boolean wasDragging = dragging;
            cancelPress();
            if (!wasDragging && infoClosing < 0 && infoTogglePressed && infoToggle != null && infoToggle.contains(x, y)) {
                infoExpanded = !infoExpanded;
                infoScroll.reset();
            }
            infoTogglePressed = false;
            return true;
        }
        if (button == 0 && quantityDragging) {
            quantityDragging = false;
            return true;
        }
        if (button != 0 || pressedScroll == null) return super.mouseReleased(x, y, button);
        if (pressedScroll == filterScroll) {
            x = menuX(x);
            y = menuY(y);
        }
        Hit click = !dragging && pressed != null && pressedViewport.contains(x, y) && pressed.contains(x, y) ? pressed : null;
        cancelPress();
        if (click != null) click.action.run();
        return true;
    }

    @Override public boolean mouseScrolled(double x, double y, double dx, double dy) {
        if (infoOpened >= 0) {
            if (infoViewport != null && infoViewport.contains(x, y) && infoClosing < 0)
                infoScroll.wheel(-dy * 28);
            return true;
        }
        if (coinInfoOpened >= 0) return true;
        if (menu != null) {
            if (menu == Menu.FILTER && menuBounds != null && menuBounds.contains(menuX(x), menuY(y))) filterScroll.wheel(-dy * 27);
            return true;
        }
        if (summaryViewport != null && summaryViewport.contains(x, y)) { summaryScroll.wheel(-dy * 28); return true; }
        if (x >= left && x < gridRight && y >= 28 && y < listBottom) { scroll.wheel(-dy * 30); return true; }
        return false;
    }

    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        if (infoOpened>=0) {
            if (infoClosing<0 && (key==GLFW.GLFW_KEY_ESCAPE || minecraft.options.keyInventory.matches(key,scan)))
                infoClosing=Util.getMillis();
            return true;
        }
        if (coinInfoOpened >= 0) {
            if (coinInfoClosing < 0 && (key == GLFW.GLFW_KEY_ESCAPE
                    || minecraft.options.keyInventory.matches(key, scan)))
                coinInfoClosing = Util.getMillis();
            return true;
        }
        if (menu != null && key == GLFW.GLFW_KEY_ESCAPE) {
            closeMenu();
            return true;
        }
        if (search.isFocused() && key != GLFW.GLFW_KEY_ESCAPE) return super.keyPressed(key, scan, modifiers);
        if (menu == null && !choosingQuantity && !mealsOpen && hoveredStack != null
                && minecraft.options.keyDrop.matches(key,scan)) {
            selected = hoveredStack;
            quantity = 1;
            beginDrop();
            return true;
        }
        if (minecraft.options.keyInventory.matches(key, scan) || key == GLFW.GLFW_KEY_ESCAPE) {
            onClose(); return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }
}
