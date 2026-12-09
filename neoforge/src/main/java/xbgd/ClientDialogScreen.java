package xbgd;

import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;

final class ClientDialogScreen extends Screen {
    private final MealNetwork.Dialog dialog;
    private final long openedAt = Util.getMillis();
    private int pressedOption = -1;
    private int acceptX;
    private int acceptY;
    private int cancelX;
    private int cancelY;
    private int buttonWidth;

    private ClientDialogScreen(MealNetwork.Dialog dialog) {
        super(Component.literal("PetitPlanet Dialog"));
        this.dialog = dialog;
    }

    static void open(MealNetwork.Dialog dialog) {
        Minecraft.getInstance().setScreen(new ClientDialogScreen(dialog));
    }

    @Override public boolean isPauseScreen() { return false; }

    @Override public void render(GuiGraphics gui, int mx, int my, float partial) {
        long elapsed = Util.getMillis() - openedAt;
        float reveal = MealArt.smooth(elapsed / 360f);
        float alpha = Math.clamp(elapsed / 240f, 0, 1);
        int center = width / 2;
        int boxW = Math.min(820, width - 36);
        int boxH = Math.min(154, height - 60);
        int targetY = height - 22 - boxH;
        float scale = 0.18f + 0.82f * MealArt.springIn(elapsed / 380f);
        int y = height - Math.round((height - targetY) * MealArt.smooth(elapsed / 380f));
        gui.fill(0, 0, width, height, ToolWheel.color(0xB9000000, alpha));
        gui.pose().pushPose();
        gui.pose().translate(center, height, 0);
        gui.pose().scale(scale, scale, 1);
        gui.pose().translate(-center, -height, 0);
        MealArt.roundedPanel(gui, center - boxW / 2, y, boxW, boxH, 30,
                ToolWheel.color(0xFFE9E4D0, alpha));
        int textX = center - boxW / 2 + 15;
        int textWidth = boxW - 30;
        int totalChars = dialog.text().length();
        int shownChars = Math.min(totalChars, (int) Math.floor(totalChars * Math.clamp(elapsed / 1000f, 0, 1)));
        String visibleText = dialog.text().substring(0, shownChars);
        var visibleLines = font.split(Component.literal(visibleText), textWidth);
        int lineY = y + Math.max(18, (boxH - visibleLines.size() * (font.lineHeight + 1)) / 2);
        for (var line : visibleLines) {
            gui.drawCenteredString(font, line, center, lineY, ToolWheel.color(0xFFA49368, alpha));
            lineY += font.lineHeight + 1;
        }
        gui.pose().popPose();
        if (elapsed >= 1000) renderButtons(gui, center, mx, my, elapsed);
    }

    private void renderButtons(GuiGraphics gui, int center, int mx, int my, long elapsed) {
        float appear = MealArt.springIn((elapsed - 1000) / 270f);
        buttonWidth = Math.min(152, Math.max(90, width / 9));
        int targetAcceptX = width - buttonWidth - 22;
        int targetY = height / 2 - 8;
        int slide = Math.round((1 - appear) * 28);
        acceptX = targetAcceptX + slide;
        cancelX = targetAcceptX + slide;
        acceptY = targetY;
        cancelY = targetY + 34;
        drawButton(gui, acceptX, acceptY, buttonWidth, dialog.accept(), 0, mx, my, appear);
        drawButton(gui, cancelX, cancelY, buttonWidth, dialog.cancel(), 1, mx, my, appear);
    }

    private void drawButton(GuiGraphics gui, int x, int y, int w, String label, int option,
                            int mx, int my, float appear) {
        boolean over = mx >= x && mx < x + w && my >= y && my < y + 22;
        float hover = over ? 1 : 0;
        float scale = 1 + 0.045f * hover;
        int color = option == 0 ? 0xFF788C73 : 0xFF6B6254;
        gui.pose().pushPose();
        gui.pose().translate(x + w / 2f, y + 11, 0);
        gui.pose().scale(scale, scale, 1);
        gui.pose().translate(-x - w / 2f, -y - 11, 0);
        MealArt.roundedPanel(gui, x, y, w, 22, 7,
                ToolWheel.color(color, appear));
        gui.drawCenteredString(font, label, x + w / 2, y + 7,
                ToolWheel.color(MealArt.LIGHT, appear));
        gui.pose().popPose();
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (button != 0 || Util.getMillis() - openedAt < 1000) return true;
        if (inside(x, y, acceptX, acceptY)) pressedOption = 0;
        else if (inside(x, y, cancelX, cancelY)) pressedOption = 1;
        else pressedOption = -1;
        return true;
    }

    @Override public boolean mouseReleased(double x, double y, int button) {
        if (button != 0) return true;
        int released = inside(x, y, acceptX, acceptY) ? 0 : inside(x, y, cancelX, cancelY) ? 1 : -1;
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

    private boolean inside(double x, double y, int left, int top) {
        return x >= left && x < left + buttonWidth && y >= top && y < top + 22;
    }
}
