package xbgd;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.PathfinderMob;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.Goal;
import net.minecraft.world.entity.ai.goal.RandomStrollGoal;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.component.DataComponents;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.network.chat.Component;

import java.util.EnumSet;
import java.util.List;
import java.util.Locale;

final class ShoreCrab extends PathfinderMob {
    static final int REFERENCE_SIZE = 1425;
    private static final EntityDataAccessor<Integer> SIZE =
            SynchedEntityData.defineId(ShoreCrab.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> FLEEING =
            SynchedEntityData.defineId(ShoreCrab.class, EntityDataSerializers.BOOLEAN);

    ShoreCrab(EntityType<? extends PathfinderMob> type, Level level) {
        super(type, level);
        if (!level.isClientSide) entityData.set(SIZE, 1050 + random.nextInt(751));
    }

    static AttributeSupplier.Builder attributes() {
        return createMobAttributes().add(Attributes.MAX_HEALTH, 6).add(Attributes.MOVEMENT_SPEED, 0.16);
    }

    @Override protected void registerGoals() {
        goalSelector.addGoal(0, new FleePlayer());
        goalSelector.addGoal(1, new RandomStrollGoal(this, 0.8, 75));
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(SIZE, REFERENCE_SIZE);
        builder.define(FLEEING, false);
    }

    int sizeCm100() { return entityData.get(SIZE); }

    boolean isFleeing() { return entityData.get(FLEEING); }

    private final class FleePlayer extends Goal {
        private static final double START_RADIUS = 3;
        private static final double CLEAR_RADIUS = 4.5;
        private static final double FLEE_SPEED = 1.65;
        private Player threat;
        private Path escape;
        private long lastRush;

        FleePlayer() {
            setFlags(EnumSet.of(Flag.MOVE));
        }

        @Override public boolean canUse() {
            threat = level().getNearestPlayer(getX(), getY(), getZ(), START_RADIUS,
                    entity -> entity instanceof Player player
                            && ShoreApproach.rushingToward(player, ShoreCrab.this)
                            && ShoreCapture.startlesShoreLife(player) && hasLineOfSight(player));
            if (threat == null) return false;
            escape = findEscape();
            return escape != null;
        }

        @Override public void start() {
            lastRush = level().getGameTime();
            entityData.set(FLEEING, true);
            navigation.moveTo(escape, FLEE_SPEED);
        }

        @Override public boolean canContinueToUse() {
            return threat != null && ShoreCapture.startlesShoreLife(threat)
                    && distanceToSqr(threat) < CLEAR_RADIUS * CLEAR_RADIUS && !navigation.isDone()
                    && level().getGameTime() - lastRush <= 6;
        }

        @Override public void tick() {
            if (!ShoreApproach.rushingToward(threat, ShoreCrab.this)) return;
            lastRush = level().getGameTime();
            // Reroute in short bursts when a pursuing player closes in.
            if (random.nextInt(6) != 0 || distanceToSqr(threat) > START_RADIUS * START_RADIUS) return;
            Path next = findEscape();
            if (next != null) navigation.moveTo(next, FLEE_SPEED);
        }

        @Override public void stop() {
            entityData.set(FLEEING, false);
            navigation.stop();
            threat = null;
            escape = null;
        }

        private Path findEscape() {
            double currentDistance = distanceToSqr(threat);
            for (int attempt = 0; attempt < 3; attempt++) {
                var spot = DefaultRandomPos.getPosAway(ShoreCrab.this, 5, 2, threat.position());
                if (spot == null || threat.position().distanceToSqr(spot) <= currentDistance + 1) continue;
                var path = navigation.createPath(spot.x, spot.y, spot.z, 0);
                if (path != null && path.canReach()) return path;
            }
            return null;
        }
    }

    ItemStack specimen() {
        var item = new ItemStack(Xbgd.SPECIMEN.get());
        var tag = new CompoundTag();
        tag.putInt("size", sizeCm100());
        tag.putUUID("specimen", getUUID());
        item.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        item.set(DataComponents.LORE, new ItemLore(List.of(
                Component.literal(String.format(Locale.ROOT, "%.2f cm", sizeCm100() / 100.0)))));
        return item;
    }

    @Override public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("size", sizeCm100());
    }

    @Override public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        if (tag.contains("size")) entityData.set(SIZE, Math.clamp(tag.getInt("size"), 1050, 1800));
    }
}
