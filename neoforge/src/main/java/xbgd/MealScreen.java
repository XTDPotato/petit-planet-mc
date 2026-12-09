package xbgd;

import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

final class MealScreen extends Screen {
    private static final int COLUMNS = 4;
    private static final int LIST_TOP = 30;
    private static final int FOOTER = 28;
    private static final float OPEN_MS = 285;
    private static final float CLOSE_MS = 220;
    private final long openedAt = Util.getMillis();
    private long closedAt = -1;
    private float closingFrom;
    private float closingOpacity;
    private boolean expanded = true;
    private boolean carriedOnly;
    private Sort sort = Sort.DEFAULT;
    private boolean sortOpen;
    private MealState.Meal selected;
    private long changedAt;
    private float previousExpansion = 1;
    private EditBox search;
    private boolean searchVisible;
    private String query = "";
    private final MealScroll scroll = new MealScroll();
    private final List<Hit> targets = new ArrayList<>();
    private int panelLeft;
    private int carryRight;
    private int carryTop;
    private int detailLeft;
    private int detailTop;
    private int detailBottom;
    private boolean listPressed;
    private boolean listDragged;
    private double pressX;
    private double pressY;
    private double lastY;
    private Hit pressedCell;

    private enum Sort {
        DEFAULT("default"), STRENGTH("strength"), QUANTITY("quantity"), NAME("name");
        final String id;
        Sort(String id) { this.id = id; }
    }

    private record Hit(int x, double y, int width, double height, List<Component> tooltip,
                       Runnable action, MealState.Meal meal) {
        boolean contains(double mouseX, double mouseY) {
            return mouseX >= x && mouseX < x + width && mouseY >= y && mouseY < y + height;
        }
    }

    record StorageGrid(int stride, int viewport, int rows) {
        static StorageGrid fit(int panelWidth, int screenHeight, int itemCount) {
            int stride = (panelWidth - 12) / COLUMNS;
            int viewport = Math.max(0, screenHeight - FOOTER - LIST_TOP);
            int itemRows = (itemCount + COLUMNS - 1) / COLUMNS;
            return new StorageGrid(stride, viewport, Math.max(itemRows, viewport / stride));
        }

        int contentHeight() { return rows * stride; }
        int scrollLimit() { return Math.max(0, contentHeight() - viewport); }
        int radius() { return Math.min(16, stride / 2 - 2); }
        int centerY(int row) { return LIST_TOP + row * stride + stride / 2; }
    }

    MealScreen() { super(Component.translatable("screen.xbgd.meals")); }

    @Override public boolean isPauseScreen() { return false; }

    @Override protected void init() {
        search = new EditBox(font, 0, height - 23, panelWidth() - 46, 18, Component.translatable("screen.xbgd.search"));
        search.setHint(Component.translatable("screen.xbgd.search"));
        search.setMaxLength(64);
        search.setValue(query);
        search.setVisible(searchVisible);
        search.setResponder(value -> {
            query = value;
            selected = null;
            scroll.reset();
        });
        addWidget(search);
    }

    private int panelWidth() {
        return Math.min(188, Math.max(105, width * 34 / 100));
    }

    private float reveal(long now) {
        if (closedAt < 0) return revealOpening(now);
        float progress = Math.clamp((now - closedAt) / CLOSE_MS, 0, 1);
        float t = Math.max(0, (progress - 0.12f) / 0.88f);
        return closingFrom * (1 - t * t * (3 - 2 * t) + 0.04f * (float) Math.sin(Math.PI * progress));
    }

    float opacity(long now) {
        if (closedAt >= 0) return closingOpacity * (1 - MealArt.smooth((now - closedAt) / CLOSE_MS));
        return MealArt.smooth((now - openedAt) / OPEN_MS);
    }

    @Override public void onClose() {
        if (closedAt >= 0) return;
        long now = Util.getMillis();
        closingOpacity = opacity(now);
        closingFrom = revealOpening(now);
        closedAt = now;
        listPressed = listDragged = false;
        pressedCell = null;
        scroll.end(closedAt);
        setFocused(null);
    }

    private float revealOpening(long now) {
        return MealArt.springIn((now - openedAt) / OPEN_MS);
    }

    @Override public void tick() {
        if (closedAt >= 0 && Util.getMillis() - closedAt >= CLOSE_MS) {
            ClientMeals.restoreHud();
            super.onClose();
        }
    }

