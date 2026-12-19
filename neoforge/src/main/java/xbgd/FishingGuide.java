package xbgd;

import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.Util;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;

final class FishingGuide extends Screen {
    private static final KeyMapping KEY=new KeyMapping("key.xbgd.guide",GLFW.GLFW_KEY_BACKSLASH,"key.categories.xbgd");
    private static final String TITLE="如何钓鱼？";
    private static final String[] GROUPS={"全部","基础功能","生态玩法","生活玩法","友邻交往","社交功能","种植玩法","装修建设"};
    private static final int PAPER=0xffe7e2cc, INK=0xff584832, GOLD=0xffdfbf6c;
    private final boolean popup,first;
    private int group=2;
    private boolean pressed;
    private float hover;
    private EditBox search;
    private static long toastAt;
    private FishingGuide(boolean popup,boolean first){super(Component.literal("生活指南"));this.popup=popup;this.first=first;}
    static void register(IEventBus bus){
        ClientFishing.register();
        FishingRodRender.register(bus);
        FishShadowRender.register(bus);
        bus.addListener((RegisterKeyMappingsEvent e)->e.register(KEY));
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post e)->{
            var mc=Minecraft.getInstance();
            while(KEY.consumeClick())if(mc.player!=null&&mc.screen==null&&!ClientFishing.active())
                mc.setScreen(new FishingGuide(false,false));
        });
        NeoForge.EVENT_BUS.addListener((RenderGuiEvent.Post e)->{
            if(!ClientFishing.active()&&!ClientCatchInspection.active()&&toastAt!=0&&Util.getMillis()-toastAt<3800
                    &&Minecraft.getInstance().screen==null)toast(e.getGuiGraphics());
        });
    }
    static void show(boolean first){
        if(first)toastAt=Util.getMillis();
        Minecraft.getInstance().setScreen(new FishingGuide(true,first));
    }
    private static void toast(GuiGraphics g){
        var font=Minecraft.getInstance().font;
        var key=ToolWheel.KEY.getKey();
        var icon=key.getType()==InputConstants.Type.KEYSYM?KeyboardIcons.get(key.getValue()):null;
        var label=ToolWheel.KEY.getTranslatedKeyMessage();
        int kw=icon==null?font.width(label):icon.width();
        String before="按", after="在工具环中手持钓竿。";
        int w=font.width(before)+kw+font.width(after)+18;
        int x=(g.guiWidth()-w)/2,y=11;
        MealArt.roundedPanel(g,x,y,w,20,9,0xf2dcecaa);
        g.drawString(font,before,x+7,y+6,INK,false);
        int kx=x+9+font.width(before);
        if(icon!=null)icon.draw(g,kx,y+2);
        else g.drawString(font,label,kx,y+6,INK,false);
        g.drawString(font,after,kx+kw+2,y+6,INK,false);
    }
    @Override protected void init(){
        if(!popup){
            int x=width/7+9,w=width/3-12;
            search=new EditBox(font,x+5,37,w-10,14,Component.literal("搜索指南"));
            search.setBordered(false);search.setTextColor(INK);search.setHint(Component.literal("点击输入"));
            addRenderableWidget(search);
        }
    }
    private static void demo(GuiGraphics g,int x,int y,int w,int h){
        int f=(int)(Util.getMillis()/100%48);
        MealArt.roundedPanel(g,x-2,y-2,w+4,h+4,3,0xff726e53);
        g.blit(Xbgd.id("textures/gui/guide/fishing_demo.png"),x,y,w,h,(f%6)*256,(f/6)*144,256,144,1536,1152);
    }
    private int buttonY(){return height-30;}
    private boolean over(double x,double y){return Math.abs(x-width/2.)<=43&&y>=buttonY()&&y<buttonY()+20;}
    private int lines(GuiGraphics g,int x,int y,int room,String[] lines,int color){
        for(String line:lines){
            for(var part:font.split(Component.literal(line),room)){
                g.drawString(font,part,x,y,color,false);y+=font.lineHeight+2;
            }
        }
        return y;
    }
    @Override public void render(GuiGraphics g,int mx,int my,float dt){
        if(popup){
            renderBlurredBackground(dt);
            g.fill(0,0,width,height,0x88434027);
            int w=Math.min(width-32,(int)((height-110)*1.77)),h=w*9/16,x=(width-w)/2;
            demo(g,x,7,w,h);int y=h+13;
            g.drawCenteredString(font,TITLE,width/2,y,0xfffff4d2);
            for(int i=x;i<x+w;i+=4)g.fill(i,y+12,i+1,y+13,0xaaa9a088);
            lines(g,x,y+16,w,new String[]{"1. 至少需要 1 点力气，在水边寻找鱼影。","2. 长按左键移动鱼漂，松开抛竿。","3. 咬钩后按左键，再按住收线；线变黄时可松手卸力。"},0xfffff3d6);
            hover+=( (over(mx,my)&&!pressed?1:0)-hover)*.25f;
            g.pose().pushPose();g.pose().translate(width/2f,buttonY()+10,0);g.pose().scale(1+.045f*hover,1+.045f*hover,1);
            MealArt.roundedPanel(g,-43,-10,86,20,9,GOLD);MealArt.roundedPanel(g,-41,-8,82,16,7,0xfffff7d3);
            g.drawString(font,"学会了",-font.width("学会了")/2,-4,INK,false);g.pose().popPose();
            if(first&&Util.getMillis()-toastAt<3200)toast(g);
        }else{
            g.fill(0,0,width,height,PAPER);int side=width/7,row=height/8;
            g.fill(0,0,side,height,0xff554e43);
            for(int i=0;i<8;i++){
                int y=i*row;
                if(i==group)MealArt.roundedPanel(g,3,y+1,side,row-2,Math.min(10,row/3),PAPER);
                g.drawString(font,GROUPS[i],(side-font.width(GROUPS[i]))/2,y+row/2-4,i==group?INK:0xfffff4d1,false);
            }
            int x=side+9,w=width/3-12;
            g.drawString(font,"✦ 生活指南",x,14,INK,false);MealArt.roundedPanel(g,x,32,w,18,8,0xfff5f1dc);
            boolean visible=(group==0||group==2)&&TITLE.contains(search.getValue().strip());
            if(visible){
                MealArt.roundedPanel(g,x,57,w,25,6,GOLD);g.drawString(font,TITLE,x+8,65,INK,false);
                int rx=width/2+10,rw=width-rx-16;
                int h=Math.min(rw*9/16,height/2-10);demo(g,rx,31,rw,h);
                g.drawString(font,TITLE,rx,h+40,INK,false);
                lines(g,rx,h+55,rw,new String[]{"在工具环中选择钓竿，至少需要 1 点力气。","长按左键调整落点，松开抛竿。","鱼试探三次后，一秒内按左键扬竿。","按住左键收线，线变黄时可短暂松手卸力。","松手过久，鱼也会逃走。"},INK);
            }
            MealArt.disc(g,width-15,14,10,0xff423a31);g.drawCenteredString(font,"×",width-15,10,0xfffff3d0);
            super.render(g,mx,my,dt);
        }
    }
    @Override public void renderBackground(GuiGraphics g,int x,int y,float dt){}
    @Override public boolean mouseClicked(double x,double y,int b){
        if(b==0&&popup){pressed=over(x,y);return true;}
        if(b==0&&!popup){
            if(x>=width-27&&y<27){onClose();return true;}
            if(x<width/7){group=Math.min(7,(int)y/(height/8));return true;}
        }
        return super.mouseClicked(x,y,b);
    }
    @Override public boolean mouseReleased(double x,double y,int b){
        if(popup&&b==0){boolean accept=pressed&&over(x,y);pressed=false;if(accept){if(first)toastAt=Util.getMillis();onClose();}return true;}
        return super.mouseReleased(x,y,b);
    }
    @Override public boolean shouldCloseOnEsc(){return !popup;}
    @Override public boolean isPauseScreen(){return false;}
}
