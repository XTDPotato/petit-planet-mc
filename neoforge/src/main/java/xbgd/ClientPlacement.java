package xbgd;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import org.lwjgl.glfw.GLFW;

final class ClientPlacement {
    private static ItemStack item = ItemStack.EMPTY;
    private static int slot;
    private static int rotation;
    private static boolean pending;
    private static DecorationMove move;
    private static OrchardMesh sapling;

    static void register() {
        NeoForge.EVENT_BUS.addListener(ClientPlacement::preview);
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut e) -> finish());
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post e) -> {
            var mc = Minecraft.getInstance();
            if (active() && (mc.player == null || !mc.player.isAlive() || mc.screen != null
                    || move != null && (!ClientDecorationPickup.empty(mc) || mc.player.isSpectator())
                    || move == null && ReefHabitat.item(item) && (!mc.player.isCreative() || !ItemStack.isSameItem(
                            item, slot == Placement.REEF_MAIN_HAND ? mc.player.getMainHandItem() : mc.player.getOffhandItem())))) cancel();
        });
        NeoForge.EVENT_BUS.addListener((InputEvent.InteractionKeyMappingTriggered e) -> {
            var player = Minecraft.getInstance().player;
            if (!active() && e.isUseItem() && player != null && player.isCreative()
                    && !ClientFishing.active() && !ClientCatchInspection.active()) {
                var held = player.getItemInHand(e.getHand());
                if (ReefHabitat.item(held))
                    start(e.getHand() == net.minecraft.world.InteractionHand.MAIN_HAND
                            ? Placement.REEF_MAIN_HAND : Placement.REEF_OFF_HAND, held);
            }
            if (active()) { e.setSwingHand(false); e.setCanceled(true); }
        });
        NeoForge.EVENT_BUS.addListener((RenderGuiLayerEvent.Pre e) -> {
            if (active() && e.getName().getNamespace().equals(Xbgd.ID)) e.setCanceled(true);
        });
        NeoForge.EVENT_BUS.addListener((RenderGuiEvent.Post e) -> {
            if (active() && !ClientFishing.active() && !Minecraft.getInstance().options.hideGui) controls(e.getGuiGraphics());
        });
    }

    static boolean active() { return !item.isEmpty(); }
    static void finish() { item = ItemStack.EMPTY; pending = false; sapling = null; move = null; }
    private static void cancel() {
        if (move != null && Minecraft.getInstance().getConnection() != null)
            PacketDistributor.sendToServer(new DecorationPickup.Request(move.source(), DecorationPickup.Phase.CANCEL));
        finish();
    }
    static void reposition(DecorationPickup.Target source) {
        var mc = Minecraft.getInstance();
        if (active() || !ClientParcels.canPickUp(mc) || !ClientDecorationPickup.empty(mc)) return;
        var captured = DecorationMove.capture(mc.level,source);
        if (captured == null) return;
        start(Placement.MOVE,captured.item());
        move = captured;
        rotation = captured.rotation();
    }
    static void rejected() { pending = false; }
    static void placed(int source,boolean more) {
        if (!pending || source!=slot) return;
        if (more) pending=false;
        else finish();
    }
    static Placement.Target target() { return Placement.target(Minecraft.getInstance().player,item,rotation,move); }
    static void start(int source, ItemStack stack) {
        if (move != null) cancel();
        item = stack.copyWithCount(1);
        var tree = OrchardTree.fromItem(item);
        sapling = tree == null ? null : OrchardMesh.tree(tree.species, 0,
                tree.species.snowyLeaves(WorldSeason.at(Minecraft.getInstance().player.level().getDayTime())), false);
        slot = source;
        rotation = Math.floorMod(Math.round(Minecraft.getInstance().player.getYRot()/90f),4);
        pending = false;
    }

    static boolean key(int key, int action) {
        if (!active()) return false;
        if (key != GLFW.GLFW_KEY_F && key != GLFW.GLFW_KEY_ESCAPE && key != GLFW.GLFW_KEY_Q
                && key != GLFW.GLFW_KEY_E && key != GLFW.GLFW_KEY_TAB && key != GLFW.GLFW_KEY_Z) return false;
        if (action != GLFW.GLFW_PRESS || pending) return true;
        switch (key) {
            case GLFW.GLFW_KEY_ESCAPE -> cancel();
            case GLFW.GLFW_KEY_Q -> rotation = (rotation+1)%4;
            case GLFW.GLFW_KEY_E -> rotation = (rotation+3)%4;
            case GLFW.GLFW_KEY_F -> {
                var target = target();
                if (!target.valid()) StoryClient.toast("top|center 0 40","该区域无法放置");
                else {
                    pending = true;
                    PacketDistributor.sendToServer(new Placement.Request(slot,target.point(),rotation));
                }
            }
        }
        return true;
    }

    private static void controls(GuiGraphics gui) {
        int left = gui.guiWidth()-136, top = gui.guiHeight()-119;
        gui.pose().pushPose();
        gui.pose().translate(left,top,0);
        rotationIcon(gui,13,"Q",false);
        rotationIcon(gui,115,"E",true);
        label(gui,"旋转90°",64,9,0xfff4edcc,true);
        action(gui,50,"F","确定");
        action(gui,84,"Esc","退出");
        gui.pose().popPose();
    }

    private static void action(GuiGraphics gui,int y,String key,String text) {
        MealArt.roundedPanel(gui,3,y,122,26,13,0xff312b27);
        badge(gui,18,y+8,key);
        label(gui,text,72,y+9,0xfff3edca,false);
    }

    private static void label(GuiGraphics gui,String text,int center,int y,int color,boolean outline) {
        var font = Minecraft.getInstance().font;
        var bold = net.minecraft.network.chat.Component.literal(text).withStyle(net.minecraft.ChatFormatting.BOLD);
        int x = center-font.width(bold)/2;
        if (outline) for(int i=-1;i<=1;i++) for(int j=-1;j<=1;j++)
            if(i!=0 || j!=0) gui.drawString(font,bold,x+i,y+j,0xff34251d,false);
        gui.drawString(font,bold,x,y,color,false);
    }

    private static void badge(GuiGraphics gui,int center,int y,String key) {
        int w = key.length()==1 ? 13 : 23;
        MealArt.roundedPanel(gui,center-w/2,y,w,11,3,0xff4a4135);
        label(gui,key,center,y+1,0xffe1ddc7,false);
    }

    private static void rotationIcon(GuiGraphics gui,int cx,String key,boolean reverse) {
        MealArt.disc(gui,cx,13,13,0xffe4e1ca);
        gui.pose().pushPose();
        gui.pose().translate(cx,13,0);
        // Two curved arrows around the pivot. The leading arrow carries the darker ink.
        for (int half=0;half<2;half++) {
            int ink = half==0 ? 0xff59452f : 0xffa99f88;
            for(int i=0;i<9;i++) {
                double a=Math.toRadians(-105+i*12);
                int x=(int)Math.round(5.6*Math.cos(a)), y=(int)Math.round(4.7*Math.sin(a));
                int left = reverse ? -x-2 : x;
                gui.fill(left,y-1,left+2,y+1,ink);
            }
            int tip = reverse ? -8 : 3;
            gui.fill(tip,-2,tip+5,0,ink);
            gui.fill(tip+1,0,tip+4,1,ink);
            gui.fill(tip+2,1,tip+3,2,ink);
            gui.pose().mulPose(Axis.ZP.rotationDegrees(180));
        }
        gui.fill(-1,-1,1,1,0xff59452f);
        gui.pose().popPose();
        badge(gui,cx,21,key);
    }

    static void drawItem(ItemStack stack, PoseStack pose, MultiBufferSource buffers, int light) {
        drawItem(stack,pose,buffers,light,false);
    }

    static void drawItem(ItemStack stack, PoseStack pose, MultiBufferSource buffers, int light,boolean decoration) {
        drawItem(stack,pose,buffers,light,decoration,0,0);
    }

    static void drawItem(ItemStack stack, PoseStack pose, MultiBufferSource buffers, int light,
                         boolean decoration, float steamAge, float steamOpacity) {
        var mc = Minecraft.getInstance();
        if (decoration && ReefHabitat.item(stack)) {
            LandCreatureModel.renderReef(stack,pose,buffers,light);
            return;
        }
        pose.pushPose();
        var size = decoration ? DecorationSize.of(stack) : null;
        float scale = decoration ? (float)size.scale() : .74f;
        pose.translate(0, decoration ? size.bottom() : scale*6/16,0);
        pose.scale(scale,scale,scale);
        mc.getItemRenderer().renderStatic(stack,ItemDisplayContext.NONE,light,OverlayTexture.NO_OVERLAY,
                pose,buffers,mc.level,0);
        FoodSteam.render(stack,steamAge,steamOpacity,pose,buffers,light);
        pose.popPose();
    }

    private static void preview(RenderLevelStageEvent event) {
        if (!active() || event.getStage()!=RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        var mc = Minecraft.getInstance();
        if (mc.player == null) return;
        var target = target();
        var delta = target.point().subtract(event.getCamera().getPosition());
        var pose = event.getPoseStack();
        var buffers = mc.renderBuffers().bufferSource();
        pose.pushPose();
        pose.translate(delta.x,delta.y+.006,delta.z);
        var type = RenderType.debugQuads();
        var vertices = buffers.getBuffer(type);
        int rgb = target.valid()?0x83f86b:0xff5147;
        var size = DecorationSize.of(item);
        footprint(vertices,pose,rgb,target.valid(),sapling == null ? size.width(rotation) : 1,
                sapling == null ? size.depth(rotation) : 1);
        buffers.endBatch(type);
        var design = Furniture.get(item);
        if (design!=null) {
            var origin=design.origin(target.point(),rotation);
            for (int i=0;i<design.cells().size();i++) {
                var p=origin.offset(design.cells().get(i).offset(rotation));
                pose.pushPose();
                pose.translate(p.getX()-target.point().x,p.getY()-origin.getY(),p.getZ()-target.point().z);
                mc.getBlockRenderer().renderSingleBlock(design.state(i,rotation),pose,buffers,LightTexture.FULL_BRIGHT,
                        OverlayTexture.NO_OVERLAY);
                pose.popPose();
            }
        } else if (sapling != null) {
            sapling.draw(pose.last(), buffers.getBuffer(OrchardRenderer.SURFACE),
                    LightTexture.FULL_BRIGHT, OverlayTexture.NO_OVERLAY);
        } else {
            pose.mulPose(Axis.YP.rotationDegrees(180-rotation*90));
            drawItem(item,pose,buffers,LightTexture.FULL_BRIGHT,true);
        }
        buffers.endBatch();
        pose.popPose();
    }

    private static void quad(VertexConsumer v, PoseStack pose,float x,float z,float xx,float zz,int color) {
        var m = pose.last().pose();
        v.addVertex(m,x,0,z).setColor(color);
        v.addVertex(m,x,0,zz).setColor(color);
        v.addVertex(m,xx,0,zz).setColor(color);
        v.addVertex(m,xx,0,z).setColor(color);
    }

    // Batch runs of like-colored pixels to keep dots, rounded corners and stripes in one plane.
    private static final int[][] MARKERS = {marker(true),marker(false)};
    private static int[] marker(boolean valid) {
        int n=48;
        int[] pixels=new int[n*n];
        for(int z=0;z<n;z++) for(int x=0;x<n;x++) {
            double dx=Math.abs(x+.5-n/2)-19, dz=Math.abs(z+.5-n/2)-19;
            double edge=Math.hypot(Math.max(0,dx),Math.max(0,dz))+Math.min(Math.max(dx,dz),0)-5;
            if (edge>0) continue;
            boolean dot=Math.hypot(Math.abs(x+.5-24)-12,Math.abs(z+.5-24)-12)<1.7;
            pixels[z*n+x]=edge>=-1.8 || dot ? 225 : !valid && (x+z)%12<4 ? 145 : 62;
        }
        return pixels;
    }
    private static void footprint(VertexConsumer vertices,PoseStack pose,int rgb,boolean valid,double width,double depth) {
        int[] pixels=MARKERS[valid?0:1];
        float stepX=(float)(width/48), stepZ=(float)(depth/48);
        for(int row=0;row<48;row++) for(int x=0;x<48;) {
            int start=x, alpha=pixels[row*48+x++];
            while(x<48 && pixels[row*48+x]==alpha) x++;
            if(alpha!=0) quad(vertices,pose,(start-24)*stepX,(row-24)*stepZ,(x-24)*stepX,(row-23)*stepZ,alpha<<24|rgb);
        }
    }
}
