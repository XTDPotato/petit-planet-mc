package xbgd;

import com.mojang.blaze3d.platform.InputConstants;
import com.mojang.logging.LogUtils;
import net.minecraft.Util;
import net.minecraft.client.CameraType;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;

final class ShoreInspectionSmoke {
    private static final String[] SPECIES = {"shore_red_egg_crab", "shore_heart_cockle"};
    private static int round;
    private static int elapsed;
    private static int caughtAt;
    private static int pageReadyAt;
    private static int pagesSeen;
    private static boolean equipped;

    static void start(Minecraft mc) {
        check(mc.getLanguageManager().getSelected().equals("zh_cn"), "Expected Chinese client");
        mc.options.pauseOnLostFocus = false;
        mc.options.hideGui = false;
        mc.options.setCameraType(CameraType.FIRST_PERSON);
        mc.getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);
        command(mc, "gamerule sendCommandFeedback false");
        command(mc, "time set noon");
        command(mc, "weather clear");
        command(mc, "fill ~-7 179 ~-7 ~7 179 ~7 minecraft:smooth_sandstone");
        command(mc, "tp @s ~ 180 ~ 0 37");
        command(mc, "petitplanet_strength setmax @s 100 true");
        command(mc, "give @s xbgd:sea_tongs");
        checkClips();
    }

    static void tick(Minecraft mc) {
        if (!equipped) {
            if (!ClientTongs.equipped(mc.player)) {
                if (++elapsed == 25) check(ToolWheel.equip(ToolWheel.Tool.TONGS), "Tongs missing");
                check(elapsed < 80, "Tongs not equipped");
                return;
            }
            equipped = true;
            elapsed = 0;
        }
        boolean first = round < 2;
        var species = ShoreSpecies.byId(SPECIES[round % 2]);
        var dialog = ClientCatchInspection.dialog();
        if (++elapsed == 1) command(mc, "summon xbgd:" + species.id + " ~ ~ ~1.55 {NoAI:1b}");
        if (elapsed == 16) {
            var target = ShoreCapture.findTarget(mc.player);
            check(target != null && target.species() == species, "Fixture not reachable: " + species.id);
            attack(mc, true);
        }
        if (elapsed == 26) attack(mc, false);
        if (elapsed > 26 && ClientCatchInspection.active()) {
            check(first, "Repeat capture played an inspection");
            check(mc.options.getCameraType() == CameraType.THIRD_PERSON_BACK
                    && ClientTongs.movementLocked(mc.player), "Inspection did not lock movement and switch camera");
            if (caughtAt == 0) caughtAt = elapsed;
            if (elapsed == caughtAt + (round == 0 ? 25 : 24))
                screenshot(mc, species.id + "-action.png");
        }
        if (dialog != null) {
            long now = Util.getMillis();
            if (!dialog.ready(now)) {
                int page = dialog.page();
                click();
                check(dialog.page() == page && dialog.ready(Util.getMillis()), "Click skipped typing");
                pagesSeen++;
                pageReadyAt = elapsed;
            } else if (elapsed == pageReadyAt + 6) {
                screenshot(mc, species.id + "-dialog-" + (dialog.page() + 1) + ".png");
            } else if (elapsed > pageReadyAt + 6 && dialog.page() == 0) {
                click();
                check(dialog.page() == 1, "Page two missing");
            } else if (elapsed > pageReadyAt + 6) {
                click();
                check(ClientCatchInspection.dialog() == null, "Final click did not dismiss dialogue");
            }
        }
        if (elapsed >= 75 && (!first || caughtAt > 0) && !ClientCatchInspection.active()
                && !ClientTongs.movementLocked(mc.player)) {
            check(mc.options.getCameraType() == CameraType.FIRST_PERSON, "Inspection did not restore camera");
            check(pagesSeen == (first ? 2 : 0), "Unexpected dialogue page count");
            long count = 0;
            for (var entry : MealNetwork.clientBackpack.entries())
                if (entry.stack().is(species.item.get())) count += entry.count();
            check(count == (first ? 1 : 2), "Capture awarded the wrong quantity: " + count);
            LogUtils.getLogger().info("XBGD confirmed {} capture for {}",
                    first ? "first with dialogue" : "repeat without inspection", species.id);
            elapsed = caughtAt = pageReadyAt = pagesSeen = 0;
            if (++round == 4) {
                LogUtils.getLogger().info("XBGD shore inspection smoke PASSED");
                mc.stop();
            }
            return;
        }
        check(elapsed < 160, "Shore inspection did not finish: " + species.id);
    }

    private static void checkClips() {
        for (var kind : new ShoreInspection[] {ShoreInspection.CRAB, ShoreInspection.SHELL}) {
            var motion = new TongsMotion(10, 20, ShoreCrab.REFERENCE_SIZE, false, "", kind, 0, false);
            var skin = net.minecraft.client.resources.PlayerSkin.Model.WIDE;
            float maxHeight = 0;
            float maxSpin = 0;
            for (int age = TongsMotion.LIFT_TICKS; age < kind.dialogAt; age++) {
                var pose = TongsClips.sample(skin, false, motion, motion.release() + age).catchPose();
                check(pose.scale() > 0 && pose.toHand() == 0, "Specimen lost from inspection");
                maxHeight = Math.max(maxHeight, pose.airHeight());
                maxSpin = Math.max(maxSpin, pose.airSpin());
            }
            var finalPose = TongsClips.sample(skin, false, motion, motion.release() + kind.dialogAt).catchPose();
            check(finalPose.airHeight() == 0
                    && (kind == ShoreInspection.CRAB ? maxHeight == 0 && maxSpin == 0 : maxHeight > .8f && maxSpin >= 360),
                    "Incorrect specimen trajectory: " + kind);
        }
    }

    private static void attack(Minecraft mc, boolean held) {
        var attack = mc.options.keyAttack;
        attack.setDown(held);
        if (held) KeyMapping.click(InputConstants.getKey(attack.saveString()));
    }

    private static void click() {
        for (int action : new int[]{GLFW.GLFW_PRESS, GLFW.GLFW_RELEASE}) {
            check(NeoForge.EVENT_BUS.post(new InputEvent.MouseButton.Pre(GLFW.GLFW_MOUSE_BUTTON_LEFT, action, 0))
                    .isCanceled(), "Inspection click leaked through");
        }
    }

    private static void command(Minecraft mc, String command) { mc.player.connection.sendCommand(command); }

    private static void screenshot(Minecraft mc, String name) {
        Screenshot.grab(mc.gameDirectory, name, mc.getMainRenderTarget(), ignored -> {});
    }

    private static void check(boolean passed, String message) {
        if (!passed) throw new IllegalStateException(message);
    }
}
