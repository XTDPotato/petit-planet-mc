package xbgd;

import java.util.*;
import net.minecraft.core.*;
import net.minecraft.core.registries.*;
import net.minecraft.nbt.CompoundTag;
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
            if (world.getGameTime()%20==0 && ((Drum)be).finish<=MarketData.now())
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
        long finish;
        int[] amounts = new int[3];
        Drum(BlockPos pos,BlockState state) { super(TYPE.get(),pos,state); }
        @Override protected void saveAdditional(CompoundTag tag,HolderLookup.Provider regs) {
            super.saveAdditional(tag,regs);
            if (owner!=null) tag.putUUID("Owner",owner);
            tag.putLong("Finish",finish);
            tag.putIntArray("Amounts",amounts);
        }
        @Override protected void loadAdditional(CompoundTag tag,HolderLookup.Provider regs) {
            super.loadAdditional(tag,regs);
            owner=tag.hasUUID("Owner") ? tag.getUUID("Owner") : null;
            finish=tag.getLong("Finish");
            amounts=Arrays.copyOf(tag.getIntArray("Amounts"),3);
        }
    }

    record Input(int slot,String id,int count,int group) {
        Input(int slot, ItemStack stack, long count,int group) {
            this(slot,BuiltInRegistries.ITEM.getKey(stack.getItem()).toString(),(int)Math.min(count,Integer.MAX_VALUE),group);
        }
        ItemStack stack() { return new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(id))); }
    }
    record Batch(int units,int minutes,int[] effects,int[] amounts) {}
    record View(String token,boolean shop,int coins,List<Input> inputs,int[] rewards) {}
    private record Session(String token, BlockPos pos, ResourceLocation dimension, boolean shop, List<Input> inputs) {}
    private static final Map<ServerPlayer,Session> sessions = new WeakHashMap<>();
    static final int LIMIT = 50;
    private static final int INVENTORY = 10000;
    static final List<CropFertilizer> OUTPUTS = List.of(CropFertilizer.ROOT,CropFertilizer.QUALITY,CropFertilizer.YIELD);

    private static List<Input> inputs(ServerPlayer p,BackpackStorage bag,MealState meals) {
        List<Input> list=new ArrayList<>();
        for (var entry:bag.entries()) {
            var s=entry.stack();
            int group=s.is(WeedPatch.ITEM.get()) || PlantCatalog.contains(s) ? 1 :
                    ShoreSpecies.of(s)!=null || AquaticCatalog.of(s)!=null ? 3 : 0;
            if (group!=0) list.add(new Input(entry.slot(),s,entry.count(),group));
        }
        for (var meal:MealState.Meal.values()) if (meals.count(meal).signum()>0)
            list.add(new Input(meal.ordinal(),new ItemStack(meal.item()),
                    meals.count(meal).min(java.math.BigInteger.valueOf(Integer.MAX_VALUE)).intValue(),2));
        for (int i=0;i<p.getInventory().items.size();i++) {
            var s=p.getInventory().getItem(i);
            if (CropCompatibility.nativeSeedFamily(s)>=0 || s.is(net.minecraft.tags.ItemTags.SAPLINGS))
                list.add(new Input(INVENTORY+i,s,s.getCount(),1));
        }
        return list;
    }

    // Tenths of a point. The same calculation drives the preview and the saved batch.
    static Batch mix(List<Input> inputs,Map<Integer,Integer> selected) {
        int n=0, matched=0;
        int[] points=new int[3];
        for (var input:inputs) {
            if (!selected.containsKey(input.slot)) continue;
            int count=selected.get(input.slot);
            if (count<=0 || count>input.count || count>LIMIT-n) return null;
            n+=count;
            matched++;
            int[] weights=input.id.equals(Xbgd.ID+":"+WeedPatch.ITEM_ID) ? new int[]{10,5,5} :
                    switch(input.group) {
                        case 1 -> new int[]{15,12,14};
                        case 2 -> new int[]{5,20,10};
                        default -> new int[]{10,10,20};
                    };
            for (int i=0;i<3;i++) points[i]+=count*weights[i];
        }
        if (matched!=selected.size()) return null;
        int total=(n*7+9)/10;
        int sum=Arrays.stream(points).sum();
        int[] amounts=new int[3];
        // Allocate whole bags by largest remainder, preserving the total even for a single input.
        int[] remainder=new int[3];
        if (sum>0) {
            int left=total;
            for (int i=0;i<3;i++) {
                amounts[i]=points[i]*total/sum;
                remainder[i]=points[i]*total%sum;
                left-=amounts[i];
                points[i]=(points[i]+5)/10;
            }
            while (left-->0) {
                int best=0;
                for(int i=1;i<3;i++) if(remainder[i]>remainder[best]) best=i;
                amounts[best]++;
                remainder[best]=-1;
            }
        }
        return new Batch(n,16*total,points,amounts);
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
                long left=drum.finish-MarketData.now();
                if (left>0) {
                    p.displayClientMessage(Component.literal("配肥中 · 剩余 "+(left+59)/60+" 分钟"),true);
                    return;
                }
                int[] reward=drum.amounts;
                drum.owner=null;
                drum.amounts=new int[3];
                drum.finish=0;
                drum.setChanged();
                level.setBlock(pos,state.setValue(PHASE,0),Block.UPDATE_CLIENTS);
                for(int i=0;i<3;i++) if(reward[i]>0) Xbgd.giveToInventory(p,OUTPUTS.get(i).stack(reward[i]),true);
                show(p,new View("",false,0,List.of(),reward));
                return;
            }
        }
        var meals=Xbgd.state(p);
        List<Input> list=shop ? List.of() : inputs(p,Xbgd.backpack(p),meals);
        String token=UUID.randomUUID().toString();
        sessions.put(p,new Session(token,pos.immutable(),level.dimension().location(),shop,list));
        show(p,new View(token,shop,meals.coins(),list,null));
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
        if (session.shop && request.action().equals("farmBuy")) {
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
            amounts.forEach((slot,n)->{
                if(slot<0) bag.subtract(bag.get(slot),n);
                else if(slot>=INVENTORY) p.getInventory().removeItem(slot-INVENTORY,n);
                else meals.subtract(catalog[slot],n);
            });
            drum.owner=p.getUUID();
            drum.finish=MarketData.now()+batch.minutes*60L;
            drum.amounts=batch.amounts;
            drum.setChanged();
            p.level().setBlock(session.pos,state.setValue(PHASE,1),Block.UPDATE_CLIENTS);
            Xbgd.saveBackpack(p,bag);
            Xbgd.commit(p,meals);
            p.displayClientMessage(Component.literal("已开始配肥"),true);
        }
    }
}
