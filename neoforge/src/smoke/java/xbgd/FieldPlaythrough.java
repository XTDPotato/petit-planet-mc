package xbgd;

import com.mojang.logging.LogUtils;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.Mth;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.client.event.RenderGuiEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;

import java.util.HashSet;
import java.util.List;
import java.util.concurrent.CompletableFuture;

final class FieldPlaythrough {
    private static final BlockPos CROP = new BlockPos(0, 180, 2);
    private static final BlockPos MOUND = CROP.east(4), QUARTZ = CROP.east(8), IRON = CROP.east(12);
    private static final int START_STRENGTH = 13;
    private static final int TOMATO = SeasonCrop.cultivarIds().indexOf("tomato");
    private static final HashSet<Long> AIR_SWINGS = new HashSet<>();
    private static CompletableFuture<Void> supplied;
    private static FieldRecording recording;
    private static BlockPos lookAt;
    private static long meteorOre;
    private static long tomatoes;

    static void start(Minecraft mc) {
        check("zh_cn".equals(mc.getLanguageManager().getSelected()), "Expected Chinese client");
        mc.options.pauseOnLostFocus = false;
        mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
        mc.getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);
        command(mc, "gamerule sendCommandFeedback false");
        command(mc, "gamerule doMobSpawning false");
        command(mc, "gamerule randomTickSpeed 0");
        command(mc, "weather clear");
        command(mc, "tp @s 0.5 180 0.5 0 38");
        NeoForge.EVENT_BUS.addListener(net.neoforged.bus.api.EventPriority.LOWEST,
                (RenderGuiEvent.Post event) -> { if (recording != null) recording.frame(mc); });
    }

    static void tick(Minecraft mc, int t) {
        if (t == 40) {
            command(mc, "fill -25 179 -14 27 179 21 minecraft:grass_block");
            command(mc, "fill -4 180 -4 17 182 8 minecraft:air");
            command(mc, "fill -2 179 0 15 179 0 minecraft:dirt_path");
            command(mc, "tp @s 0.5 180 0.5 0 38");
            command(mc, "gamemode survival");
            command(mc, "time set 1000");
            command(mc, "item replace entity @s hotbar.0 with xbgd:quick_root_fertilizer 2");
            command(mc, "item replace entity @s hotbar.1 with xbgd:tomato_seeds 8");
            command(mc, "item replace entity @s hotbar.2 with minecraft:water_bucket");
            set(mc, MOUND, "xbgd:meteor_mound");
            set(mc, QUARTZ, "xbgd:quartz_deposit");
            set(mc, IRON, "xbgd:iron_deposit");
            var server = mc.getSingleplayerServer();
            var id = mc.player.getUUID();
            supplied = server.submit(() -> {
                var player = server.getPlayerList().getPlayer(id);
                var meals = Xbgd.state(player);
                meals.restore(START_STRENGTH);
                Xbgd.store(player, meals, List.of(new ItemStack(Xbgd.SHOVEL.get()), new ItemStack(Xbgd.PICK.get())));
                return null;
            });
        }
        if (t >= 65 && lookAt != null) aim(mc, lookAt);
        switch (t) {
            case 65 -> {
                supplied.join();
                check(mc.player.onGround() && mc.level.getBlockState(CROP.below()).is(Blocks.GRASS_BLOCK),
                        "Fixture terrain unavailable");
                lookAt = CROP;
                mc.gui.getChat().clearMessages(false);
                recording = new FieldRecording(mc);
            }
            case 87 -> check(ToolWheel.equip(ToolWheel.Tool.SHOVEL), "Shovel missing");
            case 109 -> {
                mark(t, "precision dig");
                check(ClientPrecisionPlanting.key(GLFW.GLFW_KEY_T, GLFW.GLFW_PRESS), "Precision mode not entered");
                check(ClientPrecisionPlanting.active() && CROP.equals(ShovelGround.target(mc.player)), "Crop bed not targeted");
            }
            case 125 -> attack(mc);
            case 167 -> {
                check(mc.level.getBlockState(CROP).is(ShovelGround.HOLE.get()), "No seed hole");
                strength(START_STRENGTH - 1);
                check(ClientPrecisionPlanting.key(GLFW.GLFW_KEY_2, GLFW.GLFW_PRESS), "Seed tab unavailable");
                select(SeasonCrop.seeds(TOMATO).getItem());
                mark(t, "selected XBGD tomato seed packet");
            }
            case 188 -> {
                check(ClientPrecisionPlanting.seedInHand().stack().is(SeasonCrop.seeds(TOMATO).getItem()),
                        "Tomato seed packet missing from hand");
                attack(mc);
            }
            case 199 -> {
                check(ClientShovel.active(mc.player) && mc.level.getBlockState(CROP).is(ShovelGround.HOLE.get())
                        && mc.player.getInventory().getItem(1).getCount() == 8, "Skipped sowing windup");
            }
            case 224 -> {
                check(crop(mc).getValue(SeasonCrop.STAGE) < SeasonCrop.RIPE, "Tomato ripened immediately");
                check(mc.player.getInventory().getItem(1).getCount() == 7, "Seed not consumed");
                strength(START_STRENGTH - 1);
                check(ClientPrecisionPlanting.key(GLFW.GLFW_KEY_3, GLFW.GLFW_PRESS), "Water tab unavailable");
                select(Items.WATER_BUCKET);
            }
            case 232 -> attack(mc);
            case 240 -> check(ClientShovel.active(mc.player) && !crop(mc).getValue(SeasonCrop.WATERED),
                    "Skipped watering windup");
            case 259 -> {
                check(mc.level.getBlockState(CROP.below()).getValue(FarmBlock.MOISTURE) == 7, "Bed not watered");
                check(crop(mc).getValue(SeasonCrop.WATERED), "Tomato not marked as watered");
                check(mc.player.getInventory().getItem(2).is(Items.BUCKET), "Water bucket not consumed");
                strength(START_STRENGTH - 1);
                select(SeasonCrop.ROOT_FERTILIZER.get());
                mark(t, "watered tomato; selected root fertilizer");
            }
            case 267 -> attack(mc);
            case 282 -> {
                check(crop(mc).getValue(SeasonCrop.FED) && mc.player.getInventory().getItem(0).getCount() == 1,
                        "Root fertilizer not applied");
            }
            case 294 -> attack(mc);
            case 306 -> {
                check(mc.player.getInventory().getItem(0).getCount() == 1, "Repeated fertilizer consumed");
                // Advance this test plot's due date, leaving its normal growth ticker in charge.
                command(mc, "data merge block 0 180 2 {ready:" + MarketData.day(MarketData.now()) + "L}");
                mark(t, "accelerated test plot maturity date");
            }
            case 336 -> {
                check(crop(mc).getValue(SeasonCrop.STAGE) == SeasonCrop.RIPE, "Tomato did not mature");
                tomatoes = backpackCount(PlantCatalog.variant(TOMATO, 1).getItem());
                var event = new InputEvent.InteractionKeyMappingTriggered(
                        1, mc.options.keyUse, InteractionHand.MAIN_HAND);
                check(NeoForge.EVENT_BUS.post(event).isCanceled(), "Harvest did not enter precision input");
            }
            case 359 -> {
                check(crop(mc).getValue(SeasonCrop.STAGE) == SeasonCrop.GROWING, "Tomato did not return to growth");
                check(backpackCount(PlantCatalog.variant(TOMATO, 1).getItem()) == tomatoes + 1,
                        "Harvested tomato missing from backpack");
                strength(START_STRENGTH - 1);
                check(ClientPrecisionPlanting.key(GLFW.GLFW_KEY_ESCAPE, GLFW.GLFW_PRESS)
                        && !ClientPrecisionPlanting.active(), "Precision mode did not exit");
                check(ToolWheel.equip(ToolWheel.Tool.HAND), "Could not put the shovel away");
                mark(t, "XBGD tomato passed: seed packet, water, fertilizer, maturity, harvest and regrowth state");
            }
            case 367 -> walk(mc, true);
            case 411 -> {
                check(near(mc, MOUND), "Walking did not reach the mound");
                lookAt = MOUND;
                check(ToolWheel.equip(ToolWheel.Tool.SHOVEL), "Could not equip shovel");
            }
            case 437 -> {
                check(MOUND.equals(ShovelGround.target(mc.player)), "Wrong mound target");
                meteorOre = meteorOre();
                mark(t, "dig meteor mound");
                attack(mc);
            }
            case 447 -> check(ClientShovel.active(mc.player) && mc.level.getBlockState(MOUND).is(ShovelGround.MOUND.get()),
                    "Digging windup was skipped");
            case 474 -> {
                check(mc.level.getBlockState(MOUND).is(ShovelGround.HOLE.get()), "Mound did not leave a hole");
                check(meteorOre() == meteorOre + 2, "Incorrect number of meteor rewards");
            }
            case 493 -> attack(mc);
            case 529 -> {
                strength(START_STRENGTH - 2);
                check(mc.level.isEmptyBlock(MOUND) && mc.level.getBlockState(MOUND.below()).is(Blocks.GRASS_BLOCK)
                        && meteorOre() == meteorOre + 2, "Filling changed the grass or awarded ore");
                mark(t, "mound passed: 2 rewards and filled hole");
                walk(mc, true);
            }
            case 575 -> {
                check(near(mc, QUARTZ), "Walking did not reach the quartz");
                lookAt = QUARTZ;
                check(ToolWheel.equip(ToolWheel.Tool.AXE), "Pick missing");
            }
            case 604 -> {
                check(QUARTZ.equals(PickMining.target(mc.player)) && remaining(mc, QUARTZ) == 5, "Wrong quartz target");
                mark(t, "single strike on quartz");
                attack(mc);
            }
            case 642 -> {
                check(remaining(mc, QUARTZ) == 4, "Tap must remove exactly one unit");
                strength(START_STRENGTH - 3);
                mark(t, "hold to mine remaining quartz");
                hold(mc);
            }
            case 761 -> {
                checkDepleted(mc, QUARTZ, Xbgd.MINED_QUARTZ.get());
                strength(START_STRENGTH - 7);
                mark(t, "quartz passed: 5 separate drops and hold stopped");
                mc.options.keyAttack.setDown(false);
                walk(mc, true);
            }
            case 808 -> {
                check(near(mc, IRON), "Walking did not reach the iron");
                lookAt = IRON;
            }
            case 833 -> {
                check(IRON.equals(PickMining.target(mc.player)) && remaining(mc, IRON) == 5, "Wrong iron target");
                mark(t, "hold to mine iron");
                hold(mc);
            }
            case 985 -> {
                checkDepleted(mc, IRON, Xbgd.MINED_IRON.get());
                strength(START_STRENGTH - 12);
                mark(t, "iron passed: 5 separate drops and hold stopped");
                mc.options.keyAttack.setDown(false);
                lookAt = null;
            }
            case 1007 -> {
                check(PickMining.target(mc.player) == null, "Expected empty air");
                mark(t, "hold attack in air");
                hold(mc);
            }
            case 1071 -> {
                check(AIR_SWINGS.size() == 1 && !ClientPick.active(mc.player), "Air swing did not happen exactly once");
                strength(START_STRENGTH - 12);
                mark(t, "air swing passed");
                mc.options.keyAttack.setDown(false);
            }
            case 1105 -> {
                recording.finish();
                recording = null;
                LogUtils.getLogger().info("XBGD field playthrough passed");
                mc.stop();
            }
            default -> {
                BlockPos destination = t > 367 && t < 411 ? MOUND : t > 529 && t < 575 ? QUARTZ
                        : t > 761 && t < 808 ? IRON : null;
                if (destination != null && near(mc, destination)) walk(mc, false);
                if (t > 985 && t < 1007) mc.player.setXRot(Mth.lerp(.19f, mc.player.getXRot(), -12));
                if (t > 1007 && t < 1071 && ClientPick.startedAt(mc.player) != null)
                    AIR_SWINGS.add(ClientPick.startedAt(mc.player));
            }
        }
    }

    private static void aim(Minecraft mc, BlockPos pos) {
        var player = mc.player;
        Vec3 delta = Vec3.atBottomCenterOf(pos).add(0, .06, 0).subtract(player.getEyePosition());
        float yaw = (float)Math.toDegrees(Math.atan2(-delta.x, delta.z));
        if (!mc.options.keyLeft.isDown()) player.setYRot(Mth.rotLerp(.22f, player.getYRot(), yaw));
        else player.setYRot(Mth.rotLerp(.22f, player.getYRot(), 0));
        float pitch = (float)Math.toDegrees(Math.atan2(-delta.y, delta.horizontalDistance()));
        player.setXRot(Mth.lerp(.22f, player.getXRot(), mc.options.keyLeft.isDown() ? 29 : pitch));
    }

    private static boolean near(Minecraft mc, BlockPos pos) { return mc.player.getX() >= pos.getX() + .40; }
    private static void walk(Minecraft mc, boolean move) { mc.options.keyLeft.setDown(move); }
    private static void hold(Minecraft mc) { mc.options.keyAttack.setDown(true); attack(mc); }
    private static void attack(Minecraft mc) {
        var event = new InputEvent.InteractionKeyMappingTriggered(0, mc.options.keyAttack, InteractionHand.MAIN_HAND);
        check(NeoForge.EVENT_BUS.post(event).isCanceled(), "Tool leaked into vanilla attack");
    }
    private static int remaining(Minecraft mc, BlockPos pos) {
        return mc.level.getBlockState(pos).getOptionalValue(SurfaceOre.REMAINING).orElse(0);
    }
    private static void strength(int expected) {
        int actual = MealNetwork.clientState.strength();
        check(actual == expected, "Expected strength " + expected + ", got " + actual);
    }
    private static void checkDepleted(Minecraft mc, BlockPos pos, net.minecraft.world.item.Item material) {
        check(remaining(mc, pos) == 0 && !ClientPick.active(mc.player), "Hold did not stop at a spent ore pile");
        var drops = mc.level.getEntitiesOfClass(GroundParcel.class, new AABB(pos).inflate(1, .3, 1), GroundParcel::mined);
        var cells = new HashSet<BlockPos>();
        check(drops.size() == 5 && drops.stream().allMatch(drop -> drop.count() == 1
                && drop.blockPosition().getY() == pos.getY() && !drop.blockPosition().equals(pos)
                && cells.add(drop.blockPosition())), "Expected five single drops in separate cells around the pile");
        long ore = drops.stream().filter(d -> d.display().is(material)).count();
        long stone = drops.stream().filter(d -> d.display().is(Xbgd.MINED_STONE.get())).count();
        long rare = drops.stream().filter(d -> d.display().is(Xbgd.GOLDFLUX.get())).count();
        check(ore <= 3 && stone <= 2 && ore + stone + rare == 5, "Incorrect pile rewards");
    }
    private static long meteorOre() {
        return backpackCount(Xbgd.METEOR_ORE.get());
    }
    private static long backpackCount(net.minecraft.world.item.Item item) {
        long count = 0;
        for (var entry : MealNetwork.clientBackpack.entries())
            if (entry.stack().is(item)) count += entry.count();
        return count;
    }
    private static net.minecraft.world.level.block.state.BlockState crop(Minecraft mc) {
        var state = mc.level.getBlockState(CROP);
        check(state.is(BuiltInRegistries.BLOCK.get(Xbgd.id("tomato_crop"))), "Expected XBGD tomato crop: " + state);
        return state;
    }
    private static void select(net.minecraft.world.item.Item item) {
        var materials = ClientPrecisionPlanting.shown();
        for (int i = 0; i < materials.size(); i++) {
            if (materials.get(i).stack().is(item)) {
                ClientPrecisionPlanting.select(i + 1);
                return;
            }
        }
        throw new IllegalStateException("Precision material not found: " + item);
    }
    private static void mark(int tick, String event) {
        LogUtils.getLogger().info("XBGD field recording {}s (tick {}): {}", recording.seconds(), tick, event);
    }
    private static void set(Minecraft mc, BlockPos pos, String id) {
        command(mc, "setblock " + pos.getX() + " " + pos.getY() + " " + pos.getZ() + " " + id);
    }
    private static void command(Minecraft mc, String text) { mc.player.connection.sendCommand(text); }
    private static void check(boolean passed, String message) {
        if (!passed) throw new IllegalStateException(message);
    }
}
