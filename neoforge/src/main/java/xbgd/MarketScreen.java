package xbgd;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.*;
import net.minecraft.Util;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.PlayerFaceRenderer;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

final class MarketScreen extends Screen {
    private enum Page { QUOTES, FORECAST, SELL, VARIANTS, CONFIRM, HELP, NEWS, FRIENDS, RANK, NOTES, MINE, WRITE }
    private record Hit(int x,int y,int w,int h,Runnable run){
        boolean contains(double mx,double my){return mx>=x&&my>=y&&mx<x+w&&my<y+h;}
    }
    private static final int PAPER=0xffefecd7, INK=0xff564735, MUTED=0xff887d68, GOLD=0xffffd263,
            LIGHT=0xfffffbdb, DARK=0xff39312c, UP=0xffec7453, DOWN=0xff83973c, DIM=0xffc7c5b0;
    private static final DateTimeFormatter DATE=DateTimeFormatter.ofPattern("yyyy/MM/dd"), SHORT=DateTimeFormatter.ofPattern("MM/dd");
    private final List<Hit> hits=new ArrayList<>();
    private final Map<Integer,Integer> quantities=new LinkedHashMap<>();
    private final EnumMap<Page,Integer> offsets=new EnumMap<>(Page.class);
    private Market.View view;
    private Page page=Page.QUOTES, home=Page.QUOTES, notesPage=Page.NOTES, beforeHelp=Page.QUOTES;
    private int family,scroll,maxScroll,activeSlot,mx,my,sliderX,sliderY,sliderW,sortBy=-1;
    private boolean dragging,waiting,newsRead;
    private EditBox note;
    private float scale;
    private int w,h,barX,barTop,barHeight,barThumb,grab=-1;
    private long forecastAt,statusAt,sentAt;
    private static long readPeriod=-1;
    private static String readOwner="";
    private List<MarketCommunity.Neighbor> friends,ranking;
    private List<MarketCommunity.Note> mine;
    private final Map<MarketCommunity.Note,List<net.minecraft.util.FormattedCharSequence>> wrapped=new HashMap<>();

