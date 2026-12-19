package xbgd;

final class FishingCatch {
    // The catalogue stores length in hundredths of a centimetre.
    static final int LARGE_LENGTH = 6000;

    enum Display {
        REEL_ONLY(26, false),
        GRIP_DIALOG(74, false),
        EMBRACE_DIALOG(84, true);

        final int ticks;
        final boolean embrace;

        Display(int ticks, boolean embrace) {
            this.ticks = ticks;
            this.embrace = embrace;
        }

        boolean inspects() { return this != REEL_ONLY; }
    }

    static Display display(boolean first, boolean skipFirstInspection, int quality, int length) {
        if (quality >= CatchQuality.RADIANT
                || quality == CatchQuality.GOLD && first
                || quality < CatchQuality.GOLD && length >= LARGE_LENGTH) return Display.EMBRACE_DIALOG;
        if (quality == CatchQuality.GOLD) return Display.REEL_ONLY;
        return first && !skipFirstInspection ? Display.GRIP_DIALOG : Display.REEL_ONLY;
    }

    static final class Pages {
        private final int[] lengths;
        private long start;
        private int page;
        private boolean completed;

        Pages(long start, int... lengths) {
            this.start = start;
            this.lengths = lengths.clone();
        }

        int page() { return page; }
        int visible(long now) { return completed ? lengths[page] : (int)Math.clamp((now - start) / 35, 0, lengths[page]); }
        boolean ready(long now) { return visible(now) == lengths[page]; }

        boolean advance(long now) {
            if (!ready(now)) {
                completed = true;
            } else if (page == lengths.length - 1) {
                return true;
            } else {
                page++;
                completed = false;
                start = now;
            }
            return false;
        }
    }
}
