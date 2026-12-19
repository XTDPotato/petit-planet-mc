package xbgd;

import com.mojang.math.Axis;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.MutableComponent;

import java.util.Arrays;

final class PrecisionHud {
    private static final int CREAM = 0xFFFCF7D7, TILE = 0xE8D5D0B9, INK = 0xFF54432F;
    private static final int DARK = 0xED342D27, KEY = 0xFF51483A, GOLD = 0xFFF3C759;
    private static final String[] MODES = {"shovel", "seed", "feed"};
    private static final int CLOSE_RADIUS = 13;
    private static CropFocus focus;

    record CropFocus(float x, float y, Component name, long days, boolean ripe, int harvest, int totalHarvests) {}

    static void cropFocus(CropFocus target) { focus = target; }

    private record Layout(int width, int height, ClientPrecisionPlanting.Mode mode, int slots) {
        boolean water() { return mode == ClientPrecisionPlanting.Mode.WATER; }
        boolean seed() { return mode == ClientPrecisionPlanting.Mode.SEED; }
        int step() { return Math.clamp((width - 122) / slots, 20, water() ? 44 : 39); }
        int tile() { return step() - 3; }
        int row() { return width / 2 - (step() * slots - 3) / 2; }
        int rowY() { return height - tile() - 26; }
        int categoryY(int i) { return height / 2 + (i - 1) * Math.min(38, height / 7); }
        int closeX() { return width - 26; }
        int actionY() { return height - 20; }
        int wheelY() { return actionY() - 44; }
        boolean wide() { return width >= 415; }
    }

    private static Layout layout(int width, int height, float scale) {
        return new Layout((int) (width / scale), (int) (height / scale),
                ClientPrecisionPlanting.mode(), ClientPrecisionPlanting.slotCount());
    }

    static void render(GuiGraphics gui) {
        float scale = hudScale(gui.guiHeight());
        var layout = layout(gui.guiWidth(), gui.guiHeight(), scale);
        var items = ClientPrecisionPlanting.visibleMaterials();
        int selection = ClientPrecisionPlanting.selection(items);
        var selectedSeed = layout.seed() && selection >= 0 ? items[selection] : null;
        gui.pose().pushPose();
        gui.pose().scale(scale, scale, 1);
        gui.drawManaged(() -> {
            cropLabel(gui, layout);
            heading(gui, layout);
            categories(gui, layout);
            materials(gui, layout, items, selection);
            actions(gui, layout, selectedSeed);
            hint(gui, layout, selectedSeed);
        });
        gui.pose().popPose();
    }

    static Component cropName(SeasonCrop crop, int stage) {
        String key = switch(stage) {
            case SeasonCrop.WITHERED -> "crop_withered";
            case SeasonCrop.RIPE, SeasonCrop.REGROWING -> "crop_plant";
            default -> "crop_seedling";
        };
        return Component.translatable("hud.xbgd.precision." + key,
                PlantCatalog.variant(crop.family(), CropHarvest.NORMAL).getHoverName());
    }

    private static void cropLabel(GuiGraphics gui, Layout l) {
        var target = focus;
        if (target == null) return;
        var font = Minecraft.getInstance().font;
        var name = target.name();
        var days = target.ripe() ? tr("crop_ripe") : target.days() >= 0 ? tr("crop_days", target.days()) : null;
        var harvest = tr("crop_harvest", target.harvest(), target.totalHarvests());
        int width = Math.max(69, Math.max(font.width(name), font.width(harvest)) + 10);
        if (days != null) width = Math.max(width, font.width(days) + 10);
        int anchorX = Math.round(target.x() * l.width());
        int anchorY = Math.round(target.y() * l.height());
        if (l.rowY() < 150 || anchorY < 60 || anchorY >= l.rowY() - 20) return;
        int left = Math.clamp(anchorX + 16, 65, l.width() - width - 13);
        if (left < anchorX + 9) left = Math.max(65, anchorX - width - 16);
        int y = Math.clamp(anchorY - 34, 76, l.rowY() - 49);
        int join = anchorX < left ? left : left + width;
        if (days != null) text(gui, days, left + 5, y - 29, GOLD, true);
        text(gui, name, left + 5, y - 15, CREAM, true);
        if (target.totalHarvests() > 0) text(gui, harvest, left + 5, y + 6, CREAM, true);
        dottedLine(gui, anchorX, anchorY, join, y);
        dottedLine(gui, left, y, left + width, y);
        MealArt.disc(gui, anchorX, anchorY, 2, CREAM);
    }

