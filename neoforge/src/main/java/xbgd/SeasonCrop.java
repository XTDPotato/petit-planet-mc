package xbgd;

import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.SimpleParticleType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.BushBlock;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BooleanProperty;
import net.minecraft.world.level.block.state.properties.EnumProperty;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.minecraft.world.level.storage.loot.LootParams;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredRegister;

import java.util.List;
import java.util.UUID;

final class SeasonCrop extends BushBlock implements EntityBlock {
    private record Cultivar(String id, int days, int harvests) {}
    private static final List<Cultivar> CULTIVARS = List.of(new com.google.gson.Gson().fromJson(
            new java.io.InputStreamReader(java.util.Objects.requireNonNull(SeasonCrop.class.getResourceAsStream(
                    "/xbgd-crop-growth.json")), java.nio.charset.StandardCharsets.UTF_8), Cultivar[].class));
    // Keep stage IDs 0..3 stable for existing worlds.
    static final int SPROUT = 0, GROWING = 1, RIPE = 2, WITHERED = 3, REGROWING = 4;
    static final IntegerProperty STAGE = IntegerProperty.create("stage", SPROUT, REGROWING);
    static final IntegerProperty FRUIT_COUNT = IntegerProperty.create("fruit_count", 1, 3);
    static final IntegerProperty FRUIT_VARIANT = IntegerProperty.create("fruit_variant", 0, 4);
    static final BooleanProperty WATERED = BooleanProperty.create("watered");
    // Preserve the serialized false/true values of unfertilized and quick-root plots.
    static final EnumProperty<CropFertilizer> FED = EnumProperty.create("fed", CropFertilizer.class);
    static final BooleanProperty WILD = BooleanProperty.create("wild");
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(Xbgd.ID);
    private static final DeferredRegister<BlockEntityType<?>> TYPES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, Xbgd.ID);
    private static final DeferredRegister<net.minecraft.core.particles.ParticleType<?>> PARTICLES =
            DeferredRegister.create(Registries.PARTICLE_TYPE, Xbgd.ID);
    static final net.neoforged.neoforge.registries.DeferredHolder<net.minecraft.core.particles.ParticleType<?>, SimpleParticleType> SPARKLE =
            PARTICLES.register("crop_sparkle", () -> new SimpleParticleType(false));
    private static final int DRY_DAY_WILT_PERCENT = 80;
    private static final List<net.neoforged.neoforge.registries.DeferredBlock<SeasonCrop>> CROPS =
            java.util.stream.IntStream.range(0, CULTIVARS.size()).mapToObj(family -> BLOCKS.register(
                    CULTIVARS.get(family).id() + "_crop", () -> new SeasonCrop(Properties.of().noCollission()
                            .instabreak().noLootTable().sound(net.minecraft.world.level.block.SoundType.CROP), family)))
                    .toList();
    static final net.neoforged.neoforge.registries.DeferredHolder<BlockEntityType<?>, BlockEntityType<Plot>> TYPE =
            TYPES.register("season_crop", () -> BlockEntityType.Builder.of(Plot::new,
                    CROPS.stream().map(holder -> holder.get()).toArray(Block[]::new)).build(null));

    private final int family;

    static void register(IEventBus bus) {
        BLOCKS.register(bus);
        TYPES.register(bus);
        PARTICLES.register(bus);
        for (int i = 0; i < CROPS.size(); i++) {
            var block = CROPS.get(i);
            Xbgd.ITEMS.registerSimpleItem("withered_" + CULTIVARS.get(i).id());
            Xbgd.ITEMS.register(CULTIVARS.get(i).id() + "_seeds", () ->
                    new net.minecraft.world.item.ItemNameBlockItem(block.get(), new net.minecraft.world.item.Item.Properties()));
        }
    }

    private SeasonCrop(Properties properties, int family) {
        super(properties);
        this.family = family;
        registerDefaultState(defaultBlockState().setValue(STAGE, SPROUT).setValue(FRUIT_COUNT, 3)
                .setValue(FRUIT_VARIANT, CropHarvest.NORMAL)
                .setValue(WATERED, false).setValue(FED, CropFertilizer.NONE).setValue(WILD, false));
    }

    private static final com.mojang.serialization.MapCodec<SeasonCrop> CODEC = com.mojang.serialization.codecs.RecordCodecBuilder.mapCodec(builder ->
            builder.group(propertiesCodec(), com.mojang.serialization.Codec.intRange(0, CULTIVARS.size() - 1)
                    .fieldOf("family").forGetter(SeasonCrop::family)).apply(builder, SeasonCrop::new));

    @Override protected com.mojang.serialization.MapCodec<SeasonCrop> codec() { return CODEC; }

    static boolean ripe(BlockState state) { return state.getBlock() instanceof SeasonCrop && state.getValue(STAGE) == RIPE; }

    static List<String> cultivarIds() { return CULTIVARS.stream().map(Cultivar::id).toList(); }
    static ItemStack seeds(int family) {
        return new ItemStack(BuiltInRegistries.ITEM.get(Xbgd.id(CULTIVARS.get(family).id() + "_seeds")));
    }

    static int growthDays(int family) { return CULTIVARS.get(family).days(); }
    private int growthDays() { return growthDays(family); }
    static int harvests(int family) { return CULTIVARS.get(family).harvests(); }
    int harvests() { return harvests(family); }
    int family() { return family; }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> builder) {
        builder.add(STAGE, FRUIT_COUNT, FRUIT_VARIANT, WATERED, FED, WILD);
    }

    @Override protected boolean mayPlaceOn(BlockState state, BlockGetter level, BlockPos pos) { return state.is(Blocks.FARMLAND); }

    @Override protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        return super.canSurvive(state, level, pos)
                || state.getValue(WILD) && level.getBlockState(pos.below()).is(WildCropFeature.SUPPORTS);
    }

    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return box(2, 0, 2, 14, state.getValue(STAGE) == SPROUT ? 6 : 14, 14);
    }

    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new Plot(pos, state); }

    @Override public void setPlacedBy(Level level, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        if (placer instanceof ServerPlayer player && level.getBlockEntity(pos) instanceof Plot plot) {
            plot.farmer = player.getUUID();
            plot.lastDay = day();
            plot.ready = plot.lastDay + growthDays();
            plot.sync();
        }
    }

    @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (type != TYPE.get()) return null;
        if (level.isClientSide) {
            return state.getValue(STAGE) != WITHERED && (ripe(state) || state.getValue(WATERED))
                    ? (world, pos, current, entity) -> ClientCropEffects.particles(world, pos, current) : null;
        }
        if (state.getValue(WILD)) return null;
        return (world, pos, current, entity) -> {
            if (world.getGameTime() % 20 == 0) ((Plot) entity).refresh(world, pos, current, day());
        };
    }

    private ItemStack wildProduce(BlockState state) {
        return produce(state, day()).getFirst();
    }

    @Override protected List<ItemStack> getDrops(BlockState state, LootParams.Builder builder) {
        if (state.getValue(STAGE) == WITHERED)
            return List.of(new ItemStack(BuiltInRegistries.ITEM.get(Xbgd.id("withered_" + CULTIVARS.get(family).id()))));
        if (!state.getValue(WILD) || !ripe(state)) return super.getDrops(state, builder);
        return List.of(wildProduce(state), seeds(family));
    }

    @Override protected InteractionResult useWithoutItem(BlockState state, Level level, BlockPos pos, Player player, BlockHitResult hit) {
        if (state.getValue(STAGE) != RIPE || !level.mayInteract(player, pos)) return InteractionResult.PASS;
        if (!(player instanceof ServerPlayer serverPlayer)) return InteractionResult.sidedSuccess(level.isClientSide);
        if (state.getValue(WILD)) {
            if (!level.removeBlock(pos, false)) return InteractionResult.FAIL;
            var fruit = wildProduce(state);
            if (!player.isCreative()) Xbgd.pickUp(serverPlayer, List.of(fruit, seeds(family)));
            else {
                Xbgd.giveToInventory(serverPlayer, fruit, true);
                Xbgd.giveToInventory(serverPlayer, seeds(family), true);
            }
            return InteractionResult.CONSUME;
        }
        if (!(level.getBlockEntity(pos) instanceof Plot plot)) return InteractionResult.FAIL;
        int picked = plot.harvested + 1;
        boolean last = picked >= harvests();
        var next = state.setValue(STAGE, last ? WITHERED : REGROWING);
        if (!(harvests() == 1 ? level.removeBlock(pos, false) : level.setBlockAndUpdate(pos, next))) return InteractionResult.FAIL;
        long now = Math.max(day(), plot.lastDay);
        if (harvests() > 1) {
            plot.harvested = picked;
            plot.lastDay = now;
            plot.ready = last ? now : now + 1;
            plot.sync();
        }
        var fruits = produce(state, now);
        if (!player.isCreative()) {
            MarketData.get(serverPlayer.serverLevel(), plot.farmer == null ? player.getUUID() : plot.farmer)
                    .record(family(), harvestCount(state), false, serverPlayer.serverLevel());
            Xbgd.pickUp(serverPlayer, fruits);
        } else fruits.forEach(fruit -> Xbgd.giveToInventory(serverPlayer, fruit, true));
        return InteractionResult.CONSUME;
    }

    List<ItemStack> produce(BlockState state, long today) {
        int variant = state.getValue(FRUIT_VARIANT);
        var fruit = PlantCatalog.variant(family, variant);
        fruit.setCount(harvestCount(state));
        MarketData.stamp(fruit, today);
        return List.of(fruit);
    }

    private static int harvestCount(BlockState state) {
        return CropHarvest.multiple(state.getValue(FRUIT_VARIANT)) ? state.getValue(FRUIT_COUNT) : 1;
    }

    static boolean canWater(BlockState state) {
        return state.getBlock() instanceof SeasonCrop && !state.getValue(WILD) && state.getValue(STAGE) != WITHERED
                && !state.getValue(WATERED) && !state.getValue(FED).replacesWater();
    }

    static boolean canFeed(BlockState state, CropFertilizer fertilizer) {
        return fertilizer != CropFertilizer.NONE && state.getBlock() instanceof SeasonCrop crop
                && !state.getValue(WILD) && !ripe(state) && state.getValue(STAGE) != WITHERED
                && state.getValue(FED) == CropFertilizer.NONE
                && (fertilizer != CropFertilizer.ROOT || crop.growthDays() > 1);
    }

    static boolean feed(ServerLevel level, BlockPos pos, CropFertilizer fertilizer) {
        long now = day();
        if (!(level.getBlockEntity(pos) instanceof Plot plot)) return false;
        plot.refresh(level, pos, level.getBlockState(pos), now);
        var state = level.getBlockState(pos);
        if (!canFeed(state, fertilizer) || plot.ready <= now) return false;
        var treated = state.setValue(FED, fertilizer);
        if (!level.setBlockAndUpdate(pos, treated)) return false;
        if (fertilizer == CropFertilizer.ROOT) plot.ready--;
        plot.sync();
        plot.refresh(level, pos, treated, now);
        return true;
    }

    static boolean water(ServerLevel level, BlockPos pos) {
        if (!(level.getBlockEntity(pos) instanceof Plot plot)) return false;
        plot.refresh(level, pos, level.getBlockState(pos), day());
        var state = level.getBlockState(pos);
        return canWater(state) && level.setBlockAndUpdate(pos, state.setValue(WATERED, true));
    }

    private static long day() { return MarketData.day(MarketData.now()); }

    static final class Plot extends BlockEntity {
        private long ready = Long.MIN_VALUE;
        private long lastDay = Long.MIN_VALUE;
        private int harvested;
        private UUID farmer;

        Plot(BlockPos pos, BlockState state) { super(TYPE.get(), pos, state); }

        void refresh(Level level, BlockPos pos, BlockState state, long today) {
            refresh(level, pos, state, today, level.getRandom()::nextInt);
        }

        void refresh(Level level, BlockPos pos, BlockState state, long today, java.util.function.IntUnaryOperator roll) {
            int stage = state.getValue(STAGE);
            if (state.getValue(WILD) || stage == WITHERED || today < lastDay) return;
            // Older saves represented a picked plant as an ordinary seedling.
            boolean legacyRegrowth = stage == GROWING && harvested > 0;
            if (!legacyRegrowth && today == lastDay && (stage == RIPE || today < ready - (stage == SPROUT ? 1 : 0))) return;
            int days = ((SeasonCrop) state.getBlock()).growthDays();
            boolean initialize = ready == Long.MIN_VALUE;
            if (initialize) ready = today + days;
            if (lastDay == Long.MIN_VALUE) lastDay = today;
            var fertilizer = state.getValue(FED);
            boolean watered = state.getValue(WATERED);
            var next = legacyRegrowth ? state.setValue(STAGE, REGROWING) : state;
            // WATERED belongs to the day ending at the first rollover, even after an unloaded interval.
            for (long dawn = lastDay + 1; dawn <= today; dawn++) {
                // The first dawn after picking always bears fruit. Water still affects quality and yield.
                if (next.getValue(STAGE) != REGROWING && !watered && !fertilizer.replacesWater()
                        && roll.applyAsInt(100) < DRY_DAY_WILT_PERCENT) {
                    next = next.setValue(STAGE, WITHERED);
                    break;
                }
                next = grow(level, pos, next, dawn, days, watered, roll).setValue(WATERED, false);
                watered = false;
                if (ripe(next) && fertilizer.replacesWater()) break;
            }
            next = grow(level, pos, next, today, days, watered, roll);
            if (next != state) level.setBlockAndUpdate(pos, next);
            lastDay = today;
            if (initialize) sync();
            else setChanged();
        }

        long daysRemaining() { return ready == Long.MIN_VALUE ? -1 : Math.max(0, ready - day()); }
        int currentHarvest() { return Math.min(harvested + 1, ((SeasonCrop)getBlockState().getBlock()).harvests()); }

        private void sync() {
            setChanged();
            if (level instanceof ServerLevel world) {
                var state = getBlockState();
                world.sendBlockUpdated(worldPosition, state, state, Block.UPDATE_CLIENTS);
            }
        }

        @Override public CompoundTag getUpdateTag(HolderLookup.Provider registries) {
            var tag = new CompoundTag();
            tag.putLong("ready", ready);
            tag.putInt("harvested", harvested);
            return tag;
        }

        @Override public ClientboundBlockEntityDataPacket getUpdatePacket() {
            return ClientboundBlockEntityDataPacket.create(this);
        }

        private BlockState grow(Level level, BlockPos pos, BlockState state, long today, int days, boolean watered,
                                java.util.function.IntUnaryOperator roll) {
            int stage = state.getValue(STAGE);
            if (stage == RIPE || stage == WITHERED) return state;
            int next = today >= ready ? RIPE : stage == SPROUT && days > 1 && today >= ready - 1 ? GROWING : stage;
            if (next == RIPE) {
                var fertilizer = state.getValue(FED);
                int quality = fertilizer.qualityPoints(days, watered);
                int yield = fertilizer.yieldPoints(days, watered);
                int variant = CropHarvest.variant(days, quality, roll.applyAsInt(1000), prefersOdd(level, pos, state));
                return state.setValue(STAGE, RIPE)
                        .setValue(FRUIT_VARIANT, variant)
                        .setValue(FRUIT_COUNT, CropHarvest.multiple(variant)
                                ? CropHarvest.count(days, yield, roll.applyAsInt(1000)) : 1);
            }
            return state.setValue(STAGE, next);
        }

        private static boolean prefersOdd(Level level, BlockPos pos, BlockState state) {
            int balance = 0;
            for (BlockPos neighbor : BlockPos.betweenClosed(pos.offset(-1, 0, -1), pos.offset(1, 0, 1))) {
                if (neighbor.equals(pos) || !level.hasChunkAt(neighbor)) continue;
                var other = level.getBlockState(neighbor);
                if (other.getBlock() instanceof SeasonCrop) balance += other.is(state.getBlock()) ? -1 : 1;
            }
            return level.getRandom().nextInt(100) < Math.clamp(50 + balance * 5, 10, 90);
        }

        @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            tag.putLong("ready", ready);
            tag.putLong("last_day", lastDay);
            tag.putInt("harvested", harvested);
            if (farmer != null) tag.putUUID("farmer", farmer);
        }

        @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            ready = tag.contains("ready") ? tag.getLong("ready") : Long.MIN_VALUE;
            lastDay = tag.contains("last_day") ? tag.getLong("last_day") : Long.MIN_VALUE;
            harvested = Math.clamp(tag.getInt("harvested"), 0, ((SeasonCrop) getBlockState().getBlock()).harvests());
            farmer = tag.hasUUID("farmer") ? tag.getUUID("farmer") : null;
        }
    }
}
