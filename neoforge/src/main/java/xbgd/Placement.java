package xbgd;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.BooleanOp;
import net.minecraft.world.phys.shapes.Shapes;

final class Placement {
    // -1 is a meal and backpack entries start at -2.
    static final int REEF_MAIN_HAND = Integer.MAX_VALUE, REEF_OFF_HAND = Integer.MAX_VALUE - 1;
    static final int MOVE = Integer.MAX_VALUE - 2;
    private static final double MAX_DECORATION_LIFT = 4;
    record Request(int slot, Vec3 point, int rotation) implements CustomPacketPayload {
        static final Type<Request> TYPE = new Type<>(Xbgd.id("place_decoration"));
        static final StreamCodec<RegistryFriendlyByteBuf, Request> CODEC = StreamCodec.of(
                (b,r) -> { b.writeVarInt(r.slot); b.writeVec3(r.point); b.writeByte(r.rotation); },
                b -> new Request(b.readVarInt(), b.readVec3(), b.readByte()));
        public Type<Request> type() { return TYPE; }
    }

    record Target(Vec3 point, boolean valid) {}

    static Target target(Player player, ItemStack stack) {
        return target(player, stack, 0);
    }

    static Target target(Player player, ItemStack stack, int rotation) {
        return target(player, stack, rotation, null);
    }

    static Target target(Player player, ItemStack stack, int rotation, DecorationMove move) {
        var furniture=Furniture.get(stack);
        if (furniture!=null) return Furniture.target(player,furniture,rotation,move);
        var level = player.level();
        var eye = player.getEyePosition();
        var end = eye.add(player.getLookAngle().scale(player.blockInteractionRange()));
        var hit = collisionHit(player,eye,end);
        var tree = OrchardTree.fromItem(stack);
        if (tree != null) {
            var pos = hit.getBlockPos().above();
            var seed = tree.defaultBlockState();
            return new Target(Vec3.atBottomCenterOf(pos), hit.getType() == HitResult.Type.BLOCK
                    && hit.getDirection() == Direction.UP && level.getWorldBorder().isWithinBounds(pos)
                    && !level.isOutsideBuildHeight(pos) && level.isEmptyBlock(pos) && seed.canSurvive(level, pos)
                    && level.isUnobstructed(seed, pos, net.minecraft.world.phys.shapes.CollisionContext.of(player))
                    && level.getEntitiesOfClass(GroundParcel.class, new AABB(pos), p -> p.isAlive() && p.mode() == 0).isEmpty());
        }
        boolean fence = level.getBlockState(hit.getBlockPos()).is(net.minecraft.tags.BlockTags.FENCES);
        if (fence) {
            var visible = level.clip(new ClipContext(eye,end,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,player));
            if (visible.getBlockPos().equals(hit.getBlockPos())) hit=visible;
            else return new Target(hit.getLocation(),false);
        }
        var nearby = level.getEntitiesOfClass(GroundParcel.class,new AABB(eye,end).inflate(2),
                p -> p.mode()==0 && p.isAlive() && (move == null || p.getId() != move.source().entity()));
        double nearest=eye.distanceToSqr(hit.getLocation());
        GroundParcel supportItem=null;
        Vec3 itemHit=null;
        for (var parcel:nearby) {
            if (!parcel.decoration()) continue;
            var bounds=decorationSpace(parcel);
            var contact=bounds.clip(eye,end);
            if (contact.isPresent() && eye.distanceToSqr(contact.get())<nearest) {
                nearest=eye.distanceToSqr(contact.get());
                supportItem=parcel;
                itemHit=contact.get();
            }
        }
        if (supportItem!=null) {
            var top=supportItem.position().add(0,DecorationSize.of(supportItem.display()).height(),0);
            if (ReefHabitat.item(stack) || Math.abs(itemHit.y-top.y)>.002) return new Target(top,false);
            return checkSpace(player,stack,top,rotation,nearby);
        }
        Vec3 raw = hit.getLocation();
        var point = new Vec3(Math.round(raw.x * 3) / 3d, raw.y, Math.round(raw.z * 3) / 3d);
        if (hit.getType() != HitResult.Type.BLOCK || hit.getDirection() != Direction.UP) return new Target(point,false);
        var pos = hit.getBlockPos();
        var shape = fence ? level.getBlockState(pos).getShape(level,pos) : level.getBlockState(pos).getCollisionShape(level,pos,
                net.minecraft.world.phys.shapes.CollisionContext.of(player));
        for (var bounds : shape.toAabbs()) {
            var face = bounds.move(pos);
            if (Math.abs(face.maxY-raw.y)>1e-5 || raw.x<face.minX-1e-5 || raw.x>face.maxX+1e-5
                    || raw.z<face.minZ-1e-5 || raw.z>face.maxZ+1e-5) continue;
            // Narrow supports (including a fence post) need an anchor inside their actual top face.
            point = new Vec3(face.getXsize()<.334 ? (face.minX+face.maxX)/2 : point.x,face.maxY,
                    face.getZsize()<.334 ? (face.minZ+face.maxZ)/2 : point.z);
            break;
        }
        var invalid = new Target(point,false);
        var support = fence ? level.clip(new ClipContext(point.add(0,.01,0),point.add(0,-.015,0),
                ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,player)) : collisionHit(player,point.add(0,.01,0),point.add(0,-.015,0));
        if (support.getType()!=HitResult.Type.BLOCK || support.getDirection()!=Direction.UP
                || Math.abs(support.getLocation().y-point.y)>.001) return invalid;
        var blocked = level.clip(new ClipContext(eye, point.add(0,.015,0), fence ? ClipContext.Block.OUTLINE : ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, player));
        if (blocked.getType() != HitResult.Type.MISS) return invalid;
        return checkSpace(player,stack,point,rotation,nearby);
    }

