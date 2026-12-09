package xbgd;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.Component;
import net.minecraft.world.inventory.ClickType;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.item.FishingRodItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ShovelItem;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.settings.KeyConflictContext;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;

final class ToolWheel {
    static final KeyMapping KEY = new KeyMapping("key.xbgd.tools", KeyConflictContext.IN_GAME,
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_TAB, "key.categories.xbgd");
    static final int SLOTS = 9;
    static final int CREAM = 0xFFEAE5C9;
    static final int RIM = 0xFFDFD9BC;
    static final int YELLOW = 0xFFFFE76E;
    private static final Tool[] DEFAULT_ORDER = Tool.values();
    private static Tool[] order;

    enum Tool {
        FISHING, AXE, TONGS, NET, WATER, SHOVEL, ROLLER, EMPTY, HAND;

        Tool action() { return this == EMPTY ? HAND : this; }

        String icon() { return name().toLowerCase(Locale.ROOT); }

        Component label(ItemStack stack) {
            return stack.isEmpty() ? Component.translatable("wheel.xbgd." + icon()) : stack.getHoverName();
        }

        boolean matches(ItemStack stack) {
            if (stack.isEmpty()) return this == HAND;
            return switch (this) {
                case FISHING -> stack.getItem() instanceof FishingRodItem;
                case AXE -> stack.getItem() instanceof AxeItem;
                case TONGS -> stack.is(Xbgd.TONGS.get());
                case SHOVEL -> stack.getItem() instanceof ShovelItem;
                default -> false;
            };
        }

        int find(LocalPlayer player) {
            if (this == EMPTY) return HAND.find(player);
            if (this == TONGS) {
                if (ClientTongs.equipped(player)) return ClientTongs.equippedSlot(player);
                for (var entry : MealNetwork.clientBackpack.entries()) {
                    if (matches(entry.stack())) return entry.slot();
                }
                return -1;
            }
            var inventory = player.getInventory();
            if (matches(player.getMainHandItem())) return inventory.selected;
            for (int slot = 0; slot < 36; slot++) {
                if (matches(inventory.getItem(slot))) return slot;
            }
            return -1;
        }

    }

    static void register(IEventBus bus) {
        bus.addListener((RegisterKeyMappingsEvent event) -> event.register(KEY));
        bus.addListener((RegisterGuiLayersEvent event) ->
                event.registerAboveAll(Xbgd.id("tool_wheel"), (gui, delta) -> hud(gui)));
        NeoForge.EVENT_BUS.addListener(ToolWheel::key);
    }

    private static void key(InputEvent.Key event) {
        var mc = Minecraft.getInstance();
        if (event.getAction() != GLFW.GLFW_PRESS || !KEY.matches(event.getKey(), event.getScanCode())
                || mc.screen != null || mc.player == null || mc.player.isSpectator()
                || !mc.player.isAlive() || ClientTongs.movementLocked(mc.player)) return;
        KEY.setDown(false);
        while (KEY.consumeClick()) {}
        if (mc.options.keyPlayerList.getKey().equals(KEY.getKey())) mc.options.keyPlayerList.setDown(false);
        mc.setScreen(new ToolWheelScreen());
    }

    private static Path orderPath() {
        return Minecraft.getInstance().gameDirectory.toPath().resolve("config/xbgd-tool-wheel.txt");
    }

    static Tool[] order() {
        if (order == null) {
            order = DEFAULT_ORDER.clone();
            try {
                var names = Files.readAllLines(orderPath());
                var loaded = names.stream().map(Tool::valueOf).toArray(Tool[]::new);
                if (loaded.length == SLOTS && new HashSet<>(Arrays.asList(loaded)).size() == SLOTS) order = loaded;
            } catch (IOException | IllegalArgumentException ignored) {}
        }
        return order.clone();
    }

    static void saveOrder(Tool[] tools) {
        order = tools.clone();
        try {
            Files.createDirectories(orderPath().getParent());
            Files.write(orderPath(), Arrays.stream(order).map(Enum::name).toList());
        } catch (IOException exception) {
            com.mojang.logging.LogUtils.getLogger().warn("Could not save the tool wheel", exception);
        }
    }

