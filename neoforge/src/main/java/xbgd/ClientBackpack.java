package xbgd;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.inventory.AbstractContainerScreen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.neoforged.fml.ModList;
import net.neoforged.neoforge.client.event.ScreenEvent;
import net.neoforged.neoforge.common.NeoForge;

import java.nio.file.Files;

final class ClientBackpack {
    private static boolean enabled = true;
    private static boolean switching;

    static void register() {
        try {
            var file = file();
            if (Files.exists(file)) enabled = Boolean.parseBoolean(Files.readString(file).strip());
        } catch (java.io.IOException ignored) { }
        NeoForge.EVENT_BUS.addListener(ClientBackpack::opening);
        NeoForge.EVENT_BUS.addListener(ClientBackpack::renderToggle);
        NeoForge.EVENT_BUS.addListener(ClientBackpack::clickToggle);
    }

    private static java.nio.file.Path file() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("config/xbgd-backpack.txt");
    }

    private static boolean inventory(Object screen) {
        return screen instanceof InventoryScreen || screen instanceof CreativeModeInventoryScreen;
    }

    private static void opening(ScreenEvent.Opening event) {
        if (!switching && enabled && inventory(event.getNewScreen()) && !inventory(event.getCurrentScreen())) {
            var player = Minecraft.getInstance().player;
            if (player != null && !player.isSpectator()) {
                if (ClientParcels.active(player)) event.setCanceled(true);
                else event.setNewScreen(new BackpackScreen());
            }
        }
    }

    static void switchTo(boolean backpack) {
        var mc = Minecraft.getInstance();
        if (mc.player == null) return;
        enabled = backpack;
        try {
            Files.createDirectories(file().getParent());
            Files.writeString(file(), Boolean.toString(enabled));
        } catch (java.io.IOException ignored) { }
        switching = true;
        try {
            mc.setScreen(backpack ? new BackpackScreen() : new InventoryScreen(mc.player));
        } finally {
            switching = false;
        }
    }

    static Component tooltip(boolean backpack) {
        return Component.translatable(backpack ? "screen.xbgd.switch_inventory" : "screen.xbgd.switch_backpack");
    }

    static void drawToggle(GuiGraphics gui, int x, int y, boolean backpack, boolean itemMode) {
        if (itemMode) {
            gui.fill(x, y, x + 18, y + 18, 0xFF55534C);
            gui.fill(x + 1, y + 1, x + 17, y + 17, 0xFFE0DCC4);
            MealArt.roundedPanel(gui, x + 2, y + 5, 14, 8, 4, backpack ? MealArt.FILLED : 0xFF665E53);
            MealArt.disc(gui, x + (backpack ? 12 : 6), y + 9, 3, MealArt.LIGHT);
        } else {
            MealArt.roundedPanel(gui, x, y + 4, 26, 12, 6, backpack ? MealArt.FILLED : 0xFF665E53);
            MealArt.disc(gui, x + (backpack ? 19 : 7), y + 10, 5, MealArt.LIGHT);
        }
    }

    static boolean itemMode() {
        var mods = ModList.get();
        return mods.isLoaded("jei") || mods.isLoaded("rei") || mods.isLoaded("roughlyenoughitems") || mods.isLoaded("emi");
    }

    static int x(AbstractContainerScreen<?> screen) {
        if (screen instanceof CreativeModeInventoryScreen) return screen.getGuiLeft() + 29;
        return screen.getGuiLeft() + (screen.getGuiTop() < 19 ? 28 : 2);
    }
    static int y(AbstractContainerScreen<?> screen) {
        if (screen instanceof CreativeModeInventoryScreen) return Math.max(0, screen.getGuiTop() - 49);
        return Math.max(0, screen.getGuiTop() - 19);
    }

    private static boolean hover(AbstractContainerScreen<?> screen, double mx, double my) {
        return mx >= x(screen) && mx < x(screen) + (itemMode() ? 18 : 26)
                && my >= y(screen) && my < y(screen) + 19;
    }

    private static void renderToggle(ScreenEvent.Render.Post event) {
        if (!inventory(event.getScreen())) return;
        var screen = (AbstractContainerScreen<?>) event.getScreen();
        drawToggle(event.getGuiGraphics(), x(screen), y(screen), false, itemMode());
        if (hover(screen, event.getMouseX(), event.getMouseY())) {
            event.getGuiGraphics().renderTooltip(Minecraft.getInstance().font, tooltip(false), event.getMouseX(), event.getMouseY());
        }
    }

    private static void clickToggle(ScreenEvent.MouseButtonPressed.Pre event) {
        if (inventory(event.getScreen()) && event.getButton() == 0
                && hover((AbstractContainerScreen<?>) event.getScreen(), event.getMouseX(), event.getMouseY())) {
            event.setCanceled(true);
            switchTo(true);
        }
    }
}
