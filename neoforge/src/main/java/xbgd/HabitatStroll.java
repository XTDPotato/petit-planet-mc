package xbgd;

import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.level.pathfinder.Path;

/** Short walks that keep running even after the vanilla inactivity timer expires. */
final class HabitatStroll extends Goal {
    private final ShoreCrab mob;
    private final double pace;
    private BlockPos home;
    private Path path;
    private int nextWalk, deadline;

    HabitatStroll(ShoreCrab mob, double pace) {
        this.mob = mob;
        this.pace = pace;
        nextWalk = 24 + mob.getRandom().nextInt(16);
        setFlags(EnumSet.of(Flag.MOVE));
    }

    @Override public boolean canUse() {
        if (mob.tickCount < nextWalk || mob.isPassenger() || mob.isVehicle()
                || !mob.onGround() && !mob.isInWater()) return false;
        var random = mob.getRandom();
        nextWalk = mob.tickCount + 12 + random.nextInt(12);
        var origin = mob.blockPosition();
        // Stay near the original patch of ground, but settle again after a long escape.
        if (home == null || home.distSqr(origin) > 81) home = origin;
        double angle = random.nextDouble() * Math.TAU;
        int searches = 0;
        for (int i = 0; i < 10; i++, angle += 2.4) {
            // Try adjacent tiles last so small enclosures still have usable paths.
            int radius = i >= 6 ? 1 : 2 + random.nextInt(pace < .5 ? 2 : 4);
            var column = origin.offset((int)Math.round(radius * Math.cos(angle)), 0,
                    (int)Math.round(radius * Math.sin(angle)));
            if (home.distSqr(column) > 49 || !mob.level().hasChunkAt(column)
                    || !mob.level().getWorldBorder().isWithinBounds(column)) continue;
            BlockPos target = footing(column);
            if (target == null) continue;
            path = mob.getNavigation().createPath(target, 0);
            if (path != null && path.canReach() && !path.isDone()) return true;
            if (++searches == 2) break;
        }
        return false;
    }

    private BlockPos footing(BlockPos column) {
        var level = mob.level();
        for (int dy = 1; dy >= -1; dy--) {
            var feet = column.above(dy);
            var floor = feet.below();
            if (level.getBlockState(floor).isFaceSturdy(level, floor, Direction.UP)
                    && level.getFluidState(feet).isEmpty()
                    && level.getBlockState(feet).getCollisionShape(level, feet).isEmpty()) return feet;
        }
        return null;
    }

    @Override public void start() {
        deadline = mob.tickCount + (pace < .5 ? 180 : 90);
        mob.getNavigation().moveTo(path, pace);
    }

    @Override public boolean canContinueToUse() {
        return mob.tickCount < deadline && !mob.getNavigation().isDone() && !mob.isPassenger() && !mob.isVehicle();
    }

    @Override public void stop() {
        mob.getNavigation().stop();
        path = null;
        nextWalk = mob.tickCount + 16 + mob.getRandom().nextInt(30);
    }
}
