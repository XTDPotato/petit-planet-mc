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
    private static final Map<Integer, MealNetwork.ShowcaseMotion> displays = new HashMap<>();

    static void register(IEventBus bus) {
        NeoForge.EVENT_BUS.addListener(ClientShowcase::firstPerson);
        NeoForge.EVENT_BUS.addListener(ClientShowcase::input);
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> displays.clear());
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post event) -> {
            var level = Minecraft.getInstance().level;
            if (level != null) displays.values().removeIf(display -> level.getEntity(display.playerId()) == null
                    || display.stowing() && level.getGameTime() >= display.start() + Showcase.STOW_TICKS);
        });
        bus.addListener((RegisterGuiLayersEvent event) -> event.registerAboveAll(Xbgd.id("showcase_hint"), (gui, delta) -> {
            var mc = Minecraft.getInstance();
            if (mc.player != null && mc.screen == null && !mc.options.hideGui && visible(mc.player)) {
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
        return display.stowing() ? 1 - MealArt.smooth(elapsed / Showcase.STOW_TICKS)
                : MealArt.springIn(elapsed / Showcase.DRAW_TICKS);
    }

    private static void input(InputEvent.InteractionKeyMappingTriggered event) {
        var player = Minecraft.getInstance().player;
        if (player == null || !visible(player) || (!event.isUseItem() && !event.isAttack())) return;
        event.setSwingHand(false);
        event.setCanceled(true);
        if (event.isUseItem() && !displays.get(player.getId()).stowing()) {
            MealNetwork.send(MealNetwork.Action.STOW_SHOWCASE, 0);
        }
    }

    public static void posePlayer(AbstractClientPlayer player, PlayerModel<?> model) {
        float amount = raised(player, Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false));
        var arm = player.getMainArm() == HumanoidArm.RIGHT ? model.rightArm : model.leftArm;
        int side = player.getMainArm() == HumanoidArm.RIGHT ? 1 : -1;
        arm.xRot = -1.24f * amount;
        arm.yRot = 0.10f * side * amount;
        arm.zRot = 0.16f * side * amount;
        model.leftSleeve.copyFrom(model.leftArm);
        model.rightSleeve.copyFrom(model.rightArm);
    }

    public static void thirdPerson(AbstractClientPlayer player, PoseStack pose, MultiBufferSource buffers, int light, float partial) {
        var mc = Minecraft.getInstance();
        if (!(mc.getEntityRenderDispatcher().getRenderer(player) instanceof PlayerRenderer renderer)) return;
        float amount = raised(player, partial);
        boolean right = player.getMainArm() == HumanoidArm.RIGHT;
        pose.pushPose();
        renderer.getModel().translateToHand(player.getMainArm(), pose);
        pose.mulPose(Axis.XP.rotationDegrees(-90));
        pose.mulPose(Axis.YP.rotationDegrees(180));
        pose.translate((right ? 1 : -1) / 16f, 0.01f, -0.585f);
        renderItem(player, right ? ItemDisplayContext.THIRD_PERSON_RIGHT_HAND : ItemDisplayContext.THIRD_PERSON_LEFT_HAND,
                amount, pose, buffers, light);
        pose.popPose();
    }

    private static void firstPerson(RenderHandEvent event) {
        var mc = Minecraft.getInstance();
        var player = mc.player;
        if (player == null || !visible(player) || player.isInvisible()) return;
        event.setCanceled(true);
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        if (!(mc.getEntityRenderDispatcher().getRenderer(player) instanceof PlayerRenderer renderer)) return;
        boolean right = player.getMainArm() == HumanoidArm.RIGHT;
        int side = right ? 1 : -1;
        float amount = raised(player, event.getPartialTick());
        var pose = event.getPoseStack();
        var buffers = event.getMultiBufferSource();
        int light = event.getPackedLight();
        pose.pushPose();
        pose.translate(side * (0.45 - 0.10 * amount), -0.79 + 0.34 * amount, -0.85);
        pose.pushPose();
        pose.mulPose(Axis.XP.rotationDegrees(-83));
        pose.mulPose(Axis.ZP.rotationDegrees(side * 14));
        if (right) renderer.renderRightHand(pose, buffers, light, player);
        else renderer.renderLeftHand(pose, buffers, light, player);
        pose.popPose();
        pose.translate(-0.08 * side, 0.12, -0.11);
        renderItem(player, right ? ItemDisplayContext.FIRST_PERSON_RIGHT_HAND : ItemDisplayContext.FIRST_PERSON_LEFT_HAND,
                amount, pose, buffers, light);
        pose.popPose();
    }

    private static void renderItem(AbstractClientPlayer player, ItemDisplayContext context, float amount,
                                   PoseStack pose, MultiBufferSource buffers, int light) {
        if (amount <= 0) return;
        var mc = Minecraft.getInstance();
        var item = displays.get(player.getId()).item();
        var data = item.get(DataComponents.CUSTOM_DATA);
        int measured = data == null ? 0 : data.copyTag().getInt("size");
        float scale = amount * (measured > 0 ? Math.clamp(measured, 1050, 1800) / (float) ShoreCrab.REFERENCE_SIZE : 1);
        pose.scale(scale, scale, scale);
        mc.getItemRenderer().renderStatic(player, item, context, player.getMainArm() == HumanoidArm.LEFT, pose,
                buffers, player.level(), light, OverlayTexture.NO_OVERLAY, player.getId());
    }
}
