package xbgd;

import com.google.gson.JsonParser;
import com.google.gson.JsonArray;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.model.BakedModelWrapper;
import org.joml.Matrix4f;
import org.joml.Vector3f;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

final class FishingRodRender {
    private static final ModelResourceLocation ROD = model("fishing_rod_held");
    private static final ModelResourceLocation CRANK = model("fishing_rod_crank");
    private static final ModelResourceLocation FLOAT = model("fishing_rod_float");
    private static final ModelResourceLocation ROD_V2 = model("fishing_rod_held_v2");
    private static final ModelResourceLocation CRANK_V2 = model("fishing_rod_crank_v2");
    private static final ModelResourceLocation FLOAT_V2 = model("fishing_rod_float_v2");
    private static final ModelResourceLocation ASSEMBLED_V2 = model("fishing_rod_v2");
    private static final ResourceLocation WHITE = ResourceLocation.withDefaultNamespace("textures/misc/white.png");
    static final RenderType CORD = RenderType.entityTranslucentEmissive(WHITE, false);
    static final int CORD_COLOR = FishingReel.WHITE_COLOR;
    private static final CrankClip CRANK_CLIP = loadCrankClip();
    private static final Rig RIG = loadRig();

    private FishingRodRender() {}

    static void register(IEventBus bus) {
        FishingCatchVisual.register(bus);
        bus.addListener((ModelEvent.RegisterAdditional event) -> {
            event.register(ROD);
            event.register(CRANK);
            event.register(FLOAT);
            event.register(ROD_V2);
            event.register(CRANK_V2);
            event.register(FLOAT_V2);
            event.register(ASSEMBLED_V2);
            for(var section:RIG.sections()){
                event.register(section.classic());
                event.register(section.detailed());
            }
        });
        bus.addListener((ModelEvent.ModifyBakingResult event) -> {
            var models = event.getModels();
            var inventory = ModelResourceLocation.inventory(Xbgd.id("fishing_rod"));
            var detail = models.get(ASSEMBLED_V2);
            if (detail == null) return;
            models.computeIfPresent(inventory, (id, classic) -> new BakedModelWrapper<BakedModel>(classic) {
                @Override public BakedModel applyTransform(ItemDisplayContext context, PoseStack pose, boolean leftHand) {
                    var model = context != ItemDisplayContext.GUI && PlanetSettings.detailedFishingRod() ? detail : classic;
                    return model.applyTransform(context, pose, leftHand);
                }
            });
        });
    }

    private static ModelResourceLocation model(String name) {
        return ModelResourceLocation.standalone(Xbgd.id("item/" + name));
    }

    private record CrankClip(float durationMs, float sweep) {}
    private record Section(ModelResourceLocation classic,ModelResourceLocation detailed,Vec3 pivot,
                           float flex,List<Vec3> guides) {}
    private record Rig(Vec3 crankPivot,Vec3 crankGrip,Vec3 spoolEye,List<Section> sections) {}

    private static Rig loadRig(){
        var source=Objects.requireNonNull(FishingRodRender.class.getResourceAsStream(
                "/assets/xbgd/animations/fishing_rod.rig.json"));
        try(var reader=new InputStreamReader(source,StandardCharsets.UTF_8)){
            var rig=JsonParser.parseReader(reader).getAsJsonObject();
            var sections=new ArrayList<Section>();
            for(var entry:rig.getAsJsonArray("sections")){
                var section=entry.getAsJsonObject();
                String name="fishing_rod_"+section.get("name").getAsString();
                var guides=new ArrayList<Vec3>();
                for(var point:section.getAsJsonArray("guides"))guides.add(modelPoint(point.getAsJsonArray()));
                sections.add(new Section(model(name),model(name+"_v2"),modelPoint(section.getAsJsonArray("pivot")),
                        section.get("max_angle").getAsFloat(),List.copyOf(guides)));
            }
            return new Rig(modelPoint(rig.getAsJsonArray("crank_pivot")),modelPoint(rig.getAsJsonArray("crank_grip")),
                    modelPoint(rig.getAsJsonArray("spool_eye")),List.copyOf(sections));
        }catch(IOException error){
            throw new IllegalStateException("Could not load fishing rod joints",error);
        }
    }

