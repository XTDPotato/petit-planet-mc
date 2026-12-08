package xbgd;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

final class Showcase {
    static final int DRAW_TICKS = 9;
    static final int STOW_TICKS = 9;
    private record Display(int slot, int heldSlot, ItemStack item, long start) {}
    private static final Map<UUID, Display> displays = new HashMap<>();

    static void start(ServerPlayer player, int slot) {
        if (ParcelActions.busy(player)) return;
        ItemStack item;
        if (slot == -1 && Xbgd.state(player).count(MealState.Meal.MUSHROOM_SOUP).signum() > 0) {
            item = new ItemStack(Xbgd.SOUP.get());
        } else if (slot < -1) {
            var entry = Xbgd.backpack(player).get(slot);
            if (entry == null || !entry.stack().is(Xbgd.SPECIMEN.get())) return;
            item = entry.stack().copy();
        } else {
            return;
        }
        var display = new Display(slot, player.getInventory().selected, item, player.level().getGameTime());
        displays.put(player.getUUID(), display);
        MealNetwork.syncShowcase(player, display.item, display.start, false);
    }

    static void stop(ServerPlayer player) {
        var display = displays.remove(player.getUUID());
        if (display != null) MealNetwork.syncShowcase(player, display.item, player.level().getGameTime(), true);
    }

    static void tick(ServerPlayer player) {
        var display = displays.get(player.getUUID());
        if (display == null) return;
        boolean hasItem;
        if (display.slot == -1) {
            hasItem = Xbgd.state(player).count(MealState.Meal.MUSHROOM_SOUP).signum() > 0;
        } else {
            var entry = Xbgd.backpack(player).get(display.slot);
            hasItem = entry != null && ItemStack.isSameItemSameComponents(display.item, entry.stack());
        }
        if (!player.isAlive() || player.isSpectator() || player.isSwimming() || player.isFallFlying()
                || player.getInventory().selected != display.heldSlot || !hasItem) stop(player);
    }

    static void track(ServerPlayer observer, ServerPlayer player) {
        var display = displays.get(player.getUUID());
        if (display != null) MealNetwork.trackShowcase(observer, player, display.item, display.start);
    }
}
