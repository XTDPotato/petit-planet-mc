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
        FISHING("fishing_rod"), AXE("planet_pick"), TONGS("sea_tongs"), NET("insect_net"),
        WATER, SHOVEL("planet_shovel"), ROLLER, EMPTY, HAND;

        private final String itemIcon;

        Tool() { this(null); }

        Tool(String itemIcon) { this.itemIcon = itemIcon; }

        Tool visible(LocalPlayer player) {
            return this == HAND || this == EMPTY || find(player) != -1 ? this : EMPTY;
        }

        String icon() { return name().toLowerCase(Locale.ROOT); }

        void drawWheelIcon(GuiGraphics gui, int x, int y, int size) {
            MealArt.icon(gui, "wheel/" + icon(), x, y, size);
        }

        void drawHudIcon(GuiGraphics gui, int x, int y, int size) {
            if (itemIcon != null && MealArt.drawItemIcon(gui, itemIcon, x, y, size)) return;
            if (this == WATER || this == ROLLER) {
                MealArt.icon(gui, "tool_hud/" + icon(), x, y, size);
            } else {
                drawWheelIcon(gui, x, y, size);
            }
        }

        Component label(ItemStack stack) {
            return this == WATER || stack.isEmpty() ? Component.translatable("wheel.xbgd." + icon()) : stack.getHoverName();
        }

        boolean matches(ItemStack stack) {
            if (stack.isEmpty()) return this == HAND;
            return switch (this) {
                case FISHING -> stack.is(Xbgd.ROD.get());
                case AXE -> stack.is(Xbgd.PICK.get()) || stack.getItem() instanceof AxeItem;
                case TONGS -> stack.is(Xbgd.TONGS.get());
                case NET -> stack.is(Xbgd.NET.get());
                case SHOVEL -> stack.is(Xbgd.SHOVEL.get()) || stack.getItem() instanceof ShovelItem;
                default -> false;
            };
        }

        int find(LocalPlayer player) {
            if (this == EMPTY) return -1;
            // Watering uses the precision shovel, never a vanilla shovel or the consumable water bucket.
            if (this == WATER) {
                for (var entry : MealNetwork.clientBackpack.entries())
                    if (entry.stack().is(Xbgd.SHOVEL.get())) return entry.slot();
                return player.getInventory().findSlotMatchingItem(Xbgd.SHOVEL.get().getDefaultInstance());
            }
            if (this == TONGS) {
                if (ClientTongs.equipped(player)) return ClientTongs.equippedSlot(player);
                for (var entry : MealNetwork.clientBackpack.entries()) {
                    if (matches(entry.stack())) return entry.slot();
                }
                return -1;
            }
            var inventory = player.getInventory();
            if (this == FISHING || this == NET || this == SHOVEL || this == AXE) {
                for (var entry : MealNetwork.clientBackpack.entries())
                    if (matches(entry.stack())) return entry.slot();
            }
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
                || !mc.player.isAlive() || ClientCatchInspection.active() || ClientTongs.movementLocked(mc.player)
                || ClientShovel.active(mc.player) || ClientPick.active(mc.player)) return;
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
        if (player == null || mc.gameMode == null || ClientCatchInspection.active() || ClientTongs.movementLocked(player)) return false;
        if (tool == Tool.EMPTY) return true; // Close the wheel without changing the selection.
        if (!equipSlot(mc, player, tool, tool.find(player))) return false;
        ClientPrecisionPlanting.wheelSelection(tool);
        return true;
    }

    private static boolean equipSlot(Minecraft mc, LocalPlayer player, Tool tool, int slot) {
        if (slot < -1) {
            MealNetwork.send(tool == Tool.TONGS ? MealNetwork.Action.EQUIP_TOOL : MealNetwork.Action.SHOWCASE, slot);
            return true;
        }
        if (tool == Tool.HAND) {
            MealNetwork.send(MealNetwork.Action.EQUIP_TOOL, 0);
            if (slot < 0) return true;
        }
        if (slot < 0) return false;
        if (slot < 9) {
            player.getInventory().selected = slot;
        } else if (player.containerMenu == player.inventoryMenu && player.containerMenu.getCarried().isEmpty()) {
            mc.gameMode.handleInventoryMouseClick(player.inventoryMenu.containerId, slot,
                    player.getInventory().selected, ClickType.SWAP, player);
        } else return false;
        if (tool != Tool.HAND) MealNetwork.send(MealNetwork.Action.EQUIP_TOOL, 0);
        return true;
    }

    private static Tool held(ItemStack stack) {
        for (Tool tool : DEFAULT_ORDER) if (tool.matches(stack)) return tool;
        return Tool.HAND;
    }

    static Tool held(LocalPlayer player) {
        if (ClientPrecisionPlanting.active() && ClientPrecisionPlanting.mode() == ClientPrecisionPlanting.Mode.WATER)
            return Tool.WATER;
        var selected = held(ClientShowcase.selectedItem(player));
        if (selected != Tool.HAND) return selected;
        return ClientTongs.equipped(player) ? Tool.TONGS : held(player.getMainHandItem());
    }

    static boolean isTool(ItemStack stack) { return held(stack) != Tool.HAND; }

    static int color(int rgb, float opacity) {
        return (Math.round(((rgb >>> 24) & 255) * Math.clamp(opacity, 0, 1)) << 24) | (rgb & 0xFFFFFF);
    }

    static int actionX(GuiGraphics gui) {
        return gui.guiWidth() - 25;
    }

    static int actionRowY(GuiGraphics gui) {
        boolean nearHotbar = gui.guiWidth() - 96 <= gui.guiWidth() / 2 + 92;
        return gui.guiHeight() - (nearHotbar ? 78 : 29);
    }

    private static void hud(GuiGraphics gui) {
        if(ClientFishing.active())return;
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.player.isSpectator() || mc.options.hideGui
                || (mc.screen != null && !(mc.screen instanceof ToolWheelScreen))) return;
        int x = actionX(gui);
        int y = actionRowY(gui);
        gui.drawManaged(() -> drawBadge(gui, x, y));
        Tool tool = held(mc.player);
        if (ClientShowcase.holdingEdible(mc.player)) {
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
        int size = tool == Tool.HAND ? 24 : 30;
        tool.drawHudIcon(gui, x - size / 2, y - size / 2, size);
        drawTabKey(gui, mc, x, y);
    }

    static void drawBadge(GuiGraphics gui, int x, int y) {
        MealArt.disc(gui, x, y, 20, 0x70776F5B);
        MealArt.disc(gui, x, y, 18, MealArt.LIGHT);
        MealArt.disc(gui, x, y, 16, CREAM);
    }

    static void drawTabKey(GuiGraphics gui, Minecraft mc, int x, int y) {
        var key = KEY.getTranslatedKeyMessage();
        int width = mc.font.width(key) + 10;
        gui.drawManaged(() -> {
            MealArt.roundedPanel(gui, x - width / 2, y + 13, width, 12, 4, 0xFF53493B);
            gui.drawCenteredString(mc.font, key, x, y + 15, MealArt.LIGHT);
        });
    }
}
