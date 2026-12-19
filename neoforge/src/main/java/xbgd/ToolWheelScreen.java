package xbgd;

import com.mojang.math.Axis;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import org.lwjgl.glfw.GLFW;

import java.util.Arrays;

final class ToolWheelScreen extends Screen {
    private static final int OPEN_MS = 255;
    private static final int CLOSE_MS = 210;
    private static final int BUTTON_CLOSE_MS = 148;
    private static final int TAB_HOLD_MS = 200;
    private static final int DRAG_HOLD_MS = 270;
    private static final int BUTTON_DELAY_MS = 12;
    private static final int STAGGER_MS = 14;
    private static final int SLOTS = ToolWheel.SLOTS;
    private static final int OPPOSITE_OFFSET = SLOTS / 2;
    private static final double STEP = 2 * Math.PI / SLOTS;
    private final ToolWheel.Tool[] order = ToolWheel.order();
    private final long opened = Util.getMillis();
    private final Spring[] hoverMotion = new Spring[SLOTS];
    private final Spring[] positions = new Spring[SLOTS];
    private double pointerAngle = -Math.PI / 2;
    private long lastFrame = opened;
    private long closed = -1;
    private final float[] closingScale = new float[SLOTS];
    private final float[] closingButtonAlpha = new float[SLOTS];
    private float closingAlpha;
    private int hover = -1;
    private int pressed = -1;
    private int dragSource = -1;
    private long pressedAt;
    private boolean dragging;
    private boolean clickMode;
    private boolean dragged;
    private double cursorX;
    private double cursorY;

    ToolWheelScreen() {
        super(Component.translatable("key.xbgd.tools"));
        Arrays.setAll(hoverMotion, i -> new Spring(0));
        for (int slot = 0; slot < SLOTS; slot++) positions[order[slot].ordinal()] = new Spring(slot);
    }

    @Override public boolean isPauseScreen() { return false; }
    @Override public boolean shouldCloseOnEsc() { return false; }
    @Override protected void init() {
        cursorX = width / 2.0;
        cursorY = height / 2.0;
        hover = -1;
    }

    private double radius() { return Math.min(width * 0.27, height * 0.216); }
    private int ringRadius() { return (int) Math.round(radius() * 0.70); }
    private int slotRadius() { return Math.max(8, (int) Math.round(radius() * 0.237)); }
    private double angle(int slot) { return -Math.PI / 2 + slot * STEP; }
    int slotX(int slot) { return (int) Math.round(width / 2.0 + radius() * Math.cos(angle(slot))); }
    int slotY(int slot) { return (int) Math.round(height / 2.0 + radius() * Math.sin(angle(slot))); }

    int slotAt(double x, double y) {
        double dx = x - width / 2.0, dy = y - height / 2.0;
        if (Math.hypot(dx, dy) <= ringRadius()) return -1;
        return Math.floorMod((int) Math.round((Math.atan2(dy, dx) + Math.PI / 2) / STEP), SLOTS);
    }

    private record SlotCenter(double x, double y) {}

    private SlotCenter slotCenter(int slot, float size, float emphasis) {
        double direction = -Math.PI / 2 + positions[order[slot].ordinal()].value * STEP;
        int r = slotRadius();
        // Anchor scaling at the edge of the button nearest the ring.
        double distance = radius() - r + size * r * (1 + Math.max(0, emphasis) * 0.12);
        return new SlotCenter(distance * Math.cos(direction), distance * Math.sin(direction));
    }

    private int buttonAt(double x, double y, long now) {
        double dx = x - width / 2.0, dy = y - height / 2.0;
        for (int slot = 0; slot < SLOTS; slot++) {
            if (buttonOpacity(slot, now) < 0.08f) continue;
            float size = scale(slot, now);
            float emphasis = (float) hoverMotion[slot].value;
            SlotCenter center = slotCenter(slot, size, emphasis);
            double hitRadius = slotRadius() * size * hoverScale(emphasis);
            if (Math.hypot(dx - center.x(), dy - center.y()) <= hitRadius) return slot;
        }
        return -1;
    }

    float opacity(long now) {
        if (closed >= 0) return closingAlpha * (1 - MealArt.smooth((now - closed) / (float) CLOSE_MS));
        return MealArt.smooth((now - opened) / 190f);
    }

    private static int phase(int slot) {
        // The top button leads, then the other eight move in near-opposite pairs.
        return slot == 0 ? 0 : 1 + (slot - 1) % OPPOSITE_OFFSET;
    }

