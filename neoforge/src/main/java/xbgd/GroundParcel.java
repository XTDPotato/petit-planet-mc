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
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.event.tick.EntityTickEvent;

import java.util.ArrayList;
import java.util.List;

final class GroundParcel extends Entity {
    private static final int MINE_FLIGHT_TICKS = 12;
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
    private ServerPlayer actor;
    private boolean aligned;
    private boolean legacyFenceHeight;
    private static final EntityDataAccessor<Boolean> DECORATION =
            SynchedEntityData.defineId(GroundParcel.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Boolean> MINED =
            SynchedEntityData.defineId(GroundParcel.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<org.joml.Vector3f> MINE_START =
            SynchedEntityData.defineId(GroundParcel.class, EntityDataSerializers.VECTOR3);
    boolean decoration() { return entityData.get(DECORATION); }
    boolean mined() { return entityData.get(MINED); }
    boolean reef() { return decoration() && ReefHabitat.item(display()); }

    float mineFlight(float partial) {
        if (!mined() || mode() != 0 || entityData.get(MINE_START).lengthSquared() == 0) return 1;
        return Math.clamp((level().getGameTime() - entityData.get(START) + partial) / MINE_FLIGHT_TICKS, 0, 1);
    }

    Vec3 minedOffset(float partial) {
        float t = mineFlight(partial);
        var start = entityData.get(MINE_START);
        // Root shoots pop out of the ground. Hanging fruit falls from its attachment.
        double y = start.y == 0 ? 1.6 * t * (1 - t)
                : OrchardTree.fruitKind(display()) != null ? start.y * (1 - t*t)
                : start.y * (1 - t) + 2.2 * t * (1 - t);
        return new Vec3(start.x * (1 - t), y, start.z * (1 - t));
    }

    static boolean loose(ItemStack stack) {
        return stack.is(Xbgd.SPECIMEN_V2.get()) || stack.is(Xbgd.LUCA.get()) || Showcase.isCrop(stack)
                || MealState.Meal.of(stack) != null || PlantCatalog.contains(stack) || SurfaceOre.chunk(stack)
                || StarRewards.isStar(stack) || stack.is(Xbgd.IDEA_CARD.get()) || StarRewards.furniture(stack)
                || OrchardTree.isTimber(stack) || OrchardTree.fruitKind(stack) != null;
    }

    static boolean decorate(ServerPlayer player, ItemStack stack, Vec3 point, int rotation) {
        if (Furniture.get(stack)!=null) return Furniture.install(player.level(),player,Furniture.get(stack),point,rotation);
        if (ReefHabitat.item(stack) && !player.isCreative()) return false;
        return player.serverLevel().addFreshEntity(decoration(player.serverLevel(), stack, point, rotation));
    }

    static GroundParcel decoration(ServerLevel level, ItemStack stack, Vec3 point, int rotation) {
        GroundParcel parcel = create(level, List.of(stack.copyWithCount(1)), point);
        parcel.entityData.set(DECORATION,true);
        parcel.setYRot(rotation * 90f);
        return parcel;
    }

    GroundParcel(EntityType<?> type, Level level) {
        super(type, level);
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder data) {
        data.define(DISPLAY, ItemStack.EMPTY);
        data.define(COUNT, 0);
        data.define(SIZE, ShoreCrab.REFERENCE_SIZE);
        data.define(MODE, 0);
        data.define(START, 0L);
        data.define(DECORATION,false);
        data.define(MINED,false);
        data.define(MINE_START, new org.joml.Vector3f());
    }

    static boolean belongs(ItemStack stack) {
        return !stack.isEmpty() && !(stack.getItem() instanceof net.minecraft.world.item.SpawnEggItem)
                && !stack.is(WeedPatch.BLOCK_ITEM.get())
                && BuiltInRegistries.ITEM.getKey(stack.getItem()).getNamespace().equals(Xbgd.ID);
    }

    // /give marks its display-only item after spawning it. Wait until the first tick to distinguish it.
    static void convert(EntityTickEvent.Pre event) {
        if (!(event.getEntity() instanceof ItemEntity item) || !(item.level() instanceof ServerLevel level)
                || item.isRemoved() || !belongs(item.getItem())) return;
        if (item.hasPickUpDelay() && item.getAge() >= item.lifespan - 1) return;
        GroundParcel parcel = create(level, List.of(item.getItem()), item.position());
        parcel.setYRot(item.getOwner() instanceof Player owner ? owner.getDirection().toYRot() : 0);
        Vec3 cell = parcel.dropPosition(item.position());
        if (cell != null) {
            parcel.setPos(cell);
            parcel.aligned = true;
        }
        if (level.addFreshEntity(parcel)) {
            item.discard();
            event.setCanceled(true);
        }
    }

    private static GroundParcel create(ServerLevel level, List<ItemStack> stacks, Vec3 position) {
        GroundParcel parcel = new GroundParcel(Xbgd.PARCEL.get(), level);
        for (ItemStack stack : stacks) parcel.contents.add(stack.copy());
        parcel.updateDisplay();
        parcel.setPos(position);
        return parcel;
    }

    static GroundParcel minedDrop(ServerLevel level, BlockPos center, ItemStack stack) {
        return minedDrop(level, center, stack, null);
    }

    static GroundParcel minedDrop(ServerLevel level, BlockPos center, ItemStack stack, Vec3 offset) {
        int[][] ring = {{1,0},{1,1},{0,1},{-1,1},{-1,0},{-1,-1},{0,-1},{1,-1}};
        int start = offset == null ? level.random.nextInt(ring.length)
                : Math.floorMod((int)Math.round(Math.atan2(offset.z, offset.x) * 4 / Math.PI), ring.length);
        float height = (float)level.getBlockState(center).getShape(level, center).max(net.minecraft.core.Direction.Axis.Y);
        for (int i = 0; i < ring.length; i++) {
            int[] step = ring[(i + start) % ring.length];
            BlockPos pos = center.offset(step[0], 0, step[1]);
            if (!level.hasChunkAt(pos) || !level.getWorldBorder().isWithinBounds(pos) || !level.isEmptyBlock(pos)
                    || !level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), net.minecraft.core.Direction.UP)
                    || !level.getEntitiesOfClass(GroundParcel.class, new AABB(pos).inflate(0, .12, 0),
                            parcel -> parcel.isAlive() && parcel.blockPosition().getX() == pos.getX()
                                    && parcel.blockPosition().getZ() == pos.getZ()).isEmpty()) continue;
            var parcel = create(level, List.of(stack), Vec3.atBottomCenterOf(pos));
            parcel.aligned = true;
            parcel.entityData.set(MINED, true);
            // Reserve the landing cell on the server while the client draws the flight from the ore.
            var from = offset == null ? new Vec3(0, height * .68f, 0) : offset;
            parcel.entityData.set(MINE_START, from.add(-step[0], 0, -step[1]).toVector3f());
            parcel.setYRot(level.random.nextFloat() * 360);
            parcel.begin(0);
            if (level.addFreshEntity(parcel)) return parcel;
        }
        return null;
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
        end = parcel.dropPosition(end);
        if (end == null) return false;
        parcel.setPos(end);
        parcel.setYRot(player.getDirection().toYRot());
        parcel.aligned = true;
        return player.serverLevel().addFreshEntity(parcel);
    }

