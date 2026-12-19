package xbgd;

import net.minecraft.world.entity.player.Player;

final class PickupRange {
    static final int MIN = 5, MAX = 20, DEFAULT = 20;
    private static final String KEY = "xbgd_pickup_tenths";

    static void set(Player player, int tenths) {
        player.getPersistentData().putInt(KEY, Math.clamp(tenths, MIN, MAX));
    }

    static double radius(Player player) {
        var data = player.getPersistentData();
        return (data.contains(KEY) ? Math.clamp(data.getInt(KEY), MIN, MAX) : DEFAULT) / 10.0;
    }
}
