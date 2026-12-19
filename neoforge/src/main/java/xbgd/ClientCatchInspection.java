package xbgd;

import net.minecraft.Util;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.Camera;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.phys.Vec3;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.ClientPlayerNetworkEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.client.event.RenderGuiLayerEvent;
import net.neoforged.neoforge.client.event.RenderHighlightEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;

public final class ClientCatchInspection {
    private static TongsMotion shore;
    private static NetCapture.Inspection net;
    private static CameraType previous;
    private static FishingCatchDialog dialog;
    private static boolean finishing;

    public record Shot(Vec3 position, float yaw, float pitch) {}

    static void register() {
        var bus = NeoForge.EVENT_BUS;
        bus.addListener((ClientTickEvent.Post event) -> tick());
        bus.addListener((ClientPlayerNetworkEvent.LoggingOut event) -> reset());
        bus.addListener((RenderGuiLayerEvent.Pre event) -> {
            if (active()) event.setCanceled(true);
        });
        bus.addListener((RenderHighlightEvent.Block event) -> {
            if (active()) event.setCanceled(true);
        });
        bus.addListener((RenderGuiEvent.Post event) -> {
            var mc = Minecraft.getInstance();
            if (dialog != null && mc.screen == null && !mc.options.hideGui)
                dialog.render(event.getGuiGraphics(), mc.font, Util.getMillis());
        });
        bus.addListener((InputEvent.MouseScrollingEvent event) -> {
            if (active() && Minecraft.getInstance().screen == null) event.setCanceled(true);
        });
        bus.addListener(EventPriority.HIGHEST, (InputEvent.MouseButton.Pre event) -> {
            var mc = Minecraft.getInstance();
            if (!active() || mc.screen != null) return;
            if (event.getAction() == GLFW.GLFW_PRESS && mc.options.keyAttack.matchesMouse(event.getButton())) advance();
            event.setCanceled(true);
        });
        bus.addListener((InputEvent.Key event) -> {
            var mc = Minecraft.getInstance();
            if (!active() || mc.screen != null || event.getAction() != GLFW.GLFW_PRESS) return;
            if (mc.options.keyAttack.matches(event.getKey(), event.getScanCode())) advance();
        });
    }

    public static boolean active() { return shore != null || net != null; }
    public static boolean blocksKey(InputConstants.Key key) {
        return active() && Minecraft.getInstance().screen == null
                && key.getValue() != GLFW.GLFW_KEY_ESCAPE;
    }
    static FishingCatchDialog dialog() { return dialog; }

    static void sync(TongsMotion next) {
        if (next == null || !next.inspecting()) {
            if (shore != null) reset();
            return;
        }
        begin();
        shore = next;
        updateExit(next.finishAt());
    }

    static void sync(NetCapture.Inspection next) {
        if (next.stack().isEmpty()) {
            if (net != null) reset();
            return;
        }
        begin();
        net = next;
        updateExit(next.finishAt());
    }

    private static void begin() {
        if (active()) return;
        var mc = Minecraft.getInstance();
        previous = mc.options.getCameraType();
        mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
        mc.options.keyAttack.setDown(false);
    }

    private static void updateExit(long finishAt) {
        if (finishAt != 0) {
            finishing = true;
            dialog = null;
        }
    }

    private static void reset() {
        if (previous != null) Minecraft.getInstance().options.setCameraType(previous);
        previous = null;
        shore = null;
        net = null;
        dialog = null;
        finishing = false;
    }

    private static void tick() {
        if (!active()) return;
        var mc = Minecraft.getInstance();
        if (mc.player == null || !mc.player.isAlive()
                || (net != null ? !ClientNet.holding(mc.player) || mc.player.level().getGameTime() >= net.endAt()
                : !ClientTongs.equipped(mc.player) || mc.player.level().getGameTime() >= shore.endAt())) {
            reset();
            return;
        }
        if (dialog != null || finishing) return;
        long now = mc.player.level().getGameTime();
        if (net != null) {
            if (now >= net.start() + NetCapture.DIALOG_AT)
                dialog = new FishingCatchDialog(net.stack(), Util.getMillis(), "net");
        } else if (now >= shore.release() + shore.inspection().dialogAt) {
            var species = ShoreSpecies.byId(shore.caughtSpecies());
            var item = species != null ? species.item.get() : shore.caughtVariant() ? Xbgd.SPECIMEN_V2.get() : Xbgd.SPECIMEN.get();
            var stack = item.getDefaultInstance();
            if (shore.radiant()) CatchQuality.applyRadiant(stack);
            dialog = new FishingCatchDialog(stack, Util.getMillis(), "shore");
        }
    }

