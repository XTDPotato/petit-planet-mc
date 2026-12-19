package xbgd;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.SoundType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

final class ShovelGround extends Block {
    static final int DIG_TICKS = 30, FILL_TICKS = 21, DIG_HIT = 15, FILL_HIT = 11;
    private static final double REACH = 4;
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(Xbgd.ID);
    static final DeferredBlock<ShovelGround> MOUND =
            BLOCKS.register("meteor_mound", () -> new ShovelGround(5));
    static final DeferredBlock<ShovelGround> HOLE =
            BLOCKS.register("shovel_hole", () -> new ShovelGround(3));
    private static final Map<UUID, Work> WORK = new HashMap<>();
    enum Stroke {
        DIG(DIG_HIT, DIG_TICKS), FILL(FILL_HIT, FILL_TICKS), MISS(8, 28), BOUNCE(7, 19);

        final int hit, ticks;
        Stroke(int hit, int ticks) {
            this.hit = hit;
            this.ticks = ticks;
        }

        boolean changesGround() { return this == DIG || this == FILL; }
    }

    record Aim(BlockPos pos, Stroke stroke) {}
    private record Work(ServerLevel level, BlockPos pos, BlockState original, long start, Stroke stroke, int tier) {
        boolean fill() { return stroke == Stroke.FILL; }
    }

    private final VoxelShape shape;

    private ShovelGround(int height) {
        super(Properties.of().noCollission().instabreak().noLootTable().sound(SoundType.GRAVEL));
        shape = box(1, 0, 1, 15, height, 15);
    }