    private void begin(int mode) {
        entityData.set(MODE, mode);
        entityData.set(START, level().getGameTime());
    }

    ItemStack display() { return entityData.get(DISPLAY); }
    int count() { return entityData.get(COUNT); }
    int mode() { return entityData.get(MODE); }
    float progress(float partial) {
        return Math.clamp((level().getGameTime() - entityData.get(START) + partial)
                / ParcelActions.duration(mode() == 2), 0, 1);
    }

    float sizeScale() {
        return Math.min(1.08f, entityData.get(SIZE) / (float) ShoreCrab.REFERENCE_SIZE);
    }

    private Vec3 dropPosition(Vec3 center) {
        if (!loose(display())) return freeCell(center);
        for (int i = 0; i < 16; i++) {
            double angle = random.nextDouble() * 2 * Math.PI;
            double radius = i == 15 ? 0 : .48 * Math.sqrt(random.nextDouble());
            Vec3 point = center.add(Math.cos(angle)*radius, 0, Math.sin(angle)*radius);
            if (level().noCollision(this, getDimensions(getPose()).makeBoundingBox(point).deflate(.001))
                    && level().clip(new ClipContext(center.add(0,.2,0), point.add(0,.2,0),
                            ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this)).getType()==HitResult.Type.MISS)
                return point;
        }
        return null;
    }

