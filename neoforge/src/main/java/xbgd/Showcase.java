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
    private static final TagKey<Item> CROPS = TagKey.create(Registries.ITEM, Xbgd.id("edible_crops"));
    private static final TagKey<Item> FOODS = TagKey.create(Registries.ITEM, Xbgd.id("backpack/food/meals"));
    private record Display(int slot, int heldSlot, ItemStack item, long count, long start, int phase) {}
    private static final Map<UUID, Display> displays = new HashMap<>();

    static void start(ServerPlayer player, int slot) {
        if (ParcelActions.busy(player)) return;
        ItemStack item;
        var meal = MealState.Meal.fromSlot(slot);
        if (meal != null && Xbgd.state(player).count(meal).signum() > 0) {
            item = new ItemStack(meal.item());
        } else if (slot < -1) {
            var entry = Xbgd.backpack(player).get(slot);
            if (entry == null || !(entry.stack().is(Xbgd.SPECIMEN.get()) || isCrop(entry.stack())
                    || entry.stack().is(FOODS))) return;
            item = entry.stack().copy();
        } else {
            return;
        }
        long count = meal != null ? Xbgd.state(player).count(meal).min(java.math.BigInteger.valueOf(Long.MAX_VALUE)).longValue()
                : Xbgd.backpack(player).get(slot).count();
        BackpackTools.clear(player);
        var display = new Display(slot, player.getInventory().selected, item, count, player.level().getGameTime(), 0);
        displays.put(player.getUUID(), display);
        sync(player, display);
    }

    static void stop(ServerPlayer player) {
        var display = displays.get(player.getUUID());
        if (display != null && display.phase != 1) {
            var stowing = new Display(display.slot, display.heldSlot, display.item, display.count,
                    player.level().getGameTime(), 1);
            displays.put(player.getUUID(), stowing);
            sync(player, stowing);
        }
    }

    static void tick(ServerPlayer player) {
        var display = displays.get(player.getUUID());
        if (display == null) return;
        long age = player.level().getGameTime() - display.start;
        if ((display.phase == 1 && age >= STOW_TICKS) || (display.phase == 2 && age >= EAT_TICKS)) {
            displays.remove(player.getUUID());
            if (display.phase == 2 && display.count > 0 && player.isAlive() && !player.isSpectator()
                    && player.getInventory().selected == display.heldSlot) start(player, display.slot);
            return;
        }
        if (display.phase != 0) return;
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
        if (display != null) MealNetwork.trackShowcase(observer, player, display.slot, display.item, display.count, display.start, display.phase);
    }

    static boolean held(ServerPlayer player, int slot) {
        var display = displays.get(player.getUUID());
        return display != null && display.phase == 0 && display.slot == slot;
    }

    static boolean isCrop(ItemStack stack) {
        return stack.is(CROPS) && stack.getRarity() == net.minecraft.world.item.Rarity.COMMON;
    }

    static boolean isFood(ItemStack stack) {
        return stack.is(FOODS);
    }

    static void eat(ServerPlayer player, int slot) {
        if (!held(player, slot)) return;
        var display = displays.get(player.getUUID());
        var eating = new Display(display.slot, display.heldSlot, display.item, display.count,
                player.level().getGameTime(), 2);
        displays.put(player.getUUID(), eating);
        sync(player, eating);
    }

    static void updateCount(ServerPlayer player, int slot, long count) {
        var display = displays.get(player.getUUID());
        if (display == null || display.slot != slot || display.phase != 0) return;
        var updated = new Display(display.slot, display.heldSlot, display.item, count,
                display.start, display.phase);
        displays.put(player.getUUID(), updated);
        sync(player, updated);
    }

    private static void sync(ServerPlayer player, Display display) {
        MealNetwork.syncShowcase(player, display.slot, display.item, display.count, display.start, display.phase);
    }
}
