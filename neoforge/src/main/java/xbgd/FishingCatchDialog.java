package xbgd;

import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.minecraft.util.FormattedCharSequence;
import net.minecraft.world.item.ItemStack;

final class FishingCatchDialog {
    private final Component[] text;
    private final FishingCatch.Pages pages;
    private final long opened;

    FishingCatchDialog(ItemStack stack, long now) {
        this(stack, now, "fishing");
    }

    FishingCatchDialog(ItemStack stack, long now, String source) {
        var name = stack.getHoverName().copy().withColor(BackpackScreen.quality(stack).text);
        var description = ItemInfo.of(stack).description();
        text = new Component[] {Component.translatable(CatchQuality.override(stack, 0) == CatchQuality.RADIANT
                ? "inspection.xbgd.radiant_catch" : source + ".xbgd.caught", name),
                description.isBlank() ? Component.translatable(source + ".xbgd.caught_fallback")
                        : Component.literal(description)};
        opened = now;
        pages = new FishingCatch.Pages(now + 190, length(text[0]), length(text[1]));
    }

    private static int length(Component component) {
        String text = component.getString();
        return text.codePointCount(0, text.length());
    }

    boolean advance(long now) { return pages.advance(now); }
    boolean ready(long now) { return pages.ready(now); }
    int page() { return pages.page(); }

    void render(GuiGraphics gui, Font font, long now) {
        int width = gui.guiWidth(), height = gui.guiHeight();
        int w = Math.min(width - 16, Math.max(128, Math.round(width * .49f)));
        int h = Math.min(height / 3, Math.max(43, Math.round(height * .205f)));
        int x = (width - w) / 2, y = height - h - Math.max(11, height / 40);
        float openness = MealArt.smooth((now - opened) / 190f);
        var pose = gui.pose();
        pose.pushPose();
        pose.translate(width / 2f, y + h, 0);
        pose.scale(.91f + .09f * openness, .83f + .17f * openness, 1);
        pose.translate(-width / 2f, -y - h, 0);
        gui.drawManaged(() -> {
            MealArt.roundedPanel(gui, x, y, w, h, Math.min(h / 2, Math.max(12, h / 3)),
                    ToolWheel.color(0xFFF1E9CC, openness));
            float scale = 1;
            var lines = font.split(text[pages.page()], w - 34);
            if (lines.size() * 12 > h - 16) {
                scale = Math.max(.56f, (h - 16f) / (lines.size() * 12));
                lines = font.split(text[pages.page()], (int)((w - 34) / scale));
            }
            int[] remaining = {pages.visible(now)};
            pose.pushPose();
            pose.translate(width / 2f, y + h / 2f, 0);
            pose.scale(scale, scale, 1);
            int lineY = -(lines.size() * 12 - 3) / 2;
            for (var line : lines) {
                FormattedCharSequence prefix = sink -> line.accept((index, style, glyph) ->
                        remaining[0]-- > 0 && sink.accept(index, style, glyph));
                gui.drawString(font, prefix, -font.width(line) / 2, lineY, 0xFF6D5D40, false);
                lineY += 12;
            }
            pose.popPose();
            if (ready(now)) {
                int center = width / 2, top = y + h - 3;
                for (int i = 0; i < 6; i++) {
                    gui.fill(center - 7 + i, top + i, center + 8 - i, top + i + 1, 0xFFABA07F);
                    if (i < 4) gui.fill(center - 5 + i, top + i, center + 6 - i, top + i + 1, 0xFFF9F0D6);
                }
            }
        });
        pose.popPose();
    }
}
