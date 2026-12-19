package xbgd;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Camera;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.LevelRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderHighlightEvent;
import net.neoforged.neoforge.client.event.RenderLevelStageEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.joml.Vector4f;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public final class ClientShovel {
    private static final int POP_TICKS = 24;
    private static final Map<Integer, MealNetwork.ShovelMotion> MOTIONS = new HashMap<>();
    private static final Map<Integer, MealNetwork.PlantingMotion> PLANTING = new HashMap<>();
    private static final List<MealNetwork.OreRevealed> REVEALS = new ArrayList<>();

    static void register(IEventBus modBus) {
        ClientPrecisionPlanting.register(modBus);
        GroundToolRender.register(modBus);
        var bus = NeoForge.EVENT_BUS;
        bus.addListener(ClientShovel::renderWorld);
        bus.addListener((RenderHighlightEvent.Block event) -> {
            var player = Minecraft.getInstance().player;
            if (player != null && ClientPrecisionPlanting.equipped(player) && ClientPrecisionPlanting.digging())
                event.setCanceled(true);
        });
        bus.addListener(ClientShovel::tick);
        bus.addListener(ClientShovel::movement);
        bus.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> reset());
    }

    private static void reset() {
        MOTIONS.clear();
        PLANTING.clear();
        REVEALS.clear();
        PrecisionHud.cropFocus(null);
    }

    public static boolean precisionCamera(Camera camera) {
        var player = Minecraft.getInstance().player;
        return player != null && camera.getEntity() == player && ClientPrecisionPlanting.posing(player)
                && (ClientPrecisionPlanting.mode() == ClientPrecisionPlanting.Mode.WATER || ClientPrecisionPlanting.digging());
    }

    public static boolean precisionHudOpen() {
        return ClientPrecisionPlanting.active() && Minecraft.getInstance().screen == null;
    }

    static void sync(MealNetwork.ShovelMotion motion) {
        MOTIONS.put(motion.player(), motion);
    }

    static void sync(MealNetwork.PlantingMotion motion) {
        PLANTING.put(motion.player(), motion);
    }

    private static float age(AbstractClientPlayer player, MealNetwork.PlantingMotion motion) {
        return (player.level().getGameTime() - motion.start()
                + Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false)) * (5 + motion.tier()) / 5f;
    }

    static ItemStack materialInHand(AbstractClientPlayer player) {
        var motion = PLANTING.get(player.getId());
        if (motion == null) return ClientPrecisionPlanting.posing(player)
                ? ClientPrecisionPlanting.seedInHand().stack() : ItemStack.EMPTY;
        var action = PrecisionPlanting.Action.of(motion.stack());
        float age = age(player, motion);
        if (action == PrecisionPlanting.Action.SOW && age >= coverStart()) return ItemStack.EMPTY;
        if (action == PrecisionPlanting.Action.WATER && age >= action.impact)
            return new ItemStack(net.minecraft.world.item.Items.BUCKET);
        return motion.stack();
    }

    static float materialTilt(AbstractClientPlayer player) {
        var motion = PLANTING.get(player.getId());
        if (motion == null) return 0;
        var action = PrecisionPlanting.Action.of(motion.stack());
        float age = age(player, motion);
        float impact = action == PrecisionPlanting.Action.SOW ? 9 : action.impact;
        float end = action == PrecisionPlanting.Action.SOW ? coverStart() : action.duration;
        return (action == PrecisionPlanting.Action.WATER ? 92 : 60)
                * MealArt.smooth(age / impact) * (1 - MealArt.smooth((age - impact) / (end - impact)));
    }

    static boolean watering(AbstractClientPlayer player) {
        var motion = PLANTING.get(player.getId());
        if (motion != null) return PrecisionPlanting.Action.of(motion.stack()) == PrecisionPlanting.Action.WATER;
        return ClientPrecisionPlanting.posing(player) && ClientPrecisionPlanting.mode() == ClientPrecisionPlanting.Mode.WATER;
    }

    static boolean bucketFull(AbstractClientPlayer player) {
        var motion = PLANTING.get(player.getId());
        if (motion != null) return age(player, motion) < PrecisionPlanting.Action.WATER.impact;
        return ClientPrecisionPlanting.visibleMaterials()[0] != null;
    }

    record WaterPose(float reach, float hold, float swing, float tip) {}

    static WaterPose waterPose(AbstractClientPlayer player) {
        var motion = PLANTING.get(player.getId());
        float t = motion == null ? 0 : age(player, motion);
        var action = PrecisionPlanting.Action.WATER;
        float back = action.duration - 5;
        float reach = MealArt.smooth(t / 5) * (1 - MealArt.smooth((t - back) / 5));
        float hold = MealArt.smooth(t - 4) * (1 - MealArt.smooth(t - back));
        float swing = MealArt.smooth((t - 5) / (action.impact - 5))
                * (1 - MealArt.smooth((t - action.impact - 2) / (back - action.impact - 2)));
        float tip = MealArt.smooth((t - action.impact + 3) / 3)
                * (1 - MealArt.smooth((t - action.impact - 1) / 4));
        return new WaterPose(reach, hold, swing, tip);
    }

    private static void poseWatering(AbstractClientPlayer player, PlayerModel<?> model) {
        boolean right = player.getMainArm() == HumanoidArm.RIGHT;
        var ladle = right ? model.leftArm : model.rightArm;
        var bucket = right ? model.rightArm : model.leftArm;
        float side = right ? 1 : -1;
        var frame = waterPose(player);
        float pour = frame.swing();
        float scoop = frame.reach() - pour;
        bucket.xRot = -.61f - .37f * scoop;
        bucket.yRot = side * (.24f - .47f * scoop);
        bucket.zRot = side * .32f * (1 - scoop);
        ladle.xRot = -.06f - 1.29f * scoop - 1.54f * pour;
        ladle.yRot = side * (.85f * scoop - .37f * pour);
        ladle.zRot = -side * .09f * (1 - frame.reach());
        model.rightSleeve.copyFrom(model.rightArm);
        model.leftSleeve.copyFrom(model.leftArm);
    }

    private static int coverStart() {
        return PrecisionPlanting.Action.SOW.impact - ShovelGround.FILL_HIT;
    }

    static void reveal(MealNetwork.OreRevealed reveal) {
        REVEALS.add(reveal);
    }

    private static void tick(ClientTickEvent.Post event) {
        var level = Minecraft.getInstance().level;
        if (level == null) {
            reset();
            return;
        }
        long time = level.getGameTime();
        MOTIONS.values().removeIf(m -> time - m.start() >= duration(m));
        PLANTING.values().removeIf(m -> time - m.start() >=
                MealBonuses.fasterWorkTicks(PrecisionPlanting.Action.of(m.stack()).duration, m.tier()));
        REVEALS.removeIf(r -> time - r.start() >= POP_TICKS);
    }

    private static int duration(MealNetwork.ShovelMotion motion) {
        return MealBonuses.fasterWorkTicks(motion.stroke().ticks, motion.tier());
    }

    static boolean active(AbstractClientPlayer player) {
        if (PLANTING.containsKey(player.getId())) return true;
        var motion = MOTIONS.get(player.getId());
        return motion != null && player.level().getGameTime() - motion.start() < duration(motion);
    }

    private static void movement(MovementInputUpdateEvent event) {
        if (!(event.getEntity() instanceof AbstractClientPlayer player) || !active(player)) return;
        var input = event.getInput();
        input.forwardImpulse = input.leftImpulse = 0;
        input.up = input.down = input.left = input.right = input.jumping = false;
        player.setSprinting(false);
    }

    record Pose(float lift, float strike, float recover, boolean fill) {}

    static Pose sample(AbstractClientPlayer player, float partial) {
        var motion = MOTIONS.get(player.getId());
        var planting = PLANTING.get(player.getId());
        if (planting != null && PrecisionPlanting.Action.of(planting.stack()) == PrecisionPlanting.Action.SOW
                && age(player, planting) >= coverStart()) {
            long start = planting.start() + MealBonuses.fasterWorkTicks(coverStart(), planting.tier());
            return sampleStroke(player.level().getGameTime() - start + partial, true, planting.tier());
        }
        if (motion == null) return new Pose(0, 0, 0, false);
        float age = player.level().getGameTime() - motion.start() + partial;
        if (motion.stroke().changesGround())
            return sampleStroke(age, motion.stroke() == ShovelGround.Stroke.FILL, motion.tier());
        float hit = motion.stroke().hit;
        boolean bounce = motion.stroke() == ShovelGround.Stroke.BOUNCE;
        float lift = MealArt.smooth(age / 3) * (1 - MealArt.smooth((age - 3) / (hit - 3)));
        float strike = MealArt.smooth((age - 3) / (hit - 3)) * (1 - MealArt.smooth((age - hit) / (bounce ? 3 : 5)));
        float follow = MealArt.smooth((age - hit) / (bounce ? 3 : 5))
                * (1 - MealArt.smooth((age - (bounce ? 11 : 18)) / (bounce ? 8 : 10)));
        return new Pose(lift, strike, follow, false);
    }

    private static Pose sampleStroke(float age, boolean fill, int tier) {
        float hit = MealBonuses.fasterWorkTicks(fill ? ShovelGround.FILL_HIT : ShovelGround.DIG_HIT, tier);
        float end = MealBonuses.fasterWorkTicks(fill ? ShovelGround.FILL_TICKS : ShovelGround.DIG_TICKS, tier);
        float lift = MealArt.smooth(age / (hit * .52f)) * (1 - MealArt.smooth((age - hit * .52f) / (hit * .48f)));
        float strike = MealArt.smooth((age - hit * .56f) / (hit * .44f)) * (1 - MealArt.smooth((age - hit) / (end - hit)));
        float recover = MealArt.smooth((age - hit) / 4) * (1 - MealArt.smooth((age - hit - 4) / (end - hit - 4)));
        return new Pose(lift, strike, recover, fill);
    }

    public static boolean reacting(AbstractClientPlayer player) {
        var motion = MOTIONS.get(player.getId());
        return motion != null && !motion.stroke().changesGround();
    }

    // Hinge the upper body about the hips. The hands drive both ends of the shaft.
    private static void reaction(AbstractClientPlayer player, PlayerModel<?> model) {
        var p = sample(player, Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false));
        boolean bounce = bouncing(player);
        float up = p.lift(), down = p.strike(), follow = p.recover();
        float kick = bounce ? 0 : follow;
        float recoil = bounce ? follow : 0;
        float bend = -.12f * up + 1.23f * down + 1.12f * kick - .46f * recoil;
        float z = (float) Math.sin(bend), drop = 1 - (float) Math.cos(bend);
        model.body.y += 12 * drop;
        model.body.z -= 12 * z;
        model.body.xRot += bend;
        model.head.y += 12 * drop;
        model.head.z -= 12 * z;
        model.head.xRot += .45f * bend;
        boolean right = ClientPrecisionPlanting.posing(player) || player.getMainArm() == HumanoidArm.RIGHT;
        float side = right ? 1 : -1;
        var grip = right ? model.rightArm : model.leftArm;
        var brace = right ? model.leftArm : model.rightArm;
        grip.y += 10 * drop;
        brace.y += 10 * drop;
        grip.z -= 10 * z;
        brace.z -= 10 * z;
        // The two palms stay a fixed distance apart. Project their midpoint onto
        // the intersection circle of the two arm reaches, as for the mining pick.
        var shaft = new Vector3f(side * (.66f - .20f * down - .06f * kick - .09f * recoil - .12f * up),
                -.68f + 1.57f * down - .10f * kick - .13f * recoil - .15f * up,
                -.33f + .31f * down + .23f * kick + .18f * recoil).normalize(5.65f);
        var offset = new Vector3f(side * 5, 0, 0).sub(shaft);
        var reach = new Vector3f(side * (1.32f * kick + .53f * recoil + .23f * up),
                .43f - .54f * up + .55f * down + .22f * kick - .72f * recoil,
                -1 + .31f * down + .26f * kick);
        float radiusSq = offset.lengthSquared();
        reach.fma(-reach.dot(offset) / radiusSq, offset).normalize((float)Math.sqrt(85 - radiusSq));
        aimPalm(grip, new Vector3f(reach).add(offset), side);
        aimPalm(brace, reach.sub(offset), -side);
        var leg = right ? model.leftLeg : model.rightLeg;
        leg.xRot += 1.31f * kick + .56f * recoil;
        leg.zRot -= side * .17f * kick;
        model.leftPants.copyFrom(model.leftLeg);
        model.rightPants.copyFrom(model.rightLeg);
        model.jacket.copyFrom(model.body);
        model.hat.copyFrom(model.head);
        model.leftSleeve.copyFrom(model.leftArm);
        model.rightSleeve.copyFrom(model.rightArm);
    }

    private static void aimPalm(ModelPart arm, Vector3f target, float side) {
        var angles = new Quaternionf().rotationTo(new Vector3f(-side * .72f, 9.04f, -1.68f), target)
                .getEulerAnglesZYX(new Vector3f());
        arm.setRotation(angles.x, angles.y, angles.z);
    }

    static void pose(AbstractClientPlayer player, PlayerModel<?> model, float amount) {
        if (posePrecision(player, model)) return;
        var p = sample(player, Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false));
        boolean right = player.getMainArm() == HumanoidArm.RIGHT;
        var grip = right ? model.rightArm : model.leftArm;
        var brace = right ? model.leftArm : model.rightArm;
        float side = right ? 1 : -1;
        grip.xRot = (-.82f - (p.fill() ? .57f : 1.46f) * p.lift() + .93f * p.strike()
                - (p.fill() ? .34f : .79f) * p.recover()) * amount;
        grip.yRot = side * (-.24f - .47f * p.lift() + .24f * p.strike() + (p.fill() ? .55f : .14f) * p.recover());
        grip.zRot = side * (.14f + .27f * p.lift());
        brace.xRot = (-.34f - .56f * p.lift() + .44f * p.strike()) * amount;
        brace.yRot = side * (.17f + .36f * p.lift() + .14f * p.strike());
        model.body.xRot += (.57f * p.strike() + (p.fill() ? .24f : .08f) * p.recover()) * amount;
        model.head.xRot += .27f * p.strike() * amount;
        model.jacket.copyFrom(model.body);
        model.hat.copyFrom(model.head);
    }

    public static boolean posePrecision(AbstractClientPlayer player, PlayerModel<?> model) {
        if (GroundToolRender.renderingViewHand()) {
            model.rightArm.setRotation(0, 0, 0);
            model.leftArm.setRotation(0, 0, 0);
            return true;
        }
        if (reacting(player)) {
            reaction(player, model);
            return true;
        }
        if (!ClientPrecisionPlanting.posing(player) && !PLANTING.containsKey(player.getId())
                && !player.getMainHandItem().is(Xbgd.SHOVEL.get())) return false;
        if (watering(player)) {
            poseWatering(player, model);
            return true;
        }
        if (!materialInHand(player).isEmpty()) {
            var seed = ClientPrecisionPlanting.seedInHand();
            boolean working = PLANTING.containsKey(player.getId());
            float bend = materialTilt(player) / 92f;
            boolean mainRight = player.getMainArm() == HumanoidArm.RIGHT;
            var hand = mainRight ? model.rightArm : model.leftArm;
            var idle = mainRight ? model.leftArm : model.rightArm;
            int side = mainRight ? 1 : -1;
            hand.xRot = -.38f - .58f * (working ? 1 : seed.raised()) - .40f * bend;
            hand.yRot = (-.14f - .22f * bend) * side;
            hand.zRot = (.20f + .30f * bend) * side;
            idle.xRot = idle.xRot * .45f - .62f * bend;
            idle.yRot = 0;
            idle.zRot = -.08f * side;
            model.leftSleeve.copyFrom(model.leftArm);
            model.rightSleeve.copyFrom(model.rightArm);
            model.body.xRot += .25f * bend;
            model.head.xRot += .18f * bend;
            model.jacket.copyFrom(model.body);
            model.hat.copyFrom(model.head);
            return true;
        }
        var p = sample(player, Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false));
        float lift = p.lift(), strike = p.strike(), recover = p.recover();
        var right = model.rightArm;
        right.xRot = -.50f - (p.fill() ? .32f : .98f) * lift + .44f * strike - .26f * recover;
        right.yRot = -.10f + (p.fill() ? .34f * strike - .14f * recover : -.21f * lift);
        right.zRot = -.20f;
        var left = model.leftArm;
        left.xRot = -1.48f - (p.fill() ? .24f : .68f) * lift + 1.40f * strike - (p.fill() ? .15f : .46f) * recover;
        left.yRot = .13f + (p.fill() ? .34f * strike - .14f * recover : -.08f * lift);
        left.zRot = .24f + (p.fill() ? .19f * strike : 0);
        model.body.xRot += (p.fill() ? .28f : .41f) * strike + .11f * recover;
        if (p.fill()) model.body.yRot += .20f * strike - .13f * recover;
        model.head.xRot += .20f * strike;
        model.jacket.copyFrom(model.body);
        model.hat.copyFrom(model.head);
        model.leftSleeve.copyFrom(left);
        model.rightSleeve.copyFrom(right);
        return true;
    }

    public static boolean renderPrecision(AbstractClientPlayer player, PlayerRenderer renderer, PoseStack pose,
                                          MultiBufferSource buffers, int light) {
        if (!reacting(player) && !ClientPrecisionPlanting.posing(player) && !PLANTING.containsKey(player.getId())
                && !player.getMainHandItem().is(Xbgd.SHOVEL.get())) return false;
        GroundToolRender.thirdPerson(player, renderer.getModel(), new ItemStack(Xbgd.SHOVEL.get()),
                1, pose, buffers, light);
        return true;
    }

    static boolean bouncing(AbstractClientPlayer player) {
        var motion = MOTIONS.get(player.getId());
        return motion != null && motion.stroke() == ShovelGround.Stroke.BOUNCE;
    }

    private static void renderWorld(RenderLevelStageEvent event) {
        if (event.getStage() != RenderLevelStageEvent.Stage.AFTER_ENTITIES) return;
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.level == null) return;
        var camera = event.getCamera().getPosition();
        var pose = event.getPoseStack();
        var buffers = mc.renderBuffers().bufferSource();
        PrecisionHud.cropFocus(null);
        if (mc.screen == null && !mc.options.hideGui && precisionCamera(event.getCamera())) {
            var hit = PrecisionPlanting.hit(mc.player);
            var target = ClientPrecisionPlanting.digging() ? shovelTarget(mc.player)
                    : hit.getType() == HitResult.Type.BLOCK ? hit.getBlockPos() : null;
            if (target != null) updateCropFocus(event, mc.player, target);
        }
        if (mc.screen == null && !mc.options.hideGui && ClientPrecisionPlanting.equipped(mc.player)
                && !ClientFishing.active()) {
            boolean dig = ClientPrecisionPlanting.digging();
            var material = dig ? null : ClientPrecisionPlanting.selected();
            var plots = dig ? List.<PrecisionPlanting.Plot>of() : material == null ? List.<PrecisionPlanting.Plot>of()
                    : ClientPrecisionPlanting.mode() == ClientPrecisionPlanting.Mode.SEED
                    ? PrecisionPlanting.plots(mc.player, PrecisionPlanting.hit(mc.player), material.stack())
                    : plantingTarget(mc.player);
            var type = RenderType.lines();
            boolean drawn = false;
            if (dig) {
                var aim = currentAim(mc.player);
                var target = aim.pos();
                if (aim.stroke() == ShovelGround.Stroke.BOUNCE) {
                    var shape = mc.level.getBlockState(target).getCollisionShape(mc.level, target);
                    if (!shape.isEmpty()) renderDigTarget(pose, buffers, target, camera,
                            shape.max(net.minecraft.core.Direction.Axis.Y) + .029, 0xFF495D);
                } else if (aim.stroke().changesGround()) {
                    double height = mc.level.getBlockState(target.below()).is(Blocks.FARMLAND) ? -.034 : .029;
                    renderDigTarget(pose, buffers, target, camera, height, 0x85FF57);
                }
            }
            for (var plot : plots) {
                boolean tree = material != null && material.stack().getItem() instanceof net.minecraft.world.item.BlockItem block
                        && block.getBlock() instanceof OrchardTree;
                if (!plot.valid() || !tree && !PrecisionPlanting.showCultivatedPlot(mc.level, plot)) continue;
                var target = plot.surface();
                double y = target.getY() + .03;
                if (mc.level.getBlockState(target.below()).is(Blocks.FARMLAND)) y -= 1 / 16d;
                var bounds = new AABB(target.getX() + .04, y, target.getZ() + .04,
                        target.getX() + .96, y + .002, target.getZ() + .96).move(camera.scale(-1));
                LevelRenderer.renderLineBox(pose, buffers.getBuffer(type), bounds,
                        plot.valid() ? .54f : 1, plot.valid() ? 1 : .22f, .26f, 1);
                drawn = true;
            }
            if (drawn) buffers.endBatch(type);
        }
        float partial = mc.getTimer().getGameTimeDeltaPartialTick(false);
        for (var reveal : REVEALS) {
            float age = mc.level.getGameTime() - reveal.start() + partial;
            if (age < 0 || age >= POP_TICKS) continue;
            float takeoff = MealArt.smooth(age / 8);
            float fade = 1 - MealArt.smooth((age - 15) / 9);
            var pos = Vec3.atBottomCenterOf(reveal.pos()).subtract(camera);
            pose.pushPose();
            pose.translate(pos.x, pos.y + .16 + 1.03 * takeoff - .16 * (1 - fade), pos.z);
            pose.mulPose(Axis.YP.rotationDegrees(age * 13));
            pose.mulPose(Axis.ZP.rotationDegrees(16));
            float size = (.32f + .35f * takeoff) * fade;
            pose.scale(size, size, size);
            mc.getItemRenderer().renderStatic(new ItemStack(Xbgd.METEOR_ORE.get()), ItemDisplayContext.FIXED,
                    LevelRenderer.getLightColor(mc.level, reveal.pos()), OverlayTexture.NO_OVERLAY, pose, buffers,
                    mc.level, 0);
            pose.popPose();
        }
        if (!REVEALS.isEmpty()) buffers.endBatch();
    }

    private static void updateCropFocus(RenderLevelStageEvent event, AbstractClientPlayer player, BlockPos pos) {
        var level = player.level();
        if (level.getBlockState(pos).is(Blocks.FARMLAND)) pos = pos.above();
        var state = level.getBlockState(pos);
        if (!(state.getBlock() instanceof SeasonCrop crop) || state.getValue(SeasonCrop.WILD)
                || !(level.getBlockEntity(pos) instanceof SeasonCrop.Plot plot)) return;
        var anchor = Vec3.atBottomCenterOf(pos).add(0, .55, 0).subtract(event.getCamera().getPosition());
        var projected = new Vector4f((float) anchor.x, (float) anchor.y, (float) anchor.z, 1)
                .mul(event.getModelViewMatrix()).mul(event.getProjectionMatrix());
        if (projected.w <= 0) return;
        float x = projected.x / projected.w, y = projected.y / projected.w;
        if (Math.abs(x) >= 1 || Math.abs(y) >= 1) return;
        boolean ripe = SeasonCrop.ripe(state);
        boolean wilted = state.getValue(SeasonCrop.STAGE) == SeasonCrop.WITHERED;
        var name = PrecisionHud.cropName(crop, state.getValue(SeasonCrop.STAGE));
        PrecisionHud.cropFocus(new PrecisionHud.CropFocus((x + 1) / 2, (1 - y) / 2,
                name, wilted ? -1 : plot.daysRemaining(), ripe, plot.currentHarvest(), wilted ? 0 : crop.harvests()));
    }

    private static ShovelGround.Aim currentAim(AbstractClientPlayer player) {
        var motion = MOTIONS.get(player.getId());
        return motion == null ? ShovelGround.aim(player) : new ShovelGround.Aim(motion.target(), motion.stroke());
    }

    static BlockPos shovelTarget(AbstractClientPlayer player) {
        var aim = currentAim(player);
        return aim.stroke().changesGround() ? aim.pos() : null;
    }

    private static void renderDigTarget(PoseStack pose, MultiBufferSource.BufferSource buffers, BlockPos pos,
                                        Vec3 camera, double height, int color) {
        var type = FishingRodRender.CORD;
        var vertices = buffers.getBuffer(type);
        var center = Vec3.atBottomCenterOf(pos).subtract(camera).add(0, height, 0);
        int solid = 0xDE000000 | color;
        var transform = pose.last();
        // Concentric strips give the ground marker a soft edge without requiring bloom.
        for (int segment = 0; segment < 24; segment++) {
            double offset = .07;
            targetStrip(vertices, transform, center, segment, -offset, -.022, color, solid);
            targetStrip(vertices, transform, center, segment, -.022, .022, solid, solid);
            targetStrip(vertices, transform, center, segment, .022, offset, solid, color);
        }
        buffers.endBatch(type);
    }

    private static void targetStrip(VertexConsumer vertices, PoseStack.Pose pose, Vec3 center, int segment,
                                    double inner, double outer, int inside, int outside) {
        FishingRodRender.effectVertex(vertices, pose, targetPoint(center, segment, inner), inside, .5f, .5f);
        FishingRodRender.effectVertex(vertices, pose, targetPoint(center, segment + 1, inner), inside, .5f, .5f);
        FishingRodRender.effectVertex(vertices, pose, targetPoint(center, segment + 1, outer), outside, .5f, .5f);
        FishingRodRender.effectVertex(vertices, pose, targetPoint(center, segment, outer), outside, .5f, .5f);
    }

    private static Vec3 targetPoint(Vec3 center, int index, double offset) {
        int corner = (index % 24) / 6;
        double angle = (corner + (index % 6) / 5d) * Math.PI / 2;
        double x = corner == 0 || corner == 3 ? .31 : -.31;
        double z = corner <= 1 ? .31 : -.31;
        return center.add(x + Math.cos(angle) * (.14 + offset), 0, z + Math.sin(angle) * (.14 + offset));
    }

    private static List<PrecisionPlanting.Plot> plantingTarget(AbstractClientPlayer player) {
        var material = ClientPrecisionPlanting.selected();
        return material == null ? List.of() : PrecisionPlanting.preview(player, material.stack());
    }
}
