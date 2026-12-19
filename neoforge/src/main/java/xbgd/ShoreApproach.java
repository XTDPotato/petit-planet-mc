package xbgd;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.resources.ResourceKey;
import net.minecraft.world.phys.Vec3;

import java.util.Map;
import java.util.WeakHashMap;

final class ShoreApproach {
    private record Sample(ResourceKey<Level> dimension, long tick, Vec3 previous, Vec3 current) {}
    private static final Map<Player, Sample> samples = new WeakHashMap<>();

    static void sample(ServerPlayer player) {
        long tick = player.level().getGameTime();
        var dimension = player.level().dimension();
        Vec3 current = player.position();
        var last = samples.get(player);
        boolean continuous = last != null && dimension.equals(last.dimension) && last.tick == tick - 1
                && last.current.distanceToSqr(current) <= 1;
        samples.put(player, new Sample(dimension, tick, continuous ? last.current : current, current));
    }

    static boolean closingToward(Player player, Entity target, double minimumSpeed) {
        var sample = samples.get(player);
        if (sample == null || !sample.dimension.equals(target.level().dimension())
                || target.level().getGameTime() - sample.tick > 1) return false;
        // Hold the target position fixed so its own stroll cannot startle it.
        double before = Math.hypot(sample.previous.x - target.getX(), sample.previous.z - target.getZ());
        double after = Math.hypot(sample.current.x - target.getX(), sample.current.z - target.getZ());
        int bonus = MealBonuses.tier(player, MealBonus.Kind.STEALTH);
        return before - after >= minimumSpeed * (1 + bonus * .35);
    }
}
