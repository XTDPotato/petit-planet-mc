package xbgd;

import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.ai.attributes.AttributeModifier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.ClipContext;
import net.minecraft.world.phys.AABB;
import net.minecraft.world.phys.HitResult;
import net.minecraft.world.phys.Vec3;
import net.neoforged.neoforge.network.PacketDistributor;

final class NetCapture {
    static final int STRIKE = 8, END = 24, STOW_END = 38;
    static final int DIALOG_AT = 34, EXIT = 9, TIMEOUT = 1200;
    static final String CAUGHT = "xbgd_caught_land_species";
    private static final double LAND_REACH = 1.5, METEOR_REACH = 3.35;
    private static final double FOLLOW_THROUGH = .65;
    static final int READY_REFRESH = 10;
    private static final Map<UUID, Long> READY = new HashMap<>();
    private static final Map<UUID, Sweep> SWEEPS = new HashMap<>();
    private static final Map<UUID, Inspection> INSPECTIONS = new HashMap<>();
    private static final Map<UUID, CatchJournal.Notice> inspectionNotices = new HashMap<>();
    private static final AttributeModifier LOCK = new AttributeModifier(
            Xbgd.id("net_inspection"), -1, AttributeModifier.Operation.ADD_MULTIPLIED_TOTAL);

    record Motion(int player, long start, boolean high, ItemStack specimen) implements CustomPacketPayload {
        static final Type<Motion> TYPE = new Type<>(Xbgd.id("net_sweep"));
        static final StreamCodec<RegistryFriendlyByteBuf, Motion> CODEC = StreamCodec.of(
                (buf, msg) -> {
                    buf.writeVarInt(msg.player);
                    buf.writeLong(msg.start);
                    buf.writeBoolean(msg.high);
                    ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, msg.specimen);
                },
                buf -> new Motion(buf.readVarInt(), buf.readLong(), buf.readBoolean(),
                        ItemStack.OPTIONAL_STREAM_CODEC.decode(buf)));

