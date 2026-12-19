package xbgd;

import net.minecraft.Util;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.CustomizeGuiOverlayEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.gui.VanillaGuiLayers;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;

import java.util.ArrayList;
import java.util.List;

final class ClientPrecisionPlanting {
    enum Mode { DIG, SEED, WATER }
    record Material(int slot, ItemStack stack, int count) {
        int cropFamily() {
            int family = CropCompatibility.nativeSeedFamily(stack);
            return family >= 0 ? family : CropCompatibility.externalSeedFamily(stack);
        }
    }
    record SeedInHand(ItemStack stack, float raised) {}

    private static final List<CropFertilizer> FERTILIZER_SLOTS =
            List.of(CropFertilizer.ROOT, CropFertilizer.QUALITY, CropFertilizer.YIELD);
    private static final long LOWER_SEED_MS = 80, RAISE_SEED_MS = 180;
    private static AbstractClientPlayer owner;
    private static CameraType previous;
    private static boolean pointer, openedInventory;
    private static Mode mode = Mode.DIG;
    private static int selection, page;
    private static long modeToastAt;
    private static ItemStack toastSeed = ItemStack.EMPTY;
    private static long lastWork;
    private static long waterRequestUntil;
    private static ItemStack heldSeed = ItemStack.EMPTY, previousSeed = ItemStack.EMPTY;
    private static long seedChangedAt;
    private static float seedStartHeight;

