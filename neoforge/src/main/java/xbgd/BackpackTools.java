package xbgd;

import net.minecraft.server.level.ServerPlayer;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

final class BackpackTools {
    static final int TONGS_HOLSTER_TICKS = 5;
    private record Equipped(int bagSlot, int hotbarSlot) {}
    private record Switch(int bagSlot, int hotbarSlot, long readyAt, boolean tongs) {}
    private static final Map<UUID, Equipped> equipped = new HashMap<>();
    private static final Map<UUID, Long> holstering = new HashMap<>();
    private static final Map<UUID, Switch> pending = new HashMap<>();

    static void equip(ServerPlayer player, int slot) {
        if (slot == 0) {
            stow(player);
            return;
        }
        if (!canSwitch(player) || slot == anchorSlot(player)) return;
        var entry = Xbgd.backpack(player).get(slot);
        if (entry == null || !entry.stack().is(Xbgd.TONGS.get())) return;
        if (defer(player, slot, true)) return;
        equipped.put(player.getUUID(), new Equipped(slot, player.getInventory().selected));
        MealNetwork.syncTongs(player, ShoreCapture.motion(player));
    }

    static boolean canSwitch(ServerPlayer player) {
        var capture = ShoreCapture.motion(player);
        return player.isAlive() && !player.isSpectator() && !player.isSwimming() && !player.isFallFlying()
                && !ParcelActions.busy(player) && !Fishing.busy(player) && !ShovelGround.busy(player)
                && (capture == null || !capture.released());
    }

    static boolean defer(ServerPlayer player, int slot, boolean tongs) {
        UUID id = player.getUUID();
        clear(player);
        long readyAt = Math.max(holstering.getOrDefault(id, 0L), Showcase.holsterForSwitch(player));
        if (readyAt <= player.level().getGameTime()) {
            pending.remove(id);
            return false;
        }
        pending.put(id, new Switch(slot, player.getInventory().selected, readyAt, tongs));
        return true;
    }

    static void stow(ServerPlayer player) {
        Showcase.stop(player);
        clear(player);
    }

    static void cancelSwitch(ServerPlayer player) { pending.remove(player.getUUID()); }

    static void reset(ServerPlayer player) {
        PickMining.clear(player);
        ShovelGround.clear(player);
        stow(player);
        Showcase.clear(player);
        holstering.remove(player.getUUID());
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
        UUID id = player.getUUID();
        long now = player.level().getGameTime();
        if (holstering.getOrDefault(id, Long.MAX_VALUE) <= now) holstering.remove(id);
        var next = pending.get(id);
        if (next == null) return;
        // A pickup may have started between holstering the old tool and drawing the new one.
        if (ParcelActions.active(player) && next.hotbarSlot() == player.getInventory().selected) return;
        if (!canSwitch(player) || next.hotbarSlot() != player.getInventory().selected) {
            pending.remove(id);
        } else if (now >= next.readyAt()) {
            pending.remove(id);
            if (next.tongs()) equip(player, next.bagSlot());
            else Showcase.start(player, next.bagSlot());
        }
    }

    static void clear(ServerPlayer player) {
        if (equipped.remove(player.getUUID()) != null) {
            holstering.put(player.getUUID(), player.level().getGameTime() + TONGS_HOLSTER_TICKS);
            MealNetwork.syncTongs(player, ShoreCapture.motion(player));
        }
    }
}
