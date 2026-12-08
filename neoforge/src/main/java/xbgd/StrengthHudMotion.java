package xbgd;

final class StrengthHudMotion {
    static final int IDLE_MS = 3000;
    private static final int SHOW_MS = 290;
    private static final int HIDE_MS = 235;
    private static final int COUNT_STEP_MS = 22;

    private int target = -1;
    private int displayed;
    private int capacity = 1;
    private long stepAt;
    private long numberAt = -1000;
    private long lastWake = -1;
    private long showAt;
    private long equipAt = -1000;
    private long lastFrame = -1;
    private float showFrom;
    private float opacityFrom;
    private float fill;
    private float warning;

    void sync(int strength, int capacity, long now) {
        if (target < 0) {
            displayed = strength;
            fill = (float) strength / capacity;
        } else if (strength != target || capacity != this.capacity) {
            if (strength < target) displayed = strength;
            else if (displayed == target) stepAt = now + COUNT_STEP_MS;
            wake(now);
        }
        target = strength;
        this.capacity = capacity;
    }

    void wake(long now) {
        if (lastWake < 0 || now > lastWake + IDLE_MS) {
            showFrom = scale(now);
            opacityFrom = opacity(now);
            showAt = now;
        }
        lastWake = now;
    }

    void equip(long now) {
        boolean alreadyVisible = lastWake >= 0 && now <= lastWake + IDLE_MS && now >= showAt + SHOW_MS;
        wake(now);
        if (alreadyVisible) equipAt = now;
    }

    void reopen(long now) {
        showFrom = opacityFrom = 0;
        showAt = lastWake = now;
        equipAt = -1000;
    }

    float scale(long now) {
        if (lastWake < 0) return 0;
        if (now > lastWake + IDLE_MS) {
            return MealArt.springIn(1 - (now - lastWake - IDLE_MS) / (float) HIDE_MS);
        }
        float show = MealArt.springIn((now - showAt) / (float) SHOW_MS);
        float equip = (now - equipAt) / (float) SHOW_MS;
        float bounce = equip >= 0 && equip < 1 ? 0.13f * (float) (Math.sin(Math.PI * equip) * (1 - equip)) : 0;
        return showFrom + (1 - showFrom) * show + bounce;
    }

    float opacity(long now) {
        if (lastWake < 0) return 0;
        if (now > lastWake + IDLE_MS) {
            return 1 - MealArt.smooth((now - lastWake - IDLE_MS) / (float) HIDE_MS);
        }
        return opacityFrom + (1 - opacityFrom) * MealArt.smooth((now - showAt) / 145f);
    }

    void frame(long now) {
        long elapsed = lastFrame < 0 ? 0 : Math.min(now - lastFrame, 50);
        if (displayed < target && now >= stepAt && now != lastFrame) {
            // Keep each value visible for a frame even when the frame rate drops.
            displayed++;
            numberAt = now;
            stepAt = Math.max(stepAt + COUNT_STEP_MS, now);
            if (displayed < target) wake(now);
        }
        lastFrame = now;
        float step = (float) -Math.expm1(-elapsed / 65.0);
        float targetFill = (float) displayed / capacity;
        fill += (targetFill - fill) * step;
        if (Math.abs(targetFill - fill) < 0.004f) fill = targetFill;
        warning += ((low() ? 1 : 0) - warning) * step;
    }

    int displayed() { return displayed; }
    float fill() { return fill; }
    boolean low() { return displayed < 5; }

    float numberScale(long now) {
        long age = now - numberAt;
        if (age >= 200) return 1;
        return 1 + 0.19f * (float) (Math.exp(-age / 48.0) * Math.cos(age * Math.PI / 58.0));
    }

    float warningScale(long now) {
        return 1 + 0.035f * warning * (float) Math.sin(now % 680 * (2 * Math.PI / 680));
    }
}