    MarketScreen(Market.View view){
        super(Component.literal("今日菜市"));
        update(view);
    }
    private void lists(){
        var self=view.visitors().getFirst();
        friends=new ArrayList<>(view.visitors().subList(1,view.visitors().size()));
        if(sortBy>=0)friends.sort(Comparator.comparingInt(this::sortPrice).reversed());
        ranking=view.visitors().stream().filter(v->v.returnBps()!=null && (v!=self || view.publicReturn()))
                .sorted(Comparator.comparingInt((MarketCommunity.Neighbor v)->v.returnBps()).reversed()).toList();
        mine=view.notes().stream().filter(n->self.id().equals(n.author())).toList();
    }
    private int sortPrice(MarketCommunity.Neighbor v){
        for(int i=0;i<v.families().length;i++)if(v.families()[i]==sortBy)return v.prices()[i];
        return -1;
    }
    void update(Market.View next){
        boolean changed=view==null || view.board().period()!=next.board().period() || view.board().revision()!=next.board().revision();
        view=next;
        wrapped.clear();
        waiting=false;
        statusAt=Util.getMillis();
        if(changed){
            family=view.board().families()[0];
            newsRead=readPeriod==view.board().period() && readOwner.equals(view.owner()); sortBy=-1;
            if(page==Page.VARIANTS || page==Page.SELL || page==Page.CONFIRM)go(Page.QUOTES);
        }
        if(page==Page.CONFIRM)go(Page.QUOTES);
        if(page==Page.WRITE && next.status().equals("留言已发布")){
            note.setValue(""); go(notesPage); scroll=0;
        }
        quantities.clear(); activeSlot=0;
        lists();
    }
    @Override protected void init(){
        wrapped.clear();
        scale=Math.min(width/464f,height/360f);
        w=Math.round(width/scale); h=Math.round(height/scale);
        String draft=note==null?"":note.getValue();
        note=new EditBox(font,(int)((w/2-112)*scale),(int)((h/2-3)*scale),Math.round(224*scale),Math.max(14,Math.round(18*scale)),Component.literal("留言"));
        note.setMaxLength(80);note.setValue(draft);note.setVisible(page==Page.WRITE);addWidget(note);
    }
    @Override public boolean isPauseScreen(){return false;}
    @Override public void tick(){
        // A stand may be broken or left behind while the server is handling a request.
        if(waiting && Util.getMillis()-sentAt>5000)super.onClose();
    }
    Market.View snapshot(){return view;}
    @Override public void onClose(){
        if(waiting)return;
        switch(page){
            case QUOTES,FORECAST->{send("close","",Map.of());super.onClose();}
            case WRITE->go(notesPage);
            case CONFIRM->go(Page.SELL);
            case HELP->go(beforeHelp);
            default->go(home);
        }
    }
    private void send(String action,String text,Map<Integer,Integer> amounts){
        if(waiting)return;
        waiting=true;
        sentAt=Util.getMillis();
        PacketDistributor.sendToServer(new MarketRequest(view.token(),action,text,Map.copyOf(amounts)));
    }
    private void go(Page p){
        if(p==Page.HELP)beforeHelp=page;
        offsets.put(page,scroll);
        page=p;scroll=offsets.getOrDefault(p,0);maxScroll=0;dragging=false;grab=-1;
        if(p==Page.QUOTES || p==Page.FORECAST)home=p;
        if(p==Page.NOTES || p==Page.MINE)notesPage=p;
        if(p==Page.NEWS){
            newsRead=true;readPeriod=view.board().period();readOwner=view.owner();
        }
        if(note!=null){
            note.setVisible(p==Page.WRITE);
            setFocused(p==Page.WRITE?note:null);
        }
    }
    private void open(Page p){
        go(p);
        if(p==Page.FORECAST)forecastAt=Util.getMillis();
        if(p==Page.FORECAST || p==Page.FRIENDS || p==Page.NOTES || p==Page.RANK || p==Page.MINE)
            send("refresh","",Map.of());
    }
    private void box(GuiGraphics g,int x,int y,int width,int height,int color){
        MealArt.roundedPanel(g,x,y,width,height,Math.min(12,Math.min(width,height)/2),color);
    }
    private void text(GuiGraphics g,String s,int x,int y,int color){g.drawString(font,s,x,y,color,false);}
    private void center(GuiGraphics g,String s,int x,int y,int color){text(g,s,x-font.width(s)/2,y,color);}
    private void title(GuiGraphics g,String s,int cx,int cy,int color,float size){
        g.pose().pushPose();
        g.pose().translate(cx,cy,0);
        g.pose().scale(size,size,1);
        var label=Component.literal(s).withStyle(net.minecraft.ChatFormatting.BOLD);
        g.drawString(font,label,-font.width(label)/2,-4,color,false);
        g.pose().popPose();
    }
    private void right(GuiGraphics g,String s,int x,int y,int color){text(g,s,x-font.width(s),y,color);}
    private void dots(GuiGraphics g,int x,int y,int width,int color){
        for(int i=0;i<width;i+=3)g.fill(x+i,y,x+i+1,y+1,color);
    }
    private void button(GuiGraphics g,String s,int x,int y,int width,Runnable action){
        pill(g,s,x,y,width,16,PAPER,INK,action);
    }
    private void pill(GuiGraphics g,String s,int x,int y,int width,int height,int fill,int fg,Runnable action){
        Hit hit=new Hit(x,y,width,height,action);
        boolean over=hit.contains(mx,my);
        box(g,x,y,width,height,over?GOLD:fill);
        if(height>=21)title(g,s,x+width/2,y+height/2,over?INK:fg,1.08f);
        else center(g,s,x+width/2,y+(height-8)/2,over?INK:fg);
        hits.add(hit);
    }
    private void crop(GuiGraphics g,int c,int x,int y){
        BackpackScreen.drawItem(g,PlantCatalog.variant(c/5,c%5),x+8,y+8,16);
    }
    private String name(int f,int v){
        if(v<5)return PlantCatalog.variant(f,v).getHoverName().getString();
        String[] colors=f==1?new String[]{"芝粉","瑰黄","春翠","紫霓"}:new String[]{"湖青","芝粉","春翠","青云"};
        return colors[v-5]+"果王"+name(f,1);
    }
    private int pct(int f){return Math.round(100f*(view.board().prices()[f]-view.board().previous()[f])/Math.max(1,view.board().previous()[f]));}
    private String trend(int f){int change=pct(f);return (change>0?"↑":change<0?"↓":"")+Math.abs(change)+"%";}
    private int color(int f){return pct(f)>0?UP:pct(f)<0?DOWN:MUTED;}
    private String date(long day){return DATE.format(LocalDate.ofEpochDay(day));}
    private void coin(GuiGraphics g,int x,int y){MealArt.icon(g,"twig_coin",x,y,11);}
    private String timeLeft(long seconds){
        long minutes=Math.max(0,seconds+59)/60;
        if(minutes>=1440)return minutes/1440+"天"+minutes%1440/60+"小时";
        return (minutes>=60?minutes/60+"小时":"")+minutes%60+"分钟";
    }
    private long until(long day){return LocalDate.ofEpochDay(day).atStartOfDay(MarketData.ZONE).toEpochSecond()-MarketData.now();}

