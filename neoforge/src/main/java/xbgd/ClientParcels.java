package xbgd;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.ModelEvent;
import net.neoforged.neoforge.client.event.MovementInputUpdateEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RenderHandEvent;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.world.InteractionHand;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;

import java.util.HashMap;
import java.util.Map;

public final class ClientParcels {
    private static final long PICKUP_HOLD_MS = 500;
    private static final long PICKUP_FLASH_MS = 150;
    private static final ModelResourceLocation CRAB = ModelResourceLocation.standalone(Xbgd.id("item/parcel_crab"));
    private static final ModelResourceLocation LAND = ModelResourceLocation.standalone(Xbgd.id("item/parcel_land"));
    private static final ModelResourceLocation AQUATIC = ModelResourceLocation.standalone(Xbgd.id("item/parcel_aquatic"));
    private static final net.minecraft.tags.TagKey<net.minecraft.world.item.Item> LAND_ITEMS = beastTag("land");
    private static final net.minecraft.tags.TagKey<net.minecraft.world.item.Item> AQUATIC_ITEMS = beastTag("aquatic");
    private static final net.minecraft.tags.TagKey<net.minecraft.world.item.Item> SHORE_ITEMS = beastTag("shore");

    private static net.minecraft.tags.TagKey<net.minecraft.world.item.Item> beastTag(String habitat) {
        return net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.ITEM, Xbgd.id("backpack/beasts/" + habitat));
    }
    private static final ModelResourceLocation SOUP = ModelResourceLocation.standalone(Xbgd.id("item/parcel_food"));
    private static final ModelResourceLocation TOOL = ModelResourceLocation.standalone(Xbgd.id("item/parcel_tool"));
    private static final Map<Integer, MealNetwork.ParcelMotion> motions = new HashMap<>();
    private static long pickupPressedAt = -1;
    private static long batchCompletedAt = -1;
    private static boolean pickupKeyClaimed;

    static void register(IEventBus bus) {
        bus.addListener((EntityRenderersEvent.RegisterRenderers event) -> event.registerEntityRenderer(Xbgd.PARCEL.get(), Renderer::new));
        bus.addListener((ModelEvent.RegisterAdditional event) -> {
            event.register(CRAB);
            event.register(LAND);
            event.register(AQUATIC);
            event.register(SOUP);
            event.register(TOOL);
        });
        bus.addListener((RegisterGuiLayersEvent event) -> event.registerAboveAll(Xbgd.id("parcel_hint"), (gui, delta) -> hint(gui)));
        NeoForge.EVENT_BUS.addListener(ClientParcels::movement);
        NeoForge.EVENT_BUS.addListener(ClientParcels::firstPerson);
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> {
            motions.clear();
            pickupPressedAt = batchCompletedAt = -1;
            pickupKeyClaimed = false;
            MealNetwork.clientBackpack = new BackpackStorage();
        });
        NeoForge.EVENT_BUS.addListener(ClientParcels::tick);
        NeoForge.EVENT_BUS.addListener((InputEvent.InteractionKeyMappingTriggered event) -> {
            var player = Minecraft.getInstance().player;
            if (player != null && active(player)) {
                event.setSwingHand(false);
                event.setCanceled(true);
            }
        });
    }

    static void sync(MealNetwork.ParcelMotion motion) {
        motions.put(motion.playerId(), motion);
    }

    public static boolean active(AbstractClientPlayer player) {
        var motion = motions.get(player.getId());
        return motion != null && player.level().getGameTime()
                < motion.start() + ParcelActions.duration(motion.pickup());
    }

    public static boolean pickupKey(int key, int action) {
        if (key != GLFW.GLFW_KEY_F) return false;
        var mc = Minecraft.getInstance();
        if (action == GLFW.GLFW_RELEASE) {
            boolean claimed = pickupKeyClaimed;
            pickupKeyClaimed = false;
            if (pickupPressedAt < 0) return claimed;
            long now = Util.getMillis();
            if (canPickUp(mc)) {
                if (now - pickupPressedAt >= PICKUP_HOLD_MS) finishHold(mc, now);
                else {
                    var parcel = GroundParcel.nearest(mc.player);
                    if (parcel != null) MealNetwork.send(MealNetwork.Action.PICKUP, parcel.getId());
                }
            }
            pickupPressedAt = -1;
            return claimed;
        }
        if (action == GLFW.GLFW_PRESS && canPickUp(mc)
                && (GroundParcel.nearest(mc.player) != null || GroundParcel.canBatchPickUp(mc.player))) {
            pickupKeyClaimed = true;
            pickupPressedAt = Util.getMillis();
            batchCompletedAt = -1;
        }
        return pickupKeyClaimed;
    }

    private static boolean canPickUp(Minecraft mc) {
        return mc.screen == null && mc.player != null && mc.player.isAlive() && !mc.player.isSpectator()
                && !active(mc.player) && !ClientTongs.movementLocked(mc.player);
    }

    private static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (mc.level != null) {
            motions.values().removeIf(motion -> mc.level.getGameTime()
                    >= motion.start() + ParcelActions.duration(motion.pickup()));
        }
        if (pickupPressedAt < 0) return;
        if (!canPickUp(mc)) pickupPressedAt = -1;
        else {
            long now = Util.getMillis();
            if (now - pickupPressedAt >= PICKUP_HOLD_MS) finishHold(mc, now);
        }
    }

    private static void finishHold(Minecraft mc, long now) {
        pickupPressedAt = -1;
        batchCompletedAt = now;
        MealNetwork.send(MealNetwork.Action.PICKUP_NEARBY, 0);
    }

    private static void movement(MovementInputUpdateEvent event) {
        if (!(event.getEntity() instanceof AbstractClientPlayer player) || !active(player)) return;
        var input = event.getInput();
        input.forwardImpulse = input.leftImpulse = 0;
        input.up = input.down = input.left = input.right = input.jumping = false;
        player.setSprinting(false);
        if (player.onGround()) player.setDeltaMovement(0, player.getDeltaMovement().y, 0);
    }

    public static void posePlayer(AbstractClientPlayer player, PlayerModel<?> model) {
        var motion = motions.get(player.getId());
        float partial = Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false);
        float t = Math.clamp((player.level().getGameTime() - motion.start() + partial)
                / ParcelActions.duration(motion.pickup()), 0, 1);
        float bend = (float) Math.sin(Math.PI * t);
        float reach = motion.pickup() ? MealArt.smooth(t / 0.38f) * (1 - MealArt.smooth((t - 0.50f) / 0.50f))
                : (1 - MealArt.smooth((t - 0.13f) / 0.87f));
        model.body.xRot = 0.48f * bend;
        model.head.xRot += 0.28f * bend;
        model.rightArm.xRot = motion.pickup() ? -0.26f * bend : -1.15f * reach + 0.30f * bend;
        model.rightArm.zRot = motion.pickup() ? 0.17f * bend : 0.24f * bend;
        model.leftArm.xRot = motion.pickup() ? -1.15f * reach + 0.30f * bend : -0.26f * bend;
        model.leftArm.zRot = motion.pickup() ? -0.24f * bend : -0.17f * bend;
        model.rightSleeve.copyFrom(model.rightArm);
        model.leftSleeve.copyFrom(model.leftArm);
        model.jacket.copyFrom(model.body);
        model.hat.copyFrom(model.head);
    }

    private static void firstPerson(RenderHandEvent event) {
        var mc = Minecraft.getInstance();
        var player = mc.player;
        if (player == null || !active(player) || player.isInvisible()) return;
        event.setCanceled(true);
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        if (!(mc.getEntityRenderDispatcher().getRenderer(player) instanceof PlayerRenderer renderer)) return;
        var motion = motions.get(player.getId());
        float t = Math.clamp((player.level().getGameTime() - motion.start() + event.getPartialTick())
                / ParcelActions.duration(motion.pickup()), 0, 1);
        float reach = motion.pickup() ? (float)Math.sin(Math.PI * Math.min(1, t / 0.82f))
                : (1 - MealArt.smooth(t));
        PoseStack pose = event.getPoseStack();
        pose.pushPose();
        boolean pickup = motion.pickup();
        float side = pickup ? -1 : 1;
        pose.translate(side * (0.52 - 0.28 * reach), -0.78 + 0.36 * reach, -0.85 - 0.2 * reach);
        pose.mulPose(Axis.XP.rotationDegrees(-50 - 45 * reach));
        pose.mulPose(Axis.ZP.rotationDegrees(side * (14 - 35 * reach)));
        if (pickup) renderer.renderLeftHand(pose, event.getMultiBufferSource(), event.getPackedLight(), player);
        else renderer.renderRightHand(pose, event.getMultiBufferSource(), event.getPackedLight(), player);
        pose.popPose();
    }

    private static void hint(GuiGraphics gui) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || !mc.player.isAlive() || mc.player.isSpectator()
                || mc.screen != null || mc.options.hideGui) return;
        long now = Util.getMillis();
        boolean completed = batchCompletedAt >= 0 && now - batchCompletedAt < PICKUP_FLASH_MS;
        if (active(mc.player) && !completed) return;
        if (!pickupKeyClaimed && GroundParcel.nearest(mc.player) == null && !GroundParcel.canBatchPickUp(mc.player)) return;
        float progress = completed ? 1 : pickupPressedAt < 0 ? 0
                : Math.clamp((now - pickupPressedAt) / (float) PICKUP_HOLD_MS, 0, 1);
        var label = Component.translatable("screen.xbgd.pickup");
        int x = gui.guiWidth() * 3 / 4;
        int y = gui.guiHeight() * 3 / 5;
        MealArt.roundedPanel(gui, x - 66, y - 8, 17, 17, 4, MealArt.LIGHT);
        gui.drawString(mc.font, "F", x - 60, y - 4, MealArt.TEXT, false);
        MealArt.roundedPanel(gui, x - 43, y - 9, 86, 19, 7, MealArt.DARK);
        drawHintText(gui, mc, label, x, y, MealArt.CHECK, MealArt.LIGHT);
        if (progress > 0) {
            gui.enableScissor(x - 43, y - 9, x - 43 + Math.round(86 * progress), y + 10);
            MealArt.roundedPanel(gui, x - 43, y - 9, 86, 19, 7, MealArt.CHECK);
            drawHintText(gui, mc, label, x, y, MealArt.TEXT, MealArt.TEXT);
            gui.disableScissor();
        }
    }

    private static void drawHintText(GuiGraphics gui, Minecraft mc, Component label, int x, int y, int keyColor, int labelColor) {
        gui.drawString(mc.font, label, x - mc.font.width(label) / 2, y - 4, labelColor, false);
    }

    private static final class Renderer extends EntityRenderer<GroundParcel> {
        Renderer(EntityRendererProvider.Context context) { super(context); shadowRadius = 0.26f; }

        @Override public ResourceLocation getTextureLocation(GroundParcel parcel) {
            return Xbgd.id("textures/item/parcel_crab.png");
        }

        @Override public void render(GroundParcel parcel, float yaw, float partial, PoseStack pose, MultiBufferSource buffers, int light) {
            if (parcel.display().isEmpty()) return;
            float progress = parcel.progress(partial);
            float scale = parcel.sizeScale();
            if (parcel.mode() == 1) scale *= 0.12f + 0.88f * MealArt.springIn(progress / 0.65f);
            if (parcel.mode() == 2) scale *= 1 - MealArt.smooth((progress - 0.72f) / 0.28f);
            var model = parcel.display().is(LAND_ITEMS) ? LAND
                    : parcel.display().is(AQUATIC_ITEMS) ? AQUATIC
                    : parcel.display().is(SHORE_ITEMS) ? CRAB
                    : Showcase.isFood(parcel.display()) ? SOUP : TOOL;
            pose.pushPose();
            pose.mulPose(Axis.YP.rotationDegrees(180 - parcel.getYRot()));
            pose.scale(scale, scale, scale);
            pose.translate(0, 0.5, 0);
            var mc = Minecraft.getInstance();
            if (Showcase.isCrop(parcel.display())) {
                pose.translate(0, -0.22, 0);
                pose.scale(0.74f, 0.74f, 0.74f);
                mc.getItemRenderer().renderStatic(parcel.display(), ItemDisplayContext.NONE, light,
                        OverlayTexture.NO_OVERLAY, pose, buffers, parcel.level(), parcel.getId());
            } else {
                mc.getItemRenderer().render(parcel.display(), ItemDisplayContext.NONE, false, pose, buffers, light,
                        OverlayTexture.NO_OVERLAY, mc.getModelManager().getModel(model));
            }
            pose.popPose();
            if (parcel.mode() == 0 && mc.player != null && mc.player.distanceToSqr(parcel) < 2.1 * 2.1) {
                Component name = parcel.count() > 1 ? parcel.getName().copy().append(" ×" + parcel.count()) : parcel.getName();
                pose.pushPose();
                pose.translate(0, 0.74 * parcel.sizeScale(), 0);
                pose.mulPose(entityRenderDispatcher.cameraOrientation());
                pose.scale(0.014f, -0.014f, 0.014f);
                var font = mc.font;
                float x = -font.width(name) / 2f;
                font.drawInBatch8xOutline(name.getVisualOrderText(), x, 0, MealArt.TEXT, MealArt.LIGHT,
                        pose.last().pose(), buffers, LightTexture.FULL_BRIGHT);
                pose.popPose();
            }
        }
    }
}