    private float closeProgress(int slot, long now) {
        int delay = (OPPOSITE_OFFSET - phase(slot)) * STAGGER_MS;
        return Math.clamp((now - closed - delay) / (float) BUTTON_CLOSE_MS, 0, 1);
    }

    float scale(int slot, long now) {
        if (closed >= 0) return closingScale[slot] * (1 - MealArt.smooth(closeProgress(slot, now)));
        float t = Math.clamp((now - opened - BUTTON_DELAY_MS - phase(slot) * STAGGER_MS) / (float) OPEN_MS, 0, 1);
        float rest = 1 - t;
        // One overshoot, with zero velocity at the start and at full size.
        return 1 + rest * rest * rest * (10 * t * t - 3 * t - 1);
    }

    private float buttonOpacity(int slot, long now) {
        if (closed >= 0) return closingButtonAlpha[slot] * (1 - MealArt.smooth(closeProgress(slot, now)));
        return MealArt.smooth((now - opened - BUTTON_DELAY_MS - phase(slot) * STAGGER_MS) / 130f);
    }

    ToolWheel.Tool tool(int slot) { return order[slot].visible(minecraft.player); }
    int hoveredSlot() { return hover; }
    boolean isClosing() { return closed >= 0; }

    @Override public void tick() {
        if (minecraft.player == null || !minecraft.player.isAlive()) {
            minecraft.setScreen(null);
        } else if (closed >= 0 && Util.getMillis() - closed >= CLOSE_MS) {
            minecraft.setScreen(null);
        }
    }

    private void close() {
        if (closed >= 0) return;
        long now = Util.getMillis();
        closingAlpha = opacity(now);
        for (int slot = 0; slot < SLOTS; slot++) {
            closingButtonAlpha[slot] = buttonOpacity(slot, now);
            closingScale[slot] = scale(slot, now);
        }
        closed = now;
        pressed = -1;
        dragSource = -1;
        dragging = false;
    }

    @Override public void onClose() { close(); }
    @Override public boolean keyPressed(int key, int scanCode, int modifiers) {
        if (key == GLFW.GLFW_KEY_ESCAPE || (clickMode && ToolWheel.KEY.matches(key, scanCode))) close();
        return true;
    }

    @Override public boolean keyReleased(int key, int scanCode, int modifiers) {
        if (ToolWheel.KEY.matches(key, scanCode) && closed < 0 && !clickMode) {
            long now = Util.getMillis();
            if (now - opened < TAB_HOLD_MS) {
                clickMode = true;
                updateHover(now);
            } else {
                int target = slotAt(cursorX, cursorY);
                if (!dragged && pressed < 0 && target >= 0) ToolWheel.equip(tool(target));
                close();
            }
        }
        return true;
    }

    private void updateHover(long now) {
        hover = clickMode || now - opened >= TAB_HOLD_MS ? slotAt(cursorX, cursorY) : -1;
    }

    @Override public void mouseMoved(double x, double y) {
        if (closed >= 0) return;
        cursorX = x;
        cursorY = y;
        double dx = x - width / 2.0;
        double dy = y - height / 2.0;
        if (dx * dx + dy * dy >= 1) pointerAngle = Math.atan2(dy, dx);
        updateHover(Util.getMillis());
    }

    @Override public boolean mouseClicked(double x, double y, int button) {
        if (button == 0 && closed < 0) {
            mouseMoved(x, y);
            pressedAt = Util.getMillis();
            pressed = slotAt(x, y);
            dragSource = buttonAt(x, y, pressedAt);
            dragging = false;
        }
        return true;
    }

    @Override public boolean mouseDragged(double x, double y, int button, double dx, double dy) {
        mouseMoved(x, y);
        if (closed < 0 && button == 0 && dragSource >= 0 && Util.getMillis() - pressedAt >= DRAG_HOLD_MS) {
            dragging = true;
            dragged = true;
        }
        return true;
    }

    @Override public boolean mouseReleased(double x, double y, int button) {
        if (button != 0 || closed >= 0) return true;
        mouseMoved(x, y);
        long now = Util.getMillis();
        int target = buttonAt(x, y, now);
        if (dragSource >= 0 && (dragging || now - pressedAt >= DRAG_HOLD_MS)) {
            if (target >= 0 && target != dragSource) {
                var from = order[dragSource];
                var to = order[target];
                order[target] = from;
                order[dragSource] = to;
                ToolWheel.saveOrder(order);
            }
            dragged = true;
        } else if ((clickMode || now - opened >= TAB_HOLD_MS) && pressed >= 0
                && slotAt(x, y) == pressed && ToolWheel.equip(tool(pressed))) {
            close();
        }
        pressed = -1;
        dragSource = -1;
        dragging = false;
        return true;
    }