    @Override public void render(GuiGraphics g,int mouseX,int mouseY,float dt){
        hits.clear();barHeight=0;
        mx=(int)(mouseX/scale); my=(int)(mouseY/scale);
        g.pose().pushPose();g.pose().scale(scale,scale,1);
        boolean social=page==Page.FRIENDS||page==Page.RANK;
        boolean board=page==Page.NOTES||page==Page.MINE||page==Page.WRITE;
        int shade=social||board?386:249;
        for(int i=0;i<shade;i+=4)g.fill(w-shade+i,0,w-shade+i+4,h,((int)(174*Math.min(1,i/(social||board?139.:194.)))<<24)|0x1c1b22);
        header(g,social,board);
        if(social)friends(g);
        else if(board)messages(g);
        else{
            tabs(g,w-220,202,"收购","菜价预测",home==Page.QUOTES,Page.QUOTES,Page.FORECAST);
            if(home==Page.FORECAST)forecast(g);else quotes(g);
            if(page==Page.SELL)sell(g);
        }
        if(!social && page!=Page.SELL){
            pill(g,"   好友菜价",17,h-70,91,22,0xffb5781c,LIGHT,()->open(Page.FRIENDS));
            emblem(g,29,h-59,false);
            pill(g,"   留言板",17,h-37,91,22,0xff9d870f,LIGHT,()->open(Page.NOTES));
            emblem(g,29,h-26,true);
        }
        if(page==Page.VARIANTS)variants(g);
        if(page==Page.NEWS || page==Page.CONFIRM || page==Page.HELP || page==Page.WRITE)modal(g);
        if(!view.status().isBlank() && Util.getMillis()-statusAt<2500){
            int width=font.width(view.status())+22;
            box(g,(w-width)/2,10,width,21,DARK);center(g,view.status(),w/2,16,GOLD);
        }
        g.pose().popPose();
        if(page==Page.WRITE)note.render(g,mouseX,mouseY,dt);
    }
    private void emblem(GuiGraphics g,int x,int y,boolean msg){
        MealArt.disc(g,x,y,10,GOLD);
        if(msg){
            box(g,x-7,y-5,14,9,LIGHT);g.fill(x-4,y+2,x-1,y+7,LIGHT);
            for(int i=-3;i<=3;i+=3)g.fill(x+i-1,y-1,x+i+1,y+1,INK);
        }else{
            for(int i=-13;i<=13;i++)g.fill(x+i,y-i/3,x+i+1,y-i/3+2,0xffde9422);
            MealArt.disc(g,x-3,y-4,2,LIGHT);
        }
    }
    private void header(GuiGraphics g,boolean social,boolean notes){
        long day=view.board().day(),start=MarketData.week(day)*7-3;
        MealArt.disc(g,24,19,10,LIGHT);
        center(g,"↑",24,15,0xff4686b3);
        g.drawString(font,social?"好友菜价":"今日菜市",39,10,LIGHT,true);
        String range=SHORT.format(LocalDate.ofEpochDay(start))+" - "+SHORT.format(LocalDate.ofEpochDay(start+7));
        g.drawString(font,social?"本期收购  "+range:"收购作物轮换  "+timeLeft(until(start+7)),39,22,LIGHT,true);
        if(!notes){
            String balance=""+view.coins();
            int bw=Math.max(57,font.width(balance)+24);
            box(g,w-75-bw,11,bw,18,DARK);coin(g,w-71-bw,14);right(g,balance,w-82,16,LIGHT);
            pill(g,"?",w-66,11,18,18,DARK,GOLD,()->go(Page.HELP));
        }
        pill(g,page==Page.QUOTES||page==Page.FORECAST?"×":"←",w-44,9,28,22,DARK,LIGHT,this::onClose);
    }
    private void tabs(GuiGraphics g,int x,int width,String a,String b,boolean first,Page one,Page two){
        dots(g,x,59,width,0x80fffad8);
        for(int i=0;i<2;i++){
            boolean on=first==(i==0);
            int left=x+i*width/2;
            var hit=new Hit(left,36,width/2,26,i==0?()->open(one):()->open(two));
            int fg=on||hit.contains(mx,my)?LIGHT:DIM;
            title(g,i==0?a:b,left+width/4+6,48,fg,1.08f);
            g.pose().pushPose();g.pose().translate(left+15,47,0);
            BackpackIcons.draw(g,i==0?"food":"spark",15,fg);g.pose().popPose();
            if(on){box(g,left,57,width/2,5,LIGHT);MealArt.disc(g,left+15,59,4,LIGHT);}
            hits.add(hit);
        }
    }
    private void quotes(GuiGraphics g){
        int x=w-220;
        box(g,x,74,202,183,0xff443f39);
        box(g,x,69,202,164,PAPER);
        box(g,x,69,202,29,0xffbcae22);
        for(int dx=19;dx<191;dx+=24)for(int j=-12;j<=12;j++){
            int a=x+dx-Math.abs(j)/2;g.fill(a,83+j,a+9,84+j,0x15fff398);
        }
        title(g,"今日菜价",x+42,83,LIGHT,1.24f);right(g,date(view.board().day()),x+192,79,LIGHT);
        text(g,"正在收购",x+28,103,MUTED);center(g,"收购价",x+116,103,MUTED);center(g,"涨幅",x+172,103,MUTED);
        dots(g,x+11,114,180,0x44958d76);
        int row=0;
        for(int f:view.board().families()){
            int cy=134+row++*36;
            var hit=new Hit(x+7,cy-16,188,33,()->{family=f;go(Page.VARIANTS);scroll=0;});
            MealArt.disc(g,x+19,cy,8,hit.contains(mx,my)?0xffa96e20:DARK);
            for(int i=-4;i<=4;i+=4)MealArt.disc(g,x+19+i,cy,1,LIGHT);
            MealArt.disc(g,x+47,cy,17,0xff86b7bc);
            BackpackScreen.drawItem(g,PlantCatalog.variant(f,1),x+47,cy,26);
            text(g,name(f,1),x+67,cy-10,INK);
            text(g,view.sold()[f]+"/50",x+67,cy+2,MUTED);
            coin(g,x+103,cy-5);
            title(g,""+view.board().prices()[f],x+124,cy,color(f),1.48f);
            title(g,trend(f),x+172,cy,color(f),1.17f);hits.add(hit);
        }
        long seconds=until(view.board().day()+1);
        if(minecraft.level!=null && minecraft.level.getGameRules().getBoolean(net.minecraft.world.level.GameRules.RULE_DAYLIGHT))
            seconds=Math.min(seconds,(24000-Math.floorMod(minecraft.level.getDayTime(),24000))/20);
        center(g,timeLeft(seconds)+"后更新收购价格",x+101,222,MUTED);
        stock(g,x+10,237);
        if(page!=Page.SELL){
            var hit=new Hit(w-163,h-44,30,30,()->go(Page.NEWS));hits.add(hit);
            MealArt.disc(g,w-148,h-29,15,hit.contains(mx,my)?0xffb5781c:DARK);
            horn(g,w-148,h-29);
            if(!newsRead)text(g,"新",w-140,h-46,GOLD);
            pill(g,"去出售",w-123,h-41,105,25,LIGHT,INK,()->go(Page.SELL));
        }
    }
    private void horn(GuiGraphics g,int x,int y){
        for(int i=-6;i<=6;i++){
            int r=2+(i+6)/3;g.fill(x+i,y-r,x+i+1,y+r,LIGHT);
        }
        g.fill(x-4,y+2,x-1,y+8,LIGHT);
    }
    private void stock(GuiGraphics g,int x,int y){
        text(g,"库存",x,y+4,DIM);
        int i=0;
        for(int f:view.board().families()){
            int xx=x+32+i++*54;
            crop(g,f*5+1,xx,y);
            long n=view.lots().stream().filter(l->l.crop()/5==f).mapToLong(Market.Lot::count).sum();
            text(g,n>9999?(n/1000)+"k":""+n,xx+18,y+4,LIGHT);
        }
    }
    private void viewport(GuiGraphics g,int x,int y,int width,int height,int content){
        maxScroll=Math.max(0,content-height);
        scroll=Math.clamp(scroll,0,maxScroll);
        if(maxScroll>0){
            barX=x+width+2;barTop=y;barHeight=height;
            barThumb=Math.max(12,height*height/content);
            box(g,barX,y,3,height,0x36e2ddc3);
            MealArt.roundedPanel(g,barX,y+scroll*(height-barThumb)/maxScroll,3,barThumb,1,0xffbfbca9);
        }
        g.enableScissor((int)Math.floor(x*scale),(int)Math.floor(y*scale),
                (int)Math.ceil((x+width)*scale),(int)Math.ceil((y+height)*scale));
    }
    private void variants(GuiGraphics g){
        hits.clear();
        int row=0;
        while(row<2 && view.board().families()[row]!=family)row++;
        int x=w-383,y=115+row*36;
        box(g,x,y,150,145,0xff423e3a);
        MealArt.disc(g,x+148,y+19,5,0xff423e3a);
        text(g,"生长期  "+MarketData.growDays(family)+"天",x+16,y+15,LIGHT);
        dots(g,x+16,y+31,117,0x84f2e9cc);
        viewport(g,x+10,y+36,131,105,189);
        for(int i=0;i<9;i++){
            int yy=y+36+21*i-scroll;
            if(yy<y+16 || yy>=y+141)continue;
            text(g,name(family,i),x+16,yy+6,LIGHT);
            int price=MarketData.variantPrice(view.quarters()[family],i);
            coin(g,x+114-font.width(""+price),yy+5);
            right(g,""+price,x+133,yy+6,GOLD);
            dots(g,x+16,yy+20,115,0x24f8eec9);
        }
        g.disableScissor();
        hits.add(new Hit(x,y,150,145,()->{}));
    }
    private void forecast(GuiGraphics g){
        int x=w-220,c=x+101;
        box(g,x,73,202,227,0xff443f39);
        box(g,x,69,202,158,PAPER);
        box(g,x,69,202,35,0xffe3dec2);
        title(g,"当前作物总种植量",c,85,INK,1.24f);
        int total=0;
        for(int f:view.board().families())total+=view.totals()[f];
        if(waiting || total==0 || Util.getMillis()-forecastAt<800){
            int y=152+(int)Math.round(1.5*Math.sin(Util.getMillis()/420.));
            int rim=0xffc8bda1,body=0xffe2d7bb;
            box(g,c-29,163,58,11,rim);box(g,c-27,163,54,8,body);
            MealArt.disc(g,c+11,y,17,rim);MealArt.disc(g,c+11,y,16,body);
            MealArt.disc(g,c-9,y-10,6,rim);MealArt.disc(g,c-22,y-6,5,rim);
            MealArt.disc(g,c-13,y,14,rim);MealArt.disc(g,c-13,y,13,0xfff3e9cf);
            for(int i:new int[]{-19,-10})g.fill(c+i,y,c+i+4,y+2,0xffac9d7c);
            for(int i:new int[]{-22,-5,18})MealArt.disc(g,c+i,y+11,5,rim);
            text(g,"z",c-31,y-19,rim);text(g,"Z",c-24,y-26,rim);
            center(g,"正在统计作物总种植量……",c,188,0xff9e895c);
        }else{
            int i=0;
            for(int f:view.board().families()){
                int y=116+i++*32;
                crop(g,f*5+1,x+12,y);
                text(g,name(f,1),x+33,y,INK);
                int count=view.totals()[f];
                float share=100f*count/total;
                right(g,count+" 株  "+String.format(Locale.ROOT,"%.1f%%",share),x+186,y,INK);
                box(g,x+33,y+13,153,5,0xffd8d2b7);
                if(share>0)g.fill(x+33,y+13,x+33+Math.round(153*share/100f),y+18,0xffa3a24b);
            }
            center(g,"播种占比越高，价格越可能回落",c,211,MUTED);
            center(g,"本期共种植 "+total+" 株",c,247,LIGHT);
            center(g,"实际收购价还受收成影响",c,268,DIM);
        }
    }
    private void face(GuiGraphics g,UUID id,String name,int x,int y,int r){
        MealArt.disc(g,x,y,r,LIGHT);
        var info=id==null||minecraft.getConnection()==null?null:minecraft.getConnection().getPlayerInfo(id);
        if(info!=null){
            int a=(int)(r*.7);
            PlayerFaceRenderer.draw(g,info.getSkin().texture(),x-a,y-a,a*2);
        }else{
            MealArt.disc(g,x,y,r-2,0xff84afb6);
            center(g,font.plainSubstrByWidth(name,12),x,y-4,LIGHT);
        }
        MealArt.disc(g,x+r-3,y+r-3,3,PAPER);
        MealArt.disc(g,x+r-3,y+r-3,2,info==null?0xff998e78:DOWN);
    }
    private void friends(GuiGraphics g){
        boolean rank=page==Page.RANK;
        int x=w-294;
        tabs(g,x,276,"好友菜价","收益率排名",!rank,Page.FRIENDS,Page.RANK);
        var rows=rank?ranking:friends;
        viewport(g,x,67,267,h-165,rows.size()*41);
        if(rows.isEmpty())center(g,rank?"暂无公开成交记录":"暂无其他在线玩家",x+133,122,LIGHT);
        for(int i=0;i<rows.size();i++){
            int y=67+i*41-scroll;
            if(y+41<67 || y>h-98)continue;
            neighbor(g,rows.get(i),x,y,rank?i+1:0,false);
            dots(g,x+12,y+40,244,0x66ffface);
        }
        g.disableScissor();
        var self=view.visitors().getFirst();
        box(g,x,h-87,276,38,PAPER);
        neighbor(g,self,x,h-87,rank?ranking.indexOf(self)+1:0,true);
        if(rank){
            right(g,"公开显示收益率",w-65,h-33,LIGHT);
            boolean show=view.publicReturn();
            box(g,w-58,h-40,40,21,show?0xffd8a731:DARK);
            MealArt.disc(g,w-(show?29:47),h-30,9,show?GOLD:DIM);
            hits.add(new Hit(w-141,h-43,125,29,()->send("privacy",show?"hide":"show",Map.of())));
        }else{
            pill(g,sortBy<0?"筛选":name(sortBy,1)+"↓",x,h-40,58,22,DARK,LIGHT,()->{
                int[] fs=view.board().families();
                sortBy=sortBy<0?fs[0]:sortBy==fs[0]?fs[1]:sortBy==fs[1]?fs[2]:-1;
                lists();scroll=0;
            });
            stock(g,x+83,h-37);
        }
    }
    private void neighbor(GuiGraphics g,MarketCommunity.Neighbor v,int x,int y,int pos,boolean pinned){
        boolean rank=page==Page.RANK;
        int fg=pinned?INK:LIGHT;
        if(rank){
            MealArt.disc(g,x+21,y+19,11,pinned?0xffe2d59f:0x99433e37);
            center(g,pos==0?"–":""+pos,x+21,y+15,fg);
        }
        int cx=x+(rank?56:26);
        face(g,v.id(),v.name(),cx,y+19,15);
        text(g,font.plainSubstrByWidth(v.name(),rank?110:94),cx+20,y+15,fg);
        if(rank){
            Integer rate=v.returnBps();
            right(g,rate==null?"暂无成交":String.format(Locale.ROOT,"%.2f%%",rate/100.0),x+255,y+15,
                    rate==null?MUTED:rate>=0?UP:0xffa3bd48);
        }else for(int i=0;i<3;i++){
            int left=x+156+i*41;
            crop(g,v.families()[i]*5+1,left+6,y+2);
            coin(g,left,y+21);
            text(g,""+v.prices()[i],left+13,y+23,v.prices()[i]>v.previous()[i]?UP:pinned?DOWN:0xffbdd864);
        }
    }
    private int postHeight(MarketCommunity.Note post){
        var lines=wrapped.computeIfAbsent(post,p->{
            var body=Component.empty();
            if(p.family()>=0)body.append(Component.literal(name(p.family(),1)+" ").withColor(GOLD));
            return font.split(body.append(p.text()),148);
        });
        return (post.id().isEmpty()?38:57)+10*lines.size();
    }
    private void messages(GuiGraphics g){
        int x=w-294;
        boolean personal=notesPage==Page.MINE;
        box(g,w-184,10,120,24,DARK);
        pill(g,"市场留言",w-181,13,56,18,personal?DARK:GOLD,personal?LIGHT:INK,()->open(Page.NOTES));
        pill(g,"我的留言",w-123,13,56,18,personal?GOLD:DARK,personal?INK:LIGHT,()->open(Page.MINE));
        var posts=personal?mine:view.notes();
        int bottom=h-52;
        int content=0;
        for(var post:posts)content+=postHeight(post);
        viewport(g,x,40,179,bottom-40,content);
        if(posts.isEmpty())center(g,personal?"你还没有发布留言":"还没有市场留言",x+90,100,LIGHT);
        int nextY=40-scroll;
        for(var post:posts){
            int y=nextY;
            if(y>=bottom)break;
            nextY+=postHeight(post);
            if(nextY<=40)continue;
            face(g,post.author(),post.name(),x+12,y+11,10);
            text(g,post.name(),x+27,y+1,GOLD);
            if(post.day()!=0)text(g,date(post.day()),x+27,y+12,DIM);
            dots(g,x+27,y+24,133,0x70fff9db);
            if(post.family()>=0)crop(g,post.family()*5+1,x+4,y+31);
            var lines=wrapped.get(post);
            for(int j=0;j<lines.size();j++)g.drawString(font,lines.get(j),x+27,y+28+10*j,LIGHT,false);
            if(!post.id().isEmpty()){
                int top=nextY-24;
                text(g,"# 互助",x+27,top+4,GOLD);
                int fill=post.liked()?0xffac771c:0xff514431;
                box(g,x+114,top,45,16,fill);
                center(g,"♥  "+post.likes(),x+136,top+4,GOLD);
                if(top>=40 && top+16<=bottom)hits.add(new Hit(x+114,top,45,16,()->send("like",post.id(),Map.of())));
            }
        }
        g.disableScissor();
        pill(g,"发送留言",w-125,h-42,106,25,DARK,LIGHT,()->go(Page.WRITE));
    }
    private long total(){
        return view.lots().stream().mapToLong(l->(long)l.price()*quantities.getOrDefault(l.slot(),0)).sum();
    }
    private int limit(Market.Lot lot){
        int others=view.lots().stream().filter(l->l.slot()!=lot.slot()&&l.crop()/5==lot.crop()/5)
                .mapToInt(l->quantities.getOrDefault(l.slot(),0)).sum();
        return Math.max(0,Math.min(lot.count(),50-view.sold()[lot.crop()/5]-others));
    }
    private void amount(Market.Lot lot,int n){
        int chosen=Math.clamp(n,0,limit(lot));
        if(chosen==0)quantities.remove(lot.slot());else quantities.put(lot.slot(),chosen);
    }
    private Market.Lot active(){return view.lots().stream().filter(l->l.slot()==activeSlot).findFirst().orElse(null);}
    private void sell(GuiGraphics g){
        int x=12,y=48,bottom=h-28;
        box(g,x,y,180,bottom-y,PAPER);
        text(g,"选择要出售的作物",x+8,y+8,INK);
        if(view.lots().isEmpty())center(g,"暂无可出售的作物",x+90,y+68,MUTED);
        int line=0;
        maxScroll=Math.max(0,25+(view.lots().size()+2)*18+48-(bottom-y));
        scroll=Math.min(scroll,maxScroll);
        for(boolean current:new boolean[]{true,false}){
            int yy=y+25+line++*18-scroll;
            if(yy>=y+23&&yy<=bottom-49)text(g,current?"当期上市":"往期作物 · 半价",x+8,yy,MUTED);
            for(var lot:view.lots()){
                if(lot.current()!=current)continue;
                yy=y+25+line++*18-scroll;
                if(yy<y+23||yy>bottom-49)continue;
                if(lot.slot()==activeSlot)box(g,x+4,yy,172,17,0xffffdc84);
                crop(g,lot.crop(),x+5,yy);text(g,name(lot.crop()/5,lot.grade()),x+24,yy+4,INK);
                right(g,lot.price()+" /个",x+127,yy+4,MUTED);
                right(g,quantities.getOrDefault(lot.slot(),0)+"/"+lot.count(),x+174,yy+4,INK);
                hits.add(new Hit(x+3,yy,174,17,()->{activeSlot=lot.slot();if(!quantities.containsKey(activeSlot))amount(lot,1);}));
            }
        }
        var lot=active();
        if(lot!=null){
            int yy=bottom-36;
            button(g,"−",x+5,yy,15,()->amount(lot,quantities.getOrDefault(activeSlot,0)-1));
            button(g,"+",x+157,yy,15,()->amount(lot,quantities.getOrDefault(activeSlot,0)+1));
            sliderX=x+25;sliderY=yy+8;sliderW=126;
            int dot=sliderX+sliderW*quantities.getOrDefault(activeSlot,0)/Math.max(1,limit(lot));
            g.fill(sliderX,sliderY-1,sliderX+sliderW,sliderY+2,MUTED);g.fill(sliderX,sliderY-1,dot,sliderY+2,GOLD);
            box(g,dot-3,sliderY-4,7,9,INK);
            hits.add(new Hit(sliderX-3,yy,sliderW+6,16,()->{dragging=true;slide(mx);}));
        }
        text(g,"合计 "+total()+" 碎钱",x+8,bottom-13,INK);
        button(g,"出售",x+121,bottom-18,52,()->{if(total()>0)go(Page.CONFIRM);});
    }
    private void slide(int mouse){var lot=active();if(lot!=null)amount(lot,Math.round((mouse-sliderX)*limit(lot)/(float)sliderW));}
    private void modal(GuiGraphics g){
        hits.clear();barHeight=0;
        g.flush();
        if(page==Page.NEWS){
            minecraft.gameRenderer.processBlurEffect(1);
            minecraft.getMainRenderTarget().bindWrite(false);
        }
        g.fill(0,0,w,h,0x990e101b);
        int cx=w/2,cy=h/2,x=cx-128,y=cy-75;
        if(page==Page.NEWS){
            horn(g,cx-38,cy-64);
            title(g,"菜市播报",cx+6,cy-64,LIGHT,1.4f);
            center(g,SHORT.format(LocalDate.ofEpochDay(view.board().day())),cx,cy-49,DIM);
            dots(g,cx-143,cy-32,286,0x84fffacd);
            int[] fs=view.board().families();
            int low=fs[0],high=fs[0];
            for(int f:fs){if(pct(f)<pct(low))low=f;if(pct(f)>pct(high))high=f;}
            var report=Component.literal("今日菜市，");
            for(int f:low==high?new int[]{low}:new int[]{low,high}){
                if(f!=low)report.append("；而");
                report.append(Component.literal(name(f,1)).withColor(color(f)));
                report.append("收购价为 "+view.board().prices()[f]+" 碎钱，");
                String delta=pct(f)==0?"与上次持平":(pct(f)>0?"上涨":"下跌")+Math.abs(pct(f))+"%";
                report.append(Component.literal(delta).withColor(color(f)));
            }
            report.append("。");
            int yy=cy-18;
            for(var line:font.split(report,279)){
                g.drawString(font,line,cx-139,yy,LIGHT,false);yy+=14;
            }
            center(g,"点击空白处关闭",cx,h-42,LIGHT);
            return;
        }
        box(g,x,y,256,150,PAPER);
        button(g,"×",x+231,y+7,17,this::onClose);
        if(page==Page.CONFIRM){
            center(g,"确认出售",cx,y+14,INK);
            center(g,"出售选中的作物，获得 "+total()+" 碎钱？",cx,y+65,INK);
            button(g,"取消",x+38,y+113,76,this::onClose);
            pill(g,"确定出售",x+140,y+113,76,16,GOLD,INK,()->send("sell","",quantities));
        }else if(page==Page.WRITE){
            center(g,"发送留言",cx,y+12,INK);
            int i=0;
            for(int f:view.board().families()){
                int left=x+14+77*i++;
                pill(g,name(f,1),left,y+34,73,20,f==family?GOLD:0xffdfd8bf,INK,()->family=f);
            }
            text(g,"# 互助",x+14,y+111,MUTED);
            pill(g,"发布",x+161,y+108,76,20,GOLD,INK,this::publish);
        }else{
            center(g,"菜市帮助",cx,y+12,INK);
            int yy=y+30;
            for(String s:List.of("每天每种作物最多出售 50 个，往期收成按半价收购。",
                    "游戏或现实跨日时更新报价，播种和收成会影响价格。",
                    "菜价预测按全服本轮播种量统计，尚无播种时等待统计。",
                    "好友菜价显示同服在线玩家，可按作物价格排序。",
                    "收益率按本周实际卖出金额与同批作物按上次全价计算的金额相比，未成交不参与排名。",
                    "关闭公开显示后，其他人看不到你的收益率。")){
                for(var line:font.split(Component.literal(s),230)){
                    g.drawString(font,line,x+13,yy,INK,false);yy+=11;
                }
                yy+=3;
            }
        }
    }
    private void publish(){
        if(!note.getValue().isBlank())send("note",note.getValue(),Map.of(0,family));
    }
    @Override public boolean keyPressed(int key,int scan,int modifiers){
        if(key==GLFW.GLFW_KEY_ESCAPE){onClose();return true;}
        if(page==Page.WRITE && key==GLFW.GLFW_KEY_ENTER){publish();return true;}
        return super.keyPressed(key,scan,modifiers);
    }
    @Override public boolean mouseClicked(double x,double y,int btn){
        if(btn!=0||waiting)return true;
        mx=(int)(x/scale); my=(int)(y/scale);
        if(page==Page.WRITE && note.mouseClicked(x,y,btn)){setFocused(note);return true;}
        if(barHeight>0 && mx>=barX-4 && mx<barX+7 && my>=barTop && my<barTop+barHeight){
            int start=barTop+scroll*(barHeight-barThumb)/maxScroll;
            grab=my>=start && my<start+barThumb?my-start:barThumb/2;
            dragBar(my);return true;
        }
        for(int i=hits.size()-1;i>=0;i--){
            var hit=hits.get(i);
            if(hit.contains(x/scale,y/scale)){hit.run.run();return true;}
        }
        if(page==Page.NEWS || page==Page.VARIANTS)onClose();
        return true;
    }
    private void dragBar(int y){
        scroll=Math.clamp((y-barTop-grab)*maxScroll/Math.max(1,barHeight-barThumb),0,maxScroll);
    }
    @Override public boolean mouseDragged(double x,double y,int btn,double dx,double dy){
        if(grab>=0){dragBar((int)(y/scale));return true;}
        if(dragging){slide((int)(x/scale));return true;}return super.mouseDragged(x,y,btn,dx,dy);
    }
    @Override public boolean mouseReleased(double x,double y,int btn){
        dragging=false;grab=-1;
        return super.mouseReleased(x,y,btn);
    }
    @Override public boolean mouseScrolled(double x,double y,double dx,double dy){
        int step=page==Page.VARIANTS?21:page==Page.SELL?18:27;
        scroll=Math.clamp(scroll-(int)Math.signum(dy)*step,0,maxScroll);return true;
    }
}
