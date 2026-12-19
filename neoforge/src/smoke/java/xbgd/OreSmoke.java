package xbgd;

import com.mojang.logging.LogUtils;
import net.minecraft.client.CameraType;
import net.minecraft.client.Minecraft;
import net.minecraft.client.Screenshot;
import net.minecraft.core.BlockPos;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.AABB;
import net.neoforged.neoforge.client.event.InputEvent;
import net.neoforged.neoforge.common.NeoForge;

import java.util.HashSet;
import java.util.List;

final class OreSmoke {
    private static int ticks;
    private static BlockPos quartz, iron, gold;
    private static final HashSet<Long> AIR_SWINGS = new HashSet<>();
    private static boolean sawEjection;

    static void start(Minecraft mc) {
        check(mc.getLanguageManager().getSelected().equals("zh_cn"), "Expected Chinese client");
        checkHeldModel(mc, GroundToolRender.PICK);
        mc.options.pauseOnLostFocus = false;
        mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
        mc.getTutorial().setStep(net.minecraft.client.tutorial.TutorialSteps.NONE);
        command(mc, "gamerule sendCommandFeedback false");
        command(mc, "time set noon");
        command(mc, "weather clear");
        command(mc, "fill ~-8 179 ~-8 ~8 179 ~8 minecraft:grass_block");
        command(mc, "tp @s ~ 180 ~ 0 51");
        var server = mc.getSingleplayerServer();
        var uuid = mc.player.getUUID();
        server.execute(() -> {
            var player = server.getPlayerList().getPlayer(uuid);
            var meals = Xbgd.state(player);
            meals.setCapacity(15, true);
            Xbgd.store(player, meals, List.of(new ItemStack(Xbgd.PICK.get())));
        });
    }

    static void checkHeldModel(Minecraft mc, net.minecraft.client.resources.model.ModelResourceLocation location) {
        var model = mc.getModelManager().getModel(location);
        check(model != mc.getModelManager().getMissingModel()
                && model.getQuads(null, null, net.minecraft.util.RandomSource.create(0)).size() >= 24,
                "Held tool was missing or baked as a flat item: " + location);
    }

