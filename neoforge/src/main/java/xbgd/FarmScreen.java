package xbgd;

import java.util.*;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.network.PacketDistributor;
import static xbgd.MealArt.*;

final class FarmScreen extends Screen {
    private static final int INK=0xff513d2b, PAPER=0xfff1eed9, GOLD=0xffffcd56, LIGHT=0xfffff9dc, DARK=0xee362e27;
    private static final String[] GROUPS={"全部","生长","健壮","发育"};
    private final FarmStation.View view;
    private final Map<Integer,Integer> selected=new LinkedHashMap<>();
    private final List<Hit> hits=new ArrayList<>();
    private FarmStation.Input active;
    private int group,scroll,trayScroll,maxRow,maxTray,mx,my;
    private float scale,ox,oy;
    private boolean help,drag;
    private record Hit(int x,int y,int w,int h,Runnable action) {
        boolean contains(int px,int py) { return px>=x && px<x+w && py>=y && py<y+h; }
    }

    FarmScreen(FarmStation.View view) {
        super(Component.literal(view.shop()?"种子商店":"配肥"));
        this.view=view;
    }

    static boolean interact(Minecraft mc) {
        if (!(mc.hitResult instanceof BlockHitResult hit) || hit.getType()!=HitResult.Type.BLOCK
                || !(mc.level.getBlockState(hit.getBlockPos()).getBlock() instanceof FarmStation)) return false;
        PacketDistributor.sendToServer(new MarketRequest(Long.toString(hit.getBlockPos().asLong()),"farmOpen","",Map.of()));
        return true;
    }

    static void hint(GuiGraphics g) {
        var mc=Minecraft.getInstance();
        if (mc.screen!=null || mc.level==null || mc.options.hideGui || ClientPrecisionPlanting.active()
                || !(mc.hitResult instanceof BlockHitResult hit) || hit.getType()!=HitResult.Type.BLOCK) return;
        var p=hit.getBlockPos();
        var state=mc.level.getBlockState(p);
        String label,sub="",above="";
        if (state.getBlock() instanceof FarmStation) {
            boolean shop=state.is(FarmStation.SHOP.get());
            int phase=state.getValue(FarmStation.PHASE);
            label=shop?"种子商店":phase==0?"空闲中":phase==1?"配肥中":"收获肥料";
            sub="[ F ]  "+(shop?"购买":phase==0?"配肥":phase==1?"查看剩余时间":"收获");
            if (!shop && phase!=1) {
                int x=g.guiWidth()/2, y=g.guiHeight()/2-54;
                disc(g,x,y,9,phase==0?PAPER:GOLD);
                g.drawCenteredString(mc.font,phase==0?"+":"✔",x,y-4,INK);
            }
        } else if (state.getBlock() instanceof SeasonCrop crop) {
            int stage=state.getValue(SeasonCrop.STAGE);
            label=PrecisionHud.cropName(crop,stage).getString();
            if (state.getValue(SeasonCrop.WILD)) sub="野生 · 已成熟";
            else if (stage!=SeasonCrop.WITHERED && mc.level.getBlockEntity(p) instanceof SeasonCrop.Plot plot) {
                sub=Component.translatable("hud.xbgd.precision.crop_harvest",plot.currentHarvest(),crop.harvests()).getString();
                if (!SeasonCrop.ripe(state) && plot.daysRemaining()>=0)
                    above=Component.translatable("hud.xbgd.precision.crop_days",plot.daysRemaining()).getString();
                else if (SeasonCrop.ripe(state)) above="已成熟";
            }
        } else return;
        int x=g.guiWidth()/2+22,y=g.guiHeight()/2-23;
        int w=Math.max(mc.font.width(label),mc.font.width(sub))+12;
        for (int i=0;i<=16;i+=4) disc(g,x-16+i,y+16-i,1,LIGHT);
        for (int i=0;i<w;i+=4) disc(g,x+i,y,1,LIGHT);
        g.drawString(mc.font,above,x+5,y-25,GOLD);
        g.drawString(mc.font,label,x+5,y-12,LIGHT);
        g.drawString(mc.font,sub,x+5,y+5,LIGHT);
    }

