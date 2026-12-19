package xbgd;

import java.util.HashMap;
import java.util.Map;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;

// The source stays in the world until the server accepts the new footprint.
record DecorationMove(DecorationPickup.Target source, ItemStack item, int rotation, Vec3 point,
                      Map<BlockPos,BlockState> underneath) {
    static DecorationMove capture(Level level, DecorationPickup.Target source) {
        if (source.entity() != 0) {
            if (!(level.getEntity(source.entity()) instanceof GroundParcel p) || !p.decoration()
                    || !p.isAlive() || p.mode() != 0 || !p.blockPosition().equals(source.pos())) return null;
            return new DecorationMove(source, p.display().copy(), Math.floorMod(Math.round(p.getYRot()/90),4),
                    p.position(), Map.of());
        }
        var origin = source.pos();
        var state = CarpetFurniture.top(level, origin);
        if (!(state.getBlock() instanceof FurnitureBlock part) || part.index != 0) return null;
        int turn = state.getValue(FurnitureBlock.TURN);
        var below = new HashMap<BlockPos,BlockState>();
        for (var cell : part.design.cells()) {
            var pos = origin.offset(cell.offset(turn));
            below.put(pos, level.getBlockEntity(pos) instanceof CarpetFurniture.Layers layers
                    ? layers.bottom : Blocks.AIR.defaultBlockState());
        }
        return new DecorationMove(source, StarRewards.item(part.design.id()), turn,
                part.design.center(origin,turn), Map.copyOf(below));
    }

    boolean available(ServerPlayer player) {
        var level = player.serverLevel();
        var pos = source.pos();
        if (!level.hasChunkAt(pos) || !level.mayInteract(player,pos)) return false;
        if (source.entity() != 0) {
            return level.getEntity(source.entity()) instanceof GroundParcel p && p.isAlive() && p.mode()==0
                    && p.decoration() && (!p.reef() || player.isCreative()) && p.position().equals(point)
                    && ItemStack.isSameItemSameComponents(item,p.display());
        }
        var state = CarpetFurniture.top(level,pos);
        return state.getBlock() instanceof FurnitureBlock part && part.index == 0 && part.design == Furniture.get(item)
                && part.canModify(player,pos,rotation);
    }

    boolean place(ServerPlayer player, Placement.Request request) {
        var level = player.serverLevel();
        int turn = request.rotation();
        if (turn < 0 || turn > 3) return false;
        var target = Placement.target(player,item,turn,this);
        if (!Placement.matchesRequestedTarget(target,request.point())
                || !level.mayInteract(player, BlockPos.containing(target.point().add(0,-.01,0)))) return false;
        if (source.entity() != 0) {
            if (!(level.getEntity(source.entity()) instanceof GroundParcel parcel)) return false;
            parcel.moveTo(target.point(), turn * 90, 0);
            parcel.setDeltaMovement(Vec3.ZERO);
            return true;
        }
        var design = Furniture.get(item);
        var old = CarpetFurniture.top(level,source.pos());
        boolean lit = !design.lamp() || old.getValue(LampBlock.LIT);
        // Overlapping moves and in-place rotations have already been checked against the exposed floor.
        FurnitureBlock.removeGroup(level,source.pos(),design,rotation);
        if (Furniture.install(level,player,design,target.point(),turn,lit)) return true;
        Furniture.writeCells(level,source.pos(),design,rotation,lit);
        return false;
    }
}
