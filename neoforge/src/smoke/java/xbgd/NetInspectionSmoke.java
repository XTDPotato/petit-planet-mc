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

final class NetInspectionSmoke {
    private static final String GOLD = "bug_helena_morpho", COMMON = "bug_sixbar_swordtail";
    private static final String SNAIL = "bug_bai_yu_wo_niu", ANT = "bug_harvester_ant";
    private static int round, elapsed, inspectionAt, readyAt, pages, targetId, secondId;
    private static boolean equipped, noticeSeen;
    private static CatchJournal.Notice previousNotice;

    static void start(Minecraft mc) {
        check("zh_cn".equals(mc.getLanguageManager().getSelected()), "Expected Chinese client");
        mc.options.pauseOnLostFocus = false;
        mc.options.hideGui = false;
        mc.options.setCameraType(CameraType.FIRST_PERSON);
        mc.getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);
        command(mc, "gamerule sendCommandFeedback false");
        command(mc, "time set noon");
        command(mc, "weather clear");
        command(mc, "fill ~-6 179 ~-6 ~6 179 ~6 minecraft:grass_block");
        command(mc, "tp @s ~ 180 ~ 0 0");
        command(mc, "petitplanet_strength setmax @s 100 true");
        command(mc, "give @s xbgd:insect_net");
    }

    static void tick(Minecraft mc) {
        if (!equipped) {
            if (!ClientShowcase.holdingNet(mc.player)) {
                if (++elapsed == 25) check(ToolWheel.equip(ToolWheel.Tool.NET), "Net missing");
                check(elapsed < 80, "Net not equipped");
                return;
            }
            equipped = true;
            elapsed = 0;
        }
        String id = round >= 6 ? ANT : round == 5 ? SNAIL : round == 4 ? COMMON : GOLD;
        boolean radiant = round == 2 || round == 3;
        boolean inspect = round != 1 && round <= 6;
        int size = round >= 6 ? CatchSizes.tier(180, 300, Math.max(0, round - 7)) : 0;
        if (++elapsed == 1) command(mc, "summon xbgd:" + id + " ~0.3 ~0.42 ~1.12 {NoAI:1b,NoGravity:1b"
                + (radiant ? ",NeoForgeData:{xbgd_quality:5}" : "") + (size > 0 ? ",size:" + size : "") + "}");
        if (elapsed == 2 && round == 0) {
            command(mc, "summon xbgd:" + COMMON + " ~-0.4 ~0.35 ~1.29 {NoAI:1b,NoGravity:1b,Tags:[\"near_net_smoke\"]}");
            command(mc, "summon xbgd:" + COMMON + " ~0.7 ~0.42 ~1.45 {NoAI:1b,NoGravity:1b,Tags:[\"far_net_smoke\"]}");
        }
        if (round == 0 && elapsed == 7) {
            check(startlesLife(mc), "Idle net user should be detectable");
            mc.options.keyShift.setDown(true);
        }
        if (round == 0 && elapsed == 14) {
            check(!startlesLife(mc), "Shift did not conceal the player");
            mc.options.keyShift.setDown(false);
        }
        if (elapsed == 20) {
            var target = NetCapture.target(mc.player, mc.player.getLookAngle());
            check(target instanceof ShoreCrab crab && crab.species() == ShoreSpecies.byId(id),
                    "Missing land target inside 1.5 blocks");
            check(ClientNet.hint((ShoreCrab) target), "Catchable insect did not show its hint: screen=" + mc.screen
                    + ", strength=" + MealNetwork.clientState.strength() + ", holding=" + ClientNet.holding(mc.player)
                    + ", fishing=" + ClientFishing.active() + ", parcel=" + ClientParcels.active(mc.player));
            targetId = target.getId();
            if (round == 0) {
                var others = mc.level.getEntitiesOfClass(ShoreCrab.class, mc.player.getBoundingBox().inflate(3),
                        bug -> bug.species() == ShoreSpecies.byId(COMMON));
                var second = others.stream().filter(bug -> bug.getX() < mc.player.getX()).findFirst().orElseThrow();
                var far = others.stream().filter(bug -> bug.getX() > mc.player.getX()).findFirst().orElseThrow();
                check(ClientNet.hint(second) && !ClientNet.hint(far), "Incorrect hints for the near and far insects");
                secondId = second.getId();
                screenshot(mc, "00-butterfly-hint.png");
            }
            var attack = mc.options.keyAttack;
            attack.setDown(true);
            KeyMapping.click(InputConstants.getKey(attack.saveString()));
        }
        int release = round == 0 ? 58 : 21;
        if (elapsed == release) {
            if (round == 0) {
                check(!mc.player.isShiftKeyDown(), "Holding attack forced vanilla crouch");
                check(!startlesLife(mc), "Holding attack did not keep the player concealed");
                check(mc.level.getEntity(targetId) instanceof ShoreCrab && !ClientCatchInspection.active(),
                        "Captured an insect before releasing the mouse button");
            }
            mc.options.keyAttack.setDown(false);
        }
        if (ClientCatchInspection.active()) {
            check(inspect, "Unexpected repeat inspection");
            check(ClientNet.inspecting(mc.player)
                    && mc.options.getCameraType() == CameraType.THIRD_PERSON_BACK, "No inspection camera");
            if (inspectionAt == 0) inspectionAt = elapsed;
            if (elapsed >= inspectionAt + 4) check(mc.level.getEntity(targetId) == null, "Original insect still present");
            if (round == 0 && elapsed == inspectionAt + 8) screenshot(mc, "01-net-search.png");
            if (round == 0 && elapsed == inspectionAt + 29) screenshot(mc, "02-butterfly-held.png");
            if (round == 5 && elapsed == inspectionAt + 9) screenshot(mc, "03-snail-search.png");
            if (round == 5 && elapsed == inspectionAt + 29) screenshot(mc, "04-snail-held.png");
        }
        var dialog = ClientCatchInspection.dialog();
        if (dialog != null) {
            if (!dialog.ready(Util.getMillis())) {
                int page = dialog.page();
                click();
                check(dialog.page() == page && dialog.ready(Util.getMillis()), "Click skipped text");
                readyAt = elapsed;
                pages++;
            } else if (elapsed == readyAt + 6) {
                if (round == 0 || round == 3 || round == 5) screenshot(mc, "dialog-" + round + "-" + dialog.page() + ".png");
            } else if (elapsed > readyAt + 6) {
                int page = dialog.page();
                click();
                check(page == 0 ? dialog.page() == 1 : ClientCatchInspection.dialog() == null, "Could not finish dialogue");
            }
        }
        var notice = ClientCatchNotice.displayed();
        if (notice != null && notice != previousNotice && notice.stack().is(ShoreSpecies.byId(id).item.get())) {
            previousNotice = notice;
            noticeSeen = true;
            if (round >= 5) {
                var expected = round <= 6 ? CatchJournal.Kind.UNLOCK : round == 7 ? CatchJournal.Kind.CAUGHT
                        : CatchJournal.Kind.LEVEL_UP;
                check(notice.kind() == expected && notice.stars() == Math.max(1, round - 6), "Wrong catch notice " + notice);
            }
        }
        if (round >= 8 && noticeSeen && elapsed == 59) screenshot(mc, "record-ant-" + (round - 6) + "-stars.png");
        if (elapsed >= 115 && noticeSeen && (!inspect || inspectionAt != 0) && !ClientCatchInspection.active()
                && !ClientNet.inspecting(mc.player)) {
            check(pages == (inspect ? 2 : 0), "Wrong number of dialogue pages");
            check(mc.options.getCameraType() == CameraType.FIRST_PERSON, "Original camera not restored");
            if (round == 0) {
                check(mc.level.getEntity(secondId) instanceof ShoreCrab, "One swing caught two insects");
                check(startlesLife(mc), "Concealment persisted after the net swing");
                command(mc, "kill @e[tag=near_net_smoke]");
                command(mc, "kill @e[tag=far_net_smoke]");
            }
            int count = 0, stacks = 0;
            for (var entry : MealNetwork.clientBackpack.entries()) {
                if (entry.stack().is(ShoreSpecies.byId(id).item.get())
                        && (CatchQuality.override(entry.stack(), 0) == CatchQuality.RADIANT) == radiant
                        && (round < 5 || CatchSizes.size(entry.stack()) == size)) {
                    count += entry.count();
                    stacks++;
                }
            }
            check(count == (round == 1 || round == 3 || round == 7 ? 2 : 1), "Wrong catch count, size, or quality " + count);
            if (round >= 5) check(stacks == 1, "Same size did not stack, or different sizes merged");
            LogUtils.getLogger().info("XBGD net inspection {} passed: {} radiant={} inspected={}", round, id, radiant, inspect);
            elapsed = inspectionAt = readyAt = pages = 0;
            noticeSeen = false;
            if (++round == 10) {
                LogUtils.getLogger().info("XBGD net inspection smoke PASSED");
                mc.stop();
            }
        }
        check(elapsed < 180, "Capture or inspection timed out on round " + round + ", began=" + inspectionAt
                + ", pages=" + pages + ", target remains=" + (mc.level.getEntity(targetId) != null));
    }

    private static void click() {
        for (int action : new int[]{GLFW.GLFW_PRESS, GLFW.GLFW_RELEASE}) {
            check(NeoForge.EVENT_BUS.post(new InputEvent.MouseButton.Pre(GLFW.GLFW_MOUSE_BUTTON_LEFT, action, 0))
                    .isCanceled(), "Inspection click leaked through");
        }
    }

    private static void command(Minecraft mc, String command) { mc.player.connection.sendCommand(command); }
    private static boolean startlesLife(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        return server.submit(() -> ShoreCapture.startlesShoreLife(server.getPlayerList().getPlayer(id))).join();
    }
    private static void screenshot(Minecraft mc, String name) {
        Screenshot.grab(mc.gameDirectory, name, mc.getMainRenderTarget(), ignored -> {});
    }
    private static void check(boolean passed, String message) {
        if (!passed) throw new IllegalStateException(message);
    }
}
