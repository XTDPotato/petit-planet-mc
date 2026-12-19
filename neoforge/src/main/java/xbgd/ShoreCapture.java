package xbgd;

import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

final class ShoreCapture {
    private static final double REACH = 2.5;
    private static final double EMPTY_CLAMP_RADIUS = 3;
    private static final double AIM_RADIUS = 0.25;
    private static final AttributeModifier SLOWDOWN = new AttributeModifier(
            Xbgd.id("holding_tongs"), -0.65, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
    private static final AttributeModifier LOCK = new AttributeModifier(
            Xbgd.id("tongs_recovery"), -1, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
    private static final Map<UUID, TongsMotion> active = new HashMap<>();
    private static final Map<UUID, UUID> releasedTargets = new HashMap<>();
    private static final Map<UUID, CatchJournal.Notice> inspectionNotices = new HashMap<>();

    static void input(ServerPlayer player, MealNetwork.Action action, int markedId) {
        UUID id = player.getUUID();
        TongsMotion current = active.get(id);
        if (action == MealNetwork.Action.CANCEL || !BackpackTools.hasTongs(player)) {
            if (current != null && !current.released()) clear(player);
            return;
        }
        long now = player.serverLevel().getGameTime();
        if (action == MealNetwork.Action.READY && current == null) {
            if (!Exhaustion.onPress(player, Xbgd.state(player).canCatch())) return;
            setMotion(player, new TongsMotion(now));
            changeModifier(player, Attributes.MOVEMENT_SPEED, SLOWDOWN, true);
        } else if (action == MealNetwork.Action.RELEASE && current != null && !current.released()) {
            if (player.level().getEntity(markedId) instanceof ShoreCrab crab && reachable(player, crab))
                releasedTargets.put(id, crab.getUUID());
            setMotion(player, current.releaseAt(now));
            changeModifier(player, Attributes.MOVEMENT_SPEED, SLOWDOWN, false);
            changeModifier(player, Attributes.MOVEMENT_SPEED, LOCK, true);
            changeModifier(player, Attributes.JUMP_STRENGTH, LOCK, true);
            player.setSprinting(false);
        }
    }

    static void tick(ServerPlayer player) {
        TongsMotion gesture = active.get(player.getUUID());
        if (gesture == null) return;
        boolean equipped = BackpackTools.hasTongs(player);
        if (!player.isAlive() || player.isSpectator() || (!equipped && !gesture.released())) {
            clear(player);
            return;
        }
        if (!gesture.released()) return;

        long now = player.serverLevel().getGameTime();
        if (gesture.caughtSize() == TongsMotion.NO_RESULT && now >= gesture.release() + TongsMotion.CLOSE_TICKS) {
            UUID marked = releasedTargets.remove(player.getUUID());
            ShoreCrab target = equipped && marked != null && player.serverLevel().getEntity(marked) instanceof ShoreCrab crab
                    && reachable(player, crab) ? crab : null;
            var result = target == null ? net.minecraft.world.item.ItemStack.EMPTY : capture(player, target);
            boolean caught = !result.isEmpty();
            if (equipped && target == null) startleEmptyClamp(player);
            var species = caught ? target.species() : null;
            var notice = caught ? CatchJournal.notice(player, result, species != null
                    && player.getPersistentData().getCompound(ShoreInspection.CAUGHT).getBoolean(species.id)) : null;
            int quality = CatchQuality.override(result, species == null ? 0 : species.quality);
            var inspection = caught ? ShoreInspection.record(player.getPersistentData(), species, quality) : ShoreInspection.NONE;
            gesture = new TongsMotion(gesture.ready(), gesture.release(),
                    caught ? Math.max(1, target.sizeCm100()) : 0, caught && target.isVariant(),
                    species == null ? "" : species.id, inspection, 0, quality == CatchQuality.RADIANT);
            setMotion(player, gesture);
            if (gesture.inspecting()) inspectionNotices.put(player.getUUID(), notice);
            else CatchJournal.publish(player, notice);
        }
        if (now >= gesture.endAt() || gesture.inspecting() && !equipped) {
            var notice = inspectionNotices.remove(player.getUUID());
            clear(player);
            if (gesture.finishAt() != 0 && now >= gesture.endAt()) CatchJournal.publish(player, notice);
        }
    }

    static void finishInspection(ServerPlayer player, int release) {
        var motion = motion(player);
        long now = player.level().getGameTime();
        if (motion != null && motion.inspecting() && motion.finishAt() == 0 && (int) motion.release() == release
                && now >= motion.release() + motion.inspection().dialogAt)
            setMotion(player, motion.finish(now));
    }

    static ShoreCrab findTarget(Player player) {
        Vec3 start = player.getEyePosition();
        Vec3 aim = player.getLookAngle();
        var level = player.level();
        AABB search = player.getBoundingBox().inflate(REACH);
        ShoreCrab target = null;
        double bestOffset = Double.POSITIVE_INFINITY;
        double bestDistance = Double.POSITIVE_INFINITY;
        for (ShoreCrab crab : level.getEntitiesOfClass(ShoreCrab.class, search, ShoreCrab::isAlive)) {
            if (!reachable(player, crab)) continue;
            Vec3 center = crab.getBoundingBox().getCenter();
            Vec3 toCrab = center.subtract(start);
            double distance = toCrab.lengthSqr();
            double alongAim = toCrab.dot(aim);
            double offset = toCrab.distanceToSqr(aim.scale(alongAim));
            if (offset > bestOffset || (offset == bestOffset && distance >= bestDistance)) continue;
            target = crab;
            bestOffset = offset;
            bestDistance = distance;
        }
        return target;
    }

    static boolean reachable(Player player, ShoreCrab crab) {
        if (!isShoreCreature(crab) || crab.level() != player.level()) return false;
        Vec3 center = crab.getBoundingBox().getCenter();
        Vec3 eye = player.getEyePosition();
        if (!crab.isAlive() || crab.burrowMotion() || crab.shellEscapeAge(0) >= ShellEscape.FADE_TICKS
                || center.distanceToSqr(eye) > REACH * REACH) return false;
        // Sweep the open jaws at the crab's height. Pitch ranks targets but doesn't require a crosshair hit.
        Vec3 from = new Vec3(eye.x, center.y, eye.z);
        Vec3 forward = Vec3.directionFromRotation(0, player.getYRot());
        if (center.subtract(from).dot(forward) < 0) return false;
        AABB body = crab.getBoundingBox().inflate(AIM_RADIUS, 0, AIM_RADIUS);
        return (body.contains(from) || body.clip(from, from.add(forward.scale(REACH))).isPresent())
                && player.level().clip(new ClipContext(eye, center, ClipContext.Block.COLLIDER,
                        ClipContext.Fluid.NONE, player)).getType() == HitResult.Type.MISS;
    }

    private static boolean isShoreCreature(ShoreCrab crab) {
        var species = crab.species();
        return species != null ? !species.land()
                : crab.getType() == Xbgd.CRAB.get() || crab.getType() == Xbgd.CRAB_V2.get();
    }

    static void startleEmptyClamp(ServerPlayer player) {
        var level = player.serverLevel();
        Vec3 eye = player.getEyePosition();
        Vec3 forward = Vec3.directionFromRotation(0, player.getYRot());
        for (var crab : level.getEntitiesOfClass(ShoreCrab.class, player.getBoundingBox().inflate(EMPTY_CLAMP_RADIUS),
                crab -> crab.isAlive() && isShoreCreature(crab))) {
            var center = crab.getBoundingBox().getCenter();
            var delta = center.subtract(player.position());
            if (delta.lengthSqr() > EMPTY_CLAMP_RADIUS * EMPTY_CLAMP_RADIUS
                    || delta.dot(forward) < delta.horizontalDistance() * .55
                    || level.clip(new ClipContext(eye, center, ClipContext.Block.COLLIDER,
                            ClipContext.Fluid.NONE, player)).getType() != HitResult.Type.MISS) continue;
            crab.startledByEmptyClamp(player);
        }
    }

    private static net.minecraft.world.item.ItemStack capture(ServerPlayer player, ShoreCrab crab) {
        if (!BackpackTools.hasTongs(player) || !reachable(player, crab))
            return net.minecraft.world.item.ItemStack.EMPTY;
        MealState meals = Xbgd.state(player);
        if (!meals.spendForCatch()) {
            player.displayClientMessage(Component.translatable("message.xbgd.no_strength_hint"), true);
            return net.minecraft.world.item.ItemStack.EMPTY;
        }
        var stack = crab.specimen();
        Xbgd.store(player, meals, java.util.List.of(stack));
        var position = crab.position();
        crab.discard();
        player.serverLevel().sendParticles(ParticleTypes.SPLASH, position.x, position.y + 0.2, position.z,
                9, 0.2, 0.14, 0.2, 0.07);
        player.level().playSound(null, player.blockPosition(), SoundEvents.BUCKET_FILL_FISH,
                player.getSoundSource(), 0.75f, 1.2f);
        return stack;
    }

    static void clear(ServerPlayer player) {
        releasedTargets.remove(player.getUUID());
        inspectionNotices.remove(player.getUUID());
        if (active.remove(player.getUUID()) == null) return;
        changeModifier(player, Attributes.MOVEMENT_SPEED, SLOWDOWN, false);
        changeModifier(player, Attributes.MOVEMENT_SPEED, LOCK, false);
        changeModifier(player, Attributes.JUMP_STRENGTH, LOCK, false);
        MealNetwork.syncTongs(player, null);
    }

    static TongsMotion motion(ServerPlayer player) { return active.get(player.getUUID()); }

    static boolean startlesShoreLife(Player player) {
        if (!player.isAlive() || player.isSpectator() || player.isShiftKeyDown()) return false;
        if (player instanceof ServerPlayer serverPlayer) {
            if (NetCapture.concealed(serverPlayer)) return false;
            TongsMotion gesture = motion(serverPlayer);
            // Keep the approach quiet through the closing frames, until the catch is resolved.
            if (gesture != null && BackpackTools.hasTongs(serverPlayer)
                    && gesture.caughtSize() == TongsMotion.NO_RESULT) return false;
        }
        return true;
    }

    static boolean startlesReefLife(Player player) {
        return startlesShoreLife(player) && MealBonuses.tier(player, MealBonus.Kind.STEALTH) == 0;
    }

    private static void setMotion(ServerPlayer player, TongsMotion motion) {
        active.put(player.getUUID(), motion);
        MealNetwork.syncTongs(player, motion);
    }

    private static void changeModifier(ServerPlayer player,
            net.minecraft.core.Holder<net.minecraft.world.entity.ai.attributes.Attribute> attribute,
            AttributeModifier modifier, boolean add) {
        var instance = player.getAttribute(attribute);
        if (instance == null) return;
        if (add) instance.addTransientModifier(modifier);
        else instance.removeModifier(modifier.id());
    }
}
