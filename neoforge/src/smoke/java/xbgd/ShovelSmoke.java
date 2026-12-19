package xbgd;

import com.mojang.logging.LogUtils;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.item.Item;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.FarmBlock;
import net.minecraft.world.item.Items;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.common.NeoForge;
import org.lwjgl.glfw.GLFW;

final class ShovelSmoke {
    private static BlockPos target;
    private static int seedsBefore;
    private static int ticks;
    private static java.util.concurrent.CompletableFuture<Boolean> exposed;

    static void start(Minecraft mc) {
        check("zh_cn".equals(mc.getLanguageManager().getSelected()), "Expected Chinese client");
        OreSmoke.checkHeldModel(mc, GroundToolRender.SHOVEL);
        mc.options.pauseOnLostFocus = false;
        mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
        mc.getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);
        command(mc, "gamerule sendCommandFeedback false");
        command(mc, "time set 0");
        command(mc, "weather clear");
        command(mc, "fill ~-22 179 ~-22 ~22 179 ~22 minecraft:grass_block");
        command(mc, "tp @s ~ 180 ~ -45 46");
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        server.execute(() -> {
            var player = server.getPlayerList().getPlayer(id);
            Xbgd.store(player, Xbgd.state(player), java.util.List.of(new net.minecraft.world.item.ItemStack(Xbgd.SHOVEL.get())));
        });
    }

    static void tick(Minecraft mc) {
        switch (++ticks) {
            case 12 -> {
                target = mc.player.blockPosition().south().east();
                command(mc, "setblock " + coords(target) + " xbgd:meteor_mound");
                command(mc, "setblock " + coords(target.east(2).above(5)) + " minecraft:glass");
            }
            case 26 -> {
                check(ToolWheel.equip(ToolWheel.Tool.SHOVEL), "Shovel missing from the tool wheel");
                var server = mc.getSingleplayerServer();
                exposed = server.submit(() -> MoundFalls.exposedGrass(server.overworld(), target.east(3))
                        && !MoundFalls.exposedGrass(server.overworld(), target.east(2)));
            }
            case 36 -> mc.options.setCameraType(CameraType.FIRST_PERSON);
            case 41 -> {
                screenshot(mc, "shovel-held-first.png");
                mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
            }
            case 46 -> {
                check(exposed.join(), "Covered grass accepted or exposed grass rejected");
                check(ClientShowcase.holdingShovel(mc.player), "Tool wheel did not equip the shovel");
                if (Boolean.getBoolean("xbgd.seedPacketSmoke")) {
                    check(ClientPrecisionPlanting.key(GLFW.GLFW_KEY_T, GLFW.GLFW_PRESS), "Could not enter precision mode");
                    ticks = 609;
                    return;
                }
                var aimed = ShovelGround.target(mc.player);
                check(target.equals(aimed), "Expected mound " + target + ", targeted " + aimed);
                screenshot(mc, "shovel-01-mound.png");
                attack(mc);
                attack(mc);
            }
            case 55 -> {
                check(ClientShovel.active(mc.player), "No digging animation");
                check(mc.level.getBlockState(target).is(ShovelGround.MOUND.get()), "Mound changed before the strike");
                screenshot(mc, "shovel-02-dig.png");
            }
            case 72 -> {
                check(mc.level.getBlockState(target).is(ShovelGround.HOLE.get()), "Dig did not make a hole");
                check(count() == 2, "Mound did not grant exactly two ore");
                screenshot(mc, "shovel-03-reward.png");
            }
            case 86, 164 -> attack(mc);
            case 95 -> mc.options.setCameraType(CameraType.FIRST_PERSON);
            case 98 -> screenshot(mc, "shovel-04-fill.png");
            case 105 -> mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
            case 116, 194 -> {
                check(mc.level.isEmptyBlock(target) && mc.level.getBlockState(target.below()).is(Blocks.GRASS_BLOCK),
                        "Shovel did not preserve the original grass");
                check(count() == 2, "Extra ore from plain grass or filling a hole");
            }
            case 124 -> attack(mc);
            case 152 -> check(mc.level.getBlockState(target).is(ShovelGround.HOLE.get()), "Ordinary grass did not get a hole");
            case 195 -> command(mc, "time set 11000");
            case 210 -> {
                command(mc, "time set 1000");
                command(mc, "give @s minecraft:wheat_seeds 27");
                command(mc, "give @s minecraft:beetroot_seeds 17");
                command(mc, "give @s minecraft:carrot 7");
                command(mc, "give @s minecraft:potato 5");
                command(mc, "give @s minecraft:water_bucket 1");
                mc.options.setCameraType(CameraType.FIRST_PERSON);
                check(ClientPrecisionPlanting.key(GLFW.GLFW_KEY_T, GLFW.GLFW_PRESS), "T did not enter precision mode");
                check(ClientPrecisionPlanting.active() && mc.options.getCameraType() == CameraType.THIRD_PERSON_BACK,
                        "Precision mode did not take the third-person camera");
            }
            case 224 -> screenshot(mc, "precision-01-hud.png");
            case 226 -> {
                mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
                command(mc, "tp @s ~ 180 ~ -45 4");
            }
            case 232 -> screenshot(mc, "precision-02-front.png");
            case 235 -> {
                mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
                command(mc, "tp @s ~ 180 ~ -45 46");
            }
            case 247 -> attack(mc);
            case 278 -> {
                check(mc.level.getBlockState(target).is(ShovelGround.HOLE.get()), "Precision dig did not make a hole");
                check(ClientPrecisionPlanting.key(GLFW.GLFW_KEY_2, GLFW.GLFW_PRESS), "Could not select seed mode");
                check(ClientPrecisionPlanting.shown().stream().anyMatch(m -> m.stack().is(Items.WHEAT_SEEDS)),
                        "Wheat seeds are missing from precision material slots");
                int wheat = 0;
                var shown = ClientPrecisionPlanting.shown();
                for (int i = 0; i < shown.size(); i++) if (shown.get(i).stack().is(Items.WHEAT_SEEDS)) wheat = i + 1;
                ClientPrecisionPlanting.select(wheat);
            }
            case 287 -> {
                check(PrecisionPlanting.hit(mc.player).getBlockPos().equals(target), "Seed not aimed at the shovel hole");
                attack(mc);
            }
            case 301 -> {
                check(mc.level.getBlockState(target).is(Blocks.WHEAT), "Precision seed did not use the shovel hole: "
                        + mc.level.getBlockState(target));
                check(ClientPrecisionPlanting.key(GLFW.GLFW_KEY_3, GLFW.GLFW_PRESS), "Could not select watering mode");
                attack(mc);
            }
            case 319 -> {
                check(mc.level.getBlockState(target.below()).getValue(FarmBlock.MOISTURE) == 7, "Precision watering did not hydrate farmland");
                check(ClientPrecisionPlanting.key(GLFW.GLFW_KEY_ESCAPE, GLFW.GLFW_PRESS), "Escape did not leave precision");
                check(!ClientPrecisionPlanting.active() && mc.options.getCameraType() == CameraType.FIRST_PERSON,
                        "Precision mode did not restore the camera");
            }
            case 325 -> {
                command(mc, "setblock " + coords(target) + " minecraft:air");
                command(mc, "setblock " + coords(target.below()) + " minecraft:grass_block");
                command(mc, "gamemode survival");
                strength(mc, 0);
            }
            case 337 -> {
                check(ClientPrecisionPlanting.key(GLFW.GLFW_KEY_T, GLFW.GLFW_PRESS), "Could not reopen precision mode");
                var materials = ClientPrecisionPlanting.shown();
                for (int i = 0; i < materials.size(); i++) {
                    if (materials.get(i).stack().is(Items.WHEAT_SEEDS)) ClientPrecisionPlanting.select(i + 1);
                }
                check(ClientPrecisionPlanting.selected() != null && ClientPrecisionPlanting.selected().stack().is(Items.WHEAT_SEEDS),
                        "Direct sowing has no selected seed");
                seedsBefore = mc.player.getInventory().countItem(Items.WHEAT_SEEDS);
                check(target.below().equals(PrecisionPlanting.soil(mc.player, PrecisionPlanting.hit(mc.player), false)),
                        "Grass did not preview as a sowing target");
                attack(mc);
            }
            case 350 -> {
                check(mc.level.getBlockState(target).is(Blocks.WHEAT), "Direct sowing did not plant on grass");
                check(mc.player.getInventory().countItem(Items.WHEAT_SEEDS) == seedsBefore - 1,
                        "Direct sowing did not consume exactly one seed");
                check(PrecisionPlanting.soil(mc.player, PrecisionPlanting.hit(mc.player), false) == null,
                        "An occupied plot was accepted as a sowing target");
                attack(mc);
            }
            case 363 -> {
                check(mc.player.getInventory().countItem(Items.WHEAT_SEEDS) == seedsBefore - 1,
                        "Clicking an occupied plot consumed a seed");
                check(MealNetwork.clientState.strength() == 0, "Sowing changed strength");
                screenshot(mc, "precision-direct-sow.png");
                LogUtils.getLogger().info("XBGD precision planting passed: hole, seed, water, direct sow and blocked replant");
                if (Boolean.getBoolean("xbgd.precisionOnly")) {
                    ClientPrecisionPlanting.select(0);
                    attack(mc);
                }
            }
            case 375 -> {
                if (Boolean.getBoolean("xbgd.precisionOnly")) {
                    check(ClientExhaustion.active(mc.player, 0), "Zero strength did not play exhaustion");
                    check(mc.level.getBlockState(target).is(Blocks.WHEAT), "Zero strength removed a crop");
                    strength(mc, 1);
                    return;
                }
                int count = 0;
                for (var pos : BlockPos.betweenClosed(target.offset(-21, -1, -21), target.offset(21, 1, 21))) {
                    if (!mc.level.getBlockState(pos).is(ShovelGround.MOUND.get())) continue;
                    check(mc.level.getBlockState(pos.below()).is(Blocks.GRASS_BLOCK), "Mound is not on grass");
                    count++;
                }
                check(count >= 1 && count <= 2, "Unexpected number of natural mounds: " + count);
                LogUtils.getLogger().info("XBGD shovel smoke passed, natural mounds: {}", count);
                mc.stop();
            }
            case 400 -> attack(mc);
            case 435 -> {
                check(mc.level.isEmptyBlock(target), "Shovel did not remove crop");
                check(MealNetwork.clientState.strength() == 0 && !ClientExhaustion.active(mc.player, 0),
                        "Crop removal did not cost exactly one strength");
                LogUtils.getLogger().info("XBGD precision strength smoke passed");
                command(mc, "tp @s ~ 180 ~ 0 58");
                command(mc, "fill ~-1 179 ~1 ~1 179 ~3 minecraft:grass_block");
                var center = mc.player.blockPosition().south();
                for (int row = 0; row < 3; row++) for (int col = -1; col <= 1; col++)
                    command(mc, "setblock " + coords(center.south(row).east(col)) + " xbgd:shovel_hole");
            }
            case 447 -> {
                ClientPrecisionPlanting.selectMode(ClientPrecisionPlanting.Mode.SEED);
                selectWheat();
                var hit = PrecisionPlanting.hit(mc.player);
                var plots = PrecisionPlanting.plots(mc.player, hit, ClientPrecisionPlanting.selected().stack());
                check(plots.size() == 6 && plots.stream().allMatch(PrecisionPlanting.Plot::valid), "Expected a green 3x2 plot: " + plots);
                seedsBefore = mc.player.getInventory().countItem(Items.WHEAT_SEEDS);
                screenshot(mc, "precision-six-cells.png");
                attack(mc);
            }
            case 465 -> {
                var center = mc.player.blockPosition().south();
                for (int row = 0; row < 3; row++) for (int col = -1; col <= 1; col++) {
                    var state = mc.level.getBlockState(center.south(row).east(col));
                    check(state.is(row < 2 ? Blocks.WHEAT : ShovelGround.HOLE.get()), "Wrong batch sowing footprint");
                }
                check(mc.player.getInventory().countItem(Items.WHEAT_SEEDS) == seedsBefore - 6, "Batch sow did not use six seeds");
                var soil = center.below();
                command(mc, "setblock " + coords(center) + " minecraft:air");
                command(mc, "setblock " + coords(soil) + " minecraft:farmland[moisture=7]");
                command(mc, "setblock " + coords(center) + " xbgd:tomato_crop");
            }
            case 478 -> check(mc.level.getBlockState(mc.player.blockPosition().south()).getValue(SeasonCrop.STAGE) == SeasonCrop.SPROUT,
                    "Tomato started ripe");
            case 480, 520, 560 -> {
                long today = MarketData.day(MarketData.now());
                command(mc, "data merge block " + coords(mc.player.blockPosition().south()) + " {ready:" + today + "L}");
            }
            case 507, 547, 587 -> {
                check(SeasonCrop.ripe(mc.level.getBlockState(mc.player.blockPosition().south())), "Tomato did not ripen");
                MealNetwork.send(MealNetwork.Action.SHOVEL_WORK, PrecisionPlanting.HARVEST_REQUEST);
            }
            case 516, 556, 600 -> {
                var state = mc.level.getBlockState(mc.player.blockPosition().south());
                check(state.getValue(SeasonCrop.STAGE) == (ticks == 600 ? SeasonCrop.WITHERED : SeasonCrop.GROWING),
                        "Unexpected tomato stage after harvest: " + state);
                if (ticks == 600) {
                    screenshot(mc, "precision-tomato-withered.png");
                    LogUtils.getLogger().info("XBGD six-cell sow and three tomato harvests passed");
                    mc.stop();
                }
            }
            case 610 -> {
                command(mc, "item replace entity @s hotbar.0 with xbgd:tomato_seeds 4");
                command(mc, "item replace entity @s hotbar.1 with xbgd:corn_seeds 4");
                ClientPrecisionPlanting.selectMode(ClientPrecisionPlanting.Mode.SEED);
                mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
                command(mc, "tp @s ~ 180 ~ 0 4");
            }
            case 625 -> selectSeedPacket("tomato");
            case 632 -> checkSeedPacket(mc, "tomato");
            case 635 -> selectSeedPacket("corn");
            case 643 -> checkSeedPacket(mc, "corn");
            case 645 -> {
                command(mc, "clear @s xbgd:corn_seeds");
                command(mc, "clear @s xbgd:tomato_seeds");
            }
            case 651 -> {
                var bag = ClientPrecisionPlanting.seedInHand().stack();
                check(!bag.is(seedPacket("corn")) && !bag.is(seedPacket("tomato")), "Consumed seed bag remained in hand");
                ClientPrecisionPlanting.selectMode(ClientPrecisionPlanting.Mode.WATER);
                check(ClientPrecisionPlanting.seedInHand().stack().isEmpty(), "Seed bag remained in watering mode");
                ClientPrecisionPlanting.exit();
                check(ClientPrecisionPlanting.seedInHand().stack().isEmpty(), "Seed bag remained after leaving precision mode");
                LogUtils.getLogger().info("XBGD seed packet selection and cleanup passed");
                mc.stop();
            }
        }
    }

    private static Item seedPacket(String crop) {
        return BuiltInRegistries.ITEM.get(Xbgd.id(crop + "_seeds"));
    }

    private static void selectSeedPacket(String crop) {
        check(ClientPrecisionPlanting.active(), "Precision mode exited before seed packet verification");
        var materials = ClientPrecisionPlanting.shown();
        for (int i = 0; i < materials.size(); i++) {
            if (materials.get(i).stack().is(seedPacket(crop))) {
                ClientPrecisionPlanting.select(i + 1);
                return;
            }
        }
        throw new IllegalStateException("Missing seed packet from precision materials: " + crop + " in " + materials);
    }

    private static void checkSeedPacket(Minecraft mc, String crop) {
        var held = ClientPrecisionPlanting.seedInHand();
        check(held.stack().is(seedPacket(crop)) && held.raised() > .99f, "Incorrect seed packet in hand: " + crop);
        var renderer = mc.getItemRenderer();
        check(renderer.getModel(held.stack(), mc.level, mc.player, 0) != mc.getModelManager().getMissingModel(),
                "Seed packet has no baked model: " + crop);
        screenshot(mc, "precision-seed-" + crop + ".png");
    }

    private static void selectWheat() {
        var materials = ClientPrecisionPlanting.shown();
        for (int i = 0; i < materials.size(); i++) {
            if (materials.get(i).stack().is(Items.WHEAT_SEEDS)) {
                ClientPrecisionPlanting.select(i + 1);
                return;
            }
        }
        throw new IllegalStateException("Missing wheat seeds");
    }

    private static void strength(Minecraft mc, int amount) {
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        server.execute(() -> {
            var player = server.getPlayerList().getPlayer(id);
            var meals = Xbgd.state(player);
            meals.restore(1);
            if (amount == 0) meals.spendForWork();
            Xbgd.commit(player, meals, false);
        });
    }

    private static long count() {
        long amount = 0;
        for (var entry : MealNetwork.clientBackpack.entries()) {
            if (entry.stack().is(Xbgd.METEOR_ORE.get())) amount += entry.count();
        }
        return amount;
    }

    private static void attack(Minecraft mc) {
        var event = new InputEvent.InteractionKeyMappingTriggered(0, mc.options.keyAttack,
                net.minecraft.world.InteractionHand.MAIN_HAND);
        check(NeoForge.EVENT_BUS.post(event).isCanceled(), "Shovel click leaked into vanilla attack");
    }

    private static String coords(BlockPos pos) { return pos.getX() + " " + pos.getY() + " " + pos.getZ(); }
    private static void command(Minecraft mc, String command) { mc.player.connection.sendCommand(command); }
    private static void screenshot(Minecraft mc, String name) {
        Screenshot.grab(mc.gameDirectory, name, mc.getMainRenderTarget(), ignored -> {});
    }
    private static void check(boolean passed, String message) { if (!passed) throw new IllegalStateException(message); }
}
