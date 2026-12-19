package xbgd;

import com.mojang.logging.LogUtils;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.world.phys.Vec3;
import org.lwjgl.glfw.GLFW;

final class WeedSmoke {
    private static BlockPos target;
    private static int ticks;
    private static boolean sawLift;

    static void start(Minecraft mc) {
        check("zh_cn".equals(mc.getLanguageManager().getSelected()), "Expected Chinese client");
        mc.options.pauseOnLostFocus = false;
        mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
        mc.getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);
        command(mc, "gamerule sendCommandFeedback false");
        command(mc, "fill ~-6 179 ~-6 ~6 179 ~6 minecraft:grass_block");
        command(mc, "tp @s ~ 180 ~ 0 24");
        command(mc, "time set noon");
        command(mc, "weather clear");
    }

    static void tick(Minecraft mc) {
        ticks++;
        if (ticks == 8) {
            target = mc.player.blockPosition().south().east();
            command(mc, "setblock " + target.getX() + " " + target.getY() + " " + target.getZ() + " xbgd:weed");
            command(mc, "setblock ~ ~ ~4 xbgd:weed");
        }
        if (ticks == 20) {
            check(target.equals(WeedPatch.nearest(mc.player)), "Wrong weed target");
            check(count() == 0, "Unexpected initial weed in backpack");
            screenshot(mc, "weed-01-pickup.png");
            check(ClientParcels.pickupKey(GLFW.GLFW_KEY_F, GLFW.GLFW_PRESS), "F did not claim the weed");
            check(ClientParcels.pickupKey(GLFW.GLFW_KEY_F, GLFW.GLFW_RELEASE), "F release was not claimed");
            MealNetwork.send(MealNetwork.Action.PICKUP_WEED, 0);
        }
        if (ticks > 20 && ticks < 45) {
            var lifts = mc.level.getEntitiesOfClass(WeedLift.class, mc.player.getBoundingBox().inflate(3));
            check(lifts.size() <= 1, "Duplicate weed lift");
            if (!lifts.isEmpty()) {
                var lift = lifts.getFirst();
                check(lift.position().distanceToSqr(Vec3.atBottomCenterOf(target)) < .001, "Lift drifted from the weed");
                check(!lift.isPickable(), "Lift is pickable");
                if (!sawLift && lift.age(0) >= 7 && lift.age(0) <= 12) {
                    check(ClientParcels.active(mc.player), "Missing player motion");
                    screenshot(mc, "weed-02-lift.png");
                    sawLift = true;
                }
            }
        }
        if (ticks == 48) {
            check(sawLift, "No visible lift animation");
            check(mc.level.getBlockState(target).isAir(), "Weed block was not removed");
            check(mc.level.getBlockState(mc.player.blockPosition().south(4)).is(WeedPatch.BLOCK.get()), "Distant weed was removed");
            check(WeedPatch.nearest(mc.player) == null, "Distant weed is eligible for pickup");
            check(mc.level.getEntitiesOfClass(WeedLift.class, mc.player.getBoundingBox().inflate(4)).isEmpty(),
                    "Lift entity did not expire");
            check(count() == 1, "Backpack did not receive exactly one weed");
            LogUtils.getLogger().info("XBGD weed pickup smoke passed");
            mc.stop();
        }
    }

    private static long count() {
        long count = 0;
        for (var entry : MealNetwork.clientBackpack.entries()) {
            if (entry.stack().is(WeedPatch.ITEM.get())) count += entry.count();
        }
        return count;
    }

    private static void screenshot(Minecraft mc, String name) {
        Screenshot.grab(mc.gameDirectory, name, mc.getMainRenderTarget(), ignored -> {});
    }

    private static void command(Minecraft mc, String command) {
        mc.player.connection.sendCommand(command);
    }

    private static void check(boolean result, String message) {
        if (!result) throw new IllegalStateException(message);
    }
}
