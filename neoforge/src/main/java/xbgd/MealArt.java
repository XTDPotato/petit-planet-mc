package xbgd;

import com.mojang.blaze3d.systems.RenderSystem;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;

import java.math.BigInteger;

final class MealArt {
    static final int LIGHT = 0xFFFCF7D7;
    static final int TEXT = 0xFF5D4534;
    static final int DARK = 0xFF342D28;
    static final int FILLED = 0xFF84B5BB;
    static final int PANEL = 0xFFE5E1CB;
    static final int ORANGE = 0xFFFA8247;
    static final int EMPTY = 0xFFD7D3BD;
    static final int TRACK = 0xFF404857;
    static final int CHECK = 0xFFF6D373;
    private static final int ARC_SWEEP = 108;
    private static final int[][] ARC_PIXELS = makeArc();

    static void disc(GuiGraphics gui, int x, int y, int radius, int color) {
        for (int line = -radius + 1; line < radius; line++) {
            int half = (int) Math.sqrt(radius * radius - line * line);
            gui.fill(x - half, y + line, x + half + 1, y + line + 1, color);
        }
    }

    static void ring(GuiGraphics gui, int x, int y, int radius, int thickness, int color) {
        int inner = Math.max(0, radius - thickness);
        for (int line = -radius; line <= radius; line++) {
            int outerHalf = (int) Math.sqrt(Math.max(0, radius * radius - line * line));
            int innerHalf = Math.abs(line) < inner
                    ? (int) Math.sqrt(Math.max(0, inner * inner - line * line)) : -1;
            gui.fill(x - outerHalf, y + line, x - innerHalf, y + line + 1, color);
            gui.fill(x + innerHalf + 1, y + line, x + outerHalf + 1, y + line + 1, color);
        }
    }

    static void roundedPanel(GuiGraphics gui, int x, int y, int width, int height, int radius, int color) {
        gui.fill(x, y + radius, x + width, y + height - radius, color);
        for (int line = 0; line < radius; line++) {
            int distance = radius - line;
            int inset = radius - (int) Math.sqrt(radius * radius - distance * distance);
            gui.fill(x + inset, y + line, x + width - inset, y + line + 1, color);
            gui.fill(x + inset, y + height - line - 1, x + width - inset, y + height - line, color);
        }
    }

    private static int[][] makeArc() {
        int[][] mask = new int[45][45];
        for (int y = -22; y <= 22; y++) {
            for (int x = -22; x <= 22; x++) {
                int progress = -1;
                double angle = Math.toDegrees(Math.atan2(-y, -x)) + 54;
                double radius = Math.hypot(x, y);
                if (radius >= 16 && radius <= 21 && angle >= 0 && angle <= ARC_SWEEP) {
                    progress = (int) Math.round(angle);
                } else {
                    double capX = -18.5 * Math.cos(Math.toRadians(54));
                    double capY = 18.5 * Math.sin(Math.toRadians(54));
                    if (Math.hypot(x - capX, y - capY) <= 2.5) progress = 0;
                    if (Math.hypot(x - capX, y + capY) <= 2.5) progress = ARC_SWEEP;
                }
                mask[y + 22][x + 22] = progress;
            }
        }
        return mask;
    }

    static void arc(GuiGraphics gui, int x, int y, float fraction, float opacity) {
        for (int row = 0; row < ARC_PIXELS.length; row++) {
            int[] points = ARC_PIXELS[row];
            for (int column = 0; column < points.length;) {
                int color = arcColor(points[column], fraction);
                int end = column + 1;
                while (end < points.length && arcColor(points[end], fraction) == color) end++;
                if (color != 0) gui.fill(x + column - 22, y + row - 22,
                        x + end - 22, y + row - 21, ToolWheel.color(color, opacity));
                column = end;
            }
        }
    }

    private static int arcColor(int angle, float fraction) {
        if (angle == -1) return 0;
        return fraction > 0 && angle <= ARC_SWEEP * fraction ? LIGHT : TRACK;
    }

    static float smooth(float fraction) {
        float t = Math.clamp(fraction, 0, 1);
        return t * t * (3 - 2 * t);
    }

    static float springIn(float fraction) {
        if (fraction <= 0) return 0;
        if (fraction >= 1) return 1;
        return (float) (1 - Math.exp(-7 * fraction) * (Math.cos(9 * fraction) + 7.0 / 9 * Math.sin(9 * fraction)));
    }

    static void holdRing(GuiGraphics gui, int x, int y, float fraction, float opacity) {
        disc(gui, x, y, 6, ToolWheel.color(DARK, opacity));
        for (int dy = -5; dy <= 5; dy++) {
            for (int dx = -5; dx <= 5; dx++) {
                int distance = dx * dx + dy * dy;
                if (distance < 11 || distance > 29) continue;
                double turn = (Math.atan2(dx, -dy) / (2 * Math.PI) + 1) % 1;
                gui.fill(x + dx, y + dy, x + dx + 1, y + dy + 1,
                        ToolWheel.color(turn <= fraction ? CHECK : 0xFF736B5E, opacity));
            }
        }
    }

    static void magnifier(GuiGraphics gui, int x, int y) {
        gui.fill(x - 4, y - 5, x + 1, y - 4, LIGHT);
        gui.fill(x - 4, y, x + 1, y + 1, LIGHT);
        gui.fill(x - 5, y - 4, x - 4, y, LIGHT);
        gui.fill(x + 1, y - 4, x + 2, y, LIGHT);
        for (int i = 0; i < 4; i++) gui.fill(x + i, y + i, x + i + 2, y + i + 2, LIGHT);
    }

    static void icon(GuiGraphics gui, String name, int x, int y, int size) {
        if (name.startsWith("dish_") || name.equals("mushroom_soup")) {
            drawItemIcon(gui, name, x, y, size);
            return;
        }
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        String path = "textures/gui/" + name;
        gui.blit(Xbgd.id(path + ".png"), x, y, size, size, 0, 0, 32, 32, 32, 32);
        RenderSystem.disableBlend();
    }

    static boolean drawItemIcon(GuiGraphics gui, String id, int x, int y, int size) {
        return drawAtlasIcon(gui, "item/" + ModelNames.of(id) + "_icon", x, y, size);
    }

    static boolean drawAtlasIcon(GuiGraphics gui, String path, int x, int y, int size) {
        var atlas = net.minecraft.client.Minecraft.getInstance()
                .getTextureAtlas(net.minecraft.world.inventory.InventoryMenu.BLOCK_ATLAS);
        var sprite = atlas.apply(Xbgd.id(path));
        if (sprite.contents().name().equals(net.minecraft.client.renderer.texture.MissingTextureAtlasSprite.getLocation()))
            return false;
        RenderSystem.enableBlend();
        RenderSystem.defaultBlendFunc();
        gui.blit(x, y, 0, size, size, sprite);
        RenderSystem.disableBlend();
        return true;
    }

    static void count(GuiGraphics gui, Font font, BigInteger value, int right, int y, int maxWidth) {
        count(gui, font, value, right, y, maxWidth, 1);
    }

    static void count(GuiGraphics gui, Font font, BigInteger value, int right, int y, int maxWidth, float opacity) {
        String number = value.toString();
        if (font.width(number) > maxWidth) number = font.plainSubstrByWidth(number, maxWidth - 7) + "+";
        gui.drawString(font, number, right - font.width(number), y, ToolWheel.color(LIGHT, opacity), true);
    }
}
