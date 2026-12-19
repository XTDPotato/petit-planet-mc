package xbgd;

import com.mojang.blaze3d.systems.RenderSystem;
import com.mojang.blaze3d.vertex.*;
import com.mojang.math.Axis;
import net.minecraft.Util;
import net.minecraft.client.*;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.animal.AbstractFish;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.*;
import net.neoforged.neoforge.client.event.*;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.network.PacketDistributor;
import java.util.ArrayDeque;
import java.util.function.BooleanSupplier;
import org.joml.Vector3f;

public final class ClientFishing {
    enum Phase { IDLE, AIM, WAIT, BITE, REEL, RETURN, INSPECT }
    enum Return { RETRACT, CAUGHT, MISSED, OVERLOAD, SLACK }
    static Phase phase=Phase.IDLE;
    static Return outcome=Return.RETRACT;
    private static CameraType previous;
    private static boolean down, awaitingAim;
    private static final int HOLD_MS = 145;
    private static final int RETURN_MS = 50*Fishing.RETURN_TICKS;
    private static final net.minecraft.resources.ResourceLocation ACTION_ICON =
            Xbgd.id("textures/gui/guide/fishing_action.png");
    private static final net.minecraft.resources.ResourceLocation REEL_ICON =
            Xbgd.id("textures/gui/guide/fishing_reel.png");
    private static final net.minecraft.resources.ResourceLocation REEL_GLOW =
            Xbgd.id("textures/gui/guide/fishing_reel_glow.png");
    private static final net.minecraft.resources.ResourceLocation REEL_MOUSE =
            Xbgd.id("textures/gui/guide/fishing_reel_mouse.png");
    private static long changed, shake, pressed;
    private static float facing;
    private static long landedAt;
    static int progress,tension;
    private static boolean warning;
    private static boolean debugMeter;
    private static int fishId=-1, hookSchoolId=-1;
    private static int lineLoad;
    private static FishingStruggle.Profile reelProfile=FishingStruggle.Profile.LIVELY;
    private static int releaseColor;
    private static long reelTick,reelSyncTick;
    private static float returnPull, returnBend;
    private static long pullChanged;
    private static float pullFrom;
    private static Vec3 point,last,lastBob,lastTip;
    private static Vec3 renderedTip;
    private static Fishing.Catch catchResult;
    private static FishingCatchDialog catchDialog;
    private static FishingCatchVisual.Contact catchContact;
    private static Vec3 catchOrigin;
    private static boolean splitSchool;
    private static long caughtAt, endingAt;
    private static int landedFishId = -1;
    private static boolean returnSplash;
    private record Trace(Vec3 p,long time){}
    private record Wake(Vec3 surface,Vec3 heading,long time,float kick){}
    private static final ArrayDeque<Trace> trail=new ArrayDeque<>();
    private static final ArrayDeque<Wake> wake=new ArrayDeque<>();
    private static final ArrayDeque<Long> taps=new ArrayDeque<>();
    private static Vec3 wakeSample;
    private static long wakeTime;
    private static final int WAKE_MS=820;
    private static long lastTrailSample;
    private static final int SAMPLE_MS=20, TRACE_MS=500, MAX_TRACES=5;
    private static final MultiBufferSource.BufferSource WORLD_BUFFERS =
            MultiBufferSource.immediate(new ByteBufferBuilder(4096));
    private static final BooleanSupplier IRIS_SHADOW_PASS = irisShadowPass();

    static boolean isIrisShadowPass() { return IRIS_SHADOW_PASS.getAsBoolean(); }

    private static BooleanSupplier irisShadowPass() {
        if (!net.neoforged.fml.ModList.get().isLoaded("iris")) return () -> false;
        try {
            var api = Class.forName("net.irisshaders.iris.api.v0.IrisApi");
            var instance = api.getMethod("getInstance").invoke(null);
            var shadow = api.getMethod("isRenderingShadowPass");
            return () -> {
                try {
                    return (boolean)shadow.invoke(instance);
                } catch (ReflectiveOperationException failure) {
                    throw new IllegalStateException("Could not query the Iris shadow pass", failure);
                }
            };
        } catch (ReflectiveOperationException | LinkageError unavailable) {
            return () -> false;
        }
    }

    private static void sampleTrail(Vec3 waterPoint,long now){
        if(waterPoint==null){
            trail.clear();
            last=null;
            return;
        }
        while(!trail.isEmpty() && now-trail.peekFirst().time>=TRACE_MS)trail.removeFirst();
        if(last==null){last=waterPoint;lastTrailSample=now;return;}
        if(now-lastTrailSample<SAMPLE_MS)return;
        lastTrailSample=now;
        if(last.distanceToSqr(waterPoint)<.0004)return;
        if(trail.size()==MAX_TRACES)trail.removeFirst();
        trail.addLast(new Trace(last,now));
        last=waterPoint;
    }
    private static final Minecraft mc=Minecraft.getInstance();

