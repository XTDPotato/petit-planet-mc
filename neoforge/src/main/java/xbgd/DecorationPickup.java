package xbgd;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.BlockPos;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

final class DecorationPickup {
    static final int HOLD_TICKS = 12;
    // A finish packet can arrive slightly ahead of the server tick. Never collect before HOLD_TICKS.
    private static final int FINISH_GRACE_TICKS = 2;
    enum Phase { START, CANCEL, FINISH, START_MOVE }
    record Target(BlockPos pos, int entity) {}
    record Request(Target target, Phase phase) implements CustomPacketPayload {
        static final Type<Request> TYPE = new Type<>(Xbgd.id("decoration_pickup"));
        static final StreamCodec<RegistryFriendlyByteBuf,Request> CODEC = StreamCodec.of(
                (buf,msg) -> {
                    buf.writeBlockPos(msg.target.pos);
                    buf.writeVarInt(msg.target.entity);
                    buf.writeEnum(msg.phase);
                },
                buf -> new Request(new Target(buf.readBlockPos(),buf.readVarInt()),buf.readEnum(Phase.class)));
        @Override public Type<Request> type() { return TYPE; }
    }

    private record Hold(Target target, long start, boolean moving, boolean finished) {}
    private static final Map<UUID,Hold> holds = new HashMap<>();
    private static final Map<UUID,DecorationMove> moves = new HashMap<>();

    static boolean emptyHands(Player player) {
        return player.getMainHandItem().isEmpty() && player.getOffhandItem().isEmpty() && !player.isUsingItem();
    }

    // A placed ornament can sit on a table. The nearer visible surface wins.
    static Target target(Player player) {
        var level = player.level();
        var eye = player.getEyePosition();
        var hit = player.pick(player.blockInteractionRange(),1,false);
        var end = hit.getLocation();
        double best = eye.distanceToSqr(end);
        Target result = null;
        if (hit instanceof BlockHitResult block && hit.getType()==HitResult.Type.BLOCK) {
            var pos = block.getBlockPos();
            var state = CarpetFurniture.top(level, pos);
            if (state.getBlock() instanceof FurnitureBlock part) {
                int r = state.getValue(FurnitureBlock.TURN);
                var origin = part.origin(pos,r).immutable();
                // An exposed rug corner must never select furniture covering the rug's origin.
                boolean covered = part.design.carpet() && part.design.cells().stream().anyMatch(cell ->
                        level.getBlockState(origin.offset(cell.offset(r))).getBlock() instanceof CarpetFurniture);
                if (!covered) result = new Target(origin,0);
            }
        }
        for (var parcel : level.getEntitiesOfClass(GroundParcel.class,new AABB(eye,end).inflate(2),
                p -> p.decoration() && p.mode()==0 && p.isAlive())) {
            // Undo placement clearance for selection, including the network position rounding at cell edges.
            var contact = Placement.decorationSpace(parcel).inflate(.0015,0,.0015).clip(eye,end);
            if (contact.isEmpty()) continue;
            double distance = eye.distanceToSqr(contact.get());
            if (distance >= best) continue;
            best = distance;
            result = parcel.reef() && !player.isCreative() ? null : new Target(parcel.blockPosition(),parcel.getId());
        }
        return result;
    }

    private static boolean canMove(ServerPlayer player) {
        return emptyHands(player) && Showcase.heldSlot(player)==-1 && !BackpackTools.hasTongs(player);
    }

    private static boolean valid(ServerPlayer player, Target expected, boolean moving) {
        return ParcelActions.canPickUp(player) && (!moving || canMove(player)) && expected.equals(target(player))
                && player.level().mayInteract(player,expected.pos);
    }

    static void clear(ServerPlayer player) {
        holds.remove(player.getUUID());
        moves.remove(player.getUUID());
    }

    static void handle(ServerPlayer player, Request request) {
        var id = player.getUUID();
        var hold = holds.get(id);
        boolean moving = request.phase == Phase.START_MOVE || request.phase == Phase.FINISH && hold != null && hold.moving;
        if (request.phase==Phase.CANCEL || !valid(player,request.target,moving)) {
            clear(player);
            return;
        }
        if (request.phase==Phase.START || request.phase==Phase.START_MOVE) {
            moves.remove(id);
            holds.put(id,new Hold(request.target,player.level().getGameTime(),moving,false));
        } else {
            if (hold == null || !hold.target.equals(request.target)
                    || player.level().getGameTime() - hold.start < HOLD_TICKS - FINISH_GRACE_TICKS) {
                clear(player);
                return;
            }
            holds.put(id,new Hold(hold.target,hold.start,hold.moving,true));
        }
    }

    static void tick(ServerPlayer player) {
        var hold = holds.get(player.getUUID());
        if (hold==null) return;
        var level = player.serverLevel();
        long elapsed = level.getGameTime()-hold.start;
        if (elapsed>HOLD_TICKS+40 || !valid(player,hold.target,hold.moving)) {
            clear(player);
            return;
        }
        if (!hold.finished || elapsed<HOLD_TICKS) return;
        clear(player);
        var target = hold.target;
        if (hold.moving) {
            var move = DecorationMove.capture(level, target);
            if (move != null && move.available(player)) {
                moves.put(player.getUUID(), move);
                DialogChannel.send(player, "reposition", Long.toString(target.pos.asLong()), Integer.toString(target.entity));
            }
        } else if (target.entity!=0) {
            if (level.getEntity(target.entity) instanceof GroundParcel parcel) parcel.collectDecoration(player);
        } else {
            var state = CarpetFurniture.top(level, target.pos);
            if (state.getBlock() instanceof FurnitureBlock part) part.collect(player,target.pos,state);
        }
    }

    static void confirmMove(ServerPlayer player, Placement.Request request) {
        var move = moves.get(player.getUUID());
        if (move == null || !canMove(player) || !ParcelActions.canPickUp(player) || !move.available(player)) {
            moves.remove(player.getUUID());
            DialogChannel.send(player,"placed",Integer.toString(Placement.MOVE),"false");
            return;
        }
        if (!move.place(player, request)) {
            Placement.failure(player);
            return;
        }
        moves.remove(player.getUUID());
        DialogChannel.send(player,"placed",Integer.toString(Placement.MOVE),"false");
    }
}