        @Override public Type<Motion> type() { return TYPE; }
        int duration() { return specimen.isEmpty() ? END : STOW_END; }
    }

    record Inspection(int player, long start, long finishAt, ItemStack stack) implements CustomPacketPayload {
        static final Type<Inspection> TYPE = new Type<>(Xbgd.id("net_inspection"));
        static final StreamCodec<RegistryFriendlyByteBuf, Inspection> CODEC = StreamCodec.of((buf, msg) -> {
            buf.writeVarInt(msg.player);
            buf.writeVarLong(msg.start);
            buf.writeVarLong(msg.finishAt);
            ItemStack.OPTIONAL_STREAM_CODEC.encode(buf, msg.stack);
        }, buf -> new Inspection(buf.readVarInt(), buf.readVarLong(), buf.readVarLong(),
                ItemStack.OPTIONAL_STREAM_CODEC.decode(buf)));

        @Override public Type<Inspection> type() { return TYPE; }
        long endAt() { return finishAt == 0 ? start + TIMEOUT : finishAt + EXIT; }
    }

    private record Sweep(long start, Vec3 aim, Entity target, boolean high, int duration) {}

    static boolean equipped(ServerPlayer player) {
        return Showcase.holdingNet(player) || Showcase.heldSlot(player) == -1
                && player.getMainHandItem().is(Xbgd.NET.get()) && !BackpackTools.hasTongs(player);
    }

    private static boolean canUse(ServerPlayer player) {
        return player.isAlive() && !player.isSpectator() && equipped(player) && !player.isSwimming()
                && !player.isFallFlying() && !ParcelActions.busy(player) && !Fishing.busy(player) && !inspecting(player);
    }

    static void ready(ServerPlayer player, boolean held) {
        var id = player.getUUID();
        if (!held) READY.remove(id);
        else if (canUse(player) && !SWEEPS.containsKey(id) && !Exhaustion.active(player) && Xbgd.state(player).canCatch())
            READY.put(id, player.level().getGameTime() + 3 * READY_REFRESH);
    }

    static void press(ServerPlayer player) {
        if (canUse(player) && !SWEEPS.containsKey(player.getUUID())
                && Exhaustion.onPress(player, Xbgd.state(player).canCatch())) ready(player, true);
    }

    static boolean concealed(ServerPlayer player) {
        if (!canUse(player)) return false;
        long now = player.level().getGameTime();
        var sweep = SWEEPS.get(player.getUUID());
        return READY.getOrDefault(player.getUUID(), -1L) > now || sweep != null && now - sweep.start <= STRIKE;
    }

    static void start(ServerPlayer player) {
        var id = player.getUUID();
        var readyUntil = READY.remove(id);
        if (readyUntil == null || readyUntil <= player.level().getGameTime()
                || !canUse(player) || SWEEPS.containsKey(id)) return;
        if (Exhaustion.active(player) || !Xbgd.state(player).canCatch()) return;
        var aim = player.getLookAngle();
        var target = target(player, aim);
        boolean high = target instanceof FlyingMeteor || target instanceof ShoreCrab bug
                && !bug.onGround() && bug.position().y > player.getEyeY() - .25 || aim.y > .36;
        long now = player.level().getGameTime();
        SWEEPS.put(id, new Sweep(now, aim, target, high, END));
        lock(player, true);
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(player, new Motion(player.getId(), now, high, ItemStack.EMPTY));
    }

    static void tick(ServerPlayer player) {
        var inspection = INSPECTIONS.get(player.getUUID());
        long now = player.level().getGameTime();
        READY.computeIfPresent(player.getUUID(), (id, until) -> until <= now || !canUse(player) ? null : until);
        if (inspection != null) {
            if (!player.isAlive() || player.isSpectator() || !equipped(player)
                    || player.isSwimming() || player.isFallFlying() || now >= inspection.endAt()) {
                var notice = inspectionNotices.remove(player.getUUID());
                clear(player);
                if (inspection.finishAt() != 0 && now >= inspection.endAt()) CatchJournal.publish(player, notice);
            }
            return;
        }
        var sweep = SWEEPS.get(player.getUUID());
        if (sweep == null) return;
        long tick = now - sweep.start;
        if (!player.isAlive() || player.isSpectator() || !equipped(player)
                || player.isSwimming() || Fishing.busy(player) || tick >= sweep.duration) {
            clear(player);
            return;
        }
        if (tick == STRIKE) {
            player.level().playSound(null, player.blockPosition(), SoundEvents.PLAYER_ATTACK_SWEEP,
                    player.getSoundSource(), .45f, 1.35f);
            Entity prey = sweep.target;
            if (prey == null) prey = target(player, sweep.aim);
            if (prey != null) capture(player, prey, sweep.target == prey ? FOLLOW_THROUGH : 0);
        }
    }

    static boolean inspecting(ServerPlayer player) { return INSPECTIONS.containsKey(player.getUUID()); }

    static void finishInspection(ServerPlayer player, int start) {
        var inspection = INSPECTIONS.get(player.getUUID());
        long now = player.level().getGameTime();
        if (inspection != null && (int) inspection.start() == start && inspection.finishAt() == 0
                && now >= inspection.start() + DIALOG_AT) {
            sync(player, new Inspection(player.getId(), inspection.start(), now, inspection.stack()));
        }
    }

    static void clear(ServerPlayer player) {
        READY.remove(player.getUUID());
        inspectionNotices.remove(player.getUUID());
        boolean swept = SWEEPS.remove(player.getUUID()) != null;
        boolean inspected = INSPECTIONS.remove(player.getUUID()) != null;
        if (swept || inspected) lock(player, false);
        if (!inspected) return;
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(player,
                new Inspection(player.getId(), 0, 0, ItemStack.EMPTY));
    }

    static void track(ServerPlayer observer, ServerPlayer player) {
        var inspection = INSPECTIONS.get(player.getUUID());
        if (inspection != null) PacketDistributor.sendToPlayer(observer, inspection);
    }

    private static void sync(ServerPlayer player, Inspection inspection) {
        INSPECTIONS.put(player.getUUID(), inspection);
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(player, inspection);
    }

    private static void lock(ServerPlayer player, boolean active) {
        for (var attribute : List.of(Attributes.MOVEMENT_SPEED, Attributes.JUMP_STRENGTH)) {
            var instance = player.getAttribute(attribute);
            if (instance == null) continue;
            if (active) {
                if (!instance.hasModifier(LOCK.id())) instance.addTransientModifier(LOCK);
            }
            else instance.removeModifier(LOCK.id());
        }
        if (active) player.setSprinting(false);
    }

    static Entity target(Player player, Vec3 aim) {
        Vec3 eye = player.getEyePosition();
        Vec3 tip = eye.add(aim.scale(METEOR_REACH));
        var land = player.level().getEntitiesOfClass(ShoreCrab.class, player.getBoundingBox().inflate(LAND_REACH + .25),
                        bug -> canCatchLand(player, bug, 0)).stream()
                .min(Comparator.comparingDouble((ShoreCrab bug) -> aimScore(eye, tip, bug))
                        .thenComparingInt(Entity::getId)).orElse(null);
        var meteor = meteorTarget(player, eye, aim);
        return land == null || meteor != null && aimScore(eye, tip, meteor) < aimScore(eye, tip, land) ? meteor : land;
    }

    private static double aimScore(Vec3 eye, Vec3 tip, Entity target) {
        var box = target.getBoundingBox();
        if (box.contains(eye)) return 0;
        return box.inflate(.12).clip(eye, tip).map(eye::distanceToSqr)
                .orElseGet(() -> 16 + eye.distanceToSqr(box.getCenter()));
    }

    static boolean canCatchLand(Player player, ShoreCrab bug) {
        return canCatchLand(player, bug, 0);
    }

    private static boolean canCatchLand(Player player, ShoreCrab bug, double extra) {
        if (bug.level() != player.level() || !bug.isAlive() || bug.isInWater()
                || bug.species() == null || !bug.species().land()) return false;
        var eye = player.getEyePosition();
        var box = bug.getBoundingBox();
        double reach = LAND_REACH + extra;
        return distanceToBodySqr(player.position(), eye, box) <= reach * reach && visible(player, eye, box);
    }

    static double distanceToBodySqr(Vec3 feet, Vec3 eye, AABB target) {
        double x = feet.x - Math.clamp(feet.x, target.minX, target.maxX);
        double y = Math.max(0, Math.max(target.minY - eye.y, feet.y - target.maxY));
        double z = feet.z - Math.clamp(feet.z, target.minZ, target.maxZ);
        return x * x + y * y + z * z;
    }

    private static boolean visible(Player player, Vec3 eye, AABB box) {
        var center = box.getCenter();
        var near = new Vec3(Math.clamp(eye.x, box.minX, box.maxX),
                Math.clamp(eye.y, box.minY, box.maxY), Math.clamp(eye.z, box.minZ, box.maxZ));
        return unobstructed(player, eye, center) || unobstructed(player, eye, near.lerp(center, .05));
    }

    private static boolean unobstructed(Player player, Vec3 eye, Vec3 center) {
        return player.level().clip(new ClipContext(eye, center, ClipContext.Block.COLLIDER,
                ClipContext.Fluid.NONE, player)).getType() == HitResult.Type.MISS;
    }

    private static FlyingMeteor meteorTarget(Player player, Vec3 eye, Vec3 aim) {
        var reach = eye.add(aim.scale(METEOR_REACH));
        FlyingMeteor nearest = null;
        double score = Double.POSITIVE_INFINITY;
        for (var prey : player.level().getEntitiesOfClass(FlyingMeteor.class,
                new AABB(eye, reach).inflate(.85), NetCapture::catchableMeteor)) {
            Vec3 center = prey.getBoundingBox().getCenter();
            Vec3 delta = center.subtract(eye);
            double ahead = delta.dot(aim);
            double distance = delta.length();
            if (ahead <= 0 || distance > METEOR_REACH || center.y < eye.y - player.getEyeHeight() + .6) continue;
            if (prey.getBoundingBox().inflate(.54).clip(eye, reach).isEmpty()
                    && !prey.getBoundingBox().inflate(.54).contains(eye)) continue;
            if (!unobstructed(player, eye, center)) continue;
            double rating = delta.subtract(aim.scale(ahead)).lengthSqr() + distance * .14;
            if (rating < score) {
                score = rating;
                nearest = prey;
            }
        }
        return nearest;
    }

    private static boolean catchableMeteor(FlyingMeteor meteor) {
        return meteor.isAlive() && !meteor.onGround() && !meteor.isInWater();
    }

    static boolean capture(ServerPlayer player, Entity prey) {
        return capture(player, prey, 0);
    }

    private static boolean capture(ServerPlayer player, Entity prey, double extra) {
        if (!canUse(player)) return false;
        var state = Xbgd.state(player);
        var eye = player.getEyePosition();
        boolean eligible = prey instanceof ShoreCrab bug ? canCatchLand(player, bug, extra)
                : prey instanceof FlyingMeteor meteor && meteor.level() == player.level() && catchableMeteor(meteor)
                && eye.distanceToSqr(meteor.getBoundingBox().getCenter()) <= Math.pow(METEOR_REACH + extra, 2)
                && visible(player, eye, meteor.getBoundingBox());
        if (!eligible || !state.spendForCatch()) return false;
        boolean meteor = prey instanceof FlyingMeteor;
        ItemStack result = prey instanceof ShoreCrab bug ? bug.specimen() : ((FlyingMeteor) prey).getItem();
        var species = ShoreSpecies.of(result);
        var sweep = SWEEPS.get(player.getUUID());
        var notice = species == null ? CatchJournal.pickup(result, ItemStack.EMPTY) : CatchJournal.notice(player, result,
                player.getPersistentData().getCompound(CAUGHT).getBoolean(species.id));
        boolean first = notice != null && notice.kind() == CatchJournal.Kind.UNLOCK;
        boolean inspect = species != null && recordCatch(player.getPersistentData(), species,
                CatchQuality.override(result, species.quality));
        var pos = prey.getBoundingBox().getCenter();
        prey.discard();
        Xbgd.store(player, state, List.of(result));
        if (first || meteor) {
            player.serverLevel().sendParticles(meteor ? ParticleTypes.FIREWORK : ParticleTypes.HAPPY_VILLAGER,
                    pos.x, pos.y, pos.z, meteor ? 12 : 5, .16, .14, .16, .04);
            player.level().playSound(null, player.blockPosition(), SoundEvents.EXPERIENCE_ORB_PICKUP,
                    player.getSoundSource(), .65f, meteor ? 1.42f : 1.12f);
        }
        if (inspect && SWEEPS.remove(player.getUUID()) != null) {
            lock(player, true);
            inspectionNotices.put(player.getUUID(), notice);
            sync(player, new Inspection(player.getId(), player.level().getGameTime(), 0, result));
        } else {
            if (!first && species != null && sweep != null) {
                SWEEPS.put(player.getUUID(), new Sweep(sweep.start, sweep.aim, sweep.target, sweep.high, STOW_END));
                PacketDistributor.sendToPlayersTrackingEntityAndSelf(player,
                        new Motion(player.getId(), sweep.start, sweep.high, result));
            }
            CatchJournal.publish(player, notice);
        }
        return true;
    }

    static boolean recordCatch(net.minecraft.nbt.CompoundTag data, ShoreSpecies species, int quality) {
        var caught = data.getCompound(CAUGHT);
        boolean first = !caught.getBoolean(species.id);
        caught.putBoolean(species.id, true);
        data.put(CAUGHT, caught);
        return CatchQuality.inspects(quality, first, species.butterfly() || species.groundInsect());
    }
}
