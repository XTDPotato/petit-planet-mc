package xbgd;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.entity.animal.AbstractFish;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;
import net.minecraft.world.phys.Vec3;

final class FishSchool extends SurfaceFish {
    static final int COUNT = 5;
    static final float SCALE = .5f;
    static final int SURVIVOR = FishSchoolTiming.SURVIVOR;
    private static final double SCHOOL_RADIUS = .52, HOOK_RADIUS = .13;
    private static final EntityDataAccessor<CompoundTag> CAST =
            SynchedEntityData.defineId(FishSchool.class, EntityDataSerializers.COMPOUND_TAG);
    private static final double[] X = {-.06, -.35, .33, -.21, .22};
    private static final double[] Z = {.39, .12, .05, -.24, -.38};
    private long consumedUntil;
    private long resumeAt;

    FishSchool(EntityType<? extends FishSchool> type, Level level) { super(type, level); }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(CAST, new CompoundTag());
    }

    void gather(Vec3 center, long start, double orientation) {
        var tag = new CompoundTag();
        tag.putLong("start", start);
        tag.putDouble("x", center.x);
        tag.putDouble("y", center.y);
        tag.putDouble("z", center.z);
        tag.putDouble("angle", orientation);
        entityData.set(CAST, tag);
    }

    void resumeSwimming() {
        if (consumed() || resumeAt != 0) return;
        var tag = entityData.get(CAST);
        long biteAt = tag.getLong("start") + FishSchoolTiming.BITE_TICK;
        if (!tag.isEmpty() && level().getGameTime() >= biteAt) {
            var released = tag.copy();
            released.putBoolean("released", true);
            entityData.set(CAST, released);
            resumeAt = biteAt + FishSchoolScare.END_TICK + FishSchoolScare.REJOIN_TICKS;
        } else {
            entityData.set(CAST, new CompoundTag());
        }
    }

    void consume() {
        var tag = entityData.get(CAST).copy();
        tag.putBoolean("caught", true);
        entityData.set(CAST, tag);
        consumedUntil = tag.getLong("start") + FishSchoolTiming.BITE_TICK + FishSchoolScare.END_TICK + 2;
    }

    boolean consumed() { return consumedUntil != 0; }

    boolean availableForCast() {
        var tag = entityData.get(CAST);
        return !tag.getBoolean("caught") && !tag.getBoolean("released");
    }

    @Override public void tick() {
        super.tick();
        if (consumed() && level().getGameTime() >= consumedUntil) discard();
        if (resumeAt != 0 && level().getGameTime() >= resumeAt) {
            entityData.set(CAST, new CompoundTag());
            resumeAt = 0;
        }
    }

    record Member(Vec3 offset, float heading, float opacity, double tap) {}

    Vec3 sampledPosition(int member, float partial) {
        return getPosition(partial).add(sample(member, partial).offset().yRot(yaw(this, partial)));
    }

    Member sample(int member, float partial) {
        var tag = entityData.get(CAST);
        if (tag.isEmpty()) return new Member(offset(this, member, partial), heading(this, member, partial), 1, 0);
        double age = level().getGameTime() - tag.getLong("start") + partial;
        Vec3 center = new Vec3(tag.getDouble("x"), tag.getDouble("y"), tag.getDouble("z"));
        double theta = tag.getDouble("angle") + member * Math.PI * 2 / COUNT + .08 * Math.sin(age * .12 + member);
        Vec3 radial = new Vec3(Math.cos(theta), 0, Math.sin(theta));
        double sinceBite = age - FishSchoolTiming.BITE_TICK;
        double leave = FishSchoolScare.swim(sinceBite);
        boolean released = tag.getBoolean("released");
        boolean survivor = member == SURVIVOR;
        if (survivor && tag.getBoolean("caught")) return new Member(Vec3.ZERO, 0, 0, 0);
        double tap = FishSchoolTiming.contact(member, age);
        double radius = SCHOOL_RADIUS - (SCHOOL_RADIUS - HOOK_RADIUS) * tap + (survivor ? 0 : leave * 1.08);
        Vec3 position = center.add(radial.scale(radius)).add(0, -.035 * Math.sin(age * .16 + member)
                - (survivor ? 0 : leave * .24), 0);
        Vec3 relative = position.subtract(getPosition(partial)).yRot(-yaw(this, partial));
        double gather = FishSchoolTiming.gather(age);
        relative = offset(this, member, partial).lerp(relative, gather * gather * (3 - 2 * gather));
        double turn = survivor ? 0 : FishSchoolScare.turn(sinceBite);
        Vec3 toward = radial.scale(-1).yRot((float)(turn * (member % 2 == 0 ? Math.PI : -Math.PI)));
        // The silhouette points along negative local Z after the model's half-turn.
        float heading = (float)Math.toDegrees(Math.atan2(toward.x, toward.z)) + getViewYRot(partial);
        float startHeading = heading(this, member, partial);
        heading = startHeading + (float)(net.minecraft.util.Mth.wrapDegrees(heading - startHeading) * gather);
        float opacity = (float)(survivor ? 1 : 1 - FishSchoolScare.fade(sinceBite));
        if (released && sinceBite >= FishSchoolScare.END_TICK) {
            double rejoin = FishSchoolScare.rejoin(sinceBite);
            relative = relative.lerp(offset(this, member, partial), rejoin);
            heading += (float)(net.minecraft.util.Mth.wrapDegrees(startHeading - heading) * rejoin);
            if (!survivor) opacity = (float) rejoin;
        }
        return new Member(relative, heading, opacity, tap);
    }

    static Vec3 offset(AbstractFish school, int member, float partial) {
        double time = time(school, member, partial);
        var relative = new Vec3(X[member] + .13 * Math.sin(time),
                .052 * Math.sin(time * .86), Z[member] + .17 * Math.cos(time * .71));
        var position = school.getPosition(partial).add(relative.yRot(yaw(school, partial)));
        if (school.level().getFluidState(BlockPos.containing(position)).is(FluidTags.WATER)) return relative;
        return relative.scale(.32);
    }

    static Vec3 position(AbstractFish school, int member, float partial) {
        return school.getPosition(partial).add(offset(school, member, partial).yRot(yaw(school, partial)));
    }

    static float heading(AbstractFish school, int member, float partial) {
        double time = time(school, member, partial);
        return (float)(24 * Math.sin(time * .91) + 13 * Math.cos(time * 1.43));
    }

    private static double time(AbstractFish school, int member, float partial) {
        return (school.level().getGameTime() + partial) * (.075 + member * .007)
                + member * 2.4 + school.getId() * .37;
    }

    private static float yaw(AbstractFish school, float partial) {
        return (float)Math.toRadians(-school.getViewYRot(partial));
    }
}