    private static void dottedLine(GuiGraphics gui, int fromX, int fromY, int toX, int toY) {
        int dots = Math.max(1, (int) (Math.hypot(toX - fromX, toY - fromY) / 4));
        for (int i = 0; i <= dots; i++) {
            int x = fromX + (toX - fromX) * i / dots;
            int y = fromY + (toY - fromY) * i / dots;
            gui.fill(x, y, x + 1, y + 1, CREAM);
        }
    }

    private static float hudScale(int height) { return Math.max(1, height / 420f); }

    static int chatBottom(GuiGraphics gui) {
        float scale = hudScale(gui.guiHeight());
        var layout = layout(gui.guiWidth(), gui.guiHeight(), scale);
        return (int) ((layout.rowY() - (layout.seed() ? 32 : 20)) * scale);
    }

    private static void heading(GuiGraphics gui, Layout l) {
        var font = Minecraft.getInstance().font;
        var title = tr("title").withStyle(ChatFormatting.BOLD);
        var ability = tr("ability").withStyle(ChatFormatting.BOLD);
        var rating = tr("unrated");
        icon(gui, "sprout", 13, 12, 19, CREAM);
        text(gui, title, 38, 17, CREAM, true);
        MealArt.disc(gui, l.closeX(), 22, CLOSE_RADIUS, DARK);
        icon(gui, "close", l.closeX() - 8, 14, 16, CREAM);
        int escWidth = keyWidth("Esc");
        int escLeft = l.closeX() - CLOSE_RADIUS - 5 - escWidth;
        badge(gui, escLeft + escWidth / 2, 10, "Esc");

        int titleEnd = 38 + font.width(title);
        int cardW = Math.max(font.width(ability), font.width(rating)) + 43;
        int cardRight = escLeft - 10;
        int cardY = 8;
        if (cardRight - cardW < titleEnd + 16) {
            cardRight = l.width() - 13;
            cardY = 42;
        }
        int cardX = cardRight - cardW;
        MealArt.roundedPanel(gui, cardX, cardY, cardW, 29, 14, DARK);
        icon(gui, "book", cardX + 7, cardY + 2, 24, 0xFFFFFFFF);
        text(gui, ability, cardX + 34, cardY + 4, CREAM, false);
        text(gui, rating, cardX + 34, cardY + 16, GOLD, false);

        var board = MarketRenderer.board;
        if (board != null) {
            var amount = tr("sown", Arrays.stream(board.sown()).sum()).withStyle(ChatFormatting.BOLD);
            int width = font.width(amount);
            int x = cardX - width - 14;
            int y = cardY + 10;
            if ((cardY == 8 && x < titleEnd + 16) || x < 13) {
                x = l.width() - 13 - width;
                y = cardY + 34;
            }
            text(gui, amount, x, y, CREAM, true);
        }
    }

    private static void categories(GuiGraphics gui, Layout l) {
        int active = ClientPrecisionPlanting.mode().ordinal();
        for (int i = 0; i < MODES.length; i++) {
            boolean chosen = i == active;
            int y = l.categoryY(i);
            if (chosen) {
                MealArt.disc(gui, 11, y, 2, GOLD);
                MealArt.disc(gui, 20, y, 7, GOLD);
            }
            MealArt.disc(gui, 35, y, chosen ? 17 : 15, chosen ? GOLD : 0xD45A4533);
            icon(gui, MODES[i], 24, y - 11, 22, chosen ? INK : CREAM);
            badge(gui, 50, y - 5, Integer.toString(i + 1));
        }
    }

