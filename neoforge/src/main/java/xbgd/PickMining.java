package xbgd;

import net.minecraft.core.BlockPos;
import net.minecraft.core.particles.BlockParticleOption;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

final class PickMining {
    static final int IMPACT = 8, DURATION = 20, AIR_DURATION = 23, HOLD_REFRESH = 8;
    static final int REBOUND_DURATION = 25;
    enum Kind {
        AIR(AIR_DURATION), MINE(DURATION), REBOUND(REBOUND_DURATION), CHOP(18);

        final int duration;
        Kind(int duration) { this.duration = duration; }
    }
    private static final int HOLD_LEASE = 22;
    private static final AttributeModifier REBOUND_LOCK = new AttributeModifier(Xbgd.id("pick_rebound"),
            -1, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
    private static final Map<UUID, Swing> ACTIVE = new HashMap<>();
    private record Swing(ServerLevel level, BlockPos pos, BlockState block, long start, long heldUntil, Kind kind,
                         BlockHitResult wall) {
        Swing hold(long until) { return new Swing(level, pos, block, start, until, kind, wall); }
        Swing next(BlockState state, long now) { return new Swing(level, pos, state, now, heldUntil, kind, wall); }
    }

    static boolean busy(ServerPlayer player) { return ACTIVE.containsKey(player.getUUID()); }
    static boolean rebounding(ServerPlayer player) {
        var swing = ACTIVE.get(player.getUUID());
        return swing != null && swing.kind() == Kind.REBOUND;
    }
    static void clear(ServerPlayer player) {
        var swing = ACTIVE.remove(player.getUUID());
        if (swing != null && swing.kind() == Kind.REBOUND) Exhaustion.lock(player, REBOUND_LOCK, false);
    }

    static BlockPos target(Player player) {
        return workTarget(player, reboundHit(player));
    }

    private static BlockPos workTarget(Player player, BlockHitResult wall) {
        var eye = player.getEyePosition();
        var end = eye.add(player.getLookAngle().scale(4));
        var level = player.level();
        var hit = level.clip(new ClipContext(eye, end, ClipContext.Block.OUTLINE, ClipContext.Fluid.ANY, player));
        if (wall != null && level.getBlockState(wall.getBlockPos()).getBlock() instanceof OrchardTree) {
            var tree = wall.getBlockPos();
            // A horizontal swing at chest height can meet the trunk above its single root cell.
            if (hit.getType() != HitResult.Type.BLOCK || hit.getBlockPos().equals(tree)
                    || hit.getLocation().distanceToSqr(eye) >= wall.getLocation().subtract(eye).horizontalDistanceSqr())
                return OrchardTree.available(level.getBlockState(tree)) ? tree : null;
        }
        if (hit.getType() != HitResult.Type.BLOCK) return null;
        if (wall != null && wall.getLocation().subtract(eye).horizontalDistanceSqr()
                + 1e-6 < hit.getLocation().subtract(eye).horizontalDistanceSqr()) return null;
        var pos = hit.getBlockPos();
        if (level.getBlockState(pos).getBlock() instanceof OrchardTree)
            return OrchardTree.available(level.getBlockState(pos)) && eye.distanceToSqr(hit.getLocation()) <= 6.25 ? pos : null;
        if (level.getBlockState(pos).getBlock() instanceof SurfaceOre) return pos;
        if (player instanceof ServerPlayer server && MealBonuses.tier(player, MealBonus.Kind.BREAK) > 0
                && !TreeFelling.tree(server.serverLevel(), pos, level.getBlockState(pos)).isEmpty()) return pos;
        return hit.getDirection() == net.minecraft.core.Direction.UP
                && level.getBlockState(pos.above()).getBlock() instanceof SurfaceOre ? pos.above() : null;
    }

    static BlockHitResult reboundHit(Player player) {
        if (player.getXRot() > 48 || player.getXRot() < -38) return null;
        Vec3 reach = Vec3.directionFromRotation(0, player.getYRot()).scale(2);
        var level = player.level();
        var foot = player.blockPosition();
        BlockHitResult nearest = null;
        double distance = Double.POSITIVE_INFINITY;
        for (int tier = 0; tier < 2; tier++) {
            Vec3 start = new Vec3(player.getX(), foot.getY() + tier + .5, player.getZ());
            var hit = level.clip(new ClipContext(start, start.add(reach), ClipContext.Block.COLLIDER,
                    ClipContext.Fluid.NONE, player));
            if (hit.getType() != HitResult.Type.BLOCK || hit.getBlockPos().getY() < foot.getY()
                    || level.getBlockState(hit.getBlockPos()).getBlock() instanceof SurfaceOre) continue;
            double next = start.distanceToSqr(hit.getLocation());
            if (next < distance) {
                distance = next;
                nearest = hit;
            }
        }
        return nearest;
    }

    private static boolean holding(ServerPlayer player) {
        return Showcase.holdingPick(player) || player.getMainHandItem().is(Xbgd.PICK.get());
    }

    static void input(ServerPlayer player, int action) {
        var id = player.getUUID();
        var swing = ACTIVE.get(id);
        long now = player.level().getGameTime();
        if (action == 0 && swing != null) ACTIVE.put(id, swing.hold(0));
        if (action == 2 && swing != null && swing.heldUntil() > now) ACTIVE.put(id, swing.hold(now + HOLD_LEASE));
        if (action != 1 || !holding(player) || !BackpackTools.canSwitch(player)
                || swing != null || !player.onGround() || !Exhaustion.onPress(player, hasStrength(player))) return;
        var wall = reboundHit(player);
        var pos = workTarget(player, wall);
        var level = player.serverLevel();
        Kind kind = pos != null && level.getBlockState(pos).getBlock() instanceof OrchardTree ? Kind.CHOP : Kind.MINE;
        if (pos == null) {
            if (wall != null && level.getBlockState(wall.getBlockPos()).getBlock() instanceof OrchardTree) return;
            kind = wall == null ? Kind.AIR : Kind.REBOUND;
            if (wall != null) pos = wall.getBlockPos();
        }
        ACTIVE.put(id, new Swing(level, pos, pos == null ? null : level.getBlockState(pos), now,
                kind == Kind.MINE || kind == Kind.CHOP ? now + HOLD_LEASE : 0, kind, kind == Kind.REBOUND ? wall : null));
        if (kind == Kind.REBOUND) {
            Exhaustion.lock(player, REBOUND_LOCK, true);
            Exhaustion.stop(player);
        }
        MealNetwork.syncPick(player, now, kind);
    }

    static void tick(ServerPlayer player) {
        var id = player.getUUID();
        var swing = ACTIVE.get(id);
        if (swing == null) return;
        if (!player.isAlive() || player.isSpectator() || player.serverLevel() != swing.level()
                || (swing.kind() != Kind.REBOUND && !holding(player))) {
            clear(player);
            return;
        }
        long now = swing.level().getGameTime();
        long age = now - swing.start();
        if (swing.kind() == Kind.REBOUND) {
            if (age >= REBOUND_DURATION) clear(player);
            else {
                Exhaustion.stop(player);
                if (age == IMPACT) reboundImpact(swing);
            }
            return;
        }
        if (age == IMPACT && !strike(player, swing)) ACTIVE.put(id, swing.hold(0));
        if (age < swing.kind().duration) return;
        if (swing.heldUntil() <= now || swing.pos() == null || !swing.pos().equals(target(player))) {
            clear(player);
            return;
        }
        var next = swing.level().getBlockState(swing.pos());
        if (!next.is(swing.block().getBlock()) || !Exhaustion.canWork(player) || !hasStrength(player)) {
            clear(player);
            return;
        }
        ACTIVE.put(id, swing.next(next, now));
        MealNetwork.syncPick(player, now, swing.kind());
    }

    private static void reboundImpact(Swing swing) {
        if (swing.level().getBlockState(swing.pos()) != swing.block()) return;
        var contact = swing.wall().getLocation().add(Vec3.atLowerCornerOf(swing.wall().getDirection().getNormal()).scale(.06));
        swing.level().playSound(null, swing.pos(), SoundEvents.ANVIL_LAND, SoundSource.BLOCKS, .45f, 1.48f);
        swing.level().sendParticles(ParticleTypes.CRIT, contact.x, contact.y, contact.z, 9, .12, .13, .12, .13);
    }

    private static boolean hasStrength(ServerPlayer player) { return Xbgd.state(player).strength() > 0; }

    private static boolean strike(ServerPlayer player, Swing swing) {
        var level = swing.level();
        var pos = swing.pos();
        if (pos == null || !level.hasChunkAt(pos) || level.getBlockState(pos) != swing.block()
                || !level.mayInteract(player, pos) || !pos.equals(target(player))) {
            level.playSound(null, player.blockPosition(), SoundEvents.PLAYER_ATTACK_SWEEP, SoundSource.PLAYERS, .35f, 1.25f);
            return false;
        }
        if (!Exhaustion.canWork(player) || !hasStrength(player)) return false;
        if (swing.block().getBlock() instanceof OrchardTree tree) {
            if (!tree.chop(player, pos, swing.block())) return false;
            Exhaustion.chargeWork(player);
            return OrchardTree.available(level.getBlockState(pos));
        }
        if (!(swing.block().getBlock() instanceof SurfaceOre)) {
            if (TreeFelling.fellWithPick(player, pos, swing.block())) Exhaustion.chargeWork(player);
            return false;
        }
        boolean boosted = MealBonuses.tier(player, MealBonus.Kind.BREAK) > 0;
        int remaining = swing.block().getValue(SurfaceOre.REMAINING);
        int left = boosted ? 0 : remaining - 1;
        var drops = new java.util.ArrayList<GroundParcel>();
        for (int stage = remaining; stage > left; stage--) {
            var material = SurfaceOre.material(swing.block().setValue(SurfaceOre.REMAINING, stage), level.random.nextDouble());
            var drop = GroundParcel.minedDrop(level, pos, new ItemStack(material));
            if (drop == null) {
                drops.forEach(GroundParcel::discard);
                return false;
            }
            drops.add(drop);
        }
        if (!level.setBlockAndUpdate(pos, left == 0 ? Blocks.AIR.defaultBlockState()
                : swing.block().setValue(SurfaceOre.REMAINING, left))) {
            drops.forEach(GroundParcel::discard);
            return false;
        }
        if (boosted) MealBonuses.spend(player, MealBonus.Kind.BREAK);
        var meals = Xbgd.state(player);
        if (meals.spendForWork()) Xbgd.commit(player, meals, false);
        if (left == 0) MiningWildlife.reveal(level, pos, player.position());
        level.playSound(null, pos, SoundEvents.STONE_BREAK, SoundSource.BLOCKS, .8f, left == 0 ? .75f : 1.16f);
        level.sendParticles(new BlockParticleOption(ParticleTypes.BLOCK, swing.block()),
                pos.getX() + .5, pos.getY() + .32, pos.getZ() + .5, left == 0 ? 26 : 12, .28, .12, .28, .1);
        return left != 0;
    }
}
