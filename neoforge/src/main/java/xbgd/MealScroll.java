package xbgd;

final class MealScroll {
    private static final double EDGE_TRAVEL = 32;
    private double position;
    private double velocity;
    private double limit;
    private double springTarget = Double.NaN;
    private long lastFrame;
    private long lastDrag;
    private boolean dragging;

    double position() { return position; }

    void reset() {
        position = velocity = 0;
        springTarget = Double.NaN;
        dragging = false;
        lastFrame = 0;
    }

    void advance(long now, double max) {
        double nextLimit = Math.max(0, max);
        if (nextLimit != limit) springTarget = Double.NaN;
        limit = nextLimit;
        double seconds = Math.clamp((now - lastFrame) / 1000.0, 0, 0.1);
        lastFrame = now;
        if (dragging) return;
        // Small integration steps keep the spring consistent across frame rates.
        while (seconds > 0) {
            double dt = Math.min(seconds, 1 / 120.0);
            if (Double.isNaN(springTarget) && (position < 0 || position > limit)) {
                springTarget = Math.clamp(position, 0, limit);
            }
            if (Double.isNaN(springTarget)) {
                velocity *= Math.exp(-9 * dt);
            } else {
                velocity += (-230 * (position - springTarget) - 22 * velocity) * dt;
            }
            position = Math.clamp(position + velocity * dt, -EDGE_TRAVEL, limit + EDGE_TRAVEL);
            seconds -= dt;
        }
        double edge = Double.isNaN(springTarget) ? Math.clamp(position, 0, limit) : springTarget;
        if (Math.abs(velocity) < 0.5 && Math.abs(position - edge) < 0.25) {
            position = edge;
            velocity = 0;
            springTarget = Double.NaN;
        }
    }

    void wheel(double pixels) {
        if (!dragging) {
            springTarget = Double.NaN;
            velocity = Math.clamp(velocity + pixels * 9, -850, 850);
        }
    }

    void begin(long now) {
        dragging = true;
        lastDrag = now;
        velocity = 0;
        springTarget = Double.NaN;
    }

    void drag(double pixels, long now) {
        double next = position + pixels;
        double edge = Math.clamp(next, 0, limit);
        if (next != edge && (next - edge) * pixels > 0) {
            double start = Math.max(0, Math.copySign(1, pixels) * (position - edge));
            next = edge + Math.copySign(start + (Math.abs(next - edge) - start) * 0.36 / (1 + start / 20), pixels);
        }
        next = Math.clamp(next, -EDGE_TRAVEL, limit + EDGE_TRAVEL);
        double dt = Math.clamp((now - lastDrag) / 1000.0, 0.008, 0.08);
        velocity = Math.clamp(0.45 * velocity + 0.55 * (next - position) / dt, -850, 850);
        position = next;
        lastDrag = now;
    }

    void end(long now) {
        dragging = false;
        if (now - lastDrag > 90) velocity = 0;
    }
}