    @Override public boolean isPauseScreen(){return false;}
    @Override protected void init() {
        scale=Math.min(width/560f,height/320f);
        ox=(width-560*scale)/2;
        oy=(height-320*scale)/2;
    }
    private void label(GuiGraphics g,String s,int x,int y,int color) {
        g.drawString(font,s,x-font.width(s)/2,y-4,color,false);
    }
    private void button(GuiGraphics g,String s,int x,int y,int w,int h,Runnable fn) {
        var hit=new Hit(x-w/2,y-h/2,w,h,fn);
        boolean hover=fn!=null && hit.contains(mx,my);
        roundedPanel(g,hit.x,hit.y,w,h,h/2,fn==null?0xaa60584c:hover?GOLD:DARK);
        label(g,s,x,y,fn==null?0xffb9b29e:hover?INK:LIGHT);
        if(fn!=null) hits.add(hit);
    }
    private void request(String action,String text) {
        PacketDistributor.sendToServer(new MarketRequest(view.token(),action,text,Map.copyOf(selected)));
        onClose();
    }
    @Override public void render(GuiGraphics g,int x,int y,float dt) {
        mx=(int)((x-ox)/scale); my=(int)((y-oy)/scale);
        hits.clear();
        g.fill(0,0,width,height,view.rewards()!=null?0xcc332a16:0x510c0a06);
        g.pose().pushPose();
        g.pose().translate(ox,oy,0);
        g.pose().scale(scale,scale,1);
        if(view.rewards()!=null) {
            label(g,"★   获得物品   ★",280,86,GOLD);
            int count=(int)Arrays.stream(view.rewards()).filter(n->n>0).count();
            int cx=280-(count-1)*40;
            for(int i=0;i<3;i++) if(view.rewards()[i]>0) {
                var stack=FarmStation.OUTPUTS.get(i).stack(1);
                disc(g,cx,154,25,0xff82acb0);
                BackpackScreen.drawItem(g,stack,cx,154,36);
                g.drawString(font,"×"+view.rewards()[i],cx+10,166,LIGHT);
                label(g,stack.getHoverName().getString(),cx,194,LIGHT);
                cx+=80;
            }
            label(g,"点击屏幕继续",280,286,LIGHT);
        } else {
            g.drawString(font,title,18,14,LIGHT);
            if(view.shop()) shop(g); else mixer(g);
            if(help) {
                hits.clear();
                roundedPanel(g,135,78,290,162,20,PAPER);
                label(g,"配肥说明",280,102,INK);
                label(g,"植物促进生长，料理提升健壮，鱼虫促进发育。",280,130,INK);
                label(g,"每桶最多投入 50 份，每 10 份可得 7 袋肥料。",280,150,INK);
                label(g,"每袋耗时 16 分钟，离线期间也会继续。",280,170,INK);
                label(g,"完成后，由配肥者按 F 领取。",280,190,INK);
                button(g,"知道了",280,218,72,20,()->help=false);
            }
            button(g,"×",537,17,26,22,this::onClose);
        }
        g.pose().popPose();
    }
    private void shop(GuiGraphics g) {
        roundedPanel(g,60,38,440,246,20,PAPER);
        label(g,"选择种子或配肥桶购买",280,56,INK);
        label(g,"星币  "+view.coins(),452,56,INK);
        for(int i=0;i<=SeasonCrop.cultivarIds().size();i++) {
            int x=100+i%6*72,y=84+i/6*70,price=FarmStation.price(i),family=i;
            var stack=FarmStation.goods(i);
            disc(g,x,y,15,0xffe2d9ba);
            BackpackScreen.drawItem(g,stack,x,y,24);
            label(g,stack.getHoverName().getString(),x,y+22,INK);
            button(g,price+" 币",x,y+39,46,16,view.coins()>=price?()->request("farmBuy",""+family):null);
        }
    }
    private int amount(FarmStation.Input in){return selected.getOrDefault(in.slot(),0);}
    private int total(){return selected.values().stream().mapToInt(Integer::intValue).sum();}
    private int cap(FarmStation.Input in){return Math.min(in.count(),FarmStation.LIMIT-total()+amount(in));}
    private void set(FarmStation.Input in,int n) {
        active=in;
        n=Math.clamp(n,0,cap(in));
        if(n==0)selected.remove(in.slot()); else selected.put(in.slot(),n);
    }
    private void slider(int x) {
        if(active!=null)set(active,Math.round(Math.clamp((x-213)/90f,0,1)*cap(active)));
    }
    private void mixer(GuiGraphics g) {
        button(g,"?",506,17,22,22,()->help=true);
        roundedPanel(g,8,35,183,274,26,PAPER);
        label(g,GROUPS[group],105,50,INK);
        for(int i=0;i<4;i++) {
            int cy=79+i*36,tab=i;
            if(group==i)roundedPanel(g,13,cy-12,29,24,10,INK);
            label(g,GROUPS[i],28,cy,group==i?LIGHT:INK);
            hits.add(new Hit(12,cy-14,32,28,()->{group=tab;scroll=0;active=null;}));
        }
        var list=view.inputs().stream().filter(in->group==0 || in.group()==group).toList();
        maxRow=Math.max(0,(list.size()+3)/4-7);
        scroll=Math.min(maxRow,scroll);
        if(list.isEmpty())label(g,"暂无可用原料",112,160,INK);
        for(int i=0;i<28 && i+4*scroll<list.size();i++) {
            var in=list.get(i+4*scroll);
            int x=62+i%4*34,y=77+i/4*34,n=amount(in);
            disc(g,x,y,15,active==in?GOLD:n>0?0xff9fc995:0xffd4d0c4);
            BackpackScreen.drawItem(g,in.stack(),x,y,23);
            String count=""+in.count();
            g.drawString(font,count,x+15-font.width(count),y+6,LIGHT);
            if(n>0)g.drawString(font,""+n,x-14,y-14,GOLD);
            hits.add(new Hit(x-16,y-16,32,32,()->set(in,amount(in)+1)));
        }
        if(maxRow>0)roundedPanel(g,183,62+scroll*206/maxRow,3,24,1,0xffb1a68b);
        if(active!=null) {
            roundedPanel(g,193,38,131,98,18,PAPER);
            BackpackScreen.drawItem(g,active.stack(),258,67,37);
            label(g,active.stack().getHoverName().getString(),258,100,INK);
            label(g,amount(active)+" / "+cap(active),258,119,INK);
            button(g,"−",202,148,18,18,()->set(active,amount(active)-1));
            button(g,"+",314,148,18,18,()->set(active,amount(active)+1));
            roundedPanel(g,213,145,90,6,3,DARK);
            int len=90*amount(active)/Math.max(1,cap(active));
            g.fill(213,145,213+len,151,GOLD);
            disc(g,213+len,148,6,GOLD);
            hits.add(new Hit(212,139,92,18,()->{drag=true;slider(mx);}));
        }
        BackpackScreen.drawItem(g,new ItemStack(FarmStation.MIXER_ITEM.get()),280,active==null?169:224,136);
        roundedPanel(g,363,36,189,86,16,0xb43d3324);
        var batch=FarmStation.mix(view.inputs(),selected);
        label(g,"配肥原料",398,48,LIGHT);
        label(g,batch.units()+"/50",525,48,batch.units()==50?GOLD:LIGHT);
        if(selected.isEmpty())label(g,"投入至少一种材料，用于配肥",457,84,LIGHT);
        var tray=view.inputs().stream().filter(in->amount(in)>0).toList();
        maxTray=Math.max(0,(tray.size()+5)/6-2);
        trayScroll=Math.min(maxTray,trayScroll);
        for(int i=0;i<12 && i+trayScroll*6<tray.size();i++) {
            var in=tray.get(i+trayScroll*6);
            int x=382+30*(i%6),y=71+30*(i/6);
            disc(g,x,y,13,PAPER);
            BackpackScreen.drawItem(g,in.stack(),x,y,20);
            g.drawString(font,""+amount(in),x+1,y+4,LIGHT);
            disc(g,x+10,y-9,5,0xffe67542);
            label(g,"-",x+10,y-9,LIGHT);
            hits.add(new Hit(x-14,y-14,29,29,()->set(in,amount(in)-1)));
        }
        if(maxTray>0)roundedPanel(g,546,58+trayScroll*42/maxTray,3,14,1,GOLD);
        label(g,"肥料效果预览",457,139,LIGHT);
        for(int i=0;i<3;i++) {
            int x=399+58*i;
            label(g,GROUPS[i+1],x,160,LIGHT);
            disc(g,x,187,19,0x8735281b);
            int pct=batch.effects()[i];
            for(int j=0;j<pct;j++) {
                double a=j*Math.PI/50;
                disc(g,x+(int)Math.round(17*Math.sin(a)),187-(int)Math.round(17*Math.cos(a)),2,GOLD);
            }
            BackpackScreen.drawItem(g,FarmStation.OUTPUTS.get(i).stack(1),x,187,23);
            label(g,pct+"%",x,218,LIGHT);
        }
        if(batch.units()>0)label(g,batch.minutes()/60+" 小时 "+batch.minutes()%60+" 分钟  ·  "+
                Arrays.stream(batch.amounts()).sum()+" 份",457,261,GOLD);
        button(g,"开始配肥",457,287,110,26,batch.units()==0?null:()->request("farmMix",""));
    }
    @Override public boolean mouseClicked(double x,double y,int button) {
        if(view.rewards()!=null){onClose();return true;}
        mx=(int)((x-ox)/scale); my=(int)((y-oy)/scale);
        for(var hit:hits) if(hit.contains(mx,my)) {
            if(button==0)hit.action.run();
            return true;
        }
        return true;
    }
    @Override public boolean mouseDragged(double x,double y,int button,double dx,double dy) {
        if(drag)slider((int)((x-ox)/scale));
        return drag;
    }
    @Override public boolean mouseReleased(double x,double y,int button){drag=false;return true;}
    @Override public boolean mouseScrolled(double x,double y,double dx,double dy) {
        int step=-(int)Math.signum(dy);
        if(x<ox+191*scale)scroll=Math.clamp(scroll+step,0,maxRow);
        if(x>ox+360*scale)trayScroll=Math.clamp(trayScroll+step,0,maxTray);
        return true;
    }
}
