package xbgd;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.blockentity.BlockEntityRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.properties.BlockStateProperties;

final class MarketRenderer implements BlockEntityRenderer<MarketStand.Sign> {
    static Market.Board board;
    private final java.util.Map<BakedModel,AABB> bounds=new java.util.WeakHashMap<>();
    @Override public net.minecraft.world.phys.AABB getRenderBoundingBox(MarketStand.Sign sign){
        var pos=sign.getBlockPos();
        var side=sign.getBlockState().getValue(BlockStateProperties.HORIZONTAL_FACING).getClockWise();
        return new net.minecraft.world.phys.AABB(pos.relative(side)).minmax(new net.minecraft.world.phys.AABB(pos.relative(side.getOpposite()).above(2)));
    }
    @Override public void render(MarketStand.Sign sign,float dt,PoseStack pose,MultiBufferSource buffers,int light,int overlay){
        var board=sign.owner==null ? MarketRenderer.board : sign.quote;
        if(board==null || sign.owner!=null && !sign.fullHeight)return;
        pose.pushPose();
        pose.translate(.5,0,.5);
        pose.mulPose(Axis.YP.rotationDegrees(-sign.getBlockState().getValue(BlockStateProperties.HORIZONTAL_FACING).toYRot()));
        var mc=Minecraft.getInstance();
        for(int i=0;i<3;i++){
            int f=board.families()[i], price=board.prices()[f], delta=price-board.previous()[f];
            var crop=PlantCatalog.variant(f,1);
            float y=2.20f-i*.47f;
            sprite(Xbgd.id("textures/item/"+ModelNames.of(PlantCatalog.crops.get(f*5+1))+"_icon.png"),-.68f,y,.39f,pose,buffers,light);
            pose.pushPose();
            pose.translate(-.22,y+.12,.03);
            pose.scale(.034f,-.034f,.034f);
            int color=delta>0?0xffff755a:0xff88da69;
            mc.font.drawInBatch(delta>0?"↑":delta<0?"↓":"–",0,0,color,false,
                    pose.last().pose(),buffers,Font.DisplayMode.NORMAL,0,light);
            mc.font.drawInBatch(""+price,22,0,color,false,
                    pose.last().pose(),buffers,Font.DisplayMode.NORMAL,0,light);
            pose.popPose();
            sprite(Xbgd.id("textures/gui/twig_coin.png"),.16f,y,.28f,pose,buffers,light);
            int count=Math.clamp(Math.round(price/5f),1,5);
            drawBasket(crop,i,count,sign,pose,buffers,light,overlay);
        }
        pose.popPose();
    }
    private void sprite(net.minecraft.resources.ResourceLocation texture,float x,float y,float size,PoseStack pose,MultiBufferSource buffers,int light){
        var vertices=buffers.getBuffer(net.minecraft.client.renderer.RenderType.text(texture));
        var matrix=pose.last().pose();
        float r=size/2,z=.015f;
        vertices.addVertex(matrix,x-r,y+r,z).setColor(-1).setUv(0,0).setLight(light);
        vertices.addVertex(matrix,x-r,y-r,z).setColor(-1).setUv(0,1).setLight(light);
        vertices.addVertex(matrix,x+r,y-r,z).setColor(-1).setUv(1,1).setLight(light);
        vertices.addVertex(matrix,x+r,y+r,z).setColor(-1).setUv(1,0).setLight(light);
    }
    // Measure baked vertices, including rotated leaves, once per model. NONE centers the model at (0.5,0.5,0.5).
    private static AABB measure(BakedModel model){
        var random=RandomSource.create(42);
        var min=new org.joml.Vector3f(Float.POSITIVE_INFINITY);
        var max=new org.joml.Vector3f(Float.NEGATIVE_INFINITY);
        var point=new org.joml.Vector3f();
        for(int side=-1;side<6;side++){
            random.setSeed(42);
            for(var quad:model.getQuads(null,side<0?null:Direction.from3DDataValue(side),random)){
                var data=quad.getVertices();
                for(int j=0;j<4;j++){
                    int v=j*data.length/4;
                    point.set(Float.intBitsToFloat(data[v]),Float.intBitsToFloat(data[v+1]),Float.intBitsToFloat(data[v+2]));
                    min.min(point);max.max(point);
                }
            }
        }
        if(!min.isFinite())return new AABB(0,0,0,1,1,1);
        return new AABB(min.x,min.y,min.z,max.x,max.y,max.z);
    }
    private void drawBasket(ItemStack stack,int column,int count,MarketStand.Sign sign,PoseStack pose,MultiBufferSource buffers,int light,int overlay){
        var renderer=Minecraft.getInstance().getItemRenderer();
        var model=renderer.getModel(stack,sign.getLevel(),null,0);
        var box=bounds.computeIfAbsent(model,MarketRenderer::measure);
        // generate-market.mjs scales X/Y by three but leaves depth unchanged.
        // Inner width 10.8/16, depth 5/16, floor 4.05/16. Leave clearance below the board.
        double center=(2.75+column*5-8)*3/16;
        // Stand produce on the floor, never on another item's leaves. Only tall crops can
        // fit two rows front-to-back and still be visible over the basket rim.
        if(box.getYsize()<1.9*Math.max(box.getXsize(),box.getZsize()))count=Math.min(2,count);
        int columns=Math.min(3,count), rows=count>3?2:1;
        double pitch=.66/columns;
        float size=(float)Math.min((pitch-.01)/box.getXsize(),
                Math.min((.31/rows-.01)/box.getZsize(),.70/box.getYsize()));
        for(int n=0;n<count;n++){
            int row=n/columns;
            int width=row==0?columns:count-columns;
            double x=center+(n%columns-(width-1)*.5)*pitch;
            pose.pushPose();
            pose.translate(x,4.05/16,.25+((rows-1)*.5-row)*.155);
            pose.scale(size,size,size);
            pose.translate(.5-(box.minX+box.maxX)/2,.5-box.minY,.5-(box.minZ+box.maxZ)/2);
            renderer.render(stack,ItemDisplayContext.NONE,false,pose,buffers,light,overlay,model);
            pose.popPose();
        }
    }
    static String season(ItemStack stack){
        int crop=PlantCatalog.crop(stack);
        if(board==null || crop<0)return "";
        int f=crop/5;
        long day=MarketData.harvestDay(stack),start=board.starts()[f],end=board.ends()[f];
        boolean current=day>=start && day<=end && board.day()>=start && board.day()<=end;
        return net.minecraft.network.chat.Component.translatable(
                current ? "screen.xbgd.item_info.market_current" : "screen.xbgd.item_info.market_past",
                java.time.LocalDate.ofEpochDay(start).toString(), java.time.LocalDate.ofEpochDay(end).toString()).getString();
    }
}
