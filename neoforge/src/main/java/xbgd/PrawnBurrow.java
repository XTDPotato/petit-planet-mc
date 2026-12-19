package xbgd;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.phys.Vec3;

final class PrawnBurrow {
    static final int DIG_TICKS = 12;
    static final int HIDDEN_TICKS = 2 * 60 * 20;
    static final int EMERGE_TICKS = 16;
    static final int RUN_TICKS = 28;
    static final String DIG = "animation.shore_prawn.dig";
    static final String EMERGE = "animation.shore_prawn.emerge";

    static boolean applies(ShoreMotion motion) {
        return motion == ShoreMotion.TIGER_PRAWN || motion == ShoreMotion.SHRIMP
                || motion == ShoreMotion.HOP_SHRIMP;
    }

    static boolean supports(ServerLevel level, BlockPos pos) {
        var ground = pos.below();
        return level.hasChunkAt(pos) && level.getBlockState(ground).isFaceSturdy(level, ground, Direction.UP);
    }

    static Vec3 exit(ServerLevel level, ShoreCrab prawn, Vec3 origin) {
        if (available(level, prawn, origin)) return origin;
        var pos = BlockPos.containing(origin);
        for (int dy : new int[]{0, 1, -1}) {
            for (var direction : Direction.Plane.HORIZONTAL) {
                var neighbor = Vec3.atBottomCenterOf(pos.relative(direction).above(dy));
                if (available(level, prawn, neighbor)) return neighbor;
            }
        }
        return null;
    }

    private static boolean available(ServerLevel level, ShoreCrab prawn, Vec3 candidate) {
        var pos = BlockPos.containing(candidate);
        return level.hasChunkAt(pos) && level.getWorldBorder().isWithinBounds(pos)
                && (supports(level, pos) || level.getFluidState(pos).is(FluidTags.WATER))
                && level.noCollision(prawn, prawn.getBoundingBox().move(candidate.subtract(prawn.position())));
    }

    private PrawnBurrow() {}
}
