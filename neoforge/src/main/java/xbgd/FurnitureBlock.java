package xbgd;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;

class FurnitureBlock extends Block {
    static final IntegerProperty TURN = IntegerProperty.create("turn",0,3);
    private static final ThreadLocal<Boolean> REMOVING = ThreadLocal.withInitial(()->false);
    final Furniture.Design design;
    final int index;
    private final VoxelShape[] shapes = new VoxelShape[4];

    FurnitureBlock(Furniture.Design design, int index) {
        super(Properties.of().strength(1.5f).pushReaction(PushReaction.BLOCK).noOcclusion().dynamicShape()
                .noLootTable().lightLevel(s -> !design.lamp() || design.cells().get(index).bulb() && s.getValue(LampBlock.LIT)
                        ? design.light() : 0).sound(sound(design.material())));
        this.design=design;
        this.index=index;
        registerDefaultState(stateDefinition.any().setValue(TURN,0));
    }

    private static SoundType sound(String m) {
        if (m.startsWith("金属")) return SoundType.METAL;
        if (m.startsWith("玻璃")) return SoundType.GLASS;
        if (m.startsWith("石制") || m.startsWith("陶瓷")) return SoundType.STONE;
        if (m.startsWith("布艺") || m.startsWith("毛")) return SoundType.WOOL;
        return SoundType.WOOD;
    }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> builder) {
        builder.add(TURN);
    }

    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        int r = state.getValue(TURN);
        if (shapes[r]!=null) return shapes[r];
        VoxelShape combined = Shapes.empty();
        for (var b: design.cells().get(index).boxes()) {
            int x=b[0],z=b[2],u=b[3],v=b[5];
            for (int i=0;i<((r+2)&3);i++) {
                int oldX=x,oldU=u;
                x=16-v; u=16-z; z=oldX; v=oldU;
            }
            combined = Shapes.or(combined,box(x,b[1],z,u,b[4],v));
        }
        return shapes[r]=combined.optimize();
    }

    @Override public ItemStack getCloneItemStack(LevelReader level, BlockPos pos, BlockState state) {
        return StarRewards.item(design.id());
    }

    @Override public void playerDestroy(Level level, Player player, BlockPos pos, BlockState state,
                                        BlockEntity entity, ItemStack tool) {
        super.playerDestroy(level,player,pos,state,entity,tool);
        if (player instanceof ServerPlayer server && !player.isCreative())
            Xbgd.pickUp(server,List.of(StarRewards.item(design.id())));
    }

    final BlockPos origin(BlockPos pos,int r) { return pos.subtract(design.cells().get(index).offset(r)); }

    private static boolean matches(BlockState state, Furniture.Design d, int i, int r) {
        return state.is(d.state(i,r).getBlock()) && state.getValue(TURN)==r;
    }

    final boolean canModify(ServerPlayer player, BlockPos start, int r) {
        var level = player.serverLevel();
        for (int i=0;i<design.cells().size();i++) {
            var p=start.offset(design.cells().get(i).offset(r));
            if (!level.hasChunkAt(p) || !level.mayInteract(player,p) || !matches(CarpetFurniture.top(level,p),design,i,r)) return false;
        }
        return true;
    }

    void collect(ServerPlayer player, BlockPos pos, BlockState state) {
        var level = player.serverLevel();
        int r = state.getValue(TURN);
        var start = origin(pos,r);
        if (!canModify(player,start,r)) return;
        removeGroup(level,start,design,r);
        ParcelActions.begin(player,true);
        Xbgd.pickUp(player,List.of(StarRewards.item(design.id())));
    }

    @Override protected void onRemove(BlockState state,Level level,BlockPos p,BlockState next,boolean moving) {
        super.onRemove(state,level,p,next,moving);
        if (!level.isClientSide && !next.is(this) && !removing()
                && !(design.carpet() && next.getBlock() instanceof CarpetFurniture)) removeFrom(level,p,state);
    }

    static boolean removing() { return REMOVING.get(); }

    static void removeFrom(Level level, BlockPos pos, BlockState state) {
        if (!(state.getBlock() instanceof FurnitureBlock part)) return;
        int r = state.getValue(TURN);
        removeGroup(level,part.origin(pos,r),part.design,r);
    }

    static void removeGroup(Level level,BlockPos start,Furniture.Design d,int r) {
        REMOVING.set(true);
        try {
            for (int i=d.cells().size()-1;i>=0;i--) {
                BlockPos p=start.offset(d.cells().get(i).offset(r));
                if (level.getBlockState(p).getBlock() instanceof CarpetFurniture
                        && level.getBlockEntity(p) instanceof CarpetFurniture.Layers layers) {
                    if (matches(layers.upper,d,i,r)) level.setBlockAndUpdate(p,layers.bottom);
                    else if (matches(layers.bottom,d,i,r)) layers.removeCarpet(level);
                } else if (matches(level.getBlockState(p),d,i,r)) level.removeBlock(p,false);
            }
        } finally { REMOVING.remove(); }
    }
}
