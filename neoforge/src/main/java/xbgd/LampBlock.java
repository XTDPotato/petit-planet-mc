package xbgd;

import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

final class LampBlock extends FurnitureBlock {
    static final BooleanProperty LIT = BlockStateProperties.LIT;

    LampBlock(Furniture.Design design, int index) {
        super(design,index);
        // Existing saves have only "turn" and previously always emitted light.
        registerDefaultState(defaultBlockState().setValue(LIT,true));
    }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(LIT);
    }

    static BlockPos target(Player player) {
        var hit = player.pick(player.blockInteractionRange(),1,false);
        if (hit instanceof BlockHitResult block && hit.getType()==HitResult.Type.BLOCK
                && CarpetFurniture.top(player.level(), block.getBlockPos()).getBlock() instanceof LampBlock)
            return block.getBlockPos();
        return null;
    }

    static void use(ServerPlayer player, MealNetwork.LampRequest request) {
        var pos = request.pos();
        if (!ParcelActions.canPickUp(player) || !pos.equals(target(player))) return;
        var level = player.serverLevel();
        var state = CarpetFurniture.top(level, pos);
        if (!(state.getBlock() instanceof LampBlock lamp)) return;
        int r = state.getValue(TURN);
        var start = lamp.origin(pos,r);
        boolean lit = request.lit();
        if (state.getValue(LIT)==lit || !lamp.canModify(player,start,r)) return;
        for (var cell : lamp.design.cells()) {
            var p = start.offset(cell.offset(r));
            var part = CarpetFurniture.top(level,p);
            CarpetFurniture.updateLamp(level,p,part.setValue(LIT,lit));
        }
        level.playSound(null,pos,SoundEvents.LEVER_CLICK,SoundSource.BLOCKS,.4f,lit?.65f:.5f);
    }
}
