package xbgd;

final class FishSchoolScare {
    static final int DELAY_TICKS = 20;
    static final int SWIM_TICKS = 32;
    static final int END_TICK = DELAY_TICKS + SWIM_TICKS;
    static final int REJOIN_TICKS = 14;

    static double swim(double sinceBite) {
        return ease((sinceBite - DELAY_TICKS) / SWIM_TICKS);
    }

    static double fade(double sinceBite) {
        return ease((sinceBite - DELAY_TICKS - 8) / (SWIM_TICKS - 8));
    }

    static double turn(double sinceBite) {
        return ease((sinceBite - DELAY_TICKS) / 12);
    }

    static double rejoin(double sinceBite) {
        return ease((sinceBite - END_TICK) / REJOIN_TICKS);
    }

    private static double ease(double value) {
        double t = Math.clamp(value, 0, 1);
        return t * t * (3 - 2 * t);
    }
}
