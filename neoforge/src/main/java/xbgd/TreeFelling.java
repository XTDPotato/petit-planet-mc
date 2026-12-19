package xbgd;

import java.util.ArrayDeque;
import java.util.LinkedHashSet;
import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.tags.BlockTags;
import net.minecraft.world.item.AxeItem;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.event.level.BlockDropsEvent;

final class TreeFelling {
    private static boolean felling;

    static void onAxeBreak(BlockDropsEvent event) {
        if (felling || !(event.getBreaker() instanceof ServerPlayer player)
                || !(player.getMainHandItem().getItem() instanceof AxeItem)
                || !event.getState().is(BlockTags.LOGS)) return;
        var level = player.serverLevel();
        boolean chain = MealBonuses.tier(player, MealBonus.Kind.BREAK) > 0;
        // An ordinary axe rolls at the rooted base, not once per floating log above it.
        var below = event.getPos().below();
        var support = level.getBlockState(below);
        if (!chain && (support.is(BlockTags.LOGS) || !support.isFaceSturdy(level, below, Direction.UP))) return;
        var trunk = tree(level, event.getPos(), event.getState());
        if (trunk.isEmpty()) return;
        dropIdeaCard(level, event.getPos(), level.random.nextInt(100));
        if (!chain) return;
        int broken = breakLogs(player, trunk);
        if (broken > 0) MealBonuses.spend(player, MealBonus.Kind.BREAK);
    }

    static boolean fellWithPick(ServerPlayer player, BlockPos pos, BlockState state) {
        var trunk = tree(player.serverLevel(), pos, state);
        if (trunk.isEmpty() || !player.gameMode.destroyBlock(pos)) return false;
        breakLogs(player, trunk);
        dropIdeaCard(player.serverLevel(), pos, player.serverLevel().random.nextInt(100));
        MealBonuses.spend(player, MealBonus.Kind.BREAK);
        return true;
    }

    static void dropIdeaCard(ServerLevel level, BlockPos pos, int roll) {
        if (roll >= 5) return;
        var card = StarRewards.ideaCard(level.random);
        // The log may already be air. Give the flight a finite launch point even then.
        if (GroundParcel.minedDrop(level, pos, card, new Vec3(0, .9, 0)) == null)
            Block.popResource(level, pos.above(), card);
    }

    static List<BlockPos> tree(ServerLevel level, BlockPos base, BlockState state) {
        if (!state.is(BlockTags.LOGS)) return List.of();
        var connected = new LinkedHashSet<BlockPos>();
        var queue = new ArrayDeque<BlockPos>();
        queue.add(base);
        connected.add(base);
        boolean canopy = false;
        while (!queue.isEmpty() && connected.size() <= 48) {
            BlockPos log = queue.remove();
            for (Direction direction : Direction.values()) {
                if (direction == Direction.DOWN) continue;
                BlockPos next = log.relative(direction);
                if (!level.hasChunkAt(next) || !level.getWorldBorder().isWithinBounds(next)
                        || next.distManhattan(base) > 16) continue;
                var adjacent = level.getBlockState(next);
                if (adjacent.is(BlockTags.LEAVES) && next.getY() > base.getY()) canopy = true;
                if (adjacent.is(state.getBlock()) && connected.add(next)) queue.add(next);
            }
        }
        connected.remove(base);
        return canopy && connected.size() < 48 ? List.copyOf(connected) : List.of();
    }

    private static int breakLogs(ServerPlayer player, List<BlockPos> trunk) {
        int broken = 0;
        felling = true;
        try {
            for (BlockPos pos : trunk.reversed()) {
                if (player.level().mayInteract(player, pos) && player.gameMode.destroyBlock(pos)) broken++;
            }
        } finally {
            felling = false;
        }
        return broken;
    }
}
