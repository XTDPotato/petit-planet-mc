package xbgd;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

final class SurfaceOre extends Block {
    static final int FULL = 5;
    static final IntegerProperty REMAINING = IntegerProperty.create("remaining", 1, FULL);
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(Xbgd.ID);
    static final DeferredBlock<SurfaceOre> QUARTZ = BLOCKS.register("quartz_deposit", SurfaceOre::new);
    static final DeferredBlock<SurfaceOre> IRON = BLOCKS.register("iron_deposit", SurfaceOre::new);
    static final DeferredBlock<SurfaceOre> GOLDFLUX = BLOCKS.register("goldflux_deposit", SurfaceOre::new);
    static final DeferredItem<BlockItem> QUARTZ_ITEM = Xbgd.ITEMS.registerSimpleBlockItem(QUARTZ);
    static final DeferredItem<BlockItem> IRON_ITEM = Xbgd.ITEMS.registerSimpleBlockItem(IRON);
    static final DeferredItem<BlockItem> GOLDFLUX_ITEM = Xbgd.ITEMS.registerSimpleBlockItem(GOLDFLUX);
    private static final VoxelShape[] SHAPES = {
            box(3, 0, 3, 13, 3, 13), box(2, 0, 2, 14, 5, 14),
            box(2, 0, 2, 14, 7, 14), box(2, 0, 2, 14, 9, 14), box(2, 0, 2, 14, 11, 14)
    };

    private SurfaceOre() {
        super(Properties.of().noOcclusion().strength(1.4f, 4).sound(SoundType.STONE).noLootTable());
        registerDefaultState(defaultBlockState().setValue(REMAINING, FULL));
    }

    static void register(IEventBus bus) { BLOCKS.register(bus); }

    static boolean pileItem(net.minecraft.world.item.ItemStack stack) {
        return stack.is(QUARTZ_ITEM.get()) || stack.is(IRON_ITEM.get()) || stack.is(GOLDFLUX_ITEM.get());
    }

    static Item material(BlockState state, double roll) {
        if (!state.is(GOLDFLUX.get()) && roll < .1) return Xbgd.GOLDFLUX.get();
        if (state.getValue(REMAINING) == 5 || state.getValue(REMAINING) == 3) return Xbgd.MINED_STONE.get();
        if (state.is(GOLDFLUX.get())) return Xbgd.GOLDFLUX.get();
        return state.is(QUARTZ.get()) ? Xbgd.MINED_QUARTZ.get() : Xbgd.MINED_IRON.get();
    }

    static boolean chunk(net.minecraft.world.item.ItemStack stack) {
        return stack.is(Xbgd.MINED_QUARTZ.get()) || stack.is(Xbgd.MINED_IRON.get())
                || stack.is(Xbgd.MINED_STONE.get()) || stack.is(Xbgd.GOLDFLUX.get());
    }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(REMAINING);
    }

    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return SHAPES[state.getValue(REMAINING) - 1];
    }

    @Override protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        return level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP);
    }

    @Override protected BlockState updateShape(BlockState state, Direction direction, BlockState neighbor,
                                               LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        return direction == Direction.DOWN && !canSurvive(state, level, pos)
                ? Blocks.AIR.defaultBlockState() : super.updateShape(state, direction, neighbor, level, pos, neighborPos);
    }
}