    static AABB space(Vec3 p,DecorationSize size,int rotation) {
        double x=size.width(rotation)/2-.001, z=size.depth(rotation)/2-.001;
        return new AABB(p.x-x,p.y+.001,p.z-z,p.x+x,p.y+size.height(),p.z+z);
    }

    static AABB decorationSpace(GroundParcel parcel) {
        return space(parcel.position(),DecorationSize.of(parcel.display()),Math.round(parcel.getYRot()/90f));
    }

    private static net.minecraft.world.phys.shapes.VoxelShape surfaceShape(Level level, BlockPos pos) {
        var state = level.getBlockState(pos);
        return state.is(BlockTags.FENCES) ? state.getShape(level, pos) : state.getCollisionShape(level, pos);
    }

    static double embeddedLift(GroundParcel parcel) {
        var level = parcel.level();
        var bounds = decorationSpace(parcel);
        double base = parcel.getY(), y = base;
        while (y - base <= MAX_DECORATION_LIFT) {
            var moved = bounds.move(0, y - base, 0);
            double nextY = y;
            for (var pos : BlockPos.betweenClosed(BlockPos.containing(moved.minX, moved.minY - 1, moved.minZ),
                    BlockPos.containing(moved.maxX, moved.maxY, moved.maxZ))) {
                var shape = surfaceShape(level, pos);
                if (shape.isEmpty()) continue;
                var local = moved.move(-pos.getX(), -pos.getY(), -pos.getZ());
                if (!shape.bounds().intersects(local)) continue;
                // Move to the top of the intersecting part, not the top of the containing block.
                for (var part : shape.toAabbs()) {
                    if (part.intersects(local)) nextY = Math.max(nextY, pos.getY() + part.maxY);
                }
            }
            if (nextY == y) return y - base;
            y = nextY;
        }
        return Double.NaN;
    }

