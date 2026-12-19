package xbgd;

import java.util.Locale;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.AbstractSliderButton;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import net.minecraft.world.item.ItemStack;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.ModConfigSpec;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.client.event.ClientTickEvent;

final class PlanetSettings extends Screen {
    private static final ModConfigSpec.Builder BUILDER = new ModConfigSpec.Builder();
    private static final ModConfigSpec.IntValue RADIUS = BUILDER.defineInRange("pickup.radiusTenths",
            PickupRange.DEFAULT, PickupRange.MIN, PickupRange.MAX);
    private static final ModConfigSpec.BooleanValue DETAILED_ITEM_MODELS =
            BUILDER.define("rendering.detailedItemModels", true);
    private static final ModConfigSpec.BooleanValue DETAILED_FISHING_ROD =
            BUILDER.define("rendering.detailedFishingRod", false);
    private static final ModConfigSpec.BooleanValue DETAILED_FISH_SHADOWS =
            BUILDER.define("rendering.detailedFishShadows", false);
    private static final int DEFAULT_CROP_EFFECT_RADIUS = 6, MAX_CROP_EFFECT_RADIUS = 12;
    private static final ModConfigSpec.IntValue CROP_EFFECT_RADIUS =
            BUILDER.defineInRange("rendering.cropEffectRadius", DEFAULT_CROP_EFFECT_RADIUS, 0, MAX_CROP_EFFECT_RADIUS);
    private static final ModConfigSpec SPEC = BUILDER.build();
    private static net.minecraft.client.player.LocalPlayer syncedPlayer;
    private static int syncedRadius;
    private final Screen parent;
    private final long opened = Util.getMillis();
    private boolean debug;
    private int x,y,w,h;
    private static final int GREEN = 0xff518451;
    private static final double[][] SAMPLES = {{-.65,.32},{.85,-.65},{-1.3,-.9},{2.05,.32}};
    private final ItemStack[] items = {new ItemStack(Xbgd.MANGO.get()),new ItemStack(Xbgd.SOUP.get()),
            new ItemStack(Xbgd.SPECIMEN.get()),new ItemStack(Xbgd.TONGS.get())};

    PlanetSettings(Screen parent) {
        super(Component.literal("星布谷地设置"));
        this.parent = parent;
    }

