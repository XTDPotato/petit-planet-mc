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
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;

final class BackpackScreen extends Screen {
    private static final float TEXT_SCALE = 0.85f;
    private static final int MENU_COLOR = 0xFF403D38;
    private static final int MENU_ROW = 0xFF49453D;
    private static final int MENU_GOLD = 0xFFF2D269;
    private static final int MENU_HOVER = 0xFFFFFACD;
    private static final int MENU_ROW_HEIGHT = 21;
    private static final String ALL = "all";
    private static final List<EquipmentSlot> OUTFIT_SLOTS = List.of(
            EquipmentSlot.HEAD, EquipmentSlot.CHEST, EquipmentSlot.LEGS, EquipmentSlot.FEET);

    private enum Category {
        FOOD("food", ALL, "gifts", "meteors", "idea_cards", "recipe_cards", "meals", "key_items"),
        MATERIALS("materials", "seeds", "plants", "fertilizer", "gathering", "misc"),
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
    }
    private enum Sort {
        DEFAULT("default"), RARITY("rarity"), PRICE("price");
        final String id;
        Sort(String id) { this.id = id; }
        Component title() { return Component.translatable("screen.xbgd.backpack.sort." + id); }
    }
    private enum Menu { FILTER, SORT }

    private record ItemGroup(Category category, String filter) {
        static ItemGroup of(ItemStack stack) {
            for (Category category : Category.values()) {
                for (int i = 0; i < category.filters.size(); i++) {
                    String filter = category.filters.get(i);
                    if (!ALL.equals(filter) && stack.is(category.tags.get(i))) return new ItemGroup(category, filter);
                }
            }
            return new ItemGroup(Category.MATERIALS, "misc");
        }
    }

    private record Entry(int slot, ItemStack stack, BigInteger count) {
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

    private final long opened = Util.getMillis();
    private long closing = -1;
    private final MealScroll scroll = new MealScroll();
    private final MealScroll filterScroll = new MealScroll();
    private final List<Hit> hits = new ArrayList<>();
    private final List<Hit> menuHits = new ArrayList<>();
    private final EnumMap<Category, String> filters = new EnumMap<>(Category.class);
    private Entry selected;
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
    private boolean searchOpen;
    private String pressedButton;
    private long buttonPressedAt;
    private Runnable pendingAction;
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
    private Hit pressed;
    private MealScroll pressedScroll;
    private Hit pressedViewport;
    private EditBox search;
    private String query = "";

    BackpackScreen() { super(Component.translatable("screen.xbgd.backpack")); }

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
        if (closing >= 0 && now - closing >= 220 && minecraft.screen == this) super.onClose();
    }

    int panelWidth() { return Math.min(Math.min(218, Math.max(126, width * 34 / 100)), 34 + 4 * stride()); }
    int stride() { return Math.max(1, (height - 53) / 9); }

    private List<Entry> entries() {
        var list = new ArrayList<Entry>();
        if (category == Category.FOOD && includes("meals")) {
            for (var meal : MealState.Meal.values()) {
                var count = MealNetwork.clientState.count(meal);
                if (count.signum() > 0) list.add(new Entry(meal.slotId(), new ItemStack(meal.item()), count));
            }
        }
        for (var entry : MealNetwork.clientBackpack.entries()) {
            if (ToolWheel.isTool(entry.stack())) continue;
            var group = ItemGroup.of(entry.stack());
            if (group.category() == category && includes(group.filter())) {
                list.add(new Entry(entry.slot(), entry.stack(), BigInteger.valueOf(entry.count())));
            }
        }
        String filter = query.strip().toLowerCase(Locale.ROOT);
        if (!filter.isEmpty()) list.removeIf(entry -> !entry.stack().getHoverName().getString().toLowerCase(Locale.ROOT).contains(filter));
        switch (sort) {
            case DEFAULT -> { if (descending) Collections.reverse(list); }
            case RARITY -> {
                var order = Comparator.comparingInt((Entry entry) -> quality(entry.stack()));
                list.sort(descending ? order.reversed() : order);
            }
            case PRICE -> {
                Comparator<Long> order = descending ? Comparator.reverseOrder() : Comparator.naturalOrder();
                list.sort(Comparator.comparing(Entry::salePrice, Comparator.nullsLast(order)));
            }
        }
        return list;
    }

