package xbgd;

/** The server owns the balance. Start the visual transition when the wallet is visible. */
final class CoinCounter {
    private static int from;
    private static int target;
    private static boolean initialized;
    private static long start;
    private static long duration;

    static void receive(int balance) {
        if (!initialized) {
            from = target = balance;
            duration = 0;
            initialized = true;
        }
    }

    static void reset() {
        initialized = false;
        from = target = 0;
        duration = 0;
    }

    static int displayed(int balance, long now) {
        receive(balance);
        int current = sample(now);
        if (target != balance) {
            from = current;
            target = balance;
            start = now;
            duration = Math.clamp(Math.abs((long) target - from) * 48, 150, 1250);
        }
        return current;
    }

    private static int sample(long now) {
        if (duration == 0 || now - start >= duration) return target;
        double t = Math.clamp((now - start) / (double) duration, 0, 1);
        double eased = t * t * (3 - 2 * t);
        return from + (int) Math.round((target - (double) from) * eased);
    }
}
