package xbgd;

import java.util.ArrayDeque;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.common.NeoForge;

final class ClientCatchNotice {
    private static final long DISPLAY_MS = 3800;
    private static final ArrayDeque<CatchJournal.Notice> PENDING = new ArrayDeque<>();
    private static final PickupFeed PICKUPS = new PickupFeed();
    private static CatchJournal.Notice current;
    private static CatchJournal.Notice latestPickup;
    private static long start;

    static void register() {
        NeoForge.EVENT_BUS.addListener((RenderGuiEvent.Post event) -> render(event.getGuiGraphics()));
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> {
            PENDING.clear();
            PICKUPS.clear();
            current = null;
            latestPickup = null;
        });
    }

    static void enqueue(CatchJournal.Notice notice) {
        if (notice.kind() == CatchJournal.Kind.CAUGHT) PICKUPS.add(notice, Util.getMillis());
        else PENDING.addLast(notice);
    }

    static CatchJournal.Notice displayed() { return current != null ? current : latestPickup; }

    private static void render(GuiGraphics gui) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.screen != null || mc.options.hideGui
                || ClientCatchInspection.active() || ClientFishing.active()) return;
        long now = Util.getMillis();
        int yPickup = gui.guiHeight() / 2 - 13;
        int limit = Math.clamp(1 + (yPickup - 76) / 29, 1, 3);
        latestPickup = null;
        for (var row : PICKUPS.visible(now, limit)) {
            latestPickup = row.notice();
            repeat(gui, latestPickup, now - row.start(), yPickup);
            yPickup -= 29;
        }
        if (current == null || now - start >= DISPLAY_MS) {
            current = PENDING.pollFirst();
            start = now;
        }
        if (current == null) return;

        long elapsed = now - start;
        boolean unlock = current.kind() == CatchJournal.Kind.UNLOCK;
        int width = Math.min(177, gui.guiWidth() - 20);
        if (width <= 42) return;
        int height = unlock ? 59 : 45;
        int x = gui.guiWidth() - width - 10;
        int y = 12;
        float slide = 1 - MealArt.smooth(Math.min(elapsed / 210f, (DISPLAY_MS - elapsed) / 240f));
        gui.pose().pushPose();
        gui.pose().translate(slide * (width + 12), 0, 450);
        if (unlock) {
            MealArt.roundedPanel(gui, x, y, width, height, 10, 0xff666333);
            var species = ShoreSpecies.of(current.stack());
            String habitat = species == null ? "aquatic" : species.land() ? "land" : "shore";
            text(gui, Component.translatable("notice.xbgd.catch." + habitat), x + 10, y + 4, width - 20, 0xfffaf3d6);
            y += 14;
        }
        MealArt.roundedPanel(gui, x, y, width, 45, 10, 0xfff4efd9);
        MealArt.roundedPanel(gui, x + 8, y + 7, 30, 30, 15, 0xffdad9c5);
        gui.pose().pushPose();
        gui.pose().translate(x + 12, y + 11, 0);
        gui.pose().scale(1.375f, 1.375f, 1);
        gui.renderItem(current.stack(), 0, 0);
        gui.pose().popPose();
        String label = switch (current.kind()) {
            case UNLOCK -> "unlock";
            case LEVEL_UP -> "record";
            case RECORD -> "record";
            case CAUGHT -> "caught";
        };
        text(gui, Component.translatable("notice.xbgd.catch." + label), x + 44, y + 6, width - 52, 0xffa77505);
        text(gui, current.stack().getHoverName(), x + 44, y + 18, width - 52, 0xff554633);
        for (int i = 0; i < Math.clamp(current.stars(), 1, 3); i++) {
            gui.pose().pushPose();
            gui.pose().translate(x + 48 + 10 * i, y + 34, 0);
            BackpackIcons.draw(gui, "spark", 7, 0xffbeae91);
            gui.pose().popPose();
        }
        gui.pose().popPose();
    }

    private static void repeat(GuiGraphics gui, CatchJournal.Notice notice, long elapsed, int y) {
        int width = Math.min(145, gui.guiWidth() / 2 - 15);
        if (width < 45) return;
        int x = 10;
        float slide = 1 - MealArt.smooth(Math.min((float) elapsed / PickupFeed.SLIDE_MS,
                (PickupFeed.DISPLAY_MS - elapsed) / 240f));
        gui.pose().pushPose();
        gui.pose().translate(-slide * (width + x), 0, 450);
        MealArt.disc(gui, x + 13, y + 13, 13, 0xb82c351d);
        for (int dx = 12; dx < width; dx += 3) {
            float fade = 1 - MealArt.smooth((dx - width * .72f) / (width * .28f));
            gui.fill(x + dx, y, x + Math.min(width, dx + 3), y + 26, ToolWheel.color(0xb82c351d, fade));
        }
        var stack = notice.stack();
        MealArt.disc(gui, x + 13, y + 13, 11, BackpackScreen.qualityColor(stack));
        BackpackScreen.drawItem(gui, stack, x + 13, y + 13, 18);
        var name = stack.getHoverName().copy();
        if (stack.getCount() > 1) name.append(" \u00d7 " + stack.getCount());
        text(gui, name, x + 32, y + 9, width - 44, 0xfffaf3d6);
        gui.pose().popPose();
    }

    private static void text(GuiGraphics gui, Component text, int x, int y, int width, int color) {
        var font = Minecraft.getInstance().font;
        float scale = Math.min(1, width / (float) Math.max(1, font.width(text)));
        gui.pose().pushPose();
        gui.pose().translate(x, y, 0);
        gui.pose().scale(scale, scale, 1);
        gui.drawString(font, text, 0, 0, color, false);
        gui.pose().popPose();
    }
}
