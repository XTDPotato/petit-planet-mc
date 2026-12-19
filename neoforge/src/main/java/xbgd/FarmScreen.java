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
    private long openedAt;
    private boolean help,drag;
    private record Hit(int x,int y,int w,int h,Runnable action) {
        boolean contains(int px,int py) { return px>=x && px<x+w && py>=y && py<y+h; }
    }

    FarmScreen(FarmStation.View view) {
        super(Component.literal(view.shop()?"种子商店":"配肥"));
        this.view=view;
        if(view.remainingTicks()>0) openedAt=Minecraft.getInstance().level.getGameTime();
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
            sub="[ F ]  "+(shop?"购买":phase==0?"配肥":phase==1?"重新配肥":"收获");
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
        if(view.remainingTicks()>0) redo(g);
        else if(view.rewards()!=null) {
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
                label(g,"树苗与草促生长，作物和材料增健壮，生物促发育。",280,130,INK);
                label(g,"枯株、神秘的菜和神秘的烘焙使三项各增加 5%。",280,150,INK);
                label(g,"满 50 件需 12 游戏小时。55 份后仍可调配并获得超额。",280,170,INK);
                label(g,"按 F 可重新配肥并返还原料，完成后按 F 领取。",280,190,INK);
                button(g,"知道了",280,218,72,20,()->help=false);
            }
            button(g,"×",537,17,26,22,this::onClose);
        }
        g.pose().popPose();
    }
    private int color(FarmStation.Input in) {
        return switch(in.grade()) {
            case 2 -> 0xff83b6bd;
            case 3 -> 0xffa287aa;
            case 4 -> 0xffd7a739;
            default -> 0xffcecdc6;
        };
    }
    private String duration(int minutes) {
        return (minutes>=60 ? minutes/60+"小时" : "")+(minutes%60>0 ? minutes%60+"分钟" : "");
    }
    private void redo(GuiGraphics g) {
        roundedPanel(g,153,77,254,166,16,DARK);
        label(g,"是否重新配肥？",280,90,LIGHT);
        button(g,"×",393,90,18,18,this::onClose);
        roundedPanel(g,156,102,248,138,14,PAPER);
        label(g,"重新配肥时，将返还上次使用的材料。",280,119,INK);
        long left=view.remainingTicks()-(minecraft.level.getGameTime()-openedAt);
        label(g,left>0 ? "剩余 "+duration((int)Math.ceilDiv(left*60,1000L)) : "已完成，请关闭后领取",280,135,INK);
        int size=view.inputs().size();
        maxRow=Math.max(0,(size+6)/7-2);
        for (int i=0;i<14 && i+scroll*7<size;i++) {
            var in=view.inputs().get(i+scroll*7);
            int x=280+(2*(i%7)-Math.min(size,7)+1)*15, y=size<=7 ? 172 : 157+30*(i/7);
            disc(g,x,y,13,color(in));
            BackpackScreen.drawItem(g,in.stack(),x,y,22);
            g.drawString(font,""+in.count(),x+1,y+4,LIGHT);
        }
        if(maxRow>0)roundedPanel(g,393,146+scroll*40/maxRow,3,14,1,INK);
        button(g,"取消",228,220,96,23,this::onClose);
        button(g,"确定",332,220,96,23,left>0 ? ()->request("farmRedo","") : null);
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
        var list=view.inputs().stream().filter(in->group==0 || in.universal() || in.group()==group).toList();
        maxRow=Math.max(0,(list.size()+3)/4-7);
        scroll=Math.min(maxRow,scroll);
        if(list.isEmpty())label(g,"暂无可用原料",112,160,INK);
        else for(int i=list.size()-4*scroll;i<28;i++)
            BackpackScreen.drawEmptySlot(g,62+i%4*34,77+i/4*34,14);
        for(int i=0;i<28 && i+4*scroll<list.size();i++) {
            var in=list.get(i+4*scroll);
            int x=62+i%4*34,y=77+i/4*34,n=amount(in);
            if(n>0 || active==in) disc(g,x,y,17,active==in?GOLD:0xffffffff);
            disc(g,x,y,14,color(in));
            BackpackScreen.drawItem(g,in.stack(),x,y,23);
            String count=in.count()>999?"999+":Integer.toString(in.count());
            if(in.count()>1) g.drawString(font,count,x+15-font.width(count),y+6,LIGHT);
            if(n>0) {
                roundedPanel(g,x-14,y-17,23,10,5,DARK);
                label(g,""+n,x-6,y-12,LIGHT);
                disc(g,x+7,y-12,5,0xffeb7644);
                label(g,"-",x+7,y-12,LIGHT);
                hits.add(new Hit(x+1,y-17,13,11,()->set(in,amount(in)-1)));
            } else if(in.mystery()) {
                disc(g,x-10,y-10,5,0xffdf5845);
                label(g,"!",x-10,y-10,LIGHT);
            }
            hits.add(new Hit(x-16,y-16,32,32,()->set(in,amount(in)+1)));
        }
        if(maxRow>0)roundedPanel(g,183,62+scroll*206/maxRow,3,24,1,0xffb1a68b);
        if(active!=null) {
            roundedPanel(g,193,38,131,98,18,PAPER);
            BackpackScreen.drawItem(g,active.stack(),258,67,37);
            label(g,active.stack().getHoverName().getString(),258,100,INK);
            String category=active.universal() ? (active.mystery()?"神秘菜肴":"枯萎作物") : GROUPS[active.group()];
            label(g,category+"   "+amount(active)+" / "+cap(active),258,119,INK);
            button(g,"−",202,148,18,18,amount(active)==0?null:()->set(active,amount(active)-1));
            button(g,"+",314,148,18,18,amount(active)>=cap(active)?null:()->set(active,amount(active)+1));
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
        label(g,batch.units()==FarmStation.LIMIT?"50/50 MAX":batch.units()+"/50",518,48,batch.units()==FarmStation.LIMIT?0xffff9064:LIGHT);
        if(selected.isEmpty())label(g,"投入至少一种材料，用于配肥",457,84,LIGHT);
        var tray=view.inputs().stream().filter(in->amount(in)>0).toList();
        maxTray=Math.max(0,(tray.size()+5)/6-2);
        trayScroll=Math.min(maxTray,trayScroll);
        for(int i=0;i<12 && i+trayScroll*6<tray.size();i++) {
            var in=tray.get(i+trayScroll*6);
            int x=382+30*(i%6),y=71+30*(i/6);
            disc(g,x,y,13,color(in));
            BackpackScreen.drawItem(g,in.stack(),x,y,20);
            g.drawString(font,""+amount(in),x+1,y+4,LIGHT);
            disc(g,x+10,y-9,5,0xffe67542);
            label(g,"-",x+10,y-9,LIGHT);
            hits.add(new Hit(x-14,y-14,29,29,()->set(in,amount(in)-1)));
        }
        if(maxTray>0)roundedPanel(g,546,58+trayScroll*42/maxTray,3,14,1,GOLD);
        roundedPanel(g,363,127,189,179,16,0xaf302719);
        label(g,"肥料效果预览",409,139,LIGHT);
        int mean=batch.meanTenths();
        label(g,"平均 "+mean/10+(mean%10==0?"":"."+mean%10)+"%",506,139,GOLD);
        for(int x=379;x<=535;x+=4) disc(g,x,149,1,0x88efdfaf);
        for(int i=0;i<3;i++) {
            int x=399+58*i;
            label(g,GROUPS[i+1],x,160,LIGHT);
            disc(g,x,187,19,0x8735281b);
            int half=batch.halfPoints()[i];
            for(int j=0;j<100;j++) {
                double a=Math.PI*(.8+1.4*j/99);
                disc(g,x+(int)Math.round(17*Math.cos(a)),187+(int)Math.round(17*Math.sin(a)),2,2*j<half?GOLD:0xff44351f);
            }
            var output=FarmStation.OUTPUTS.get(i).stack(1);
            BackpackScreen.drawItem(g,output,x,187,23);
            label(g,half/2+(half%2==1?".5%":"%"),x,211,LIGHT);
            label(g,output.getHoverName().getString(),x,224,LIGHT);
            label(g,batch.amounts()[i]+"份",x,235,GOLD);
        }
        if(batch.units()>0) {
            boolean max=batch.total()>=FarmStation.MAX_BAGS;
            if(max && batch.units()<FarmStation.LIMIT) label(g,"继续放入可改变肥料配比",457,249,GOLD);
            label(g,duration(batch.minutes())+"  ·  "+batch.total()+"份",max?440:457,262,GOLD);
            if(max) {
                roundedPanel(g,499,255,31,14,7,0xffda6536);
                label(g,"MAX",514,262,LIGHT);
            }
        }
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
        if(drag && active!=null)slider((int)((x-ox)/scale));
        return drag;
    }
    @Override public boolean mouseReleased(double x,double y,int button){drag=false;return true;}
    @Override public boolean mouseScrolled(double x,double y,double dx,double dy) {
        int step=-(int)Math.signum(dy);
        if(view.remainingTicks()>0 || x<ox+191*scale)scroll=Math.clamp(scroll+step,0,maxRow);
        if(x>ox+360*scale)trayScroll=Math.clamp(trayScroll+step,0,maxTray);
        return true;
    }
}
