package xbgd;

import com.mojang.logging.LogUtils;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.client.CameraType;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.worldselection.CreateWorldScreen;
import net.minecraft.client.gui.screens.worldselection.WorldCreationUiState;
import net.minecraft.world.item.CreativeModeTabs;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.api.distmarker.Dist;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.client.event.ClientTickEvent;
import net.neoforged.neoforge.client.gui.CreativeTabsScreenPage;
import net.neoforged.neoforge.common.CreativeModeTabRegistry;

import java.math.BigInteger;
import java.util.List;

@EventBusSubscriber(modid = Xbgd.ID, value = Dist.CLIENT)
public final class MealSmoke {
    private static final BigInteger STARTING_COUNT = BigInteger.valueOf(130);
    private static int stage;
    private static int ticks;
    private static Vec3 releasePosition;
    private static boolean checkedLateLock;
    private static boolean sawHoldProgress;
    private static boolean sawOpeningFade;
    private static Vec3 fleeingStart;
    private static ToolWheel.Tool[] originalWheel;
    private static int wheelTongs;
    private static int wheelAxe;
    private static int wheelHand;
    private static int parcelTestX, parcelTestZ;

    @SubscribeEvent
    public static void tick(ClientTickEvent.Post event) {
        if (!Boolean.getBoolean("xbgd.mealSmoke") || stage < 0) return;
        Minecraft mc = Minecraft.getInstance();
        if (++ticks > 1800) {
            LogUtils.getLogger().error("XBGD meal smoke timed out at stage {}", stage);
            stage = -1;
            return;
        }
        MealState state = MealNetwork.clientState;
        var soup = MealState.Meal.MUSHROOM_SOUP;
        switch (stage) {
            case 0 -> {
                if (mc.screen != null && mc.getOverlay() == null) {
                    LogUtils.getLogger().info("XBGD meal smoke opening test world from {}", mc.screen.getClass().getName());
                    CreateWorldScreen.openFresh(mc, mc.screen);
                    advance();
                }
            }
            case 1 -> {
                if (mc.screen instanceof CreateWorldScreen screen) {
                    screen.getUiState().setName("XBGD Meal Smoke");
                    screen.getUiState().setGameMode(WorldCreationUiState.SelectedGameMode.CREATIVE);
                    var create = screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast)
                            .filter(button -> button.getMessage().getContents() instanceof
                                    net.minecraft.network.chat.contents.TranslatableContents text
                                    && text.getKey().equals("selectWorld.create")).findFirst();
                    if (create.isPresent()) {
                        create.get().onPress();
                        advance();
                    }
                }
            }
            case 2 -> {
                if (mc.player != null && mc.screen == null && ticks > 20) {
                    if (Boolean.getBoolean("xbgd.parcelSmoke")) {
                        command(mc, "gamerule sendCommandFeedback false");
                        command(mc, "time set noon");
                        command(mc, "weather clear");
                        parcelTestX = mc.player.blockPosition().getX();
                        parcelTestZ = mc.player.blockPosition().getZ();
                        command(mc, "fill ~-8 199 ~-8 ~8 199 ~8 minecraft:smooth_sandstone");
                        command(mc, "tp @s " + (parcelTestX+.5) + " 200 " + (parcelTestZ-2.3) + " 0 22");
                        var ids = List.of("xbgd:shore_crab_specimen", "minecraft:honeycomb", "minecraft:cod");
                        for (int i = 0; i < ids.size(); i++) {
                            command(mc, "summon xbgd:ground_parcel " + (parcelTestX+i-1+.34) + " 200 " + (parcelTestZ+1.17) + " {Rotation:[17f,0f],Items:[{id:\""
                                    + ids.get(i) + "\",count:1}]}");
                        }
                        mc.options.hideGui = true;
                        stage = 130;
                        ticks = 0;
                        return;
                    }
                    if (Boolean.getBoolean("xbgd.emptyWheelSmoke")) {
                        command(mc, "item replace entity @s hotbar.0 with minecraft:iron_pickaxe");
                        mc.player.getInventory().selected = 0;
                        stage = 113;
                        ticks = 0;
                        return;
                    }
                    if (Boolean.getBoolean("xbgd.shoreSmoke")) {
                        command(mc, "fill ~-9 179 ~-9 ~9 179 ~9 minecraft:sandstone");
                        command(mc, "tp @s ~ 180 ~ 0 25");
                        command(mc, "xbgd give_soup 1");
                        command(mc, "give @s xbgd:sea_tongs");
                        stage = 112;
                        ticks = 0;
                        return;
                    }
                    if (Boolean.getBoolean("xbgd.catalogSmoke")) {
                        command(mc, "fill ~-4 179 ~-4 ~4 179 ~4 minecraft:smooth_sandstone");
                        command(mc, "tp @s ~ 180 ~ 0 25");
                        stage = 101;
                        ticks = 0;
                        return;
                    }
                    if (Boolean.getBoolean("xbgd.backpackSmoke")) {
                        command(mc, "gamerule sendCommandFeedback false");
                        command(mc, "fill ~-4 179 ~-4 ~4 179 ~4 minecraft:smooth_sandstone");
                        command(mc, "tp @s ~ 180 ~ 0 24");
                        command(mc, "item replace entity @s inventory.0 with xbgd:shore_crab_specimen[minecraft:custom_data={size:1425,xbgd_sale_price:5}]");
                        command(mc, "item replace entity @s inventory.1 with xbgd:shore_crab_specimen[minecraft:custom_data={size:1750,xbgd_sale_price:10}]");
                        command(mc, "xbgd give_soup 130");
                        ClientBackpack.switchTo(true);
                        mc.setScreen(null);
                        stage = 31;
                        ticks = 0;
                        return;
                    }
                    if (Boolean.getBoolean("xbgd.wheelSmoke")) {
                        command(mc, "item replace entity @s hotbar.0 with xbgd:sea_tongs");
                        command(mc, "item replace entity @s inventory.5 with minecraft:iron_axe");
                        mc.player.getInventory().selected = 0;
                        stage = 24;
                        ticks = 0;
                        return;
                    }
                    checkItemViews(mc);
                    checkCreativeTab(mc);
                    checkScrollPhysics();
                    checkStorageGrid();
                    checkPocketMotion();
                    checkStrengthHudMotion();
                    mc.player.getInventory().selected = 8;
                    command(mc, "gamerule sendCommandFeedback false");
                    command(mc, "xbgd give_soup 130");
                    command(mc, "item replace entity @s hotbar.0 with xbgd:sea_tongs");
                    advance();
                }
            }
            case 3 -> {
                if (state.count(soup).equals(STARTING_COUNT)
                        && ToolWheel.Tool.TONGS.find(mc.player) < -1) {
                    mc.player.getInventory().selected = 0;
                    ToolWheel.equip(ToolWheel.Tool.TONGS);
                    stage = 41;
                    ticks = 0;
                }
            }
            case 41 -> {
                if (ticks == 4) screenshot(mc, "strength-tool-equip.png");
                if (ticks == 12) attackKey(mc, true);
                if (ticks == 13) attackKey(mc, false);
                if (ticks == 19) {
                    if (ClientTongs.movementLocked(mc.player)) throw new IllegalStateException("Empty strength started a catch");
                    screenshot(mc, "strength-empty-tool-hint.png");
                }
                if (ticks > 19 && ClientMeals.hudOpacity(net.minecraft.Util.getMillis()) < 0.85f) {
                    screenshot(mc, "strength-idle-shrink.png");
                    advance();
                }
                if (ticks > 140) throw new IllegalStateException("Strength HUD did not fade after tool use");
            }
            case 42 -> {
                if (ticks >= 6 && ClientMeals.hudOpacity(net.minecraft.Util.getMillis()) == 0) {
                    screenshot(mc, "strength-idle-hidden.png");
                    mc.player.getInventory().selected = 8;
                    mealKey(true);
                    stage = 4;
                    ticks = 0;
                }
                if (ticks > 30) throw new IllegalStateException("Strength HUD did not finish hiding");
            }
            case 4 -> {
                if (!sawHoldProgress && mc.screen == null
                        && ClientMeals.holdProgress(net.minecraft.Util.getMillis()) > 0) {
                    sawHoldProgress = true;
                    screenshot(mc, "meal-hold-progress.png");
                }
                if (!sawOpeningFade && mc.screen instanceof MealScreen screen) {
                    float opacity = screen.opacity(net.minecraft.Util.getMillis());
                    if (opacity > 0.2f && opacity < 0.85f) {
                        sawOpeningFade = true;
                        screenshot(mc, "meal-bag-opening.png");
                    }
                }
                if (mc.screen instanceof MealScreen screen && ticks > 9) {
                    if (!sawHoldProgress) throw new IllegalStateException("Long press did not display progress before opening");
                    mealKey(false);
                    if (ticks < 23) return;
                    int panelWidth = Math.min(188, Math.max(105, screen.width * 34 / 100));
                    int half = (panelWidth - 12) / 8;
                    int x = screen.width - panelWidth + 6 + half;
                    int y = 30 + half;
                    if (screen.mouseClicked(x, y, 0)) {
                        screen.mouseDragged(x, y + 21, 0, 0, 21);
                        screen.mouseReleased(x, y + 21, 0);
                        advance();
                    }
                }
            }
            case 5 -> {
                if (mc.screen instanceof MealScreen screen && ticks == 15) {
                    if (state.carries(soup)) throw new IllegalStateException("Dragging a meal selected it");
                    int half = (Math.min(188, Math.max(105, screen.width * 34 / 100)) - 12) / 8;
                    tap(screen, screen.width - Math.min(188, Math.max(105, screen.width * 34 / 100)) + 6 + half, 30 + half);
                }
                if (mc.screen instanceof MealScreen screen && state.carries(soup) && ticks > 5) {
                    screenshot(mc, "meal-bag-expanded.png");
                    screen.mouseClicked(25, screen.height - 26, 0);
                    advance();
                }
            }
            case 6 -> {
                if (mc.screen instanceof MealScreen screen && ticks > 7) {
                    screenshot(mc, "meal-bag-collapsed.png");
                    screen.mouseClicked(25, screen.height - 26, 0);
                    advance();
                }
            }
            case 7 -> {
                if (mc.screen instanceof MealScreen screen && ticks > 7) {
                    int panelWidth = Math.min(188, screen.width - Math.min(188, Math.max(105, screen.width * 34 / 100)) - 14);
                    panelWidth = Math.min(panelWidth, 172);
                    int stride = Math.min(40, (panelWidth - 22) / 3);
                    int radius = Math.min(16, stride / 2 - 2);
                    int start = 40 + Math.max(0, (panelWidth - 22 - stride * 3) / 2);
                    screen.mouseClicked(start + radius - 4, screen.height - 34 - radius, 0);
                    advance();
                }
            }
            case 8 -> {
                if (mc.screen instanceof MealScreen screen && !state.carries(soup)) {
                    if (!state.count(soup).equals(STARTING_COUNT)) throw new IllegalStateException("Uncarry changed stock");
                    int panelWidth = Math.min(188, Math.max(105, screen.width * 34 / 100));
                    int half = (panelWidth - 12) / 8;
                    tap(screen, screen.width - panelWidth + 6 + half, 30 + half);
                    advance();
                }
            }
            case 9 -> {
                if (mc.screen instanceof MealScreen screen && state.carries(soup)) {
                    screenshot(mc, "meal-bag-details.png");
                    screen.mouseClicked(5, 15, 0);
                    if (mc.screen != screen) throw new IllegalStateException("Background close skipped the animation");
                    advance();
                }
            }
            case 10 -> {
                if (ticks == 2 && mc.screen instanceof MealScreen screen) {
                    float opacity = screen.opacity(net.minecraft.Util.getMillis());
                    if (opacity > 0 && opacity < 1) screenshot(mc, "meal-bag-closing.png");
                }
                if (mc.screen == null) {
                    mealKey(true);
                    advance();
                }
            }
            case 11 -> {
                if (ticks == 1) mealKey(false);
                if (ticks == 8) screenshot(mc, "strength-counting.png");
                if (state.strength() == 30 && state.count(soup).intValueExact() == 129 && ticks > 34) {
                    screenshot(mc, "strength-30.png");
                    command(mc, "fill ~-7 179 ~-9 ~7 179 ~9 minecraft:sandstone");
                    command(mc, "tp @s ~ 180 ~ 0 37.8");
                    command(mc, "summon xbgd:shore_crab ~-0.15 ~ ~1.9 {NoAI:1b,size:1425}");
                    advance();
                }
            }
            case 12 -> {
                if (mc.player != null && ticks > 12) {
                    List<ShoreCrab> crabs = mc.level.getEntitiesOfClass(ShoreCrab.class,
                            new AABB(mc.player.blockPosition()).inflate(6));
                    if (crabs.isEmpty()) return;
                    if (ClientTongs.equipped(mc.player)) throw new IllegalStateException("Tongs should be stowed");
                    if (!ToolWheel.equip(ToolWheel.Tool.TONGS)) throw new IllegalStateException("Tongs unavailable");
                    stage = 19;
                    ticks = 0;
                }
            }
            case 19 -> {
                if (ticks == 3) {
                    float raised = ClientTongs.raised(mc.player, 0);
                    if (raised <= 0 || raised >= 1) throw new IllegalStateException("Tongs skipped the equip animation");
                    screenshot(mc, "tongs-switch-in.png");
                }
                if (ticks == 9) {
                    if (ClientTongs.raised(mc.player, 0) != 1) throw new IllegalStateException("Tongs did not finish equipping");
                    var crabs = mc.level.getEntitiesOfClass(ShoreCrab.class,
                            new AABB(mc.player.blockPosition()).inflate(6));
                    if (crabs.size() != 1 || !ClientTongs.showsCatchHint(crabs.getFirst())) {
                        throw new IllegalStateException("The catchable crab has no hint");
                    }
                    screenshot(mc, "tongs-first-idle.png");
                    screenshot(mc, "tongs-catch-hint.png");
                    attackKey(mc, true);
                    stage = 13;
                    ticks = 0;
                }
            }
            case 13 -> {
                if (ticks == 6) {
                    screenshot(mc, "tongs-first-ready.png");
                    mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
                    command(mc, "tp @s ~ ~ ~ 0 0");
                }
                if (ticks == 13) {
                    screenshot(mc, "tongs-third-ready.png");
                    mc.options.setCameraType(CameraType.FIRST_PERSON);
                    command(mc, "tp @s ~ ~ ~ 0 37.8");
                }
                if (ticks > 19 && Math.abs(mc.player.getXRot() - 37.8) < 0.01) {
                    attackKey(mc, false);
                    advance();
                }
            }
            case 14 -> {
                if (ticks == 2) {
                    if (!ClientTongs.movementLocked(mc.player)) throw new IllegalStateException("Release did not lock movement");
                    releasePosition = mc.player.position();
                    mc.options.keyUp.setDown(true);
                    mc.options.keyJump.setDown(true);
                }
                if (ticks == 13) screenshot(mc, "tongs-first-caught.png");
                if (ticks == 30) screenshot(mc, "tongs-first-handoff.png");
                if (ticks == 32) screenshot(mc, "tongs-first-pocket.png");
                if (ticks == 33) {
                    mc.player.setXRot(0);
                    mc.player.xRotO = 0;
                    mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
                }
                if (ticks == 34) screenshot(mc, "tongs-third-pocket.png");
                if (ticks == 38) {
                    mc.options.setCameraType(CameraType.FIRST_PERSON);
                    mc.player.setXRot(37.8f);
                    mc.player.xRotO = 37.8f;
                }
                if (ticks >= 3 && ClientTongs.movementLocked(mc.player)) {
                    if (mc.player.position().distanceTo(releasePosition) > 0.025) {
                        throw new IllegalStateException("Walking or jumping moved the player during recovery at tick "
                                + ticks + ": " + mc.player.position().subtract(releasePosition));
                    }
                    if (ticks > TongsMotion.MISS_TICKS + 3) checkedLateLock = true;
                }
                if (state.strength() == 28 && ticks > TongsMotion.SUCCESS_TICKS + 4) {
                    mc.options.keyUp.setDown(false);
                    mc.options.keyJump.setDown(false);
                    if (ClientTongs.movementLocked(mc.player) || !checkedLateLock
                            || mc.player.position().distanceTo(releasePosition) < 0.1) {
                        throw new IllegalStateException("Success recovery did not remain locked and resume movement");
                    }
                    if (!storedSizes().equals(List.of(1425)) || mc.player.getInventory().items.stream().anyMatch(GroundParcel::belongs)) {
                        throw new IllegalStateException("Capture did not store the specimen exclusively in the backpack");
                    }
                    if (!mc.level.getEntitiesOfClass(ShoreCrab.class,
                            new AABB(mc.player.blockPosition()).inflate(6)).isEmpty()) {
                        throw new IllegalStateException("Captured crab remains in the world");
                    }
                    screenshot(mc, "strength-28.png");
                    command(mc, "fill ~-2 180 ~1 ~1 181 ~1 minecraft:sandstone");
                    command(mc, "summon xbgd:shore_crab ~-0.15 180 ~1.9 {NoAI:1b}");
                    mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
                    attackKey(mc, true);
                    advance();
                }
            }
            case 15 -> {
                if (ticks == 1) attackKey(mc, false);
                if (ticks == 5 && !ClientTongs.movementLocked(mc.player)) {
                    throw new IllegalStateException("A quick empty catch did not lock movement");
                }
                if (ticks == 3) attackKey(mc, true);
                if (ticks == 15 && !ClientTongs.movementLocked(mc.player)) {
                    throw new IllegalStateException("Empty catch unlocked before recovery ended");
                }
                if (ticks >= 26 && ClientTongs.movementLocked(mc.player)) {
                    throw new IllegalStateException("The second click restarted the catch");
                }
                if (ticks >= 33) {
                    attackKey(mc, false);
                    if (ClientTongs.movementLocked(mc.player) || state.strength() != 28) {
                        throw new IllegalStateException("Blocked catch did not unlock or incorrectly spent strength");
                    }
                    var crabs = mc.level.getEntitiesOfClass(ShoreCrab.class,
                            new AABB(mc.player.blockPosition()).inflate(6));
                    if (crabs.size() != 1 || ClientTongs.showsCatchHint(crabs.getFirst())) {
                        throw new IllegalStateException("Crab behind the wall did not remain in the world");
                    }
                    command(mc, "kill @e[type=xbgd:shore_crab,distance=..6]");
                    command(mc, "fill ~-2 180 ~1 ~1 181 ~2 minecraft:air");
                    command(mc, "tp @s ~ 180 ~ 0 24.1");
                    command(mc, "summon xbgd:shore_crab ~ 180 ~3.3 {NoAI:1b}");
                    stage = 20;
                    ticks = 0;
                }
            }
            case 20, 21 -> {
                if (ticks == 8) {
                    ShoreCrab crab = nearbyCrab(mc);
                    if (crab == null || ClientTongs.showsCatchHint(crab) || ShoreCapture.findTarget(mc.player) != null) {
                        throw new IllegalStateException("Out-of-range crab was marked as catchable at stage " + stage);
                    }
                    attackKey(mc, true);
                }
                if (ticks == 14) attackKey(mc, false);
                if (ticks == 36) {
                    if (nearbyCrab(mc) == null || state.strength() != 28) {
                        throw new IllegalStateException("Out-of-range crab was captured at stage " + stage);
                    }
                    command(mc, "kill @e[type=xbgd:shore_crab,distance=..6]");
                    if (stage == 20) {
                        command(mc, "tp @s ~ 180 ~ 0 37.8");
                        command(mc, "summon xbgd:shore_crab ~-0.27 180 ~1.9 {NoAI:1b}");
                    } else {
                        mc.options.setCameraType(CameraType.FIRST_PERSON);
                        command(mc, "tp @s ~ 180 ~ 0 18");
                        command(mc, "summon xbgd:shore_crab ~ 180 ~4.5 {size:1425}");
                    }
                    advance();
                }
            }
            case 22 -> {
                if (ticks < 24) return;
                ShoreCrab crab = nearbyCrab(mc);
                if (crab == null) return;
                if (crab.isFleeing()) throw new IllegalStateException("Crab fled before the player approached");
                screenshot(mc, "shore-crab-idle.png");
                mc.options.keyShift.setDown(true);
                stage = 43;
                ticks = 0;
            }
            case 43 -> {
                if (ticks == 7) command(mc, "execute at @e[type=xbgd:shore_crab,sort=nearest,limit=1,distance=..8] run tp @s ~ ~ ~-1.9 0 33");
                if (ticks >= 12) {
                    ShoreCrab crab = nearbyCrab(mc);
                    if (crab == null || !mc.player.isShiftKeyDown() || crab.isFleeing() || crab.distanceTo(mc.player) >= 3) {
                        throw new IllegalStateException("Sneaking inside the flee radius did not keep the crab calm");
                    }
                    if (ticks == 25) {
                        fleeingStart = crab.position();
                        mc.options.keyShift.setDown(false);
                        stage = 23;
                        ticks = 0;
                    }
                }
            }
            case 23 -> {
                ShoreCrab crab = nearbyCrab(mc);
                if (ticks <= 15 && crab != null && crab.isFleeing())
                    throw new IllegalStateException("A stationary player startled the crab");
                if (ticks == 16)
                    command(mc, "execute at @e[type=xbgd:shore_crab,sort=nearest,limit=1,distance=..8] run tp @s ~ ~ ~-3.2 0 25");
                if (ticks > 21 && ticks < 32) command(mc, "tp @s ~ ~ ~0.30");
                if (crab != null && crab.isFleeing() && crab.walkAnimation.speed() > 0.45f
                        && crab.position().distanceTo(fleeingStart) > 0.4
                        && crab.distanceTo(mc.player) > fleeingStart.distanceTo(mc.player.position()) + 0.2) {
                    screenshot(mc, "shore-crab-flee.png");
                    attackKey(mc, true);
                    stage = 44;
                    ticks = 0;
                }
                if (ticks > 50) throw new IllegalStateException("Approaching the crab did not trigger the running gait");
            }
            case 44 -> {
                if (ticks == 12) {
                    ShoreCrab crab = nearbyCrab(mc);
                    if (crab == null || crab.isFleeing() || mc.player.isShiftKeyDown()) {
                        throw new IllegalStateException("Readying tongs did not calm the fleeing crab");
                    }
                    command(mc, "execute at @e[type=xbgd:shore_crab,sort=nearest,limit=1,distance=..8] run tp @s ~ ~ ~-1.75 0 39");
                }
                if (ticks >= 15) {
                    ShoreCrab crab = nearbyCrab(mc);
                    if (crab == null || crab.isFleeing() || crab.distanceTo(mc.player) >= 3) {
                        throw new IllegalStateException("Crab fled during the tongs approach");
                    }
                    if (ShoreCapture.findTarget(mc.player) == crab) {
                        attackKey(mc, false);
                        advance();
                    } else if (ticks == 22) {
                        throw new IllegalStateException("Crab was outside the tongs aim");
                    }
                }
            }
            case 45 -> {
                if (ticks > 42 && state.strength() == 26) {
                    if (nearbyCrab(mc) != null) throw new IllegalStateException("The quiet catch left the live crab behind");
                    mc.player.getInventory().selected = (mc.player.getInventory().selected + 2) % 9;
                    command(mc, "give @s xbgd:mushroom_soup 3");
                    stage = 16;
                    ticks = 0;
                }
                if (ticks > 60) throw new IllegalStateException("Releasing the tongs did not capture the crab");
            }
            case 16 -> {
                if (ticks == 3) {
                    float raised = ClientTongs.raised(mc.player, 0);
                    if (raised <= 0 || raised >= 1) throw new IllegalStateException("Tongs skipped the holster animation");
                    screenshot(mc, "tongs-switch-out.png");
                }
                if (state.count(soup).intValueExact() == 132 && ticks > 10) {
                    if (ClientTongs.showsTongs(mc.player)) throw new IllegalStateException("Holster animation did not end");
                    for (int index = 0; index < mc.player.getInventory().getContainerSize(); index++) {
                        if (mc.player.getInventory().getItem(index).is(Xbgd.SOUP.get())) {
                            throw new IllegalStateException("Soup remains in the vanilla inventory");
                        }
                    }
                    command(mc, "kill @s");
                    advance();
                }
            }
            case 17 -> {
                if (mc.player != null && !mc.player.isAlive() && ticks > 22) {
                    mc.player.respawn();
                    mc.setScreen(null);
                    advance();
                }
            }
            case 18 -> {
                if (mc.player != null && mc.player.isAlive() && ticks > 20) {
                    if (state.strength() != 26 || state.count(soup).intValueExact() != 132 || !state.carries(soup)) {
                        throw new IllegalStateException("Meal stock, carried slots or strength did not survive death");
                    }
                    command(mc, "item replace entity @s hotbar.0 with xbgd:sea_tongs");
                    command(mc, "item replace entity @s inventory.5 with minecraft:iron_axe");
                    mc.player.getInventory().selected = 0;
                    stage = 24;
                    ticks = 0;
                }
            }
            case 24 -> {
                if (ticks == 4 && !ToolWheel.equip(ToolWheel.Tool.TONGS)) throw new IllegalStateException("Missing backpack tool");
                if (ticks == 10) {
                    if (!ClientTongs.equipped(mc.player)) throw new IllegalStateException("Missing test tool");
                    screenshot(mc, "tool-wheel-hud.png");
                    originalWheel = ToolWheel.order();
                    wheelTongs = wheelIndex(ToolWheel.Tool.TONGS);
                    wheelAxe = wheelIndex(ToolWheel.Tool.AXE);
                    wheelHand = wheelIndex(ToolWheel.Tool.HAND);
                    wheelKey(mc, org.lwjgl.glfw.GLFW.GLFW_PRESS);
                    if (!(mc.screen instanceof ToolWheelScreen wheel)) throw new IllegalStateException("Tab did not open the tool wheel");
                    long openingSample = net.minecraft.Util.getMillis() + 90;
                    if (wheel.scale(0, openingSample) <= wheel.scale(4, openingSample)
                            || wheel.scale(1, openingSample) != wheel.scale(5, openingSample)) {
                        throw new IllegalStateException("Wheel buttons did not open in staggered opposite pairs");
                    }
                    advance();
                }
            }
            case 25 -> {
                if (!(mc.screen instanceof ToolWheelScreen wheel)) throw new IllegalStateException("Tool wheel closed early");
                if (ticks == 2) screenshot(mc, "tool-wheel-opening.png");
                if (ticks == 8) {
                    if (wheel.slotAt(wheel.slotX(wheelTongs), wheel.slotY(wheelTongs)) != wheelTongs) {
                        throw new IllegalStateException("Wheel hit testing is misaligned");
                    }
                    wheelCursor(mc, wheel, wheelTongs);
                }
                if (ticks == 14) screenshot(mc, "tool-wheel-hover.png");
                if (ticks == 18) wheel.mouseClicked(wheel.slotX(wheelTongs), wheel.slotY(wheelTongs), 0);
                if (ticks == 26) {
                    wheelCursor(mc, wheel, wheelAxe);
                    wheel.mouseDragged(wheel.slotX(wheelAxe), wheel.slotY(wheelAxe), 0, 0, 0);
                }
                if (ticks == 29) {
                    screenshot(mc, "tool-wheel-drag.png");
                    wheel.mouseReleased(wheel.slotX(wheelAxe), wheel.slotY(wheelAxe), 0);
                    if (wheel.tool(wheelAxe) != ToolWheel.Tool.TONGS || wheel.tool(wheelTongs) != ToolWheel.Tool.AXE
                            || ToolWheel.order()[wheelAxe] != ToolWheel.Tool.TONGS) {
                        throw new IllegalStateException("Dragging did not swap the tool positions");
                    }
                }
                if (ticks == 38) {
                    screenshot(mc, "tool-wheel-reordered.png");
                    wheelKey(mc, org.lwjgl.glfw.GLFW.GLFW_RELEASE);
                    if (!wheel.isClosing() || mc.screen != wheel) throw new IllegalStateException("Tab release skipped closing motion");
                    long closingSample = net.minecraft.Util.getMillis() + 50;
                    if (wheel.scale(0, closingSample) <= wheel.scale(4, closingSample)
                            || wheel.scale(4, closingSample) != wheel.scale(8, closingSample)) {
                        throw new IllegalStateException("Wheel buttons did not close in reverse staggered pairs");
                    }
                    advance();
                }
            }
            case 26 -> {
                if (ticks == 2 && mc.screen instanceof ToolWheelScreen wheel && wheel.opacity(net.minecraft.Util.getMillis()) < 1) {
                    screenshot(mc, "tool-wheel-closing.png");
                }
                if (ticks >= 8 && mc.screen == null) {
                    if (!ClientTongs.equipped(mc.player)) throw new IllegalStateException("Reordering selected another tool");
                    wheelKey(mc, org.lwjgl.glfw.GLFW.GLFW_PRESS);
                    wheelKey(mc, org.lwjgl.glfw.GLFW.GLFW_RELEASE);
                    advance();
                }
            }
            case 27 -> {
                if (!(mc.screen instanceof ToolWheelScreen wheel) || wheel.isClosing()) {
                    throw new IllegalStateException("A quick Tab tap did not leave the wheel open");
                }
                if (ticks == 8) {
                    double farX = wheelX(wheel, wheelTongs, 2.5);
                    double farY = wheelY(wheel, wheelTongs, 2.5);
                    wheel.mouseClicked(farX, farY, 0);
                    wheel.mouseReleased(farX, farY, 0);
                    if (wheel.hoveredSlot() >= 0 || wheel.isClosing()) {
                        throw new IllegalStateException("An outside click selected a tool in click mode");
                    }
                }
                if (ticks == 13) {
                    int x = wheel.slotX(wheelTongs);
                    int y = wheel.slotY(wheelTongs);
                    wheel.mouseClicked(x, y, 0);
                    wheel.mouseReleased(x, y, 0);
                    if (!wheel.isClosing()) throw new IllegalStateException("Clicking a tool did not close the wheel");
                    advance();
                }
            }
            case 28 -> {
                if (ticks >= 10 && mc.screen == null) {
                    if (!mc.player.getMainHandItem().is(net.minecraft.world.item.Items.IRON_AXE)) {
                        throw new IllegalStateException("Wheel did not equip inventory tool");
                    }
                    wheelKey(mc, org.lwjgl.glfw.GLFW.GLFW_PRESS);
                    advance();
                }
            }
            case 29 -> {
                if (!(mc.screen instanceof ToolWheelScreen wheel)) throw new IllegalStateException("Wheel did not reopen");
                if (ticks >= 8) {
                    int slot = (ticks - 8) % ToolWheel.SLOTS;
                    wheel.mouseMoved(wheelX(wheel, slot, 0.6), wheelY(wheel, slot, 0.6));
                    if (wheel.hoveredSlot() >= 0) throw new IllegalStateException("A position inside the ring selected a tool");
                }
                if (ticks == 13) {
                    wheelKey(mc, org.lwjgl.glfw.GLFW.GLFW_RELEASE);
                    if (!wheel.isClosing()) throw new IllegalStateException("Releasing Tab in the center did not close the wheel");
                    stage = 46;
                    ticks = 0;
                }
            }
            case 46 -> {
                if (ticks >= 8 && mc.screen == null) {
                    if (!mc.player.getMainHandItem().is(net.minecraft.world.item.Items.IRON_AXE)) {
                        throw new IllegalStateException("Releasing Tab inside the ring changed tools");
                    }
                    wheelKey(mc, org.lwjgl.glfw.GLFW.GLFW_PRESS);
                    advance();
                }
            }
            case 47 -> {
                if (!(mc.screen instanceof ToolWheelScreen wheel)) throw new IllegalStateException("Wheel did not reopen");
                if (ticks == 8) {
                    wheel.mouseMoved(wheelX(wheel, wheelHand, 2.5), wheelY(wheel, wheelHand, 2.5));
                    if (wheel.hoveredSlot() != wheelHand) throw new IllegalStateException("Held Tab did not select the outer sector");
                }
                if (ticks == 13) {
                    screenshot(mc, "tool-wheel-outer-hover.png");
                    wheelKey(mc, org.lwjgl.glfw.GLFW.GLFW_RELEASE);
                    stage = 30;
                    ticks = 0;
                }
            }
            case 30 -> {
                if (ticks >= 10 && mc.screen == null) {
                    if (!mc.player.getMainHandItem().isEmpty()) throw new IllegalStateException("Empty hand selection failed");
                    wheelKey(mc, org.lwjgl.glfw.GLFW.GLFW_PRESS);
                    wheelKey(mc, org.lwjgl.glfw.GLFW.GLFW_RELEASE);
                    stage = 48;
                    ticks = 0;
                }
            }
            case 48 -> {
                if (!(mc.screen instanceof ToolWheelScreen wheel) || wheel.isClosing()) {
                    throw new IllegalStateException("Tab did not reopen the click wheel");
                }
                if (ticks == 10) {
                    wheelCursor(mc, wheel, wheelTongs);
                    if (wheel.hoveredSlot() != wheelTongs) throw new IllegalStateException("Click mode did not hover the tool");
                    wheelKey(mc, org.lwjgl.glfw.GLFW.GLFW_PRESS);
                    if (!wheel.isClosing()) throw new IllegalStateException("Second Tab press did not close the wheel");
                    wheelKey(mc, org.lwjgl.glfw.GLFW.GLFW_RELEASE);
                    advance();
                }
            }
            case 49 -> {
                if (ticks >= 8 && mc.screen == null) {
                    if (!mc.player.getMainHandItem().isEmpty()) throw new IllegalStateException("Cancel equipped the hovered tool");
                    ToolWheel.saveOrder(originalWheel);
                    LogUtils.getLogger().info("XBGD meal smoke passed: Tab tap and click, Tab cancel, hold and release, inner dead zone, outer hover and drag swap");
                    stage = -1;
                }
            }
            case 31 -> {
                if (ticks == 10) {
                    keyboard(mc, org.lwjgl.glfw.GLFW.GLFW_KEY_E);
                    advance();
                }
            }
            case 32 -> {
                if (ticks == 10) {
                    if (!(mc.screen instanceof BackpackScreen bag)) throw new IllegalStateException("E failed to open backpack");
                    screenshot(mc, "backpack-main.png");
                    bag.mouseClicked(15, 15, 0);
                    if (!(mc.screen instanceof net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>)) {
                        throw new IllegalStateException("Switch to vanilla inventory failed");
                    }
                    advance();
                }
            }
            case 33 -> {
                if (ticks == 10) {
                    var screen = (net.minecraft.client.gui.screens.inventory.AbstractContainerScreen<?>) mc.screen;
                    screenshot(mc, "backpack-inventory-switch.png");
                    openCreativeTab((CreativeModeInventoryScreen) screen);
                }
                if (ticks == 15) {
                    var screen = (CreativeModeInventoryScreen) mc.screen;
                    screenshot(mc, "creative-tab.png");
                    net.neoforged.neoforge.common.NeoForge.EVENT_BUS.post(
                            new net.neoforged.neoforge.client.event.ScreenEvent.MouseButtonPressed.Pre(
                                    screen, ClientBackpack.x(screen) + 7, ClientBackpack.y(screen) + 8, 0));
                    if (!(mc.screen instanceof BackpackScreen)) throw new IllegalStateException("Switch to backpack failed");
                    stage = 50;
                    ticks = 0;
                }
            }
            case 50 -> {
                if (ticks == 10 && mc.screen instanceof BackpackScreen bag) {
                    int filterX = bag.width - bag.panelWidth() + 16;
                    bag.mouseClicked(filterX, bag.height - 14, 0);
                }
                if (ticks == 18 && mc.screen instanceof BackpackScreen bag) {
                    screenshot(mc, "backpack-filter.png");
                    int x = Math.max(8, bag.width - bag.panelWidth() + 16);
                    int y = bag.height - 50;
                    bag.mouseClicked(x, y, 0);
                    bag.mouseDragged(x, y - 95, 0, 0, -95);
                    bag.mouseReleased(x, y - 95, 0);
                }
                if (ticks == 36 && mc.screen instanceof BackpackScreen bag) {
                    screenshot(mc, "backpack-filter-bottom.png");
                    int x = bag.width - bag.panelWidth() + 16;
                    int y = bag.height - 39;
                    bag.mouseClicked(x, y, 0);
                    bag.mouseReleased(x, y, 0);
                }
                if (ticks == 39 && mc.screen instanceof BackpackScreen bag) {
                    bag.mouseClicked(bag.width - bag.panelWidth() + 16, bag.height - 14, 0);
                }
                if (ticks == 46 && mc.screen instanceof BackpackScreen bag) {
                    int x = bag.width - bag.panelWidth() + 16;
                    int viewport = Math.min(105, Math.max(1, bag.height - 40));
                    int y = bag.height - 19 - viewport;
                    bag.mouseClicked(x, y, 0);
                    bag.mouseReleased(x, y, 0);
                }
                if (ticks == 49 && mc.screen instanceof BackpackScreen bag) {
                    bag.mouseClicked(20, bag.height - 19, 0);
                    if (mc.screen != bag) throw new IllegalStateException("Meal shortcut replaced the backpack");
                }
                if (ticks == 57 && mc.screen instanceof BackpackScreen bag) {
                    int x = bag.width - bag.panelWidth() + 6 + bag.stride() / 2;
                    int y = 28 + bag.stride() / 2;
                    bag.mouseClicked(x, y, 0);
                    bag.mouseReleased(x, y, 0);
                }
                if (ticks == 65 && mc.screen instanceof BackpackScreen bag) {
                    if (!state.carries(soup)) throw new IllegalStateException("Backpack consumable did not enter the meal bag");
                    screenshot(mc, "backpack-meal-expanded.png");
                    int panelWidth = Math.min(128, Math.max(70, bag.width - bag.panelWidth() - 20));
                    bag.mouseClicked(15 + panelWidth / 6, bag.height - 64, 0);
                }
                if (ticks == 72 && mc.screen instanceof BackpackScreen bag) {
                    if (state.carries(soup)) throw new IllegalStateException("Backpack meal minus button did not remove carried meal");
                    int gap = Math.clamp((bag.height - 56) / 6, 13, 25);
                    bag.mouseClicked(bag.width - 15, bag.height / 2 - gap * 5 / 2 + gap * 3, 0);
                }
                if (ticks == 75 && mc.screen instanceof BackpackScreen bag) {
                    bag.mouseClicked(20, bag.height - 19, 0);
                }
                if (ticks == 78 && mc.screen instanceof BackpackScreen bag) {
                    screenshot(mc, "backpack-quick-outfit.png");
                    int gap = Math.clamp((bag.height - 56) / 6, 13, 25);
                    bag.mouseClicked(bag.width - 15, bag.height / 2 - gap * 5 / 2 + gap * 2, 0);
                    int sortX = bag.width - bag.panelWidth() + 29 + (bag.panelWidth() - 60) / 2;
                    bag.mouseClicked(sortX, bag.height - 14, 0);
                }
                if (ticks == 88 && mc.screen instanceof BackpackScreen bag) {
                    screenshot(mc, "backpack-sort.png");
                    int x = bag.width - bag.panelWidth() + 29 + (bag.panelWidth() - 60) / 2;
                    int viewport = Math.min(105, Math.max(1, bag.height - 40));
                    int top = bag.height - 29 - viewport;
                    int row = Math.min(21, viewport / 5);
                    bag.mouseClicked(x, top + 2 * row + 7, 0);
                    bag.mouseClicked(x, top + 4 * row + 7, 0);
                }
                if (ticks == 92 && mc.screen instanceof BackpackScreen bag) {
                    screenshot(mc, "backpack-sort-price-reverse.png");
                    int x = bag.width - bag.panelWidth() + 29 + (bag.panelWidth() - 60) / 2;
                    bag.mouseClicked(x, bag.height - 14, 0);
                    stage = 34;
                    ticks = 0;
                }
            }
            case 34 -> {
                if (ticks == 12 && mc.screen instanceof BackpackScreen bag) {
                    int gap = Math.clamp((bag.height - 56) / 6, 13, 25);
                    bag.mouseClicked(bag.width - 15, bag.height / 2 - gap * 5 / 2 + gap * 2, 0);
                }
                if (ticks == 17 && mc.screen instanceof BackpackScreen bag) {
                    int x = bag.width - bag.panelWidth() + 6 + bag.stride() / 2;
                    int y = 28 + bag.stride() / 2;
                    bag.mouseClicked(x, y, 0);
                    bag.mouseReleased(x, y, 0);
                }
                if (ticks == 27 && mc.screen instanceof BackpackScreen bag) {
                    screenshot(mc, "backpack-crab-details.png");
                    int detail = Math.min(138, Math.max(70, bag.width - bag.panelWidth() - 12));
                    bag.mouseClicked(bag.width - bag.panelWidth() + 3 - detail / 2, Math.max(28, (bag.height - 145) / 2) + 107, 0);
                }
                if (ticks >= 32 && mc.screen == null) {
                    advance();
                }
            }
            case 35 -> {
                if (ticks == 6) {
                    if (!ClientParcels.active(mc.player)) throw new IllegalStateException("Missing drop movement lock");
                    screenshot(mc, "backpack-drop.png");
                }
                if (ticks == 28) {
                    if (!storedSizes().equals(List.of(1425))) {
                        throw new IllegalStateException("Price descending did not place the higher-priced crab first");
                    }
                    MealNetwork.drop(specimenSlot(), 1);
                    advance();
                }
            }
            case 36 -> {
                if (ticks == 40) {
                    GroundParcel box = GroundParcel.nearest(mc.player);
                    if (box == null || box.count() != 2 || box.sizeScale() < 1.2f
                            || !storedSizes().isEmpty()) {
                        throw new IllegalStateException("Crab parcels did not merge without auto-pickup");
                    }
                    screenshot(mc, "backpack-ground-crab.png");
                    keyboard(mc, org.lwjgl.glfw.GLFW.GLFW_KEY_F);
                    advance();
                }
            }
            case 37 -> {
                if (ticks == 9) {
                    if (!ClientParcels.active(mc.player)) throw new IllegalStateException("Missing pickup movement lock");
                    screenshot(mc, "backpack-pickup.png");
                }
                if (ticks == 35) {
                    var sizes = storedSizes();
                    if (!sizes.equals(List.of(1425, 1750)) || GroundParcel.nearest(mc.player) != null) {
                        throw new IllegalStateException("Pickup did not preserve each specimen size: " + sizes);
                    }
                    MealNetwork.drop(-1, 80);
                    advance();
                }
            }
            case 38 -> {
                if (ticks == 30) {
                    GroundParcel parcel = GroundParcel.nearest(mc.player);
                    if (parcel == null || parcel.count() != 80 || state.count(soup).intValueExact() != 50) {
                        throw new IllegalStateException("Bulk food drop failed");
                    }
                    keyboard(mc, org.lwjgl.glfw.GLFW.GLFW_KEY_F);
                    advance();
                }
            }
            case 39 -> {
                if (ticks == 32) {
                    if (state.count(soup).intValueExact() != 130 || GroundParcel.nearest(mc.player) != null) {
                        throw new IllegalStateException("Bulk pickup did not return soup to the exclusive food store");
                    }
                    MealNetwork.send(MealNetwork.Action.SHOWCASE, specimenSlot());
                    advance();
                }
            }
            case 40 -> {
                if (ticks == 4) {
                    if (!ClientShowcase.visible(mc.player)) throw new IllegalStateException("Showcase did not start");
                    mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
                }
                if (ticks == 15) {
                    screenshot(mc, "backpack-showcase.png");
                    MealNetwork.send(MealNetwork.Action.STOW_SHOWCASE, 0);
                }
                if (ticks == 30) {
                    if (ClientShowcase.visible(mc.player)) throw new IllegalStateException("Showcase did not stow");
                    mc.options.setCameraType(CameraType.FIRST_PERSON);
                    command(mc, "summon minecraft:item ~0.8 ~0.12 ~ {Item:{id:\"xbgd:shore_crab_specimen\",count:1,components:{\"minecraft:custom_data\":{size:1560}}}}");
                    command(mc, "summon minecraft:item ~-1.45 ~0.12 ~ {Item:{id:\"xbgd:sea_tongs\",count:1}}");
                    command(mc, "summon minecraft:item ~ ~0.12 ~1.1 {Item:{id:\"xbgd:mushroom_soup\",count:3}}");
                    command(mc, "summon minecraft:item ~1.8 ~0.12 ~ {Item:{id:\"xbgd:shore_crab_specimen\",count:1,components:{\"minecraft:custom_data\":{size:1690}}}}");
                    stage = 51;
                    ticks = 0;
                }
            }
            case 130 -> {
                if (ticks == 70) {
                    var parcels = mc.level.getEntitiesOfClass(GroundParcel.class, mc.player.getBoundingBox().inflate(8));
                    if (parcels.size() != 3 || parcels.stream().anyMatch(p ->
                            Math.abs(p.getX()-Math.floor(p.getX())-.5) > .001 ||
                            Math.abs(p.getZ()-parcelTestZ-1.5) > .001 || Math.abs(p.getYRot()) > .01))
                        throw new IllegalStateException("Parcel placement or yaw mismatch " + parcels.stream().map(p -> p.position()+"/"+p.getYRot()).toList());
                    screenshot(mc, "creature-parcels-front.png");
                }
                if (ticks == 82) command(mc, "tp @s " + (parcelTestX+2.3) + " 200 " + (parcelTestZ+4.7) + " 151 23");
                if (ticks == 110) screenshot(mc, "creature-parcels-reverse.png");
                if (ticks == 130) {
                    mc.options.hideGui = false;
                    LogUtils.getLogger().info("XBGD parcel placement smoke passed");
                    mc.stop();
                }
            }
            case 113 -> {
                if (mc.screen != null && mc.screen.getClass().getName().endsWith(".QuestGenerateScreen"))
                    mc.setScreen(null);
                int empty = wheelIndex(ToolWheel.Tool.EMPTY);
                if (ticks == 30) {
                    wheelKey(mc, org.lwjgl.glfw.GLFW.GLFW_PRESS);
                    wheelKey(mc, org.lwjgl.glfw.GLFW.GLFW_RELEASE);
                }
                if (ticks == 42 || ticks == 49) {
                    var wheel = (ToolWheelScreen) mc.screen;
                    wheel.mouseMoved(wheel.width / 2.0 - 9, wheel.height / 2.0 - 3);
                    if (wheel.hoveredSlot() != -1) throw new IllegalStateException("Inner ring selected a slot");
                    if (ticks == 49) screenshot(mc, "wheel-inner-pointer.png");
                }
                if (ticks == 54) {
                    var wheel = (ToolWheelScreen) mc.screen;
                    wheel.mouseClicked(wheel.slotX(empty), wheel.slotY(empty), 0);
                    wheel.mouseReleased(wheel.slotX(empty), wheel.slotY(empty), 0);
                }
                if (ticks == 69) {
                    if (mc.screen != null || !mc.player.getMainHandItem().isEmpty())
                        throw new IllegalStateException("Empty slot did not stow pickaxe");
                    mc.player.getInventory().selected = 0;
                    wheelKey(mc, org.lwjgl.glfw.GLFW.GLFW_PRESS);
                }
                if (ticks == 81) {
                    var wheel = (ToolWheelScreen) mc.screen;
                    wheel.mouseMoved(wheel.slotX(empty), wheel.slotY(empty));
                    wheelKey(mc, org.lwjgl.glfw.GLFW.GLFW_RELEASE);
                }
                if (ticks == 96) {
                    if (mc.screen != null || !mc.player.getMainHandItem().isEmpty())
                        throw new IllegalStateException("Held Tab empty slot failed");
                    LogUtils.getLogger().info("XBGD empty wheel PASSED");
                    stage = -1;
                    mc.stop();
                }
            }
            case 112 -> {
                if (mc.screen != null && mc.screen.getClass().getName().endsWith(".QuestGenerateScreen"))
                    mc.setScreen(null);
                if (ticks == 12) {
                    MealNetwork.send(MealNetwork.Action.EAT_ITEM, -1);
                    for (var entry : MealNetwork.clientBackpack.entries())
                        if (entry.stack().is(Xbgd.TONGS.get())) MealNetwork.send(MealNetwork.Action.EQUIP_TOOL, entry.slot());
                }
                if (ticks == 22) command(mc, "summon xbgd:shore_crab ~ ~ ~2");
                var crab = nearbyCrab(mc);
                if (ticks > 28 && ticks < 87 && (crab == null || crab.isFleeing()))
                    throw new IllegalStateException("Calm approach failed at " + ticks);
                if (ticks == 43) mc.options.keyShift.setDown(true);
                if (ticks == 48 || ticks == 63 || ticks == 91) mc.options.keyUp.setDown(true);
                if (ticks == 54 || ticks == 69 || ticks == 103) mc.options.keyUp.setDown(false);
                if (ticks == 55 || ticks == 76 || ticks == 87)
                    command(mc, "execute at @e[type=xbgd:shore_crab,sort=nearest,limit=1] run tp @s ~ ~ ~-2.8 0 25");
                if (ticks == 57) mc.options.keyShift.setDown(false);
                if (ticks == 59) attackKey(mc, true);
                if (ticks == 73) MealNetwork.send(MealNetwork.Action.CANCEL, 0);
                if (ticks >= 91 && ticks <= 100) mc.player.setSprinting(true);
                if (ticks >= 91 && crab != null && crab.isFleeing()) checkedLateLock = true;
                if (ticks == 125) {
                    if (!checkedLateLock || crab == null || crab.isFleeing())
                        throw new IllegalStateException("Rush or settle failed: " + checkedLateLock);
                    LogUtils.getLogger().info("XBGD shore approach PASSED");
                    mc.stop();
                    stage = -1;
                }
            }
            case 101 -> {
                if (mc.screen != null && mc.screen.getClass().getName().endsWith(".QuestGenerateScreen"))
                    mc.setScreen(null);
                if (ticks == 12) {
                    command(mc, "summon item ~-1 ~0.1 ~ {Item:{id:\"xbgd:apple\",count:3}}");
                    command(mc, "summon item ~1 ~0.1 ~ {Item:{id:\"xbgd:mushroom_soup\",count:2}}");
                    command(mc, "summon item ~ ~0.1 ~2 {Item:{id:\"xbgd:plum\",count:1}}");
                }
                if (ticks == 35) mc.keyboardHandler.keyPress(mc.getWindow().getWindow(), 70, 0, 1, 0);
                if (ticks == 58) mc.keyboardHandler.keyPress(mc.getWindow().getWindow(), 70, 0, 0, 0);
                if (ticks == 80) {
                    long apples = 0;
                    for (var entry : MealNetwork.clientBackpack.entries()) {
                        if (entry.stack().getDescriptionId().endsWith(".apple")) apples += entry.count();
                    }
                    var remaining = mc.level.getEntitiesOfClass(GroundParcel.class, mc.player.getBoundingBox().inflate(3));
                    if (apples != 3 || state.count(soup).intValue() != 2 || remaining.size() != 1
                            || !remaining.getFirst().display().getDescriptionId().endsWith(".plum"))
                        throw new IllegalStateException("Batch: apples=" + apples + " soup=" + state.count(soup)
                                + " remaining=" + remaining.size() + " screen=" + mc.screen);
                    var server = mc.getSingleplayerServer();
                    var id = mc.player.getUUID();
                    server.execute(() -> {
                        var player = server.getPlayerList().getPlayer(id);
                        var meals = Xbgd.state(player);
                        for (var meal : MealState.Meal.values()) meals.add(meal, 3);
                        Xbgd.commit(player, meals);
                    });
                }
                if (ticks == 100) mc.setScreen(new BackpackScreen());
                if (ticks == 119 && mc.screen instanceof BackpackScreen bag) {
                    screenshot(mc, "catalog-first-36.png");
                }
                if (ticks >= 120 && ticks < 170 && mc.screen instanceof BackpackScreen bag)
                    bag.mouseScrolled(bag.width-52, bag.height/2, 0, -10);
                if (ticks == 170 && mc.screen instanceof BackpackScreen bag) {
                    screenshot(mc, "catalog-last-page.png");
                    mc.setScreen(null);
                    var gold = java.util.Arrays.stream(MealState.Meal.values()).filter(m -> m.quality == 4).findFirst().orElseThrow();
                    MealNetwork.send(MealNetwork.Action.CARRY, gold.ordinal());
                    MealNetwork.send(MealNetwork.Action.EAT, 0);
                }
                if (ticks == 190) {
                    var next = state.nextMeal();
                    if (next == null || next.quality != 4 || state.strength() != next.strength || state.count(next).intValue() != 2)
                        throw new IllegalStateException("Gold meal quick-eat failed");
                    LogUtils.getLogger().info("XBGD catalog smoke PASSED");
                    mc.stop();
                    stage = -1;
                }
            }
            case 51 -> {
                int key = org.lwjgl.glfw.GLFW.GLFW_KEY_F;
                if (ticks == 10) {
                    mc.keyboardHandler.keyPress(mc.getWindow().getWindow(), key, 0, org.lwjgl.glfw.GLFW.GLFW_PRESS, 0);
                }
                if (ticks == 14) {
                    if (ClientParcels.active(mc.player) || !storedSizes().equals(List.of(1425, 1750))) {
                        throw new IllegalStateException("Batch pickup fired before half a second");
                    }
                    screenshot(mc, "backpack-pickup-hold-progress.png");
                }
                if (ticks == 26) {
                    if (!ClientParcels.active(mc.player)) throw new IllegalStateException("Hold did not start batch pickup");
                    mc.keyboardHandler.keyPress(mc.getWindow().getWindow(), key, 0, org.lwjgl.glfw.GLFW.GLFW_RELEASE, 0);
                }
                if (ticks == 64) {
                    var stored = BackpackStorage.load(MealNetwork.clientBackpack.save(mc.level.registryAccess()), mc.level.registryAccess());
                    var items = new java.util.ArrayList<BackpackStorage.Entry>();
                    stored.entries().forEach(items::add);
                    if (items.size() != 4 || items.stream().anyMatch(entry -> entry.count() != 1)
                            || items.stream().noneMatch(entry -> entry.stack().is(Xbgd.TONGS.get()))
                            || items.stream().noneMatch(entry -> entry.stack().is(Xbgd.SPECIMEN.get())
                                    && entry.stack().get(net.minecraft.core.component.DataComponents.CUSTOM_DATA)
                                            .copyTag().getInt("size") == 1560)) {
                        throw new IllegalStateException("Batch items or specimen size missing from the dedicated backpack");
                    }
                    if (mc.player.getInventory().items.stream().anyMatch(GroundParcel::belongs)
                            || !state.count(soup).equals(BigInteger.valueOf(133))) {
                        throw new IllegalStateException("Batch pickup routed items to the wrong storage");
                    }
                    var survivor = GroundParcel.nearest(mc.player);
                    if (survivor == null || mc.player.distanceToSqr(survivor) <= 1.5 * 1.5 || GroundParcel.canBatchPickUp(mc.player)) {
                        throw new IllegalStateException("Pickup did not respect the 1.5-block radius");
                    }
                    keyboard(mc, org.lwjgl.glfw.GLFW.GLFW_KEY_E);
                }
                if (ticks == 75) {
                    if (!(mc.screen instanceof BackpackScreen bag)) throw new IllegalStateException("Backpack did not open");
                    int gap = Math.clamp((bag.height - 56) / 6, 13, 25);
                    bag.mouseClicked(bag.width - 15, bag.height / 2 - gap * 5 / 2 + gap * 5, 0);
                }
                if (ticks == 81) {
                    screenshot(mc, "backpack-other.png");
                }
                if (ticks == 89) {
                    var bag = (BackpackScreen) mc.screen;
                    int gap = Math.clamp((bag.height - 56) / 6, 13, 25);
                    bag.mouseClicked(bag.width - 15, bag.height / 2 - gap * 5 / 2 + gap * 2, 0);
                }
                if (ticks == 97) {
                    screenshot(mc, "backpack-pickup-stored.png");
                    var bag = (BackpackScreen) mc.screen;
                    bag.onClose();
                }
                if (ticks == 107) {
                    if (mc.screen != null || ToolWheel.Tool.TONGS.find(mc.player) >= -1) {
                        throw new IllegalStateException("Picked-up tongs are missing from the tool wheel");
                    }
                    wheelTongs = wheelIndex(ToolWheel.Tool.TONGS);
                    keyboard(mc, org.lwjgl.glfw.GLFW.GLFW_KEY_TAB);
                    if (!(mc.screen instanceof ToolWheelScreen wheel)) throw new IllegalStateException("Tab did not open the tool wheel");
                    wheelCursor(mc, wheel, wheelTongs);
                }
                if (ticks == 117) {
                    screenshot(mc, "tool-wheel-tongs.png");
                    var wheel = (ToolWheelScreen) mc.screen;
                    int x = wheel.slotX(wheelTongs);
                    int y = wheel.slotY(wheelTongs);
                    wheel.mouseClicked(x, y, 0);
                    wheel.mouseReleased(x, y, 0);
                }
                if (ticks == 134) {
                    if (mc.screen != null || !ClientTongs.equipped(mc.player)
                            || mc.player.getInventory().items.stream().anyMatch(GroundParcel::belongs)) {
                        throw new IllegalStateException("Wheel tool did not equip independently of the vanilla inventory");
                    }
                    LogUtils.getLogger().info("XBGD backpack smoke passed: tap pickup, half-second hold, 1.5-block radius, item migration, and wheel equip");
                    stage = -1;
                }
            }
            default -> throw new IllegalStateException("Unknown stage");
        }
    }

    private static List<Integer> storedSizes() {
        var sizes = new java.util.ArrayList<Integer>();
        for (var entry : MealNetwork.clientBackpack.entries()) {
            if (entry.stack().is(Xbgd.SPECIMEN.get())) {
                sizes.add(entry.stack().get(net.minecraft.core.component.DataComponents.CUSTOM_DATA).copyTag().getInt("size"));
            }
        }
        sizes.sort(Integer::compare);
        return sizes;
    }

    private static int specimenSlot() {
        for (var entry : MealNetwork.clientBackpack.entries()) {
            if (entry.stack().is(Xbgd.SPECIMEN.get())) return entry.slot();
        }
        throw new IllegalStateException("Missing backpack specimen");
    }

    private static int wheelIndex(ToolWheel.Tool tool) {
        return java.util.Arrays.asList(ToolWheel.order()).indexOf(tool);
    }

    private static void wheelKey(Minecraft mc, int action) {
        mc.keyboardHandler.keyPress(mc.getWindow().getWindow(), org.lwjgl.glfw.GLFW.GLFW_KEY_TAB, 0, action, 0);
    }

    private static void keyboard(Minecraft mc, int key) {
        mc.keyboardHandler.keyPress(mc.getWindow().getWindow(), key, 0, org.lwjgl.glfw.GLFW.GLFW_PRESS, 0);
        mc.keyboardHandler.keyPress(mc.getWindow().getWindow(), key, 0, org.lwjgl.glfw.GLFW.GLFW_RELEASE, 0);
    }

    private static void wheelCursor(Minecraft mc, ToolWheelScreen wheel, int slot) {
        wheel.mouseMoved(wheel.slotX(slot), wheel.slotY(slot));
    }

    private static double wheelX(ToolWheelScreen wheel, int slot, double distance) {
        double center = wheel.width / 2.0;
        return center + (wheel.slotX(slot) - center) * distance;
    }

    private static double wheelY(ToolWheelScreen wheel, int slot, double distance) {
        double center = wheel.height / 2.0;
        return center + (wheel.slotY(slot) - center) * distance;
    }

    private static void checkItemViews(Minecraft mc) {
        for (var item : List.of(Xbgd.TONGS.get(), Xbgd.SPECIMEN.get(), Xbgd.SOUP.get())) {
            var original = mc.getItemRenderer().getModel(new ItemStack(item), mc.level, mc.player, 0);
            var gui = original.applyTransform(ItemDisplayContext.GUI, new com.mojang.blaze3d.vertex.PoseStack(), false);
            for (var context : List.of(ItemDisplayContext.FIRST_PERSON_RIGHT_HAND, ItemDisplayContext.THIRD_PERSON_RIGHT_HAND)) {
                var hand = original.applyTransform(context, new com.mojang.blaze3d.vertex.PoseStack(), false);
                if (gui == hand || gui == mc.getModelManager().getMissingModel() || hand == mc.getModelManager().getMissingModel()) {
                    throw new IllegalStateException("Missing or unsplit item models for " + item);
                }
            }
        }
    }

    private static void checkPocketMotion() {
        var motion = new TongsMotion(100, 104, ShoreCrab.REFERENCE_SIZE);
        for (var skin : net.minecraft.client.resources.PlayerSkin.Model.values()) {
            for (boolean firstPerson : new boolean[]{true, false}) {
                var clamped = TongsClips.sample(skin, firstPerson, motion, 108).catchPose();
                var inHand = TongsClips.sample(skin, firstPerson, motion, 133).catchPose();
                var carrying = TongsClips.sample(skin, firstPerson, motion, 134.5).catchPose();
                var atPocket = TongsClips.sample(skin, firstPerson, motion, 136.5).catchPose();
                var tucked = TongsClips.sample(skin, firstPerson, motion, 139).catchPose();
                if (clamped.scale() != 1 || clamped.toHand() != 0 || clamped.pocketPose() != 0
                        || inHand.scale() != 1 || inHand.toHand() != 1
                        || carrying.scale() != 1 || carrying.toHand() != 1 || carrying.pocketPose() <= 0
                        || atPocket.toHand() != 1 || atPocket.pocketPose() < 0.99
                        || atPocket.scale() <= 0 || atPocket.scale() >= 1 || tucked.scale() != 0) {
                    throw new IllegalStateException("Incorrect specimen transfer: " + List.of(clamped, inHand, atPocket, tucked));
                }
            }
        }
    }

    private static ShoreCrab nearbyCrab(Minecraft mc) {
        return mc.level.getEntitiesOfClass(ShoreCrab.class, new AABB(mc.player.blockPosition()).inflate(8),
                ShoreCrab::isAlive).stream().findFirst().orElse(null);
    }

    private static void openCreativeTab(CreativeModeInventoryScreen screen) {
        var tab = Xbgd.CREATIVE_TAB.get();
        var tabs = CreativeModeTabRegistry.getSortedCreativeModeTabs().stream()
                .filter(net.minecraft.world.item.CreativeModeTab::hasAnyItems).toList();
        int index = tabs.indexOf(tab);
        if (index < 0) throw new IllegalStateException("Missing creative tab");
        int first = index / 10 * 10;
        var page = new CreativeTabsScreenPage(tabs.subList(first, Math.min(first + 10, tabs.size())));
        var pageButtons = screen.children().stream().filter(Button.class::isInstance).map(Button.class::cast).toList();
        if (!pageButtons.isEmpty()) {
            var previous = pageButtons.stream().filter(button -> button.getMessage().getString().equals("<")).findFirst().orElseThrow();
            var next = pageButtons.stream().filter(button -> button.getMessage().getString().equals(">")).findFirst().orElseThrow();
            for (int i = 10; i < tabs.size(); i += 10) previous.onPress();
            for (int i = 0; i < first; i += 10) next.onPress();
        }
        int column = page.getColumn(tab);
        int x = tab.isAlignedRight() ? screen.getXSize() - 27 * (7 - column) + 1 : 27 * column;
        int y = page.isTop(tab) ? -32 : screen.getYSize();
        screen.mouseReleased(screen.getGuiLeft() + x + 13, screen.getGuiTop() + y + 16, 0);
        if (!screen.getMenu().getSlot(0).getItem().is(Xbgd.TONGS.get())) {
            throw new IllegalStateException("Creative tab did not open");
        }
    }

    private static void checkCreativeTab(Minecraft mc) {
        CreativeModeTabs.tryRebuildTabContents(mc.level.enabledFeatures(), true, mc.level.registryAccess());
        var tab = Xbgd.CREATIVE_TAB.get();
        for (var entry : Xbgd.ITEMS.getEntries()) {
            ItemStack stack = new ItemStack(entry.get());
            if (tab.getDisplayItems().stream().noneMatch(displayed -> ItemStack.isSameItem(displayed, stack))
                    || !CreativeModeTabs.searchTab().contains(stack)) {
                throw new IllegalStateException("Item missing from creative inventory: " + entry.getId());
            }
        }
    }

    private static void checkStorageGrid() {
        int top = 30;
        for (int panelWidth : new int[]{105, 146, 188}) {
            for (int screenHeight : new int[]{150, 201, 360, 471}) {
                var sparse = MealScreen.StorageGrid.fit(panelWidth, screenHeight, 1);
                if (sparse.rows() != sparse.viewport() / sparse.stride() || sparse.scrollLimit() != 0) {
                    throw new IllegalStateException("Sparse list added a clipped empty row");
                }

                var full = MealScreen.StorageGrid.fit(panelWidth, screenHeight, 97);
                if (full.rows() != 25 || full.scrollLimit() <= 0) {
                    throw new IllegalStateException("Multirow list has incorrect scroll bounds");
                }
                var scroll = new MealScroll();
                scroll.advance(1000, full.scrollLimit());
                scroll.begin(1000);
                scroll.drag(full.contentHeight(), 1016);
                scroll.end(1016);
                for (long time = 1032; time <= 2400; time += 16) scroll.advance(time, full.scrollLimit());
                double center = full.centerY(full.rows() - 1) - scroll.position();
                if (scroll.position() != full.scrollLimit() || center - full.radius() - 2 < top
                        || center + full.radius() + 1 > top + full.viewport()) {
                    throw new IllegalStateException("Last item or its decorations are clipped after scrolling to the end");
                }
            }
        }
    }

    private static void command(Minecraft mc, String command) {
        mc.player.connection.sendCommand(command);
    }

    private static void mealKey(boolean down) {
        ClientMeals.MEAL_KEY.setDown(down);
        if (down) KeyMapping.click(InputConstants.getKey(ClientMeals.MEAL_KEY.saveString()));
    }

    private static void tap(MealScreen screen, int x, int y) {
        screen.mouseClicked(x, y, 0);
        screen.mouseReleased(x, y, 0);
    }

    private static void checkScrollPhysics() {
        var scroll = new MealScroll();
        scroll.advance(1000, 160);
        scroll.begin(1000);
        scroll.drag(-45, 1016);
        if (scroll.position() >= 0 || scroll.position() <= -45) throw new IllegalStateException("Missing edge resistance");
        scroll.end(1016);
        for (long time = 1032; time <= 2200; time += 16) scroll.advance(time, 160);
        if (Math.abs(scroll.position()) > 2) throw new IllegalStateException("List did not settle after overscroll");
        scroll.reset();
        scroll.advance(2200, 160);
        scroll.wheel(30);
        scroll.advance(2216, 160);
        if (scroll.position() <= 0 || scroll.position() >= 25) throw new IllegalStateException("Wheel did not ease into motion");
        scroll.begin(2216);
        scroll.drag(100, 2232);
        double atRelease = scroll.position();
        scroll.end(2232);
        scroll.advance(2248, 160);
        if (scroll.position() <= atRelease) throw new IllegalStateException("Missing release momentum");
        for (long time = 2264; time <= 3400; time += 16) scroll.advance(time, 160);
        if (scroll.position() < 0 || scroll.position() > 160.25) throw new IllegalStateException("List exceeded its resting bounds");
    }

    private static void attackKey(Minecraft mc, boolean down) {
        var attack = mc.options.keyAttack;
        attack.setDown(down);
        if (down) KeyMapping.click(InputConstants.getKey(attack.saveString()));
    }

    private static void screenshot(Minecraft mc, String name) {
        Screenshot.grab(mc.gameDirectory, name, mc.getMainRenderTarget(), ignored -> {});
    }

    private static void advance() {
        LogUtils.getLogger().info("XBGD meal smoke completed stage {}", stage);
        stage++;
        ticks = 0;
    }

    private static void checkStrengthHudMotion() {
        var motion = new StrengthHudMotion();
        long now = 1000;
        motion.sync(0, 30, now);
        if (motion.scale(now) != 0) throw new IllegalStateException("Strength HUD began visible without activity");
        motion.equip(now);
        motion.frame(now);
        motion.frame(now + 170);
        if (motion.scale(now + 170) <= 1 || !motion.low() || motion.warningScale(now + 170) == 1) {
            throw new IllegalStateException("Strength equip overshoot or low-strength pulse is missing");
        }
        long idle = now + StrengthHudMotion.IDLE_MS;
        if (motion.opacity(idle) != 1 || motion.opacity(idle + 150) >= 1 || motion.scale(idle + 240) != 0) {
            throw new IllegalStateException("Strength HUD did not fade and shrink after 3 seconds");
        }
        float shrinking = motion.scale(idle + 170);
        motion.equip(idle + 170);
        if (motion.scale(idle + 170) != shrinking || motion.scale(idle + 460) != 1) {
            throw new IllegalStateException("Tool equip did not reverse the in-progress shrink");
        }
        now = idle + 480;
        motion.sync(30, 30, now);
        for (int expected = 1; expected <= 30; expected++) {
            now += 35;
            motion.frame(now);
            motion.frame(now);
            if (motion.displayed() != expected || motion.numberScale(now) <= 1 || motion.low() != (expected < 5)) {
                throw new IllegalStateException("The counter skipped a value, pulse, or low-strength threshold: " + expected);
            }
        }
        for (int i = 0; i < 25; i++) motion.frame(now += 20);
        if (motion.fill() != 1 || Math.abs(motion.warningScale(now) - 1) > 0.001f) {
            throw new IllegalStateException("Strength ring or warning pulse did not settle at full strength");
        }
        motion.sync(28, 30, now);
        if (motion.displayed() != 28) throw new IllegalStateException("Spending strength did not update the number");
    }
}