    private static void materials(GuiGraphics gui, Layout l, ClientPrecisionPlanting.Material[] items, int selection) {
        var mc = Minecraft.getInstance();
        int size = l.tile(), y = l.rowY();
        if (!l.water()) {
            int editorX = l.row() - 19;
            MealArt.disc(gui, editorX, y + size / 2, 12, DARK);
            icon(gui, "edit", editorX - 8, y + size / 2 - 8, 16, CREAM);
            badge(gui, editorX, y + size / 2 + 8, "E");
        }
        for (int i = 0; i < l.slots(); i++) {
            int x = l.row() + i * l.step();
            boolean selected = selection == i;
            int radius = l.water() ? size / 5 : 7;
            if (selected) MealArt.roundedPanel(gui, x - 2, y - 2, size + 4, size + 4, radius + 1, CREAM);
            MealArt.roundedPanel(gui, x, y, size, size, radius, TILE);
            var item = items[i];
            boolean toolSlot = !l.seed() && i == 0;
            if (toolSlot) {
                icon(gui, l.water() ? "feed" : "dig", x + size / 6, y + size / 6, size * 2 / 3, INK);
            } else if (item != null) {
                int iconSize = size * 3 / 4;
                gui.flush();
                BackpackScreen.drawItem(gui, item.stack(), x + size / 2, y + size / 2 - (l.seed() ? 2 : 0), iconSize);
                var count = Component.literal(Integer.toString(item.count())).withStyle(ChatFormatting.BOLD);
                text(gui, count, x + size - mc.font.width(count) - 2, y + size - 10, INK, false);
            } else {
                icon(gui, "empty", x + size / 3, y + size / 3, size / 3, 0x4D807052);
            }
            if (selected && (toolSlot || item != null)) {
                var label = toolSlot ? tr(l.water() ? "water_only" : "dig") : item.stack().getHoverName();
                int w = Math.min(l.width() - 16, mc.font.width(label) + 12);
                int left = Math.clamp(x + (size - w) / 2, 8, l.width() - 8 - w);
                MealArt.roundedPanel(gui, left, y - 16, w, 15, 7, CREAM);
                MealArt.disc(gui, x + size / 2, y - 2, 4, CREAM);
                var fitted = mc.font.plainSubstrByWidth(label.getString(), w - 10);
                text(gui, Component.literal(fitted), left + (w - mc.font.width(fitted)) / 2, y - 13, INK, false);
            }
        }
        var scroll = tr("scroll");
        int mid = l.width() / 2;
        int left = mid - (mc.font.width(scroll) + 15) / 2;
        icon(gui, "mouse_scroll", left, l.height() - 18, 13, 0xFFFFFFFF);
        text(gui, scroll, left + 16, l.height() - 15, CREAM, true);
    }

    private static void actions(GuiGraphics gui, Layout l, ClientPrecisionPlanting.Material seed) {
        int x = l.width() - 27, y = l.wheelY();
        ToolWheel.drawBadge(gui, x, y);
        gui.flush();
        if (seed != null) BackpackScreen.drawItem(gui, seed.stack(), x, y, 30);
        else if (l.seed()) icon(gui, "seed", x - 11, y - 11, 22, INK);
        else {
            var tool = l.water() ? ToolWheel.Tool.WATER : ToolWheel.Tool.SHOVEL;
            tool.drawHudIcon(gui, x - 15, y - 15, 30);
        }
        ToolWheel.drawTabKey(gui, Minecraft.getInstance(), x, y);
        if (l.wide()) ClientMeals.renderPrecisionStrength(gui, x - 65, y);
        else ClientMeals.renderPrecisionStrength(gui, x - 9, y - 30);
        if (!l.wide()) return;
        y = l.actionY();
        MealArt.disc(gui, x - 69, y - 3, 9, CREAM);
        icon(gui, "back", x - 76, y - 10, 14, INK);
        badge(gui, x - 69, y + 4, "T");
        if (l.seed()) {
            gui.pose().pushPose();
            gui.pose().translate(x - 34, y - 5, 0);
            gui.pose().mulPose(Axis.ZP.rotationDegrees(142));
            icon(gui, "seed", -10, -10, 20, CREAM);
            gui.pose().popPose();
            MealArt.disc(gui, x - 44, y, 2, CREAM);
            MealArt.disc(gui, x - 48, y + 4, 1, CREAM);
            MealArt.disc(gui, x - 42, y + 5, 1, CREAM);
            if (seed != null) {
                var count = Component.literal(Integer.toString(seed.count())).withStyle(ChatFormatting.BOLD);
                var font = Minecraft.getInstance().font;
                float scale = Math.min(1f, 18f / font.width(count));
                gui.pose().pushPose();
                gui.pose().translate(x - 23, y + 6, 0);
                gui.pose().scale(scale, scale, 1);
                text(gui, count, 0, 0, CREAM, true);
                gui.pose().popPose();
            }
        } else {
            icon(gui, l.water() ? "feed" : "dig", x - 44, y - 15, 21, CREAM);
        }
        icon(gui, "run", x - 10, y - 15, 20, CREAM);
        icon(gui, "mouse_left", x - 40, y + 3, 15, 0xFFFFFFFF);
        icon(gui, "mouse_right", x - 7, y + 3, 15, 0xFFFFFFFF);
    }