    static void register(ModContainer container) {
        container.registerConfig(ModConfig.Type.CLIENT,SPEC,"xbgd-client.toml");
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post e) -> {
            var player = Minecraft.getInstance().player;
            if (player == null) { syncedPlayer=null; return; }
            int value=RADIUS.get();
            if (player.connection.isAcceptingMessages() && player.isAlive() && !player.isSpectator()
                    && (syncedPlayer!=player || syncedRadius!=value || Math.round(PickupRange.radius(player)*10)!=value)) {
                PickupRange.set(player,value);
                MealNetwork.send(MealNetwork.Action.SET_PICKUP_RANGE,value);
                syncedPlayer=player;
                syncedRadius=value;
            }
        });
    }

    static boolean detailedItemModels() {
        return !SPEC.isLoaded() || DETAILED_ITEM_MODELS.get();
    }

    static boolean detailedFishingRod() {
        return SPEC.isLoaded() && DETAILED_FISHING_ROD.get();
    }

    static boolean detailedFishShadows() {
        return SPEC.isLoaded() && DETAILED_FISH_SHADOWS.get();
    }

    static int cropEffectRadius() {
        return SPEC.isLoaded() ? CROP_EFFECT_RADIUS.get() : DEFAULT_CROP_EFFECT_RADIUS;
    }

    @Override protected void init() {
        w=Math.min(326,width-16);
        h=Math.min(198,height-10);
        x=(width-w)/2;
        y=(height-h)/2;
        int margin=10;
        int sidebar=Math.min(95,w/3);
        int left=x+margin, right=x+sidebar+10, span=w-sidebar-20;
        action(left,y+39,sidebar-margin,debug?"返回设置":"拾取半径",()->{debug=!debug;rebuildWidgets();});
        action(left,y+63,sidebar-margin,"对话编辑器",()->{
            minecraft.setScreen(null);
            minecraft.player.connection.sendCommand("petitplanet_dialogv1 editor");
        }).active=minecraft.player!=null && minecraft.player.hasPermissions(2);
        action(left,y+h-28,sidebar-margin,"完成",this::onClose);
        if(debug) {
            var slider=new AbstractSliderButton(right,y+h-32,span-33,19,Component.literal("拾取半径"),
                    (RADIUS.get()-PickupRange.MIN)/(double)(PickupRange.MAX-PickupRange.MIN)) {
                @Override protected void updateMessage(){setMessage(Component.literal("半径 "+formatted()+" 格"));}
                @Override protected void applyValue(){
                    int step=PickupRange.MIN+(int)Math.round(value*(PickupRange.MAX-PickupRange.MIN));
                    if(step!=RADIUS.get()) RADIUS.set(step);
                }
                @Override public void renderWidget(GuiGraphics g,int mx,int my,float dt) {
                    int sx=getX()+5, sy=getY()+10, length=width-10;
                    MealArt.roundedPanel(g,sx,sy-2,length,4,2,MealArt.EMPTY);
                    int handle=sx+(int)Math.round(length*(RADIUS.get()-PickupRange.MIN)/(double)(PickupRange.MAX-PickupRange.MIN));
                    if(handle>sx) g.fill(sx,sy-1,handle,sy+2,GREEN);
                    MealArt.disc(g,handle,sy,isHoveredOrFocused()?6:5,GREEN);
                    MealArt.disc(g,handle,sy,2,MealArt.LIGHT);
                }
            };
            slider.setTooltip(Tooltip.create(Component.literal(String.format(Locale.ROOT,"拾取半径 · %.1f 至 %.1f 格",
                    PickupRange.MIN / 10.0, PickupRange.MAX / 10.0))));
            addRenderableWidget(slider);
            action(right+span-30,y+h-32,30,"复位",()->{RADIUS.set(PickupRange.DEFAULT);rebuildWidgets();});
        } else {
            action(right,y+55,span,ClientBackpack.enabled()?"E  星布谷地背包":"E  原版物品栏",()->{
                ClientBackpack.preference(!ClientBackpack.enabled());
                rebuildWidgets();
            });
            action(right, y+82, span, styleLabel("settings.xbgd.item_model_style", detailedItemModels()), () -> {
                DETAILED_ITEM_MODELS.set(!detailedItemModels());
                SPEC.save();
                rebuildWidgets();
            });
            action(right, y+109, span, styleLabel("settings.xbgd.rod_model_style", detailedFishingRod()), () -> {
                DETAILED_FISHING_ROD.set(!detailedFishingRod());
                SPEC.save();
                rebuildWidgets();
            });
            action(right, y+136, span, styleLabel("settings.xbgd.fish_shadow_style", detailedFishShadows()), () -> {
                DETAILED_FISH_SHADOWS.set(!detailedFishShadows());
                SPEC.save();
                rebuildWidgets();
            });
            var cropRadius = new AbstractSliderButton(right, y+163, span, 18, Component.empty(),
                    cropEffectRadius() / (double) MAX_CROP_EFFECT_RADIUS) {
                @Override protected void updateMessage() {
                    int radius = (int) Math.round(value * MAX_CROP_EFFECT_RADIUS);
                    setMessage(Component.translatable(radius == 0 ? "settings.xbgd.crop_fx_off" : "settings.xbgd.crop_fx", radius));
                }
                @Override protected void applyValue() {
                    CROP_EFFECT_RADIUS.set((int) Math.round(value * MAX_CROP_EFFECT_RADIUS));
                }
            };
            cropRadius.setMessage(Component.translatable(cropEffectRadius() == 0
                    ? "settings.xbgd.crop_fx_off" : "settings.xbgd.crop_fx", cropEffectRadius()));
            addRenderableWidget(cropRadius);
        }
    }

    private static Component styleLabel(String label, boolean detailed) {
        return Component.translatable(label, Component.translatable(
                detailed ? "settings.xbgd.item_model_detailed" : "settings.xbgd.item_model_classic"));
    }

    private String formatted() {return String.format(Locale.ROOT,"%.1f",RADIUS.get()/10.0);}

    private Button action(int left,int top,int width,String text,Runnable run) {
        return action(left, top, width, Component.literal(text), run);
    }

    private Button action(int left,int top,int width,Component text,Runnable run) {
        return addRenderableWidget(new Button(left,top,width,18,text,b->run.run(),supplier->supplier.get()){
            @Override protected void renderWidget(GuiGraphics g,int mx,int my,float dt) {
                int fill=!active?0xffcdc6b3:isHoveredOrFocused()?0xff796948:MealArt.DARK;
                MealArt.roundedPanel(g,getX(),getY(),getWidth(),height,7,fill);
                var f=Minecraft.getInstance().font;
                g.drawString(f,getMessage(),getX()+(getWidth()-f.width(getMessage()))/2,getY()+5,MealArt.LIGHT,false);
            }
        });
    }

    @Override public void render(GuiGraphics g,int mx,int my,float dt) {
        renderBackground(g,mx,my,dt);
        float t=MealArt.smooth((Util.getMillis()-opened)/200f);
        g.pose().pushPose();
        g.pose().translate(0,(1-t)*8,0);
        int sidebar=Math.min(95,w/3);
        MealArt.roundedPanel(g,x,y,w,h,12,ToolWheel.color(MealArt.PANEL,.5f+.5f*t));
        g.drawString(font,title,x+12,y+13,MealArt.TEXT,false);
        g.fill(x+sidebar,y+31,x+sidebar+1,y+h-10,0xffc5bba2);
        int right=x+sidebar+10;
        if (debug) {
            g.drawString(font,"拾取半径   "+formatted()+" 格",right,y+16,GREEN,false);
            int cx=(right+x+w-10)/2, cy=y+(h+8)/2;
            double unit=Math.min((w-sidebar-36)/4.4,(h-85)/4.2);
            int r=(int)Math.round(unit*RADIUS.get()/10.0);
            MealArt.disc(g,cx,cy,r,0xffcedabc);
            MealArt.ring(g,cx,cy,r,2,GREEN);
            for(int i=0;i<SAMPLES.length;i++) {
                double[] pos=SAMPLES[i];
                int px=cx+(int)Math.round(pos[0]*unit), py=cy+(int)Math.round(pos[1]*unit);
                boolean inside=Math.hypot(pos[0],pos[1])<=RADIUS.get()/10.0;
                MealArt.disc(g,px,py,7,inside?GREEN:0xffada48e);
                BackpackScreen.drawItem(g,items[i],px,py,12);
            }
            MealArt.disc(g,cx,cy,5,MealArt.DARK);
            g.fill(cx-2,cy-2,cx+3,cy+2,MealArt.LIGHT);
            g.drawString(font,"玩家",cx-font.width("玩家")/2,cy+7,MealArt.TEXT,false);
        } else {
            g.drawString(font,"交互设置",right,y+17,MealArt.TEXT,false);
            g.drawString(font,"背包快捷键",right,y+43,MealArt.TEXT,false);
        }
        for(var widget:renderables) widget.render(g,mx,my,dt);
        g.pose().popPose();
    }

    @Override public void removed(){SPEC.save();}
    @Override public void onClose(){minecraft.setScreen(parent);}
}