    private Vec3 freeCell(Vec3 requested) {
        BlockPos base = BlockPos.containing(requested);
        Vec3 best = null;
        double nearest = Double.MAX_VALUE;
        var neighbors = level().getEntitiesOfClass(GroundParcel.class,
                new AABB(base).inflate(4), p -> p != this && p.isAlive());
        for (int dz = -2; dz <= 2; dz++) for (int dx = -2; dx <= 2; dx++) {
            Vec3 point = new Vec3(base.getX()+dx+.5, requested.y, base.getZ()+dz+.5);
            double distance = point.distanceToSqr(requested);
            if (distance >= nearest) continue;
            AABB space = new AABB(point.x-.49, point.y+.001, point.z-.49, point.x+.49, point.y+.64, point.z+.49);
            if (!level().noCollision(this, space)) continue;
            if (level().clip(new ClipContext(requested.add(0,.32,0), point.add(0,.32,0),
                    ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, this)).getType() != HitResult.Type.MISS) continue;
            boolean occupied = false;
            for (var neighbor : neighbors) {
                Vec3 pos = neighbor.position();
                if (Math.floor(pos.x) == base.getX() + dx && Math.floor(pos.z) == base.getZ() + dz
                        && Math.abs(pos.y-point.y) < .65
                        && (neighbor.decoration() || neighbor.mode() == 2 || neighbor.display().getItem() != display().getItem())) {
                    occupied = true;
                    break;
                }
            }
            if (!occupied) {
                nearest = distance;
                best = point;
            }
        }
        return best;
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
        double distance = Double.POSITIVE_INFINITY;
        for (GroundParcel parcel : nearby(player)) {
            double next = player.distanceToSqr(parcel);
            if (next < distance) {
                nearest = parcel;
                distance = next;
            }
        }
        return nearest;
    }

    private static List<GroundParcel> nearby(Player player) {
        double radius = PickupRange.radius(player);
        return player.level().getEntitiesOfClass(GroundParcel.class, player.getBoundingBox().inflate(radius),
                parcel -> parcel.inRange(player, radius));
    }

    boolean inRange(Player player, double radius) {
        double dx = getX() - player.getX(), dz = getZ() - player.getZ();
        return isAlive() && mode() == 0 && !decoration()
                && mineFlight(0) >= 1 && dx*dx + dz*dz <= radius*radius
                && Math.abs(getY()-player.getY()) <= radius
                && level().clip(new ClipContext(player.getEyePosition(),position().add(0,.25*sizeScale(),0),
                    ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,player)).getType() == HitResult.Type.MISS;
    }

    static boolean canBatchPickUp(Player player) {
        return !nearby(player).isEmpty();
    }

    static void pickUpNearby(ServerPlayer player) {
        if (!ParcelActions.canPickUp(player)) return;
        var parcels = nearby(player);
        if (parcels.isEmpty()) {
            WeedPatch.pickUp(player);
            return;
        }
        for (var parcel : parcels) parcel.startPickup(player);
        ParcelActions.begin(player, true);
    }

    void pickUp(ServerPlayer player) {
        if (!ParcelActions.canPickUp(player) || !inRange(player, PickupRange.radius(player))) return;
        startPickup(player);
        ParcelActions.begin(player, true);
    }

    void collectDecoration(ServerPlayer player) {
        if (!decoration() || mode()!=0 || !isAlive() || reef() && !player.isCreative()) return;
        startPickup(player);
        ParcelActions.begin(player,true);
    }

    private void startPickup(ServerPlayer player) {
        if (reef()) {
            if (player.isCreative()) discard();
            return;
        }
        actor = player;
        origin = position();
        begin(2);
    }