    private boolean includes(String type) {
        return ALL.equals(filters.getOrDefault(category, ALL)) || type.equals(filters.get(category));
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
            MealArt.disc(gui, x + 9, cy, 3, blend(MealArt.CHECK, MealArt.TEXT, light));
            MealArt.disc(gui, x + 9, cy, 1, blend(MealArt.DARK, MealArt.LIGHT, light));
        }
        drawLabel(gui, Component.translatable(label), cx + (w >= 45 ? 4 : 0), y + (h - 7) / 2,
                w - (w >= 45 ? 23 : 5), blend(MealArt.LIGHT, MealArt.TEXT, light), false);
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
        if (selected == null || selected.slot() != entry.slot()) selectedAt = Util.getMillis();
        selected = entry;
        quantity = 1;
        choosingQuantity = false;
        var meal = MealState.Meal.fromSlot(entry.slot());
        if (mealsOpen && meal != null && !MealNetwork.clientState.carries(meal)) {
            MealNetwork.send(MealNetwork.Action.CARRY, meal.ordinal());
        }
    }

    @Override public void render(GuiGraphics gui, int mx, int my, float partial) {
        hits.clear();
        menuHits.clear();
        long now = Util.getMillis();
        frameStep = (float)(1 - Math.exp(-Math.clamp(now - frameAt, 0, 50) / 52.0));
        frameAt = now;
        mouseX = mx;
        mouseY = my;
        float alpha = closing < 0 ? MealArt.smooth((now - opened) / 285f) : 1 - MealArt.smooth((now - closing) / 220f);
        float motion = closing < 0 ? MealArt.springIn((now - opened) / 285f) : alpha;
        if (alpha <= 0) return;
        int panel = panelWidth();
        left = width - panel + Math.round((1 - motion) * (panel + 12));
        gridRight = left + panel - 27;
        listBottom = height - 25;
        detailLeft = left;
        var entries = entries();
        if (selected != null) {
            selected = entries.stream().filter(e -> e.slot() == selected.slot()
                    && ItemStack.isSameItemSameComponents(e.stack(), selected.stack())).findFirst().orElse(null);
        }
        gui.setColor(1, 1, 1, alpha);
        if (selected != null) {
            gui.enableScissor(0, 0, Math.max(0, Math.min(left + 1, width)), height);
            details(gui, panel, now);
            gui.disableScissor();
        }
        for (int y = 0; y < height; y += 2) {
            double norm = 2.0 * y / height - 1;
            int edge = left - (int)(9 * (1 - norm * norm));
            if (edge < width) gui.fill(edge, y, width, Math.min(height, y + 2), MealArt.PANEL);
        }
        gui.fill(left + panel - 3, 0, left + panel, height, 0xFFD3CEB9);
        ClientBackpack.drawToggle(gui, 8, 6, true, ClientBackpack.itemMode());
        hits.add(new Hit(8, 6, 26, 20, () -> ClientBackpack.switchTo(false)));
        drawLabel(gui, title, 39, 12, Math.max(20, width - panel - 45), MealArt.LIGHT, true);
        MealArt.disc(gui, left + 6, 14, 2, MealArt.TEXT);
        drawLabel(gui, category.title(), left + 12, 10, panel - 40, MealArt.TEXT, true);
        button(gui, "×", left + panel - 25, 4, 19, 18, this::onClose);
        Component categoryTip = categoryRail(gui, panel);
        int stride = stride();
        int topY = 28;
        int viewport = Math.max(1, listBottom - topY);
        int columnsStep = (panel - 34) / 4;
        int rows = Math.max((entries.size() + 3) / 4, 9);
        double rowHeight = viewport / 9.0;
        scroll.advance(now, (rows - 9) * rowHeight);
        int radius = Math.max(3, Math.min(columnsStep, stride) / 2 - 2);
        gui.enableScissor(Math.max(0, Math.min(width, left)), topY, Math.min(width, gridRight), Math.max(topY, listBottom));
        for (int i = 0; i < rows * 4; i++) {
            int cx = left + 6 + columnsStep / 2 + (i % 4) * columnsStep;
            int cy = topY + (int)Math.floor((i / 4 + 0.5) * rowHeight - scroll.position());
            if (cy + radius < topY || cy - radius - 6 >= listBottom) continue;
            if (i < entries.size()) {
                var entry = entries.get(i);
                if (selected != null && entry.slot() == selected.slot()
                        && ItemStack.isSameItemSameComponents(entry.stack(), selected.stack())) {
                    selected = entry;
                        float pulse = (float) ((Math.sin((now - selectedAt) / 760.0 * Math.PI * 2) + 1) * 0.5);
                        int pulseRadius = radius + 2 + Math.round(1.5f * pulse);
                        MealArt.ring(gui, cx, cy, pulseRadius, 2, MealArt.LIGHT);
                }
                    MealArt.disc(gui, cx, cy, radius, qualityColor(entry.stack()));
                boolean showCount = entry.count().compareTo(BigInteger.ONE) > 0;
                    int iconSize = Math.max(10, radius * 2 - 4);
                    drawItem(gui, entry.stack(), cx, cy, iconSize);
                var meal = MealState.Meal.fromSlot(entry.slot());
                if (meal != null && MealNetwork.clientState.carries(meal)) {
                    gui.pose().pushPose();
                    gui.pose().translate(0, 0, 180);
                    MealArt.icon(gui, "check", cx + radius - 9, cy - radius + 1, 11);
                    gui.pose().popPose();
                }
                if (showCount) drawCount(gui, entry.count(), cx + radius - 1, cy + radius - 9, stride - 4);
                int top = Math.max(topY, cy - radius - 3);
                hits.add(new Hit(cx - radius - 2, top, radius * 2 + 4, Math.min(listBottom, cy + radius + 1) - top, () -> select(entry)));
            } else drawEmptySlot(gui, cx, cy, radius);
        }
        gui.disableScissor();
        footer(gui, panel, partial);
        shortcut(gui);
        renderMenu(gui, now);
        gui.flush();
        gui.setColor(1, 1, 1, 1);
        if (closing >= 0 || menu != null) return;
        if (mx >= 8 && mx < 34 && my >= 6 && my < 26) {
            gui.renderTooltip(font, ClientBackpack.tooltip(true), mx, my);
        } else if (categoryTip != null) {
            gui.renderTooltip(font, categoryTip, mx, my);
        } else if (filterButton.contains(mx, my)) {
            gui.renderTooltip(font, Component.translatable("screen.xbgd.backpack.filter",
                    filterTitle(filters.getOrDefault(category, ALL))), mx, my);
        }
    }

    static int quality(ItemStack stack) {
        var meal = MealState.Meal.of(stack);
        return meal == null ? stack.getRarity().ordinal() : meal.quality;
    }

    static int qualityColor(ItemStack stack) {
        return switch (quality(stack)) {
            case 1 -> 0xFF83A96E;
            case 2 -> 0xFF84B5BB;
            case 3 -> 0xFFB47BC5;
            case 4 -> 0xFFD6A953;
            default -> 0xFFC9C8BD;
        };
    }

    private void drawEmptySlot(GuiGraphics gui, int x, int y, int radius) {
        MealArt.disc(gui, x, y, radius, 0x55342D28);
        MealArt.ring(gui, x, y, radius - 2, 1, 0xFF9B9481);
        gui.fill(x - 1, y - 3, x + 1, y - 1, 0xFFD0C9B5);
        gui.fill(x - 3, y - 1, x - 1, y + 1, 0xFFD0C9B5);
        gui.fill(x + 1, y - 1, x + 3, y + 1, 0xFFD0C9B5);
        gui.fill(x - 1, y + 1, x + 1, y + 3, 0xFFD0C9B5);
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
        boolean filtered = filters.containsKey(category);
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
        var hit = new Hit(x - 12, y - 12, 29 + labelWidth, 24, () -> {
            if (meals) {
                long now = Util.getMillis();
                previousMealPanelAmount = mealPanelAmount(now);
                mealPanelChangedAt = now;
                mealsOpen = !mealsOpen;
            } else {
                outfitOpen = !outfitOpen;
                selected = null;
            }
        });
        float amount = hover("shortcut", hit.contains(mouseX, mouseY));
        MealArt.disc(gui, x, y, 11, blend(MealArt.DARK, MENU_ROW, amount));
        if (meals) {
            MealArt.icon(gui, mealsOpen ? "back" : "utensils", x - 7, y - (mealsOpen ? 7 : 8), 14);
            if (!mealsOpen) {
                for (int i = 0; i < MealState.SLOT_COUNT; i++) MealArt.disc(gui, x - 4 + i * 4, y + 6, 1,
                        MealNetwork.clientState.slot(i) != null ? MENU_GOLD : 0xFF9A8F7A);
            }
        } else {
            gui.pose().pushPose();
            gui.pose().translate(x, y, 0);
            BackpackIcons.draw(gui, "hanger", 14, MealArt.LIGHT);
            gui.pose().popPose();
        }
        drawLabel(gui, label, x + 16, y - 4, labelWidth, MealArt.LIGHT, true);
        hits.add(hit);
        if (meals) renderMealSlots(gui, y - 15);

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
        int panelX = 8;
        int panelWidth = Math.min(128, Math.max(70, left - panelX - 12));
        int panelHeight = 42;
        int top = bottom - Math.round(panelHeight * Math.min(1, amount));
        int y = bottom - 20;
        gui.enableScissor(panelX, top, panelX + panelWidth, bottom);
        MealArt.roundedPanel(gui, panelX, bottom - panelHeight, panelWidth, panelHeight, 9, 0xCF516E87);
        if (mealsOpen) hits.add(new Hit(panelX, top, panelWidth, bottom - top, () -> {}));
        for (int i = 0; i < MealState.SLOT_COUNT; i++) {
            int x = panelX + (i * 2 + 1) * panelWidth / (MealState.SLOT_COUNT * 2);
            var meal = meals.slot(i);
            MealArt.disc(gui, x, y, 10, meal == null ? MealArt.DARK : MealArt.FILLED);
            MealArt.icon(gui, meal == null ? "utensils" : meal.id, x - 7, y - 7, 14);
            if (meal != null) {
                int removeX = x + 7;
                int removeY = y - 10;
                MealArt.disc(gui, removeX, removeY, 5, MealArt.ORANGE);
                MealArt.icon(gui, "minus", removeX - 4, removeY - 4, 8);
                int slot = i;
                int hitTop = Math.max(top, removeY - 5);
                if (mealsOpen && hitTop < removeY + 6) {
                    hits.add(new Hit(removeX - 5, hitTop, 11, removeY + 6 - hitTop,
                            () -> MealNetwork.send(MealNetwork.Action.REMOVE, slot)));
                }
            }
        }
        gui.disableScissor();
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
        gui.pose().translate(menuAnchorX, menuAnchorY, 220);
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
                boolean active = option.equals(filters.getOrDefault(category, ALL));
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

    private void drawItem(GuiGraphics gui, ItemStack stack, int cx, int cy, int size) {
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
        gui.pose().translate(center, top, 120);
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
        boolean food = category == Category.FOOD;
        boolean dish = MealState.Meal.fromSlot(selected.slot()) != null;
        int h = choosingQuantity ? 198 : food ? 166 : 145;
        int y = Math.max(28, (height - h) / 2);
        detailLeft = x;
        detailTop = y;
        detailBottom = y + h;
        MealArt.roundedPanel(gui, x, y, w + 17, h, 18, MealArt.PANEL);
        drawItem(gui, selected.stack(), x + w / 2, y + 23, 41);
        int center = x + w / 2;
        drawLabel(gui, selected.stack().getHoverName(), center, y + 47, w - 12, MealArt.TEXT, false);
        gui.fill(center - w / 4, y + 58, center + w / 4, y + 60, 0xFFC9C8BD);
        var custom = selected.stack().get(net.minecraft.core.component.DataComponents.CUSTOM_DATA);
        if (custom != null && custom.copyTag().contains("size")) {
            drawLabel(gui, Component.literal(String.format(Locale.ROOT, "%.2f cm", custom.copyTag().getInt("size") / 100.0)),
                    center, y + 67, w - 12, 0xFF817563, false);
        }
        drawLabel(gui, Component.translatable("screen.xbgd.quantity", selected.count().toString()),
                center, y + 80, w - 12, 0xFF817563, false);
        int max = selected.count().min(BigInteger.valueOf(4096)).intValue();
        int buttonX = x + w / 7;
        int buttonW = w - 2 * (w / 7);
        boolean crop = selected.slot() < -1 && Showcase.isCrop(selected.stack());
        if (choosingQuantity) {
            quantity = Math.clamp(quantity, 1, Math.max(1, max));
            drawQuantitySlider(gui, x, y, w, max, now, mouseX, mouseY);
            button(gui, "screen.xbgd.drop", buttonX, y + 151, buttonW, 17, this::drop);
            button(gui, "screen.xbgd.cancel", buttonX, y + 171, buttonW, 17, () -> choosingQuantity = false);
        } else {
            if (food && dish) {
                button(gui, "screen.xbgd.eat", buttonX, y + 98, buttonW, 18,
                        () -> MealNetwork.send(MealNetwork.Action.EAT_ITEM, selected.slot()));
                button(gui, "screen.xbgd.decorate", buttonX, y + 119, buttonW, 18, this::beginDrop);
                button(gui, "screen.xbgd.hold", buttonX, y + 140, buttonW, 18, this::showcase);
            } else if (crop || Showcase.isFood(selected.stack())) {
                button(gui, "screen.xbgd.drop", buttonX, y + 99, buttonW, 18, this::beginDrop);
                button(gui, "screen.xbgd.hold", buttonX, y + 120, buttonW, 18, this::showcase);
            } else {
                button(gui, "screen.xbgd.drop", buttonX, y + 99, buttonW, 18, this::beginDrop);
                if (selected.stack().is(Xbgd.SPECIMEN.get())) {
                    button(gui, "screen.xbgd.showcase", buttonX, y + 120, buttonW, 18, this::showcase);
                }
            }
        }
    }

    private void drawQuantitySlider(GuiGraphics gui, int x, int y, int w,
                                    int max, long now, int mx, int my) {
        quantitySliderMinX = x + 20;
        quantitySliderMaxX = x + w - 20;
        quantitySliderY = y + 128;
        quantitySliderSag = 10;
        int span = quantitySliderMaxX - quantitySliderMinX;
        quantitySliderBounds = new Hit(quantitySliderMinX - 8, quantitySliderY - 8,
                span + 17, quantitySliderSag + 17, null);
        quantityMinusBounds = new Hit(quantitySliderMinX - 12, quantitySliderY - 12, 24, 24, null);
        quantityPlusBounds = new Hit(quantitySliderMaxX - 12, quantitySliderY - 12, 24, 24, null);

        float progress = max <= 1 ? 0 : (quantity - 1f) / (max - 1f);
        int knobX = quantitySliderMinX + Math.round(span * progress);
        int knobY = sliderY(progress);
        for (int step = 0; step <= 40; step++) {
            float t = step / 40f;
            int px = quantitySliderMinX + Math.round(span * t);
            int py = sliderY(t);
            MealArt.disc(gui, px, py, 6, 0xFF494641);
            if (t <= progress) MealArt.disc(gui, px, py, 4, MENU_GOLD);
        }

        boolean atMinimum = quantity <= 1;
        boolean atMaximum = quantity >= max;
        drawQuantityStep(gui, quantitySliderMinX, quantitySliderY, false, atMinimum,
                quantityMinusBounds.contains(mx, my));
        drawQuantityStep(gui, quantitySliderMaxX, quantitySliderY, true, atMaximum,
                quantityPlusBounds.contains(mx, my));

        boolean overKnob = Math.hypot(mx - knobX, my - knobY) <= 13;
        float hover = hover("quantity_knob", overKnob);
        float scale = 1 + 0.08f * hover;
        gui.pose().pushPose();
        gui.pose().translate(knobX, knobY, 0);
        gui.pose().scale(scale, scale, 1);
        gui.pose().translate(-knobX, -knobY, 0);
        MealArt.disc(gui, knobX, knobY, 11, MENU_GOLD);
        MealArt.disc(gui, knobX, knobY, 8, blend(0xFFD1A32B, 0xFFFFF1A8, hover));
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
        MealArt.disc(gui, x, y, 12, ToolWheel.color(0xFF37332F, opacity));
        int ink = ToolWheel.color(MealArt.LIGHT, opacity);
        gui.fill(x - 5, y - 1, x + 6, y + 2, ink);
        if (plus) gui.fill(x - 1, y - 5, x + 2, y + 6, ink);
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
        int max = selected.count().min(BigInteger.valueOf(4096)).intValue();
        if (max <= 1) {
            quantity = 1;
            return;
        }
        float progress = (float) Math.clamp((mouseX - quantitySliderMinX)
                / (quantitySliderMaxX - quantitySliderMinX), 0, 1);
        quantity = Math.clamp(1 + Math.round(progress * (max - 1)), 1, max);
    }

    private void beginDrop() {
        if (selected == null) return;
        int max = selected.count().min(BigInteger.valueOf(4096)).intValue();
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
        MealNetwork.drop(selected.slot(), quantity);
        selected = null;
        minecraft.setScreen(null);
    }

    private static Hit at(List<Hit> targets, double x, double y) {
        for (int i = targets.size() - 1; i >= 0; i--) if (targets.get(i).contains(x, y)) return targets.get(i);
        return null;
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (closing >= 0 || pendingAction != null || button != 0) return true;
        if (choosingQuantity && quantityMinusBounds != null && quantityMinusBounds.contains(x, y)) {
            if (quantity > 1) quantity--;
            return true;
        }
        if (choosingQuantity && quantityPlusBounds != null && quantityPlusBounds.contains(x, y)) {
            if (selected != null) {
                int max = selected.count().min(BigInteger.valueOf(4096)).intValue();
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
                beginPress(filterScroll, filterViewport, hit, my);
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
        if (viewport.contains(x, y)) {
            beginPress(scroll, viewport, hit, y);
        } else if (hit != null) hit.action.run();
        else if (x < left - 9 && (selected == null || x < detailLeft || y < detailTop || y > detailBottom)) onClose();
        return true;
    }

    private void beginPress(MealScroll target, Hit viewport, Hit hit, double y) {
        pressedScroll = target;
        pressedViewport = viewport;
        pressed = hit;
        lastY = pressY = y;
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
        double localY = pressedScroll == filterScroll ? menuY(y) : y;
        if (!dragging && Math.abs(localY - pressY) > 3) {
            dragging = true;
            lastY = pressY;
        }
        if (dragging) pressedScroll.drag(lastY - localY, Util.getMillis());
        lastY = localY;
        return true;
    }

    @Override public boolean mouseReleased(double x, double y, int button) {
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
        if (menu != null) {
            if (menu == Menu.FILTER && menuBounds != null && menuBounds.contains(menuX(x), menuY(y))) filterScroll.wheel(-dy * 27);
            return true;
        }
        if (x >= left && x < gridRight && y >= 28 && y < listBottom) { scroll.wheel(-dy * 30); return true; }
        return false;
    }

    @Override public boolean keyPressed(int key, int scan, int modifiers) {
        if (menu != null && key == GLFW.GLFW_KEY_ESCAPE) {
            closeMenu();
            return true;
        }
        if (search.isFocused() && key != GLFW.GLFW_KEY_ESCAPE) return super.keyPressed(key, scan, modifiers);
        if (minecraft.options.keyInventory.matches(key, scan) || key == GLFW.GLFW_KEY_ESCAPE) {
            onClose(); return true;
        }
        return super.keyPressed(key, scan, modifiers);
    }
}