    static boolean equip(Tool tool) {
        var mc = Minecraft.getInstance();
        var player = mc.player;
        if (player == null || mc.gameMode == null || ClientTongs.movementLocked(player)) return false;
        tool = tool.action();
        boolean stowed = false;
        if (tool == Tool.HAND && ClientShowcase.visible(player)) {
            MealNetwork.send(MealNetwork.Action.STOW_SHOWCASE, 0);
            stowed = true;
        }
        int slot = tool.find(player);
        if (tool == Tool.TONGS && slot < -1) {
            if (!ClientTongs.equipped(player)) MealNetwork.send(MealNetwork.Action.EQUIP_TOOL, slot);
            return true;
        }
        if (tool == Tool.HAND && ClientTongs.equipped(player)) {
            MealNetwork.send(MealNetwork.Action.EQUIP_TOOL, 0);
            stowed = true;
        }
        if (slot < 0) return stowed;
        if (slot < 9) {
            player.getInventory().selected = slot;
        } else if (player.containerMenu == player.inventoryMenu && player.containerMenu.getCarried().isEmpty()) {
            mc.gameMode.handleInventoryMouseClick(player.inventoryMenu.containerId, slot,
                    player.getInventory().selected, ClickType.SWAP, player);
        } else return false;
        if (tool != Tool.HAND && ClientTongs.equipped(player)) MealNetwork.send(MealNetwork.Action.EQUIP_TOOL, 0);
        return true;
    }

    private static Tool held(ItemStack stack) {
        for (Tool tool : DEFAULT_ORDER) if (tool.matches(stack)) return tool;
        return Tool.HAND;
    }

    static Tool held(LocalPlayer player) { return ClientTongs.equipped(player) ? Tool.TONGS : held(player.getMainHandItem()); }

    static boolean isTool(ItemStack stack) { return held(stack) != Tool.HAND; }

    static int color(int rgb, float opacity) {
        return (Math.round(((rgb >>> 24) & 255) * Math.clamp(opacity, 0, 1)) << 24) | (rgb & 0xFFFFFF);
    }

    private static void hud(GuiGraphics gui) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.player.isSpectator() || mc.options.hideGui
                || (mc.screen != null && !(mc.screen instanceof ToolWheelScreen))) return;
        int x = gui.guiWidth() - 25;
        int y = gui.guiHeight() - 111;
        gui.drawManaged(() -> {
            MealArt.disc(gui, x, y, 20, 0x70776F5B);
            MealArt.disc(gui, x, y, 18, MealArt.LIGHT);
            MealArt.disc(gui, x, y, 16, CREAM);
        });
        Tool tool = held(mc.player);
        if (ClientShowcase.holdingCrop(mc.player)) {
            for (int index = 0; index < 8; index++) {
                double angle = Math.PI * 2 * index / 8;
                MealArt.disc(gui, x + (int)Math.round(Math.cos(angle) * 8), y + (int)Math.round(Math.sin(angle) * 8),
                        3, 0xFFAAA48D);
            }
            MealArt.disc(gui, x, y, 2, 0xFFAAA48D);
            gui.fill(x - 2, y, x + 3, y + 1, 0xFFAAA48D);
            gui.fill(x, y - 2, x + 1, y + 3, 0xFFAAA48D);
            drawTabKey(gui, mc, x, y);
            return;
        }
        if (tool == Tool.TONGS) {
            gui.blit(Xbgd.id("textures/item/sea_tongs_icon.png"), x - 13, y - 13, 26, 26, 0, 0, 64, 64, 64, 64);
        } else if (tool != Tool.HAND) {
            gui.pose().pushPose();
            gui.pose().translate(x - 12, y - 12, 0);
            gui.pose().scale(1.5f, 1.5f, 1);
            gui.renderItem(mc.player.getMainHandItem(), 0, 0);
            gui.pose().popPose();
        } else {
            MealArt.icon(gui, "wheel/hand", x - 12, y - 12, 24);
        }
        drawTabKey(gui, mc, x, y);
    }

    private static void drawTabKey(GuiGraphics gui, Minecraft mc, int x, int y) {
        var key = KEY.getTranslatedKeyMessage();
        int width = mc.font.width(key) + 10;
        gui.drawManaged(() -> {
            MealArt.roundedPanel(gui, x - width / 2, y + 13, width, 12, 4, 0xFF53493B);
            gui.drawCenteredString(mc.font, key, x, y + 15, MealArt.LIGHT);
        });
    }
}
