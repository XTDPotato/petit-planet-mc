package xbgd;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemDisplayContext;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.neoforged.neoforge.common.NeoForge;

import java.util.HashMap;
import java.util.Map;

public final class ClientShowcase {
    private static final int DRAW_PHASE = 0;
    private static final int STOW_PHASE = 1;
    private static final int EAT_PHASE = 2;
    private static final Map<Integer, MealNetwork.ShowcaseMotion> displays = new HashMap<>();
    private static long eatRequestAt = -1;

    static void register(IEventBus bus) {
        NeoForge.EVENT_BUS.addListener(ClientShowcase::firstPerson);
        NeoForge.EVENT_BUS.addListener(ClientShowcase::input);
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> {
            displays.clear();
            eatRequestAt = -1;
        });
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post event) -> {
            var level = Minecraft.getInstance().level;
            if (level != null) displays.values().removeIf(display -> level.getEntity(display.playerId()) == null
                    || display.phase() == STOW_PHASE && level.getGameTime() >= display.start() + Showcase.STOW_TICKS
                    || display.phase() == EAT_PHASE && level.getGameTime() >= display.start() + Showcase.EAT_TICKS);
            if (eatRequestAt >= 0 && net.minecraft.Util.getMillis() - eatRequestAt > 1000) eatRequestAt = -1;
        });
        bus.addListener((RegisterGuiLayersEvent event) ->
                event.registerAboveAll(Xbgd.id("held_food_hint"), (gui, delta) -> renderHeldHud(gui)));
        bus.addListener((RegisterGuiLayersEvent event) -> event.registerAboveAll(Xbgd.id("showcase_hint"), (gui, delta) -> {
            var mc = Minecraft.getInstance();
            if (mc.player != null && mc.screen == null && !mc.options.hideGui && visible(mc.player)
                    && displays.get(mc.player.getId()).item().is(Xbgd.SPECIMEN.get())) {
                var hint = Component.translatable("screen.xbgd.put_away");
                int center = gui.guiWidth() / 2;
                int y = gui.guiHeight() - 56;
                int width = mc.font.width(hint) + 12;
                MealArt.roundedPanel(gui, center - width / 2, y, width, 15, 5, MealArt.DARK);
                gui.drawString(mc.font, hint, center - mc.font.width(hint) / 2, y + 4, MealArt.LIGHT, false);
            }
        }));
    }

    static void sync(MealNetwork.ShowcaseMotion display) {
        displays.put(display.playerId(), display);
    }

    public static boolean visible(AbstractClientPlayer player) {
        return !ClientParcels.active(player) && displays.containsKey(player.getId()) && player.isAlive()
                && !player.isSpectator() && !player.isSwimming() && !player.isFallFlying();
    }

    private static float raised(AbstractClientPlayer player, float partial) {
        var display = displays.get(player.getId());
        float elapsed = player.level().getGameTime() - display.start() + partial;
        return display.phase() == STOW_PHASE ? 1 - MealArt.smooth(elapsed / Showcase.STOW_TICKS)
                : display.phase() == EAT_PHASE ? 1 : MealArt.springIn(elapsed / Showcase.DRAW_TICKS);
    }

    private static void input(InputEvent.InteractionKeyMappingTriggered event) {
        var player = Minecraft.getInstance().player;
        if (player == null || !visible(player) || (!event.isUseItem() && !event.isAttack())) return;
        event.setSwingHand(false);
        event.setCanceled(true);
        if (event.isUseItem() && displays.get(player.getId()).phase() == DRAW_PHASE) {
            MealNetwork.send(MealNetwork.Action.STOW_SHOWCASE, 0);
        } else if (event.isAttack() && holdingCrop(player)
                && (eatRequestAt < 0 || net.minecraft.Util.getMillis() - eatRequestAt > 450)) {
            eatRequestAt = net.minecraft.Util.getMillis();
            MealNetwork.send(MealNetwork.Action.EAT_HELD, displays.get(player.getId()).slot());
        }
    }

    public static void posePlayer(AbstractClientPlayer player, PlayerModel<?> model) {
        float amount = raised(player, Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false));
        var display = displays.get(player.getId());
        boolean crop = Showcase.isCrop(display.item());
        float elapsed = player.level().getGameTime() - display.start()
                + Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false);
        float eat = display.phase() == EAT_PHASE
                ? MealArt.smooth(elapsed / 4f) * (1 - MealArt.smooth((elapsed - 5f) / 7f)) : 0;
        if (display.item().is(Xbgd.SPECIMEN.get())) {
            boolean right = player.getMainArm() == HumanoidArm.RIGHT;
            var arm = right ? model.rightArm : model.leftArm;
            arm.xRot = -1.24f * amount;
            arm.yRot = (right ? 0.1f : -0.1f) * amount;
            arm.zRot = (right ? 0.16f : -0.16f) * amount;
        } else if (crop) {
            var arm = model.rightArm;
            arm.xRot = (-1.12f - 1.22f * eat) * amount;
            arm.yRot = (-0.16f - 0.34f * eat) * amount;
            arm.zRot = 0.13f * amount;
            model.leftArm.xRot = 0.02f;
            model.leftArm.yRot = 0;
            model.leftArm.zRot = -0.03f;
        } else {
            model.rightArm.xRot = -1.06f * amount - 0.48f * eat;
            model.leftArm.xRot = -1.06f * amount - 0.48f * eat;
            model.rightArm.yRot = -0.22f * amount;
            model.leftArm.yRot = 0.22f * amount;
            model.rightArm.zRot = 0.11f * amount;
            model.leftArm.zRot = -0.11f * amount;
        }
        model.leftSleeve.copyFrom(model.leftArm);
        model.rightSleeve.copyFrom(model.rightArm);
    }

    public static void thirdPerson(AbstractClientPlayer player, PoseStack pose, MultiBufferSource buffers, int light, float partial) {
        var mc = Minecraft.getInstance();
        if (!(mc.getEntityRenderDispatcher().getRenderer(player) instanceof PlayerRenderer renderer)) return;
        float amount = raised(player, partial);
        var display = displays.get(player.getId());
        boolean crop = Showcase.isCrop(display.item());
        pose.pushPose();
        if (display.item().is(Xbgd.SPECIMEN.get())) {
            boolean right = player.getMainArm() == HumanoidArm.RIGHT;
            renderer.getModel().translateToHand(player.getMainArm(), pose);
            pose.mulPose(Axis.XP.rotationDegrees(-90));
            pose.mulPose(Axis.YP.rotationDegrees(180));
            pose.translate((right ? 1 : -1) / 16f, 0.01f, -0.585f);
            renderItem(player, right ? ItemDisplayContext.THIRD_PERSON_RIGHT_HAND : ItemDisplayContext.THIRD_PERSON_LEFT_HAND, amount, pose, buffers, light);
        } else {
            var transform = new PoseStack();
            renderer.getModel().translateToHand(HumanoidArm.RIGHT, transform);
            var grip = transform.last().pose().transformPosition(0, 0.59f, 0, new org.joml.Vector3f());
            pose.translate(crop ? grip.x : 0, grip.y - 0.15 * amount, grip.z);
            pose.mulPose(Axis.XP.rotationDegrees(180));
            pose.scale(0.63f, 0.63f, 0.63f);
            renderItem(player, ItemDisplayContext.NONE, amount, pose, buffers, light);
        }
        pose.popPose();
    }

    private static void firstPerson(RenderHandEvent event) {
        var mc = Minecraft.getInstance();
        var player = mc.player;
        if (player == null || !visible(player) || player.isInvisible()) return;
        event.setCanceled(true);
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        if (!(mc.getEntityRenderDispatcher().getRenderer(player) instanceof PlayerRenderer renderer)) return;
        var display = displays.get(player.getId());
        boolean crop = Showcase.isCrop(display.item());
        float amount = raised(player, event.getPartialTick());
        float elapsed = player.level().getGameTime() - display.start() + event.getPartialTick();
        float eat = display.phase() == EAT_PHASE
                ? MealArt.smooth(elapsed / 4f) * (1 - MealArt.smooth((elapsed - 5f) / 7f)) : 0;
        var pose = event.getPoseStack();
        var buffers = event.getMultiBufferSource();
        int light = event.getPackedLight();
        pose.pushPose();
        if (display.item().is(Xbgd.SPECIMEN.get())) {
            boolean right = player.getMainArm() == HumanoidArm.RIGHT;
            int side = right ? 1 : -1;
            pose.translate(side * (0.45 - 0.1 * amount), -0.79 + 0.34 * amount, -0.85);
            pose.pushPose();
            pose.mulPose(Axis.XP.rotationDegrees(-83));
            pose.mulPose(Axis.ZP.rotationDegrees(side * 14));
            if (right) renderer.renderRightHand(pose, buffers, light, player);
            else renderer.renderLeftHand(pose, buffers, light, player);
            pose.popPose();
            pose.translate(-0.08 * side, 0.12, -0.11);
            renderItem(player, right ? ItemDisplayContext.FIRST_PERSON_RIGHT_HAND : ItemDisplayContext.FIRST_PERSON_LEFT_HAND, amount, pose, buffers, light);
            pose.popPose();
            return;
        }
        pose.translate(-0.30 * eat, -0.36 * (1 - amount) + 0.40 * eat, 0.30 * eat);
        if (crop) {
            pose.pushPose();
            pose.translate(0.43, -0.73 + 0.1 * amount, -0.81);
            pose.mulPose(Axis.XP.rotationDegrees(-78 - 46 * eat));
            renderer.renderRightHand(pose, buffers, light, player);
            pose.popPose();
        } else {
            pose.pushPose();
            pose.translate(-0.26, -0.72 + 0.16 * amount, -0.82);
            pose.mulPose(Axis.XP.rotationDegrees(-82));
            pose.mulPose(Axis.ZP.rotationDegrees(-10));
            renderer.renderLeftHand(pose, buffers, light, player);
            pose.popPose();
            pose.pushPose();
            pose.translate(0.26, -0.72 + 0.16 * amount, -0.82);
            pose.mulPose(Axis.XP.rotationDegrees(-82));
            pose.mulPose(Axis.ZP.rotationDegrees(10));
            renderer.renderRightHand(pose, buffers, light, player);
            pose.popPose();
        }
        pose.translate(crop ? 0.34 : 0, -0.43 + 0.10 * amount, -0.68);
        pose.mulPose(Axis.XP.rotationDegrees(12));
        pose.scale(0.70f, 0.70f, 0.70f);
        renderItem(player, ItemDisplayContext.NONE, amount, pose, buffers, light);
        pose.popPose();
    }

    private static void renderItem(AbstractClientPlayer player, ItemDisplayContext context, float amount,
                                   PoseStack pose, MultiBufferSource buffers, int light) {
        if (amount <= 0) return;
        var mc = Minecraft.getInstance();
        var item = displays.get(player.getId()).item();
        var motion = displays.get(player.getId());
        if (motion.phase() == EAT_PHASE) {
            float age = player.level().getGameTime() - motion.start()
                    + mc.getTimer().getGameTimeDeltaPartialTick(false);
            amount *= 1 - MealArt.smooth((age - 4f) / 2f);
        }
        var data = item.get(DataComponents.CUSTOM_DATA);
        int measured = data == null ? 0 : data.copyTag().getInt("size");
        float scale = amount * (measured > 0 ? Math.clamp(measured, 1050, 1800) / (float) ShoreCrab.REFERENCE_SIZE : 1);
        pose.scale(scale, scale, scale);
        mc.getItemRenderer().renderStatic(player, item, context, false, pose,
                buffers, player.level(), light, OverlayTexture.NO_OVERLAY, player.getId());
    }

    private static void renderHeldHud(net.minecraft.client.gui.GuiGraphics gui) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui || mc.screen != null) return;
        var display = displays.get(mc.player.getId());
        if (display == null || display.phase() != DRAW_PHASE || !Showcase.isCrop(display.item())) return;
        int x = gui.guiWidth() - 79;
        int y = gui.guiHeight() - 111;
        MealArt.icon(gui, "held_fork", x-15, y-15, 30);
        MealArt.roundedPanel(gui,x-6,y+9,12,15,5,MealArt.DARK);
        MealArt.roundedPanel(gui,x-4,y+11,8,11,3,MealArt.LIGHT);
        gui.fill(x-4,y+11,x,y+16,MealArt.CHECK);
        gui.fill(x,y+10,x+1,y+16,MealArt.DARK);
        gui.fill(x-4,y+16,x+4,y+17,MealArt.DARK);
        var entry = MealNetwork.clientBackpack.get(display.slot());
        gui.drawString(mc.font, Long.toString(entry == null ? 0 : entry.count()), x+8, y+12, MealArt.LIGHT, true);
    }

    static boolean holdingCrop(AbstractClientPlayer player) {
        var display = displays.get(player.getId());
        return display != null && display.phase() == DRAW_PHASE && Showcase.isCrop(display.item());
    }
}