    static void tick(Minecraft mc) {
        switch (++ticks) {
            case 12 -> {
                quartz = mc.player.blockPosition().south();
                iron = quartz.east(4);
                gold = iron.east(4);
                command(mc, "setblock " + coords(quartz) + " xbgd:quartz_deposit");
                command(mc, "setblock " + coords(iron) + " xbgd:iron_deposit");
                command(mc, "setblock " + coords(gold) + " xbgd:goldflux_deposit");
            }
            case 24 -> check(ToolWheel.equip(ToolWheel.Tool.AXE), "Pick is absent from wheel");
            case 32 -> {
                mc.options.setCameraType(CameraType.THIRD_PERSON_FRONT);
                command(mc, "tp @s ~ 180 ~ 0 4");
            }
            case 37 -> {
                screenshot(mc, "ore-held-third.png");
                mc.options.setCameraType(CameraType.FIRST_PERSON);
            }
            case 42 -> {
                screenshot(mc, "ore-held-first.png");
                mc.options.setCameraType(CameraType.THIRD_PERSON_BACK);
                command(mc, "tp @s ~ 180 ~ 0 51");
            }
            case 48 -> {
                check(ClientShowcase.holdingPick(mc.player), "Pick never equipped");
                check(quartz.equals(PickMining.target(mc.player)), "Quartz not targeted");
                check(count(mc, quartz) == 5, "Quartz not at full size");
                checkDropOdds();
                screenshot(mc, "ore-01-quartz-full.png");
                attack(mc);
            }
            case 54 -> {
                check(ClientPick.active(mc.player) && ClientPick.sample(mc.player, 0).mining()
                        && count(mc, quartz) == 5 && MealNetwork.clientState.strength() == 15, "Wrong windup");
                screenshot(mc, "ore-02-swing.png");
            }
            case 84 -> {
                check(count(mc, quartz) == 4 && drops(mc, quartz).size() == 1
                        && MealNetwork.clientState.strength() == 14, "Tap did not cost and collect one unit");
                check(sawEjection && drops(mc, quartz).getFirst().minedOffset(0).lengthSqr() == 0,
                        "The ore did not fly from the pile and settle at its landing cell");
                mc.options.keyAttack.setDown(true);
                attack(mc);
            }
            case 126 -> {
                check(count(mc, quartz) <= 2, "Held attack did not repeat");
                screenshot(mc, "ore-03-depleted-quartz.png");
            }
            case 221 -> {
                check(count(mc, quartz) == 0 && !ClientPick.active(mc.player), "Pick did not stop after quartz was gone");
                checkDrops(mc, quartz, Xbgd.MINED_QUARTZ.get());
                mc.options.keyAttack.setDown(false);
                command(mc, "tp @s ~4 180 ~ 0 51");
            }
            case 233 -> {
                check(iron.equals(PickMining.target(mc.player)), "Iron not targeted");
                screenshot(mc, "ore-04-iron-full.png");
                mc.options.keyAttack.setDown(true);
                attack(mc);
            }
            case 393 -> {
                check(count(mc, iron) == 0 && !ClientPick.active(mc.player), "Iron did not finish after five strikes");
                check(MealNetwork.clientState.strength() == 5, "Incorrect charge after ten hits");
                checkDrops(mc, iron, Xbgd.MINED_IRON.get());
                mc.options.keyAttack.setDown(false);
                command(mc, "tp @s ~ 180 ~ 0 -15");
            }
            case 405 -> {
                check(PickMining.target(mc.player) == null, "Expected air");
                mc.options.keyAttack.setDown(true);
                attack(mc);
            }
            case 415 -> {
                check(ClientPick.active(mc.player) && !ClientPick.sample(mc.player, 0).mining(),
                        "Air swing did not use the sweep animation");
                screenshot(mc, "ore-sweep.png");
            }
            case 472 -> {
                check(AIR_SWINGS.size() == 1 && !ClientPick.active(mc.player), "Air swing repeated or did not play");
                check(MealNetwork.clientState.strength() == 5, "Air swing cost strength");
                checkDrops(mc, iron, Xbgd.MINED_IRON.get());
                mc.options.keyAttack.setDown(false);
                command(mc, "fill ~4 179 ~-3 ~6 179 ~4 minecraft:grass_block");
                command(mc, "tp @s ~4 180 ~ 0 51");
            }
            case 498 -> {
                check(gold.equals(PickMining.target(mc.player)) && count(mc, gold) == 5, "Goldflux not targeted");
                screenshot(mc, "ore-05-goldflux-full.png");
                mc.options.keyAttack.setDown(true);
                attack(mc);
            }
            case 654 -> {
                check(count(mc, gold) == 0 && !ClientPick.active(mc.player), "Goldflux did not finish after five strikes");
                checkDrops(mc, gold, Xbgd.GOLDFLUX.get());
                mc.options.keyAttack.setDown(false);
                check(MealNetwork.clientState.strength() == 0, "Expected exhaustion after fifteen hits");
            }
            case 660 -> attack(mc);
            case 669 -> {
                check(ClientExhaustion.active(mc.player, 0) && !ClientPick.active(mc.player),
                        "Empty-air attack without strength should play exhaustion instead of swinging");
                screenshot(mc, "ore-exhausted.png");
                checkPlacementWeights(mc);
                LogUtils.getLogger().info("XBGD surface-ore smoke passed: three deposits, 10% drop threshold and 10:10:1 worldgen");
                mc.stop();
            }
            default -> {
                if (ticks > 54 && ticks < 84 && !sawEjection) {
                    for (var drop : drops(mc, quartz)) {
                        float flight = drop.mineFlight(0);
                        if (flight < .25f || flight > .62f) continue;
                        var offset = drop.minedOffset(0);
                        var source = drop.position().add(offset.multiply(1 / (1.0 - flight), 0, 1 / (1.0 - flight)));
                        check(net.minecraft.world.phys.Vec3.atBottomCenterOf(quartz).distanceToSqr(source) < .02
                                && offset.y > .4 && !drop.inRange(mc.player, 4), "Incorrect mine ejection or airborne pickup");
                        sawEjection = true;
                        screenshot(mc, "ore-02b-mine-ejection.png");
                    }
                }
                if (ticks > 405 && ticks < 472 && ClientPick.startedAt(mc.player) != null)
                    AIR_SWINGS.add(ClientPick.startedAt(mc.player));
            }
        }
    }

