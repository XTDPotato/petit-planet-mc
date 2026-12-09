package xbgd;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.Util;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.Item;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.common.Mod;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.EntityRenderersEvent;
import net.neoforged.neoforge.client.event.RegisterGuiLayersEvent;
import net.neoforged.neoforge.client.event.RegisterKeyMappingsEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;

@Mod(value = Xbgd.ID, dist = Dist.CLIENT)
public final class ClientMeals {
    private static final long HOLD_MS = 500;
    private static final long SHRINK_MS = 120;
    private static final long HINT_MS = 2850;
    static final KeyMapping MEAL_KEY = new KeyMapping("key.xbgd.meals",
            InputConstants.Type.KEYSYM, GLFW.GLFW_KEY_Z, "key.categories.xbgd");
    private static long pressedAt = -1;
    private static long openingAt = -1;
    private static long hintAt = -1;
    private static Component strengthHint;
    private static StrengthHudMotion strengthHud = new StrengthHudMotion();
    private static Item lastHeldItem;
    private static int lastHeldSlot = -1;

    public ClientMeals(IEventBus bus) {
        bus.addListener((RegisterKeyMappingsEvent event) -> event.register(MEAL_KEY));
        bus.addListener((RegisterGuiLayersEvent event) ->
                event.registerAboveAll(Xbgd.id("strength"), (gui, delta) -> renderHud(gui)));
        bus.addListener((EntityRenderersEvent.RegisterRenderers event) ->
                event.registerEntityRenderer(Xbgd.CRAB.get(), CrabRenderer::new));
        bus.addListener(CrabModel::register);
        ClientTongs.register(bus);
        ClientExhaustion.register();
        ToolWheel.register(bus);
        ClientParcels.register(bus);
        ClientShowcase.register(bus);
        ClientBackpack.register();
        NeoForge.EVENT_BUS.addListener(ClientMeals::tick);
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> {
            pressedAt = openingAt = hintAt = -1;
            strengthHint = null;
            lastHeldItem = null;
            lastHeldSlot = -1;
            MealNetwork.clientState = new MealState();
            strengthHud = new StrengthHudMotion();
        });
        NeoForge.EVENT_BUS.addListener((RenderGuiEvent.Pre event) -> {
            if (Minecraft.getInstance().screen instanceof MealScreen
                    || Minecraft.getInstance().screen instanceof ClientDialogScreen) event.setCanceled(true);
        });
    }

    private static void tick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.getConnection() == null) {
            pressedAt = -1;
            openingAt = -1;
            return;
        }

        long now = Util.getMillis();
        if (mc.player.isAlive() && !mc.player.isSpectator()) {
            var held = ClientTongs.equipped(mc.player) ? Xbgd.TONGS.get().getDefaultInstance() : mc.player.getMainHandItem();
            int slot = mc.player.getInventory().selected;
            if (held.getItem() != lastHeldItem || slot != lastHeldSlot) {
                if (ToolWheel.isTool(held)) strengthHud.equip(now);
                lastHeldItem = held.getItem();
                lastHeldSlot = slot;
            }
        }
        boolean clicked = false;
        while (MEAL_KEY.consumeClick()) clicked = true;
        if (mc.screen != null || !mc.player.isAlive() || mc.player.isSpectator()) {
            pressedAt = -1;
            openingAt = -1;
            return;
        }
        if (openingAt >= 0) {
            if (now - openingAt >= SHRINK_MS) {
                openingAt = -1;
                mc.setScreen(new MealScreen());
            }
            return;
        }
        if (clicked && pressedAt < 0) {
            pressedAt = now;
            strengthHud.wake(now);
        }
        if (pressedAt >= 0 && now - pressedAt >= HOLD_MS && MEAL_KEY.isDown()) {
            pressedAt = -1;
            openingAt = now;
        } else if (pressedAt >= 0 && !MEAL_KEY.isDown()) {
            pressedAt = -1;
            MealNetwork.send(MealNetwork.Action.EAT, 0);
        }
    }

    static void restoreHud() {
        strengthHud.reopen(Util.getMillis());
    }

    static void syncStrength(MealState meals) {
        strengthHud.sync(meals.strength(), meals.capacity(), Util.getMillis());
        if (meals.strength() >= MealState.CATCH_COST) hintAt = -1;
    }

    static void toolUsed() {
        strengthHud.wake(Util.getMillis());
    }

    static void showStrengthHint(int strength) {
        long now = Util.getMillis();
        if (hintAt < 0 || now - hintAt >= HINT_MS) hintAt = now;
        strengthHint = Component.translatable(strength == 0
                ? "message.xbgd.no_strength_hint" : "message.xbgd.not_enough_strength");
    }

    static float holdProgress(long now) {
        return openingAt >= 0 ? 1 : pressedAt < 0 ? 0 : Math.clamp((now - pressedAt) / (float) HOLD_MS, 0, 1);
    }

    static float hudOpacity(long now) {
        float opacity = strengthHud.opacity(now);
        if (openingAt >= 0) opacity *= 1 - MealArt.smooth((now - openingAt) / (float) SHRINK_MS);
        return opacity;
    }

    private static void renderHud(GuiGraphics gui) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || !mc.player.isAlive() || mc.player.isSpectator()
                || mc.options.hideGui || mc.screen instanceof MealScreen) return;
        MealState meals = MealNetwork.clientState;
        long now = Util.getMillis();
        strengthHud.frame(now);
        if (mc.screen == null) renderStrengthHint(gui, mc, now);
        int x = gui.guiWidth() - 46;
        int y = gui.guiHeight() - 64;
        float scale = strengthHud.scale(now) * strengthHud.warningScale(now);
        float opacity = hudOpacity(now);
        if (openingAt >= 0) {
            scale *= MealArt.springIn(1 - (now - openingAt) / (float) SHRINK_MS);
        }
        if (scale < 0.01f || opacity < 0.02f) return;
        gui.pose().pushPose();
        gui.pose().translate(x, y, 0);
        gui.pose().scale(scale, scale, 1);
        gui.pose().translate(-x, -y, 0);
        float trackOpacity = opacity * (strengthHud.low() ? 0.5f : 1f);
        MealArt.disc(gui, x, y, 17, ToolWheel.color(0x9C404857, trackOpacity));
        MealArt.arc(gui, x, y, strengthHud.fill(), trackOpacity);
        String amount = Integer.toString(strengthHud.displayed());
        int numberX = x - 25 - mc.font.width(amount) / 2;
        int numberColor = strengthHud.low() ? 0xFFFF4F4F : MealArt.LIGHT;
        gui.pose().pushPose();
        gui.pose().translate(numberX, y, 0);
        float numberScale = strengthHud.numberScale(now);
        gui.pose().scale(numberScale, numberScale, 1);
        gui.drawString(mc.font, amount, -mc.font.width(amount) / 2, -4, ToolWheel.color(numberColor, opacity), true);
        gui.pose().popPose();
        var next = meals.nextMeal();
        gui.setColor(1, 1, 1, opacity);
        if (next == null) MealArt.icon(gui, "utensils", x - 8, y - 10, 16);
        else MealArt.icon(gui, next.id, x - 13, y - 14, 26);
        gui.setColor(1, 1, 1, 1);
        if (next != null) MealArt.count(gui, mc.font, meals.count(next), x + 20, y + 7, 38, opacity);
        var key = MEAL_KEY.getTranslatedKeyMessage();
        int keyWidth = mc.font.width(key);
        gui.fill(x - keyWidth / 2 - 3, y + 14, x + (keyWidth + 1) / 2 + 3, y + 25, ToolWheel.color(0xFF53493B, opacity));
        gui.drawCenteredString(mc.font, key, x, y + 16, ToolWheel.color(MealArt.LIGHT, opacity));
        float held = holdProgress(now);
        if (held > 0) MealArt.holdRing(gui, x + 15, y - 15, held, opacity);
        gui.pose().popPose();
    }

    private static void renderStrengthHint(GuiGraphics gui, Minecraft mc, long now) {
        if (hintAt < 0) return;
        long age = now - hintAt;
        if (age >= HINT_MS) return;
        float opacity = MealArt.smooth(age / 165f) * MealArt.smooth((HINT_MS - age) / 250f);
        if (opacity < 0.02f) return;
        int center = gui.guiWidth() / 2;
        int maxTextWidth = Math.min(gui.guiWidth() - 36, 320);
        var lines = mc.font.split(strengthHint, maxTextWidth);
        int width = lines.stream().mapToInt(mc.font::width).max().orElse(0) + 22;
        int height = lines.size() * mc.font.lineHeight + 10;
        int y = Math.max(14, gui.guiHeight() / 6) - Math.round(4 * (1 - MealArt.smooth(age / 165f)));
        MealArt.roundedPanel(gui, center - width / 2, y, width, height, 8, ToolWheel.color(0xD9342D28, opacity));
        for (var line : lines) {
            gui.drawString(mc.font, line, center - mc.font.width(line) / 2, y + 5, ToolWheel.color(MealArt.LIGHT, opacity), false);
            y += mc.font.lineHeight;
        }
    }

    private static final class CrabRenderer extends EntityRenderer<ShoreCrab> {
        private static final ResourceLocation CATCH_HINT = Xbgd.id("textures/gui/catch_hint.png");
        private final CrabModel model = new CrabModel();

        private CrabRenderer(EntityRendererProvider.Context context) { super(context); shadowRadius = 0.19f; }

        @Override public ResourceLocation getTextureLocation(ShoreCrab crab) {
            return Xbgd.id("textures/item/shore_crab_specimen.png");
        }

        @Override public void render(ShoreCrab crab, float yaw, float tick, PoseStack pose,
                                     MultiBufferSource buffers, int light) {
            float size = (float) crab.sizeCm100() / ShoreCrab.REFERENCE_SIZE;
            pose.pushPose();
            pose.translate(0, 0.13 * size, 0);
            pose.mulPose(Axis.YP.rotationDegrees(270 - yaw));
            pose.scale(size, size, size);
            model.render(crab, tick, pose, buffers, light);
            pose.popPose();
            if (ClientTongs.showsCatchHint(crab)) renderCatchHint(crab, pose, buffers);
            super.render(crab, yaw, tick, pose, buffers, light);
        }

        private void renderCatchHint(ShoreCrab crab, PoseStack pose, MultiBufferSource buffers) {
            pose.pushPose();
            pose.translate(0, crab.getBbHeight() + 0.23, 0);
            pose.mulPose(entityRenderDispatcher.cameraOrientation());
            var part = pose.last();
            var vertices = buffers.getBuffer(RenderType.entityCutoutNoCull(CATCH_HINT));
            vertices.addVertex(part, -0.15f, 0, 0).setUv(0, 1).setColor(-1)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(part, 0, 0, 1);
            vertices.addVertex(part, 0.15f, 0, 0).setUv(1, 1).setColor(-1)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(part, 0, 0, 1);
            vertices.addVertex(part, 0.15f, 0.30f, 0).setUv(1, 0).setColor(-1)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(part, 0, 0, 1);
            vertices.addVertex(part, -0.15f, 0.30f, 0).setUv(0, 0).setColor(-1)
                    .setOverlay(OverlayTexture.NO_OVERLAY).setLight(LightTexture.FULL_BRIGHT).setNormal(part, 0, 0, 1);
            pose.popPose();
        }
    }
}
