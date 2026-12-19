package xbgd;

import net.minecraft.core.BlockPos;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.Vec3;

import java.util.EnumSet;

final class UrchinRoll extends Goal {
    static final int STARTLE_TICKS = 6;
    static final int DURATION_TICKS = STARTLE_TICKS + 60;
    private static final float[] TURNS = {0, 30, -30, 60, -60};
    private static final double SPEED = .035;

    private final ShoreCrab urchin;
    private float awayYaw;
    private long retryAt;

    UrchinRoll(ShoreCrab urchin) {
        this.urchin = urchin;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK));
    }

    @Override public boolean canUse() {
        if (urchin.level().getGameTime() < retryAt || !urchin.onGround() && !urchin.isInWater()) return false;
        Player player = urchin.escapeThreat(2.1);
        if (player == null) return false;
        Vec3 away = urchin.position().subtract(player.position());
        awayYaw = away.horizontalDistanceSqr() < 1e-4 ? player.getYRot()
                : (float) Math.toDegrees(Math.atan2(-away.x, away.z));
        return true;
    }

    @Override public void start() {
        urchin.getNavigation().stop();
        urchin.clearClampScare();
        urchin.setUrchinRolling(true);
    }

    @Override public boolean canContinueToUse() {
        return urchin.urchinRollAge(0) < DURATION_TICKS;
    }

    @Override public boolean requiresUpdateEveryTick() { return true; }

    @Override public void tick() {
        urchin.setXxa(0);
        urchin.setZza(0);
        double vy = urchin.getDeltaMovement().y;
        urchin.setDeltaMovement(0, vy, 0);
        float age = urchin.urchinRollAge(0);
        if (age < STARTLE_TICKS || age >= DURATION_TICKS) return;
        if (!urchin.onGround() && !urchin.isInWater()) return;

        float time = (age - STARTLE_TICKS) / (DURATION_TICKS - STARTLE_TICKS);
        double pace = SPEED * Math.min(1, Math.min(.38 + time * 7, .45 + (1 - time) * 6));
        for (float turn : TURNS) {
            float yaw = awayYaw + turn;
            var movement = Vec3.directionFromRotation(0, yaw).scale(pace);
            if (!clear(movement)) continue;
            urchin.setYRot(yaw);
            urchin.setYBodyRot(Mth.approachDegrees(urchin.yBodyRot, yaw, 12));
            urchin.setYHeadRot(yaw);
            urchin.setDeltaMovement(movement.x, vy, movement.z);
            break;
        }
    }

    private boolean clear(Vec3 movement) {
        var world = urchin.level();
        var next = BlockPos.containing(urchin.position().add(movement));
        if (!world.hasChunkAt(next)) return false;
        var moved = urchin.getBoundingBox().move(movement);
        if (!world.noCollision(urchin, moved)) return false;
        boolean wet = !world.getFluidState(next).isEmpty();
        return urchin.isInWater() ? wet : !wet
                && world.getBlockCollisions(urchin, moved.move(0, -.15, 0)).iterator().hasNext();
    }

    @Override public void stop() {
        urchin.setUrchinRolling(false);
        retryAt = urchin.level().getGameTime() + 16;
    }
}
