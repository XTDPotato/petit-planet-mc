package xbgd;

final class FishingReel {
    static final int YELLOW = 35, RED = 70, LIMIT = 100;
    static final int WHITE_COLOR = 0xffffffff, YELLOW_COLOR = 0xffffdb32, RED_COLOR = 0xffff3038;
    private static final double HOLD_STEP = 1.7, RELEASE_STEP = 1.75;
    private static final int HOLD_DELAY = 4;
    private static final int MIN_PULL_TICKS = 12;
    private static final int WHITE_LINE_TICKS = 2 * 20;
    enum Result { ACTIVE, CAUGHT, OVERLOAD, SLACK }

    final FishingStruggle.Profile profile;
    private double tension, progress;
    private double escapeStep = RELEASE_STEP;
    private int heldTicks, releasedTicks;
    private boolean held = true;

    FishingReel(FishingStruggle.Profile profile) {
        this.profile = profile;
    }

    void press() {
        if (held) return;
        held = true;
        heldTicks = 0;
        releasedTicks = 0;
    }

    void release() {
        if (!held) return;
        held = false;
        if (heldTicks < HOLD_DELAY) {
            tension += 20;
            progress += 8;
        }
        escapeStep = tension >= RED ? 1.2 : RELEASE_STEP;
    }

    Result tick() {
        return tick(1);
    }

    Result tick(double progressMultiplier) {
        if (Math.abs(tension) >= LIMIT) return tension > 0 ? Result.OVERLOAD : Result.SLACK;
        if (held && ++heldTicks >= HOLD_DELAY) {
            tension += HOLD_STEP;
            progress += profile.reelSpeed * progressMultiplier;
        } else if (!held) {
            releasedTicks++;
            tension -= tension > 0 ? RELEASE_STEP : escapeStep;
        }
        if (tension >= LIMIT) return Result.OVERLOAD;
        if (tension <= -LIMIT) return Result.SLACK;
        return held && heldTicks >= MIN_PULL_TICKS && progress >= 100 ? Result.CAUGHT : Result.ACTIVE;
    }

    int tension() { return (int)Math.round(Math.clamp(tension, -LIMIT, LIMIT)); }
    int progress() { return (int)Math.min(progress, 100); }
    boolean pulling() { return held; }
    int releasedTicks() { return releasedTicks; }
    boolean warning() { return !held && tension <= -LIMIT + 20 * escapeStep; }

    static int lineLoad(int tension, double extension) {
        double strain = Math.abs(tension);
        double running = Math.min(86, Math.max(0, extension) * 43);
        double nearBreak = Math.max(0, strain - 55) * (100. / 45);
        return (int)Math.round(Math.min(100, Math.max(nearBreak, running + strain * .34)));
    }

    static int lineColor(int load) {
        return load >= RED ? RED_COLOR : load >= YELLOW ? YELLOW_COLOR : WHITE_COLOR;
    }

    static int lineColor(int load, long reelTicks) {
        return reelTicks < WHITE_LINE_TICKS ? WHITE_COLOR : lineColor(load);
    }
}
