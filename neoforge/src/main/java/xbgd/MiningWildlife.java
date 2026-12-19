package xbgd;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.level.GameRules;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.EventHooks;

final class MiningWildlife {
    private static final String JUPITER = "bug_mu_xing_shu_fu";
    private static final double REVEAL_CHANCE = .20;

    static ShoreCrab reveal(ServerLevel level, BlockPos ore, Vec3 awayFrom) {
        if (!level.getGameRules().getBoolean(GameRules.RULE_DOMOBSPAWNING) || level.random.nextDouble() >= REVEAL_CHANCE)
            return null;
        var candidates = ShoreSpecies.all().stream().filter(s -> s.canEmergeFromMine(level, ore)).toList();
        if (candidates.isEmpty()) return null;
        var jupiter = ShoreSpecies.byId(JUPITER);
        var species = candidates.contains(jupiter) ? jupiter : candidates.get(level.random.nextInt(candidates.size()));
        var center = Vec3.atBottomCenterOf(ore);
        var away = center.subtract(awayFrom);
        var exit = Direction.getNearest(away.x, 0, away.z);
        if (exit.getAxis().isVertical()) exit = Direction.NORTH;
        var crab = species.entity.get().create(level);
        if (crab == null) return null;
        for (var dir : new Direction[] {exit, exit.getClockWise(), exit.getCounterClockWise(), exit.getOpposite()}) {
            var pos = ore.relative(dir);
            if (!level.hasChunkAt(pos) || !level.getWorldBorder().isWithinBounds(pos)
                    || !LandHabitat.allows(level, pos, "ground")) continue;
            var start = center.add(dir.getStepX() * .72, .24, dir.getStepZ() * .72);
            crab.moveTo(start, dir.toYRot(), 0);
            if (!level.noCollision(crab)) crab.moveTo(Vec3.atBottomCenterOf(pos).add(0, .24, 0), dir.toYRot(), 0);
            if (!level.noCollision(crab)) continue;
            EventHooks.finalizeMobSpawn(crab, level, level.getCurrentDifficultyAt(pos), MobSpawnType.TRIGGERED, null);
            if (!level.addFreshEntity(crab)) return null;
            crab.setDeltaMovement(dir.getStepX() * .16, .24, dir.getStepZ() * .16);
            return crab;
        }
        return null;
    }
}