    static void register(IEventBus modBus) {
        var precisionLayer = Xbgd.id("precision_hud");
        modBus.addListener((RegisterGuiLayersEvent event) -> event.registerBelow(VanillaGuiLayers.CHAT, precisionLayer, (gui, delta) -> {
            var mc = Minecraft.getInstance();
            if (active() && mc.screen == null && !mc.options.hideGui) PrecisionHud.render(gui);
        }));
        var bus = NeoForge.EVENT_BUS;
        bus.addListener((ClientTickEvent.Post event) -> tick());
        bus.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> exit());
        bus.addListener(EventPriority.HIGHEST, (InputEvent.InteractionKeyMappingTriggered event) -> {
            var mc = Minecraft.getInstance();
            if (!active() || mc.screen != null || (!event.isAttack() && !event.isUseItem())) return;
            event.setSwingHand(false);
            event.setCanceled(true);
            if (event.isUseItem() && !pointer && !ClientShovel.active(mc.player)) {
                var hit = PrecisionPlanting.hit(mc.player);
                if (hit.getType() == net.minecraft.world.phys.HitResult.Type.BLOCK
                        && SeasonCrop.ripe(mc.level.getBlockState(hit.getBlockPos()))) {
                    MealNetwork.send(MealNetwork.Action.SHOVEL_WORK, PrecisionPlanting.HARVEST_REQUEST);
                }
            }
            if (event.isAttack() && !pointer && !ClientShovel.active(mc.player)
                    && Util.getMillis() - lastWork >= 180) {
                var material = selected();
                if (mode == Mode.DIG || material != null) {
                    lastWork = Util.getMillis();
                    int offset = mode == Mode.SEED ? PrecisionPlanting.INVENTORY_SLOTS : 0;
                    MealNetwork.send(MealNetwork.Action.SHOVEL_WORK, material != null ? offset + material.slot() + 1 : 0);
                }
            }
        });
        bus.addListener((InputEvent.MouseScrollingEvent event) -> {
            if (active() && Minecraft.getInstance().screen == null && event.getScrollDeltaY() != 0) {
                scroll(event.getScrollDeltaY() > 0 ? -1 : 1);
                event.setCanceled(true);
            }
        });
        bus.addListener(EventPriority.HIGH, (InputEvent.MouseButton.Pre event) -> {
            if (!active() || !pointer || Minecraft.getInstance().screen != null) return;
            if (event.getButton() == GLFW.GLFW_MOUSE_BUTTON_LEFT && event.getAction() == GLFW.GLFW_PRESS)
                PrecisionHud.click();
            event.setCanceled(true);
        });
        bus.addListener((RenderGuiLayerEvent.Pre event) -> {
            if (!active() || Minecraft.getInstance().screen != null) return;
            var name = event.getName();
            if (name.getNamespace().equals(Xbgd.ID) && !name.equals(precisionLayer)
                    || name.getNamespace().equals("minecraft")
                    && !List.of("chat", "subtitle_overlay", "title", "overlay_message").contains(name.getPath()))
                event.setCanceled(true);
        });
        bus.addListener((CustomizeGuiOverlayEvent.Chat event) -> {
            var mc = Minecraft.getInstance();
            if (!active() || mc.screen != null) return;
            int offset = Math.max(0, event.getPosY() - PrecisionHud.chatBottom(event.getGuiGraphics()));
            // NeoForge divides the position delta by chat scale before translating the pose.
            event.setPosY(event.getPosY() - (int) Math.ceil(offset * mc.gui.getChat().getScale()));
        });
    }

    static boolean active() { return owner != null; }
    static boolean pointerOpen() { return active() && pointer; }
    static boolean posing(AbstractClientPlayer player) { return owner == player && equipped(player); }
    static Mode mode() { return mode; }
    static int selection(Material[] slots) {
        if (mode == Mode.WATER) return slots[selection] == null ? 0 : selection;
        if (mode == Mode.DIG) return 0;
        for (int i = Math.min(selection, slots.length) - 1; i >= 0; i--) {
            if (slots[i] != null) return i;
        }
        return -1;
    }
    static int slotCount() { return mode == Mode.WATER ? 1 + FERTILIZER_SLOTS.size() : 7; }
    static boolean digging() { return !active() || mode == Mode.DIG; }
    static long modeToastAge() { return Util.getMillis() - modeToastAt; }

    static boolean equipped(AbstractClientPlayer player) {
        return ClientShowcase.holdingShovel(player)
                || !ClientShowcase.visible(player) && player.getMainHandItem().is(Xbgd.SHOVEL.get());
    }

    private static void enter(Minecraft mc) {
        owner = mc.player;
        previous = mc.options.getCameraType();
        mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
        selectMode(Mode.DIG);
        modeToastAt = Util.getMillis();
        lastWork = 0;
    }

    static void exit() {
        waterRequestUntil = 0;
        if (!active()) return;
        var mc = Minecraft.getInstance();
        owner = null;
        heldSeed = previousSeed = ItemStack.EMPTY;
        toastSeed = ItemStack.EMPTY;
        mc.options.setCameraType(previous);
        pointer(false);
        openedInventory = false;
    }

    private static void pointer(boolean show) {
        if (show == pointer) return;
        var mc = Minecraft.getInstance();
        pointer = show;
        if (show) mc.mouseHandler.releaseMouse();
        else if (mc.screen == null && mc.player != null && !mc.mouseHandler.isMouseGrabbed()) mc.mouseHandler.grabMouse();
    }

    static void wheelSelection(ToolWheel.Tool tool) {
        // The server may first play a holster animation before confirming the shovel.
        waterRequestUntil = tool == ToolWheel.Tool.WATER ? Util.getMillis() + 3000 : 0;
        if (tool == ToolWheel.Tool.SHOVEL && active() && mode == Mode.WATER) selectMode(Mode.DIG);
    }

    private static void tick() {
        var mc = Minecraft.getInstance();
        if (!active() && waterRequestUntil == 0) return;
        if (mc.player == null || !mc.player.isAlive() || mc.player.isSpectator()
                || ClientFishing.active() || ClientCatchInspection.active() || ClientPlacement.active()
                || active() && mc.player != owner) {
            exit();
            return;
        }
        if (waterRequestUntil != 0) {
            if (Util.getMillis() > waterRequestUntil || mc.screen != null && !(mc.screen instanceof ToolWheelScreen)) {
                waterRequestUntil = 0;
            } else if (equipped(mc.player)) {
                waterRequestUntil = 0;
                if (!active()) enter(mc);
                selectMode(Mode.WATER);
                select(0);
            }
        }
        if (!active()) return;
        if (!equipped(owner) && !ClientShowcase.selectedItem(owner).is(Xbgd.SHOVEL.get())) {
            exit();
            return;
        }
        if (mc.screen == null) {
            openedInventory = false;
            var handle = mc.getWindow().getWindow();
            pointer(mc.isWindowActive() && (GLFW.glfwGetKey(handle, GLFW.GLFW_KEY_LEFT_ALT) == GLFW.GLFW_PRESS
                    || GLFW.glfwGetKey(handle, GLFW.GLFW_KEY_RIGHT_ALT) == GLFW.GLFW_PRESS));
        } else if (!(mc.screen instanceof ToolWheelScreen || mc.screen instanceof ChatScreen) && !openedInventory) exit();
        if (mc.screen == null && !pointer && mc.options.keyUse.isDown()
                && owner instanceof net.minecraft.client.player.LocalPlayer player && player.input.forwardImpulse > 0)
            owner.setSprinting(true);
        if (mode == Mode.WATER && selection != 0) selection = selection(waterMaterials());
        refreshSeedInHand();
    }

    static boolean key(int key, int action) {
        var mc = Minecraft.getInstance();
        if (mc.screen != null || mc.player == null) return false;
        if (!active()) {
            if (key != GLFW.GLFW_KEY_T || action != GLFW.GLFW_PRESS || !equipped(mc.player)
                    || !mc.player.isAlive() || mc.player.isSpectator() || ClientFishing.active()
                    || ClientCatchInspection.active() || ClientPlacement.active()) return false;
            enter(mc);
            return true;
        }
        if (key == GLFW.GLFW_KEY_LEFT_ALT || key == GLFW.GLFW_KEY_RIGHT_ALT) {
            if (action == GLFW.GLFW_PRESS) pointer(true);
            return true;
        }
        if (key != GLFW.GLFW_KEY_T && key != GLFW.GLFW_KEY_ESCAPE && key != GLFW.GLFW_KEY_E
                && !(key >= GLFW.GLFW_KEY_1 && key <= GLFW.GLFW_KEY_9)) return false;
        if (action != GLFW.GLFW_PRESS) return true;
        if (ClientShovel.active(mc.player)) return true;
        switch (key) {
            case GLFW.GLFW_KEY_T, GLFW.GLFW_KEY_ESCAPE -> exit();
            case GLFW.GLFW_KEY_E -> inventory();
            case GLFW.GLFW_KEY_1, GLFW.GLFW_KEY_2, GLFW.GLFW_KEY_3 -> selectMode(Mode.values()[key - GLFW.GLFW_KEY_1]);
        }
        return true;
    }

    static void inventory() {
        var mc = Minecraft.getInstance();
        openedInventory = true;
        pointer(false);
        mc.setScreen(new InventoryScreen(mc.player));
    }

    static void selectMode(Mode next) {
        if (mode == next) return;
        mode = next;
        selection = next == Mode.SEED ? 1 : 0;
        page = 0;
        modeToastAt = Util.getMillis();
        refreshSeedInHand();
    }

    static void select(int slot) {
        if (mode == Mode.WATER) {
            if (slot == 0 || slot > 0 && slot < slotCount() && waterMaterials()[slot] != null) selection = slot;
            return;
        }
        if (slot == 0) selectMode(Mode.DIG);
        else if (slot > 0 && slot <= shown().size()) {
            if (mode == Mode.DIG) selectMode(Mode.SEED);
            selection = slot;
            refreshSeedInHand();
        }
    }

    private static List<Material> materials() {
        var items = new ArrayList<Material>();
        var inventory = Minecraft.getInstance().player.getInventory();
        for (int slot = 0; slot < 36; slot++) {
            var stack = inventory.getItem(slot);
            if (!PrecisionPlanting.seed(stack)) continue;
            int match = -1;
            for (int i = 0; i < items.size(); i++) {
                if (ItemStack.isSameItemSameComponents(items.get(i).stack(), stack)) {
                    match = i;
                    break;
                }
            }
            if (match < 0) items.add(new Material(slot, stack, stack.getCount()));
            else {
                var previous = items.get(match);
                items.set(match, new Material(previous.slot(), previous.stack(), previous.count() + stack.getCount()));
            }
        }
        return items;
    }

    static List<Material> shown() {
        var items = materials();
        int pageSize = mode == Mode.SEED ? slotCount() : slotCount() - 1;
        int from = Math.min(page, Math.max(0, (items.size() - 1) / pageSize)) * pageSize;
        return items.subList(from, Math.min(items.size(), from + pageSize));
    }

    private static Material[] waterMaterials() {
        var slots = new Material[1 + FERTILIZER_SLOTS.size()];
        var inventory = Minecraft.getInstance().player.getInventory();
        for (int index = 0; index < PrecisionPlanting.INVENTORY_SLOTS; index++) {
            var stack = inventory.getItem(index);
            if (stack.isEmpty()) continue;
            int slot = stack.is(Items.WATER_BUCKET) ? 0 : FERTILIZER_SLOTS.indexOf(CropFertilizer.of(stack)) + 1;
            if (slot == 0 && !stack.is(Items.WATER_BUCKET)) continue;
            var current = slots[slot];
            slots[slot] = current == null ? new Material(index, stack, stack.getCount())
                    : new Material(current.slot(), current.stack(), current.count() + stack.getCount());
        }
        return slots;
    }

    static Material[] visibleMaterials() {
        if (mode == Mode.WATER) return waterMaterials();
        var slots = new Material[slotCount()];
        var items = shown();
        int first = mode == Mode.DIG ? 1 : 0;
        for (int i = 0; i < items.size(); i++) slots[i + first] = items.get(i);
        return slots;
    }

    static Material selected() {
        if (mode == Mode.WATER) {
            var slots = waterMaterials();
            var material = slots[selection];
            return material == null ? slots[0] : material;
        }
        if (mode == Mode.DIG) return null;
        var list = shown();
        return list.isEmpty() ? null : list.get(Math.min(selection, list.size()) - 1);
    }

    private static void refreshSeedInHand() {
        var material = active() && mode == Mode.SEED ? selected() : null;
        var selectedSeed = material == null ? ItemStack.EMPTY : material.stack();
        if (!ItemStack.isSameItemSameComponents(toastSeed, selectedSeed)) {
            toastSeed = selectedSeed.copyWithCount(1);
            if (mode == Mode.SEED) modeToastAt = Util.getMillis();
        }
        int family = material == null ? -1 : material.cropFamily();
        var next = family >= 0 ? SeasonCrop.seeds(family) : selectedSeed.copyWithCount(1);
        if (ItemStack.isSameItemSameComponents(heldSeed, next)) return;
        long now = Util.getMillis();
        var current = sampleSeed(now);
        seedStartHeight = current.raised();
        previousSeed = next.isEmpty() || seedStartHeight <= 0
                || ItemStack.isSameItemSameComponents(current.stack(), next) ? ItemStack.EMPTY : current.stack();
        if (previousSeed.isEmpty() && !ItemStack.isSameItemSameComponents(current.stack(), next))
            seedStartHeight = 0;
        heldSeed = next;
        seedChangedAt = now;
    }

    static SeedInHand seedInHand() {
        return sampleSeed(Util.getMillis());
    }

    private static SeedInHand sampleSeed(long now) {
        if (heldSeed.isEmpty()) return new SeedInHand(ItemStack.EMPTY, 0);
        long elapsed = now - seedChangedAt;
        float start = seedStartHeight;
        if (!previousSeed.isEmpty()) {
            long lowerMs = Math.max(1, Math.round(LOWER_SEED_MS * start));
            if (elapsed < lowerMs)
                return new SeedInHand(previousSeed, start * (1 - MealArt.smooth(elapsed / (float) lowerMs)));
            elapsed -= lowerMs;
            start = 0;
        }
        long raiseMs = Math.max(1, Math.round(RAISE_SEED_MS * (1 - start)));
        return new SeedInHand(heldSeed, start + (1 - start) * MealArt.smooth(elapsed / (float) raiseMs));
    }

    static void scroll(int step) {
        if (mode == Mode.WATER) {
            var slots = waterMaterials();
            int next = selection > 0 && slots[selection] != null ? selection : 0;
            do {
                next = Math.floorMod(next + step, slots.length);
            } while (next != 0 && slots[next] == null);
            selection = next;
            return;
        }
        var items = materials();
        if (items.isEmpty()) return;
        int pageSize = slotCount();
        int index;
        if (mode == Mode.DIG) {
            index = step > 0 ? 0 : items.size() - 1;
            selectMode(Mode.SEED);
        } else {
            int first = Math.min(page, (items.size() - 1) / pageSize) * pageSize;
            int current = first + Math.min(selection, items.size() - first) - 1;
            index = Math.floorMod(current + step, items.size());
        }
        page = index / pageSize;
        selection = index % pageSize + 1;
        refreshSeedInHand();
    }
}
