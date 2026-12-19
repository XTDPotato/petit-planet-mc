package xbgd;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

final class Showcase {
    static final int DRAW_TICKS = 9;
    static final int STOW_TICKS = 9;
    static final int EAT_TICKS = 12;
    static final int DRAW_PHASE = 0, STOW_PHASE = 1, EAT_PHASE = 2;
    private static final TagKey<Item> CROPS = TagKey.create(Registries.ITEM, Xbgd.id("edible_crops"));
    private static final TagKey<Item> FOODS = TagKey.create(Registries.ITEM, Xbgd.id("backpack/food/meals"));
    private record Display(int slot, int heldSlot, ItemStack item, long count, long start, int phase, float from) {}
    private static final Map<UUID, Display> displays = new HashMap<>();

    static void start(ServerPlayer player, int slot) {
        if (!BackpackTools.canSwitch(player) || held(player, slot)) return;
        ItemStack item;
        var meal = MealState.Meal.fromSlot(slot);
        if (meal != null && Xbgd.state(player).count(meal).signum() > 0) {
            item = new ItemStack(meal.item());
        } else if (slot < -1) {
            var entry = Xbgd.backpack(player).get(slot);
            if (entry == null || !(Museum.habitat(entry.stack()) != null || PlantCatalog.contains(entry.stack()) || isCrop(entry.stack())
                    || entry.stack().is(Xbgd.ROD.get()) || entry.stack().is(Xbgd.NET.get())
                    || entry.stack().is(Xbgd.SHOVEL.get()) || entry.stack().is(Xbgd.PICK.get()) || entry.stack().is(FOODS))) return;
            item = entry.stack().copy();
        } else {
            return;
        }
        long count = meal != null ? Xbgd.state(player).count(meal).min(java.math.BigInteger.valueOf(Long.MAX_VALUE)).longValue()
                : Xbgd.backpack(player).get(slot).count();
        if (BackpackTools.defer(player, slot, false)) return;
        var display = new Display(slot, player.getInventory().selected, item, count,
                player.level().getGameTime(), DRAW_PHASE, 0);
        displays.put(player.getUUID(), display);
        sync(player, display);
    }

    static void stopNonTool(ServerPlayer player) {
        var display = displays.get(player.getUUID());
        if (display != null && display.phase == DRAW_PHASE && !holdingPick(player) && !holdingShovel(player)
                && !holdingRod(player) && !holdingNet(player)) stop(player);
    }

    static void stop(ServerPlayer player) {
        BackpackTools.cancelSwitch(player);
        holsterForSwitch(player);
    }

    static void clear(ServerPlayer player) { displays.remove(player.getUUID()); }

    static long holsterForSwitch(ServerPlayer player) {
        var display = displays.get(player.getUUID());
        if (display == null) return 0;
        if (display.phase == STOW_PHASE) return display.start + STOW_TICKS;
        long now = player.level().getGameTime();
        var stowing = new Display(display.slot, display.heldSlot, display.item, display.count,
                now, STOW_PHASE, amount(display.phase, now - display.start, display.from));
        displays.put(player.getUUID(), stowing);
        sync(player, stowing);
        return now + STOW_TICKS;
    }

    static float amount(int phase, float elapsed, float from) {
        if (phase == EAT_PHASE) return 1;
        if (phase == STOW_PHASE) {
            float t = Math.clamp(elapsed / STOW_TICKS, 0, 1);
            return from * (1 - t * t * (3 - 2 * t));
        }
        float t = Math.clamp(elapsed / DRAW_TICKS, 0, 1);
        if (t == 1) return 1;
        return (float) (1 - Math.exp(-7 * t) * (Math.cos(9 * t) + 7.0 / 9 * Math.sin(9 * t)));
    }

    static void tick(ServerPlayer player) {
        var display = displays.get(player.getUUID());
        if (display == null) return;
        long age = player.level().getGameTime() - display.start;
        if ((display.phase == STOW_PHASE && age >= STOW_TICKS) || (display.phase == EAT_PHASE && age >= EAT_TICKS)) {
            displays.remove(player.getUUID());
            if (display.phase == EAT_PHASE && display.count > 0 && player.isAlive() && !player.isSpectator()
                    && player.getInventory().selected == display.heldSlot) start(player, display.slot);
            return;
        }
        if (display.phase != DRAW_PHASE) return;
        boolean hasItem;
        var meal = MealState.Meal.fromSlot(display.slot);
        if (meal != null) {
            hasItem = Xbgd.state(player).count(meal).signum() > 0;
        } else {
            var entry = Xbgd.backpack(player).get(display.slot);
            hasItem = entry != null && ItemStack.isSameItemSameComponents(display.item, entry.stack());
        }
        if (!player.isAlive() || player.isSpectator() || player.isSwimming() || player.isFallFlying()
                || player.getInventory().selected != display.heldSlot || !hasItem) stop(player);
    }

    static void track(ServerPlayer observer, ServerPlayer player) {
        var display = displays.get(player.getUUID());
        if (display != null) MealNetwork.trackShowcase(observer, player, display.slot, display.item, display.count,
                display.start, display.phase, display.from);
    }

    static boolean held(ServerPlayer player, int slot) {
        var display = displays.get(player.getUUID());
        return display != null && display.phase == DRAW_PHASE && display.slot == slot;
    }

    static int heldSlot(ServerPlayer player) {
        var display = displays.get(player.getUUID());
        return display != null && display.phase == DRAW_PHASE ? display.slot : -1;
    }

    static boolean holdingRod(ServerPlayer player) {
        var display = displays.get(player.getUUID());
        return display != null && display.phase == DRAW_PHASE && display.item.is(Xbgd.ROD.get());
    }

    static boolean holdingNet(ServerPlayer player) {
        var display = displays.get(player.getUUID());
        return display != null && display.phase == DRAW_PHASE && display.item.is(Xbgd.NET.get());
    }

    static boolean holdingShovel(ServerPlayer player) {
        var display = displays.get(player.getUUID());
        return display != null && display.phase == DRAW_PHASE && display.item.is(Xbgd.SHOVEL.get());
    }

    static boolean holdingPick(ServerPlayer player) {
        var display = displays.get(player.getUUID());
        return display != null && display.phase == DRAW_PHASE && display.item.is(Xbgd.PICK.get());
    }

    static boolean isCrop(ItemStack stack) {
        return stack.is(CROPS);
    }

    static boolean isFood(ItemStack stack) {
        return stack.is(FOODS);
    }

    static boolean isEdible(ItemStack stack) {
        return isCrop(stack) || isFood(stack) || MealState.Meal.of(stack) != null;
    }

    static void eat(ServerPlayer player, int slot) {
        if (!held(player, slot)) return;
        var display = displays.get(player.getUUID());
        var eating = new Display(display.slot, display.heldSlot, display.item, display.count,
                player.level().getGameTime(), EAT_PHASE, 1);
        displays.put(player.getUUID(), eating);
        sync(player, eating);
    }

    static void updateCount(ServerPlayer player, int slot, long count) {
        var display = displays.get(player.getUUID());
        if (display == null || display.slot != slot || display.phase != DRAW_PHASE) return;
        var updated = new Display(display.slot, display.heldSlot, display.item, count,
                display.start, display.phase, display.from);
        displays.put(player.getUUID(), updated);
        sync(player, updated);
    }

    private static void sync(ServerPlayer player, Display display) {
        MealNetwork.syncShowcase(player, display.slot, display.item, display.count, display.start, display.phase, display.from);
    }
}