    @Override public void render(GuiGraphics gui, int mouseX, int mouseY, float tick) {
        long now = Util.getMillis();
        float alpha = opacity(now);
        if (alpha <= 0.005f) return;
        float dt = Math.clamp((now - lastFrame) / 1000f, 0, 0.05f);
        lastFrame = now;
        if (closed < 0) {
            updateHover(now);
            if (dragSource >= 0 && now - pressedAt >= DRAG_HOLD_MS) {
                dragging = true;
                dragged = true;
            }
        }
        // GuiGraphics otherwise flushes every scanline in the ring and button backgrounds.
        gui.drawManaged(() -> renderWheel(gui, now, alpha, dt));
    }

    private void renderWheel(GuiGraphics gui, long now, float alpha, float dt) {
        int r = slotRadius();
        int wheelRadius = (int) Math.round(radius());
        var pose = gui.pose();
        pose.pushPose();
        pose.translate(width / 2.0, height / 2.0, 0);
        int ring = ringRadius();
        ring(gui, ring, Math.max(2, r / 7), ToolWheel.color(0x35FCF7D7, alpha));
        for (int i = 0; i < SLOTS; i++) hoverMotion[i].step(i == hover && closed < 0 ? 1 : 0, dt);
        if (hover >= 0) {
            float emphasis = Math.clamp((float) hoverMotion[hover].value, 0, 1);
            pose.pushPose();
            pose.mulPose(Axis.ZP.rotation((float) angle(hover)));
            wedge(gui, ring, wheelRadius, r, alpha * emphasis);
            pose.popPose();
        }
        pose.pushPose();
        pose.mulPose(Axis.ZP.rotation((float) pointerAngle));
        drawPointer(gui, ring, r, alpha);
        pose.popPose();
        for (int index = 0; index < SLOTS; index++) {
            var tool = order[index];
            Spring position = positions[tool.ordinal()];
            double destination = position.value + Math.IEEEremainder(index - position.value, SLOTS);
            position.step(destination, dt);
            boolean dragOrigin = dragging && index == dragSource;
            float emphasis = dragOrigin ? 0 : (float) hoverMotion[index].value;
            float size = scale(index, now);
            float buttonAlpha = buttonOpacity(index, now);
            if (size > 0.005f && buttonAlpha > 0.005f) {
                SlotCenter center = slotCenter(index, size, emphasis);
                drawSlot(gui, center.x(), center.y(), r, tool, index, size,
                        buttonAlpha * (dragOrigin ? 0.30f : 1), emphasis, index == hover && closed < 0 && !dragging);
            }
        }
        if (dragging && dragSource >= 0) {
            drawSlot(gui, cursorX - width / 2.0, cursorY - height / 2.0,
                    r, order[dragSource], dragSource, 1, buttonOpacity(dragSource, now), 1, false);
        }
        pose.popPose();
    }