    static double fallDistance(GroundParcel parcel, double moveY) {
        var level = parcel.level();
        // Use the placement footprint, not the wider pickup box or the taller vanilla fence collision.
        var bounds = decorationSpace(parcel).expandTowards(0, -.001, 0);
        var sweep = bounds.expandTowards(0, moveY, 0);
        for (var pos : BlockPos.betweenClosed(BlockPos.containing(sweep.minX, sweep.minY - 1, sweep.minZ),
                BlockPos.containing(sweep.maxX, bounds.minY, sweep.maxZ))) {
            var shape = surfaceShape(level, pos).move(pos.getX(), pos.getY(), pos.getZ());
            moveY = shape.collide(Direction.Axis.Y, bounds, moveY);
            if (moveY == 0) return 0;
        }
        for (var support : level.getEntitiesOfClass(GroundParcel.class, sweep.expandTowards(0, -1, 0).inflate(1,0,1),
                other -> other != parcel && other.decoration() && other.mode() == 0 && other.isAlive())) {
            var top = decorationSpace(support);
            moveY = net.minecraft.world.phys.shapes.Shapes.create(top).collide(Direction.Axis.Y, bounds, moveY);
            if (moveY == 0) return 0;
        }
        return moveY;
    }

    private static Target checkSpace(Player player,ItemStack stack,Vec3 point,int rotation,java.util.List<GroundParcel> parcels) {
        var level=player.level();
        var box=space(point,DecorationSize.of(stack),rotation);
        var invalid=new Target(point,false);
        if (ReefHabitat.item(stack) && (!player.isCreative() || !reefSupported(player,box))) return invalid;
        if (!level.getWorldBorder().isWithinBounds(box)) return invalid;
        var occupied=net.minecraft.world.phys.shapes.Shapes.create(box);
        for (var pos:BlockPos.betweenClosed(BlockPos.containing(box.minX,box.minY-1,box.minZ),BlockPos.containing(box.maxX,box.maxY,box.maxZ))) {
            var shape=surfaceShape(level,pos);
            if (net.minecraft.world.phys.shapes.Shapes.joinIsNotEmpty(occupied,shape.move(pos.getX(),pos.getY(),pos.getZ()),
                    net.minecraft.world.phys.shapes.BooleanOp.AND)) return invalid;
        }
        for (var parcel:parcels) {
            var other=parcel.decoration() ? decorationSpace(parcel) : parcel.getBoundingBox();
            if (box.intersects(other)) return invalid;
        }
        return new Target(point,true);
    }

    static boolean matchesRequestedTarget(Target target, Vec3 requested) {
        if (!target.valid || Math.abs(target.point.y - requested.y) > .02) return false;
        double dx = target.point.x - requested.x;
        double dz = target.point.z - requested.z;
        return dx * dx + dz * dz <= .3025;
    }

    private static boolean reefSupported(Player player, AABB box) {
        var level = player.level();
        double y = box.minY - .001;
        var base = new AABB(box.minX, y - .004, box.minZ, box.maxX, y - .002, box.maxZ);
        var unsupported = Shapes.create(base);
        for (var pos : BlockPos.betweenClosed(BlockPos.containing(base.minX, y - 1, base.minZ),
                BlockPos.containing(base.maxX, y, base.maxZ))) {
            if (!level.hasChunkAt(pos) || !level.mayInteract(player, pos)) return false;
            for (var shape : surfaceShape(level,pos).toAabbs()) {
                if (Math.abs(shape.maxY + pos.getY() - y) > .001) continue;
                unsupported = Shapes.joinUnoptimized(unsupported, Shapes.create(shape.move(pos)), BooleanOp.ONLY_FIRST);
            }
        }
        return unsupported.isEmpty();
    }

    private static net.minecraft.world.phys.BlockHitResult collisionHit(Player player,Vec3 from,Vec3 to) {
        var level = player.level();
        var hit = level.clip(new ClipContext(from,to,ClipContext.Block.COLLIDER,ClipContext.Fluid.NONE,player));
        double nearest = from.distanceToSqr(hit.getLocation());
        var context = net.minecraft.world.phys.shapes.CollisionContext.of(player);
        // A fence's collision shape extends into the air block above its own block position.
        var rayBounds = new AABB(from,to).inflate(.001).expandTowards(0,-1,0);
        for (var pos : BlockPos.betweenClosed(BlockPos.containing(rayBounds.minX,rayBounds.minY,rayBounds.minZ),
                BlockPos.containing(rayBounds.maxX,rayBounds.maxY,rayBounds.maxZ))) {
            var state = level.getBlockState(pos);
            if (!state.hasLargeCollisionShape()) continue;
            var extra = state.getCollisionShape(level,pos,context).clip(from,to,pos.immutable());
            if (extra != null && from.distanceToSqr(extra.getLocation())<nearest) {
                hit = extra;
                nearest = from.distanceToSqr(extra.getLocation());
            }
        }
        return hit;
    }

