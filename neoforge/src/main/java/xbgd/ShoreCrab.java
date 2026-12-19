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
import net.minecraft.world.entity.ai.control.FlyingMoveControl;
import net.minecraft.world.entity.ai.navigation.FlyingPathNavigation;
import net.minecraft.world.entity.ai.navigation.PathNavigation;
import net.minecraft.world.entity.ai.util.DefaultRandomPos;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.pathfinder.Path;
import net.minecraft.world.item.ItemStack;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.particles.ParticleTypes;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.BlockTags;
import net.minecraft.tags.FluidTags;
import net.minecraft.util.Mth;
import net.minecraft.world.phys.Vec3;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.item.component.ItemLore;
import net.minecraft.network.chat.Component;

import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

final class ShoreCrab extends PathfinderMob {
    static final int REFERENCE_SIZE = 1425;
    static final double PRAWN_RETREAT_RADIUS = 1.8;
    private static final double PRAWN_GUARD_RADIUS = 4.5;
    private static final EntityDataAccessor<Integer> SIZE =
            SynchedEntityData.defineId(ShoreCrab.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Boolean> FLEEING =
            SynchedEntityData.defineId(ShoreCrab.class, EntityDataSerializers.BOOLEAN);
    private static final EntityDataAccessor<Integer> TRUNK_FACE =
            SynchedEntityData.defineId(ShoreCrab.class, EntityDataSerializers.INT);
    private static final EntityDataAccessor<Long> ACTION_START =
            SynchedEntityData.defineId(ShoreCrab.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Long> SHELL_ESCAPE_START =
            SynchedEntityData.defineId(ShoreCrab.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Long> URCHIN_ROLL_START =
            SynchedEntityData.defineId(ShoreCrab.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Long> COASTAL_GUARD_START =
            SynchedEntityData.defineId(ShoreCrab.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Long> BURROW_START =
            SynchedEntityData.defineId(ShoreCrab.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Long> EMERGE_START =
            SynchedEntityData.defineId(ShoreCrab.class, EntityDataSerializers.LONG);
    private static final EntityDataAccessor<Integer> REEF_EXTENSION =
            SynchedEntityData.defineId(ShoreCrab.class, EntityDataSerializers.INT);
    private int lastExtension = -1, clientExtension = -1;
    private long quietUntil;
    private UUID burrowReef;
    private Vec3 burrowHome;
    private Player clampScare;
    private long clampScareUntil;

    ShoreCrab(EntityType<? extends PathfinderMob> type, Level level) {
        super(type, level);
        var species = species();
        if (species != null && species.airborne()) {
            moveControl = new FlyingMoveControl(this, 18, true);
            setNoGravity(true);
        }
        if (!level.isClientSide) entityData.set(SIZE, species == null ? CatchSizes.roll(1050, 1800, random)
                : species.rollSize(random));
    }

    static AttributeSupplier.Builder attributes() {
        return createMobAttributes().add(Attributes.MAX_HEALTH, 6).add(Attributes.MOVEMENT_SPEED, 0.16)
                .add(Attributes.FLYING_SPEED, .16);
    }

    @Override protected void registerGoals() {
        var species = species();
        if (species != null && species.motion != null) {
            var motion = species.motion;
            if (motion.shellEscape()) goalSelector.addGoal(0, new EscapeShell());
            else if (motion == ShoreMotion.URCHIN) goalSelector.addGoal(0, new UrchinRoll(this));
            else if (LobsterCharge.applies(species)) goalSelector.addGoal(0, new LobsterCharge(this));
            else if (motion.flees()) goalSelector.addGoal(0, new FleePlayer());
            if (motion == ShoreMotion.TIGER_PRAWN) goalSelector.addGoal(1, new GuardPrawn());
            if (motion.actionTicks > 0) goalSelector.addGoal(1, new CoastalAction(motion));
            if (motion.pace > 0) goalSelector.addGoal(2, new HabitatStroll(this, motion.pace));
            return;
        }
        if (species != null && !species.mobile) return;
        goalSelector.addGoal(0, new FleePlayer());
        if (species != null && species.climbsTrunks()) goalSelector.addGoal(1, new CrawlTrunk());
        if (species != null && species.grasshopper()) goalSelector.addGoal(1, new GrassHop(this));
        goalSelector.addGoal(2, species != null && species.airborne()
                ? new Cruise() : new HabitatStroll(this, .8));
    }

    @Override protected PathNavigation createNavigation(Level level) {
        var species = species();
        if (species == null || !species.airborne()) return super.createNavigation(level);
        var navigation = new FlyingPathNavigation(this, level);
        navigation.setCanOpenDoors(false);
        navigation.setCanFloat(false);
        return navigation;
    }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(SIZE, REFERENCE_SIZE);
        builder.define(FLEEING, false);
        builder.define(TRUNK_FACE, -1);
        builder.define(ACTION_START, -1L);
        builder.define(SHELL_ESCAPE_START, -1L);
        builder.define(URCHIN_ROLL_START, -1L);
        builder.define(COASTAL_GUARD_START, -1L);
        builder.define(BURROW_START, -1L);
        builder.define(EMERGE_START, -1L);
        builder.define(REEF_EXTENSION, -1);
    }

    int sizeCm100() { return entityData.get(SIZE); }

    boolean isFleeing() { return entityData.get(FLEEING); }

    float shellEscapeAge(float partialTick) {
        long start = entityData.get(SHELL_ESCAPE_START);
        return start < 0 ? -1 : Math.max(0, level().getGameTime() - start + partialTick);
    }

    float urchinRollAge(float partialTick) { return motionAge(URCHIN_ROLL_START, partialTick); }

    void setUrchinRolling(boolean rolling) {
        entityData.set(URCHIN_ROLL_START, rolling ? level().getGameTime() : -1L);
    }

    void startledByEmptyClamp(Player player) {
        if (burrowReef != null) {
            quietUntil = level().getGameTime() + ReefHabitat.QUIET_TICKS;
            return;
        }
        var species = species();
        if (species == null || species.land() || burrowMotion()) return;
        var motion = species.motion;
        if (motion == null || !(motion.flees() || motion.shellEscape() || motion == ShoreMotion.URCHIN)) return;
        clampScare = player;
        clampScareUntil = level().getGameTime() + 12;
    }

    void clearClampScare() { clampScare = null; }

    boolean clampScaredBy(Player player) {
        return clampScare == player && player != null && player.isAlive() && player.level() == level()
                && level().getGameTime() < clampScareUntil;
    }

    float coastalGuardAge(float partialTick) {
        long start = entityData.get(COASTAL_GUARD_START);
        return start < 0 ? -1 : Math.max(0, level().getGameTime() - start + partialTick);
    }

    void chargeTiming(long start, long stopped) {
        entityData.set(COASTAL_GUARD_START, start);
        entityData.set(ACTION_START, stopped);
    }

    void setBurrowHome(UUID reefId, Vec3 home) {
        burrowReef = reefId;
        burrowHome = home;
        entityData.set(REEF_EXTENSION, reefId == null ? -1 : 0);
        if (reefId != null) {
            // Migrate existing reef residents out of the ordinary sand-burrow timer.
            entityData.set(BURROW_START, -1L);
            entityData.set(EMERGE_START, -1L);
        }
    }

    void retreatIntoReef(boolean threat) {
        long now = level().getGameTime();
        if (threat) quietUntil = now + ReefHabitat.QUIET_TICKS;
        int extension = entityData.get(REEF_EXTENSION);
        int next = now < quietUntil ? Math.max(0, extension - ReefHabitat.EXTEND_TICKS / ReefHabitat.RETRACT_TICKS)
                : Math.min(ReefHabitat.EXTEND_TICKS, extension + 1);
        if (next != extension) entityData.set(REEF_EXTENSION, next);
    }

    boolean reefResident() { return entityData.get(REEF_EXTENSION) >= 0; }

    float reefExposure(float partialTick) {
        float extension = lastExtension < 0 ? entityData.get(REEF_EXTENSION)
                : Mth.lerp(partialTick, (float)lastExtension, clientExtension);
        return extension / ReefHabitat.EXTEND_TICKS;
    }

    boolean isBurrowed() { return entityData.get(REEF_EXTENSION) == 0 || burrowAge(0) >= PrawnBurrow.DIG_TICKS; }

    boolean burrowMotion() {
        int extension = entityData.get(REEF_EXTENSION);
        return extension >= 0 ? extension < ReefHabitat.EXTEND_TICKS : burrowAge(0) >= 0 || emergeAge(0) >= 0;
    }

    float burrowAge(float partialTick) { return motionAge(BURROW_START, partialTick); }

    float emergeAge(float partialTick) {
        float age = motionAge(EMERGE_START, partialTick);
        return age < PrawnBurrow.EMERGE_TICKS ? age : -1;
    }

    private float motionAge(EntityDataAccessor<Long> key, float partialTick) {
        long start = entityData.get(key);
        return start < 0 ? -1 : Math.max(0, level().getGameTime() - start + partialTick);
    }

    @Override public boolean removeWhenFarAway(double distance) {
        return !burrowMotion() && burrowReef == null && super.removeWhenFarAway(distance);
    }

    @Override public boolean isPickable() { return !burrowMotion() && super.isPickable(); }

    @Override public boolean isPushable() { return !reefResident() && !burrowMotion() && super.isPushable(); }

    @Override public boolean isEffectiveAi() { return !reefResident() && !burrowMotion() && super.isEffectiveAi(); }

    @Override public void travel(Vec3 input) {
        if (reefResident() || burrowMotion()) setDeltaMovement(Vec3.ZERO);
        else super.travel(input);
    }

    @Override public void tick() {
        if (level().isClientSide && reefResident()) {
            lastExtension = clientExtension;
            clientExtension = entityData.get(REEF_EXTENSION);
        } else if (level() instanceof ServerLevel level && isAlive() && burrowReef != null) {
            setAirSupply(getMaxAirSupply());
            ReefHabitat.tickResident(level, this, burrowReef);
        } else if (level() instanceof ServerLevel level && isAlive()
                && (entityData.get(BURROW_START) >= 0 || entityData.get(EMERGE_START) >= 0)) {
            setAirSupply(getMaxAirSupply());
            tickBurrow(level);
        }
        if (!isRemoved()) super.tick();
    }

    private void tickBurrow(ServerLevel level) {
        long now = level.getGameTime();
        long started = entityData.get(BURROW_START);
        if (started < 0) {
            if (now - entityData.get(EMERGE_START) >= PrawnBurrow.EMERGE_TICKS)
                entityData.set(EMERGE_START, -1L);
            return;
        }
        if (LobsterCharge.applies(species())) {
            if (now - started >= PrawnBurrow.DIG_TICKS) discard();
            return;
        }
        long overdue = now - started - PrawnBurrow.DIG_TICKS - PrawnBurrow.HIDDEN_TICKS;
        if (overdue < 0 || overdue % 10 != 0) return;
        Vec3 home = burrowHome == null ? position() : burrowHome;
        if (!level.hasChunkAt(BlockPos.containing(home))) return;
        var exit = PrawnBurrow.exit(level, this, home);
        if (exit == null) return;
        moveTo(exit.x, exit.y, exit.z, getYRot(), 0);
        entityData.set(BURROW_START, -1L);
        entityData.set(EMERGE_START, now);
    }

    private boolean burrowingPrawn() {
        var species = species();
        return species != null && PrawnBurrow.applies(species.motion);
    }

    boolean beginBurrow() {
        if (!(level() instanceof ServerLevel level) || burrowMotion()) return false;
        if (!LobsterCharge.applies(species()) && (!burrowingPrawn()
                || !PrawnBurrow.supports(level, blockPosition()))) return false;
        navigation.stop();
        setDeltaMovement(Vec3.ZERO);
        setXxa(0);
        setZza(0);
        entityData.set(FLEEING, false);
        entityData.set(COASTAL_GUARD_START, -1L);
        entityData.set(BURROW_START, level.getGameTime());
        return true;
    }

    boolean sideWalk() {
        var species = species();
        return species == null || species.motion != null && species.motion.sideWalk();
    }

    void grassHop(boolean jumping) {
        entityData.set(ACTION_START, jumping ? level().getGameTime() : -1L);
    }

    float grassHopPhase(float partialTick) {
        long start = entityData.get(ACTION_START);
        return start < 0 ? -1 : Math.clamp((level().getGameTime() - start + partialTick) / GrassHop.DURATION, 0, 1);
    }

    float coastalAction(float partialTick) {
        if (LobsterCharge.applies(species())) {
            float recover = motionAge(ACTION_START, partialTick);
            if (recover >= 0) return .6f + .4f * Math.min(1, recover / LobsterCharge.RECOVER);
            float windup = coastalGuardAge(partialTick);
            return windup < 0 ? -1 : Math.min(.56f, .35f * windup / LobsterCharge.WARN);
        }
        long start = entityData.get(ACTION_START);
        if (start < 0) return -1;
        return Math.clamp((level().getGameTime() - start + partialTick) / species().motion.actionTicks, 0, 1);
    }

    Direction trunkFace() {
        int face = entityData.get(TRUNK_FACE);
        return face < 0 ? null : Direction.from3DDataValue(face);
    }

    boolean isVariant() { return getType() == Xbgd.CRAB_V2.get(); }
    ShoreSpecies species() { return ShoreSpecies.of(getType()); }

    static boolean isSpecimen(ItemStack stack) {
        return stack.is(Xbgd.SPECIMEN.get()) || stack.is(Xbgd.SPECIMEN_V2.get());
    }

    private Player rushingPlayer(double range) {
        return level().getNearestPlayer(getX(), getY(), getZ(), range,
                entity -> entity instanceof Player player
                        && approaching(player)
                        && ShoreCapture.startlesShoreLife(player) && hasLineOfSight(player));
    }

    Player escapeThreat(double approachRange) {
        return clampScaredBy(clampScare) ? clampScare : rushingPlayer(approachRange);
    }

    private boolean approaching(Player player) {
        return ShoreApproach.closingToward(player, this, species() != null && species().land() ? .24 : .045);
    }

    private boolean canFly() { return species() != null && species().airborne(); }

    private final class Cruise extends Goal {
        private Vec3 next;
        private long until, retry;

        Cruise() { setFlags(EnumSet.of(Flag.MOVE)); }

        @Override public boolean canUse() {
            if (level().getGameTime() < retry) return false;
            retry = level().getGameTime() + 8;
            for (int i = 0; i < 6; i++) {
                int dx = random.nextInt(9) - 4;
                int dz = random.nextInt(9) - 4;
                if (dx * dx + dz * dz < 4) continue;
                var column = blockPosition().offset(dx, 2, dz);
                if (!level().hasChunkAt(column)) continue;
                for (int depth = 0; depth < 8; depth++) {
                    var floor = column.below(depth);
                    if (!level().getBlockState(floor).isFaceSturdy(level(), floor, Direction.UP)
                            && !level().getFluidState(floor).is(FluidTags.WATER)) continue;
                    var spot = Vec3.atBottomCenterOf(floor.above()).add(0, .85 + random.nextDouble() * 1.3, 0);
                    if (level().getFluidState(BlockPos.containing(spot)).isEmpty()
                            && clearFlightPath(spot)) {
                        next = spot;
                        return true;
                    }
                    break;
                }
            }
            // Above a ravine or tall canopy the floor may be outside the normal search.
            var lower = position().add(random.nextDouble() * 4 - 2, -1, random.nextDouble() * 4 - 2);
            if (!level().hasChunkAt(BlockPos.containing(lower)) || !clearFlightPath(lower)
                    || !level().getFluidState(BlockPos.containing(lower)).isEmpty()) return false;
            next = lower;
            return true;
        }

        private boolean clearFlightPath(Vec3 spot) {
            var travel = spot.subtract(position());
            int steps = Math.max(1, (int) Math.ceil(travel.length() * 3));
            for (int i = 1; i <= steps; i++) {
                if (!level().noCollision(ShoreCrab.this, getBoundingBox().move(travel.scale((double) i / steps))))
                    return false;
            }
            return true;
        }

        @Override public void start() {
            navigation.stop();
            until = level().getGameTime() + 70;
        }

        @Override public boolean canContinueToUse() {
            return next != null && level().getGameTime() < until && distanceToSqr(next) > .1 && !horizontalCollision;
        }

        @Override public boolean requiresUpdateEveryTick() { return true; }

        @Override public void tick() {
            // PathfinderMob uses ground travel physics. Steer along the checked flight
            // segment directly so its tiny airborne input isn't lost to drag.
            var delta = next.subtract(position());
            float yaw = (float)(Mth.atan2(-delta.x, delta.z) * Mth.RAD_TO_DEG);
            setYRot(Mth.approachDegrees(getYRot(), yaw, 18));
            setYBodyRot(getYRot());
            setYHeadRot(getYRot());
            double speed = Math.min(delta.length(), getAttributeValue(Attributes.FLYING_SPEED) * .6);
            setDeltaMovement(getDeltaMovement().lerp(delta.normalize().scale(speed), .35));
        }

        @Override public void stop() {
            setDeltaMovement(Vec3.ZERO);
            next = null;
        }
    }

    private final class CoastalAction extends Goal {
        private final ShoreMotion motion;
        private long began, retry;

        CoastalAction(ShoreMotion motion) {
            this.motion = motion;
            setFlags(EnumSet.of(Flag.MOVE));
        }

        @Override public boolean canUse() {
            long now = level().getGameTime();
            if (now < retry) return false;
            retry = now + (motion == ShoreMotion.FEIGN_CRAB || motion == ShoreMotion.SWIM_CRAB ? 5 : 20);
            return switch (motion) {
                case FEIGN_CRAB -> onGround() && rushingPlayer(3) != null;
                case SWIM_CRAB -> isInWater();
                case SCALLOP -> tickCount >= 24 && (onGround() || isInWater());
                default -> onGround() && random.nextInt(6) == 0;
            };
        }

        @Override public void start() {
            navigation.stop();
            began = level().getGameTime();
            entityData.set(ACTION_START, began);
            if (motion == ShoreMotion.FEIGN_CRAB) setDeltaMovement(Vec3.ZERO);
            else if (motion == ShoreMotion.HOP_SHRIMP || motion == ShoreMotion.SCALLOP) {
                float angle = getYRot() + random.nextFloat() * 90 - 45;
                var direction = Vec3.directionFromRotation(0, angle);
                double forward = motion == ShoreMotion.SCALLOP ? .24 : -.17;
                setDeltaMovement(direction.x * forward, motion == ShoreMotion.SCALLOP ? .10 : .22,
                        direction.z * forward);
            }
        }

        @Override public boolean canContinueToUse() {
            return level().getGameTime() - began < motion.actionTicks
                    && (motion != ShoreMotion.SWIM_CRAB || isInWater());
        }

        @Override public boolean requiresUpdateEveryTick() { return true; }

        @Override public void tick() {
            if (motion != ShoreMotion.SWIM_CRAB) return;
            var direction = Vec3.directionFromRotation(0, getYRot() + 90);
            var step = new Vec3(direction.x * .12, .025, direction.z * .12);
            if (level().noCollision(ShoreCrab.this, getBoundingBox().move(step))) setDeltaMovement(step);
            else setYRot(getYRot() + 90);
        }

        @Override public void stop() {
            entityData.set(ACTION_START, -1L);
            retry = level().getGameTime() + (motion == ShoreMotion.SWIM_CRAB ? 12 : 45 + random.nextInt(60));
        }
    }

    private final class CrawlTrunk extends Goal {
        private BlockPos stem;
        private Direction face;
        private int ticks;
        private long retry;

        CrawlTrunk() { setFlags(EnumSet.of(Flag.MOVE)); }

        @Override public boolean canUse() {
            if ((!onGround() && !canFly()) || level().getGameTime() < retry) return false;
            retry = level().getGameTime() + 12;
            for (Direction side : Direction.Plane.HORIZONTAL) {
                var log = blockPosition().relative(side);
                if (!isLog(log)) continue;
                var contact = contact(log, side.getOpposite(), getY());
                if (position().distanceToSqr(contact) > .49
                        || !level().noCollision(ShoreCrab.this, getBoundingBox().move(contact.subtract(position())))) continue;
                stem = log;
                face = side.getOpposite();
                return true;
            }
            return false;
        }

        @Override public void start() {
            navigation.stop();
            setNoGravity(true);
            entityData.set(TRUNK_FACE, face.get3DDataValue());
            var contact = contact(stem, face, getY());
            setPos(contact.x, contact.y, contact.z);
            setDeltaMovement(Vec3.ZERO);
            ticks = 0;
        }

        @Override public boolean requiresUpdateEveryTick() { return true; }

        @Override public boolean canContinueToUse() {
            return ticks < 85 && isLog(stem.atY(blockPosition().getY()));
        }

        @Override public void tick() {
            double dy = ticks++ < 55 ? .024 : 0;
            if (dy > 0 && isLog(stem.atY(BlockPos.containing(getX(), getY() + dy, getZ()).getY()))
                    && level().noCollision(ShoreCrab.this, getBoundingBox().move(0, dy, 0))) {
                setPos(getX(), getY() + dy, getZ());
            }
            setDeltaMovement(Vec3.ZERO);
        }

        @Override public void stop() {
            entityData.set(TRUNK_FACE, -1);
            setNoGravity(canFly());
            retry = level().getGameTime() + 140;
        }

        private boolean isLog(BlockPos pos) {
            return level().hasChunkAt(pos) && level().getBlockState(pos).is(BlockTags.LOGS);
        }

        private Vec3 contact(BlockPos log, Direction outward, double y) {
            double offset = .505 + getBbWidth() * .5;
            return new Vec3(log.getX() + .5 + outward.getStepX() * offset, y,
                    log.getZ() + .5 + outward.getStepZ() * offset);
        }
    }

    private final class EscapeShell extends Goal {
        private static final float[] TURN_OFFSETS = {0, 35, -35, 70, -70};
        private static final double HOP_SPEED = .15;
        private float awayYaw;
        private int lastHop;

        EscapeShell() { setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK, Flag.JUMP)); }

        @Override public boolean canUse() {
            if (!onGround() && !isInWater()) return false;
            var threat = escapeThreat(2.7);
            if (threat == null) return false;
            double dx = getX() - threat.getX(), dz = getZ() - threat.getZ();
            awayYaw = dx * dx + dz * dz < 1e-4 ? threat.getYRot()
                    : (float) Math.toDegrees(Math.atan2(-dx, dz));
            return true;
        }

        @Override public void start() {
            navigation.stop();
            clearClampScare();
            entityData.set(SHELL_ESCAPE_START, level().getGameTime());
            face(awayYaw);
            lastHop = -1;
        }

        @Override public boolean canContinueToUse() { return isAlive(); }

        @Override public boolean requiresUpdateEveryTick() { return true; }

        @Override public void tick() {
            int age = (int) shellEscapeAge(0);
            if (age >= ShellEscape.END_TICKS) {
                discard();
                return;
            }
            setXxa(0);
            setZza(0);
            if (age < ShellEscape.STARTLE_TICKS || age >= ShellEscape.BOLT_TICKS || onGround()) {
                setDeltaMovement(0, getDeltaMovement().y, 0);
            }
            if ((age == 84 || age == 99 || age == 112) && level() instanceof ServerLevel server) {
                server.sendParticles(ParticleTypes.BUBBLE_POP,
                        getX() + (random.nextDouble() - .5) * .24, getY() + .16,
                        getZ() + (random.nextDouble() - .5) * .24, 1, 0, 0, 0, 0);
            }
            if (age < ShellEscape.STARTLE_TICKS || age >= ShellEscape.BOLT_TICKS) return;
            int elapsed = age - ShellEscape.STARTLE_TICKS;
            int hop = elapsed / ShellEscape.HOP_TICKS;
            if (hop == lastHop || elapsed % ShellEscape.HOP_TICKS > 2 || (!onGround() && !isInWater())) return;
            lastHop = hop;
            for (float offset : TURN_OFFSETS) {
                float yaw = awayYaw + offset;
                var direction = Vec3.directionFromRotation(0, yaw);
                if (!clearHop(direction)) continue;
                face(yaw);
                setDeltaMovement(direction.x * HOP_SPEED, .16, direction.z * HOP_SPEED);
                return;
            }
        }

        private void face(float yaw) {
            setYRot(yaw);
            setYBodyRot(yaw);
            setYHeadRot(yaw);
        }

        private boolean clearHop(Vec3 direction) {
            for (int step = 1; step <= 4; step++) {
                var offset = direction.scale(step * .24);
                var foot = BlockPos.containing(position().add(offset));
                if (!level().hasChunkAt(foot)) return false;
                var box = getBoundingBox().move(offset);
                if (!level().noCollision(ShoreCrab.this, box)
                        || !level().noCollision(ShoreCrab.this, box.move(0, .25, 0))) return false;
                if (isInWater()) {
                    if (level().getFluidState(foot).isEmpty()) return false;
                } else if (!level().getFluidState(foot).isEmpty()
                        || !level().getBlockCollisions(ShoreCrab.this, box.move(0, -.45, 0)).iterator().hasNext()) {
                    return false;
                }
            }
            return true;
        }
    }

    private final class GuardPrawn extends Goal {
        private Player watching;

        GuardPrawn() { setFlags(EnumSet.of(Flag.MOVE, Flag.LOOK)); }

        @Override public boolean canUse() {
            if (!onGround() && !isInWater()) return false;
            watching = level().getNearestPlayer(getX(), getY(), getZ(), PRAWN_GUARD_RADIUS,
                    entity -> entity instanceof Player player && notices(player)
                            && distanceToSqr(player) >= PRAWN_RETREAT_RADIUS * PRAWN_RETREAT_RADIUS);
            return watching != null;
        }

        @Override public boolean canContinueToUse() {
            return watching != null && notices(watching) && (onGround() || isInWater())
                    && distanceToSqr(watching) <= (PRAWN_GUARD_RADIUS + .5) * (PRAWN_GUARD_RADIUS + .5);
        }

        private boolean notices(Player player) {
            return player.level() == level() && ShoreCapture.startlesShoreLife(player) && hasLineOfSight(player);
        }

        @Override public void start() {
            navigation.stop();
            entityData.set(COASTAL_GUARD_START, level().getGameTime());
        }

        @Override public boolean requiresUpdateEveryTick() { return true; }

        @Override public void tick() {
            setXxa(0);
            setZza(0);
            setDeltaMovement(0, getDeltaMovement().y, 0);
            var delta = watching.position().subtract(position());
            float yaw = (float) Math.toDegrees(Math.atan2(-delta.x, delta.z));
            setYRot(Mth.approachDegrees(getYRot(), yaw, 14));
            setYHeadRot(getYRot());
        }

        @Override public void stop() {
            entityData.set(COASTAL_GUARD_START, -1L);
            watching = null;
        }
    }

    private final class FleePlayer extends Goal {
        private static final double START_RADIUS = 3;
        private static final double CLEAR_RADIUS = 4.5;
        private static final double FLEE_SPEED = 1.65;
        private Player threat;
        private Path escape;
        private long began, lastRush;
        private boolean clampStarted;

        FleePlayer() {
            setFlags(EnumSet.of(Flag.MOVE));
        }

        @Override public boolean canUse() {
            if (burrowMotion()) return false;
            threat = escapeThreat(startRadius());
            if (threat == null) return false;
            escape = findEscape();
            return escape != null || burrowingPrawn();
        }

        @Override public void start() {
            began = lastRush = level().getGameTime();
            clampStarted = clampScaredBy(threat);
            clearClampScare();
            entityData.set(FLEEING, true);
            if (escape != null) navigation.moveTo(escape, fleeSpeed());
            else if (beginBurrow()) threat = null;
        }

        @Override public boolean canContinueToUse() {
            double clear = sideWalk() || tigerPrawn() ? 5 : CLEAR_RADIUS;
            return !burrowMotion() && threat != null && threat.isAlive() && threat.level() == level()
                    && (clampStarted || sideWalk() || tigerPrawn() || ShoreCapture.startlesShoreLife(threat))
                    && distanceToSqr(threat) < clear * clear && !navigation.isDone()
                    && level().getGameTime() - lastRush <= (sideWalk() || burrowingPrawn() ? 32 : clampStarted ? 22 : 6);
        }

        @Override public void tick() {
            if (burrowingPrawn() && level().getGameTime() - began >= PrawnBurrow.RUN_TICKS && beginBurrow()) {
                threat = null;
                return;
            }
            if (tigerPrawn()) navigation.setSpeedModifier(fleeSpeed());
            if (!approaching(threat)) return;
            lastRush = level().getGameTime();
            // Reroute in short bursts when a pursuing player closes in.
            double radius = startRadius();
            if (random.nextInt(6) != 0 || distanceToSqr(threat) > radius * radius) return;
            Path next = findEscape();
            if (next != null) navigation.moveTo(next, fleeSpeed());
        }

        @Override public void stop() {
            if (threat != null && isAlive()) beginBurrow();
            entityData.set(FLEEING, false);
            navigation.stop();
            threat = null;
            escape = null;
        }

        private Path findEscape() {
            double currentDistance = distanceToSqr(threat);
            if (sideWalk() || burrowingPrawn()) {
                var delta = position().subtract(threat.position()).multiply(1, 0, 1);
                if (delta.horizontalDistanceSqr() > 1e-4) {
                    var away = delta.normalize();
                    for (float turn : new float[] {0, .52f, -.52f, 1.05f, -1.05f}) {
                        var spot = position().add(away.yRot(turn).scale(4));
                        if (threat.distanceToSqr(spot) <= currentDistance + 1
                                || !level().hasChunkAt(BlockPos.containing(spot))) continue;
                        var path = navigation.createPath(spot.x, spot.y, spot.z, 0);
                        if (path != null && path.canReach()) return path;
                    }
                }
            }
            for (int attempt = 0; attempt < 3; attempt++) {
                var spot = DefaultRandomPos.getPosAway(ShoreCrab.this, 5, 2, threat.position());
                if (spot == null || threat.position().distanceToSqr(spot) <= currentDistance + 1) continue;
                var path = navigation.createPath(spot.x, spot.y, spot.z, 0);
                if (path != null && path.canReach()) return path;
            }
            return null;
        }

        private boolean tigerPrawn() {
            var species = species();
            return species != null && species.motion == ShoreMotion.TIGER_PRAWN;
        }

        private double startRadius() {
            if (tigerPrawn()) return PRAWN_RETREAT_RADIUS;
            var species = species();
            return species != null && species.motion == ShoreMotion.FEIGN_CRAB ? 1.65 : START_RADIUS;
        }

        private double fleeSpeed() {
            if (tigerPrawn()) return (level().getGameTime() - began) % 12 < 5 ? 1.85 : .95;
            return sideWalk() ? 1.8 : FLEE_SPEED;
        }
    }

    ItemStack specimen() {
        var species = species();
        var item = new ItemStack(species != null ? species.item.get()
                : isVariant() ? Xbgd.SPECIMEN_V2.get() : Xbgd.SPECIMEN.get());
        var tag = new CompoundTag();
        if (sizeCm100() > 0) tag.putInt("size", sizeCm100());
        int price = species == null ? 0 : species.salePrice(sizeCm100());
        if (price > 0) tag.putLong("xbgd_sale_price", price);
        if (!tag.isEmpty()) item.set(DataComponents.CUSTOM_DATA, CustomData.of(tag));
        if (getPersistentData().getInt(CatchQuality.KEY) == CatchQuality.RADIANT) CatchQuality.applyRadiant(item);
        if (sizeCm100() > 0) item.set(DataComponents.LORE, new ItemLore(List.of(
                Component.translatable("detail.xbgd.shore.length", String.format(Locale.ROOT, "%.2f", sizeCm100() / 100.0)))));
        return item;
    }

    @Override public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        tag.putInt("size", sizeCm100());
        long start = entityData.get(BURROW_START);
        if (start >= 0) tag.putLong("xbgd_burrow", start);
        if (burrowHome != null) {
            var home = new CompoundTag();
            home.putDouble("x", burrowHome.x);
            home.putDouble("y", burrowHome.y);
            home.putDouble("z", burrowHome.z);
            if (burrowReef != null) {
                home.putUUID("reef", burrowReef);
                home.putInt("extension", entityData.get(REEF_EXTENSION));
                home.putLong("quiet_until", quietUntil);
            }
            tag.put("xbgd_burrow_home", home);
        }
    }

    @Override public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        var species = species();
        if (species != null && species.climbsTrunks()) setNoGravity(canFly());
        if (tag.contains("size")) entityData.set(SIZE, species == null
                ? CatchSizes.nearestTier(1050, 1800, tag.getInt("size")) : species.nearestSize(tag.getInt("size")));
        if ((burrowingPrawn() || LobsterCharge.applies(species)) && tag.contains("xbgd_burrow"))
            entityData.set(BURROW_START, tag.getLong("xbgd_burrow"));
        if (ReefHabitat.canReside(species) && tag.contains("xbgd_burrow_home")) {
            var home = tag.getCompound("xbgd_burrow_home");
            setBurrowHome(home.hasUUID("reef") ? home.getUUID("reef") : null,
                    new Vec3(home.getDouble("x"), home.getDouble("y"), home.getDouble("z")));
            if (burrowReef != null) {
                entityData.set(REEF_EXTENSION, Math.clamp(home.getInt("extension"), 0, ReefHabitat.EXTEND_TICKS));
                quietUntil = home.getLong("quiet_until");
            }
        }
    }
}