    private void drawSlot(GuiGraphics gui, double x, double y, int r, ToolWheel.Tool tool,
                          int index, float size, float alpha, float emphasis, boolean label) {
        var player = minecraft.player;
        tool = tool.visible(player);
        int itemSlot = tool == ToolWheel.Tool.EMPTY ? -1 : tool.find(player);
        boolean displaying = ClientShowcase.visible(player);
        boolean selected = (!displaying || ClientShowcase.holdingRod(player) || ClientShowcase.holdingNet(player)
                || ClientShowcase.holdingShovel(player) || ClientShowcase.holdingPick(player))
                && tool == ToolWheel.held(player);
        var stored = itemSlot < -1 ? MealNetwork.clientBackpack.get(itemSlot) : null;
        var stack = stored != null ? stored.stack() : itemSlot >= 0 ? player.getInventory().getItem(itemSlot) : ItemStack.EMPTY;
        var pose = gui.pose();
        pose.pushPose();
        pose.translate(x, y, 0);
        float lift = size * hoverScale(emphasis);
        pose.scale(lift, lift, 1);
        int fill = mix(ToolWheel.CREAM, ToolWheel.YELLOW, emphasis);
        MealArt.disc(gui, 0, 0, r, ToolWheel.color(mix(ToolWheel.RIM, 0xFFF9E061, emphasis), alpha));
        MealArt.disc(gui, 0, 0, r - Math.max(1, r / 11), ToolWheel.color(fill, alpha));
        int iconSize = Math.round(r * 1.45f);
        gui.setColor(1, 1, 1, alpha);
        tool.drawWheelIcon(gui, -iconSize / 2, -iconSize / 2, iconSize);
        gui.setColor(1, 1, 1, 1);
        if (selected) {
            int bx = (int) Math.round(-Math.cos(angle(index)) * (r - 1));
            int by = (int) Math.round(-Math.sin(angle(index)) * (r - 1));
            int badge = Math.max(4, r / 4);
            MealArt.disc(gui, bx, by, badge + 1, ToolWheel.color(0xFFB9923E, alpha));
            MealArt.disc(gui, bx, by, badge, ToolWheel.color(ToolWheel.YELLOW, alpha));
            int ink = ToolWheel.color(0xFF594429, alpha);
            int arm = Math.max(2, badge / 2);
            for (int dx = -arm; dx <= arm; dx++) {
                int dy = arm / 2 - Math.abs(dx + 1);
                gui.fill(bx + dx, by + dy, bx + dx + 1, by + dy + 2, ink);
            }
        }
        if (label && emphasis > 0.04f) {
            Component name = tool.label(stack);
            float visibility = alpha * Math.clamp(emphasis, 0, 1);
            int w = font.width(name) + 10;
            int labelY = Math.sin(angle(index)) < -0.3 ? -r - 12 : r - 2;
            MealArt.roundedPanel(gui, -w / 2, labelY, w, 12, 5, ToolWheel.color(ToolWheel.YELLOW, visibility));
            if (visibility > 0.05f) gui.drawCenteredString(font, name, 0, labelY + 2,
                    ToolWheel.color(0xFF594429, visibility));
        }
        pose.popPose();
    }

    private static float hoverScale(float emphasis) { return 1 + Math.max(0, emphasis) * 0.11f; }

    private static int mix(int from, int to, float t) {
        t = Math.clamp(t, 0, 1);
        int red = Math.round(((from >> 16) & 255) * (1 - t) + ((to >> 16) & 255) * t);
        int green = Math.round(((from >> 8) & 255) * (1 - t) + ((to >> 8) & 255) * t);
        int blue = Math.round((from & 255) * (1 - t) + (to & 255) * t);
        return 0xFF000000 | red << 16 | green << 8 | blue;
    }

    private static void ring(GuiGraphics gui, int radius, int thickness, int color) {
        int inner = radius - thickness;
        for (int y = -radius; y <= radius; y++) {
            int outerX = (int) Math.sqrt(radius * radius - y * y);
            int innerX = Math.abs(y) < inner ? (int) Math.sqrt(inner * inner - y * y) : 0;
            if (innerX == 0) gui.fill(-outerX, y, outerX + 1, y + 1, color);
            else {
                gui.fill(-outerX, y, -innerX, y + 1, color);
                gui.fill(innerX, y, outerX + 1, y + 1, color);
            }
        }
    }

    private static void wedge(GuiGraphics gui, int inner, int outer, int r, float alpha) {
        double slope = Math.tan(STEP * 0.40);
        for (int y = -(int) (outer * slope); y <= (int) (outer * slope); y++) {
            int start = Math.max((int) Math.ceil(Math.abs(y) / slope),
                    (int) Math.sqrt(Math.max(0, inner * inner - y * y)));
            int end = (int) Math.sqrt(Math.max(0, outer * outer - y * y));
            if (end <= start) continue;
            gui.fill(start, y, end, y + 1, ToolWheel.color(0x6AFFE76E, alpha));
            gui.fill(start, y, Math.min(start + Math.max(2, r / 5), end), y + 1,
                    ToolWheel.color(ToolWheel.YELLOW, alpha));
        }
    }

    private static void drawPointer(GuiGraphics gui, int ring, int r, float alpha) {
        int x = ring - r / 2;
        int half = Math.max(2, Math.round(r * 0.24f));
        int color = ToolWheel.color(0xFFF4E580, alpha);
        for (int y = -half; y <= half; y++) {
            int distance = Math.abs(y);
            int left = x - half / 2 + (distance == half ? 1 : 0);
            int right = x + half - distance;
            gui.fill(left, y, right + 1, y + 1, color);
        }
    }

    private static final class Spring {
        double value;
        double velocity;
        Spring(double value) { this.value = value; }
        void step(double target, float dt) {
            int steps = Math.max(1, (int) Math.ceil(dt * 180));
            double substep = dt / steps;
            for (int i = 0; i < steps; i++) {
                velocity += ((target - value) * 330 - velocity * 25) * substep;
                value += velocity * substep;
            }
        }
    }
}