    private static void advance() {
        if (!finishing && dialog != null && dialog.advance(Util.getMillis())) {
            finishing = true;
            dialog = null;
            if (net != null) MealNetwork.send(MealNetwork.Action.NET_INSPECTION_DONE, (int) net.start());
            else MealNetwork.send(MealNetwork.Action.SHORE_INSPECTION_DONE, (int) shore.release());
        }
    }

    public static Shot camera(Camera camera, Entity viewer, float partial) {
        var mc = Minecraft.getInstance();
        if (!active() || viewer != mc.player || mc.player == null || !camera.isDetached()) return null;
        var forward = Vec3.directionFromRotation(0, viewer.getYRot());
        var side = new Vec3(forward.z, 0, -forward.x);
        var base = viewer.getPosition(partial);
        if (net != null) {
            float age = viewer.level().getGameTime() - net.start() + partial;
            boolean ground = ClientNet.groundInspection(net);
            float present = MealArt.smooth(ground ? (age - 13) / 8 : (age - 10) / 12);
            int hand = mc.player.getMainArm() == HumanoidArm.RIGHT ? 1 : -1;
            Vec3 focus = base.add(forward.scale(.20)).add(side.scale(.23 * hand * present))
                    .add(0, 1.18 + (ground ? .62 : .50) * present, 0);
            Vec3 desired = base.add(forward.scale(2.85 - (ground ? .30 : .12) * present))
                    .add(side.scale(hand * (.40 + (ground ? .28 : .14) * present)))
                    .add(0, 2.99 - (ground ? 1.45 : 1.70) * present, 0);
            float blend = MealArt.smooth(age / 5);
            if (net.finishAt() != 0)
                blend *= 1 - MealArt.smooth((viewer.level().getGameTime() - net.finishAt() + partial) / NetCapture.EXIT);
            return frame(camera, viewer, base, focus, desired, blend);
        }
        float age = viewer.level().getGameTime() - shore.release() + partial;
        boolean shell = shore.inspection() == ShoreInspection.SHELL;
        float lift = MealArt.smooth((age - 8) / (shell ? 31 : 22));
        float toss = shell ? MealArt.smooth((age - 18) / 7) * (1 - MealArt.smooth((age - 33) / 10)) : 0;
        Vec3 specimen = ClientTongs.inspectionSpecimen(mc.player, base, partial);
        Vec3 focus = base.add(0, 1.38, 0).lerp(specimen, .48 + .29 * toss);
        Vec3 desired = base.add(forward.scale(3.25 - .25 * lift)).add(side.scale((shell ? 1.7 : 1.35) * lift + .55))
                .add(0, (shell ? 2.65 - .61 * lift - .55 * toss : 3.88 - 1.05 * lift), 0);
        float blend = MealArt.smooth((age - TongsMotion.CLOSE_TICKS + 2) / 8);
        if (shore.finishAt() != 0)
            blend *= 1 - MealArt.smooth((viewer.level().getGameTime() - shore.finishAt() + partial) / ShoreInspection.EXIT_TICKS);
        return frame(camera, viewer, base, focus, desired, blend);
    }

    private static Shot frame(Camera camera, Entity viewer, Vec3 base, Vec3 focus, Vec3 desired, float blend) {
        Vec3 clearFocus = ClientFishing.clearCameraPath(base.add(0, viewer.getEyeHeight(), 0), focus);
        Vec3 close = ClientFishing.clearCameraPath(clearFocus, desired);
        Vec3 view = focus.subtract(close);
        float yaw = (float)Math.toDegrees(Math.atan2(-view.x, view.z));
        float pitch = (float)Math.toDegrees(Math.atan2(-view.y, view.horizontalDistance()));
        return new Shot(camera.getPosition().lerp(close, blend),
                Mth.rotLerp(blend, camera.getYRot(), yaw), Mth.lerp(blend, camera.getXRot(), pitch));
    }
}
