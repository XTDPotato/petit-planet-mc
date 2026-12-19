package xbgd;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.Util;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.screens.Screen;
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
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.phys.Vec3;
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
    private static final int PICKUP_KEY = GLFW.GLFW_KEY_F;
    private static final long PICKUP_HOLD_MS = 500;
    private static final long PICKUP_FLASH_MS = 150;
    enum Box {
        CRAB("crab"), LAND("land"), AQUATIC("aquatic"), FRUIT("fruit"), FOOD("food"), TOOL("tool");

        private final ModelResourceLocation classic;
        private final ModelResourceLocation detailed;

        Box(String kind) {
            var path = "item/parcel_" + kind;
            classic = ModelResourceLocation.standalone(Xbgd.id(path));
            detailed = ModelResourceLocation.standalone(Xbgd.id(path + "_v2"));
        }

        ModelResourceLocation model() {
            return PlanetSettings.detailedItemModels() ? detailed : classic;
        }

        static Box forItem(ItemStack stack) {
            if (GroundParcel.loose(stack)) return null;
            return stack.is(LAND_ITEMS) ? LAND
                    : stack.is(AQUATIC_ITEMS) ? AQUATIC
                    : stack.is(SHORE_ITEMS) ? CRAB
                    : stack.is(FRUITS) ? FRUIT
                    : Showcase.isFood(stack) ? FOOD : TOOL;
        }
    }

    static boolean showsName(boolean decoration, boolean shiftDown, Box box) {
        return decoration ? shiftDown : box == Box.LAND || box == Box.AQUATIC || box == Box.CRAB;
    }
    private static final net.minecraft.tags.TagKey<net.minecraft.world.item.Item> FRUITS =
            net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.ITEM, Xbgd.id("parcel_fruits"));
    private static final net.minecraft.tags.TagKey<net.minecraft.world.item.Item> LAND_ITEMS = beastTag("land");
    private static final net.minecraft.tags.TagKey<net.minecraft.world.item.Item> AQUATIC_ITEMS = beastTag("aquatic");
    private static final net.minecraft.tags.TagKey<net.minecraft.world.item.Item> SHORE_ITEMS = beastTag("shore");

    private static net.minecraft.tags.TagKey<net.minecraft.world.item.Item> beastTag(String habitat) {
        return net.minecraft.tags.TagKey.create(net.minecraft.core.registries.Registries.ITEM, Xbgd.id("backpack/beasts/" + habitat));
    }
    private static final Map<Integer, MealNetwork.ParcelMotion> motions = new HashMap<>();
    private static long pickupPressedAt = -1;
    private static long batchCompletedAt = -1;
    private static boolean pickupKeyClaimed;

    static void register(IEventBus bus) {
        bus.addListener((net.neoforged.neoforge.client.event.RegisterColorHandlersEvent.Item event) ->
                event.register((stack, index) -> LucaRenderer.tint(index), Xbgd.LUCA.get()));
        bus.addListener((EntityRenderersEvent.RegisterRenderers event) -> {
            event.registerEntityRenderer(Xbgd.PARCEL.get(), Renderer::new);
            event.registerEntityRenderer(Xbgd.WEED_LIFT.get(), WeedRenderer::new);
        });
        bus.addListener((ModelEvent.RegisterAdditional event) -> {
            for (var box : Box.values()) {
                event.register(box.classic);
                event.register(box.detailed);
            }
        });
        bus.addListener((RegisterGuiLayersEvent event) -> event.registerAboveAll(Xbgd.id("parcel_hint"), (gui, delta) -> hint(gui)));
        NeoForge.EVENT_BUS.addListener(ClientParcels::movement);
        NeoForge.EVENT_BUS.addListener(ClientParcels::firstPerson);
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> {
            motions.clear();
            ClientDecorationPickup.reset();
            pickupPressedAt = batchCompletedAt = -1;
            pickupKeyClaimed = false;
            MealNetwork.clientBackpack = new BackpackStorage();
            MealNetwork.clientDonated = java.util.Set.of();
        });
        NeoForge.EVENT_BUS.addListener(ClientParcels::tick);
        NeoForge.EVENT_BUS.addListener((InputEvent.MouseButton.Post event) -> {
            var mc = Minecraft.getInstance();
            if (event.getAction() == GLFW.GLFW_RELEASE && mc.options.keyAttack.matchesMouse(event.getButton()))
                ClientDecorationPickup.release();
        });
        NeoForge.EVENT_BUS.addListener((InputEvent.InteractionKeyMappingTriggered event) -> {
            var player = Minecraft.getInstance().player;
            if (player != null && (active(player) || event.isAttack() && ClientDecorationPickup.intercept(Minecraft.getInstance()))) {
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
        return motion != null && player.level().getGameTime() < motion.start() + motion.duration();
    }

    public static boolean pickupKey(int key, int action) {
        if (ClientPlacement.key(key, action)) return true;
        if (ClientPrecisionPlanting.key(key, action)) return true;
        if (key != PICKUP_KEY) return false;
        var mc = Minecraft.getInstance();
        if (action == GLFW.GLFW_RELEASE) {
            boolean claimed = pickupKeyClaimed;
            pickupKeyClaimed = false;
            ClientDecorationPickup.releaseF(mc);
            if (pickupPressedAt < 0) return claimed;
            long now = Util.getMillis();
            if (canPickUp(mc)) {
                if (now - pickupPressedAt >= PICKUP_HOLD_MS) finishHold(mc, now);
                else {
                    var parcel = GroundParcel.nearest(mc.player);
                    var block = WeedPatch.nearest(mc.player);
                    if (block != null && (parcel == null || mc.player.distanceToSqr(Vec3.atBottomCenterOf(block))
                            < mc.player.distanceToSqr(parcel))) MealNetwork.send(MealNetwork.Action.PICKUP_WEED, 0);
                    else if (parcel != null) MealNetwork.send(MealNetwork.Action.PICKUP, parcel.getId());
                }
            }
            pickupPressedAt = -1;
            return claimed;
        }
        if (action == GLFW.GLFW_PRESS && canPickUp(mc)) {
            if (FarmScreen.interact(mc) || ClientDecorationPickup.pressF(mc)) {
                pickupKeyClaimed = true;
                pickupPressedAt = batchCompletedAt = -1;
                return true;
            }
            if (!hasPickupTarget(mc.player)) return false;
            pickupKeyClaimed = true;
            pickupPressedAt = Util.getMillis();
            batchCompletedAt = -1;
        }
        return pickupKeyClaimed;
    }

    static boolean canPickUp(Minecraft mc) {
        return mc.screen == null && mc.player != null && mc.player.isAlive() && !mc.player.isSpectator()
                && !active(mc.player) && !ClientShovel.active(mc.player) && !ClientPick.active(mc.player)
                && !ClientFishing.active() && !ClientCatchInspection.active() && !ClientPrecisionPlanting.active()
                && !ClientTongs.movementLocked(mc.player);
    }

    private static boolean hasPickupTarget(AbstractClientPlayer player) {
        return GroundParcel.canBatchPickUp(player) || WeedPatch.nearest(player) != null;
    }

    private static void tick(ClientTickEvent.Post event) {
        var mc = Minecraft.getInstance();
        if (mc.level != null) {
            motions.values().removeIf(motion -> mc.level.getGameTime()
                    >= motion.start() + motion.duration());
        }
        ClientDecorationPickup.tick(mc);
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
                / motion.duration(), 0, 1);
        float bend = (float) Math.sin(Math.PI * t);
        float reach = motion.pickup() ? MealArt.smooth(t / 0.38f) * (1 - MealArt.smooth((t - 0.50f) / 0.50f))
                : (1 - MealArt.smooth((t - 0.13f) / 0.87f));
        model.body.xRot = 0.48f * bend;
        model.head.xRot += 0.28f * bend;
        model.rightArm.xRot = motion.pickup() ? -0.26f * bend : -1.15f * reach + 0.30f * bend;
        model.rightArm.zRot = motion.pickup() ? 0.17f * bend : 0.24f * bend;
        model.leftArm.xRot = motion.pickup() ? -1.15f * reach + 0.30f * bend : -0.26f * bend;
        model.leftArm.zRot = motion.pickup() ? -0.24f * bend : -0.17f * bend;
        if (motion.weed()) {
            float crouch = MealArt.smooth(t / .25f) * (1 - MealArt.smooth((t - .34f) / .42f));
            float pull = MealArt.smooth((t - .28f) / .24f) * (1 - MealArt.smooth((t - .65f) / .35f));
            model.body.xRot += .34f * crouch;
            model.head.xRot += .25f * crouch;
            model.leftArm.xRot = -.48f * crouch - 1.36f * pull;
            model.leftArm.zRot = -.28f * pull;
        }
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
                / motion.duration(), 0, 1);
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
        if (pickupPressedAt < 0 && ClientDecorationPickup.hint(gui,mc)) return;
        if (!completed && (!canPickUp(mc) || !hasPickupTarget(mc.player))) return;
        float progress = completed ? 1 : pickupPressedAt < 0 ? 0
                : Math.clamp((now - pickupPressedAt) / (float) PICKUP_HOLD_MS, 0, 1);
        var label = Component.translatable("screen.xbgd.pickup");
        int x = gui.guiWidth() * 3 / 4;
        int y = gui.guiHeight() * 3 / 5;
        var key = KeyboardIcons.get(PICKUP_KEY);
        key.draw(gui, x - 49 - key.width(), y - KeyboardIcons.HEIGHT / 2);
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

    private static final class WeedRenderer extends EntityRenderer<WeedLift> {
        WeedRenderer(EntityRendererProvider.Context context) { super(context); }

        @Override public ResourceLocation getTextureLocation(WeedLift lift) {
            return net.minecraft.client.renderer.texture.TextureAtlas.LOCATION_BLOCKS;
        }

        @Override public void render(WeedLift lift, float yaw, float partial, PoseStack pose,
                                     MultiBufferSource buffers, int light) {
            var blocks = Minecraft.getInstance().getBlockRenderer();
            if (lift.beachFind()) {
                float t = lift.age(partial) / ParcelActions.PICKUP_DURATION;
                if (t >= 1) return;
                float rise = MealArt.smooth((t - .22f) / .54f);
                float scale = 1 - MealArt.smooth((t - .58f) / .42f);
                pose.pushPose();
                pose.translate(0, .68 * rise, 0);
                pose.mulPose(Axis.ZP.rotationDegrees(-24 * rise));
                pose.scale(scale, scale, scale);
                if (lift.state().is(BeachShell.DRIFTING_STAR.get())) {
                    MeteorRenderer.drifting(lift.level(), lift.blockPosition(), partial, pose, buffers);
                } else {
                    pose.translate(-.5, 0, -.5);
                    blocks.renderSingleBlock(lift.state(), pose, buffers, light, OverlayTexture.NO_OVERLAY);
                }
                pose.popPose();
                return;
            }
            float t = lift.age(partial) / WeedLift.LIFETIME;
            if (t < .2f || t >= 1) return;
            float rise = MealArt.smooth((t - .2f) / .34f);
            float shrink = 1 - MealArt.smooth((t - .66f) / .34f);
            pose.pushPose();
            pose.translate(0, .62f * rise, 0);
            pose.mulPose(Axis.ZP.rotationDegrees(-19 * rise + 13 * MealArt.smooth((t - .48f) / .28f)));
            float scale = .46f * (.62f + .38f * rise) * shrink;
            pose.scale(scale, scale, scale);
            pose.translate(-.5, -.5, -.5);
            blocks.renderSingleBlock(Blocks.GRASS_BLOCK.defaultBlockState(), pose, buffers, light, OverlayTexture.NO_OVERLAY);
            pose.translate(0, 1, 0);
            blocks.renderSingleBlock(lift.state(), pose, buffers, light, OverlayTexture.NO_OVERLAY);
            pose.popPose();
        }
    }

    private static final class Renderer extends EntityRenderer<GroundParcel> {
        Renderer(EntityRendererProvider.Context context) { super(context); shadowRadius = 0.26f; }

        @Override public ResourceLocation getTextureLocation(GroundParcel parcel) {
            return Xbgd.id("textures/item/parcel_crab.png");
        }

        @Override public void render(GroundParcel parcel, float yaw, float partial, PoseStack pose, MultiBufferSource buffers, int light) {
            var stack = parcel.display();
            if (stack.isEmpty()) return;
            if (parcel.reef()) {
                pose.pushPose();
                pose.mulPose(Axis.YP.rotationDegrees(180 - parcel.getYRot()));
                LandCreatureModel.renderReef(stack,pose,buffers,light);
                pose.popPose();
                return;
            }
            var box = Box.forItem(stack);
            float progress = parcel.progress(partial);
            float scale = parcel.sizeScale();
            if (parcel.mode() == 2) scale *= 1 - MealArt.smooth((progress - 0.72f) / 0.28f);
            pose.pushPose();
            if (parcel.mined()) {
                Vec3 offset = parcel.minedOffset(partial);
                pose.translate(offset.x, offset.y, offset.z);
            }
            boolean coin = stack.is(Xbgd.LUCA.get());
            var mc = Minecraft.getInstance();
            var fruit = parcel.mined() ? OrchardTree.fruitKind(stack) : null;
            if (fruit != null) {
                pose.mulPose(Axis.YP.rotationDegrees(parcel.getYRot() * parcel.mineFlight(partial)));
                pose.scale(scale,scale,scale);
                OrchardRenderer.renderProduce(stack, pose, buffers, light, OverlayTexture.NO_OVERLAY);
            } else if (stack.is(Xbgd.DRIFTING_STAR.get())) {
                pose.scale(scale, scale, scale);
                MeteorRenderer.drifting(parcel.level(), parcel.blockPosition(), partial, pose, buffers);
            } else if (coin) {
                // Halve the face and its glints, keeping the rim one pixel thick.
                float faceScale = scale * .5f;
                pose.translate(0, 7f / 16 * faceScale, 0);
                pose.mulPose(Axis.YP.rotationDegrees(180 - parcel.getYRot()));
                pose.scale(faceScale, faceScale, scale);
                mc.getItemRenderer().renderStatic(stack, ItemDisplayContext.NONE, LightTexture.FULL_BRIGHT,
                        OverlayTexture.NO_OVERLAY, pose, buffers, parcel.level(), parcel.getId());
                if (parcel.mode() == 0) LucaRenderer.glints(pose, buffers, parcel.tickCount + partial);
            } else {
                pose.mulPose(Axis.YP.rotationDegrees(180 - parcel.getYRot() + 105 * (1 - parcel.mineFlight(partial))));
                pose.scale(scale, scale, scale);
                pose.translate(0, 0.5, 0);
                renderContents(parcel, stack, box, mc, scale, partial, pose, buffers, light);
            }
            pose.popPose();
            if ((coin || showsName(parcel.decoration(), parcel.decoration() && Screen.hasShiftDown(), box))
                    && mc.player != null && !ClientFishing.active() && parcel.inRange(mc.player,PickupRange.radius(mc.player))) {
                Component name = !coin && parcel.count() > 1 ? parcel.getName().copy().append(" ×" + parcel.count()) : parcel.getName();
                pose.pushPose();
                pose.translate(0, (coin ? .80 : .74) * parcel.sizeScale(), 0);
                pose.mulPose(entityRenderDispatcher.cameraOrientation());
                pose.scale(0.014f, -0.014f, 0.014f);
                var font = mc.font;
                float x = -font.width(name) / 2f;
                if (coin) LucaRenderer.label(pose, buffers, font, name);
                else font.drawInBatch8xOutline(name.getVisualOrderText(), x, 0, MealArt.TEXT, MealArt.LIGHT,
                        pose.last().pose(), buffers, LightTexture.FULL_BRIGHT);
                pose.popPose();
            }
        }

        private static void renderContents(GroundParcel parcel, ItemStack stack, Box box, Minecraft mc,
                                           float scale, float partial, PoseStack pose, MultiBufferSource buffers, int light) {
            if (stack.is(Xbgd.SPECIMEN_V2.get())) {
                pose.translate(0, -0.458, 0);
                pose.scale(CrabModel.VARIANT_SCALE, CrabModel.VARIANT_SCALE, CrabModel.VARIANT_SCALE);
                mc.getItemRenderer().renderStatic(stack, ItemDisplayContext.NONE, light,
                        OverlayTexture.NO_OVERLAY, pose, buffers, parcel.level(), parcel.getId());
            } else if (box == null) {
                pose.translate(0,-.5,0);
                ClientPlacement.drawItem(stack,pose,buffers,light,parcel.decoration(),
                        parcel.tickCount + partial + (parcel.getId() & 31), scale / parcel.sizeScale());
            } else {
                mc.getItemRenderer().render(stack, ItemDisplayContext.NONE, false, pose, buffers, light,
                        OverlayTexture.NO_OVERLAY, mc.getModelManager().getModel(box.model()));
            }
        }
    }
}
