package xbgd;

import com.mojang.logging.LogUtils;
import java.util.concurrent.CompletableFuture;
import java.util.function.Function;
import net.minecraft.client.Minecraft;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.phys.AABB;

final class CreatureDensitySmoke {
    private static final BlockPos ORIGIN = new BlockPos(0, 262, -14);
    private static final BlockPos WATER = new BlockPos(0, 261, 0);
    private static final BlockPos BANK = new BlockPos(0, 262, -9);
    private static final ResourceLocation CREEK = ResourceLocation.fromNamespaceAndPath("xbgd_spawn_test", "misty_creek");
    private static CompletableFuture<?> pending;

    static void start(Minecraft mc) {
        mc.options.pauseOnLostFocus = false;
        pending = onServer(mc, player -> {
            player.serverLevel().getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(false, player.server);
            player.serverLevel().getGameRules().getRule(GameRules.RULE_DAYLIGHT).set(false, player.server);
            player.serverLevel().setDayTime(6000);
            player.getAbilities().flying = true;
            player.onUpdateAbilities();
            player.connection.teleport(.5, ORIGIN.getY(), ORIGIN.getZ() + .5, 0, 0);
            return null;
        });
    }

    static void tick(Minecraft mc, int age) {
        if (pending != null && pending.isCompletedExceptionally()) pending.join();
        if (age == 60) pending = onServer(mc, player -> {
            player.connection.teleport(.5, ORIGIN.getY(), ORIGIN.getZ() + .5, 0, 0);
            command(player, "fill -42 260 -56 42 260 28 minecraft:stone");
            command(player, "fill -42 261 -56 42 261 28 minecraft:grass_block");
            command(player, "fill -42 261 -8 42 261 8 minecraft:water");
            command(player, "fill -42 261 -11 42 261 -9 minecraft:sand");
            command(player, "fill -42 261 9 42 261 11 minecraft:sand");
            command(player, "gamerule commandModificationBlockLimit 200000");
            command(player, "fillbiome -44 256 -56 44 271 28 " + CREEK);
            var level = player.serverLevel();
            check(level.getBiome(WATER).unwrapKey().orElseThrow().location().equals(CREEK), "Test biome was not installed");
            check(FishHabitat.at(level, WATER).habitat().equals("river"), "Unlisted mod creek was not detected");
            check(ShoreSpecies.bank(level, BANK).riverDistance() <= 3, "River bank was not detected");
            level.getGameRules().getRule(GameRules.RULE_DOMOBSPAWNING).set(true, player.server);
            return null;
        });
        if (age == 650) pending = onServer(mc, player -> {
            var level = player.serverLevel();
            var center = player.blockPosition();
            var box = new AABB(center).inflate(40, 18, 40);
            var water = level.getEntitiesOfClass(SurfaceFish.class, box, SurfaceFish::isAlive);
            var landAndShore = level.getEntitiesOfClass(ShoreCrab.class, box, ShoreCrab::isAlive);
            long land = landAndShore.stream().filter(mob -> mob.species().land()).count();
            long shore = landAndShore.size() - land;
            check(water.size() >= CreatureSpawns.AQUATIC_TARGET && land >= CreatureSpawns.LAND_TARGET
                            && shore >= CreatureSpawns.SHORE_TARGET,
                    "Refill did not reach aquatic/land/shore targets: " + water.size() + "/" + land + "/" + shore);
            for (int i = 0; i < 8; i++) CreatureSpawns.replenish(level, center);
            check(level.getEntitiesOfClass(SurfaceFish.class, box).size() == water.size()
                    && level.getEntitiesOfClass(ShoreCrab.class, box).size() == landAndShore.size(), "Refill exceeded local targets");
            LogUtils.getLogger().info("XBGD creature density smoke PASSED: custom creek aquatic={}, land={}, shore={}",
                    water.size(), land, shore);
            return null;
        });
        if (age > 650 && pending.isDone()) mc.stop();
    }

    private static void command(ServerPlayer player, String command) {
        player.server.getCommands().performPrefixedCommand(player.createCommandSourceStack()
                .withPermission(4).withSuppressedOutput(), command);
    }

    private static <T> CompletableFuture<T> onServer(Minecraft mc, Function<ServerPlayer, T> task) {
        var server = mc.getSingleplayerServer();
        var id = mc.player.getUUID();
        return server.submit(() -> task.apply(server.getPlayerList().getPlayer(id)));
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
}
