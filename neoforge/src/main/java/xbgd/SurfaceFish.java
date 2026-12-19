package xbgd;

import java.util.List;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.DifficultyInstance;
import net.minecraft.tags.FluidTags;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobSpawnType;
import net.minecraft.world.entity.SpawnGroupData;
import net.minecraft.world.entity.animal.Cod;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelReader;
import net.minecraft.world.level.ServerLevelAccessor;

class SurfaceFish extends Cod {
    private static final String SPECIES_TAG = "xbgd_aquatic_species";
    private static final EntityDataAccessor<String> SPECIES =
            SynchedEntityData.defineId(SurfaceFish.class, EntityDataSerializers.STRING);
    private static final EntityDataAccessor<Integer> QUALITY_OVERRIDE =
            SynchedEntityData.defineId(SurfaceFish.class, EntityDataSerializers.INT);

    SurfaceFish(EntityType<? extends SurfaceFish> type, Level level) { super(type, level); }

    @Override protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(SPECIES, "");
        builder.define(QUALITY_OVERRIDE, 0);
    }

    @Override protected InteractionResult mobInteract(Player player, InteractionHand hand) {
        return InteractionResult.PASS;
    }

    float silhouetteScale() {
        var fixed = AquaticSpawns.fixed(getType());
        return (getType() == Xbgd.LARGE_FISH.get() || (fixed != null && AquaticSpawns.large(fixed))
                ? 1.32f : fixed != null && fixed.maxSize() <= 1500 ? .68f : 1f) * getScale();
    }

    private AquaticCatalog naturalSpecies() { return AquaticCatalog.byId(entityData.get(SPECIES)); }

    boolean hasRareGlow() {
        var species = AquaticSpawns.fixed(getType());
        if (species == null) species = naturalSpecies();
        return FishingStruggle.hasRareGlow(catchQuality(species));
    }

    int catchQuality(AquaticCatalog species) {
        return entityData.get(QUALITY_OVERRIDE) == CatchQuality.RADIANT ? CatchQuality.RADIANT
                : species == null ? 0 : species.quality();
    }

    void copyCatchIdentity(SurfaceFish source, AquaticCatalog species) {
        entityData.set(SPECIES, species.id());
        if (source.catchQuality(species) == CatchQuality.RADIANT && species.quality() != CatchQuality.RADIANT) {
            getPersistentData().putInt(CatchQuality.KEY, CatchQuality.RADIANT);
            syncQualityOverride();
        }
    }

    private void syncQualityOverride() {
        entityData.set(QUALITY_OVERRIDE, getPersistentData().getInt(CatchQuality.KEY) == CatchQuality.RADIANT
                ? CatchQuality.RADIANT : 0);
    }

    @Override protected Component getTypeName() {
        var species = naturalSpecies();
        return species == null ? super.getTypeName() : Component.translatable("entity.xbgd." + species.id());
    }

    private List<AquaticCatalog> catchPool(BlockPos water) {
        var fixed = AquaticSpawns.fixed(getType());
        if (fixed != null) return List.of(fixed);
        var naturalSpecies = naturalSpecies();
        if (naturalSpecies != null) {
            var environment = FishHabitat.at(level(), water);
            return environment.permits(naturalSpecies) ? List.of(naturalSpecies) : List.of();
        }
        return AquaticSpawns.available(getType(), level(), water);
    }

    boolean canCatch(BlockPos water) { return !catchPool(water).isEmpty(); }

    AquaticCatalog catchSpecies(BlockPos water) {
        var species = AquaticCatalog.choose(catchPool(water), getRandom());
        if (species != null && AquaticSpawns.fixed(getType()) == null) entityData.set(SPECIES, species.id());
        return species;
    }

    @Override public SpawnGroupData finalizeSpawn(ServerLevelAccessor level, DifficultyInstance difficulty,
                                                  MobSpawnType reason, SpawnGroupData group) {
        if (reason == MobSpawnType.NATURAL && AquaticSpawns.fixed(getType()) == null) {
            var species = AquaticCatalog.choose(AquaticSpawns.available(getType(), level.getLevel(), blockPosition()),
                    getRandom());
            if (species != null) entityData.set(SPECIES, species.id());
        }
        return super.finalizeSpawn(level, difficulty, reason, group);
    }

    @Override public void addAdditionalSaveData(CompoundTag tag) {
        super.addAdditionalSaveData(tag);
        if (!entityData.get(SPECIES).isEmpty()) tag.putString(SPECIES_TAG, entityData.get(SPECIES));
    }

    @Override public void readAdditionalSaveData(CompoundTag tag) {
        super.readAdditionalSaveData(tag);
        entityData.set(SPECIES, tag.getString(SPECIES_TAG));
    }

    static boolean surfaceWater(LevelReader level, BlockPos pos) {
        return level.getFluidState(pos).is(FluidTags.WATER) && level.getFluidState(pos.above()).isEmpty()
                && level.getBlockState(pos.above()).getCollisionShape(level, pos.above()).isEmpty();
    }

    @Override public void tick() {
        if (!level().isClientSide) syncQualityOverride();
        super.tick();
    }

    @Override public void aiStep() {
        super.aiStep();
        if (level().isClientSide || isNoAi() || !isInWater() || Fishing.isCasting(this)) return;
        var top = blockPosition();
        for (int i = 0; i < 5 && level().getFluidState(top.above()).is(FluidTags.WATER); i++) top = top.above();
        if (!surfaceWater(level(), top)) return;
        double goal = top.getY() + level().getFluidState(top).getHeight(level(), top) - .43;
        double delta = goal - getY();
        var movement = getDeltaMovement();
        setDeltaMovement(movement.x, Math.clamp(delta * .16, -.05, .18), movement.z);
    }
}
