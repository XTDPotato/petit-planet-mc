package xbgd;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;

import java.util.List;

class BeachFind extends Block {
    static final BooleanProperty REVERSED = BooleanProperty.create("reversed");
    private final String item;
    private final VoxelShape outline;

    BeachFind(String item, VoxelShape outline) {
        this(item, outline, 0);
    }

    BeachFind(String item, VoxelShape outline, int light) {
        super(Properties.of().noCollission().instabreak().sound(SoundType.CALCITE).noLootTable()
                .lightLevel(state -> light));
        this.item = item;
        this.outline = outline;
        registerDefaultState(stateDefinition.any().setValue(REVERSED, false));
    }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(REVERSED);
    }

    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos,
                                            CollisionContext context) {
        return outline;
    }

    @Override protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        return level.getBlockState(pos.below()).isFaceSturdy(level, pos.below(), Direction.UP);
    }

    @Override protected BlockState updateShape(BlockState state, Direction side, BlockState neighbor,
                                               LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        return side == Direction.DOWN && !canSurvive(state, level, pos) ? Blocks.AIR.defaultBlockState()
                : super.updateShape(state, side, neighbor, level, pos, neighborPos);
    }

    void collect(ServerPlayer player, BlockPos pos, BlockState state) {
        ParcelActions.begin(player, true);
        WeedLift.spawn(player.serverLevel(), pos, state);
        player.level().playSound(null, pos, SoundType.CALCITE.getHitSound(), SoundSource.BLOCKS, .6f, 1.3f);
        Xbgd.pickUp(player, List.of(new ItemStack(BuiltInRegistries.ITEM.get(Xbgd.id(item)))));
    }
}