    private static List<GroundParcel> drops(Minecraft mc, BlockPos center) {
        return mc.level.getEntitiesOfClass(GroundParcel.class, new AABB(center).inflate(1, .3, 1), GroundParcel::mined);
    }

    private static void checkDrops(Minecraft mc, BlockPos center, net.minecraft.world.item.Item material) {
        var drops = drops(mc, center);
        check(drops.size() == 5 && drops.stream().allMatch(p -> p.count() == 1), "Pile did not release five single drops");
        var cells = new HashSet<BlockPos>();
        for (var drop : drops) {
            var cell = drop.blockPosition();
            check(cell.getY() == center.getY() && !cell.equals(center) && cells.add(cell), "Drop overlaps another cell");
        }
        long ore = drops.stream().filter(drop -> drop.display().is(material)).count();
        long stone = drops.stream().filter(drop -> drop.display().is(Xbgd.MINED_STONE.get())).count();
        if (material == Xbgd.GOLDFLUX.get()) {
            check(ore == 3 && stone == 2, "Wrong Goldflux deposit rewards");
        } else {
            long rare = drops.stream().filter(drop -> drop.display().is(Xbgd.GOLDFLUX.get())).count();
            check(ore <= 3 && stone <= 2 && ore + stone + rare == 5, "Wrong normal deposit rewards");
        }
    }

    private static void checkDropOdds() {
        for (var type : List.of(SurfaceOre.QUARTZ, SurfaceOre.IRON)) {
            var state = type.get().defaultBlockState();
            check(SurfaceOre.material(state, Math.nextDown(.1)) == Xbgd.GOLDFLUX.get()
                    && SurfaceOre.material(state, .1) == Xbgd.MINED_STONE.get(), "Wrong 10% drop cutoff");
        }
        check(SurfaceOre.material(SurfaceOre.GOLDFLUX.get().defaultBlockState(), 0) == Xbgd.MINED_STONE.get(),
                "Goldflux ore should not roll its own rare drop");
    }

    private static void checkPlacementWeights(Minecraft mc) {
        var server = mc.getSingleplayerServer();
        var weights = server.submit(() -> {
            var registry = server.registryAccess().registryOrThrow(net.minecraft.core.registries.Registries.CONFIGURED_FEATURE);
            var feature = registry.get(Xbgd.id("surface_ores"));
            var config = (net.minecraft.world.level.levelgen.feature.configurations.SimpleBlockConfiguration)feature.config();
            var random = net.minecraft.util.RandomSource.create(824L);
            int[] counts = new int[3];
            for (int i = 0; i < 21_000; i++) {
                var state = config.toPlace().getState(random, BlockPos.ZERO);
                check(state.getValue(SurfaceOre.REMAINING) == 5, "Natural deposits must start full");
                if (state.is(SurfaceOre.QUARTZ.get())) counts[0]++;
                else if (state.is(SurfaceOre.IRON.get())) counts[1]++;
                else if (state.is(SurfaceOre.GOLDFLUX.get())) counts[2]++;
                else throw new IllegalStateException("Unexpected surface ore " + state);
            }
            return counts;
        }).join();
        check(Math.abs(weights[0] - 10_000) < 350 && Math.abs(weights[1] - 10_000) < 350
                && Math.abs(weights[2] - 1_000) < 120, "Incorrect worldgen weights: " + java.util.Arrays.toString(weights));
    }

    private static int count(Minecraft mc, BlockPos pos) {
        return mc.level.getBlockState(pos).getOptionalValue(SurfaceOre.REMAINING).orElse(0);
    }

    private static void attack(Minecraft mc) {
        var event = new InputEvent.InteractionKeyMappingTriggered(0, mc.options.keyAttack, InteractionHand.MAIN_HAND);
        check(NeoForge.EVENT_BUS.post(event).isCanceled(), "Attack leaked through to vanilla");
    }

    private static String coords(BlockPos pos) { return pos.getX() + " " + pos.getY() + " " + pos.getZ(); }
    private static void command(Minecraft mc, String command) { mc.player.connection.sendCommand(command); }
    private static void screenshot(Minecraft mc, String name) {
        Screenshot.grab(mc.gameDirectory, name, mc.getMainRenderTarget(), ignored -> {});
    }
    private static void check(boolean passed, String message) { if (!passed) throw new IllegalStateException(message); }
}