    static void register(IEventBus bus) { BLOCKS.register(bus); }

    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return shape;
    }

    @Override protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        return level.getBlockState(pos.below()).is(Blocks.GRASS_BLOCK);
    }

    @Override protected BlockState updateShape(BlockState state, Direction direction, BlockState neighbor,
                                               LevelAccessor level, BlockPos pos, BlockPos neighborPos) {
        return direction == Direction.DOWN && !canSurvive(state, level, pos) ? Blocks.AIR.defaultBlockState()
                : super.updateShape(state, direction, neighbor, level, pos, neighborPos);
    }

    static BlockPos target(Player player) {
        var aim = aim(player);
        return aim.stroke().changesGround() ? aim.pos() : null;
    }

    static Aim aim(Player player) {
        var eye = player.getEyePosition();
        var level = player.level();
        var hit = level.clip(new ClipContext(eye, eye.add(player.getLookAngle().scale(REACH)),
                ClipContext.Block.OUTLINE, ClipContext.Fluid.ANY, player));
        var pos = hit.getBlockPos();
        if (hit.getType() != HitResult.Type.BLOCK) return new Aim(pos, Stroke.MISS);
        var state = level.getBlockState(pos);
        if (state.is(HOLE.get())) return new Aim(pos, Stroke.FILL);
        if (state.is(MOUND.get()) || isCrop(state)) return new Aim(pos, Stroke.DIG);
        if (state.is(WeedPatch.BLOCK.get()) && level.getBlockState(pos.below()).is(Blocks.GRASS_BLOCK))
            return new Aim(pos, Stroke.DIG);
        if (hit.getDirection() == Direction.UP) {
            if (state.is(Blocks.GRASS_BLOCK)) {
                var above = level.getBlockState(pos.above());
                if (above.isAir() || above.is(WeedPatch.BLOCK.get())) return new Aim(pos.above(), Stroke.DIG);
            }
            if (!state.getCollisionShape(level, pos).isEmpty()) return new Aim(pos, Stroke.BOUNCE);
        }
        return new Aim(pos, Stroke.MISS);
    }

    private static boolean isCrop(BlockState state) {
        return state.getBlock() instanceof net.minecraft.world.level.block.CropBlock
                || state.getBlock() instanceof net.minecraft.world.level.block.StemBlock
                || state.getBlock() instanceof net.minecraft.world.level.block.AttachedStemBlock
                || state.getBlock() instanceof SeasonCrop
                || state.is(Blocks.NETHER_WART);
    }

    static boolean busy(ServerPlayer player) { return WORK.containsKey(player.getUUID()) || PrecisionPlanting.busy(player); }
    static void clear(ServerPlayer player) {
        WORK.remove(player.getUUID());
        PrecisionPlanting.clear(player);
    }

    static boolean holding(ServerPlayer player) {
        return Showcase.holdingShovel(player) || player.getMainHandItem().is(Xbgd.SHOVEL.get());
    }

    static void start(ServerPlayer player) {
        if (!holding(player) || !BackpackTools.canSwitch(player)
                || !Exhaustion.onPress(player, player.isCreative() || Xbgd.state(player).canCatch())
                || !player.onGround()) return;
        var aim = aim(player);
        var pos = aim.pos();
        var level = player.serverLevel();
        if (aim.stroke() != Stroke.MISS && (!level.getWorldBorder().isWithinBounds(pos)
                || !level.mayInteract(player, pos))) return;
        var state = aim.stroke() == Stroke.MISS ? Blocks.AIR.defaultBlockState() : level.getBlockState(pos);
        long now = level.getGameTime();
        int tier = aim.stroke().changesGround() ? MealBonuses.tier(player, MealBonus.Kind.TILLING) : 0;
        WORK.put(player.getUUID(), new Work(level, pos, state, now, aim.stroke(), tier));
        MealNetwork.syncShovel(player, pos, now, aim.stroke(), tier);
    }

    static void tick(ServerPlayer player) {
        PrecisionPlanting.tick(player);
        Work work = WORK.get(player.getUUID());
        if (work == null) return;
        if (!player.isAlive() || player.isSpectator() || player.serverLevel() != work.level()) {
            clear(player);
            return;
        }
        long age = work.level().getGameTime() - work.start();
        if (age == MealBonuses.fasterWorkTicks(work.stroke().hit, work.tier())) {
            if (work.stroke().changesGround()) finish(player, work);
            else if (work.stroke() == Stroke.BOUNCE && holding(player)
                    && work.level().getBlockState(work.pos()) == work.original()) {
                var pos = work.pos();
                var sound = work.original().getSoundType(work.level(), pos, player);
                work.level().playSound(null, pos, sound.getHitSound(), SoundSource.BLOCKS, .9f, 1.35f);
                double y = pos.getY() + work.original().getCollisionShape(work.level(), pos).max(Direction.Axis.Y);
                work.level().sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, work.original()),
                        pos.getX() + .5, y + .04, pos.getZ() + .5, 7, .16, .045, .16, .085);
            }
        }
        if (age >= MealBonuses.fasterWorkTicks(work.stroke().ticks, work.tier())) clear(player);
    }

    private static void finish(ServerPlayer player, Work work) {
        var level = work.level();
        var pos = work.pos();
        if (!holding(player) || !level.hasChunkAt(pos) || !level.mayInteract(player, pos)
                || level.getBlockState(pos) != work.original()
                || player.getEyePosition().distanceToSqr(pos.getCenter()) > (REACH + .6) * (REACH + .6)) return;
        if (isCrop(work.original())) {
            if (Exhaustion.canWork(player) && player.gameMode.destroyBlock(pos)
                    && !level.getBlockState(pos).is(work.original().getBlock())) Exhaustion.chargeWork(player);
            return;
        }
        if (!level.getBlockState(pos.below()).is(Blocks.GRASS_BLOCK)
                || !work.fill() && !Exhaustion.canWork(player)) return;
        boolean ore = work.original().is(MOUND.get());
        if (!level.setBlockAndUpdate(pos, work.fill() ? Blocks.AIR.defaultBlockState() : HOLE.get().defaultBlockState())) return;
        if (!work.fill()) Exhaustion.chargeWork(player);
        level.playSound(null, pos, work.fill() ? SoundEvents.GRAVEL_PLACE : SoundEvents.SHOVEL_FLATTEN,
                SoundSource.BLOCKS, .85f, work.fill() ? .82f : 1.1f);
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.DIRT.defaultBlockState()),
                pos.getX() + .5, pos.getY() + .18, pos.getZ() + .5, work.fill() ? 13 : 22, .27, .12, .27, .09);
        if (work.original().is(WeedPatch.BLOCK.get())) {
            WeedPatch.collectRemoved(player, pos, work.original());
        } else if (ore) {
            Xbgd.pickUp(player, List.of(new ItemStack(Xbgd.METEOR_ORE.get(), 2)));
            MealNetwork.revealOre(player, pos, level.getGameTime());
        }
    }
}
