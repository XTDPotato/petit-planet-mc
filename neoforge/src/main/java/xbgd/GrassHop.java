package xbgd;

import java.util.ArrayList;
import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.Vec3;

final class GrassHop extends Goal {
    static final int DURATION = 15;
    private final ShoreCrab insect;
    private BlockPos previous;
    private BlockPos landing;
    private Vec3 takeoff;
    private long retry;
    private int ticks;

    GrassHop(ShoreCrab insect) {
        this.insect = insect;
        setFlags(EnumSet.of(Flag.MOVE, Flag.JUMP));
    }

    @Override public boolean canUse() {
        var level = insect.level();
        if (!insect.onGround() || level.getGameTime() < retry) return false;
        retry = level.getGameTime() + 15;
        var center = insect.blockPosition();
        var candidates = new ArrayList<BlockPos>();
        for (var pos : BlockPos.betweenClosed(center.offset(-4, -1, -4), center.offset(4, 1, 4))) {
            double dist = Vec3.atBottomCenterOf(pos).distanceToSqr(insect.position());
            if (!level.hasChunkAt(pos) || dist < .8 || dist > 18
                    || !level.getBlockState(pos).is(GrassClump.BLOCK.get())) continue;
            candidates.add(pos.immutable());
        }
        candidates.sort(java.util.Comparator.comparingDouble(pos ->
                pos.equals(previous) ? -1 : pos.distSqr(center)));
        for (var pos : candidates) {
            Vec3 start = insect.position();
            boolean clear = true;
            for (int i = 1; i <= DURATION; i++) {
                var step = arc(start, Vec3.atBottomCenterOf(pos), i / (double) DURATION).subtract(start);
                if (!level.noCollision(insect, insect.getBoundingBox().move(step))) {
                    clear = false;
                    break;
                }
            }
            if (clear) {
                landing = pos;
                return true;
            }
        }
        return false;
    }

    static Vec3 arc(Vec3 start, Vec3 end, double t) {
        return start.lerp(end, t).add(0, 4 * 1.05 * t * (1 - t), 0);
    }

    @Override public void start() {
        insect.getNavigation().stop();
        takeoff = insect.position();
        var direction = Vec3.atBottomCenterOf(landing).subtract(takeoff);
        insect.setYRot((float) (Mth.atan2(-direction.x, direction.z) * Mth.RAD_TO_DEG));
        insect.setYBodyRot(insect.getYRot());
        insect.setNoGravity(true);
        insect.grassHop(true);
        ticks = 0;
    }

    @Override public boolean canContinueToUse() { return ticks < DURATION; }
    @Override public boolean requiresUpdateEveryTick() { return true; }

    @Override public void tick() {
        var next = arc(takeoff, Vec3.atBottomCenterOf(landing), ++ticks / (double) DURATION);
        insect.setDeltaMovement(Vec3.ZERO);
        insect.move(MoverType.SELF, next.subtract(insect.position()));
        if (insect.distanceToSqr(next) > .01) ticks = DURATION;
    }

    @Override public void stop() {
        previous = BlockPos.containing(takeoff);
        insect.setNoGravity(false);
        insect.grassHop(false);
        retry = insect.level().getGameTime() + 36 + insect.getRandom().nextInt(35);
    }
}
