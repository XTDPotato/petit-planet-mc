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
    private static final double AIM_RADIUS = 0.25;
    private static final AttributeModifier SLOWDOWN = new AttributeModifier(
            Xbgd.id("holding_tongs"), -0.65, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
    private static final AttributeModifier LOCK = new AttributeModifier(
            Xbgd.id("tongs_recovery"), -1, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);
    private static final Map<UUID, TongsMotion> active = new HashMap<>();

    static void input(ServerPlayer player, MealNetwork.Action action) {
        UUID id = player.getUUID();
        TongsMotion current = active.get(id);
        if (action == MealNetwork.Action.CANCEL || !BackpackTools.hasTongs(player)) {
            if (current != null && !current.released()) clear(player);
            return;
        }
        long now = player.serverLevel().getGameTime();
        if (action == MealNetwork.Action.READY && current == null) {
            MealState meals = Xbgd.state(player);
            if (meals.strength() < MealState.CATCH_COST) {
                MealNetwork.sync(player, meals);
                MealNetwork.syncTongs(player, null);
                return;
            }
            setMotion(player, new TongsMotion(now));
            changeModifier(player, Attributes.MOVEMENT_SPEED, SLOWDOWN, true);
        } else if (action == MealNetwork.Action.RELEASE && current != null && !current.released()) {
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
            int size = equipped ? catchTarget(player) : 0;
            gesture = new TongsMotion(gesture.ready(), gesture.release(), size);
            setMotion(player, gesture);
        }
        if (now >= gesture.release() + gesture.duration()) clear(player);
    }

    private static int catchTarget(ServerPlayer player) {
        ShoreCrab target = findTarget(player);
        return target != null && capture(player, target) ? target.sizeCm100() : 0;
    }

    static ShoreCrab findTarget(Player player) {
        Vec3 start = player.getEyePosition();
        Vec3 aim = player.getLookAngle();
        Vec3 end = start.add(aim.scale(REACH));
        var level = player.level();
        AABB search = new AABB(start, end).inflate(AIM_RADIUS);
        ShoreCrab target = null;
        double bestOffset = Double.POSITIVE_INFINITY;
        double bestDistance = Double.POSITIVE_INFINITY;
        for (ShoreCrab crab : level.getEntitiesOfClass(ShoreCrab.class, search, ShoreCrab::isAlive)) {
            Vec3 center = crab.getBoundingBox().getCenter();
            Vec3 toCrab = center.subtract(start);
            double distance = toCrab.lengthSqr();
            double alongAim = toCrab.dot(aim);
            if (distance > REACH * REACH || alongAim <= 0) continue;
            double offset = toCrab.distanceToSqr(aim.scale(alongAim));
            if (offset > AIM_RADIUS * AIM_RADIUS || offset > bestOffset
                    || (offset == bestOffset && distance >= bestDistance)) continue;
            if (level.clip(new ClipContext(start, center, ClipContext.Block.COLLIDER, ClipContext.Fluid.NONE, player))
                    .getType() != HitResult.Type.MISS) continue;
            target = crab;
            bestOffset = offset;
            bestDistance = distance;
        }
        return target;
    }

    private static boolean capture(ServerPlayer player, ShoreCrab crab) {
        if (!crab.isAlive()) return false;
        MealState meals = Xbgd.state(player);
        if (!meals.spend(MealState.CATCH_COST)) {
            player.displayClientMessage(Component.translatable("message.xbgd.not_enough_strength"), true);
            return false;
        }
        Xbgd.store(player, meals, java.util.List.of(crab.specimen()));
        var position = crab.position();
        crab.discard();
        player.serverLevel().sendParticles(ParticleTypes.SPLASH, position.x, position.y + 0.2, position.z,
                9, 0.2, 0.14, 0.2, 0.07);
        player.level().playSound(null, player.blockPosition(), SoundEvents.BUCKET_FILL_FISH,
                player.getSoundSource(), 0.75f, 1.2f);
        return true;
    }

    static void clear(ServerPlayer player) {
        if (active.remove(player.getUUID()) == null) return;
        changeModifier(player, Attributes.MOVEMENT_SPEED, SLOWDOWN, false);
        changeModifier(player, Attributes.MOVEMENT_SPEED, LOCK, false);
        changeModifier(player, Attributes.JUMP_STRENGTH, LOCK, false);
        MealNetwork.syncTongs(player, null);
    }

    static TongsMotion motion(ServerPlayer player) { return active.get(player.getUUID()); }

    static boolean startlesShoreLife(Player player) {
        if (!player.isAlive() || player.isSpectator() || player.isShiftKeyDown()) return false;
        if (player instanceof ServerPlayer serverPlayer && BackpackTools.hasTongs(serverPlayer)) {
            TongsMotion gesture = motion(serverPlayer);
            // Keep the approach quiet through the closing frames, until the catch is resolved.
            if (gesture != null && gesture.caughtSize() == TongsMotion.NO_RESULT) return false;
        }
        return true;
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
