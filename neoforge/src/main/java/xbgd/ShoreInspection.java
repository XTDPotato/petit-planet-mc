package xbgd;

import net.minecraft.nbt.CompoundTag;

enum ShoreInspection {
    NONE(0), CRAB(39), SHELL(55);

    static final String CAUGHT = "xbgd_caught_shore_species";
    static final int TIMEOUT = 1200, EXIT_TICKS = 9;
    final int dialogAt;

    ShoreInspection(int dialogAt) { this.dialogAt = dialogAt; }

    static ShoreInspection record(CompoundTag playerData, ShoreSpecies species) {
        return record(playerData, species, species == null ? 0 : species.quality);
    }

    static ShoreInspection record(CompoundTag playerData, ShoreSpecies species, int quality) {
        ShoreInspection kind = kind(species);
        String id = species == null ? "shore_crab" : species.id;
        var caught = playerData.getCompound(CAUGHT);
        boolean first = !caught.getBoolean(id);
        caught.putBoolean(id, true);
        playerData.put(CAUGHT, caught);
        if (!CatchQuality.inspects(quality, first, kind != NONE)) return NONE;
        return kind == NONE ? CRAB : kind;
    }

    private static ShoreInspection kind(ShoreSpecies species) {
        if (species == null) return CRAB;
        if (species.land()) return NONE;
        return switch (species.motion) {
            case CRAB, HERMIT, FIDDLER, SWIM_CRAB, FEIGN_CRAB -> CRAB;
            case BIVALVE, SCALLOP, ABALONE, STAR, URCHIN -> SHELL;
            default -> CRAB;
        };
    }
}
