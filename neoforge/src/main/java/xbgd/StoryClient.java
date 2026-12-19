package xbgd;

import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.common.NeoForge;
import java.util.*;

final class StoryClient {
    private record Bottle(int percent,long since,boolean hiding,float from){
        float opacity(long now){
            float t=MealArt.smooth((now-since)/240f);
            return from+((hiding?0:1)-from)*t;
        }
    }
    private static final Map<UUID,Bottle> bottles=new HashMap<>();
    private static ItemStack prize=ItemStack.EMPTY;
    private static long awarded;
    private static String notice = "";
    private static String vertical, horizontal;
    private static int offsetX,offsetY;
    private static long noticeAt;
    static void toast(String position,String text) {
        String[] parts = position.split("[| ]");
        vertical = parts[0];
        horizontal = parts[1];
        offsetX = Integer.parseInt(parts[2]);
        offsetY = Integer.parseInt(parts[3]);
        notice = text;
        noticeAt = Util.getMillis();
    }
    static void register(){
        NeoForge.EVENT_BUS.addListener(StoryClient::nameTag);
        NeoForge.EVENT_BUS.addListener((RenderGuiEvent.Post e)->{
            if(Minecraft.getInstance().screen==null&&!ClientCatchInspection.active())overlay(e.getGuiGraphics());
        });
        NeoForge.EVENT_BUS.addListener((ScreenEvent.Render.Post e)->overlay(e.getGuiGraphics()));
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post e)->bottles.values().removeIf(b->b.hiding && b.opacity(Util.getMillis())<=0));
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut e)->{bottles.clear();prize=ItemStack.EMPTY;notice="";});
    }
    static void receive(DialogChannel.View msg){
        var mc=Minecraft.getInstance();
        switch(msg.mode()){
            case "guide" -> FishingGuide.show(msg.key().equals("first"));
            case "cast" -> ClientFishing.state(msg.key(), msg.data());
            case "market_board" -> MarketRenderer.board=Market.JSON.fromJson(msg.data(),Market.Board.class);
            case "market_totals" -> {
                if(mc.screen instanceof MarketScreen screen && screen.snapshot().token().equals(msg.key())){
                    int[] totals=Market.JSON.fromJson(msg.data(),int[].class);
                    if(totals.length==MarketData.SIZE)System.arraycopy(totals,0,screen.snapshot().totals(),0,totals.length);
                }
            }
            case "market_closed" -> {
                if(mc.screen instanceof MarketScreen screen && screen.snapshot().token().equals(msg.key()))mc.setScreen(null);
            }
            case "farm" -> mc.setScreen(new FarmScreen(Market.JSON.fromJson(msg.data(),FarmStation.View.class)));
            case "market" -> {
                var view=Market.JSON.fromJson(msg.data(),Market.View.class);
                if(mc.screen instanceof MarketScreen screen)screen.update(view);
                else mc.setScreen(new MarketScreen(view));
            }
            case "toast" -> toast(msg.key(),msg.data());
            case "translated_toast" -> toast(msg.key(),net.minecraft.network.chat.Component.translatable(msg.data()).getString());
            case "placed" -> ClientPlacement.placed(Integer.parseInt(msg.key()),Boolean.parseBoolean(msg.data()));
            case "reposition" -> ClientPlacement.reposition(new DecorationPickup.Target(
                    net.minecraft.core.BlockPos.of(Long.parseLong(msg.key())), Integer.parseInt(msg.data())));
            case "place_failed" -> { ClientPlacement.rejected(); toast("top|center 0 40",msg.data()); }
            case "play" -> mc.setScreen(new StoryScreen(DialogBook.parse(msg.data()),null));
            case "editor" -> mc.setScreen(new StoryEditor(msg.key(),DialogBook.parse(msg.data())));
            case "status" -> {if(mc.screen instanceof StoryEditor editor)editor.status=msg.data();}
            case "reward" -> reward(msg.data());
            case "affinity" -> {
                var id=UUID.fromString(msg.key());
                var old=bottles.get(id);
                int value=Integer.parseInt(msg.data());long now=Util.getMillis();
                if(value>=0 || old!=null)bottles.put(id,new Bottle(value<0?old.percent:value,now,value<0,old==null?0:old.opacity(now)));
            }
        }
    }
    static void reward(String id){
        prize=new ItemStack(BuiltInRegistries.ITEM.get(ResourceLocation.parse(id)));awarded=Util.getMillis();
    }
    private static void overlay(GuiGraphics g){
        if(ClientFishing.active())return;
        long elapsed = Util.getMillis()-noticeAt;
        if (!notice.isEmpty() && elapsed < 2400) {
            var font = Minecraft.getInstance().font;
            var lines = font.split(net.minecraft.network.chat.Component.literal(notice),Math.max(32,g.guiWidth()-24));
            int w = lines.stream().mapToInt(font::width).max().orElse(0)+18;
            int h = lines.size()*font.lineHeight+8;
            int x = offsetX + switch(horizontal){case "left" -> 0; case "right" -> g.guiWidth()-w; default -> (g.guiWidth()-w)/2;};
            int y = offsetY + switch(vertical){case "top" -> 0; case "bottom" -> g.guiHeight()-h; default -> (g.guiHeight()-h)/2;};
            float opacity = MealArt.smooth(elapsed/150f)*MealArt.smooth((2400-elapsed)/220f);
            y -= Math.round(6*(1-opacity));
            MealArt.roundedPanel(g,x,y,w,h,h/2,ToolWheel.color(0xcc352d24,opacity));
            for (var line : lines) { g.drawString(font,line,x+(w-font.width(line))/2,y+4,ToolWheel.color(MealArt.LIGHT,opacity),false); y+=font.lineHeight; }
        }
        if(prize.isEmpty())return;
        long age=Util.getMillis()-awarded;
        if(age>=3200){prize=ItemStack.EMPTY;return;}
        var font=Minecraft.getInstance().font;
        float fade=Math.min(MealArt.smooth(age/220f),MealArt.smooth((3200-age)/260f));
        float scale=.86f+.14f*MealArt.springIn(age/260f);
        g.pose().pushPose();g.pose().translate(g.guiWidth()/2f,Math.max(5,g.guiHeight()*.06f),600);
        g.pose().scale(scale,scale,1);
        g.drawCenteredString(font,Component.translatable("hud.xbgd.story.reward"),0,0,ToolWheel.color(0xffffcf4c,fade));
        g.drawCenteredString(font,prize.getHoverName(),0,13,ToolWheel.color(MealArt.LIGHT,fade));
        int cream=ToolWheel.color(0xffedeada,fade);
        MealArt.roundedPanel(g,-35,27,70,40,19,cream);
        MealArt.disc(g,9,66,5,cream);MealArt.disc(g,15,73,2,cream);
        MealArt.roundedPanel(g,-13,34,26,26,6,ToolWheel.color(BackpackScreen.qualityColor(prize),fade));
        g.setColor(1,1,1,fade);g.renderItem(prize,-8,39);g.setColor(1,1,1,1);g.pose().popPose();
    }
    // Horizontal spans of the star-shaped glass, measured from its vertical centreline.
    private static final int[] OUTER={3,4,5,5,4,4,5,8,11,13,13,12,11,10,9,9,10,10,10,9,8,6};
    private static void nameTag(RenderNameTagEvent event){
        if(ClientFishing.active())return;
        var entity=event.getEntity();
        var b=bottles.get(entity.getUUID());if(b==null)return;
        float alpha=b.opacity(Util.getMillis());if(alpha<.02f)return;
        var mc=Minecraft.getInstance();
        var pose=event.getPoseStack();pose.pushPose();
        pose.translate(0,entity.getBbHeight()+.65,0);
        pose.mulPose(mc.getEntityRenderDispatcher().cameraOrientation());
        float scale=.023f*(.6f+.4f*alpha);pose.scale(scale,-scale,scale);
        var matrix=pose.last().pose();
        var vertices=event.getMultiBufferSource().getBuffer(RenderType.textBackground());
        for(int y=0;y<OUTER.length;y++){
            for(int x=-OUTER[y];x<=OUTER[y];x++){
                int shade=pixel(x,y,b.percent);if(shade==0)continue;
                int tint=ToolWheel.color(shade,alpha);
                vertices.addVertex(matrix,x,y-21,0).setColor(tint).setLight(LightTexture.FULL_BRIGHT);
                vertices.addVertex(matrix,x,y-20,0).setColor(tint).setLight(LightTexture.FULL_BRIGHT);
                vertices.addVertex(matrix,x+1,y-20,0).setColor(tint).setLight(LightTexture.FULL_BRIGHT);
                vertices.addVertex(matrix,x+1,y-21,0).setColor(tint).setLight(LightTexture.FULL_BRIGHT);
            }
        }
        String text=Integer.toString(b.percent);
        var number=net.minecraft.network.chat.Component.literal(text).withStyle(net.minecraft.ChatFormatting.BOLD);
        int x=-mc.font.width(number)/2;
        for(int dx=-1;dx<=1;dx++)for(int dy=-1;dy<=1;dy++)if(dx!=0||dy!=0)
            mc.font.drawInBatch(number,x+dx,-31+dy,ToolWheel.color(0xff745534,alpha),false,matrix,event.getMultiBufferSource(),Font.DisplayMode.NORMAL,0,LightTexture.FULL_BRIGHT);
        pose.translate(0,0,.05);
        mc.font.drawInBatch(number,x,-31,ToolWheel.color(MealArt.LIGHT,alpha),false,matrix,event.getMultiBufferSource(),Font.DisplayMode.NORMAL,0,LightTexture.FULL_BRIGHT);
        pose.popPose();
    }
    private static int pixel(int x,int y,int percent){
        int ax=Math.abs(x), notch=y>=20?(y-19)*2-1:-1;
        if(ax<notch)return 0;
        if(ax==OUTER[y] || y==0 || y==21 || ax==notch)return 0xff90744f;
        if(y<=1)return 0xffd8ad74;
        if(y<=4 || ax>=OUTER[y]-2 || y>=19 && ax<=(y-18)*2)return 0xffffedc2;
        if((y==10 && ax>=1 && ax<=3)||(y==11 && ax<=4)||(y>=12 && y<=15 && ax<=15-y))return 0xffe26651;
        return percent>0 && y>=21-16*percent/100f?0xffef9b99:0x33fff6da;
    }
}
