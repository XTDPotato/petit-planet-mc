package xbgd;

import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.RenderShape;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.registries.DeferredRegister;

final class DriftingStar extends BeachFind implements EntityBlock {
    static final DeferredRegister<BlockEntityType<?>> TYPES =
            DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, Xbgd.ID);
    static final java.util.function.Supplier<BlockEntityType<Anchor>> TYPE = TYPES.register("drifting_star",
            () -> BlockEntityType.Builder.of(Anchor::new, BeachShell.DRIFTING_STAR.get()).build(null));

    DriftingStar() {
        super("drifting_star", box(2, 2, 2, 14, 14, 14), 11);
    }

    @Override protected RenderShape getRenderShape(BlockState state) { return RenderShape.INVISIBLE; }
    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new Anchor(pos, state); }

    static final class Anchor extends BlockEntity {
        Anchor(BlockPos pos, BlockState state) { super(TYPE.get(), pos, state); }
    }
}
