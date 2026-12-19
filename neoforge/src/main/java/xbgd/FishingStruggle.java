package xbgd;

final class FishingStruggle {
    static final double SWIM_DEPTH = .36;
    static final double MAX_STEP = .24;
    static final double ESCAPE_SPEED = .5;
    static final int APPROACH_TICKS = 40, TAP_TICKS = 40;
    static final int BITE_TICK = APPROACH_TICKS + 2 * TAP_TICKS + TAP_TICKS / 2;
    private static final double REST_DISTANCE = .12;
    enum Profile {
        LIGHT(30, 0, 0, 5, 1.8),
        GENTLE(30, 1, 2.30, 1.65, 3.1),
        LIVELY(27, 3, 2.15, 1.28, 3.8),
        STUBBORN(24, 6, 2.55, .93, 4.5),
        GOLD_GENTLE(30, 1, 2.55, 1.39, 3.3, .87),
        GOLD_LIVELY(27, 3, 2.47, 1.07, 4.0, 1.05),
        GOLD_STUBBORN(24, 6, 2.78, .83, 4.7, 1.22);

        final int period, runs;
        final double reach, reelSpeed, escapeReach, dartWidth;

        Profile(int period, int runs, double reach, double reelSpeed, double escapeReach) {
            this(period, runs, reach, reelSpeed, escapeReach, 0);
        }

        Profile(int period, int runs, double reach, double reelSpeed, double escapeReach, double dartWidth) {
            this.period = period;
            this.runs = runs;
            this.reach = reach;
            this.reelSpeed = reelSpeed;
            this.escapeReach = escapeReach;
            this.dartWidth = dartWidth;
        }
    }

    record Run(double distance, float kick) {}

    static Profile select(boolean sea, int quality, double chance, double strength) {
        return enters(sea, quality, chance) ? profile(quality, strength) : Profile.LIGHT;
    }

    static double surgeAge(double ticks) {
        return Math.max(0, ticks - 32);
    }

    static boolean enters(boolean sea, int quality, double roll) {
        return sea && roll < (hasRareGlow(quality) ? .90 : quality == 3 ? .80 : quality == 2 ? .28 : .08);
    }

    static boolean hasRareGlow(int quality) { return quality >= CatchQuality.GOLD; }

    static Profile profile(int quality, double roll) {
        if (hasRareGlow(quality))
            return roll < .24 ? Profile.GOLD_GENTLE : roll < .60 ? Profile.GOLD_LIVELY : Profile.GOLD_STUBBORN;
        return roll < .32 ? Profile.GENTLE : roll < .72 ? Profile.LIVELY : Profile.STUBBORN;
    }

    static Run sample(Profile profile, double ticks, int tension, int progress, boolean pulling) {
        int run = (int)(ticks / profile.period);
        double beat = (ticks % profile.period) / profile.period;
        double burst = run < profile.runs ? smooth(beat / .36) * (1 - smooth((beat - .46) / .54)) : 0;
        double escape = Math.max(0, -tension) / 100.;
        double strain = Math.max(0, tension) / 100.;
        double surge = profile.reach * (1 + .10 * Math.sin(run * 1.7));
        double distance = REST_DISTANCE + surge * burst;
        if (pulling) distance -= 1.05 * (progress / 100.) * (1 - .88 * burst);
        return new Run(distance, (float)(.21 + .63 * burst + .16 * Math.max(strain, escape)));
    }

    static double stepDistance(double current, double target, boolean pulling) {
        double limit = pulling ? MAX_STEP : MAX_STEP * ESCAPE_SPEED;
        return Math.clamp(target - current, -limit, limit);
    }

    static double dartOffset(Profile profile, double ticks, double turnSeed) {
        int run = (int)(ticks / profile.period);
        if (run >= profile.runs) return 0;
        double beat = (ticks % profile.period) / profile.period;
        double effort = smooth(beat / .27) * (1 - smooth((beat - .64) / .36));
        double turn = .41 + .16 * (.5 + .5 * Math.sin(turnSeed * 12 + run * 2.4));
        double side = (turnSeed < .5) == (run % 2 == 0) ? 1 : -1;
        return side * profile.dartWidth * effort * (1 - 2 * smooth((beat - turn + .15) / .30));
    }

    static double releasedOffset(double start, int ticks) {
        return start * (1 - smooth(ticks / 28.));
    }

    static double startDistance() { return REST_DISTANCE; }

    static double releasedDistance(Profile profile, double start, int ticks) {
        double age = ticks * ESCAPE_SPEED;
        double time = Math.max(0, age - 4 * (1 - Math.exp(-age / 4.)));
        return start + profile.escapeReach * (1 - Math.exp(-time / 42.));
    }

    static double tapDistance(long elapsed,double mouthReach) {
        double cycles = Math.max(0, elapsed - APPROACH_TICKS) / (double) TAP_TICKS;
        return mouthReach + .44 * (.5 + .5 * Math.cos(cycles * 2 * Math.PI));
    }

    private static double smooth(double value) {
        double t = Math.clamp(value, 0, 1);
        return t * t * (3 - 2 * t);
    }
}