    @Override public void tick() {
        super.tick();
        if (level().isClientSide) return;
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
        if (decoration()) {
            var old=Furniture.get(display());
            if (old!=null) {
                // Existing decoration entities migrate in place, or remain recoverable as loose items.
                if (Furniture.install(level(),null,old,position(),Math.floorMod(Math.round(getYRot()/90),4))) discard();
                else entityData.set(DECORATION,false);
                return;
            }
            if (legacyFenceHeight) {
                var below=BlockPos.containing(position().add(0,-.51,0));
                if (Math.abs(getY()-below.getY()-1.5)<.001
                        && level().getBlockState(below).is(net.minecraft.tags.BlockTags.FENCES))
                    setPos(getX(),getY()-.5,getZ());
                legacyFenceHeight=false;
            }
            double lift = Placement.embeddedLift(this);
            if (lift != 0) {
                if (Double.isFinite(lift)) setPos(getX(), getY() + lift, getZ());
                setDeltaMovement(Vec3.ZERO);
            } else if (!isNoGravity()) {
                double speed = Math.max(-.75, getDeltaMovement().y - .04);
                double fall = Placement.fallDistance(this, speed);
                if (fall != 0) setPos(getX(), getY() + fall, getZ());
                setDeltaMovement(0, fall == speed ? speed * .85 : 0, 0);
            }
            if (reef() && level() instanceof ServerLevel server) ReefHabitat.tick(this, server);
            return;
        }
        if (!aligned && !loose(display())) {
            Vec3 cell = freeCell(position());
            if (cell != null) {
                setPos(cell);
                setYRot(Math.round(getYRot() / 90f) * 90f);
                aligned = true;
            }
        }
        move(MoverType.SELF, getDeltaMovement().multiply(0,1,0).add(0, -0.04, 0));
        setDeltaMovement(onGround() ? Vec3.ZERO : getDeltaMovement().add(0, -0.04, 0).scale(0.85));
        if (tickCount % 4 == 0) merge();
    }

    private void merge() {
        if (mined()) return;
        for (GroundParcel other : level().getEntitiesOfClass(GroundParcel.class, getBoundingBox().inflate(0.25),
                box -> box != this && !box.mined() && !box.decoration() && box.mode() == 0 && box.isAlive())) {
            if (display().getItem() == other.display().getItem()) {
                if (getId() > other.getId()) continue;
                contents.addAll(other.contents);
                other.discard();
                updateDisplay();
            } else if (!loose(display()) && distanceToSqr(other) < 0.45 * 0.45 && getId() > other.getId()) {
                aligned = false;
            }
        }
    }

    private void finishPickup() {
        if (display().is(Xbgd.LUCA.get())) {
            var wallet = Xbgd.state(actor);
            if (!wallet.changeCoins(count())) {
                actor.displayClientMessage(Component.translatable("message.xbgd.luca_full"), true);
                setPos(origin);
                begin(0);
                actor = null;
                return;
            }
            Xbgd.commit(actor, wallet);
            actor.displayClientMessage(Component.literal("+" + count() + " ").append(display().getHoverName()), true);
            actor.playNotifySound(net.minecraft.sounds.SoundEvents.EXPERIENCE_ORB_PICKUP,
                    net.minecraft.sounds.SoundSource.PLAYERS, .6f, 1.22f);
        } else Xbgd.pickUp(actor, contents);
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
        tag.putBoolean("Decoration",decoration());
        if (mined()) tag.putBoolean("Mined", true);
        if (decoration() && !legacyFenceHeight) tag.putBoolean("VisualSurface",true);
        Vec3 anchor = mode() == 2 ? origin : null;
        if (anchor != null) {
            tag.putDouble("ParcelX", anchor.x);
            tag.putDouble("ParcelY", anchor.y);
            tag.putDouble("ParcelZ", anchor.z);
        }
    }

    @Override protected void readAdditionalSaveData(CompoundTag tag) {
        entityData.set(DECORATION,tag.getBoolean("Decoration"));
        entityData.set(MINED, tag.getBoolean("Mined"));
        legacyFenceHeight=decoration() && !tag.getBoolean("VisualSurface");
        contents.clear();
        if (tag.contains("ParcelX")) setPos(tag.getDouble("ParcelX"), tag.getDouble("ParcelY"), tag.getDouble("ParcelZ"));
        for (var item : tag.getList("Items", 10)) {
            ItemStack.parse(registryAccess(), item).ifPresent(contents::add);
        }
        if (contents.isEmpty()) discard();
        else updateDisplay();
    }
}
