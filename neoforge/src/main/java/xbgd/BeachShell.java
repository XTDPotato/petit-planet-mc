package xbgd;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.levelgen.Heightmap;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.common.Tags;
import net.neoforged.neoforge.event.EventHooks;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;

final class BeachShell extends BeachFind {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(Xbgd.ID);
    static final DeferredBlock<BeachShell> BLOCK = BLOCKS.register("beach_shell", BeachShell::new);
    static final DeferredBlock<BeachFind> CORAL = BLOCKS.register("beach_coral_branch",
            () -> new BeachFind("coral_branch", box(2, 0, 1, 14, 3, 15)));
    static final DeferredBlock<DriftingStar> DRIFTING_STAR = BLOCKS.register("beach_drifting_star", DriftingStar::new);
    static final BooleanProperty SPIRAL = BooleanProperty.create("spiral");
    private static final VoxelShape FAN_SHAPE = box(3.5, 0, 4.5, 12.5, 2, 11.5);
    private static final VoxelShape SPIRAL_SHAPE = box(4.5, 0, 5, 11.5, 3, 11);

    private BeachShell() {
        super("shell_fragments", FAN_SHAPE);
        registerDefaultState(defaultBlockState().setValue(SPIRAL, false));
    }

    static void register(IEventBus bus) {
        BLOCKS.register(bus);
        DriftingStar.TYPES.register(bus);
    }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        super.createBlockStateDefinition(builder);
        builder.add(SPIRAL);
    }

    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos,
                                            CollisionContext context) {
        return state.getValue(SPIRAL) ? SPIRAL_SHAPE : super.getShape(state, level, pos, context);
    }

    static BlockState washedUp(RandomSource random) {
        // One in ten finds is a star. Split the rest evenly between the original three finds.
        int variant = random.nextInt(10);
        var find = variant == 9 ? DRIFTING_STAR.get().defaultBlockState()
                : variant >= 6 ? CORAL.get().defaultBlockState()
                : BLOCK.get().defaultBlockState().setValue(SPIRAL, variant >= 3);
        return find.setValue(REVERSED, random.nextBoolean());
    }

    // Revisit loaded shores, including beaches in existing saves, independently of the creature cap.
    static void scatter(ServerLevel level, BlockPos origin) {
        var random = level.getRandom();
        for (int i = 0; i < 16; ++i) {
            var column = origin.offset(random.nextInt(49) - 24, 0, random.nextInt(49) - 24);
            if (!level.hasChunkAt(column) || !level.isPositionEntityTicking(column)) continue;
            var pos = level.getHeightmapPos(Heightmap.Types.MOTION_BLOCKING_NO_LEAVES, column);
            if (Math.abs(pos.getY() - origin.getY()) > 12 || !canWashUp(level, pos)
                    || level.getNearestPlayer(pos.getX() + .5, pos.getY(), pos.getZ() + .5, 6, false) != null) continue;
            if (level.setBlockAndUpdate(pos, washedUp(random))) return;
        }
    }

    static boolean canWashUp(ServerLevel level, BlockPos pos) {
        if (!level.hasChunkAt(pos) || !level.getWorldBorder().isWithinBounds(pos)
                || !level.isEmptyBlock(pos) || level.isOutsideBuildHeight(pos)) return false;
        var ground = level.getBlockState(pos.below());
        if (!(ground.is(BlockTags.SAND) || ground.is(Tags.Blocks.SANDS))
                || ShoreSpecies.bank(level, pos).seaDistance() > 3
                || !level.getEntitiesOfClass(GroundParcel.class, new AABB(pos)).isEmpty()) return false;
        for (var cell : BlockPos.betweenClosed(pos.offset(-5, -1, -5), pos.offset(5, 1, 5))) {
            if (level.hasChunkAt(cell) && level.getBlockState(cell).getBlock() instanceof BeachFind) return false;
        }
        return true;
    }

    static boolean inhabited(RandomSource random) { return random.nextInt(10) < 3; }

    private static boolean canHideInShell(ShoreSpecies species) {
        var motion = species.motion;
        return motion != null && (motion.sideWalk() || motion == ShoreMotion.HERMIT
                || PrawnBurrow.applies(motion) || motion == ShoreMotion.MANTIS);
    }

    static boolean reveal(ServerLevel level, BlockPos pos) {
        if (!level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING)
                || !level.hasChunkAt(pos) || !level.isEmptyBlock(pos)) return false;
        var chosen = ShoreSpecies.selectOnBank(level, pos, BeachShell::canHideInShell);
        if (chosen == null) return false;
        var guest = chosen.entity.get().create(level);
        if (guest == null) return false;
        guest.moveTo(Vec3.atBottomCenterOf(pos), level.getRandom().nextFloat() * 360, 0);
        if (!level.noCollision(guest)) return false;
        EventHooks.finalizeMobSpawn(guest, level, level.getCurrentDifficultyAt(pos), MobSpawnType.TRIGGERED, null);
        if (!level.addFreshEntity(guest)) return false;
        guest.setDeltaMovement(0, .12, 0);
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, level.getBlockState(pos.below())),
                guest.getX(), guest.getY() + .04, guest.getZ(), 8, .13, .035, .13, .035);
        return true;
    }
}
