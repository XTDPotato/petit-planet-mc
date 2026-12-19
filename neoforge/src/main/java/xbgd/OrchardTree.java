package xbgd;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.core.registries.Registries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.tags.BlockTags;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.BlockItem;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BlockEntityTicker;
import net.minecraft.world.level.block.entity.BlockEntityType;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.StateDefinition;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.level.block.state.properties.IntegerProperty;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.phys.shapes.CollisionContext;
import net.minecraft.world.phys.shapes.VoxelShape;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.DeferredBlock;
import net.neoforged.neoforge.registries.DeferredRegister;

final class OrchardTree extends Block implements EntityBlock, BonemealableBlock {
    // Coordinates of the bottom of each backpack model, shared with the drop flight.
    private static Vec3 anchor(int x, int y, int z) { return new Vec3(x / 16., y / 16., z / 16.); }
    private static final List<Vec3> FRUIT_STEMS = List.of(anchor(-13,24,-14), anchor(14,24,10));
    private static final List<Vec3> PLUM_STEMS = List.of(anchor(-13,25,-14), anchor(14,25,10));
    private static final List<Vec3> CACTUS_STEMS = List.of(anchor(-12,37,0), anchor(13,40,0));
    private static final List<Vec3> BAMBOO_SHOOTS = List.of(anchor(-7,0,-4), anchor(7,0,3));

    enum Species {
        GINKGO(86, "ginkgo_wood"), FIR(87, "fir_wood"), APPLE(88, "log", "apple"),
        BAMBOO(91, "plant_91", "bamboo_shoot"), PLUM(93, "log", "plum"), PEACH(94, "log"),
        FLAME(95, "tropical_wood"), BAOBAB(96, "baobab_wood"), DRAGON(97, "dragon_wood"),
        MANGO(98, "tropical_wood", "mango"), AVOCADO(99, "tropical_wood", "avocado"),
        CACTUS(100, "cactus_fiber", "cactus_fruit"), PINE(101, "frost_pine_wood");

        final String id, wood, fruit;
        Species(int id, String wood) { this(id, wood, null); }
        Species(int id, String wood, String fruit) {
            this.id = "plant_" + id;
            this.wood = wood;
            this.fruit = fruit;
        }

        boolean snowyLeaves(WorldSeason season) {
            return this != CACTUS && season == WorldSeason.WINTER;
        }

        int halfWidth() {
            return switch (this) {
                case BAMBOO -> 3;
                case CACTUS, PINE -> 4;
                case BAOBAB -> 8;
                case DRAGON -> 6;
                default -> 5;
            };
        }

        List<Vec3> stems() {
            return switch (this) {
                case BAMBOO -> BAMBOO_SHOOTS;
                case CACTUS -> CACTUS_STEMS;
                case PLUM -> PLUM_STEMS;
                default -> fruit == null ? List.of() : FRUIT_STEMS;
            };
        }

        ItemStack produce() { return new ItemStack(BuiltInRegistries.ITEM.get(Xbgd.id(fruit))); }

        String material(int roll) {
            return roll >= 76 ? "wood_chips" : wood;
        }
    }

