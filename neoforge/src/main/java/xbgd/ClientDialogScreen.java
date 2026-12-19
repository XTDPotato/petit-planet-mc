package xbgd;

import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

final class ClientDialogScreen extends Screen {
    private static final int OPEN_MS = 380;
    private static final int OPTIONS_MS = OPEN_MS + 1000;
    private final MealNetwork.Dialog dialog;
    private final long openedAt = Util.getMillis();
    private int pressedOption = -1;
    private final float[] hover = new float[2];
    private long lastFrame;
    private int panelW, panelH, panelTop;
    private int[] panelInsets;
    private float textScale;
    private java.util.List<String> lines;
    private int glyphCount;

    private ClientDialogScreen(MealNetwork.Dialog dialog) {
        super(Component.literal("PetitPlanet Dialog"));
        this.dialog = dialog;
    }

    static void open(MealNetwork.Dialog dialog) {
        Minecraft.getInstance().setScreen(new ClientDialogScreen(dialog));
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override protected void init() {
        panelW = Math.round(width * .49f);
        panelH = Math.round(height * .255f);
        panelTop = height - Math.round(height * .02f) - panelH;
        panelInsets = new int[panelH];
        for (int row = 0; row < panelH; row++) {
            double v = Math.abs(2 * (row + .5) / panelH - 1);
            panelInsets[row] = (int) Math.round(panelW * .5 * (1 - Math.pow(1 - Math.pow(v, 3.6), 1 / 3.6)));
        }
        textScale = height * .025f / 8;
        lines = new java.util.ArrayList<>();
        glyphCount = 0;
        for (var line : font.split(Component.literal(dialog.text()), (int) (panelW * .84f / textScale))) {
            StringBuilder value = new StringBuilder();
            line.accept((index, style, code) -> { value.appendCodePoint(code); return true; });
            lines.add(value.toString());
            glyphCount += value.codePointCount(0, value.length());
        }
    }

    @Override public void renderBackground(GuiGraphics gui, int mx, int my, float partial) {}

    @Override public void render(GuiGraphics gui, int mx, int my, float partial) {
        long now = Util.getMillis();
        long elapsed = now - openedAt;
        float dt = Math.min(50, now - lastFrame);
        lastFrame = now;
        float alpha = MealArt.smooth(elapsed / (float) OPEN_MS);
        int center = width / 2;
        int left = center - panelW / 2;
        float scale = .18f + .82f * MealArt.springIn(elapsed / (float) OPEN_MS);
        gui.pose().pushPose();
        gui.pose().translate(center, height, 0);
        gui.pose().scale(scale, scale, 1);
        gui.pose().translate(-center, -height, 0);
        int paper = ToolWheel.color(0xFFE9E4D0, alpha);
        for (int row = 0; row < panelH;) {
            int next = row + 1, inset = panelInsets[row];
            while (next < panelH && panelInsets[next] == inset) next++;
            gui.fill(left + inset, panelTop + row, left + panelW - inset, panelTop + next, paper);
            row = next;
        }
        gui.pose().translate(center, panelTop + panelH * .5f, 0);
        gui.pose().scale(textScale, textScale, 1);
        gui.drawString(font, "❞", (int)(panelW * .42f / textScale), (int)(-panelH * .39f / textScale),
                ToolWheel.color(0xFFDAD5BD, alpha), false);
        int remaining = (int)(glyphCount * Math.clamp((elapsed - OPEN_MS) / 1000f, 0, 1));
        int lineStep = Math.min(15, (int)(panelH * .8f / (textScale * Math.max(1, lines.size()))));
        int lineY = -((lines.size() - 1) * lineStep + font.lineHeight) / 2;
        for (String line : lines) {
            int count = Math.min(remaining, line.codePointCount(0, line.length()));
            String prefix = line.substring(0, line.offsetByCodePoints(0, count));
            gui.drawString(font, prefix, -font.width(line) / 2, lineY, 0xFFA49368, false);
            remaining -= count;
            lineY += lineStep;
        }
        gui.pose().popPose();
        if (elapsed > OPTIONS_MS) {
            drawButton(gui, 0, mx, my, elapsed, dt);
            drawButton(gui, 1, mx, my, elapsed, dt);
        }
    }

    private record Button(int x, int y, int w, int h) {
        boolean contains(double mx, double my) {
            return mx >= x && mx < x + w && my >= y && my < y + h;
        }
    }

    private Button button(int option, long elapsed) {
        float slide = 1 - MealArt.smooth((elapsed - OPTIONS_MS) / 250f);
        int h = Math.round(height * .06f);
        int w = Math.min(width - 8, Math.round(font.width(option == 0 ? dialog.accept() : dialog.cancel())
                * textScale * .9f + h));
        int x = Math.min(width - w - 4, Math.round(width * .674f + h * slide));
        int y = panelTop - Math.round(height * .055f) - h;
        if (option == 0) y -= h + Math.round(height * .012f);
        return new Button(x, y, w, h);
    }

    private void drawButton(GuiGraphics gui, int option, int mx, int my, long elapsed, float dt) {
        Button b = button(option, elapsed);
        String label = option == 0 ? dialog.accept() : dialog.cancel();
        float target = b.contains(mx, my) && pressedOption != option ? 1 : 0;
        hover[option] += (target - hover[option]) * (1 - (float)Math.exp(-dt / 65));
        float scale = 1 + .045f * hover[option];
        float appear = MealArt.smooth((elapsed - OPTIONS_MS) / 250f);
        gui.pose().pushPose();
        gui.pose().translate(b.x + b.w / 2f, b.y + b.h / 2f, 0);
        gui.pose().scale(scale, scale, 1);
        MealArt.roundedPanel(gui, -b.w / 2, -b.h / 2, b.w, b.h, Math.round(b.h * .39f),
                ToolWheel.color(0xFF332E28, appear));
        float labelScale = Math.min(textScale * .9f, (b.w - 4f) / Math.max(1, font.width(label)));
        gui.pose().scale(labelScale, labelScale, 1);
        if (appear > .02f) gui.drawString(font, label, -font.width(label) / 2, -font.lineHeight / 2,
                ToolWheel.color(0xFFFFF7D9, appear), false);
        gui.pose().popPose();
    }

    private int optionAt(double x, double y) {
        long elapsed = Util.getMillis() - openedAt;
        if (elapsed <= OPTIONS_MS) return -1;
        if (button(0, elapsed).contains(x, y)) return 0;
        return button(1, elapsed).contains(x, y) ? 1 : -1;
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (button == 0) pressedOption = optionAt(x, y);
        return true;
    }

    @Override public boolean mouseReleased(double x, double y, int button) {
        if (button != 0) return true;
        int released = optionAt(x, y);
        if (pressedOption >= 0 && pressedOption == released) {
            if (released == 0 && dialog.eatSlot() != 0) {
                var meal = MealState.Meal.fromSlot(dialog.eatSlot());
                if (meal != null) {
                    MealNetwork.send(MealNetwork.Action.CONFIRM_EAT, meal.ordinal());
                } else {
                    MealNetwork.send(MealNetwork.Action.CONFIRM_EAT_HELD, dialog.eatSlot());
                }
            }
            onClose();
        }
        pressedOption = -1;
        return true;
    }

}
