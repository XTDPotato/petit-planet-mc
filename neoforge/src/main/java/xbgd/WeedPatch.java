package xbgd;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.MobSpawnType;
import net.neoforged.neoforge.event.EventHooks;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredItem;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.List;

final class WeedPatch extends Block {
    static final String ITEM_ID = "plant_199";
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(Xbgd.ID);
    private static final VoxelShape SHAPE = box(1, 0, 1, 15, 10, 15);
    static final DeferredBlock<WeedPatch> BLOCK = BLOCKS.register("weed", WeedPatch::new);
    static final DeferredItem<BlockItem> BLOCK_ITEM = Xbgd.ITEMS.registerSimpleBlockItem(BLOCK);
    static final DeferredItem<Item> ITEM = Xbgd.ITEMS.registerSimpleItem(ITEM_ID);

    private WeedPatch() {
        super(Properties.of().noCollission().instabreak().sound(SoundType.GRASS).noLootTable());
    }

    static void register(IEventBus bus) {
        BLOCKS.register(bus);
    }

    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos,
                                            CollisionContext context) {
        return SHAPE;
    }

    @Override protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        BlockPos below = pos.below();
        return level.getBlockState(below).isFaceSturdy(level, below, Direction.UP);
    }

    @Override protected BlockState updateShape(BlockState state, Direction direction, BlockState neighbor,
                                               LevelAccessor level, BlockPos pos,
                                               BlockPos neighborPos) {
        return direction == Direction.DOWN && !canSurvive(state, level, pos) ? Blocks.AIR.defaultBlockState()
                : super.updateShape(state, direction, neighbor, level, pos, neighborPos);
    }

    static BlockPos nearest(Player player) {
        var level = player.level();
        double radius = PickupRange.radius(player);
        var center = player.blockPosition();
        int reach = (int) Math.ceil(radius);
        double best = Double.POSITIVE_INFINITY;
        BlockPos nearest = null;
        for (var pos : BlockPos.betweenClosed(center.offset(-reach, -reach, -reach),
                center.offset(reach, reach, reach))) {
            if (!level.hasChunkAt(pos)) continue;
            var state = level.getBlockState(pos);
            if (!state.is(BLOCK.get()) && !(state.getBlock() instanceof BeachFind)) continue;
            Vec3 target = Vec3.atBottomCenterOf(pos).add(0, .18, 0);
            double dx = target.x - player.getX(), dy = target.y - player.getY(), dz = target.z - player.getZ();
            double horizontal = dx * dx + dz * dz;
            double distance = horizontal + dy * dy;
            if (distance >= best || horizontal > radius * radius || Math.abs(dy) > radius) continue;
            if (level.clip(new ClipContext(player.getEyePosition(), target, ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE, player)).getType() != HitResult.Type.MISS) continue;
            best = distance;
            nearest = pos.immutable();
        }
        return nearest;
    }

    static void pickUp(ServerPlayer player) {
        if (!ParcelActions.canPickUp(player)) return;
        BlockPos pos = nearest(player);
        if (pos == null) return;
        Level level = player.level();
        var state = level.getBlockState(pos);
        if (!level.mayInteract(player, pos) || !level.removeBlock(pos, false)) return;
        if (state.getBlock() instanceof BeachFind find) {
            find.collect(player, pos, state);
            return;
        }
        ParcelActions.beginWeed(player);
        collectRemoved(player, pos, state);
    }

    // The shovel already has its own player animation. Only F starts the hand-picking pose.
    static void collectRemoved(ServerPlayer player, BlockPos pos, BlockState state) {
        var level = player.serverLevel();
        WeedLift.spawn(level, pos, state);
        level.playSound(null, pos, SoundType.GRASS.getBreakSound(), SoundSource.BLOCKS, .65f, 1.14f);
        Xbgd.pickUp(player, List.of(new ItemStack(ITEM.get())));
        revealAnt(level, pos, level.random.nextInt(10));
    }

    private static final List<ShoreSpecies> ANTS = ShoreSpecies.all().stream()
            .filter(species -> "5".equals(species.landGroup())).toList();

    static ShoreCrab revealAnt(ServerLevel level, BlockPos pos, int roll) {
        if (roll != 0 || ANTS.isEmpty()) return null;
        var ant = ANTS.get(level.random.nextInt(ANTS.size())).entity.get().create(level);
        if (ant == null) return null;
        ant.moveTo(Vec3.atBottomCenterOf(pos), level.random.nextFloat() * 360, 0);
        if (!level.noCollision(ant)) return null;
        EventHooks.finalizeMobSpawn(ant, level, level.getCurrentDifficultyAt(pos), MobSpawnType.TRIGGERED, null);
        return level.addFreshEntity(ant) ? ant : null;
    }
}
