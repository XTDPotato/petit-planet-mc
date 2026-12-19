package xbgd;

import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.neoforged.neoforge.gametest.GameTestHolder;
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate;

@GameTestHolder(Xbgd.ID)
@PrefixGameTestTemplate(false)
public final class ShoreKnockdownGameTests {
    @GameTest(templateNamespace = "minecraft", template = "bastion/mobs/empty")
    public static void lobsterHitLocksMovementUntilStanding(GameTestHelper helper) {
        var player = CreatureGameTests.mockPlayer(helper);
        var speed = player.getAttribute(Attributes.MOVEMENT_SPEED);
        var jump = player.getAttribute(Attributes.JUMP_STRENGTH);
        double originalSpeed = speed.getValue(), originalJump = jump.getValue();
        player.setShiftKeyDown(true);
        ShoreKnockdown.hit(player);
        helper.assertTrue(!ShoreKnockdown.active(player) && speed.getValue() == originalSpeed,
                "A concealed player was knocked down");
        player.setShiftKeyDown(false);
        player.setDeltaMovement(.12, .2, .17);
        ShoreKnockdown.hit(player);
        helper.assertTrue(ShoreKnockdown.active(player) && speed.getValue() == 0 && jump.getValue() == 0
                        && player.getDeltaMovement().lengthSqr() == 0 && !Exhaustion.onPress(player, true),
                "Impact left movement, jump or tool use enabled");
        String clip = ShoreKnockdown.CLIP;
        helper.assertTrue(CreatureClips.rotation(clip, "right_arm", .12f, 2) > 60
                        && CreatureClips.position(clip, "hips", .235f, 1) < -9
                        && CreatureClips.rotation(clip, "body", .235f, 0) < -30
                        && CreatureClips.rotation(clip, "left_leg", .35f, 0) == -90
                        && CreatureClips.rotation(clip, "body", .67f, 0) > 30
                        && CreatureClips.position(clip, "hips", 1, 1) == 0,
                "The knockdown clip must recoil, drop to a seated pose and rise");
        helper.runAfterDelay(ShoreKnockdown.DURATION - 2, () -> {
            helper.assertTrue(ShoreKnockdown.active(player) && speed.getValue() == 0,
                    "The player could run before recovery finished");
            ShoreKnockdown.hit(player);
        });
        helper.runAfterDelay(ShoreKnockdown.DURATION + 2, () -> {
            helper.assertTrue(!ShoreKnockdown.active(player) && speed.getValue() == originalSpeed
                            && jump.getValue() == originalJump && Exhaustion.onPress(player, true),
                    "A second hit extended the lock or the old movement attributes did not return");
            helper.getLevel().getServer().getPlayerList().remove(player);
            helper.succeed();
        });
    }
}
