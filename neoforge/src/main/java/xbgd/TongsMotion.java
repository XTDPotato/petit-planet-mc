package xbgd;

record TongsMotion(long ready, long release, int caughtSize, boolean caughtVariant, String caughtSpecies,
                   ShoreInspection inspection, long finishAt, boolean radiant) {
    static final int READY_TICKS = 4;
    static final int CLOSE_TICKS = 4;
    static final int LIFT_TICKS = 7;
    static final int MISS_TICKS = 17;
    static final int SUCCESS_TICKS = 37;
    static final int NO_RESULT = -1;

    TongsMotion(long ready) {
        this(ready, -1, NO_RESULT, false);
    }

    TongsMotion(long ready, long release, int caughtSize, boolean caughtVariant) {
        this(ready, release, caughtSize, caughtVariant, "");
    }

    TongsMotion(long ready, long release, int caughtSize, boolean caughtVariant, String caughtSpecies) {
        this(ready, release, caughtSize, caughtVariant, caughtSpecies, ShoreInspection.NONE, 0, false);
    }

    boolean released() { return release >= 0; }

    boolean inspecting() { return inspection != ShoreInspection.NONE; }

    long endAt() {
        if (inspecting()) return finishAt == 0 ? release + ShoreInspection.TIMEOUT : finishAt + ShoreInspection.EXIT_TICKS;
        return release + (caughtSize > 0 ? SUCCESS_TICKS : MISS_TICKS);
    }

    TongsMotion finish(long now) {
        return new TongsMotion(ready, release, caughtSize, caughtVariant, caughtSpecies, inspection, now, radiant);
    }

    TongsMotion releaseAt(long now) {
        return new TongsMotion(ready, Math.max(now, ready + READY_TICKS), NO_RESULT, false);
    }
}
