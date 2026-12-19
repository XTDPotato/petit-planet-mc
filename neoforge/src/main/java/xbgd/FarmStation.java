package xbgd;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.*;
import net.minecraft.nbt.*;
import net.minecraft.tags.ItemTags;
import net.minecraft.tags.TagKey;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.*;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.*;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.*;
import net.minecraft.world.level.material.PushReaction;
import net.minecraft.world.phys.BlockHitResult;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.*;

final class FarmStation extends Block implements EntityBlock {
    private static final DeferredRegister.Blocks BLOCKS = DeferredRegister.createBlocks(Xbgd.ID);
    static final DeferredBlock<FarmStation> MIXER = BLOCKS.register("fertilizer_mixer", FarmStation::new);
    static final DeferredBlock<FarmStation> SHOP = BLOCKS.register("seed_shop", FarmStation::new);
    static final DeferredItem<BlockItem> MIXER_ITEM = Xbgd.ITEMS.registerSimpleBlockItem(MIXER);
    static final DeferredItem<BlockItem> SHOP_ITEM = Xbgd.ITEMS.registerSimpleBlockItem(SHOP);
    private static final DeferredRegister<BlockEntityType<?>> TYPES = DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE,Xbgd.ID);
    static final DeferredHolder<BlockEntityType<?>,BlockEntityType<Drum>> TYPE = TYPES.register("fertilizer_mixer",
            () -> BlockEntityType.Builder.of(Drum::new, MIXER.get()).build(null));
    static final IntegerProperty PHASE = IntegerProperty.create("phase",0,2);
    private static final DirectionProperty FACING = BlockStateProperties.HORIZONTAL_FACING;
    static void register(IEventBus bus) { BLOCKS.register(bus); TYPES.register(bus); }

    FarmStation() {
        super(Properties.of().strength(2,1200).pushReaction(PushReaction.BLOCK).sound(SoundType.WOOD).noOcclusion());
        registerDefaultState(defaultBlockState().setValue(FACING,Direction.SOUTH).setValue(PHASE,0));
    }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> b) { b.add(FACING,PHASE); }
    @Override public BlockState getStateForPlacement(BlockPlaceContext ctx) {
        return defaultBlockState().setValue(FACING,ctx.getHorizontalDirection().getOpposite());
    }
    @Override public BlockEntity newBlockEntity(BlockPos p, BlockState s) {
        return s.is(MIXER.get()) ? new Drum(p,s) : null;
    }
    @Override protected float getDestroyProgress(BlockState state,Player player,BlockGetter level,BlockPos pos) {
        return state.getValue(PHASE)==0 ? super.getDestroyProgress(state,player,level,pos) : 0;
    }
    @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level,BlockState state,BlockEntityType<T> type) {
        if (type!=TYPE.get() || level.isClientSide || state.getValue(PHASE)!=1) return null;
        return (world,pos,s,be) -> {
            if (((Drum)be).remaining(world)==0)
                world.setBlock(pos,s.setValue(PHASE,2),Block.UPDATE_CLIENTS);
        };
    }
    @Override public void animateTick(BlockState state,Level level,BlockPos pos,net.minecraft.util.RandomSource random) {
        if (state.getValue(PHASE)==2)
            level.addParticle(SeasonCrop.SPARKLE.get(),pos.getX()+random.nextDouble(),pos.getY()+.92,pos.getZ()+random.nextDouble(),0,.01,0);
    }
    @Override protected InteractionResult useWithoutItem(BlockState s,Level level,BlockPos pos,Player player,BlockHitResult hit) {
        if (player instanceof ServerPlayer p) open(p,pos);
        return InteractionResult.sidedSuccess(level.isClientSide);
    }

    static final class Drum extends BlockEntity {
        UUID owner;
        long finishTick, legacyFinish;
        List<ItemStack> materials=List.of();

        long remaining(Level world) {
            if (legacyFinish>0) return Math.max(0,legacyFinish-MarketData.now())*20;
            return Math.max(0,finishTick-world.getGameTime());
        }
        void clear(Level level) {
            owner=null;
            amounts=new int[3];
            finishTick=legacyFinish=0;
            materials=List.of();
            setChanged();
            level.setBlock(worldPosition,getBlockState().setValue(PHASE,0),Block.UPDATE_CLIENTS);
        }
        int[] amounts = new int[3];
        Drum(BlockPos pos,BlockState state) { super(TYPE.get(),pos,state); }
        @Override protected void saveAdditional(CompoundTag tag,HolderLookup.Provider regs) {
            super.saveAdditional(tag,regs);
            if (owner!=null) tag.putUUID("Owner",owner);
            if (legacyFinish>0) tag.putLong("Finish",legacyFinish);
            tag.putLong("FinishTick",finishTick);
            var items=new ListTag();
            for (var stack:materials) items.add(stack.save(regs));
            tag.put("Materials",items);
            tag.putIntArray("Amounts",amounts);
        }
        @Override protected void loadAdditional(CompoundTag tag,HolderLookup.Provider regs) {
            super.loadAdditional(tag,regs);
            owner=tag.hasUUID("Owner") ? tag.getUUID("Owner") : null;
            legacyFinish=tag.getLong("Finish");
            finishTick=tag.getLong("FinishTick");
            var items=new ArrayList<ItemStack>();
            for (var item:tag.getList("Materials",Tag.TAG_COMPOUND))
                ItemStack.parse(regs,item).ifPresent(items::add);
            materials=List.copyOf(items);
            amounts=Arrays.copyOf(tag.getIntArray("Amounts"),3);
        }
    }

    record Input(int slot,String id,int count,int group,int grade) {
        ItemStack stack() { return new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(id))); }
        boolean universal() { return group==0; }
        boolean mystery() { return universal() && id.startsWith("xbgd:dish_"); }
    }
    record Batch(int units,int minutes,int[] halfPoints,int[] amounts) {
        int total() { return Arrays.stream(amounts).sum(); }
        int meanTenths() { return (Arrays.stream(halfPoints).sum()*5+1)/3; }
        long ticks() { return Math.ceilDiv(minutes*1000L,60); }
    }
    record View(String token,boolean shop,int coins,List<Input> inputs,int[] rewards,long remainingTicks) {}
    private record Session(String token, BlockPos pos, ResourceLocation dimension, boolean shop,
                           List<Input> inputs, List<ItemStack> refund) {}
    private static final Map<ServerPlayer,Session> sessions = new WeakHashMap<>();
    static final int LIMIT = 50, MAX_BAGS = 55;
    private static final int INVENTORY = 10000;
    static final List<CropFertilizer> OUTPUTS = List.of(CropFertilizer.ROOT,CropFertilizer.QUALITY,CropFertilizer.YIELD);
    private static final TagKey<Item> WITHERED = tag("withered_crops");
    private static final TagKey<Item> PLANTS = tag("backpack/materials/plants");
    private static final TagKey<Item> HARVEST = tag("backpack/materials/gathering");
    private static final TagKey<Item> MATERIALS = tag("backpack/materials/gathering/materials");
    private static final TagKey<Item> MISC = tag("backpack/materials/misc");
    private static TagKey<Item> tag(String name) { return TagKey.create(Registries.ITEM,Xbgd.id(name)); }

    static Input ingredient(int slot,ItemStack s,long count) {
        if (s.isEmpty() || count<=0) return null;
        var id=BuiltInRegistries.ITEM.getKey(s.getItem());
        String key=id.getNamespace().equals(Xbgd.ID) ? id.getPath() : "";
        int group,grade=1;
        if (s.is(WITHERED) || key.equals("dish_standalone_78550") || key.equals("dish_standalone_37749")) {
            group=0;
        } else if (s.is(WeedPatch.ITEM.get()) || s.is(PLANTS) || OrchardTree.fromItem(s)!=null ||
                s.is(ItemTags.SAPLINGS) || s.is(Items.SHORT_GRASS) || s.is(Items.TALL_GRASS) ||
                key.equals("reeds") || CropCompatibility.nativeSeedFamily(s)>=0) {
            group=1;
        } else if (ShoreSpecies.of(s)!=null || AquaticCatalog.of(s)!=null || key.startsWith("caught_")) {
            group=3;
            var shore=ShoreSpecies.of(s);
            var fish=AquaticCatalog.of(s);
            grade=CatchQuality.override(s,shore!=null ? shore.quality : fish!=null ? fish.quality() : 1);
        } else if (s.is(HARVEST) || s.is(MATERIALS) || s.is(MISC) || PlantCatalog.contains(s) ||
                SurfaceOre.chunk(s) || OrchardTree.isTimber(s) || key.equals("meteor_ore") ||
                key.equals("meteor_fragment") || key.equals("bamboo_shoot")) {
            group=2;
            grade=switch(key) {
                case "goldflux_stone","gold_ore" -> 3;
                case "iron_chunk","quartz_chunk","iron_ore","quartz","resin","frost_pine_wood" -> 2;
                case "wood_chips","log" -> 1;
                default -> OrchardTree.isTimber(s) ? 2 : PlantCatalog.quality(s);
            };
            grade=CatchQuality.override(s,grade);
        } else return null;
        return new Input(slot,id.toString(),(int)Math.min(count,Integer.MAX_VALUE),group,Math.clamp(grade,1,4));
    }

    private static List<Input> inputs(ServerPlayer p,BackpackStorage bag,MealState meals) {
        List<Input> list=new ArrayList<>();
        for (var entry:bag.entries()) list.add(ingredient(entry.slot(),entry.stack(),entry.count()));
        for (var meal:MealState.Meal.values()) if (meals.count(meal).signum()>0)
            list.add(ingredient(meal.ordinal(),new ItemStack(meal.item()),
                    meals.count(meal).min(java.math.BigInteger.valueOf(Integer.MAX_VALUE)).intValue()));
        for (int i=0;i<p.getInventory().items.size();i++) {
            var s=p.getInventory().getItem(i);
            list.add(ingredient(INVENTORY+i,s,s.getCount()));
        }
        list.removeIf(Objects::isNull);
        // Refunds can reassign backpack slots. Keep the same items in the same visual order.
        list.sort(Comparator.comparingInt((Input in)->in.universal() ? (in.mystery()?1:0) : 6-in.grade)
                .thenComparing(in->in.id.equals(Xbgd.ID+":"+WeedPatch.ITEM_ID))
                .thenComparing(Input::id));
        return list;
    }

    // Half-percent units keep odd weed counts exact. Combine stacks before applying yield tiers.
    static Batch mix(List<Input> inputs,Map<Integer,Integer> selected) {
        int n=0, matched=0, universal=0, growth=0, strength=0, development=0, strengthScore=0, creatureBags=0;
        for (var input:inputs) {
            if (!selected.containsKey(input.slot)) continue;
            int count=selected.get(input.slot);
            if (count<=0 || count>input.count || count>LIMIT-n) return null;
            n+=count;
            matched++;
            switch(input.group) {
                case 0 -> universal+=count*10;
                case 1 -> growth+=count*(input.id.equals(Xbgd.ID+":"+WeedPatch.ITEM_ID) ? 1 : 2);
                case 2 -> {
                    strength+=count*2*switch(input.grade) {case 2 -> 2; case 3 -> 5; case 4 -> 10; default -> 1;};
                    strengthScore+=count*switch(input.grade) {case 2 -> 4; case 3 -> 16; case 4 -> 32; default -> 1;};
                }
                case 3 -> {
                    development+=count*2*switch(input.grade) {case 3 -> 10; case 4 -> 15; default -> 2;};
                    creatureBags+=count*switch(input.grade) {case 3 -> 10; case 4 -> 25; default -> 2;};
                }
                default -> { return null; }
            }
        }
        if (matched!=selected.size()) return null;
        int[] points={universal+growth,universal+strength,universal+development};
        int total=plantBags(points,growth,strength,development)+strengthBags(strengthScore)+creatureBags;
        int minutes=n==LIMIT ? 12*60 : 16*Math.min(total,MAX_BAGS);
        return new Batch(n,minutes,points,allocate(points,total));
    }

    private static int plantBags(int[] points,int growth,int strength,int development) {
        // Strength and creature yields have explicit tiers, so exclude their individual
        // bonuses from the mean. Keep the shared wilted/dish bonus on all three gauges.
        double mean=(Arrays.stream(points).sum()-strength-development)/6.0;
        // Fit the reference batches, rounding the combined yield up to a multiple of 5.
        double growthPercent=growth/2.0;
        return 5*(int)Math.ceil((mean/2+0.6*growthPercent)/5);
    }

    private static int strengthBags(int score) {
        if (score==0) return 0;
        if (score<8) return 2;
        if (score<16) return 10;
        return 10*(score/8)-5;
    }

    // Largest remainder: never lose a bag to rounding, even with a 3-way tie.
    private static int[] allocate(int[] points,int total) {
        int sum=Arrays.stream(points).sum();
        int[] amounts=new int[3], remainder=new int[3];
        if (sum==0) return amounts;
        int left=total;
        for (int i=0;i<3;i++) {
            amounts[i]=points[i]*total/sum;
            remainder[i]=points[i]*total%sum;
            left-=amounts[i];
        }
        while (left-->0) {
            int best=0;
            for(int i=1;i<3;i++) if(remainder[i]>remainder[best]) best=i;
            amounts[best]++;
            remainder[best]=-1;
        }
        return amounts;
    }

    static int price(int family) { return family==SeasonCrop.cultivarIds().size() ? 80 : 5; }
    static ItemStack goods(int family) {
        return family==SeasonCrop.cultivarIds().size() ? new ItemStack(MIXER_ITEM.get()) : SeasonCrop.seeds(family);
    }
    private static boolean near(ServerPlayer p,BlockPos pos) {
        return p.isAlive() && !p.isSpectator() && p.canInteractWithBlock(pos,1)
                && p.level().hasChunkAt(pos) && p.level().mayInteract(p,pos)
                && p.level().getBlockState(pos).getBlock() instanceof FarmStation;
    }
    private static void open(ServerPlayer p,BlockPos pos) {
        if (!near(p,pos)) return;
        sessions.remove(p);
        var level=p.serverLevel();
        var state=level.getBlockState(pos);
        boolean shop=state.is(SHOP.get());
        if (!shop) {
            if (!(level.getBlockEntity(pos) instanceof Drum drum)) return;
            if (drum.owner!=null) {
                if (!drum.owner.equals(p.getUUID())) {
                    p.displayClientMessage(Component.literal("这桶肥料已有主人"),true);
                    return;
                }
                long left=drum.remaining(level);
                if (left>0) {
                    if (drum.materials.isEmpty()) {
                        p.displayClientMessage(Component.literal("配肥中 · 剩余 "+Math.ceilDiv(left,1200)+" 分钟"),true);
                        return;
                    }
                    var previous=new ArrayList<Input>();
                    for (var stack:drum.materials) {
                        var in=ingredient(previous.size(),stack,stack.getCount());
                        if (in!=null) previous.add(in);
                    }
                    String token=UUID.randomUUID().toString();
                    sessions.put(p,new Session(token,pos.immutable(),level.dimension().location(),false,previous,drum.materials));
                    show(p,new View(token,false,0,previous,null,left));
                    return;
                }
                int[] reward=drum.amounts;
                drum.clear(level);
                for(int i=0;i<3;i++) {
                    var stack=OUTPUTS.get(i).stack(1);
                    for(int n=reward[i];n>0;n-=stack.getMaxStackSize())
                        Xbgd.giveToInventory(p,stack.copyWithCount(Math.min(n,stack.getMaxStackSize())),true);
                }
                show(p,new View("",false,0,List.of(),reward,0));
                return;
            }
        }
        var meals=Xbgd.state(p);
        List<Input> list=shop ? List.of() : inputs(p,Xbgd.backpack(p),meals);
        String token=UUID.randomUUID().toString();
        sessions.put(p,new Session(token,pos.immutable(),level.dimension().location(),shop,list,null));
        show(p,new View(token,shop,meals.coins(),list,null,0));
    }
    private static void show(ServerPlayer p,View view) {
        DialogChannel.send(p,"farm","",Market.JSON.toJson(view));
    }

    static void act(ServerPlayer p,MarketRequest request) {
        if (request.action().equals("farmOpen")) {
            try { open(p,BlockPos.of(Long.parseLong(request.token()))); }
            catch(NumberFormatException ignored) {}
            return;
        }
        var session=sessions.get(p);
        if (session==null || !session.token.equals(request.token()) ||
                !session.dimension.equals(p.level().dimension().location()) || !near(p,session.pos)) return;
        sessions.remove(p);
        var state=p.level().getBlockState(session.pos);
        if (session.shop!=state.is(SHOP.get())) return;
        var meals=Xbgd.state(p);
        if (session.refund!=null) {
            if (!request.action().equals("farmRedo") ||
                    !(p.level().getBlockEntity(session.pos) instanceof Drum drum) ||
                    !p.getUUID().equals(drum.owner) || drum.materials!=session.refund ||
                    drum.remaining(p.level())==0) return;
            drum.clear(p.level());
            var stored=new ArrayList<ItemStack>();
            for (var stack:session.refund) {
                if (GroundParcel.belongs(stack)) stored.add(stack);
                else Xbgd.giveToInventory(p,stack,false);
            }
            Xbgd.store(p,meals,stored);
            open(p,session.pos);
        } else if (session.shop && request.action().equals("farmBuy")) {
            int family;
            try { family=Integer.parseInt(request.text()); } catch(NumberFormatException e) { return; }
            if (family<0 || family>SeasonCrop.cultivarIds().size()) return;
            if (meals.changeCoins(-price(family))) {
                Xbgd.commit(p,meals);
                Xbgd.giveToInventory(p,goods(family),true);
            }
            open(p,session.pos);
        } else if (!session.shop && request.action().equals("farmMix") &&
                p.level().getBlockEntity(session.pos) instanceof Drum drum && drum.owner==null) {
            var bag=Xbgd.backpack(p);
            var current=inputs(p,bag,meals);
            var amounts=request.amounts();
            var batch=mix(current,amounts);
            if (batch==null || batch.units==0 || !current.equals(session.inputs)) {
                p.displayClientMessage(Component.literal("原料已变化，请重新配肥"),true);
                return;
            }
            var catalog=MealState.Meal.values();
            var materials=new ArrayList<ItemStack>();
            for (var input:current) {
                int slot=input.slot, n=amounts.getOrDefault(slot,0);
                if (n==0) continue;
                if (slot<0) {
                    var entry=bag.get(slot);
                    materials.add(entry.stack().copyWithCount(n));
                    bag.subtract(entry,n);
                } else if (slot>=INVENTORY) {
                    materials.add(p.getInventory().removeItem(slot-INVENTORY,n));
                } else {
                    materials.add(new ItemStack(catalog[slot].item(),n));
                    meals.subtract(catalog[slot],n);
                }
            }
            drum.materials=List.copyOf(materials);
            drum.owner=p.getUUID();
            drum.finishTick=p.level().getGameTime()+batch.ticks();
            drum.amounts=batch.amounts;
            drum.setChanged();
            p.level().setBlock(session.pos,state.setValue(PHASE,1),Block.UPDATE_CLIENTS);
            Xbgd.saveBackpack(p,bag);
            Xbgd.commit(p,meals);
            p.displayClientMessage(Component.literal("已开始配肥"),true);
        }
    }
}