    static void confirm(ServerPlayer player, Request request) {
        if (request.slot == MOVE) {
            DecorationPickup.confirmMove(player, request);
            return;
        }
        if (!player.isAlive() || player.isSpectator() || ParcelActions.busy(player) || Exhaustion.active(player)) {
            failure(player); return;
        }
        if (request.slot == REEF_MAIN_HAND || request.slot == REEF_OFF_HAND) {
            confirmReef(player, request);
            return;
        }
        if (!BackpackTools.canSwitch(player) || PickMining.busy(player) || NetCapture.inspecting(player)) {
            failure(player); return;
        }
        var meals = Xbgd.state(player);
        var meal = MealState.Meal.fromSlot(request.slot);
        var storage = Xbgd.backpack(player);
        var entry = storage.get(request.slot);
        ItemStack stack;
        if (meal != null && meals.count(meal).signum()>0) stack = new ItemStack(meal.item());
        else if (entry != null && entry.count()>0 && (Showcase.isEdible(entry.stack()) || PlantCatalog.contains(entry.stack())
                || StarRewards.furniture(entry.stack()))) stack = entry.stack();
        else { failure(player); return; }
        var target=target(player,stack,request.rotation);
        if (!matchesRequestedTarget(target, request.point) || request.rotation < 0 || request.rotation > 3
                || !player.level().mayInteract(player, BlockPos.containing(target.point.add(0,-.01,0)))
                || !place(player, stack, target.point, request.rotation)) { failure(player); return; }
        if (meal != null) meals.subtract(meal,1);
        else {
            storage.subtract(entry,1);
            Xbgd.saveBackpack(player,storage);
        }
        BackpackTools.stow(player);
        Xbgd.commit(player,meals);
        boolean more=meal!=null ? meals.count(meal).signum()>0 : storage.get(request.slot)!=null;
        DialogChannel.send(player,"placed",Integer.toString(request.slot),Boolean.toString(more));
    }

    private static boolean place(ServerPlayer player, ItemStack stack, Vec3 point, int rotation) {
        var furniture=Furniture.get(stack);
        if (furniture!=null) return Furniture.install(player.level(),player,furniture,point,rotation);
        if (OrchardTree.fromItem(stack) == null) return GroundParcel.decorate(player, stack, point, rotation);
        var pos = BlockPos.containing(point);
        var level = player.serverLevel();
        if (!level.mayInteract(player, pos) || !player.mayUseItemAt(pos, Direction.UP, stack)) return false;
        var hit = new net.minecraft.world.phys.BlockHitResult(point, Direction.UP, pos.below(), false);
        var use = new net.minecraft.world.item.context.UseOnContext(level, player, net.minecraft.world.InteractionHand.MAIN_HAND,
                stack.copyWithCount(1), hit);
        return ((net.minecraft.world.item.BlockItem)stack.getItem()).place(
                new net.minecraft.world.item.context.BlockPlaceContext(use)).consumesAction();
    }

    private static void confirmReef(ServerPlayer player, Request request) {
        var stack = request.slot == REEF_MAIN_HAND ? player.getMainHandItem() : player.getOffhandItem();
        if (!player.isCreative() || !ReefHabitat.item(stack) || request.rotation < 0 || request.rotation > 3) {
            failure(player);
            return;
        }
        var target = target(player, stack, request.rotation);
        if (!matchesRequestedTarget(target, request.point)
                || !GroundParcel.decorate(player, stack, target.point, request.rotation)) {
            failure(player);
            return;
        }
        DialogChannel.send(player, "placed", Integer.toString(request.slot), "true");
    }

    static void failure(ServerPlayer player) {
        DialogChannel.send(player,"place_failed","","该区域无法放置");
    }
}
