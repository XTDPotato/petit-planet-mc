package xbgd;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtUtils;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.Shapes;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

// Only furniture placed on rugs uses these cells. Both layers keep their original part and rotation.
final class CarpetFurniture extends Block implements EntityBlock {
    static final double HEIGHT = 1.0 / 16;
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(Xbgd.ID);
    private static final java.util.function.Supplier<CarpetFurniture> BLOCK =
            BLOCKS.register("carpet_furniture", CarpetFurniture::new);
    private static final DeferredRegister<BlockEntityType<?>> TYPES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, Xbgd.ID);
    static final java.util.function.Supplier<BlockEntityType<Layers>> TYPE = TYPES.register("carpet_furniture",
            () -> BlockEntityType.Builder.of(Layers::new, BLOCK.get()).build(null));

    static void register(IEventBus bus) {
        BLOCKS.register(bus);
        TYPES.register(bus);
    }

    private CarpetFurniture() {
        super(Properties.of().strength(1.5f).noLootTable().dynamicShape().noOcclusion()
                .pushReaction(PushReaction.BLOCK).lightLevel(s -> s.getValue(BlockStateProperties.LEVEL)));
    }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(BlockStateProperties.LEVEL);
    }

    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) {
        return new Layers(pos, state);
    }

    @Override protected RenderShape getRenderShape(BlockState state) { return RenderShape.INVISIBLE; }

    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return level.getBlockEntity(pos) instanceof Layers layers ? layers.shape : Shapes.empty();
    }

    @Override public ItemStack getCloneItemStack(LevelReader level, BlockPos pos, BlockState state) {
        return top(level, pos).getBlock() instanceof FurnitureBlock part
                ? StarRewards.item(part.design.id()) : ItemStack.EMPTY;
    }

    static boolean rug(BlockState state) {
        return state.getBlock() instanceof FurnitureBlock part && part.design.carpet();
    }

    static BlockState top(BlockGetter level, BlockPos pos) {
        var state = level.getBlockState(pos);
        return state.getBlock() instanceof CarpetFurniture && level.getBlockEntity(pos) instanceof Layers layers
                ? layers.upper : state;
    }

    static boolean put(Level level, BlockPos pos, BlockState upper) {
        var bottom = level.getBlockState(pos);
        if (!bottom.isAir() && !rug(bottom)) return false;
        var state = BLOCK.get().defaultBlockState().setValue(BlockStateProperties.LEVEL, upper.getLightEmission(level, pos));
        if (!level.setBlock(pos, state, UPDATE_CLIENTS | UPDATE_KNOWN_SHAPE)) return false;
        if (!(level.getBlockEntity(pos) instanceof Layers layers)) {
            level.setBlock(pos, bottom, UPDATE_ALL);
            return false;
        }
        layers.set(bottom, upper);
        layers.setChanged();
        level.sendBlockUpdated(pos, state, state, UPDATE_CLIENTS);
        return true;
    }

    static void updateLamp(Level level, BlockPos pos, BlockState upper) {
        if (level.getBlockEntity(pos) instanceof Layers layers) {
            layers.set(layers.bottom, upper);
            layers.setChanged();
            var state = layers.getBlockState();
            level.setBlock(pos, state.setValue(BlockStateProperties.LEVEL, upper.getLightEmission(level, pos)), UPDATE_ALL);
            level.sendBlockUpdated(pos, state, level.getBlockState(pos), UPDATE_CLIENTS);
        } else level.setBlock(pos, upper, UPDATE_ALL);
    }

    @Override protected void onRemove(BlockState state, Level level, BlockPos pos, BlockState next, boolean moving) {
        if (!level.isClientSide && !next.is(this) && !FurnitureBlock.removing()
                && level.getBlockEntity(pos) instanceof Layers layers) {
            FurnitureBlock.removeFrom(level, pos, layers.upper);
            FurnitureBlock.removeFrom(level, pos, layers.bottom);
        }
        super.onRemove(state, level, pos, next, moving);
    }

    static final class Layers extends BlockEntity {
        BlockState bottom = Blocks.AIR.defaultBlockState();
        BlockState upper = Blocks.AIR.defaultBlockState();
        private VoxelShape shape = Shapes.empty();

        Layers(BlockPos pos, BlockState state) { super(TYPE.get(), pos, state); }

        void removeCarpet(Level level) {
            set(Blocks.AIR.defaultBlockState(), upper);
            setChanged();
            level.sendBlockUpdated(worldPosition, getBlockState(), getBlockState(), UPDATE_CLIENTS);
        }

        private void set(BlockState bottom, BlockState upper) {
            this.bottom = bottom;
            this.upper = upper;
            shape = Shapes.or(bottom.getShape(EmptyBlockGetter.INSTANCE, worldPosition),
                    upper.getShape(EmptyBlockGetter.INSTANCE, worldPosition).move(0, HEIGHT, 0));
        }

        @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider regs) {
            super.saveAdditional(tag, regs);
            tag.put("Carpet", NbtUtils.writeBlockState(bottom));
            tag.put("Furniture", NbtUtils.writeBlockState(upper));
        }

        @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider regs) {
            super.loadAdditional(tag, regs);
            var blocks = regs.lookupOrThrow(Registries.BLOCK);
            var rug = NbtUtils.readBlockState(blocks, tag.getCompound("Carpet"));
            var part = NbtUtils.readBlockState(blocks, tag.getCompound("Furniture"));
            set(rug(rug) ? rug : Blocks.AIR.defaultBlockState(),
                    part.getBlock() instanceof FurnitureBlock ? part : Blocks.AIR.defaultBlockState());
        }

        @Override public CompoundTag getUpdateTag(HolderLookup.Provider regs) { return saveWithoutMetadata(regs); }
        @Override public ClientboundBlockEntityDataPacket getUpdatePacket() {
            return ClientboundBlockEntityDataPacket.create(this);
        }
    }
}
