package xbgd;

import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.item.context.UseOnContext;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.CropBlock;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.level.block.StemBlock;
import net.minecraft.world.level.block.SaplingBlock;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;
import net.minecraft.core.Direction;
import net.minecraft.core.BlockPos;
import net.minecraft.world.entity.player.Player;

final class PrecisionPlanting {
    static final int INVENTORY_SLOTS = 36;
    static final int HARVEST_REQUEST = -1;
    private static final java.util.Map<java.util.UUID, Work> WORK = new java.util.HashMap<>();
    record Plot(BlockPos surface, boolean valid) {}

    static boolean showCultivatedPlot(BlockGetter level, Plot plot) {
        return plot.valid() && level.getBlockState(plot.surface().below()).is(Blocks.FARMLAND);
    }
    private record Work(net.minecraft.server.level.ServerLevel level, int slot, boolean batch,
                        ItemStack stack, BlockHitResult hit, Direction facing, long start, Action action,
                        boolean hasTarget, int tier) {}

    enum Action {
        SOW(24, 24 + ShovelGround.FILL_TICKS - ShovelGround.FILL_HIT),
        WATER(12, 25), FEED(10, 21);

        final int impact, duration;
        Action(int impact, int duration) { this.impact = impact; this.duration = duration; }
        static Action of(ItemStack stack) {
            return stack.is(Items.WATER_BUCKET) ? WATER : CropFertilizer.of(stack) != CropFertilizer.NONE ? FEED : SOW;
        }
    }

    static boolean busy(ServerPlayer player) { return WORK.containsKey(player.getUUID()); }
    static void clear(ServerPlayer player) { WORK.remove(player.getUUID()); }

    static boolean seed(ItemStack stack) {
        return CropCompatibility.externalSeedFamily(stack) >= 0
                || stack.getItem() instanceof BlockItem item
                && (item.getBlock() instanceof CropBlock || item.getBlock() instanceof StemBlock
                || item.getBlock() instanceof SeasonCrop
                || directPlant(stack) || item.getBlock().defaultBlockState().is(BlockTags.FLOWERS));
    }

    private static boolean directPlant(ItemStack stack) {
        return stack.is(GrassClump.ITEM.get())
                || stack.getItem() instanceof BlockItem item && (item.getBlock() instanceof SaplingBlock || item.getBlock() instanceof OrchardTree);
    }

    private static boolean flower(ItemStack stack) {
        return stack.getItem() instanceof BlockItem item && item.getBlock().defaultBlockState().is(BlockTags.FLOWERS);
    }

    static boolean treatment(ItemStack stack) {
        return stack.is(Items.WATER_BUCKET) || CropFertilizer.of(stack) != CropFertilizer.NONE;
    }

