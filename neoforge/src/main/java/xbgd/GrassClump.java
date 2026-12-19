package xbgd;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

final class GrassClump extends Block {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(Xbgd.ID);
    static final net.neoforged.neoforge.registries.DeferredBlock<GrassClump> BLOCK =
            BLOCKS.register("grass_clump", GrassClump::new);
    static final net.neoforged.neoforge.registries.DeferredItem<net.minecraft.world.item.BlockItem> ITEM =
            Xbgd.ITEMS.registerSimpleBlockItem(BLOCK);
    private static final VoxelShape SHAPE = box(0.25, 0, 0.25, 15.75, 10, 15.75);

    private GrassClump() {
        super(Properties.of().noCollission().instabreak().sound(SoundType.GRASS).noLootTable());
    }

    static void register(IEventBus bus) { BLOCKS.register(bus); }

    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPE;
    }

    @Override protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        var support = pos.below();
        return level.getBlockState(support).isFaceSturdy(level, support, Direction.UP);
    }

    @Override protected BlockState updateShape(BlockState state, Direction direction, BlockState neighbor,
                                               LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        return direction == Direction.DOWN && !canSurvive(state, level, pos) ? Blocks.AIR.defaultBlockState()
                : super.updateShape(state, direction, neighbor, level, pos, neighborPos);
    }
}
