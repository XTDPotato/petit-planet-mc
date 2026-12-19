package xbgd;

import java.util.EnumSet;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.phys.Vec3;

final class LobsterCharge extends Goal {
    static final String CLIP = "animation.shore_prawn.charge";
    static final int WARN = 6, RUSH = 9, RECOVER = 11;
    private static final double SPEED = .39;
    private final ShoreCrab mob;
    private ServerPlayer target;
    private Vec3 step;
    private long start, stopped;

    LobsterCharge(ShoreCrab mob) {
        this.mob = mob;
        setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK, Flag.JUMP));
    }

    static boolean applies(ShoreSpecies species) {
        return species != null && switch (species.id) {
            case "shore_true_lobster", "shore_neptune_lobster", "shore_spiny_blind_lobster" -> true;
            default -> false;
        };
    }

    @Override public boolean canUse() {
        if (mob.burrowMotion() || !mob.onGround() && !mob.isInWater()) return false;
        if (!(mob.escapeThreat(3) instanceof ServerPlayer player) || !visible(player)) return false;
        target = player;
        return true;
    }

    private boolean visible(ServerPlayer player) {
        var tongs = ShoreCapture.motion(player);
        return player.level() == mob.level() && !player.isRemoved() && !ShoreKnockdown.active(player)
                && (tongs == null || !tongs.inspecting()) && !NetCapture.inspecting(player) && !Fishing.busy(player)
                && ShoreCapture.startlesShoreLife(player) && mob.hasLineOfSight(player);
    }

    @Override public void start() {
        mob.clearClampScare();
        mob.getNavigation().stop();
        start = mob.level().getGameTime();
        stopped = -1;
        step = null;
        mob.chargeTiming(start, stopped);
    }

    @Override public boolean requiresUpdateEveryTick() { return true; }

    @Override public boolean canContinueToUse() {
        return mob.isAlive() && !mob.burrowMotion() && (step != null || visible(target));
    }

    @Override public void tick() {
        long now = mob.level().getGameTime();
        long elapsed = now - start;
        mob.setXxa(0);
        mob.setZza(0);
        mob.setDeltaMovement(0, mob.getDeltaMovement().y, 0);
        if (stopped >= 0) {
            if (now - stopped >= RECOVER) mob.beginBurrow();
            return;
        }
        // Commit to a straight run at launch, allowing the player to sidestep.
        if (step == null) {
            if (!visible(target)) return;
            Vec3 delta = target.position().subtract(mob.position()).multiply(1, 0, 1);
            float yaw = (float)Math.toDegrees(Math.atan2(-delta.x, delta.z));
            mob.setYRot(yaw);
            mob.setYBodyRot(yaw);
            mob.setYHeadRot(yaw);
            if (elapsed < WARN) return;
            step = delta.normalize().scale(SPEED);
        }
        boolean contact = mob.getBoundingBox().intersects(target.getBoundingBox());
        if (!contact && target.serverLevel() == mob.level()
                && target.serverLevel().isPositionEntityTicking(BlockPos.containing(mob.position().add(step)))) {
            mob.move(MoverType.SELF, step);
            contact = mob.getBoundingBox().intersects(target.getBoundingBox());
            if (!contact && !mob.horizontalCollision && elapsed < WARN + RUSH - 1) return;
        }
        if (contact && visible(target)) ShoreKnockdown.hit(target);
        stopped = now;
        mob.chargeTiming(start, stopped);
    }

    @Override public void stop() {
        mob.chargeTiming(-1, -1);
        target = null;
    }
}
