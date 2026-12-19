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
import net.minecraft.core.registries.Registries;
import net.minecraft.tags.TagKey;
import net.minecraft.world.item.Item;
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
import static xbgd.Showcase.*;

public final class ClientShowcase {
    private static final TagKey<Item> CUP = TagKey.create(Registries.ITEM, Xbgd.id("carry/cup"));
    private static final TagKey<Item> CUP_HANDLE = TagKey.create(Registries.ITEM, Xbgd.id("carry/cup_handle"));
    private static final Map<Integer, MealNetwork.ShowcaseMotion> displays = new HashMap<>();
    private static long eatRequestAt = -1;

    static void register(IEventBus bus) {
        NeoForge.EVENT_BUS.addListener(ClientShowcase::firstPerson);
        NeoForge.EVENT_BUS.addListener(ClientShowcase::input);
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> {
            displays.clear();
            CoinCounter.reset();
            eatRequestAt = -1;
        });
        NeoForge.EVENT_BUS.addListener((ClientTickEvent.Post event) -> {
            var level = Minecraft.getInstance().level;
            if (level != null) displays.values().removeIf(display -> level.getEntity(display.playerId()) == null
                    || display.phase() == STOW_PHASE && level.getGameTime() >= display.start() + Showcase.STOW_TICKS
                    || display.phase() == EAT_PHASE && level.getGameTime() >= display.start() + Showcase.EAT_TICKS
                    + (display.count() > 0 ? 10 : 0));
            if (eatRequestAt >= 0 && net.minecraft.Util.getMillis() - eatRequestAt > 1000) eatRequestAt = -1;
        });
        bus.addListener((RegisterGuiLayersEvent event) ->
                event.registerAboveAll(Xbgd.id("held_food_hint"), (gui, delta) -> renderHeldHud(gui)));
        bus.addListener((RegisterGuiLayersEvent event) -> event.registerAboveAll(Xbgd.id("showcase_hint"), (gui, delta) -> {
            var mc = Minecraft.getInstance();
            if (mc.player != null && mc.screen == null && !mc.options.hideGui && visible(mc.player)
                    && Museum.habitat(displays.get(mc.player.getId()).item()) != null) {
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
        if (display.phase() == DRAW_PHASE) ClientTongs.finishHolster(display.playerId());
        displays.put(display.playerId(), display);
    }

    static void finishHolster(int playerId) {
        var display = displays.get(playerId);
        if (display != null && display.phase() == STOW_PHASE) displays.remove(playerId);
    }

    static net.minecraft.world.item.ItemStack selectedItem(AbstractClientPlayer player) {
        var display = displays.get(player.getId());
        return display != null && display.phase() == DRAW_PHASE && player.isAlive() && !player.isSpectator()
                && !player.isSwimming() && !player.isFallFlying() ? display.item() : net.minecraft.world.item.ItemStack.EMPTY;
    }

    public static boolean visible(AbstractClientPlayer player) {
        var display = displays.get(player.getId());
        return display != null && (display.phase() != STOW_PHASE
                || player.level().getGameTime() < display.start() + STOW_TICKS)
                && !ClientParcels.active(player) && player.isAlive()
                && !player.isSpectator() && !player.isSwimming() && !player.isFallFlying();
    }

    static float raised(AbstractClientPlayer player, float partial) {
        var display = displays.get(player.getId());
        float elapsed = player.level().getGameTime() - display.start() + partial;
        return Showcase.amount(display.phase(), elapsed, display.from());
    }

    private static void input(InputEvent.InteractionKeyMappingTriggered event) {
        var player = Minecraft.getInstance().player;
        if (player != null && event.isAttack() && directPick(player)) {
            event.setSwingHand(false);
            event.setCanceled(true);
            ClientPick.press(player);
            return;
        }
        if (player != null && event.isAttack() && !ClientPrecisionPlanting.active()
                && !visible(player) && player.getMainHandItem().is(Xbgd.SHOVEL.get())) {
            event.setSwingHand(false);
            event.setCanceled(true);
            if (!ClientShovel.active(player)) MealNetwork.send(MealNetwork.Action.SHOVEL_WORK, 0);
            return;
        }
        if (player == null || !visible(player) || (!event.isUseItem() && !event.isAttack())) return;
        event.setSwingHand(false);
        event.setCanceled(true);
        if (holdingRod(player) || holdingNet(player)) return;
        if (holdingPick(player)) {
            if (event.isAttack()) ClientPick.press(player);
            return;
        }
        if (holdingShovel(player)) {
            if (ClientPrecisionPlanting.active()) return;
            if (event.isAttack() && !ClientShovel.active(player)) {
                MealNetwork.send(MealNetwork.Action.SHOVEL_WORK, 0);
            }
            return;
        }
        if (event.isUseItem() && displays.get(player.getId()).phase() == DRAW_PHASE) {
            MealNetwork.send(MealNetwork.Action.STOW_SHOWCASE, 0);
        } else if (event.isAttack() && holdingEdible(player) && displays.get(player.getId()).phase() == DRAW_PHASE
                && (eatRequestAt < 0 || net.minecraft.Util.getMillis() - eatRequestAt > 450)) {
            eatRequestAt = net.minecraft.Util.getMillis();
            MealNetwork.send(MealNetwork.Action.EAT_HELD, displays.get(player.getId()).slot());
        }
    }

    public static void posePlayer(AbstractClientPlayer player, PlayerModel<?> model) {
        float amount = raised(player, Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false));
        var display = displays.get(player.getId());
        boolean crop = Showcase.isCrop(display.item()) || PlantCatalog.contains(display.item());
        float elapsed = player.level().getGameTime() - display.start()
                + Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(false);
        float eat = display.phase() == EAT_PHASE
                ? MealArt.smooth(elapsed / 4f) * (1 - MealArt.smooth((elapsed - 5f) / 7f)) : 0;
        if (display.item().is(Xbgd.ROD.get())) {
            ClientFishing.pose(model, player, amount);
        } else if (display.item().is(Xbgd.NET.get())) {
            ClientNet.pose(player, model, amount);
        } else if (display.item().is(Xbgd.SHOVEL.get())) {
            ClientShovel.pose(player, model, amount);
        } else if (display.item().is(Xbgd.PICK.get())) {
            ClientPick.pose(player, model, amount);
        } else if (Museum.habitat(display.item()) != null) {
            boolean right = player.getMainArm() == HumanoidArm.RIGHT;
            var arm = right ? model.rightArm : model.leftArm;
            arm.xRot = -1.24f * amount;
            arm.yRot = (right ? 0.1f : -0.1f) * amount;
            arm.zRot = (right ? 0.16f : -0.16f) * amount;
        } else if (display.item().is(CUP)) {
            model.rightArm.xRot = (-1.08f - .53f * eat) * amount;
            model.rightArm.yRot = (-.17f - .22f * eat) * amount;
            model.rightArm.zRot = .06f * amount;
        } else if (crop) {
            var arm = model.rightArm;
            arm.xRot = (-1.12f - 0.29f * eat) * amount;
            arm.yRot = (-0.16f - 0.38f * eat) * amount;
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
        if (directPick(player)) {
            GroundToolRender.thirdPerson(player, renderer.getModel(), player.getMainHandItem(), 1, pose, buffers, light);
            return;
        }
        float amount = raised(player, partial);
        var display = displays.get(player.getId());
        if (display.item().is(Xbgd.ROD.get())) {
            ClientFishing.renderHeldRod(player, renderer.getModel(), pose, buffers, light, amount);
            return;
        }
        if (display.item().is(Xbgd.NET.get())) {
            ClientNet.thirdPerson(player, renderer, pose, buffers, light, amount);
            return;
        }
        if (display.item().is(Xbgd.SHOVEL.get()) || display.item().is(Xbgd.PICK.get())) {
            GroundToolRender.thirdPerson(player, renderer.getModel(), display.item(), amount, pose, buffers, light);
            return;
        }
        boolean crop = Showcase.isCrop(display.item()) || PlantCatalog.contains(display.item());
        pose.pushPose();
        if (Museum.habitat(display.item()) != null) {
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
            if (display.item().is(CUP)) {
                pose.translate(grip.x, grip.y, grip.z);
                pose.mulPose(Axis.XP.rotationDegrees(180));
                pose.mulPose(Axis.YP.rotationDegrees(180));
                pose.scale(.57f,.57f,.57f);
                renderItem(player, ItemDisplayContext.NONE, amount, pose, buffers, light);
                pose.popPose();
                return;
            }
            pose.translate(crop ? grip.x : 0, grip.y - (crop ? .29 : .34) * amount, grip.z);
            pose.mulPose(Axis.XP.rotationDegrees(180));
            pose.scale(0.63f, 0.63f, 0.63f);
            renderItem(player, ItemDisplayContext.NONE, amount, pose, buffers, light);
        }
        pose.popPose();
    }

    private static void firstPerson(RenderHandEvent event) {
        var mc = Minecraft.getInstance();
        var player = mc.player;
        if (player == null || player.isInvisible()) return;
        boolean directShovel = !visible(player) && (ClientShovel.watering(player) || ClientPrecisionPlanting.digging())
                && player.getMainHandItem().is(Xbgd.SHOVEL.get());
        if (!visible(player) && !directShovel && !directPick(player)) return;
        event.setCanceled(true);
        if (event.getHand() != InteractionHand.MAIN_HAND) return;
        if (!(mc.getEntityRenderDispatcher().getRenderer(player) instanceof PlayerRenderer renderer)) return;
        if (directShovel || directPick(player)) {
            GroundToolRender.firstPerson(event, player, renderer, player.getMainHandItem(), 1);
            return;
        }
        var display = displays.get(player.getId());
        boolean crop = Showcase.isCrop(display.item()) || PlantCatalog.contains(display.item());
        float amount = raised(player, event.getPartialTick());
        float elapsed = player.level().getGameTime() - display.start() + event.getPartialTick();
        float eat = display.phase() == EAT_PHASE
                ? MealArt.smooth(elapsed / 4f) * (1 - MealArt.smooth((elapsed - 5f) / 7f)) : 0;
        var pose = event.getPoseStack();
        var buffers = event.getMultiBufferSource();
        int light = event.getPackedLight();
        if (display.item().is(Xbgd.ROD.get())) {
            firstPersonRod(event, renderer, player, amount);
            return;
        }
        if (display.item().is(Xbgd.NET.get())) {
            ClientNet.firstPerson(event, player, amount);
            return;
        }
        if (display.item().is(Xbgd.SHOVEL.get()) || display.item().is(Xbgd.PICK.get())) {
            GroundToolRender.firstPerson(event, player, renderer, display.item(), amount);
            return;
        }
        pose.pushPose();
        if (Museum.habitat(display.item()) != null) {
            boolean right = player.getMainArm() == HumanoidArm.RIGHT;
            int side = right ? 1 : -1;
            pose.translate(side * (0.80 - 0.10 * amount), -0.79 + 0.34 * amount, -0.85);
            var tilt = Axis.XP.rotationDegrees(-83).mul(Axis.ZP.rotationDegrees(side * 14));
            pose.mulPose(tilt);
            if (right) renderer.renderRightHand(pose, buffers, light, player);
            else renderer.renderLeftHand(pose, buffers, light, player);
            // The tip of the vanilla arm is at local Y=10; its upward-facing palm is at Z=2.
            var arm = right ? renderer.getModel().rightArm : renderer.getModel().leftArm;
            arm.translateAndRotate(pose);
            boolean slim = player.getSkin().model() == net.minecraft.client.resources.PlayerSkin.Model.SLIM;
            pose.translate(-side * (slim ? .5 : 1) / 16, 8.0 / 16, 2.0 / 16);
            pose.mulPose(tilt.conjugate());
            pose.mulPose(Axis.YP.rotationDegrees(180));
            pose.scale(.55f, .55f, .55f);
            renderItem(player, ItemDisplayContext.NONE, amount, pose, buffers, light);
            pose.popPose();
            return;
        }
        if (display.item().is(CUP)) {
            pose.translate(.79 - .06 * amount - .22 * eat, -.89 + .24 * amount + .17 * eat,
                    -.73 + .18 * eat);
            var frame = new org.joml.Matrix4f(pose.last().pose()).invert();
            pose.pushPose();
            pose.mulPose(Axis.YP.rotationDegrees(14));
            pose.mulPose(Axis.XP.rotationDegrees(-76 - 16 * eat));
            renderer.renderRightHand(pose, buffers, light, player);
            renderer.getModel().rightArm.translateAndRotate(pose);
            var palm = pose.last().pose().transformPosition(-.06f, .55f, .025f, new org.joml.Vector3f());
            frame.transformPosition(palm);
            pose.popPose();
            pose.translate(palm.x, palm.y, palm.z);
            pose.scale(.57f,.57f,.57f);
            renderItem(player, ItemDisplayContext.NONE, amount, pose, buffers, light);
            pose.popPose();
            return;
        }
        double carryOffsetX = crop ? 0.48 * (1 - eat) : 0;
        pose.translate(carryOffsetX - (crop ? 0.12 : 0) * eat, -0.36 * (1 - amount) + 0.19 * eat, 0.24 * eat);
        if (crop) {
            pose.pushPose();
            pose.translate(0.43, -0.73 + 0.1 * amount, -0.81);
            pose.mulPose(Axis.XP.rotationDegrees(-78 - 20 * eat));
            renderer.renderRightHand(pose, buffers, light, player);
            pose.popPose();
            pose.translate(.055, -.39 + .21 * amount, -1.48);
            pose.mulPose(Axis.XP.rotationDegrees(12));
        } else {
            var localFrame = new org.joml.Matrix4f(pose.last().pose()).invert();
            var contact = new org.joml.Vector3f();
            boolean slim = player.getSkin().model() == net.minecraft.client.resources.PlayerSkin.Model.SLIM;
            for (var hand : HumanoidArm.values()) {
                boolean right = hand == HumanoidArm.RIGHT;
                int side = right ? 1 : -1;
                pose.pushPose();
                pose.translate(side * .73, -.72 + .16 * amount, -.82);
                pose.mulPose(Axis.YP.rotationDegrees(side * 24));
                pose.mulPose(Axis.XP.rotationDegrees(-75));
                if (right) renderer.renderRightHand(pose, buffers, light, player);
                else renderer.renderLeftHand(pose, buffers, light, player);
                var arm = right ? renderer.getModel().rightArm : renderer.getModel().leftArm;
                arm.translateAndRotate(pose);
                var palm = pose.last().pose().transformPosition(-side * (slim ? .5f : 1f) / 16,
                        8f / 16, 2f / 16, new org.joml.Vector3f());
                contact.add(localFrame.transformPosition(palm));
                pose.popPose();
            }
            contact.mul(.5f);
            pose.translate(contact.x, contact.y, contact.z);
        }
        pose.scale(0.63f, 0.63f, 0.63f);
        renderItem(player, ItemDisplayContext.NONE, amount, pose, buffers, light);
        pose.popPose();
    }

    private static void firstPersonRod(RenderHandEvent event, PlayerRenderer renderer,
                                       AbstractClientPlayer player, float amount) {
        boolean right = player.getMainArm() == HumanoidArm.RIGHT;
        int side = right ? 1 : -1;
        var pose = event.getPoseStack();
        var buffers = event.getMultiBufferSource();
        int light = event.getPackedLight();
        float lift = Math.clamp(amount, 0, 1.12f);
        // Match the standard first-person empty hand at the endpoints of the draw/stow transition.
        pose.pushPose();
        pose.translate(side * (.64 + .06 * lift), -.60 - .60 * event.getEquipProgress() + .035 * lift, -.72);
        var frame = new org.joml.Matrix4f(pose.last().pose()).invert();
        pose.pushPose();
        pose.mulPose(Axis.YP.rotationDegrees(side * 45));
        pose.translate(-side, 3.6, 3.5);
        pose.mulPose(Axis.ZP.rotationDegrees(side * 120));
        pose.mulPose(Axis.XP.rotationDegrees(200 - 1.25f * lift));
        pose.mulPose(Axis.YP.rotationDegrees(-side * 135));
        pose.translate(side * 5.6, 0, 0);
        if (right) renderer.renderRightHand(pose, buffers, light, player);
        else renderer.renderLeftHand(pose, buffers, light, player);
        var arm = right ? renderer.getModel().rightArm : renderer.getModel().leftArm;
        boolean slim = player.getSkin().model() == net.minecraft.client.resources.PlayerSkin.Model.SLIM;
        arm.translateAndRotate(pose);
        var palm = pose.last().pose().transformPosition(-side * (slim ? .5f : 1f) / 16,
                8.8f / 16, -.06f, new org.joml.Vector3f());
        frame.transformPosition(palm);
        pose.popPose();
        if (lift > 0) {
            pose.translate(palm.x, palm.y, palm.z);
            pose.mulPose(Axis.YP.rotationDegrees(side * (25 + 35 * (1 - lift))));
            pose.mulPose(Axis.XP.rotationDegrees(-78 + 108 * lift));
            FishingRodRender.held(pose, buffers, light, right, .69f * MealArt.smooth(lift / .32f), 0, true,
                    new net.minecraft.world.phys.Vec3(0, -1, 0));
        }
        pose.popPose();
    }

    private static void renderItem(AbstractClientPlayer player, ItemDisplayContext context, float amount,
                                   PoseStack pose, MultiBufferSource buffers, int light) {
        if (amount <= 0) return;
        var mc = Minecraft.getInstance();
        var item = displays.get(player.getId()).item();
        var motion = displays.get(player.getId());
        float age = player.level().getGameTime() - motion.start()
                + mc.getTimer().getGameTimeDeltaPartialTick(false);
        if (motion.phase() == EAT_PHASE) {
            float consumed = MealArt.smooth((age - 4f) / 2f);
            if (!item.is(CUP)) pose.translate(0, -0.30f * amount * consumed, 0);
            amount *= 1 - consumed;
        }
        if (Showcase.isEdible(item)) {
            String clip = motion.phase() == EAT_PHASE ? "eat" : motion.phase() == STOW_PHASE ? "stow"
                    : age < Showcase.DRAW_TICKS ? "draw" : "hold";
            amount = FoodClips.scale(item, clip, age / 20, amount);
            if (amount <= 0) return;
        }
        var data = item.get(DataComponents.CUSTOM_DATA);
        int measured = data == null ? 0 : data.copyTag().getInt("size");
        var fish = AquaticCatalog.of(item);
        float scale = amount;
        if (measured > 0 && ShoreCrab.isSpecimen(item))
            scale *= Math.clamp(measured, 1050, 1800) / (float) ShoreCrab.REFERENCE_SIZE;
        else if (measured > 0 && fish != null && fish.maxSize() > 0) {
            double midpoint = (fish.minSize() + (double) fish.maxSize()) / 2;
            scale *= (float) Math.clamp(measured / midpoint, .8, 1.2);
        }
        pose.scale(scale, scale, scale);
        if (item.is(CUP)) {
            float sip = motion.phase() == EAT_PHASE ? MealArt.smooth(age / 4f) : 0;
            pose.mulPose(Axis.XP.rotationDegrees(-22 * sip));
            // Put the handle opening or the near side of the glass at the palm pivot.
            pose.translate(item.is(CUP_HANDLE) ? -.32 : -.19, .11, -.055);
        } else if (context == ItemDisplayContext.NONE && player == mc.player && mc.options.getCameraType().isFirstPerson()
                && Showcase.isFood(item) && !Showcase.isCrop(item)) {
            float bottom = item.is(Xbgd.SOUP.get()) ? 1.7f : 2f;
            pose.mulPose(Axis.XP.rotationDegrees(17));
            pose.translate(0, (8 - bottom) / 16, 0);
        }
        if (context == ItemDisplayContext.NONE && ShoreCrab.isSpecimen(item)) {
            if (item.is(Xbgd.SPECIMEN_V2.get())) {
                pose.scale(CrabModel.VARIANT_SCALE, CrabModel.VARIANT_SCALE, CrabModel.VARIANT_SCALE);
            }
            pose.translate(0, (8 - 6.86) / 16, 0);
        } else if (context == ItemDisplayContext.NONE && fish != null) {
            pose.translate(0, .32, 0);
        }
        var creature = ShoreSpecies.of(item);
        if (creature != null && LandCreatureModel.hasModel(creature)) {
            pose.translate(0, .10, 0);
            pose.scale(.62f, .62f, .62f);
            LandCreatureModel.render(creature, pose, buffers, light, age, 0, false, false);
        } else {
            mc.getItemRenderer().renderStatic(player, item, context, false, pose,
                    buffers, player.level(), light, OverlayTexture.NO_OVERLAY, player.getId());
        }
        FoodSteam.render(item, age + (player.getId() & 31), Math.clamp(amount, 0f, 1f), pose, buffers, light);
    }

    private static void renderHeldHud(net.minecraft.client.gui.GuiGraphics gui) {
        var mc = Minecraft.getInstance();
        if (mc.player == null || mc.options.hideGui || mc.screen != null) return;
        var display = displays.get(mc.player.getId());
        if (!holdingEdible(mc.player)) return;
        int x = gui.guiWidth() - 79;
        int y = ToolWheel.actionRowY(gui);
        MealArt.icon(gui, "held_fork", x-15, y-15, 30);
        MealArt.roundedPanel(gui,x-6,y+9,12,15,5,MealArt.DARK);
        MealArt.roundedPanel(gui,x-4,y+11,8,11,3,MealArt.LIGHT);
        gui.fill(x-4,y+11,x,y+16,MealArt.CHECK);
        gui.fill(x,y+10,x+1,y+16,MealArt.DARK);
        gui.fill(x-4,y+16,x+4,y+17,MealArt.DARK);
        var meal = MealState.Meal.fromSlot(display.slot());
        var entry = MealNetwork.clientBackpack.get(display.slot());
        String count = meal != null && display.item().is(meal.item()) ? MealNetwork.clientState.count(meal).toString()
                : Long.toString(entry != null ? entry.count() : display.count());
        gui.drawString(mc.font, count, x+8, y+12, MealArt.LIGHT, true);
    }

    static boolean holdingEdible(AbstractClientPlayer player) {
        var display = displays.get(player.getId());
        return visible(player) && display.phase() != STOW_PHASE && Showcase.isEdible(display.item());
    }

    static boolean holdingRod(AbstractClientPlayer player) {
        return visible(player) && displays.get(player.getId()).phase() == DRAW_PHASE
                && displays.get(player.getId()).item().is(Xbgd.ROD.get());
    }

    static boolean holdingNet(AbstractClientPlayer player) {
        return visible(player) && displays.get(player.getId()).phase() == DRAW_PHASE
                && displays.get(player.getId()).item().is(Xbgd.NET.get());
    }

    static boolean holdingShovel(AbstractClientPlayer player) {
        return visible(player) && displays.get(player.getId()).phase() == DRAW_PHASE
                && displays.get(player.getId()).item().is(Xbgd.SHOVEL.get());
    }

    public static boolean directPick(AbstractClientPlayer player) {
        return !visible(player) && !ClientParcels.active(player) && !player.isSpectator()
                && player.getMainHandItem().is(Xbgd.PICK.get());
    }

    static boolean holdingPick(AbstractClientPlayer player) {
        return visible(player) && displays.get(player.getId()).phase() == DRAW_PHASE
                && displays.get(player.getId()).item().is(Xbgd.PICK.get());
    }
}
