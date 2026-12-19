package xbgd;

import com.google.gson.Gson;
import com.mojang.brigadier.arguments.StringArgumentType;
import net.minecraft.commands.Commands;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.*;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.bus.api.EventPriority;
import java.time.LocalDate;
import java.util.*;

final class Market {
    static final Gson JSON = new Gson();
    record Board(long day,long period,long revision,int[] families,int[] prices,int[] previous,int[] sown,long[] starts,long[] ends) {}
    record Lot(int slot,int crop,int grade,int count,long harvested,int price,boolean current) {}
    record View(String token,String owner,Board board,List<Lot> lots,int coins,int[] sold,int[] quarters,int[] totals,
                List<MarketCommunity.Note> notes,List<MarketCommunity.Neighbor> visitors,boolean publicReturn,String status) {}
    record Session(UUID token,ServerLevel level,BlockPos pos,UUID owner,Board board,int[] totals) {}
    private static final Map<ServerPlayer,Session> sessions=new WeakHashMap<>();
    private static final Map<ServerPlayer,Board> synced=new WeakHashMap<>();

    static void register() {
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, Market::planted);
        NeoForge.EVENT_BUS.addListener(EventPriority.LOWEST, Market::harvested);
        NeoForge.EVENT_BUS.addListener(Market::commands);
    }
    private static int family(Block b) {
        if (b instanceof SeasonCrop crop) return crop.family();
        if (b==Blocks.WHEAT) return 0;
        if (b==Blocks.BEETROOTS) return 4;
        if (b==Blocks.POTATOES) return 5;
        if (b==Blocks.NETHER_WART) return 8;
        if (b==Blocks.CARROTS) return 12;
        return -1;
    }
    private static void planted(BlockEvent.EntityPlaceEvent event) {
        if (event.getEntity() instanceof ServerPlayer p) {
            int f=family(event.getPlacedBlock().getBlock());
            if (f>=0) {
                MarketData.get(p.serverLevel(),p.getUUID()).record(f,1,true,p.serverLevel());
                if (event.getPlacedBlock().getBlock() instanceof SeasonCrop) return;
                var plots=plots(p.serverLevel());
                var plot=new net.minecraft.nbt.CompoundTag();
                plot.putUUID("farmer",p.getUUID());
                plot.putLong("day",MarketData.day(MarketData.now()));
                plot.putInt("family",f);
                plots.data.put(plotKey(p.serverLevel(),event.getPos()),plot);
                plots.setDirty();
            }
        }
    }
    private static MarketData plots(ServerLevel level){return MarketData.get(level,new UUID(0,1));}
    private static String plotKey(ServerLevel level,BlockPos pos){return level.dimension().location()+"@"+pos.asLong();}
    private static void harvested(BlockDropsEvent event) {
        BlockState state=event.getState();
        int f=family(state.getBlock());
        if(f<0 || state.getBlock() instanceof SeasonCrop)return;
        var plots=plots(event.getLevel());
        String key=plotKey(event.getLevel(),event.getPos());
        if(!plots.data.contains(key))return;
        var plot=plots.data.getCompound(key);
        plots.data.remove(key); plots.setDirty();
        if (!(event.getBreaker() instanceof ServerPlayer player) || player.isCreative() || plot.getInt("family")!=f ||
                MarketData.day(MarketData.now())-plot.getLong("day")<MarketData.growDays(f) ||
                !(state.getBlock() instanceof CropBlock crop ? crop.isMaxAge(state)
                : state.getValue(NetherWartBlock.AGE)==3)) return;
        var stack=PlantCatalog.variant(f,1);
        int amount=event.getDrops().stream().map(e->e.getItem()).filter(item->item.is(switch(f){
            case 0->net.minecraft.world.item.Items.WHEAT;case 4->net.minecraft.world.item.Items.BEETROOT;
            case 5->net.minecraft.world.item.Items.POTATO;case 8->net.minecraft.world.item.Items.NETHER_WART;
            default->net.minecraft.world.item.Items.CARROT;
        })).mapToInt(ItemStack::getCount).sum();
        if(amount<=0)return;
        stack.setCount(amount);
        MarketData.stamp(stack,MarketData.day(MarketData.now()));
        MarketData.get(player.serverLevel(),plot.getUUID("farmer")).record(f,amount,false,player.serverLevel());
        Xbgd.pickUp(player,List.of(stack));
    }
    static Board board(MarketData data,long now,ServerLevel level) {
        data.refresh(now,level.getServer().overworld().getDayTime()/24000);
        long day=MarketData.day(now);
        int size=MarketData.SIZE;
        int[] prices=new int[size],previous=new int[size],sown=new int[size];
        long[] starts=new long[size],ends=new long[size];
        for(int i=0;i<size;i++){
            prices[i]=data.price(i); previous[i]=data.data.getInt("previous"+i); sown[i]=data.data.getInt("sown"+i);
            starts[i]=data.start(i,day); ends[i]=data.end(i,day);
        }
        return new Board(day,data.data.getLong("period"),data.data.getLong("sequence"),data.families(day),prices,previous,sown,starts,ends);
    }
    static void tick(ServerPlayer p) {
        if(p.tickCount%20!=1)return;
        var data=MarketData.get(p.serverLevel(),p.getUUID());
        long now=MarketData.now();
        data.refresh(now,p.getServer().overworld().getDayTime()/24000);
        Board old=synced.get(p);
        boolean changed = old==null || old.day!=MarketData.day(now) || old.period!=data.data.getLong("period") || old.revision!=data.data.getLong("sequence");
        if(changed || sownChanged(old,data)){
            Board board=board(data,now,p.serverLevel());
            synced.put(p,board);
            DialogChannel.send(p,"market_board","",JSON.toJson(board));
        }
        Session session=sessions.get(p);
        if(session==null)return;
        if(!near(p,session)){
            sessions.remove(p);
            DialogChannel.send(p,"market_closed",session.token.toString(),"");
            return;
        }
        var stall=MarketData.get(session.level,session.owner);
        stall.refresh(now,p.getServer().overworld().getDayTime()/24000);
        if(session.board.day!=MarketData.day(now) || session.board.period!=stall.data.getLong("period")
                || session.board.revision!=stall.data.getLong("sequence")){
            open(p,session.pos,"行情已更新");
        }else if(updateTotals(session)){
            DialogChannel.send(p,"market_totals",session.token.toString(),JSON.toJson(session.totals));
        }
    }
    private static boolean updateTotals(Session session){
        var shared=MarketData.totals(session.level);
        boolean changed=false;
        for(int f:session.board.families){
            int total=Math.max(session.board.sown[f],shared.data.getInt("sown"+f));
            if(session.totals[f]!=total){
                session.totals[f]=total;
                changed=true;
            }
        }
        return changed;
    }
    private static boolean sownChanged(Board old, MarketData data) {
        for (int f = 0; f < MarketData.SIZE; f++) {
            if (old.sown()[f] != data.data.getInt("sown" + f)) return true;
        }
        return false;
    }
    private static boolean near(ServerPlayer player,Session s) {
        return s!=null && player.isAlive() && s.level==player.serverLevel() && player.distanceToSqr(s.pos.getCenter())<=36
                && s.level.getBlockEntity(s.pos) instanceof MarketStand.Sign sign
                && s.owner.equals(sign.owner==null ? player.getUUID() : sign.owner);
    }
    static void open(ServerPlayer p,BlockPos pos,String message) {
        if(!(p.serverLevel().getBlockEntity(pos) instanceof MarketStand.Sign sign))return;
        var owner=sign.owner==null ? p.getUUID() : sign.owner;
        var data=MarketData.get(p.serverLevel(),owner);
        long now=MarketData.now();
        var b=board(data,now,p.serverLevel());
        var session=new Session(UUID.randomUUID(),p.serverLevel(),pos.immutable(),owner,b,new int[MarketData.SIZE]);
        if(!near(p,session))return;
        sessions.put(p,session);
        List<Lot> lots=new ArrayList<>();
        for(var entry:Xbgd.backpack(p).entries()){
            int crop=PlantCatalog.crop(entry.stack());
            if(crop<0)continue;
            long harvested=MarketData.harvestDay(entry.stack());
            int grade=MarketData.grade(entry.stack(),crop);
            int price=data.offer(crop,grade,harvested,b);
            if(price>0)lots.add(new Lot(entry.slot(),crop,grade,(int)Math.min(Integer.MAX_VALUE,entry.count()),harvested,price,data.current(crop/5,harvested,b.day)));
        }
        var sold=new int[MarketData.SIZE];
        for(int f:b.families)sold[f]=soldTag(data,p,b.day).getInt("f"+f);
        int[] quarters=new int[MarketData.SIZE];
        updateTotals(session);
        for (int f:b.families)quarters[f]=data.quarters(f);
        var visitors=new ArrayList<MarketCommunity.Neighbor>();
        visitors.add(MarketCommunity.quote(p,p,now));
        p.getServer().getPlayerList().getPlayers().stream().filter(v->v!=p).limit(31)
                .forEach(v->visitors.add(MarketCommunity.quote(v,p,now)));
        var profile=MarketData.get(p.serverLevel(),p.getUUID());
        DialogChannel.send(p,"market","",JSON.toJson(new View(session.token.toString(),sign.ownerName,b,lots,
                Xbgd.state(p).coins(),sold,quarters,session.totals,MarketCommunity.notes(data,p),visitors,
                !profile.data.getBoolean("privateReturn"),message)));
    }
    private static net.minecraft.nbt.CompoundTag soldTag(MarketData d,ServerPlayer p,long day) {
        if(d.data.getLong("soldDay")!=day){
            d.data.putLong("soldDay",day);
            d.data.put("sold",new net.minecraft.nbt.CompoundTag());
            d.setDirty();
        }
        var all=d.data.getCompound("sold");
        String key=p.getStringUUID();
        if(!all.contains(key))all.put(key,new net.minecraft.nbt.CompoundTag());
        return all.getCompound(key);
    }
    static void act(ServerPlayer p, MarketRequest req) {
        Session s=sessions.get(p);
        if(!near(p,s) || !s.token.toString().equals(req.token())){
            DialogChannel.send(p,"market_closed",req.token(),"");return;
        }
        sessions.remove(p);
        if(req.action().equals("close"))return;
        var d=MarketData.get(s.level,s.owner);
        Board b=board(d,MarketData.now(),s.level);
        var profile=MarketData.get(s.level,p.getUUID());
        if (req.action().equals("privacy")) {
            profile.data.putBoolean("privateReturn",!"show".equals(req.text()));
            profile.setDirty();
            open(p,s.pos,""); return;
        }
        if (req.action().equals("like")) {
            MarketCommunity.like(p,req.text());
            open(p,s.pos,""); return;
        }
        if(req.action().equals("note")){
            var text=net.minecraft.util.StringUtil.filterText(req.text()).strip();
            int family=req.amounts().getOrDefault(0,-1);
            if(text.isBlank() || text.length()>80 || Arrays.stream(b.families).noneMatch(f->f==family)){
                open(p,s.pos,"请检查留言内容和作物"); return;
            }
            MarketCommunity.post(p,b.day,family,text);
            open(p,s.pos,"留言已发布"); return;
        }
        if(!req.action().equals("sell") || req.amounts().isEmpty()) {open(p,s.pos,"");return;}
        if(b.day!=s.board.day || b.period!=s.board.period || b.revision!=s.board.revision){open(p,s.pos,"行情已更新，请重新确认");return;}
        var bag=Xbgd.backpack(p);
        var state=Xbgd.state(p);
        var sold=soldTag(d,p,b.day);
        int[] byFamily=new int[MarketData.SIZE];
        long total=0, baseline=0;
        for(var line:req.amounts().entrySet()){
            var e=bag.get(line.getKey()); int n=line.getValue();
            if(e==null || n<=0 || n>50 || n>e.count()){open(p,s.pos,"库存已变动");return;}
            int crop=PlantCatalog.crop(e.stack());
            int grade=MarketData.grade(e.stack(),crop);
            int price=crop<0 ? 0 : d.offer(crop,grade,MarketData.harvestDay(e.stack()),b);
            if(price==0){open(p,s.pos,"该作物不在本期收购清单");return;}
            int f=crop/5;
            byFamily[f]+=n;
            if(byFamily[f]+sold.getInt("f"+f)>50){open(p,s.pos,"该作物今日收购数量已满");return;}
            total+=(long)n*price;
            baseline+=(long)n*MarketData.variantPrice(d.previousQuarters(f),grade);
        }
        if(total>Integer.MAX_VALUE || !state.changeCoins((int)total)){open(p,s.pos,"碎钱已达到上限");return;}
        req.amounts().forEach((slot,n)->bag.subtract(bag.get(slot),n));
        for(int f:b.families)sold.putInt("f"+f,sold.getInt("f"+f)+byFamily[f]);
        MarketCommunity.sale(profile,b.day,total,baseline);
        d.setDirty(); Xbgd.saveBackpack(p,bag); Xbgd.commit(p,state);
        open(p,s.pos,"出售成功  +"+total+" 碎钱");
    }
    private static void commands(RegisterCommandsEvent event){
        event.getDispatcher().register(Commands.literal("petitplanet_market").requires(s->s.hasPermission(2))
                .then(Commands.literal("window").then(Commands.argument("start",StringArgumentType.string())
                .then(Commands.argument("end",StringArgumentType.string()).executes(ctx->{
                    var p=ctx.getSource().getPlayerOrException();
                    int crop=PlantCatalog.crop(p.getMainHandItem());
                    if(crop<0){
                        var e=Xbgd.backpack(p).get(Showcase.heldSlot(p));
                        if(e!=null)crop=PlantCatalog.crop(e.stack());
                    }
                    if(crop<0){ctx.getSource().sendFailure(Component.literal("请先手持一种作物"));return 0;}
                    try {
                        long start=LocalDate.parse(StringArgumentType.getString(ctx,"start")).toEpochDay();
                        long end=LocalDate.parse(StringArgumentType.getString(ctx,"end")).toEpochDay();
                        if(end<start)throw new IllegalArgumentException();
                        MarketData.get(p.serverLevel(),p.getUUID()).window(crop/5,start,end);
                        p.sendSystemMessage(Component.literal("已设置 ").append(PlantCatalog.variant(crop/5,1).getHoverName())
                                .append(" 的上市日期 "+LocalDate.ofEpochDay(start)+" 至 "+LocalDate.ofEpochDay(end))); return 1;
                    } catch(java.time.DateTimeException | IllegalArgumentException ex){
                        ctx.getSource().sendFailure(Component.literal("日期使用 YYYY-MM-DD，结束日期须晚于或等于开始日期")); return 0;
                    }
                })))));
    }
}