    static final IntegerProperty STAGE = IntegerProperty.create("stage", 0, 2);
    // The one hit without a fruit is drawn once, then persisted with the cut count.
    static final IntegerProperty FRUIT_GAP = IntegerProperty.create("fruit_gap", 1, 3);
    static final IntegerProperty CUTS = IntegerProperty.create("cuts", 0, 3);
    static final net.minecraft.world.level.block.state.properties.DirectionProperty FACE = BlockStateProperties.HORIZONTAL_FACING;
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(Xbgd.ID);
    private static final DeferredRegister<BlockEntityType<?>> TYPES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE, Xbgd.ID);
    static final Map<String, DeferredBlock<OrchardTree>> TREES = new LinkedHashMap<>();
    static {
        for (var species : Species.values())
            TREES.put(species.id, BLOCKS.register(species.id, () -> new OrchardTree(species)));
    }
    static final net.neoforged.neoforge.registries.DeferredHolder<BlockEntityType<?>, BlockEntityType<Root>> TYPE =
            TYPES.register("orchard_tree", () -> BlockEntityType.Builder.of(Root::new,
                    TREES.values().stream().map(b -> b.get()).toArray(Block[]::new)).build(null));

    static void register(IEventBus bus) {
        BLOCKS.register(bus);
        TYPES.register(bus);
        TREES.forEach((id, tree) -> Xbgd.ITEMS.register(id, () -> new BlockItem(tree.get(), new Item.Properties())));
    }

    static OrchardTree fromItem(ItemStack stack) {
        return stack.getItem() instanceof BlockItem item && item.getBlock() instanceof OrchardTree tree ? tree : null;
    }

    static boolean isTimber(ItemStack stack) {
        var key = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (!key.getNamespace().equals(Xbgd.ID)) return false;
        if (key.getPath().equals("wood_chips")) return true;
        for (var tree : Species.values()) if (key.getPath().equals(tree.wood)) return true;
        return false;
    }

    final Species species;
    private static final VoxelShape SPROUT = box(4, 0, 4, 12, 12, 12);
    private static final VoxelShape YOUNG = box(5, 0, 5, 11, 22, 11);
    private final VoxelShape trunk;

    private OrchardTree(Species species) {
        super(Properties.of().noOcclusion().dynamicShape().strength(2).sound(SoundType.WOOD));
        this.species = species;
        int r = species.halfWidth();
        trunk = box(8-r, 0, 8-r, 8+r, 32, 8+r);
        registerDefaultState(defaultBlockState().setValue(STAGE, 0).setValue(CUTS, 0).setValue(FACE, Direction.SOUTH));
    }

    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block, BlockState> b) {
        b.add(STAGE, CUTS, FACE, FRUIT_GAP);
    }

    @Override protected RenderShape getRenderShape(BlockState state) { return RenderShape.INVISIBLE; }

    @Override protected VoxelShape getShape(BlockState state, BlockGetter level, BlockPos pos, CollisionContext context) {
        return switch (state.getValue(STAGE)) {
            case 0 -> SPROUT;
            case 1 -> YOUNG;
            default -> trunk;
        };
    }

    @Override protected boolean canSurvive(BlockState state, LevelReader level, BlockPos pos) {
        var ground = level.getBlockState(pos.below());
        return ground.is(BlockTags.DIRT) || ground.is(Blocks.FARMLAND)
                || ground.is(BlockTags.SAND) && (species == Species.CACTUS || species == Species.BAOBAB || species == Species.DRAGON);
    }

    @Override protected BlockState updateShape(BlockState state, Direction dir, BlockState neighbor, LevelAccessor level,
                                                BlockPos pos, BlockPos other) {
        if (dir == Direction.DOWN && !canSurvive(state, level, pos)) return Blocks.AIR.defaultBlockState();
        return super.updateShape(state, dir, neighbor, level, pos, other);
    }

    @Override public boolean isValidBonemealTarget(LevelReader level, BlockPos pos, BlockState state) {
        return state.getValue(STAGE) < 2 && room(level, pos, state.getValue(STAGE) + 1);
    }
    @Override public boolean isBonemealSuccess(Level level, RandomSource random, BlockPos pos, BlockState state) { return true; }
    @Override public void performBonemeal(ServerLevel level, RandomSource random, BlockPos pos, BlockState state) {
        if (level.getBlockEntity(pos) instanceof Root root && isValidBonemealTarget(level, pos, state)) {
            root.advance(level, state, today(), 1);
        }
    }

    private static boolean room(LevelReader level, BlockPos pos, int stage) {
        for (int i = 1; i <= (stage == 1 ? 1 : 3); i++) {
            var above = pos.above(i);
            if (level.isOutsideBuildHeight(above) || !level.getBlockState(above).canBeReplaced()) return false;
        }
        return true;
    }

    static boolean available(BlockState state) {
        return state.getBlock() instanceof OrchardTree && state.getValue(STAGE) == 2 && state.getValue(CUTS) < 3;
    }

    static final int COIN_ROLLS = 20;
    static int bonusCoins(int roll) { return roll == 0 ? 15 : 0; }

    static int fruitCount(BlockState state) {
        if (!(state.getBlock() instanceof OrchardTree tree) || tree.species.fruit == null
                || state.getValue(STAGE) != 2) return 0;
        int cuts = state.getValue(CUTS);
        return 2 - cuts + (cuts >= state.getValue(FRUIT_GAP) ? 1 : 0);
    }

    static Species fruitKind(ItemStack stack) {
        var key = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (key.getNamespace().equals(Xbgd.ID))
            for (var kind : Species.values()) if (key.getPath().equals(kind.fruit)) return kind;
        return null;
    }

    private static void drop(ServerLevel level, BlockPos pos, ItemStack stack, Vec3 offset) {
        if (GroundParcel.minedDrop(level, pos, stack, offset) == null) Block.popResource(level, pos.above(), stack);
    }

    boolean chop(ServerPlayer player, BlockPos pos, BlockState state) {
        var level = player.serverLevel();
        if (!available(state) || level.getBlockState(pos) != state || !(level.getBlockEntity(pos) instanceof Root root)) return false;
        int count = state.getValue(CUTS);
        var next = state.setValue(CUTS, count + 1);
        if (count == 0) {
            if (species.fruit != null) next = next.setValue(FRUIT_GAP, 1 + level.random.nextInt(3));
            var delta = player.position().subtract(pos.getCenter());
            next = next.setValue(FACE, Direction.getNearest(delta.x, 0, delta.z));
        }
        if (!level.setBlockAndUpdate(pos, next)) return false;
        root.lastDay = today();
        root.setChanged();
        int remaining = fruitCount(next);
        if (remaining < fruitCount(state)) {
            var fruit = species.produce();
            MarketData.stamp(fruit, root.lastDay);
            drop(level, pos, fruit, species.stems().get(remaining));
        }
        var material = species.material(level.random.nextInt(100));
        drop(level, pos, new ItemStack(BuiltInRegistries.ITEM.get(Xbgd.id(material))), null);
        int coins = bonusCoins(level.random.nextInt(COIN_ROLLS));
        if (coins > 0) drop(level, pos, new ItemStack(Xbgd.LUCA.get(), coins), null);
        TreeFelling.dropIdeaCard(level, pos, level.random.nextInt(100));
        var face = next.getValue(FACE);
        level.blockEvent(pos, this, 1, 0);
        level.playSound(null, pos, SoundEvents.AXE_STRIP, SoundSource.BLOCKS, .9f, 1.03f - count * .08f);
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, Blocks.OAK_LOG.defaultBlockState()),
                pos.getX() + .5 + face.getStepX() * .39, pos.getY() + .92, pos.getZ() + .5 + face.getStepZ() * .39,
                12, .13, .13, .13, .09);
        return true;
    }

    @Override protected boolean triggerEvent(BlockState state, Level level, BlockPos pos, int event, int data) {
        if (event != 1 || !(level.getBlockEntity(pos) instanceof Root root)) return false;
        root.hitTime = level.getGameTime();
        return true;
    }

    static long today() { return MarketData.day(MarketData.now()); }
    @Override public BlockEntity newBlockEntity(BlockPos pos, BlockState state) { return new Root(pos, state); }
    @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level, BlockState state, BlockEntityType<T> type) {
        if (level.isClientSide || type != TYPE.get()) return null;
        return (world, pos, current, entity) -> {
            if ((world.getGameTime() + pos.hashCode()) % 20 == 0) ((Root)entity).refresh(world, current, today());
        };
    }

    static final class Root extends BlockEntity {
        long hitTime = -100;
        private long lastDay = today();
        Root(BlockPos pos, BlockState state) { super(TYPE.get(), pos, state); }

        void refresh(Level level, BlockState state, long day) {
            if (day > lastDay) advance(level, state, day, (int)Math.min(2, day - lastDay));
        }

        private void advance(Level level, BlockState state, long day, int steps) {
            int stage = state.getValue(STAGE);
            int target = Math.min(2, stage + steps);
            while (target > stage && !room(level, worldPosition, target)) target--;
            var next = state.setValue(STAGE, target).setValue(CUTS, 0).setValue(FRUIT_GAP, 1);
            if (next != state) level.setBlockAndUpdate(worldPosition, next);
            lastDay = day;
            setChanged();
        }

        @Override protected void saveAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.saveAdditional(tag, registries);
            tag.putLong("last_day", lastDay);
        }

        @Override protected void loadAdditional(CompoundTag tag, HolderLookup.Provider registries) {
            super.loadAdditional(tag, registries);
            lastDay = tag.contains("last_day") ? tag.getLong("last_day") : today();
        }
    }
}