    private static Vec3 modelPoint(JsonArray point){
        return new Vec3(point.get(0).getAsDouble()/16,point.get(1).getAsDouble()/16,point.get(2).getAsDouble()/16);
    }

    private static CrankClip loadCrankClip() {
        var stream = Objects.requireNonNull(FishingRodRender.class.getResourceAsStream(
                "/assets/xbgd/animations/fishing_rod.animation.json"));
        try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            var clip = JsonParser.parseReader(reader).getAsJsonObject().getAsJsonObject("animations")
                    .getAsJsonObject("animation.fishing_rod.crank");
            float seconds = clip.get("animation_length").getAsFloat();
            var keys = clip.getAsJsonObject("bones").getAsJsonObject("crank").getAsJsonObject("rotation");
            float lastAngle = keys.getAsJsonArray(Float.toString(seconds)).get(0).getAsFloat();
            // Blockbench negates the X rotation when exporting to Bedrock.
            return new CrankClip(seconds * 1000, (float)Math.toRadians(-lastAngle));
        } catch (IOException error) {
            throw new IllegalStateException("Could not load fishing reel animation", error);
        }
    }

    static float crankAngle(long elapsed, float release) {
        float cycle = (elapsed % CRANK_CLIP.durationMs()) / CRANK_CLIP.durationMs();
        return cycle == 0 ? 0 : CRANK_CLIP.sweep() * (cycle + (1 - cycle) * release);
    }

    static void grip(PoseStack pose, ModelPart arm, boolean right, boolean slim) {
        arm.translateAndRotate(pose);
        pose.translate((right ? -1 : 1) * (slim ? .5 : 1) / 16, 8.75 / 16, -.025);
    }

    static Vec3 crankGrip(PoseStack pose, boolean right, float angle) {
        pose.pushPose();
        crankTransform(pose, right, angle);
        Vec3 point = new Vec3(pose.last().pose().transformPosition(RIG.crankGrip().toVector3f()));
        pose.popPose();
        return point;
    }

    private static void crankTransform(PoseStack pose, boolean right, float angle) {
        Vec3 pivot=RIG.crankPivot();
        pose.translate(pivot.x,pivot.y,pivot.z);
        if (!right) pose.mulPose(Axis.YP.rotationDegrees(180));
        pose.mulPose(Axis.XP.rotation(angle));
    }

    static Vec3 held(PoseStack pose, MultiBufferSource buffers, int light, boolean right,
                     float scale, float angle, boolean stowedFloat, Vec3 down) {
        return held(pose,buffers,light,right,scale,angle,stowedFloat,down,CORD_COLOR,0,down);
    }

    static Vec3 held(PoseStack pose, MultiBufferSource buffers, int light, boolean right,
                     float scale, float angle, boolean stowedFloat, Vec3 down, int cordColor,
                     float load, Vec3 pullDirection) {
        pose.pushPose();
        pose.scale(scale, scale, scale);
        Vec3 force = new Vec3(new Matrix4f(pose.last().pose()).invert()
                .transformDirection(pullDirection.toVector3f())).multiply(1,1,0).normalize();
        boolean detailed = PlanetSettings.detailedFishingRod();
        baked(detailed ? ROD_V2 : ROD,pose,buffers,light);
        pose.pushPose();
        crankTransform(pose, right, angle);
        baked(detailed ? CRANK_V2 : CRANK, pose, buffers, light);
        pose.popPose();

        var guidePoints=new ArrayList<Vec3>();
        guidePoints.add(RIG.spoolEye());
        Matrix4f baseInverse=new Matrix4f(pose.last().pose()).invert();
        Vec3 previousPivot=Vec3.ZERO;
        pose.pushPose();
        for(var section:RIG.sections()){
            Vec3 pivot=section.pivot();
            Vec3 shift=pivot.subtract(previousPivot);
            pose.translate(shift.x,shift.y,shift.z);
            if(force.lengthSqr()>1e-6 && Math.abs(load)>.001f){
                pose.mulPose(Axis.of(new Vector3f((float)force.y,(float)-force.x,0))
                        .rotationDegrees(section.flex()*load));
            }
            baked(detailed?section.detailed():section.classic(),pose,buffers,light);
            Matrix4f local=new Matrix4f(baseInverse).mul(pose.last().pose());
            for(var guide:section.guides())
                guidePoints.add(new Vec3(local.transformPosition(guide.subtract(pivot).toVector3f())));
            previousPivot=pivot;
        }
        pose.popPose();
        var line=buffers.getBuffer(CORD);
        for(int i=1;i<guidePoints.size();i++)
            cord(line,pose,guidePoints.get(i-1),guidePoints.get(i),.005,cordColor);
        Vec3 localTip=guidePoints.getLast();
        Vec3 tip=new Vec3(pose.last().pose().transformPosition(localTip.toVector3f()));
        if (stowedFloat) {
            Vec3 localDown = new Vec3(new Matrix4f(pose.last().pose()).invert()
                    .transformDirection(down.toVector3f())).normalize();
            Vec3 eye = localTip.add(localDown.scale(.21));
            cord(line, pose, localTip, eye, .005, CORD_COLOR);
            pose.translate(eye.x, eye.y, eye.z);
            pose.mulPose(new org.joml.Quaternionf().rotationTo(0, -1, 0,
                    (float)localDown.x, (float)localDown.y, (float)localDown.z));
            drawFloat(pose, buffers, light);
        }
        pose.popPose();
        return tip;
    }

    static void drawFloat(PoseStack pose, MultiBufferSource buffers, int light) {
        baked(PlanetSettings.detailedFishingRod() ? FLOAT_V2 : FLOAT, pose, buffers, light);
    }

    private static void baked(ModelResourceLocation model, PoseStack pose, MultiBufferSource buffers, int light) {
        var minecraft = Minecraft.getInstance();
        var item = new ItemStack(Xbgd.ROD.get());
        minecraft.getItemRenderer().render(item, ItemDisplayContext.NONE, false, pose, buffers, light,
                OverlayTexture.NO_OVERLAY, minecraft.getModelManager().getModel(model));
    }

    static void cord(VertexConsumer vertices, PoseStack pose, Vec3 start, Vec3 end, double width, int color) {
        Vec3 direction = end.subtract(start).normalize();
        if (direction.equals(Vec3.ZERO)) return;
        Vec3 reference = Math.abs(direction.y) > .9 ? new Vec3(1, 0, 0) : new Vec3(0, 1, 0);
        Vec3 across = direction.cross(reference).normalize();
        ribbon(vertices, pose.last(), start, end, across, width, color);
        ribbon(vertices, pose.last(), start, end, direction.cross(across), width, color);
    }

    private static void ribbon(VertexConsumer vertices, PoseStack.Pose pose, Vec3 start, Vec3 end, Vec3 across,
                               double width, int color) {
        Vec3 edge = across.scale(width);
        Vec3[] corners={start.subtract(edge),start.add(edge),end.add(edge),end.subtract(edge)};
        for(int i=0;i<4;i++){
            effectVertex(vertices,pose,corners[i],color,(i==1||i==2)?1:0,i>=2?1:0);
        }
    }

    static void effectVertex(VertexConsumer vertices,PoseStack.Pose pose,Vec3 at,int color,float u,float v){
        vertices.addVertex(pose.pose(),(float)at.x,(float)at.y,(float)at.z).setColor(color)
                .setUv(u,v).setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT)
                .setNormal(pose,0,1,0);
    }
}