    static void register(){
        NeoForge.EVENT_BUS.addListener(ClientFishing::world);
        NeoForge.EVENT_BUS.addListener((RenderLivingEvent.Pre<?,?> e)->{
            if(!(e.getEntity() instanceof SurfaceFish fish))return;
            if (fish.getId() == landedFishId && !splitSchool) { e.setCanceled(true); return; }
            e.setCanceled(true);
            if (!showsFishShadow(fish)) return;
            var p=e.getPoseStack();p.pushPose();
            p.translate(0,.10,0);
            p.mulPose(com.mojang.math.Axis.YP.rotationDegrees(-fish.getViewYRot(e.getPartialTick())));
            float sz=Fishing.shadowScale(fish);
            FishSchool school=fish instanceof FishSchool group ? group : null;
            boolean hooked=phase==Phase.REEL && fish.getId()==fishId;
            var run=hooked?struggle():null;
            double swim=fish.tickCount+e.getPartialTick();
            boolean glow=fish.hasRareGlow()&&!isIrisShadowPass();
            for(int member=0;member<(school!=null?FishSchool.COUNT:1);member++){
                if (member == FishSchool.SURVIVOR && (fish.getId() == landedFishId || fish.getId() == hookSchoolId)) continue;
                var motion=school==null ? null : school.sample(member,e.getPartialTick());
                float opacity=motion==null ? 1 : motion.opacity();
                if(opacity<=.01f)continue;
                p.pushPose();
                if(motion!=null){
                    Vec3 offset=motion.offset();
                    p.translate(offset.x,offset.y,offset.z);
                    p.mulPose(Axis.YP.rotationDegrees(motion.heading()));
                    p.scale(FishSchool.SCALE,FishSchool.SCALE,FishSchool.SCALE);
                }
                p.mulPose(Axis.YP.rotationDegrees(180));
                if(run!=null){
                    p.mulPose(Axis.XP.rotationDegrees((float)(Math.sin(swim*.91)*9*run.kick())));
                    p.mulPose(Axis.ZP.rotationDegrees((float)(Math.sin(swim*1.21)*19*run.kick())));
                    p.translate(0,.035*Math.sin(swim*1.21)*run.kick(),0);
                }
                p.scale(sz,sz,sz);
                boolean touching=motion!=null ? motion.tap()>.9 : fish.isNoAi() && !hooked;
                FishShadowRender.draw(p,e.getMultiBufferSource(),school!=null,touching,
                        swim*(hooked?1.21:.45+member*.024)+member*1.5,opacity,run==null?0:run.kick(),
                        glow&&(school==null||member==FishSchool.SURVIVOR),swim+Math.floorMod(fish.getId()*7,43));
                p.popPose();
            }
            p.popPose();
        });
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post e)->tick());
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut e)->{
            debugMeter=false;
            reset();
        });
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.HIGHEST, (InputEvent.MouseButton.Pre e)->{
            if (mc.screen != null) return;
            if (mc.options.keyAttack.matchesMouse(e.getButton())) {
                if (rodInput()) {
                    attackInput(e.getAction());
                    e.setCanceled(true);
                }
                return;
            }
            if (!active()) return;
            if (mc.options.keyJump.matchesMouse(e.getButton()) && e.getAction()==1) {
                retract();
            } else if (e.getAction()==0) return;
            e.setCanceled(true);
        });
        NeoForge.EVENT_BUS.addListener((InputEvent.MouseScrollingEvent e)->{
            if(active() && mc.screen==null)e.setCanceled(true);
        });
        NeoForge.EVENT_BUS.addListener((MovementInputUpdateEvent e)->{
            if(phase==Phase.IDLE)return;
            var input=e.getInput();
            if(input.jumping)retract();
            input.leftImpulse=input.forwardImpulse=0;
            input.up=input.down=input.left=input.right=input.jumping=input.shiftKeyDown=false;
            e.getEntity().setSprinting(false);
        });
        NeoForge.EVENT_BUS.addListener((RenderGuiLayerEvent.Pre e)->{
            if(active())e.setCanceled(true);
        });
        NeoForge.EVENT_BUS.addListener((RenderHighlightEvent.Block e)->{
            if(active())e.setCanceled(true);
        });
        NeoForge.EVENT_BUS.addListener((RenderNameTagEvent e)->{
            if(active())e.setCanRender(net.neoforged.neoforge.common.util.TriState.FALSE);
        });
        NeoForge.EVENT_BUS.addListener((RenderGuiEvent.Post e)->{
            if(mc.player==null||!ClientShowcase.holdingRod(mc.player)||mc.screen!=null||mc.options.hideGui)return;
            var g=e.getGuiGraphics();
            if(cinematicCatch()){
                if (catchDialog != null) catchDialog.render(g, mc.font, Util.getMillis());
                return;
            }
            int x=ToolWheel.actionX(g) - (active() ? 0 : 46);
            int y=ToolWheel.actionRowY(g);
            long age=Util.getMillis()-changed;
            RenderSystem.enableBlend();
            RenderSystem.defaultBlendFunc();
            if(phase==Phase.REEL){
                renderReelAction(g,x,y,age,down);
            }else{
                if(phase==Phase.BITE)MealArt.disc(g,x,y,18+(int)(3*Math.sin(age*.017)),0x99efbb41);
                g.blit(ACTION_ICON,x-20,y-20,0,0,40,40,40,40);
            }
            RenderSystem.disableBlend();
            if(phase==Phase.REEL && debugMeter){
                int barLeft=x+20-68;
                MealArt.roundedPanel(g,barLeft,y-31,68,6,3,0xbb352f28);
                int center=barLeft+34, pixels=Math.round(tension*.32f);
                if(pixels!=0)g.fill(Math.min(center,center+pixels),y-29,Math.max(center,center+pixels),y-27,lineColor());
                g.fill(center,y-30,center+1,y-26,0xfff2f0dd);
            }
        });
    }

    private static void renderReelAction(GuiGraphics g,int x,int y,long age,boolean held){
        if(held)g.blit(REEL_GLOW,x-17,y-17,0,0,34,34,34,34);
        var pose=g.pose();
        pose.pushPose();
        pose.translate(x,y,0);
        pose.mulPose(Axis.ZP.rotationDegrees(40-360*(age%1200)/1200f));
        g.blit(REEL_ICON,-24,-24,0,0,48,48,48,48);
        pose.popPose();
        g.blit(REEL_MOUSE,x-7,y+9,0,0,14,16,14,16);
    }

    public static boolean active(){return phase!=Phase.IDLE;}
    private static void reset(){
        if(previous!=null)mc.options.setCameraType(previous);
        previous=null;phase=Phase.IDLE;point=last=renderedTip=lastBob=lastTip=null;
        catchResult=null;catchDialog=null;catchContact=null;catchOrigin=null;endingAt=0; caughtAt=0;
        landedFishId=fishId=hookSchoolId=-1;
        trail.clear();wake.clear();taps.clear();wakeSample=null;pressed=0;landedAt=0;
        awaitingAim=false;
        progress=tension=lineLoad=0;warning=false;
    }

    static void caught(Fishing.Catch result) {
        if (mc.player == null || point == null || !active()) return;
        catchResult = result;
        landedFishId = result.fishId();
        splitSchool = result.school();
        var target = mc.level.getEntity(landedFishId);
        catchOrigin = lastBob != null ? lastBob : target != null && !splitSchool
                ? target.position().with(Direction.Axis.Y, point.y) : point;
        caughtAt = Util.getMillis();
        startReturn(Return.CAUGHT, caughtAt);
    }

    private static void endCatch(long now) {
        if (endingAt != 0 || catchResult == null) return;
        catchDialog = null;
        endingAt = now;
        if (!catchResult.display().inspects()) reset();
    }

    static FishingCatchDialog catchDialog() { return catchDialog; }
    private static boolean cinematicCatch() {
        return catchResult != null && catchResult.display().inspects();
    }
    private static int catchLift() {
        return cinematicCatch() ? FishingCatchVisual.LIFT : RETURN_MS;
    }
    private static float exitWeight(long now) {
        return endingAt == 0 ? 1 : 1 - MealArt.smooth((now - endingAt) / 420f);
    }
    static void state(String state,String data){
        if(mc.player==null)return;
        if(state.equals("debug_meter")){
            debugMeter=Boolean.parseBoolean(data);
            return;
        }
        long now=Util.getMillis();
        if(state.equals("skip_inspection")){
            if (catchResult != null && data.equals(Integer.toString(catchResult.fishId()))) endCatch(now);
            return;
        }
        if((phase==Phase.RETURN || phase==Phase.INSPECT) && !state.equals("idle") && !state.equals("shake"))return;
        switch(state){
            case "shake" -> {
                shake=now;
                awaitingAim=false;
            }
            case "aim" -> {
                if(!awaitingAim || !down)return;
                awaitingAim=false;
                enterCastCamera();
                facing=mc.player.getYRot();phase=Phase.AIM;changed=now;
            }
            case "wait" -> {
                enterCastCamera();
                String[] xyz=data.split(" ");
                point=new Vec3(Double.parseDouble(xyz[0]),Double.parseDouble(xyz[1]),Double.parseDouble(xyz[2]));
                Vec3 offset=point.subtract(mc.player.position());
                if(offset.horizontalDistanceSqr()>1e-6)facing=(float)Math.toDegrees(Math.atan2(-offset.x,offset.z));
                phase=Phase.WAIT;
                landedAt=changed=now;
                taps.clear();
            }
            case "tap" -> {if(phase==Phase.WAIT)taps.addLast(now);}
            case "bite" -> {phase=Phase.BITE;changed=now;fishId=Integer.parseInt(data);}
            case "hook" -> {
                String[] values=data.split(" ");
                fishId=Integer.parseInt(values[0]);
                reelProfile=FishingStruggle.Profile.valueOf(values[1]);
                hookSchoolId=Integer.parseInt(values[2]);
                phase=Phase.REEL;changed=now;
                pullFrom=0;pullChanged=now;
                wakeSample=null;
                reelTick=0;
                reelSyncTick=mc.level.getGameTime();
                progress=tension=lineLoad=0;warning=false;
            }
            case "pull" -> {
                String[] values=data.split(" ");
                progress=Integer.parseInt(values[0]);tension=Integer.parseInt(values[1]);warning=Boolean.parseBoolean(values[2]);
                reelTick=Long.parseLong(values[3]);
                lineLoad=Integer.parseInt(values[4]);
                reelSyncTick=mc.level.getGameTime();
            }
            case "escape" -> startReturn(switch(data){
                case "overload" -> Return.OVERLOAD;
                case "slack" -> Return.SLACK;
                default -> Return.MISSED;
            },now);
            case "retract" -> startReturn(Return.RETRACT,now);
            default -> reset();
        }
    }

    private static void enterCastCamera(){
        if(previous!=null)return;
        previous=mc.options.getCameraType();
        if(previous==CameraType.FIRST_PERSON)mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
    }

    private static void startReturn(Return result,long now){
        returnPull=phase==Phase.REEL?pullPose(now):0;
        returnBend=phase==Phase.REEL?rodLoad(now):0;
        releaseColor=lineColor();
        outcome=result;
        returnSplash=false;
        phase=Phase.RETURN;
        changed=now;
    }

    static boolean escapeWarning(){
        return phase==Phase.REEL && warning && !down;
    }

    static boolean debugMeter() { return debugMeter; }

    private static boolean snapped(){
        return outcome==Return.OVERLOAD || outcome==Return.SLACK || outcome==Return.MISSED;
    }
    private static void tick(){
        boolean held=mc.options.keyAttack.isDown();
        if (mc.screen != null && mandatoryInspection()) {
            down = false;
            return;
        }
        if(mc.player==null||!mc.player.isAlive()||mc.screen!=null&&!mandatoryInspection()||!ClientShowcase.holdingRod(mc.player)){
            if((active()||awaitingAim)&&mc.player!=null)MealNetwork.send(MealNetwork.Action.ROD_CANCEL,0);
            reset();down=held;return;
        }
        long now=Util.getMillis();
        if(held!=down)attackEdge(held);
        if(pressed!=0&&held&&now-pressed>=HOLD_MS){
            pressed=0;awaitingAim=true;MealNetwork.send(MealNetwork.Action.ROD_PRESS,0);
        }
        if (catchResult != null) {
            var display = catchResult.display();
            if (endingAt != 0 && now - endingAt >= 420) {
                MealNetwork.send(MealNetwork.Action.ROD_INSPECTION_DONE, catchResult.fishId());
                reset();
            } else if (phase == Phase.RETURN && now - caughtAt >= catchLift()) {
                if (!display.inspects()) reset();
                else phase = Phase.INSPECT;
            } else if (phase == Phase.INSPECT && endingAt == 0 && catchDialog == null
                    && now - caughtAt >= 50L * display.ticks) {
                catchDialog = new FishingCatchDialog(catchResult.stack(), now);
            }
        } else if(phase==Phase.RETURN&&now-changed>=RETURN_MS){
            reset();
        }
        if(active()){
            float yaw=phase==Phase.AIM?mc.player.getYRot():facing;
            mc.player.yBodyRot=mc.player.yBodyRotO=yaw;
            mc.player.yHeadRot=mc.player.yHeadRotO=yaw;
        }
    }

    private static void attackEdge(boolean held){
        if(held==down)return;
        long now=Util.getMillis();
        if(phase==Phase.REEL){
            pullFrom=pullWeight(now);
            pullChanged=now;
        }
        down=held;
        if(held){
            if (phase==Phase.INSPECT) {
                if (catchDialog != null && catchDialog.advance(now)) endCatch(now);
            } else if(phase==Phase.WAIT)retract();
            else if(phase==Phase.BITE || phase==Phase.REEL){
                MealNetwork.send(MealNetwork.Action.ROD_PRESS,0);
            }else if(!active())pressed=now;
        }else{
            if(phase==Phase.REEL||phase==Phase.BITE){
                MealNetwork.send(MealNetwork.Action.ROD_RELEASE,0);
            }
            boolean quick=phase==Phase.IDLE && (pressed!=0 || awaitingAim);
            pressed=0;awaitingAim=false;
            if(quick || phase==Phase.AIM){
                var hit=aim();
                Vec3 target=wet(hit)?hit.getLocation():null;
                if(quick || target!=null)PacketDistributor.sendToServer(new Fishing.Land(target,quick));
                else{
                    retract();
                    state("shake","");
                }
            }
        }
    }
    private static boolean rodInput(){
        return active() || mc.player!=null && mc.player.isAlive() && !mc.player.isSpectator()
                && !ClientExhaustion.movementLocked(mc.player) && ClientShowcase.holdingRod(mc.player);
    }

    private static boolean mandatoryInspection() {
        return catchResult != null && CatchQuality.override(catchResult.stack(), 0) == CatchQuality.RADIANT;
    }

    private static void attackInput(int action){
        if(action==org.lwjgl.glfw.GLFW.GLFW_REPEAT)return;
        boolean held=action==org.lwjgl.glfw.GLFW.GLFW_PRESS;
        attackEdge(held);
        mc.options.keyAttack.setDown(held);
    }

    private static void retract(){
        if(!active())return;
        if(catchResult != null){
            if (phase == Phase.INSPECT && !mandatoryInspection()) endCatch(Util.getMillis());
            return;
        }
        if (phase==Phase.RETURN)return;
        state("retract","");
        MealNetwork.send(MealNetwork.Action.ROD_CANCEL,0);
    }

    public static boolean interceptKey(int key,int scan,int action){
        if(mc.screen!=null)return false;
        if(mc.options.keyAttack.matches(key,scan) && rodInput()){
            attackInput(action);
            return true;
        }
        if(!active())return false;
        if(key==org.lwjgl.glfw.GLFW.GLFW_KEY_ESCAPE || mc.options.keyJump.matches(key,scan)){
            if(action==1)retract();
            return action!=0;
        }
        // Let release events clear bindings already held before the cast.
        return action!=0;
    }
    static BlockHitResult aim(){
        var camera=mc.gameRenderer.getMainCamera();
        var pos=camera.getPosition();
        return mc.level.clip(new ClipContext(pos,pos.add(new Vec3(camera.getLookVector()).scale(22)),
                ClipContext.Block.COLLIDER,ClipContext.Fluid.SOURCE_ONLY,mc.player));
    }

    public static Vec3 cameraPosition(Camera camera,net.minecraft.world.entity.Entity viewer,float partial){
        if(!active() || viewer!=mc.player || !camera.isDetached())return null;
        Vec3 eye=viewer.getEyePosition(partial);
        if(phase==Phase.AIM){
            float weight=MealArt.smooth((Util.getMillis()-changed)/180f);
            return aimShoulder(camera,eye,weight);
        }
        if(point==null)return null;
        if (cinematicCatch()) {
            long now = Util.getMillis();
            float elapsed = now - caughtAt;
            boolean large = catchResult.display().embrace;
            float turn = MealArt.smooth((elapsed - 250) / (large ? 3180 : 2500));
            float weight = exitWeight(now);
            Vec3 forward = Vec3.directionFromRotation(0, facing);
            Vec3 aim = eye.add(forward.scale(.32)).add(0, large ? .11 : -.24, 0);
            Vec3 focus = eye.lerp(aim, weight * MealArt.smooth(elapsed / 680));
            float yaw = Mth.rotLerp(turn * weight, camera.getYRot(), facing + 173);
            float pitch = Mth.lerp(turn * weight, camera.getXRot(), large ? 5 : 4);
            double distance = Mth.lerp(turn * weight, Math.max(3, camera.getPosition().distanceTo(eye)), large ? 4.55 : 2.98);
            Vec3 orbit = focus.subtract(Vec3.directionFromRotation(pitch, yaw).scale(distance));
            return clearCameraPath(focus, camera.getPosition().lerp(orbit, weight * MealArt.smooth(elapsed / 430)));
        }
        Vec3 anchor=phase==Phase.REEL?reelSurface(partial):phase==Phase.RETURN&&lastBob!=null?lastBob:point;
        Vec3 midpoint=viewer.getPosition(partial).lerp(anchor,.5).add(0,2,0);
        float weight=MealArt.smooth((Util.getMillis()-landedAt)/300f);
        if(phase==Phase.RETURN)weight*=1-MealArt.smooth((Util.getMillis()-changed)/(float)RETURN_MS);
        Vec3 focus=clearCameraPath(eye,eye.lerp(midpoint,weight));
        Vec3 look=new Vec3(camera.getLookVector());
        double distance=Math.max(4,eye.distanceTo(anchor)*.85);
        Vec3 orbit=focus.subtract(look.scale(distance));
        Vec3 start=phase==Phase.WAIT && weight<1?aimShoulder(camera,eye,1):camera.getPosition();
        Vec3 desired=start.lerp(orbit,weight);
        return clearCameraPath(focus,desired);
    }

    private static Vec3 aimShoulder(Camera camera, Vec3 eye, float weight) {
        Vec3 side = new Vec3(camera.getLeftVector()).scale(-1.20 * weight);
        Vec3 focus = clearCameraPath(eye, eye.add(side));
        return clearCameraPath(focus, camera.getPosition().add(focus.subtract(eye)));
    }

    public static Vec3 catchCameraRotation(Camera camera, net.minecraft.world.entity.Entity viewer) {
        if (!cinematicCatch() || viewer != mc.player || !camera.isDetached()) return null;
        long now = Util.getMillis();
        boolean large = catchResult.display().embrace;
        float turn = MealArt.smooth((now - caughtAt - 250) / (large ? 3180f : 2500f)) * exitWeight(now);
        return new Vec3(Mth.rotLerp(turn, camera.getYRot(), facing + 173),
                Mth.lerp(turn, camera.getXRot(), large ? 5 : 4), 0);
    }

    static Vec3 clearCameraPath(Vec3 from,Vec3 to){
        Vec3 delta=to.subtract(from);
        double length=delta.length();
        if(length<1e-5)return from;
        double free=length;
        // Sweep the camera's near-plane footprint, including its corners at oblique walls.
        for(int corner=0;corner<8;corner++){
            Vec3 start=from.add((corner&1)==0?-.12:.12,(corner&2)==0?-.12:.12,(corner&4)==0?-.12:.12);
            var hit=mc.level.clip(new ClipContext(start,start.add(delta),ClipContext.Block.VISUAL,
                    ClipContext.Fluid.NONE,mc.player));
            if(hit.getType()!=HitResult.Type.MISS)free=Math.min(free,Math.max(0,start.distanceTo(hit.getLocation())-.05));
        }
        return from.add(delta.scale(free/length));
    }
    private static boolean wet(BlockHitResult h){
        return h.getType()==HitResult.Type.BLOCK && Fishing.castSurface(mc.player,h.getLocation())!=null;
    }

    static FishingAimRender.Target aimTarget(BlockHitResult hit) {
        if (!wet(hit)) return FishingAimRender.Target.BLOCK;
        return Fishing.target(mc.level, hit.getLocation()) == null
                ? FishingAimRender.Target.WATER : FishingAimRender.Target.FISH;
    }
    static void pose(PlayerModel<?> model, AbstractClientPlayer player, float amount){
        boolean local=player==mc.player;
        boolean right=local && cinematicCatch() || player.getMainArm()==HumanoidArm.RIGHT;
        var grip=right?model.rightArm:model.leftArm;
        var support=right?model.leftArm:model.rightArm;
        int sign=right?1:-1;
        float lift=local&&active()?1.05f:.8f;
        grip.xRot=Mth.lerp(amount,grip.xRot,-lift);grip.yRot=Mth.lerp(amount,grip.yRot,-.26f*sign);
        support.xRot=Mth.lerp(amount,support.xRot,-.18f);support.yRot=Mth.lerp(amount,support.yRot,.16f*sign);
        if(local&&phase==Phase.AIM){
            float pitch=aimPitch(player);
            grip.xRot+=.48f*pitch;
            grip.yRot=-1.05f*sign;
            support.xRot=-.1f+.19f*pitch;
        }
        if (local && point != null) {
            float settle = MealArt.smooth((Util.getMillis() - landedAt) / 280f);
            if (phase == Phase.RETURN) settle *= 1 - MealArt.smooth((Util.getMillis() - changed) / 380f);
            grip.xRot = Mth.lerp(settle, grip.xRot, -.82f);
            grip.yRot = Mth.lerp(settle, grip.yRot, -.43f * sign);
            grip.zRot = Mth.lerp(settle, grip.zRot, -.53f * sign);
        }
        if(local&&phase==Phase.REEL){
            applyPull(model,grip,support,pullPose(Util.getMillis()),sign);
        }
        if(local&&phase==Phase.RETURN){
            float ms=Util.getMillis()-changed;
            float pull=switch(outcome){
                case CAUGHT -> sample(ms,0,returnPull,115,-.50f,245,1.45f,450,1.28f,930,.28f,1500,0);
                case OVERLOAD,SLACK,MISSED ->
                        sample(ms,0,returnPull,115,1.31f,255,-.41f,440,.38f,690,0);
                case RETRACT -> sample(ms,0,0,220,.78f,650,.32f,1150,0);
            };
            applyPull(model,grip,support,pull,sign);
        }
        if(local && active()){
            model.jacket.copyFrom(model.body);
            model.rightPants.copyFrom(model.rightLeg);
            model.leftPants.copyFrom(model.leftLeg);
        }
        if (local && phase != Phase.INSPECT && landedAt != 0 && point != null) {
            long now = Util.getMillis();
            float contact = MealArt.smooth((now - landedAt - 210) / 240f);
            if (phase == Phase.RETURN) contact *= 1 - MealArt.smooth((now - changed) / 260f);
            if (contact > 0) {
                var handPose = new PoseStack();
                boolean slim = player.getSkin().model() == net.minecraft.client.resources.PlayerSkin.Model.SLIM;
                FishingRodRender.grip(handPose, grip, right, slim);
                handPose.scale(amount, amount, amount);
                var knob = FishingRodRender.crankGrip(handPose, right, crankAngle(now));
                var reach = knob.subtract(support.x / 16., support.y / 16., support.z / 16.);
                // The model has rigid arms, so allow the sleeve to shift at the shoulder on the widest arc.
                var shoulderShift = reach.normalize().scale(Math.clamp(reach.length() - .58, 0, .075) * 16 * contact);
                support.x += (float)shoulderShift.x;
                support.y += (float)shoulderShift.y;
                support.z += (float)shoulderShift.z;
                float pitch = (float)Math.atan2(reach.z, Math.hypot(reach.x, reach.y));
                float roll = (float)Math.atan2(-reach.x, reach.y);
                support.xRot = Mth.lerp(contact, support.xRot, pitch);
                support.yRot *= 1 - contact;
                support.zRot = Mth.lerp(contact, support.zRot, roll);
            }
        }
        if(local && active()){
            model.head.yRot=0;
            model.head.zRot=0;
            if(point!=null){
                Vec3 direction=(phase==Phase.REEL?reelSurface(1):point).subtract(mc.player.getEyePosition());
                model.head.xRot=(float)Math.clamp(Math.atan2(-direction.y,direction.horizontalDistance()),-.8,.95);
                float turn=(float)Math.toDegrees(Math.atan2(-direction.x,direction.z))-facing;
                model.head.yRot=Mth.clamp(Mth.wrapDegrees(turn)*Mth.DEG_TO_RAD,-.38f,.38f);
            }else model.head.xRot=phase==Phase.AIM?aimPitch(player):0;
        }
        if(local)model.head.yRot+=headShake(Util.getMillis());
        if (local && cinematicCatch()) {
            long now = Util.getMillis();
            float age = now - caughtAt;
            if (endingAt != 0) age = Mth.lerp(exitWeight(now), 0, age);
            FishingCatchVisual.pose(model, age, catchResult.display().embrace);
            model.jacket.copyFrom(model.body);
            model.rightPants.copyFrom(model.rightLeg);
            model.leftPants.copyFrom(model.leftLeg);
        }
        model.hat.copyFrom(model.head);
    }

    private static float aimPitch(AbstractClientPlayer player){
        return Mth.clamp(player.getViewXRot(mc.getTimer().getGameTimeDeltaPartialTick(false))*Mth.DEG_TO_RAD,-.8f,1.1f);
    }

    static float headShake(long now){
        long elapsed=now-shake;
        return elapsed>=0 && elapsed<540?(float)(.28*Math.sin(elapsed*.032)*(1-elapsed/540.)):0;
    }
    private static float crankAngle(long now) {
        if (landedAt == 0) return 0;
        long elapsed = Math.max(0, (phase == Phase.RETURN ? changed : now) - landedAt - 330);
        float release = phase == Phase.RETURN ? MealArt.smooth((now - changed) / 320f) : 0;
        return FishingRodRender.crankAngle(elapsed, release);
    }

    static void renderHeldRod(AbstractClientPlayer player, PlayerModel<?> model, PoseStack pose,
                              MultiBufferSource buffers, int light, float amount){
        if(amount<=0)return;
        boolean showcase = player == mc.player && cinematicCatch();
        boolean mainPass = player == mc.player && !IRIS_SHADOW_PASS.getAsBoolean();
        boolean right=showcase || player.getMainArm()==HumanoidArm.RIGHT;
        long now=Util.getMillis();
        if (showcase) {
            if (mainPass) catchContact = FishingCatchVisual.contacts(player, model, pose);
            if (catchResult.display().embrace) {
                amount *= 1 - MealArt.smooth((now - caughtAt - 1820) / 410f) * exitWeight(now);
                if (amount <= 0) return;
            }
        }
        boolean slim=player.getSkin().model()==net.minecraft.client.resources.PlayerSkin.Model.SLIM;
        pose.pushPose();
        FishingRodRender.grip(pose, right ? model.rightArm : model.leftArm, right, slim);
        boolean casting = player == mc.player && active() && (phase!=Phase.INSPECT || hasCatchTether(now));
        float angle = casting ? crankAngle(Util.getMillis()) : 0;
        int color = !casting ? FishingRodRender.CORD_COLOR
                : phase==Phase.REEL ? lineColor() : phase==Phase.RETURN && snapped() ? releaseColor : FishingRodRender.CORD_COLOR;
        Vec3 down=new Vec3(0,-1,0);
        var camera=mc.gameRenderer.getMainCamera().getPosition();
        Vec3 gripAt=camera.add(new Vec3(pose.last().pose().transformPosition(0,0,0,new Vector3f())));
        Vec3 force=point==null?down:(phase==Phase.REEL?reelSurface(mc.getTimer().getGameTimeDeltaPartialTick(false))
                :lastBob==null?point:lastBob).subtract(gripAt).normalize();
        Vec3 tip = FishingRodRender.held(pose,buffers,light,right,amount,angle,!casting,down,color,
                casting?rodLoad(now):0,force);
        if (casting && mainPass) renderedTip = camera.add(tip);
        pose.popPose();
    }
    private static void line(VertexConsumer v,PoseStack pose,Vec3 a,Vec3 b,int color){
        var n=b.subtract(a).normalize();var p=pose.last();
        for(var at:new Vec3[]{a,b})v.addVertex(p.pose(),(float)at.x,(float)at.y,(float)at.z)
                .setColor(color).setNormal(p,(float)n.x,(float)n.y,(float)n.z);
    }
    private static void ring(VertexConsumer v,PoseStack p,Vec3 c,double r,int color){
        for(int i=0;i<80;i++){
            double a=i*Math.PI/40,b=a+Math.PI/40;
            line(v,p,c.add(r*Math.cos(a),0,r*Math.sin(a)),c.add(r*Math.cos(b),0,r*Math.sin(b)),color);
        }
    }
    private static void world(RenderLevelStageEvent e){
        if(mc.player==null||e.getStage()!=RenderLevelStageEvent.Stage.AFTER_TRANSLUCENT_BLOCKS)return;
        // Iris also renders the translucent terrain layer from its light camera.
        if(!active() || IRIS_SHADOW_PASS.getAsBoolean())return;
        var pose=e.getPoseStack();
        Vec3 camera=e.getCamera().getPosition();
        pose.pushPose();pose.translate(-camera.x,-camera.y,-camera.z);
        long now=Util.getMillis();
        Vec3 tip = renderedTip;
        var contact = catchContact;
        renderedTip = null;
        catchContact = null;
        try {
            Vec3 bob = phase == Phase.INSPECT && !hasCatchTether(now)
                    ? catchOrigin : drawCast(pose, e, now, tip);
            if (catchResult != null) drawCatch(pose, WORLD_BUFFERS, now,
                    bob == null ? catchOrigin : bob, contact);
        } finally {
            WORLD_BUFFERS.endBatch();
            pose.popPose();
        }
    }

    private static Vec3 drawCast(PoseStack pose, RenderLevelStageEvent e, long now, Vec3 tip) {
        if(phase==Phase.AIM){
            var hit=aim();
            var target=aimTarget(hit);
            boolean water=target!=FishingAimRender.Target.BLOCK;
            var normal=water?Direction.UP:hit.getDirection();
            var pos=hit.getLocation().add(Vec3.atLowerCornerOf(normal.getNormal()).scale(.039));
            sampleTrail(water?pos:null,now);
            if(hit.getType()!=HitResult.Type.MISS){
                var ink=WORLD_BUFFERS.getBuffer(FishingRodRender.CORD);
                for(var t:trail)FishingAimRender.trace(ink,pose,t.p,1-(now-t.time)/(float)TRACE_MS);
                FishingAimRender.target(ink,pose,pos,normal,e.getCamera().getYRot(),e.getCamera().getXRot(),target);
                WORLD_BUFFERS.endBatch(FishingRodRender.CORD);
            }
        }
        if(tip==null)return null;
        float elapsed=now-changed;
        float partial=e.getPartialTick().getGameTimeDeltaPartialTick(false);
        Vec3 stowed=tip.add(0,-.21,0);
        Vec3 bob=stowed;
        double sag=.14;
        if(point!=null){
            Vec3 floating=point.add(.015*Math.cos(now*.004),.145+.028*Math.sin(now*.005),.015*Math.sin(now*.004));
            while(!taps.isEmpty() && now-taps.getFirst()>=460)taps.removeFirst();
            if((phase==Phase.WAIT || phase==Phase.BITE) && !taps.isEmpty()){
                double age=(now-taps.getLast())/230.;
                double dip=age<1?Math.sin(Math.PI*age):0;
                floating=floating.add(0,-dip*(phase==Phase.BITE?.18:.095),0);
                var ripples=WORLD_BUFFERS.getBuffer(RenderType.lines());
                for(long tap:taps){
                    float wave=(now-tap)/460f;
                    ring(ripples,pose,point.add(0,.018,0),.10+wave*.34,ToolWheel.color(0xbbe0f8ff,1-wave));
                }
                WORLD_BUFFERS.endBatch(RenderType.lines());
            }
            bob=switch(phase){
                case WAIT -> stowed.lerp(floating,MealArt.smooth(elapsed/FishSchoolTiming.CAST_FLIGHT_MS));
                case REEL -> reelFloat(elapsed,partial);
                case RETURN -> returnFloat(tip,stowed,floating,elapsed);
                case INSPECT -> catchAirMouth().add(0,.175,0).lerp(stowed,
                        MealArt.smooth((elapsed - 1850) / (FishingCatchVisual.GRIP_TETHER_END - 1850f)));
                default -> floating;
            };
            if(phase==Phase.REEL){
                var run=struggle();
                sag=.065*(1-rodLoad(now));
                updateWake(reelSurface(partial),now,run.kick());
            }
            if(phase==Phase.BITE){
                var v=WORLD_BUFFERS.getBuffer(RenderType.lines());
                for(int i=0;i<2;i++){
                    float ripple=((elapsed+i*245)%490)/490;
                    ring(v,pose,bob.with(Direction.Axis.Y,point.y+.018),.09+ripple*.31,
                            ToolWheel.color(0xbbe0f8ff,1-ripple));
                }
                WORLD_BUFFERS.endBatch(RenderType.lines());
            }
        }
        if(phase!=Phase.RETURN){lastTip=tip;lastBob=bob;}
        drawWake(pose,now);
        var cord = WORLD_BUFFERS.getBuffer(FishingRodRender.CORD);
        boolean broken=phase==Phase.RETURN && snapped() && point!=null && lastTip!=null && lastBob!=null;
        if(broken){
            float t=MealArt.smooth(elapsed/720);
            Vec3 cut=lastTip.lerp(lastBob,.57);
            Vec3 rodEnd=cut.lerp(stowed,t).add(0,.33*Math.sin(t*Math.PI),0);
            Vec3 waterEnd=cut.lerp(bob,MealArt.smooth(elapsed/525)).add(0,-.24*t,0);
            drawCord(cord,pose,tip,rodEnd,.30*(1-t),releaseColor);
            if(elapsed<760)drawCord(cord,pose,waterEnd,bob,.35*(1-t),releaseColor);
        }else{
            drawCord(cord,pose,tip,bob,sag,phase==Phase.REEL?lineColor():FishingRodRender.CORD_COLOR);
        }
        if(!broken || elapsed<760){
            pose.pushPose();
            pose.translate(bob.x,bob.y,bob.z);
            pose.mulPose(Axis.YP.rotation((float)(.10*Math.sin(now*.003))));
            if(phase==Phase.REEL){
                Vec3 toward=tip.subtract(bob).multiply(1,0,1).normalize();
                pose.mulPose(Axis.of(new Vector3f((float)toward.z,0,(float)-toward.x))
                        .rotation(.30f+.37f*struggle().kick()));
            }else pose.mulPose(Axis.ZP.rotation(broken?elapsed*.007f:(float)(.07*Math.sin(now*.005))));
            FishingRodRender.drawFloat(pose,WORLD_BUFFERS,LevelRenderer.getLightColor(mc.level,BlockPos.containing(bob)));
            pose.popPose();
        }
        if(phase==Phase.BITE||escapeWarning()){
            boolean warning=phase==Phase.REEL;
            var fish=warning?mc.level.getEntity(fishId):null;
            Vec3 mark=fish==null?bob:fish.getPosition(e.getPartialTick().getGameTimeDeltaPartialTick(false));
            double height=warning?.82+.05*Math.sin(now*.011):.65+.13*Math.sin(now*.024);
            pose.pushPose();
            pose.translate(mark.x,mark.y+height,mark.z);
            pose.mulPose(mc.getEntityRenderDispatcher().cameraOrientation());pose.scale(.014f,-.014f,.014f);
            var badgeType=RenderType.text(Xbgd.id("textures/gui/guide/"+(warning?"escape":"hook")+".png"));
            var m=pose.last().pose();var badge=WORLD_BUFFERS.getBuffer(badgeType);
            float[][] corners={{-16,-28,0,0},{-16,4,0,1},{16,4,1,1},{16,-28,1,0}};
            for(var q:corners)badge.addVertex(m,q[0],q[1],0).setColor(-1).setUv(q[2],q[3]).setLight(15728880);
            pose.popPose();
        }
        return bob;
    }

    private static void drawCatch(PoseStack pose, MultiBufferSource buffers, long now, Vec3 bob,
                                  FishingCatchVisual.Contact contact) {
        float elapsed = now - caughtAt;
        boolean embrace = catchResult.display().embrace;
        Vec3 mouth = bob.add(0, -.175, 0);
        float hold = 0;
        if (cinematicCatch()) {
            if (phase == Phase.INSPECT) {
                if (contact == null) return;
                mouth = catchAirMouth();
                hold = FishingCatchVisual.settle(elapsed, embrace);
                if (!embrace) {
                    mouth = mouth.lerp(FishingCatchVisual.jaw(contact, facing, elapsed), hold);
                    float grip = MealArt.smooth((elapsed - 1690) / 360) * exitWeight(now);
                    if (grip > 0) {
                        int light = LevelRenderer.getLightColor(mc.level, mc.player.blockPosition().above());
                        FishingCatchVisual.clamp(pose, buffers, light, contact, facing, elapsed, grip);
                    }
                }
            }
            if (endingAt != 0 && exitWeight(now) < .18f) return;
        }
        int light = LevelRenderer.getLightColor(mc.level, BlockPos.containing(mouth));
        FishingCatchVisual.fish(pose, buffers, light, catchResult.stack(), mouth, facing, elapsed, embrace, hold, contact);
    }

    private static Vec3 catchAirMouth() {
        return mc.player.getEyePosition().add(Vec3.directionFromRotation(0, facing).scale(.62)).add(0, .29, 0);
    }

    private static boolean hasCatchTether(long now) {
        return cinematicCatch() && !catchResult.display().embrace && now - caughtAt < FishingCatchVisual.GRIP_TETHER_END;
    }

    static int lineColor(){
        return FishingReel.lineColor(lineLoad,reelTick);
    }

    static boolean showsFishShadow(net.minecraft.world.entity.animal.AbstractFish fish){
        return fish instanceof SurfaceFish && fish.isAlive()
                && (((phase==Phase.REEL || phase==Phase.BITE) && fish.getId()==fishId)
                || fish.level().getFluidState(fish.blockPosition()).is(FluidTags.WATER));
    }

    private static Vec3 reelSurface(float partial){
        var fish=mc.level.getEntity(fishId);
        if(fish==null)return point;
        Vec3 body=fish.getPosition(partial);
        Vec3 mouth=fish instanceof net.minecraft.world.entity.animal.AbstractFish target
                ? body.add(Vec3.directionFromRotation(0,fish.getViewYRot(partial)).scale(Fishing.mouthReach(target)))
                : body;
        Vec3 at=mc.level.getFluidState(BlockPos.containing(mouth)).is(FluidTags.WATER)?mouth:body;
        var block=BlockPos.containing(at);
        var fluid=mc.level.getFluidState(block);
        if(mc.level.getFluidState(block.above()).is(FluidTags.WATER)){
            block=block.above();
            fluid=mc.level.getFluidState(block);
        }
        double y=fluid.is(FluidTags.WATER)?block.getY()+fluid.getHeight(mc.level,block):point.y;
        return at.with(Direction.Axis.Y,y);
    }

    private static Vec3 reelFloat(float elapsed,float partial){
        Vec3 surface=reelSurface(partial);
        Vec3 toward=mc.player.position().subtract(surface).multiply(1,0,1).normalize();
        var run=struggle();
        return surface.add(toward.scale(.08)).add(0,.123-.062*run.kick()+.015*Math.sin(elapsed*.05),0);
    }

    private static FishingStruggle.Run struggle(){
        double interpolation=Math.clamp(mc.level.getGameTime()-reelSyncTick,0,2)
                +mc.getTimer().getGameTimeDeltaPartialTick(false);
        return FishingStruggle.sample(reelProfile,FishingStruggle.surgeAge(reelTick+interpolation),tension,progress,down);
    }

    private static float rodLoad(long now){
        if(phase==Phase.RETURN){
            float ms=now-changed;
            return sample(ms,0,returnBend,105,returnBend*.24f,185,returnBend*-.22f,325,0);
        }
        if(phase!=Phase.REEL)return 0;
        var run=struggle();
        return (.12f+.72f*run.kick()+.16f*Math.abs(tension)/100)*MealArt.smooth((now-changed)/175f);
    }

    private static void updateWake(Vec3 at,long now,float kick){
        if(wakeSample==null){wakeSample=at;wakeTime=now;return;}
        Vec3 move=at.subtract(wakeSample).multiply(1,0,1);
        if(now-wakeTime<80 || move.horizontalDistanceSqr()<.0225)return;
        wake.addLast(new Wake(at,move.normalize(),now,kick));
        wakeSample=at;
        wakeTime=now;
    }

    private static void drawWake(PoseStack pose,long now){
        while(!wake.isEmpty() && now-wake.peekFirst().time>=WAKE_MS)wake.removeFirst();
        if(wake.isEmpty())return;
        var vertices=WORLD_BUFFERS.getBuffer(FishingRodRender.CORD);
        for(var trace:wake){
            double age=(now-trace.time)/(double)WAKE_MS;
            int foam=ToolWheel.color(0xbbedfaff,(float)((1-age)*(.48+.52*trace.kick)));
            double size=.10+.43*age;
            Vec3 sideways=new Vec3(-trace.heading.z,0,trace.heading.x);
            Vec3 center=trace.surface.add(0,.027,0);
            // Open arcs spread behind the fish and fade where the water was disturbed.
            for(int i=0;i<16;i++){
                double a=.42+i*.14,b=a+.14;
                Vec3 edgeA=trace.heading.scale(-Math.sin(a)).add(sideways.scale(Math.cos(a)*.83));
                Vec3 edgeB=trace.heading.scale(-Math.sin(b)).add(sideways.scale(Math.cos(b)*.83));
                Vec3 p=center.add(edgeA.scale(size)), q=center.add(edgeB.scale(size));
                if(!openWater(p) || !openWater(q))continue;
                FishingRodRender.effectVertex(vertices,pose.last(),p,foam,0,0);
                FishingRodRender.effectVertex(vertices,pose.last(),q,foam,0,1);
                FishingRodRender.effectVertex(vertices,pose.last(),q.add(edgeB.scale(.022)),foam,1,1);
                FishingRodRender.effectVertex(vertices,pose.last(),p.add(edgeA.scale(.022)),foam,1,0);
            }
        }
        WORLD_BUFFERS.endBatch(FishingRodRender.CORD);
    }

    private static boolean openWater(Vec3 surface){
        var block=BlockPos.containing(surface.add(0,-.12,0));
        return mc.level.getFluidState(block).is(FluidTags.WATER);
    }

    private static Vec3 returnFloat(Vec3 tip,Vec3 stowed,Vec3 floating,float elapsed){
        Vec3 start=lastBob!=null?lastBob:floating;
        if(snapped()){
            if(elapsed>=350 && !returnSplash){
                returnSplash=true;
                for(int i=0;i<9;i++)mc.level.addParticle(ParticleTypes.SPLASH,start.x,point.y,start.z,0,0,0);
            }
            double drop=Math.clamp(elapsed/380,0,1);
            return start.add(0,.34*Math.sin(drop*Math.PI)-.12*drop-.43*MealArt.smooth((elapsed-350)/410),0);
        }
        if(outcome==Return.CAUGHT){
            if (catchOrigin != null) start = catchOrigin;
            if (cinematicCatch()) {
                double flight = MealArt.smooth((elapsed - 115) / (FishingCatchVisual.LIFT - 115f));
                return start.lerp(catchAirMouth().add(0,.175,0), flight).add(0,1.38*Math.sin(Math.PI*flight),0);
            }
            double flight=MealArt.smooth((elapsed-115)/895);
            Vec3 catchPosition=tip.lerp(mc.player.getEyePosition(),.50).add(0,.12,0);
            return start.lerp(catchPosition,flight).add(0,1.65*Math.sin(Math.PI*flight),0)
                    .lerp(stowed,MealArt.smooth((elapsed-1060)/240));
        }
        double flight=MealArt.smooth(elapsed/920);
        return start.lerp(stowed,flight).add(0,.74*Math.sin(Math.PI*flight),0);
    }

    private static void drawCord(VertexConsumer cord,PoseStack pose,Vec3 start,Vec3 end,double sag,int color){
        Vec3 previous=start;
        for(int i=1;i<=20;i++){
            double fraction=i/20.;
            Vec3 next=start.lerp(end,fraction).add(0,-sag*Math.sin(Math.PI*fraction),0);
            FishingRodRender.cord(cord,pose,previous,next,.009,color);
            previous=next;
        }
    }

    private static float pullPose(long now){
        float elapsed=now-changed;
        float lift=sample(elapsed,0,0,95,-.23f,315,1.15f,490,.82f,700,.82f);
        float kick=struggle().kick();
        float counterPull=1.17f-.47f*kick;
        float held=Mth.lerp(MealArt.smooth((elapsed-490)/210),lift,counterPull);
        float release=.12f-.23f*kick;
        return Mth.lerp(pullWeight(now),release,held);
    }

    private static float pullWeight(long now){
        return Mth.lerp(MealArt.smooth((now-pullChanged)/(down?360f:290f)),pullFrom,down?1:0);
    }

    private static void applyPull(PlayerModel<?> model,net.minecraft.client.model.geom.ModelPart grip,
                                  net.minecraft.client.model.geom.ModelPart support,float amount,int sign){
        grip.xRot-=.76f*amount;
        grip.zRot+=.20f*amount*sign;
        support.xRot-=.47f*amount;
        model.body.xRot-=.21f*amount;
        model.rightLeg.xRot+=.14f*amount;
        model.leftLeg.xRot-=.22f*amount;
    }

    private static float sample(float elapsed,float... keys){
        for(int i=2;i<keys.length;i+=2){
            if(elapsed<=keys[i]){
                float t=MealArt.smooth((elapsed-keys[i-2])/(keys[i]-keys[i-2]));
                return Mth.lerp(t,keys[i-1],keys[i+1]);
            }
        }
        return keys[keys.length-1];
    }

}
