package xbgd;

import net.minecraft.core.*;
import net.minecraft.core.registries.Registries;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.context.BlockPlaceContext;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.entity.*;
import net.minecraft.world.level.block.state.*;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.shapes.*;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.registries.*;

final class MarketStand extends Block implements EntityBlock {
    static final net.minecraft.world.level.block.state.properties.IntegerProperty PART=net.minecraft.world.level.block.state.properties.IntegerProperty.create("part",0,8);
    private static final DeferredRegister.Blocks BLOCKS=DeferredRegister.createBlocks(Xbgd.ID);
    static final DeferredBlock<MarketStand> BLOCK=BLOCKS.register("crop_market",MarketStand::new);
    static final DeferredItem<net.minecraft.world.item.BlockItem> ITEM=Xbgd.ITEMS.registerSimpleBlockItem(BLOCK);
    private static final DeferredRegister<BlockEntityType<?>> TYPES=DeferredRegister.create(Registries.BLOCK_ENTITY_TYPE,Xbgd.ID);
    static final DeferredHolder<BlockEntityType<?>,BlockEntityType<Sign>> SIGN=TYPES.register("market_sign",
            ()->BlockEntityType.Builder.of(Sign::new,BLOCK.get()).build(null));
    static void register(IEventBus bus){BLOCKS.register(bus); TYPES.register(bus);}
    MarketStand(){
        super(Properties.of().strength(2).sound(SoundType.WOOD).noOcclusion());
        registerDefaultState(defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING,Direction.SOUTH).setValue(PART,1));
    }
    @Override protected void createBlockStateDefinition(StateDefinition.Builder<Block,BlockState> builder){builder.add(BlockStateProperties.HORIZONTAL_FACING,PART);}
    private static BlockPos offset(BlockState state,BlockPos pos,int dx){
        return pos.relative(state.getValue(BlockStateProperties.HORIZONTAL_FACING).getCounterClockWise(),dx);
    }
    private static BlockPos cell(BlockState state,BlockPos base,int part){
        return offset(state,base,part%3-1).above(part/3);
    }
    private static BlockPos base(BlockState state,BlockPos pos){
        int part=state.getValue(PART);
        return offset(state,pos,1-part%3).below(part/3);
    }
    @Override public BlockState getStateForPlacement(BlockPlaceContext ctx){
        var state=defaultBlockState().setValue(BlockStateProperties.HORIZONTAL_FACING,ctx.getHorizontalDirection().getOpposite());
        for(int part=0;part<9;part++){
            var side=cell(state,ctx.getClickedPos(),part);
            if(ctx.getLevel().isOutsideBuildHeight(side) || !ctx.getLevel().getWorldBorder().isWithinBounds(side) || !ctx.getLevel().getBlockState(side).canBeReplaced(ctx)
                    || !ctx.getLevel().isUnobstructed(state,side,CollisionContext.empty()))return null;
        }
        return state;
    }
    @Override public BlockEntity newBlockEntity(BlockPos pos,BlockState state){return state.getValue(PART)==1?new Sign(pos,state):null;}
    @Override public void setPlacedBy(Level level,BlockPos pos,BlockState state,net.minecraft.world.entity.LivingEntity placer,net.minecraft.world.item.ItemStack stack){
        if(!level.isClientSide)for(int part=0;part<9;part++){
            if(part!=1)level.setBlock(cell(state,pos,part),state.setValue(PART,part),3);
        }
        if(placer instanceof ServerPlayer player && level.getBlockEntity(pos) instanceof Sign sign){
            sign.owner=player.getUUID();
            sign.ownerName=player.getGameProfile().getName();
            sign.fullHeight=true;
            sign.refresh(player.serverLevel());
            sign.setChanged();
        }
    }
    @Override protected void onRemove(BlockState oldState,Level level,BlockPos pos,BlockState next,boolean moving){
        super.onRemove(oldState,level,pos,next,moving);
        if(level.isClientSide || next.is(this))return;
        int removed=oldState.getValue(PART);
        BlockPos anchor=base(oldState,pos);
        for(int i=0;i<9;i++){
            if(i==removed)continue;
            var other=cell(oldState,anchor,i);
            if(level.getBlockState(other)==oldState.setValue(PART,i))level.removeBlock(other,false);
        }
    }
    @Override public <T extends BlockEntity> BlockEntityTicker<T> getTicker(Level level,BlockState state,BlockEntityType<T> type){
        return level.isClientSide || type!=SIGN.get()?null:(world,pos,st,be)->{
            if(world.getGameTime()%20==0)((Sign)be).refresh((net.minecraft.server.level.ServerLevel)world);
        };
    }
    @Override protected VoxelShape getShape(BlockState state,BlockGetter level,BlockPos pos,CollisionContext ctx){return box(0,0,0,16,16,16);}
    @Override protected InteractionResult useWithoutItem(BlockState state,Level level,BlockPos pos,Player p,BlockHitResult hit){
        if(p instanceof ServerPlayer player)Market.open(player,base(state,pos),"");
        return InteractionResult.sidedSuccess(level.isClientSide);
    }
    static final class Sign extends BlockEntity {
        java.util.UUID owner;
        String ownerName="";
        Market.Board quote;
        boolean fullHeight;
        private void upgrade(net.minecraft.server.level.ServerLevel world){
            var state=getBlockState();
            for(int part=3;part<9;part++){
                var at=cell(state,worldPosition,part);
                if(world.isOutsideBuildHeight(at)||!world.hasChunkAt(at)||!world.isEmptyBlock(at)
                        || !world.isUnobstructed(state,at,CollisionContext.empty()))return;
            }
            for(int part=3;part<9;part++)world.setBlock(cell(state,worldPosition,part),state.setValue(PART,part),3);
            fullHeight=true;
            setChanged();
        }
        void refresh(net.minecraft.server.level.ServerLevel world){
            if(owner==null)return;
            if(!fullHeight)upgrade(world);
            var d=MarketData.get(world,owner);
            long now=MarketData.now();
            d.refresh(now,world.getServer().overworld().getDayTime()/24000);
            if(quote!=null && quote.period()==d.data.getLong("period") && quote.day()==MarketData.day(now) && quote.revision()==d.data.getLong("sequence"))return;
            quote=Market.board(d,now,world);
            world.sendBlockUpdated(worldPosition,getBlockState(),getBlockState(),2);
        }
        @Override protected void saveAdditional(net.minecraft.nbt.CompoundTag tag,HolderLookup.Provider regs){
            super.saveAdditional(tag,regs);
            if(owner!=null)tag.putUUID("Owner",owner);
            tag.putString("OwnerName",ownerName);
            tag.putBoolean("FullHeight",fullHeight);
        }
        @Override protected void loadAdditional(net.minecraft.nbt.CompoundTag tag,HolderLookup.Provider regs){
            super.loadAdditional(tag,regs);
            owner=tag.hasUUID("Owner")?tag.getUUID("Owner"):null;
            ownerName=tag.getString("OwnerName");
            fullHeight=tag.getBoolean("FullHeight");
            quote=tag.contains("Quote")?Market.JSON.fromJson(tag.getString("Quote"),Market.Board.class):null;
        }
        @Override public net.minecraft.nbt.CompoundTag getUpdateTag(HolderLookup.Provider regs){
            var tag=saveWithoutMetadata(regs);
            if(quote!=null)tag.putString("Quote",Market.JSON.toJson(quote));
            return tag;
        }
        @Override public net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket getUpdatePacket(){
            return net.minecraft.network.protocol.game.ClientboundBlockEntityDataPacket.create(this);
        }
        Sign(BlockPos pos,BlockState state){super(SIGN.get(),pos,state);}
    }
}