    @Override public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (closedAt >= 0) return true;
        if (key == GLFW.GLFW_KEY_ESCAPE) {
            onClose();
            return true;
        }
        return super.keyPressed(key, scanCode, modifiers);
    }

    @Override public void render(GuiGraphics gui, int mouseX, int mouseY, float tick) {
        targets.clear();
        long now = Util.getMillis();
        float entrance = reveal(now);
        MealState meals = MealNetwork.clientState;
        int panelWidth = panelWidth();
        int shift = Math.round((1 - entrance) * (panelWidth + 15));
        panelLeft = width - panelWidth + shift;
        detailLeft = panelLeft;
        float alpha = opacity(now);
        if (entrance <= 0 || alpha <= 0) return;
        gui.flush();
        gui.setColor(1, 1, 1, alpha);
        try {
            renderBackdrop(gui, panelLeft);
            gui.drawString(font, Component.translatable("screen.xbgd.storage"), panelLeft + 9, 11, MealArt.TEXT, false);
            button(gui, "close", width - 24 + shift, 5, 19, MealArt.DARK, "screen.xbgd.close", this::onClose);
            renderStorage(gui, meals, panelLeft, panelWidth, now);
            renderFooter(gui, mouseX, mouseY, tick);
            renderDetails(gui, meals);
            renderCarry(gui, meals, width - panelWidth, Math.round((1 - entrance) * 82));
        } finally {
            gui.flush();
            gui.setColor(1, 1, 1, 1);
        }
        if (closedAt >= 0 || listDragged || alpha < 1) return;
        for (Hit target : targets) {
            if (target.contains(mouseX, mouseY)) {
                gui.renderComponentTooltip(font, target.tooltip, mouseX, mouseY);
                break;
            }
        }
    }

    private void renderBackdrop(GuiGraphics gui, int left) {
        for (int y = 0; y < height; y += 2) {
            int edge = curvedEdge(left, y);
            if (edge < width) gui.fill(edge, y, width, Math.min(y + 2, height), MealArt.PANEL);
        }
    }

    private int curvedEdge(int left, double y) {
        double normalized = 2 * y / Math.max(1, height) - 1;
        return left - (int) Math.round(9 * Math.max(0, 1 - normalized * normalized));
    }

    private List<MealState.Meal> visibleMeals(MealState meals) {
        var available = new ArrayList<MealState.Meal>();
        String filter = query.strip().toLowerCase(Locale.ROOT);
        for (var meal : MealState.Meal.values()) {
            if (meals.count(meal).signum() <= 0 || (carriedOnly && !meals.carries(meal))) continue;
            if (filter.isEmpty() || meal.id.contains(filter) || mealName(meal).getString().toLowerCase(Locale.ROOT).contains(filter)) {
                available.add(meal);
            }
        }
        switch (sort) {
            case STRENGTH -> available.sort(Comparator.comparingInt((MealState.Meal meal) -> meal.strength).reversed());
            case QUANTITY -> available.sort(Comparator.comparing(meals::count).reversed());
            case NAME -> {
                var collator = java.text.Collator.getInstance(Locale.forLanguageTag(
                        minecraft.getLanguageManager().getSelected().replace('_', '-')));
                available.sort(Comparator.comparing(meal -> mealName(meal).getString(), collator));
            }
            case DEFAULT -> { }
        }
        return available;
    }

    private static Component mealName(MealState.Meal meal) {
        return Component.translatable("item.xbgd." + meal.id);
    }

    private void renderStorage(GuiGraphics gui, MealState meals, int left, int panelWidth, long now) {
        int listBottom = height - FOOTER;
        if (left >= width || listBottom <= LIST_TOP) return;
        List<MealState.Meal> available = visibleMeals(meals);
        StorageGrid grid = StorageGrid.fit(panelWidth, height, available.size());
        int stride = grid.stride();
        int radius = grid.radius();
        int limit = grid.scrollLimit();
        scroll.advance(now, limit);
        double position = scroll.position();
        int first = Math.max(0, (int) Math.floor(position / stride));
        int end = Math.min(grid.rows(), (int) Math.ceil((position + grid.viewport()) / stride));
        gui.enableScissor(Math.max(0, left), LIST_TOP, width, listBottom);
        gui.pose().pushPose();
        gui.pose().translate(0, -position, 0);
        for (int index = first * COLUMNS; index < end * COLUMNS; index++) {
            int cx = left + 6 + stride / 2 + (index % COLUMNS) * stride;
            int cy = grid.centerY(index / COLUMNS);
            if (index >= available.size()) {
                MealArt.disc(gui, cx, cy, radius, MealArt.EMPTY);
                MealArt.icon(gui, "empty", cx - 5, cy - 5, 10);
                continue;
            }
            var meal = available.get(index);
            if (selected == meal) MealArt.disc(gui, cx, cy, radius + 2, MealArt.CHECK);
            renderMeal(gui, meals, meal, cx, cy, radius);
            if (meals.carries(meal)) MealArt.icon(gui, "check", cx + radius - 12, cy - radius - 2, 13);
            double top = Math.max(LIST_TOP, cy - position - radius);
            double bottom = Math.min(listBottom, cy - position + radius + 1);
            if (top >= bottom) continue;
            targets.add(new Hit(cx - radius, top, radius * 2 + 1, bottom - top,
                    List.of(mealName(meal),
                            Component.translatable("screen.xbgd.restore", meal.strength),
                            Component.translatable("screen.xbgd.quantity", meals.count(meal).toString()),
                            Component.translatable(meals.carries(meal) ? "screen.xbgd.carried" : "screen.xbgd.carry")),
                    () -> {
                        selected = meal;
                        carry(meal);
                    }, meal));
        }
        gui.pose().popPose();
        gui.disableScissor();
        if (available.isEmpty() && (carriedOnly || !query.isBlank())) {
            var label = Component.translatable("screen.xbgd.no_results");
            gui.drawString(font, label, left + (panelWidth - font.width(label)) / 2, LIST_TOP + 8, MealArt.TEXT, false);
        }
        if (limit > 0) {
            int viewport = grid.viewport();
            int barHeight = Math.clamp((int) (viewport * (double) viewport / grid.contentHeight()), Math.min(10, viewport), viewport);
            int barY = LIST_TOP + (int) ((viewport - barHeight) * Math.clamp(position / limit, 0, 1));
            gui.fill(left + panelWidth - 4, barY, left + panelWidth - 2, barY + barHeight, 0xA07D7564);
        }
    }

    private boolean inStorageList(double x, double y) {
        return x >= Math.max(0, panelLeft) && x < width && y >= LIST_TOP && y < height - FOOTER;
    }

    private void carry(MealState.Meal meal) {
        if (!MealNetwork.clientState.carries(meal)) MealNetwork.send(MealNetwork.Action.CARRY, meal.ordinal());
        setExpanded(true);
    }

    private void renderFooter(GuiGraphics gui, int mouseX, int mouseY, float tick) {
        int y = height - 24;
        int right = panelLeft + panelWidth();
        gui.fill(panelLeft + 6, y - 2, right - 5, y - 1, 0x54837C69);
        button(gui, "check", panelLeft + 6, y + 1, 17, carriedOnly ? MealArt.FILLED : MealArt.DARK,
                "screen.xbgd.filter_carried", () -> {
                    carriedOnly = !carriedOnly;
                    sortOpen = false;
                    selected = null;
                    scroll.reset();
                });
        button(gui, "search", right - 22, y + 1, 17, searchVisible ? MealArt.FILLED : MealArt.DARK,
                "screen.xbgd.search", () -> {
                    sortOpen = false;
                    searchVisible = !searchVisible;
                    search.setVisible(searchVisible);
                    if (searchVisible) setFocused(search);
                    else {
                        search.setValue("");
                        setFocused(null);
                    }
                });
        if (searchVisible) {
            search.setX(panelLeft + 23);
            search.render(gui, mouseX, mouseY, tick);
        } else {
            var label = Component.translatable("screen.xbgd.sort." + sort.id);
            int buttonLeft = panelLeft + 27;
            int buttonWidth = right - buttonLeft - 25;
            var text = font.plainSubstrByWidth(label.getString(), buttonWidth - 8);
            MealArt.roundedPanel(gui, buttonLeft, y + 1, buttonWidth, 17, 5, MealArt.EMPTY);
            gui.drawString(font, text, buttonLeft + (buttonWidth - font.width(text)) / 2, y + 5, MealArt.TEXT, false);
            targets.add(new Hit(buttonLeft, y + 1, buttonWidth, 17,
                    List.of(Component.translatable("screen.xbgd.sort"), label), () -> sortOpen = !sortOpen, null));
            if (sortOpen) renderSortMenu(gui, buttonLeft, y - 5, buttonWidth);
        }
    }

    private void renderSortMenu(GuiGraphics gui, int buttonLeft, int bottom, int buttonWidth) {
        Sort[] modes = Sort.values();
        int menuWidth = Math.max(95, buttonWidth);
        int x = Math.min(buttonLeft, panelLeft + panelWidth() - menuWidth - 5);
        int top = bottom - modes.length * 16 - 8;
        MealArt.roundedPanel(gui, x, top, menuWidth, bottom - top, 6, MealArt.DARK);
        for (int index = 0; index < modes.length; index++) {
            Sort option = modes[index];
            int y = top + 4 + index * 16;
            boolean active = option == sort;
            if (active) MealArt.roundedPanel(gui, x + 3, y, menuWidth - 6, 15, 5, MealArt.CHECK);
            var text = Component.translatable("screen.xbgd.sort." + option.id);
            gui.drawString(font, text, x + 8, y + 3, active ? MealArt.TEXT : MealArt.LIGHT, false);
            targets.add(new Hit(x + 3, y, menuWidth - 6, 15, List.of(text), () -> {
                sort = option;
                sortOpen = false;
                scroll.reset();
            }, null));
        }
    }

    private void renderDetails(GuiGraphics gui, MealState meals) {
        if (selected == null || meals.count(selected).signum() <= 0) return;
        int cardWidth = Math.min(112, width - panelWidth() - 17);
        if (cardWidth < 54) return;
        int x = panelLeft - cardWidth - 4;
        int y = Math.max(31, Math.min(height / 2 - 55, height - 121));
        detailLeft = x;
        detailTop = y;
        detailBottom = y + 97;
        MealArt.roundedPanel(gui, x, y, cardWidth, 97, 13, MealArt.PANEL);
        int center = x + cardWidth / 2;
        MealArt.icon(gui, selected.id, center - 16, y + 4, 32);
        detailLine(gui, mealName(selected), center, y + 39, cardWidth - 12);
        detailLine(gui, Component.translatable("screen.xbgd.restore", selected.strength), center, y + 53, cardWidth - 12);
        detailLine(gui, Component.translatable("screen.xbgd.quantity", meals.count(selected).toString()), center, y + 64, cardWidth - 12);
        var meal = selected;
        boolean carried = meals.carries(meal);
        MealArt.roundedPanel(gui, x + 8, y + 77, cardWidth - 16, 15, 5, carried ? MealArt.FILLED : MealArt.EMPTY);
        detailLine(gui, Component.translatable(carried ? "screen.xbgd.carried" : "screen.xbgd.carry"),
                center, y + 80, cardWidth - 23);
        if (!carried) targets.add(new Hit(x + 8, y + 77, cardWidth - 16, 15,
                List.of(Component.translatable("screen.xbgd.carry")), () -> carry(meal), null));
    }

    private void detailLine(GuiGraphics gui, Component label, int center, int y, int maxWidth) {
        String text = font.plainSubstrByWidth(label.getString(), maxWidth);
        gui.drawString(font, text, center - font.width(text) / 2, y, MealArt.TEXT, false);
    }

    private void renderCarry(GuiGraphics gui, MealState meals, int availableWidth, int shift) {
        float amount = expansion();
        int bottom = height - 12 + shift;
        int panelWidth = Math.min(172, availableWidth - 14);
        int stride = Math.min(40, (panelWidth - 22) / 3);
        int radius = Math.min(16, stride / 2 - 2);
        int cx = 25;
        int cy = bottom - 14;
        carryTop = Math.min(cy - 13, bottom - Math.round(65 * Math.min(1, amount)));
        carryRight = expanded || amount > 0.01f ? 7 + panelWidth : 48 + font.width(title);
        if (amount > 0.01f) {
            int top = bottom - Math.round(65 * Math.min(1, amount));
            gui.enableScissor(7, top, 7 + panelWidth, bottom);
            MealArt.roundedPanel(gui, 7, bottom - 65, panelWidth, 65, 8, 0xCF516E87);
            gui.drawString(font, title, 19, bottom - 56, MealArt.LIGHT, true);
            int start = 40 + Math.max(0, (panelWidth - 22 - stride * 3) / 2);
            for (int index = 0; index < MealState.SLOT_COUNT; index++) {
                var meal = meals.slot(index);
                int x = start + stride * index;
                int y = bottom - 24;
                if (meal != null) {
                    renderMeal(gui, meals, meal, x, y, radius);
                    if (expanded) {
                        int slot = index;
                        button(gui, "minus", x + radius - 10, y - radius - 4, 13,
                                MealArt.ORANGE, "screen.xbgd.remove",
                                () -> MealNetwork.send(MealNetwork.Action.REMOVE, slot));
                    }
                } else {
                    MealArt.disc(gui, x, y, radius, MealArt.DARK);
                    MealArt.icon(gui, "utensils", x - 8, y - 8, 16);
                }
            }
            gui.disableScissor();
        }
        button(gui, expanded ? "back" : "utensils", cx - 13, cy - 13, 26, MealArt.DARK,
                expanded ? "screen.xbgd.collapse" : "screen.xbgd.expand", () -> setExpanded(!expanded));
        if (!expanded) {
            int occupied = 0;
            for (int index = 0; index < MealState.SLOT_COUNT; index++) if (meals.slot(index) != null) occupied++;
            for (int index = 0; index < MealState.SLOT_COUNT; index++) {
                MealArt.disc(gui, cx - 5 + index * 5, cy + 8, 2,
                        index < occupied ? MealArt.LIGHT : 0xFF665E53);
            }
            var label = font.plainSubstrByWidth(title.getString(), Math.max(0, availableWidth - cx - 19));
            gui.drawString(font, label, cx + 18, cy - 4, MealArt.LIGHT, true);
        }
    }

    private void renderMeal(GuiGraphics gui, MealState state, MealState.Meal meal, int x, int y, int radius) {
        MealArt.disc(gui, x, y, radius, BackpackScreen.qualityColor(new net.minecraft.world.item.ItemStack(meal.item())));
        MealArt.icon(gui, meal.id, x - radius + 2, y - radius + 2, radius * 2 - 4);
        MealArt.count(gui, font, state.count(meal), x + radius, y + radius - 8, radius * 2);
    }

    private void button(GuiGraphics gui, String icon, int x, int y, int size, int color, String tooltip, Runnable action) {
        MealArt.disc(gui, x + size / 2, y + size / 2, size / 2, color);
        int inset = size / 5;
        if (icon.equals("search")) MealArt.magnifier(gui, x + size / 2, y + size / 2);
        else MealArt.icon(gui, icon, x + inset, y + inset, size - 2 * inset);
        targets.add(new Hit(x, y, size, size, List.of(Component.translatable(tooltip)), action, null));
    }

    private void setExpanded(boolean value) {
        if (expanded == value) return;
        previousExpansion = expansion();
        changedAt = net.minecraft.Util.getMillis();
        expanded = value;
    }

    private float expansion() {
        float t = (net.minecraft.Util.getMillis() - changedAt) / (expanded ? 245f : 170f);
        float eased = expanded ? MealArt.springIn(t) : MealArt.smooth(t);
        return previousExpansion + ((expanded ? 1 : 0) - previousExpansion) * eased;
    }

    private Hit hitAt(double x, double y) {
        for (int index = targets.size() - 1; index >= 0; index--) {
            Hit hit = targets.get(index);
            if (hit.contains(x, y)) return hit;
        }
        return null;
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (closedAt >= 0) return true;
        if (targets.isEmpty()) return false;
        Hit hit = hitAt(x, y);
        if (button == 1 && hit != null && hit.meal != null) {
            selected = hit.meal;
            return true;
        }
        if (button != 0) return false;
        if (searchVisible && search.isMouseOver(x, y)) return super.mouseClicked(x, y, button);
        setFocused(null);
        if (sortOpen && hit != null && hit.meal == null) {
            hit.action.run();
            return true;
        }
        sortOpen = false;
        if (inStorageList(x, y)) {
            listPressed = true;
            listDragged = false;
            pressX = x;
            lastY = pressY = y;
            pressedCell = hit;
            scroll.begin(Util.getMillis());
        } else if (hit != null) {
            hit.action.run();
        } else if (x < curvedEdge(panelLeft, y)
                && !(x >= 7 && x <= carryRight && y >= carryTop && y < height - 5)
                && !(x >= detailLeft && x <= panelLeft && y >= detailTop && y < detailBottom)) {
            onClose();
        }
        return true;
    }

    @Override public boolean mouseDragged(double x, double y, int button, double dragX, double dragY) {
        if (closedAt >= 0) return true;
        if (button != 0 || !listPressed) return super.mouseDragged(x, y, button, dragX, dragY);
        if (!listDragged && Math.hypot(x - pressX, y - pressY) < 4) return true;
        listDragged = true;
        scroll.drag(lastY - y, Util.getMillis());
        lastY = y;
        return true;
    }

    @Override public boolean mouseReleased(double x, double y, int button) {
        if (closedAt >= 0) return true;
        if (button != 0 || !listPressed) return super.mouseReleased(x, y, button);
        scroll.end(Util.getMillis());
        Hit released = hitAt(x, y);
        if (!listDragged && pressedCell != null && released != null && pressedCell.meal == released.meal) {
            pressedCell.action.run();
        }
        listPressed = listDragged = false;
        pressedCell = null;
        return true;
    }

    @Override public boolean mouseScrolled(double x, double y, double dx, double dy) {
        if (closedAt >= 0) return true;
        if (!inStorageList(x, y) || dy == 0) return false;
        scroll.wheel(-dy * (panelWidth() - 12) / COLUMNS * 0.8);
        return true;
    }
}