    static BlockHitResult hit(Player player) {
        var eye = player.getEyePosition();
        return player.level().clip(new ClipContext(eye, eye.add(player.getLookAngle().scale(4)),
                ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
    }

    static BlockPos soil(Player player, BlockHitResult hit, boolean water) {
        if (hit.getType() != HitResult.Type.BLOCK) return null;
        var level = player.level();
        var pos = hit.getBlockPos();
        var state = level.getBlockState(pos);
        if (water) {
            var surface = level.getBlockState(pos.below()).is(Blocks.FARMLAND) ? pos : pos.above();
            return canWater(level, surface) ? surface.below() : null;
        }
        if (state.is(ShovelGround.HOLE.get()) && level.getBlockState(pos.below()).is(Blocks.GRASS_BLOCK)) return pos.below();
        if (!level.isEmptyBlock(pos.above())) return null;
        return state.is(Blocks.FARMLAND) || state.is(Blocks.GRASS_BLOCK) && hit.getDirection() == Direction.UP
                ? pos : null;
    }

    private static boolean canWater(BlockGetter level, BlockPos surface) {
        var ground = level.getBlockState(surface.below());
        if (!ground.is(Blocks.FARMLAND)) return false;
        var crop = level.getBlockState(surface);
        // Seasonal crops track their own watering day, independently of vanilla soil moisture.
        if (crop.getBlock() instanceof SeasonCrop) return SeasonCrop.canWater(crop);
        return ground.getValue(FarmBlock.MOISTURE) == 0
                && (crop.isAir() || crop.getBlock() instanceof CropBlock || crop.getBlock() instanceof StemBlock);
    }

    static java.util.List<Plot> plots(Player player, BlockHitResult hit, ItemStack stack) {
        if (hit.getType() != HitResult.Type.BLOCK) return java.util.List.of();
        if (stack.getItem() instanceof BlockItem item && item.getBlock() instanceof OrchardTree)
            return preview(player, hit, stack);
        var level = player.level();
        var at = hit.getBlockPos();
        var center = level.getBlockState(at.below()).is(Blocks.FARMLAND) ? at : at.above();
        var forward = player.getDirection();
        var side = forward.getClockWise();
        boolean watering = stack.is(Items.WATER_BUCKET);
        var cells = new java.util.ArrayList<Plot>(6);
        for (int row = 0; row < 2; row++) for (int col : new int[]{0, -1, 1}) {
            var surface = center.relative(forward, row).relative(side, col);
            if (watering) {
                // Keep the rectangle anchored even when the middle plot is already wet.
                var soil = surface.below();
                boolean valid = level.hasChunkAt(soil) && level.getWorldBorder().isWithinBounds(soil)
                        && canWater(level, surface) && level.mayInteract(player, soil)
                        && level.mayInteract(player, surface) && player.mayUseItemAt(surface, Direction.UP, stack);
                if (valid) {
                    var ray = level.clip(new ClipContext(player.getEyePosition(), Vec3.atBottomCenterOf(surface),
                            ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player));
                    valid = ray.getType() == HitResult.Type.MISS || ray.getBlockPos().equals(surface);
                }
                cells.add(new Plot(surface, valid));
                continue;
            }
            for (int dy : new int[]{0, -1, 1}) {
                var candidate = surface.offset(0, dy, 0);
                if (!directPlant(stack) && canBatchSow(level, candidate)) {
                    surface = candidate;
                    break;
                }
            }
            var top = Vec3.atBottomCenterOf(surface).add(0, .09, 0);
            var eye = player.getEyePosition();
            var direction = forward.getNormal();
            double ahead = (top.x - eye.x) * direction.getX() + (top.z - eye.z) * direction.getZ();
            boolean valid = ahead > 0 && level.getWorldBorder().isWithinBounds(surface)
                    && !level.isOutsideBuildHeight(surface) && eye.distanceToSqr(top) <= 16
                    && (directPlant(stack) ? canPlantDirect(player, surface, stack)
                    : canBatchSow(level, surface));
            if (valid) {
                var visible = level.clip(new ClipContext(eye, top, ClipContext.Block.OUTLINE, ClipContext.Fluid.NONE, player));
                valid = visible.getType() == HitResult.Type.MISS || visible.getBlockPos().equals(surface);
            }
            cells.add(new Plot(surface, valid));
        }
        return cells;
    }

    static boolean canBatchSow(BlockGetter level, BlockPos surface) {
        var ground = level.getBlockState(surface.below());
        var top = level.getBlockState(surface);
        return ground.is(Blocks.FARMLAND) && top.isAir();
    }

    private static boolean canPlantDirect(Player player, BlockPos surface, ItemStack stack) {
        return player.level().isEmptyBlock(surface) && stack.getItem() instanceof BlockItem item
                && item.getBlock().defaultBlockState().canSurvive(player.level(), surface);
    }

    static java.util.List<Plot> preview(Player player, ItemStack stack) {
        return preview(player, hit(player), stack);
    }

    private static java.util.List<Plot> preview(Player player, BlockHitResult hit, ItemStack stack) {
        if (hit.getType() != HitResult.Type.BLOCK) return java.util.List.of();
        if (stack.is(Items.WATER_BUCKET)) return plots(player, hit, stack);
        var fertilizer = CropFertilizer.of(stack);
        if (fertilizer != CropFertilizer.NONE) {
            var pos = cropAt(player, hit);
            return java.util.List.of(new Plot(pos, player.level().getBlockState(pos.below()).is(Blocks.FARMLAND)
                    && SeasonCrop.canFeed(player.level().getBlockState(pos), fertilizer)));
        }
        if (directPlant(stack)) {
            var surface = hit.getBlockPos().above();
            return java.util.List.of(new Plot(surface, hit.getDirection() == Direction.UP && canPlantDirect(player, surface, stack)));
        }
        var soil = soil(player, hit, false);
        return java.util.List.of(soil == null || !player.level().getBlockState(soil).is(Blocks.FARMLAND)
                ? new Plot(hit.getBlockPos().above(), false) : new Plot(soil.above(), true));
    }

    private static boolean permitted(ServerPlayer player, BlockPos soil, ItemStack stack) {
        var level = player.serverLevel();
        return level.getWorldBorder().isWithinBounds(soil) && level.getWorldBorder().isWithinBounds(soil.above())
                && level.mayInteract(player, soil) && level.mayInteract(player, soil.above())
                && player.mayUseItemAt(soil.above(), Direction.UP, stack);
    }

    static void apply(ServerPlayer player, int request) {
        boolean batch = request >= INVENTORY_SLOTS;
        int slot = batch ? request - INVENTORY_SLOTS : request;
        if (slot < 0 || slot >= INVENTORY_SLOTS || !ShovelGround.holding(player) || !BackpackTools.canSwitch(player)
                || !player.onGround()) return;
        ItemStack stack = player.getInventory().getItem(slot);
        if (!seed(stack) && !treatment(stack)) return;
        var level = player.serverLevel();
        var hit = hit(player);
        if (batch && treatment(stack)) return;
        var targets = batch ? plots(player, hit, stack) : preview(player, hit, stack);
        boolean hasTarget = targets.stream().anyMatch(plot -> plot.valid() && permitted(player, plot.surface().below(), stack));
        if (stack.is(Items.WATER_BUCKET) && !hasTarget) return;
        if (!Exhaustion.onPress(player, !hasTarget || player.isCreative() || Xbgd.state(player).canCatch())) return;
        var action = Action.of(stack);
        var visual = stack.copyWithCount(1);
        int family = CropCompatibility.externalSeedFamily(stack);
        if (family >= 0) visual = SeasonCrop.seeds(family);
        long now = level.getGameTime();
        int tier = action == Action.SOW ? MealBonuses.tier(player, MealBonus.Kind.TILLING) : 0;
        WORK.put(player.getUUID(), new Work(level, slot, batch, stack.copyWithCount(1), hit, player.getDirection(), now, action, hasTarget, tier));
        MealNetwork.syncPlanting(player, now, visual, tier);
    }

    static void tick(ServerPlayer player) {
        var work = WORK.get(player.getUUID());
        if (work == null) return;
        if (!player.isAlive() || player.isSpectator() || player.serverLevel() != work.level()) {
            clear(player);
            return;
        }
        long age = work.level().getGameTime() - work.start();
        if (work.hasTarget() && age == MealBonuses.fasterWorkTicks(work.action().impact, work.tier())
                && ShovelGround.holding(player) && player.onGround()
                && !Exhaustion.active(player)) {
            var stack = player.getInventory().getItem(work.slot());
            var current = hit(player);
            if (ItemStack.isSameItemSameComponents(stack, work.stack())
                    && current.getType() == HitResult.Type.BLOCK
                    && current.getBlockPos().equals(work.hit().getBlockPos())
                    && ((!work.batch() && work.action() != Action.WATER) || player.getDirection() == work.facing())) {
                finish(player, work.slot(), work.batch(), stack, current);
            }
        }
        if (age >= MealBonuses.fasterWorkTicks(work.action().duration, work.tier())) clear(player);
    }

    static void finish(ServerPlayer player, int slot, boolean batch, ItemStack stack, BlockHitResult hit) {
        var level = player.serverLevel();
        if (stack.is(Items.WATER_BUCKET)) {
            if (!batch) waterArea(player, slot, stack, hit);
            return;
        }
        var fertilizer = CropFertilizer.of(stack);
        if (fertilizer != CropFertilizer.NONE) {
            if (batch || hit.getType() != HitResult.Type.BLOCK) return;
            var crop = cropAt(player, hit);
            if (SeasonCrop.canFeed(level.getBlockState(crop), fertilizer))
                spreadFertilizer(player, crop.below(), stack, fertilizer);
            return;
        }
        if (batch) {
            for (var plot : plots(player, hit, stack)) {
                if (stack.isEmpty()) break;
                if (plot.valid()) plant(player, plot.surface().below(), stack);
            }
            player.getInventory().setChanged();
            return;
        }
        if (hit.getType() != HitResult.Type.BLOCK) return;
        if (directPlant(stack)) {
            if (hit.getDirection() == Direction.UP && canPlantDirect(player, hit.getBlockPos().above(), stack))
                plant(player, hit.getBlockPos(), stack);
            player.getInventory().setChanged();
            return;
        }
        var soil = soil(player, hit, false);
        if (soil == null || !level.getBlockState(soil).is(Blocks.FARMLAND) || !level.mayInteract(player, hit.getBlockPos())
                || !level.getWorldBorder().isWithinBounds(hit.getBlockPos())
                || !level.getWorldBorder().isWithinBounds(soil) || !level.mayInteract(player, soil)
                || !player.mayUseItemAt(soil.above(), Direction.UP, stack)) return;
        plant(player, soil, stack);
    }

    private static void waterArea(ServerPlayer player, int slot, ItemStack stack, BlockHitResult hit) {
        var level = player.serverLevel();
        boolean applied = false;
        for (var plot : plots(player, hit, stack)) {
            if (!Exhaustion.canWork(player) || stack.isEmpty()) break;
            if (!plot.valid() || !waterPlot(level, plot.surface().below())) continue;
            applied = true;
            Exhaustion.chargeWork(player);
        }
        if (!applied) return;
        if (!player.isCreative()) player.getInventory().setItem(slot, new ItemStack(Items.BUCKET));
        level.playSound(null, hit.getBlockPos(), net.minecraft.sounds.SoundEvents.BUCKET_EMPTY,
                net.minecraft.sounds.SoundSource.BLOCKS, .5f, 1.2f);
        player.getInventory().setChanged();
    }

    private static void spreadFertilizer(ServerPlayer player, BlockPos center, ItemStack stack,
                                         CropFertilizer fertilizer) {
        var level = player.serverLevel();
        boolean spread = MealBonuses.tier(player, MealBonus.Kind.SPREAD) > 0;
        int applied = 0;
        for (BlockPos soil : BlockPos.withinManhattan(center, spread ? 2 : 0, 0, spread ? 2 : 0)) {
            if (applied == 12 || !Exhaustion.canWork(player) || stack.isEmpty()) break;
            if (!level.hasChunkAt(soil) || !level.getBlockState(soil).is(Blocks.FARMLAND)
                    || !permitted(player, soil, stack)) {
                if (applied == 0) return;
                continue;
            }
            boolean changed = SeasonCrop.feed(level, soil.above(), fertilizer);
            if (!changed) {
                if (applied == 0) return;
                continue;
            }
            applied++;
            Exhaustion.chargeWork(player);
            if (!player.isCreative()) stack.shrink(1);
        }
        if (applied == 0) return;
        if (spread) MealBonuses.spend(player, MealBonus.Kind.SPREAD);
        player.getInventory().setChanged();
    }

    private static boolean waterPlot(ServerLevel level, BlockPos soil) {
        var ground = level.getBlockState(soil);
        var crop = level.getBlockState(soil.above());
        if (crop.getBlock() instanceof SeasonCrop) {
            if (!SeasonCrop.water(level, soil.above())) return false;
            level.setBlockAndUpdate(soil, ground.setValue(FarmBlock.MOISTURE, 7));
        } else if (!level.setBlockAndUpdate(soil, ground.setValue(FarmBlock.MOISTURE, 7))) {
            return false;
        }
        level.sendParticles(net.minecraft.core.particles.ParticleTypes.SPLASH,
                soil.getX() + .5, soil.getY() + 1, soil.getZ() + .5, 12, .24, .08, .24, .06);
        return true;
    }

    static void harvest(ServerPlayer player) {
        if (!ShovelGround.holding(player) || !BackpackTools.canSwitch(player)
                || !Exhaustion.onPress(player, player.isCreative() || Xbgd.state(player).canCatch()) || !player.onGround()) return;
        var hit = hit(player);
        if (hit.getType() != HitResult.Type.BLOCK) return;
        var level = player.serverLevel();
        var pos = hit.getBlockPos();
        var state = level.getBlockState(pos);
        if (SeasonCrop.ripe(state) && level.getWorldBorder().isWithinBounds(pos))
            ((SeasonCrop) state.getBlock()).useWithoutItem(state, level, pos, player, hit);
    }

    private static BlockPos cropAt(Player player, BlockHitResult hit) {
        var pos = hit.getBlockPos();
        return player.level().getBlockState(pos).is(Blocks.FARMLAND) ? pos.above() : pos;
    }

    private static void plant(ServerPlayer player, BlockPos soil, ItemStack stack) {
        if (!permitted(player, soil, stack)) return;
        var level = player.serverLevel();
        var pos = soil.above();
        var state = level.getBlockState(pos);
        boolean hole = state.is(ShovelGround.HOLE.get());
        if (!hole && !state.isAir()) return;
        var original = level.getBlockState(soil);
        if (hole && !level.removeBlock(pos, false)) return;
        boolean cultivate = original.is(Blocks.GRASS_BLOCK) && !flower(stack) && !directPlant(stack);
        if (cultivate && !level.setBlockAndUpdate(soil, Blocks.FARMLAND.defaultBlockState())) {
            if (hole) level.setBlockAndUpdate(pos, state);
            return;
        }
        var top = new BlockHitResult(Vec3.atBottomCenterOf(soil.above()).add(0, -.0625, 0), Direction.UP, soil, false);
        int count = stack.getCount();
        int family = CropCompatibility.externalSeedFamily(stack);
        ItemStack planting = family < 0 ? stack : SeasonCrop.seeds(family);
        var result = planting.useOn(new UseOnContext(level, player, InteractionHand.MAIN_HAND, planting, top));
        if (family >= 0 && result.consumesAction() && !player.isCreative()) stack.shrink(1);
        if (player.isCreative()) stack.setCount(count);
        if (!result.consumesAction()) {
            if (cultivate) level.setBlockAndUpdate(soil, original);
            if (hole) level.setBlockAndUpdate(pos, state);
        }
    }
}