    private static void hint(GuiGraphics gui, Layout l, ClientPrecisionPlanting.Material seed) {
        badge(gui, 22, l.height() - 14, "Alt");
        text(gui, tr("pointer"), 37, l.height() - 13, CREAM, true);
        if (l.water()) return;
        var font = Minecraft.getInstance().font;
        if (seed != null) {
            int family = seed.cropFamily();
            if (family >= 0) {
                var growth = tr("seed_growth", SeasonCrop.growthDays(family), SeasonCrop.harvests(family))
                        .withStyle(ChatFormatting.BOLD);
                int width = font.width(growth);
                int center = l.width() / 2;
                int y = l.rowY() - 30;
                text(gui, growth, center - width / 2, y, CREAM, true);
                icon(gui, "empty", center - width / 2 - 9, y + 1, 6, CREAM);
                icon(gui, "empty", center + (width + 1) / 2 + 3, y + 1, 6, CREAM);
            }
        }
        long age = ClientPrecisionPlanting.modeToastAge();
        if (age >= 1850) return;
        float enter = MealArt.smooth(age / 160f);
        float opacity = enter * (1 - MealArt.smooth((age - 1550) / 300f));
        if (opacity < .03f) return;
        var label = (l.seed()
                ? seed == null ? tr("seed_empty_toast")
                : tr("seed_toast", seed.stack().getHoverName().copy().withColor(0xD7A534))
                : tr("dig_only_toast")).withStyle(ChatFormatting.BOLD);
        int textWidth = font.width(label);
        int width = Math.min(l.width() - 24, textWidth + 36);
        int y = Math.max(39, l.height() / 5) - Math.round((1 - enter) * 5);
        int left = (l.width() - width) / 2;
        MealArt.roundedPanel(gui, left, y, width, 24, 12, ToolWheel.color(0xDC302A25, opacity));
        float scale = Math.min(1f, (width - 18f) / textWidth);
        gui.pose().pushPose();
        gui.pose().translate(l.width() / 2f, y + (24 - font.lineHeight * scale) / 2, 0);
        gui.pose().scale(scale, scale, 1);
        text(gui, label, -textWidth / 2, 0, ToolWheel.color(CREAM, opacity), false);
        gui.pose().popPose();
    }

    static void click() {
        var mc = Minecraft.getInstance();
        var win = mc.getWindow();
        float scale = hudScale(win.getGuiScaledHeight());
        var l = layout(win.getGuiScaledWidth(), win.getGuiScaledHeight(), scale);
        double x = mc.mouseHandler.xpos() * l.width() / win.getScreenWidth();
        double y = mc.mouseHandler.ypos() * l.height() / win.getScreenHeight();
        if (Math.hypot(x - l.closeX(), y - 22) <= 17 || l.wide()
                && Math.hypot(x - (l.width() - 96), y - l.actionY()) <= 12) {
            ClientPrecisionPlanting.exit();
        } else if (!l.water() && Math.hypot(x - (l.row() - 19), y - (l.rowY() + l.tile() / 2)) <= 12) {
            ClientPrecisionPlanting.inventory();
        } else if (y >= l.rowY() && y < l.rowY() + l.tile() && x >= l.row()) {
            int slot = (int) (x - l.row()) / l.step();
            if (slot < l.slots() && x < l.row() + slot * l.step() + l.tile())
                ClientPrecisionPlanting.select(l.seed() ? slot + 1 : slot);
        } else if (x >= 13 && x <= 58) {
            for (var mode : ClientPrecisionPlanting.Mode.values())
                if (Math.abs(y - l.categoryY(mode.ordinal())) < 15) ClientPrecisionPlanting.selectMode(mode);
        }
    }

    private static void icon(GuiGraphics gui, String name, int x, int y, int size, int color) {
        gui.setColor((color >> 16 & 255) / 255f, (color >> 8 & 255) / 255f, (color & 255) / 255f, (color >>> 24) / 255f);
        MealArt.icon(gui, "precision/" + name, x, y, size);
        gui.setColor(1, 1, 1, 1);
    }

    private static void badge(GuiGraphics gui, int cx, int y, String label) {
        var font = Minecraft.getInstance().font;
        var key = Component.literal(label).withStyle(ChatFormatting.BOLD);
        int w = keyWidth(label);
        MealArt.roundedPanel(gui, cx - w / 2, y, w, 11, 4, KEY);
        gui.drawCenteredString(font, key, cx, y + 2, CREAM);
    }

    private static int keyWidth(String label) {
        return Minecraft.getInstance().font.width(Component.literal(label).withStyle(ChatFormatting.BOLD)) + 7;
    }

    private static MutableComponent tr(String key, Object... args) {
        return Component.translatable("hud.xbgd.precision." + key, args);
    }

    private static void text(GuiGraphics gui, Component text, int x, int y, int color, boolean outline) {
        var font = Minecraft.getInstance().font;
        if (outline) for (int dx = -1; dx <= 1; dx++) for (int dy = -1; dy <= 1; dy++)
            if (dx != 0 || dy != 0) gui.drawString(font, text, x + dx, y + dy, 0xA5544838, false);
        gui.drawString(font, text, x, y, color, false);
    }
}
