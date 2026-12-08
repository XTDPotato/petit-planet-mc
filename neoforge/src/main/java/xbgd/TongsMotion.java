package xbgd;

record TongsMotion(long ready, long release, int caughtSize) {
    static final int READY_TICKS = 4;
    static final int CLOSE_TICKS = 4;
    static final int LIFT_TICKS = 7;
    static final int MISS_TICKS = 17;
    static final int SUCCESS_TICKS = 37;
    static final int NO_RESULT = -1;

    TongsMotion(long ready) {
        this(ready, -1, NO_RESULT);
    }

    boolean released() { return release >= 0; }

    int duration() { return caughtSize > 0 ? SUCCESS_TICKS : MISS_TICKS; }

    TongsMotion releaseAt(long now) {
        return new TongsMotion(ready, Math.max(now, ready + READY_TICKS), NO_RESULT);
    }
}
