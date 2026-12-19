package xbgd;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.projectile.ItemSupplier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;

final class FlyingMeteor extends Entity implements ItemSupplier {
    static final int FLIGHT_TICKS = 180;
    private int flightTicks;
    private final Vec3[] trail = new Vec3[13];
    private int samples;

    Vec3 previous(int ticks) {
        return samples <= ticks ? position() : trail[(samples - 1 - ticks) % trail.length];
    }

    int samples() { return Math.min(samples, trail.length); }

    FlyingMeteor(EntityType<? extends FlyingMeteor> type, Level level) { super(type, level); }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {}

    @Override protected void readAdditionalSaveData(CompoundTag tag) { flightTicks = tag.getInt("FlightTicks"); }

    @Override protected void addAdditionalSaveData(CompoundTag tag) { tag.putInt("FlightTicks", flightTicks); }

    @Override public ItemStack getItem() { return Xbgd.FLYING_STAR.get().getDefaultInstance(); }

    @Override public void tick() {
        super.tick();
        if (level().isClientSide) {
            trail[samples++ % trail.length] = position();
            return;
        }
        if (++flightTicks > FLIGHT_TICKS || isInWater()) {
            discard();
            return;
        }
        Vec3 current = getDeltaMovement();
        if (current.horizontalDistanceSqr() < .0001) current = Vec3.directionFromRotation(0, getYRot()).scale(.105);
        Vec3 step = flightStep(position(), current.x, current.z);
        if (step == null) step = flightStep(position(), -current.z, current.x);
        if (step == null) step = flightStep(position(), current.z, -current.x);
        if (step == null) step = flightStep(position(), -current.x, -current.z);
        if (step == null) step = Vec3.ZERO;
        setDeltaMovement(step);
        move(MoverType.SELF, step);
    }

    static double flightHeight(Level level, double x, double z, double referenceY) {
        if (!level.hasChunkAt(BlockPos.containing(x, referenceY, z))) return Double.NaN;
        var hit = level.clip(new ClipContext(new Vec3(x, referenceY + .45, z), new Vec3(x, referenceY - 3, z),
                ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, CollisionContext.empty()));
        return hit.getType() == HitResult.Type.BLOCK ? hit.getLocation().y + 1 : Double.NaN;
    }

    // Reject obstructed approaches before spawning. In flight, keep the existing
    // evasive turns in case the terrain changes or the meteor has passed the player.
    boolean canPassNear(Vec3 eye, Vec3 velocity) {
        Vec3 pos = position();
        for (int i = 0; i < FLIGHT_TICKS; i++) {
            var step = flightStep(pos, velocity.x, velocity.z);
            if (step == null) return false;
            pos = pos.add(step);
            if (pos.distanceToSqr(eye) <= 3 * 3 && pos.y >= eye.y - 1) return true;
            if (eye.subtract(pos).dot(velocity) <= 0) break;
        }
        return false;
    }

    private Vec3 flightStep(Vec3 pos, double dx, double dz) {
        double height = flightHeight(level(), pos.x + dx, pos.z + dz, pos.y);
        if (!Double.isFinite(height)) return null;
        double dy = Math.clamp(height - pos.y, -.25, .25);
        var step = new Vec3(dx, dy, dz);
        var bounds = getBoundingBox().move(pos.subtract(position()).add(step));
        return level().noCollision(this, bounds) && !level().containsAnyLiquid(bounds) ? step : null;
    }
}
