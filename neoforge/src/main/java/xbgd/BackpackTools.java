package xbgd;

import net.minecraft.server.level.ServerPlayer;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

final class BackpackTools {
    private record Equipped(int bagSlot, int hotbarSlot) {}
    private static final Map<UUID, Equipped> equipped = new HashMap<>();

    static void equip(ServerPlayer player, int slot) {
        if (ParcelActions.busy(player) || player.isSwimming() || player.isFallFlying()) return;
        if (slot == 0 || slot == anchorSlot(player)) {
            clear(player);
            return;
        }
        var entry = Xbgd.backpack(player).get(slot);
        if (entry == null || !entry.stack().is(Xbgd.TONGS.get())) return;
        Showcase.stop(player);
        equipped.put(player.getUUID(), new Equipped(slot, player.getInventory().selected));
        MealNetwork.syncTongs(player, ShoreCapture.motion(player));
    }

    static int anchorSlot(ServerPlayer player) {
        var tool = equipped.get(player.getUUID());
        return tool == null ? 0 : tool.bagSlot();
    }

    static boolean hasTongs(ServerPlayer player) {
        var tool = equipped.get(player.getUUID());
        return tool != null && tool.hotbarSlot() == player.getInventory().selected
                && !player.isSwimming() && !player.isFallFlying();
    }

    static void tick(ServerPlayer player) {
        if (anchorSlot(player) != 0 && (!player.isAlive() || player.isSpectator() || !hasTongs(player))) clear(player);
    }

    static void clear(ServerPlayer player) {
        if (equipped.remove(player.getUUID()) != null) MealNetwork.syncTongs(player, ShoreCapture.motion(player));
    }
}
