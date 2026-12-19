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
    private static boolean mealKeyWasDown;
    private static StrengthHudMotion strengthHud = new StrengthHudMotion();

    public ClientMeals(IEventBus bus, net.neoforged.fml.ModContainer container) {
        container.registerExtensionPoint(net.neoforged.neoforge.client.gui.IConfigScreenFactory.class,
                (mod,parent) -> new PlanetSettings(parent));
        PlanetSettings.register(container);
        bus.addListener(ClientCropEffects::registerModels);
        bus.addListener(ClientCropEffects::registerParticles);
        bus.addListener(ItemStyleModel::register);
        bus.addListener((RegisterKeyMappingsEvent event) -> event.register(MEAL_KEY));
        bus.addListener((RegisterGuiLayersEvent event) ->
                event.registerAboveAll(Xbgd.id("strength"), (gui, delta) -> renderHud(gui)));
        bus.addListener((EntityRenderersEvent.RegisterRenderers event) -> {
            event.registerBlockEntityRenderer(MarketStand.SIGN.get(),ctx->new MarketRenderer());
            event.registerBlockEntityRenderer(DriftingStar.TYPE.get(), ctx -> (star, dt, pose, buffers, light, overlay) -> {
                pose.pushPose();
                pose.translate(.5, 0, .5);
                MeteorRenderer.drifting(star.getLevel(), star.getBlockPos(), dt, pose, buffers);
                pose.popPose();
            });
            event.registerBlockEntityRenderer(CarpetFurniture.TYPE.get(), ctx -> (layers, dt, pose, buffers, light, overlay) -> {
                var renderer = Minecraft.getInstance().getBlockRenderer();
                if (!layers.bottom.isAir()) renderer.renderSingleBlock(layers.bottom, pose, buffers, light, overlay);
                pose.pushPose();
                pose.translate(0, CarpetFurniture.HEIGHT, 0);
                renderer.renderSingleBlock(layers.upper, pose, buffers, light, overlay);
                pose.popPose();
            });
            event.registerBlockEntityRenderer(SeasonCrop.TYPE.get(), ClientCropEffects::new);
            event.registerBlockEntityRenderer(OrchardTree.TYPE.get(), ctx -> new OrchardRenderer());
            event.registerEntityRenderer(Xbgd.CRAB.get(), CrabRenderer::new);
            event.registerEntityRenderer(Xbgd.SCHOOL.get(),net.minecraft.client.renderer.entity.CodRenderer::new);
            event.registerEntityRenderer(Xbgd.MEDIUM_FISH.get(),net.minecraft.client.renderer.entity.CodRenderer::new);
            event.registerEntityRenderer(Xbgd.LARGE_FISH.get(),net.minecraft.client.renderer.entity.CodRenderer::new);
            AquaticSpawns.forEachType(type -> event.registerEntityRenderer(type, net.minecraft.client.renderer.entity.CodRenderer::new));
            event.registerEntityRenderer(Xbgd.CRAB_V2.get(), CrabRenderer::new);
            for (var species : ShoreSpecies.all()) event.registerEntityRenderer(species.entity.get(), CrabRenderer::new);
            event.registerEntityRenderer(Xbgd.METEOR.get(), MeteorRenderer::new);
        });
        bus.addListener(CrabModel::register);
        ClientTongs.register(bus);
        ClientNet.register();
        ClientShovel.register(bus);
        ClientPick.register();
        ClientOrbitStars.register();
        ClientCatchInspection.register();
        ClientCatchNotice.register();
        ClientExhaustion.register();
        ToolWheel.register(bus);
        FishingGuide.register(bus);
        ClientParcels.register(bus);
        ClientPlacement.register();
        ClientShowcase.register(bus);
        ClientBackpack.register();
        StoryClient.register();
        NeoForge.EVENT_BUS.addListener(ClientMeals::tick);
        NeoForge.EVENT_BUS.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> {
            pressedAt = openingAt = hintAt = -1;
            mealKeyWasDown = false;
            MealNetwork.clientState = new MealState();
            strengthHud = new StrengthHudMotion();
        });
        NeoForge.EVENT_BUS.addListener((RenderGuiEvent.Post event) -> FarmScreen.hint(event.getGuiGraphics()));
        NeoForge.EVENT_BUS.addListener((RenderGuiEvent.Pre event) -> {
            if (Minecraft.getInstance().screen instanceof MealScreen
                    || Minecraft.getInstance().screen instanceof MarketScreen
                    || Minecraft.getInstance().screen instanceof FarmScreen
                    || Minecraft.getInstance().screen instanceof ClientDialogScreen
                    || Minecraft.getInstance().screen instanceof StoryScreen
                    || Minecraft.getInstance().screen instanceof StoryEditor) event.setCanceled(true);
        });
    }

    private static void tick(ClientTickEvent.Post event) {
        Minecraft mc = Minecraft.getInstance();
        long now = Util.getMillis();
        boolean keyDown = MEAL_KEY.isDown();
        boolean wasDown = mealKeyWasDown;
        mealKeyWasDown = keyDown;
        boolean clicked = false;
        while (MEAL_KEY.consumeClick()) clicked = true;
        if (!hudAllowed(mc) || mc.getConnection() == null || !strengthHud.visible(now)
                || ClientExhaustion.movementLocked(mc.player)) {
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
        if (clicked && !wasDown && pressedAt < 0) {
            pressedAt = now;
        }
        if (pressedAt >= 0 && now - pressedAt >= HOLD_MS && keyDown) {
            pressedAt = -1;
            openingAt = now;
            hintAt = -1;
        } else if (pressedAt >= 0 && !keyDown) {
            pressedAt = -1;
            if (MealNetwork.clientState.firstCarried() == 0) {
                if (hintAt < 0 || now - hintAt >= HINT_MS) hintAt = now;
            } else {
                MealNetwork.send(MealNetwork.Action.EAT, 0);
            }
        }
    }

    static void syncStrength(MealState meals) {
        strengthHud.sync(meals.strength(), meals.capacity(), Util.getMillis());
        if (meals.firstCarried() != 0) hintAt = -1;
    }

    static void exhausted() {
        strengthHud.exhausted(Util.getMillis());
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
        if (!hudAllowed(mc)) return;
        long now = Util.getMillis();
        if (strengthHud.visible(now)) renderStrengthHint(gui, mc, now);
        if (!ClientPrecisionPlanting.active()) {
            renderStrengthGauge(gui, gui.guiWidth() - 46, ToolWheel.actionRowY(gui) - 50, now);
        }
    }

    private static boolean hudAllowed(Minecraft mc) {
        return mc.player != null && mc.player.isAlive() && !mc.player.isSpectator()
                && mc.screen == null && !mc.options.hideGui && !ClientFishing.active()
                && !ClientCatchInspection.active() && !ClientPlacement.active();
    }

    static void renderPrecisionStrength(GuiGraphics gui, int x, int y) {
        renderStrengthGauge(gui, x, y, Util.getMillis());
    }

    private static void renderStrengthGauge(GuiGraphics gui, int x, int y, long now) {
        Minecraft mc = Minecraft.getInstance();
        MealState meals = MealNetwork.clientState;
        strengthHud.frame(now);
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
        int nextSlot = meals.firstCarried();
        var next = MealState.Meal.fromSlot(nextSlot);
        var stored = MealNetwork.clientBackpack.get(nextSlot);
        gui.setColor(1, 1, 1, opacity);
        if (stored != null) BackpackScreen.drawItem(gui, stored.stack(), x, y - 1, 26);
        else if (next == null) MealArt.icon(gui, "utensils", x - 8, y - 10, 16);
        else MealArt.icon(gui, next.id, x - 13, y - 14, 26);
        gui.setColor(1, 1, 1, 1);
        if (next != null) MealArt.count(gui, mc.font, meals.count(next), x + 20, y + 7, 38, opacity);
        else if (stored != null) MealArt.count(gui, mc.font, java.math.BigInteger.valueOf(stored.count()), x + 20, y + 7, 38, opacity);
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
        var hold = Component.translatable("message.xbgd.hold_meal_key").withColor(0xD7A534);
        var strengthHint = Component.translatable("message.xbgd.empty_meal_pouch", hold)
                .withStyle(net.minecraft.ChatFormatting.BOLD);
        var lines = mc.font.split(strengthHint, maxTextWidth);
        int width = lines.stream().mapToInt(mc.font::width).max().orElse(0) + 22;
        int height = lines.size() * mc.font.lineHeight + 10;
        float enter = MealArt.smooth(age / 165f);
        int y = 40 - Math.round((height + 8) * (1 - enter));
        MealArt.roundedPanel(gui, center - width / 2, y, width, height, height / 2,
                ToolWheel.color(0xCC352D24, opacity));
        for (var line : lines) {
            gui.drawString(mc.font, line, center - mc.font.width(line) / 2, y + 5, ToolWheel.color(MealArt.LIGHT, opacity), false);
            y += mc.font.lineHeight;
        }
    }

    private static final class CrabRenderer extends EntityRenderer<ShoreCrab> {
        private static final ResourceLocation CATCH_HINT = Xbgd.id("textures/gui/catch_hint.png");
        private static final ResourceLocation NET_CATCH_HINT = Xbgd.id("textures/gui/butterfly_catch_hint.png");
        private final CrabModel model = new CrabModel();

        private CrabRenderer(EntityRendererProvider.Context context) { super(context); shadowRadius = 0.19f; }

        @Override public ResourceLocation getTextureLocation(ShoreCrab crab) {
            var species = crab.species();
            if (species != null && LandCreatureModel.hasModel(species)) return LandCreatureModel.texture(species.id);
            if (species != null) return Xbgd.id("textures/item/" + species.id + "_icon.png");
            return Xbgd.id(crab.isVariant() ? "textures/item/orange_spotted_shore_crab_specimen_model.png"
                    : "textures/item/shore_crab_specimen.png");
        }

        @Override public void render(ShoreCrab crab, float yaw, float tick, PoseStack pose,
                                     MultiBufferSource buffers, int light) {
            var species = crab.species();
            if (species != null && renderPrawnBurrow(crab, species, yaw, tick, pose, buffers, light)) return;
            float escapeAge = crab.shellEscapeAge(tick);
            float opacity = 1 - MealArt.smooth((escapeAge - ShellEscape.FADE_TICKS)
                    / (ShellEscape.END_TICKS - ShellEscape.FADE_TICKS));
            shadowStrength = opacity;
            if (species != null && crab.reefResident()) {
                float exposure = crab.reefExposure(tick);
                shadowStrength = exposure * .5f;
                if (exposure <= 0) return;
                renderReefResident(crab, species, yaw, tick, exposure, pose, buffers, light);
                if (crab.burrowMotion()) return;
            } else if (species != null && escapeAge >= 0) {
                if (opacity > 0 && (opacity == 1 || !ClientFishing.isIrisShadowPass()))
                    renderShellEscape(crab, species, yaw, escapeAge, opacity, pose, buffers, light);
            } else if (species == null) {
                float size = (float) crab.sizeCm100() / ShoreCrab.REFERENCE_SIZE;
                pose.pushPose();
                pose.translate(0, (crab.isVariant() ? 0.042 : 0.13) * size, 0);
                pose.mulPose(Axis.YP.rotationDegrees(270 - yaw));
                pose.scale(size, size, size);
                model.render(crab, tick, pose, buffers, light);
                pose.popPose();
            } else {
                pose.pushPose();
                var face = crab.trunkFace();
                boolean flying = species.airborne() && !crab.onGround();
                float age = crab.tickCount + tick;
                float stride = Math.clamp(crab.walkAnimation.speed(tick) * (species.motion == null ? 1.9f : 3.5f), 0, 1);
                float action = species.grasshopper() ? crab.grassHopPhase(tick)
                        : species.motion == null ? -1 : crab.coastalAction(tick);
                if (species.motion == ShoreMotion.TIGER_PRAWN) action = crab.coastalGuardAge(tick);
                if (face != null) {
                    pose.translate(-face.getStepX() * crab.getBbWidth() * .48, 0,
                            -face.getStepZ() * crab.getBbWidth() * .48);
                    pose.mulPose(Axis.YP.rotationDegrees(face.toYRot()));
                    pose.mulPose(Axis.XP.rotationDegrees(90));
                    stride = Math.clamp((float)Math.abs(crab.getY() - crab.yo) * 42, 0, 1);
                } else if (LandCreatureModel.hasModel(species)) {
                    float lateral = crab.sideWalk() ? 90 : 0;
                    if (species.motion == ShoreMotion.SWIM_CRAB && action >= 0) lateral = 0;
                    if (species.motion == ShoreMotion.TIGER_PRAWN && crab.isFleeing()) lateral = 180;
                    pose.mulPose(Axis.YP.rotationDegrees(180 - yaw + lateral));
                    if (flying) pose.translate(0, .026 * Math.sin(age * .34), 0);
                    if (species.grasshopper() && action >= 0)
                        pose.mulPose(Axis.XP.rotationDegrees(CreatureClips.rotation(
                                "animation.creature.grasshop", "body", action, 0)));
                } else {
                    pose.mulPose(entityRenderDispatcher.cameraOrientation());
                    pose.translate(0, stride * .035 * Math.abs(Math.sin(age * .65)), 0);
                }
                float scale = specimenScale(crab, species);
                pose.scale(scale, scale, scale);
                float roll = crab.urchinRollAge(tick);
                if (roll >= 0) applyUrchinRoll(pose, roll);
                if (LandCreatureModel.hasModel(species))
                    LandCreatureModel.render(species, pose, buffers, light, age, stride, flying, face != null,
                            action, crab.isFleeing());
                else if (!ClientFishing.isIrisShadowPass()) LandCreatureModel.renderCoastalSprite(species, pose, buffers, light);
                pose.popPose();
            }
            if (escapeAge >= ShellEscape.FADE_TICKS) return;
            if (!ClientCatchInspection.active() && !ClientFishing.isIrisShadowPass()) {
                boolean net = ClientNet.hint(crab);
                if (ClientTongs.showsCatchHint(crab) || net)
                    renderCatchHint(crab, pose, buffers, net ? NET_CATCH_HINT : CATCH_HINT);
            }
            super.render(crab, yaw, tick, pose, buffers, light);
        }

        private static void applyUrchinRoll(PoseStack pose, float age) {
            float phase = age / UrchinRoll.DURATION_TICKS;
            String clip = "animation.shore_urchin.roll";
            pose.translate(0, .25 + CreatureClips.position(clip, "body", phase, 1) / 16, 0);
            pose.mulPose(Axis.XP.rotationDegrees(CreatureClips.rotation(clip, "body", phase, 0)));
            pose.translate(0, -.25, 0);
        }

        private void renderReefResident(ShoreCrab crab, ShoreSpecies species, float yaw, float tick, float exposure,
                                        PoseStack pose, MultiBufferSource buffers, int light) {
            // The animal faces local -Z. Back into the rock, never downward through the sand.
            float peek = (Math.floorMod(crab.level().getGameTime() + crab.getId() * 17L, ReefHabitat.PEEK_TICKS)
                    + tick) / ReefHabitat.PEEK_TICKS;
            float hidden = 1 - exposure;
            float scale = specimenScale(crab, species);
            pose.pushPose();
            pose.mulPose(Axis.YP.rotationDegrees(180 - yaw));
            pose.scale(scale, scale, scale);
            pose.translate(0, (CreatureClips.position(ReefHabitat.PEEK, "body", peek, 1) * exposure
                            + CreatureClips.position(ReefHabitat.HIDE, "body", hidden, 1)) / 16,
                    (CreatureClips.position(ReefHabitat.PEEK, "body", peek, 2) * exposure
                            + CreatureClips.position(ReefHabitat.HIDE, "body", hidden, 2)) / 16);
            pose.mulPose(Axis.XP.rotationDegrees(CreatureClips.rotation(ReefHabitat.PEEK, "body", peek, 0) * exposure
                    + CreatureClips.rotation(ReefHabitat.HIDE, "body", hidden, 0)));
            LandCreatureModel.renderPrawnBurrow(species, pose, buffers, light,
                    hidden > 0 ? ReefHabitat.HIDE : ReefHabitat.PEEK, hidden > 0 ? hidden : peek);
            pose.popPose();
        }

        private boolean renderPrawnBurrow(ShoreCrab crab, ShoreSpecies species, float yaw, float tick,
                                          PoseStack pose, MultiBufferSource buffers, int light) {
            float digging = crab.burrowAge(tick), emerging = crab.emergeAge(tick);
            if (digging < 0 && emerging < 0) return false;
            boolean entry = digging >= 0;
            float phase = entry ? digging / PrawnBurrow.DIG_TICKS : emerging / PrawnBurrow.EMERGE_TICKS;
            shadowStrength = 0;
            if (entry && phase >= 1) return true;
            String clip = entry ? PrawnBurrow.DIG : PrawnBurrow.EMERGE;
            pose.pushPose();
            float scale = specimenScale(crab, species);
            pose.scale(scale, scale, scale);
            pose.translate(0, CreatureClips.position(clip, "body", phase, 1) / 16, 0);
            if (LandCreatureModel.hasModel(species)) {
                pose.mulPose(Axis.YP.rotationDegrees(180 - yaw));
                pose.mulPose(Axis.XP.rotationDegrees(CreatureClips.rotation(clip, "body", phase, 0)));
                LandCreatureModel.renderPrawnBurrow(species, pose, buffers, light, clip, phase);
            } else if (!ClientFishing.isIrisShadowPass()) {
                pose.mulPose(entityRenderDispatcher.cameraOrientation());
                LandCreatureModel.renderCoastalSprite(species, pose, buffers, light);
            }
            pose.popPose();
            return true;
        }

        private static float specimenScale(ShoreCrab crab, ShoreSpecies species) {
            float scale = crab.getBbWidth() * 1.45f;
            return crab.sizeCm100() <= 0 ? scale
                    : scale * Math.clamp(crab.sizeCm100() / (float) species.referenceSize(), .75f, 1.25f);
        }

        private void renderShellEscape(ShoreCrab crab, ShoreSpecies species, float yaw, float age, float opacity,
                                       PoseStack pose, MultiBufferSource buffers, int light) {
            String clip;
            float phase;
            if (age < ShellEscape.STARTLE_TICKS) {
                clip = "animation.shore_escape.startle";
                phase = age / ShellEscape.STARTLE_TICKS;
            } else if (age < ShellEscape.BOLT_TICKS) {
                clip = "animation.shore_escape.hop";
                phase = (age - ShellEscape.STARTLE_TICKS) / ShellEscape.HOP_TICKS;
            } else {
                clip = "animation.shore_escape.settle";
                phase = (age - ShellEscape.BOLT_TICKS) / (ShellEscape.FADE_TICKS - ShellEscape.BOLT_TICKS);
            }
            pose.pushPose();
            if (LandCreatureModel.hasModel(species)) pose.mulPose(Axis.YP.rotationDegrees(180 - yaw));
            else pose.mulPose(entityRenderDispatcher.cameraOrientation());
            float scale = specimenScale(crab, species);
            pose.scale(scale, scale, scale);
            float bob = CreatureClips.position(clip, "body", phase, 1) / 16;
            pose.translate(0, age >= ShellEscape.STARTLE_TICKS && age < ShellEscape.BOLT_TICKS ? bob * .35f : bob, 0);
            pose.mulPose(Axis.ZP.rotationDegrees(CreatureClips.rotation(clip, "body", phase, 2)));
            pose.mulPose(Axis.XP.rotationDegrees(CreatureClips.rotation(clip, "body", phase, 0)));
            LandCreatureModel.renderEscapingShell(species, pose, buffers, light, opacity);
            pose.popPose();
        }

        private void renderCatchHint(ShoreCrab crab, PoseStack pose, MultiBufferSource buffers, ResourceLocation icon) {
            pose.pushPose();
            pose.translate(0, crab.getBbHeight() + 0.23, 0);
            pose.mulPose(entityRenderDispatcher.cameraOrientation());
            var part = pose.last();
            var vertices = buffers.getBuffer(RenderType.entityCutoutNoCull(icon));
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
