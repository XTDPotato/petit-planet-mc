package xbgd;

import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MoverType;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent;

import java.util.ArrayList;
import java.util.List;

final class GroundParcel extends Entity {
    private static final double BATCH_RADIUS = 1.5;
    private static final EntityDataAccessor<ItemStack> DISPLAY =
            SynchedEntityData.defineId(GroundParcel.class, EntityDataSerializers.ITEM_STACK);
    private static final EntityDataAccessor<Integer> COUNT =
            SynchedEntityData.defineId(GroundParcel.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> SIZE =
            SynchedEntityData.defineId(GroundParcel.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Integer> MODE =
            SynchedEntityData.defineId(GroundParcel.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Long> START =
            SynchedEntityData.defineId(GroundParcel.class, EntityDataSerializers.LONG);
    private final List<ItemStack> contents = new ArrayList<>();
    private Vec3 origin;
    private Vec3 destination;
    private ServerPlayer actor;

    GroundParcel(EntityType<?> type, Level level) {
        super(type, level);
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder data) {
        data.define(DISPLAY, ItemStack.EMPTY);
        data.define(COUNT, 0);
        data.define(SIZE, ShoreCrab.REFERENCE_SIZE);
        data.define(MODE, 0);
        data.define(START, 0L);
    }

    static boolean belongs(ItemStack stack) {
        return !stack.isEmpty() && BuiltInRegistries.ITEM.getKey(stack.getItem()).getNamespace().equals(Xbgd.ID);
    }

    static void convert(EntityJoinLevelEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getEntity() instanceof ItemEntity item)
                || !belongs(item.getItem())) return;
        GroundParcel parcel = create(level, List.of(item.getItem()), item.position());
        if (level.addFreshEntity(parcel)) event.setCanceled(true);
    }

    private static GroundParcel create(ServerLevel level, List<ItemStack> stacks, Vec3 position) {
        GroundParcel parcel = new GroundParcel(Xbgd.PARCEL.get(), level);
        for (ItemStack stack : stacks) parcel.contents.add(stack.copy());
        parcel.updateDisplay();
        parcel.setPos(position);
        return parcel;
    }

    static boolean drop(ServerPlayer player, List<ItemStack> stacks) {
        if (stacks.isEmpty()) return false;
        Vec3 direction = Vec3.directionFromRotation(0, player.getYRot());
        Vec3 side = new Vec3(direction.z, 0, -direction.x);
        Vec3 start = player.position().add(side.scale(0.33)).add(0, 0.85, 0);
        Vec3 end = player.position().add(direction.scale(0.95));
        var hit = player.level().clip(new ClipContext(start, end, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, player));
        if (hit.getType() != HitResult.Type.MISS) {
            end = hit.getLocation().subtract(direction.scale(0.28)).add(0, 0.06, 0);
        }
        GroundParcel parcel = create(player.serverLevel(), stacks, start);
        parcel.origin = start;
        parcel.destination = end;
        parcel.actor = player;
        parcel.setYRot(player.getYRot());
        parcel.begin(1);
        if (!player.serverLevel().addFreshEntity(parcel)) return false;
        ParcelActions.begin(player, false);
        return true;
    }

    private void begin(int mode) {
        entityData.set(MODE, mode);
        entityData.set(START, level().getGameTime());
    }

    ItemStack display() { return entityData.get(DISPLAY); }
    int count() { return entityData.get(COUNT); }
    int mode() { return entityData.get(MODE); }
    float progress(float partial) {
        return Math.clamp((level().getGameTime() - entityData.get(START) + partial) / ParcelActions.DURATION, 0, 1);
    }

    float sizeScale() {
        return display().is(Xbgd.SPECIMEN.get()) ? entityData.get(SIZE) / (float) ShoreCrab.REFERENCE_SIZE : 1;
    }

    private void updateDisplay() {
        if (contents.isEmpty()) return;
        entityData.set(DISPLAY, contents.getFirst().copyWithCount(1));
        int count = 0;
        int size = 0;
        for (ItemStack stack : contents) {
            count += stack.getCount();
            var data = stack.get(DataComponents.CUSTOM_DATA);
            if (data != null) size = Math.max(size, data.copyTag().getInt("size"));
        }
        entityData.set(COUNT, count);
        entityData.set(SIZE, size == 0 ? ShoreCrab.REFERENCE_SIZE : Math.clamp(size, 1050, 1800));
    }

    static GroundParcel nearest(Player player) {
        GroundParcel nearest = null;
        double distance = 2.1 * 2.1;
        for (GroundParcel parcel : player.level().getEntitiesOfClass(GroundParcel.class,
                player.getBoundingBox().inflate(2.1), box -> box.mode() == 0 && box.isAlive())) {
            double next = player.distanceToSqr(parcel);
            if (next < distance && player.level().clip(new ClipContext(player.getEyePosition(),
                    parcel.position().add(0, 0.25 * parcel.sizeScale(), 0), ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE, player)).getType() == HitResult.Type.MISS) {
                nearest = parcel;
                distance = next;
            }
        }
        return nearest;
    }

    private static List<GroundParcel> nearby(Player player) {
        return player.level().getEntitiesOfClass(GroundParcel.class, player.getBoundingBox().inflate(BATCH_RADIUS),
                parcel -> parcel.mode() == 0 && parcel.isAlive()
                        && player.distanceToSqr(parcel) <= BATCH_RADIUS * BATCH_RADIUS);
    }

    static boolean canBatchPickUp(Player player) {
        return !nearby(player).isEmpty();
    }

    static void pickUpNearby(ServerPlayer player) {
        if (ParcelActions.busy(player)) return;
        var parcels = nearby(player);
        if (parcels.isEmpty()) return;
        for (var parcel : parcels) parcel.startPickup(player);
        ParcelActions.begin(player, true);
    }

    void pickUp(ServerPlayer player) {
        if (mode() != 0 || nearest(player) != this || ParcelActions.busy(player)) return;
        startPickup(player);
        ParcelActions.begin(player, true);
    }

    private void startPickup(ServerPlayer player) {
        actor = player;
        origin = position();
        begin(2);
    }

    @Override public void tick() {
        super.tick();
        if (level().isClientSide) return;
        if (mode() == 1) {
            float t = smooth(progress(0));
            setPos(origin.lerp(destination, t).add(0, Math.sin(t * Math.PI) * 0.18, 0));
            if (t >= 1) {
                begin(0);
                actor = null;
            }
            return;
        }
        if (mode() == 2) {
            if (actor == null || !actor.isAlive() || actor.level() != level() || actor.hasDisconnected()) {
                setPos(origin);
                begin(0);
                actor = null;
                return;
            }
            float t = progress(0);
            Vec3 side = Vec3.directionFromRotation(0, actor.getYRot() + 90);
            Vec3 pocket = actor.position().add(side.scale(0.36)).add(0, 0.78, 0);
            setPos(origin.lerp(pocket, smooth(Math.min(1, t / 0.78f))));
            if (t >= 1) finishPickup();
            return;
        }
        move(MoverType.SELF, getDeltaMovement().add(0, -0.04, 0));
        setDeltaMovement(onGround() ? Vec3.ZERO : getDeltaMovement().add(0, -0.04, 0).scale(0.85));
        if (tickCount % 4 == 0) merge();
    }

    private void merge() {
        for (GroundParcel other : level().getEntitiesOfClass(GroundParcel.class, getBoundingBox().inflate(0.25),
                box -> box != this && box.mode() == 0 && box.isAlive())) {
            if (display().getItem() == other.display().getItem()) {
                if (getId() > other.getId()) continue;
                contents.addAll(other.contents);
                other.discard();
                updateDisplay();
            } else if (distanceToSqr(other) < 0.45 * 0.45 && getId() > other.getId()) {
                Vec3 offset = position().subtract(other.position()).multiply(1, 0, 1);
                if (offset.lengthSqr() < 0.001) offset = new Vec3(1, 0, 0);
                move(MoverType.SELF, offset.normalize().scale(0.12));
            }
        }
    }

    private void finishPickup() {
        Xbgd.store(actor, Xbgd.state(actor), contents);
        contents.clear();
        discard();
        actor = null;
    }

    static float smooth(float t) { return t * t * (3 - 2 * t); }

    @Override public Component getName() { return display().getHoverName(); }

    @Override protected void addAdditionalSaveData(CompoundTag tag) {
        var items = new ListTag();
        for (ItemStack stack : contents) if (!stack.isEmpty()) items.add(stack.save(registryAccess()));
        tag.put("Items", items);
    }

    @Override protected void readAdditionalSaveData(CompoundTag tag) {
        contents.clear();
        for (var item : tag.getList("Items", 10)) {
            ItemStack.parse(registryAccess(), item).ifPresent(contents::add);
        }
        if (contents.isEmpty()) discard();
        else updateDisplay();
    }
}
