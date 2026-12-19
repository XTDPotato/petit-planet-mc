package xbgd;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

final class WeedLift extends Entity {
    static final int LIFETIME = 15;
    private static final EntityDataAccessor<Long> START =
            SynchedEntityData.defineId(WeedLift.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<BlockState> BLOCK =
            SynchedEntityData.defineId(WeedLift.class, EntityDataSerializers.BLOCK_STATE);
    private boolean revealPending;

    WeedLift(EntityType<? extends WeedLift> type, Level level) {
        super(type, level);
        noPhysics = true;
    }

    static EntityType<WeedLift> type() {
        return EntityType.Builder.<WeedLift>of(WeedLift::new, MobCategory.MISC)
                .sized(.55f, 1.12f).clientTrackingRange(8).noSave().noSummon().build("weed_lift");
    }

    static void spawn(ServerLevel level, BlockPos pos, BlockState state) {
        var lift = new WeedLift(Xbgd.WEED_LIFT.get(), level);
        lift.entityData.set(START, level.getGameTime());
        lift.entityData.set(BLOCK, state);
        lift.revealPending = lift.shell() && BeachShell.inhabited(level.getRandom());
        lift.setPos(Vec3.atBottomCenterOf(pos));
        level.addFreshEntity(lift);
    }

    BlockState state() { return entityData.get(BLOCK); }
    boolean shell() { return state().is(BeachShell.BLOCK.get()); }
    boolean beachFind() { return state().getBlock() instanceof BeachFind; }

    float age(float partial) {
        return level().getGameTime() - entityData.get(START) + partial;
    }

    @Override public void tick() {
        super.tick();
        if (!(level() instanceof ServerLevel level)) return;
        if (revealPending && age(0) >= 5) {
            revealPending = false;
            BeachShell.reveal(level, blockPosition());
        }
        if (age(0) >= (beachFind() ? ParcelActions.PICKUP_DURATION : LIFETIME)) discard();
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder data) {
        data.define(START, 0L);
        data.define(BLOCK, WeedPatch.BLOCK.get().defaultBlockState());
    }

    @Override protected void readAdditionalSaveData(CompoundTag tag) {}
    @Override protected void addAdditionalSaveData(CompoundTag tag) {}
}
